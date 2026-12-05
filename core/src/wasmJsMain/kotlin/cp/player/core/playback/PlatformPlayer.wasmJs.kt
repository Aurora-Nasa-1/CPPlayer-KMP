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
 * ## 媒体面怎么接
 *
 * URL 一律指向原生端的 `GET /stream?mediaId=…&token=…`（见 `LocalServer.jvm.kt`）：
 * 上游鉴权头、Cookie、签名 URL 都留在原生端，浏览器只拿一个同源或局域网可达的中转地址。
 * 服务端把 `Range` / `Content-Range` / `Content-Length` 原样透传，所以 `<audio>` 自带
 * 的缓冲、拖动与断点续传全都有效 —— **不要**在客户端再拼 Range 逻辑。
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

    /**
     * 元素**必须挂进 DOM**。
     *
     * 桌面 Chrome / Firefox 允许游离节点出声，但移动端（尤其 iOS Safari）对未插入文档的
     * 媒体元素行为不稳定：可能 `play()` 直接 reject，或进入后台后停止。
     * 用 `display:none` 挂进 body 即可，不参与布局，也不会触发任何可见控件。
     */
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

    /** 用户主动 `stop()` / `release()` 后的 `pause` 事件不应被当成 Paused。 */
    private var stopping: Boolean = false

    /** 最近一次 `load` 的地址，仅用于错误信息定位（不参与播放决策）。 */
    private var lastUrl: String? = null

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
        audio.setAttribute("webkit-playsinline", "")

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
        // `stalled` 与 `waiting` 的区别：前者是「一个多秒没有新数据进来」，后者是「要播但缓冲不够」。
        // 中转链路（上游签名过期 / 网络抖动）最常命中的就是 stalled，不处理的话状态会
        // 一直停在 Playing，而实际上一点声音都没有。
        audio.onstalled = {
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
        audio.addEventListener("error", { _state.value = PlatformPlaybackState.Error(describeMediaError()) })
    }

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        stopping = false
        lastUrl = url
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
        // 先 `load()` 再 `applyPendingStart()`：`load()` 会把 currentTime 复位到 0，
        // 顺序反了的话「带进度接力」的那一次 seek 会被冲掉。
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
        // 摘掉 src 并 `load()`：这一步会真正中止还在进行的分段下载 / 连接，
        // 只 `pause()` 的话中转服务端那条 socket 还占着。
        runCatching {
            audio.removeAttribute("src")
            audio.load()
        }
        // 元素本身也摘掉，避免「进出本机播放几次后」页面上堆一排隐藏 `<audio>`。
        runCatching { audio.parentNode?.removeChild(audio) }
        _formatInfo.value = null
        _durationMs.value = 0L
        lastUrl = null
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

    /**
     * 把 `MediaError` 翻译成能定位问题的句子。
     *
     * 浏览器对 `<audio src>` 的 HTTP 失败**只说一句** `MediaError(4)`，
     * 而这条链路上 4xx 的来源只有那么几种（令牌不对 / 媒体面被关 / 上游签名过期）。
     * 不把候选原因写出来的话，用户看到的「播放不了」和「服务器挂了」长得一模一样。
     */
    private fun describeMediaError(): String {
        // `MediaError.code` 在 DOM 绑定里是 Short，统一转 Int 再分支，避免与常量类型打架。
        val code = audio.error?.code?.toInt()
        val hint = when (code) {
            MEDIA_ERR_ABORTED -> "拉流被中止"
            MEDIA_ERR_NETWORK -> "网络中断（中转服务端可能已停止，或上游连接被掐断）"
            MEDIA_ERR_DECODE -> "解码失败（浏览器不支持该编码 / 容器，例如 DSD、部分 WavPack）"
            MEDIA_ERR_SRC_NOT_SUPPORTED -> "地址不可播放（常见原因：流令牌不对、媒体面被关、上游签名过期，或格式不支持）"
            else -> "浏览器媒体错误"
        }
        val target = lastUrl?.let { " · $it" }.orEmpty()
        return "$hint（MediaError(${code ?: "?"}) · readyState=${audio.readyState} " +
            "networkState=${audio.networkState}）$target"
    }

    private companion object {
        // HTMLMediaElement.readyState 常量（DOM 规范），避免依赖各绑定是否导出枚举。
        const val HAVE_METADATA = 1
        const val HAVE_FUTURE_DATA = 3

        // HTMLMediaElement.error.code 常量（DOM 规范）。
        const val MEDIA_ERR_ABORTED = 1
        const val MEDIA_ERR_NETWORK = 2
        const val MEDIA_ERR_DECODE = 3
        const val MEDIA_ERR_SRC_NOT_SUPPORTED = 4

        /**
         * 建元素并挂到文档里（见 [audio] 的说明）。
         * `display:none` 而不是 `hidden` 属性：后者在某些浏览器上会影响媒体生命周期。
         */
        fun createAudioElement(): HTMLAudioElement {
            val element = document.createElement("audio") as HTMLAudioElement
            element.style.display = "none"
            element.setAttribute("aria-hidden", "true")
            document.body?.appendChild(element)
            return element
        }
    }
}

actual fun createPlatformPlayer(context: PlatformContext): PlatformPlayer = WebAudioPlatformPlayer()
