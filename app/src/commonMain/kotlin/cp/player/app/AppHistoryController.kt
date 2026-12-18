package cp.player.app

import cp.player.app.ai.AiQueueContinueEngine
import cp.player.app.auth.AccountStore
import cp.player.app.i18n.CpStrings
import cp.player.app.recent.RECENT_TRACKS_LIMIT
import cp.player.app.recent.mergeRecentTrack
import cp.player.app.recent.recentTrackProviderId
import cp.player.app.recent.resolveRecentTrackToRecord
import cp.player.app.repository.MusicRepository
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * 最近播放历史、私人 FM 自动续曲与 AI 队列续播控制器（从 [AppModel] 拆出）。
 */
internal class AppHistoryController(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
    private val activeProviderId: () -> String,
    private val toMediaId: (String, String?) -> String,
    private val musicRepositoryProvider: () -> MusicRepository,
    private val inListenTogetherRoom: () -> Boolean,
    private val stringsProvider: () -> CpStrings,
    private val onRecentEnrichedTriggerCovers: () -> Unit,
) {
    private val settings: SettingsStorage get() = settingsProvider()
    private val backend: MusicBackend get() = backendProvider()
    private val playback get() = backend.playbackController

    private companion object {
        const val KEY_RECENT_TRACKS = "recent_tracks"
        const val KEY_SEARCH_HISTORY = "search_history"
    }

    private val _recentTracks = MutableStateFlow(loadRecentTracks())
    val recentTracksFlow: StateFlow<List<TrackSummary>> = _recentTracks.asStateFlow()

    fun recentTracksSnapshot(): List<TrackSummary> = _recentTracks.value

    private var historyRecorderStarted = false
    private var fmLoaderStarted = false
    private var queueContinueWatcherStarted = false
    private var recentEnrichStarted = false

    private val _queueContinueLoading = MutableStateFlow(false)
    val queueContinueLoadingFlow: StateFlow<Boolean> = _queueContinueLoading.asStateFlow()
    private val queueContinueMutex = Mutex()

    fun clearRecentTracks() {
        _recentTracks.value = emptyList()
        runCatching { settings.remove(KEY_RECENT_TRACKS) }
    }

    fun clearSearchHistory() {
        runCatching { settings.remove(KEY_SEARCH_HISTORY) }
    }

    fun startHistoryRecorder() {
        if (historyRecorderStarted) return
        historyRecorderStarted = true
        scope.launch {
            var lastRecordedId: String? = null
            playback.state.collect { st ->
                val queueMediaId = st.queue.getOrNull(st.currentIndex)?.mediaId
                val resolved = resolveRecentTrackToRecord(st.currentTrack, queueMediaId)
                if (resolved != null && st.isPlaying && resolved.id != lastRecordedId) {
                    lastRecordedId = resolved.id
                    recordRecentTrack(resolved)
                }
            }
        }
    }

    fun personalFmSource(mode: String, subMode: String): String =
        "personal_fm:$mode:$subMode:${currentTimeMillis()}"

    fun startFmAutoLoader() {
        if (fmLoaderStarted) return
        fmLoaderStarted = true
        scope.launch {
            var lastAttempt: Pair<String, String>? = null
            playback.state.collect { st ->
                val sourceId = st.sourceId
                if (sourceId == null || (sourceId != "personal_fm" && !sourceId.startsWith("personal_fm:"))) {
                    lastAttempt = null
                    return@collect
                }
                val currentId = st.queue.getOrNull(st.currentIndex)?.mediaId ?: return@collect
                if (st.queue.size - st.currentIndex - 1 > 3) return@collect
                val attempt = sourceId to currentId
                if (lastAttempt == attempt) return@collect
                lastAttempt = attempt
                val parts = sourceId.split(':')
                val provider = activeProviderId()
                if (CPMediaId.parseOrNull(currentId)?.providerId != provider) return@collect
                val uid = AccountStore.activeUid(provider)
                val result = musicRepositoryProvider().getPersonalFmBatch(
                    targetSize = 6,
                    maxRequests = 4,
                    mode = parts.getOrElse(1) { "DEFAULT" },
                    subMode = parts.getOrElse(2) { "" },
                    excludedIds = st.queue.map { it.mediaId }.toSet(),
                )
                if (result !is BackendResult.Success) return@collect
                for (song in result.data) {
                    if (playback.state.value.sourceId != sourceId || activeProviderId() != provider ||
                        AccountStore.activeUid(provider) != uid
                    ) break
                    playback.addToQueue(toMediaId(song.id, provider))
                }
            }
        }
    }

    fun startQueueContinueWatcher() {
        if (queueContinueWatcherStarted) return
        queueContinueWatcherStarted = true
        scope.launch {
            var lastAttempt: Pair<String, Int>? = null
            playback.state.collect { st ->
                val config = AiConfigManager.instance.currentConfig
                if (!AiQueueContinueEngine.shouldAutoContinue(st, config, inListenTogetherRoom())) {
                    if (st.queue.isEmpty() || !config.queueContinueAuto) lastAttempt = null
                    return@collect
                }
                val currentId = st.queue.getOrNull(st.currentIndex)?.mediaId ?: return@collect
                val attempt = currentId to st.queue.size
                if (lastAttempt == attempt) return@collect
                lastAttempt = attempt
                scope.launch { continueListeningInternal(isAuto = true, autoPlayIfEmpty = false) }
            }
        }
    }

    fun continueListeningWithAi(autoPlayIfEmpty: Boolean = true) {
        val config = AiConfigManager.instance.currentConfig
        if (!config.isFeatureEnabled(AiFeatureId.QUEUE_CONTINUE)) {
            UiEvents.notify(stringsProvider().ai.queueContinueDisabled)
            return
        }
        scope.launch { continueListeningInternal(isAuto = false, autoPlayIfEmpty = autoPlayIfEmpty) }
    }

    fun toggleQueueContinueAuto() {
        val manager = AiConfigManager.instance
        manager.updateConfig(manager.currentConfig.copy(queueContinueAuto = !manager.currentConfig.queueContinueAuto))
    }

    private suspend fun continueListeningInternal(isAuto: Boolean, autoPlayIfEmpty: Boolean) {
        queueContinueMutex.withLock {
            val config = AiConfigManager.instance.currentConfig
            if (isAuto && !AiQueueContinueEngine.shouldAutoContinue(
                    playback.state.value, config, inListenTogetherRoom(),
                )
            ) return
            _queueContinueLoading.value = true
            try {
                val snapshot = playback.state.value
                val provider = activeProviderId()
                val uid = AccountStore.activeUid(provider)
                val result = runCatching {
                    AiQueueContinueEngine.shared.generateContinuation(
                        queue = snapshot.queue,
                        currentIndex = snapshot.currentIndex,
                        currentTrack = snapshot.currentTrack,
                        config = config,
                    )
                }.getOrElse {
                    if (!isAuto) UiEvents.notify(stringsProvider().ai.queueContinueFailed)
                    return
                }
                if (result.mediaIds.isEmpty()) {
                    if (!isAuto) UiEvents.notify(stringsProvider().ai.queueContinueEmpty)
                    return
                }
                if (activeProviderId() != provider || AccountStore.activeUid(provider) != uid) return
                val latestQueueEmpty = playback.state.value.queue.isEmpty()
                if (latestQueueEmpty) {
                    if (autoPlayIfEmpty) {
                        playback.playQueue(result.mediaIds, startIndex = 0, sourceId = "ai_continue")
                    } else {
                        return
                    }
                } else {
                    for (mediaId in result.mediaIds) {
                        if (activeProviderId() != provider || AccountStore.activeUid(provider) != uid) break
                        playback.addToQueue(mediaId)
                    }
                }
                if (!isAuto) {
                    UiEvents.notify(stringsProvider().ai.queueContinueAddedToast(result.mediaIds.size, result.reason))
                }
            } finally {
                _queueContinueLoading.value = false
            }
        }
    }

    private fun recordRecentTrack(track: TrackSummary) {
        var recorded: List<TrackSummary>? = null
        _recentTracks.update { list ->
            mergeRecentTrack(list, track, RECENT_TRACKS_LIMIT).also { recorded = it }
        }
        recorded?.let { saveRecentTracks(it) }
    }

    private fun saveRecentTracks(tracks: List<TrackSummary>) {
        runCatching {
            val array = buildJsonArray {
                tracks.forEach { t ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(t.id))
                        put("name", JsonPrimitive(t.name))
                        put("artist", JsonPrimitive(t.artist))
                        put("album", JsonPrimitive(t.album ?: ""))
                        put("coverUrl", JsonPrimitive(t.coverUrl ?: ""))
                        put("durationMs", JsonPrimitive(t.durationMs))
                        if (!t.originalMediaId.isNullOrBlank()) {
                            put("originalMediaId", JsonPrimitive(t.originalMediaId))
                        }
                    })
                }
            }
            settings.putString(KEY_RECENT_TRACKS, array.toString())
        }
    }

    private fun loadRecentTracks(): List<TrackSummary> = runCatching {
        val raw = settings.getString(KEY_RECENT_TRACKS) ?: return emptyList()
        val array = Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        array.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            fun str(key: String) = (obj[key] as? JsonPrimitive)?.content ?: ""
            val id = str("id")
            if (id.isBlank()) return@mapNotNull null
            TrackSummary(
                id = id,
                name = str("name"),
                artist = str("artist"),
                album = str("album").ifBlank { null },
                coverUrl = str("coverUrl").ifBlank { null },
                durationMs = (obj["durationMs"] as? JsonPrimitive)?.let { runCatching { it.content.toLong() }.getOrNull() } ?: 0L,
                originalMediaId = str("originalMediaId").ifBlank { null },
            )
        }.take(RECENT_TRACKS_LIMIT)
    }.getOrDefault(emptyList())

    fun startRecentTracksEnrich() {
        if (recentEnrichStarted) return
        recentEnrichStarted = true
        scope.launch(PlatformDispatchers.IO) {
            runCatching {
                val current = _recentTracks.value
                if (current.isEmpty()) return@runCatching
                val providerId = activeProviderId()
                val toFetch = current.map { t ->
                    t to if (t.id.contains("://")) t.id else "$providerId://song/${t.id}"
                }.filter { (t, mid) -> t.coverUrl.isNullOrBlank() && !mid.startsWith("local://") }
                if (toFetch.isEmpty()) return@runCatching
                val details = (backend.unifiedSource.getTrackDetails(toFetch.map { it.second }) as? BackendResult.Success)
                    ?.data?.takeIf { it.isNotEmpty() } ?: return@runCatching
                val byMediaId = details.associateBy { it.id }
                val byProviderRawId = details.associateBy { detail ->
                    val detailProvider = CPMediaId.parseOrNull(detail.id)?.providerId ?: providerId
                    detailProvider to CPMediaId.toRawResourceId(detail.id)
                }
                var mergedList: List<TrackSummary>? = null
                var changed = false
                _recentTracks.update { latest ->
                    val merged = latest.map { t ->
                        val mediaId = if (t.id.contains("://")) t.id else "$providerId://song/${t.id}"
                        val trackProvider = recentTrackProviderId(t, providerId)
                        val rawId = CPMediaId.toRawResourceId(t.id)
                        val fresh = byMediaId[mediaId] ?: byProviderRawId[trackProvider to rawId] ?: return@map t
                        if (fresh.coverUrl.isNullOrBlank()) return@map t
                        t.copy(
                            coverUrl = t.coverUrl?.takeIf { it.isNotBlank() } ?: fresh.coverUrl,
                            album = t.album ?: fresh.album,
                            artist = t.artist.ifBlank { fresh.artist },
                            durationMs = t.durationMs.takeIf { it > 0 } ?: fresh.durationMs,
                        ).also { if (it != t) changed = true }
                    }
                    mergedList = merged
                    merged
                }
                if (changed) {
                    mergedList?.let { saveRecentTracks(it) }
                    onRecentEnrichedTriggerCovers()
                }
            }
        }
    }
}
