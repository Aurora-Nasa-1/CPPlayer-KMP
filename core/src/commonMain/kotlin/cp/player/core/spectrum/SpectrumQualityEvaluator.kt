package cp.player.core.spectrum

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class SpectrumEvidence { Weak, Moderate }
enum class SpectrumPrecisionEvidence { None, SixteenBitGrid, TwentyFourBitGrid }
enum class SpectrumUpsamplingRisk { None, BandEdgeOnly, CombinedEvidence }

enum class SpectrumLosslessVerdict {
    /** 数据不足或静音/非完整解码，无法判断。 */
    Insufficient,
    /** 有损编码本身，不适用“真假无损”判定，仅展示频宽与信号指标。 */
    LossySource,
    /** 疑似低码率有损转无损（存在稳定陡峭高频截断）。 */
    SuspiciousTranscode,
    /** 疑似升频或 16-bit 补零伪装 24-bit 高解析。 */
    SuspiciousHiRes,
    /** 无损源，未发现明显频宽截断或位深补零迹象（仅供参考，不能证明母带来源）。 */
    ConsistentLossless,
}

enum class SpectrumSignalGrade {
    Unrated,
    Poor,
    Fair,
    HighNeedsReview,
    High,
}

enum class SpectrumSignalIssue {
    IncompleteDecode,
    Silence,
    SustainedRail,
    StrongDc,
    DcOffset,
    MonoCancellation,
    ChannelImbalance,
    StrongCompression,
    LimitedBandwidth,
    SourceResolutionReview,
    BitDepthPadded,
}

data class SpectrumBandEdge(
    val frequencyHz: Float,
    val dropDb: Float,
    val matchingFrames: Int,
    val eligibleFrames: Int,
    val evidence: SpectrumEvidence,
    val possibleUpsampling: Boolean,
)

data class SpectrumQualityReport(
    val verdict: SpectrumLosslessVerdict,
    val grade: SpectrumSignalGrade,
    val issues: List<SpectrumSignalIssue>,
    val isLosslessContainer: Boolean,
    val peakDb: Float?,
    val rmsDb: Float?,
    val crestDb: Float?,
    val balanceDb: Float?,
    val nearFullScale: Boolean,
    val lowCrest: Boolean,
    val channelImbalance: Boolean,
    val severeRailRisk: Boolean,
    val inspectedFrames: Int,
    val activeFrames: Int,
    val bandEdge: SpectrumBandEdge?,
    val precisionEvidence: SpectrumPrecisionEvidence,
    val upsamplingRisk: SpectrumUpsamplingRisk,
    val highBandLevelDb: Float?,
)

private val LOSSLESS_EXTENSIONS = setOf(
    "flac", "wav", "wave", "aiff", "aif", "alac", "ape", "wv", "tta", "tak", "ofr",
)

private val LOSSY_EXTENSIONS = setOf(
    "mp3", "aac", "m4a", "ogg", "opus", "wma", "mp2", "mpc", "vorbis",
)

fun isLikelyLosslessFormat(formatHint: String, path: String = ""): Boolean {
    val ext = formatHint.trim().lowercase().ifBlank {
        path.substringAfterLast('.', "").lowercase()
    }
    return ext in LOSSLESS_EXTENSIONS
}

fun isLikelyLossyFormat(formatHint: String, path: String = ""): Boolean {
    val ext = formatHint.trim().lowercase().ifBlank {
        path.substringAfterLast('.', "").lowercase()
    }
    return ext in LOSSY_EXTENSIONS
}

/**
 * 基于启发式规则的频谱与“真假无损”筛查评估器。
 *
 * 结论仅反映当前文件解码信号的物理特征（高频截断、位深网格、削波、直流偏移、声道相关性），
 * 不能绝对证明录音或母带来源。
 */
fun evaluateSpectrumQuality(
    analysis: AudioSpectrumAnalysis,
    formatHint: String = "",
    filePath: String = "",
): SpectrumQualityReport {
    val lossless = isLikelyLosslessFormat(formatHint, filePath)
    val lossy = isLikelyLossyFormat(formatHint, filePath) && !lossless
    val mono = analysis.channels == 1

    val rmsValues = if (mono) listOf(analysis.leftRmsDb) else listOf(analysis.leftRmsDb, analysis.rightRmsDb)
    val validRms = rmsValues.all { it.isFinite() && it in -120f..6f }
    val rms = if (validRms) {
        (10.0 * log10(rmsValues.sumOf { 10.0.pow(it / 10.0) } / rmsValues.size)).toFloat()
            .takeIf { it > -119f }
    } else null

    val peakValues = if (mono) listOf(analysis.leftPeakDb) else listOf(analysis.leftPeakDb, analysis.rightPeakDb)
    val peak = peakValues.takeIf { it.all { v -> v.isFinite() && v in -120f..6f } }
        ?.maxOrNull()?.takeIf { it > -119f }

    val crest = if (peak != null && rms != null && peak >= rms - 0.1f) {
        (peak - rms).coerceAtLeast(0f)
    } else null

    val balance = if (!mono && validRms && rms != null) {
        analysis.leftRmsDb - analysis.rightRmsDb
    } else null

    val frameCount = analysis.waterfallFrames
    val stride = ceil(frameCount / 192.0).toInt().coerceAtLeast(1)
    val inspected = (0 until frameCount step stride).toList()

    fun frameLevel(idx: Int): Float = if (mono) {
        analysis.leftLevelsDb.getOrElse(idx) { -120f }
    } else {
        max(
            analysis.leftLevelsDb.getOrElse(idx) { -120f },
            analysis.rightLevelsDb.getOrElse(idx) { -120f },
        )
    }

    val loudest = inspected.map { frameLevel(it) }.filter { it.isFinite() }.maxOrNull() ?: -120f
    val activeThreshold = max(-70f, loudest - 35f)
    val active = inspected.filter { frameLevel(it).isFinite() && frameLevel(it) > activeThreshold }

    val coarse = analysis.maxFrequencyHz / (analysis.waterfallBins - 1).coerceAtLeast(1) > 150f
    val enough = analysis.sampleRate > 0 &&
        analysis.durationMs >= 10_000L &&
        active.size >= 12 &&
        rms != null &&
        rms > -70f

    val edge = if (enough && !coarse) {
        findBandEdge(analysis, active, mono)
    } else null

    val precisionEligible = enough &&
        analysis.bitGridMeasured &&
        analysis.sourceBitDepth in 24..32 &&
        analysis.nonzeroSampleCount >= analysis.sampleRate.toLong() * 3L
    val precisionEvidence = if (!precisionEligible) {
        SpectrumPrecisionEvidence.None
    } else when {
        analysis.aligned16SampleCount.toDouble() / analysis.nonzeroSampleCount >= 0.9999 ->
            SpectrumPrecisionEvidence.SixteenBitGrid
        analysis.sourceBitDepth == 32 &&
            analysis.aligned24SampleCount.toDouble() / analysis.nonzeroSampleCount >= 0.9999 ->
            SpectrumPrecisionEvidence.TwentyFourBitGrid
        else -> SpectrumPrecisionEvidence.None
    }

    val upsamplingRisk = when {
        !enough || edge?.possibleUpsampling != true -> SpectrumUpsamplingRisk.None
        precisionEvidence == SpectrumPrecisionEvidence.SixteenBitGrid -> SpectrumUpsamplingRisk.CombinedEvidence
        else -> SpectrumUpsamplingRisk.BandEdgeOnly
    }

    val highBandLevelDb = if (analysis.averageSpectrumDb.size >= 16) {
        val values = analysis.averageSpectrumDb
        val from = (values.lastIndex * 0.88).toInt().coerceIn(0, values.lastIndex)
        val to = (values.lastIndex * 0.98).toInt().coerceIn(from, values.lastIndex)
        values.slice(from..to).filter { it.isFinite() }.sorted().let { it.getOrNull(it.size / 2) }
    } else null

    val nearFullScale = enough && peak != null && peak >= -0.1f
    val lowCrest = enough && crest != null && crest < 6f
    val imbalance = enough && balance != null && abs(balance) >= 6f
    val severeRail = enough &&
        analysis.decodedFrameCount >= analysis.sampleRate.toLong() * 10L &&
        analysis.nearRailFrameCount >= analysis.decodedFrameCount * 0.02 &&
        analysis.sustainedRailFrameCount >= analysis.decodedFrameCount * 0.01 &&
        analysis.sustainedRailRunCount >= 20L

    val issues = mutableListOf<SpectrumSignalIssue>()
    if (!enough) {
        val decodedMs = analysis.decodedFrameCount.toDouble() * 1000.0 / analysis.sampleRate.coerceAtLeast(1)
        when {
            analysis.silentFrameCount >= analysis.decodedFrameCount * 0.99 || rms == null || rms < -90f ->
                issues += SpectrumSignalIssue.Silence
            analysis.durationMs > 0 && abs(decodedMs - analysis.durationMs) > max(1000.0, analysis.durationMs * 0.02) ->
                issues += SpectrumSignalIssue.IncompleteDecode
        }
        return SpectrumQualityReport(
            verdict = SpectrumLosslessVerdict.Insufficient,
            grade = SpectrumSignalGrade.Unrated,
            issues = issues,
            isLosslessContainer = lossless,
            peakDb = peak,
            rmsDb = rms,
            crestDb = crest,
            balanceDb = balance,
            nearFullScale = nearFullScale,
            lowCrest = lowCrest,
            channelImbalance = imbalance,
            severeRailRisk = severeRail,
            inspectedFrames = inspected.size,
            activeFrames = active.size,
            bandEdge = edge,
            precisionEvidence = precisionEvidence,
            upsamplingRisk = upsamplingRisk,
            highBandLevelDb = highBandLevelDb,
        )
    }

    if (severeRail) issues += SpectrumSignalIssue.SustainedRail
    val dc = if (mono) abs(analysis.leftDcOffset) else max(abs(analysis.leftDcOffset), abs(analysis.rightDcOffset))
    val rmsLinear = 10.0.pow(rms / 20.0)
    if (dc >= 0.05 && dc >= rmsLinear * 0.25) issues += SpectrumSignalIssue.StrongDc
    else if (dc >= 0.005 && dc >= rmsLinear * 0.05) issues += SpectrumSignalIssue.DcOffset
    if (!mono && analysis.stereoCorrelation.isFinite() && analysis.stereoCorrelation < -0.5f &&
        analysis.midRmsDb.isFinite() && analysis.midRmsDb < rms - 6f
    ) {
        issues += SpectrumSignalIssue.MonoCancellation
    }
    if (imbalance) issues += SpectrumSignalIssue.ChannelImbalance
    if (crest != null && crest < 4f) issues += SpectrumSignalIssue.StrongCompression
    if (analysis.sampleRate < 32_000 ||
        edge?.let { it.evidence == SpectrumEvidence.Moderate && it.frequencyHz < 14_000f } == true
    ) {
        issues += SpectrumSignalIssue.LimitedBandwidth
    }

    val padded16 = lossless && precisionEvidence == SpectrumPrecisionEvidence.SixteenBitGrid
    if (padded16) issues += SpectrumSignalIssue.BitDepthPadded

    val edgeCutLossless = lossless && edge != null &&
        edge.evidence == SpectrumEvidence.Moderate &&
        edge.frequencyHz < 19_500f &&
        edge.frequencyHz < analysis.maxFrequencyHz * 0.88f

    val sourceReview = lossless && (padded16 || upsamplingRisk != SpectrumUpsamplingRisk.None || edgeCutLossless)
    if (sourceReview) issues += SpectrumSignalIssue.SourceResolutionReview

    val verdict = when {
        lossy -> SpectrumLosslessVerdict.LossySource
        lossless && edgeCutLossless && edge != null && edge.frequencyHz < 18_500f ->
            SpectrumLosslessVerdict.SuspiciousTranscode
        lossless && (padded16 || upsamplingRisk != SpectrumUpsamplingRisk.None || edgeCutLossless) ->
            SpectrumLosslessVerdict.SuspiciousHiRes
        lossless -> SpectrumLosslessVerdict.ConsistentLossless
        edge != null && edge.evidence == SpectrumEvidence.Moderate && edge.frequencyHz < 18_500f ->
            SpectrumLosslessVerdict.SuspiciousTranscode
        else -> SpectrumLosslessVerdict.LossySource
    }

    val grade = when {
        severeRail || SpectrumSignalIssue.StrongDc in issues -> SpectrumSignalGrade.Poor
        issues.any { it != SpectrumSignalIssue.SourceResolutionReview && it != SpectrumSignalIssue.BitDepthPadded } ->
            SpectrumSignalGrade.Fair
        sourceReview -> SpectrumSignalGrade.HighNeedsReview
        else -> SpectrumSignalGrade.High
    }

    return SpectrumQualityReport(
        verdict = verdict,
        grade = grade,
        issues = issues,
        isLosslessContainer = lossless,
        peakDb = peak,
        rmsDb = rms,
        crestDb = crest,
        balanceDb = balance,
        nearFullScale = nearFullScale,
        lowCrest = lowCrest,
        channelImbalance = imbalance,
        severeRailRisk = severeRail,
        inspectedFrames = inspected.size,
        activeFrames = active.size,
        bandEdge = edge,
        precisionEvidence = precisionEvidence,
        upsamplingRisk = upsamplingRisk,
        highBandLevelDb = highBandLevelDb,
    )
}

private fun findBandEdge(
    a: AudioSpectrumAnalysis,
    active: List<Int>,
    mono: Boolean,
): SpectrumBandEdge? {
    val nyquist = a.maxFrequencyHz
    if (a.averageSpectrumDb.size < 16 || a.waterfallBins < 16 || nyquist <= 0f) return null
    val avgStep = nyquist / a.averageSpectrumDb.lastIndex
    val wfStep = nyquist / (a.waterfallBins - 1)
    val width = max(450f, wfStep * 5f)
    val gap = max(avgStep * 2f, wfStep)

    val powers = DoubleArray(a.averageSpectrumDb.size) {
        10.0.pow(a.averageSpectrumDb[it].coerceIn(-120f, 6f) / 10.0)
    }

    fun averageBand(from: Float, to: Float): Float {
        val low = ceil(from / avgStep).toInt().coerceIn(0, powers.lastIndex)
        val high = (to / avgStep).toInt().coerceIn(low, powers.lastIndex)
        var sum = 0.0
        for (i in low..high) sum += powers[i]
        return (10.0 * log10((sum / (high - low + 1)).coerceAtLeast(1e-12))).toFloat()
    }

    var candidate: Float? = null
    var bestDrop = 0f
    val upper = min(30_000f, nyquist - width * 2f)
    val lowerBin = ceil(6_000f / avgStep).toInt()
    val upperBin = (upper / avgStep).toInt()
    if (lowerBin > upperBin) return null

    for (bin in lowerBin..upperBin) {
        val hz = bin * avgStep
        val before = averageBand(hz - width, hz - gap)
        val after = averageBand(hz + gap, hz + width)
        val tail = averageBand(hz + width, hz + width * 2f)
        val drop = before - max(after, tail)
        val start = ((hz - width) / avgStep).toInt().coerceAtLeast(0)
        val end = ((hz - gap) / avgStep).toInt().coerceIn(start, powers.lastIndex)
        val occupied = (start..end).count { a.averageSpectrumDb[it] > before - 12f }
        if (before > -78f && after < -72f && tail < -72f && drop >= 18f && drop > bestDrop &&
            occupied >= (end - start + 1) * 0.6f
        ) {
            candidate = hz
            bestDrop = drop
        }
    }

    val hz = candidate ?: return null
    val lut = DoubleArray(256) { 10.0.pow((it * 120.0 / 255.0 - 120.0) / 10.0) }

    fun frameBand(frame: Int, from: Float, to: Float): Float {
        val low = ceil(from / wfStep).toInt().coerceIn(0, a.waterfallBins - 1)
        val high = (to / wfStep).toInt().coerceIn(low, a.waterfallBins - 1)
        var power = 0.0
        val offset = frame * a.waterfallBins
        for (bin in low..high) {
            val l = lut[a.leftWaterfall[offset + bin].toInt() and 0xFF]
            power += if (mono) l else 0.5 * (l + lut[a.rightWaterfall[offset + bin].toInt() and 0xFF])
        }
        return (10.0 * log10((power / (high - low + 1)).coerceAtLeast(1e-12))).toFloat()
    }

    var eligible = 0
    var matching = 0
    active.forEach { frame ->
        val before = frameBand(frame, hz - width, hz - gap)
        if (before > -78f) {
            eligible++
            val after = frameBand(frame, hz + gap, hz + width * 2f)
            if (after < -72f && before - after >= 18f) matching++
        }
    }

    val supported = eligible >= 12 && eligible >= active.size * 0.4f && matching >= eligible * 0.75f
    val lowerRateBoundary = listOf(8_000f, 11_025f, 12_000f, 16_000f, 22_050f, 24_000f)
        .any { abs(hz - it) <= width }

    return SpectrumBandEdge(
        frequencyHz = hz,
        dropDb = bestDrop,
        matchingFrames = matching,
        eligibleFrames = eligible,
        evidence = if (supported) SpectrumEvidence.Moderate else SpectrumEvidence.Weak,
        possibleUpsampling = supported && a.sampleRate >= 88_200 && lowerRateBoundary,
    )
}
