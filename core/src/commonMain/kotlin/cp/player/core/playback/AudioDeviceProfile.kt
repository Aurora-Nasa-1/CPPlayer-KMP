package cp.player.core.playback

import cp.player.core.util.SettingsStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 按输出设备绑定的独立音频档案（Per-Device Audio Profile）。
 *
 * 当蓝牙耳机、蓝牙音箱、USB DAC 或有线耳机连接/成为活跃输出时，
 * 可自动切换对应的 EQ/DSP 策略、音量记忆与安全上限、歌词延迟补偿和独占回避规则。
 */
@Serializable
data class AudioDeviceProfile(
    /** 稳定匹配键（优先 MAC / VID:PID:Serial，次选归一化设备名）。 */
    val deviceKey: String,
    /** 最近一次看到的设备可读名，仅用于展示。 */
    val deviceName: String,
    /** 设备形态分类，用于图标展示与智能默认推荐。 */
    val deviceType: AudioOutputDeviceType = AudioOutputDeviceType.UNKNOWN,
    /** 切换至该设备时是否自动应用绑定的音效快照/直通策略。 */
    val autoApplyEffect: Boolean = true,
    /** 为 `true` 时切换至此设备自动绕过全部 DSP（适合纯直通 USB DAC / 台放）。 */
    val bypassDsp: Boolean = false,
    /** 可选的 PEQ 预设或自定义预设名提示（仅供 UI 标记来源）。 */
    val eqPresetHint: String? = null,
    /** 切换至此设备时应用的核心音效开关覆写（为空则沿用当前或全局配置）。 */
    val crossfeedEnabled: Boolean? = null,
    val speakerOutputEnabled: Boolean? = null,
    val monoOutput: Boolean? = null,
    val monoBassEnabled: Boolean? = null,
    val loudnessContourEnabled: Boolean? = null,
    /** 记忆的设备独立音量（0.0..1.0，null 表示不覆盖）。 */
    val savedVolume: Float? = null,
    /** 该设备的安全音量上限（0.1..1.0，1.0 表示不限制；IEM 用户可设为 0.65 防炸耳）。 */
    val maxVolumeLimit: Float = 1.0f,
    /** 按设备记忆的歌词/可视化延迟偏移补偿（ms，-500..+1000；蓝牙 A2DP 常设 +150..+250ms）。 */
    val lyricLatencyOffsetMs: Int = 0,
    /** 是否在此设备上自动回避 WASAPI / USB 独占模式（蓝牙默认 true）。 */
    val avoidExclusiveMode: Boolean = false,
    /** 蓝牙/音箱唤醒前导保护时长（ms，0..1000）。 */
    val keepAliveSilenceMs: Int = 0,
    /** 可选的 ReplayGain 模式覆写。 */
    val replayGainModeOverride: ReplayGainMode? = null,
    /** 可选的 PEQ 频段快照（编码格式同 [AudioEffectSettings.encodeBands]）。 */
    val encodedEqBands: String? = null,
    /** 可选的前级增益（dB，配合 [encodedEqBands] 落地 AutoEQ Preamp）。 */
    val preampDb: Float? = null,
) {
    /** 将本档案应用到一份基础 [AudioEffectConfig] 上（纯函数，无副作用）。 */
    fun applyToEffectConfig(base: AudioEffectConfig): AudioEffectConfig {
        if (!autoApplyEffect) return base
        if (bypassDsp) {
            return base.copy(
                enabled = false,
                preampDb = 0f,
                equalizer = base.equalizer.copy(enabled = false),
                mixer = base.mixer.copy(
                    balance = 0f,
                    virtualizerStrength = 0f,
                    stereoWidth = MixerConfig.DEFAULT_STEREO_WIDTH,
                    monoOutput = false,
                    reverbPreset = ReverbPreset.OFF,
                ),
                leveling = base.leveling.copy(enabled = false),
                tone = ToneConfig(),
                compressor = base.compressor.copy(enabled = false),
                limiter = base.limiter.copy(enabled = false),
                spatial = base.spatial.copy(
                    surround360Enabled = false,
                    panoramic360Enabled = false,
                    crossfeedEnabled = false,
                    monoBassEnabled = false,
                    upmixerEnabled = false,
                ),
                enhancement = base.enhancement.copy(
                    loudnessContourEnabled = false,
                    dynamicEqEnabled = false,
                    moogLadderEnabled = false,
                    speakerOutputEnabled = false,
                    stemEmphasisEnabled = false,
                ),
                convolver = base.convolver.copy(enabled = false),
            )
        }
        val decodedBands = encodedEqBands?.let(AudioEffectSettings::decodeBands)
        val nextEq = if (decodedBands != null) {
            base.equalizer.copy(enabled = true, bands = decodedBands)
        } else {
            base.equalizer
        }
        val next = base.copy(
            preampDb = preampDb?.coerceIn(AudioEffectConfig.PREAMP_MIN_DB, AudioEffectConfig.PREAMP_MAX_DB)
                ?: base.preampDb,
            equalizer = nextEq,
            mixer = monoOutput?.let { base.mixer.copy(monoOutput = it) } ?: base.mixer,
            spatial = base.spatial.copy(
                crossfeedEnabled = crossfeedEnabled ?: base.spatial.crossfeedEnabled,
                monoBassEnabled = monoBassEnabled ?: base.spatial.monoBassEnabled,
            ),
            enhancement = base.enhancement.copy(
                speakerOutputEnabled = speakerOutputEnabled ?: base.enhancement.speakerOutputEnabled,
                loudnessContourEnabled = loudnessContourEnabled ?: base.enhancement.loudnessContourEnabled,
            ),
        )
        return next.copy(enabled = next.anyFeatureEnabled)
    }

    companion object {
        /** 按当前活跃 [AudioOutputDevice] 与当前 [AudioEffectConfig] 生成推荐初始档案。 */
        fun captureFrom(
            device: AudioOutputDevice,
            currentEffect: AudioEffectConfig,
            currentVolume: Float,
            lyricOffsetMs: Int = 0,
        ): AudioDeviceProfile = AudioDeviceProfile(
            deviceKey = device.profileKey,
            deviceName = device.name,
            deviceType = device.type,
            autoApplyEffect = true,
            bypassDsp = !currentEffect.enabled,
            crossfeedEnabled = currentEffect.spatial.crossfeedEnabled,
            speakerOutputEnabled = currentEffect.enhancement.speakerOutputEnabled,
            monoOutput = currentEffect.mixer.monoOutput,
            monoBassEnabled = currentEffect.spatial.monoBassEnabled,
            loudnessContourEnabled = currentEffect.enhancement.loudnessContourEnabled,
            savedVolume = currentVolume.coerceIn(0f, 1f),
            maxVolumeLimit = if (device.type.isHeadphone) 0.90f else 1.0f,
            lyricLatencyOffsetMs = if (lyricOffsetMs != 0) lyricOffsetMs else suggestedLatencyMs(device.type),
            avoidExclusiveMode = device.isBluetooth,
            keepAliveSilenceMs = if (device.isBluetooth) 180 else 0,
            encodedEqBands = if (currentEffect.equalizer.enabled) {
                AudioEffectSettings.encodeBands(currentEffect.equalizer.bands)
            } else {
                null
            },
            preampDb = if (currentEffect.preampDb != 0f) currentEffect.preampDb else null,
        )

        /** 针对设备形态提供合理的默认建议参数。 */
        fun suggestedFor(device: AudioOutputDevice): AudioDeviceProfile = when (device.type) {
            AudioOutputDeviceType.BLUETOOTH_SPEAKER -> AudioDeviceProfile(
                deviceKey = device.profileKey,
                deviceName = device.name,
                deviceType = device.type,
                autoApplyEffect = true,
                bypassDsp = false,
                crossfeedEnabled = false,
                speakerOutputEnabled = true,
                monoBassEnabled = true,
                loudnessContourEnabled = true,
                lyricLatencyOffsetMs = 200,
                avoidExclusiveMode = true,
                keepAliveSilenceMs = 200,
            )
            AudioOutputDeviceType.BLUETOOTH_HEADPHONES,
            AudioOutputDeviceType.BLUETOOTH_LE_AUDIO,
            -> AudioDeviceProfile(
                deviceKey = device.profileKey,
                deviceName = device.name,
                deviceType = device.type,
                autoApplyEffect = true,
                bypassDsp = false,
                crossfeedEnabled = true,
                speakerOutputEnabled = false,
                maxVolumeLimit = 0.85f,
                lyricLatencyOffsetMs = 160,
                avoidExclusiveMode = true,
                keepAliveSilenceMs = 180,
            )
            AudioOutputDeviceType.USB_DAC -> AudioDeviceProfile(
                deviceKey = device.profileKey,
                deviceName = device.name,
                deviceType = device.type,
                autoApplyEffect = true,
                bypassDsp = true,
                maxVolumeLimit = 1.0f,
                lyricLatencyOffsetMs = 0,
                avoidExclusiveMode = false,
                keepAliveSilenceMs = 0,
            )
            AudioOutputDeviceType.WIRED_HEADSET -> AudioDeviceProfile(
                deviceKey = device.profileKey,
                deviceName = device.name,
                deviceType = device.type,
                autoApplyEffect = true,
                bypassDsp = false,
                crossfeedEnabled = true,
                speakerOutputEnabled = false,
                maxVolumeLimit = 0.90f,
                lyricLatencyOffsetMs = 0,
                avoidExclusiveMode = false,
                keepAliveSilenceMs = 0,
            )
            AudioOutputDeviceType.CAR_AUDIO -> AudioDeviceProfile(
                deviceKey = device.profileKey,
                deviceName = device.name,
                deviceType = device.type,
                autoApplyEffect = true,
                bypassDsp = false,
                speakerOutputEnabled = false,
                monoBassEnabled = true,
                lyricLatencyOffsetMs = 260,
                avoidExclusiveMode = true,
                keepAliveSilenceMs = 220,
            )
            else -> AudioDeviceProfile(
                deviceKey = device.profileKey,
                deviceName = device.name,
                deviceType = device.type,
                autoApplyEffect = false,
                avoidExclusiveMode = device.isBluetooth,
                lyricLatencyOffsetMs = suggestedLatencyMs(device.type),
            )
        }

        private fun suggestedLatencyMs(type: AudioOutputDeviceType): Int = when (type) {
            AudioOutputDeviceType.BLUETOOTH_HEADPHONES,
            AudioOutputDeviceType.BLUETOOTH_LE_AUDIO,
            -> 160
            AudioOutputDeviceType.BLUETOOTH_SPEAKER -> 200
            AudioOutputDeviceType.CAR_AUDIO -> 260
            else -> 0
        }
    }
}

/**
 * [AudioDeviceProfile] 的持久化仓库（JSON 编码，单一事实源）。
 */
object AudioDeviceProfileStore {

    const val KEY_PROFILES_JSON = "audio_device_profiles_v1"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun readAll(storage: SettingsStorage): List<AudioDeviceProfile> {
        val raw = storage.getString(KEY_PROFILES_JSON)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<AudioDeviceProfile>>(raw)
        }.getOrElse { emptyList() }
    }

    fun writeAll(storage: SettingsStorage, profiles: List<AudioDeviceProfile>) {
        val sanitized = profiles
            .filter { it.deviceKey.isNotBlank() }
            .distinctBy { it.deviceKey }
        storage.putString(KEY_PROFILES_JSON, json.encodeToString(sanitized))
    }

    fun upsert(storage: SettingsStorage, profile: AudioDeviceProfile): List<AudioDeviceProfile> {
        val normalized = profile.copy(
            maxVolumeLimit = profile.maxVolumeLimit.coerceIn(0.1f, 1.0f),
            lyricLatencyOffsetMs = profile.lyricLatencyOffsetMs.coerceIn(
                AudioOutputSettings.MIN_LYRIC_LATENCY_OFFSET_MS,
                AudioOutputSettings.MAX_LYRIC_LATENCY_OFFSET_MS,
            ),
            keepAliveSilenceMs = profile.keepAliveSilenceMs.coerceIn(
                AudioOutputSettings.MIN_KEEP_ALIVE_SILENCE_MS,
                AudioOutputSettings.MAX_KEEP_ALIVE_SILENCE_MS,
            ),
            savedVolume = profile.savedVolume?.coerceIn(0f, 1f),
        )
        val next = readAll(storage).filterNot { it.deviceKey == normalized.deviceKey } + normalized
        writeAll(storage, next)
        return next
    }

    fun remove(storage: SettingsStorage, deviceKey: String): List<AudioDeviceProfile> {
        val next = readAll(storage).filterNot { it.deviceKey == deviceKey }
        writeAll(storage, next)
        return next
    }

    /**
     * 查找匹配指定输出设备的档案：优先精确 `profileKey` 匹配，次选归一化设备名匹配。
     */
    fun resolveForDevice(
        device: AudioOutputDevice?,
        profiles: List<AudioDeviceProfile>,
    ): AudioDeviceProfile? {
        if (device == null || profiles.isEmpty()) return null
        profiles.firstOrNull { it.deviceKey == device.profileKey }?.let { return it }
        val normalizedName = normalizeDeviceProfileKey(device.name)
        if (normalizedName.isNotEmpty()) {
            profiles.firstOrNull { normalizeDeviceProfileKey(it.deviceName) == normalizedName }?.let { return it }
        }
        return null
    }
}
