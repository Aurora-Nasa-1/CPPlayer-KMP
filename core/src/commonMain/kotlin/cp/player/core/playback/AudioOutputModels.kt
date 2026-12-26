package cp.player.core.playback

import cp.player.core.util.SettingsStorage
import kotlinx.serialization.Serializable

/**
 * 本地音频输出设备形态分类（跨平台统一枚举）。
 */
@Serializable
enum class AudioOutputDeviceType {
    BUILTIN_SPEAKER,
    WIRED_HEADSET,
    USB_DAC,
    BLUETOOTH_HEADPHONES,
    BLUETOOTH_SPEAKER,
    BLUETOOTH_LE_AUDIO,
    BLUETOOTH_SCO,
    CAR_AUDIO,
    HDMI_OR_DP,
    LINE_OUT,
    UNKNOWN,
    ;

    /** 是否属于蓝牙无线输出（A2DP / LE Audio / SCO / 蓝牙音箱）。 */
    val isBluetooth: Boolean
        get() = when (this) {
            BLUETOOTH_HEADPHONES,
            BLUETOOTH_SPEAKER,
            BLUETOOTH_LE_AUDIO,
            BLUETOOTH_SCO,
            CAR_AUDIO,
            -> true
            else -> false
        }

    /** 是否属于耳机/耳塞类设备（适合 Crossfeed 与听力保护音量上限）。 */
    val isHeadphone: Boolean
        get() = when (this) {
            WIRED_HEADSET,
            BLUETOOTH_HEADPHONES,
            BLUETOOTH_LE_AUDIO,
            -> true
            else -> false
        }

    /** 是否属于外放/音箱类设备（适合外放增强、低频居中与小音量等响度）。 */
    val isSpeaker: Boolean
        get() = when (this) {
            BUILTIN_SPEAKER,
            BLUETOOTH_SPEAKER,
            -> true
            else -> false
        }
}

/**
 * 蓝牙 A2DP / LE Audio 当前协商的编解码器快照。
 *
 * 任一字段在系统未授权（如 Android 12+ 未授予 `BLUETOOTH_CONNECT`）或平台不提供时为 `null`。
 */
@Serializable
data class BluetoothCodecInfo(
    val codecName: String,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val bitrateKbps: Int? = null,
    val channelMode: String? = null,
    val qualityMode: String? = null,
) {
    /** 是否为无损/准无损高规格蓝牙编码（用于信号路径评级）。 */
    val isHiResBluetooth: Boolean
        get() {
            val upper = codecName.uppercase()
            return upper.contains("LDAC") ||
                upper.contains("LHDC") ||
                upper.contains("LLAC") ||
                upper.contains("APTX HD") ||
                upper.contains("APTX LOSSLESS") ||
                upper.contains("APTX ADAPTIVE")
        }

    /** 面向 UI 的紧凑摘要文案，如 `LDAC · 96kHz · 24bit · 990kbps`。 */
    val summaryLabel: String
        get() = buildList {
            add(codecName)
            sampleRateHz?.takeIf { it > 0 }?.let { hz ->
                val formatted = if (hz % 1000 == 0) "${hz / 1000}kHz" else "${hz / 1000.0}kHz"
                add(formatted)
            }
            bitDepth?.takeIf { it > 0 }?.let { add("${it}bit") }
            bitrateKbps?.takeIf { it > 0 }?.let { add("${it}kbps") }
            qualityMode?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.joinToString(" · ")
}

/**
 * 单个本地音频输出设备描述。
 *
 * @param id 平台稳定的设备标识（Android 为 `AudioDeviceInfo.id` 字符串或 `usb:vid:pid:serial`；桌面为 Mixer 标识）。
 * @param profileKey 跨重启稳定的设备档案匹配键（优先地址/VID:PID:Serial，次选归一化名称）。
 * @param name 用户可读的设备名称。
 * @param type 输出设备形态分类。
 * @param address 蓝牙 MAC 地址或 USB 路径标识（无权限/非此类设备时为空）。
 * @param isDefault 是否为系统当前默认路由设备。
 * @param isActive 是否为播放器当前正在输出的目标设备。
 * @param supportedSampleRates 设备声明支持的采样率集合（Hz）。
 * @param supportedBitDepths 设备声明支持的位深集合（bit）。
 * @param channelCount 输出声道数（未知时为 null）。
 * @param bluetoothCodec 当前蓝牙编解码器信息（仅蓝牙设备且系统允许读取时非空）。
 * @param batteryPercent 设备电量百分比（0..100，未知时为 null）。
 */
data class AudioOutputDevice(
    val id: String,
    val profileKey: String,
    val name: String,
    val type: AudioOutputDeviceType,
    val address: String? = null,
    val isDefault: Boolean = false,
    val isActive: Boolean = false,
    val supportedSampleRates: List<Int> = emptyList(),
    val supportedBitDepths: List<Int> = emptyList(),
    val channelCount: Int? = null,
    val bluetoothCodec: BluetoothCodecInfo? = null,
    val batteryPercent: Int? = null,
) {
    val isUsb: Boolean get() = type == AudioOutputDeviceType.USB_DAC
    val isBluetooth: Boolean get() = type.isBluetooth
}

/**
 * 输出设备热插拔与切换事件。
 */
sealed class AudioOutputEvent {
    data class DeviceConnected(val device: AudioOutputDevice) : AudioOutputEvent()
    data class DeviceDisconnected(val device: AudioOutputDevice) : AudioOutputEvent()
    data class ActiveDeviceChanged(val previous: AudioOutputDevice?, val current: AudioOutputDevice?) : AudioOutputEvent()
    data class BluetoothCodecChanged(val codec: BluetoothCodecInfo?) : AudioOutputEvent()
}

/**
 * Android USB DAC UAC2 硬件控制状态快照（解析自 `RustEngine.getDirectUsbHardwareStatusJson()`）。
 */
data class UsbHardwareStatus(
    val sessionActive: Boolean = false,
    val hardwareVolumeSupported: Boolean = false,
    val volume: Double = 1.0,
    val muted: Boolean = false,
    val clockVerified: Boolean? = null,
)

/**
 * 输出设备、蓝牙行为、音量保护、歌词延迟补偿与 ReplayGain 的持久化契约。
 *
 * 与 [AudioEffectSettings] / [PlaybackSessionSettings] 同款：键名与默认值只写一份，
 * 避免前后端拼错键名导致静默失效。
 */
object AudioOutputSettings {

    // ---- 首选输出设备（Preferred Device） ----

    /** 首选音频输出设备 ID；空串表示跟随系统默认。 */
    const val KEY_PREFERRED_OUTPUT_DEVICE_ID = "audio_preferred_output_device_id"

    /** 首选 USB DAC 设备匹配键（如 `deviceName` 或 `vid:pid:serial`）；空串表示自动选择首个已授权 DAC。 */
    const val KEY_PREFERRED_USB_DAC_KEY = "audio_preferred_usb_dac_key"

    // ---- 蓝牙连接与保护策略 ----

    /** 蓝牙耳机/音箱连上时自动恢复播放。默认关：避免连上蓝牙意外自动放歌造成打扰。 */
    const val KEY_BT_AUTO_RESUME = "audio_bt_auto_resume"
    const val DEFAULT_BT_AUTO_RESUME = false

    /** 蓝牙设备断开时自动暂停播放。默认开：防断开瞬间外放社死。 */
    const val KEY_BT_PAUSE_ON_DISCONNECT = "audio_bt_pause_on_disconnect"
    const val DEFAULT_BT_PAUSE_ON_DISCONNECT = true

    /** 蓝牙断开回退到外放时自动将播放器音量静音保护。默认关（默认已暂停，需额外保险的用户可开）。 */
    const val KEY_BT_FALLBACK_MUTE = "audio_bt_fallback_mute"
    const val DEFAULT_BT_FALLBACK_MUTE = false

    /** 蓝牙输出时自动规避 WASAPI / USB 独占模式（防止仅支持 44.1/48 kHz 的蓝牙设备开流失败）。默认开。 */
    const val KEY_BT_AVOID_EXCLUSIVE = "audio_bt_avoid_exclusive"
    const val DEFAULT_BT_AVOID_EXCLUSIVE = true

    /** 蓝牙设备唤醒前导保护时长（ms），缓解 TWS 耳机/音箱休眠恢复吞开头字的问题。默认 0（关）。 */
    const val KEY_BT_KEEP_ALIVE_SILENCE_MS = "audio_bt_keep_alive_silence_ms"
    const val DEFAULT_BT_KEEP_ALIVE_SILENCE_MS = 0
    const val MIN_KEEP_ALIVE_SILENCE_MS = 0
    const val MAX_KEEP_ALIVE_SILENCE_MS = 1000

    // ---- 延迟补偿与音量安全 ----

    /** 全局歌词/可视化延迟偏移补偿（ms）；正值延后歌词（适配蓝牙 A2DP 延迟）。 */
    const val KEY_LYRIC_LATENCY_OFFSET_MS = "audio_lyric_latency_offset_ms"
    const val DEFAULT_LYRIC_LATENCY_OFFSET_MS = 0
    const val MIN_LYRIC_LATENCY_OFFSET_MS = -500
    const val MAX_LYRIC_LATENCY_OFFSET_MS = 1000

    /** 切换输出设备时启用平滑音量渐入（防突然爆音）。默认开。 */
    const val KEY_VOLUME_RAMP_ON_SWITCH = "audio_volume_ramp_on_switch"
    const val DEFAULT_VOLUME_RAMP_ON_SWITCH = true

    /** 全局安全音量上限百分比（10..100），100 表示不限制。默认 100。 */
    const val KEY_MAX_SAFE_VOLUME_PERCENT = "audio_max_safe_volume_percent"
    const val DEFAULT_MAX_SAFE_VOLUME_PERCENT = 100
    const val MIN_SAFE_VOLUME_PERCENT = 10
    const val MAX_SAFE_VOLUME_PERCENT = 100

    /** 启用按设备自动切换音频档案（Per-Device Profile）。默认开。 */
    const val KEY_DEVICE_PROFILE_AUTO_APPLY = "audio_device_profile_auto_apply"
    const val DEFAULT_DEVICE_PROFILE_AUTO_APPLY = true

    // ---- ReplayGain 2.0 静态响度归一化 ----

    /** ReplayGain 模式：`off` / `track` / `album` / `auto`。默认 `off` 以保持直通语义。 */
    const val KEY_REPLAYGAIN_MODE = "audio_replaygain_mode"

    /** 带 ReplayGain 标签曲目的额外前级增益（dB，-12..+12）。默认 0。 */
    const val KEY_REPLAYGAIN_PREAMP_DB = "audio_replaygain_preamp_db"
    const val DEFAULT_REPLAYGAIN_PREAMP_DB = 0f

    /** 无 ReplayGain 标签曲目的兜底增益（dB，-12..+12）。默认 0。 */
    const val KEY_REPLAYGAIN_FALLBACK_DB = "audio_replaygain_fallback_db"
    const val DEFAULT_REPLAYGAIN_FALLBACK_DB = 0f

    /** 是否依据 peak 标签限制增益避免削顶失真。默认开。 */
    const val KEY_REPLAYGAIN_PREVENT_CLIP = "audio_replaygain_prevent_clip"
    const val DEFAULT_REPLAYGAIN_PREVENT_CLIP = true

    const val REPLAYGAIN_GAIN_MIN_DB = -12f
    const val REPLAYGAIN_GAIN_MAX_DB = 12f

    // ---- 读写工具 ----

    fun preferredOutputDeviceId(storage: SettingsStorage): String =
        storage.getString(KEY_PREFERRED_OUTPUT_DEVICE_ID).orEmpty().trim()

    fun setPreferredOutputDeviceId(storage: SettingsStorage, deviceId: String) {
        storage.putString(KEY_PREFERRED_OUTPUT_DEVICE_ID, deviceId.trim())
    }

    fun preferredUsbDacKey(storage: SettingsStorage): String =
        storage.getString(KEY_PREFERRED_USB_DAC_KEY).orEmpty().trim()

    fun setPreferredUsbDacKey(storage: SettingsStorage, key: String) {
        storage.putString(KEY_PREFERRED_USB_DAC_KEY, key.trim())
    }

    fun btAutoResume(storage: SettingsStorage): Boolean =
        storage.bool(KEY_BT_AUTO_RESUME, DEFAULT_BT_AUTO_RESUME)

    fun btPauseOnDisconnect(storage: SettingsStorage): Boolean =
        storage.bool(KEY_BT_PAUSE_ON_DISCONNECT, DEFAULT_BT_PAUSE_ON_DISCONNECT)

    fun btFallbackMute(storage: SettingsStorage): Boolean =
        storage.bool(KEY_BT_FALLBACK_MUTE, DEFAULT_BT_FALLBACK_MUTE)

    fun btAvoidExclusive(storage: SettingsStorage): Boolean =
        storage.bool(KEY_BT_AVOID_EXCLUSIVE, DEFAULT_BT_AVOID_EXCLUSIVE)

    fun btKeepAliveSilenceMs(storage: SettingsStorage): Int =
        storage.int(KEY_BT_KEEP_ALIVE_SILENCE_MS, DEFAULT_BT_KEEP_ALIVE_SILENCE_MS)
            .coerceIn(MIN_KEEP_ALIVE_SILENCE_MS, MAX_KEEP_ALIVE_SILENCE_MS)

    fun lyricLatencyOffsetMs(storage: SettingsStorage): Int =
        storage.int(KEY_LYRIC_LATENCY_OFFSET_MS, DEFAULT_LYRIC_LATENCY_OFFSET_MS)
            .coerceIn(MIN_LYRIC_LATENCY_OFFSET_MS, MAX_LYRIC_LATENCY_OFFSET_MS)

    fun volumeRampOnSwitch(storage: SettingsStorage): Boolean =
        storage.bool(KEY_VOLUME_RAMP_ON_SWITCH, DEFAULT_VOLUME_RAMP_ON_SWITCH)

    fun maxSafeVolumePercent(storage: SettingsStorage): Int =
        storage.int(KEY_MAX_SAFE_VOLUME_PERCENT, DEFAULT_MAX_SAFE_VOLUME_PERCENT)
            .coerceIn(MIN_SAFE_VOLUME_PERCENT, MAX_SAFE_VOLUME_PERCENT)

    fun deviceProfileAutoApply(storage: SettingsStorage): Boolean =
        storage.bool(KEY_DEVICE_PROFILE_AUTO_APPLY, DEFAULT_DEVICE_PROFILE_AUTO_APPLY)

    fun replayGainMode(storage: SettingsStorage): ReplayGainMode =
        ReplayGainMode.fromStorageKey(storage.getString(KEY_REPLAYGAIN_MODE))

    fun replayGainPreampDb(storage: SettingsStorage): Float =
        storage.float(KEY_REPLAYGAIN_PREAMP_DB, DEFAULT_REPLAYGAIN_PREAMP_DB)
            .coerceIn(REPLAYGAIN_GAIN_MIN_DB, REPLAYGAIN_GAIN_MAX_DB)

    fun replayGainFallbackDb(storage: SettingsStorage): Float =
        storage.float(KEY_REPLAYGAIN_FALLBACK_DB, DEFAULT_REPLAYGAIN_FALLBACK_DB)
            .coerceIn(REPLAYGAIN_GAIN_MIN_DB, REPLAYGAIN_GAIN_MAX_DB)

    fun replayGainPreventClip(storage: SettingsStorage): Boolean =
        storage.bool(KEY_REPLAYGAIN_PREVENT_CLIP, DEFAULT_REPLAYGAIN_PREVENT_CLIP)

    private fun SettingsStorage.bool(key: String, default: Boolean): Boolean =
        getString(key)?.toBooleanStrictOrNull() ?: default

    private fun SettingsStorage.int(key: String, default: Int): Int =
        getString(key)?.toIntOrNull() ?: default

    private fun SettingsStorage.float(key: String, default: Float): Float =
        getString(key)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: default
}

/**
 * 归一化设备名称以生成跨平台稳定档案键（去除多余空白与常见括号后缀差异）。
 */
fun normalizeDeviceProfileKey(raw: String): String =
    raw.trim()
        .lowercase()
        .replace(Regex("""\s+"""), " ")
        .take(128)
