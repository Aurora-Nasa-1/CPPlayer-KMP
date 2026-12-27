package cp.player.core.playback

import cp.player.core.monitor.AppLog
import cp.player.core.util.SettingsStorage
import kotlin.concurrent.Volatile

/**
 * Flick 引擎硬件输出选项的持久化契约与运行时快照。
 *
 * 精简说明：
 * 此前这里的「直连流 / 无缝队列 / 原生交叉淡化 / 动态响度」开关与播放设置、
 * 音效设置（交叉淡化、预加载、响度均衡）重叠或仅用于内部排障，已移除冗余开关，
 * 仅保留真正属于引擎硬件层的 **DSD 输出模式**。
 */
object FlickEngineSettings {

    /** DSD 输出模式。取值见 [DSD_MODE_PCM] … [DSD_MODE_AUTO]。 */
    const val KEY_DSD_MODE = "flick_engine_dsd_mode"

    /** PCM 抽取（软解到 PCM，兼容一切设备）。 */
    const val DSD_MODE_PCM = 0

    /** DoP（DSD over PCM，需要 DAC 支持）。 */
    const val DSD_MODE_DOP = 1

    /** Native DSD（需要驱动/固件直通）。 */
    const val DSD_MODE_NATIVE = 2

    /** 自动（引擎按设备能力挑，**默认**）。 */
    const val DSD_MODE_AUTO = 3

    const val DEFAULT_DSD_MODE = DSD_MODE_AUTO

    /** 读取 DSD 输出模式；越界值夹到合法区间，非法值回落 [DEFAULT_DSD_MODE]。 */
    fun dsdMode(storage: SettingsStorage): Int =
        storage.getString(KEY_DSD_MODE)?.toIntOrNull()?.coerceIn(DSD_MODE_PCM, DSD_MODE_AUTO)
            ?: DEFAULT_DSD_MODE

    // ============ FFmpeg 扩展解码（Flick & Media3 共用） ============

    /** 是否启用 FFmpeg 扩展音频解码。值语义：`"true"` / `"false"`。 */
    const val KEY_FFMPEG_ENABLED = "audio_ffmpeg_enabled"

    /** FFmpeg 解码开关默认值：**开**（默认回退模式，不影响原生支持格式）。 */
    const val DEFAULT_FFMPEG_ENABLED = true

    /**
     * FFmpeg 解码优先级模式。
     *
     * 取值见 [FFMPEG_MODE_FALLBACK] / [FFMPEG_MODE_PREFER]。
     * 当 [KEY_FFMPEG_ENABLED] 为 false 时，运行时有效模式恒为 [FFMPEG_RUNTIME_OFF]。
     */
    const val KEY_FFMPEG_MODE = "audio_ffmpeg_mode"

    /** 回退模式：优先使用引擎原生解码器，不支持的格式自动回退 FFmpeg。 */
    const val FFMPEG_MODE_FALLBACK = 0

    /** 优先模式：优先使用 FFmpeg 解码，失败或不可用时回退原生解码器。 */
    const val FFMPEG_MODE_PREFER = 1

    const val DEFAULT_FFMPEG_MODE = FFMPEG_MODE_FALLBACK

    /** 下发给底层引擎（Rust / Media3）的有效模式编码：0 = 关闭。 */
    const val FFMPEG_RUNTIME_OFF = 0

    /** 下发给底层引擎的有效模式编码：1 = 原生优先，FFmpeg 回退。 */
    const val FFMPEG_RUNTIME_FALLBACK = 1

    /** 下发给底层引擎的有效模式编码：2 = 优先 FFmpeg。 */
    const val FFMPEG_RUNTIME_PREFER = 2

    /** 桌面端自定义 FFmpeg 可执行文件路径（留空表示自动从 PATH / 常见目录查找）。 */
    const val KEY_FFMPEG_PATH = "audio_ffmpeg_path"

    fun ffmpegEnabled(storage: SettingsStorage): Boolean =
        storage.getString(KEY_FFMPEG_ENABLED)?.toBooleanStrictOrNull()
            ?: DEFAULT_FFMPEG_ENABLED

    fun ffmpegMode(storage: SettingsStorage): Int =
        storage.getString(KEY_FFMPEG_MODE)?.toIntOrNull()?.coerceIn(FFMPEG_MODE_FALLBACK, FFMPEG_MODE_PREFER)
            ?: DEFAULT_FFMPEG_MODE

    fun ffmpegPath(storage: SettingsStorage): String =
        storage.getString(KEY_FFMPEG_PATH).orEmpty().trim()

    fun effectiveFfmpegMode(enabled: Boolean, mode: Int): Int {
        if (!enabled) return FFMPEG_RUNTIME_OFF
        return when (mode) {
            FFMPEG_MODE_PREFER -> FFMPEG_RUNTIME_PREFER
            else -> FFMPEG_RUNTIME_FALLBACK
        }
    }

    // ============ 重采样（FlickEngine & Media3 共用） ============

    /**
     * 目标采样率（Hz）。`0` 表示跟随音源（不强制重采样，尽量保持位完美直通）。
     * 常见可选值：[SUPPORTED_RESAMPLER_RATES]。
     */
    const val KEY_RESAMPLER_TARGET_RATE = "audio_resampler_target_rate"
    const val DEFAULT_RESAMPLER_TARGET_RATE = 0

    val SUPPORTED_RESAMPLER_RATES: List<Int> = listOf(
        0, 44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000,
    )

    /**
     * 重采样算法编码。
     * - [RESAMPLER_ALGO_AUTO]：自动（FlickEngine 使用 r8brain-free-src，Media3 使用 Sinc HQ）
     * - [RESAMPLER_ALGO_R8BRAIN]：r8brain-free-src（FlickEngine）/ Blackman-Harris Sinc 64-tap（Media3）
     * - [RESAMPLER_ALGO_RUBATO_SEPTIC]：Rubato Septic 7 次多项式（FlickEngine）/ Lanczos-3（Media3）
     * - [RESAMPLER_ALGO_SINC_HQ]：Windowed Sinc 高精度（64-tap Blackman-Harris，双引擎通用）
     * - [RESAMPLER_ALGO_CUBIC]：Cubic Hermite / Catmull-Rom（低开销高质量）
     * - [RESAMPLER_ALGO_LINEAR]：线性插值（超低延迟、最低 CPU 占用）
     */
    const val KEY_RESAMPLER_ALGORITHM = "audio_resampler_algorithm"

    const val RESAMPLER_ALGO_AUTO = 0
    const val RESAMPLER_ALGO_R8BRAIN = 1
    const val RESAMPLER_ALGO_RUBATO_SEPTIC = 2
    const val RESAMPLER_ALGO_SINC_HQ = 3
    const val RESAMPLER_ALGO_CUBIC = 4
    const val RESAMPLER_ALGO_LINEAR = 5

    const val DEFAULT_RESAMPLER_ALGORITHM = RESAMPLER_ALGO_AUTO

    fun resamplerTargetRate(storage: SettingsStorage): Int {
        val raw = storage.getString(KEY_RESAMPLER_TARGET_RATE)?.toIntOrNull()
            ?: return DEFAULT_RESAMPLER_TARGET_RATE
        return if (raw in SUPPORTED_RESAMPLER_RATES) raw else DEFAULT_RESAMPLER_TARGET_RATE
    }

    fun resamplerAlgorithm(storage: SettingsStorage): Int =
        storage.getString(KEY_RESAMPLER_ALGORITHM)?.toIntOrNull()
            ?.coerceIn(RESAMPLER_ALGO_AUTO, RESAMPLER_ALGO_LINEAR)
            ?: DEFAULT_RESAMPLER_ALGORITHM

    // ============ Android USB 独占硬件控制 ============

    /**
     * USB 独占音量控制模式：
     * - [USB_VOLUME_MODE_AUTO_HARDWARE]：自动（优先 DAC 硬件 UAC2 Feature Unit 音量，不支持则回退软件）
     * - [USB_VOLUME_MODE_SOFTWARE]：强制软件音量调节
     * - [USB_VOLUME_MODE_FIXED_MAX]：固定 100% 输出（位完美直通，绕过数字音量缩放）
     */
    const val KEY_USB_VOLUME_MODE = "usb_exclusive_volume_mode"
    const val USB_VOLUME_MODE_AUTO_HARDWARE = 0
    const val USB_VOLUME_MODE_SOFTWARE = 1
    const val USB_VOLUME_MODE_FIXED_MAX = 2
    const val DEFAULT_USB_VOLUME_MODE = USB_VOLUME_MODE_AUTO_HARDWARE

    /**
     * USB 独占输出位深偏好（bit）。`0` = 自动跟随音源，可选 `16` / `24` / `32`。
     */
    const val KEY_USB_BIT_DEPTH = "usb_exclusive_bit_depth"
    const val DEFAULT_USB_BIT_DEPTH = 0
    val SUPPORTED_USB_BIT_DEPTHS: List<Int> = listOf(0, 16, 24, 32)

    /** USB 独占时是否强制校验 DAC 采样率时钟回读（防止某些 DAC 虚报或静默重采样）。 */
    const val KEY_USB_VERIFY_CLOCK = "usb_exclusive_verify_clock"
    const val DEFAULT_USB_VERIFY_CLOCK = true

    /** USB 独占时是否优先使用硬件静音控制（UAC2 Mute Selector）。 */
    const val KEY_USB_HARDWARE_MUTE = "usb_exclusive_hardware_mute"
    const val DEFAULT_USB_HARDWARE_MUTE = false

    fun usbVolumeMode(storage: SettingsStorage): Int =
        storage.getString(KEY_USB_VOLUME_MODE)?.toIntOrNull()
            ?.coerceIn(USB_VOLUME_MODE_AUTO_HARDWARE, USB_VOLUME_MODE_FIXED_MAX)
            ?: DEFAULT_USB_VOLUME_MODE

    fun usbBitDepth(storage: SettingsStorage): Int {
        val raw = storage.getString(KEY_USB_BIT_DEPTH)?.toIntOrNull()
            ?: return DEFAULT_USB_BIT_DEPTH
        return if (raw in SUPPORTED_USB_BIT_DEPTHS) raw else DEFAULT_USB_BIT_DEPTH
    }

    fun usbVerifyClock(storage: SettingsStorage): Boolean =
        storage.getString(KEY_USB_VERIFY_CLOCK)?.toBooleanStrictOrNull()
            ?: DEFAULT_USB_VERIFY_CLOCK

    fun usbHardwareMute(storage: SettingsStorage): Boolean =
        storage.getString(KEY_USB_HARDWARE_MUTE)?.toBooleanStrictOrNull()
            ?: DEFAULT_USB_HARDWARE_MUTE
}

/**
 * Flick / Media3 引擎硬件与解码配置的**运行时快照**。
 */
object FlickEngineToggles {

    @Volatile
    var dsdMode: Int = FlickEngineSettings.DEFAULT_DSD_MODE
        private set

    @Volatile
    var ffmpegEnabled: Boolean = FlickEngineSettings.DEFAULT_FFMPEG_ENABLED
        private set

    @Volatile
    var ffmpegMode: Int = FlickEngineSettings.DEFAULT_FFMPEG_MODE
        private set

    @Volatile
    var ffmpegPath: String = ""
        private set

    @Volatile
    var resamplerTargetRate: Int = FlickEngineSettings.DEFAULT_RESAMPLER_TARGET_RATE
        private set

    @Volatile
    var resamplerAlgorithm: Int = FlickEngineSettings.DEFAULT_RESAMPLER_ALGORITHM
        private set

    @Volatile
    var usbVolumeMode: Int = FlickEngineSettings.DEFAULT_USB_VOLUME_MODE
        private set

    @Volatile
    var usbBitDepth: Int = FlickEngineSettings.DEFAULT_USB_BIT_DEPTH
        private set

    @Volatile
    var usbVerifyClock: Boolean = FlickEngineSettings.DEFAULT_USB_VERIFY_CLOCK
        private set

    @Volatile
    var usbHardwareMute: Boolean = FlickEngineSettings.DEFAULT_USB_HARDWARE_MUTE
        private set

    /** 当前生效的 FFmpeg 运行时模式（0=关 / 1=回退 / 2=优先）。 */
    val effectiveFfmpegMode: Int
        get() = FlickEngineSettings.effectiveFfmpegMode(ffmpegEnabled, ffmpegMode)

    /**
     * DSD 模式的**下发器**，由各平台引擎在类初始化时注册。
     */
    @Volatile
    private var dsdApplier: ((Int) -> Unit)? = null

    /**
     * FFmpeg 配置的**下发器**列表，由各平台引擎（桌面 Flick / Android RustEngine / Media3）注册。
     * 参数为 `(effectiveMode, customExecutablePath)`。
     * 支持多个引擎同时订阅（例如 Android 进程内同时存在 Media3 与 RustEngine）。
     */
    @Volatile
    private var ffmpegAppliers: List<(Int, String) -> Unit> = emptyList()

    /**
     * 重采样配置的**下发器**列表。参数为 `(targetRateHz, algorithm)`。
     */
    @Volatile
    private var resamplerAppliers: List<(Int, Int) -> Unit> = emptyList()

    /**
     * USB 独占硬件控制下发器（Android 端订阅）。
     * 参数为 `(volumeMode, bitDepth, verifyClock, hardwareMute)`。
     */
    @Volatile
    private var usbHardwareApplier: ((Int, Int, Boolean, Boolean) -> Unit)? = null

    fun registerDsdApplier(block: (Int) -> Unit) {
        dsdApplier = block
    }

    fun registerFfmpegApplier(block: (Int, String) -> Unit) {
        ffmpegAppliers = ffmpegAppliers + block
    }

    fun registerResamplerApplier(block: (Int, Int) -> Unit) {
        resamplerAppliers = resamplerAppliers + block
    }

    fun registerUsbHardwareApplier(block: (Int, Int, Boolean, Boolean) -> Unit) {
        usbHardwareApplier = block
    }

    fun clearFfmpegAppliersForTest() {
        ffmpegAppliers = emptyList()
    }

    private fun notifyFfmpegAppliers() {
        val mode = effectiveFfmpegMode
        val path = ffmpegPath
        ffmpegAppliers.forEach { it.invoke(mode, path) }
    }

    private fun notifyResamplerAppliers() {
        val rate = resamplerTargetRate
        val algo = resamplerAlgorithm
        resamplerAppliers.forEach { it.invoke(rate, algo) }
    }

    private fun notifyUsbHardwareApplier() {
        usbHardwareApplier?.invoke(usbVolumeMode, usbBitDepth, usbVerifyClock, usbHardwareMute)
    }

    /** 从磁盘加载配置（冷启动 / 引擎重建时调用）。 */
    fun applyFrom(storage: SettingsStorage) {
        dsdMode = FlickEngineSettings.dsdMode(storage)
        ffmpegEnabled = FlickEngineSettings.ffmpegEnabled(storage)
        ffmpegMode = FlickEngineSettings.ffmpegMode(storage)
        ffmpegPath = FlickEngineSettings.ffmpegPath(storage)
        resamplerTargetRate = FlickEngineSettings.resamplerTargetRate(storage)
        resamplerAlgorithm = FlickEngineSettings.resamplerAlgorithm(storage)
        usbVolumeMode = FlickEngineSettings.usbVolumeMode(storage)
        usbBitDepth = FlickEngineSettings.usbBitDepth(storage)
        usbVerifyClock = FlickEngineSettings.usbVerifyClock(storage)
        usbHardwareMute = FlickEngineSettings.usbHardwareMute(storage)
        notifyFfmpegAppliers()
        notifyResamplerAppliers()
        notifyUsbHardwareApplier()
    }

    /** 切换 DSD 模式：先更新快照，再尝试立刻下发给已初始化的引擎。 */
    fun applyDsdMode(mode: Int) {
        val clamped = mode.coerceIn(FlickEngineSettings.DSD_MODE_PCM, FlickEngineSettings.DSD_MODE_AUTO)
        dsdMode = clamped
        AppLog.flick(AppLog.Level.INFO, "FlickToggles", "DSD mode changed -> $clamped")
        dsdApplier?.invoke(clamped)
    }

    /** 切换 FFmpeg 开关：先更新快照，再立刻下发给引擎。 */
    fun applyFfmpegEnabled(enabled: Boolean) {
        ffmpegEnabled = enabled
        AppLog.flick(AppLog.Level.INFO, "FlickToggles", "FFmpeg enabled -> $enabled (effective=$effectiveFfmpegMode)")
        notifyFfmpegAppliers()
    }

    /** 切换 FFmpeg 解码模式（回退 / 优先）：先更新快照，再立刻下发给引擎。 */
    fun applyFfmpegMode(mode: Int) {
        val clamped = mode.coerceIn(FlickEngineSettings.FFMPEG_MODE_FALLBACK, FlickEngineSettings.FFMPEG_MODE_PREFER)
        ffmpegMode = clamped
        AppLog.flick(AppLog.Level.INFO, "FlickToggles", "FFmpeg mode -> $clamped (effective=$effectiveFfmpegMode)")
        notifyFfmpegAppliers()
    }

    /** 设置桌面端自定义 FFmpeg 路径（留空表示自动探测）。 */
    fun applyFfmpegPath(path: String) {
        val normalized = path.trim()
        ffmpegPath = normalized
        AppLog.flick(AppLog.Level.INFO, "FlickToggles", "FFmpeg custom path updated (configured=${normalized.isNotEmpty()})")
        notifyFfmpegAppliers()
    }

    /** 切换目标采样率（Hz，0 = 跟随音源）：先更新快照，再立刻下发给已订阅引擎。 */
    fun applyResamplerTargetRate(rateHz: Int) {
        val validated = if (rateHz in FlickEngineSettings.SUPPORTED_RESAMPLER_RATES) {
            rateHz
        } else {
            FlickEngineSettings.DEFAULT_RESAMPLER_TARGET_RATE
        }
        resamplerTargetRate = validated
        AppLog.flick(AppLog.Level.INFO, "FlickToggles", "Resampler target rate -> ${validated}Hz")
        notifyResamplerAppliers()
    }

    /** 切换重采样算法：先更新快照，再立刻下发给已订阅引擎。 */
    fun applyResamplerAlgorithm(algorithm: Int) {
        val clamped = algorithm.coerceIn(
            FlickEngineSettings.RESAMPLER_ALGO_AUTO,
            FlickEngineSettings.RESAMPLER_ALGO_LINEAR,
        )
        resamplerAlgorithm = clamped
        AppLog.flick(AppLog.Level.INFO, "FlickToggles", "Resampler algorithm -> $clamped")
        notifyResamplerAppliers()
    }

    fun applyUsbVolumeMode(mode: Int) {
        val clamped = mode.coerceIn(
            FlickEngineSettings.USB_VOLUME_MODE_AUTO_HARDWARE,
            FlickEngineSettings.USB_VOLUME_MODE_FIXED_MAX,
        )
        usbVolumeMode = clamped
        AppLog.usb(AppLog.Level.INFO, "FlickToggles", "USB volume mode -> $clamped")
        notifyUsbHardwareApplier()
    }

    fun applyUsbBitDepth(bitDepth: Int) {
        val validated = if (bitDepth in FlickEngineSettings.SUPPORTED_USB_BIT_DEPTHS) {
            bitDepth
        } else {
            FlickEngineSettings.DEFAULT_USB_BIT_DEPTH
        }
        usbBitDepth = validated
        AppLog.usb(AppLog.Level.INFO, "FlickToggles", "USB bit depth override -> ${validated}bit")
        notifyUsbHardwareApplier()
    }

    fun applyUsbVerifyClock(enabled: Boolean) {
        usbVerifyClock = enabled
        AppLog.usb(AppLog.Level.INFO, "FlickToggles", "USB verify clock -> $enabled")
        notifyUsbHardwareApplier()
    }

    fun applyUsbHardwareMute(enabled: Boolean) {
        usbHardwareMute = enabled
        AppLog.usb(AppLog.Level.INFO, "FlickToggles", "USB hardware mute -> $enabled")
        notifyUsbHardwareApplier()
    }
}
