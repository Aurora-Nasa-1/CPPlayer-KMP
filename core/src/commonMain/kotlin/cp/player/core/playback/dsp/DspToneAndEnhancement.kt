/*
 * 音色塑形与动态增强 DSP（等响度补偿 / 动态均衡与齿音抑制 / Moog 梯形滤波器）。
 * 算法参考 Halcyon（Apache-2.0）及 RawS-Music（https://github.com/QFDY-GZC/RawS-Music，
 * Copyright 2024-2026 RawSMusic Contributors，Apache-2.0）。
 * 改动说明：已针对 CPPlayer-KMP 跨平台 DSP 处理链进行改写与适配。
 */
package cp.player.core.playback.dsp

import cp.player.core.playback.MoogLadderMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/**
 * 动态等响度轮廓补偿（一阶高/低频提升 + 余量补偿，避免削顶）。
 *
 * - `dynamic == true` 时参考 ISO 226 曲线，根据当前有效听感音量（含可选淡入淡出包络）
 *   实时缩放补偿深度：满音量趋于平直，低音量自然抬升低频与空气感高频；
 * - 接近静音（< -48 dB）时平滑回落，避免淡出尾声放大底噪。
 */
internal class LoudnessContour(sampleRate: Int, private val channels: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000)
    private val lowAlpha = onePoleCoefficient(105f)
    private val highAlpha = onePoleCoefficient(6_500f)
    private val smoothing = (1.0 - exp(-1.0 / (0.025 * rate))).toFloat()
    private val lowState = FloatArray(2)
    private val highLowState = FloatArray(2)
    private var enabled = false
    private var dynamic = true
    private var fadeAware = true
    private var amount = 0f
    private var listeningVolume = 0.5f
    private var fadeGain = 1f
    private var smoothedDepth = 0f

    fun setParams(
        enabled: Boolean,
        loudnessPercent: Float,
        dynamic: Boolean = true,
        fadeAware: Boolean = true,
    ) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        this.amount = (loudnessPercent / 100f).coerceIn(0f, 1f)
        this.dynamic = dynamic
        this.fadeAware = fadeAware
        if (enabling || !enabled) reset()
    }

    fun setListeningVolume(volumeLinear: Float, fadeGain: Float = 1f) {
        this.listeningVolume = if (volumeLinear.isFinite()) volumeLinear.coerceIn(0f, 1f) else 1f
        this.fadeGain = if (fadeGain.isFinite()) fadeGain.coerceIn(0f, 1f) else 1f
    }

    fun reset() {
        lowState.fill(0f)
        highLowState.fill(0f)
        smoothedDepth = if (enabled) computeTargetDepth() else 0f
    }

    private fun computeTargetDepth(): Float {
        if (!enabled || amount <= 1e-4f) return 0f
        if (!dynamic) return amount
        val eff = listeningVolume * if (fadeAware) fadeGain else 1f
        if (!eff.isFinite() || eff <= 1e-5f) return 0f
        val levelDb = 20f * log10(eff.coerceIn(1e-5f, 1f))
        val attenDb = (-levelDb).coerceAtLeast(0f)
        val norm = (attenDb / 36f).coerceIn(0f, 1f)
        val contour = norm.toDouble().pow(0.85).toFloat()
        val silenceTaper = if (levelDb < -48f) {
            ((levelDb + 72f) / 24f).coerceIn(0f, 1f)
        } else {
            1f
        }
        return (contour * silenceTaper * amount).coerceIn(0f, 1f)
    }

    fun process(samples: FloatArray, frames: Int) {
        if (!enabled || channels <= 0) return
        val targetDepth = computeTargetDepth()
        if (targetDepth < 1e-4f && smoothedDepth < 1e-4f) return
        val activeChannels = minOf(channels, 2)
        for (frame in 0 until frames) {
            smoothedDepth += (targetDepth - smoothedDepth) * smoothing
            val lowGain = 10f.pow(12f * smoothedDepth / 20f)
            val highGain = 10f.pow(5.5f * smoothedDepth / 20f)
            val headroom = 10f.pow(-2.4f * smoothedDepth / 20f)
            for (ch in 0 until activeChannels) {
                val index = frame * channels + ch
                val input = samples[index].finiteOr(0f)
                lowState[ch] += lowAlpha * (input - lowState[ch])
                highLowState[ch] += highAlpha * (input - highLowState[ch])
                val high = input - highLowState[ch]
                samples[index] = (input + lowState[ch] * (lowGain - 1f) + high * (highGain - 1f)) * headroom
            }
        }
    }

    private fun onePoleCoefficient(frequency: Float): Float =
        (1.0 - exp(-2.0 * PI * frequency / rate)).toFloat()
}

/**
 * 动态均衡与双声道联动齿音抑制（De-Esser）。
 */
internal class DynamicEq(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private val bodyLowState = FloatArray(2)
    private val presenceLowState = FloatArray(2)
    private val presenceHighState = FloatArray(2)
    private val deEsserLowState = FloatArray(2)
    private var enabled = false
    private var intensity = 0.5f
    private var deEsser = 0.45f
    private var deEsserFrequency = 6_500f
    private var programEnvelope = 0f
    private var sibilanceEnvelope = 0f
    private var reductionGain = 1f

    fun setParams(enabled: Boolean, intensityPercent: Float, deEsserPercent: Float, deEsserFrequencyHz: Float) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        intensity = (intensityPercent / 100f).coerceIn(0f, 1f)
        deEsser = (deEsserPercent / 100f).coerceIn(0f, 1f)
        deEsserFrequency = deEsserFrequencyHz.coerceIn(4_000f, 10_000f)
        if (enabling || !enabled) reset()
    }

    fun reset() {
        bodyLowState.fill(0f)
        presenceLowState.fill(0f)
        presenceHighState.fill(0f)
        deEsserLowState.fill(0f)
        programEnvelope = 0f
        sibilanceEnvelope = 0f
        reductionGain = 1f
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || channels !in 1..2) return
        val bodyAlpha = onePoleCoefficient(180f)
        val presenceLowAlpha = onePoleCoefficient(1_800f)
        val presenceHighAlpha = onePoleCoefficient(5_200f)
        val deEsserAlpha = onePoleCoefficient(deEsserFrequency)
        val programAttack = envelopeCoefficient(8f)
        val programRelease = envelopeCoefficient(180f)
        val sibilanceAttack = envelopeCoefficient(1.5f)
        val sibilanceRelease = envelopeCoefficient(90f)
        val gainAttack = envelopeCoefficient(2f)
        val gainRelease = envelopeCoefficient(110f)
        val threshold = 10f.pow(-30f / 20f)

        for (frame in 0 until frames) {
            val offset = frame * channels
            val inputLeft = samples[offset].finiteOr(0f)
            val inputRight = if (channels == 2) samples[offset + 1].finiteOr(0f) else 0f
            deEsserLowState[0] += deEsserAlpha * (inputLeft - deEsserLowState[0])
            val highLeft = inputLeft - deEsserLowState[0]
            var peak = abs(inputLeft)
            var highPeak = abs(highLeft)
            val highRight = if (channels == 2) {
                deEsserLowState[1] += deEsserAlpha * (inputRight - deEsserLowState[1])
                val result = inputRight - deEsserLowState[1]
                peak = max(peak, abs(inputRight))
                highPeak = max(highPeak, abs(result))
                result
            } else {
                0f
            }
            programEnvelope += (peak - programEnvelope) * if (peak > programEnvelope) programAttack else programRelease
            sibilanceEnvelope += (highPeak - sibilanceEnvelope) *
                if (highPeak > sibilanceEnvelope) sibilanceAttack else sibilanceRelease

            val targetReduction = if (sibilanceEnvelope > threshold) {
                val over = ((sibilanceEnvelope - threshold) / (1f - threshold)).coerceIn(0f, 1f)
                10f.pow((-12f * deEsser * sqrt(over)) / 20f)
            } else {
                1f
            }
            reductionGain += (targetReduction - reductionGain) *
                if (targetReduction < reductionGain) gainAttack else gainRelease
            val quiet = ((0.65f - programEnvelope) / 0.55f).coerceIn(0f, 1f)
            val dense = ((programEnvelope - 0.55f) / 0.35f).coerceIn(0f, 1f)
            val bodyGain = 10f.pow((intensity * (5f * quiet - 2f * dense)) / 20f)
            val presenceGain = 10f.pow((2f * intensity * quiet) / 20f)
            val headroom = 10f.pow((-1.2f * intensity * quiet) / 20f)

            bodyLowState[0] += bodyAlpha * (inputLeft - bodyLowState[0])
            presenceLowState[0] += presenceLowAlpha * (inputLeft - presenceLowState[0])
            presenceHighState[0] += presenceHighAlpha * (inputLeft - presenceHighState[0])
            val presenceLeft = presenceHighState[0] - presenceLowState[0]
            val deEssedLeft = inputLeft + highLeft * (reductionGain - 1f)
            samples[offset] = ((deEssedLeft + bodyLowState[0] * (bodyGain - 1f) +
                presenceLeft * (presenceGain - 1f)) * headroom).finiteOr(0f)

            if (channels == 2) {
                bodyLowState[1] += bodyAlpha * (inputRight - bodyLowState[1])
                presenceLowState[1] += presenceLowAlpha * (inputRight - presenceLowState[1])
                presenceHighState[1] += presenceHighAlpha * (inputRight - presenceHighState[1])
                val presenceRight = presenceHighState[1] - presenceLowState[1]
                val deEssedRight = inputRight + highRight * (reductionGain - 1f)
                samples[offset + 1] = ((deEssedRight + bodyLowState[1] * (bodyGain - 1f) +
                    presenceRight * (presenceGain - 1f)) * headroom).finiteOr(0f)
            }
        }
    }

    private fun onePoleCoefficient(frequency: Float): Float =
        (1.0 - exp(-2.0 * PI * frequency.coerceAtMost(rate * 0.45f) / rate)).toFloat()

    private fun envelopeCoefficient(milliseconds: Float): Float =
        (1.0 - exp(-1.0 / (milliseconds * 0.001 * rate))).toFloat()
}

/**
 * 四级零延迟反馈 Moog 梯形滤波器（2x 过采样 + 参数平滑）。
 */
internal class MoogLadderFilter(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private val state = Array(2) { FloatArray(4) }
    private val previousInput = FloatArray(2)
    private var enabled = false
    private var mode = MoogLadderMode.LOW_PASS_24
    private var cutoffHz = 12_000f
    private var resonance = 0.2f
    private var driveDb = 0f
    private var targetMix = 1f
    private var smoothedMix = 0f
    private var smoothedG = coefficientFor(cutoffHz)
    private var smoothedResonance = resonance
    private var smoothedDriveDb = driveDb
    private val smoothing = (1.0 - exp(-1.0 / (0.015 * rate))).toFloat()

    fun setParams(
        enabled: Boolean,
        mode: MoogLadderMode,
        cutoffHz: Float,
        resonancePercent: Float,
        driveDb: Float,
        mixPercent: Float,
    ) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        this.mode = mode
        this.cutoffHz = cutoffHz.coerceIn(20f, 20_000f)
        this.resonance = (resonancePercent / 100f).coerceIn(0f, 1f)
        this.driveDb = driveDb.coerceIn(0f, 18f)
        this.targetMix = (mixPercent / 100f).coerceIn(0f, 1f)
        if (enabling || !enabled) reset()
    }

    fun reset() {
        state.forEach { it.fill(0f) }
        previousInput.fill(0f)
        smoothedMix = if (enabled) targetMix else 0f
        smoothedG = coefficientFor(cutoffHz)
        smoothedResonance = resonance
        smoothedDriveDb = driveDb
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || channels !in 1..2) return
        val targetG = coefficientFor(cutoffHz)
        for (frame in 0 until frames) {
            smoothedG += (targetG - smoothedG) * smoothing
            smoothedResonance += (resonance - smoothedResonance) * smoothing
            smoothedDriveDb += (driveDb - smoothedDriveDb) * smoothing
            smoothedMix += (targetMix - smoothedMix) * smoothing
            val feedback = 3.95f * smoothedResonance
            for (ch in 0 until channels) {
                val index = frame * channels + ch
                val dry = samples[index].finiteOr(0f)
                val midpoint = (previousInput[ch] + dry) * 0.5f
                val first = processOversampled(saturate(midpoint, smoothedDriveDb), ch, smoothedG, feedback)
                val second = processOversampled(saturate(dry, smoothedDriveDb), ch, smoothedG, feedback)
                previousInput[ch] = dry
                val wet = (first + second) * 0.5f
                samples[index] = (dry + (wet - dry) * smoothedMix).finiteOr(0f)
            }
        }
    }

    private fun coefficientFor(cutoff: Float): Float {
        val oversampledRate = rate * 2f
        val g = tan((PI * cutoff.coerceAtMost(oversampledRate * 0.45f) / oversampledRate).toFloat())
        return g / (1f + g)
    }

    private fun saturate(sample: Float, drive: Float): Float {
        if (drive <= 0.01f) return sample
        val gain = 10f.pow(drive / 20f)
        return tanh(sample * gain) / tanh(gain)
    }

    private fun processOversampled(input: Float, channel: Int, g: Float, feedback: Float): Float {
        val z = state[channel]
        val oneMinusG = 1f - g
        val g2 = g * g
        val g3 = g2 * g
        val g4 = g2 * g2
        val sigma = g3 * oneMinusG * z[0] + g2 * oneMinusG * z[1] + g * oneMinusG * z[2] + oneMinusG * z[3]
        val filteredInput = input - feedback * ((g4 * input + sigma) / (1f + feedback * g4))
        var stageInput = filteredInput
        var y1 = 0f
        var y2 = 0f
        var y3 = 0f
        var y4 = 0f
        for (stage in 0..3) {
            val v = (stageInput - z[stage]) * g
            var output = v + z[stage]
            z[stage] = output + v
            if (!output.isFinite() || abs(output) > 16f) {
                output = tanh(if (output.isFinite()) output else 0f)
                z[stage] = output
            }
            when (stage) {
                0 -> y1 = output
                1 -> y2 = output
                2 -> y3 = output
                else -> y4 = output
            }
            stageInput = output
        }
        return when (mode) {
            MoogLadderMode.LOW_PASS_24 -> y4
            MoogLadderMode.LOW_PASS_12 -> y2
            MoogLadderMode.HIGH_PASS_24 -> filteredInput - 4f * y1 + 6f * y2 - 4f * y3 + y4
            MoogLadderMode.BAND_PASS_12 -> 4f * (y2 - 2f * y3 + y4)
            MoogLadderMode.NOTCH -> y4 + filteredInput - 4f * y1 + 6f * y2 - 4f * y3 + y4
        }
    }
}
