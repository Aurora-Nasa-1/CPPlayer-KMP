package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.cpStrings
import cp.player.core.spectrum.fetchRealtimeSpectrumSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max

private const val AMBIENT_BINS = 48
private const val AMBIENT_MIN_DB = -92f
private const val AMBIENT_MAX_DB = -4f
private const val AMBIENT_SPAN_DB = AMBIENT_MAX_DB - AMBIENT_MIN_DB

/**
 * 播放界面专用轻量氛围频谱条（透明融入流体背景，随主题/封面取色自动渐变）。
 *
 * - 使用最终输出（`finalBinsDb`）或重采样输出频谱，低分辨率 48 bins，约 25 fps；
 * - 暂停时平滑回落至极简基线点阵，不占用多余 CPU；
 * - 若底层引擎不支持实时 FFT，自动静默隐藏；
 * - 点击可打开专业 [RealtimeSpectrumDialog] 分析仪。
 */
@Composable
fun AmbientSpectrumStrip(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 34.dp,
    centered: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val scheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()

    var supported by remember { mutableStateOf(true) }
    var levels by remember { mutableStateOf(FloatArray(AMBIENT_BINS) { 0f }) }
    var peakLevels by remember { mutableStateOf(FloatArray(AMBIENT_BINS) { 0f }) }

    val hoverAlpha by animateFloatAsState(
        targetValue = if (hovered) 1f else 0f,
        label = "ambient-spectrum-hover",
    )

    LaunchedEffect(isPlaying) {
        var nullStreak = 0
        while (true) {
            if (isPlaying) {
                val snap = withContext(Dispatchers.Default) {
                    fetchRealtimeSpectrumSnapshot(logScale = true, binCount = AMBIENT_BINS)
                }
                if (snap == null) {
                    nullStreak++
                    if (nullStreak >= 8) {
                        supported = false
                        break
                    }
                } else {
                    nullStreak = 0
                    supported = true
                    val src = if (snap.finalBinsDb.size == AMBIENT_BINS) {
                        snap.finalBinsDb
                    } else if (snap.outputBinsDb.size == AMBIENT_BINS) {
                        snap.outputBinsDb
                    } else {
                        snap.sourceBinsDb
                    }
                    if (src.size == AMBIENT_BINS) {
                        val next = levels.copyOf()
                        val nextPeak = peakLevels.copyOf()
                        for (i in 0 until AMBIENT_BINS) {
                            val norm = ((src[i] - AMBIENT_MIN_DB) / AMBIENT_SPAN_DB).coerceIn(0f, 1f)
                            // 轻微伽马拉伸让低电平音乐细节更灵动自然
                            val shaped = norm * (0.45f + 0.55f * norm)
                            val alpha = if (shaped > next[i]) 0.52f else 0.20f
                            next[i] += (shaped - next[i]) * alpha
                            if (next[i] >= nextPeak[i]) {
                                nextPeak[i] = next[i]
                            } else {
                                nextPeak[i] = max(0f, nextPeak[i] - 0.018f)
                            }
                        }
                        levels = next
                        peakLevels = nextPeak
                    }
                }
                delay(40L) // ~25 fps，丝滑且极低开销
            } else {
                // 暂停时平滑衰减到静止基线
                var anyActive = false
                val next = levels.copyOf()
                val nextPeak = peakLevels.copyOf()
                for (i in 0 until AMBIENT_BINS) {
                    if (next[i] > 0.008f) {
                        next[i] *= 0.80f
                        anyActive = true
                    } else {
                        next[i] = 0f
                    }
                    if (nextPeak[i] > 0.008f) {
                        nextPeak[i] *= 0.82f
                        anyActive = true
                    } else {
                        nextPeak[i] = 0f
                    }
                }
                levels = next
                peakLevels = nextPeak
                delay(if (anyActive) 40L else 220L)
            }
        }
    }

    AnimatedVisibility(
        visible = supported,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        val leftColor = scheme.primary
        val midColor = scheme.tertiary
        val rightColor = scheme.secondary

        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(10.dp))
                .hoverable(interactionSource)
                .then(
                    if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 2.dp, vertical = 3.dp),
            ) {
                val w = size.width
                val h = size.height
                val step = w / AMBIENT_BINS
                val barW = (step * 0.56f).coerceIn(2f, 6f)
                val radius = CornerRadius(barW * 0.5f, barW * 0.5f)
                val centerY = h * 0.5f

                for (i in 0 until AMBIENT_BINS) {
                    val t = i.toFloat() / (AMBIENT_BINS - 1).coerceAtLeast(1)
                    val baseColor = if (t < 0.5f) {
                        lerp(leftColor, midColor, t * 2f)
                    } else {
                        lerp(midColor, rightColor, (t - 0.5f) * 2f)
                    }
                    val v = levels[i]
                    val minBar = 3f
                    val barH = (minBar + v * (h - minBar)).coerceIn(minBar, h)
                    val x = i * step + (step - barW) * 0.5f
                    val alpha = (0.28f + v * 0.56f + hoverAlpha * 0.14f).coerceIn(0f, 0.96f)

                    if (centered) {
                        val top = centerY - barH * 0.5f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    baseColor.copy(alpha = alpha * 0.85f),
                                    baseColor.copy(alpha = alpha),
                                    baseColor.copy(alpha = alpha * 0.85f),
                                ),
                                startY = top,
                                endY = top + barH,
                            ),
                            topLeft = Offset(x, top),
                            size = Size(barW, barH),
                            cornerRadius = radius,
                        )
                    } else {
                        val top = h - barH
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    baseColor.copy(alpha = alpha),
                                    baseColor.copy(alpha = alpha * 0.25f),
                                ),
                                startY = top,
                                endY = h,
                            ),
                            topLeft = Offset(x, top),
                            size = Size(barW, barH),
                            cornerRadius = radius,
                        )
                        val p = peakLevels[i]
                        if (p > 0.08f) {
                            val py = (h - (minBar + p * (h - minBar))).coerceIn(0f, h - 2f)
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.22f + p * 0.35f),
                                topLeft = Offset(x, py),
                                size = Size(barW, 2f),
                                cornerRadius = CornerRadius(1f, 1f),
                            )
                        }
                    }
                }
            }

            if (onClick != null && hoverAlpha > 0.05f) {
                Text(
                    text = if (isZh) "实时频谱 · 点击查看专业对比" else "LIVE SPECTRUM · Click to inspect",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = scheme.onSurface.copy(alpha = hoverAlpha * 0.72f),
                    modifier = Modifier.align(Alignment.TopEnd).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }
}
