package cp.player.core.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 音频信号路径质量等级（用于诊断卡徽标与着色）。
 */
enum class SignalPathQuality {
    /** 源码位完美直通（独占或 API 34+ Bit-Perfect Mixer、无重采样、无 DSP 改动）。 */
    BIT_PERFECT,

    /** 高规格直连输出（低延迟直通 / DSD 软解，无明显有损蓝牙压缩）。 */
    LOSSLESS_DIRECT,

    /** 经过软件/引擎内 DSP 音效链处理。 */
    ENHANCED_DSP,

    /** 发生了采样率重采样（SRC）。 */
    RESAMPLED,

    /** 高规格蓝牙无线编码（LDAC / LHDC / aptX HD / Adaptive / Lossless）。 */
    BLUETOOTH_HIRES,

    /** 标准有损蓝牙无线编码（SBC / AAC / aptX）。 */
    BLUETOOTH_LOSSY,

    /** 系统共享混音器输出。 */
    SHARED_MIXER,

    /** 尚未开始播放或信息不足。 */
    UNKNOWN,
}

/**
 * 真实输出信号路径快照（从解码源到最终输出设备的完整链路诊断）。
 */
data class AudioSignalPath(
    val quality: SignalPathQuality = SignalPathQuality.UNKNOWN,
    val sourceCodec: String? = null,
    val sourceSampleRateHz: Int? = null,
    val sourceBitDepth: Int? = null,
    val sourceChannels: Int? = null,
    val sourceBitrateKbps: Int? = null,
    val engineName: String = "",
    val isExclusive: Boolean = false,
    val isUsbDirect: Boolean = false,
    val isBitPerfectMixer: Boolean = false,
    val outputDeviceName: String? = null,
    val outputDeviceType: AudioOutputDeviceType = AudioOutputDeviceType.UNKNOWN,
    val outputSampleRateHz: Int? = null,
    val outputBitDepth: Int? = null,
    val isResampled: Boolean = false,
    val resamplerAlgorithm: Int = FlickEngineSettings.RESAMPLER_ALGO_AUTO,
    val dsdMode: Int = FlickEngineSettings.DSD_MODE_AUTO,
    val bluetoothCodec: BluetoothCodecInfo? = null,
    val usbClockVerified: Boolean? = null,
    val activeDspNodes: List<String> = emptyList(),
    val replayGainDb: Float? = null,
    val headroom: HeadroomEstimate = HeadroomEstimate.SAFE,
) {
    val isBitPerfect: Boolean get() = quality == SignalPathQuality.BIT_PERFECT
    val hasActiveDsp: Boolean get() = activeDspNodes.isNotEmpty()
}

/**
 * 数字域余量与削波风险估算结果。
 *
 * @param maxEqBoostDb 仅 PEQ + 音色搁架在 20 Hz..20 kHz 内的最大正增益（dB）。
 * @param estimatedPeakDb 叠加当前前级与 ReplayGain 后的预计最坏峰值增益（dB，> 0 有削波风险）。
 * @param recommendedPreampDb 建议的安全前级增益（dB，按 0.5 dB 步长向下取整并额外留 0.5 dB 余量）。
 * @param clippingRisk 是否存在数字域削顶风险。
 */
data class HeadroomEstimate(
    val maxEqBoostDb: Float,
    val estimatedPeakDb: Float,
    val recommendedPreampDb: Float,
    val clippingRisk: Boolean,
) {
    companion object {
        val SAFE = HeadroomEstimate(
            maxEqBoostDb = 0f,
            estimatedPeakDb = 0f,
            recommendedPreampDb = 0f,
            clippingRisk = false,
        )
    }
}

/**
 * 纯函数数字余量与推荐前级估算器（复用 biquad 频响曲线计算，无需外部依赖）。
 */
object AudioHeadroomEstimator {

    private const val SAMPLE_RATE_HZ = 48_000.0
    private const val LOG_MIN = 1.30103 // log10(20)
    private const val LOG_MAX = 4.30103 // log10(20000)
    private const val NUM_POINTS = 128

    /** 估算当前 [AudioEffectConfig]（叠加可选 ReplayGain dB）的最大正增益与建议前级。 */
    fun estimate(
        config: AudioEffectConfig,
        replayGainDb: Float = 0f,
    ): HeadroomEstimate {
        val bands = if (config.enabled && config.equalizer.enabled) {
            config.equalizer.bands
        } else {
            emptyList()
        }
        val freqs = bands.map { it.frequencyHz }
        val toneActive = config.enabled && config.tone.anyActive

        val activeFilters = ArrayList<BiquadCoeffs>(bands.size + 2)
        for (i in bands.indices) {
            val b = bands[i]
            val q = (b.q ?: FlickPeqMapper.qForBand(freqs, i)).coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
            if (b.type.gainBased && abs(b.gainDb) < FlickPeqMapper.MIN_AUDIBLE_GAIN_DB) continue
            activeFilters += computeBiquad(b.type, b.frequencyHz.toDouble(), b.gainDb.toDouble(), q.toDouble())
        }
        if (toneActive) {
            if (abs(config.tone.bassGainDb) >= ToneConfig.AUDIBLE_THRESHOLD_DB) {
                activeFilters += computeBiquad(
                    EqFilterType.LOW_SHELF,
                    ToneConfig.BASS_FREQ_HZ.toDouble(),
                    config.tone.bassGainDb.toDouble(),
                    ToneConfig.SHELF_Q.toDouble(),
                )
            }
            if (abs(config.tone.trebleGainDb) >= ToneConfig.AUDIBLE_THRESHOLD_DB) {
                activeFilters += computeBiquad(
                    EqFilterType.HIGH_SHELF,
                    ToneConfig.TREBLE_FREQ_HZ.toDouble(),
                    config.tone.trebleGainDb.toDouble(),
                    ToneConfig.SHELF_Q.toDouble(),
                )
            }
        }

        var maxBoost = 0.0
        if (activeFilters.isNotEmpty()) {
            for (p in 0 until NUM_POINTS) {
                val freq = 10.0.pow(LOG_MIN + (LOG_MAX - LOG_MIN) * p / (NUM_POINTS - 1))
                val w = 2.0 * PI * freq / SAMPLE_RATE_HZ
                var totalDb = 0.0
                for (f in activeFilters) {
                    totalDb += f.magnitudeDb(w)
                }
                if (totalDb > maxBoost) maxBoost = totalDb
            }
        }

        val currentPreamp = if (config.enabled) config.preampDb else 0f
        val effectivePeak = maxBoost.toFloat() + currentPreamp + replayGainDb
        val clippingRisk = effectivePeak > 0.1f

        val rawRec = if (maxBoost > 0.1) {
            -(maxBoost + 0.5)
        } else {
            0.0
        }
        // 按 0.5 dB 向下取整并夹取到合法前级范围
        val recommended = (ceil(-rawRec * 2.0) / -2.0).toFloat()
            .coerceIn(AudioEffectConfig.PREAMP_MIN_DB, 0f)

        return HeadroomEstimate(
            maxEqBoostDb = maxBoost.toFloat(),
            estimatedPeakDb = effectivePeak,
            recommendedPreampDb = recommended,
            clippingRisk = clippingRisk,
        )
    }

    private data class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a0: Double,
        val a1: Double,
        val a2: Double,
    ) {
        fun magnitudeDb(omega: Double): Double {
            val cos1 = cos(omega)
            val cos2 = cos(2.0 * omega)
            val sin1 = sin(omega)
            val sin2 = sin(2.0 * omega)
            val numRe = b0 + b1 * cos1 + b2 * cos2
            val numIm = -(b1 * sin1 + b2 * sin2)
            val denRe = a0 + a1 * cos1 + a2 * cos2
            val denIm = -(a1 * sin1 + a2 * sin2)
            val numSq = numRe * numRe + numIm * numIm
            val denSq = max(denRe * denRe + denIm * denIm, 1e-18)
            return 10.0 * log10(max(numSq / denSq, 1e-18))
        }
    }

    private fun computeBiquad(
        type: EqFilterType,
        freqHz: Double,
        gainDb: Double,
        q: Double,
    ): BiquadCoeffs {
        val f = freqHz.coerceIn(20.0, SAMPLE_RATE_HZ / 2.0 - 10.0)
        val w0 = 2.0 * PI * f / SAMPLE_RATE_HZ
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val a = 10.0.pow(gainDb / 40.0)
        val alpha = sinW0 / (2.0 * max(q, 0.1))

        return when (type) {
            EqFilterType.PEAKING -> BiquadCoeffs(
                b0 = 1.0 + alpha * a,
                b1 = -2.0 * cosW0,
                b2 = 1.0 - alpha * a,
                a0 = 1.0 + alpha / a,
                a1 = -2.0 * cosW0,
                a2 = 1.0 - alpha / a,
            )
            EqFilterType.LOW_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                BiquadCoeffs(
                    b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha),
                    b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0),
                    b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha),
                    a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha,
                    a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0),
                    a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha,
                )
            }
            EqFilterType.HIGH_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                BiquadCoeffs(
                    b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha),
                    b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0),
                    b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha),
                    a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha,
                    a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0),
                    a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha,
                )
            }
            EqFilterType.LOW_PASS -> BiquadCoeffs(
                b0 = (1.0 - cosW0) / 2.0,
                b1 = 1.0 - cosW0,
                b2 = (1.0 - cosW0) / 2.0,
                a0 = 1.0 + alpha,
                a1 = -2.0 * cosW0,
                a2 = 1.0 - alpha,
            )
            EqFilterType.HIGH_PASS -> BiquadCoeffs(
                b0 = (1.0 + cosW0) / 2.0,
                b1 = -(1.0 + cosW0),
                b2 = (1.0 + cosW0) / 2.0,
                a0 = 1.0 + alpha,
                a1 = -2.0 * cosW0,
                a2 = 1.0 - alpha,
            )
            EqFilterType.NOTCH -> BiquadCoeffs(
                b0 = 1.0,
                b1 = -2.0 * cosW0,
                b2 = 1.0,
                a0 = 1.0 + alpha,
                a1 = -2.0 * cosW0,
                a2 = 1.0 - alpha,
            )
        }
    }
}

/**
 * 收集当前真实激活的 DSP 节点标识（平台无关，UI 可按需本地化或直显）。
 */
fun activeDspNodeIds(config: AudioEffectConfig): List<String> {
    if (!config.enabled || !config.anyFeatureEnabled) return emptyList()
    return buildList {
        if (abs(config.preampDb) > AudioEffectConfig.PREAMP_AUDIBLE_DB) add("Preamp")
        if (config.equalizer.enabled) add("PEQ(${config.equalizer.bands.size})")
        if (config.tone.anyActive) add("Tone")
        if (config.enhancement.loudnessContourEnabled) add("Loudness")
        if (config.spatial.monoBassEnabled) add("MonoBass")
        if (config.enhancement.dynamicEqEnabled) add("DynamicEQ")
        if (config.enhancement.moogLadderEnabled) add("Moog")
        if (config.leveling.enabled) add("Leveling")
        if (config.compressor.enabled) add("Compressor")
        if (config.mixer.reverbPreset != ReverbPreset.OFF) add("Reverb")
        if (config.spatial.panoramic360Enabled) add("Panoramic360")
        else if (config.spatial.surround360Enabled) add("Surround360")
        if (config.spatial.crossfeedEnabled) add("Crossfeed")
        if (config.spatial.upmixerEnabled) add("Upmixer")
        if (config.convolver.anyActive) add("Convolver")
        if (abs(config.mixer.stereoWidth - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.005f) add("Width")
        if (config.enhancement.speakerOutputEnabled) add("SpeakerEnh")
        if (abs(config.mixer.balance) > 1e-4f) add("Balance")
        if (config.enhancement.stemEmphasisEnabled) add("Stem")
        if (config.mixer.monoOutput) add("Mono")
        if (config.limiter.enabled) add("Limiter")
    }
}

/**
 * 根据源信息、引擎状态、输出设备、重采样与音效配置构造完整信号路径快照。
 */
fun buildAudioSignalPath(
    formatInfo: AudioFormatInfo?,
    engineName: String,
    isExclusive: Boolean,
    isUsbDirect: Boolean,
    isBitPerfectMixer: Boolean,
    activeDevice: AudioOutputDevice?,
    effectConfig: AudioEffectConfig,
    resamplerTargetRateHz: Int,
    resamplerAlgorithm: Int,
    dsdMode: Int,
    usbBitDepthOverride: Int = 0,
    usbClockVerified: Boolean? = null,
    replayGainDb: Float? = null,
): AudioSignalPath {
    val srcRate = formatInfo?.sampleRate
    val srcDepth = formatInfo?.bitDepth
    val dspNodes = activeDspNodeIds(effectConfig)
    val btCodec = activeDevice?.bluetoothCodec

    val targetRate = when {
        btCodec?.sampleRateHz != null && btCodec.sampleRateHz > 0 -> btCodec.sampleRateHz
        resamplerTargetRateHz > 0 -> resamplerTargetRateHz
        else -> srcRate
    }
    val resampled = srcRate != null && targetRate != null && targetRate != srcRate
    val outDepth = when {
        btCodec?.bitDepth != null && btCodec.bitDepth > 0 -> btCodec.bitDepth
        isUsbDirect && usbBitDepthOverride > 0 -> usbBitDepthOverride
        else -> srcDepth
    }

    val effectiveRgDb = replayGainDb?.takeIf { abs(it) > 0.05f }
    val hasDspOrRg = dspNodes.isNotEmpty() || effectiveRgDb != null

    val quality = when {
        formatInfo == null && activeDevice == null -> SignalPathQuality.UNKNOWN
        activeDevice?.isBluetooth == true -> {
            if (btCodec?.isHiResBluetooth == true) {
                SignalPathQuality.BLUETOOTH_HIRES
            } else {
                SignalPathQuality.BLUETOOTH_LOSSY
            }
        }
        (isExclusive || isUsbDirect || isBitPerfectMixer) && !resampled && !hasDspOrRg ->
            SignalPathQuality.BIT_PERFECT
        hasDspOrRg -> SignalPathQuality.ENHANCED_DSP
        resampled -> SignalPathQuality.RESAMPLED
        isExclusive || isUsbDirect || isBitPerfectMixer -> SignalPathQuality.LOSSLESS_DIRECT
        else -> SignalPathQuality.SHARED_MIXER
    }

    return AudioSignalPath(
        quality = quality,
        sourceCodec = formatInfo?.codecName,
        sourceSampleRateHz = srcRate,
        sourceBitDepth = srcDepth,
        sourceChannels = formatInfo?.channels,
        sourceBitrateKbps = formatInfo?.bitrate?.takeIf { it > 0 }?.let { if (it > 2000) it / 1000 else it },
        engineName = engineName,
        isExclusive = isExclusive,
        isUsbDirect = isUsbDirect,
        isBitPerfectMixer = isBitPerfectMixer,
        outputDeviceName = activeDevice?.name,
        outputDeviceType = activeDevice?.type ?: AudioOutputDeviceType.UNKNOWN,
        outputSampleRateHz = targetRate,
        outputBitDepth = outDepth,
        isResampled = resampled,
        resamplerAlgorithm = resamplerAlgorithm,
        dsdMode = dsdMode,
        bluetoothCodec = btCodec,
        usbClockVerified = usbClockVerified,
        activeDspNodes = dspNodes,
        replayGainDb = effectiveRgDb,
        headroom = AudioHeadroomEstimator.estimate(effectConfig, effectiveRgDb ?: 0f),
    )
}
