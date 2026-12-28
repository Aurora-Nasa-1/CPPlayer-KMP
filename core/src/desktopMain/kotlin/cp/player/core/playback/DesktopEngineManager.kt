package cp.player.core.playback

import cp.player.core.license.VipLicenseManager
import cp.player.core.monitor.AppLog
import cp.player.core.music.DrmPlaybackInfo
import cp.player.core.playback.drm.WebViewDrmBrowser
import cp.player.core.playback.drm.WebViewDrmPlatformPlayer
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.logging.Logger

/**
 * 桌面端播放引擎**输出模式**。
 *
 * ⚠️ 两个值都跑同一个 Rust FlickEngine（解码 / DSP / 输出全在引擎内），
 * 差别只在 Windows 的 WASAPI 共享 / 独占这一层：
 * - [FLICK_STANDARD]：共享输出。Windows = WASAPI Shared，经会话混音器；
 *   macOS = CoreAudio，Linux = ALSA，均能与其它应用共存（**默认**）；
 * - [FLICK_EXCLUSIVE]：WASAPI Exclusive。仅 Windows 存在，独占声卡与采样率，
 *   Bit-Perfect 直通（VIP 特权，需显式开启）。
 *
 * macOS / Linux 上 [FLICK_EXCLUSIVE] 永远不会被选中（见 `resolveDesiredEngine`）。
 *
 * 「系统引擎」这个模式**不存在** —— 桌面端没有 rodio / 系统播放器回退路径，
 * 原生库缺失时是直接无输出（见 `NoopDesktopPlatformPlayer`）。
 */
enum class DesktopPlayerEngineType {
    /** 标准共享模式（FlickEngine + WASAPI Shared 共享混音通道）。 */
    FLICK_STANDARD,

    /**
     * 高级发烧独占模式（FlickEngine + WASAPI Exclusive 独占直通 + Bit-Perfect 源码输出 + DSD 软解）。
     * 完全绕过 Windows 系统混音器，专供 VIP 用户，且必须由用户显式打开。
     */
    FLICK_EXCLUSIVE,
}

/**
 * 桌面端播放器引擎管理器，统一由 Rust FlickEngine 驱动，支持动态切换标准共享与 VIP 硬件独占直通。
 */
object DesktopEngineManager {
    private val logger = Logger.getLogger("DesktopEngineManager")

    /** 检查当前系统环境是否已就绪桌面 Rust FlickEngine 原生动态库 */
    val isHiResEngineSupported: Boolean
        get() = DesktopHiResEngine.isAvailable

    /** 仅决定要请求的输出模式。独占是否真正生效仍由原生引擎校验。 */
    internal fun requestedWindowsEngine(
        storage: SettingsStorage,
        isVip: Boolean,
        isBluetooth: Boolean,
        preferredEngine: DesktopPlayerEngineType? = null,
    ): DesktopPlayerEngineType {
        val wantsExclusive = preferredEngine?.let { it == DesktopPlayerEngineType.FLICK_EXCLUSIVE }
            ?: PlaybackSessionSettings.wasapiExclusive(storage)
        val avoidForBt = isBluetooth && AudioOutputSettings.btAvoidExclusive(storage)
        return if (isVip && wantsExclusive && !avoidForBt) {
            DesktopPlayerEngineType.FLICK_EXCLUSIVE
        } else {
            DesktopPlayerEngineType.FLICK_STANDARD
        }
    }

    private var activeDynamicPlayer: DynamicDesktopPlatformPlayer? = null

    /**
     * 创建对应的桌面平台播放器（返回支持动态热切换的路由代理）。
     */
    fun createPlayer(
        preferredEngine: DesktopPlayerEngineType? = null,
        storage: SettingsStorage = defaultSettingsStorage(),
    ): PlatformPlayer = createPlayer(preferredEngine, storage, false)

    internal fun createPlayer(
        preferredEngine: DesktopPlayerEngineType? = null,
        storage: SettingsStorage,
        isVipUser: Boolean,
    ): PlatformPlayer {
        // 引擎特性开关是**能力位的一部分**（gapless / 直连流 / 原生交叉淡化 / 响度），
        // 底层播放器在构造期就会读它们。这里先对齐一次快照，保证「冷启动直接播放」
        // 也按用户上次的选择走，而不是等 AppModel 的启动同步。
        FlickEngineToggles.applyFrom(storage)
        val player = DynamicDesktopPlatformPlayer(storage, preferredEngine, isVipUser)
        activeDynamicPlayer = player
        return player
    }

    /** 主动通知当前播放器重载/热切换引擎模式 */
    fun notifyEngineChanged() {
        activeDynamicPlayer?.checkAndSwitchEngine(force = true)
    }
}

/**
 * 动态切换代理播放器：使桌面端无论何时在设置中切换标准/独占引擎模式、或者卡密激活时，都能即时无缝切换底层模式。
 */
internal class DynamicDesktopPlatformPlayer(
    private val storage: SettingsStorage,
    private val preferredEngine: DesktopPlayerEngineType?,
    private val isVipUser: Boolean,
) : PlatformPlayer {

    companion object {
        private val logger = Logger.getLogger("DynamicDesktopPlatformPlayer")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
    override val formatInfo: StateFlow<AudioFormatInfo?> = _formatInfo.asStateFlow()

    private val _seekFailures = MutableSharedFlow<SeekFailure>(extraBufferCapacity = 8)
    override val seekFailures: SharedFlow<SeekFailure> = _seekFailures.asSharedFlow()

    override val supportsExclusiveAudio: Boolean
        get() = activePlayer.supportsExclusiveAudio

    override val audioEffectCapabilities: AudioEffectCapabilities
        get() = activePlayer.audioEffectCapabilities

    // 引擎级通用能力必须逐个转发：DynamicDesktopPlatformPlayer 是 UI 唯一拿到的实例，
    // 少了任何一个 override，桌面端就会静默退回接口的「不支持」默认值。
    override val supportsPlaybackSpeed: Boolean
        get() = if (drmActive) webViewDrmPlayer?.supportsPlaybackSpeed ?: false else activePlayer.supportsPlaybackSpeed

    override val playbackSpeed: Float
        get() = if (drmActive) webViewDrmPlayer?.playbackSpeed ?: 1f else activePlayer.playbackSpeed
    override val supportsPlaybackPitch: Boolean
        get() = if (drmActive) webViewDrmPlayer?.supportsPlaybackPitch ?: false else activePlayer.supportsPlaybackPitch
    override val playbackPitch: Float
        get() = if (drmActive) webViewDrmPlayer?.playbackPitch ?: 1f else activePlayer.playbackPitch
    override val supportsGaplessQueue: Boolean get() = !drmActive && activePlayer.supportsGaplessQueue
    private val _nativeTrackTransitions = MutableStateFlow<NativeTrackTransition?>(null)
    override val nativeTrackTransitions: StateFlow<NativeTrackTransition?> = _nativeTrackTransitions.asStateFlow()
    private val _nativeCrossfadeStartedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    override val nativeCrossfadeStartedEvents: SharedFlow<Unit> = _nativeCrossfadeStartedEvents.asSharedFlow()
    override val supportsNativeCrossfade: Boolean get() = !drmActive && activePlayer.supportsNativeCrossfade
    override val nativeCrossfadeReady: Boolean get() = !drmActive && activePlayer.nativeCrossfadeReady
    override val supportsSeekableRemoteStreams: Boolean get() = !drmActive && activePlayer.supportsSeekableRemoteStreams

    /**
     * 桌面 DRM 由 WebView EME 路径承载，与当前 Flick 引擎无关；
     * 内核存在即声明能力（`supportedDrmKeySystems()` 已做同一判断），
     * 否则 `PlaybackMediaLoader` 会在 `loadDrm` 之前直接拒绝。
     */
    override val supportsDrm: Boolean
        get() = if (drmActive) webViewDrmPlayer?.supportsDrm ?: false else WebViewDrmBrowser.isAvailable

    private var currentEngineType: DesktopPlayerEngineType = resolveDesiredEngine()
    private var activePlayer: PlatformPlayer = createUnderlyingPlayer(currentEngineType)
    private var forwardJob: Job? = null
    private var webViewForwardJob: Job? = null
    private var licenseJob: Job? = null

    /** 惰性创建的 WebView EME 播放器；null = 尚未创建（首次 DRM 装载时建）。 */
    private var webViewDrmPlayer: WebViewDrmPlatformPlayer? = null

    /**
     * 当前是否由 WebView DRM 路径接管播放。Flick 引擎与浏览器内核是两个
     * 独立音频出口，同一时刻只有一条路径处于活跃状态。
     */
    @Volatile
    private var drmActive: Boolean = false

    private var lastVolume: Float = 1.0f
    private var lastEffectConfig: AudioEffectConfig? = null
    /** 用户设定的倍速；null = 从未改过（引擎默认 1.0，不必重放）。 */
    private var lastPlaybackSpeed: Float? = null
    private var lastPlaybackPitch: Float? = null
    /** 用户设定的引擎侧交叉淡化（enabled, durationMs）。 */
    private var lastCrossfade: Pair<Boolean, Long>? = null
    /** 用户设定的引擎侧交叉淡化曲线（0..3）。 */
    private var lastCrossfadeCurve: Int? = null
    /** 用户设定的引擎侧交叉淡化增强参数。 */
    private var lastCrossfadeEnhancement: FadeEnhancementState? = null
    private var lastFadeGain: Float = 1f

    private data class FadeEnhancementState(
        val smartMode: Boolean,
        val equalPowerBlend: Float,
        val multibandAmount: Float,
        val filterSweepAmount: Float,
        val reverbTailAmount: Float,
        val dynamicDuckingAmount: Float,
    )

    init {
        bindUnderlyingPlayer(activePlayer)
        licenseJob = scope.launch(Dispatchers.Main) {
            VipLicenseManager.licenseState.collect { info ->
                if (currentEngineType == DesktopPlayerEngineType.FLICK_EXCLUSIVE) {
                    if (!info.isActivated) {
                        if (!isVipUser) switchEngine(DesktopPlayerEngineType.FLICK_STANDARD)
                    } else if (info.expiresAtEpochSeconds != null) {
                        DesktopHiResEngine.setExclusiveMode(true)
                    }
                } else if (info.isActivated) {
                    checkAndSwitchEngine()
                }
            }
        }
    }

    /**
     * 解析本次应当使用的输出模式。
     *
     * ### 两条硬规则（都对应过真实事故）
     * 1. **独占必须有 VIP**：卡密失效 / 未激活时一律回到共享，不复用上一次的独占会话；
     * 2. **独占绝不默认开启**：读 [PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE]，
     *    缺失即为 `false`。旧写法是「键不是 STANDARD 且是 VIP ⇒ 独占」，
     *    等于让老用户（甚至只激活过卡密、从没进过设置页的用户）在启动瞬间就被
     *    抢走声卡 —— 日志里那句 `SUCCESS: Initialized in EXCLUSIVE (Bit-Perfect) hardware mode!`
     *    就是这么来的。**用户没点过那个开关，就不该听到独占。**
     */
    private fun resolveDesiredEngine(): DesktopPlayerEngineType {
        // WASAPI 独占只存在于 Windows。macOS / Linux 上即使配置里残留了
        // KEY_WASAPI_EXCLUSIVE=true（例如从 Windows 同步过来的设置），也必须回到标准模式，
        // 否则会创建一个永远不可能真正独占的播放器，并在 UI 里谎报独占。
        if (!DesktopHiResEngine.isWindowsHost) return DesktopPlayerEngineType.FLICK_STANDARD
        return DesktopEngineManager.requestedWindowsEngine(
            storage = storage,
            isVip = isVipUser || VipLicenseManager.isVipActive,
            isBluetooth = DesktopAudioOutputMonitor.getOrCreate(storage).activeDevice.value?.isBluetooth == true,
            preferredEngine = preferredEngine,
        )
    }

    private fun createUnderlyingPlayer(type: DesktopPlayerEngineType): PlatformPlayer {
        if (!DesktopEngineManager.isHiResEngineSupported) {
            println("[CPPlayer Engine Manager] Rust FlickEngine 原生动态库未就绪 (rust_lib_flick_player)")
            AppLog.flick(AppLog.Level.ERROR, "DesktopEngineManager", "Rust FlickEngine native library unavailable")
            return NoopDesktopPlatformPlayer("FlickEngine 原生动态库未就绪")
        }

        return if (type == DesktopPlayerEngineType.FLICK_EXCLUSIVE) {
            println("""
================================================================================
[CPPlayer Engine Manager] ACTIVE: FlickEngine WASAPI Exclusive Mode (Bit-Perfect VIP)
[CPPlayer Engine Manager] Hardware Direct Output: Bypassing Windows Audio Mixer
================================================================================
            """.trimIndent())
            AppLog.flick(AppLog.Level.INFO, "DesktopEngineManager", "Creating FlickEngine in WASAPI Exclusive mode (Bit-Perfect)")
            runCatching {
                DesktopHiResPlatformPlayer(isExclusive = true)
            }.getOrElse { err ->
                println("[CPPlayer Engine Manager] FlickEngine Exclusive 创建失败 ($err)，自动回退至 FlickEngine Standard 模式。")
                AppLog.flick(AppLog.Level.WARN, "DesktopEngineManager", "WASAPI Exclusive creation failed; fallback to Standard", throwable = err)
                DesktopHiResPlatformPlayer(isExclusive = false)
            }
        } else {
            val outputBackend = when {
                DesktopHiResEngine.isWindowsHost -> "WASAPI Shared"
                DesktopHiResEngine.isMacHost -> "CoreAudio Shared"
                else -> "ALSA Shared"
            }
            println("""
================================================================================
[CPPlayer Engine Manager] ACTIVE: FlickEngine Standard Mode ($outputBackend)
[CPPlayer Engine Manager] System Mixer Friendly Output
================================================================================
            """.trimIndent())
            AppLog.flick(AppLog.Level.INFO, "DesktopEngineManager", "Creating FlickEngine in Standard mode ($outputBackend)")
            runCatching {
                DesktopHiResPlatformPlayer(isExclusive = false)
            }.getOrElse { err ->
                AppLog.flick(AppLog.Level.ERROR, "DesktopEngineManager", "FlickEngine Standard creation failed", throwable = err)
                NoopDesktopPlatformPlayer("FlickEngine 初始化失败: ${err.message}")
            }
        }
    }

    private fun bindUnderlyingPlayer(player: PlatformPlayer) {
        forwardJob?.cancel()
        forwardJob = scope.launch {
            launch {
                player.state.collect { st ->
                    // WebView DRM 活跃时引擎处于静默状态，其事件不得覆盖 DRM 状态。
                    if (drmActive) return@collect
                    _state.value = st
                    if (st is PlatformPlaybackState.Error && currentEngineType == DesktopPlayerEngineType.FLICK_EXCLUSIVE) {
                        println("[CPPlayer Engine Manager] FlickEngine 独占模式遇到错误: ${st.message}，自动降级至标准模式！")
                        AppLog.flick(AppLog.Level.WARN, "DesktopEngineManager", "Exclusive mode error; downgrading to Standard", st.message)
                        switchEngine(DesktopPlayerEngineType.FLICK_STANDARD)
                    }
                }
            }
            launch { player.positionMs.collect { if (!drmActive) _positionMs.value = it } }
            launch { player.durationMs.collect { if (!drmActive) _durationMs.value = it } }
            launch { player.formatInfo.collect { if (!drmActive) _formatInfo.value = it } }
            launch { player.seekFailures.collect { if (!drmActive) _seekFailures.tryEmit(it) } }
            launch { player.nativeTrackTransitions.collect { if (!drmActive) _nativeTrackTransitions.value = it } }
            launch { player.nativeCrossfadeStartedEvents.collect { if (!drmActive) _nativeCrossfadeStartedEvents.tryEmit(Unit) } }
        }
        player.setVolume(lastVolume)
        lastEffectConfig?.let { player.applyAudioEffect(it) }
        // 热切换（标准 ↔ 独占、VIP 状态变化）之后引擎是全新的，
        // 用户之前设过的倍速与淡化必须重放，否则一换引擎就悄悄回原速。
        lastPlaybackSpeed?.let { player.setPlaybackSpeed(it) }
        lastPlaybackPitch?.let { player.setPlaybackPitch(it) }
        lastCrossfade?.let { (enabled, durationMs) -> player.setNativeCrossfade(enabled, durationMs) }
        lastCrossfadeCurve?.let { curve -> player.setNativeCrossfadeCurve(curve) }
        lastCrossfadeEnhancement?.let { e ->
            player.setNativeCrossfadeEnhancement(
                smartMode = e.smartMode,
                equalPowerBlend = e.equalPowerBlend,
                multibandAmount = e.multibandAmount,
                filterSweepAmount = e.filterSweepAmount,
                reverbTailAmount = e.reverbTailAmount,
                dynamicDuckingAmount = e.dynamicDuckingAmount,
            )
        }
        player.setFadeGain(lastFadeGain)
    }

    private fun switchEngine(target: DesktopPlayerEngineType) {
        if (target == currentEngineType) return
        println("[CPPlayer Engine Manager] Switching active engine from $currentEngineType to $target")
        AppLog.flick(AppLog.Level.INFO, "DesktopEngineManager", "Switching engine: $currentEngineType -> $target")
        val oldPlayer = activePlayer
        try {
            oldPlayer.stop()
            oldPlayer.release()
            DesktopHiResEngine.shutdownEngine()
        } catch (t: Throwable) {
            logger.warning("[ENGINE] Error releasing player: ${t.message}")
        }
        currentEngineType = target
        activePlayer = createUnderlyingPlayer(target)
        bindUnderlyingPlayer(activePlayer)
    }

    fun checkAndSwitchEngine(force: Boolean = false) {
        val desired = resolveDesiredEngine()
        if (desired != currentEngineType || force) {
            logger.info("[ENGINE] Switching engine from $currentEngineType to $desired")
            AppLog.flick(AppLog.Level.INFO, "DesktopEngineManager", "checkAndSwitchEngine(force=$force): $currentEngineType -> $desired")
            val oldPlayer = activePlayer
            try {
                oldPlayer.stop()
                oldPlayer.release()
                DesktopHiResEngine.shutdownEngine()
            } catch (t: Throwable) {
                logger.warning("[ENGINE] Error releasing previous player: ${t.message}")
            }
            currentEngineType = desired
            activePlayer = createUnderlyingPlayer(desired)
            bindUnderlyingPlayer(activePlayer)
        }
    }

    private fun obtainWebViewDrmPlayer(): WebViewDrmPlatformPlayer? {
        webViewDrmPlayer?.let { return it }
        val created = WebViewDrmPlatformPlayer.create() ?: return null
        webViewDrmPlayer = created
        webViewForwardJob?.cancel()
        webViewForwardJob = scope.launch {
            launch { created.state.collect { st -> if (drmActive) _state.value = st } }
            launch { created.positionMs.collect { if (drmActive) _positionMs.value = it } }
            launch { created.durationMs.collect { if (drmActive) _durationMs.value = it } }
        }
        created.setVolume(lastVolume)
        return created
    }

    /** 退出 DRM 模式：WebView 侧停播（浏览器与桥接服务保留，下一首 DRM 曲目可复用）。 */
    private fun leaveDrmMode() {
        if (!drmActive) return
        drmActive = false
        webViewDrmPlayer?.stop()
        _formatInfo.value = null
    }

    override suspend fun loadDrm(
        url: String,
        drm: DrmPlaybackInfo,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        val player = obtainWebViewDrmPlayer()
            ?: throw UnsupportedOperationException("WebView EME 播放器不可用：本地 DRM 桥接服务启动失败")
        drmActive = true
        println("[CPPlayer Engine Manager] Track loadDrm() -> WebView EME bridge")
        player.loadDrm(url, drm, startPositionMs, headers, metadata)
    }

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        leaveDrmMode()
        checkAndSwitchEngine()
        println("[CPPlayer Engine] Track load() -> Engine: $currentEngineType, URL: $url")
        AppLog.flick(
            AppLog.Level.INFO,
            "DesktopEngineManager",
            "load -> $currentEngineType: ${AppLog.sanitizeSource(url)}",
            "startPosMs=$startPositionMs",
        )
        activePlayer.load(url, startPositionMs, headers, metadata)
    }

    override fun play() {
        if (drmActive) {
            webViewDrmPlayer?.play()
        } else {
            checkAndSwitchEngine()
            activePlayer.play()
        }
    }

    override fun pause() {
        if (drmActive) webViewDrmPlayer?.pause() else activePlayer.pause()
    }

    override fun stop() {
        if (drmActive) webViewDrmPlayer?.stop() else activePlayer.stop()
    }

    override fun seekTo(positionMs: Long) {
        if (drmActive) webViewDrmPlayer?.seekTo(positionMs) else activePlayer.seekTo(positionMs)
    }

    override fun setVolume(volume: Float) {
        lastVolume = volume
        activePlayer.setVolume(volume)
        // DRM 活跃时音量立即作用于 WebView 播放页；非活跃时仅记录，创建时重放。
        if (drmActive) webViewDrmPlayer?.setVolume(volume)
    }

    override fun getVolume(): Float =
        if (drmActive) webViewDrmPlayer?.getVolume() ?: lastVolume else activePlayer.getVolume()

    override fun release() {
        licenseJob?.cancel()
        forwardJob?.cancel()
        webViewForwardJob?.cancel()
        activePlayer.release()
        webViewDrmPlayer?.release()
        webViewDrmPlayer = null
        drmActive = false
    }

    override fun applyAudioEffect(config: AudioEffectConfig) {
        lastEffectConfig = config
        activePlayer.applyAudioEffect(config)
    }

    override fun setPlaybackSpeed(speed: Float) {
        lastPlaybackSpeed = speed
        if (drmActive) webViewDrmPlayer?.setPlaybackSpeed(speed) else activePlayer.setPlaybackSpeed(speed)
    }

    override fun setPlaybackPitch(pitch: Float) {
        lastPlaybackPitch = pitch
        if (drmActive) webViewDrmPlayer?.setPlaybackPitch(pitch) else activePlayer.setPlaybackPitch(pitch)
    }

    override suspend fun queueNext(source: String, headers: Map<String, String>): Boolean =
        activePlayer.queueNext(source, headers)

    override suspend fun queueNext(mediaId: String, source: String, headers: Map<String, String>): Boolean =
        activePlayer.queueNext(mediaId, source, headers)

    override suspend fun queueNext(
        mediaId: String,
        source: String,
        headers: Map<String, String>,
        cacheKey: String?,
        metadata: PlaybackMetadata?,
    ): Boolean = activePlayer.queueNext(mediaId, source, headers, cacheKey, metadata)

    override fun setNativeCrossfade(enabled: Boolean, durationMs: Long) {
        lastCrossfade = enabled to durationMs
        activePlayer.setNativeCrossfade(enabled, durationMs)
    }

    override fun setNativeCrossfadeCurve(curveCode: Int) {
        val clamped = curveCode.coerceIn(0, 3)
        lastCrossfadeCurve = clamped
        activePlayer.setNativeCrossfadeCurve(clamped)
    }

    override fun setNativeCrossfadeEnhancement(
        smartMode: Boolean,
        equalPowerBlend: Float,
        multibandAmount: Float,
        filterSweepAmount: Float,
        reverbTailAmount: Float,
        dynamicDuckingAmount: Float,
    ) {
        val next = FadeEnhancementState(
            smartMode = smartMode,
            equalPowerBlend = equalPowerBlend,
            multibandAmount = multibandAmount,
            filterSweepAmount = filterSweepAmount,
            reverbTailAmount = reverbTailAmount,
            dynamicDuckingAmount = dynamicDuckingAmount,
        )
        lastCrossfadeEnhancement = next
        activePlayer.setNativeCrossfadeEnhancement(
            smartMode = next.smartMode,
            equalPowerBlend = next.equalPowerBlend,
            multibandAmount = next.multibandAmount,
            filterSweepAmount = next.filterSweepAmount,
            reverbTailAmount = next.reverbTailAmount,
            dynamicDuckingAmount = next.dynamicDuckingAmount,
        )
    }

    override fun setFadeGain(gain: Float) {
        val safe = if (gain.isFinite()) gain.coerceIn(0f, 1f) else 1f
        lastFadeGain = safe
        activePlayer.setFadeGain(safe)
    }

    override fun reloadEngine() {
        checkAndSwitchEngine(force = true)
    }

    override fun setPreferredOutputDevice(deviceId: String) {
        DesktopAudioOutputMonitor.getOrCreate(storage).setPreferredDevice(deviceId)
        checkAndSwitchEngine()
    }
}

private class NoopDesktopPlatformPlayer(val reason: String) : PlatformPlayer {
    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Error("音频设备不可用: $reason"))
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()
    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()
    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()
    private val _formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
    override val formatInfo: StateFlow<AudioFormatInfo?> = _formatInfo.asStateFlow()
    override val seekFailures: SharedFlow<SeekFailure> = MutableSharedFlow()
    override suspend fun load(url: String, startPositionMs: Long, headers: Map<String, String>, metadata: PlaybackMetadata?) {}
    override fun play() {}
    override fun pause() {}
    override fun seekTo(positionMs: Long) {}
    override fun stop() {}
    override fun release() {}
    override fun setVolume(volume: Float) {}
    override fun getVolume(): Float = 1.0f
    override val supportsExclusiveAudio: Boolean = false
    override val audioEffectCapabilities: AudioEffectCapabilities = AudioEffectCapabilities.NONE
    override fun applyAudioEffect(config: AudioEffectConfig) {}
}
