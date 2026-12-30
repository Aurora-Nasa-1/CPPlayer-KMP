package cp.player.app.ui.lyrics.special

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import cp.player.app.ui.util.DesktopShell
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 全屏雨夜窗户动态背景（分平台实现）。
 *
 * - Desktop：多 Pass Skia SkSL（程序化夜街散景 + 真实高斯模糊 + 持久水雾擦除掩码 + 多层折射雨滴 + 物理主雨滴尾迹）。
 * - Android 13+：AGSL RuntimeShader 实时折射雨滴与雾气散景。
 * - Android 12-：低开销 Canvas 降级渲染（[RainyWindowCanvasFallback]）。
 */
@Composable
expect fun RainyWindowBackdrop(
    config: RainyWindowConfig,
    accentColors: List<Color>,
    playing: Boolean,
    wipeTrigger: Int,
    refogTrigger: Int,
    onPointerInteract: () -> Unit,
    modifier: Modifier = Modifier,
)

/**
 * 跨平台通用降级绘制（用于旧系统、软件渲染回退及测试）。
 * 保持克制的雨夜散景、玻璃雾气与雨滴滑落质感。
 */
@Composable
internal fun RainyWindowCanvasFallback(
    config: RainyWindowConfig,
    accentColors: List<Color>,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val active = playing || config.keepRainingWhenPaused
    var time by remember { mutableFloatStateOf(12f) }

    LaunchedEffect(active, DesktopShell.isWindowHidden) {
        if (!active || DesktopShell.isWindowHidden) return@LaunchedEffect
        var prev = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (prev != 0L) {
                val dt = ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
                time = (time + dt) % 3600f
            }
            prev = now
        }
    }

    val bokehLights = remember {
        val rng = Random(4207)
        List(28) { i ->
            FallbackBokeh(
                x = rng.nextFloat(),
                y = 0.20f + rng.nextFloat() * 0.56f,
                radius = 0.032f + rng.nextFloat() * 0.068f,
                drift = (rng.nextFloat() - 0.5f) * 0.004f,
                phase = rng.nextFloat() * (PI.toFloat() * 2f),
                kind = i % 4,
            )
        }
    }
    val drops = remember {
        val rng = Random(9183)
        List(48) {
            FallbackDrop(
                x = rng.nextFloat(),
                phase = rng.nextFloat(),
                speed = 0.055f + rng.nextFloat() * 0.14f,
                size = 0.55f + rng.nextFloat() * 1.15f,
                wobble = rng.nextFloat() * 6.28f,
            )
        }
    }

    val tint0 = accentColors.getOrElse(0) { Color(0xFF1F3B5C) }
    val tint1 = accentColors.getOrElse(1) { Color(0xFF3E294D) }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val minDim = minOf(w, h)

        // 1. 夜空与湿度渐变
        val skyTop = when (config.tone) {
            WindowTone.MIDNIGHT -> Color(0xFF060B15)
            WindowTone.AMBER -> Color(0xFF100C0F)
            WindowTone.COVER -> Color(
                red = 0.03f + tint0.red * 0.08f,
                green = 0.04f + tint0.green * 0.08f,
                blue = 0.07f + tint0.blue * 0.10f,
            )
        }
        val skyMid = when (config.tone) {
            WindowTone.MIDNIGHT -> Color(0xFF0E1828)
            WindowTone.AMBER -> Color(0xFF21171A)
            WindowTone.COVER -> Color(
                red = 0.05f + tint1.red * 0.14f,
                green = 0.06f + tint1.green * 0.12f,
                blue = 0.10f + tint1.blue * 0.16f,
            )
        }
        drawRect(
            brush = Brush.verticalGradient(
                0f to skyTop,
                0.56f to skyMid,
                0.76f to Color(0xFF0C1018),
                1f to Color(0xFF05070B),
            ),
        )

        // 2. 远处模糊散景光斑
        val warmLamp = Color(0xFFFFB45E)
        val coolHead = Color(0xFFDCEBFF)
        val tailRed = Color(0xFFE04842)
        val neonCyan = when (config.tone) {
            WindowTone.COVER -> tint0.copy(alpha = 1f)
            WindowTone.AMBER -> Color(0xFFFF9040)
            WindowTone.MIDNIGHT -> Color(0xFF4BA8C8)
        }
        bokehLights.forEach { b ->
            val pulse = 0.76f + 0.24f * sin(time * 0.9f + b.phase)
            val cx = ((b.x + time * b.drift) % 1f + 1f) % 1f * w
            val cy = b.y * h
            val r = b.radius * minDim * (0.94f + 0.08f * pulse)
            val baseColor = when (b.kind) {
                0 -> warmLamp
                1 -> tailRed
                2 -> coolHead
                else -> neonCyan
            }
            drawCircle(
                brush = Brush.radialGradient(
                    0f to baseColor.copy(alpha = 0.22f * pulse),
                    0.55f to baseColor.copy(alpha = 0.11f * pulse),
                    1f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = r,
                ),
                radius = r,
                center = Offset(cx, cy),
            )
        }

        // 3. 湿润街道倒影
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.68f to Color.Transparent,
                0.74f to warmLamp.copy(alpha = 0.06f),
                1f to Color(0xFF030408).copy(alpha = 0.72f),
            ),
        )

        // 4. 水蒸气雾层
        val fogAlpha = config.fogLevel.targetAlpha * 0.34f
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFFB8C9DC).copy(alpha = fogAlpha * 0.55f),
                0.5f to Color(0xFFC2D0E0).copy(alpha = fogAlpha * 0.85f),
                1f to Color(0xFFB6C6D8).copy(alpha = fogAlpha * 1.15f),
            ),
        )

        // 5. 雨滴与尾迹
        val activeCount = (drops.size * config.rainIntensity.factor.coerceIn(0.4f, 1f)).toInt().coerceAtLeast(12)
        for (i in 0 until activeCount) {
            val d = drops[i]
            val p = (d.phase + time * d.speed) % 1f
            val y = (-0.08f + p * 1.16f) * h
            val x = d.x * w + sin(p * 11f + d.wobble) * 5f * d.size
            val r = (2.6f + 2.8f * d.size) * (minDim / 720f).coerceIn(0.7f, 1.8f)

            drawLine(
                brush = Brush.verticalGradient(
                    0f to Color.Transparent,
                    1f to Color(0xFFDCEBFF).copy(alpha = 0.24f),
                    startY = y - r * 14f,
                    endY = y,
                ),
                start = Offset(x - sin(p * 11f + d.wobble) * 2.5f, y - r * 14f),
                end = Offset(x, y),
                strokeWidth = r * 0.48f,
                cap = StrokeCap.Round,
            )

            val path = Path().apply {
                moveTo(x, y - r * 1.9f)
                cubicTo(x + r * 0.9f, y - r * 0.5f, x + r * 1.1f, y + r * 0.9f, x, y + r * 1.05f)
                cubicTo(x - r * 1.1f, y + r * 0.9f, x - r * 0.9f, y - r * 0.5f, x, y - r * 1.9f)
                close()
            }
            clipPath(path) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to warmLamp.copy(alpha = 0.26f),
                        0.7f to Color(0xFF1A2A3F).copy(alpha = 0.45f),
                        1f to Color(0xFFEAF4FF).copy(alpha = 0.52f),
                        center = Offset(x, y + r * 0.15f),
                        radius = r * 1.4f,
                    ),
                    radius = r * 1.5f,
                    center = Offset(x, y),
                )
            }
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = r * 0.22f,
                center = Offset(x - r * 0.26f, y - r * 0.4f),
            )
        }

        // 6. 可选窗框剪影
        if (config.showFrame) {
            drawWindowFrameOverlay(w, h)
        }

        // 7. 四角暗角
        val vignetteRadius = maxOf(w, h) * 0.78f
        drawRect(
            brush = Brush.radialGradient(
                0f to Color.Transparent,
                0.62f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.58f),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = vignetteRadius,
            ),
        )
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWindowFrameOverlay(
    w: Float,
    h: Float,
) {
    val frameColor = Color(0xFF06080D).copy(alpha = 0.94f)
    val rimColor = Color(0xFF9EB4CC).copy(alpha = 0.11f)
    val barW = minOf(w, h) * 0.018f
    val edge = barW * 1.15f

    // 竖向中挺 + 横向窗棂
    val cx = w * 0.5f
    val cy = h * 0.62f
    drawRect(frameColor, topLeft = Offset(cx - barW * 0.5f, 0f), size = Size(barW, h))
    drawRect(frameColor, topLeft = Offset(0f, cy - barW * 0.45f), size = Size(w, barW * 0.9f))

    // 细微室内冷光边缘高光
    drawLine(rimColor, Offset(cx + barW * 0.5f, 0f), Offset(cx + barW * 0.5f, h), strokeWidth = 1.4f)
    drawLine(rimColor, Offset(0f, cy - barW * 0.45f), Offset(w, cy - barW * 0.45f), strokeWidth = 1.4f)

    // 外框
    drawRoundRect(
        color = frameColor,
        topLeft = Offset(-edge * 0.5f, -edge * 0.5f),
        size = Size(w + edge, h + edge),
        cornerRadius = CornerRadius(12f, 12f),
        style = Stroke(width = edge * 2f),
    )
}

private data class FallbackBokeh(
    val x: Float,
    val y: Float,
    val radius: Float,
    val drift: Float,
    val phase: Float,
    val kind: Int,
)

private data class FallbackDrop(
    val x: Float,
    val phase: Float,
    val speed: Float,
    val size: Float,
    val wobble: Float,
)
