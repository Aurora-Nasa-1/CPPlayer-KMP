package cp.player.core.playback

import cp.player.core.util.PlatformContext
import kotlinx.browser.document
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.w3c.dom.HTMLAudioElement

/**
 * 浏览器端播放内核（HTMLMediaElement + 浏览器原生解码 / 输出）。
 *
 * ## 为什么不是「把 Rust FlickEngine 编成 wasm」
 *
 * FlickEngine 的 JNI 入口依赖 JVM；音频线程用 `std::thread`，而
 * `wasm32-unknown-unknown` 在稳定版 Rust 上无法创建线程，WavPack / Opus 这些
 * C 依赖也没有 wasm 构建产物。真正可行的浏览器链路是让宿主把 URL 交给
 * [HTMLAudioElement]，解码、缓冲、Range seek 与设备输出全部由浏览器完成。
 *
 * 因此这里实现的是**与 FlickEngine 同一份 [PlatformPlayer] 契约**的 Web 后端；
 * `FlickEngineSettings` 里的 DSD / 独占等硬件选项在 Web 上不适用，UI 侧据此隐藏。
 *
 * ## 能力边界
 *
 * | 能力 | Web | 说明 |
 * |---|---|---|
 * | 直连网络流 + Range seek | 支持 | 浏览器的媒体栈自己处理 Range / 缓冲 |
 * | 变速 | 支持 | `playbackRate`，保持音调由浏览器负责 |
 * | 无缝队列 / 原生交叉淡化 | 不支持 | 单个 `<audio>` 元素没有双源重叠能力 |
 * | PEQ / 声道平衡 / 响度 | 不支持 | 需要 Web Audio 图；当前不接管音效链 |
 * | 请求头（Cookie / Referer） | 不支持 | `<audio src>` 无法附加自定义请求头 |
 *
 * ⚠️ 最后一条不是「以后顺手补」：浏览器不允许媒体元素带自定义头。需要鉴权的
 * 音源要么由服务端把 Cookie 换成短期 URL，要么另建 Service Worker / MSE 桥。
 * 现在遇到非空 `headers` 只打一条日志，避免静默表现为「点了没反应」。
 */
private class WebAudioPlatformPlayer : PlatformPlayer {

    private val audio: HTMLAudioElement = createAudioElement()

    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
    override val formatInfo: StateFlow<AudioFormatInfo?> = _formatInfo.asStateFlow()

    /** 起播位置：元数据就绪前 `currentTime` 写不进去，先记下来。 */
    private var pendingStartMs: Long = 0L

    /** 用户主动 `stop()` 后的 `pause` 事件不应被当成 Paused。 */
    private var stopping: Boolean = false

    override val supportsPlaybackSpeed: Boolean = true
    override val playbackSpeed: Float get() = audio.playbackRate.toFloat()

    override val supportsSeekableRemoteStreams: Boolean = true
    override val supportsGaplessQueue: Boolean = false
    override val supportsNativeCrossfade: Boolean = false
    override val supportsExclusiveAudio: Boolean = false
    override val audioEffectCapabilities: AudioEffectCapabilities = AudioEffectCapabilities.NONE

    init {
        audio.preload = "auto"
        // 播放器不进入布局；`playsinline` 防止部分移动浏览器强制全屏接管。
        audio.setAttribute("playsinline", "")

        audio.onloadedmetadata = {
            applyDuration()
            applyPendingStart()
            if (_state.value == PlatformPlaybackState.Buffering && audio.readyState >= HAVE_FUTURE_DATA) {
                _state.value = PlatformPlaybackState.Ready
            }
        }
        audio.ondurationchange = { applyDuration() }
        audio.oncanplay = {
            if (_state.value == PlatformPlaybackState.Buffering) {
                _state.value = PlatformPlaybackState.Ready
            }
        }
        audio.ontimeupdate = { syncPosition() }
        audio.onplay = {
            stopping = false
            _state.value = PlatformPlaybackState.Playing
        }
        audio.onplaying = {
            stopping = false
            _state.value = PlatformPlaybackState.Playing
        }
        audio.onwaiting = {
            if (!stopping && !audio.paused) _state.value = PlatformPlaybackState.Buffering
        }
        audio.onpause = {
            if (!stopping && !audio.ended && _state.value == PlatformPlaybackState.Playing) {
                _state.value = PlatformPlaybackState.Paused
            }
            syncPosition()
        }
        audio.onended = {
            syncPosition()
            _state.value = PlatformPlaybackState.Ended
        }
        // `onerror` 在 DOM 绑定里的类型是 `OnErrorEventHandler`（五个参数、返回
        // JsAny?），不是普通 EventListener；用 addEventListener 才拿得到标准事件。
        audio.addEventListener("error", {
            val code = audio.error?.code
            _state.value = PlatformPlaybackState.Error(
                if (code != null) "浏览器媒体错误: MediaError($code)" else "浏览器媒体错误",
            )
        })
    }

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        stopping = false
        pendingStartMs = startPositionMs.coerceAtLeast(0L)
        _positionMs.value = pendingStartMs
        _durationMs.value = metadata?.durationMs?.coerceAtLeast(0L) ?: 0L
        _formatInfo.value = null
        _state.value = PlatformPlaybackState.Buffering

        if (headers.isNotEmpty()) {
            println(
                "[WebAudioPlatformPlayer] 浏览器媒体元素无法附加请求头，已忽略 " +
                    "${headers.size} 个（${headers.keys.joinToString()}）：$url",
            )
        }

        audio.src = url
        audio.load()
        applyPendingStart()
    }

    override fun play() {
        stopping = false
        // 浏览器的 `play()` 返回 Promise；被自动播放策略拒绝时只会触发
        // unhandled rejection，不产生 error 事件。这里不等待结果，状态以
        // onplay / onplaying 为准，避免「UI 已显示播放但实际没出声」。
        audio.play()
    }

    override fun pause() {
        audio.pause()
    }

    override fun seekTo(positionMs: Long) {
        val targetMs = positionMs.coerceAtLeast(0L).let { requested ->
            val durationMs = _durationMs.value
            if (durationMs > 0L) requested.coerceAtMost(durationMs) else requested
        }
        _positionMs.value = targetMs
        if (audio.readyState >= HAVE_METADATA) {
            audio.currentTime = targetMs / 1000.0
            pendingStartMs = 0L
        } else {
            // 元数据还没到：先记下来，由 onloadedmetadata 补发。
            pendingStartMs = targetMs
        }
    }

    override fun stop() {
        stopping = true
        audio.pause()
        runCatching { audio.currentTime = 0.0 }
        _positionMs.value = 0L
        pendingStartMs = 0L
        _state.value = PlatformPlaybackState.Idle
    }

    override fun release() {
        stop()
        runCatching {
            audio.removeAttribute("src")
            audio.load()
        }
        _formatInfo.value = null
        _durationMs.value = 0L
    }

    override fun setVolume(volume: Float) {
        audio.volume = volume.coerceIn(0f, 1f).toDouble()
    }

    override fun getVolume(): Float = audio.volume.toFloat()

    override fun setPlaybackSpeed(speed: Float) {
        // 与桌面/Android 的 0.25~4.0 对齐；浏览器自己保证保持音调。
        audio.playbackRate = speed.coerceIn(0.25f, 4.0f).toDouble()
    }

    private fun applyDuration() {
        val seconds = audio.duration
        if (seconds.isFinite() && seconds > 0.0) {
            _durationMs.value = (seconds * 1000.0).toLong()
        }
    }

    private fun applyPendingStart() {
        val target = pendingStartMs
        if (target <= 0L || audio.readyState < HAVE_METADATA) return
        pendingStartMs = 0L
        runCatching { audio.currentTime = target / 1000.0 }
    }

    private fun syncPosition() {
        val seconds = audio.currentTime
        if (seconds.isFinite() && seconds >= 0.0) {
            _positionMs.value = (seconds * 1000.0).toLong()
        }
    }

    private companion object {
        // HTMLMediaElement.readyState 常量（DOM 规范），避免依赖各绑定是否导出枚举。
        const val HAVE_METADATA = 1
        const val HAVE_FUTURE_DATA = 3

        fun createAudioElement(): HTMLAudioElement =
            document.createElement("audio") as HTMLAudioElement
    }
}

actual fun createPlatformPlayer(context: PlatformContext): PlatformPlayer = WebAudioPlatformPlayer()
