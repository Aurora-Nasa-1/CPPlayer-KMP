package cp.player.core.playback.smartmix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * 面向智能混音的轻量流式 PCM 信号特征提取器（纯 Kotlin，commonMain 可测）。
 *
 * 按 25ms 帧（40Hz 帧率）统计：
 * - 全频 RMS（能量、响度、静音与前尾奏边界）
 * - 低频 RMS（~180Hz 一阶低通，突出底鼓/贝斯律动用于 BPM 与拍点估算）
 * - 高频 RMS（一阶高通，反映明亮度/打击乐/人声临场感）
 * - 过零率 ZCR（辅助判断明亮度、激昂度与情绪效价）
 */
class PcmSmartMixAccumulator(
    private val sampleRate: Int,
    private val frameMs: Int = DEFAULT_FRAME_MS,
    private val maxDurationMs: Long = MAX_ANALYZE_DURATION_MS,
) {
    companion object {
        const val DEFAULT_FRAME_MS = 25
        const val DEFAULT_SAMPLE_RATE = 11_025
        const val MAX_ANALYZE_DURATION_MS = 8L * 60_000L
        private const val PEAK_LEVEL = 32_768f
        private const val MIN_BPM = 60f
        private const val MAX_BPM = 190f
        private const val TEMPO_PRIOR_CENTER_BPM = 118f
        private const val TEMPO_PRIOR_SIGMA = 0.42f
        private const val LP_CUTOFF_HZ = 180.0
        private const val HP_COEFF = 0.92f
    }

    private val safeSampleRate = sampleRate.coerceAtLeast(1)
    private val samplesPerFrame = ((safeSampleRate.toLong() * frameMs) / 1000L).toInt().coerceAtLeast(1)
    private val maxFrames = ((maxDurationMs / frameMs.coerceAtLeast(1))).toInt().coerceAtLeast(1)

    // 单极低通系数：突出 180Hz 以下鼓点与贝斯
    private val lpAlpha: Float = run {
        val dt = 1.0 / safeSampleRate
        val rc = 1.0 / (2.0 * PI * LP_CUTOFF_HZ)
        (dt / (rc + dt)).toFloat().coerceIn(0.001f, 0.999f)
    }

    private val fullRms = ArrayList<Float>(4096)
    private val lowRms = ArrayList<Float>(4096)
    private val highRms = ArrayList<Float>(4096)
    private val zcrList = ArrayList<Float>(4096)

    private var frameSamples = 0
    private var fullSq = 0.0
    private var lowSq = 0.0
    private var highSq = 0.0
    private var zeroCrossings = 0
    private var lpState = 0f
    private var hpState = 0f
    private var prevSample = 0f
    private var globalPeak = 0f

    val reachedLimit: Boolean
        get() = fullRms.size >= maxFrames

    fun accept(samples: ShortArray, count: Int) {
        val limit = count.coerceAtMost(samples.size)
        for (i in 0 until limit) {
            if (reachedLimit) return
            acceptNormalized(samples[i].toFloat() / PEAK_LEVEL)
        }
    }

    fun acceptNormalized(raw: Float) {
        if (reachedLimit) return
        val x = raw.coerceIn(-1f, 1f)
        val absX = abs(x)
        if (absX > globalPeak) globalPeak = absX

        lpState += lpAlpha * (x - lpState)
        val hp = HP_COEFF * (hpState + x - prevSample)
        hpState = hp

        if ((x >= 0f && prevSample < 0f) || (x < 0f && prevSample >= 0f)) {
            zeroCrossings++
        }
        prevSample = x

        fullSq += (x * x).toDouble()
        lowSq += (lpState * lpState).toDouble()
        highSq += (hp * hp).toDouble()
        frameSamples++
        if (frameSamples >= samplesPerFrame) {
            flushFrame()
        }
    }

    private fun flushFrame() {
        if (frameSamples <= 0 || reachedLimit) return
        val inv = 1.0 / frameSamples
        fullRms += sqrt(fullSq * inv).toFloat().coerceIn(0f, 1f)
        lowRms += sqrt(lowSq * inv).toFloat().coerceIn(0f, 1f)
        highRms += sqrt(highSq * inv).toFloat().coerceIn(0f, 1f)
        zcrList += (zeroCrossings.toFloat() / frameSamples).coerceIn(0f, 1f)
        frameSamples = 0
        fullSq = 0.0
        lowSq = 0.0
        highSq = 0.0
        zeroCrossings = 0
    }

    fun finish(
        mediaId: String,
        reportedDurationMs: Long = 0L,
        updatedAtMs: Long = 0L,
    ): TrackAudioProfile? {
        flushFrame()
        val n = fullRms.size
        if (n < 8) return null
        val analyzedDurationMs = n.toLong() * frameMs
        val totalDurationMs = if (reportedDurationMs > analyzedDurationMs && reportedDurationMs > 0L) {
            reportedDurationMs
        } else {
            analyzedDurationMs
        }

        return SmartMixSignalAnalyzer.analyzeFrames(
            mediaId = mediaId,
            fullRms = fullRms.toFloatArray(),
            lowRms = lowRms.toFloatArray(),
            highRms = highRms.toFloatArray(),
            zcr = zcrList.toFloatArray(),
            frameMs = frameMs,
            durationMs = totalDurationMs,
            globalPeak = globalPeak,
            updatedAtMs = updatedAtMs,
        )
    }
}

object SmartMixSignalAnalyzer {

    /**
     * 基于分帧多频带特征生成 [TrackAudioProfile]。
     */
    internal fun analyzeFrames(
        mediaId: String,
        fullRms: FloatArray,
        lowRms: FloatArray,
        highRms: FloatArray,
        zcr: FloatArray,
        frameMs: Int,
        durationMs: Long,
        globalPeak: Float = fullRms.maxOrNull() ?: 0f,
        updatedAtMs: Long = 0L,
    ): TrackAudioProfile {
        val n = fullRms.size
        val safeFrameMs = frameMs.coerceAtLeast(1)
        val analyzedDurationMs = n.toLong() * safeFrameMs
        val safeDurationMs = durationMs.coerceAtLeast(analyzedDurationMs)

        // 1. 分位数统计（能量、噪声基底与动态范围）
        val sortedRms = fullRms.copyOf().also { it.sort() }
        val p10 = percentile(sortedRms, 0.10f)
        val p25 = percentile(sortedRms, 0.25f)
        val p50 = percentile(sortedRms, 0.50f)
        val p85 = percentile(sortedRms, 0.85f)
        val p95 = percentile(sortedRms, 0.95f)
        val activePeak = max(p95, 0.005f)

        // 2. 起音强度包络（半波整流的多频带正向能量差分）
        val onset = FloatArray(n)
        var onsetSum = 0f
        var onsetSqSum = 0f
        for (i in 1 until n) {
            val dLow = max(0f, lowRms[i] - lowRms[i - 1])
            val dFull = max(0f, fullRms[i] - fullRms[i - 1])
            val dHigh = max(0f, highRms[i] - highRms[i - 1])
            val o = 0.60f * dLow + 0.25f * dFull + 0.15f * dHigh
            onset[i] = o
            onsetSum += o
            onsetSqSum += o * o
        }
        val onsetMean = if (n > 1) onsetSum / (n - 1) else 0f
        val onsetStd = if (n > 1) sqrt(max(0f, onsetSqSum / (n - 1) - onsetMean * onsetMean)) else 0f
        val onsetThreshold = onsetMean + onsetStd * 0.75f
        var activeOnsets = 0
        var lastOnsetFrame = -4
        for (i in 1 until n) {
            if (onset[i] > onsetThreshold && onset[i] > 0.003f && i - lastOnsetFrame >= 4) {
                activeOnsets++
                lastOnsetFrame = i
            }
        }
        val onsetDensityPerSec = activeOnsets.toFloat() / max(1f, analyzedDurationMs / 1000f)

        // 3. BPM 与拍点相位估算（加权自相关 + 抛物线插值 + 倍频先验）
        val tempo = estimateTempo(onset, safeFrameMs)

        // 4. 静音边界与前/尾奏切入点检测
        val silenceThreshold = max(max(p95 * 0.045f, p10 * 2.2f), 0.0035f)
        val firstSoundFrame = findFirstSustainedFrame(fullRms, silenceThreshold, forward = true)
        val lastSoundFrame = findFirstSustainedFrame(fullRms, silenceThreshold, forward = false)
        val headSilenceMs = if (firstSoundFrame >= 0) firstSoundFrame.toLong() * safeFrameMs else 0L
        val tailSilenceMs = if (lastSoundFrame >= 0) {
            (safeDurationMs - (lastSoundFrame + 1L) * safeFrameMs).coerceAtLeast(0L)
        } else {
            0L
        }

        val introInfo = detectIntroCue(fullRms, firstSoundFrame.coerceAtLeast(0), p50, safeFrameMs, safeDurationMs)
        val outroInfo = detectOutroCue(
            fullRms = fullRms,
            lastSoundFrame = if (lastSoundFrame >= 0) lastSoundFrame else n - 1,
            bodyMedian = p50,
            frameMs = safeFrameMs,
            durationMs = safeDurationMs,
        )

        // 5. 能量、明亮度/效价、动态范围与情绪分类
        val crest = if (p50 > 0.005f) (globalPeak / p50).coerceIn(1f, 8f) else 2f
        val dynamicRange = ((p95 - p25) / activePeak).coerceIn(0f, 1f)

        // 响度分量 + 打击密度分量 -> 感知能量
        val loudnessScore = ((p85 * 0.65f + p50 * 0.35f) / 0.34f).coerceIn(0f, 1f)
        val rhythmScore = (onsetDensityPerSec / 3.8f).coerceIn(0f, 1f)
        val energy = (loudnessScore * 0.62f + rhythmScore * 0.38f).coerceIn(0f, 1f)

        val avgLow = average(lowRms)
        val avgHigh = average(highRms)
        val avgZcr = average(zcr)
        val brightness = if (avgLow + avgHigh > 0.0005f) {
            (avgHigh / (avgLow + avgHigh)).coerceIn(0f, 1f)
        } else {
            0.5f
        }
        val zcrNorm = (avgZcr / 0.22f).coerceIn(0f, 1f)
        val tempoNorm = tempo.bpm?.let { ((it - 65f) / 95f).coerceIn(0f, 1f) } ?: 0.5f
        val punchiness = (1f - (crest - 1.8f) / 5.5f).coerceIn(0f, 1f)
        val valence = (brightness * 0.38f + zcrNorm * 0.22f + tempoNorm * 0.28f + punchiness * 0.12f)
            .coerceIn(0f, 1f)

        val mood = classifyMood(energy = energy, valence = valence, dynamicRange = dynamicRange)

        return TrackAudioProfile(
            mediaId = mediaId,
            durationMs = safeDurationMs,
            bpm = tempo.bpm,
            bpmConfidence = tempo.confidence,
            energy = energy,
            valence = valence,
            dynamicRange = dynamicRange,
            mood = mood,
            introCueMs = introInfo.cueMs,
            outroCueMs = outroInfo.cueMs,
            headSilenceMs = headSilenceMs,
            tailSilenceMs = tailSilenceMs,
            beatPhaseMs = tempo.beatPhaseMs,
            introEnergySlope = introInfo.slope,
            outroEnergySlope = outroInfo.slope,
            source = AnalysisSource.AUDIO_PCM,
            updatedAtMs = updatedAtMs,
        )
    }

    /**
     * 将可选外部情绪/风格标签软融合进音频画像，避免覆盖真实声学事实。
     */
    fun applyMoodHint(profile: TrackAudioProfile, hint: SongMoodHint?): TrackAudioProfile {
        if (hint == null || hint.isEmpty) return profile
        val tokens = (hint.moods + hint.styles + hint.scenes).joinToString(" ").lowercase()
        var energyDelta = 0f
        var valenceDelta = 0f
        var matches = 0

        if (containsAny(tokens, "燃", "激情", "高能", "动感", "热血", "兴奋", "蹦迪", "运动", "健身", "party", "workout", "energetic", "dance", "edm", "electronic", "house", "techno", "rock", "metal", "trap", "drum")) {
            energyDelta += 0.18f
            matches++
        }
        if (containsAny(tokens, "快乐", "欢快", "开心", "明亮", "治愈", "甜", "轻快", "夏日", "happy", "joy", "upbeat", "bright", "sunny", "cheerful", "pop")) {
            valenceDelta += 0.18f
            matches++
        }
        if (containsAny(tokens, "伤感", "悲伤", "失恋", "孤独", "压抑", "忧郁", "emo", "深夜", "sad", "melanchol", "lonely", "heartbreak", "blue", "dark")) {
            valenceDelta -= 0.22f
            energyDelta -= 0.08f
            matches++
        }
        if (containsAny(tokens, "安静", "舒缓", "助眠", "放松", "温柔", "冥想", "轻音乐", "纯音乐", "钢琴", "ballad", "calm", "chill", "sleep", "relax", "ambient", "acoustic", "piano", "lo-fi", "lofi")) {
            energyDelta -= 0.18f
            matches++
        }
        if (containsAny(tokens, "温暖", "浪漫", "惬意", "午后", "民谣", "warm", "romantic", "cozy", "folk", "soft")) {
            valenceDelta += 0.10f
            energyDelta -= 0.06f
            matches++
        }
        if (matches == 0) return profile

        val weight = if (profile.source == AnalysisSource.AUDIO_PCM) 0.55f else 1.0f
        val newEnergy = (profile.energy + energyDelta * weight).coerceIn(0f, 1f)
        val newValence = (profile.valence + valenceDelta * weight).coerceIn(0f, 1f)
        return profile.copy(
            energy = newEnergy,
            valence = newValence,
            mood = classifyMood(newEnergy, newValence, profile.dynamicRange),
        )
    }

    internal fun classifyMood(energy: Float, valence: Float, dynamicRange: Float): TrackMood = when {
        energy >= 0.64f && valence >= 0.60f -> TrackMood.EUPHORIC
        energy >= 0.64f && valence <= 0.42f -> TrackMood.INTENSE
        energy >= 0.56f -> TrackMood.ENERGETIC
        energy <= 0.40f && valence <= 0.40f -> TrackMood.MELANCHOLIC
        energy <= 0.44f && valence >= 0.58f -> TrackMood.WARM
        energy <= 0.40f && dynamicRange >= 0.35f -> TrackMood.CALM
        energy <= 0.36f -> TrackMood.CALM
        else -> TrackMood.NEUTRAL
    }

    private data class TempoEstimate(
        val bpm: Float?,
        val confidence: Float,
        val beatPhaseMs: Long,
    )

    private fun estimateTempo(onset: FloatArray, frameMs: Int): TempoEstimate {
        val n = onset.size
        // 只用最多中段 120s 的 onset 做自相关，保证精度与速度平衡
        val maxWindow = (120_000 / frameMs).coerceAtLeast(160)
        val start = if (n > maxWindow) (n - maxWindow) / 3 else 0
        val end = min(n, start + maxWindow)
        val len = end - start
        if (len < 120) return TempoEstimate(null, 0f, 0L)

        // 去均值并计算能量
        var mean = 0.0
        for (i in start until end) mean += onset[i]
        mean /= len
        var variance = 0.0
        val centered = FloatArray(len)
        for (i in 0 until len) {
            val v = (onset[start + i] - mean).toFloat()
            centered[i] = v
            variance += (v * v).toDouble()
        }
        if (variance < 1e-5) return TempoEstimate(null, 0f, 0L)

        val minLag = ((60_000f / 190f) / frameMs).toInt().coerceAtLeast(4)
        val maxLag = ((60_000f / 60f) / frameMs).toInt().coerceAtMost(len / 3)
        if (maxLag <= minLag + 2) return TempoEstimate(null, 0f, 0L)

        val ac = FloatArray(maxLag + 2)
        val weighted = FloatArray(maxLag + 2)
        val allValues = ArrayList<Float>(maxLag - minLag + 1)

        var bestLag = minLag
        var bestWeighted = Float.NEGATIVE_INFINITY
        for (lag in minLag..maxLag) {
            var sum = 0.0
            val count = len - lag
            var i = 0
            while (i < count) {
                sum += (centered[i] * centered[i + lag]).toDouble()
                i++
            }
            val raw = (sum / count).toFloat()
            // 叠加倍滞后（2*lag）以增强节拍稳定性、抑制半拍噪峰
            val dblBonus = if (lag * 2 < len - 1) {
                var dSum = 0.0
                val dCount = len - lag * 2
                var j = 0
                while (j < dCount) {
                    dSum += (centered[j] * centered[j + lag * 2]).toDouble()
                    j++
                }
                max(0f, (dSum / dCount).toFloat()) * 0.35f
            } else {
                0f
            }
            val score = raw + dblBonus
            ac[lag] = raw
            val bpm = 60_000f / (lag * frameMs)
            val logDist = ln((bpm / 118f).toDouble()).toFloat()
            val prior = exp((-0.5f * (logDist / 0.42f) * (logDist / 0.42f)).toDouble()).toFloat()
            val w = max(0f, score) * (0.55f + 0.45f * prior)
            weighted[lag] = w
            allValues += max(0f, score)
            if (w > bestWeighted) {
                bestWeighted = w
                bestLag = lag
            }
        }

        if (bestWeighted <= 0f || allValues.isEmpty()) return TempoEstimate(null, 0f, 0L)
        val sortedAll = allValues.toFloatArray().also { it.sort() }
        val medianScore = sortedAll[sortedAll.size / 2]

        // 抛物线插值获得亚帧级 BPM 精度
        val refinedLag = if (bestLag in (minLag + 1) until maxLag) {
            val y0 = weighted[bestLag - 1]
            val y1 = weighted[bestLag]
            val y2 = weighted[bestLag + 1]
            val denom = (y0 - 2f * y1 + y2)
            if (abs(denom) > 1e-7f) {
                (bestLag + 0.5f * (y0 - y2) / denom).coerceIn(minLag.toFloat(), maxLag.toFloat())
            } else {
                bestLag.toFloat()
            }
        } else {
            bestLag.toFloat()
        }

        val bpm = (60_000f / (refinedLag * frameMs)).coerceIn(60f, 190f)
        val peakRatio = if (medianScore > 1e-6f) weighted[bestLag] / medianScore else 2.5f
        val normVar = (variance / len).toFloat()
        val rawNormPeak = (ac[bestLag] / max(normVar, 1e-6f)).coerceIn(0f, 1f)
        val confidence = ((peakRatio - 1.15f) / 3.0f).coerceIn(0f, 0.7f) * 0.65f +
            rawNormPeak * 0.55f
        val clampedConfidence = confidence.coerceIn(0f, 1f)

        // 拍点相位：搜索使 onset 网格能量最大的起始偏移
        val periodFrames = refinedLag.roundToLong().toInt().coerceIn(minLag, maxLag)
        var bestPhase = 0
        var bestPhaseEnergy = -1f
        for (phase in 0 until periodFrames) {
            var pEnergy = 0f
            var idx = phase
            while (idx < n) {
                pEnergy += onset[idx]
                idx += periodFrames
            }
            if (pEnergy > bestPhaseEnergy) {
                bestPhaseEnergy = pEnergy
                bestPhase = phase
            }
        }

        return TempoEstimate(
            bpm = bpm,
            confidence = clampedConfidence,
            beatPhaseMs = bestPhase.toLong() * frameMs,
        )
    }

    private data class CueInfo(val cueMs: Long, val slope: Float)

    private fun findFirstSustainedFrame(
        rms: FloatArray,
        threshold: Float,
        forward: Boolean,
    ): Int {
        if (rms.size < 2) return -1
        if (forward) {
            for (i in 0 until rms.size - 1) {
                if (rms[i] >= threshold && rms[i + 1] >= threshold) return i
            }
        } else {
            for (i in rms.lastIndex downTo 1) {
                if (rms[i] >= threshold && rms[i - 1] >= threshold) return i
            }
        }
        return -1
    }

    private fun detectIntroCue(
        rms: FloatArray,
        firstSoundFrame: Int,
        bodyMedian: Float,
        frameMs: Int,
        durationMs: Long,
    ): CueInfo {
        val headMs = firstSoundFrame.toLong() * frameMs
        val maxIntroSkipMs = min(14_000L, (durationMs * 0.12).toLong())
        if (durationMs < 20_000L || bodyMedian <= 0.005f) {
            return CueInfo(headMs.coerceAtMost(maxIntroSkipMs), 0f)
        }
        // 取开头 4 秒内的能量爬升斜率
        val slopeEnd = min(rms.lastIndex, firstSoundFrame + (4_000 / frameMs))
        val earlyAvg = windowMean(rms, firstSoundFrame, min(rms.lastIndex, firstSoundFrame + (1_000 / frameMs)))
        val laterAvg = windowMean(rms, max(firstSoundFrame, slopeEnd - (1_000 / frameMs)), slopeEnd)
        val slope = ((laterAvg - earlyAvg) / max(bodyMedian, 0.01f)).coerceIn(-2f, 2f)

        // 如果开头一上来就有足够能量（冷启动鼓点/人声），不要裁掉开头！
        if (earlyAvg >= bodyMedian * 0.45f) {
            return CueInfo(headMs.coerceAtMost(maxIntroSkipMs), slope)
        }

        // 否则寻找能量首次稳定达到主体 32% 的位置作为柔和切入点
        val entryThreshold = max(bodyMedian * 0.32f, 0.01f)
        val maxFrame = min(rms.lastIndex, (maxIntroSkipMs / frameMs).toInt())
        val sustainNeed = max(3, 350 / frameMs)
        var run = 0
        for (i in firstSoundFrame..maxFrame) {
            if (rms[i] >= entryThreshold) {
                run++
                if (run >= sustainNeed) {
                    val cueFrame = (i - sustainNeed + 1).coerceAtLeast(firstSoundFrame)
                    return CueInfo(cueFrame.toLong() * frameMs, slope)
                }
            } else {
                run = 0
            }
        }
        return CueInfo(headMs.coerceAtMost(maxIntroSkipMs), slope)
    }

    private fun detectOutroCue(
        fullRms: FloatArray,
        lastSoundFrame: Int,
        bodyMedian: Float,
        frameMs: Int,
        durationMs: Long,
    ): CueInfo {
        val lastSoundMs = ((lastSoundFrame + 1L) * frameMs).coerceAtMost(durationMs)
        if (durationMs < 20_000L || bodyMedian <= 0.005f) {
            return CueInfo((lastSoundMs - 2_500L).coerceAtLeast(0L), 0f)
        }
        val earliestOutroMs = (durationMs - min(28_000L, (durationMs * 0.22).toLong())).coerceAtLeast(0L)
        val earliestOutroFrame = ((earliestOutroMs / frameMs).toInt()).coerceIn(0, lastSoundFrame)

        // 尾奏能量斜率（最后 8 秒内前后对比）
        val slopeStart = max(earliestOutroFrame, lastSoundFrame - (8_000 / frameMs))
        val tailEarlyAvg = windowMean(fullRms, slopeStart, min(lastSoundFrame, slopeStart + (2_500 / frameMs)))
        val tailLateAvg = windowMean(fullRms, max(slopeStart, lastSoundFrame - (2_500 / frameMs)), lastSoundFrame)
        val slope = ((tailLateAvg - tailEarlyAvg) / max(bodyMedian, 0.01f)).coerceIn(-2f, 2f)

        // 从最后有效声往前找主体能量的最后一个持续支撑点（低于主体 52% 视为进入尾奏衰减）
        val bodyThreshold = max(bodyMedian * 0.52f, 0.01f)
        val sustainNeed = max(4, 400 / frameMs)
        var run = 0
        var lastBodyFrame = -1
        for (i in lastSoundFrame downTo earliestOutroFrame) {
            if (fullRms[i] >= bodyThreshold) {
                run++
                if (run >= sustainNeed) {
                    lastBodyFrame = i + sustainNeed - 1
                    break
                }
            } else {
                run = 0
            }
        }

        val rawCueMs = if (lastBodyFrame >= 0) {
            // 在主体尾声后预留约 600ms 余韵再启动交叉淡化，听感更自然
            (lastBodyFrame.toLong() * frameMs + 600L).coerceAtMost(lastSoundMs)
        } else {
            (lastSoundMs - 3_500L).coerceAtLeast(earliestOutroMs)
        }
        val safeCueMs = rawCueMs.coerceIn(earliestOutroMs, (durationMs - 500L).coerceAtLeast(0L))
        return CueInfo(safeCueMs, slope)
    }

    private fun windowMean(arr: FloatArray, from: Int, toInclusive: Int): Float {
        if (arr.isEmpty() || toInclusive < from) return 0f
        val start = from.coerceIn(0, arr.lastIndex)
        val end = toInclusive.coerceIn(start, arr.lastIndex)
        var sum = 0f
        for (i in start..end) sum += arr[i]
        return sum / (end - start + 1)
    }

    private fun average(arr: FloatArray): Float {
        if (arr.isEmpty()) return 0f
        var sum = 0f
        for (v in arr) sum += v
        return sum / arr.size
    }

    private fun percentile(sorted: FloatArray, q: Float): Float {
        if (sorted.isEmpty()) return 0f
        val idx = (sorted.lastIndex * q.coerceIn(0f, 1f)).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    private fun containsAny(text: String, vararg keys: String): Boolean =
        keys.any { text.contains(it) }
}
