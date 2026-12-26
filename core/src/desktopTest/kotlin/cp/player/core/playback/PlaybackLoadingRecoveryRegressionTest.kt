package cp.player.core.playback

import cp.player.core.BackendResult
import cp.player.core.music.SongUrl
import cp.player.core.music.TrackLyrics
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.util.currentTimeMillis
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 回归测试：覆盖「一直转圈加载但切上一首再切下一首就好」、后台恢复预加载过期、
 * 歌词预加载阻塞音频预加载、queueNext 失败不补排、以及引擎线程阻塞等问题。
 */
class PlaybackLoadingRecoveryRegressionTest {

    private class FakePlatformPlayer : PlatformPlayer {
        override val state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
        override val positionMs = MutableStateFlow(0L)
        override val durationMs = MutableStateFlow(180_000L)
        override val formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
        override val supportsGaplessQueue: Boolean = true

        val loadedUrls = CopyOnWriteArrayList<String>()
        val loadedStartPositions = CopyOnWriteArrayList<Long>()
        val queuedCalls = CopyOnWriteArrayList<Pair<String, String>>()
        var queueNextResults: ArrayDeque<Boolean> = ArrayDeque()
        var onLoad: ((url: String, startPositionMs: Long, attempt: Int) -> Unit)? = null

        override suspend fun queueNext(
            mediaId: String,
            source: String,
            headers: Map<String, String>,
            cacheKey: String?,
            metadata: PlaybackMetadata?,
        ): Boolean {
            queuedCalls += mediaId to source
            return queueNextResults.removeFirstOrNull() ?: true
        }

        override suspend fun load(
            url: String,
            startPositionMs: Long,
            headers: Map<String, String>,
            metadata: PlaybackMetadata?,
        ) {
            loadedUrls += url
            loadedStartPositions += startPositionMs
            val handler = onLoad
            if (handler != null) {
                handler(url, startPositionMs, loadedUrls.size)
            } else {
                state.value = PlatformPlaybackState.Playing
            }
        }

        override fun play() {
            if (state.value == PlatformPlaybackState.Idle) {
                state.value = PlatformPlaybackState.Playing
            }
        }

        override fun pause() {
            state.value = PlatformPlaybackState.Paused
        }

        override fun seekTo(positionMs: Long) {
            this.positionMs.value = positionMs
        }

        override fun stop() {
            state.value = PlatformPlaybackState.Idle
        }

        override fun release() {}
        override fun setVolume(volume: Float) {}
        override fun getVolume(): Float = 1f
    }

    private class FakeSource(
        private val urlProvider: (mediaId: String, level: String, callIndex: Int) -> BackendResult<SongUrl>,
        private val preloadProvider: ((mediaId: String, level: String, callIndex: Int) -> BackendResult<SongUrl>)? = null,
        private val lyricsGate: CompletableDeferred<Unit>? = null,
    ) : UnifiedMusicSource {
        val getSongUrlCalls = CopyOnWriteArrayList<Pair<String, String>>()
        val preloadCalls = CopyOnWriteArrayList<Pair<String, String>>()

        override suspend fun getTrackDetail(mediaId: String) =
            BackendResult.Success(summaryOf(mediaId))

        override suspend fun getTrackDetails(mediaIds: List<String>) =
            BackendResult.Success(mediaIds.map(::summaryOf))

        override suspend fun getSongUrl(mediaId: String, level: String): BackendResult<SongUrl> {
            val idx = getSongUrlCalls.size + 1
            getSongUrlCalls += mediaId to level
            return urlProvider(mediaId, level, idx)
        }

        override suspend fun preloadTrack(mediaId: String, level: String): BackendResult<SongUrl> {
            val idx = preloadCalls.size + 1
            preloadCalls += mediaId to level
            return preloadProvider?.invoke(mediaId, level, idx) ?: urlProvider(mediaId, level, idx)
        }

        override suspend fun getLyrics(mediaId: String): BackendResult<TrackLyrics> {
            lyricsGate?.await()
            return BackendResult.Error("slow lyrics unavailable")
        }

        override suspend fun search(keywords: String, type: Int, providers: List<String>?) =
            BackendResult.Error("unused")

        override suspend fun getUserPlaylists(providerId: String, uid: Long) =
            BackendResult.Error("unused")
    }

    private fun summaryOf(id: String) = TrackSummary(
        id = id,
        name = "Track $id",
        artist = "Artist",
        album = "Album",
        coverUrl = null,
        durationMs = 180_000L,
    )

    private fun newLoaderHarness(
        platform: FakePlatformPlayer,
        source: UnifiedMusicSource,
        queueIds: List<String>,
        scope: CoroutineScope,
    ): Pair<PlaybackMediaLoader, MutableStateFlow<PlaybackUiState>> {
        val state = MutableStateFlow(PlaybackUiState())
        val entries = queueIds.map { PlaybackQueueManager.Entry(it).apply { summary = summaryOf(it) } }
        var currentIndex = 0
        val loader = PlaybackMediaLoader(
            platform = platform,
            source = source,
            streamLocalizer = NoOpStreamLocalizer,
            lyricsLoader = PlaybackLyricsLoader(source = source),
            fadeController = PlaybackFadeController(platform, scope),
            favoritesManager = PlaybackFavoritesManager(source, scope) {},
            scrobbler = PlaybackScrobbler(source, scope) {},
            playbackModeSettings = null,
            cacheNamespace = { "" },
            downloadedFileResolver = { null },
            downloadedTrackResolver = { null },
            scope = scope,
            getCurrentEntry = { entries.getOrNull(currentIndex) },
            getCurrentIndex = { currentIndex },
            getSourceId = { null },
            getNextIndex = { if (currentIndex + 1 < entries.size) currentIndex + 1 else null },
            getEntryAt = { idx -> entries.getOrNull(idx) },
            resolveEntry = { idx ->
                entries.getOrNull(idx)?.summary?.let { BackendResult.Success(it) }
                    ?: BackendResult.Error("missing")
            },
            getState = { state.value },
            updateState = { transform -> state.value = transform(state.value) },
            refreshLyrics = {},
            persistSession = {},
        )
        return loader to state
    }

    private suspend fun awaitUntil(timeoutMs: Long = 6_000L, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) delay(15L)
        }
    }

    private fun readSource(relative: String): String {
        var dir: File? = File("").absoluteFile
        val found = buildList {
            while (dir != null) {
                File(dir, relative).takeIf { it.isFile }?.let { add(it) }
                val underModule = File(File(dir, "core"), relative)
                if (underModule.isFile) add(underModule)
                dir = dir.parentFile
            }
        }.firstOrNull()
        check(found != null) { "找不到 $relative" }
        return found.readText()
    }

    @Test
    fun `isEngineOpenError recognizes Flick and Desktop open failures`() {
        assertTrue(PlaybackRetryPolicy.isEngineOpenError("Failed to open source in Hi-Res engine: https://cdn/1"))
        assertTrue(PlaybackRetryPolicy.isEngineOpenError("Failed to open audio track in Desktop Hi-Res engine: /tmp/a.flac"))
        assertTrue(PlaybackRetryPolicy.isEngineOpenError("无法播放该网络音频：直连与本地缓冲均失败（cdn.example.com）"))
        assertFalse(PlaybackRetryPolicy.isEngineOpenError("音频焦点被其他应用占用，无法开始播放"))
    }

    @Test
    fun `preloaded url failing with non-403 error retries once with fresh song url and recovers`() = runBlocking {
        val platform = FakePlatformPlayer()
        platform.onLoad = { url, _, _ ->
            if (url.contains("preloaded")) {
                platform.state.value = PlatformPlaybackState.Error("Unknown decoder failure")
            } else {
                platform.state.value = PlatformPlaybackState.Playing
            }
        }
        val source = FakeSource(
            urlProvider = { id, level, _ ->
                BackendResult.Success(SongUrl("https://fresh/$id", level, null, null))
            },
            preloadProvider = { id, level, _ ->
                BackendResult.Success(SongUrl("https://preloaded/$id", level, null, null))
            },
        )
        val controller = PlaybackControllerImpl(
            platform = platform,
            source = source,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )

        controller.playQueue(listOf("test://song/1", "test://song/2"), 0)
        awaitUntil { source.preloadCalls.any { it.first == "test://song/2" } }
        controller.skipNext()

        awaitUntil {
            platform.loadedUrls.contains("https://fresh/test://song/2") &&
                controller.state.value.isPlaying
        }

        assertTrue(platform.loadedUrls.contains("https://preloaded/test://song/2"))
        assertTrue(source.getSongUrlCalls.any { it.first == "test://song/2" })
        assertNull(controller.state.value.error)
        controller.release()
    }

    @Test
    fun `buffering stall watchdog auto-retries with fresh url and preserves position`() = runBlocking {
        val platform = FakePlatformPlayer()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = FakeSource(
            urlProvider = { id, level, callIdx ->
                BackendResult.Success(SongUrl("https://cdn/$id?try=$callIdx", level, null, null))
            },
        )
        val (loader, state) = newLoaderHarness(platform, source, listOf("test://song/stall"), scope)
        loader.bufferingStallTimeoutMs = 120L

        platform.onLoad = { url, _, _ ->
            if (url.contains("try=1")) {
                platform.state.value = PlatformPlaybackState.Buffering
            } else {
                platform.state.value = PlatformPlaybackState.Playing
            }
        }

        loader.playCurrent()
        awaitUntil { platform.loadedUrls.size == 1 }
        // 模拟已经在 42s 处卡住进入 Buffering。
        state.value = state.value.copy(positionMs = 42_000L, isBuffering = true)
        loader.onPlatformBuffering()

        awaitUntil(3_000L) {
            platform.loadedUrls.size >= 2 && platform.state.value == PlatformPlaybackState.Playing
        }

        assertEquals(42_000L, platform.loadedStartPositions.last(), "卡顿自动重试应尽量从原位置恢复")
        assertTrue(platform.loadedUrls.last().contains("try=2"))
        loader.cancelAll()
    }

    @Test
    fun `persistent buffering stall stops cleanly instead of spinning forever`() = runBlocking {
        val platform = FakePlatformPlayer()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = FakeSource(
            urlProvider = { id, level, callIdx ->
                BackendResult.Success(SongUrl("https://stalled/$id/$level?try=$callIdx", level, null, null))
            },
        )
        val (loader, state) = newLoaderHarness(platform, source, listOf("test://song/forever"), scope)
        loader.bufferingStallTimeoutMs = 80L
        platform.onLoad = { _, _, _ ->
            platform.state.value = PlatformPlaybackState.Buffering
        }

        loader.playCurrent()
        awaitUntil(3_000L) { !state.value.isBuffering && state.value.error != null }

        assertFalse(state.value.isBuffering, "超过重试与降级上限后必须结束转圈")
        assertNotNull(state.value.error)
        assertEquals(PlatformPlaybackState.Idle, platform.state.value)
        loader.cancelAll()
    }

    @Test
    fun `onUserPaused clears stuck buffering flag immediately`() = runBlocking {
        val platform = FakePlatformPlayer()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = FakeSource(
            urlProvider = { id, level, _ ->
                BackendResult.Success(SongUrl("https://cdn/$id", level, null, null))
            },
        )
        val (loader, state) = newLoaderHarness(platform, source, listOf("test://song/pause"), scope)
        platform.onLoad = { _, _, _ -> platform.state.value = PlatformPlaybackState.Buffering }

        loader.playCurrent()
        awaitUntil { state.value.isBuffering }
        loader.onUserPaused()

        assertFalse(state.value.isBuffering)
        loader.cancelAll()
    }

    @Test
    fun `slow lyrics preload does not block next track audio preload and queueNext retries once`() = runBlocking {
        val lyricsGate = CompletableDeferred<Unit>()
        val platform = FakePlatformPlayer().apply {
            queueNextResults = ArrayDeque(listOf(false, true))
        }
        val source = FakeSource(
            urlProvider = { id, level, _ ->
                BackendResult.Success(SongUrl("https://cdn/$id", level, null, null))
            },
            lyricsGate = lyricsGate,
        )
        val controller = PlaybackControllerImpl(
            platform = platform,
            source = source,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )

        controller.playQueue(listOf("test://song/1", "test://song/2"), 0)
        // 即使 lyricsGate 一直未完成，下一首音频预加载仍必须完成并在首次失败后补排一次。
        awaitUntil(5_500L) { platform.queuedCalls.size >= 2 }

        assertEquals(
            listOf(
                "test://song/2" to "https://cdn/test://song/2",
                "test://song/2" to "https://cdn/test://song/2",
            ),
            platform.queuedCalls.toList(),
        )
        lyricsGate.complete(Unit)
        controller.release()
    }

    @Test
    fun `onUserResumed refreshes expired preloaded url`() = runBlocking {
        val platform = FakePlatformPlayer()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var preloadIdx = 0
        val source = FakeSource(
            urlProvider = { id, level, _ ->
                BackendResult.Success(SongUrl("https://cdn/$id", level, null, null))
            },
            preloadProvider = { id, level, _ ->
                preloadIdx++
                val expireAt = if (preloadIdx == 1) {
                    currentTimeMillis() + 62_000L
                } else {
                    currentTimeMillis() + 600_000L
                }
                BackendResult.Success(SongUrl("https://cdn/$id?v=$preloadIdx", level, null, expireAt))
            },
        )
        val (loader, _) = newLoaderHarness(platform, source, listOf("test://song/1", "test://song/2"), scope)

        loader.playCurrent()
        awaitUntil(3_500L) { source.preloadCalls.size == 1 }
        // 等首个临期预加载 URL 落入 60s 保护窗口内。
        delay(2_200L)
        loader.onUserPaused()
        loader.onUserResumed()

        awaitUntil(3_500L) { source.preloadCalls.size >= 2 }
        assertTrue(platform.queuedCalls.last().second.contains("v=2"))
        loader.cancelAll()
    }

    @Test
    fun `platform wrappers and engines preserve preload metadata and non-blocking fallback guards`() {
        val flickManager = readSource("src/androidMain/kotlin/cp/player/core/playback/flick/FlickEngineManager.kt")
        assertTrue(
            flickManager.contains("activePlayer.queueNext(mediaId, source, headers, cacheKey, metadata)"),
            "DynamicAndroidPlatformPlayer 必须转发 5 参 queueNext 以保留 cacheKey 与 metadata",
        )

        val desktopManager = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopEngineManager.kt")
        assertTrue(
            desktopManager.contains("activePlayer.queueNext(mediaId, source, headers, cacheKey, metadata)"),
            "DynamicDesktopPlatformPlayer 必须转发 5 参 queueNext",
        )

        val media3 = readSource("src/androidMain/kotlin/cp/player/core/playback/PlatformPlayer.android.kt")
        assertTrue(media3.contains("player.mediaItemCount == 0"))
        assertTrue(media3.contains("player.setMediaSource(mediaSource, startPositionMs)"))
        assertTrue(media3.substringAfter("override fun stop()").substringBefore("override fun release()").contains("queuedMediaIds.clear()"))

        val flick = readSource("src/androidMain/kotlin/cp/player/core/playback/flick/FlickPlatformPlayer.kt")
        assertTrue(flick.contains("pauseOrStopRequested"))
        assertTrue(flick.contains("loadWithFallback"))
        assertTrue(flick.substringAfter("override fun play()").substringBefore("override fun pause()").contains("currentState == PlatformPlaybackState.Ended"))

        val desktop = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopHiResPlatformPlayer.kt")
        assertTrue(desktop.contains("playbackEpoch"))
        assertTrue(desktop.contains("pauseOrStopRequested"))
    }
}
