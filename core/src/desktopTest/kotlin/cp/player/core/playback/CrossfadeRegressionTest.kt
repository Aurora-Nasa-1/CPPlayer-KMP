package cp.player.core.playback

import cp.player.core.BackendResult
import cp.player.core.music.SongUrl
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.util.SettingsStorage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * FlickEngine 交叉淡入淡出（v1.13.1）回归测试。
 *
 * 覆盖：
 * 1. `PlaybackFadeController` 冷启动同步持久化配置、未就绪时提前下发、原生切歌后恢复用户音量；
 * 2. `PlaybackMediaLoader.requestSeek` 在 `supportsGaplessQueue = true` 下清缓存并重排下一首；
 * 3. 多首连续过渡时的 `resolveNativeTransitionMediaId` 与 `isNativeQueuedTrackEnding`；
 * 4. `DesktopEngineManager` / `DesktopHiResEngine` / `RustEngine` / `DesktopHiResPlatformPlayer` / `FlickPlatformPlayer` 关键接线契约。
 */
class CrossfadeRegressionTest {

    private class MemorySettings : SettingsStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() = map.clear()
    }

    private class RecordingPlatformPlayer(
        var supportsNative: Boolean = true,
        var nativeReady: Boolean = false,
        var gaplessQueue: Boolean = true,
    ) : PlatformPlayer {
        override val state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
        override val positionMs = MutableStateFlow(0L)
        override val durationMs = MutableStateFlow(0L)
        override val formatInfo = MutableStateFlow<AudioFormatInfo?>(null)

        override val supportsNativeCrossfade: Boolean get() = supportsNative
        override val nativeCrossfadeReady: Boolean get() = nativeReady
        override val supportsGaplessQueue: Boolean get() = gaplessQueue
        override val supportsSeekableRemoteStreams: Boolean get() = true

        @Volatile var currentVol: Float = 1f
        val nativeCrossfadeCalls = mutableListOf<Pair<Boolean, Long>>()
        val queuedNextCalls = java.util.Collections.synchronizedList(mutableListOf<Triple<String, String, Map<String, String>>>())
        val seekCalls = mutableListOf<Long>()

        override fun setNativeCrossfade(enabled: Boolean, durationMs: Long) {
            nativeCrossfadeCalls += enabled to durationMs
        }

        override suspend fun queueNext(mediaId: String, source: String, headers: Map<String, String>): Boolean {
            queuedNextCalls += Triple(mediaId, source, headers)
            return true
        }

        override suspend fun load(
            url: String,
            startPositionMs: Long,
            headers: Map<String, String>,
            metadata: PlaybackMetadata?,
        ) {
            state.value = PlatformPlaybackState.Playing
            durationMs.value = 180_000L
        }

        override fun play() { state.value = PlatformPlaybackState.Playing }
        override fun pause() { state.value = PlatformPlaybackState.Paused }
        override fun seekTo(positionMs: Long) {
            seekCalls += positionMs
            this.positionMs.value = positionMs
        }
        override fun stop() { state.value = PlatformPlaybackState.Idle }
        override fun release() {}
        override fun setVolume(volume: Float) { currentVol = volume }
        override fun getVolume(): Float = currentVol
    }

    private class SimpleSource : UnifiedMusicSource {
        override suspend fun getTrackDetail(mediaId: String) = BackendResult.Success(
            TrackSummary(
                id = mediaId,
                name = "Track $mediaId",
                artist = "Artist",
                album = "Album",
                coverUrl = null,
                durationMs = 180_000L,
            ),
        )

        override suspend fun getTrackDetails(mediaIds: List<String>) =
            BackendResult.Success(mediaIds.map { getTrackDetail(it).getOrNull()!! })

        override suspend fun getSongUrl(mediaId: String, level: String) = BackendResult.Success(
            SongUrl(url = "https://cdn/$mediaId", level = level, sizeBytes = null, expireAt = null),
        )

        override suspend fun preloadTrack(mediaId: String, level: String) = getSongUrl(mediaId, level)

        override suspend fun search(keywords: String, type: Int, providers: List<String>?) =
            BackendResult.Error("unused")

        override suspend fun getUserPlaylists(providerId: String, uid: Long) =
            BackendResult.Error("unused")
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

    private suspend fun awaitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                delay(50)
            }
        }
    }

    @Test
    fun `persisted enabled fade config syncs setNativeCrossfade during controller init`() {
        val storage = MemorySettings()
        FadeSettings.write(storage, FadeConfig(enabled = true, durationMs = 4500))
        val platform = RecordingPlatformPlayer(supportsNative = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        PlaybackFadeController(platform = platform, scope = scope, fadeSettings = storage)

        assertEquals(listOf(true to 4500L), platform.nativeCrossfadeCalls)
        scope.cancel()
    }

    @Test
    fun `setFade still forwards setNativeCrossfade before supportsNativeCrossfade becomes true`() {
        val platform = RecordingPlatformPlayer(supportsNative = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val fade = PlaybackFadeController(platform = platform, scope = scope)

        fade.setFade(FadeConfig(enabled = true, durationMs = 3000))

        assertEquals(listOf(true to 3000L), platform.nativeCrossfadeCalls)
        scope.cancel()
    }

    @Test
    fun `armFadeIn mutes before explicit start without changing remembered user volume`() {
        val platform = RecordingPlatformPlayer(supportsNative = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val fade = PlaybackFadeController(platform = platform, scope = scope)
        fade.setUserVolume(0.8f)
        fade.setFade(FadeConfig(enabled = true, durationMs = 1000, fadeIn = true, fadeOut = false))

        fade.armFadeIn()

        assertEquals(0f, platform.currentVol, 0.001f, "显式装载前必须先把平台音量压到 0")
        assertEquals(0.8f, fade.userVolume, 0.001f, "预武装静音不能污染用户真实音量")
        scope.cancel()
    }

    @Test
    fun `armFadeIn does nothing when fade in is disabled`() {
        val platform = RecordingPlatformPlayer(supportsNative = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val fade = PlaybackFadeController(platform = platform, scope = scope)
        fade.setUserVolume(0.8f)
        fade.setFade(FadeConfig(enabled = true, durationMs = 1000, fadeIn = false, fadeOut = true))

        fade.armFadeIn()

        assertEquals(0.8f, platform.currentVol, 0.001f, "关闭淡入后不应在起播前额外静音")
        scope.cancel()
    }

    @Test
    fun `onNativeTrackStarted cancels host fade out and restores user volume`() = runBlocking {
        val platform = RecordingPlatformPlayer(supportsNative = true, nativeReady = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val fade = PlaybackFadeController(platform = platform, scope = scope)
        fade.setUserVolume(0.65f)
        fade.setFade(FadeConfig(enabled = true, durationMs = 1500, fadeIn = true, fadeOut = true))

        fade.maybeStartFadeOut(pos = 179_000L, durationMs = 180_000L, currentMediaId = "track-1", engineReady = true)
        awaitUntil(2_000L) { platform.getVolume() < 0.65f }
        assertTrue(platform.getVolume() < 0.65f, "预期宿主淡出先压低音量，实际=${platform.getVolume()}")

        fade.onNativeTrackStarted()
        delay(80)
        assertEquals(0.65f, platform.getVolume(), 0.001f, "原生切歌后应恢复并守住用户音量")
        scope.cancel()
    }

    @Test
    fun `user seek clears preloadedKey and re-queues next track when gapless queue is supported`() = runBlocking {
        val platform = RecordingPlatformPlayer(gaplessQueue = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = PlaybackControllerImpl(
            platform = platform,
            source = SimpleSource(),
            scope = scope,
        )

        controller.playQueue(listOf("netease://song/1", "netease://song/2"), startIndex = 0)
        awaitUntil { platform.queuedNextCalls.any { it.first == "netease://song/2" } }

        platform.queuedNextCalls.clear()
        controller.seekTo(45_000L)
        assertEquals(listOf(45_000L), platform.seekCalls)

        awaitUntil { platform.queuedNextCalls.any { it.first == "netease://song/2" } }
        assertTrue(
            platform.queuedNextCalls.any { it.first == "netease://song/2" },
            "seek 会清空原生队列 next，宿主必须重新预取排入下一首",
        )
        controller.release()
    }

    @Test
    fun `resolveNativeTransitionMediaId works across consecutive transitions and mismatched path`() {
        val queuedForTrack2To3 = mapOf(
            "https://cdn/2" to "netease://song/2",
            "https://cdn/3" to "netease://song/3",
        )
        assertEquals(
            "netease://song/3",
            resolveNativeTransitionMediaId("netease://song/2", queuedForTrack2To3, "https://cdn/3"),
        )
        assertEquals(
            "netease://song/3",
            resolveNativeTransitionMediaId("netease://song/2", queuedForTrack2To3, "https:\\cdn\\3"),
        )
        assertEquals(
            "netease://song/3",
            resolveNativeTransitionMediaId("netease://song/2", queuedForTrack2To3, ""),
        )
        assertFalse(isNativeQueuedTrackEnding("netease://song/2", queuedForTrack2To3, "https://cdn/2"))
        assertTrue(isNativeQueuedTrackEnding("netease://song/2", queuedForTrack2To3, "https://cdn/3"))
    }

    @Test
    fun `crossfade pipeline check and cache-before-guard contracts stay intact`() {
        val desktopEngine = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopHiResEngine.kt")
        assertTrue(desktopEngine.contains("external fun nativeIsCrossfadePipelineActive()"))
        assertTrue(desktopEngine.contains("fun isCrossfadePipelineActive()"))

        val androidEngine = readSource("src/androidMain/kotlin/cp/player/engine/RustEngine.kt")
        assertTrue(androidEngine.contains("external fun nativeIsCrossfadePipelineActive()"))
        assertTrue(androidEngine.contains("fun isCrossfadePipelineActive()"))

        val desktopPlayer = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopHiResPlatformPlayer.kt")
        val desktopSetCrossfade = desktopPlayer
            .substringAfter("override fun setNativeCrossfade")
            .substringBefore("override val supportsSeekableRemoteStreams")
        assertTrue(
            desktopSetCrossfade.indexOf("lastCrossfadeConfig =") < desktopSetCrossfade.indexOf("supportsExtendedFeatures"),
            "setNativeCrossfade 必须在检查 supportsExtendedFeatures 前记录 lastCrossfadeConfig",
        )
        assertTrue(desktopPlayer.contains("DesktopHiResEngine.isCrossfadePipelineActive()"))
        assertTrue(desktopPlayer.contains("resolveNativeTransitionMediaId("))
        assertTrue(desktopPlayer.contains("SeekOrigin.START_POSITION"))

        val androidPlayer = readSource("src/androidMain/kotlin/cp/player/core/playback/flick/FlickPlatformPlayer.kt")
        assertTrue(androidPlayer.contains("!usbDirectActive"))
        assertTrue(androidPlayer.contains("RustEngine.isCrossfadePipelineActive()"))
        assertTrue(androidPlayer.contains("resolveNativeTransitionMediaId("))
        assertTrue(androidPlayer.contains("SeekOrigin.START_POSITION"))

        val desktopManager = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopEngineManager.kt")
        assertTrue(desktopManager.contains("override val nativeCrossfadeReady: Boolean get() = !drmActive && activePlayer.nativeCrossfadeReady"))
    }
}
