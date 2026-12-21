package cp.player.core.recognition

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 网易云听歌识曲 `shazam_v2`（`hyai_1.2.0_client_1.0.0`）纯 Kotlin 核心算法。
 *
 * 完整覆盖：
 * 1. 2048 点 Hamming 窗 + 160 点帧移 + KISS FFT（radix 4/2）功率谱
 * 2. 100Hz..4000Hz（bin 25..1023）转置、`sqrt`、`musl logf32`、减去全局均值
 * 3. 3x3 局部极大值（命中后跳过下一帧 `f += 2`）
 * 4. ±10 bin / ±5 frame 邻域均值干扰过滤
 * 5. ±30 bin / ±8 frame 非极大值抑制（NMS）并按 `(frame, bin)` 稳定排序
 * 6. 小端序二进制序列化
 * 7. 网易云服务端时长分桶规则自适应裁剪/补零（`{2, 3, 4, 6, 9, 12, 15}`）
 */
object NeteaseAfpCore {
    const val SAMPLE_RATE = 8_000
    const val FFT_LEN = 2_048
    const val HOP_LEN = 160
    const val SPEC_BINS = 1_025 // FFT_LEN / 2 + 1
    const val FREQ_LO_BIN = 25
    const val FREQ_HI_BIN = 1_024
    const val BAND_BINS = FREQ_HI_BIN - FREQ_LO_BIN // 999
    const val NMS_FREQ_RAD = 30
    const val NMS_TIME_RAD = 8
    const val FILTER_FREQ = 10
    const val FILTER_TIME = 5
    const val VERSION_STR = "hyai_1.2.0_client_1.0.0"
    const val AES_KEY_ASCII = "4B97221F27F02907"

    private const val EPS = 1.119209287026024e-06f
    private const val ADAPTIVE_TOLERANCE = 1.0
    private const val ADAPTIVE_MAX_SECONDS = 16.0
    private const val ADAPTIVE_MIN_SECONDS = 1.0
    private val ADAPTIVE_BUCKETS = intArrayOf(2, 3, 4, 6, 9, 12, 15)

    private val hammingWindow = FloatArray(FFT_LEN) { i ->
        (0.54 - 0.46 * cos(2.0 * PI * i.toDouble() / (FFT_LEN - 1).toDouble())).toFloat()
    }

    private val twiddleRe = FloatArray(FFT_LEN) { i ->
        val p = -(2.0 * PI / FFT_LEN.toDouble()) * i.toDouble()
        cos(p).toFloat()
    }

    private val twiddleIm = FloatArray(FFT_LEN) { i ->
        val p = -(2.0 * PI / FFT_LEN.toDouble()) * i.toDouble()
        sin(p).toFloat()
    }

    // 2048 = 4^5 * 2，与 kiss_fft kf_factor(2048) 输出完全一致
    private val factorsP = intArrayOf(4, 4, 4, 4, 4, 2)
    private val factorsM = intArrayOf(512, 128, 32, 8, 2, 1)

    /** 峰值记录 */
    data class Peak(val bin: Int, val frame: Int, val value: Float)

    /** 自适应时长决策结果 */
    data class AdaptivePlan(
        /** 实际送入指纹提取的音频时长（秒），也是写入明文头部的 duration。 */
        val usedSeconds: Double,
        /** 发往 `/api/music/audio/match` 的 `duration` 查询参数（整数桶）。 */
        val formDuration: Int,
        /** 处理方式：`keep` / `pad` / `truncate`。 */
        val action: String,
    )

    /**
     * 按网易云 `/api/music/audio/match` 的实测服务端规则选择时长桶。
     * 返回 null 表示录音过短（< 1.0s）或输入非法。
     */
    fun chooseAdaptivePlan(rawSeconds: Double): AdaptivePlan? {
        if (rawSeconds.isNaN() || rawSeconds.isInfinite() || rawSeconds < ADAPTIVE_MIN_SECONDS) {
            return null
        }

        var best = 0
        var bestDiff = Double.POSITIVE_INFINITY
        for (bucket in ADAPTIVE_BUCKETS) {
            val d = abs(bucket.toDouble() - rawSeconds)
            if (d <= ADAPTIVE_TOLERANCE && d <= bestDiff) {
                best = bucket
                bestDiff = d
            }
        }
        if (best != 0) {
            return AdaptivePlan(usedSeconds = rawSeconds, formDuration = best, action = "keep")
        }

        if (rawSeconds > ADAPTIVE_MAX_SECONDS) {
            return AdaptivePlan(
                usedSeconds = ADAPTIVE_MAX_SECONDS,
                formDuration = ADAPTIVE_BUCKETS.last(),
                action = "truncate",
            )
        }

        var lowerF = 0
        var upperF = 0
        var lowerTarget = 0.0
        var upperTarget = 0.0
        for (bucket in ADAPTIVE_BUCKETS) {
            if (bucket + ADAPTIVE_TOLERANCE < rawSeconds) {
                lowerF = bucket
                lowerTarget = bucket + ADAPTIVE_TOLERANCE
            }
            if (bucket - ADAPTIVE_TOLERANCE > rawSeconds && upperF == 0) {
                upperF = bucket
                upperTarget = bucket - ADAPTIVE_TOLERANCE
            }
        }
        if (lowerF == 0 || upperF == 0) {
            return AdaptivePlan(
                usedSeconds = ADAPTIVE_MAX_SECONDS,
                formDuration = ADAPTIVE_BUCKETS.last(),
                action = "truncate",
            )
        }
        return if (upperTarget - rawSeconds <= rawSeconds - lowerTarget) {
            AdaptivePlan(usedSeconds = upperTarget, formDuration = upperF, action = "pad")
        } else {
            AdaptivePlan(usedSeconds = lowerTarget, formDuration = lowerF, action = "truncate")
        }
    }

    /**
     * 将任意采样率单声道 PCM 重采样至 8kHz 指定点数；不足部分自动补静音 0。
     * 对齐 Web 端行为：48kHz 每 6 点抽样一次，其余采样率线性插值。
     */
    fun resampleTo8k(
        pcm: FloatArray,
        sampleRate: Int,
        offsetSec: Double = 0.0,
        targetSamples: Int,
    ): FloatArray {
        val out = FloatArray(targetSamples)
        if (sampleRate <= 0 || pcm.isEmpty() || targetSamples <= 0) return out
        if (sampleRate == SAMPLE_RATE) {
            val start = (offsetSec * sampleRate).toInt().coerceAtLeast(0)
            val available = (pcm.size - start).coerceAtLeast(0)
            val copyLen = minOf(available, targetSamples)
            if (copyLen > 0) {
                pcm.copyInto(out, destinationOffset = 0, startIndex = start, endIndex = start + copyLen)
            }
            return out
        }
        val startPos = offsetSec * sampleRate.toDouble()
        val step = sampleRate.toDouble() / SAMPLE_RATE.toDouble()
        for (i in 0 until targetSamples) {
            val pos = startPos + i.toDouble() * step
            val i0 = pos.toInt()
            if (i0 < 0 || i0 >= pcm.size) break
            val frac = (pos - i0.toDouble()).toFloat()
            out[i] = if (frac == 0f || i0 + 1 >= pcm.size) {
                pcm[i0]
            } else {
                pcm[i0] * (1f - frac) + pcm[i0 + 1] * frac
            }
        }
        return out
    }

    /**
     * 对 8kHz 单声道 PCM 计算序列化前的明文指纹字节数组（用于校验与加密）。
     */
    fun buildPlaintextFromPcm(pcm8kMono: FloatArray): ByteArray? {
        if (pcm8kMono.size < FFT_LEN) return null
        val (spec, frames) = computeSpectrogram(pcm8kMono)
        val peaks = extractPeaks(spec, frames)
        val duration = pcm8kMono.size.toFloat() / SAMPLE_RATE.toFloat()
        return buildPlaintext(peaks, duration)
    }

    private fun computeSpectrogram(pcm: FloatArray): Pair<FloatArray, Int> {
        val frames = 1 + (pcm.size - FFT_LEN) / HOP_LEN
        val spec = FloatArray(frames * SPEC_BINS)
        val inRe = FloatArray(FFT_LEN)
        val inIm = FloatArray(FFT_LEN)
        val outRe = FloatArray(FFT_LEN)
        val outIm = FloatArray(FFT_LEN)

        for (f in 0 until frames) {
            val base = f * HOP_LEN
            for (i in 0 until FFT_LEN) {
                inRe[i] = pcm[base + i] * hammingWindow[i]
                inIm[i] = 0f
            }
            fftWork(outRe, outIm, 0, inRe, inIm, 0, 1, 0)
            val specBase = f * SPEC_BINS
            for (b in 0 until SPEC_BINS) {
                val re = outRe[b]
                val im = outIm[b]
                spec[specBase + b] = re * re + im * im
            }
        }
        return spec to frames
    }

    private fun fftWork(
        outRe: FloatArray,
        outIm: FloatArray,
        outOffset: Int,
        inRe: FloatArray,
        inIm: FloatArray,
        inOffset: Int,
        fstride: Int,
        factorIndex: Int,
    ) {
        val p = factorsP[factorIndex]
        val m = factorsM[factorIndex]
        if (m == 1) {
            var fi = inOffset
            for (j in 0 until p) {
                outRe[outOffset + j] = inRe[fi]
                outIm[outOffset + j] = inIm[fi]
                fi += fstride
            }
        } else {
            var fi = inOffset
            for (j in 0 until p) {
                fftWork(
                    outRe = outRe,
                    outIm = outIm,
                    outOffset = outOffset + j * m,
                    inRe = inRe,
                    inIm = inIm,
                    inOffset = fi,
                    fstride = fstride * p,
                    factorIndex = factorIndex + 1,
                )
                fi += fstride
            }
        }
        if (p == 2) {
            bfly2(outRe, outIm, outOffset, fstride, m)
        } else {
            bfly4(outRe, outIm, outOffset, fstride, m)
        }
    }

    private fun bfly2(
        re: FloatArray,
        im: FloatArray,
        offset: Int,
        fstride: Int,
        m: Int,
    ) {
        var tw = 0
        for (i in 0 until m) {
            val idx0 = offset + i
            val idx1 = idx0 + m
            val ar = re[idx1]
            val ai = im[idx1]
            val br = twiddleRe[tw]
            val bi = twiddleIm[tw]
            val tr = ar * br - ai * bi
            val ti = ar * bi + ai * br
            tw += fstride
            re[idx1] = re[idx0] - tr
            im[idx1] = im[idx0] - ti
            re[idx0] = re[idx0] + tr
            im[idx0] = im[idx0] + ti
        }
    }

    private fun bfly4(
        re: FloatArray,
        im: FloatArray,
        offset: Int,
        fstride: Int,
        m: Int,
    ) {
        var tw1 = 0
        var tw2 = 0
        var tw3 = 0
        val m2 = 2 * m
        val m3 = 3 * m
        for (i in 0 until m) {
            val i0 = offset + i
            val i1 = i0 + m
            val i2 = i0 + m2
            val i3 = i0 + m3

            val s0r = re[i1] * twiddleRe[tw1] - im[i1] * twiddleIm[tw1]
            val s0i = re[i1] * twiddleIm[tw1] + im[i1] * twiddleRe[tw1]
            val s1r = re[i2] * twiddleRe[tw2] - im[i2] * twiddleIm[tw2]
            val s1i = re[i2] * twiddleIm[tw2] + im[i2] * twiddleRe[tw2]
            val s2r = re[i3] * twiddleRe[tw3] - im[i3] * twiddleIm[tw3]
            val s2i = re[i3] * twiddleIm[tw3] + im[i3] * twiddleRe[tw3]

            val s5r = re[i0] - s1r
            val s5i = im[i0] - s1i
            val f0r = re[i0] + s1r
            val f0i = im[i0] + s1i

            val s3r = s0r + s2r
            val s3i = s0i + s2i
            val s4r = s0r - s2r
            val s4i = s0i - s2i

            re[i2] = f0r - s3r
            im[i2] = f0i - s3i
            re[i0] = f0r + s3r
            im[i0] = f0i + s3i

            re[i1] = s5r + s4i
            im[i1] = s5i - s4r
            re[i3] = s5r - s4i
            im[i3] = s5i + s4r

            tw1 += fstride
            tw2 += fstride * 2
            tw3 += fstride * 3
        }
    }

    internal fun extractPeaks(spec: FloatArray, frames: Int): List<Peak> {
        val mat = FloatArray(BAND_BINS * frames)
        var idx = 0
        for (b in 0 until BAND_BINS) {
            val off = b + FREQ_LO_BIN
            for (f in 0 until frames) {
                mat[idx++] = sqrt(spec[f * SPEC_BINS + off].toDouble()).toFloat()
            }
        }

        var sum = 0.0
        for (i in mat.indices) {
            val v = if (mat[i] < EPS) EPS else mat[i]
            val l = logf32(v)
            mat[i] = l
            sum += l.toDouble()
        }
        val mean = (sum / mat.size.toDouble()).toFloat()
        for (i in mat.indices) {
            mat[i] = mat[i] - mean
        }

        // 3x3 局部极大值（命中后跳过下一帧 f += 2）
        val rawPeaks = ArrayList<Peak>(512)
        for (b in 0 until BAND_BINS) {
            val b0 = maxOf(0, b - 1)
            val b1 = minOf(BAND_BINS, b + 2)
            val row = b * frames
            var f = 0
            while (f < frames) {
                val c = mat[row + f]
                val f0 = maxOf(0, f - 1)
                val f1 = minOf(frames, f + 2)
                var shadowed = false
                var bb = b0
                while (bb < b1 && !shadowed) {
                    val r = bb * frames
                    for (ff in f0 until f1) {
                        if (mat[r + ff] > c) {
                            shadowed = true
                            break
                        }
                    }
                    bb++
                }
                if (!shadowed) {
                    rawPeaks.add(Peak(b, f, c))
                    f += 2
                } else {
                    f++
                }
            }
        }

        // ±10 bin / ±5 frame 邻域均值干扰过滤
        val filtered = ArrayList<Peak>(rawPeaks.size)
        for (p in rawPeaks) {
            val c = p.value
            if (c <= 0f) continue
            val b0 = maxOf(0, p.bin - FILTER_FREQ)
            val b1 = minOf(BAND_BINS, p.bin + FILTER_FREQ + 1)
            val f0 = maxOf(0, p.frame - FILTER_TIME)
            val f1 = minOf(frames, p.frame + FILTER_TIME + 1)
            var s = 0f
            var count = 0
            for (bb in b0 until b1) {
                val r = bb * frames
                for (ff in f0 until f1) {
                    s += mat[r + ff]
                    count++
                }
            }
            val m = s / count.toFloat()
            if (m > 2f || (c - m) > 1f) {
                filtered.add(p)
            }
        }

        // ±30 bin / ±8 frame 非极大值抑制
        val survived = ArrayList<Peak>(filtered.size)
        for (p in filtered) {
            val c = p.value
            val b0 = maxOf(0, p.bin - NMS_FREQ_RAD)
            val b1 = minOf(BAND_BINS, p.bin + NMS_FREQ_RAD + 1)
            val f0 = maxOf(0, p.frame - NMS_TIME_RAD)
            val f1 = minOf(frames, p.frame + NMS_TIME_RAD + 1)
            var shadowed = false
            var bb = b0
            while (bb < b1 && !shadowed) {
                val r = bb * frames
                for (ff in f0 until f1) {
                    if (mat[r + ff] > c) {
                        shadowed = true
                        break
                    }
                }
                bb++
            }
            if (!shadowed) {
                survived.add(Peak(p.bin + FREQ_LO_BIN, p.frame, c))
            }
        }

        survived.sortWith(compareBy<Peak> { it.frame }.thenBy { it.bin })
        return survived
    }

    /**
     * 精确还原 `afp.wasm` 内置的 musl `logf`（float32 自然对数）。
     */
    internal fun logf32(input: Float): Float {
        val ln2Hi = 0.6931381225585938f
        val ln2Lo = 9.05800061445916e-06f
        val lg1 = 0.6666666269302368f
        val lg2 = 0.40000972151756287f
        val lg3 = 0.2849878668785095f
        val lg4 = 0.24279078841209412f

        var x = input
        var ix = x.toRawBits()
        var k = -127
        when {
            (ix ushr 0) < 0x00800000 || ix < 0 -> {
                if ((ix shl 1) == 0) return Float.NEGATIVE_INFINITY
                if (ix < 0) return Float.NaN
                k = -152
                x *= 33554432f
                ix = x.toRawBits()
            }
            ix > 0x7f7fffff -> return x
            ix == 0x3f800000 -> return 0f
        }
        ix += 4913933
        val dk = (k + (ix ushr 23)).toFloat()
        ix = (ix and 0x007fffff) + 0x3f3504f3
        val f = Float.fromBits(ix) - 1f
        val s = f / (f + 2f)
        val z = s * s
        val w = z * z
        val t1 = w * (w * lg4 + lg2)
        val t2 = z * (w * lg3 + lg1)
        val r = t2 + t1
        val hfsq = f * (f * 0.5f)
        var inner = s * (hfsq + r)
        inner = dk * ln2Lo + inner
        inner -= hfsq
        inner += f
        return dk * ln2Hi + inner
    }

    internal fun buildPlaintext(peaks: List<Peak>, duration: Float): ByteArray {
        val verBytes = VERSION_STR.encodeToByteArray()
        val fpverTag = "FPVER".encodeToByteArray()
        val peakTag = "Peak".encodeToByteArray()

        val capacity = 4 + verBytes.size + 4 + 4 + 4 + fpverTag.size + 4 + verBytes.size + peakTag.size + 4 + peaks.size * 12
        val out = ByteArray(capacity)
        var pos = 0

        fun writeU32LE(value: Int) {
            out[pos++] = (value and 0xFF).toByte()
            out[pos++] = ((value ushr 8) and 0xFF).toByte()
            out[pos++] = ((value ushr 16) and 0xFF).toByte()
            out[pos++] = ((value ushr 24) and 0xFF).toByte()
        }

        fun writeF32LE(value: Float) {
            writeU32LE(value.toRawBits())
        }

        fun writeBytes(bytes: ByteArray) {
            bytes.copyInto(out, destinationOffset = pos)
            pos += bytes.size
        }

        writeU32LE(verBytes.size)
        writeBytes(verBytes)
        writeU32LE(0)
        writeF32LE(0f)
        writeF32LE(duration)
        writeBytes(fpverTag)
        writeU32LE(verBytes.size)
        writeBytes(verBytes)
        writeBytes(peakTag)
        writeU32LE(peaks.size)
        for (p in peaks) {
            writeU32LE(p.bin)
            writeU32LE(p.frame)
            writeF32LE(p.value)
        }
        return out
    }
}
