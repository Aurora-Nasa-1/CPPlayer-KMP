/*
 * 空间声场、输出路由与声部突出 DSP（平台无关 Kotlin 实现）。
 * 部分算法参考 Halcyon（Apache-2.0）、RawS-Music（https://github.com/QFDY-GZC/RawS-Music，
 * Copyright 2024-2026 RawSMusic Contributors，Apache-2.0）与 Freeverb 拓扑。
 * 改动说明：已针对 CPPlayer-KMP 跨平台 DSP 处理链进行改写与适配。
 */
package cp.player.core.playback.dsp

import cp.player.core.playback.ReverbPreset
import cp.player.core.playback.SpeakerOutputMode
import cp.player.core.playback.StemEmphasisMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private fun degToRad(deg: Float): Float = (deg * (PI / 180.0)).toFloat()

/**
 * 立体声宽度控制（Mid/Side 调制，`1.0` = 原样，`<1` 收窄， `>1` 加宽）。
 */
internal class StereoWidener {
    private var width = 1f

    fun setWidth(width: Float) {
        this.width = width.finiteOr(1f).coerceIn(0f, 2f)
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (channels != 2 || abs(width - 1f) < 1e-4f) return
        for (i in 0 until frames) {
            val l = samples[i * 2]
            val r = samples[i * 2 + 1]
            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f * width
            samples[i * 2] = (mid + side).coerceIn(-1f, 1f)
            samples[i * 2 + 1] = (mid - side).coerceIn(-1f, 1f)
        }
    }
}

/**
 * 单声道折叠输出（仅将立体声混合为 L=R=(L+R)/2，保持电平等响）。
 */
internal class MonoOutput {
    private var enabled = false

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || frames <= 0 || channels < 2) return
        for (frame in 0 until frames) {
            val index = frame * channels
            val left = samples[index].finiteOr(0f)
            val right = samples[index + 1].finiteOr(0f)
            val mono = (left + right) * 0.5f
            samples[index] = mono
            samples[index + 1] = mono
        }
    }
}

/**
 * 左右声道平衡（只衰减对侧声道，绝不额外抬高增益造成削波）。
 */
internal class ChannelBalanceProcessor(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000)
    private val smoothing = (1.0 - exp(-1.0 / (0.015 * rate))).toFloat()
    private var targetBalance = 0f
    private var smoothedBalance = 0f

    fun setBalance(balance: Float) {
        targetBalance = balance.finiteOr(0f).coerceIn(-1f, 1f)
    }

    fun reset() {
        smoothedBalance = targetBalance
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (channels != 2 || (abs(targetBalance) < 1e-4f && abs(smoothedBalance) < 1e-4f)) return
        for (frame in 0 until frames) {
            smoothedBalance += (targetBalance - smoothedBalance) * smoothing
            val leftGain = if (smoothedBalance > 0f) cos((smoothedBalance * PI * 0.5).toFloat()) else 1f
            val rightGain = if (smoothedBalance < 0f) cos((-smoothedBalance * PI * 0.5).toFloat()) else 1f
            val base = frame * 2
            samples[base] *= leftGain
            samples[base + 1] *= rightGain
        }
    }
}

/** Freeverb 阻尼梳状滤波器。 */
private class CombFilter(size: Int) {
    private val buffer = FloatArray(size.coerceAtLeast(1))
    private var index = 0
    private var filterStore = 0f
    var feedback = 0f
    private var damp1 = 0f
    private var damp2 = 1f

    fun setDamp(value: Float) {
        damp1 = value
        damp2 = 1f - value
    }

    fun process(input: Float): Float {
        val output = buffer[index]
        filterStore = output * damp2 + filterStore * damp1
        buffer[index] = input + filterStore * feedback
        if (++index >= buffer.size) index = 0
        return output
    }

    fun mute() {
        buffer.fill(0f)
        filterStore = 0f
    }
}

/** Schroeder 全通扩散滤波器。 */
private class AllpassFilter(size: Int) {
    private val buffer = FloatArray(size.coerceAtLeast(1))
    private var index = 0
    var feedback = 0.5f

    fun process(input: Float): Float {
        val bufOut = buffer[index]
        val output = -input + bufOut
        buffer[index] = input + bufOut * feedback
        if (++index >= buffer.size) index = 0
        return output
    }

    fun mute() {
        buffer.fill(0f)
    }
}

/**
 * 立体声 Freeverb 算法混响，支持 7 档空间预设。
 */
internal class ReverbProcessor(sampleRate: Int, private val channels: Int) {
    private val scale = (sampleRate / 44_100f).coerceAtLeast(0.25f)
    private val combLeft = COMB_TUNINGS.map { CombFilter((it * scale).roundToInt()) }
    private val combRight = COMB_TUNINGS.map { CombFilter(((it + STEREO_SPREAD) * scale).roundToInt()) }
    private val allpassLeft = ALLPASS_TUNINGS.map { AllpassFilter((it * scale).roundToInt()) }
    private val allpassRight = ALLPASS_TUNINGS.map { AllpassFilter(((it + STEREO_SPREAD) * scale).roundToInt()) }

    private var currentPreset = ReverbPreset.OFF
    private var enabled = false
    private var wet1 = 0f
    private var wet2 = 0f
    private var dry = 1f

    init {
        allpassLeft.forEach { it.feedback = 0.5f }
        allpassRight.forEach { it.feedback = 0.5f }
    }

    fun setPreset(preset: ReverbPreset) {
        if (preset == currentPreset) return
        currentPreset = preset
        val params = REVERB_PARAMS[preset]
        if (params == null || params.wet <= 0f) {
            if (enabled) mute()
            enabled = false
            return
        }
        enabled = true
        val roomSize = params.roomSize * ROOM_SCALE + ROOM_OFFSET
        val damp = params.damping * DAMP_SCALE
        combLeft.forEach { it.feedback = roomSize; it.setDamp(damp) }
        combRight.forEach { it.feedback = roomSize; it.setDamp(damp) }
        wet1 = params.wet * (WIDTH / 2f + 0.5f)
        wet2 = params.wet * ((1f - WIDTH) / 2f)
        dry = 1f - params.wet * 0.5f
    }

    fun reset() {
        mute()
    }

    private fun mute() {
        combLeft.forEach { it.mute() }
        combRight.forEach { it.mute() }
        allpassLeft.forEach { it.mute() }
        allpassRight.forEach { it.mute() }
    }

    fun process(samples: FloatArray, frames: Int) {
        if (!enabled) return
        if (channels == 2) processStereo(samples, frames) else processMono(samples, frames)
    }

    private fun processStereo(samples: FloatArray, frames: Int) {
        for (i in 0 until frames) {
            val li = i * 2
            val ri = li + 1
            val inputL = samples[li]
            val inputR = samples[ri]
            val input = (inputL + inputR) * FIXED_GAIN
            var outL = 0f
            var outR = 0f
            for (c in combLeft.indices) {
                outL += combLeft[c].process(input)
                outR += combRight[c].process(input)
            }
            for (a in allpassLeft.indices) {
                outL = allpassLeft[a].process(outL)
                outR = allpassRight[a].process(outR)
            }
            samples[li] = outL * wet1 + outR * wet2 + inputL * dry
            samples[ri] = outR * wet1 + outL * wet2 + inputR * dry
        }
    }

    private fun processMono(samples: FloatArray, frames: Int) {
        for (i in 0 until frames) {
            val inputSample = samples[i]
            val input = inputSample * 2f * FIXED_GAIN
            var out = 0f
            for (c in combLeft.indices) out += combLeft[c].process(input)
            for (a in allpassLeft.indices) out = allpassLeft[a].process(out)
            samples[i] = out * wet1 + inputSample * dry
        }
    }

    private data class Params(val roomSize: Float, val damping: Float, val wet: Float)

    companion object {
        private val COMB_TUNINGS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val ALLPASS_TUNINGS = intArrayOf(556, 441, 341, 225)
        private const val STEREO_SPREAD = 23
        private const val FIXED_GAIN = 0.015f
        private const val ROOM_SCALE = 0.28f
        private const val ROOM_OFFSET = 0.7f
        private const val DAMP_SCALE = 0.4f
        private const val WIDTH = 1f

        private val REVERB_PARAMS = mapOf(
            ReverbPreset.STUDIO to Params(roomSize = 0.30f, damping = 0.65f, wet = 0.12f),
            ReverbPreset.SMALL_ROOM to Params(roomSize = 0.45f, damping = 0.55f, wet = 0.18f),
            ReverbPreset.MEDIUM_ROOM to Params(roomSize = 0.62f, damping = 0.48f, wet = 0.22f),
            ReverbPreset.LARGE_ROOM to Params(roomSize = 0.74f, damping = 0.42f, wet = 0.26f),
            ReverbPreset.HALL to Params(roomSize = 0.86f, damping = 0.30f, wet = 0.30f),
            ReverbPreset.CHURCH to Params(roomSize = 0.92f, damping = 0.24f, wet = 0.34f),
            ReverbPreset.PLATE to Params(roomSize = 0.70f, damping = 0.12f, wet = 0.28f),
        )
    }
}

/**
 * 2D 双耳 360° 环绕效果（Woodworth 球形头模 ILD/ITD/头影/后方去相关）。
 */
internal class Surround360(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000)
    private var enabled = false
    private var intensity = 0.5f
    private var azimuthRadians = 0f
    private var rotationRadiansPerSecond = 0f
    private var gainLeft = 1f
    private var gainRight = 1f
    private var delaySamples = 0f
    private var rearMix = 0f
    private var smoothGainLeft = 1f
    private var smoothGainRight = 1f
    private var smoothDelay = 0f
    private var writeIndex = 0
    private val delayLeft = FloatArray(DELAY_BUFFER_SIZE)
    private val delayRight = FloatArray(DELAY_BUFFER_SIZE)
    private val shadowLeft = OnePoleLowPass(rate)
    private val shadowRight = OnePoleLowPass(rate)
    private val allPassLeft = FirstOrderAllPass(rate, 700f)
    private val allPassRight = FirstOrderAllPass(rate, 1_100f)
    private val smoothing = (1.0 - exp(-1.0 / (0.010 * rate))).toFloat()

    fun setParams(
        enabled: Boolean,
        intensityPercent: Float,
        azimuthDegrees: Float,
        rotationDegreesPerSecond: Float = 0f,
    ) {
        val wasEnabled = this.enabled
        this.enabled = enabled
        intensity = (intensityPercent / 100f).coerceIn(0f, 1f)
        val degrees = ((azimuthDegrees % 360f) + 540f) % 360f - 180f
        azimuthRadians = degToRad(degrees)
        rotationRadiansPerSecond = degToRad(rotationDegreesPerSecond.coerceIn(0f, 360f))
        updateParams()
        if ((!wasEnabled && enabled) || !enabled) reset()
    }

    fun reset() {
        delayLeft.fill(0f)
        delayRight.fill(0f)
        writeIndex = 0
        shadowLeft.reset()
        shadowRight.reset()
        allPassLeft.reset()
        allPassRight.reset()
        smoothGainLeft = gainLeft
        smoothGainRight = gainRight
        smoothDelay = delaySamples
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || channels != 2 || intensity <= 0f) return
        if (rotationRadiansPerSecond != 0f) {
            azimuthRadians = wrapRadians(azimuthRadians + rotationRadiansPerSecond * frames / rate)
            updateParams()
        }
        val a = smoothing
        val b = 1f - a
        var leftGain = smoothGainLeft
        var rightGain = smoothGainRight
        var delay = smoothDelay
        var index = writeIndex
        for (frame in 0 until frames) {
            leftGain = leftGain * b + gainLeft * a
            rightGain = rightGain * b + gainRight * a
            delay = delay * b + delaySamples * a
            val offset = frame * 2
            val inLeft = samples[offset]
            val inRight = samples[offset + 1]
            delayLeft[index] = inLeft
            delayRight[index] = inRight
            val readPosition = index - delay
            val floorPosition = floor(readPosition).toInt()
            val fraction = readPosition - floorPosition
            val read0 = floorPosition and (DELAY_BUFFER_SIZE - 1)
            val read1 = (read0 + 1) and (DELAY_BUFFER_SIZE - 1)
            val delayedLeft = delayLeft[read0] * (1f - fraction) + delayLeft[read1] * fraction
            val delayedRight = delayRight[read0] * (1f - fraction) + delayRight[read1] * fraction
            var outLeft: Float
            var outRight: Float
            if (azimuthRadians > 0f) {
                outLeft = delayedLeft
                outRight = inRight
            } else {
                outLeft = inLeft
                outRight = delayedRight
            }
            outLeft = shadowLeft.process(outLeft * leftGain)
            outRight = shadowRight.process(outRight * rightGain)
            if (rearMix > 0.001f) {
                outLeft = outLeft * (1f - rearMix) + allPassLeft.process(inLeft) * rearMix
                outRight = outRight * (1f - rearMix) + allPassRight.process(inRight) * rearMix
            }
            samples[offset] = outLeft.coerceIn(-1f, 1f)
            samples[offset + 1] = outRight.coerceIn(-1f, 1f)
            index = (index + 1) and (DELAY_BUFFER_SIZE - 1)
        }
        smoothGainLeft = leftGain
        smoothGainRight = rightGain
        smoothDelay = delay
        writeIndex = index
    }

    private fun updateParams() {
        val sine = sin(azimuthRadians)
        val cosine = cos(azimuthRadians)
        val left = 1f - sine * 0.5f * intensity
        val right = 1f + sine * 0.5f * intensity
        val normalization = 1.4142f / sqrt(left * left + right * right)
        gainLeft = left * normalization
        gainRight = right * normalization
        delaySamples = (HEAD_RADIUS / SPEED_OF_SOUND * (azimuthRadians + sine) * intensity)
            .let { abs(it) * rate }
            .coerceAtMost((DELAY_BUFFER_SIZE - 2).toFloat())
        val shadowFrequency = (15_000f - 13_000f * abs(sine) * intensity).coerceAtLeast(1_000f)
        if (sine > 0f) {
            shadowLeft.setCutoff(shadowFrequency)
            shadowRight.setCutoff(20_000f)
        } else {
            shadowLeft.setCutoff(20_000f)
            shadowRight.setCutoff(shadowFrequency)
        }
        rearMix = max(0f, -cosine) * 0.4f * intensity
    }

    private class OnePoleLowPass(private val sampleRate: Int) {
        private var coefficient = 0f
        private var state = 0f

        fun setCutoff(cutoff: Float) {
            coefficient = (1f - exp(-2.0 * PI * cutoff.coerceAtMost(sampleRate * 0.45f) / sampleRate)).toFloat()
        }

        fun process(sample: Float): Float {
            state += coefficient * (sample - state)
            return state
        }

        fun reset() {
            state = 0f
        }
    }

    private class FirstOrderAllPass(sampleRate: Int, frequency: Float) {
        private val coefficient = ((1.0 - tan(PI * frequency / sampleRate)) /
            (1.0 + tan(PI * frequency / sampleRate))).toFloat()
        private var previousInput = 0f
        private var previousOutput = 0f

        fun process(sample: Float): Float {
            val output = -coefficient * sample + previousInput + coefficient * previousOutput
            previousInput = sample
            previousOutput = output
            return output
        }

        fun reset() {
            previousInput = 0f
            previousOutput = 0f
        }
    }

    private fun wrapRadians(value: Float): Float {
        val full = (PI * 2.0).toFloat()
        return ((value + PI.toFloat()) % full + full) % full - PI.toFloat()
    }

    companion object {
        private const val HEAD_RADIUS = 0.0875f
        private const val SPEED_OF_SOUND = 343f
        private const val DELAY_BUFFER_SIZE = 256
    }
}

/**
 * 3D 360° 全景环绕（在 [Surround360] 基础上增加仰角耳廓滤波、早期反射与 FDN 房间声场）。
 */
internal class Panoramic360(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000)
    private val surround = Surround360(rate)
    private val pinnaLeft = BiQuadFilter()
    private val pinnaRight = BiQuadFilter()
    private val reflectionLeft = FloatArray(REFLECTION_BUFFER_SIZE)
    private val reflectionRight = FloatArray(REFLECTION_BUFFER_SIZE)
    private val fdnBuffers = Array(FDN_ORDER) { FloatArray(FDN_BUFFER_SIZE) }
    private val fdnDamping = Array(FDN_ORDER) { BiQuadFilter() }
    private val reflectionDelays = IntArray(REFLECTION_COUNT)
    private val reflectionGainLeft = FloatArray(REFLECTION_COUNT)
    private val reflectionGainRight = FloatArray(REFLECTION_COUNT)
    private val fdnDelays = IntArray(FDN_ORDER)

    private var enabled = false
    private var intensity = 0.5f
    private var azimuthDegrees = 0f
    private var elevationDegrees = 0f
    private var reflectionWriteIndex = 0
    private var fdnWriteIndex = 0
    private var reflectionHpPreviousInput = 0f
    private var reflectionHpPreviousOutput = 0f
    private var fdnHpPreviousInput = 0f
    private var fdnHpPreviousOutput = 0f
    private var reflectionMix = 0f
    private var roomMix = 0f
    private var fdnFeedback = 0.4f
    private var pinnaActive = false

    fun setParams(
        enabled: Boolean,
        intensityPercent: Float,
        azimuthDegrees: Float,
        elevationDegrees: Float,
    ) {
        val wasEnabled = this.enabled
        this.enabled = enabled
        intensity = (intensityPercent / 100f).coerceIn(0f, 1f)
        this.azimuthDegrees = azimuthDegrees.coerceIn(-180f, 180f)
        this.elevationDegrees = elevationDegrees.coerceIn(-90f, 90f)
        updateParameters()
        if ((!wasEnabled && enabled) || !enabled) reset()
    }

    fun reset() {
        surround.reset()
        pinnaLeft.clearState()
        pinnaRight.clearState()
        reflectionLeft.fill(0f)
        reflectionRight.fill(0f)
        fdnBuffers.forEach { it.fill(0f) }
        fdnDamping.forEach { it.clearState() }
        reflectionWriteIndex = 0
        fdnWriteIndex = 0
        reflectionHpPreviousInput = 0f
        reflectionHpPreviousOutput = 0f
        fdnHpPreviousInput = 0f
        fdnHpPreviousOutput = 0f
        updateParameters()
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || channels != 2 || intensity <= 0f) return
        surround.process(samples, frames, channels)
        if (pinnaActive) {
            for (frame in 0 until frames) {
                val offset = frame * 2
                samples[offset] = pinnaLeft.processSample(samples[offset], 0)
                samples[offset + 1] = pinnaRight.processSample(samples[offset + 1], 0)
            }
        }

        var reflectionIndex = reflectionWriteIndex
        var reflectionPrevIn = reflectionHpPreviousInput
        var reflectionPrevOut = reflectionHpPreviousOutput
        for (frame in 0 until frames) {
            val offset = frame * 2
            val dryLeft = samples[offset]
            val dryRight = samples[offset + 1]
            val mono = (dryLeft + dryRight) * 0.5f
            val highPassed = REFLECTION_HP_COEFFICIENT * (reflectionPrevOut + mono - reflectionPrevIn)
            reflectionPrevIn = mono
            reflectionPrevOut = highPassed
            reflectionLeft[reflectionIndex] = highPassed
            reflectionRight[reflectionIndex] = highPassed

            var reflectedLeft = 0f
            var reflectedRight = 0f
            for (r in 0 until REFLECTION_COUNT) {
                val readIndex = (reflectionIndex - reflectionDelays[r]) and REFLECTION_MASK
                reflectedLeft += reflectionLeft[readIndex] * reflectionGainLeft[r]
                reflectedRight += reflectionRight[readIndex] * reflectionGainRight[r]
            }
            samples[offset] = (dryLeft + reflectedLeft * reflectionMix).coerceIn(-1f, 1f)
            samples[offset + 1] = (dryRight + reflectedRight * reflectionMix).coerceIn(-1f, 1f)
            reflectionIndex = (reflectionIndex + 1) and REFLECTION_MASK
        }
        reflectionWriteIndex = reflectionIndex
        reflectionHpPreviousInput = reflectionPrevIn
        reflectionHpPreviousOutput = reflectionPrevOut

        if (roomMix <= 0.001f) return
        var fdnIndex = fdnWriteIndex
        var fdnPrevIn = fdnHpPreviousInput
        var fdnPrevOut = fdnHpPreviousOutput
        for (frame in 0 until frames) {
            val offset = frame * 2
            val input = (samples[offset] + samples[offset + 1]) * 0.5f
            val highPassed = FDN_HP_COEFFICIENT * (fdnPrevOut + input - fdnPrevIn)
            fdnPrevIn = input
            fdnPrevOut = highPassed

            val d0 = fdnDamping[0].processSample(fdnBuffers[0][(fdnIndex - fdnDelays[0]) and FDN_MASK], 0)
            val d1 = fdnDamping[1].processSample(fdnBuffers[1][(fdnIndex - fdnDelays[1]) and FDN_MASK], 0)
            val d2 = fdnDamping[2].processSample(fdnBuffers[2][(fdnIndex - fdnDelays[2]) and FDN_MASK], 0)
            val d3 = fdnDamping[3].processSample(fdnBuffers[3][(fdnIndex - fdnDelays[3]) and FDN_MASK], 0)
            val fb = fdnFeedback * 0.5f
            fdnBuffers[0][fdnIndex] = highPassed + (d0 + d1 + d2 + d3) * fb
            fdnBuffers[1][fdnIndex] = highPassed + (d0 - d1 + d2 - d3) * fb
            fdnBuffers[2][fdnIndex] = highPassed + (d0 + d1 - d2 - d3) * fb
            fdnBuffers[3][fdnIndex] = highPassed + (d0 - d1 - d2 + d3) * fb

            val wetLeft = (d0 + d1 - d2 - d3) * 0.25f
            val wetRight = (d0 - d1 + d2 - d3) * 0.25f
            samples[offset] = (samples[offset] * (1f - roomMix) + wetLeft * roomMix).coerceIn(-1f, 1f)
            samples[offset + 1] = (samples[offset + 1] * (1f - roomMix) + wetRight * roomMix).coerceIn(-1f, 1f)
            fdnIndex = (fdnIndex + 1) and FDN_MASK
        }
        fdnWriteIndex = fdnIndex
        fdnHpPreviousInput = fdnPrevIn
        fdnHpPreviousOutput = fdnPrevOut
    }

    private fun updateParameters() {
        surround.setParams(enabled, intensity * 100f, azimuthDegrees, 0f)
        val azimuthRad = degToRad(azimuthDegrees)
        val elevationRad = degToRad(elevationDegrees)
        val pinnaEffect = sin(elevationRad)
        val azimuthOffset = sin(azimuthRad) * 0.3f
        val pinnaGainLeft = pinnaEffect * (1f + azimuthOffset) * 6f * intensity
        val pinnaGainRight = pinnaEffect * (1f - azimuthOffset) * 6f * intensity
        pinnaLeft.setHighShelf(rate.toFloat(), PINNA_FREQUENCY_HZ, pinnaGainLeft)
        pinnaRight.setHighShelf(rate.toFloat(), PINNA_FREQUENCY_HZ, pinnaGainRight)
        pinnaActive = abs(pinnaGainLeft) > 0.1f || abs(pinnaGainRight) > 0.1f

        val basePanLeft = floatArrayOf(0.3f, 0.7f, 0.3f, 0.7f, 0.3f, 0.7f)
        val reflectionGain = floatArrayOf(0.35f, 0.35f, 0.30f, 0.30f, 0.20f, 0.20f)
        val reflectionDelayMs = floatArrayOf(5.8f, 6.2f, 8.3f, 8.7f, 12.1f, 12.5f)
        val cosine = cos(azimuthRad)
        val sine = sin(azimuthRad)
        for (r in 0 until REFLECTION_COUNT) {
            reflectionDelays[r] = (reflectionDelayMs[r] * 0.001f * rate)
                .toInt().coerceIn(1, REFLECTION_BUFFER_SIZE - 1)
            val baseLeft = basePanLeft[r]
            val baseRight = 1f - baseLeft
            val left = (baseLeft * (1f + cosine * 0.3f) - baseRight * sine * 0.2f).coerceIn(0f, 1f)
            val right = (baseRight * (1f - cosine * 0.3f) + baseLeft * sine * 0.2f).coerceIn(0f, 1f)
            reflectionGainLeft[r] = reflectionGain[r] * left
            reflectionGainRight[r] = reflectionGain[r] * right
        }
        reflectionMix = intensity * 0.42f

        val primes = intArrayOf(113, 163, 223, 311)
        val baseTimeMs = 30f + intensity * 50f
        val dampingFrequency = 4_000f + (1f - 0.4f) * 12_000f
        for (line in 0 until FDN_ORDER) {
            fdnDelays[line] = (baseTimeMs * 0.001f * rate * primes[line] / primes[0])
                .toInt().coerceIn(1, FDN_BUFFER_SIZE - 1)
            fdnDamping[line].setLowPass(rate.toFloat(), dampingFrequency)
        }
        fdnFeedback = 0.4f + intensity * 0.22f
        roomMix = intensity * 0.12f
    }

    private companion object {
        const val REFLECTION_COUNT = 6
        const val REFLECTION_BUFFER_SIZE = 4_096
        const val REFLECTION_MASK = REFLECTION_BUFFER_SIZE - 1
        const val FDN_ORDER = 4
        const val FDN_BUFFER_SIZE = 8_192
        const val FDN_MASK = FDN_BUFFER_SIZE - 1
        const val PINNA_FREQUENCY_HZ = 8_000f
        const val REFLECTION_HP_COEFFICIENT = 0.995f
        const val FDN_HP_COEFFICIENT = 0.995f
    }
}

/**
 * 耳机互馈（Crossfeed：带通对侧串音，减轻耳机的头中效应）。
 */
internal class Crossfeed(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private val highPass = BiQuadFilter()
    private val lowPass = BiQuadFilter()
    private var enabled = false
    private var lowCutHz = 300f
    private var highCutHz = 2_000f
    private var gain = 10f.pow(-6f / 20f)

    init {
        highPass.setHighPass(rate, lowCutHz)
        lowPass.setLowPass(rate, highCutHz)
    }

    fun setParams(enabled: Boolean, lowCutHz: Float, highCutHz: Float, attenuationDb: Float) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        val nextLow = lowCutHz.coerceIn(50f, 1_000f)
        val nextHigh = highCutHz.coerceIn(500f, 8_000f).coerceAtLeast(nextLow + 100f)
        if (nextLow != this.lowCutHz || nextHigh != this.highCutHz) {
            this.lowCutHz = nextLow
            this.highCutHz = nextHigh
            highPass.setHighPass(rate, nextLow)
            lowPass.setLowPass(rate, nextHigh)
        }
        gain = 10f.pow(-attenuationDb.coerceIn(0f, 15f) / 20f)
        if (enabling || !enabled) reset()
    }

    fun reset() {
        highPass.clearState()
        lowPass.clearState()
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || channels != 2) return
        for (frame in 0 until frames) {
            val offset = frame * 2
            val left = samples[offset]
            val right = samples[offset + 1]
            val leftCross = lowPass.processSample(highPass.processSample(left, 0), 0)
            val rightCross = lowPass.processSample(highPass.processSample(right, 1), 1)
            samples[offset] = left + rightCross * gain
            samples[offset + 1] = right + leftCross * gain
        }
    }
}

/**
 * 低频居中（Mono Bass：收拢分频点以下低频的左右相位差，保持中高频宽度）。
 */
internal class MonoBass(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private val lowPass = BiQuadFilter()
    private var enabled = false
    private var amount = 1f
    private var crossoverHz = 120f

    init {
        lowPass.setLowPass(rate, crossoverHz)
    }

    fun setParams(enabled: Boolean, crossoverHz: Float, amountPercent: Float) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        val nextCrossover = crossoverHz.coerceIn(60f, 300f)
        if (nextCrossover != this.crossoverHz) {
            this.crossoverHz = nextCrossover
            lowPass.setLowPass(rate, nextCrossover)
        }
        amount = (amountPercent / 100f).coerceIn(0f, 1f)
        if (enabling || !enabled) reset()
    }

    fun reset() {
        lowPass.clearState()
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || amount <= 0f || channels != 2) return
        for (frame in 0 until frames) {
            val offset = frame * 2
            val left = samples[offset]
            val right = samples[offset + 1]
            val lowLeft = lowPass.processSample(left, 0)
            val lowRight = lowPass.processSample(right, 1)
            val sharedLow = (lowLeft + lowRight) * 0.5f
            samples[offset] = left + (sharedLow - lowLeft) * amount
            samples[offset + 1] = right + (sharedLow - lowRight) * amount
        }
    }
}

/**
 * 扬声器外放增强（弹性 / 澎湃 / 宽广三模式）。
 */
internal class SpeakerOutput(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private val bodyLow = BiQuadFilter()
    private val bodyHigh = BiQuadFilter()
    private val presence = BiQuadFilter()
    private val lowPass = BiQuadFilter()
    private var enabled = false
    private var mode = SpeakerOutputMode.ELASTICITY
    private var strength = 0.82f
    private var envelope = 0f
    private var bodyEnvelope = 0f
    private val attack = (1.0 - exp(-1.0 / (0.008 * rate))).toFloat()
    private val release = (1.0 - exp(-1.0 / (0.090 * rate))).toFloat()
    private val bodyAttack = (1.0 - exp(-1.0 / (0.025 * rate))).toFloat()
    private val bodyRelease = (1.0 - exp(-1.0 / (0.180 * rate))).toFloat()

    init {
        configureFilters()
    }

    fun setParams(enabled: Boolean, mode: SpeakerOutputMode, strengthPercent: Float) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        this.mode = mode
        this.strength = (strengthPercent / 100f).coerceIn(0f, 1f)
        if (enabling || !enabled) reset()
    }

    fun reset() {
        envelope = 0f
        bodyEnvelope = 0f
        bodyLow.clearState()
        bodyHigh.clearState()
        presence.clearState()
        lowPass.clearState()
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || strength <= 0f || channels !in 1..2) return
        when (mode) {
            SpeakerOutputMode.ELASTICITY -> processElasticity(samples, frames, channels)
            SpeakerOutputMode.POWERFUL -> processPowerful(samples, frames, channels)
            SpeakerOutputMode.WIDE -> processWide(samples, frames)
        }
    }

    private fun processElasticity(samples: FloatArray, frames: Int, channels: Int) {
        for (frame in 0 until frames) {
            val offset = frame * channels
            val bandLeft = bodyHigh.processSample(bodyLow.processSample(samples[offset], 0), 0)
            var peak = abs(bandLeft)
            val bandRight = if (channels == 2) {
                bodyHigh.processSample(bodyLow.processSample(samples[offset + 1], 1), 1)
                    .also { peak = max(peak, abs(it)) }
            } else {
                0f
            }
            val coefficient = if (peak > envelope) attack else release
            envelope += (peak - envelope) * coefficient
            val transient = ((peak - envelope).coerceAtLeast(0f) / (peak + 1e-4f)).coerceIn(0f, 1f)
            val gain = 10f.pow((4.2f * strength * transient) / 20f)
            samples[offset] = (samples[offset] + bandLeft * (gain - 1f)).coerceIn(-0.98f, 0.98f)
            if (channels == 2) {
                samples[offset + 1] = (samples[offset + 1] + bandRight * (gain - 1f)).coerceIn(-0.98f, 0.98f)
            }
        }
    }

    private fun processPowerful(samples: FloatArray, frames: Int, channels: Int) {
        for (frame in 0 until frames) {
            var body = 0f
            for (ch in 0 until channels) {
                val input = samples[frame * channels + ch]
                body += bodyHigh.processSample(bodyLow.processSample(input, ch), ch)
            }
            body /= channels
            val magnitude = abs(body)
            val coefficient = if (magnitude > bodyEnvelope) bodyAttack else bodyRelease
            bodyEnvelope += (magnitude - bodyEnvelope) * coefficient
            val bodyGain = 10f.pow((4f * strength * (1f - bodyEnvelope).coerceIn(0.25f, 1f)) / 20f)
            for (ch in 0 until channels) {
                val index = frame * channels + ch
                val dry = samples[index]
                val harmonic = (body * body * body) * (0.18f * strength)
                val upper = presence.processSample(dry, ch) * (0.10f * strength)
                samples[index] = (dry + body * (bodyGain - 1f) + harmonic + upper).coerceIn(-0.98f, 0.98f)
            }
        }
    }

    private fun processWide(samples: FloatArray, frames: Int) {
        for (frame in 0 until frames) {
            val offset = frame * 2
            val left = samples[offset]
            val right = samples[offset + 1]
            val lowLeft = lowPass.processSample(left, 0)
            val lowRight = lowPass.processSample(right, 1)
            val mid = (left + right) * 0.5f
            val side = (left - right) * 0.5f
            val lowSide = (lowLeft - lowRight) * 0.5f
            val highSide = side - lowSide
            val expandedSide = highSide * (1f + 0.55f * strength) + lowSide * (1f - 0.55f * strength)
            samples[offset] = (mid + expandedSide).coerceIn(-0.98f, 0.98f)
            samples[offset + 1] = (mid - expandedSide).coerceIn(-0.98f, 0.98f)
        }
    }

    private fun configureFilters() {
        bodyLow.setHighPass(rate, 85f)
        bodyHigh.setLowPass(rate, 1_350f)
        presence.setHighPass(rate, 2_800f)
        lowPass.setLowPass(rate, 760f)
    }
}

/**
 * 实时人声 / 伴奏声部突出（基于 Mid/Side 相干性与分频估计，无模型零延迟）。
 */
internal class RealtimeStemEmphasis(sampleRate: Int) {
    private val rate = maxOf(sampleRate, 8_000)
    private val lowCoefficient = onePoleCoefficient(180f, rate)
    private val presenceCoefficient = onePoleCoefficient(7_200f, rate)
    private val wetCoefficient = smoothingCoefficient(28f, rate)
    private val modeCoefficient = smoothingCoefficient(45f, rate)
    private val confidenceAttack = smoothingCoefficient(8f, rate)
    private val confidenceRelease = smoothingCoefficient(65f, rate)

    private var enabled = false
    private var mode = StemEmphasisMode.VOCALS
    private var strength = 1f
    private var wet = 0f
    private var modeMix = 0f
    private var centerConfidence = 0f
    private var lowMid = 0f
    private var presenceMid = 0f

    fun setParams(enabled: Boolean, mode: StemEmphasisMode, strengthPercent: Float) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        this.mode = mode
        this.strength = (strengthPercent / 100f).coerceIn(0f, 1f)
        if (enabling) reset()
    }

    fun isActive(): Boolean = enabled || wet > 0.0001f

    fun reset() {
        wet = 0f
        modeMix = if (mode == StemEmphasisMode.INSTRUMENTAL) 1f else 0f
        centerConfidence = 0f
        lowMid = 0f
        presenceMid = 0f
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!isActive() || frames <= 0 || channels < 2) return
        val wetTarget = if (enabled) strength else 0f
        val modeTarget = if (mode == StemEmphasisMode.INSTRUMENTAL) 1f else 0f
        for (frame in 0 until frames) {
            val offset = frame * channels
            val left = samples[offset].finiteOr(0f)
            val right = samples[offset + 1].finiteOr(0f)
            val mid = 0.5f * (left + right)
            val side = 0.5f * (left - right)

            lowMid += lowCoefficient * (mid - lowMid)
            presenceMid += presenceCoefficient * (mid - presenceMid)

            val midEnergy = abs(mid)
            val sideEnergy = abs(side)
            val rawConfidence = ((midEnergy - sideEnergy * 0.72f) / (midEnergy + sideEnergy + 1e-6f))
                .coerceIn(0f, 1f)
            val confidenceCoefficient = if (rawConfidence > centerConfidence) confidenceAttack else confidenceRelease
            centerConfidence += confidenceCoefficient * (rawConfidence - centerConfidence)

            val vocalBand = presenceMid - lowMid
            val upperAir = mid - presenceMid
            val centerWeight = 0.18f + 0.82f * centerConfidence

            val vocalCenter = vocalBand * centerWeight +
                lowMid * (0.30f + 0.25f * centerConfidence) +
                upperAir * (0.12f + 0.30f * centerConfidence)
            val vocalSide = side * (0.035f + 0.10f * (1f - centerConfidence))
            val vocalLeft = vocalCenter + vocalSide
            val vocalRight = vocalCenter - vocalSide

            val removableCenter = vocalBand * (0.18f + 0.80f * centerConfidence) +
                upperAir * (0.08f + 0.38f * centerConfidence)
            val instrumentalLeft = left - removableCenter
            val instrumentalRight = right - removableCenter

            wet += wetCoefficient * (wetTarget - wet)
            modeMix += modeCoefficient * (modeTarget - modeMix)

            val targetLeft = vocalLeft + (instrumentalLeft - vocalLeft) * modeMix
            val targetRight = vocalRight + (instrumentalRight - vocalRight) * modeMix
            samples[offset] = left + (targetLeft - left) * wet
            samples[offset + 1] = right + (targetRight - right) * wet
        }
    }

    private companion object {
        fun onePoleCoefficient(cutoffHz: Float, sampleRate: Int): Float {
            val safeRate = maxOf(sampleRate, 8_000).toFloat()
            val safeCutoff = cutoffHz.coerceIn(10f, safeRate * 0.45f)
            return 1f - exp(-2.0 * PI * safeCutoff / safeRate).toFloat()
        }

        fun smoothingCoefficient(milliseconds: Float, sampleRate: Int): Float {
            val samples = maxOf(1f, milliseconds * 0.001f * maxOf(sampleRate, 8_000))
            return 1f - exp(-1.0 / samples).toFloat()
        }
    }
}
