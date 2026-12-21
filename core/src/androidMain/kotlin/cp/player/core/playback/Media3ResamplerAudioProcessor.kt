package cp.player.core.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Android Media3 / ExoPlayer 通用高质量实时重采样处理器。
 *
 * 支持多种可选算法，在 PCM 域（16-bit / 32-bit Float，1~2 声道）内运行：
 * - [FlickEngineSettings.RESAMPLER_ALGO_AUTO] / [FlickEngineSettings.RESAMPLER_ALGO_R8BRAIN] /
 *   [FlickEngineSettings.RESAMPLER_ALGO_SINC_HQ]：64-tap Blackman-Harris 加窗 Sinc 多相抗混叠滤波器；
 * - [FlickEngineSettings.RESAMPLER_ALGO_RUBATO_SEPTIC]：Lanczos-3（6-tap）；
 * - [FlickEngineSettings.RESAMPLER_ALGO_CUBIC]：Cubic Hermite / Catmull-Rom（4-tap）；
 * - [FlickEngineSettings.RESAMPLER_ALGO_LINEAR]：线性插值（2-tap，超低开销）。
 *
 * 当 `targetSampleRate == 0` 或与输入采样率相同时，[configure] 返回 [AudioProcessor.AudioFormat.NOT_SET]
 * 实现零开销直通。
 */
@UnstableApi
internal class Media3ResamplerAudioProcessor : AudioProcessor {

    data class Config(
        val targetSampleRate: Int = FlickEngineSettings.DEFAULT_RESAMPLER_TARGET_RATE,
        val algorithm: Int = FlickEngineSettings.DEFAULT_RESAMPLER_ALGORITHM,
    )

    private val configRef = AtomicReference(
        Config(
            targetSampleRate = FlickEngineToggles.resamplerTargetRate,
            algorithm = FlickEngineToggles.resamplerAlgorithm,
        ),
    )

    private var pendingInputFormat = AudioProcessor.AudioFormat.NOT_SET
    private var pendingOutputFormat = AudioProcessor.AudioFormat.NOT_SET
    private var activeInputFormat = AudioProcessor.AudioFormat.NOT_SET
    private var activeOutputFormat = AudioProcessor.AudioFormat.NOT_SET

    private var kernel: PolyphaseKernel? = null
    private var inputHistory = FloatArray(0) // interleaved frames kept across queueInput calls
    private var historyFrames = 0
    private var phase = 0.0 // fractional read cursor relative to start of inputHistory

    private var activeAlgorithm = FlickEngineSettings.DEFAULT_RESAMPLER_ALGORITHM
    private var ratioStep = 1.0 // input frames advanced per output frame

    private var reusableOutputBuffer: ByteBuffer? = null
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false

    fun setConfig(targetSampleRate: Int, algorithm: Int) {
        configRef.set(Config(targetSampleRate = targetSampleRate, algorithm = algorithm))
    }

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val cfg = configRef.get()
        val targetRate = cfg.targetSampleRate
        val supportedEncoding = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supportedEncoding ||
            inputAudioFormat.channelCount !in 1..2 ||
            targetRate <= 0 ||
            targetRate == inputAudioFormat.sampleRate
        ) {
            pendingInputFormat = AudioProcessor.AudioFormat.NOT_SET
            pendingOutputFormat = AudioProcessor.AudioFormat.NOT_SET
            return AudioProcessor.AudioFormat.NOT_SET
        }

        val outFormat = AudioProcessor.AudioFormat(
            targetRate,
            inputAudioFormat.channelCount,
            inputAudioFormat.encoding,
        )
        pendingInputFormat = inputAudioFormat
        pendingOutputFormat = outFormat
        return outFormat
    }

    override fun isActive(): Boolean = pendingOutputFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val inFmt = activeInputFormat
        val outFmt = activeOutputFormat
        if (inFmt == AudioProcessor.AudioFormat.NOT_SET || outFmt == AudioProcessor.AudioFormat.NOT_SET) {
            return
        }

        // Allow hot-switching algorithm without forcing track reload
        val desiredAlgo = configRef.get().algorithm
        if (desiredAlgo != activeAlgorithm) {
            activeAlgorithm = desiredAlgo
            rebuildKernel(inFmt.sampleRate, outFmt.sampleRate, desiredAlgo)
        }

        val channels = inFmt.channelCount
        val isFloat = inFmt.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val sampleCount = remaining / bytesPerSample
        val newFrames = sampleCount / channels
        if (newFrames <= 0) return

        appendInputSamples(inputBuffer, newFrames, channels, isFloat)
        inputBuffer.position(inputBuffer.limit())
        processAvailable(endOfStream = false)
    }

    override fun queueEndOfStream() {
        inputEnded = true
        if (activeOutputFormat != AudioProcessor.AudioFormat.NOT_SET) {
            processAvailable(endOfStream = true)
        }
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER

    @Suppress("OVERRIDE_DEPRECATION")
    override fun flush() {
        activeInputFormat = pendingInputFormat
        activeOutputFormat = pendingOutputFormat
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        historyFrames = 0
        phase = 0.0

        val inFmt = activeInputFormat
        val outFmt = activeOutputFormat
        if (inFmt != AudioProcessor.AudioFormat.NOT_SET && outFmt != AudioProcessor.AudioFormat.NOT_SET) {
            activeAlgorithm = configRef.get().algorithm
            ratioStep = inFmt.sampleRate.toDouble() / outFmt.sampleRate.toDouble()
            rebuildKernel(inFmt.sampleRate, outFmt.sampleRate, activeAlgorithm)
        } else {
            kernel = null
        }
    }

    override fun reset() {
        pendingInputFormat = AudioProcessor.AudioFormat.NOT_SET
        pendingOutputFormat = AudioProcessor.AudioFormat.NOT_SET
        activeInputFormat = AudioProcessor.AudioFormat.NOT_SET
        activeOutputFormat = AudioProcessor.AudioFormat.NOT_SET
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        reusableOutputBuffer = null
        inputHistory = FloatArray(0)
        historyFrames = 0
        phase = 0.0
        kernel = null
        inputEnded = false
    }

    private fun rebuildKernel(inRate: Int, outRate: Int, algo: Int) {
        val ratio = outRate.toDouble() / inRate.toDouble()
        kernel = when (algo) {
            FlickEngineSettings.RESAMPLER_ALGO_LINEAR -> null
            FlickEngineSettings.RESAMPLER_ALGO_CUBIC -> null
            FlickEngineSettings.RESAMPLER_ALGO_RUBATO_SEPTIC -> {
                // Lanczos-3 (6 taps)
                PolyphaseKernel.build(taps = 6, phases = 256, cutoffScale = min(1.0, ratio) * 0.98, lanczos = true)
            }
            else -> {
                // AUTO / R8BRAIN / SINC_HQ -> 64-tap Blackman-Harris Windowed Sinc
                val cutoff = min(1.0, ratio) * 0.94
                PolyphaseKernel.build(taps = 64, phases = 256, cutoffScale = cutoff, lanczos = false)
            }
        }
    }

    private fun halfTaps(): Int = when (activeAlgorithm) {
        FlickEngineSettings.RESAMPLER_ALGO_LINEAR -> 1
        FlickEngineSettings.RESAMPLER_ALGO_CUBIC -> 2
        FlickEngineSettings.RESAMPLER_ALGO_RUBATO_SEPTIC -> 3
        else -> 32 // 64-tap windowed sinc
    }

    private fun appendInputSamples(
        src: ByteBuffer,
        newFrames: Int,
        channels: Int,
        isFloat: Boolean,
    ) {
        val neededSamples = (historyFrames + newFrames) * channels
        if (inputHistory.size < neededSamples) {
            val grow = maxOf(neededSamples, inputHistory.size * 2, 4096)
            inputHistory = inputHistory.copyOf(grow)
        }
        val base = historyFrames * channels
        val startPos = src.position()
        val prevOrder = src.order()
        src.order(ByteOrder.nativeOrder())
        if (isFloat) {
            for (i in 0 until newFrames * channels) {
                inputHistory[base + i] = src.getFloat(startPos + i * 4)
            }
        } else {
            for (i in 0 until newFrames * channels) {
                inputHistory[base + i] = src.getShort(startPos + i * 2).toInt() / 32768f
            }
        }
        src.order(prevOrder)
        historyFrames += newFrames
    }

    private fun processAvailable(endOfStream: Boolean) {
        val inFmt = activeInputFormat
        val channels = inFmt.channelCount
        val isFloat = inFmt.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2

        val half = halfTaps()
        val maxReadCenter = if (endOfStream) {
            historyFrames.toDouble()
        } else {
            (historyFrames - half - 1).toDouble()
        }
        if (phase >= maxReadCenter || historyFrames <= 0) return

        val estimatedFrames = ceil((maxReadCenter - phase) / ratioStep).toInt().coerceAtLeast(0)
        if (estimatedFrames <= 0) return

        val outByteCapacity = estimatedFrames * channels * bytesPerSample
        val out = replaceOutputBuffer(outByteCapacity)

        val currentKernel = kernel
        val hist = inputHistory
        val lastIdx = historyFrames - 1
        var produced = 0
        var cursor = phase

        while (cursor < maxReadCenter) {
            val center = floor(cursor).toInt()
            val frac = cursor - center

            for (ch in 0 until channels) {
                val sample = when (activeAlgorithm) {
                    FlickEngineSettings.RESAMPLER_ALGO_LINEAR -> {
                        val i0 = center.coerceIn(0, lastIdx)
                        val i1 = (center + 1).coerceIn(0, lastIdx)
                        val s0 = hist[i0 * channels + ch]
                        val s1 = hist[i1 * channels + ch]
                        s0 + (s1 - s0) * frac.toFloat()
                    }
                    FlickEngineSettings.RESAMPLER_ALGO_CUBIC -> {
                        val s0 = hist[(center - 1).coerceIn(0, lastIdx) * channels + ch]
                        val s1 = hist[center.coerceIn(0, lastIdx) * channels + ch]
                        val s2 = hist[(center + 1).coerceIn(0, lastIdx) * channels + ch]
                        val s3 = hist[(center + 2).coerceIn(0, lastIdx) * channels + ch]
                        cubicHermite(s0, s1, s2, s3, frac.toFloat())
                    }
                    else -> {
                        val k = currentKernel
                        if (k != null) {
                            k.convolve(hist, historyFrames, channels, ch, center, frac)
                        } else {
                            hist[center.coerceIn(0, lastIdx) * channels + ch]
                        }
                    }
                }

                if (isFloat) {
                    out.putFloat(sample.coerceIn(-1f, 1f))
                } else {
                    val clamped = sample.coerceIn(-1f, 1f)
                    val pcm = if (clamped < 0f) {
                        (clamped * 32768f).toInt()
                    } else {
                        (clamped * 32767f).toInt()
                    }
                    out.putShort(pcm.toShort())
                }
            }

            produced++
            cursor += ratioStep
        }

        phase = cursor

        // Compact consumed history while retaining `half` lookback frames
        val dropFrames = (floor(phase).toInt() - half - 1).coerceAtLeast(0).coerceAtMost(historyFrames)
        if (dropFrames > 0) {
            val remainingFrames = historyFrames - dropFrames
            if (remainingFrames > 0) {
                System.arraycopy(
                    hist,
                    dropFrames * channels,
                    hist,
                    0,
                    remainingFrames * channels,
                )
            }
            historyFrames = remainingFrames
            phase -= dropFrames
        }

        if (produced > 0) {
            out.flip()
            outputBuffer = out
        }
    }

    private fun replaceOutputBuffer(count: Int): ByteBuffer {
        val existing = reusableOutputBuffer
        return if (existing != null && existing.capacity() >= count) {
            existing.clear()
            existing.limit(count)
            existing
        } else {
            ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder()).also {
                reusableOutputBuffer = it
            }
        }
    }

    private fun cubicHermite(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
        val c0 = y1
        val c1 = 0.5f * (y2 - y0)
        val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
        val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
        return ((c3 * t + c2) * t + c1) * t + c0
    }

    private class PolyphaseKernel private constructor(
        private val taps: Int,
        private val half: Int,
        private val phases: Int,
        private val coeffs: FloatArray, // [phase * taps + tap]
    ) {
        fun convolve(
            hist: FloatArray,
            totalFrames: Int,
            channels: Int,
            ch: Int,
            center: Int,
            frac: Double,
        ): Float {
            val phasePos = frac * phases
            val p0 = floor(phasePos).toInt().coerceIn(0, phases - 1)
            val p1 = (p0 + 1).coerceAtMost(phases - 1)
            val alpha = (phasePos - p0).toFloat()
            val invAlpha = 1f - alpha
            val off0 = p0 * taps
            val off1 = p1 * taps
            val lastIdx = totalFrames - 1

            var acc = 0f
            for (t in 0 until taps) {
                val frameIdx = center - half + 1 + t
                val sample = if (frameIdx in 0..lastIdx) {
                    hist[frameIdx * channels + ch]
                } else {
                    0f
                }
                val w = coeffs[off0 + t] * invAlpha + coeffs[off1 + t] * alpha
                acc += sample * w
            }
            return acc
        }

        companion object {
            fun build(taps: Int, phases: Int, cutoffScale: Double, lanczos: Boolean): PolyphaseKernel {
                val half = taps / 2
                val table = FloatArray(phases * taps)
                val cutoff = cutoffScale.coerceIn(0.05, 1.0)
                val a = half.toDouble()

                for (p in 0 until phases) {
                    val frac = p.toDouble() / phases.toDouble()
                    var sum = 0.0
                    val rowOff = p * taps
                    for (t in 0 until taps) {
                        val x = (t - half + 1) - frac
                        val sincVal = sinc(x * cutoff) * cutoff
                        val win = if (lanczos) {
                            if (abs(x) < a) sinc(x / a) else 0.0
                        } else {
                            // 4-term Blackman-Harris window (stopband ~ -92 dB)
                            val n = (x + a) / (2.0 * a)
                            if (n in 0.0..1.0) {
                                0.35875 -
                                    0.48829 * cos(2.0 * PI * n) +
                                    0.14128 * cos(4.0 * PI * n) -
                                    0.01168 * cos(6.0 * PI * n)
                            } else {
                                0.0
                            }
                        }
                        val v = sincVal * win
                        table[rowOff + t] = v.toFloat()
                        sum += v
                    }
                    if (sum != 0.0) {
                        val norm = (1.0 / sum).toFloat()
                        for (t in 0 until taps) {
                            table[rowOff + t] *= norm
                        }
                    }
                }
                return PolyphaseKernel(taps, half, phases, table)
            }

            private fun sinc(x: Double): Double {
                val ax = abs(x)
                if (ax < 1e-8) return 1.0
                val px = PI * x
                return sin(px) / px
            }
        }
    }
}
