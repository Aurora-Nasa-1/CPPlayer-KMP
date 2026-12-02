package cp.player.app.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 标准标题栏下 macOS 红绿灯按钮组总宽（14dp 左内距 + 3×12dp 圆 + 2×8dp 间距 + 6dp 右内距）。 */
internal val MacosTrafficLightsWidth: Dp = 72.dp

private val TrafficCloseFill = Color(0xFFFF5F57)
private val TrafficCloseBorder = Color(0xFFE0443E)
private val TrafficCloseGlyph = Color(0xFF4D0000)

private val TrafficMinFill = Color(0xFFFEBC2E)
private val TrafficMinBorder = Color(0xFFD89E24)
private val TrafficMinGlyph = Color(0xFF623F00)

private val TrafficZoomFill = Color(0xFF28C840)
private val TrafficZoomBorder = Color(0xFF1AAB29)
private val TrafficZoomGlyph = Color(0xFF004D0F)

private val TrafficDisabledFill = Color(0x40808080)
private val TrafficDisabledBorder = Color(0x30808080)

private enum class TrafficLightGlyph { CLOSE, MINIMIZE, ZOOM }

/**
 * macOS 原生风格左上角红绿灯窗口控制组（关闭 / 最小化 / 缩放或全屏）。
 *
 * 鼠标悬停到整组任意一颗钮上时，三颗钮同时显示对应符号（与 macOS Aqua 规则一致）。
 */
@Composable
internal fun MacosTrafficLights(
    onClose: () -> Unit,
    onMinimize: () -> Unit,
    onZoom: (() -> Unit)?,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val groupInteraction = remember { MutableInteractionSource() }
    val groupHovered by groupInteraction.collectIsHoveredAsState()

    val dotSize = if (compact) 11.dp else 12.dp
    val spacing = if (compact) 6.dp else 8.dp
    val startPad = if (compact) 4.dp else 14.dp
    val endPad = if (compact) 6.dp else 6.dp

    Row(
        modifier = modifier
            .hoverable(groupInteraction)
            .padding(start = startPad, end = endPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        TrafficLightDot(
            size = dotSize,
            fill = TrafficCloseFill,
            border = TrafficCloseBorder,
            glyphColor = TrafficCloseGlyph,
            glyph = TrafficLightGlyph.CLOSE,
            showGlyph = groupHovered,
            enabled = true,
            label = "关闭",
            onClick = onClose,
        )
        TrafficLightDot(
            size = dotSize,
            fill = TrafficMinFill,
            border = TrafficMinBorder,
            glyphColor = TrafficMinGlyph,
            glyph = TrafficLightGlyph.MINIMIZE,
            showGlyph = groupHovered,
            enabled = true,
            label = "最小化",
            onClick = onMinimize,
        )
        TrafficLightDot(
            size = dotSize,
            fill = if (onZoom != null) TrafficZoomFill else TrafficDisabledFill,
            border = if (onZoom != null) TrafficZoomBorder else TrafficDisabledBorder,
            glyphColor = TrafficZoomGlyph,
            glyph = TrafficLightGlyph.ZOOM,
            showGlyph = groupHovered && onZoom != null,
            enabled = onZoom != null,
            label = "缩放",
            onClick = { onZoom?.invoke() },
        )
    }
}

@Composable
private fun TrafficLightDot(
    size: Dp,
    fill: Color,
    border: Color,
    glyphColor: Color,
    glyph: TrafficLightGlyph,
    showGlyph: Boolean,
    enabled: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(fill)
            .border(width = 0.5.dp, color = border, shape = CircleShape)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (showGlyph) {
            Canvas(modifier = Modifier.size(size)) {
                val w = this.size.width
                val h = this.size.height
                val stroke = (w * 0.13f).coerceAtLeast(1f)
                when (glyph) {
                    TrafficLightGlyph.CLOSE -> {
                        val pad = w * 0.29f
                        drawLine(glyphColor, Offset(pad, pad), Offset(w - pad, h - pad), strokeWidth = stroke, cap = StrokeCap.Round)
                        drawLine(glyphColor, Offset(w - pad, pad), Offset(pad, h - pad), strokeWidth = stroke, cap = StrokeCap.Round)
                    }
                    TrafficLightGlyph.MINIMIZE -> {
                        val pad = w * 0.24f
                        drawLine(glyphColor, Offset(pad, h / 2f), Offset(w - pad, h / 2f), strokeWidth = stroke, cap = StrokeCap.Round)
                    }
                    TrafficLightGlyph.ZOOM -> {
                        val pad = w * 0.27f
                        val leg = w * 0.30f
                        val topLeft = Path().apply {
                            moveTo(pad, pad + leg)
                            lineTo(pad, pad)
                            lineTo(pad + leg, pad)
                            close()
                        }
                        val bottomRight = Path().apply {
                            moveTo(w - pad, h - pad - leg)
                            lineTo(w - pad, h - pad)
                            lineTo(w - pad - leg, h - pad)
                            close()
                        }
                        drawPath(topLeft, glyphColor)
                        drawPath(bottomRight, glyphColor)
                    }
                }
            }
        }
    }
}
