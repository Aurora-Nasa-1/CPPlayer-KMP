package cp.player.core.playback

import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AiKaraokeAlignmentService
import cp.player.core.ai.AiLyricsTranslationService
import cp.player.core.ai.AiLyricsTranslator
import cp.player.core.lyrics.KaraokeVocalEndService
import cp.player.core.api.AmllTtmlClient
import cp.player.core.api.LyricsSourceMode
import cp.player.core.BackendResult
import cp.player.core.monitor.AppLog
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.playback.smartmix.SmartMixPlan
import cp.player.core.playback.smartmix.SmartMixService
import cp.player.core.playback.smartmix.SongMoodHint
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * [PlaybackController] 的平台无关实现。
 *
 * 核心编排职责：
 * 1. 组合与协调队列管理（[PlaybackQueueManager]）、媒体加载（[PlaybackMediaLoader]）、
 *    歌词装配（[PlaybackLyricsLoader]）、淡入淡出（[PlaybackFadeController]）、
 *    收藏管理（[PlaybackFavoritesManager]）、听歌打卡（[PlaybackScrobbler]）及持久化（[PlaybackSessionStore]）。
 * 2. 观察 [PlatformPlayer] 的播放状态、位置、时长并折入 [PlaybackUiState]。
 * 3. 对外投放歌词帧（[lyricPusher]）。
 */
class PlaybackControllerImpl(
    private val platform: PlatformPlayer,
    private val source: UnifiedMusicSource,
    private val scope: CoroutineScope,
    private val streamLocalizer: StreamLocalizer = NoOpStreamLocalizer,
    private val amllClient: AmllTtmlClient? = null,
    private val lyricsSourceMode: () -> LyricsSourceMode = { LyricsSourceMode.AMLL_FIRST },
    private val playbackModeSettings: SettingsStorage? = null,
    private val lyricsPluginService: cp.player.core.lyricsplugin.LyricsPluginService? = null,
    private val lyricsSourceRegistry: cp.player.core.lyrics.LyricsSourceRegistry? = null,
    private val fadeSettings: SettingsStorage? = null,
    private val lyricPusher: cp.player.core.lyricpush.LyricPusher? = null,
    private val cacheNamespace: () -> String = { "" },
    private val cacheNamespaceForProvider: ((providerId: String) -> String)? = null,
    private val downloadedFileResolver: (mediaId: String) -> String? = { null },
    private val downloadedTrackResolver: (mediaId: String) -> TrackSummary? = { null },
    private val aiKaraokeAlignmentService: AiKaraokeAlignmentService? = null,
    private val aiLyricsTranslationService: AiLyricsTranslationService? = null,
    private val karaokeVocalEndService: KaraokeVocalEndService? = null,
    private val smartMixService: SmartMixService? = null,
) : PlaybackController {

    private val _state = MutableStateFlow(PlaybackUiState())
    override val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _smartMixPlan = MutableStateFlow<SmartMixPlan?>(null)
    override val smartMixPlan: StateFlow<SmartMixPlan?> = _smartMixPlan.asStateFlow()

    override val seekFailures: kotlinx.coroutines.flow.SharedFlow<SeekFailure>
        get() = platform.seekFailures

    private val navMutex = Mutex()
    @Volatile private var navigationSeq = 0

    // ============ 协同组件 ============

    private val sessionStore = PlaybackSessionStore(playbackModeSettings, scope)

    private val lyricsLoader = PlaybackLyricsLoader(
        source = source,
        amllClient = amllClient,
        lyricsSourceMode = lyricsSourceMode,
        lyricsPluginService = lyricsPluginService,
        lyricsSourceRegistry = lyricsSourceRegistry,
        downloadedFileResolver = downloadedFileResolver,
    )

    private val favoritesManager = PlaybackFavoritesManager(source, scope) { isFav ->
        updateState { it.copy(isFavorite = isFav) }
    }

    private val scrobbler = PlaybackScrobbler(source, scope) {
        persistSession()
    }

    private val fadeController = PlaybackFadeController(platform, scope, fadeSettings)

    private val queueManager = PlaybackQueueManager(
        source = source,
        scope = scope,
        downloadedTrackResolver = downloadedTrackResolver,
    )

    private val mediaLoader = PlaybackMediaLoader(
        platform = platform,
        source = source,
        streamLocalizer = streamLocalizer,
        lyricsLoader = lyricsLoader,
        fadeController = fadeController,
        favoritesManager = favoritesManager,
        scrobbler = scrobbler,
        playbackModeSettings = playbackModeSettings,
        cacheNamespace = cacheNamespace,
        cacheNamespaceForProvider = cacheNamespaceForProvider,
        downloadedFileResolver = downloadedFileResolver,
        downloadedTrackResolver = downloadedTrackResolver,
        scope = scope,
        getCurrentEntry = { queueManager.currentEntry },
        getCurrentIndex = { queueManager.currentIndex },
        getSourceId = { queueManager.sourceId },
        getNextIndex = { autoAdvance -> navMutex.withLock { queueManager.computeNext(autoAdvance) } },
        getEntryAt = { idx -> queueManager.getEntry(idx) },
        resolveEntry = { idx -> resolveEntry(idx) },
        getState = { _state.value },
        updateState = { transform -> updateState(transform) },
        refreshLyrics = { refreshLyrics() },
        persistSession = { persistSession() },
    )

    private var lyricsJob: Job? = null
    private var aiLyricsJob: Job? = null
    private var aiTranslationJob: Job? = null
    private var karaokeVocalEndJob: Job? = null
    private var smartMixJob: Job? = null
    @Volatile private var lyricsMediaId: String? = null

    // ============ 收藏状态 ============

    override val likedIds: StateFlow<Set<String>>
        get() = favoritesManager.likedIds

    // ============ 睡眠定时 ============

    private var sleepTimerJob: Job? = null
    private var sleepAfterTrack = false

    init {
        restorePlaybackModes()
        observePlatform()
        restoreLastSession()
        observeForLyricPush()
        observeAiKaraokeConfig()
        observeAiTranslationConfig()
    }

    private fun observeAiKaraokeConfig() {
        if (aiKaraokeAlignmentService == null) return
        AiConfigManager.instance.configFlow
            .map {
                AiKaraokeTriggerKey(
                    enabled = it.enabled,
                    karaokeEnabled = it.karaokeAlignmentEnabled,
                    model = it.karaokeAlignmentModel.ifBlank { it.model },
                    skipExisting = it.karaokeAlignmentSkipExistingWordLevel,
                    hasCreds = it.hasValidCredentials(),
                )
            }
            .distinctUntilChanged()
            .drop(1)
            .onEach { refreshLyrics() }
            .launchIn(scope)
    }

    private fun observeAiTranslationConfig() {
        if (aiLyricsTranslationService == null) return
        AiConfigManager.instance.configFlow
            .map {
                AiTranslationTriggerKey(
                    enabled = it.enabled,
                    translationEnabled = it.lyricsTranslationEnabled,
                    autoTranslate = it.lyricsTranslationAutoTranslate,
                    targetLanguage = it.lyricsTranslationTargetLanguage,
                    model = it.lyricsTranslationModel.ifBlank { it.model },
                    skipExisting = it.lyricsTranslationSkipExisting,
                    hasCreds = it.hasValidCredentials(),
                )
            }
            .distinctUntilChanged()
            .drop(1)
            .onEach { key ->
                if (key.enabled && key.translationEnabled && key.autoTranslate && key.hasCreds) {
                    val entry = queueManager.currentEntry ?: return@onEach
                    val currentSuccess = _state.value.lyrics as? LyricsState.Success ?: return@onEach
                    if (lyricsMediaId == entry.mediaId && currentSuccess.lines.isNotEmpty()) {
                        launchAutoLyricsTranslation(entry.mediaId, entry.summary, currentSuccess.lines)
                    }
                }
            }
            .launchIn(scope)
    }

    private data class AiKaraokeTriggerKey(
        val enabled: Boolean,
        val karaokeEnabled: Boolean,
        val model: String,
        val skipExisting: Boolean,
        val hasCreds: Boolean,
    )

    private data class AiTranslationTriggerKey(
        val enabled: Boolean,
        val translationEnabled: Boolean,
        val autoTranslate: Boolean,
        val targetLanguage: String,
        val model: String,
        val skipExisting: Boolean,
        val hasCreds: Boolean,
    )

    // ============ 歌词对外投放 ============

    private fun observeForLyricPush() {
        val pusher = lyricPusher ?: return
        var cachedSummary: cp.player.core.music.TrackSummary? = null
        var cachedSourceId: String? = null
        var cachedPushTrack: cp.player.core.lyricpush.LyricPushTrack? = null
        var lastLyrics: List<SyncedLyricLine>? = null
        var lastLineIndex = Int.MIN_VALUE
        var lastPositionMs = Long.MIN_VALUE
        var lastDurationMs = Long.MIN_VALUE
        var lastPlaying: Boolean? = null

        _state
            .onEach { snapshot ->
                val summary = snapshot.currentTrack
                if (summary !== cachedSummary || snapshot.sourceId != cachedSourceId) {
                    cachedSummary = summary
                    cachedSourceId = snapshot.sourceId
                    cachedPushTrack = summary?.let {
                        cp.player.core.lyricpush.LyricPushTrack(
                            id = it.id,
                            title = it.name,
                            artist = it.artist,
                            album = it.album.orEmpty(),
                            durationMs = it.durationMs,
                            sourceId = snapshot.sourceId,
                        )
                    }
                }
                val lyrics = (snapshot.lyrics as? LyricsState.Success)?.lines ?: emptyList()
                // 队列/收藏/缓冲等无关状态变动、或暂停静止帧不再重复分配 LyricPushFrame。
                if (lyrics === lastLyrics &&
                    snapshot.activeLyricIndex == lastLineIndex &&
                    snapshot.positionMs == lastPositionMs &&
                    snapshot.durationMs == lastDurationMs &&
                    snapshot.isPlaying == lastPlaying &&
                    cachedPushTrack != null
                ) {
                    return@onEach
                }
                lastLyrics = lyrics
                lastLineIndex = snapshot.activeLyricIndex
                lastPositionMs = snapshot.positionMs
                lastDurationMs = snapshot.durationMs
                lastPlaying = snapshot.isPlaying

                runCatching {
                    pusher.onFrame(
                        cp.player.core.lyricpush.LyricPushFrame(
                            track = cachedPushTrack,
                            lines = lyrics,
                            lineIndex = snapshot.activeLyricIndex,
                            positionMs = snapshot.positionMs,
                            durationMs = snapshot.durationMs,
                            isPlaying = snapshot.isPlaying,
                        ),
                    )
                }
            }
            .launchIn(scope)
    }

    // ============ 播放模式与会话持久化 ============

    private fun restorePlaybackModes() {
        val (persistedRepeat, persistedShuffle) = sessionStore.restorePlaybackModes()
        queueManager.setModes(persistedRepeat, persistedShuffle)
        persistedRepeat?.let { repeat ->
            updateState { it.copy(repeatMode = repeat) }
        }
        persistedShuffle?.let { shuffle ->
            updateState { it.copy(shuffleEnabled = shuffle) }
        }
    }

    private fun persistPlaybackModes() {
        sessionStore.persistPlaybackModes(queueManager.repeatMode, queueManager.shuffleEnabled)
    }

    private fun currentSessionSnapshot(): PlaybackSessionStore.Session? {
        val idx = queueManager.currentIndex
        if (idx !in 0 until queueManager.size) return null
        return PlaybackSessionStore.Session(
            ids = queueManager.entries.map { it.mediaId },
            index = idx,
            sourceId = queueManager.sourceId,
            positionMs = _state.value.positionMs,
        )
    }

    private fun persistSession() {
        sessionStore.persistSession(::currentSessionSnapshot)
    }

    private fun persistSessionBlocking() {
        sessionStore.persistSessionBlocking(::currentSessionSnapshot)
    }

    private fun restoreLastSession() {
        val session = sessionStore.readSession() ?: return
        scope.launch {
            val restored = navMutex.withLock {
                val (ok, _) = queueManager.restoreSessionQueue(session.ids, session.index, session.sourceId)
                if (ok) {
                    val currentId = queueManager.currentEntry?.mediaId
                    if (currentId != null) {
                        mediaLoader.setRestoredResume(currentId, session.positionMs)
                    }
                }
                ok
            }
            if (!restored) return@launch
            updateState {
                it.copy(
                    sourceId = session.sourceId,
                    positionMs = session.positionMs,
                    activeLyricIndex = computeLyricIndex(it.lyrics, session.positionMs),
                )
            }
            pushQueueState()
            resolveQueueInBackground(startFrom = queueManager.currentIndex)
        }
    }

    // ============ 平台事件 fold 进 UI 状态 ============

    private fun observePlatform() {
        platform.state.onEach { ps ->
            val (playing, buffering, error, ended) = when (ps) {
                PlatformPlaybackState.Idle -> Quad(false, false, null, false)
                PlatformPlaybackState.Buffering -> Quad(false, true, null, false)
                PlatformPlaybackState.Ready -> Quad(false, false, null, false)
                PlatformPlaybackState.Playing -> Quad(true, false, null, false)
                PlatformPlaybackState.Paused -> Quad(false, false, null, false)
                PlatformPlaybackState.Ended -> Quad(false, false, null, true)
                is PlatformPlaybackState.Error -> Quad(false, false, ps.message, false)
            }
            val retrying = (ps as? PlatformPlaybackState.Error)
                ?.let { mediaLoader.onPlatformError(it.message) } == true
            val keepRetrySpinner = ps == PlatformPlaybackState.Idle && mediaLoader.isRetryPending
            val keepBufferingOnEnd = ended && canAdvanceOnTrackEnd()
            when {
                playing || ps == PlatformPlaybackState.Ready -> mediaLoader.onPlatformRecovered()
                ps == PlatformPlaybackState.Buffering -> mediaLoader.onPlatformBuffering()
                ps !is PlatformPlaybackState.Error -> mediaLoader.onPlatformNotBuffering()
            }
            updateState {
                it.copy(
                    isPlaying = playing,
                    isBuffering = buffering || retrying || keepRetrySpinner || keepBufferingOnEnd,
                    error = when {
                        retrying || keepRetrySpinner || keepBufferingOnEnd || playing || ps == PlatformPlaybackState.Ready || ps == PlatformPlaybackState.Buffering -> null
                        else -> error ?: it.error
                    },
                )
            }
            if (ended) onTrackEnded()
            if (playing) scrobbler.onPlaying()
            if (!playing) scrobbler.onPaused()
        }.launchIn(scope)

        platform.positionMs.onEach { pos ->
            val currentMediaId = queueManager.currentEntry?.mediaId
            if (mediaLoader.shouldIgnoreEnginePosition(currentMediaId)) return@onEach
            mediaLoader.onPlaybackProgress(pos)
            fadeController.maybeStartFadeOut(
                pos = pos,
                durationMs = currentDurationMs(),
                currentMediaId = currentMediaId,
                engineReady = mediaLoader.engineReady,
                onOutroTrimFinished = {
                    if (queueManager.repeatMode != RepeatMode.ONE && canAdvanceOnTrackEnd()) {
                        onTrackEnded()
                    }
                },
            )
            updateState { current ->
                val adjustedPos = VolumeSafetyController.applyLyricLatencyOffset(pos, lyricLatencyOffsetMs)
                val nextIndex = PlaybackLyricsLoader.computeLyricIndex(
                    lyrics = current.lyrics,
                    pos = adjustedPos,
                    hintIndex = current.activeLyricIndex,
                )
                if (current.positionMs == pos && current.activeLyricIndex == nextIndex) {
                    current
                } else {
                    current.copy(positionMs = pos, activeLyricIndex = nextIndex)
                }
            }
        }.launchIn(scope)

        platform.durationMs.onEach { dur ->
            if (dur <= 0L) return@onEach
            // 换曲装载窗口里引擎上报的仍是上一首的总长，不得覆盖当前曲的时长。
            if (mediaLoader.shouldIgnoreEnginePosition(queueManager.currentEntry?.mediaId)) return@onEach
            updateState { it.copy(durationMs = dur) }
            val existing = _smartMixPlan.value
            if (fadeController.fadeConfig.enabled &&
                fadeController.fadeConfig.smartMixEnabled &&
                existing != null &&
                existing.currentProfile.durationMs != dur
            ) {
                refreshSmartMixPlanInternal()
            }
        }.launchIn(scope)

        platform.formatInfo.onEach { info ->
            if (info != null) {
                updateState { it.copy(formatInfo = info) }
            }
        }.launchIn(scope)

        platform.nativeTrackTransitions.onEach { transition ->
            if (transition == null) return@onEach
            onNativeTrackTransition(transition)
        }.launchIn(scope)
    }

    private data class Quad(val playing: Boolean, val buffering: Boolean, val error: String?, val ended: Boolean)

    private fun computeLyricIndex(lyrics: LyricsState, pos: Long): Int =
        PlaybackLyricsLoader.computeLyricIndex(
            lyrics,
            VolumeSafetyController.applyLyricLatencyOffset(pos, lyricLatencyOffsetMs),
        )

    // ============ 队列操作 ============

    override suspend fun playQueue(mediaIds: List<String>, startIndex: Int, sourceId: String?) {
        if (replaceQueueForPlayback(mediaIds, startIndex, sourceId)) playCurrent()
    }

    private suspend fun replaceQueueForPlayback(mediaIds: List<String>, startIndex: Int, sourceId: String?): Boolean {
        if (mediaIds.isEmpty()) return false
        mediaLoader.onQueueReplaced()
        navMutex.withLock {
            navigationSeq += 1
            queueManager.replaceQueue(mediaIds, startIndex, sourceId)
        }
        pushQueueState()
        resolveQueueInBackground(startFrom = queueManager.currentIndex, skipStartEntry = true)
        return true
    }

    override suspend fun takeOverQueue(
        mediaIds: List<String>,
        startIndex: Int,
        positionMs: Long,
        playWhenReady: Boolean,
    ): Boolean {
        val mediaId = mediaIds.getOrNull(startIndex) ?: return false
        if (!replaceQueueForPlayback(mediaIds, startIndex, sourceId = null)) return false
        val handoff = PlaybackMediaLoader.HandoffStart(positionMs)
        var completed = false
        try {
            mediaLoader.playCurrent(handoff) { navigationSeq += 1 }
            // 位置流在起始 seek 未落地时会停在目标值。必须看到引擎播放且进度越过它。
            val started = combine(platform.state, platform.positionMs, state) { engine, position, ui ->
                when {
                    !mediaLoader.ownsHandoff(handoff) -> false
                    mediaLoader.engineReady && engine == PlatformPlaybackState.Playing &&
                        ui.currentTrack?.id == mediaId && position > handoff.startAtMs -> true
                    else -> null
                }
            }.first { it != null } == true
            if (!started || !mediaLoader.ownsHandoff(handoff)) return false
            if (!playWhenReady) {
                pause()
                platform.state.first { it == PlatformPlaybackState.Paused || !mediaLoader.ownsHandoff(handoff) }
                if (!mediaLoader.ownsHandoff(handoff)) return false
            }
            completed = true
            return true
        } finally {
            mediaLoader.finishHandoff(handoff, completed)
        }
    }

    override suspend fun setQueue(mediaIds: List<String>, startIndex: Int, sourceId: String?) {
        if (mediaIds.isEmpty()) return
        mediaLoader.onQueueReplaced()
        navMutex.withLock {
            navigationSeq += 1
            queueManager.replaceQueue(mediaIds, startIndex, sourceId)
        }
        lyricsMediaId = null
        updateState { it.copy(lyrics = LyricsState.Loading, lyricsInfo = null, activeLyricIndex = -1) }
        pushQueueState()
        resolveQueueInBackground(startFrom = queueManager.currentIndex)
    }

    override suspend fun addToQueue(mediaId: String) {
        val added = navMutex.withLock {
            queueManager.addToQueue(mediaId)
        }
        if (!added) return
        pushQueueState()
        mediaLoader.triggerPreloadNext()
        val lastIndex = queueManager.size - 1
        scope.launch { resolveEntry(lastIndex) }
    }

    override suspend fun addNextToQueue(mediaId: String) {
        val insertedAt = navMutex.withLock {
            queueManager.addNextToQueue(mediaId)
        } ?: return
        pushQueueState()
        mediaLoader.triggerPreloadNext()
        scope.launch { resolveEntry(insertedAt) }
    }

    override suspend fun removeQueueItem(index: Int) {
        val res = navMutex.withLock {
            val result = queueManager.removeQueueItem(index) ?: return@withLock null
            if (result.isQueueEmpty) {
                navigationSeq += 1
                mediaLoader.onCurrentRemoved()
                platform.stop()
                clearState()
            }
            result
        } ?: return
        pushQueueState()
        if (queueManager.isNotEmpty && res.wasCurrent && queueManager.currentIndex >= 0) {
            playCurrent()
        } else {
            mediaLoader.triggerPreloadNext()
        }
    }

    override suspend fun clearQueue() {
        navMutex.withLock {
            navigationSeq += 1
            queueManager.cancel()
            mediaLoader.onQueueCleared()
            queueManager.clear()
            platform.stop()
            clearState()
            pushQueueState()
        }
    }

    override suspend fun moveQueueItem(from: Int, to: Int) {
        if (from == to) return
        navMutex.withLock {
            queueManager.moveQueueItem(from, to)
        }
        pushQueueState()
        mediaLoader.triggerPreloadNext()
    }

    override suspend fun playAt(index: Int) {
        val ok = navMutex.withLock {
            val moved = queueManager.playAt(index)
            if (moved) navigationSeq += 1
            moved
        }
        if (ok) playCurrent()
    }

    // ============ 播控 ============

    override fun togglePlayPause() {
        when (platform.state.value) {
            PlatformPlaybackState.Playing -> pause()
            PlatformPlaybackState.Buffering -> pause()
            PlatformPlaybackState.Paused, PlatformPlaybackState.Ready -> {
                if (mediaLoader.hasActiveLoad || mediaLoader.isRetryPending) {
                    pause()
                } else {
                    resume()
                }
            }
            PlatformPlaybackState.Ended, PlatformPlaybackState.Idle, is PlatformPlaybackState.Error -> {
                if (mediaLoader.hasActiveLoad || mediaLoader.isRetryPending) {
                    pause()
                } else if (queueManager.currentIndex in 0 until queueManager.size) {
                    scope.launch { playCurrent() }
                }
            }
        }
    }

    override fun pause() {
        AppLog.i(
            AppLog.Category.PLAYBACK,
            "PlaybackController",
            "pause() called",
            "track=${queueManager.currentEntry?.mediaId}, engine=${platform.state.value}",
        )
        mediaLoader.onUserPaused()
        platform.pause()
        fadeController.setUserVolume(fadeController.userVolume)
        scope.launch { persistSession() }
    }

    override fun resume() {
        mediaLoader.onUserResumed()
        fadeController.setUserVolume(fadeController.userVolume)
        val engineState = platform.state.value
        val needsLoad = !mediaLoader.engineReady ||
            engineState == PlatformPlaybackState.Idle ||
            engineState == PlatformPlaybackState.Ended ||
            engineState is PlatformPlaybackState.Error ||
            mediaLoader.playingMediaId != queueManager.currentEntry?.mediaId
        if (needsLoad && queueManager.currentIndex in 0 until queueManager.size) {
            scope.launch { playCurrent() }
            return
        }
        platform.play()
    }

    override fun seekTo(positionMs: Long) {
        mediaLoader.requestSeek(positionMs)
    }

    override fun skipNext() {
        val seqAtEntry = navigationSeq
        scope.launch {
            var next: Int? = null
            var stale = false
            navMutex.withLock {
                if (navigationSeq != seqAtEntry) { stale = true; return@withLock }
                next = queueManager.computeNext(autoAdvance = true)
                next?.let { queueManager.advanceTo(it) }
            }
            if (stale) return@launch
            val target = next
            if (target == null) {
                mediaLoader.onCurrentRemoved()
                platform.stop()
                updateState { it.copy(isPlaying = false, positionMs = 0L) }
                return@launch
            }
            pushQueueState()
            playCurrent()
        }
    }

    override fun skipPrevious() {
        val seqAtEntry = navigationSeq
        scope.launch {
            var prev: Int? = null
            var stale = false
            navMutex.withLock {
                if (navigationSeq != seqAtEntry) { stale = true; return@withLock }
                prev = queueManager.computePrev()
                prev?.let { queueManager.advanceTo(it) }
            }
            if (stale) return@launch
            val target = prev
            if (target == null) {
                mediaLoader.requestSeek(0L)
                return@launch
            }
            pushQueueState()
            playCurrent()
        }
    }

    override fun setRepeatMode(mode: RepeatMode) {
        queueManager.setRepeatMode(mode)
        updateState { it.copy(repeatMode = mode) }
        persistPlaybackModes()
        mediaLoader.triggerPreloadNext()
        refreshSmartMixPlanInternal()
    }

    override fun toggleShuffle() {
        val shuffle = queueManager.toggleShuffle()
        updateState { it.copy(shuffleEnabled = shuffle) }
        persistPlaybackModes()
        mediaLoader.triggerPreloadNext()
        refreshSmartMixPlanInternal()
    }

    // ============ 收藏 ============

    override suspend fun toggleFavorite() {
        val mediaId = queueManager.currentEntry?.mediaId ?: return
        favoritesManager.toggleFavoriteFor(mediaId)
    }

    override suspend fun toggleFavoriteFor(mediaId: String) {
        favoritesManager.toggleFavoriteFor(mediaId)
    }

    override suspend fun refreshFavorites() {
        favoritesManager.refreshFavorites()
    }

    // ============ 音质与预加载 ============

    override fun setQuality(level: String) {
        mediaLoader.setQuality(level)
    }

    override fun setPreloadNext(enabled: Boolean) {
        mediaLoader.setPreloadNext(enabled)
    }

    override fun preloadNext() {
        mediaLoader.preloadNext()
    }

    override fun setSongCacheEnabled(enabled: Boolean) {
        mediaLoader.setSongCacheEnabled(enabled)
    }

    // ============ 睡眠定时 ============

    override fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes == PlaybackController.SLEEP_AFTER_TRACK) {
            sleepAfterTrack = true
            updateState { it.copy(sleepAfterTrack = true, sleepTimerRemainingMs = null) }
            return
        }
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        sleepAfterTrack = false
        var remaining = minutes * 60_000L
        updateState { it.copy(sleepAfterTrack = false, sleepTimerRemainingMs = remaining) }
        sleepTimerJob = scope.launch {
            while (remaining > 0) {
                kotlinx.coroutines.delay(1_000L)
                remaining -= 1_000L
                updateState { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            platform.pause()
            cancelSleepTimer()
        }
    }

    override fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepAfterTrack = false
        updateState { it.copy(sleepAfterTrack = false, sleepTimerRemainingMs = null) }
    }

    // ============ 歌词 ============

    override suspend fun refreshLyrics() {
        val entry = queueManager.currentEntry
        val mediaId = entry?.mediaId ?: run {
            lyricsJob?.cancel()
            aiLyricsJob?.cancel()
            aiTranslationJob?.cancel()
            karaokeVocalEndJob?.cancel()
            lyricsMediaId = null
            updateState { it.copy(lyrics = LyricsState.Idle, activeLyricIndex = -1) }
            return
        }
        lyricsJob?.cancel()
        aiLyricsJob?.cancel()
        aiTranslationJob?.cancel()
        karaokeVocalEndJob?.cancel()
        lyricsMediaId = mediaId
        lyricsJob = scope.launch {
            updateState { it.copy(lyrics = LyricsState.Loading, lyricsInfo = null, activeLyricIndex = -1) }
            val loaded = try {
                lyricsLoader.loadLyricsWithRaw(mediaId, entry.summary)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                PlaybackLyricsLoader.LoadedLyrics(
                    state = LyricsState.Error(e.message ?: "歌词获取失败"),
                    info = null,
                )
            }
            if (queueManager.currentEntry?.mediaId != mediaId) return@launch
            if (lyricsMediaId != mediaId) return@launch
            val pos = _state.value.positionMs
            updateState {
                it.copy(
                    lyrics = loaded.state,
                    lyricsInfo = loaded.info,
                    activeLyricIndex = computeLyricIndex(loaded.state, pos),
                )
            }

            val aiService = aiKaraokeAlignmentService
            val rawLines = loaded.rawLines
            val aiConfig = AiConfigManager.instance.currentConfig
            if (aiService != null &&
                rawLines != null &&
                aiConfig.isFeatureReady(AiFeatureId.KARAOKE_ALIGNMENT)
            ) {
                aiLyricsJob = scope.launch {
                    val aligned = aiService.alignLyricsIfReady(
                        mediaId = mediaId,
                        summary = entry.summary,
                        rawLines = rawLines,
                        config = aiConfig,
                    ) ?: return@launch
                    if (queueManager.currentEntry?.mediaId != mediaId) return@launch
                    if (lyricsMediaId != mediaId) return@launch
                    val existingLines = (_state.value.lyrics as? LyricsState.Success)?.lines
                    val mergedAligned = if (existingLines != null) {
                        AiLyricsTranslator.mergeTranslationsOnto(aligned, existingLines)
                    } else {
                        aligned
                    }
                    val alignedState = LyricsState.Success(mergedAligned)
                    val baseInfo = _state.value.lyricsInfo ?: loaded.rawInfo ?: loaded.info
                    val updatedInfo = (baseInfo ?: cp.player.core.model.LyricsInfo(source = "AI")).copy(
                        format = appendAiFormatTag(baseInfo?.format.orEmpty(), "AI 逐字"),
                        hasWordLevel = true,
                        hasTranslation = baseInfo?.hasTranslation == true ||
                            mergedAligned.any { !it.translation.isNullOrBlank() },
                    )
                    val currentPos = _state.value.positionMs
                    updateState {
                        it.copy(
                            lyrics = alignedState,
                            lyricsInfo = updatedInfo,
                            activeLyricIndex = computeLyricIndex(alignedState, currentPos),
                        )
                    }
                }
            }

            // 智能逐字：异常长时间行 → 原曲能量校直（AI 对齐已启用时由 AI 结果接管，不重复跑）
            val vocalEndService = karaokeVocalEndService
            val aiAlignmentActive = aiService != null &&
                rawLines != null &&
                aiConfig.isFeatureReady(AiFeatureId.KARAOKE_ALIGNMENT)
            if (vocalEndService != null && rawLines != null &&
                lyricsLoader.smartKaraokeLrcEnabled && !aiAlignmentActive
            ) {
                karaokeVocalEndJob = scope.launch {
                    val refined = try {
                        vocalEndService.refineIfNeeded(mediaId, rawLines)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    } ?: return@launch
                    if (queueManager.currentEntry?.mediaId != mediaId) return@launch
                    if (lyricsMediaId != mediaId) return@launch
                    val existingLines = (_state.value.lyrics as? LyricsState.Success)?.lines
                    val mergedRefined = if (existingLines != null) {
                        AiLyricsTranslator.mergeTranslationsOnto(refined, existingLines)
                    } else {
                        refined
                    }
                    val refinedState = LyricsState.Success(mergedRefined)
                    val baseInfo = _state.value.lyricsInfo ?: loaded.info
                    val updatedInfo = baseInfo?.copy(
                        format = appendAiFormatTag(baseInfo.format, "原曲校直"),
                        hasWordLevel = true,
                    )
                    val currentPos = _state.value.positionMs
                    updateState {
                        it.copy(
                            lyrics = refinedState,
                            lyricsInfo = updatedInfo,
                            activeLyricIndex = computeLyricIndex(refinedState, currentPos),
                        )
                    }
                }
            }

            val translationSourceLines = rawLines ?: (loaded.state as? LyricsState.Success)?.lines
            if (aiLyricsTranslationService != null &&
                !translationSourceLines.isNullOrEmpty() &&
                aiConfig.isFeatureReady(AiFeatureId.LYRICS_TRANSLATION) &&
                aiConfig.lyricsTranslationAutoTranslate
            ) {
                launchAutoLyricsTranslation(mediaId, entry.summary, translationSourceLines)
            }
        }
    }

    override suspend fun translateCurrentLyricsWithAi(
        force: Boolean,
        targetLanguageOverride: String?,
    ): Result<Int> {
        val service = aiLyricsTranslationService
            ?: return Result.failure(UnsupportedOperationException("当前播放器未装配 AI 歌词翻译服务"))
        val entry = queueManager.currentEntry
            ?: return Result.failure(IllegalStateException("当前没有正在播放的曲目"))
        val mediaId = entry.mediaId
        val currentLines = (_state.value.lyrics as? LyricsState.Success)?.lines
            ?.takeIf { it.isNotEmpty() }
            ?: return Result.failure(IllegalStateException("当前曲目暂无可翻译的歌词"))
        if (force) {
            aiTranslationJob?.cancel()
        }
        val outcome = service.translateLyricsOnDemand(
            mediaId = mediaId,
            summary = entry.summary,
            lines = currentLines,
            force = force,
            targetLanguageOverride = targetLanguageOverride,
        ).getOrElse { return Result.failure(it) }
        if (queueManager.currentEntry?.mediaId != mediaId || lyricsMediaId != mediaId) {
            return Result.failure(IllegalStateException("曲目已切换"))
        }
        applyAiTranslatedLines(mediaId, outcome.lines, overwriteExisting = force)
        return Result.success(outcome.translatedCount)
    }

    private fun launchAutoLyricsTranslation(
        mediaId: String,
        summary: TrackSummary?,
        sourceLines: List<SyncedLyricLine>,
    ) {
        val service = aiLyricsTranslationService ?: return
        aiTranslationJob?.cancel()
        aiTranslationJob = scope.launch {
            val outcome = service.translateLyricsAutoIfReady(
                mediaId = mediaId,
                summary = summary,
                lines = sourceLines,
            ) ?: return@launch
            if (outcome.translatedCount > 0) {
                applyAiTranslatedLines(mediaId, outcome.lines, overwriteExisting = false)
            }
        }
    }

    private fun applyAiTranslatedLines(
        mediaId: String,
        translatedLines: List<SyncedLyricLine>,
        overwriteExisting: Boolean,
    ) {
        if (queueManager.currentEntry?.mediaId != mediaId || lyricsMediaId != mediaId) return
        val currentSuccess = _state.value.lyrics as? LyricsState.Success ?: return
        val merged = AiLyricsTranslator.mergeTranslationsOnto(
            targetLines = currentSuccess.lines,
            translatedLines = translatedLines,
            overwriteExisting = overwriteExisting,
        )
        val hasAnyTranslation = merged.any {
            !it.translation.isNullOrBlank() || it.accompaniments.any { acc -> !acc.translation.isNullOrBlank() }
        }
        val baseInfo = _state.value.lyricsInfo
        val updatedInfo = (baseInfo ?: cp.player.core.model.LyricsInfo(source = "AI")).copy(
            format = appendAiFormatTag(baseInfo?.format.orEmpty(), "AI 翻译"),
            hasTranslation = (baseInfo?.hasTranslation == true) || hasAnyTranslation,
        )
        val nextState = LyricsState.Success(merged)
        val currentPos = _state.value.positionMs
        updateState {
            it.copy(
                lyrics = nextState,
                lyricsInfo = updatedInfo,
                activeLyricIndex = computeLyricIndex(nextState, currentPos),
            )
        }
    }

    private fun appendAiFormatTag(baseFormat: String, tag: String): String {
        val trimmed = baseFormat.trim()
        if (trimmed.isEmpty()) return tag
        if (trimmed.contains(tag, ignoreCase = true)) return trimmed
        if (trimmed.endsWith(')')) {
            return trimmed.dropLast(1) + " · $tag)"
        }
        return "$trimmed ($tag)"
    }

    override fun updateTrackMetadata(
        mediaId: String,
        updated: cp.player.core.music.TrackSummary,
        overrideLyrics: String?,
    ) {
        val canonicalTarget = cp.player.core.music.CPMediaId.toCanonicalMediaId(mediaId)
        val rawTarget = cp.player.core.music.CPMediaId.toRawResourceId(mediaId)
        var anyMatched = false
        for (entry in queueManager.entries) {
            val entryCanonical = cp.player.core.music.CPMediaId.toCanonicalMediaId(entry.mediaId)
            val entryRaw = cp.player.core.music.CPMediaId.toRawResourceId(entry.mediaId)
            val matched = entry.mediaId == mediaId ||
                entryCanonical == canonicalTarget ||
                (rawTarget.isNotBlank() && !cp.player.core.music.CPMediaId.isLocal(entry.mediaId) && entryRaw == rawTarget)
            if (matched) {
                entry.summary = updated.copy(id = entry.summary?.id ?: entry.mediaId)
                anyMatched = true
            }
        }
        val currentEntry = queueManager.currentEntry
        val currentStateTrack = _state.value.currentTrack
        val matchesCurrent = currentEntry != null && (
            currentEntry.mediaId == mediaId ||
                cp.player.core.music.CPMediaId.toCanonicalMediaId(currentEntry.mediaId) == canonicalTarget ||
                (currentStateTrack?.id == mediaId)
            )
        if (matchesCurrent) {
            val applied = updated.copy(id = currentStateTrack?.id ?: currentEntry!!.mediaId)
            val pos = _state.value.positionMs
            val parsedLyrics = overrideLyrics?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { LyricsParser.parseText(raw) }.getOrNull()?.takeIf { it.isNotEmpty() }
            }
            updateState { st ->
                if (parsedLyrics != null) {
                    val nextLyrics = LyricsState.Success(parsedLyrics)
                    st.copy(
                        currentTrack = applied,
                        lyrics = nextLyrics,
                        lyricsInfo = cp.player.core.model.LyricsInfo(
                            source = "Custom",
                            format = if (rawLooksLikeTtml(overrideLyrics)) "TTML" else "LRC",
                            hasWordLevel = parsedLyrics.any { it.words.isNotEmpty() },
                            hasTranslation = parsedLyrics.any { !it.translation.isNullOrBlank() },
                            hasPhonetic = parsedLyrics.any { !it.romanization.isNullOrBlank() },
                        ),
                        activeLyricIndex = computeLyricIndex(nextLyrics, pos),
                    )
                } else {
                    st.copy(currentTrack = applied)
                }
            }
            if (parsedLyrics == null) {
                scope.launch { refreshLyrics() }
            }
        }
        if (anyMatched) {
            pushQueueState()
        }
    }

    private fun rawLooksLikeTtml(raw: String?): Boolean {
        val trimmed = raw?.trimStart() ?: return false
        return trimmed.startsWith("<tt", ignoreCase = true) || trimmed.startsWith("<?xml", ignoreCase = true)
    }

    // ============ 音量 / 音效 / 释放 ============

    @Volatile private var lyricLatencyOffsetMs: Int = 0
    @Volatile private var maxSafeVolumePercent: Int = AudioOutputSettings.MAX_SAFE_VOLUME_PERCENT
    @Volatile private var deviceMaxVolumeLimit: Float = 1.0f
    @Volatile private var replayGainConfig: ReplayGainConfig = ReplayGainConfig()
    @Volatile private var currentTrackReplayGain: ReplayGainTags? = null
    @Volatile private var _activeReplayGainDb: Float = 0f

    override val currentVolume: Float
        get() = fadeController.userVolume

    override val activeReplayGainDb: Float
        get() = _activeReplayGainDb

    override val supportsExclusiveAudio: Boolean
        get() = platform.supportsExclusiveAudio

    override val isUsbDirectActive: Boolean
        get() = platform.isUsbDirectActive

    override val isBitPerfectMixerActive: Boolean
        get() = platform.isBitPerfectMixerActive

    override val usbHardwareStatus: UsbHardwareStatus?
        get() = platform.usbHardwareStatus

    override fun setPreferredOutputDevice(deviceId: String) {
        platform.setPreferredOutputDevice(deviceId)
    }

    override fun setLyricLatencyOffsetMs(offsetMs: Int) {
        val clamped = offsetMs.coerceIn(
            AudioOutputSettings.MIN_LYRIC_LATENCY_OFFSET_MS,
            AudioOutputSettings.MAX_LYRIC_LATENCY_OFFSET_MS,
        )
        lyricLatencyOffsetMs = clamped
        updateState { current ->
            val adjusted = VolumeSafetyController.applyLyricLatencyOffset(current.positionMs, clamped)
            current.copy(activeLyricIndex = PlaybackLyricsLoader.computeLyricIndex(current.lyrics, adjusted))
        }
    }

    override fun setReplayGainConfig(config: ReplayGainConfig) {
        replayGainConfig = config
        recomputeReplayGain()
    }

    override fun setCurrentTrackReplayGain(tags: ReplayGainTags?) {
        currentTrackReplayGain = tags
        recomputeReplayGain()
    }

    private fun recomputeReplayGain() {
        val result = ReplayGainCalculator.compute(
            mode = replayGainConfig.mode,
            tags = currentTrackReplayGain,
            preampDb = replayGainConfig.preampDb,
            fallbackDb = replayGainConfig.fallbackDb,
            preventClipping = replayGainConfig.preventClipping,
            isShuffle = queueManager.shuffleEnabled,
        )
        _activeReplayGainDb = result.appliedGainDb
        fadeController.setOutputGainMultiplier(result.linearMultiplier)
    }

    override fun setMaxSafeVolumePercent(percent: Int) {
        maxSafeVolumePercent = percent.coerceIn(
            AudioOutputSettings.MIN_SAFE_VOLUME_PERCENT,
            AudioOutputSettings.MAX_SAFE_VOLUME_PERCENT,
        )
        val clamped = VolumeSafetyController.clampVolume(
            fadeController.userVolume,
            maxSafeVolumePercent,
            deviceMaxVolumeLimit,
        )
        if (clamped < fadeController.userVolume) {
            setVolume(clamped)
        }
    }

    override fun setDeviceMaxVolumeLimit(limit: Float) {
        deviceMaxVolumeLimit = limit.takeIf { it.isFinite() }?.coerceIn(0.1f, 1.0f) ?: 1.0f
        val clamped = VolumeSafetyController.clampVolume(
            fadeController.userVolume,
            maxSafeVolumePercent,
            deviceMaxVolumeLimit,
        )
        if (clamped < fadeController.userVolume) {
            setVolume(clamped)
        }
    }

    override fun applyVolumeRamp(durationMs: Long) {
        fadeController.applyVolumeRamp(durationMs)
    }

    override fun setVolume(volume: Float) {
        val safe = VolumeSafetyController.clampVolume(volume, maxSafeVolumePercent, deviceMaxVolumeLimit)
        val v = fadeController.setUserVolume(safe)
        updateState { it.copy(volume = v) }
    }

    override val audioEffectCapabilities: AudioEffectCapabilities
        get() = platform.audioEffectCapabilities

    override val supportsPlaybackSpeed: Boolean
        get() = platform.supportsPlaybackSpeed

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(PlaybackTempoPitchConfig.MIN_SPEED, PlaybackTempoPitchConfig.MAX_SPEED)
        platform.setPlaybackSpeed(clamped)
        // 只写用户设定的值；不支持的平台能力位为 false，UI 根本不会调到，
        // 所以这里不需要「引擎是否真的接受」的回读。
        updateState { it.copy(playbackSpeed = clamped) }
    }

    override val supportsPlaybackPitch: Boolean
        get() = platform.supportsPlaybackPitch

    override fun setPlaybackPitch(pitch: Float) {
        val clamped = pitch.coerceIn(PlaybackTempoPitchConfig.MIN_PITCH, PlaybackTempoPitchConfig.MAX_PITCH)
        platform.setPlaybackPitch(clamped)
        updateState { it.copy(playbackPitch = clamped) }
    }

    override fun setFade(config: FadeConfig) {
        fadeController.setFade(config)
        refreshSmartMixPlanInternal()
    }

    override fun fadeConfiguration(): FadeConfig =
        fadeController.fadeConfig

    override fun setSmartMixMoodHintProvider(provider: (mediaId: String) -> SongMoodHint?) {
        smartMixService?.moodHintProvider = provider
        refreshSmartMixPlanInternal()
    }

    override fun refreshSmartMixPlan() {
        refreshSmartMixPlanInternal()
    }

    private fun refreshSmartMixPlanInternal() {
        smartMixJob?.cancel()
        smartMixJob = null
        val service = smartMixService
        val cfg = fadeController.fadeConfig
        if (service == null || !cfg.enabled || !cfg.smartMixEnabled || queueManager.repeatMode == RepeatMode.ONE) {
            _smartMixPlan.value = null
            fadeController.setSmartMixPlan(null)
            return
        }
        val currentEntry = queueManager.currentEntry ?: run {
            _smartMixPlan.value = null
            fadeController.setSmartMixPlan(null)
            return
        }
        val nextIndex = queueManager.computeNext(autoAdvance = true)
        val nextEntry = nextIndex?.takeIf { it != queueManager.currentIndex }?.let { queueManager.getEntry(it) }
        if (nextEntry == null) {
            _smartMixPlan.value = null
            fadeController.setSmartMixPlan(null)
            return
        }
        val curDuration = currentDurationMs() ?: currentEntry.summary?.durationMs ?: 0L
        val nextDuration = nextEntry.summary?.durationMs ?: 0L
        val immediatePlan = service.planTransition(
            currentMediaId = currentEntry.mediaId,
            currentSummary = currentEntry.summary,
            currentDurationMs = curDuration,
            nextMediaId = nextEntry.mediaId,
            nextSummary = nextEntry.summary,
            nextDurationMs = nextDuration,
            userConfig = cfg,
        )
        _smartMixPlan.value = immediatePlan
        fadeController.setSmartMixPlan(immediatePlan)

        val needAnalyzeCurrent = service.getCachedPcmProfile(currentEntry.mediaId) == null
        val needAnalyzeNext = service.getCachedPcmProfile(nextEntry.mediaId) == null
        if (!needAnalyzeCurrent && !needAnalyzeNext) return

        val curId = currentEntry.mediaId
        val nextId = nextEntry.mediaId
        val curSummary = currentEntry.summary
        val nextSummary = nextEntry.summary
        val seqAtLaunch = navigationSeq
        smartMixJob = scope.launch {
            var updated = false
            if (needAnalyzeCurrent) {
                val analyzed = service.analyzeIfLocal(curId, curSummary, curDuration)
                if (analyzed != null) updated = true
            }
            if (needAnalyzeNext) {
                val analyzed = service.analyzeIfLocal(nextId, nextSummary, nextDuration)
                if (analyzed != null) updated = true
            }
            if (!updated) return@launch
            if (navigationSeq != seqAtLaunch) return@launch
            if (!fadeController.fadeConfig.enabled || !fadeController.fadeConfig.smartMixEnabled) return@launch
            if (queueManager.currentEntry?.mediaId != curId) return@launch
            val refined = service.planTransition(
                currentMediaId = curId,
                currentSummary = curSummary,
                currentDurationMs = currentDurationMs() ?: curDuration,
                nextMediaId = nextId,
                nextSummary = nextSummary,
                nextDurationMs = nextDuration,
                userConfig = fadeController.fadeConfig,
            )
            _smartMixPlan.value = refined
            fadeController.setSmartMixPlan(refined)
        }
    }

    override val isSmartKaraokeLrcEnabled: Boolean
        get() = lyricsLoader.smartKaraokeLrcEnabled

    override fun setSmartKaraokeLrcEnabled(enabled: Boolean) {
        if (lyricsLoader.smartKaraokeLrcEnabled != enabled) {
            lyricsLoader.smartKaraokeLrcEnabled = enabled
            scope.launch { refreshLyrics() }
        }
    }

    private fun currentDurationMs(): Long? =
        _state.value.durationMs.takeIf { it > 0L }
            ?: queueManager.currentEntry?.summary?.durationMs?.takeIf { it > 0L }

    @Volatile
    private var lastAudioEffect: AudioEffectConfig = AudioEffectConfig.OFF

    override fun setAudioEffect(config: AudioEffectConfig) {
        lastAudioEffect = config
        platform.applyAudioEffect(config)
    }

    override fun reloadEngine() {
        platform.reloadEngine()
    }

    override fun reloadOutputRouting() {
        platform.reloadOutputRouting()
    }

    override fun reloadAudioFocusPolicy() {
        platform.reloadAudioFocusPolicy()
    }

    override fun releaseExclusiveAudioIfIdle() {
        platform.releaseExclusiveAudioIfIdle()
    }

    override fun release() {
        persistSessionBlocking()
        fadeController.cancel()
        scrobbler.cancel()
        lyricsJob?.cancel()
        aiLyricsJob?.cancel()
        aiTranslationJob?.cancel()
        karaokeVocalEndJob?.cancel()
        smartMixJob?.cancel()
        mediaLoader.cancelAll()
        sleepTimerJob?.cancel()
        favoritesManager.cancel()
        queueManager.cancel()
        platform.release()
    }

    // ============ 内部调度 ============

    private suspend fun playCurrent() {
        mediaLoader.playCurrent(advanceNavSeq = { navigationSeq += 1 })
    }

    private fun onNativeTrackTransition(transition: NativeTrackTransition) {
        val mediaId = transition.mediaId
        val seqAtTransition = navigationSeq
        scope.launch {
            if (navigationSeq != seqAtTransition) return@launch
            if (sleepAfterTrack || queueManager.repeatMode == RepeatMode.ONE) {
                if (mediaLoader.engineReady && queueManager.currentEntry?.mediaId != mediaId) {
                    playCurrent()
                }
                return@launch
            }
            val (targetIndex, entry) = navMutex.withLock {
                if (navigationSeq != seqAtTransition) return@withLock null
                val expected = queueManager.computeNext(autoAdvance = true)
                val expectedEntry = expected?.let { queueManager.getEntry(it) }
                val resolvedIdx = if (expectedEntry?.mediaId == mediaId) {
                    expected
                } else {
                    queueManager.entries.indexOfFirst { it.mediaId == mediaId }.takeIf { it >= 0 }
                } ?: return@withLock null
                val resolvedEntry = queueManager.getEntry(resolvedIdx) ?: return@withLock null
                queueManager.advanceTo(resolvedIdx)
                resolvedIdx to resolvedEntry
            } ?: return@launch
            navigationSeq += 1
            mediaLoader.onNativeTrackStarted(mediaId, entry.summary)
            val errAfterTransition = platform.state.value as? PlatformPlaybackState.Error
            val retryingAfterTransition = errAfterTransition?.let { mediaLoader.onPlatformError(it.message) } == true
            val isEngineBuffering = !retryingAfterTransition && platform.state.value == PlatformPlaybackState.Buffering
            if (isEngineBuffering) mediaLoader.onPlatformBuffering()
            pushQueueState()
            updateState {
                it.copy(
                    currentTrack = entry.summary,
                    durationMs = entry.summary?.durationMs?.takeIf { duration -> duration > 0L } ?: 0L,
                    positionMs = 0L,
                    isBuffering = retryingAfterTransition || isEngineBuffering,
                    error = if (retryingAfterTransition) null else errAfterTransition?.message,
                )
            }
            if (entry.summary == null) {
                scope.launch { resolveEntry(targetIndex) }
            }
            ensureLyricsForCurrentIfNeeded()
        }
    }

    private fun canAdvanceOnTrackEnd(): Boolean {
        val currentId = queueManager.currentEntry?.mediaId ?: return false
        if (!mediaLoader.engineReady || mediaLoader.playingMediaId != currentId) return false
        return !sleepAfterTrack && (
            queueManager.repeatMode != RepeatMode.OFF ||
                queueManager.shuffleEnabled ||
                queueManager.currentIndex < queueManager.size - 1
            )
    }

    private fun onTrackEnded() {
        val seqAtEnd = navigationSeq
        val currentId = queueManager.currentEntry?.mediaId
        // 换曲加载中或会话恢复尚未真正加载当前曲时，忽略引擎残留的 Ended 事件，防止误跳下一首。
        if (!mediaLoader.engineReady || currentId == null || mediaLoader.playingMediaId != currentId) return
        scope.launch {
            if (navigationSeq != seqAtEnd) return@launch
            scrobbler.flush()
            if (sleepAfterTrack) {
                cancelSleepTimer()
                updateState { it.copy(isPlaying = false, isBuffering = false) }
                return@launch
            }
            when (queueManager.repeatMode) {
                RepeatMode.ONE -> {
                    fadeController.onTrackPreparing()
                    fadeController.armFadeIn()
                    scrobbler.resetCounts()
                    mediaLoader.requestSeek(0L)
                    platform.play()
                    fadeController.startFadeIn()
                }
                RepeatMode.ALL, RepeatMode.OFF -> {
                    var next: Int? = null
                    var stale = false
                    navMutex.withLock {
                        if (navigationSeq != seqAtEnd) { stale = true; return@withLock }
                        next = queueManager.computeNext(autoAdvance = true)
                        next?.let { queueManager.advanceTo(it) }
                    }
                    if (stale) return@launch
                    val target = next
                    if (target == null || queueManager.currentEntry == null) {
                        scrobbler.cancel()
                        scrobbler.resetCounts()
                        updateState { it.copy(isPlaying = false, isBuffering = false, positionMs = 0L) }
                        return@launch
                    }
                    pushQueueState()
                    playCurrent()
                }
            }
        }
    }

    private fun resolveQueueInBackground(startFrom: Int, skipStartEntry: Boolean = false) {
        queueManager.resolveQueueInBackground(
            startFrom = startFrom,
            skipStartEntry = skipStartEntry,
            onCurrentTrackUpdated = { summary ->
                updateState {
                    it.copy(
                        currentTrack = summary,
                        currentIndex = queueManager.currentIndex,
                        durationMs = summary.durationMs.takeIf { d -> d > 0 } ?: it.durationMs,
                    )
                }
                if (_state.value.lyrics is LyricsState.Idle) {
                    scope.launch { refreshLyrics() }
                }
            },
            onQueueStructureChanged = {
                pushQueueState()
            },
        )
    }

    private suspend fun resolveEntry(index: Int): BackendResult<TrackSummary> {
        val expectedMediaId = queueManager.getEntry(index)?.mediaId
            ?: return BackendResult.Error("Queue entry no longer exists")
        return PlaybackRetryPolicy.retryTransient(
            isCurrent = { queueManager.getEntry(index)?.mediaId == expectedMediaId },
            request = {
                if (queueManager.getEntry(index)?.mediaId != expectedMediaId) {
                    BackendResult.Error("Queue entry changed")
                } else {
                    queueManager.resolveEntry(
                        index = index,
                        onCurrentTrackUpdated = { summary ->
                            updateState {
                                it.copy(
                                    currentTrack = summary,
                                    currentIndex = queueManager.currentIndex,
                                    durationMs = summary.durationMs.takeIf { d -> d > 0 } ?: it.durationMs,
                                )
                            }
                            ensureLyricsForCurrentIfNeeded()
                        },
                        onQueueStructureChanged = { pushQueueState() },
                    )
                }
            },
        )
    }

    private fun ensureLyricsForCurrentIfNeeded() {
        val mediaId = queueManager.currentEntry?.mediaId ?: return
        if (lyricsMediaId == mediaId && _state.value.lyrics is LyricsState.Loading) return
        if (lyricsMediaId == mediaId && _state.value.lyrics is LyricsState.Success) return
        if (lyricsMediaId == mediaId && _state.value.lyrics is LyricsState.NoLyrics) return
        if (lyricsMediaId == mediaId && _state.value.lyrics is LyricsState.Error) return
        scope.launch { refreshLyrics() }
    }

    private fun pushQueueState() {
        val current = queueManager.currentEntry
        favoritesManager.syncCurrentMediaId(current?.mediaId)
        updateState {
            it.copy(
                queue = queueManager.entries.map { e ->
                    e.summary?.toQueueItem(e.mediaId) ?: QueueItem(e.mediaId, "加载中…", "", null, null, 0L)
                },
                currentIndex = queueManager.currentIndex,
            )
        }
        persistSession()
        refreshSmartMixPlanInternal()
    }

    private fun clearState() {
        scrobbler.flush()
        scrobbler.cancel()
        scrobbler.resetCounts()
        lyricsMediaId = null
        smartMixJob?.cancel()
        smartMixJob = null
        _smartMixPlan.value = null
        fadeController.setSmartMixPlan(null)
        updateState {
            it.copy(
                currentTrack = null,
                currentIndex = -1,
                positionMs = 0L,
                durationMs = 0L,
                lyrics = LyricsState.Idle,
                activeLyricIndex = -1,
                isPlaying = false,
                isBuffering = false,
                isLocalizing = false,
                formatInfo = null,
                lyricsInfo = null,
                error = null,
                sourceId = null,
                isFavorite = false,
            )
        }
    }

    override fun trimInMemoryCaches() {
        val currentId = queueManager.currentEntry?.mediaId
        scope.launch {
            runCatching { lyricsLoader.trimCaches(currentId) }
        }
    }

    private fun updateState(transform: (PlaybackUiState) -> PlaybackUiState) {
        _state.value = transform(_state.value)
    }
}
