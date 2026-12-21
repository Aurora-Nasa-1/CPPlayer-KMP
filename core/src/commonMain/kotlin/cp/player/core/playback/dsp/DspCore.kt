/*
 * 核心软件 DSP 滤波器与动态处理组件（平台无关 Kotlin 实现）。
 * 部分算法参考 Halcyon（Apache-2.0）及 RawS-Music（https://github.com/QFDY-GZC/RawS-Music，
 * Copyright 2024-2026 RawSMusic Contributors，Apache-2.0）。
 * 改动说明：已针对 CPPlayer-KMP 跨平台 DSP 处理链进行改写与适配。
 */
package cp.player.core.playback.dsp

import cp.player.core.playback.EqFilterType
import cp.player.core.playback.EqualizerConfig
import cp.player.core.playback.FlickPeqMapper
import cp.player.core.playback.ToneConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal fun Float.finiteOr(default: Float): Float = if (isFinite()) this else default

/**
 * 立体声（1..2 声道）二阶 IIR 双二阶滤波器（RBJ Audio EQ Cookbook 公式）。
 *
 * 系数计算使用 Double 精度以保证低频高 Q 下的数值稳定性，状态数组按通道隔离。
 */
internal class BiQuadFilter {

    private var b0 = 1.0f
    private var b1 = 0.0f
    private var b2 = 0.0f
    private var a1 = 0.0f
    private var a2 = 0.0f

    private val state = Array(2) { FloatArray(4) }

    fun reset() {
        b0 = 1.0f
        b1 = 0.0f
        b2 = 0.0f
        a1 = 0.0f
        a2 = 0.0f
        state.forEach { it.fill(0.0f) }
    }

    fun clearState() {
        state.forEach { it.fill(0.0f) }
    }

    fun setPeakEQ(sampleRate: Float, frequency: Float, q: Float, gainDb: Float) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = (2.0 * PI * frequency.coerceIn(10f, sampleRate * 0.45f) / sampleRate).coerceIn(1e-8, 3.0013)
        val sinW0 = sin(w0)
        val cosW0 = cos(w0)
        val alpha = sinW0 / (2.0 * q.coerceAtLeast(1e-4f).toDouble())
        setCoeffs(
            b0d = 1.0 + alpha * a,
            b1d = -2.0 * cosW0,
            b2d = 1.0 - alpha * a,
            a0d = 1.0 + alpha / a,
            a1d = -2.0 * cosW0,
            a2d = 1.0 - alpha / a,
        )
    }

    fun setLowShelf(sampleRate: Float, frequency: Float, gainDb: Float, q: Float = 0.707f) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = (2.0 * PI * frequency.coerceIn(10f, sampleRate * 0.45f) / sampleRate).coerceIn(1e-8, 3.0013)
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q.coerceAtLeast(1e-4f).toDouble())
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        setCoeffs(
            b0d = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha),
            b1d = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0),
            b2d = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha),
            a0d = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha,
            a1d = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0),
            a2d = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha,
        )
    }

    fun setHighShelf(sampleRate: Float, frequency: Float, gainDb: Float, q: Float = 0.707f) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = (2.0 * PI * frequency.coerceIn(10f, sampleRate * 0.45f) / sampleRate).coerceIn(1e-8, 3.0013)
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q.coerceAtLeast(1e-4f).toDouble())
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        setCoeffs(
            b0d = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha),
            b1d = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0),
            b2d = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha),
            a0d = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha,
            a1d = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0),
            a2d = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha,
        )
    }

    fun setLowPass(sampleRate: Float, frequency: Float, q: Float = 0.707f) {
        val w0 = (2.0 * PI * frequency.coerceIn(10f, sampleRate * 0.45f) / sampleRate).coerceIn(1e-8, 3.0013)
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(1e-4f).toDouble())
        val b0d = (1.0 - cosW0) / 2.0
        setCoeffs(
            b0d = b0d,
            b1d = 1.0 - cosW0,
            b2d = b0d,
            a0d = 1.0 + alpha,
            a1d = -2.0 * cosW0,
            a2d = 1.0 - alpha,
        )
    }

    fun setHighPass(sampleRate: Float, frequency: Float, q: Float = 0.707f) {
        val w0 = (2.0 * PI * frequency.coerceIn(10f, sampleRate * 0.45f) / sampleRate).coerceIn(1e-8, 3.0013)
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(1e-4f).toDouble())
        val b0d = (1.0 + cosW0) / 2.0
        setCoeffs(
            b0d = b0d,
            b1d = -(1.0 + cosW0),
            b2d = b0d,
            a0d = 1.0 + alpha,
            a1d = -2.0 * cosW0,
            a2d = 1.0 - alpha,
        )
    }

    fun setNotch(sampleRate: Float, frequency: Float, q: Float = 1.0f) {
        val w0 = (2.0 * PI * frequency.coerceIn(10f, sampleRate * 0.45f) / sampleRate).coerceIn(1e-8, 3.0013)
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(1e-4f).toDouble())
        setCoeffs(
            b0d = 1.0,
            b1d = -2.0 * cosW0,
            b2d = 1.0,
            a0d = 1.0 + alpha,
            a1d = -2.0 * cosW0,
            a2d = 1.0 - alpha,
        )
    }

    private fun setCoeffs(b0d: Double, b1d: Double, b2d: Double, a0d: Double, a1d: Double, a2d: Double) {
        b0 = (b0d / a0d).toFloat()
        b1 = (b1d / a0d).toFloat()
        b2 = (b2d / a0d).toFloat()
        a1 = (a1d / a0d).toFloat()
        a2 = (a2d / a0d).toFloat()
    }

    fun processSample(input: Float, channel: Int): Float {
        val safe = input.finiteOr(0f)
        val s = state[channel]
        val output = b0 * safe + b1 * s[0] + b2 * s[1] - a1 * s[2] - a2 * s[3]
        if (!output.isFinite()) {
            s.fill(0f)
            return 0f
        }
        s[1] = s[0]
        s[0] = safe
        s[3] = s[2]
        s[2] = output
        return output
    }
}

/**
 * 1..30 段参数均衡器（支持 Peak / LowShelf / HighShelf / LowPass / HighPass / Notch 与显式 Q）。
 */
internal class PeqProcessor(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private val filters = Array(EqualizerConfig.MAX_BAND_COUNT) { BiQuadFilter() }
    private var activeCount = 0
    private var lastSignature = ""

    fun setPlan(plan: FlickPeqMapper.PeqPlan) {
        val sig = plan.signature()
        if (sig == lastSignature) return
        lastSignature = sig
        if (!plan.active) {
            activeCount = 0
            filters.forEach { it.clearState() }
            return
        }
        val count = minOf(plan.freqsHz.size, EqualizerConfig.MAX_BAND_COUNT)
        activeCount = count
        for (i in 0 until count) {
            val freq = plan.freqsHz[i]
            val gain = plan.gainsDb[i]
            val q = plan.qs[i]
            val type = EqFilterType.fromEngineCode(plan.types.getOrElse(i) { 0 }) ?: EqFilterType.PEAKING
            val f = filters[i]
            when (type) {
                EqFilterType.PEAKING -> f.setPeakEQ(rate, freq, q, gain)
                EqFilterType.LOW_SHELF -> f.setLowShelf(rate, freq, gain, q)
                EqFilterType.HIGH_SHELF -> f.setHighShelf(rate, freq, gain, q)
                EqFilterType.LOW_PASS -> f.setLowPass(rate, freq, q)
                EqFilterType.HIGH_PASS -> f.setHighPass(rate, freq, q)
                EqFilterType.NOTCH -> f.setNotch(rate, freq, q)
            }
        }
    }

    fun reset() {
        filters.forEach { it.clearState() }
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (activeCount <= 0 || channels !in 1..2) return
        for (frame in 0 until frames) {
            val offset = frame * channels
            for (ch in 0 until channels) {
                var sample = samples[offset + ch]
                for (b in 0 until activeCount) {
                    sample = filters[b].processSample(sample, ch)
                }
                samples[offset + ch] = sample
            }
        }
    }
}

/**
 * 低音（100 Hz 低架）+ 高音（10 kHz 高架）音色调节。
 */
internal class ShelfEqualizer(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private val bass = BiQuadFilter()
    private val treble = BiQuadFilter()
    private var bassGainDb = 0f
    private var trebleGainDb = 0f

    fun setParams(bassDb: Float, trebleDb: Float) {
        val nextBass = bassDb.finiteOr(0f).coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB)
        val nextTreble = trebleDb.finiteOr(0f).coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB)
        if (nextBass == bassGainDb && nextTreble == trebleGainDb) return
        bassGainDb = nextBass
        trebleGainDb = nextTreble
        bass.setLowShelf(rate, ToneConfig.BASS_FREQ_HZ, nextBass, ToneConfig.SHELF_Q)
        treble.setHighShelf(rate, ToneConfig.TREBLE_FREQ_HZ, nextTreble, ToneConfig.SHELF_Q)
    }

    fun reset() {
        bass.clearState()
        treble.clearState()
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        val doBass = abs(bassGainDb) > ToneConfig.AUDIBLE_THRESHOLD_DB
        val doTreble = abs(trebleGainDb) > ToneConfig.AUDIBLE_THRESHOLD_DB
        if ((!doBass && !doTreble) || channels !in 1..2) return
        for (frame in 0 until frames) {
            val offset = frame * channels
            for (ch in 0 until channels) {
                var s = samples[offset + ch]
                if (doBass) s = bass.processSample(s, ch)
                if (doTreble) s = treble.processSample(s, ch)
                samples[offset + ch] = s
            }
        }
    }
}

/**
 * 前馈峰值压缩器（双声道联动包络）。
 */
internal class DynamicsCompressor(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toDouble()
    private var enabled = false
    private var thresholdDb = -18f
    private var ratio = 2f
    private var attackMs = 12f
    private var releaseMs = 140f
    private var makeupLin = 1f
    private var attackCoeff = coeff(12f)
    private var releaseCoeff = coeff(140f)
    private var envelope = 0f

    fun setParams(
        enabled: Boolean,
        thresholdDb: Float,
        ratio: Float,
        attackMs: Float,
        releaseMs: Float,
        makeupGainDb: Float,
    ) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        this.thresholdDb = thresholdDb.coerceIn(-36f, 0f)
        this.ratio = ratio.coerceIn(1f, 20f)
        if (attackMs != this.attackMs) {
            this.attackMs = attackMs.coerceIn(1f, 100f)
            attackCoeff = coeff(this.attackMs)
        }
        if (releaseMs != this.releaseMs) {
            this.releaseMs = releaseMs.coerceIn(20f, 500f)
            releaseCoeff = coeff(this.releaseMs)
        }
        this.makeupLin = 10f.pow(makeupGainDb.coerceIn(-12f, 24f) / 20f)
        if (enabling || !enabled) reset()
    }

    fun reset() {
        envelope = 0f
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || channels <= 0) return
        val log10e = ln(10f)
        for (frame in 0 until frames) {
            val base = frame * channels
            var peak = 0f
            for (ch in 0 until channels) {
                peak = max(peak, abs(samples[base + ch].finiteOr(0f)))
            }
            val c = if (peak > envelope) attackCoeff else releaseCoeff
            envelope = c * envelope + (1f - c) * peak
            var gain = 1f
            if (envelope > 1e-6f) {
                val envDb = 20f * ln(envelope) / log10e
                if (envDb > thresholdDb) {
                    val overDb = envDb - thresholdDb
                    val reduceDb = overDb - overDb / ratio
                    gain = 10f.pow(-reduceDb / 20f)
                }
            }
            val total = gain * makeupLin
            for (ch in 0 until channels) {
                samples[base + ch] = samples[base + ch].finiteOr(0f) * total
            }
        }
    }

    private fun coeff(ms: Float): Float =
        exp(-1.0 / ((ms * 0.001) * rate)).toFloat()
}

/**
 * 链末安全峰值限幅器（双声道联动平滑增益衰减）。
 */
internal class PeakLimiter(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toDouble()
    private var enabled = false
    private var ceilingLin = 10f.pow(-0.8f / 20f)
    private var releaseMs = 80f
    private val attack = (1.0 - exp(-1.0 / (0.0015 * rate))).toFloat()
    private var release = (1.0 - exp(-1.0 / (0.080 * rate))).toFloat()
    private var currentGain = 1f
    private var targetGain = 1f

    fun setParams(enabled: Boolean, ceilingDb: Float, releaseMs: Float) {
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        ceilingLin = 10f.pow(ceilingDb.coerceIn(-12f, 0f) / 20f).coerceIn(0.05f, 0.995f)
        val clampedRelease = releaseMs.coerceIn(20f, 300f)
        if (clampedRelease != this.releaseMs) {
            this.releaseMs = clampedRelease
            release = (1.0 - exp(-1.0 / (clampedRelease * 0.001 * rate))).toFloat()
        }
        if (enabling || !enabled) reset()
    }

    fun reset() {
        currentGain = 1f
        targetGain = 1f
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || channels <= 0) return
        for (frame in 0 until frames) {
            val base = frame * channels
            var peak = 0f
            for (ch in 0 until channels) {
                peak = max(peak, abs(samples[base + ch].finiteOr(0f)))
            }
            targetGain = if (peak > ceilingLin) {
                minOf(targetGain, ceilingLin / peak.coerceAtLeast(1e-6f))
            } else {
                (targetGain + release).coerceAtMost(1f)
            }
            currentGain += (targetGain - currentGain) * if (targetGain < currentGain) attack else release
            for (ch in 0 until channels) {
                samples[base + ch] = (samples[base + ch].finiteOr(0f) * currentGain).coerceIn(-1f, 1f)
            }
        }
    }
}
