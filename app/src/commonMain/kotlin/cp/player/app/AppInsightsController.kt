package cp.player.app

import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.InsightStringsEn
import cp.player.app.insights.AnnualAiNarrativeService
import cp.player.app.insights.ListeningCoverEnricher
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.flags.InstallIdentity
import cp.player.core.insights.AnnualNarrativeLens
import cp.player.core.insights.AnnualPromptMode
import cp.player.core.insights.AnnualReportData
import cp.player.core.insights.AnnualReportEngine
import cp.player.core.insights.DailyAgg
import cp.player.core.insights.Insights
import cp.player.core.insights.InsightsStore
import cp.player.core.insights.InsightsSummary
import cp.player.core.insights.InsightsTrackMeta
import cp.player.core.insights.PLAY_RECORD_SCHEMA_VERSION
import cp.player.core.insights.PlayRecord
import cp.player.core.insights.TasteHookHub
import cp.player.core.insights.TasteHookListener
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.provider.BackendProvider
import cp.player.core.scrobble.ScrobbleHub
import cp.player.core.scrobble.ScrobbleTrack
import cp.player.core.sync.SyncMerge
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf
import cp.player.core.util.runCatchingExceptCancellation
import cp.player.sdk.FailureCategory
import cp.player.sdk.ListeningStats
import cp.player.sdk.ListeningStatsRequest
import cp.player.sdk.ListeningTasteEvent
import cp.player.sdk.PlaybackProgressSnapshot
import cp.player.sdk.TasteEventKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.random.Random

/**
 * 云端听歌统计与排行快照（供 [AppModel.cloudListeningFlow] 与听歌报告页共享）。
 */
data class CloudListeningSnapshot(
    val range: String = "month",
    val isLoading: Boolean = false,
    val stats: ListeningStats? = null,
    val fallbackTracks: List<TrackSummary> = emptyList(),
    val unsupported: Boolean = false,
    val error: String? = null,
    val updatedAtMs: Long = 0L,
)

/**
 * 听歌习惯采集、封面/专辑元数据补齐、统计聚合、年度报告与打卡中心控制器（从 [AppModel] 拆出）。
 */
internal class AppInsightsController(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
    private val activeProviderFlow: () -> StateFlow<BackendProvider?>,
    private val sdkSessionChanges: () -> StateFlow<Long>,
    private val activeProviderId: () -> String,
    private val recentTracksSnapshot: () -> List<TrackSummary>,
    private val stringsProvider: () -> CpStrings,
) {
    private val settings: SettingsStorage get() = settingsProvider()
    private val backend: MusicBackend get() = backendProvider()

    private companion object {
        const val MAX_TICK_MS = 2_000L
        const val PROGRESS_HOOK_INTERVAL_MS = 3_000L
        const val SEEK_DETECT_MIN_DELTA_MS = 4_000L
        const val KEY_LISTENING_RECORDING_ENABLED = "insights_recording_enabled"
        const val KEY_LISTENING_INCOGNITO = "insights_incognito"
        const val KEY_LISTENING_MIN_RECORD_SEC = "insights_min_record_sec"
        const val KEY_ANNUAL_PROMPT_MODE = "insights_annual_prompt_mode"
        const val KEY_ANNUAL_PROMPTED_YEAR = "insights_annual_prompted_year"
        const val KEY_ANNUAL_DISMISSED_BANNER_YEAR = "insights_annual_dismissed_banner_year"
        const val KEY_ANNUAL_AI_NOTES_HIDDEN = "insights_annual_ai_notes_hidden"
        const val KEY_ANNUAL_NARRATIVE_LENS = "insights_annual_narrative_lens"
    }

    private val insightsStore: InsightsStore by lazy {
        InsightsStore(InsightsStore.directoryUnder(PlatformSupport.dataDir(backend.platformContext)))
    }

    val scrobbleHub: ScrobbleHub by lazy { ScrobbleHub() }

    private val _listeningRecords = MutableStateFlow<List<PlayRecord>>(emptyList())
    val listeningRecordsFlow: StateFlow<List<PlayRecord>> = _listeningRecords.asStateFlow()

    private val listeningMetaMutex = Mutex()
    private val listeningTrackMetaCache = HashMap<String, InsightsTrackMeta>()
    private val attemptedCoverLookupKeys = HashSet<String>()
    private val brokenCoverUrls = HashSet<String>()
    private val attemptedBrokenRefreshKeys = HashSet<String>()
    private val forceRefreshMediaIds = HashSet<String>()

    @Volatile
    private var listeningMetaSnapshot: Map<String, InsightsTrackMeta> = emptyMap()

    @Volatile
    private var listeningCoverEnricherStarted = false

    private val _coverEnrichTrigger = MutableSharedFlow<Int?>(extraBufferCapacity = 8)

    private val _insightsSummary = MutableStateFlow(InsightsSummary())
    val insightsSummaryFlow: StateFlow<InsightsSummary> = _insightsSummary.asStateFlow()

    private val _dailyInsights = MutableStateFlow<List<DailyAgg>>(emptyList())
    val dailyInsightsFlow: StateFlow<List<DailyAgg>> = _dailyInsights.asStateFlow()

    private val _insightsWriteError = MutableStateFlow<String?>(null)
    val insightsWriteErrorFlow: StateFlow<String?> = _insightsWriteError.asStateFlow()

    private val _cloudListening = MutableStateFlow(CloudListeningSnapshot())
    val cloudListeningFlow: StateFlow<CloudListeningSnapshot> = _cloudListening.asStateFlow()

    fun refreshCloudListeningStats(range: String = _cloudListening.value.range) {
        val normalizedRange = when (range) {
            "week", "month", "year" -> range
            else -> "month"
        }
        if (_cloudListening.value.isLoading && _cloudListening.value.range == normalizedRange) return
        _cloudListening.update {
            it.copy(range = normalizedRange, isLoading = true, error = null, unsupported = false)
        }
        scope.launch(PlatformDispatchers.IO) {
            val source = backend.unifiedSource
            val statsResult = runCatchingExceptCancellation {
                source.getListeningStats(ListeningStatsRequest(normalizedRange))
            }.getOrElse { BackendResult.Error(it.message ?: "unknown error") }

            var unsupported = false
            var error: String? = null
            var stats: ListeningStats? = null
            when (statsResult) {
                is BackendResult.Success -> stats = statsResult.data
                is BackendResult.Unsupported -> unsupported = true
                is BackendResult.Error -> error = statsResult.message
            }

            // 如果当前音源未返回足迹排行，则回退尝试拉取标准 getUserRecords（仅登录态有效）。
            var fallbackTracks: List<TrackSummary> = emptyList()
            if (stats == null || stats.rankTracks.isEmpty()) {
                val uid = activeProviderId().let { cp.player.app.auth.AccountStore.activeUid(it) }
                if (!uid.isNullOrBlank()) {
                    val recType = if (normalizedRange == "week") 1 else 0
                    val recResult = runCatchingExceptCancellation {
                        source.getUserRecords(uid, type = recType, limit = 20)
                    }.getOrNull()
                    if (recResult is BackendResult.Success) {
                        fallbackTracks = recResult.data
                        if (fallbackTracks.isNotEmpty()) {
                            unsupported = false
                            error = null
                        }
                    }
                }
            }

            _cloudListening.value = CloudListeningSnapshot(
                range = normalizedRange,
                isLoading = false,
                stats = stats,
                fallbackTracks = fallbackTracks,
                unsupported = unsupported,
                error = error,
                updatedAtMs = currentTimeMillis(),
            )
        }
    }

    private var listeningRecorderStarted = false

    val listeningRecordingEnabledPref = boolPref(settingsProvider, KEY_LISTENING_RECORDING_ENABLED, default = true)
    val listeningIncognitoPref = boolPref(settingsProvider, KEY_LISTENING_INCOGNITO, default = false)
    val listeningMinRecordSecondsPref = clampedIntPref(settingsProvider, KEY_LISTENING_MIN_RECORD_SEC, default = 5, range = 1..60)

    val annualPromptModePref = StoredPref(
        storage = settingsProvider,
        key = KEY_ANNUAL_PROMPT_MODE,
        decode = { AnnualPromptMode.fromStorage(it) },
        encode = { it.storageKey },
        onChanged = { recomputeAnnualTriggers() },
    )

    private val _annualPromptedYear = MutableStateFlow(settings.getString(KEY_ANNUAL_PROMPTED_YEAR)?.toIntOrNull())
    private val _annualDismissedBannerYear = MutableStateFlow(settings.getString(KEY_ANNUAL_DISMISSED_BANNER_YEAR)?.toIntOrNull())

    private val _availableReportYears = MutableStateFlow<List<Int>>(emptyList())
    val availableReportYearsFlow: StateFlow<List<Int>> = _availableReportYears.asStateFlow()

    private val _annualHomeBannerYear = MutableStateFlow<Int?>(null)
    val annualHomeBannerYearFlow: StateFlow<Int?> = _annualHomeBannerYear.asStateFlow()

    private val _annualPendingPopupYear = MutableStateFlow<Int?>(null)
    val annualPendingPopupYearFlow: StateFlow<Int?> = _annualPendingPopupYear.asStateFlow()

    val annualAiNotesHiddenPref = boolPref(settingsProvider, KEY_ANNUAL_AI_NOTES_HIDDEN, default = false)
    val annualNarrativeLensPref = StoredPref(
        storage = settingsProvider,
        key = KEY_ANNUAL_NARRATIVE_LENS,
        decode = { AnnualNarrativeLens.fromStorage(it) },
        encode = { it.storageKey },
    )

    private class ListeningSession(
        val mediaId: String,
        val rawTrackId: String,
        val name: String,
        var artist: String,
        var album: String?,
        var albumId: String?,
        var coverUrl: String?,
        var artists: List<String>,
        val provider: String,
        val sourceType: String?,
        val sourceId: String?,
        var qualityLabel: String?,
        var playbackSpeed: Float,
        val startedAt: Long,
        var durationMs: Long,
        val startPositionMs: Long,
        val recommendationSource: String?,
        var repeatMode: String,
        var shuffleEnabled: Boolean,
    ) {
        var playedMs: Long = 0L
        var lastTick: Long = startedAt
        var lastPositionMs: Long = startPositionMs
        var maxPositionMs: Long = startPositionMs
        var segmentMask: Int = 0
        var lastFavorite: Boolean = false
        var favoriteObserved: Boolean = false
        var wasPlayingObserved: Boolean = false
        var wasPlaying: Boolean = false
        var wasBuffering: Boolean = false
        var pauseCount: Int = 0
        var pauseMs: Long = 0L
        var bufferingCount: Int = 0
        var bufferingMs: Long = 0L
        var seekCount: Int = 0
        var seekForwardCount: Int = 0
        var seekBackwardCount: Int = 0
        var loopRestartCount: Int = 0
        var likedDuringPlay: Boolean = false
        var unlikedDuringPlay: Boolean = false
        var dislikedDuringPlay: Boolean = false
        var addedToPlaylistDuringPlay: Boolean = false
        var lyricsOpened: Boolean = false
        var volumeSum: Double = 0.0
        var volumeSamples: Int = 0
        var lastProgressEmitMs: Long = 0L
    }

    @Volatile
    private var activeSession: ListeningSession? = null
    private var unsubscribeSessionHooks: (() -> Unit)? = null

    fun todayKey(): String = Insights.dateKeyOf(currentTimeMillis())

    fun recordsSnapshot(): List<PlayRecord> = _listeningRecords.value

    fun triggerCoverEnrich(priorityYear: Int? = null) {
        _coverEnrichTrigger.tryEmit(priorityYear)
    }

    fun startListeningRecorder() {
        if (listeningRecorderStarted) return
        listeningRecorderStarted = true
        scope.launch(PlatformDispatchers.IO) {
            val loaded = runCatching { insightsStore.loadAll().records }.getOrNull()
            if (loaded != null) {
                val localFileExists: (String) -> Boolean = { path -> PlatformSupport.exists(path) }
                val diskMeta = runCatching { insightsStore.loadTrackMetaCache() }.getOrDefault(emptyMap())
                val enriched = listeningMetaMutex.withLock {
                    listeningTrackMetaCache.clear()
                    listeningTrackMetaCache.putAll(diskMeta)
                    val cleanedDirty = ListeningCoverEnricher.sanitizeMetaCache(
                        listeningTrackMetaCache, localFileExists, brokenCoverUrls,
                    )
                    val localMeta = collectListeningLocalMetaLocked(loaded, brokenCoverUrls)
                    val mergedDirty = ListeningCoverEnricher.mergeMeta(
                        listeningTrackMetaCache, localMeta, overwriteCover = true,
                    )
                    val snapshot = listeningTrackMetaCache.toMap()
                    listeningMetaSnapshot = snapshot
                    if (cleanedDirty || mergedDirty) runCatching { insightsStore.saveTrackMetaCache(snapshot) }
                    val stripped = stripInvalidLocalCovers(loaded, localFileExists, brokenCoverUrls)
                    Insights.applyTrackMeta(stripped, snapshot, preferMetaCover = true)
                }
                _listeningRecords.value = enriched
                TasteHookHub.shared.seedFromRecords(enriched)
            }
            if (unsubscribeSessionHooks == null) {
                unsubscribeSessionHooks = TasteHookHub.shared.registerListener(object : TasteHookListener {
                    override fun onTasteEvent(providerId: String?, event: ListeningTasteEvent) {
                        val s = activeSession ?: return
                        if (providerId != null && providerId != s.provider) return
                        if (event.trackId.isNullOrBlank() || event.trackId != s.rawTrackId) return
                        when (event.kind) {
                            TasteEventKind.FAVORITED -> s.likedDuringPlay = true
                            TasteEventKind.UNFAVORITED -> s.unlikedDuringPlay = true
                            TasteEventKind.DISLIKED -> s.dislikedDuringPlay = true
                            TasteEventKind.ADDED_TO_PLAYLIST -> s.addedToPlaylistDuringPlay = true
                            else -> Unit
                        }
                    }
                })
            }
            recomputeInsights()
            startListeningCoverEnricher()
            _coverEnrichTrigger.tryEmit(null)
            runCatching { scrobbleHub.flushPendingQueue() }

            var session: ListeningSession? = null
            try {
                backend.playbackController.state.collect { st ->
                    session = advanceSession(session, st)
                    activeSession = session
                }
            } finally {
                session?.let { closeSession(it, completionReason = "app_exit") }
                activeSession = null
                unsubscribeSessionHooks?.invoke()
                unsubscribeSessionHooks = null
            }
        }
    }

    private fun advanceSession(current: ListeningSession?, st: PlaybackUiState): ListeningSession? {
        val recordingAllowed = listeningRecordingEnabledPref.value && !listeningIncognitoPref.value
        val track = st.currentTrack
        val now = currentTimeMillis()
        if (track == null || !recordingAllowed) {
            current?.let {
                closeSession(
                    it,
                    reachedTail = false,
                    completionReason = if (!recordingAllowed) "recording_disabled" else "stopped",
                )
            }
            return null
        }
        var session = current
        val loopRestarted = session != null &&
            session.mediaId == track.id &&
            st.isPlaying &&
            Insights.detectLoopRestart(session.lastPositionMs, st.positionMs, session.durationMs)

        if (session == null || session.mediaId != track.id || loopRestarted) {
            current?.let {
                val tail = loopRestarted || reachedTailOf(st)
                if (loopRestarted) it.loopRestartCount += 1
                closeSession(
                    it,
                    reachedTail = tail,
                    completionReason = when {
                        loopRestarted -> "loop_restart"
                        tail -> "natural_end"
                        else -> "track_switch"
                    },
                )
            }
            val providerId = providerIdOf(track.id)
            val isLocal = providerId == "local"
            val dur = track.durationMs.takeIf { it > 0 } ?: st.durationMs
            val startPos = st.positionMs.coerceAtLeast(0L)
            val recSource = TasteHookHub.shared.recommendationOriginOf(track.id)
            val artistsList = track.artists.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
            session = ListeningSession(
                mediaId = track.id,
                rawTrackId = CPMediaId.toRawResourceId(track.id),
                name = track.name,
                artist = track.artist,
                album = track.album,
                albumId = track.albumResourceId,
                coverUrl = track.coverUrl,
                artists = artistsList,
                provider = providerId,
                sourceType = normalizeSourceType(st.sourceId, isLocal),
                sourceId = st.sourceId?.take(256),
                qualityLabel = st.sourceQualityLabel?.takeIf { it.isNotBlank() } ?: st.qualityLevel,
                playbackSpeed = st.playbackSpeed.takeIf { it > 0f } ?: 1f,
                startedAt = now,
                durationMs = dur,
                startPositionMs = startPos,
                recommendationSource = recSource,
                repeatMode = st.repeatMode.name,
                shuffleEnabled = st.shuffleEnabled,
            )
            if (loopRestarted) {
                TasteHookHub.shared.emit(
                    providerId = providerId,
                    event = ListeningTasteEvent(
                        kind = TasteEventKind.LOOP_RESTARTED,
                        timestampMs = now,
                        trackId = session.rawTrackId,
                        artist = session.artist,
                        album = session.album,
                        artists = session.artists,
                        durationMs = dur,
                        sourceType = session.sourceType,
                        sourceId = session.sourceId,
                        recommendationSource = recSource,
                        tasteScore = 0.5f,
                    ),
                    rawMediaId = track.id,
                )
            } else {
                TasteHookHub.shared.emit(
                    providerId = providerId,
                    event = ListeningTasteEvent(
                        kind = TasteEventKind.TRACK_STARTED,
                        timestampMs = now,
                        trackId = session.rawTrackId,
                        artist = session.artist,
                        album = session.album,
                        artists = session.artists,
                        positionMs = startPos,
                        durationMs = dur,
                        sourceType = session.sourceType,
                        sourceId = session.sourceId,
                        recommendationSource = recSource,
                    ),
                    rawMediaId = track.id,
                )
            }
            scrobbleHub.onTrackChanged(
                mediaId = track.id,
                title = track.name,
                artist = track.artist,
                album = track.album,
                durationMs = dur,
                isLocal = isLocal,
            )
        } else {
            if (session.coverUrl.isNullOrBlank() && !track.coverUrl.isNullOrBlank()) session.coverUrl = track.coverUrl
            if (session.album.isNullOrBlank() && !track.album.isNullOrBlank()) session.album = track.album
            if (session.albumId.isNullOrBlank() && !track.albumResourceId.isNullOrBlank()) session.albumId = track.albumResourceId
            if (session.artists.isEmpty() && track.artists.isNotEmpty()) {
                session.artists = track.artists.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
            }
            if (session.artist.isBlank() && track.artist.isNotBlank()) session.artist = track.artist
            val latestQuality = st.sourceQualityLabel?.takeIf { it.isNotBlank() } ?: st.qualityLevel
            if (!latestQuality.isNullOrBlank() && latestQuality != session.qualityLabel) {
                session.qualityLabel = latestQuality
                TasteHookHub.shared.emit(
                    providerId = session.provider,
                    event = ListeningTasteEvent(
                        kind = TasteEventKind.QUALITY_CHANGED,
                        timestampMs = now,
                        trackId = session.rawTrackId,
                        qualityLabel = latestQuality,
                    ),
                    rawMediaId = session.mediaId,
                )
            }
            if (st.playbackSpeed > 0f) session.playbackSpeed = st.playbackSpeed
            session.repeatMode = st.repeatMode.name
            session.shuffleEnabled = st.shuffleEnabled
        }

        val elapsedMs = (now - session.lastTick).coerceIn(0L, MAX_TICK_MS)
        if (st.isPlaying) {
            session.playedMs += elapsedMs
            session.volumeSum += st.volume.coerceIn(0f, 1f).toDouble()
            session.volumeSamples += 1
        } else if (session.wasPlayingObserved && elapsedMs > 0L) {
            session.pauseMs += elapsedMs
        }
        if (st.isBuffering && elapsedMs > 0L) {
            session.bufferingMs += elapsedMs
        }

        // 暂停 / 恢复 事件追踪
        if (!session.wasPlayingObserved) {
            session.wasPlayingObserved = true
            session.wasPlaying = st.isPlaying
        } else if (session.wasPlaying != st.isPlaying) {
            session.wasPlaying = st.isPlaying
            if (!st.isPlaying) {
                session.pauseCount += 1
                TasteHookHub.shared.emit(
                    providerId = session.provider,
                    event = ListeningTasteEvent(
                        kind = TasteEventKind.PAUSED,
                        timestampMs = now,
                        trackId = session.rawTrackId,
                        artist = session.artist,
                        positionMs = st.positionMs,
                        durationMs = session.durationMs,
                        playedMs = session.playedMs,
                        pauseCount = session.pauseCount,
                    ),
                    rawMediaId = session.mediaId,
                )
            } else {
                TasteHookHub.shared.emit(
                    providerId = session.provider,
                    event = ListeningTasteEvent(
                        kind = TasteEventKind.RESUMED,
                        timestampMs = now,
                        trackId = session.rawTrackId,
                        artist = session.artist,
                        positionMs = st.positionMs,
                        durationMs = session.durationMs,
                        playedMs = session.playedMs,
                    ),
                    rawMediaId = session.mediaId,
                )
            }
        }

        // 缓冲次数追踪
        if (!session.wasBuffering && st.isBuffering) {
            session.bufferingCount += 1
        }
        session.wasBuffering = st.isBuffering

        // 歌词打开信号追踪
        if (!session.lyricsOpened && (st.lyrics is LyricsState.Success || st.lyricsInfo != null)) {
            session.lyricsOpened = true
            TasteHookHub.shared.emit(
                providerId = session.provider,
                event = ListeningTasteEvent(
                    kind = TasteEventKind.LYRICS_VIEWED,
                    timestampMs = now,
                    trackId = session.rawTrackId,
                    artist = session.artist,
                    positionMs = st.positionMs,
                    durationMs = session.durationMs,
                ),
                rawMediaId = session.mediaId,
            )
        }

        // 进度跳转（前拖跳过 / 后拖重听副歌）检测
        val prevPos = session.lastPositionMs
        val curPos = st.positionMs.coerceAtLeast(0L)
        if (st.durationMs > 0) session.durationMs = st.durationMs
        if (prevPos > 0L && curPos > 0L && !loopRestarted) {
            val deltaPos = curPos - prevPos
            val expectedAdvance = (elapsedMs * session.playbackSpeed).toLong() + 3_000L
            val seekThreshold = maxOf(SEEK_DETECT_MIN_DELTA_MS, expectedAdvance)
            if (deltaPos > seekThreshold) {
                session.seekCount += 1
                session.seekForwardCount += 1
                TasteHookHub.shared.emit(
                    providerId = session.provider,
                    event = ListeningTasteEvent(
                        kind = TasteEventKind.SEEK_FORWARD,
                        timestampMs = now,
                        trackId = session.rawTrackId,
                        artist = session.artist,
                        positionMs = prevPos,
                        targetPositionMs = curPos,
                        durationMs = session.durationMs,
                        seekForwardCount = session.seekForwardCount,
                    ),
                    rawMediaId = session.mediaId,
                )
            } else if (deltaPos < -SEEK_DETECT_MIN_DELTA_MS) {
                session.seekCount += 1
                session.seekBackwardCount += 1
                TasteHookHub.shared.emit(
                    providerId = session.provider,
                    event = ListeningTasteEvent(
                        kind = TasteEventKind.SEEK_BACKWARD,
                        timestampMs = now,
                        trackId = session.rawTrackId,
                        artist = session.artist,
                        positionMs = prevPos,
                        targetPositionMs = curPos,
                        durationMs = session.durationMs,
                        seekBackwardCount = session.seekBackwardCount,
                        tasteScore = 0.25f,
                    ),
                    rawMediaId = session.mediaId,
                )
            }
        }

        session.lastTick = now
        if (st.positionMs > 0) {
            session.lastPositionMs = st.positionMs
            if (st.positionMs > session.maxPositionMs) session.maxPositionMs = st.positionMs
            if (st.isPlaying && session.durationMs > 0L) {
                session.segmentMask = Insights.markSegment(session.segmentMask, st.positionMs, session.durationMs)
            }
        }

        // 节流上报实时播放进度快照供音源按需读取或订阅
        if (session.lastProgressEmitMs == 0L || now - session.lastProgressEmitMs >= PROGRESS_HOOK_INTERVAL_MS) {
            session.lastProgressEmitMs = now
            TasteHookHub.shared.publishProgress(
                providerId = session.provider,
                snapshot = PlaybackProgressSnapshot(
                    trackId = session.rawTrackId,
                    title = session.name,
                    artist = session.artist,
                    album = session.album,
                    isPlaying = st.isPlaying,
                    isBuffering = st.isBuffering,
                    positionMs = session.lastPositionMs,
                    durationMs = session.durationMs,
                    playedMs = session.playedMs,
                    playbackSpeed = session.playbackSpeed,
                    repeatMode = session.repeatMode,
                    shuffleEnabled = session.shuffleEnabled,
                    sourceType = session.sourceType,
                    sourceId = session.sourceId,
                    qualityLabel = session.qualityLabel,
                    volume = st.volume.coerceIn(0f, 1f),
                    isFavorite = st.isFavorite,
                    updatedAtMs = now,
                ),
            )
            TasteHookHub.shared.emit(
                providerId = session.provider,
                event = ListeningTasteEvent(
                    kind = TasteEventKind.PROGRESS_TICK,
                    timestampMs = now,
                    trackId = session.rawTrackId,
                    artist = session.artist,
                    positionMs = session.lastPositionMs,
                    durationMs = session.durationMs,
                    playedMs = session.playedMs,
                    coverageRatio = Insights.computeCoverageRatio(session.maxPositionMs, session.durationMs),
                    sourceType = session.sourceType,
                    sourceId = session.sourceId,
                    recommendationSource = session.recommendationSource,
                ),
                rawMediaId = session.mediaId,
            )
        }

        scrobbleHub.onPlaybackProgress(st.isPlaying, st.positionMs, session.durationMs)
        if (!session.favoriteObserved) {
            session.favoriteObserved = true
            session.lastFavorite = st.isFavorite
        } else if (session.lastFavorite != st.isFavorite) {
            session.lastFavorite = st.isFavorite
            if (st.isFavorite) session.likedDuringPlay = true else session.unlikedDuringPlay = true
            TasteHookHub.shared.emit(
                providerId = session.provider,
                event = ListeningTasteEvent(
                    kind = if (st.isFavorite) TasteEventKind.FAVORITED else TasteEventKind.UNFAVORITED,
                    timestampMs = now,
                    trackId = session.rawTrackId,
                    artist = session.artist,
                    album = session.album,
                    durationMs = session.durationMs,
                    playedMs = session.playedMs,
                    recommendationSource = session.recommendationSource,
                    tasteScore = if (st.isFavorite) 0.9f else -0.6f,
                ),
                rawMediaId = session.mediaId,
            )
            scrobbleHub.onFavoriteChanged(
                track = ScrobbleTrack(
                    title = track.name,
                    artist = track.artist,
                    album = track.album,
                    durationSec = (session.durationMs / 1000L).toInt(),
                    timestampSec = session.startedAt / 1000L,
                    mediaId = track.id,
                    isLocal = session.provider == "local",
                ),
                isFavorite = st.isFavorite,
            )
        }
        return session
    }

    private fun reachedTailOf(st: PlaybackUiState): Boolean =
        st.durationMs > 0 && st.positionMs >= st.durationMs - 1_000L

    private fun providerIdOf(mediaId: String): String =
        runCatching { CPMediaId.parse(mediaId).providerId }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: activeProviderId()

    private fun normalizeSourceType(sourceId: String?, isLocal: Boolean): String {
        if (isLocal) return "local"
        val raw = sourceId?.trim().orEmpty()
        return when {
            raw.startsWith("personal_fm") -> "personal_fm"
            raw.startsWith("daily") || raw.contains("daily") -> "daily"
            raw.startsWith("playlist") -> "playlist"
            raw.startsWith("album") -> "album"
            raw.startsWith("search") -> "search"
            raw.startsWith("listen_together") -> "listen_together"
            raw.isNotEmpty() -> raw.substringBefore(':')
            else -> "library"
        }
    }

    private fun closeSession(
        session: ListeningSession,
        reachedTail: Boolean = false,
        completionReason: String = if (reachedTail) "natural_end" else "track_switch",
    ) {
        scrobbleHub.onTrackEnded(reachedEnd = reachedTail)
        val now = currentTimeMillis()
        val (completed, skipped) = Insights.classify(session.playedMs, session.durationMs, reachedTail)
        val bitmapCoverage = Insights.coverageFromBitmap(session.segmentMask)
        val positionCoverage = Insights.computeCoverageRatio(session.maxPositionMs, session.durationMs)
        val coverage = maxOf(bitmapCoverage, positionCoverage)
        val bitmapHex = Insights.formatSegmentBitmap(session.segmentMask)
        val avgVol = if (session.volumeSamples > 0) {
            (session.volumeSum / session.volumeSamples).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
        val effectiveMs = (session.playedMs * session.playbackSpeed).toLong().coerceAtLeast(0L)

        // 即使短于本地历史落盘阈值，也向音源/推荐钩子发送跳过信号，便于及时调整推荐。
        val isShortSkip = !completed && session.playedMs in 500L until (listeningMinRecordSecondsPref.value * 1000L).coerceAtLeast(1_000L)
        if (completed) {
            TasteHookHub.shared.emit(
                providerId = session.provider,
                event = ListeningTasteEvent(
                    kind = TasteEventKind.TRACK_COMPLETED,
                    timestampMs = now,
                    trackId = session.rawTrackId,
                    artist = session.artist,
                    album = session.album,
                    artists = session.artists,
                    positionMs = session.lastPositionMs,
                    durationMs = session.durationMs,
                    playedMs = session.playedMs,
                    coverageRatio = coverage,
                    sourceType = session.sourceType,
                    sourceId = session.sourceId,
                    recommendationSource = session.recommendationSource,
                    completionReason = completionReason,
                    tasteScore = 0.6f,
                    segmentBitmap = bitmapHex,
                ),
                rawMediaId = session.mediaId,
            )
        } else if (skipped || isShortSkip) {
            TasteHookHub.shared.emit(
                providerId = session.provider,
                event = ListeningTasteEvent(
                    kind = TasteEventKind.TRACK_SKIPPED,
                    timestampMs = now,
                    trackId = session.rawTrackId,
                    artist = session.artist,
                    album = session.album,
                    artists = session.artists,
                    positionMs = session.lastPositionMs,
                    durationMs = session.durationMs,
                    playedMs = session.playedMs,
                    coverageRatio = coverage,
                    sourceType = session.sourceType,
                    sourceId = session.sourceId,
                    recommendationSource = session.recommendationSource,
                    completionReason = completionReason,
                    tasteScore = -0.5f,
                    segmentBitmap = bitmapHex,
                ),
                rawMediaId = session.mediaId,
            )
        }

        val minMs = (listeningMinRecordSecondsPref.value * 1000L).coerceAtLeast(1_000L)
        if (session.playedMs < minMs) return

        val rawRecord = PlayRecord(
            id = "${session.startedAt}-${Random.nextInt(0, Int.MAX_VALUE)}",
            mediaId = session.mediaId,
            name = session.name,
            artist = session.artist,
            provider = session.provider,
            startedAt = session.startedAt,
            playedMs = session.playedMs,
            durationMs = session.durationMs,
            completed = completed,
            skipped = skipped,
            deviceId = InstallIdentity.getOrCreate(settings),
            album = session.album,
            albumId = session.albumId,
            coverUrl = session.coverUrl,
            artists = session.artists,
            sourceType = session.sourceType,
            qualityLabel = session.qualityLabel,
            playbackSpeed = session.playbackSpeed,
            endedAt = now,
            schemaVersion = PLAY_RECORD_SCHEMA_VERSION,
            sourceId = session.sourceId,
            startPositionMs = session.startPositionMs,
            endPositionMs = session.lastPositionMs,
            maxPositionMs = session.maxPositionMs,
            coverageRatio = coverage,
            pauseCount = session.pauseCount,
            pauseMs = session.pauseMs,
            bufferingCount = session.bufferingCount,
            bufferingMs = session.bufferingMs,
            seekCount = session.seekCount,
            seekForwardCount = session.seekForwardCount,
            seekBackwardCount = session.seekBackwardCount,
            loopRestartCount = session.loopRestartCount,
            wasNaturalEnd = reachedTail,
            completionReason = completionReason,
            repeatMode = session.repeatMode,
            shuffleEnabled = session.shuffleEnabled,
            likedDuringPlay = session.likedDuringPlay,
            unlikedDuringPlay = session.unlikedDuringPlay,
            dislikedDuringPlay = session.dislikedDuringPlay,
            addedToPlaylistDuringPlay = session.addedToPlaylistDuringPlay,
            lyricsOpened = session.lyricsOpened,
            volumeAvg = avgVol,
            effectivePlayedMs = effectiveMs,
            recommendationSource = session.recommendationSource,
            segmentBitmap = bitmapHex,
        )
        TasteHookHub.shared.emit(
            providerId = session.provider,
            event = ListeningTasteEvent(
                kind = TasteEventKind.TRACK_ENDED,
                timestampMs = now,
                trackId = session.rawTrackId,
                artist = session.artist,
                album = session.album,
                artists = session.artists,
                positionMs = session.lastPositionMs,
                durationMs = session.durationMs,
                playedMs = session.playedMs,
                coverageRatio = coverage,
                sourceType = session.sourceType,
                sourceId = session.sourceId,
                recommendationSource = session.recommendationSource,
                qualityLabel = session.qualityLabel,
                pauseCount = session.pauseCount,
                seekForwardCount = session.seekForwardCount,
                seekBackwardCount = session.seekBackwardCount,
                loopRestartCount = session.loopRestartCount,
                completionReason = completionReason,
                tasteScore = Insights.tasteScoreOf(rawRecord),
                segmentBitmap = bitmapHex,
            ),
            rawMediaId = session.mediaId,
        )
        val cachedMeta = listeningMetaSnapshot[rawRecord.mediaId]
        val record = if (cachedMeta != null) Insights.applyTrackMeta(rawRecord, cachedMeta) else rawRecord
        val written = runCatching { insightsStore.append(record) }.getOrDefault(false)
        _insightsWriteError.value = if (written) null else "听歌记录写入失败，这次收听可能没有计入统计"
        _listeningRecords.update { it + record }
        recomputeInsights()
        if (Insights.extractTrackMeta(record) != null || record.coverUrl.isNullOrBlank()) {
            _coverEnrichTrigger.tryEmit(null)
        }
    }

    fun ensureListeningCoversEnriched(priorityYear: Int? = null) {
        startListeningCoverEnricher()
        _coverEnrichTrigger.tryEmit(priorityYear)
    }

    fun reportBrokenListeningCover(mediaId: String?, failedCoverUrl: String?) {
        val url = failedCoverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return
        startListeningCoverEnricher()
        scope.launch(PlatformDispatchers.IO) {
            val localFileExists: (String) -> Boolean = { path -> PlatformSupport.exists(path) }
            val currentRecords = _listeningRecords.value
            val isDeadLocalFile = url.startsWith("file:", ignoreCase = true) &&
                !ListeningCoverEnricher.isLocalFileUriValid(url, localFileExists)

            val shouldTrigger = listeningMetaMutex.withLock {
                brokenCoverUrls.add(url)
                val targetIds = buildSet {
                    mediaId?.takeIf { it.isNotBlank() }?.let(::add)
                    listeningTrackMetaCache.forEach { (id, meta) -> if (meta.coverUrl == url) add(id) }
                    currentRecords.forEach { rec -> if (rec.coverUrl == url) add(rec.mediaId) }
                }
                val newTargets = targetIds.filter { recId -> attemptedBrokenRefreshKeys.add("$recId|$url") }
                if (isDeadLocalFile) {
                    val dirty = ListeningCoverEnricher.sanitizeMetaCache(
                        listeningTrackMetaCache, localFileExists, brokenCoverUrls,
                    )
                    if (dirty) {
                        val snap = listeningTrackMetaCache.toMap()
                        listeningMetaSnapshot = snap
                        runCatching { insightsStore.saveTrackMetaCache(snap) }
                    }
                }
                if (newTargets.isNotEmpty()) {
                    val rawTargets = newTargets.map { CPMediaId.toRawResourceId(it) }.toSet()
                    attemptedCoverLookupKeys.removeAll { key ->
                        val qid = key.substringAfter(':', "").substringAfter(':', "")
                        qid in newTargets || CPMediaId.toRawResourceId(qid) in rawTargets
                    }
                    forceRefreshMediaIds.addAll(newTargets)
                    true
                } else {
                    false
                }
            }

            if (isDeadLocalFile) {
                var updated = false
                _listeningRecords.update { list ->
                    val stripped = stripInvalidLocalCovers(list, localFileExists, setOf(url))
                    if (stripped !== list) updated = true
                    stripped
                }
                if (updated) recomputeInsights()
            }
            if (shouldTrigger) _coverEnrichTrigger.tryEmit(null)
        }
    }

    private fun startListeningCoverEnricher() {
        if (listeningCoverEnricherStarted) return
        listeningCoverEnricherStarted = true
        scope.launch(PlatformDispatchers.IO) {
            merge(
                activeProviderFlow().map { null as Int? },
                sdkSessionChanges().map { null as Int? },
                _coverEnrichTrigger,
            ).collectLatest { priorityYear ->
                runCatchingExceptCancellation { enrichListeningCoversPass(priorityYear) }
            }
        }
        scope.launch(PlatformDispatchers.IO) {
            val localFlow = runCatching { backend.localMedia.items().drop(1).map { Unit } }.getOrElse { emptyFlow() }
            val downloadFlow = runCatching { backend.downloadManager.tasksFlow.drop(1).map { Unit } }.getOrElse { emptyFlow() }
            merge(localFlow, downloadFlow).collectLatest {
                delay(1_200L)
                _coverEnrichTrigger.tryEmit(null)
            }
        }
    }

    private fun stripInvalidLocalCovers(
        records: List<PlayRecord>,
        localFileExists: (String) -> Boolean,
        brokenUrls: Set<String>,
    ): List<PlayRecord> {
        if (records.isEmpty()) return records
        var changed = false
        val updated = records.map { r ->
            val cover = r.coverUrl
            val shouldStrip = !cover.isNullOrBlank() && (
                (cover.startsWith("file:", ignoreCase = true) && !ListeningCoverEnricher.isLocalFileUriValid(cover, localFileExists)) ||
                    (cover in brokenUrls && listeningMetaSnapshot[r.mediaId]?.coverUrl == null)
                )
            if (shouldStrip) {
                changed = true
                r.copy(coverUrl = null)
            } else {
                r
            }
        }
        return if (changed) updated else records
    }

    private fun collectListeningLocalMetaLocked(
        records: List<PlayRecord>,
        brokenUrls: Set<String> = emptySet(),
    ): Map<String, InsightsTrackMeta> = ListeningCoverEnricher.collectLocalMeta(
        records = records,
        recentTracks = recentTracksSnapshot(),
        localItems = runCatching { backend.localMedia.items().value }.getOrDefault(emptyList()),
        downloads = runCatching { backend.downloadManager.tasksFlow.value }.getOrDefault(emptyList()),
        localFileExists = { path -> PlatformSupport.exists(path) },
        brokenCoverUrls = brokenUrls,
    )

    private suspend fun enrichListeningCoversPass(priorityYear: Int?) {
        val currentRecords = _listeningRecords.value
        if (currentRecords.isEmpty()) return
        val localFileExists: (String) -> Boolean = { path -> PlatformSupport.exists(path) }

        val (localSnapshot, brokenSnapshot, forceSnapshot) = listeningMetaMutex.withLock {
            if (listeningTrackMetaCache.isEmpty()) {
                listeningTrackMetaCache.putAll(runCatching { insightsStore.loadTrackMetaCache() }.getOrDefault(emptyMap()))
            }
            val cleanedDirty = ListeningCoverEnricher.sanitizeMetaCache(listeningTrackMetaCache, localFileExists, brokenCoverUrls)
            val localMeta = collectListeningLocalMetaLocked(currentRecords, brokenCoverUrls)
            val mergedDirty = ListeningCoverEnricher.mergeMeta(listeningTrackMetaCache, localMeta, overwriteCover = true)
            val snap = listeningTrackMetaCache.toMap()
            listeningMetaSnapshot = snap
            if (cleanedDirty || mergedDirty) runCatching { insightsStore.saveTrackMetaCache(snap) }
            Triple(snap, brokenCoverUrls.toHashSet(), forceRefreshMediaIds.toHashSet())
        }
        var appliedAny = false
        _listeningRecords.update { list ->
            val stripped = stripInvalidLocalCovers(list, localFileExists, brokenSnapshot)
            val next = Insights.applyTrackMeta(stripped, localSnapshot, preferMetaCover = true)
            if (next !== list) appliedAny = true
            next
        }
        if (appliedAny) recomputeInsights()

        val providerId = activeProviderId().takeIf { it.isNotBlank() && it != "local" } ?: return
        val sessionRev = sdkSessionChanges().value
        val sessionPrefix = "$providerId:$sessionRev:"
        val attemptedForSession = listeningMetaMutex.withLock {
            attemptedCoverLookupKeys.asSequence()
                .filter { it.startsWith(sessionPrefix) }
                .map { it.removePrefix(sessionPrefix) }
                .toHashSet()
        }

        val targets = ListeningCoverEnricher.planRemoteLookupTargets(
            records = _listeningRecords.value,
            activeProviderId = providerId,
            priorityYear = priorityYear ?: defaultAnnualReportYear(),
            alreadyAttemptedQueryIds = attemptedForSession,
            localFileExists = localFileExists,
            brokenCoverUrls = brokenSnapshot,
            forceRefreshMediaIds = forceSnapshot,
        )
        if (targets.isEmpty()) return

        var cacheDirty = false
        try {
            for (batch in targets.chunked(ListeningCoverEnricher.FETCH_BATCH_SIZE)) {
                currentCoroutineContext().ensureActive()
                if (activeProviderId() != providerId || sdkSessionChanges().value != sessionRev) break
                val result = runCatchingExceptCancellation {
                    backend.unifiedSource.getTrackOutcomes(batch.map { it.queryMediaId })
                }.getOrNull() ?: continue
                when (result) {
                    is BackendResult.Success -> {
                        val outcomes = result.data
                        val resolved = ListeningCoverEnricher.mapFetchedTracksToRecordMeta(
                            targets = batch,
                            tracks = outcomes.mapNotNull { it.track },
                            activeProviderId = providerId,
                            brokenCoverUrls = brokenSnapshot,
                        )
                        val terminalQueryIds = outcomes
                            .filter { o ->
                                o.track != null ||
                                    o.error == FailureCategory.NOT_FOUND ||
                                    o.error == FailureCategory.UNSUPPORTED ||
                                    o.error == "InvalidId"
                            }
                            .mapTo(HashSet()) { it.mediaId }
                        val snapshot = listeningMetaMutex.withLock {
                            terminalQueryIds.forEach { qid -> attemptedCoverLookupKeys.add("$sessionPrefix$qid") }
                            batch.forEach { t ->
                                if (t.queryMediaId in terminalQueryIds || t.recordMediaIds.any { it in resolved }) {
                                    forceRefreshMediaIds.removeAll(t.recordMediaIds.toSet())
                                }
                            }
                            if (ListeningCoverEnricher.mergeMeta(listeningTrackMetaCache, resolved, overwriteCover = true)) {
                                cacheDirty = true
                            }
                            listeningTrackMetaCache.toMap().also { listeningMetaSnapshot = it }
                        }
                        if (resolved.isNotEmpty()) {
                            var updated = false
                            _listeningRecords.update { list ->
                                val next = Insights.applyTrackMeta(list, snapshot, preferMetaCover = true)
                                if (next !== list) updated = true
                                next
                            }
                            if (updated) recomputeInsights()
                        }
                    }
                    is BackendResult.Unsupported -> listeningMetaMutex.withLock {
                        batch.forEach { attemptedCoverLookupKeys.add("$sessionPrefix${it.queryMediaId}") }
                    }
                    is BackendResult.Error -> Unit
                }
            }
        } finally {
            if (cacheDirty) {
                withContext(NonCancellable) {
                    val finalSnapshot = listeningMetaMutex.withLock { listeningTrackMetaCache.toMap() }
                    runCatching { insightsStore.saveTrackMetaCache(finalSnapshot) }
                }
            }
        }
    }

    private fun recomputeInsights() {
        val records = _listeningRecords.value
        _dailyInsights.value = Insights.aggregate(records)
        _insightsSummary.value = Insights.summarize(records, todayKey())
        _availableReportYears.value = Insights.availableYears(records)
        recomputeAnnualTriggers()
    }

    fun recomputeAnnualTriggers() {
        val now = currentTimeMillis()
        val dt = localDateTimeOf(now)
        val report = annualReportFor(AnnualReportEngine.targetReportYear(dt.year, dt.month, dt.day))
        val (showBanner, showPopup) = AnnualReportEngine.evaluateTrigger(
            mode = annualPromptModePref.value,
            nowMillis = now,
            report = report,
            promptedYear = _annualPromptedYear.value,
            dismissedBannerYear = _annualDismissedBannerYear.value,
        )
        _annualHomeBannerYear.value = if (showBanner) report.year else null
        _annualPendingPopupYear.value = if (showPopup) report.year else null
        if (report.hasEnoughData && (showBanner || showPopup)) {
            val lang = if (stringsProvider().insights === InsightStringsEn) "en" else "zh"
            AnnualAiNarrativeService.shared.prewarmIfEligible(
                report = report,
                language = lang,
                lens = annualNarrativeLensPref.value,
            )
        }
    }

    fun annualReportFor(year: Int): AnnualReportData =
        AnnualReportEngine.generate(_listeningRecords.value, year)

    fun defaultAnnualReportYear(): Int {
        val dt = localDateTimeOf(currentTimeMillis())
        val target = AnnualReportEngine.targetReportYear(dt.year, dt.month, dt.day)
        val years = _availableReportYears.value
        return when {
            target in years -> target
            years.isNotEmpty() -> years.first()
            else -> target
        }
    }

    fun markAnnualPrompted(year: Int) {
        settings.putString(KEY_ANNUAL_PROMPTED_YEAR, year.toString())
        _annualPromptedYear.value = year
        recomputeAnnualTriggers()
    }

    fun dismissAnnualBanner(year: Int) {
        settings.putString(KEY_ANNUAL_DISMISSED_BANNER_YEAR, year.toString())
        _annualDismissedBannerYear.value = year
        recomputeAnnualTriggers()
    }

    fun resetAnnualPromptTiming() {
        settings.remove(KEY_ANNUAL_PROMPTED_YEAR)
        settings.remove(KEY_ANNUAL_DISMISSED_BANNER_YEAR)
        _annualPromptedYear.value = null
        _annualDismissedBannerYear.value = null
        recomputeAnnualTriggers()
    }

    fun exportListeningRecordsJsonl(): String = insightsStore.exportJsonLines(_listeningRecords.value)

    fun appendSyncedRecords(
        records: List<PlayRecord>,
        sorted: Boolean = false,
        errorOnPartial: String? = null,
    ): Int {
        if (records.isEmpty()) return 0
        val enriched = Insights.applyTrackMeta(records, listeningMetaSnapshot)
        var ok = 0
        enriched.forEach { r -> if (runCatching { insightsStore.append(r) }.getOrDefault(false)) ok++ }
        if (errorOnPartial != null) {
            _insightsWriteError.value = if (ok == enriched.size) null else errorOnPartial
        }
        _listeningRecords.update { current ->
            val merged = current + enriched
            if (sorted) merged.sortedBy { it.startedAt } else merged
        }
        recomputeInsights()
        _coverEnrichTrigger.tryEmit(null)
        return ok
    }

    fun importListeningRecordsJsonl(content: String): Pair<Int, Int> {
        val parsed = insightsStore.parseJsonLines(content)
        val valid = SyncMerge.sanitize(parsed.records, currentTimeMillis())
        val missing = SyncMerge.missing(_listeningRecords.value, valid)
        if (missing.isEmpty()) return 0 to parsed.skippedLines
        val enriched = Insights.applyTrackMeta(missing, listeningMetaSnapshot)
        val written = runCatching { insightsStore.appendAll(enriched) }.getOrDefault(0)
        _listeningRecords.update { (it + enriched).sortedBy { r -> r.startedAt } }
        recomputeInsights()
        _coverEnrichTrigger.tryEmit(null)
        return written to parsed.skippedLines
    }

    fun clearListeningYear(year: Int): Boolean {
        _listeningRecords.update { list -> list.filterNot { Insights.yearOf(it.startedAt) == year } }
        recomputeInsights()
        return runCatching { insightsStore.clearYear(year) }.getOrDefault(false)
    }

    fun clearListeningRecords(): Boolean {
        listeningMetaSnapshot = emptyMap()
        scope.launch(PlatformDispatchers.IO) {
            listeningMetaMutex.withLock {
                listeningTrackMetaCache.clear()
                attemptedCoverLookupKeys.clear()
                brokenCoverUrls.clear()
                attemptedBrokenRefreshKeys.clear()
                forceRefreshMediaIds.clear()
            }
        }
        _listeningRecords.value = emptyList()
        recomputeInsights()
        return runCatching { insightsStore.clear() }.getOrDefault(false)
    }
}
