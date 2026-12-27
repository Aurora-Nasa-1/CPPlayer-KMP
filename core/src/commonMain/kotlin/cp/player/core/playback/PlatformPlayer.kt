package cp.player.core.playback

import cp.player.core.music.DrmPlaybackInfo
import cp.player.core.util.PlatformContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 一次 seek 最终没能生效。
 *
 * 这是 [PendingSeekTracker.Tick.GaveUp] 的对外形态：宽限期已过、乐观值已放弃、
 * 进度条已回落到 [actualMs]。它是**失败信号**，前端应据此提示用户——
 * 否则失败只能表现为「进度条自己弹回原位」，用户无法区分「我拖错了」和
 * 「这个音源根本不能定位」，也就是最初的「拖了没反应」。
 */
data class SeekFailure(val targetMs: Long, val actualMs: Long)

data class NativeTrackTransition(val mediaId: String, val previousMediaId: String?, val sequence: Long)

internal fun isNativeQueuedTrackEnding(currentMediaId: String?, queuedMediaIds: Map<String, String>, path: String): Boolean {
    val queued = queuedMediaIds[path]
        ?: queuedMediaIds[path.replace('\\', '/')]
        ?: queuedMediaIds[path.replace('/', '\\')]
        ?: return false
    return queued != currentMediaId
}

internal fun resolveNativeTransitionMediaId(
    currentMediaId: String?,
    queuedMediaIds: Map<String, String>,
    path: String,
): String? {
    val direct = queuedMediaIds[path]
        ?: queuedMediaIds[path.replace('\\', '/')]
        ?: queuedMediaIds[path.replace('/', '\\')]
    if (direct != null && direct != currentMediaId) return direct
    val pending = queuedMediaIds.values.filter { it != currentMediaId }.distinct()
    return pending.singleOrNull() ?: direct
}

/**
 * 「无需上报 seek 失败」的实现共用的空流。
 *
 * 用单例而不是在默认实现里现场 `MutableSharedFlow()`：后者每次读属性都会新建对象。
 */
private val NoSeekFailures: SharedFlow<SeekFailure> = MutableSharedFlow()

/**
 * 跨平台通用多媒体播放内核基接口（音频与视频共享）。
 *
 * 封装了基础的播放状态、进度轮询、Seek 状态流与通用生命周期控制。
 */
interface PlatformMediaPlayer {
    val state: StateFlow<PlatformPlaybackState>
    val positionMs: StateFlow<Long>
    val durationMs: StateFlow<Long>

    /**
     * seek 未能生效的事件流。
     *
     * 给默认实现，是为了让「无需上报」的实现（静默输出、测试假播放器）不必改动；
     * 真正的平台播放器应覆盖它，把 [PendingSeekTracker.Tick.GaveUp] 转成事件。
     * 用 SharedFlow 而非 StateFlow：这是**事件**，重新订阅时不该被重放。
     */
    val seekFailures: SharedFlow<SeekFailure> get() = NoSeekFailures

    // ============ 引擎级通用能力（ExoPlayer 式的可选能力位） ============
    //
    // 这一组**全部带默认实现**：rodio、静音输出、测试假播放器、视频播放器
    // 都不必因为「接口多了一个成员」而改动；默认语义就是「我没这个能力」。
    // 能力位与方法成对出现：UI 必须先读能力位再决定要不要显示控件，
    // 否则又会出现「能拖、能存盘、但什么都不发生」的开关。

    /** 是否支持变速播放（保持音调的 time-stretch 由引擎自己负责）。 */
    val supportsPlaybackSpeed: Boolean get() = false

    /** 当前播放速度，`1.0` = 原速。不支持的实现恒为 1。 */
    val playbackSpeed: Float get() = 1f

    /** 设置播放速度，范围由实现自行夹紧；不支持时静默忽略。 */
    fun setPlaybackSpeed(speed: Float) {}

    /** 是否支持独立变调（pitch shift）。不支持的实现恒为 false。 */
    val supportsPlaybackPitch: Boolean get() = false

    /** 当前音高系数，`1.0` = 原调，范围通常为 `0.5..2.0`（±12 半音）。 */
    val playbackPitch: Float get() = 1f

    /** 设置音高系数，范围由实现自行夹紧；不支持时静默忽略。 */
    fun setPlaybackPitch(pitch: Float) {}

    /** 是否支持把下一首源直接排进引擎，由引擎做真正的无缝衔接（gapless / crossfade）。 */
    val supportsGaplessQueue: Boolean get() = false

    /**
     * 把下一首排进引擎队列。[source] 可以是本地文件路径或 http(s) URL，
     * [headers] 只在 URL 场景有意义（Cookie / Referer 等）。
     *
     * 返回 true 表示引擎已接受并完成下一首探测/排队；false 表示不支持或排队失败。
     * 调用方不能在 false 时把它当成“已排入原生队列”，但仍可保留已解析的 URL，
     * 由播完后的 Ended -> playCurrent() 兜底重新装载。
     */
    suspend fun queueNext(source: String, headers: Map<String, String> = emptyMap()): Boolean = false

    /** 带队列标识的预取；原生换源事件用它避免仅按易失效的 URL 猜曲目。 */
    suspend fun queueNext(mediaId: String, source: String, headers: Map<String, String>): Boolean =
        queueNext(source, headers)

    /**
     * 带曲目缓存信息的预取。
     *
     * 支持落盘缓存的引擎（Android Media3）必须用稳定的 [cacheKey] 作为磁盘缓存键，
     * 并记录 [metadata]：否则预取并自动切到下一首时，缓存会以一次性鉴权 URL 为键
     * 且没有曲目信息，管理页只能显示成「未知曲目」，重播也无法命中同一份缓存。
     *
     * 默认退回 [queueNext(mediaId, source, headers)]：不写歌曲缓存的引擎无需关心。
     */
    suspend fun queueNext(
        mediaId: String,
        source: String,
        headers: Map<String, String>,
        cacheKey: String?,
        metadata: PlaybackMetadata?,
    ): Boolean = queueNext(mediaId, source, headers)

    /** 引擎已完成双源切换；宿主只提交对应队列项，不得再次 load。 */
    val nativeTrackTransitions: StateFlow<NativeTrackTransition?> get() = NoNativeTrackTransitions

    /**
     * 引擎已真正开始双源交叉淡化（Rust `crossfader.start()` / `StateChanged(crossfading)`）的瞬时事件。
     *
     * [nativeCrossfadeReady] 只表示「已排下一首 + 输出管线允许」这一武装前提，不代表引擎此刻已经起手；
     * 只有本事件到达才说明引擎接管了音量曲线，宿主据此取消自己的兜底斜坡。
     *
     * 默认空流：Media3 / 测试替身等不支持真双源淡化的平台不发射，宿主继续走通用音量斜坡。
     * 这是**事件**而非状态：重新订阅不应回放旧值，故用 SharedFlow 而非 StateFlow。
     */
    val nativeCrossfadeStartedEvents: SharedFlow<Unit> get() = NoNativeCrossfadeStartedEvents

    /**
     * 是否支持**引擎侧真交叉淡化**（两个解码源重叠）。
     *
     * ⚠️ 与 [PlaybackFadeController] 的音量斜坡互斥，见 [setNativeCrossfade]。
     */
    val supportsNativeCrossfade: Boolean get() = false

    /**
     * 原生交叉淡化**此刻**是否真的会触发（静态能力位之外的运行时前提）。
     *
     * 引擎侧实现靠「本曲剩余时长 ≤ 淡化时长」起手；旧引擎在拿不到总长（容器的 `n_frames`
     * 缺失，网络流很常见）时会得到剩余 0 而永不触发。新引擎在解码器 EOF 后会用 ring buffer
     * 剩余时长兜底，但该兜底只在确实有下一首源、输出管线也允许双源混合时才有意义。
     *
     * 因此宿主用本属性决定「让位给引擎」还是「自己跑音量斜坡」；静态能力位只说明引擎有这套功能，
     * 不代表当前曲目、队列和输出模式下一定能触发。
     *
     * 默认跟随 [supportsNativeCrossfade]：不支持原生淡化的平台本就没有这层区分。
     */
    val nativeCrossfadeReady: Boolean get() = supportsNativeCrossfade

    /**
     * 配置引擎侧交叉淡化。开启后宿主**必须**停用 FadeRunner 的音量斜坡，
     * 否则两套机制会同时改音量，听感是「淡出两次」。
     */
    fun setNativeCrossfade(enabled: Boolean, durationMs: Long) {}

    /**
     * 配置引擎侧交叉淡化曲线：0 = 等功率，1 = 线性，2 = 平方根，3 = S 曲线。
     * 不支持运行时切曲线的平台静默忽略。
     */
    fun setNativeCrossfadeCurve(curveCode: Int) {}

    /**
     * 配置引擎侧增强型交叉淡化 DSP（等功率稳压 + 分频段让位 + 滤镜扫频 + 混响拖尾 + 动态频段让位）。
     */
    fun setNativeCrossfadeEnhancement(
        smartMode: Boolean,
        equalPowerBlend: Float,
        multibandAmount: Float,
        filterSweepAmount: Float,
        reverbTailAmount: Float,
        dynamicDuckingAmount: Float,
    ) {}

    /**
     * 通知平台当前淡入/淡出包络比例（0..1，与用户音量分离），供动态等响度补偿在淡入淡出期间同步跟随。
     */
    fun setFadeGain(gain: Float) {}

    /**
     * 引擎能否**直接**播放并定位 http(s) 流。
     *
     * `true` 时，宿主不应再为了「让拖动生效」而把正在播的流切成本地副本 ——
     * 那会重新 load 一次、产生一声咔哒，纯属多余。这个能力位存在之前，
     * 「后台落盘 → 用户第一次拖动时切本地」是桌面 FLAC 流唯一能 seek 的办法。
     */
    val supportsSeekableRemoteStreams: Boolean get() = false

    /** 是否能播放受 DRM 保护的流。默认 false：Flick / Desktop / 测试替身都没有 CDM。 */
    val supportsDrm: Boolean get() = false

    suspend fun load(
        url: String,
        startPositionMs: Long = 0L,
        headers: Map<String, String> = emptyMap(),
        metadata: PlaybackMetadata? = null,
    )

    /**
     * 装载受 DRM 保护的流。
     *
     * [drm.exchangeLicense] 由宿主 Provider 提供，平台只负责把 CDM 生成的 challenge
     * 原样交给它，并把返回的 license 原样交给 CDM；不得记录、缓存或持久化任一方。
     */
    suspend fun loadDrm(
        url: String,
        drm: DrmPlaybackInfo,
        startPositionMs: Long = 0L,
        headers: Map<String, String> = emptyMap(),
        metadata: PlaybackMetadata? = null,
    ) {
        throw UnsupportedOperationException("DRM playback is not supported on this platform")
    }
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun stop()
    fun release()
    fun setVolume(volume: Float)
    fun getVolume(): Float
}

private val NoNativeTrackTransitions: StateFlow<NativeTrackTransition?> = MutableStateFlow(null)

private val NoNativeCrossfadeStartedEvents: SharedFlow<Unit> = MutableSharedFlow()

interface PlatformPlayer : PlatformMediaPlayer {
    val formatInfo: StateFlow<AudioFormatInfo?>

    /**
     * 本平台**当前**是否正在以音频独占（绕过系统混音器直接输出）方式工作。
     *
     * 桌面端 = WASAPI Exclusive 是否生效（VIP + 用户显式开启，默认关）；
     * Android 端 FlickEngine 恒为 true（Oboe / USB DAC 直通），Media3 为 false。
     *
     * ⚠️ 与 `AudioEffectCapabilities` 的关系**不是互斥**：FlickEngine 的 PEQ / 声道平衡
     * 跑在引擎自己的 DSP 管线里，独占照样能用，所以这里真为 true 时**不要**顺手把音效页禁用。
     * （只有「独占绕开系统音效链」的平台才互斥 —— 本仓目前没有这种实现。）
     */
    val supportsExclusiveAudio: Boolean get() = false

    // ============ 音效 ============

    /**
     * 本平台对音效各能力的支持情况（见 [AudioEffectCapabilities]）。
     *
     * 给默认值 [AudioEffectCapabilities.NONE]，是为了让「不支持音效」的实现
     * （桌面 rodio、静默输出装饰器、测试假播放器）**不必改动** ——
     * 与 [supportsExclusiveAudio] 同一套思路。
     *
     * ⚠️ 设置页必须读它来决定是否**明示禁用**。不读的后果是桌面端出现一组
     * 「能拖、能存盘、但什么都不发生」的滑杆 —— 用户会以为自己调生效了。
     */
    val audioEffectCapabilities: AudioEffectCapabilities get() = AudioEffectCapabilities.NONE

    /**
     * 应用一份音效配置（全量覆盖，平台层自行 diff）。
     *
     * ### 为什么传整体快照而不是三个 setter
     * 三块效果（PEQ / 声道平衡 / 响度均衡）在平台层往往落在**同一条效果链**上
     * （Android 就是 `DynamicsProcessing` 一个实例）。分次下发会让每次调节都
     * 重建链或局部改动，前者导致听感断续、后者容易漏掉必须一起改的耦合参数。
     * 详见 [AudioEffectConfig] 的 KDoc。
     *
     * ### 契约
     * - **必须可重复调用**：同一份配置连续调用两次应当无副作用；
     * - **必须容忍 [AudioEffectConfig.enabled] = false**：等价于拆除效果链回直通；
     * - **不得抛异常**：平台不支持时静默忽略即可（能力已由
     *   [audioEffectCapabilities] 声明，UI 侧已据此禁用）；
     * - [AudioEffectConfig.enabled] = true 但平台不支持时，**不报错也不尝试**。
     *
     * 默认空实现：不支持音效的平台无需覆写。
     */
    fun applyAudioEffect(config: AudioEffectConfig) {}

    /**
     * 重载/热切换底层播放引擎（例如在设置中切换标准/Hi-Res独占引擎时调用）。
     * 默认空实现。
     */
    fun reloadEngine() {}

    /**
     * 重新绑定当前输出路由（例如切换 Android USB 独占开关时，不销毁播放器原地切 AAudio/USB）。
     * 默认空实现。
     */
    fun reloadOutputRouting() {}

    /**
     * 重新应用 Android 音频焦点策略配置（在设置页修改音频焦点模式/规则后调用）。
     * 默认空实现。
     */
    fun reloadAudioFocusPolicy() {}

    /** 在空闲/暂停退至后台或服务清理时释放可抢占的独占声卡句柄。默认空实现。 */
    fun releaseExclusiveAudioIfIdle() {}

    /**
     * 设置首选输出设备 ID（空串表示跟随系统默认）。
     * Android Media3 调用 `ExoPlayer.setPreferredAudioDevice`；Android USB 独占据此挑选多 DAC；
     * 桌面端记录偏好并在需要时触发输出路由联动。
     */
    fun setPreferredOutputDevice(deviceId: String) {}

    /** 当前是否正走 UAC2 USB 独占直通会话。 */
    val isUsbDirectActive: Boolean get() = false

    /** 当前是否已应用 Android 14+ Bit-Perfect Mixer。 */
    val isBitPerfectMixerActive: Boolean get() = false

    /** 当前 USB DAC 硬件状态快照（未知/非 USB 独占模式为 null）。 */
    val usbHardwareStatus: UsbHardwareStatus? get() = null
}


sealed class PlatformPlaybackState {
    data object Idle : PlatformPlaybackState()
    data object Buffering : PlatformPlaybackState()
    data object Ready : PlatformPlaybackState()
    data object Playing : PlatformPlaybackState()
    data object Paused : PlatformPlaybackState()
    data object Ended : PlatformPlaybackState()
    data class Error(val message: String) : PlatformPlaybackState()
}

expect fun createPlatformPlayer(context: PlatformContext): PlatformPlayer
