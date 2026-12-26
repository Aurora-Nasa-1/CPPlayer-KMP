package cp.player.core.playback

import cp.player.core.BackendResult
import cp.player.core.music.DrmPlaybackInfo
import cp.player.core.music.SongUrl
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.util.PlatformSupport
import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile

/**
 * 播放媒体装载、格式解析、网络/本地回退、流缓存与预加载协同管理组件。
 *
 * 职责：
 * 1. 负责当前曲目媒体流/本地文件的解析与装载（[playCurrent]），含格式探测与异常降级重试。
 * 2. 负责无损音频流的后台离线落盘与首次拖拽时的无缝切源（[startBackgroundLocalize] / [switchToLocal]）。
 * 3. 负责装载期间的用户拖拽暂存（[deferredSeek]）与恢复播放断点接管（[restoredResume]）。
 * 4. 负责下一首歌曲的元数据、歌词与音频流后台预加载（[triggerPreloadNext]）。
 */
internal class PlaybackMediaLoader(
    private val platform: PlatformPlayer,
    private val source: UnifiedMusicSource,
    private val streamLocalizer: StreamLocalizer,
    private val lyricsLoader: PlaybackLyricsLoader,
    private val fadeController: PlaybackFadeController,
    private val favoritesManager: PlaybackFavoritesManager,
    private val scrobbler: PlaybackScrobbler,
    private val playbackModeSettings: SettingsStorage?,
    private val cacheNamespace: () -> String,
    private val cacheNamespaceForProvider: ((providerId: String) -> String)? = null,
    private val downloadedFileResolver: (mediaId: String) -> String?,
    private val downloadedTrackResolver: (mediaId: String) -> TrackSummary?,
    private val scope: CoroutineScope,
    private val getCurrentEntry: () -> PlaybackQueueManager.Entry?,
    private val getCurrentIndex: () -> Int,
    private val getSourceId: () -> String?,
    private val getNextIndex: suspend (autoAdvance: Boolean) -> Int?,
    private val getEntryAt: (index: Int) -> PlaybackQueueManager.Entry?,
    private val resolveEntry: suspend (index: Int) -> BackendResult<TrackSummary>,
    private val getState: () -> PlaybackUiState,
    private val updateState: ((PlaybackUiState) -> PlaybackUiState) -> Unit,
    private val refreshLyrics: suspend () -> Unit,
    private val persistSession: () -> Unit,
) {
    class HandoffStart(val requestedPositionMs: Long) {
        var startAtMs: Long = requestedPositionMs
    }

    private var activeHandoff: HandoffStart? = null

    fun ownsHandoff(handoff: HandoffStart): Boolean = activeHandoff === handoff

    fun finishHandoff(handoff: HandoffStart, completed: Boolean) {
        if (!ownsHandoff(handoff)) return
        activeHandoff = null
        if (!completed) {
            onCurrentRemoved()
            platform.stop()
        }
    }

    private data class PreloadAttempt(
        val mediaId: String,
        val requestedLevel: String,
        val namespace: String,
        val urlResult: CompletableDeferred<BackendResult<SongUrl>?>,
    )

    private data class ResolvedPreload(
        val mediaId: String,
        val requestedLevel: String,
        val namespace: String,
        val songUrl: SongUrl,
    )

    var qualityLevel: String = "exhigh"
        private set

    var preloadNextEnabled: Boolean = playbackModeSettings?.let {
        PlaybackSessionSettings.preloadNextEnabled(it)
    } ?: PlaybackSessionSettings.DEFAULT_PRELOAD_NEXT
        private set

    /**
     * 是否把播放过的歌曲后台写入磁盘缓存。
     *
     * 与 [preloadNextEnabled] 分开：预加载只缓冲下一首，缓存则把整首落盘供离线/复用。
     */
    var songCacheEnabled: Boolean = playbackModeSettings?.let {
        PlaybackSessionSettings.songCacheEnabled(it)
    } ?: PlaybackSessionSettings.DEFAULT_SONG_CACHE_ENABLED
        private set

    @Volatile var engineReady = false
        private set

    @Volatile var playingMediaId: String? = null
        private set

    @Volatile private var deferredSeek: Pair<String, Long>? = null
    @Volatile private var restoredResume: Pair<String, Long>? = null
    @Volatile private var localized: Pair<String, String>? = null
    @Volatile private var playingFromLocal = false
    @Volatile private var userPaused = false

    val isRetryPending: Boolean get() = retryJob?.isActive == true
    val hasActiveLoad: Boolean get() = loadJob?.isActive == true

    private var loadJob: Job? = null
    private var localizeJob: Job? = null
    private var preloadJob: Job? = null
    private var preloadLyricsJob: Job? = null
    private var retryJob: Job? = null
    private var bufferingWatchdogJob: Job? = null
    private var retryMediaId: String? = null
    private var retryAttempts = 0
    private var stallRetries = 0
    @Volatile private var activeUrlCameFromPreload = false
    @Volatile private var preloadRefreshAttempted = false
    @Volatile private var lastActualLevel: String = "exhigh"
    @Volatile private var lastProgressObservedMs = -1L
    @Volatile private var preloadAttempt: PreloadAttempt? = null
    @Volatile private var resolvedPreload: ResolvedPreload? = null
    @Volatile private var preloadedKey: String? = null
    private var loadGeneration = 0
    private var preloadGeneration = 0

    @Volatile private var lastHeaders: Map<String, String> = emptyMap()
    @Volatile private var lastMetadata: PlaybackMetadata? = null
    @Volatile private var lastDrm: DrmPlaybackInfo? = null

    fun setRestoredResume(mediaId: String, positionMs: Long) {
        restoredResume = mediaId to positionMs
    }

    fun clearRestoredResume() {
        restoredResume = null
    }

    fun shouldIgnoreEnginePosition(currentMediaId: String?): Boolean {
        if (deferredSeek != null) return true
        // 引擎尚未装载当前曲：此刻上报的位置 / 时长仍属于上一首。换曲窗口里若采纳，
        // 会把刚复位的进度条又拖回上一首断开的时间（FM 队列条目懒解析，窗口更长）。
        if (!engineReady) return true
        if (restoredResume?.first == currentMediaId) return true
        return false
    }

    fun setQuality(level: String) {
        if (level.isBlank()) return
        if (qualityLevel == level) return
        qualityLevel = level
        updateState { it.copy(qualityLevel = level) }
        cancelPreload()
        triggerPreloadNext()
    }

    fun setPreloadNext(enabled: Boolean) {
        preloadNextEnabled = enabled
        playbackModeSettings?.putString(PlaybackSessionSettings.KEY_PRELOAD_NEXT, enabled.toString())
        if (!enabled) {
            cancelPreload()
        } else {
            triggerPreloadNext()
        }
    }

    fun setSongCacheEnabled(enabled: Boolean) {
        songCacheEnabled = enabled
        playbackModeSettings?.putString(PlaybackSessionSettings.KEY_SONG_CACHE_ENABLED, enabled.toString())
        if (!enabled) {
            localizeJob?.cancel()
            localizeJob = null
            if (getState().isLocalizing) updateState { it.copy(isLocalizing = false) }
        }
    }

    fun preloadNext() {
        triggerPreloadNext()
    }

    fun onQueueReplaced() {
        activeHandoff = null
        userPaused = false
        cancelRetry()
        cancelBufferingWatchdog()
        cancelPreload()
        loadJob?.cancel()
        loadGeneration++
        restoredResume = null
        activeUrlCameFromPreload = false
        preloadRefreshAttempted = false
        stallRetries = 0
        lastProgressObservedMs = -1L
    }

    fun onQueueCleared() {
        activeHandoff = null
        userPaused = false
        cancelRetry()
        cancelBufferingWatchdog()
        cancelPreload()
        loadJob?.cancel()
        loadGeneration++
        engineReady = false
        deferredSeek = null
        playingMediaId = null
        localizeJob?.cancel()
        localized = null
        playingFromLocal = false
        lastDrm = null
        activeUrlCameFromPreload = false
        preloadRefreshAttempted = false
        stallRetries = 0
        lastProgressObservedMs = -1L
    }

    fun onCurrentRemoved() {
        activeHandoff = null
        userPaused = false
        cancelRetry()
        cancelBufferingWatchdog()
        cancelPreload()
        loadJob?.cancel()
        loadGeneration++
        engineReady = false
        deferredSeek = null
        playingMediaId = null
        lastDrm = null
        activeUrlCameFromPreload = false
        preloadRefreshAttempted = false
        stallRetries = 0
        lastProgressObservedMs = -1L
    }

    fun onUserPaused() {
        userPaused = true
        cancelRetry()
        cancelBufferingWatchdog()
        if (!engineReady && loadJob?.isActive == true) {
            loadJob?.cancel()
            loadGeneration++
        }
        if (getState().isBuffering) {
            updateState { it.copy(isBuffering = false) }
        }
    }

    fun onUserResumed() {
        userPaused = false
        val ready = resolvedPreload
        if (ready != null && !isPreloadUsable(ready.songUrl)) {
            cancelPreload()
        }
        if (engineReady && preloadNextEnabled && preloadedKey == null && preloadJob?.isActive != true) {
            triggerPreloadNext()
        }
    }

    fun onNativeTrackStarted(mediaId: String, summary: TrackSummary?) {
        val nativePreload = resolvedPreload?.takeIf { it.mediaId == mediaId }
        activeHandoff = null
        cancelRetry()
        cancelBufferingWatchdog()
        cancelPreload()
        fadeController.onNativeTrackStarted()
        loadJob?.cancel()
        scrobbler.flush()
        scrobbler.resetCounts()
        scrobbler.setActiveTrack(mediaId, summary, getSourceId() ?: summary?.album ?: "0")
        playingMediaId = mediaId
        preloadedKey = null
        engineReady = true
        deferredSeek = null
        restoredResume = null
        localized = null
        playingFromLocal = false
        lastDrm = null
        activeUrlCameFromPreload = nativePreload != null
        preloadRefreshAttempted = false
        stallRetries = 0
        lastProgressObservedMs = -1L
        loadGeneration++
        if (nativePreload != null) {
            startNativeTransitionLocalize(mediaId, summary, nativePreload, loadGeneration)
        }
        triggerPreloadNext()
    }

    fun cancelAll() {
        activeHandoff = null
        cancelRetry()
        cancelBufferingWatchdog()
        cancelPreload()
        loadJob?.cancel()
        localizeJob?.cancel()
        engineReady = false
        deferredSeek = null
        lastDrm = null
        activeUrlCameFromPreload = false
        preloadRefreshAttempted = false
        stallRetries = 0
        lastProgressObservedMs = -1L
    }

    fun onPlatformError(message: String): Boolean {
        cancelBufferingWatchdog()
        if (userPaused) return false
        val mediaId = playingMediaId ?: getCurrentEntry()?.mediaId ?: return false
        return schedulePlaybackRetry(mediaId, loadGeneration, message, requirePlatformError = true)
    }

    /** Cancel pending error/stall retries when the engine recovers, and ensure next preload is armed. */
    fun onPlatformRecovered() {
        retryJob?.cancel()
        retryJob = null
        cancelBufferingWatchdog()
        stallRetries = 0
        if (!userPaused && engineReady && preloadNextEnabled && preloadedKey == null && preloadJob?.isActive != true) {
            triggerPreloadNext()
        }
    }

    fun onPlatformNotBuffering() {
        cancelBufferingWatchdog()
    }

    fun onPlaybackProgress(positionMs: Long) {
        if (positionMs < 0L) return
        val prev = lastProgressObservedMs
        lastProgressObservedMs = positionMs
        if (prev >= 0L && positionMs > prev) {
            stallRetries = 0
        }
    }

    internal var bufferingStallTimeoutMs: Long = BUFFERING_STALL_TIMEOUT_MS

    /**
     * Bounded watchdog for async engines (Media3 / Flick / Desktop Hi-Res) that enter Buffering
     * and never transition to Playing or Error (e.g. hung CDN, stale preload, dropped Playing event).
     */
    fun onPlatformBuffering() {
        if (userPaused) return
        val mediaId = playingMediaId ?: getCurrentEntry()?.mediaId ?: return
        if (bufferingWatchdogJob?.isActive == true) return
        val expectedGen = loadGeneration
        val startPos = maxOf(lastProgressObservedMs, getState().positionMs).coerceAtLeast(0L)
        bufferingWatchdogJob = scope.launch {
            var baselinePos = startPos
            while (true) {
                delay(bufferingStallTimeoutMs)
                if (userPaused || loadGeneration != expectedGen || playingMediaId != mediaId ||
                    getCurrentEntry()?.mediaId != mediaId
                ) {
                    return@launch
                }
                if (platform.state.value != PlatformPlaybackState.Buffering) {
                    return@launch
                }
                // Wait while metadata/URL resolution in loadJob is still actively running.
                if (!engineReady && loadJob?.isActive == true) {
                    continue
                }
                val observedPos = maxOf(lastProgressObservedMs, getState().positionMs).coerceAtLeast(0L)
                if (observedPos > baselinePos + PROGRESS_ALIVE_DELTA_MS) {
                    baselinePos = observedPos
                    stallRetries = 0
                    continue
                }
                bufferingWatchdogJob = null
                handleBufferingStall(mediaId, expectedGen, cacheNamespaceOf(mediaId))
                return@launch
            }
        }
    }

    private suspend fun handleBufferingStall(mediaId: String, expectedGen: Int, namespace: String) {
        if (userPaused || loadGeneration != expectedGen || playingMediaId != mediaId) return
        if (activeUrlCameFromPreload && !preloadRefreshAttempted) {
            preloadRefreshAttempted = true
            playCurrent(activeHandoff, isAutoRetry = true)
            return
        }
        if (stallRetries < MAX_STALL_RETRIES) {
            stallRetries++
            playCurrent(activeHandoff, isAutoRetry = true)
            return
        }
        if (lastActualLevel != "standard") {
            val downgraded = retryWithStandardQuality(mediaId, expectedGen, namespace)
            if (downgraded) return
        }
        deferredSeek = null
        platform.stop()
        playingMediaId = null
        updateState { it.copy(isBuffering = false, error = "加载超时，请重试") }
    }

    private fun cancelBufferingWatchdog() {
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogJob = null
    }

    private fun schedulePlaybackRetry(
        mediaId: String,
        expectedGeneration: Int,
        message: String,
        requirePlatformError: Boolean,
    ): Boolean {
        val isTransient = PlaybackRetryPolicy.isTransient(message)
        val isExpiredUrl = PlaybackRetryPolicy.isExpiredUrlError(message)
        val isEngineOpen = PlaybackRetryPolicy.isEngineOpenError(message)
        val canRefreshPreload = activeUrlCameFromPreload && !preloadRefreshAttempted
        if (!isTransient && !isExpiredUrl && !isEngineOpen && !canRefreshPreload) return false
        if (userPaused) return false
        if (retryMediaId != mediaId) {
            retryJob?.cancel()
            retryMediaId = mediaId
            retryAttempts = 0
        }
        val maxAttempts = if (isTransient) 2 else 1
        if (retryAttempts >= maxAttempts) return false
        if (canRefreshPreload) preloadRefreshAttempted = true
        val attempt = ++retryAttempts
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(PlaybackRetryPolicy.retryDelayMs(attempt))
            if (userPaused || loadGeneration != expectedGeneration || playingMediaId != mediaId ||
                getCurrentEntry()?.mediaId != mediaId
            ) return@launch
            if (requirePlatformError &&
                (platform.state.value == PlatformPlaybackState.Playing ||
                    platform.state.value == PlatformPlaybackState.Paused)
            ) return@launch
            retryJob = null
            playCurrent(activeHandoff, isAutoRetry = true)
        }
        return true
    }

    private fun cancelRetry() {
        retryJob?.cancel()
        retryJob = null
        retryMediaId = null
        retryAttempts = 0
    }

    private fun cancelPreload() {
        preloadGeneration++
        preloadJob?.cancel()
        preloadJob = null
        preloadLyricsJob?.cancel()
        preloadLyricsJob = null
        preloadAttempt?.urlResult?.complete(null)
        preloadAttempt = null
        resolvedPreload = null
        preloadedKey = null
    }

    fun requestSeek(positionMs: Long) {
        val mediaId = getCurrentEntry()?.mediaId ?: return
        val target = clampSeek(positionMs)
        if (!engineReady) {
            deferredSeek = mediaId to target
            updateState { it.copy(positionMs = target, activeLyricIndex = computeLyricIndex(it.lyrics, target)) }
            return
        }
        val local = localized?.takeIf { it.first == mediaId }?.second
        // 引擎能直接定位 http(s) 流时，不要再为了「让拖动生效」而把播放源切成本地副本：
        // 那会重新 load 一次、打断正在播的流并产生咔哒。切本地是旧引擎
        // （FLAC over HTTP 无法 seek）时代的兜底，现在只在它确实做不到时启用。
        if (local != null && !playingFromLocal && !platform.supportsSeekableRemoteStreams) {
            playingFromLocal = true
            engineReady = false
            deferredSeek = null
            updateState { it.copy(positionMs = target, activeLyricIndex = computeLyricIndex(it.lyrics, target)) }
            scope.launch { switchToLocal(mediaId, local, target) }
            return
        }
        deferredSeek = null
        platform.seekTo(target)
        if (platform.supportsGaplessQueue) {
            preloadedKey = null
            triggerPreloadNext()
        }
    }

    private suspend fun switchToLocal(mediaId: String, path: String, target: Long) {
        val gen = loadGeneration
        // A local cache file is always a clear copy; never carry DRM state over.
        lastDrm = null
        try {
            platform.load(
                path,
                startPositionMs = target,
                headers = lastHeaders,
                metadata = lastMetadata,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            if (loadGeneration != gen) return
            playingFromLocal = false
            localized = null
            engineReady = true
            platform.seekTo(target)
            return
        }
        if (loadGeneration != gen) return
        engineReady = true
        consumeDeferredSeek(mediaId)?.let { platform.seekTo(it) }
    }

    fun clampSeek(positionMs: Long): Long {
        val target = positionMs.coerceAtLeast(0L)
        val duration = effectiveDurationMs()
        return if (duration > 0L) target.coerceIn(0L, duration) else target
    }

    fun effectiveDurationMs(): Long =
        getState().durationMs.takeIf { it > 0L }
            ?: getState().currentTrack?.durationMs?.takeIf { it > 0L }
            ?: 0L

    fun consumeDeferredSeek(mediaId: String): Long? {
        val pending = deferredSeek
        deferredSeek = null
        return pending?.takeIf { it.first == mediaId }?.second
    }

    fun triggerPreloadNext() {
        if (!preloadNextEnabled) return
        if (getState().repeatMode == RepeatMode.ONE) {
            cancelPreload()
            return
        }
        val currentGen = loadGeneration
        preloadJob?.cancel()
        preloadJob = null
        preloadAttempt?.urlResult?.complete(null)
        preloadAttempt = null
        val requestGeneration = ++preloadGeneration
        preloadJob = scope.launch {
            delay(1200)
            if (loadGeneration != currentGen) return@launch

            val nextIndex = getNextIndex(true) ?: return@launch
            if (nextIndex == getCurrentIndex()) return@launch
            val targetEntry = getEntryAt(nextIndex) ?: return@launch
            val nextMediaId = targetEntry.mediaId
            val requestedLevel = qualityLevel
            val namespace = cacheNamespaceOf(nextMediaId)
            val requestKey = cacheKeyOf(nextMediaId, requestedLevel, namespace)
            fun isCurrentRequest() = preloadGeneration == requestGeneration &&
                (loadGeneration == currentGen || getCurrentEntry()?.mediaId == nextMediaId) &&
                qualityLevel == requestedLevel && cacheNamespaceOf(nextMediaId) == namespace
            if (preloadedKey == requestKey && resolvedPreload?.let { isPreloadUsable(it.songUrl) } != false) {
                return@launch
            }
            if (resolvedPreload?.let {
                    it.mediaId == nextMediaId && it.requestedLevel == requestedLevel &&
                        it.namespace == namespace && isPreloadUsable(it.songUrl)
                } != true
            ) {
                resolvedPreload = null
                preloadedKey = null
            }

            var detailResult: BackendResult<TrackSummary>? = null
            if (targetEntry.summary == null && getCurrentEntry()?.mediaId != nextMediaId) {
                detailResult = resolveEntry(nextIndex)
            }
            val summary = targetEntry.summary ?: (detailResult as? BackendResult.Success)?.data

            if (!isCurrentRequest()) return@launch

            val downloadedNext = downloadedFileResolver(nextMediaId)
            if (downloadedNext != null) {
                if (!platform.supportsGaplessQueue) {
                    preloadedKey = requestKey
                    launchPreloadLyrics(nextMediaId, summary, requestGeneration, currentGen, requestedLevel, namespace)
                    return@launch
                }
                val queued = platform.queueNext(nextMediaId, downloadedNext, emptyMap())
                if (queued) {
                    preloadedKey = requestKey
                } else if (isCurrentRequest()) {
                    delay(QUEUE_NEXT_RETRY_DELAY_MS)
                    if (isCurrentRequest() && platform.queueNext(nextMediaId, downloadedNext, emptyMap())) {
                        preloadedKey = requestKey
                    }
                }
                launchPreloadLyrics(nextMediaId, summary, requestGeneration, currentGen, requestedLevel, namespace)
                return@launch
            }

            val attempt = PreloadAttempt(
                mediaId = nextMediaId,
                requestedLevel = requestedLevel,
                namespace = namespace,
                urlResult = CompletableDeferred(),
            )
            preloadAttempt = attempt
            val urlResult = try {
                PlaybackRetryPolicy.retryTransient(
                    isCurrent = { isCurrentRequest() },
                    request = { source.preloadTrack(nextMediaId, level = requestedLevel) },
                )
            } catch (e: CancellationException) {
                attempt.urlResult.complete(null)
                if (preloadAttempt === attempt) preloadAttempt = null
                throw e
            } catch (e: Throwable) {
                val failed = BackendResult.Error(e.message ?: e::class.simpleName.orEmpty())
                attempt.urlResult.complete(failed)
                if (preloadAttempt === attempt) preloadAttempt = null
                return@launch
            }
            if (!isCurrentRequest()) {
                attempt.urlResult.complete(null)
                if (preloadAttempt === attempt) preloadAttempt = null
                return@launch
            }
            val songUrl = urlResult.getOrNull()?.takeIf(::isPreloadUsable)
            if (songUrl == null) {
                attempt.urlResult.complete(urlResult)
                if (preloadAttempt === attempt) preloadAttempt = null
                return@launch
            }
            resolvedPreload = ResolvedPreload(nextMediaId, requestedLevel, namespace, songUrl)
            attempt.urlResult.complete(urlResult)
            if (preloadAttempt === attempt) preloadAttempt = null
            // Encrypted streams must never enter the disk cache, the gapless
            // queue or the background localizer: those paths only understand
            // clear bytes and would either fail or persist ciphertext.
            if (songUrl.drm != null) {
                launchPreloadLyrics(nextMediaId, summary, requestGeneration, currentGen, requestedLevel, namespace)
                return@launch
            }
            val actualLevel = songUrl.level.ifBlank { requestedLevel }
            val cacheKey = cacheKeyOf(nextMediaId, actualLevel, namespace)

            val headers = buildMap {
                songUrl.headers?.let { putAll(it) }
                songUrl.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            }

            if (!isCurrentRequest()) return@launch

            if (platform.supportsGaplessQueue) {
                val cached = downloadedNext ?: streamLocalizer.cachedPath(cacheKey)
                val preloadMetadata = PlaybackMetadata(
                    id = nextMediaId,
                    title = summary?.name.orEmpty(),
                    artist = summary?.artist,
                    album = summary?.album,
                    coverUrl = summary?.coverUrl,
                    durationMs = summary?.durationMs ?: 0L,
                    cacheKey = cacheKey,
                )
                suspend fun tryQueue(): Boolean = if (cached != null) {
                    platform.queueNext(nextMediaId, cached, headers)
                } else {
                    // 远程预取必须带上稳定缓存键与展示元信息：Media3 会在排队阶段
                    // 把下一首写进磁盘缓存，缺这两样就会落成「未知曲目」且无法复用。
                    platform.queueNext(nextMediaId, songUrl.url, headers, cacheKey, preloadMetadata)
                }
                val queued = tryQueue()
                if (queued) {
                    preloadedKey = requestKey
                } else if (isCurrentRequest() && isPreloadUsable(songUrl)) {
                    // 异步引擎可能尚未完成当前曲目装载（如 Media3 仍 IDLE 或 Rust 仍在开流），
                    // 短暂等待后补排一次，避免本曲剩余时间内一直没有无缝衔接/预缓冲。
                    delay(QUEUE_NEXT_RETRY_DELAY_MS)
                    if (isCurrentRequest() && isPreloadUsable(songUrl) && tryQueue()) {
                        preloadedKey = requestKey
                    }
                }
                launchPreloadLyrics(nextMediaId, summary, requestGeneration, currentGen, requestedLevel, namespace)
                return@launch
            }

            val localizing = songCacheEnabled && streamLocalizer.isLocalizing(actualLevel)
            if (localizing && streamLocalizer.cachedPath(cacheKey) == null) {
                val meta = summary?.let { SongCacheMeta(title = it.name, artist = it.artist) }
                streamLocalizer.preload(
                    url = songUrl.url,
                    cacheKey = cacheKey,
                    headers = headers,
                    meta = meta,
                )
            }

            if (isCurrentRequest()) {
                preloadedKey = requestKey
                launchPreloadLyrics(nextMediaId, summary, requestGeneration, currentGen, requestedLevel, namespace)
            }
        }
    }

    private fun launchPreloadLyrics(
        nextMediaId: String,
        summary: TrackSummary?,
        requestGeneration: Int,
        currentGen: Int,
        requestedLevel: String,
        namespace: String,
    ) {
        preloadLyricsJob?.cancel()
        preloadLyricsJob = scope.launch {
            if (preloadGeneration != requestGeneration ||
                (loadGeneration != currentGen && getCurrentEntry()?.mediaId != nextMediaId) ||
                qualityLevel != requestedLevel ||
                cacheNamespaceOf(nextMediaId) != namespace
            ) {
                return@launch
            }
            try {
                lyricsLoader.loadLyrics(nextMediaId, summary)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 歌词预取失败不影响下一首音频预加载。
            }
        }
    }

    suspend fun playCurrent(
        handoff: HandoffStart? = null,
        isAutoRetry: Boolean = false,
        advanceNavSeq: () -> Unit = {},
    ) {
        val entry = getCurrentEntry() ?: return
        activeHandoff = handoff
        userPaused = false
        cancelBufferingWatchdog()
        val requestedLevel = qualityLevel
        val namespace = cacheNamespaceOf(entry.mediaId)
        val pendingPreload = if (!isAutoRetry) {
            preloadAttempt?.takeIf {
                it.mediaId == entry.mediaId && it.requestedLevel == requestedLevel && it.namespace == namespace
            }
        } else {
            null
        }
        val readyPreload = if (!isAutoRetry) {
            resolvedPreload?.takeIf {
                it.mediaId == entry.mediaId && it.requestedLevel == requestedLevel && it.namespace == namespace
            }
        } else {
            null
        }
        if (pendingPreload == null && readyPreload == null) cancelPreload()
        retryJob?.cancel()
        retryJob = null
        if (!isAutoRetry || retryMediaId != entry.mediaId) {
            retryMediaId = entry.mediaId
            retryAttempts = 0
            preloadRefreshAttempted = false
            stallRetries = 0
        }
        activeUrlCameFromPreload = false
        fadeController.onTrackPreparing()
        advanceNavSeq()
        engineReady = false
        loadJob?.cancel()
        scrobbler.flush()
        scrobbler.resetCounts()
        scrobbler.setActiveTrack(entry.mediaId, entry.summary, getSourceId() ?: entry.summary?.album ?: "0")
        val previousMediaId = playingMediaId
        playingMediaId = entry.mediaId
        // 换曲立即复位进度：新曲的详情 / 播放地址可能还要异步解析（FM 自动补充的队列条目
        // 是懒解析的），若不先清零，进度条会继续沿用上一首的秒数，看起来像从上一首断开的
        // 位置接着播。同曲重载（重试 / 恢复会话）保留当前位置，不走清零。
        val samePlayback = (previousMediaId != null && previousMediaId == entry.mediaId) ||
            restoredResume?.first == entry.mediaId
        if (!samePlayback) {
            lastProgressObservedMs = -1L
            updateState { it.copy(positionMs = 0L, activeLyricIndex = -1) }
        }
        val gen = ++loadGeneration
        loadJob = scope.launch {
            fun emit(u: PlaybackUiState) { if (loadGeneration == gen) updateState { u } }

            val mediaId = entry.mediaId
            val downloadedSummary = downloadedTrackResolver(mediaId)
            var detailResult: BackendResult<TrackSummary>? = null
            if (entry.summary == null && downloadedSummary != null) {
                entry.summary = downloadedSummary
            } else if (entry.summary == null) {
                detailResult = resolveEntry(getCurrentIndex())
            }
            var summary = entry.summary ?: downloadedSummary ?: (detailResult as? BackendResult.Success)?.data
            if (summary == null) {
                // findByMediaId 只查旁车索引；别在这里用 entries() —— 那会列目录 + 解析标签。
                summary = streamLocalizer.findByMediaId(mediaId, namespace)?.let { cacheEntry ->
                    TrackSummary(
                        id = mediaId,
                        name = cacheEntry.title?.ifBlank { null } ?: "离线曲目",
                        artist = cacheEntry.artist.orEmpty(),
                        album = "",
                        coverUrl = null,
                        durationMs = 0L,
                    ).also { entry.summary = it }
                }
            }
            scrobbler.updateActiveSummary(mediaId, summary, getSourceId())
            if (restartIfSourceChanged(mediaId, namespace, gen)) return@launch
            val currentLyrics = getState().lyrics
            val sameSong = previousMediaId != null &&
                previousMediaId == mediaId &&
                currentLyrics is LyricsState.Success
            emit(
                getState().copy(
                    currentTrack = summary,
                    currentIndex = getCurrentIndex(),
                    sourceId = getSourceId(),
                    lyrics = if (sameSong) currentLyrics else LyricsState.Loading,
                    activeLyricIndex = if (sameSong) computeLyricIndex(currentLyrics, getState().positionMs) else -1,
                    durationMs = summary?.durationMs?.takeIf { d -> d > 0 } ?: 0L,
                    positionMs = if (sameSong) getState().positionMs else 0L,
                    error = if (summary == null) "无法获取曲目信息" else null,
                    isBuffering = summary != null,
                    isLocalizing = false,
                )
            )
            if (!sameSong) {
                refreshLyrics()
            }
            if (summary == null) {
                deferredSeek = null
                platform.stop()
                playingMediaId = null
                return@launch
            }
            favoritesManager.ensureFavoritesLoaded()
            emit(getState().copy(
                isFavorite = favoritesManager.isFavorite(mediaId),
            ))
            val downloadedLocal = downloadedFileResolver(mediaId)
            if (downloadedLocal != null && (pendingPreload != null || readyPreload != null)) {
                cancelPreload()
            }
            var usedPreloadedUrl = false
            val finalSongUrl: SongUrl = if (downloadedLocal != null) {
                val ext = downloadedLocal.substringAfterLast('.', "").lowercase()
                val inferredCodec = when (ext) {
                    "flac" -> "FLAC"
                    "wav" -> "WAV"
                    "mp3" -> "MP3"
                    "aac", "m4a" -> "AAC"
                    "ogg" -> "OGG"
                    else -> ext.uppercase().takeIf { it.isNotBlank() } ?: "MP3"
                }
                val inferredLevel = when (inferredCodec) {
                    "FLAC", "WAV" -> "lossless"
                    else -> requestedLevel
                }
                SongUrl(
                    url = downloadedLocal,
                    level = inferredLevel,
                    sizeBytes = PlatformSupport.fileSize(downloadedLocal),
                    expireAt = null,
                    codec = inferredCodec,
                )
            } else {
                var preloadedSongUrl = readyPreload?.songUrl?.takeIf(::isPreloadUsable)
                if (preloadedSongUrl == null && pendingPreload != null) {
                    val pendingResult = withTimeoutOrNull(1_500L) { pendingPreload.urlResult.await() }
                    preloadedSongUrl = (pendingResult as? BackendResult.Success)?.data
                        ?.takeIf(::isPreloadUsable)
                }
                if (pendingPreload != null || readyPreload != null) {
                    pendingPreload?.urlResult?.complete(null)
                    if (preloadAttempt === pendingPreload) preloadAttempt = null
                    preloadJob?.cancel()
                    preloadJob = null
                    if (resolvedPreload?.let {
                            it.mediaId == mediaId && it.requestedLevel == requestedLevel && it.namespace == namespace
                        } == true
                    ) resolvedPreload = null
                    preloadedKey = null
                }
                usedPreloadedUrl = preloadedSongUrl != null
                var urlResult = if (preloadedSongUrl != null) {
                    BackendResult.Success(preloadedSongUrl)
                } else {
                    PlaybackRetryPolicy.retryTransient(
                        isCurrent = { loadGeneration == gen && cacheNamespaceOf(mediaId) == namespace },
                        request = { source.getSongUrl(mediaId, level = requestedLevel) },
                    )
                }
                if (restartIfSourceChanged(mediaId, namespace, gen)) return@launch
                var remoteSongUrl = urlResult.getOrNull()
                if (urlResult !is BackendResult.Unsupported &&
                    (remoteSongUrl == null || remoteSongUrl.url.isBlank()) &&
                    requestedLevel != "standard"
                ) {
                    val fallbackResult = PlaybackRetryPolicy.retryTransient(
                        isCurrent = { loadGeneration == gen && cacheNamespaceOf(mediaId) == namespace },
                        request = { source.getSongUrl(mediaId, level = "standard") },
                    )
                    if (restartIfSourceChanged(mediaId, namespace, gen)) return@launch
                    val fallbackUrl = fallbackResult.getOrNull()
                    if (fallbackUrl != null && fallbackUrl.url.isBlank().not()) {
                        urlResult = fallbackResult
                        remoteSongUrl = fallbackUrl
                        usedPreloadedUrl = false
                    }
                }
                if (remoteSongUrl != null && remoteSongUrl.url.isNotBlank()) {
                    remoteSongUrl
                } else {
                    val actualLevelBeforeFallback = remoteSongUrl?.level?.ifBlank { requestedLevel } ?: requestedLevel
                    val tempCacheKey = cacheKeyOf(mediaId, actualLevelBeforeFallback, namespace)
                    val cachedStream = streamLocalizer.cachedPath(tempCacheKey)
                        ?: streamLocalizer.findByMediaId(mediaId, namespace)?.let { streamLocalizer.entryPath(it.id) }
                    if (cachedStream != null) {
                        usedPreloadedUrl = false
                        val ext = cachedStream.substringAfterLast('.', "").lowercase()
                        val inferredLevel = if (ext == "flac") "lossless" else "standard"
                        SongUrl(
                            url = cachedStream,
                            level = inferredLevel,
                            sizeBytes = PlatformSupport.fileSize(cachedStream),
                            expireAt = null,
                            codec = if (ext == "flac") "FLAC" else "MP3",
                        )
                    } else {
                        deferredSeek = null
                        platform.stop()
                        playingMediaId = null
                        val errMsg = (urlResult as? BackendResult.Error)?.message
                            ?: (urlResult as? BackendResult.Unsupported)?.message
                        // A missing cache entry is expected; only the failed Provider lookup is an error.
                        val hint = if (PlaybackRetryPolicy.isTransient(urlResult)) {
                            "播放地址暂时不可用，且当前没有离线缓存"
                        } else {
                            errMsg ?: "无法获取播放地址"
                        }
                        emit(getState().copy(
                            isBuffering = false,
                            error = hint,
                        ))
                        return@launch
                    }
                }
            }
            activeUrlCameFromPreload = usedPreloadedUrl
            val actualLevel = finalSongUrl.level.ifBlank { requestedLevel }
            lastActualLevel = actualLevel
            val resolvedFormat = AudioFormatInfo(
                codecName = finalSongUrl.codec?.uppercase() ?: when (actualLevel) {
                    "lossless", "hires", "jymaster" -> "FLAC"
                    else -> "MP3"
                },
                bitrate = finalSongUrl.bitrate ?: when (actualLevel) {
                    "standard" -> 128000
                    "higher" -> 192000
                    "exhigh" -> 320000
                    "lossless" -> 999000
                    else -> null
                },
                bitDepth = when (actualLevel) {
                    "hires", "jymaster" -> 24
                    "lossless" -> 16
                    else -> null
                },
                sampleRate = when (actualLevel) {
                    "hires" -> 96000
                    "lossless", "exhigh", "higher", "standard" -> 44100
                    else -> null
                },
            )
            emit(getState().copy(
                qualityLevel = actualLevel,
                formatInfo = platform.formatInfo.value ?: resolvedFormat,
                sourceQualityKey = finalSongUrl.qualityKey ?: actualLevel,
                sourceQualityLabel = finalSongUrl.qualityLabel,
            ))
            val headers = buildMap<String, String> {
                finalSongUrl.headers?.let { putAll(it) }
                finalSongUrl.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            }
            val resume = restoredResume
            val retryPos = if (isAutoRetry && previousMediaId == mediaId) {
                getState().positionMs.takeIf { it > 0L }
            } else {
                null
            }
            val startAt = handoff?.let { clampSeek(it.requestedPositionMs).also { start -> it.startAtMs = start } }
                ?: consumeDeferredSeek(mediaId)
                ?: resume?.takeIf { it.first == mediaId }?.second
                ?: retryPos?.let(::clampSeek)
                ?: 0L
            val cacheKey = cacheKeyOf(mediaId, actualLevel, namespace)
            val drm = finalSongUrl.drm
            val isLocalFile = !finalSongUrl.url.startsWith("http://", ignoreCase = true) && !finalSongUrl.url.startsWith("https://", ignoreCase = true)
            val localizing = drm == null && streamLocalizer.isLocalizing(actualLevel)
            val cachedLocal = when {
                drm != null -> null
                isLocalFile -> finalSongUrl.url
                localizing -> streamLocalizer.cachedPath(cacheKey)
                else -> null
            }
            if (cachedLocal != null && !isLocalFile) {
                streamLocalizer.recordMetadata(cacheKey, SongCacheMeta(title = summary.name, artist = summary.artist))
            }
            localizeJob?.cancel()
            localized = cachedLocal?.let { mediaId to it }
            playingFromLocal = cachedLocal != null
            val metadata = PlaybackMetadata(
                id = mediaId,
                title = summary.name,
                artist = summary.artist,
                album = summary.album,
                coverUrl = summary.coverUrl,
                durationMs = summary.durationMs,
                cacheKey = cacheKey,
            )
            lastHeaders = headers
            lastMetadata = metadata
            lastDrm = drm
            try {
                if (restartIfSourceChanged(mediaId, namespace, gen)) return@launch
                val effectivePlayUrl = if (isLocalFile) finalSongUrl.url else (cachedLocal ?: finalSongUrl.url)
                fadeController.armFadeIn()
                if (drm != null) {
                    if (!platform.supportsDrm) {
                        throw UnsupportedOperationException("DRM playback is not supported on this platform")
                    }
                    platform.loadDrm(
                        effectivePlayUrl,
                        drm,
                        startPositionMs = startAt,
                        headers = headers,
                        metadata = metadata,
                    )
                } else {
                    platform.load(
                        effectivePlayUrl,
                        startPositionMs = startAt,
                        headers = headers,
                        metadata = metadata,
                    )
                }
                if (restartIfSourceChanged(mediaId, namespace, gen)) return@launch
                val postLoadState = platform.state.value
                if (postLoadState is PlatformPlaybackState.Error) {
                    throw IllegalStateException(postLoadState.message)
                }
                if (restoredResume?.first == mediaId) restoredResume = null
                engineReady = true
                if (userPaused) {
                    platform.pause()
                    emit(getState().copy(isBuffering = false))
                    return@launch
                }
                consumeDeferredSeek(mediaId)?.let { platform.seekTo(it) }
                platform.play()
                if (platform.state.value == PlatformPlaybackState.Buffering) {
                    onPlatformBuffering()
                }
                fadeController.startFadeIn()
                persistSession()
                if (drm == null && localizing && cachedLocal == null && !isLocalFile &&
                    songCacheEnabled
                ) {
                    startBackgroundLocalize(
                        mediaId = mediaId,
                        cacheKey = cacheKey,
                        url = finalSongUrl.url,
                        headers = headers,
                        gen = gen,
                        meta = SongCacheMeta(title = summary.name, artist = summary.artist),
                        namespace = namespace,
                    )
                }
                triggerPreloadNext()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (restartIfSourceChanged(mediaId, namespace, gen)) return@launch
                val msg = e.message ?: e::class.simpleName ?: "Playback error"
                if (schedulePlaybackRetry(mediaId, gen, msg, requirePlatformError = false)) {
                    emit(getState().copy(isBuffering = true, error = null))
                    return@launch
                }
                if (actualLevel != "standard") {
                    val retried = retryWithStandardQuality(mediaId, gen, namespace)
                    if (retried) return@launch
                }
                deferredSeek = null
                platform.stop()
                playingMediaId = null
                emit(getState().copy(isBuffering = false, error = msg))
            }
        }
    }

    private fun startBackgroundLocalize(
        mediaId: String,
        cacheKey: String,
        url: String,
        headers: Map<String, String>,
        gen: Int,
        meta: SongCacheMeta?,
        namespace: String,
    ) {
        localizeJob?.cancel()
        val rawLevel = cacheKey.substringAfterLast('@', "")
        val isLossless = rawLevel.substringBefore('#') in StreamLocalizer.LOSSLESS_LEVELS
        val affectsPlayback = isLossless && !platform.supportsSeekableRemoteStreams
        if (affectsPlayback) {
            updateState { it.copy(isLocalizing = true) }
        }
        localizeJob = scope.launch {
            if (loadGeneration != gen) return@launch
            if (cacheNamespaceOf(mediaId) != namespace) {
                if (affectsPlayback) updateState { it.copy(isLocalizing = false) }
                return@launch
            }
            val path = streamLocalizer.localize(url, cacheKey, headers, meta)
            if (loadGeneration != gen) return@launch
            if (path != null && cacheNamespaceOf(mediaId) == namespace) localized = mediaId to path
            if (affectsPlayback) updateState { it.copy(isLocalizing = false) }
        }
    }

    private fun startNativeTransitionLocalize(
        mediaId: String,
        summary: TrackSummary?,
        preload: ResolvedPreload,
        gen: Int,
    ) {
        if (!songCacheEnabled) return
        val songUrl = preload.songUrl
        if (songUrl.drm != null) return
        if (cacheNamespaceOf(mediaId) != preload.namespace) return
        val actualLevel = songUrl.level.ifBlank { preload.requestedLevel }
        if (!streamLocalizer.isLocalizing(actualLevel)) return
        if (!songUrl.url.startsWith("http://", ignoreCase = true) &&
            !songUrl.url.startsWith("https://", ignoreCase = true)
        ) {
            return
        }
        val cacheKey = cacheKeyOf(mediaId, actualLevel, preload.namespace)
        if (streamLocalizer.cachedPath(cacheKey) != null) return
        val headers = buildMap {
            songUrl.headers?.let { putAll(it) }
            songUrl.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }
        startBackgroundLocalize(
            mediaId = mediaId,
            cacheKey = cacheKey,
            url = songUrl.url,
            headers = headers,
            gen = gen,
            meta = SongCacheMeta(title = summary?.name, artist = summary?.artist),
            namespace = preload.namespace,
        )
    }

    private suspend fun retryWithStandardQuality(mediaId: String, gen: Int, namespace: String): Boolean {
        updateState { it.copy(error = "音质降级中…") }
        return try {
            if (restartIfSourceChanged(mediaId, namespace, gen)) return true
            val result = source.getSongUrl(mediaId, level = "standard")
            if (restartIfSourceChanged(mediaId, namespace, gen)) return true
            val fallback = result.getOrNull() ?: return false
            if (fallback.url.isBlank()) return false
            // A standard-quality retry must be a clear stream; retrying another
            // encrypted URL through the non-DRM path would fail identically.
            if (fallback.drm != null) return false
            val fallbackFormat = AudioFormatInfo(
                codecName = fallback.codec?.uppercase() ?: "MP3",
                bitrate = fallback.bitrate ?: 128000,
                sampleRate = 44100,
            )
            updateState { it.copy(qualityLevel = "standard", formatInfo = fallbackFormat) }
            val headers = buildMap {
                fallback.headers?.let { putAll(it) }
                fallback.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            }
            val summary = getCurrentEntry()?.summary
            if (restartIfSourceChanged(mediaId, namespace, gen)) return true
            lastActualLevel = fallback.level.ifBlank { "standard" }
            activeUrlCameFromPreload = false
            lastDrm = null
            localized = null
            playingFromLocal = false
            val retryStartAt = activeHandoff?.startAtMs
                ?: getState().positionMs.takeIf { it > 0L && playingMediaId == mediaId }?.let(::clampSeek)
                ?: 0L
            platform.load(
                fallback.url,
                startPositionMs = retryStartAt,
                headers = headers,
                metadata = summary?.let {
                    PlaybackMetadata(
                        id = mediaId,
                        title = it.name,
                        artist = it.artist,
                        album = it.album,
                        coverUrl = it.coverUrl,
                        durationMs = it.durationMs,
                        cacheKey = cacheKeyOf(mediaId, lastActualLevel, namespace),
                    )
                },
            )
            if (restartIfSourceChanged(mediaId, namespace, gen)) return true
            if (platform.state.value is PlatformPlaybackState.Error) return false
            if (restoredResume?.first == mediaId) restoredResume = null
            engineReady = true
            if (userPaused) {
                platform.pause()
                updateState { it.copy(isBuffering = false) }
                return true
            }
            platform.play()
            if (platform.state.value == PlatformPlaybackState.Buffering) {
                onPlatformBuffering()
            }
            fadeController.startFadeIn()
            refreshLyrics()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun cacheNamespaceOf(mediaId: String): String {
        if (mediaId.startsWith("local://")) return ""
        val resolver = cacheNamespaceForProvider ?: return cacheNamespace()
        val providerId = cp.player.core.music.CPMediaId.parseOrNull(mediaId)?.providerId
            ?.takeIf { it.isNotBlank() }
            ?: return cacheNamespace()
        return resolver(providerId)
    }

    private fun cacheKeyOf(mediaId: String, level: String, namespace: String = cacheNamespaceOf(mediaId)): String {
        return "$mediaId@$level" + if (namespace.isEmpty()) "" else "#${cp.player.core.util.stableHash64(namespace)}"
    }

    private suspend fun restartIfSourceChanged(mediaId: String, namespace: String, gen: Int): Boolean {
        if (loadGeneration != gen) return true
        if (cacheNamespaceOf(mediaId) == namespace) return false
        playCurrent(activeHandoff)
        return true
    }

    private fun computeLyricIndex(lyrics: LyricsState, pos: Long): Int =
        PlaybackLyricsLoader.computeLyricIndex(lyrics, pos)

    private fun <T> cp.player.core.BackendResult<T>.getOrNull(): T? =
        (this as? cp.player.core.BackendResult.Success)?.data

    private fun isPreloadUsable(songUrl: SongUrl?): Boolean {
        if (songUrl == null || songUrl.url.isBlank()) return false
        val expireAt = songUrl.expireAt ?: return true
        return expireAt > currentTimeMillis() + PRELOAD_EXPIRE_GUARD_MS
    }

    internal companion object {
        const val PRELOAD_EXPIRE_GUARD_MS = 60_000L
        const val QUEUE_NEXT_RETRY_DELAY_MS = 2_000L
        const val BUFFERING_STALL_TIMEOUT_MS = 15_000L
        const val PROGRESS_ALIVE_DELTA_MS = 250L
        const val MAX_STALL_RETRIES = 1
    }
}
