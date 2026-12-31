package cp.player.core.playback

import cp.player.core.BackendResult
import cp.player.core.music.SongUrl
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.testing.ManualDispatcher
import cp.player.core.util.currentTimeMillis
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 回归测试：播放暂停 → 后台一段时间 → 恢复播放正常，但到下一首会暂停且必须回 App 点播放。
 *
 * 覆盖根因链：
 * 1. Media3 `onPlaybackStateChanged(STATE_IDLE)` / `onIsPlayingChanged(false)` 不得吞掉
 *    `Error` / `Idle` / `playWhenReady` 缓冲态（否则过期 URL / 网络错误变 Paused，无重试且 resume 不重载）；
 * 2. 原生换源事件若晚于 `Error` 到达，`onNativeTrackTransition` 必须重新挂载重试；
 * 3. 预加载的 `SongUrl.expireAt` 已过期或临期时不得复用或排入原生队列，必须重取新链接；
 * 4. 播完切歌过渡期必须保持 `isBuffering = true`（队列末尾或睡眠定时除外），避免 MediaSession 短暂报暂停；
 * 5. FlickEngine 切歌过渡期不得提前释放唤醒锁，且在原生换源 / 重载 / 续播回退时保持队列与请求状态一致。
 */
class BackgroundResumeNextTrackRegressionTest {

    private class FakePlatformPlayer : PlatformPlayer {
        override val state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
        override val positionMs = MutableStateFlow(0L)
        override val durationMs = MutableStateFlow(0L)
        override val formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
        override val nativeTrackTransitions = MutableStateFlow<NativeTrackTransition?>(null)
        private var seq = 0L

        override val supportsGaplessQueue: Boolean = true
        val loadedUrls = mutableListOf<String>()
        val queuedUrls = mutableListOf<String>()

        override suspend fun queueNext(mediaId: String, source: String, headers: Map<String, String>): Boolean {
            queuedUrls += source
            return true
        }

        override suspend fun load(
            url: String,
            startPositionMs: Long,
            headers: Map<String, String>,
            metadata: PlaybackMetadata?,
        ) {
            loadedUrls += url
            state.value = PlatformPlaybackState.Playing
        }

        override fun play() {
            state.value = PlatformPlaybackState.Playing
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

        fun emitEnded() {
            state.value = PlatformPlaybackState.Ended
        }

        fun emitError(message: String) {
            state.value = PlatformPlaybackState.Error(message)
        }

        fun emitNativeTransition(mediaId: String, previousMediaId: String?) {
            nativeTrackTransitions.value = NativeTrackTransition(mediaId, previousMediaId, ++seq)
        }
    }

    private class FakeSource(
        private val preloadUrlProvider: (mediaId: String, level: String) -> SongUrl,
        private val songUrlProvider: (mediaId: String, level: String) -> SongUrl,
    ) : UnifiedMusicSource {
        val getSongUrlCalls = mutableListOf<String>()
        val preloadCalls = mutableListOf<String>()

        override suspend fun getTrackDetail(mediaId: String) =
            BackendResult.Success(summaryOf(mediaId))

        override suspend fun getTrackDetails(mediaIds: List<String>) =
            BackendResult.Success(mediaIds.map(::summaryOf))

        private fun summaryOf(id: String) = TrackSummary(
            id = id,
            name = "Track $id",
            artist = "Artist",
            album = "Album",
            coverUrl = null,
            durationMs = 180_000L,
        )

        override suspend fun getSongUrl(mediaId: String, level: String): BackendResult<SongUrl> {
            getSongUrlCalls += mediaId
            return BackendResult.Success(songUrlProvider(mediaId, level))
        }

        override suspend fun preloadTrack(mediaId: String, level: String): BackendResult<SongUrl> {
            preloadCalls += mediaId
            return BackendResult.Success(preloadUrlProvider(mediaId, level))
        }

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

    @Test
    fun `expired preloaded url is ignored and refreshed when advancing to next track`() = runBlocking {
        val platform = FakePlatformPlayer()
        val expiredAt = currentTimeMillis() - 5_000L
        val source = FakeSource(
            preloadUrlProvider = { id, level ->
                SongUrl("https://expired/$id", level, null, expireAt = expiredAt)
            },
            songUrlProvider = { id, level ->
                SongUrl("https://fresh/$id", level, null, expireAt = currentTimeMillis() + 600_000L)
            },
        )
        val c = PlaybackControllerImpl(
            platform = platform,
            source = source,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )

        c.playQueue(listOf("netease://song/1", "netease://song/2"), startIndex = 0)
        delay(1800)

        assertTrue(platform.queuedUrls.isEmpty(), "已过期的预加载 URL 不应排入原生队列")

        platform.emitEnded()
        delay(400)

        assertEquals(1, c.state.value.currentIndex)
        assertEquals("https://fresh/netease://song/2", platform.loadedUrls.last())
        assertTrue(source.getSongUrlCalls.contains("netease://song/2"))
        c.release()
    }

    @Test
    fun `native transition arriving after 403 error re-arms retry and reloads fresh url`() = runBlocking {
        val platform = FakePlatformPlayer()
        val source = FakeSource(
            preloadUrlProvider = { id, level ->
                SongUrl("https://cdn/$id?old", level, null, expireAt = null)
            },
            songUrlProvider = { id, level ->
                SongUrl("https://cdn/$id?fresh", level, null, expireAt = null)
            },
        )
        val c = PlaybackControllerImpl(
            platform = platform,
            source = source,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )

        c.playQueue(listOf("netease://song/1", "netease://song/2"), startIndex = 0)
        delay(1800)

        // 模拟过期 URL 报错先于 nativeTrackTransitions 到达
        platform.emitError("ERROR_CODE_IO_BAD_HTTP_STATUS: Bad HTTP status HTTP status 403")
        platform.emitNativeTransition("netease://song/2", "netease://song/1")

        // 等待退避重试（300ms）执行完毕
        delay(1200)

        assertEquals(1, c.state.value.currentIndex)
        assertEquals("https://cdn/netease://song/2?fresh", platform.loadedUrls.last())
        assertTrue(c.state.value.isPlaying, "自动重试刷新 URL 后应恢复播放")
        c.release()
    }

    @Test
    fun `track end keeps isBuffering true during advance and clears at end of queue`() = runBlocking {
        val platform = FakePlatformPlayer()
        val dispatcher = ManualDispatcher()
        val source = FakeSource(
            preloadUrlProvider = { id, level -> SongUrl("https://cdn/$id", level, null, null) },
            songUrlProvider = { id, level -> SongUrl("https://cdn/$id", level, null, null) },
        )
        val c = PlaybackControllerImpl(
            platform = platform,
            source = source,
            scope = CoroutineScope(SupervisorJob() + dispatcher),
        )

        c.playQueue(listOf("netease://song/1", "netease://song/2"), startIndex = 0)
        dispatcher.drain()
        assertTrue(c.state.value.isPlaying)

        val transitionStates = mutableListOf<Pair<Boolean, Boolean>>()
        val collectScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val job = collectScope.launch {
            c.state.collect { transitionStates += it.isPlaying to it.isBuffering }
        }
        transitionStates.clear()

        // 第一首播完：原子切换为 (isPlaying=false, isBuffering=true)，不得闪烁 (false, false)
        platform.emitEnded()
        dispatcher.drain()
        job.cancel()

        assertFalse(
            transitionStates.contains(false to false),
            "存在下一首时，Ended 过渡期间不应出现 (isPlaying=false, isBuffering=false)，实际=$transitionStates",
        )
        assertTrue(
            transitionStates.contains(false to true),
            "存在下一首时，Ended 过渡期间应经过 isBuffering=true，实际=$transitionStates",
        )
        assertEquals(1, c.state.value.currentIndex)
        assertTrue(c.state.value.isPlaying)

        // 最后一首播完（REPEAT_MODE_OFF）：不应卡在 isBuffering=true
        platform.emitEnded()
        dispatcher.drain()
        assertFalse(c.state.value.isPlaying)
        assertFalse(c.state.value.isBuffering)
        c.release()
    }

    @Test
    fun `Android Media3PlatformPlayer preserves Error, Idle, and active Buffering states`() {
        val source = readSource("src/androidMain/kotlin/cp/player/core/playback/PlatformPlayer.android.kt")
        val stateBlock = source
            .substringAfter("override fun onPlaybackStateChanged")
            .substringBefore("override fun onTracksChanged")
        assertTrue(
            stateBlock.contains("hasError && _state.value is PlatformPlaybackState.Error"),
            "onPlaybackStateChanged(STATE_IDLE) 不得覆盖已有的 Error 状态",
        )

        val playingBlock = source
            .substringAfter("override fun onIsPlayingChanged")
            .substringBefore("override fun onPlayerError")
        assertTrue(
            playingBlock.contains("playbackState == Player.STATE_ENDED"),
            "onIsPlayingChanged 必须保护 STATE_ENDED",
        )
        assertTrue(
            playingBlock.contains("playbackState == Player.STATE_IDLE || hasError"),
            "onIsPlayingChanged(false) 不得把 STATE_IDLE 或 Error 覆写为 Paused",
        )
        assertTrue(
            playingBlock.contains("playbackState == Player.STATE_BUFFERING && playWhenReady"),
            "onIsPlayingChanged(false) 不得把 playWhenReady=true 的 Buffering 覆写为 Paused",
        )
    }

    @Test
    fun `Android FlickPlatformPlayer keeps wake lock across track transition and syncs reload state`() {
        val source = readSource("src/androidMain/kotlin/cp/player/core/playback/flick/FlickPlatformPlayer.kt")
        val endedBlock = source
            .substringAfter("private fun handleTrackEnded()")
            .substringBefore("private fun handleTrackEnded(path: String)")
        assertFalse(
            endedBlock.contains("releasePlaybackWakeLock()"),
            "handleTrackEnded 不得提前释放唤醒锁，否则熄屏切歌解析下一首期间 CPU 会休眠",
        )

        val settleBlock = source
            .substringAfter("private fun scheduleSettledEndUsbRelease()")
            .substringBefore("private fun handleNativeTransition")
        assertTrue(
            settleBlock.contains("releasePlaybackWakeLock()"),
            "唤醒锁应在真正停留在 Ended/Idle 后由 scheduleSettledEndUsbRelease 释放",
        )

        val transitionBlock = source
            .substringAfter("private fun handleNativeTransition(path: String)")
            .substringBefore("private fun handleError")
        assertTrue(
            transitionBlock.contains("lastLoadRequest ="),
            "handleNativeTransition 必须同步更新 lastLoadRequest，避免暂停续播时重载上一首",
        )

        val loadBlock = source
            .substringAfter("private suspend fun loadOnEngineThreadLocked")
            .substringBefore("private suspend fun openTrackInRustLocked")
        assertTrue(
            loadBlock.contains("queuedMediaIds.clear()"),
            "从头重载时必须清理失效的原生排队状态",
        )

        val playBlock = source
            .substringAfter("override fun play()")
            .substringBefore("override fun pause()")
        assertTrue(
            playBlock.contains("playbackEpoch.get() == resumeEpoch"),
            "RustEngine.resume() 失败回退重载必须校验 playbackEpoch",
        )

        val pauseInternalBlock = source
            .substringAfter("private fun pauseInternal(")
            .substringBefore("internal fun onUsbAudioDisconnected(")
        assertTrue(
            pauseInternalBlock.contains("if (tearDown)") &&
                pauseInternalBlock.contains("lastQueuedNext = null") &&
                pauseInternalBlock.contains("queuedMediaIds.clear()") &&
                pauseInternalBlock.contains("hasQueuedNext = false"),
            "FlickPlatformPlayer.pauseInternal 在 tearDown 销毁引擎时必须清理旧队列快照，避免蓝牙/USB 重连后盲目回排过期 URL",
        )
    }

    @Test
    fun `Android Media3PlatformPlayer clears audio focus state on AUDIO_BECOMING_NOISY pause`() {
        val source = readSource("src/androidMain/kotlin/cp/player/core/playback/PlatformPlayer.android.kt")
        val block = source
            .substringAfter("override fun onPlayWhenReadyChanged")
            .substringBefore("override fun onIsPlayingChanged")
        assertTrue(
            block.contains("PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY") &&
                block.contains("focusController.onUserPauseOrStop()"),
            "ExoPlayer 因 AUDIO_BECOMING_NOISY 内部暂停时必须同步清理焦点状态机，避免重连恢复不再重新申请音频焦点",
        )
    }

    @Test
    fun `Android AudioOutputMonitor coalesces delayed Bluetooth broadcast refreshes`() {
        val source = readSource("src/androidMain/kotlin/cp/player/core/playback/AudioOutputMonitor.android.kt")
        val receiverBlock = source
            .substringAfter("private val btReceiver")
            .substringBefore("private val profileListener")
        assertTrue(
            receiverBlock.contains("removeCallbacks(delayedRefreshRunnable)") &&
                receiverBlock.contains("postDelayed(delayedRefreshRunnable"),
            "btReceiver 必须合并连续广播引发的延迟 refresh()，避免 A2DP 切歌抖动重复刷新",
        )
        val stopBlock = source
            .substringAfter("override fun stop()")
            .substringBefore("private fun bindA2dpProxyIfPermitted()")
        assertTrue(
            stopBlock.contains("removeCallbacks(delayedRefreshRunnable)"),
            "stop() 必须移除挂起的延迟 refresh() 回调",
        )
    }
}
