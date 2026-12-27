package cp.player.engine

import android.content.Context
import android.util.Log
import cp.player.core.monitor.AppLog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Rust 底层事件通知。
 */
sealed class AudioEvent {
    data class StateChanged(val state: String, val path: String? = null) : AudioEvent()
    data class Progress(
        val positionSecs: Double,
        val durationSecs: Double,
        val bufferLevel: Double,
    ) : AudioEvent()
    data class TrackEnded(val path: String) : AudioEvent()
    data class CrossfadeStarted(val fromPath: String, val toPath: String) : AudioEvent()
    data class Error(val message: String) : AudioEvent()
    data class NextTrackReady(val path: String) : AudioEvent()
    data class FormatChanged(
        val sampleRate: Int,
        val bitrate: Int,
        val bitDepth: Int = 0,
        val channels: Int = 0,
        val codecName: String = "",
    ) : AudioEvent()
}

/**
 * FlickPlayer 原生 Rust 引擎 JNI 桥接单例。
 *
 * 对应底层原生库 `rust_lib_flick_player`（Symphonia 解码 + Oboe / CPAL 低延迟输出 + DSD + PEQ）。
 * JNI 符号严格保持 `Java_cp_player_engine_RustEngine_*` 契约，与底层 .so / C 导出兼容。
 *
 * 在 native 库未打包（开发调试或普通包未带 so）时，[isAvailable] 为 false 并提供安全的无操作保护。
 */
object RustEngine {
    private const val TAG = "RustEngine"
    private const val LIB_NAME = "rust_lib_flick_player"

    /**
     * 进度轮询间隔（ms）。
     *
     * 引擎**不推送** Progress 事件（`AudioEvent::Progress` 在 Rust 侧从不被构造），
     * 进度只能由宿主按节拍拉取 [getProgress] —— 漏掉这层轮询的表现是
     * 「无总时长 + 进度条不动 + 拖动进度条无效」。与桌面
     * `DesktopHiResEngine.startProgressPolling` 同一机制、同一节拍。
     */
    private const val PROGRESS_POLL_INTERVAL_MS = 100L

    @Volatile
    private var _isAvailable = false
    val isAvailable: Boolean get() = _isAvailable

    @Volatile
    private var isInitialized = false

    private val sessionSeq = AtomicLong(0L)
    val currentSessionId: Long get() = sessionSeq.get()

    @Volatile
    private var usbHardwareOptionsListener: (() -> Unit)? = null

    internal fun setUsbHardwareOptionsChangedListener(listener: (() -> Unit)?) {
        usbHardwareOptionsListener = listener
    }

    /**
     * 异步预热 JNI 原生引擎。
     * 在 Application.onCreate 或 JVM 启动时尽早调用，提前在后台守护线程完成 dlopen 与 native context 注册，
     * 避免首次播放或初始化时产生主线程阻塞或音频毛刺。
     */
    fun preloadAsync(context: Context? = null) {
        Thread {
            runCatching {
                if (isAvailable && context != null && !isInitialized) {
                    initEngine(context)
                }
            }
        }.apply {
            isDaemon = true
            name = "RustEngine-Prewarm"
        }.start()
    }

    /**
     * 专用引擎线程调度器。
     * 所有 JNI 调用通过此调度器串行执行，避免主线程阻塞与死锁。
     */
    val engineDispatcher: CoroutineDispatcher =
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "RustEngine-JNI").apply { isDaemon = true }
        }.asCoroutineDispatcher()

    private val _engineState = MutableStateFlow("Idle")
    val engineState: StateFlow<String> = _engineState.asStateFlow()

    private val _engineProgress = MutableStateFlow(AudioEvent.Progress(0.0, 0.0, 0.0))
    val engineProgress: StateFlow<AudioEvent.Progress> = _engineProgress.asStateFlow()

    private val _audioEvents = MutableSharedFlow<AudioEvent>(extraBufferCapacity = 64)
    val audioEvents: SharedFlow<AudioEvent> = _audioEvents.asSharedFlow()

    private var pollJob: Job? = null
    private var progressJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        try {
            System.loadLibrary(LIB_NAME)
            _isAvailable = true
            Log.i(TAG, "Rust audio library '$LIB_NAME' loaded successfully.")
            AppLog.flick(AppLog.Level.INFO, TAG, "Native library '$LIB_NAME' loaded")
        } catch (e: UnsatisfiedLinkError) {
            _isAvailable = false
            Log.w(TAG, "Rust audio library '$LIB_NAME' not found in apk: ${e.message}. Fallback mode active.")
            AppLog.flick(AppLog.Level.WARN, TAG, "Native library '$LIB_NAME' not found; fallback active", throwable = e)
        } catch (e: Throwable) {
            _isAvailable = false
            Log.e(TAG, "Failed to load rust audio library: ${e.message}", e)
            AppLog.flick(AppLog.Level.ERROR, TAG, "Failed to load native library '$LIB_NAME'", throwable = e)
        }
        cp.player.core.playback.FlickEngineToggles.registerDsdApplier { mode ->
            scope.launch(engineDispatcher) { setDsdOutputMode(mode) }
        }
        cp.player.core.playback.FlickEngineToggles.registerFfmpegApplier { mode, path ->
            scope.launch(engineDispatcher) { setFfmpegConfig(mode, path) }
        }
        cp.player.core.playback.FlickEngineToggles.registerResamplerApplier { targetRate, algorithm ->
            scope.launch(engineDispatcher) { setResamplerConfig(targetRate, algorithm) }
        }
        cp.player.core.playback.FlickEngineToggles.registerUsbHardwareApplier { volumeMode, bitDepth, verifyClock, hwMute ->
            val listener = usbHardwareOptionsListener
            if (listener != null) {
                listener.invoke()
            } else {
                scope.launch(engineDispatcher) {
                    if (!isRustDirectUsbSessionActive()) return@launch
                    setDirectUsbHardwareMute(hwMute)
                    if (volumeMode == cp.player.core.playback.FlickEngineSettings.USB_VOLUME_MODE_FIXED_MAX) {
                        setDirectUsbHardwareVolume(1.0)
                    }
                    if (verifyClock) {
                        val verified = verifyDirectUsbHardwareVolume()
                        Log.i(TAG, "USB hardware verified=$verified (volumeMode=$volumeMode bitDepth=$bitDepth hwMute=$hwMute)")
                    }
                }
            }
        }
    }

    @Synchronized
    fun ensureInitialized(context: Context): Boolean = isInitialized || initEngine(context)

    @Synchronized
    fun initEngine(context: Context): Boolean {
        if (!_isAvailable) return false
        if (isInitialized) return true

        return try {
            val contextSuccess = nativeInitRustAndroidContext(context)
            Log.i(TAG, "nativeInitRustAndroidContext: $contextSuccess")
            val success = nativeInit()
            Log.i(TAG, "nativeInit: $success")
            if (success) {
                sessionSeq.incrementAndGet()
                isInitialized = true
                val dsdMode = cp.player.core.playback.FlickEngineToggles.dsdMode
                val ffmpegMode = cp.player.core.playback.FlickEngineToggles.effectiveFfmpegMode
                val ffmpegPath = cp.player.core.playback.FlickEngineToggles.ffmpegPath
                val targetRate = cp.player.core.playback.FlickEngineToggles.resamplerTargetRate
                val algo = cp.player.core.playback.FlickEngineToggles.resamplerAlgorithm
                runCatching { nativeSetDsdOutputMode(dsdMode) }
                runCatching { nativeSetFfmpegConfig(ffmpegMode, ffmpegPath) }
                runCatching { nativeSetResamplerConfig(targetRate, algo) }
                AppLog.flick(
                    AppLog.Level.INFO,
                    TAG,
                    "initEngine succeeded (session=${sessionSeq.get()}, apiLevel=$apiLevel)",
                    "contextOk=$contextSuccess, dsdMode=$dsdMode, ffmpegMode=$ffmpegMode, resamplerRate=$targetRate, resamplerAlgo=$algo",
                )
                startPolling()
                startProgressPolling()
            } else {
                AppLog.flick(
                    AppLog.Level.ERROR,
                    TAG,
                    "initEngine returned false",
                    "contextOk=$contextSuccess",
                )
            }
            success
        } catch (e: Throwable) {
            Log.e(TAG, "Error during initEngine", e)
            AppLog.flick(AppLog.Level.ERROR, TAG, "initEngine threw exception", throwable = e)
            false
        }
    }

    fun play(path: String): Boolean {
        if (!isInitialized) {
            AppLog.flick(AppLog.Level.WARN, TAG, "play skipped: engine not initialized")
            return false
        }
        return try {
            val ok = nativePlay(path)
            AppLog.flick(
                if (ok) AppLog.Level.INFO else AppLog.Level.WARN,
                TAG,
                "nativePlay($ok): ${AppLog.sanitizeSource(path)}",
            )
            ok
        } catch (e: Throwable) {
            Log.e(TAG, "nativePlay failed for $path", e)
            AppLog.flick(AppLog.Level.ERROR, TAG, "nativePlay failed: ${AppLog.sanitizeSource(path)}", throwable = e)
            false
        }
    }

    fun playUrl(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        if (!isInitialized) {
            AppLog.flick(AppLog.Level.WARN, TAG, "playUrl skipped: engine not initialized")
            return false
        }
        return try {
            val ok = nativePlayUrl(url, flattenHeaders(headers))
            AppLog.flick(
                if (ok) AppLog.Level.INFO else AppLog.Level.WARN,
                TAG,
                "nativePlayUrl($ok): ${AppLog.sanitizeSource(url)}",
                "headersCount=${headers.size}",
            )
            ok
        } catch (e: Throwable) {
            Log.e(TAG, "nativePlayUrl failed", e)
            AppLog.flick(AppLog.Level.ERROR, TAG, "nativePlayUrl failed: ${AppLog.sanitizeSource(url)}", throwable = e)
            false
        }
    }

    fun queueNext(path: String): Boolean {
        if (!isInitialized) return false
        return try { nativeQueueNext(path) } catch (e: Throwable) {
            Log.e(TAG, "nativeQueueNext failed", e)
            false
        }
    }

    fun queueNextUrl(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        if (!isInitialized) return false
        return try { nativeQueueNextUrl(url, flattenHeaders(headers)) } catch (e: Throwable) {
            Log.e(TAG, "nativeQueueNextUrl failed", e)
            false
        }
    }

    fun setPlaybackSpeed(speed: Float): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetPlaybackSpeed(speed.coerceIn(0.25f, 4.0f))
        } catch (e: Throwable) {
            false
        }
    }

    fun getPlaybackSpeed(): Float {
        if (!isInitialized) return 1f
        return try {
            nativeGetPlaybackSpeed().takeIf { it.isFinite() && it > 0f } ?: 1f
        } catch (e: Throwable) {
            1f
        }
    }

    fun setCrossfade(enabled: Boolean, durationSecs: Float): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetCrossfade(enabled, durationSecs.coerceAtLeast(0f))
        } catch (e: Throwable) {
            false
        }
    }

    fun isCrossfadePipelineActive(): Boolean {
        if (!isInitialized) return true
        return try {
            nativeIsCrossfadePipelineActive()
        } catch (_: Throwable) {
            true
        }
    }

    fun pause(): Boolean {
        if (!isInitialized) return false
        return try {
            nativePause()
        } catch (e: Throwable) {
            Log.e(TAG, "nativePause failed", e)
            false
        }
    }

    fun resume(): Boolean {
        if (!isInitialized) return false
        return try {
            nativeResume()
        } catch (e: Throwable) {
            Log.e(TAG, "nativeResume failed", e)
            false
        }
    }

    fun stop(): Boolean {
        if (!isInitialized) return false
        return try {
            nativeStop()
        } catch (e: Throwable) {
            Log.e(TAG, "nativeStop failed", e)
            false
        }
    }

    fun seek(positionSecs: Double): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSeek(positionSecs)
        } catch (e: Throwable) {
            Log.e(TAG, "nativeSeek failed", e)
            false
        }
    }

    fun setVolume(volume: Float): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetVolume(volume.coerceIn(0f, 1f))
        } catch (e: Throwable) {
            Log.e(TAG, "nativeSetVolume failed", e)
            false
        }
    }

    fun setEqualizer(enabled: Boolean, freqs: FloatArray, gains: FloatArray, qs: FloatArray): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetEqualizer(enabled, freqs, gains, qs)
        } catch (e: Throwable) {
            Log.e(TAG, "nativeSetEqualizer failed", e)
            false
        }
    }

    /** V3 下发：带滤波器类型码，老 `.so` 缺符号时安全返回 false。 */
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
            Log.w(TAG, "nativeSetEqualizerV3 failed, fallback to V1", e)
            setEqualizer(enabled, freqs, gains, qs)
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
            Log.e(TAG, "nativeSetFx failed", e)
            false
        }
    }

    @Volatile
    private var cachedApiLevel: Int = 0

    val apiLevel: Int
        get() {
            // nativeGetEngineApiLevel 只返回编译期常量，不依赖 nativeInit；
            // 只要 .so 已加载就能查询，避免设置页在引擎初始化前读到假能力位 1。
            if (!_isAvailable) return 1
            val cached = cachedApiLevel
            if (cached > 0) return cached
            val queried = try {
                nativeGetEngineApiLevel().coerceAtLeast(1)
            } catch (_: Throwable) {
                1
            }
            cachedApiLevel = queried
            return queried
        }

    val supportsFilterTypes: Boolean get() = apiLevel >= 3

    val supportsSpatialAndConvolver: Boolean get() = apiLevel >= 5

    val supportsUpmixer: Boolean get() = apiLevel >= 6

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
            Log.w(TAG, "nativeSetConvolver failed", e)
            false
        }
    }

    fun getConvolverInfo(): String? {
        if (!isInitialized) return null
        return try {
            nativeGetConvolverInfo()
        } catch (_: Throwable) {
            null
        }
    }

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
            Log.w(TAG, "nativeSetSpatial failed", e)
            false
        }
    }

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
            Log.w(TAG, "nativeSetUpmixer failed", e)
            false
        }
    }

    fun getState(): String {
        if (!isInitialized) return "Uninitialized"
        return try {
            nativeGetState()
        } catch (e: Throwable) {
            "Error"
        }
    }

    fun getProgress(): AudioEvent.Progress? {
        if (!isInitialized) return null
        return try {
            val jsonStr = nativeGetProgress() ?: return null
            if (jsonStr.isEmpty() || jsonStr == "null" || jsonStr == "{}") return null
            val json = JSONObject(jsonStr)
            AudioEvent.Progress(
                positionSecs = json.optDouble("position_secs", 0.0),
                durationSecs = json.optDouble("duration_secs", 0.0),
                bufferLevel = json.optDouble("buffer_level", 0.0),
            )
        } catch (e: Throwable) {
            null
        }
    }

    @Synchronized
    fun stopEngine() {
        shutdownEngine()
    }

    /**
     * 彻底关闭底层 Rust 引擎（调用 `nativeShutdown` 释放 Oboe / AAudio 流与 USB 独占句柄）。
     * 下次播放通过 [ensureInitialized] 自动重新初始化。
     */
    @Synchronized
    fun shutdownEngine() {
        val nextSession = sessionSeq.incrementAndGet()
        pollJob?.cancel()
        pollJob = null
        progressJob?.cancel()
        progressJob = null
        val wasInit = isInitialized
        isInitialized = false
        cachedApiLevel = 0
        if (wasInit) {
            runCatching { nativeStop() }.onFailure {
                Log.w(TAG, "nativeStop error on shutdownEngine", it)
                AppLog.flick(AppLog.Level.WARN, TAG, "nativeStop error on shutdownEngine", throwable = it)
            }
        }
        if (isAvailable) {
            runCatching { nativeShutdown() }.onFailure {
                Log.w(TAG, "nativeShutdown error", it)
                AppLog.flick(AppLog.Level.WARN, TAG, "nativeShutdown error", throwable = it)
            }
        }
        AppLog.flick(AppLog.Level.INFO, TAG, "shutdownEngine completed (wasInit=$wasInit, nextSession=$nextSession)")
        _engineState.value = "Idle"
    }

    // ═══════════════════════════════════════════════
    // DSD (Direct Stream Digital) / DAP Bit-Perfect 支持
    // ═══════════════════════════════════════════════

    /**
     * DSD 输出模式: 0=PCM 软解, 1=DoP (DSD over PCM), 2=Native DSD 直通, 3=Auto
     */
    fun setDsdOutputMode(mode: Int): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetDsdOutputMode(mode)
        } catch (e: Throwable) {
            false
        }
    }

    /** 设置 DAP (数字音频播放器专用) Bit-Perfect 位完美模式 */
    fun setDapBitPerfectEnabled(enabled: Boolean): Boolean {
        if (!isInitialized) return false
        return try {
            nativeSetDapBitPerfectEnabled(enabled)
        } catch (e: Throwable) {
            false
        }
    }

    @get:Synchronized
    val isEngineInitialized: Boolean
        get() = isInitialized

    // ═══════════════════════════════════════════════
    // USB Audio Class 2.0 (UAC2) 直通输出支持
    // ═══════════════════════════════════════════════

    /** 开启/关闭 Rust Direct USB 输出开关（新 .so 使用；旧 .so 不含此符号时安全忽略）。 */
    fun setDirectUsbEnabled(enabled: Boolean): Boolean {
        if (!isAvailable) return false
        val ok = runCatching { nativeSetDirectUsbEnabled(enabled) }
            .onFailure { AppLog.usb(AppLog.Level.WARN, TAG, "nativeSetDirectUsbEnabled($enabled) failed", throwable = it) }
            .getOrDefault(false)
        AppLog.usb(AppLog.Level.DEBUG, TAG, "setDirectUsbEnabled($enabled) -> $ok")
        return ok
    }

    /** 控制底层是否在停播时保留 idle interface lock；释放 USB 时务必传 false。 */
    fun setDirectUsbLockEnabled(enabled: Boolean): Boolean {
        if (!isAvailable) return false
        val ok = runCatching { nativeSetRustDirectUsbLockEnabled(enabled) }
            .onFailure { AppLog.usb(AppLog.Level.WARN, TAG, "nativeSetRustDirectUsbLockEnabled($enabled) failed", throwable = it) }
            .getOrDefault(false)
        AppLog.usb(AppLog.Level.DEBUG, TAG, "setDirectUsbLockEnabled($enabled) -> $ok")
        return ok
    }

    /** 预配置 UAC2 USB 独占协商格式，避免未下发格式时直接跳过 USB 输出。 */
    fun setDirectUsbPlaybackFormat(
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
        isDop: Boolean = false,
        isNativeDsd: Boolean = false,
    ): Boolean {
        if (!isAvailable) return false
        val ok = runCatching {
            nativeSetRustDirectUsbPlaybackFormat(sampleRate, bitDepth, channels, isDop, isNativeDsd)
        }.onFailure {
            AppLog.usb(AppLog.Level.WARN, TAG, "setDirectUsbPlaybackFormat failed", throwable = it)
        }.getOrDefault(false)
        AppLog.usb(
            if (ok) AppLog.Level.INFO else AppLog.Level.WARN,
            TAG,
            "setDirectUsbPlaybackFormat -> $ok (rate=${sampleRate}Hz, bits=$bitDepth, ch=$channels, dop=$isDop, nativeDsd=$isNativeDsd)",
        )
        return ok
    }

    fun registerDirectUsbDevice(
        fd: Int,
        vendorId: Int,
        productId: Int,
        productName: String?,
        manufacturer: String?,
        serial: String?,
        deviceName: String?,
    ): Boolean {
        if (!isAvailable) return false
        return try {
            val ok = nativeRegisterRustDirectUsbDevice(fd, vendorId, productId, productName, manufacturer, serial, deviceName)
            AppLog.usb(
                if (ok) AppLog.Level.INFO else AppLog.Level.WARN,
                TAG,
                "registerDirectUsbDevice -> $ok (fd=$fd, vid:pid=${vendorId.toString(16)}:${productId.toString(16)}, name=${productName ?: "unknown"})",
                "manufacturer=${manufacturer.orEmpty()}, deviceName=${deviceName.orEmpty()}, hasSerial=${!serial.isNullOrBlank()}",
            )
            ok
        } catch (e: Throwable) {
            AppLog.usb(AppLog.Level.ERROR, TAG, "registerDirectUsbDevice threw exception", throwable = e)
            false
        }
    }

    fun clearDirectUsbPlayback(): Boolean {
        if (!isAvailable) return false
        return try {
            val ok = nativeClearRustDirectUsbPlayback()
            AppLog.usb(AppLog.Level.DEBUG, TAG, "clearDirectUsbPlayback -> $ok")
            ok
        } catch (e: Throwable) {
            AppLog.usb(AppLog.Level.WARN, TAG, "clearDirectUsbPlayback failed", throwable = e)
            false
        }
    }

    fun waitDirectUsbSessionStopped(timeoutMs: Int): Boolean {
        if (!isAvailable) return true
        return try {
            val ok = nativeWaitRustDirectUsbSessionStopped(timeoutMs)
            AppLog.usb(
                if (ok) AppLog.Level.INFO else AppLog.Level.WARN,
                TAG,
                "waitDirectUsbSessionStopped(timeout=${timeoutMs}ms) -> $ok",
            )
            ok
        } catch (e: Throwable) {
            AppLog.usb(AppLog.Level.ERROR, TAG, "waitDirectUsbSessionStopped failed", throwable = e)
            false
        }
    }

    fun isRustDirectUsbSessionActive(): Boolean {
        if (!isAvailable) return false
        return try {
            nativeIsRustDirectUsbSessionActive()
        } catch (e: Throwable) {
            false
        }
    }

    /** 下发重采样目标采样率（Hz，0 = 跟随音源）与算法编码。老 `.so` 缺符号时安全返回 false。 */
    fun setResamplerConfig(targetRateHz: Int, algorithm: Int): Boolean {
        if (!isAvailable) return false
        return runCatching {
            nativeSetResamplerConfig(targetRateHz.coerceAtLeast(0), algorithm.coerceIn(0, 5))
        }.getOrDefault(false)
    }

    /** 设置 USB DAC 硬件音量（0.0..1.0，走 UAC2 Feature Unit）。 */
    fun setDirectUsbHardwareVolume(volume: Double): Boolean {
        if (!isAvailable) return false
        val clamped = volume.coerceIn(0.0, 1.0)
        val ok = runCatching { nativeSetDirectUsbHardwareVolume(clamped) }.getOrDefault(false)
        AppLog.usb(AppLog.Level.DEBUG, TAG, "setDirectUsbHardwareVolume($clamped) -> $ok")
        return ok
    }

    /** 设置 USB DAC 硬件静音（走 UAC2 Feature Unit Mute Selector）。 */
    fun setDirectUsbHardwareMute(muted: Boolean): Boolean {
        if (!isAvailable) return false
        val ok = runCatching { nativeSetDirectUsbHardwareMute(muted) }.getOrDefault(false)
        AppLog.usb(AppLog.Level.DEBUG, TAG, "setDirectUsbHardwareMute($muted) -> $ok")
        return ok
    }

    /** 校验 USB DAC 当前硬件音量与上次下发值是否一致。 */
    fun verifyDirectUsbHardwareVolume(): Boolean {
        if (!isAvailable) return false
        val ok = runCatching { nativeVerifyDirectUsbHardwareVolume() }.getOrDefault(false)
        AppLog.usb(if (ok) AppLog.Level.INFO else AppLog.Level.WARN, TAG, "verifyDirectUsbHardwareVolume -> $ok")
        return ok
    }

    /** 读取 USB 独占硬件控制状态 JSON（session_active / hardware_volume_supported / volume / mute）。 */
    fun getDirectUsbHardwareStatusJson(): String? {
        if (!isAvailable) return null
        return runCatching { nativeGetDirectUsbHardwareStatusJson() }.getOrNull()
    }

    /** 读取并解析当前 USB DAC 硬件状态快照。 */
    fun getDirectUsbHardwareStatus(): cp.player.core.playback.UsbHardwareStatus? {
        val raw = getDirectUsbHardwareStatusJson()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        return runCatching {
            val json = JSONObject(raw)
            cp.player.core.playback.UsbHardwareStatus(
                sessionActive = json.optBoolean("session_active", false),
                hardwareVolumeSupported = json.optBoolean("hardware_volume_supported", false),
                volume = json.optDouble("volume", 1.0).coerceIn(0.0, 1.0),
                muted = json.optBoolean("mute", false),
                clockVerified = if (json.has("clock_verified")) json.optBoolean("clock_verified") else null,
            )
        }.getOrNull()
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        val expectedSession = sessionSeq.get()
        pollJob = scope.launch {
            while (isActive && isInitialized && sessionSeq.get() == expectedSession) {
                try {
                    val eventStr = nativePollEvent()
                    if (!isInitialized || sessionSeq.get() != expectedSession) break
                    if (!eventStr.isNullOrEmpty() && eventStr != "null") {
                        handleEventJson(eventStr)
                    } else {
                        delay(40)
                    }
                } catch (e: Throwable) {
                    delay(500)
                }
            }
        }
    }

    /**
     * 进度轮询：把 [getProgress] 的结果按节拍转成 [AudioEvent.Progress] 事件。
     *
     * 引擎的事件流里**永远没有** Progress（Rust 侧从不构造），`FlickPlatformPlayer`
     * 的时长/位置/seek 对账又全挂在 `audioEvents` 上 —— 必须在这里合成事件，
     * 与桌面 `DesktopHiResEngine.startProgressPolling` 同一机制。
     */
    private fun startProgressPolling() {
        if (progressJob?.isActive == true) return
        val expectedSession = sessionSeq.get()
        progressJob = scope.launch {
            while (isActive && isInitialized && sessionSeq.get() == expectedSession) {
                try {
                    val progress = getProgress()
                    if (!isInitialized || sessionSeq.get() != expectedSession) break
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

    private fun handleEventJson(jsonStr: String) {
        try {
            val json = JSONObject(jsonStr)
            when (json.optString("type")) {
                "StateChanged" -> {
                    val state = json.optString("state", "Idle")
                    val path = json.optString("path", "").ifEmpty { null }
                    AppLog.flick(
                        AppLog.Level.INFO,
                        TAG,
                        "Event StateChanged: $state",
                        path?.let { "path=${AppLog.sanitizeSource(it)}" },
                    )
                    _engineState.value = state
                    _audioEvents.tryEmit(AudioEvent.StateChanged(state, path))
                }
                "Progress" -> {
                    val progress = AudioEvent.Progress(
                        positionSecs = json.optDouble("position_secs", 0.0),
                        durationSecs = json.optDouble("duration_secs", 0.0),
                        bufferLevel = json.optDouble("buffer_level", 0.0),
                    )
                    _engineProgress.value = progress
                    _audioEvents.tryEmit(progress)
                }
                "TrackEnded" -> {
                    val path = json.optString("path")
                    AppLog.flick(AppLog.Level.INFO, TAG, "Event TrackEnded: ${AppLog.sanitizeSource(path)}")
                    _audioEvents.tryEmit(AudioEvent.TrackEnded(path))
                }
                "CrossfadeStarted" -> {
                    val fromPath = json.optString("from_path")
                    val toPath = json.optString("to_path")
                    AppLog.flick(
                        AppLog.Level.INFO,
                        TAG,
                        "Event CrossfadeStarted",
                        "from=${AppLog.sanitizeSource(fromPath)} -> to=${AppLog.sanitizeSource(toPath)}",
                    )
                    _audioEvents.tryEmit(AudioEvent.CrossfadeStarted(fromPath = fromPath, toPath = toPath))
                }
                "Error" -> {
                    val message = json.optString("message")
                    AppLog.flick(AppLog.Level.ERROR, TAG, "Event Error: $message")
                    _audioEvents.tryEmit(AudioEvent.Error(message))
                }
                "NextTrackReady" -> {
                    val path = json.optString("path")
                    AppLog.flick(AppLog.Level.DEBUG, TAG, "Event NextTrackReady: ${AppLog.sanitizeSource(path)}")
                    _audioEvents.tryEmit(AudioEvent.NextTrackReady(path))
                }
                "FormatChanged" -> {
                    val sampleRate = json.optInt("sample_rate", 0)
                    val bitrate = json.optInt("bitrate", 0)
                    val bitDepth = json.optInt("bit_depth", 0)
                    val channels = json.optInt("channels", 0)
                    val codecName = json.optString("codec_name", "")
                    AppLog.flick(
                        AppLog.Level.INFO,
                        TAG,
                        "Event FormatChanged: ${codecName.ifEmpty { "PCM" }} ${sampleRate}Hz/${bitDepth}bit/${channels}ch",
                        "bitrate=$bitrate",
                    )
                    _audioEvents.tryEmit(
                        AudioEvent.FormatChanged(sampleRate, bitrate, bitDepth, channels, codecName)
                    )
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to parse Rust event: $jsonStr", e)
        }
    }

    // Native JNI Declarations
    internal fun setVipLicense(token: String): Boolean =
        isAvailable && runCatching { nativeSetVipLicenseV2(token) }.getOrDefault(false)

    private external fun nativeSetVipLicenseV2(token: String): Boolean
    private external fun nativeInit(): Boolean
    private external fun nativeShutdown(): Boolean
    private external fun nativeInitRustAndroidContext(context: Context): Boolean
    private external fun nativePlay(path: String): Boolean
    private external fun nativePlayUrl(url: String, headers: Array<String>): Boolean
    private external fun nativeQueueNext(path: String): Boolean
    private external fun nativeQueueNextUrl(url: String, headers: Array<String>): Boolean
    private external fun nativePause(): Boolean
    private external fun nativeResume(): Boolean
    private external fun nativeStop(): Boolean
    private external fun nativeSeek(secs: Double): Boolean
    private external fun nativeSetVolume(vol: Float): Boolean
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
    private external fun nativeGetState(): String
    private external fun nativeGetProgress(): String?
    private external fun nativePollEvent(): String?
    private external fun nativeSetPlaybackSpeed(speed: Float): Boolean
    private external fun nativeGetPlaybackSpeed(): Float
    private external fun nativeSetCrossfade(enabled: Boolean, durationSecs: Float): Boolean
    private external fun nativeIsCrossfadePipelineActive(): Boolean

    fun setFfmpegConfig(mode: Int, customPath: String): Boolean {
        if (!_isAvailable) return false
        return runCatching { nativeSetFfmpegConfig(mode, customPath) }.getOrDefault(false)
    }

    /**
     * 读取实时双采样点（真实源 / 重采样后）FFT 频谱 JSON 快照。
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
                // Fall back to full-band call on older native libs.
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
    private external fun nativeSetDapBitPerfectEnabled(enabled: Boolean): Boolean

    private external fun nativeSetDirectUsbEnabled(enabled: Boolean): Boolean
    private external fun nativeSetDirectUsbHardwareVolume(volume: Double): Boolean
    private external fun nativeSetDirectUsbHardwareMute(muted: Boolean): Boolean
    private external fun nativeVerifyDirectUsbHardwareVolume(): Boolean
    private external fun nativeGetDirectUsbHardwareStatusJson(): String?
    private external fun nativeSetRustDirectUsbLockEnabled(enabled: Boolean): Boolean
    private external fun nativeSetRustDirectUsbPlaybackFormat(
        sampleRate: Int, bitDepth: Int, channels: Int, isDop: Boolean, isNativeDsd: Boolean,
    ): Boolean
    private external fun nativeRegisterRustDirectUsbDevice(
        fd: Int, vendorId: Int, productId: Int, productName: String?,
        manufacturer: String?, serial: String?, deviceName: String?,
    ): Boolean
    private external fun nativeClearRustDirectUsbPlayback(): Boolean
    private external fun nativeWaitRustDirectUsbSessionStopped(timeoutMs: Int): Boolean
    private external fun nativeIsRustDirectUsbSessionActive(): Boolean
    private external fun nativeGetEngineApiLevel(): Int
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

    private fun flattenHeaders(headers: Map<String, String>): Array<String> =
        headers.flatMap { (key, value) -> listOf(key, value) }.toTypedArray()
}
