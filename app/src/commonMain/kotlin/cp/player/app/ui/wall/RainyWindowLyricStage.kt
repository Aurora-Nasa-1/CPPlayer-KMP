package cp.player.app.ui.wall

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.component.CpText
import cp.player.app.ui.lyrics.special.FogLevel
import cp.player.app.ui.lyrics.special.RainIntensity
import cp.player.app.ui.lyrics.special.RainyWindowConfig
import cp.player.app.ui.lyrics.special.WindowTone
import cp.player.core.playback.SyncedLyricLine
import kotlin.math.abs
import kotlin.math.sin

/**
 * 专辑墙「雨窗」风格专用：雾窗手写擦字歌词舞台（无手部图标）。
 *
 * - 随着演唱进度逐字/逐句从左向右湿擦显字，前沿带柔和湿润光泽晕（无手图标）；
 * - 字符外围用 `Stroke` 描出被推开的水汽凝结棱边，内层为微透暖白湿润字迹；
 * - 每行带轻微自然倾斜角度与细微下垂水珠痕，切换时旧行柔和融入水雾。
 */
@Composable
internal fun RainyWindowLyricStage(
    lyrics: List<SyncedLyricLine>,
    currentIndex: Int,
    position: State<Long>,
    showTranslation: Boolean,
    fallbackTitle: String,
    fallbackSubtitle: String?,
    modifier: Modifier = Modifier,
) {
    val safeIndex = currentIndex.takeIf { it in lyrics.indices } ?: lyrics.indices.firstOrNull() ?: -1
    val currentLine = lyrics.getOrNull(safeIndex)
    val prevLine = lyrics.getOrNull(safeIndex - 1)?.takeIf { !it.isBackground }
        ?: lyrics.take(safeIndex.coerceAtLeast(0)).lastOrNull { !it.isBackground }
    val nextLine = lyrics.drop((safeIndex + 1).coerceAtLeast(0)).firstOrNull { !it.isBackground }

    val warmInk = Color(0xFFFFF4E6)
    val mistRidgeShadow = remember {
        Shadow(
            color = Color(0xAA070B14),
            offset = Offset(0f, 3f),
            blurRadius = 24f,
        )
    }
    val subtleShadow = remember {
        Shadow(
            color = Color(0x8804070D),
            offset = Offset(0f, 2f),
            blurRadius = 14f,
        )
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (currentLine == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.widthIn(max = 780.dp),
            ) {
                HandwrittenGlassLine(
                    line = SyncedLyricLine(time = 0L, text = fallbackTitle),
                    lineSeed = 0,
                    nextLineTimeMs = null,
                    positionMs = 0L,
                    forceComplete = true,
                    fontSizeSp = 34f,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!fallbackSubtitle.isNullOrBlank()) {
                    CpText(
                        text = fallbackSubtitle,
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        style = TextStyle(shadow = subtleShadow),
                    )
                }
            }
            return@Box
        }

        Column(
            modifier = Modifier.widthIn(max = 920.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // 上一句：正在被水雾缓慢重新覆盖
            Box(
                modifier = Modifier.height(52.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                AnimatedContent(
                    targetState = prevLine?.text.orEmpty(),
                    transitionSpec = { fadeIn(tween(520)).togetherWith(fadeOut(tween(520))) },
                    label = "wallRainPrevLyric",
                ) { text ->
                    if (text.isNotBlank()) {
                        CpText(
                            text = text,
                            color = warmInk.copy(alpha = 0.24f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Light,
                            fontStyle = FontStyle.Italic,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            style = TextStyle(shadow = mistRidgeShadow, letterSpacing = 1.2.sp),
                            modifier = Modifier.graphicsLayer { rotationZ = -0.8f },
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            // 当前句：雾窗手写擦字动画（无手图标）
            AnimatedContent(
                targetState = safeIndex to currentLine,
                transitionSpec = { fadeIn(tween(240)).togetherWith(fadeOut(tween(680))) },
                label = "wallRainActiveLyric",
            ) { (idx, line) ->
                val lineNextTime = lyrics.drop((idx + 1).coerceAtLeast(0))
                    .firstOrNull { !it.isBackground }?.time
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    HandwrittenGlassLine(
                        line = line,
                        lineSeed = idx,
                        nextLineTimeMs = lineNextTime,
                        positionMs = position.value,
                        forceComplete = false,
                        fontSizeSp = 40f,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (showTranslation && !line.translation.isNullOrBlank()) {
                        val trProgress = computeLineWriteProgress(
                            line = line,
                            nextLineTimeMs = lineNextTime,
                            positionMs = position.value,
                        )
                        val trAlpha = ((trProgress - 0.15f) / 0.85f).coerceIn(0f, 1f) * 0.62f
                        CpText(
                            text = line.translation.orEmpty(),
                            color = Color(0xFFE6EEF9).copy(alpha = trAlpha),
                            fontSize = 16.5.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.Light,
                            textAlign = TextAlign.Center,
                            style = TextStyle(shadow = subtleShadow, letterSpacing = 0.8.sp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(28.dp))

            // 下一句微弱预告（隐在玻璃雾气后）
            Box(
                modifier = Modifier.height(38.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                AnimatedContent(
                    targetState = nextLine?.text.orEmpty(),
                    transitionSpec = { fadeIn(tween(460)).togetherWith(fadeOut(tween(340))) },
                    label = "wallRainNextLyric",
                ) { text ->
                    if (text.isNotBlank()) {
                        CpText(
                            text = text,
                            color = warmInk.copy(alpha = 0.15f),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Light,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            style = TextStyle(shadow = subtleShadow, letterSpacing = 1.0.sp),
                        )
                    }
                }
            }
        }
    }
}

private fun computeLineWriteProgress(
    line: SyncedLyricLine,
    nextLineTimeMs: Long?,
    positionMs: Long,
): Float {
    val words = line.words
    if (words.isNotEmpty()) {
        val total = words.size.toFloat()
        var done = 0f
        for (w in words) {
            val dur = (w.endTime - w.beginTime).coerceAtLeast(120L)
            done += ((positionMs - w.beginTime).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }
        return (done / total).coerceIn(0f, 1f)
    }
    val span = (line.endTime ?: nextLineTimeMs)?.minus(line.time)?.coerceIn(1400L, 6500L) ?: 3600L
    val writeDuration = (span * 0.72f).coerceIn(1100f, 4200f)
    return ((positionMs - line.time).toFloat() / writeDuration).coerceIn(0f, 1f)
}

@Composable
private fun HandwrittenGlassLine(
    line: SyncedLyricLine,
    lineSeed: Int,
    nextLineTimeMs: Long?,
    positionMs: Long,
    forceComplete: Boolean,
    fontSizeSp: Float,
    modifier: Modifier = Modifier,
) {
    val text = line.text
    if (text.isBlank()) return

    val textMeasurer = rememberTextMeasurer()
    val tiltDeg = remember(lineSeed) { sin(lineSeed * 1.91f + 0.6f) * 1.6f }
    val progress = if (forceComplete) 1f else computeLineWriteProgress(line, nextLineTimeMs, positionMs)

    val fillStyle = remember(fontSizeSp) {
        TextStyle(
            color = Color(0xFFF6EFE4).copy(alpha = 0.88f),
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.42f).sp,
            fontWeight = FontWeight.Light,
            fontStyle = FontStyle.Italic,
            letterSpacing = 2.0.sp,
            textAlign = TextAlign.Center,
            shadow = Shadow(
                color = Color(0xFFFFD9A6).copy(alpha = 0.22f),
                offset = Offset(0f, 0f),
                blurRadius = 18f,
            ),
        )
    }
    val mistRidgeStyle = remember(fontSizeSp) {
        TextStyle(
            color = Color(0xFFB5C7DF).copy(alpha = 0.34f),
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.42f).sp,
            fontWeight = FontWeight.Normal,
            fontStyle = FontStyle.Italic,
            letterSpacing = 2.0.sp,
            textAlign = TextAlign.Center,
            drawStyle = Stroke(width = 4.6f),
        )
    }
    val innerClearStyle = remember(fontSizeSp) {
        TextStyle(
            color = Color(0xFFFFFFFF).copy(alpha = 0.26f),
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * 1.42f).sp,
            fontWeight = FontWeight.ExtraLight,
            fontStyle = FontStyle.Italic,
            letterSpacing = 2.0.sp,
            textAlign = TextAlign.Center,
            drawStyle = Stroke(width = 1.6f),
        )
    }

    BoxWithConstraints(
        modifier = modifier.graphicsLayer { rotationZ = tiltDeg },
        contentAlignment = Alignment.Center,
    ) {
        val maxWidthPx = constraints.maxWidth.coerceAtLeast(1)
        val layout = remember(text, maxWidthPx, fillStyle) {
            textMeasurer.measure(
                text = AnnotatedString(text),
                style = fillStyle,
                constraints = Constraints(maxWidth = maxWidthPx),
            )
        }
        val ridgeLayout = remember(text, maxWidthPx, mistRidgeStyle) {
            textMeasurer.measure(
                text = AnnotatedString(text),
                style = mistRidgeStyle,
                constraints = Constraints(maxWidth = maxWidthPx),
            )
        }
        val clearLayout = remember(text, maxWidthPx, innerClearStyle) {
            textMeasurer.measure(
                text = AnnotatedString(text),
                style = innerClearStyle,
                constraints = Constraints(maxWidth = maxWidthPx),
            )
        }

        val density = LocalDensity.current
        val widthDp = with(density) { layout.size.width.toDp() }
        val heightDp = with(density) { (layout.size.height + 28).toDp() }

        Canvas(
            modifier = Modifier
                .widthIn(min = widthDp)
                .height(heightDp)
                .fillMaxWidth(),
        ) {
            val lw = layout.size.width.toFloat().coerceAtLeast(1f)
            val offsetX = (size.width - lw) * 0.5f
            val lineCount = layout.lineCount.coerceAtLeast(1)
            val totalLineProg = progress * lineCount

            for (ln in 0 until lineCount) {
                val lp = (totalLineProg - ln).coerceIn(0f, 1f)
                if (lp <= 0.002f) continue

                val lineTop = layout.getLineTop(ln)
                val lineBottom = layout.getLineBottom(ln)
                val lineLeft = layout.getLineLeft(ln) + offsetX
                val lineRight = layout.getLineRight(ln) + offsetX
                val lineW = (lineRight - lineLeft).coerceAtLeast(1f)
                val revealX = lineLeft + lineW * lp
                val midY = (lineTop + lineBottom) * 0.5f +
                    sin(lp * 22f + ln * 1.7f) * (lineBottom - lineTop) * 0.14f

                clipRect(
                    left = lineLeft - 14f,
                    top = lineTop - 10f,
                    right = revealX + 6f,
                    bottom = lineBottom + 12f,
                ) {
                    drawText(ridgeLayout, topLeft = Offset(offsetX, 0f))
                    drawText(clearLayout, topLeft = Offset(offsetX - 0.8f, -0.8f))
                    drawText(layout, topLeft = Offset(offsetX, 0f))
                }

                // 书写前沿的柔和湿润反光（无手部图标/光标）
                if (!forceComplete && lp in 0.03f..0.97f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color(0xFFFFF8ED).copy(alpha = 0.55f),
                            0.38f to Color(0xFFBBD8FF).copy(alpha = 0.22f),
                            1f to Color.Transparent,
                            center = Offset(revealX, midY),
                            radius = 22f,
                        ),
                        radius = 22f,
                        center = Offset(revealX, midY),
                    )
                }

                // 写完区域下方缓缓渗出细微水汽垂痕
                if (lp > 0.35f) {
                    val dripCount = (lineW / 145f).toInt().coerceIn(1, 5)
                    for (k in 0 until dripCount) {
                        val frac = (k + 0.38f + 0.22f * sin((lineSeed + k * 3.1f).toDouble()).toFloat()) / dripCount
                        val dx = lineLeft + lineW * frac.coerceIn(0.08f, 0.92f)
                        if (dx > revealX - 18f) continue
                        val dripGrow = ((lp - 0.35f) / 0.65f).coerceIn(0f, 1f)
                        val dripLen = (8f + 16f * abs(sin(lineSeed * 2.3f + k * 4.7f))) * dripGrow
                        drawLine(
                            brush = Brush.verticalGradient(
                                0f to Color(0xFFEAF3FF).copy(alpha = 0.24f),
                                1f to Color.Transparent,
                                startY = lineBottom - 6f,
                                endY = lineBottom + dripLen,
                            ),
                            start = Offset(dx, lineBottom - 6f),
                            end = Offset(dx, lineBottom + dripLen),
                            strokeWidth = 1.6f,
                        )
                        drawCircle(
                            color = Color(0xFFE8F2FF).copy(alpha = 0.28f * dripGrow),
                            radius = 1.8f,
                            center = Offset(dx, lineBottom + dripLen * 0.86f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 嵌入专辑墙歌词剧场顶栏风格切换器下方的紧凑雨窗调参条。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WallRainyWindowControlsBar(
    config: RainyWindowConfig,
    isZh: Boolean,
    onConfigChange: (RainyWindowConfig) -> Unit,
    onWipeAll: () -> Unit,
    onRefogAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .widthIn(max = 520.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0A101B).copy(alpha = 0.78f))
            .border(0.7.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RainIntensity.entries.forEach { level ->
                WallRainChip(
                    text = level.label(isZh),
                    selected = config.rainIntensity == level,
                    onClick = { onConfigChange(config.copy(rainIntensity = level)) },
                )
            }
            FogLevel.entries.forEach { level ->
                WallRainChip(
                    text = level.label(isZh),
                    selected = config.fogLevel == level,
                    onClick = { onConfigChange(config.copy(fogLevel = level)) },
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            WindowTone.entries.forEach { tone ->
                WallRainChip(
                    text = tone.label(isZh),
                    selected = config.tone == tone,
                    onClick = { onConfigChange(config.copy(tone = tone)) },
                )
            }
            WallRainChip(
                text = if (isZh) "窗框" else "Frame",
                selected = config.showFrame,
                onClick = { onConfigChange(config.copy(showFrame = !config.showFrame)) },
            )
            WallRainActionChip(
                text = if (isZh) "擦亮" else "Clear",
                icon = Icons.Rounded.AutoFixHigh,
                onClick = onWipeAll,
            )
            WallRainActionChip(
                text = if (isZh) "起雾" else "Re-fog",
                icon = Icons.Rounded.Cloud,
                onClick = onRefogAll,
            )
        }
    }
}

@Composable
private fun WallRainChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    CpText(
        text = text,
        color = if (selected) Color(0xFF0C121D) else Color.White.copy(alpha = 0.86f),
        fontSize = 11.5.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) Color(0xFFFFF4E6) else Color.White.copy(alpha = 0.10f))
            .border(
                0.6.dp,
                if (selected) Color(0xFFFFF4E6) else Color.White.copy(alpha = 0.18f),
                CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun WallRainActionChip(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .border(0.6.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(12.dp))
        CpText(
            text = text,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
