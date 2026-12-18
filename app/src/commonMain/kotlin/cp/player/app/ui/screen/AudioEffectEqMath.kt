package cp.player.app.ui.screen

import androidx.compose.ui.unit.dp
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqFilterType
import cp.player.core.playback.FlickPeqMapper
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal const val GAIN_EPSILON = 0.05f
internal const val FREQ_EPSILON_HZ = 1f

internal fun List<EqBand>.replaceAt(index: Int, band: EqBand): List<EqBand> =
    mapIndexed { i, existing -> if (i == index) band else existing }

internal const val CURVE_SAMPLE_COUNT = 128

/** GRAPH 视图几何常量：推子列与穿球曲线共用同一组坐标，改这里两边同步变，不会漂。 */
internal val GRAPH_TRACK_HEIGHT = 218.dp
internal val GRAPH_GAIN_LABEL_HEIGHT = 18.dp
internal val GRAPH_COLUMN_GAP = 4.dp

internal const val PEQ_CURVE_Q = 1f

private const val PEQ_SAMPLE_RATE = 48000f

internal val FREQUENCY_TICKS = listOf(100f to "100 Hz", 1000f to "1 kHz", 10000f to "10 kHz")

/**
 * 前级增益量化：夹到合法区间、按 [AudioEffectConfig.PREAMP_STEP_DB] 吸附，并在
 * ±半步以内归零。
 *
 * 归零是为了让「拖回中间」真的回到 0 dB：浮点滑杆停在 +0.3 dB 时，用户看到的是
 * 一个几乎没意义的数字，而 `anyFeatureEnabled` 会因此挂着一条效果链。
 */
internal fun quantizePreampDb(db: Float): Float {
    if (!db.isFinite()) return 0f
    val step = AudioEffectConfig.PREAMP_STEP_DB
    val clamped = db.coerceIn(AudioEffectConfig.PREAMP_MIN_DB, AudioEffectConfig.PREAMP_MAX_DB)
    val snapped = (clamped / step).roundToInt() * step
    return if (abs(snapped) < step / 2f) 0f else snapped
}

internal fun quantizeQ(q: Float): Float = (q * 100f).roundToInt() / 100f

internal fun formatQ(q: Float): String = formatTwoDecimals(quantizeQ(q))

internal fun formatBw(bw: Float): String = formatTwoDecimals(bw)

private fun formatTwoDecimals(value: Float): String {
    val scaled = (value * 100f).roundToInt()
    val whole = scaled / 100
    val frac = abs(scaled % 100)
    return "$whole.${frac.toString().padStart(2, '0')}"
}

internal fun starRotationDegrees(gainDb: Float): Float {
    val ratio = ((gainDb - EqBand.EQ_GAIN_MIN_DB) /
        (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
    return ratio * 360f
}

internal fun faderHapticStep(gainDb: Float): Int = (gainDb * 2f).roundToInt()

internal fun peqFrequencyRatio(hz: Float): Float {
    val lo = log10(EqBand.EQ_FREQ_MIN_HZ)
    val hi = log10(EqBand.EQ_FREQ_MAX_HZ)
    val clamped = hz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
    return ((log10(clamped) - lo) / (hi - lo)).coerceIn(0f, 1f)
}

internal fun peqFrequencyFromRatio(ratio: Float): Float {
    val lo = log10(EqBand.EQ_FREQ_MIN_HZ)
    val hi = log10(EqBand.EQ_FREQ_MAX_HZ)
    val t = ratio.coerceIn(0f, 1f)
    return 10f.pow(lo + (hi - lo) * t)
        .roundToInt()
        .toFloat()
        .coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
}

internal fun peqQRatio(q: Float): Float {
    val lo = ln(EqBand.EQ_Q_MIN)
    val hi = ln(EqBand.EQ_Q_MAX)
    val clamped = q.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
    return ((ln(clamped) - lo) / (hi - lo)).coerceIn(0f, 1f)
}

internal fun peqQFromRatio(ratio: Float): Float {
    val lo = ln(EqBand.EQ_Q_MIN)
    val hi = ln(EqBand.EQ_Q_MAX)
    val t = ratio.coerceIn(0f, 1f)
    return exp(lo + (hi - lo) * t).coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
}

internal fun computeAutoQs(bands: List<EqBand>): FloatArray {
    if (bands.isEmpty()) return FloatArray(0)
    val sortedFreqs = bands.map { it.frequencyHz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ) }.sorted()
    return FloatArray(bands.size) { i ->
        val freq = bands[i].frequencyHz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
        val pos = sortedFreqs.indexOf(freq).coerceIn(0, sortedFreqs.lastIndex)
        FlickPeqMapper.qForBand(sortedFreqs, pos)
    }
}

internal fun peakingBandResponseDb(
    hz: Float,
    centerHz: Float,
    gainDb: Float,
    q: Float = PEQ_CURVE_Q,
    sampleRate: Float = PEQ_SAMPLE_RATE,
): Float = bandResponseDb(
    hz = hz,
    band = EqBand(gainDb = gainDb, frequencyHz = centerHz, type = EqFilterType.PEAKING, q = q),
    effectiveQ = q,
    sampleRate = sampleRate,
)

internal fun bandResponseDb(
    hz: Float,
    band: EqBand,
    effectiveQ: Float,
    sampleRate: Float = PEQ_SAMPLE_RATE,
): Float {
    if (band.type.gainBased && abs(band.gainDb) < 1e-3f) return 0f
    val f0 = band.frequencyHz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
        .coerceAtMost(sampleRate / 2f - 1f)
    val q = effectiveQ.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
    val w0 = 2f * PI.toFloat() * f0 / sampleRate
    val cosW0 = cos(w0)
    val sinW0 = sin(w0)
    val alpha = sinW0 / (2f * q)

    val b0: Float
    val b1: Float
    val b2: Float
    val a0: Float
    val a1: Float
    val a2: Float

    when (band.type) {
        EqFilterType.PEAKING -> {
            val a = 10f.pow(band.gainDb / 40f)
            b0 = 1f + alpha * a
            b1 = -2f * cosW0
            b2 = 1f - alpha * a
            a0 = 1f + alpha / a
            a1 = -2f * cosW0
            a2 = 1f - alpha / a
        }
        EqFilterType.LOW_SHELF -> {
            val a = 10f.pow(band.gainDb / 40f)
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            b0 = a * ((a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha)
            b1 = 2f * a * ((a - 1f) - (a + 1f) * cosW0)
            b2 = a * ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha)
            a0 = (a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha
            a1 = -2f * ((a - 1f) + (a + 1f) * cosW0)
            a2 = (a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha
        }
        EqFilterType.HIGH_SHELF -> {
            val a = 10f.pow(band.gainDb / 40f)
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            b0 = a * ((a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha)
            b1 = -2f * a * ((a - 1f) + (a + 1f) * cosW0)
            b2 = a * ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha)
            a0 = (a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha
            a1 = 2f * ((a - 1f) - (a + 1f) * cosW0)
            a2 = (a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha
        }
        EqFilterType.LOW_PASS -> {
            b0 = (1f - cosW0) / 2f
            b1 = 1f - cosW0
            b2 = (1f - cosW0) / 2f
            a0 = 1f + alpha
            a1 = -2f * cosW0
            a2 = 1f - alpha
        }
        EqFilterType.HIGH_PASS -> {
            b0 = (1f + cosW0) / 2f
            b1 = -(1f + cosW0)
            b2 = (1f + cosW0) / 2f
            a0 = 1f + alpha
            a1 = -2f * cosW0
            a2 = 1f - alpha
        }
        EqFilterType.NOTCH -> {
            b0 = 1f
            b1 = -2f * cosW0
            b2 = 1f
            a0 = 1f + alpha
            a1 = -2f * cosW0
            a2 = 1f - alpha
        }
    }

    val w = 2f * PI.toFloat() * hz / sampleRate
    val cosW = cos(w)
    val sinW = sin(w)
    val cos2W = cos(2f * w)
    val sin2W = sin(2f * w)

    val numRe = b0 + b1 * cosW + b2 * cos2W
    val numIm = -(b1 * sinW + b2 * sin2W)
    val denRe = a0 + a1 * cosW + a2 * cos2W
    val denIm = -(a1 * sinW + a2 * sin2W)
    val num = numRe * numRe + numIm * numIm
    val den = denRe * denRe + denIm * denIm
    if (den <= 1e-12f || num <= 1e-12f) return EqBand.EQ_GAIN_MIN_DB
    return 10f * log10(num / den)
}

internal fun peqResponseDb(bands: List<EqBand>, hz: Float): Float {
    val autoQs = computeAutoQs(bands)
    var sum = 0f
    bands.forEachIndexed { index, band ->
        sum += bandResponseDb(hz, band, band.q ?: autoQs[index])
    }
    return sum
}

internal fun samplePeqResponse(bands: List<EqBand>, count: Int): FloatArray {
    if (count <= 0) return FloatArray(0)
    val autoQs = computeAutoQs(bands)
    fun responseAt(hz: Float): Float {
        var sum = 0f
        bands.forEachIndexed { index, band ->
            sum += bandResponseDb(hz, band, band.q ?: autoQs[index])
        }
        return sum
    }
    if (count == 1) {
        return floatArrayOf(
            responseAt(sqrt(EqBand.EQ_FREQ_MIN_HZ * EqBand.EQ_FREQ_MAX_HZ)),
        )
    }
    val lo = log10(EqBand.EQ_FREQ_MIN_HZ)
    val hi = log10(EqBand.EQ_FREQ_MAX_HZ)
    return FloatArray(count) { index ->
        val t = index / (count - 1).toFloat()
        responseAt(10f.pow(lo + (hi - lo) * t))
    }
}

internal fun faderGainFromDrag(startGainDb: Float, accumulatedPx: Float, trackPx: Float): Float {
    if (trackPx <= 0f) return quantizeGainDb(startGainDb)
    val spanDb = EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB
    return quantizeGainDb(startGainDb - accumulatedPx / trackPx * spanDb)
}

internal fun faderGainAtY(y: Float, trackPx: Float): Float {
    if (trackPx <= 0f) return 0f
    val spanDb = EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB
    val ratio = 1f - (y / trackPx).coerceIn(0f, 1f)
    return quantizeGainDb(EqBand.EQ_GAIN_MIN_DB + ratio * spanDb)
}

internal fun quantizeGainDb(db: Float): Float {
    val clamped = db.coerceIn(EqBand.EQ_GAIN_MIN_DB, EqBand.EQ_GAIN_MAX_DB)
    return (clamped * 10f).roundToInt() / 10f
}

private fun formatHzNumber(hz: Float): String =
    if (hz >= 1000f) {
        val k = hz / 1000f
        if (abs(k - k.roundToInt()) < 0.05f) "${k.roundToInt()}" else round1(k)
    } else {
        "${hz.roundToInt()}"
    }

internal fun formatHz(hz: Float): String =
    if (hz >= 1000f) "${formatHzNumber(hz)} kHz" else "${formatHzNumber(hz)} Hz"

internal fun formatHzShort(hz: Float): String =
    if (hz >= 1000f) "${formatHzNumber(hz)}k" else formatHzNumber(hz)

internal fun formatGain(db: Float): String {
    val tenths = (db * 10f).roundToInt()
    val sign = if (tenths > 0) "+" else ""
    return "$sign${round1(db)}"
}

internal fun formatGainShort(db: Float): String {
    val rounded = db.roundToInt()
    return if (rounded > 0) "+$rounded" else "$rounded"
}

internal fun round1(value: Float): String {
    val scaled = (value * 10f).roundToInt()
    val whole = scaled / 10
    val frac = abs(scaled % 10)
    return "$whole.$frac"
}
