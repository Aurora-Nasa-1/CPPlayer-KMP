package cp.player.core.playback

import cp.player.core.monitor.AppLog
import cp.player.core.util.NativeLibraryLocator
import cp.player.core.util.VirtualThreadDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.logging.Level
import java.util.logging.Logger

/**
 * 桌面端 Hi-Res 发烧音频底层事件。
 */
sealed class DesktopAudioEvent {
    data class StateChanged(val state: String, val path: String? = null) : DesktopAudioEvent()
    data class Progress(
        val positionSecs: Double,
        val durationSecs: Double,
        val bufferLevel: Double,
    ) : DesktopAudioEvent()
    data class TrackEnded(val path: String) : DesktopAudioEvent()
    data class CrossfadeStarted(val fromPath: String, val toPath: String) : DesktopAudioEvent()
    data class Error(val message: String) : DesktopAudioEvent()
    data class NextTrackReady(val path: String) : DesktopAudioEvent()
    data class FormatChanged(
        val sampleRate: Int,
        val bitrate: Int,
        val bitDepth: Int = 0,
        val channels: Int = 0,
        val codecName: String = "",
    ) : DesktopAudioEvent()
}

internal fun desktopFlickLibraryCandidates(libFileName: String): List<File> =
    NativeLibraryLocator.candidates(
        owner = DesktopHiResEngine::class.java,
        names = listOf(libFileName),
        includeMacBundle = true,
    ) { out ->
        val userDir = File(System.getProperty("user.dir"))
        // 工作区里的引擎构建目录（dev 模式）
        out += File(userDir, "native/flick-player-engine/target/release/$libFileName")
        out += File(userDir, "../native/flick-player-engine/target/release/$libFileName")
        // 持久化目录放最后 —— 它可能残留旧版本 DLL（曾因排在 app/native 之前
        // 而遮蔽新 DLL，旧 DLL 缺 nativeGetProgress 等导出 ⇒ UnsatisfiedLinkError）。
        out += File(System.getProperty("user.home"), ".cpplayer/native/$libFileName")
    }

internal data class WasapiModeResult(val applied: Boolean, val active: Boolean)

/** 下发已通过授权判断的请求。缺少 JNI 导出或原生调用失败时只能退回共享模式。 */
internal inline fun applyWasapiMode(
    exclusive: Boolean,
    setNativeMode: (Boolean) -> Boolean,
    setProcessEnv: (String, String) -> Unit,
): WasapiModeResult {
    val applied = runCatching { setNativeMode(exclusive) }.getOrDefault(false)
    val active = exclusive && applied
    if (!active) setProcessEnv("CP_WASAPI_EXCLUSIVE", "0")
    return WasapiModeResult(applied, active)
}

/**
 * 桌面端原生发烧音频引擎 JNI 桥接单例。
 *
 * 底层基于专有 Rust `rust_lib_flick_player`（Symphonia 解码 + 64位浮点 DSP）：
 * - Windows：cpal → WASAPI（Shared / Exclusive Bit-Perfect）；
 * - macOS：cpal → CoreAudio（共享输出；没有 WASAPI 独占）；
 * - Linux：cpal → ALSA（共享输出）。
 *
 * 在未编译/未附带原生动态库（.dll / .dylib / .so）时，[isAvailable] 为 false，不产生任何副作用。
 */
object DesktopHiResEngine {
    private val logger = Logger.getLogger("DesktopHiResEngine")
    private const val LIB_NAME = "rust_lib_flick_player"

    /**
     * 当前宿主是否 Windows。
     *
     * WASAPI 独占（`CP_WASAPI_EXCLUSIVE` / Bit-Perfect）只在 Windows 上有意义；
     * macOS 的 CoreAudio 与 Linux 的 ALSA 都走共享输出，宿主必须据此把
     * 独占能力位报成 false，而不是「发出去了但永远不生效」。
     */
    internal val isWindowsHost: Boolean =
        System.getProperty("os.name", "").lowercase().contains("win")

    /** 当前宿主是否 macOS。仅用于日志与路径提示；CoreAudio 由引擎内部 cpal 处理。 */
    internal val isMacHost: Boolean =
        System.getProperty("os.name", "").lowercase().contains("mac")

    /**
     * 进度轮询间隔（ms）。
     *
     * 引擎**不推送** Progress 事件（`AudioEvent::Progress` 在 Rust 侧从不被构造，
     * `nativePollEvent` 的事件流里永远不会有 Progress）—— 进度只能由宿主按节拍拉取
     * `nativeGetProgress`。legacy 的 `FlickPlayer.startPositionPolling` 用 50 ms；
     * 100 ms 对 `SeekSettle.TOLERANCE_MS`（250 ms）的对账窗口够用，又不给 JNI 添负担。
     *
     * 漏掉这层轮询的表现（真实事故）：无总时长、进度条不动、拖动进度条无效
     * —— 时长为 0 时进度条把拖动目标 coerce 成 0，seek 永远落在开头。
     */
    private const val PROGRESS_POLL_INTERVAL_MS = 100L

    @Volatile
    private var _isAvailable = false
    val isAvailable: Boolean get() = _isAvailable

    @Volatile
    private var isInitialized = false

    /**
     * 异步预热桌面原生音频库。在 JVM / 应用启动入口尽早调用，
     * 利用后台守护线程提前完成动态库查找、dlopen 加载与 native context 注册，
     * 避免首播时在主线程/音频线程卡顿。
     */
    fun preloadAsync() {
        Thread {
            runCatching {
                if (isAvailable && !isInitialized) {
                    initEngine()
                }
            }
        }.apply {
            isDaemon = true
            name = "DesktopHiResEngine-Prewarm"
        }.start()
    }

    /**
     * 专用引擎线程调度器。
     * 所有 JNI 调用通过此调度器串行执行，避免阻塞 Swing EDT / Compose 渲染出帧。
     */
    val engineDispatcher: CoroutineDispatcher =
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "DesktopHiResEngine-JNI").apply { isDaemon = true }
        }.asCoroutineDispatcher()

    private val _engineState = MutableStateFlow("Idle")
    val engineState: StateFlow<String> = _engineState.asStateFlow()

    private val _engineProgress = MutableStateFlow(DesktopAudioEvent.Progress(0.0, 0.0, 0.0))
    val engineProgress: StateFlow<DesktopAudioEvent.Progress> = _engineProgress.asStateFlow()

    private val _audioEvents = MutableSharedFlow<DesktopAudioEvent>(extraBufferCapacity = 64)
    val audioEvents: SharedFlow<DesktopAudioEvent> = _audioEvents.asSharedFlow()

    private var pollJob: Job? = null
    private var progressJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + VirtualThreadDispatcher.dispatcher)

    init {
        tryLoadLibrary()
        // 设置页改 DSD 模式时由 [FlickEngineToggles] 回调到这里：引擎未初始化时
        // [setDsdOutputMode] 只记值不报错，[initEngine] 成功后会用同一份快照补发一次。
        FlickEngineToggles.registerDsdApplier { mode -> setDsdOutputMode(mode) }
        FlickEngineToggles.registerFfmpegApplier { mode, path -> setFfmpegConfig(mode, path) }
        FlickEngineToggles.registerResamplerApplier { targetRate, algorithm ->
            setResamplerConfig(targetRate, algorithm)
        }
    }

    private fun tryLoadLibrary() {
        // 1. 尝试从系统路径或 java.library.path 加载
        try {
            System.loadLibrary(LIB_NAME)
            _isAvailable = true
            logger.info("Loaded native audio library '$LIB_NAME' from system path.")
            AppLog.flick(AppLog.Level.INFO, "DesktopHiResEngine", "Loaded native library '$LIB_NAME' from system path")
            return
        } catch (_: UnsatisfiedLinkError) {
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "Failed to load '$LIB_NAME' from system path", e)
            AppLog.flick(AppLog.Level.WARN, "DesktopHiResEngine", "Failed to load '$LIB_NAME' from system path", throwable = e)
        }

        // 2. 尝试从应用运行根目录（exe/jar 所在位置）、本地配置目录或工作区常见输出目录查找
        val os = System.getProperty("os.name", "").lowercase()
        val libFileName = when {
            os.contains("win") -> "$LIB_NAME.dll"
            os.contains("mac") -> "lib$LIB_NAME.dylib"
            else -> "lib$LIB_NAME.so"
        }

        val searchCandidates = desktopFlickLibraryCandidates(libFileName)
        for (candidate in searchCandidates) {
            if (candidate.exists()) {
                try {
                    System.load(candidate.absolutePath)
                    _isAvailable = true
                    logger.info("Loaded native audio library from: ${candidate.absolutePath}")
                    AppLog.flick(AppLog.Level.INFO, "DesktopHiResEngine", "Loaded native library: ${AppLog.sanitizeSource(candidate.absolutePath)}")
                    return
                } catch (e: Throwable) {
                    logger.log(Level.WARNING, "Failed loading candidate: ${candidate.absolutePath}", e)
                    AppLog.flick(AppLog.Level.WARN, "DesktopHiResEngine", "Failed loading candidate: ${AppLog.sanitizeSource(candidate.absolutePath)}", throwable = e)
                }
            }
        }

        _isAvailable = false
        // 桌面端**没有** rodio / 系统播放器回退路径：缺库就是无输出（NoopDesktopPlatformPlayer），
        // 这句话旧版写成「Standard Rodio fallback active」，把排查方向直接带偏。
        logger.warning(
            "FlickEngine native library not found ($libFileName). " +
                "Desktop playback will have no audio output; expected locations: " +
                "app/native, <install>/lib/app, <install>/lib" +
                (if (isMacHost) ", or <App>.app/Contents/{app,Resources,Frameworks}." else "."),
        )
        AppLog.flick(AppLog.Level.ERROR, "DesktopHiResEngine", "Native library not found: $libFileName")
    }

    @Synchronized
    fun initEngine(): Boolean {
        if (!_isAvailable) return false
        if (isInitialized) return true

        return try {
            val success = nativeInit()
            if (success) {
                isInitialized = true
                startPolling()
                startProgressPolling()
                // DSD 输出模式是「开流前」的配置：引擎重建（切独占 / 换输出设备）后
                // 必须把用户上次选的模式重放一次，否则会静默回到引擎默认（Auto）。
                // ⚠️ 必须排在两个 startXxxPolling() **之后**：DesktopProgressPollTest 用
                // 源码正则钉住「init 成功路径内两个轮询相邻启动」这条契约，插在中间会红。
                val dsdMode = FlickEngineToggles.dsdMode
                val ffmpegMode = FlickEngineToggles.effectiveFfmpegMode
                val ffmpegPath = FlickEngineToggles.ffmpegPath
                val targetRate = FlickEngineToggles.resamplerTargetRate
                val algo = FlickEngineToggles.resamplerAlgorithm
                runCatching { nativeSetDsdOutputMode(dsdMode) }
                runCatching { nativeSetFfmpegConfig(ffmpegMode, ffmpegPath) }
                runCatching { nativeSetResamplerConfig(targetRate, algo) }
                AppLog.flick(
                    AppLog.Level.INFO,
                    "DesktopHiResEngine",
                    "initEngine succeeded (apiLevel=$apiLevel, exclusive=$_isExclusiveMode)",
                    "dsdMode=$dsdMode, ffmpegMode=$ffmpegMode, resamplerRate=$targetRate, resamplerAlgo=$algo",
                )
            } else {
                AppLog.flick(AppLog.Level.ERROR, "DesktopHiResEngine", "initEngine returned false")
            }
            success
        } catch (e: Throwable) {
            logger.log(Level.SEVERE, "Failed to initialize Desktop Hi-Res Engine", e)
            AppLog.flick(AppLog.Level.ERROR, "DesktopHiResEngine", "initEngine threw exception", throwable = e)
            false
        }
    }

    /**
     * 读取引擎当前进度（位置 / 时长 / 缓冲水位）。
     *
     * ⚠️ 这是宿主获取进度的**唯一**途径：Rust 引擎从不构造 `AudioEvent::Progress`，
     * `nativePollEvent` 的事件流里永远没有 Progress，必须按节拍轮询本方法
     * （与 `reference/cp-player-legacy` 的 `FlickPlayer.startPositionPolling` 同一机制）。
     *
     * 返回 null = 引擎当前没有活动音源（`get_progress` 返回 `null`）。
     */
    /** 旧 DLL 缺 `nativeGetProgress` 导出时置 true，只打一条日志后停止轮询。 */
    private var progressUnavailableLogged = false

    fun getProgress(): DesktopAudioEvent.Progress? {
        if (!isInitialized) return null
        return try {
            parseDesktopProgressJson(nativeGetProgress() ?: return null)
        } catch (e: UnsatisfiedLinkError) {
            // 旧 DLL 没有 DesktopHiResEngine 的 nativeGetProgress 导出。
            // 停止轮询避免每 100 ms 刷一条 UnsatisfiedLinkError。
            if (!progressUnavailableLogged) {
                progressUnavailableLogged = true
                logger.log(
                    Level.WARNING,
                    "nativeGetProgress not available in loaded DLL (stale build?); progress polling disabled",
                    e,
                )
            }
            progressJob?.cancel()
            null
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeGetProgress failed", t)
            null
        }
    }

    /**
     * 进度轮询：把 [getProgress] 的结果按节拍转成 [DesktopAudioEvent.Progress] 事件。
     *
     * 为什么在桥接层合成事件而不是让上层直接轮询：[DesktopHiResPlatformPlayer] 的
     * 时长/位置/seek 对账（`PendingSeekTracker`）全部挂在 `audioEvents` 上，合成事件
     * 让它一行不改就恢复工作；将来引擎真开始推送 Progress 事件时两条路径自然合并
     * （同值重复提交无害）。
     */
    private fun startProgressPolling() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                try {
                    val progress = getProgress()
                    if (progress != null) {
                        _engineProgress.value = progress
                        _audioEvents.tryEmit(progress)
                    }
                } catch (_: Throwable) {
                    // 单次拉取失败不影响下一轮（引擎切换/释放瞬间的竞态）。
                }
                delay(PROGRESS_POLL_INTERVAL_MS)
            }
        }
    }

    fun play(path: String): Boolean {
        if (!isInitialized) return false
        return try {
            nativePlay(path)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativePlay failed for $path", e)
            false
        }
    }

    fun pause(): Boolean {
        if (!isInitialized) return false
        return try {
            nativePause()
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativePause failed", e)
            false
        }
    }

    fun resume(): Boolean {
        if (!isInitialized) return false
        return try {
            nativeResume()
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeResume failed", e)
            false
        }
    }

    fun stop(): Boolean {
        if (!isInitialized) return false
        return try {
            nativeStop()
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeStop failed", e)
            false
        }
    }

    fun seek(positionSecs: Double): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSeek(positionSecs)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSeek failed for $positionSecs", e)
            false
        }
    }

    fun setVolume(volume: Float): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetVolume(volume.coerceIn(0f, 1f))
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetVolume failed for $volume", e)
            false
        }
    }

    fun setEqualizer(enabled: Boolean, freqs: FloatArray, gains: FloatArray, qs: FloatArray): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetEqualizer(enabled, freqs, gains, qs)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetEqualizer failed", e)
            false
        }
    }

    /**
     * 前级增益下发（dB）。`0` = 直通，引擎侧一次乘法都不做。
     *
     * 仅 apiLevel ≥ 4 的 DLL 导出 [nativeSetPreampGain]；旧库没有该符号，这里照其它扩展
     * 方法的样子吞掉 `UnsatisfiedLinkError` 并返回 false —— 宿主在
     * [supportsPreamp] 为 false 时本来就不会走这条路径。
     *
     * 值域在引擎侧再夹一次（-60…+24 dB），宿主传脏值也不会变成离谱增益。
     */
    fun setPreampGain(gainDb: Float): Boolean {
        if (!isInitialized) return false
        if (!gainDb.isFinite()) return false
        return try {
            nativeSetPreampGain(gainDb)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetPreampGain failed for $gainDb dB", e)
            false
        }
    }

    /**
     * V3 下发：在频点 / 增益 / Q 之外多带每段滤波器类型码（高架 / 低架 / 低通 / 高通 / 陷波）。
     *
     * 仅 apiLevel ≥ 3 的 DLL 导出 [nativeSetEqualizerV3]；旧库没有该符号，调用会抛
     * `UnsatisfiedLinkError`，这里与其它扩展方法一样吞掉并返回 false（能力位
     * [supportsFilterTypes] 为 false 时宿主根本不会走这条路径）。
     */
    fun setEqualizerV3(
        enabled: Boolean,
        freqs: FloatArray,
        gains: FloatArray,
        qs: FloatArray,
        types: IntArray,
    ): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetEqualizerV3(enabled, freqs, gains, qs, types)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetEqualizerV3 failed", e)
            false
        }
    }

    fun setFx(
        enabled: Boolean,
        balance: Float,
        tempo: Float = 1.0f,
        damp: Float = 0.35f,
        filterHz: Float = 6800f,
        delayMs: Float = 240f,
        size: Float = 0.5f,
        mix: Float = 0.2f,
        feedback: Float = 0.35f,
        width: Float = 1.0f,
    ): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetFx(enabled, balance, tempo, damp, filterHz, delayMs, size, mix, feedback, width)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetFx failed", e)
            false
        }
    }

    /** 配置完整分区 FFT 卷积与脉冲响应（需 apiLevel ≥ 5）。 */
    fun setConvolver(
        enabled: Boolean,
        irPath: String,
        mix: Float,
        gainDb: Float,
        normalize: Boolean,
    ): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetConvolver(enabled, irPath, mix, gainDb, normalize)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetConvolver failed", e)
            false
        }
    }

    /** 查询当前已加载脉冲响应的元数据 JSON；未加载或旧库返回 null。 */
    fun getConvolverInfo(): String? {
        if (!isInitialized) return null
        return try {
            nativeGetConvolverInfo()
        } catch (e: Throwable) {
            null
        }
    }

    /** 配置空间声场增强（360° 环绕 / 360° 全景 / 耳机互馈，需 apiLevel ≥ 5）。 */
    fun setSpatial(
        surroundEnabled: Boolean,
        surroundIntensity: Float,
        surroundRotationSpeed: Float,
        panoramicEnabled: Boolean,
        panoramicIntensity: Float,
        panoramicAzimuth: Float,
        panoramicElevation: Float,
        crossfeedEnabled: Boolean,
        crossfeedLowCutHz: Float,
        crossfeedHighCutHz: Float,
        crossfeedAttenuationDb: Float,
    ): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetSpatial(
                surroundEnabled,
                surroundIntensity,
                surroundRotationSpeed,
                panoramicEnabled,
                panoramicIntensity,
                panoramicAzimuth,
                panoramicElevation,
                crossfeedEnabled,
                crossfeedLowCutHz,
                crossfeedHighCutHz,
                crossfeedAttenuationDb,
            )
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetSpatial failed", e)
            false
        }
    }

    /** 配置 Eary's Spatial Expander STFT 上混器（需 apiLevel ≥ 6）。 */
    fun setUpmixer(
        enabled: Boolean,
        layout: Int,
        stretch: Float,
        quality: Int,
        mix: Float,
    ): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetUpmixer(enabled, layout, stretch, quality, mix)
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "nativeSetUpmixer failed", e)
            false
        }
    }

    /**
     * 当前是否以硬件独占模式打开设备。
     *
     * 默认 **`false`**（共享）：独占只在用户显式开启且 VIP 有效时才成立。
     * 见 [setExclusiveMode] 与 `PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE` 的说明。
     */
    private var _isExclusiveMode: Boolean = false
    val isExclusiveMode: Boolean get() = _isExclusiveMode

    /**
     * 设置是否开启硬件独占模式 (WASAPI Exclusive / Bit-Perfect 源码输出)。
     * 若为 false，则以 WASAPI 共享模式运行，兼容系统混音器。
     *
     * Rust verifies the signed token before WASAPI may open an exclusive stream.
     * For older DLLs the environment bridge can only request shared mode.
     */
    fun setExclusiveMode(enabled: Boolean): Boolean {
        if (!isWindowsHost) {
            // macOS / Linux 没有 WASAPI 独占。返回「关」是成功语义，返回「开」必须是失败，
            // 否则设置页会显示一个永远不会生效的独占徽标。
            _isExclusiveMode = false
            AppLog.flick(AppLog.Level.INFO, "DesktopHiResEngine", "setExclusiveMode($enabled) skipped on non-Windows host")
            return !enabled
        }
        val token = if (enabled) cp.player.core.license.VipLicenseManager.signedToken().orEmpty() else ""
        val authorized = runCatching { nativeSetVipLicenseV2(token) }.getOrDefault(false)
        val exclusive = enabled && authorized
        val mode = applyWasapiMode(exclusive, ::nativeSetExclusiveMode, ::setProcessEnv)
        _isExclusiveMode = mode.active
        AppLog.flick(
            if (enabled && !_isExclusiveMode) AppLog.Level.WARN else AppLog.Level.INFO,
            "DesktopHiResEngine",
            "setExclusiveMode(requested=$enabled) -> active=$_isExclusiveMode",
            "authorized=$authorized, nativeApplied=${mode.applied}",
        )
        return !enabled || _isExclusiveMode
    }

    /**
     * 设置 DSD 输出模式：0 = PCM Decimation (软解到 PCM), 1 = DoP, 2 = Native DSD, 3 = Auto。
     */
    fun setDsdOutputMode(mode: Int): Boolean {
        if (!isInitialized) return false
        return runCatching { nativeSetDsdOutputMode(mode) }.getOrDefault(false)
    }

    fun setFfmpegConfig(mode: Int, customPath: String): Boolean {
        if (!_isAvailable) return false
        return runCatching { nativeSetFfmpegConfig(mode, customPath) }.getOrDefault(false)
    }

    fun isFfmpegAvailable(): Boolean {
        if (!_isAvailable) return false
        return runCatching { nativeIsFfmpegAvailable() }.getOrDefault(false)
    }

    private fun setProcessEnv(key: String, value: String) {
        try {
            System.setProperty(key, value)
            val os = System.getProperty("os.name", "").lowercase()
            if (os.contains("win")) {
                val linker = java.lang.foreign.Linker.nativeLinker()
                val kernel32 = java.lang.foreign.SymbolLookup.libraryLookup("kernel32", java.lang.foreign.Arena.global())
                val setEnvHandle = kernel32.find("SetEnvironmentVariableW").map {
                    linker.downcallHandle(
                        it,
                        java.lang.foreign.FunctionDescriptor.of(
                            java.lang.foreign.ValueLayout.JAVA_INT,
                            java.lang.foreign.ValueLayout.ADDRESS,
                            java.lang.foreign.ValueLayout.ADDRESS,
                        )
                    )
                }.orElse(null)
                if (setEnvHandle != null) {
                    java.lang.foreign.Arena.ofConfined().use { arena ->
                        val k = allocWideCString(arena, key)
                        val v = allocWideCString(arena, value)
                        // ⚠️ 这里**不能**用 `invokeExact`：Kotlin 会把调用点描述符编译成
                        // `(MemorySegment, MemorySegment)Object`（返回类型取自声明擦除），
                        // 而 downcall handle 的类型是 `(MemorySegment, MemorySegment)int`
                        // —— invokeExact 要求调用点描述符与 handle 类型完全一致，
                        // 返回类型差一个就抛 WrongMethodTypeException。早期版本就是这么写的，
                        // 异常被下面的 catch 静默吞掉 ⇒ `CP_WASAPI_EXCLUSIVE` 从未写成 ⇒
                        // vendored cpal 按其缺省（当时=独占）打开声卡。
                        // `invokeWithArguments` 走 asType 适配，返回值装箱，语义正确。
                        setEnvHandle.invokeWithArguments(k, v)
                    }
                }
            }
        } catch (t: Throwable) {
            logger.warning("setProcessEnv failed for $key: ${t.message}")
        }
    }

    /**
     * 手工铺 UTF-16LE 宽字符 + NUL 结尾的 C 串。
     *
     * 不用 `Arena.allocateFrom(String, Charset)`：那是 **JDK 22+** 的 API，而本项目
     * 生产运行时钉在 JBR 21（`app/build.gradle.kts` 的 `jbrVersion`），运行到那行是
     * `NoSuchMethodError`（同样会被 [setProcessEnv] 的 catch 吞掉）。JDK 21 的
     * `allocateUtf8String` 只支持 UTF-8，`SetEnvironmentVariableW` 要 UTF-16LE，
     * 所以按字节自己铺 —— `Arena.allocate(long)` 与 `asByteBuffer()` 两个版本都有。
     */
    private fun allocWideCString(
        arena: java.lang.foreign.Arena,
        s: String,
    ): java.lang.foreign.MemorySegment {
        val bytes = (s + "\u0000").toByteArray(java.nio.charset.StandardCharsets.UTF_16LE)
        val seg = arena.allocate(bytes.size.toLong())
        seg.asByteBuffer().put(bytes)
        return seg
    }

    fun stopEngine() {
        pollJob?.cancel()
        pollJob = null
        progressJob?.cancel()
        progressJob = null
        isInitialized = false
        cachedApiLevel = 0
        try {
            nativeStop()
        } catch (_: Throwable) {
        }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                try {
                    val eventStr = nativePollEvent()
                    if (!eventStr.isNullOrEmpty() && eventStr != "null") {
                        parseAndEmitEvent(eventStr)
                    } else {
                        delay(40)
                    }
                } catch (_: Throwable) {
                    delay(500)
                }
            }
        }
    }

    private fun parseAndEmitEvent(jsonStr: String) {
        // 轻量手动解析常用 JSON，避免非必要反射
        try {
            when {
                jsonStr.contains("\"StateChanged\"") -> {
                    val state = extractJsonString(jsonStr, "state") ?: "Idle"
                    val path = extractJsonString(jsonStr, "path")
                    AppLog.flick(
                        AppLog.Level.INFO,
                        "DesktopHiResEngine",
                        "Event StateChanged: $state",
                        path?.let { "path=${AppLog.sanitizeSource(it)}" },
                    )
                    _engineState.value = state
                    _audioEvents.tryEmit(DesktopAudioEvent.StateChanged(state, path))
                }
                jsonStr.contains("\"Progress\"") -> {
                    val pos = extractJsonDouble(jsonStr, "position_secs") ?: 0.0
                    val dur = extractJsonDouble(jsonStr, "duration_secs") ?: 0.0
                    val buf = extractJsonDouble(jsonStr, "buffer_level") ?: 0.0
                    val p = DesktopAudioEvent.Progress(pos, dur, buf)
                    _engineProgress.value = p
                    _audioEvents.tryEmit(p)
                }
                jsonStr.contains("\"TrackEnded\"") -> {
                    val path = extractJsonString(jsonStr, "path") ?: ""
                    AppLog.flick(AppLog.Level.INFO, "DesktopHiResEngine", "Event TrackEnded: ${AppLog.sanitizeSource(path)}")
                    _audioEvents.tryEmit(DesktopAudioEvent.TrackEnded(path))
                }
                jsonStr.contains("\"CrossfadeStarted\"") -> {
                    val fromPath = extractJsonString(jsonStr, "from_path")
                        ?: extractJsonString(jsonStr, "fromPath")
                        ?: ""
                    val toPath = extractJsonString(jsonStr, "to_path")
                        ?: extractJsonString(jsonStr, "toPath")
                        ?: ""
                    AppLog.flick(
                        AppLog.Level.INFO,
                        "DesktopHiResEngine",
                        "Event CrossfadeStarted",
                        "from=${AppLog.sanitizeSource(fromPath)} -> to=${AppLog.sanitizeSource(toPath)}",
                    )
                    _audioEvents.tryEmit(DesktopAudioEvent.CrossfadeStarted(fromPath, toPath))
                }
                jsonStr.contains("\"NextTrackReady\"") -> {
                    val path = extractJsonString(jsonStr, "path") ?: ""
                    AppLog.flick(AppLog.Level.DEBUG, "DesktopHiResEngine", "Event NextTrackReady: ${AppLog.sanitizeSource(path)}")
                    _audioEvents.tryEmit(DesktopAudioEvent.NextTrackReady(path))
                }
                jsonStr.contains("\"Error\"") -> {
                    val msg = extractJsonString(jsonStr, "message") ?: "Unknown error"
                    AppLog.flick(AppLog.Level.ERROR, "DesktopHiResEngine", "Event Error: $msg")
                    _audioEvents.tryEmit(DesktopAudioEvent.Error(msg))
                }
                jsonStr.contains("\"FormatChanged\"") -> {
                    val rate = extractJsonInt(jsonStr, "sample_rate") ?: 0
                    val depth = extractJsonInt(jsonStr, "bit_depth") ?: 16
                    val channels = extractJsonInt(jsonStr, "channels") ?: 2
                    val codec = extractJsonString(jsonStr, "codec_name") ?: "PCM"
                    val bitrate = extractJsonInt(jsonStr, "bitrate") ?: 0
                    AppLog.flick(
                        AppLog.Level.INFO,
                        "DesktopHiResEngine",
                        "Event FormatChanged: $codec ${rate}Hz/${depth}bit/${channels}ch",
                        "bitrate=$bitrate",
                    )
                    _audioEvents.tryEmit(DesktopAudioEvent.FormatChanged(rate, bitrate, depth, channels, codec))
                }
            }
        } catch (e: Throwable) {
            logger.log(Level.WARNING, "Failed to parse desktop audio event: $jsonStr", e)
        }
    }

    private fun extractJsonString(json: String, key: String): String? {
        val valueStart = findJsonValueStart(json, key)
        if (valueStart < 0 || json[valueStart] != '"') return null
        var i = valueStart + 1
        var hasEscape = false
        while (i < json.length) {
            val c = json[i]
            if (c == '\\') {
                hasEscape = true
                i += 2
                continue
            }
            if (c == '"') {
                val raw = json.substring(valueStart + 1, i)
                return if (hasEscape) unescapeJson(raw) else raw
            }
            i++
        }
        return null
    }

    private fun unescapeJson(raw: String): String {
        if ('\\' !in raw) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '\\' -> { sb.append('\\'); i += 2 }
                    '"' -> { sb.append('"'); i += 2 }
                    '/' -> { sb.append('/'); i += 2 }
                    'b' -> { sb.append('\b'); i += 2 }
                    'f' -> { sb.append('\u000C'); i += 2 }
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val hex = raw.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                            } else {
                                sb.append(c)
                                i++
                            }
                        } else {
                            sb.append(c)
                            i++
                        }
                    }
                    else -> { sb.append(next); i += 2 }
                }
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun extractJsonDouble(json: String, key: String): Double? =
        jsonNumber(json, key)

    private fun extractJsonInt(json: String, key: String): Int? {
        val valueStart = findJsonValueStart(json, key)
        if (valueStart < 0) return null
        var i = valueStart
        var neg = false
        if (i < json.length && json[i] == '-') {
            neg = true
            i++
        }
        val digitStart = i
        var acc = 0L
        while (i < json.length) {
            val d = json[i] - '0'
            if (d !in 0..9) break
            acc = acc * 10L + d
            if (acc > Int.MAX_VALUE.toLong() + 1L) {
                return json.substring(valueStart, scanDigitsEnd(json, i)).toIntOrNull()
            }
            i++
        }
        if (i == digitStart) return null
        val signed = if (neg) -acc else acc
        return if (signed in Int.MIN_VALUE..Int.MAX_VALUE) signed.toInt() else null
    }

    private fun scanDigitsEnd(json: String, from: Int): Int {
        var i = from
        while (i < json.length && json[i] in '0'..'9') i++
        return i
    }

    /**
     * 释放底层原生音频引擎，彻底关闭并释放 WASAPI 硬件独占流与声卡设备句柄。
     * 在切换回标准引擎、退出应用或销毁播放器时调用。
     */
    fun shutdownEngine(): Boolean {
        if (!_isAvailable) return true
        return try {
            val ok = nativeShutdown()
            isInitialized = false
            cachedApiLevel = 0
            pollJob?.cancel()
            pollJob = null
            progressJob?.cancel()
            progressJob = null
            _engineState.value = "Idle"
            println("[DesktopHiResEngine] Native audio engine shutdown and hardware exclusive device released: $ok")
            AppLog.flick(AppLog.Level.INFO, "DesktopHiResEngine", "shutdownEngine completed (ok=$ok)")
            ok
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "Failed to shutdown native engine", t)
            AppLog.flick(AppLog.Level.ERROR, "DesktopHiResEngine", "shutdownEngine failed", throwable = t)
            false
        }
    }

    @Volatile
    private var cachedApiLevel: Int = 0

    /**
     * 当前 DLL 的 API 等级。`1` = 2026-11-10 之前发布的旧库（只会播本地路径），
     * `2` = 带 HTTP 源 / 变速 / gapless / 动态处理的版本，`3` = 带每段滤波器类型（V3），
     * `4` = 带前级增益（`nativeSetPreampGain`）。
     *
     * 用动态查询（初始化完成后缓存、shutdown 时清零）替代 `by lazy`：避免 UI / 能力位
     * 在 [initEngine] 尚未完成时提前读取而永久锁死在 `1`。
     */
    val apiLevel: Int
        get() {
            // nativeGetEngineApiLevel 只返回编译期常量，不依赖 nativeInit；
            // 只要动态库已加载就能查询，避免设置页在引擎初始化前读到假能力位 1。
            if (!_isAvailable) return 1
            val cached = cachedApiLevel
            if (cached > 0) return cached
            val queried = try {
                nativeGetEngineApiLevel().coerceAtLeast(1)
            } catch (t: Throwable) {
                logger.info("Legacy FlickEngine DLL detected (no nativeGetEngineApiLevel); extended features disabled")
                1
            }
            cachedApiLevel = queried
            return queried
        }

    /** 是否具备本次新增的全部引擎能力（宿主据此决定走直连还是落盘）。 */
    val supportsExtendedFeatures: Boolean get() = apiLevel >= 2

    /**
     * 是否支持每段滤波器类型（高架 / 低架 / 低通 / 高通 / 陷波）与 V3 下发。
     * apiLevel ≥ 3 的引擎才导出 `nativeSetEqualizerV3`；旧 DLL 为 false，UI 明示禁用这些类型。
     * Q 与可变段数走旧 V1 `qs` / 变长数组，不受此位限制。
     */
    val supportsFilterTypes: Boolean get() = apiLevel >= 3

    /**
     * 是否支持前级增益（[setPreampGain]）。
     *
     * apiLevel ≥ 4 的引擎才导出 `nativeSetPreampGain`。旧 DLL 为 false，音效页据此
     * 隐藏前级控件 —— 不给一个能拖、能存盘、声音不变的假滑杆。
     */
    val supportsPreamp: Boolean get() = apiLevel >= 4

    /**
     * 是否支持完整 FFT 卷积与 360° 环绕 / 全景声 / 耳机互馈（apiLevel ≥ 5）。
     */
    val supportsSpatialAndConvolver: Boolean get() = apiLevel >= 5

    /**
     * 是否支持 Eary's Spatial Expander STFT 上混器（apiLevel ≥ 6）。
     */
    val supportsUpmixer: Boolean get() = apiLevel >= 6

    /**
     * 是否支持音量动态等响度补偿与淡入淡出包络跟随（apiLevel ≥ 7）。
     */
    val supportsDynamicLoudness: Boolean get() = apiLevel >= 7

    /**
     * 是否支持增强型交叉淡入淡出 DSP（等功率稳压 / 分频段 / 滤镜扫频 / 混响拖尾 / 动态让位，apiLevel ≥ 7）。
     */
    val supportsSmartCrossfadeDsp: Boolean get() = apiLevel >= 7

    /**
     * 响度均衡（compressor + limiter）只有 apiLevel ≥ 2 的 DLL 才有 JNI 导出。
     * 用 getter 而不是一次性 val：设置页可能在引擎 init 之前就读能力位。
     */
    internal val audioEffectCapabilities: AudioEffectCapabilities
        get() = AudioEffectCapabilities(
            supportsEqualizer = true,
            supportsPreamp = supportsPreamp,
            supportsBalance = true,
            supportsVirtualizer = true,
            supportsLeveling = supportsExtendedFeatures,
            supportsFilterTypes = supportsFilterTypes,
            supportsTone = supportsFilterTypes,
            supportsStereoWidth = true,
            supportsMonoOutput = true,
            supportsReverb = true,
            supportsCompressor = supportsExtendedFeatures,
            supportsLimiter = supportsExtendedFeatures,
            supportsLoudnessContour = supportsDynamicLoudness,
            supportsCrossfeed = supportsSpatialAndConvolver,
            supportsSurround360 = supportsSpatialAndConvolver,
            supportsPanoramic360 = supportsSpatialAndConvolver,
            supportsConvolver = supportsSpatialAndConvolver,
            supportsUpmixer = supportsUpmixer,
        )

    // ======================== 扩展能力（FlickEngine 有实现、旧 DLL 未导出） ========================

    /**
     * 把 Kotlin 的 `Map<String,String>` 摊平成 `[k1, v1, k2, v2, ...]`。
     *
     * JNI 侧刻意不解析 JSON：请求头个数个位数，扁平数组零依赖、零歧义，
     * 也不会因为 header 值里带引号而被 JSON 解析坑到。
     */
    private fun flattenHeaders(headers: Map<String, String>): Array<String> {
        if (headers.isEmpty()) return emptyArray()
        val out = ArrayList<String>(headers.size * 2)
        for ((key, value) in headers) {
            out.add(key)
            out.add(value)
        }
        return out.toTypedArray()
    }

    /** 直连播放 HTTP(S) 流：边下边播、支持 Range seek，不再要求先整首落盘。 */
    fun playUrl(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        if (!isInitialized) return false
        return try {
            nativePlayUrl(url, flattenHeaders(headers))
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativePlayUrl failed for $url", t)
            false
        }
    }

    /** 把下一首（本地路径）排进引擎的无缝队列。 */
    fun queueNext(path: String): Boolean {
        if (!isInitialized) return false
        return try {
            nativeQueueNext(path)
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeQueueNext failed for $path", t)
            false
        }
    }

    /** 把下一首（HTTP 流）排进引擎的无缝队列。 */
    fun queueNextUrl(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        if (!isInitialized) return false
        return try {
            nativeQueueNextUrl(url, flattenHeaders(headers))
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeQueueNextUrl failed for $url", t)
            false
        }
    }

    /** 立刻切到已排队的下一首（由宿主在需要「跳过」但保持 gapless 时用）。 */
    fun skipToNext(): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSkipToNext()
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSkipToNext failed", t)
            false
        }
    }

    /**
     * 引擎侧真交叉淡化（双源重叠）。
     *
     * ⚠️ 与 `PlaybackFadeController` 的音量斜坡**互斥**：两边同时改音量会互相打架。
     * 宿主在启用本能力时不再启动 FadeRunner，见 [PlaybackFadeController]。
     */
    fun setCrossfade(enabled: Boolean, durationSecs: Float): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetCrossfade(enabled, durationSecs.coerceAtLeast(0f))
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetCrossfade failed", t)
            false
        }
    }

    /** 当前输出管线是否可走原生交叉淡化（非直通 / 非 DoP）。 */
    fun isCrossfadePipelineActive(): Boolean {
        if (!isInitialized) return true
        return try {
            nativeIsCrossfadePipelineActive()
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeIsCrossfadePipelineActive failed", t)
            true
        }
    }

    /** 0 = 等功率（默认），1 = 线性，2 = 平方根，3 = S 曲线。 */
    fun setCrossfadeCurve(curve: Int): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetCrossfadeCurve(curve.coerceIn(0, 3))
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetCrossfadeCurve failed", t)
            false
        }
    }

    /** 配置增强型交叉淡入淡出 DSP 参数（需 apiLevel ≥ 7）。 */
    fun setCrossfadeEnhancement(
        smartMode: Boolean,
        equalPowerBlend: Float,
        multibandAmount: Float,
        filterSweepAmount: Float,
        reverbTailAmount: Float,
        dynamicDuckingAmount: Float,
    ): Boolean {
        if (!isInitialized || !supportsSmartCrossfadeDsp) return false
        return try {
            nativeSetCrossfadeEnhancement(
                smartMode = smartMode,
                equalPowerBlend = equalPowerBlend.coerceIn(0f, 1f),
                multibandAmount = multibandAmount.coerceIn(0f, 1f),
                filterSweepAmount = filterSweepAmount.coerceIn(0f, 1f),
                reverbTailAmount = reverbTailAmount.coerceIn(0f, 1f),
                dynamicDuckingAmount = dynamicDuckingAmount.coerceIn(0f, 1f),
            )
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetCrossfadeEnhancement failed", t)
            false
        }
    }

    /** 配置音量动态等响度补偿（需 apiLevel ≥ 7）。 */
    fun setDynamicLoudness(enabled: Boolean, amount: Float, fadeAware: Boolean): Boolean {
        if (!isInitialized || !supportsDynamicLoudness) return false
        return try {
            nativeSetDynamicLoudness(enabled, amount.coerceIn(0f, 1f), fadeAware)
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetDynamicLoudness failed", t)
            false
        }
    }

    /** 更新淡入/淡出包络增益（0..1），与用户目标音量分离（需 apiLevel ≥ 7）。 */
    fun setFadeGain(gain: Float): Boolean {
        if (!isInitialized || !supportsDynamicLoudness) return false
        return try {
            nativeSetFadeGain(gain.coerceIn(0f, 1f))
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetFadeGain failed", t)
            false
        }
    }

    fun setPlaybackSpeed(speed: Float): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetPlaybackSpeed(speed.coerceIn(0.25f, 4.0f))
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetPlaybackSpeed failed", t)
            false
        }
    }

    fun getPlaybackSpeed(): Float {
        if (!isInitialized) return 1f
        return try {
            nativeGetPlaybackSpeed().takeIf { it.isFinite() && it > 0f } ?: 1f
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeGetPlaybackSpeed failed", t)
            1f
        }
    }

    /**
     * 响度均衡：压缩器。阈值/比率/启动/释放/补偿增益，单位与 Rust `set_compressor` 一致。
     */
    fun setCompressor(
        enabled: Boolean,
        thresholdDb: Float,
        ratio: Float,
        attackMs: Float,
        releaseMs: Float,
        makeupGainDb: Float,
    ): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetCompressor(enabled, thresholdDb, ratio, attackMs, releaseMs, makeupGainDb)
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetCompressor failed", t)
            false
        }
    }

    /** 防爆音：硬限幅器。 */
    fun setLimiter(
        enabled: Boolean,
        inputGainDb: Float,
        ceilingDb: Float,
        releaseMs: Float,
    ): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetLimiter(enabled, inputGainDb, ceilingDb, releaseMs)
        } catch (t: Throwable) {
            logger.log(Level.WARNING, "nativeSetLimiter failed", t)
            false
        }
    }

    // Native JNI Declarations（对齐 C/Rust 导出契约）
    private external fun nativeInit(): Boolean
    private external fun nativeShutdown(): Boolean
    private external fun nativePlay(path: String): Boolean
    private external fun nativePause(): Boolean
    private external fun nativeResume(): Boolean
    private external fun nativeStop(): Boolean
    private external fun nativeSeek(secs: Double): Boolean
    private external fun nativeSetVolume(vol: Float): Boolean
    private external fun nativeSetPreampGain(gainDb: Float): Boolean
    private external fun nativeSetEqualizer(enabled: Boolean, freqs: FloatArray, gains: FloatArray, qs: FloatArray): Boolean
    private external fun nativeSetEqualizerV3(
        enabled: Boolean,
        freqs: FloatArray,
        gains: FloatArray,
        qs: FloatArray,
        types: IntArray,
    ): Boolean
    private external fun nativeSetFx(
        enabled: Boolean, balance: Float, tempo: Float, damp: Float,
        filterHz: Float, delayMs: Float, size: Float, mix: Float,
        feedback: Float, width: Float,
    ): Boolean
    private external fun nativePollEvent(): String?
    private external fun nativeGetProgress(): String?
    private external fun nativeSetVipLicenseV2(token: String): Boolean
    private external fun nativeSetExclusiveMode(enabled: Boolean): Boolean
    fun setResamplerConfig(targetRateHz: Int, algorithm: Int): Boolean {
        if (!_isAvailable) return false
        return runCatching {
            nativeSetResamplerConfig(targetRateHz.coerceAtLeast(0), algorithm.coerceIn(0, 5))
        }.getOrDefault(false)
    }

    /**
     * 读取实时双采样点（真实源 / 重采样后）FFT 频谱 JSON 快照。
     * 老版本 DLL 缺少该符号时会安全捕获并返回 null。
     */
    fun getRealtimeSpectrumJson(
        logScale: Boolean = true,
        binCount: Int = 128,
        minHz: Float = 0f,
        maxHz: Float = 0f,
    ): String? {
        if (!_isAvailable) return null
        val clamped = binCount.coerceIn(32, 256)
        if (maxHz > minHz + 50f) {
            try {
                return nativeGetRealtimeSpectrumRange(logScale, clamped, minHz, maxHz)
            } catch (_: UnsatisfiedLinkError) {
                // Fall back to full-band call on older DLLs.
            } catch (_: Throwable) {
                return null
            }
        }
        return try {
            nativeGetRealtimeSpectrum(logScale, clamped)
        } catch (_: UnsatisfiedLinkError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private external fun nativeSetDsdOutputMode(mode: Int): Boolean
    private external fun nativeSetResamplerConfig(targetRateHz: Int, algorithm: Int): Boolean
    private external fun nativeGetRealtimeSpectrum(logScale: Boolean, binCount: Int): String?
    private external fun nativeGetRealtimeSpectrumRange(
        logScale: Boolean,
        binCount: Int,
        minHz: Float,
        maxHz: Float,
    ): String?
    private external fun nativeSetFfmpegConfig(mode: Int, customPath: String): Boolean
    private external fun nativeIsFfmpegAvailable(): Boolean

    // 扩展能力：这些符号在 2026-11-10 之前发布的 DLL 里**不存在**。
    // 上面的包装方法都带 try/catch，老 DLL 上会静默返回 false / 默认值，不会崩。
    private external fun nativeGetEngineApiLevel(): Int
    private external fun nativePlayUrl(url: String, headers: Array<String>): Boolean
    private external fun nativeQueueNext(path: String): Boolean
    private external fun nativeQueueNextUrl(url: String, headers: Array<String>): Boolean
    private external fun nativeSkipToNext(): Boolean
    private external fun nativeSetCrossfade(enabled: Boolean, durationSecs: Float): Boolean
    private external fun nativeIsCrossfadePipelineActive(): Boolean
    private external fun nativeSetCrossfadeCurve(curve: Int): Boolean
    private external fun nativeSetCrossfadeEnhancement(
        smartMode: Boolean,
        equalPowerBlend: Float,
        multibandAmount: Float,
        filterSweepAmount: Float,
        reverbTailAmount: Float,
        dynamicDuckingAmount: Float,
    ): Boolean
    private external fun nativeSetDynamicLoudness(enabled: Boolean, amount: Float, fadeAware: Boolean): Boolean
    private external fun nativeSetFadeGain(gain: Float): Boolean
    private external fun nativeSetPlaybackSpeed(speed: Float): Boolean
    private external fun nativeGetPlaybackSpeed(): Float
    private external fun nativeSetCompressor(
        enabled: Boolean,
        thresholdDb: Float,
        ratio: Float,
        attackMs: Float,
        releaseMs: Float,
        makeupGainDb: Float,
    ): Boolean
    private external fun nativeSetLimiter(
        enabled: Boolean,
        inputGainDb: Float,
        ceilingDb: Float,
        releaseMs: Float,
    ): Boolean
    private external fun nativeSetConvolver(
        enabled: Boolean,
        irPath: String,
        mix: Float,
        gainDb: Float,
        normalize: Boolean,
    ): Boolean
    private external fun nativeGetConvolverInfo(): String?
    private external fun nativeSetSpatial(
        surroundEnabled: Boolean,
        surroundIntensity: Float,
        surroundRotationSpeed: Float,
        panoramicEnabled: Boolean,
        panoramicIntensity: Float,
        panoramicAzimuth: Float,
        panoramicElevation: Float,
        crossfeedEnabled: Boolean,
        crossfeedLowCutHz: Float,
        crossfeedHighCutHz: Float,
        crossfeedAttenuationDb: Float,
    ): Boolean
    private external fun nativeSetUpmixer(
        enabled: Boolean,
        layout: Int,
        stretch: Float,
        quality: Int,
        mix: Float,
    ): Boolean
}

/**
 * 解析 `nativeGetProgress` 返回的 JSON
 * （`{"position_secs":…,"duration_secs":…,"buffer_level":…}`）。
 *
 * `"null"` / 空串 / 无 `position_secs` 键都返回 null —— 引擎当前没有活动音源。
 *
 * `duration_secs` 在 Rust 侧是 `Option<f64>`：时长未知时序列化为 `null`，
 * 这里解析成 0.0。调用方约定「> 0 才采纳」（见 `DesktopHiResPlatformPlayer.handleProgress`），
 * 0 不会覆盖已有时长。
 */
internal fun parseDesktopProgressJson(json: String): DesktopAudioEvent.Progress? {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "{}") return null
    if (!trimmed.contains("\"position_secs\"")) return null
    return DesktopAudioEvent.Progress(
        positionSecs = jsonNumber(trimmed, "position_secs") ?: 0.0,
        durationSecs = jsonNumber(trimmed, "duration_secs") ?: 0.0,
        bufferLevel = jsonNumber(trimmed, "buffer_level") ?: 0.0,
    )
}

/**
 * 零正则定位 `"key": <value>` 的值起始字符下标，找不到或紧跟非冒号则继续向后扫描。
 */
internal fun findJsonValueStart(json: String, key: String): Int {
    if (key.isEmpty()) return -1
    var searchFrom = 0
    val len = json.length
    val keyLen = key.length
    while (searchFrom < len) {
        val hit = json.indexOf(key, startIndex = searchFrom)
        if (hit < 0) return -1
        val closeQuote = hit + keyLen
        if (hit >= 1 && closeQuote < len && json[hit - 1] == '"' && json[closeQuote] == '"') {
            var bs = 0
            var p = hit - 2
            while (p >= 0 && json[p] == '\\') {
                bs++
                p--
            }
            if ((bs and 1) == 0) {
                var cursor = closeQuote + 1
                while (cursor < len && json[cursor].isJsonWs()) cursor++
                if (cursor < len && json[cursor] == ':') {
                    cursor++
                    while (cursor < len && json[cursor].isJsonWs()) cursor++
                    return if (cursor < len) cursor else -1
                }
            }
        }
        searchFrom = hit + 1
    }
    return -1
}

private fun Char.isJsonWs(): Boolean =
    this == ' ' || this == '\t' || this == '\n' || this == '\r'

/** 提取 `"key": <number>` 的数值；缺失 / `null` / 非数值都返回 null（零 Regex 分配）。 */
private fun jsonNumber(json: String, key: String): Double? {
    val start = findJsonValueStart(json, key)
    if (start < 0) return null
    val len = json.length
    var i = start
    if (i < len && json[i] == '-') i++
    val intStart = i
    while (i < len && json[i] in '0'..'9') i++
    val hasIntDigits = i > intStart
    var hasFracDigits = false
    if (i < len && json[i] == '.') {
        i++
        val fracStart = i
        while (i < len && json[i] in '0'..'9') i++
        hasFracDigits = i > fracStart
    }
    if (!hasIntDigits && !hasFracDigits) return null
    if (i < len && (json[i] == 'e' || json[i] == 'E')) {
        val expMark = i
        var j = i + 1
        if (j < len && (json[j] == '+' || json[j] == '-')) j++
        val expDigitsStart = j
        while (j < len && json[j] in '0'..'9') j++
        if (j > expDigitsStart) {
            i = j
        } else {
            i = expMark
        }
    }
    return json.substring(start, i).toDoubleOrNull()
}
