package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.theme.cpSheetInnerSurface
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

internal const val RT_MIN_DB = -102f
internal const val RT_MAX_DB = 0f
internal const val RT_DB_SPAN = RT_MAX_DB - RT_MIN_DB
internal const val RT_BIN_COUNT = 192
internal const val MIN_ZOOM_SPAN_HZ = 200f

internal val RealColor = Color(0xFF38BDF8)       // 青蓝：真实源信号（重采样前）
internal val ResampledColor = Color(0xFF34D399)  // 翠绿：重采样后输出
internal val DiffNegColor = Color(0xFFFB7185)    // 珊瑚红：OUT < SRC
internal val ScopeBackground = Color(0xFF060A10) // 深空示波器底色
internal val PeakHoldRealColor = Color(0xFF7DD3FC).copy(alpha = 0.55f)
internal val PeakHoldOutColor = Color(0xFF6EE7B7).copy(alpha = 0.55f)

internal enum class RealtimeViewMode {
    CompareResample, // 原始源 (SRC) vs 重采样后 (RES)
    CompareFinal,    // 处理前 (PRE-DSP) vs 最终输出 (FINAL, 同帧零延迟)
    RealOnly,        // 仅原始源 (SRC)
    FinalOnly,       // 仅最终输出 (FINAL)
}

internal enum class RealtimeRenderStyle {
    Curve,
    Bars,
}

internal enum class SmoothingSpeed(val attack: Float, val release: Float, val peakDecayDb: Float) {
    Fast(0.75f, 0.35f, 0.55f),
    Medium(0.50f, 0.18f, 0.28f),
    Slow(0.30f, 0.08f, 0.12f),
}

internal enum class DiffScale(val halfSpanDb: Float, val label: String) {
    Fine(3f, "±3 dB"),
    Standard(12f, "±12 dB"),
    Wide(36f, "±36 dB"),
}

@Composable
internal fun SignalTelemetryCard(
    title: String,
    accent: Color,
    sampleRateHz: Int,
    bitDepth: Int,
    channels: Int,
    peakDb: Float,
    rmsDb: Float,
    cutoffHz: Float,
    isZh: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (compact) 12.dp else 14.dp)
    val formatLine = buildList {
        if (sampleRateHz > 0) {
            add(if (compact) "${rtFmt1(sampleRateHz / 1000f)}k" else "${rtFmt1(sampleRateHz / 1000f)} kHz")
        }
        if (bitDepth > 0) {
            add(if (compact) "${bitDepth}b" else "${bitDepth}-bit")
        }
        if (channels > 0) add("${channels}ch")
    }.joinToString(" · ").ifBlank { "—" }

    Column(
        modifier = modifier
            .clip(shape)
            .background(cpSheetInnerSurface())
            .border(0.8.dp, accent.copy(alpha = 0.26f), shape)
            .padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 8.dp else 9.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!compact) {
                Text(
                    text = formatLine,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = accent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (compact) {
            Text(
                text = formatLine,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MeterBar(label = "PK", db = peakDb, color = accent, compact = compact)
        MeterBar(label = "RMS", db = rmsDb, color = accent.copy(alpha = 0.72f), compact = compact)
        Text(
            text = if (isZh) {
                "截止 ${if (cutoffHz > 0f) rtFormatFreq(cutoffHz) else "—"}"
            } else {
                "Cut ${if (cutoffHz > 0f) rtFormatFreq(cutoffHz) else "—"}"
            },
            fontSize = if (compact) 9.5.sp else 10.sp,
            fontFamily = FontFamily.Monospace,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MeterBar(label: String, db: Float, color: Color, compact: Boolean) {
    val fraction = ((db - RT_MIN_DB) / RT_DB_SPAN).coerceIn(0f, 1f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(if (compact) 19.dp else 22.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(if (compact) 4.dp else 5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.08f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(RoundedCornerShape(50))
                    .background(color),
            )
        }
        Text(
            text = rtFmt1(db),
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(if (compact) 31.dp else 34.dp),
        )
    }
}

@Composable
internal fun RtSegmentedPill(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(cpSheetInnerSurface())
            .padding(2.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (active) colors.primary.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(horizontal = if (compact) 3.dp else 6.dp, vertical = if (compact) 5.dp else 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun RtFilterPill(
    text: String,
    active: Boolean,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) colors.primary.copy(alpha = 0.16f) else cpSheetInnerSurface())
            .border(
                width = 1.dp,
                color = if (active) colors.primary.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(50),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 4.dp else 5.dp),
    ) {
        Text(
            text = text,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> colors.onSurfaceVariant.copy(alpha = 0.38f)
                active -> colors.primary
                else -> colors.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

internal fun rtFreqAt(frac: Float, minHz: Float, maxHz: Float, logScale: Boolean): Float {
    val t = frac.coerceIn(0f, 1f)
    return if (logScale) {
        val lo = minHz.coerceAtLeast(1f)
        val hi = maxHz.coerceAtLeast(lo + 1f)
        lo * (hi / lo).pow(t)
    } else {
        minHz + t * (maxHz - minHz)
    }
}

internal fun rtFracOf(hz: Float, minHz: Float, maxHz: Float, logScale: Boolean): Float {
    if (hz <= minHz) return 0f
    if (hz >= maxHz) return 1f
    return if (logScale) {
        val lo = minHz.coerceAtLeast(1f)
        val hi = maxHz.coerceAtLeast(lo + 1f)
        (ln(hz / lo) / ln(hi / lo)).coerceIn(0f, 1f)
    } else {
        ((hz - minHz) / (maxHz - minHz).coerceAtLeast(1f)).coerceIn(0f, 1f)
    }
}

internal fun rtFormatFreq(hz: Float): String {
    if (hz <= 0f) return "0 Hz"
    return if (hz >= 1000f) "${rtFmt1(hz / 1000f)} kHz" else "${hz.roundToInt()} Hz"
}

internal fun rtFmt1(v: Float): String {
    val scaled = (v * 10f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    return "$sign${absVal / 10}.${absVal % 10}"
}

internal fun resamplerAlgoLabel(code: Int): String = when (code) {
    1 -> "r8brain"
    2 -> "Rubato Septic"
    3 -> "Sinc HQ"
    4 -> "Cubic"
    5 -> "Linear"
    else -> "Auto"
}
