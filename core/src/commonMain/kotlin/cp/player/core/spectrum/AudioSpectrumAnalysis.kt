package cp.player.core.spectrum

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 音频频谱与基础信号测量结果（跨平台纯数据模型）。
 *
 * 瀑布图数据按时间帧行优先存储：`leftWaterfall[frame * waterfallBins + bin]`，
 * 每个字节将 `[-120, 0]` dBFS 线性量化到 `[0, 255]`。
 */
data class AudioSpectrumAnalysis(
    val sampleRate: Int,
    val channels: Int,
    val sourceBitDepth: Int,
    val durationMs: Long,
    val fftSize: Int,
    val maxFrequencyHz: Float,
    val waterfallFrames: Int,
    val waterfallBins: Int,
    val leftWaterfall: ByteArray,
    val rightWaterfall: ByteArray,
    val leftLevelsDb: FloatArray,
    val rightLevelsDb: FloatArray,
    val averageSpectrumDb: FloatArray,
    val stereoAverageDb: Float,
    val stereoPeakDb: Float,
    val leftRmsDb: Float,
    val rightRmsDb: Float,
    val leftPeakDb: Float,
    val rightPeakDb: Float,
    val leftDcOffset: Double,
    val rightDcOffset: Double,
    val stereoCorrelation: Float,
    val midRmsDb: Float,
    val sideRmsDb: Float,
    val cutoffHz: Float,
    val decodedFrameCount: Long,
    val silentFrameCount: Long,
    val longestSilentFrameCount: Long,
    val nearRailFrameCount: Long,
    val hardRailFrameCount: Long,
    val sustainedRailFrameCount: Long,
    val sustainedRailRunCount: Long,
    val nonzeroSampleCount: Long,
    val aligned16SampleCount: Long,
    val aligned24SampleCount: Long,
    val bitGridMeasured: Boolean,
    val decoderName: String = "",
)

data class AudioSpectrumProgress(
    val fraction: Float,
    val decodedSeconds: Float = 0f,
    val message: String = "",
)

/**
 * 增量式 PCM 频谱与信号统计累加器。
 *
 * 在解码流式传入的立体声/单声道浮点样本（范围 `[-1.0, 1.0]`）时，同步计算：
 * - Radix-2 Hann 窗 FFT 瀑布图（自动下采样到目标时间帧上限）与全曲功率平均频谱；
 * - RMS、峰值、直流偏移、立体声相关性、Mid/Side 能量；
 * - 静音帧、接近满刻度 / 持续削波（rail run）统计；
 * - 可选的 16-bit / 24-bit 量化网格对齐统计（识别“16-bit 补零伪装 24-bit”）。
 */
internal class PcmSpectrumAccumulator(
    private val sampleRate: Int,
    private val channels: Int,
    private val sourceBitDepth: Int,
    private val estimatedDurationMs: Long,
    private val fftSize: Int = DEFAULT_FFT_SIZE,
    private val targetWaterfallFrames: Int = DEFAULT_WATERFALL_FRAMES,
    private val waterfallBins: Int = DEFAULT_WATERFALL_BINS,
    private val decoderName: String = "",
) {
    private val ch = channels.coerceIn(1, 2)
    private val halfBins = fftSize / 2 + 1
    private val hopSize = fftSize / 2
    private val nyquistHz = sampleRate / 2f

    private val window = FloatArray(fftSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }
    private val windowPowerSum = window.sumOf { (it * it).toDouble() }.coerceAtLeast(1e-12)
    private val windowAmpNorm = (2.0 / window.sumOf { it.toDouble() }.coerceAtLeast(1e-12))

    private val leftRing = FloatArray(fftSize)
    private val rightRing = FloatArray(fftSize)
    private var ringFill = 0

    private val fftRe = DoubleArray(fftSize)
    private val fftIm = DoubleArray(fftSize)
    private val bitRev = buildBitReversal(fftSize)
    private val twiddleCos = DoubleArray(fftSize / 2)
    private val twiddleSin = DoubleArray(fftSize / 2)

    private val avgPowerSum = DoubleArray(halfBins)
    private var fftWindowCount = 0L

    // 瀑布图动态合并：超过上限时自动将相邻两帧功率平均合并为 1 帧，避免整曲大内存占用。
    private val maxStoredFrames = targetWaterfallFrames.coerceIn(64, 512)
    private var frameStride = 1
    private var strideCount = 0
    private val pendingLeftFrame = DoubleArray(waterfallBins)
    private val pendingRightFrame = DoubleArray(waterfallBins)
    private var pendingLeftLevelSum = 0.0
    private var pendingRightLevelSum = 0.0

    private val leftWfFrames = ArrayList<ByteArray>(maxStoredFrames)
    private val rightWfFrames = ArrayList<ByteArray>(maxStoredFrames)
    private val leftLevels = ArrayList<Float>(maxStoredFrames)
    private val rightLevels = ArrayList<Float>(maxStoredFrames)

    private var decodedFrames = 0L
    private var leftSum = 0.0
    private var rightSum = 0.0
    private var leftSqSum = 0.0
    private var rightSqSum = 0.0
    private var lrProductSum = 0.0
    private var midSqSum = 0.0
    private var sideSqSum = 0.0
    private var leftPeak = 0f
    private var rightPeak = 0f

    private var silentFrames = 0L
    private var currentSilentRun = 0L
    private var longestSilentRun = 0L

    private var nearRailFrames = 0L
    private var hardRailFrames = 0L
    private var currentRailRun = 0L
    private var sustainedRailFrames = 0L
    private var sustainedRailRuns = 0L

    var bitGridMeasured = false
        private set
    private var nonzeroSamples = 0L
    private var aligned16Samples = 0L
    private var aligned24Samples = 0L

    init {
        for (i in 0 until fftSize / 2) {
            val angle = -2.0 * PI * i / fftSize
            twiddleCos[i] = cos(angle)
            twiddleSin[i] = sin(angle)
        }
    }

    /** 传入 32-bit 有符号整型 PCM（s32le），同时做 16/24-bit 量化网格检测。 */
    fun acceptInt32(samples: IntArray, frameCount: Int) {
        if (frameCount <= 0) return
        bitGridMeasured = true
        val scale = 1.0 / 2147483648.0
        for (f in 0 until frameCount) {
            val base = f * ch
            val li = samples[base]
            val ri = if (ch == 2) samples[base + 1] else li
            recordBitGrid(li)
            if (ch == 2) recordBitGrid(ri)
            acceptFrame((li * scale).toFloat(), (ri * scale).toFloat())
        }
    }

    /** 传入 16-bit 有符号整型 PCM（s16le）。 */
    fun acceptInt16(samples: ShortArray, frameCount: Int) {
        if (frameCount <= 0) return
        val scale = 1.0 / 32768.0
        for (f in 0 until frameCount) {
            val base = f * ch
            val l = (samples[base].toInt() * scale).toFloat()
            val r = if (ch == 2) (samples[base + 1].toInt() * scale).toFloat() else l
            acceptFrame(l, r)
        }
    }

    /** 传入 IEEE Float32 PCM。 */
    fun acceptFloat32(samples: FloatArray, frameCount: Int) {
        if (frameCount <= 0) return
        for (f in 0 until frameCount) {
            val base = f * ch
            val l = samples[base].takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
            val r = if (ch == 2) samples[base + 1].takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f else l
            acceptFrame(l, r)
        }
    }

    private fun recordBitGrid(sample: Int) {
        if (sample == 0) return
        nonzeroSamples++
        if ((sample and 0xFFFF) == 0) aligned16Samples++
        if ((sample and 0xFF) == 0) aligned24Samples++
    }

    private fun acceptFrame(left: Float, right: Float) {
        decodedFrames++
        val ld = left.toDouble()
        val rd = right.toDouble()
        leftSum += ld
        rightSum += rd
        leftSqSum += ld * ld
        rightSqSum += rd * rd
        lrProductSum += ld * rd
        val mid = 0.5 * (ld + rd)
        val side = 0.5 * (ld - rd)
        midSqSum += mid * mid
        sideSqSum += side * side

        val al = abs(left)
        val ar = abs(right)
        if (al > leftPeak) leftPeak = al
        if (ar > rightPeak) rightPeak = ar

        val maxAbs = max(al, ar)
        if (maxAbs < SILENT_THRESHOLD) {
            silentFrames++
            currentSilentRun++
            if (currentSilentRun > longestSilentRun) longestSilentRun = currentSilentRun
        } else {
            currentSilentRun = 0L
        }

        if (maxAbs >= NEAR_RAIL_THRESHOLD) {
            nearRailFrames++
            if (maxAbs >= HARD_RAIL_THRESHOLD) hardRailFrames++
            currentRailRun++
        } else {
            flushRailRun()
        }

        leftRing[ringFill] = left
        rightRing[ringFill] = right
        ringFill++
        if (ringFill >= fftSize) {
            processFftWindow()
            val keep = fftSize - hopSize
            leftRing.copyInto(leftRing, destinationOffset = 0, startIndex = hopSize, endIndex = fftSize)
            rightRing.copyInto(rightRing, destinationOffset = 0, startIndex = hopSize, endIndex = fftSize)
            ringFill = keep
        }
    }

    private fun flushRailRun() {
        if (currentRailRun >= SUSTAINED_RAIL_MIN_RUN) {
            sustainedRailFrames += currentRailRun
            sustainedRailRuns++
        }
        currentRailRun = 0L
    }

    private fun processFftWindow() {
        var leftWinSq = 0.0
        var rightWinSq = 0.0
        for (i in 0 until fftSize) {
            val lw = leftRing[i] * window[i]
            leftWinSq += lw * lw
            fftRe[i] = lw.toDouble()
            fftIm[i] = 0.0
        }
        computeFft(fftRe, fftIm, bitRev, twiddleCos, twiddleSin)
        val leftBins = DoubleArray(waterfallBins)
        val leftPowerScale = windowAmpNorm * windowAmpNorm
        for (k in 0 until halfBins) {
            val re = fftRe[k]
            val im = fftIm[k]
            val magSq = re * re + im * im
            val p = (if (k == 0 || k == halfBins - 1) magSq * 0.25 else magSq) * leftPowerScale
            avgPowerSum[k] += if (ch == 1) p else p * 0.5
            val targetBin = mapToWaterfallBin(k)
            if (p > leftBins[targetBin]) leftBins[targetBin] = p
        }

        val rightBins = if (ch == 2) {
            for (i in 0 until fftSize) {
                val rw = rightRing[i] * window[i]
                rightWinSq += rw * rw
                fftRe[i] = rw.toDouble()
                fftIm[i] = 0.0
            }
            computeFft(fftRe, fftIm, bitRev, twiddleCos, twiddleSin)
            val bins = DoubleArray(waterfallBins)
            for (k in 0 until halfBins) {
                val re = fftRe[k]
                val im = fftIm[k]
                val magSq = re * re + im * im
                val p = (if (k == 0 || k == halfBins - 1) magSq * 0.25 else magSq) * leftPowerScale
                avgPowerSum[k] += p * 0.5
                val targetBin = mapToWaterfallBin(k)
                if (p > bins[targetBin]) bins[targetBin] = p
            }
            bins
        } else {
            rightWinSq = leftWinSq
            leftBins
        }

        fftWindowCount++
        val leftLevel = powerToDb(leftWinSq / windowPowerSum)
        val rightLevel = powerToDb(rightWinSq / windowPowerSum)

        for (b in 0 until waterfallBins) {
            pendingLeftFrame[b] += leftBins[b]
            pendingRightFrame[b] += rightBins[b]
        }
        pendingLeftLevelSum += leftLevel
        pendingRightLevelSum += rightLevel
        strideCount++

        if (strideCount >= frameStride) {
            emitMergedWaterfallFrame()
        }
    }

    private fun emitMergedWaterfallFrame() {
        val inv = 1.0 / strideCount.coerceAtLeast(1)
        val lBytes = ByteArray(waterfallBins)
        val rBytes = ByteArray(waterfallBins)
        for (b in 0 until waterfallBins) {
            lBytes[b] = dbToQuantizedByte(powerToDb(pendingLeftFrame[b] * inv))
            rBytes[b] = dbToQuantizedByte(powerToDb(pendingRightFrame[b] * inv))
            pendingLeftFrame[b] = 0.0
            pendingRightFrame[b] = 0.0
        }
        leftWfFrames += lBytes
        rightWfFrames += rBytes
        leftLevels += (pendingLeftLevelSum * inv).toFloat()
        rightLevels += (pendingRightLevelSum * inv).toFloat()
        pendingLeftLevelSum = 0.0
        pendingRightLevelSum = 0.0
        strideCount = 0

        if (leftWfFrames.size >= maxStoredFrames) {
            compactWaterfallFrames()
        }
    }

    private fun compactWaterfallFrames() {
        val pairs = leftWfFrames.size / 2
        val newLeft = ArrayList<ByteArray>(pairs)
        val newRight = ArrayList<ByteArray>(pairs)
        val newLeftLvl = ArrayList<Float>(pairs)
        val newRightLvl = ArrayList<Float>(pairs)
        for (i in 0 until pairs) {
            val a = i * 2
            val b = a + 1
            val lb = ByteArray(waterfallBins)
            val rb = ByteArray(waterfallBins)
            for (bin in 0 until waterfallBins) {
                val pL = 0.5 * (QUANTIZED_POWER_LUT[leftWfFrames[a][bin].toInt() and 0xFF] +
                    QUANTIZED_POWER_LUT[leftWfFrames[b][bin].toInt() and 0xFF])
                val pR = 0.5 * (QUANTIZED_POWER_LUT[rightWfFrames[a][bin].toInt() and 0xFF] +
                    QUANTIZED_POWER_LUT[rightWfFrames[b][bin].toInt() and 0xFF])
                lb[bin] = dbToQuantizedByte(powerToDb(pL))
                rb[bin] = dbToQuantizedByte(powerToDb(pR))
            }
            newLeft += lb
            newRight += rb
            newLeftLvl += (leftLevels[a] + leftLevels[b]) * 0.5f
            newRightLvl += (rightLevels[a] + rightLevels[b]) * 0.5f
        }
        leftWfFrames.clear(); leftWfFrames.addAll(newLeft)
        rightWfFrames.clear(); rightWfFrames.addAll(newRight)
        leftLevels.clear(); leftLevels.addAll(newLeftLvl)
        rightLevels.clear(); rightLevels.addAll(newRightLvl)
        frameStride *= 2
    }

    private fun mapToWaterfallBin(fftBin: Int): Int {
        val ratio = fftBin.toFloat() / (halfBins - 1).coerceAtLeast(1)
        return (ratio * (waterfallBins - 1)).toInt().coerceIn(0, waterfallBins - 1)
    }

    fun finish(): AudioSpectrumAnalysis? {
        flushRailRun()
        if (decodedFrames <= 0L) return null
        if (strideCount > 0) emitMergedWaterfallFrame()
        if (leftWfFrames.isEmpty()) return null

        val frameCount = leftWfFrames.size
        val leftFlat = ByteArray(frameCount * waterfallBins)
        val rightFlat = ByteArray(frameCount * waterfallBins)
        for (i in 0 until frameCount) {
            leftWfFrames[i].copyInto(leftFlat, destinationOffset = i * waterfallBins)
            rightWfFrames[i].copyInto(rightFlat, destinationOffset = i * waterfallBins)
        }

        val avgSpectrum = FloatArray(halfBins) { k ->
            if (fftWindowCount <= 0L) -120f else powerToDb(avgPowerSum[k] / fftWindowCount)
        }

        val invFrames = 1.0 / decodedFrames
        val leftDc = leftSum * invFrames
        val rightDc = rightSum * invFrames
        val leftMeanSq = (leftSqSum * invFrames).coerceAtLeast(0.0)
        val rightMeanSq = (rightSqSum * invFrames).coerceAtLeast(0.0)
        val stereoMeanSq = if (ch == 1) leftMeanSq else 0.5 * (leftMeanSq + rightMeanSq)
        val leftRmsDb = powerToDb(leftMeanSq)
        val rightRmsDb = if (ch == 1) leftRmsDb else powerToDb(rightMeanSq)
        val stereoAvgDb = powerToDb(stereoMeanSq)
        val leftPeakDb = ampToDb(leftPeak)
        val rightPeakDb = if (ch == 1) leftPeakDb else ampToDb(rightPeak)
        val stereoPeakDb = max(leftPeakDb, rightPeakDb)

        val correlation = if (ch == 2) {
            val lVar = (leftMeanSq - leftDc * leftDc).coerceAtLeast(0.0)
            val rVar = (rightMeanSq - rightDc * rightDc).coerceAtLeast(0.0)
            val denom = sqrt(lVar * rVar)
            if (denom > 1e-12) ((lrProductSum * invFrames - leftDc * rightDc) / denom).toFloat().coerceIn(-1f, 1f) else Float.NaN
        } else 1f

        val midRmsDb = powerToDb((midSqSum * invFrames).coerceAtLeast(0.0))
        val sideRmsDb = powerToDb((sideSqSum * invFrames).coerceAtLeast(0.0))

        val decodedMs = (decodedFrames.toDouble() * 1000.0 / sampleRate.coerceAtLeast(1)).toLong()
        val durationMs = max(decodedMs, estimatedDurationMs)
        val cutoffHz = estimateEffectiveBandwidth(avgSpectrum, nyquistHz)

        return AudioSpectrumAnalysis(
            sampleRate = sampleRate,
            channels = ch,
            sourceBitDepth = sourceBitDepth,
            durationMs = durationMs,
            fftSize = fftSize,
            maxFrequencyHz = nyquistHz,
            waterfallFrames = frameCount,
            waterfallBins = waterfallBins,
            leftWaterfall = leftFlat,
            rightWaterfall = rightFlat,
            leftLevelsDb = leftLevels.toFloatArray(),
            rightLevelsDb = rightLevels.toFloatArray(),
            averageSpectrumDb = avgSpectrum,
            stereoAverageDb = stereoAvgDb,
            stereoPeakDb = stereoPeakDb,
            leftRmsDb = leftRmsDb,
            rightRmsDb = rightRmsDb,
            leftPeakDb = leftPeakDb,
            rightPeakDb = rightPeakDb,
            leftDcOffset = leftDc,
            rightDcOffset = rightDc,
            stereoCorrelation = correlation,
            midRmsDb = midRmsDb,
            sideRmsDb = sideRmsDb,
            cutoffHz = cutoffHz,
            decodedFrameCount = decodedFrames,
            silentFrameCount = silentFrames,
            longestSilentFrameCount = longestSilentRun,
            nearRailFrameCount = nearRailFrames,
            hardRailFrameCount = hardRailFrames,
            sustainedRailFrameCount = sustainedRailFrames,
            sustainedRailRunCount = sustainedRailRuns,
            nonzeroSampleCount = nonzeroSamples,
            aligned16SampleCount = aligned16Samples,
            aligned24SampleCount = aligned24Samples,
            bitGridMeasured = bitGridMeasured,
            decoderName = decoderName,
        )
    }

    private fun estimateEffectiveBandwidth(avgDb: FloatArray, nyquist: Float): Float {
        if (avgDb.size < 16 || nyquist <= 0f) return 0f
        val step = nyquist / avgDb.lastIndex
        val lowIdx = (1000f / step).toInt().coerceIn(1, avgDb.lastIndex)
        val highIdx = (min(8000f, nyquist * 0.5f) / step).toInt().coerceIn(lowIdx, avgDb.lastIndex)
        val ref = (lowIdx..highIdx).maxOfOrNull { avgDb[it] } ?: return 0f
        val threshold = max(-85f, ref - 45f)
        for (i in avgDb.lastIndex downTo 1) {
            if (avgDb[i] >= threshold) {
                return (i * step).coerceIn(0f, nyquist)
            }
        }
        return 0f
    }

    companion object {
        const val DEFAULT_FFT_SIZE = 2048
        const val DEFAULT_WATERFALL_FRAMES = 240
        const val DEFAULT_WATERFALL_BINS = 256
        private const val SILENT_THRESHOLD = 1e-4f
        private const val NEAR_RAIL_THRESHOLD = 0.998f
        private const val HARD_RAIL_THRESHOLD = 0.9999f
        private const val SUSTAINED_RAIL_MIN_RUN = 3L
    }
}

private val QUANTIZED_POWER_LUT = DoubleArray(256) { i ->
    val db = i * (120.0 / 255.0) - 120.0
    10.0.pow(db / 10.0)
}

internal fun powerToDb(power: Double): Float {
    if (!power.isFinite() || power <= 1e-12) return -120f
    return (10.0 * log10(power)).toFloat().coerceIn(-120f, 6f)
}

internal fun ampToDb(amp: Float): Float {
    if (!amp.isFinite() || amp <= 1e-6f) return -120f
    return (20.0 * log10(amp.toDouble())).toFloat().coerceIn(-120f, 6f)
}

private fun dbToQuantizedByte(db: Float): Byte {
    val norm = ((db + 120f) / 120f * 255f).toInt().coerceIn(0, 255)
    return norm.toByte()
}

private fun buildBitReversal(n: Int): IntArray {
    val rev = IntArray(n)
    val bits = 31 - n.countLeadingZeroBits()
    for (i in 0 until n) {
        var x = i
        var r = 0
        for (b in 0 until bits) {
            r = (r shl 1) or (x and 1)
            x = x ushr 1
        }
        rev[i] = r
    }
    return rev
}

private fun computeFft(
    re: DoubleArray,
    im: DoubleArray,
    bitRev: IntArray,
    twCos: DoubleArray,
    twSin: DoubleArray,
) {
    val n = re.size
    for (i in 0 until n) {
        val j = bitRev[i]
        if (j > i) {
            val tr = re[i]; re[i] = re[j]; re[j] = tr
            val ti = im[i]; im[i] = im[j]; im[j] = ti
        }
    }
    var size = 2
    while (size <= n) {
        val half = size ushr 1
        val step = n / size
        var start = 0
        while (start < n) {
            var k = 0
            for (j in 0 until half) {
                val c = twCos[k]
                val s = twSin[k]
                val evenIdx = start + j
                val oddIdx = evenIdx + half
                val tRe = c * re[oddIdx] - s * im[oddIdx]
                val tIm = s * re[oddIdx] + c * im[oddIdx]
                re[oddIdx] = re[evenIdx] - tRe
                im[oddIdx] = im[evenIdx] - tIm
                re[evenIdx] += tRe
                im[evenIdx] += tIm
                k += step
            }
            start += size
        }
        size = size shl 1
    }
}
