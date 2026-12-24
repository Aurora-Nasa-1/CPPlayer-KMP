package cp.player.app.ui.wall

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.core.playback.SyncedLyricLine
import cp.player.app.ui.util.DesktopShell
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import cp.player.app.ui.component.CpText

internal enum class PosterLyricStyle {
    Orbit, Clock, ColorField, Glow, RainyWindow;
    companion object {
        fun fromSetting(value: Int) = entries.getOrElse(value) { Orbit }
    }
}

/** A local visual clock; gently idles when paused and suspends when the window is hidden. */
@Composable
internal fun rememberPosterSceneTime(playing: Boolean): State<Float> {
    val elapsed = remember { mutableFloatStateOf(0f) }
    val speed by animateFloatAsState(
        targetValue = if (playing) 1f else 0.25f,
        animationSpec = tween(durationMillis = 480),
        label = "posterSceneSpeed",
    )
    LaunchedEffect(DesktopShell.isWindowHidden) {
        if (DesktopShell.isWindowHidden) return@LaunchedEffect
        var previous = 0L
        while (true) {
            val frame = withFrameNanos { it }
            if (previous != 0L) {
                val delta = ((frame - previous) / 1_000_000_000f).coerceIn(0f, 0.1f)
                elapsed.floatValue = (elapsed.floatValue + delta * speed) % 3600f
            }
            previous = frame
        }
    }
    return elapsed
}

internal val DefaultPosterAmbientColors: List<Color> = listOf(
    Color(0xFF2B4162),
    Color(0xFF4B2E6B),
    Color(0xFF1E5566),
    Color(0xFF07080C),
)

@Composable
internal fun PosterLyricScene(
    style: PosterLyricStyle,
    lyrics: List<SyncedLyricLine>,
    currentIndex: Int,
    position: State<Long>,
    time: State<Float>,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
    fallbackSubtitle: String? = null,
    ambientColors: List<Color> = DefaultPosterAmbientColors,
) {
    val safeIndex = currentIndex.takeIf { it in lyrics.indices } ?: lyrics.indices.firstOrNull() ?: -1
    val line = lyrics.getOrNull(safeIndex)
    val simultaneousLine by remember(lyrics, safeIndex) {
        derivedStateOf {
            if (line == null) null
            else lyrics.withIndex().firstOrNull { (i, other) ->
                i != safeIndex && !other.isBackground && other.time <= position.value &&
                    (other.endTime?.let { position.value < it } ?: (other.time == line.time))
            }?.value
        }
    }
    val previous = lyrics.getOrNull(safeIndex - 1)
    val next = lyrics.drop(safeIndex + 1).firstOrNull { it !== simultaneousLine && !it.isBackground }

    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().background(Color(0xFF07080C))) {
        PosterSceneBackdrop(style, time, ambientColors, Modifier.fillMaxSize())

        if (style == PosterLyricStyle.ColorField) {
            val bgChar = (line?.text ?: fallbackTitle).firstOrNull { it.isLetterOrDigit() }?.toString().orEmpty()
            if (bgChar.isNotBlank()) {
                CpText(
                    text = bgChar,
                    color = Color.White.copy(alpha = 0.085f),
                    fontSize = 210.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = maxWidth * 0.10f)
                        .graphicsLayer {
                            rotationZ = -9f + sin(time.value * 0.22f) * 2.5f
                            translationX = sin(time.value * 0.30f) * 26.dp.toPx()
                            translationY = cos(time.value * 0.24f) * 14.dp.toPx()
                        }
                )
            }
        }

        val diagonal = style == PosterLyricStyle.Orbit
        val detachedCaption = diagonal || style == PosterLyricStyle.ColorField
        val clockCaptionWidth = minOf(maxWidth * 0.62f, maxHeight * (0.20f / sin(14f * PI.toFloat() / 180f)))

        previous?.text?.takeIf { it.isNotBlank() && !detachedCaption }?.let { text ->
            CpText(
                text = text,
                color = Color.White.copy(alpha = 0.46f),
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (style == PosterLyricStyle.Clock) {
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = maxWidth * 0.31f, y = -maxHeight * 0.18f)
                        .width(clockCaptionWidth)
                        .graphicsLayer { rotationZ = -14f; transformOrigin = TransformOrigin(0f, 0.5f) }
                } else {
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = maxHeight * 0.17f)
                        .width(maxWidth * 0.56f)
                },
                textAlign = if (style == PosterLyricStyle.Clock) TextAlign.Start else TextAlign.Center
            )
        }

        next?.text?.takeIf { it.isNotBlank() && !detachedCaption }?.let { text ->
            CpText(
                text = text,
                color = Color.White.copy(alpha = 0.26f),
                fontSize = 19.sp,
                maxLines = if (style == PosterLyricStyle.Clock) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (style == PosterLyricStyle.Clock) TextAlign.Start else TextAlign.Center,
                modifier = if (style == PosterLyricStyle.Clock) {
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = maxWidth * 0.31f, y = maxHeight * 0.18f)
                        .width(clockCaptionWidth)
                        .graphicsLayer { rotationZ = 14f; transformOrigin = TransformOrigin(0f, 0.5f) }
                } else {
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = maxHeight * 0.12f)
                        .width(maxWidth * 0.65f)
                }
            )
        }

        if (detachedCaption && line != null) {
            AnimatedContent(
                targetState = line,
                transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(240)) },
                label = "posterSpatialLyric",
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(maxWidth * 0.90f)
                    .height(maxHeight * 0.70f)
            ) { activeLine ->
                PosterSpatialLyrics(
                    style = style,
                    line = activeLine,
                    nextLine = next,
                    position = position,
                    time = time,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .then(
                        if (style == PosterLyricStyle.Clock && line != null) Modifier.padding(start = maxWidth * 0.31f, end = 28.dp).fillMaxWidth()
                        else Modifier.width(maxWidth * 0.80f)
                    )
                    .graphicsLayer {
                        if (line != null && diagonal) {
                            rotationZ = -35f + sin(time.value * 0.28f) * 2.5f
                            translationY = sin(time.value * 0.36f) * 8.dp.toPx()
                        } else if (line != null && style == PosterLyricStyle.ColorField) {
                            rotationZ = sin(time.value * 0.24f) * 2f
                            translationX = sin(time.value * 0.18f) * 10.dp.toPx()
                        } else if (line == null) {
                            translationY = sin(time.value * 0.40f) * 4.dp.toPx()
                        }
                    }
            ) {
                AnimatedContent(
                    targetState = line,
                    transitionSpec = {
                        (fadeIn(tween(380)) + slideInVertically(tween(460)) { it / 7 }) togetherWith
                            (fadeOut(tween(220)) + slideOutVertically(tween(380)) { -it / 7 })
                    },
                    label = "posterSceneLyric"
                ) { activeLine ->
                    if (activeLine == null) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CpText(
                                text = fallbackTitle,
                                color = Color.White,
                                fontSize = 32.sp,
                                lineHeight = 40.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                emphasized = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (!fallbackSubtitle.isNullOrBlank()) {
                                CpText(
                                    text = fallbackSubtitle,
                                    color = Color.White.copy(alpha = 0.62f),
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth()
                                )
                            }
                        }
                    } else {
                        val activeFontSize = when (style) {
                            PosterLyricStyle.Orbit -> 40.sp
                            PosterLyricStyle.Clock -> 30.sp
                            PosterLyricStyle.ColorField -> 42.sp
                            PosterLyricStyle.Glow -> 36.sp
                            PosterLyricStyle.RainyWindow -> 38.sp
                        }
                        // CpText 的 fontSize 参数只覆盖字号，不会自动放大默认 lineHeight。
                        // 主歌词现在允许多行，行高必须跟着字号走，否则 36sp 的字会叠在
                        // 24sp 的行距上（离屏出图实锤）。
                        val activeLineHeight = when (style) {
                            PosterLyricStyle.Orbit -> 48.sp
                            PosterLyricStyle.Clock -> 36.sp
                            PosterLyricStyle.ColorField -> 50.sp
                            PosterLyricStyle.Glow -> 44.sp
                            PosterLyricStyle.RainyWindow -> 48.sp
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (style == PosterLyricStyle.Clock) Alignment.Start else Alignment.CenterHorizontally
                        ) {
                            CpText(
                                text = activeLine.text,
                                color = if (style == PosterLyricStyle.Glow) Color(0xFFFFF6DC) else Color.White,
                                fontSize = activeFontSize,
                                lineHeight = activeLineHeight,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = Int.MAX_VALUE,
                                textAlign = if (style == PosterLyricStyle.Clock) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val duetText = simultaneousLine?.text?.takeIf { it.isNotBlank() && it != activeLine.text }
                            if (duetText != null) {
                                CpText(
                                    text = duetText,
                                    color = (if (style == PosterLyricStyle.Glow) Color(0xFFFFF6DC) else Color.White).copy(alpha = 0.84f),
                                    fontSize = activeFontSize * 0.82f,
                                    lineHeight = activeLineHeight * 0.82f,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = Int.MAX_VALUE,
                                    textAlign = if (style == PosterLyricStyle.Clock) TextAlign.Start else TextAlign.Center,
                                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth()
                                )
                            }
                            val activeTrans = activeLine.translation
                            if (!activeTrans.isNullOrBlank()) {
                                CpText(
                                    text = activeTrans,
                                    color = Color.White.copy(alpha = 0.58f),
                                    fontSize = 16.sp,
                                    maxLines = Int.MAX_VALUE,
                                    textAlign = if (style == PosterLyricStyle.Clock) TextAlign.Start else TextAlign.Center,
                                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        val lineTrans = line?.translation
        if (detachedCaption && lineTrans != null && lineTrans.isNotBlank()) {
            CpText(
                text = lineTrans,
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = maxHeight * 0.09f)
                    .width(maxWidth * 0.78f)
            )
        }
    }
}

@Composable
private fun PosterSceneBackdrop(
    style: PosterLyricStyle,
    time: State<Float>,
    ambientColors: List<Color>,
    modifier: Modifier,
) {
    val points = remember { Random(71).let { random -> List(120) { Triple(random.nextFloat(), random.nextFloat(), random.nextFloat()) } } }
    val grain = remember { Random(43).let { random -> List(900) { Offset(random.nextFloat(), random.nextFloat()) } } }
    val gearPath = remember { Path() }
    val trianglePath = remember { Path() }
    val blobBrushes = remember { PosterBlobBrushCache() }
    val mainGlowUnitBrush = remember {
        Brush.radialGradient(
            listOf(Color(0xFFFFD88D).copy(alpha = 0.28f), Color(0xFFF5D9A2).copy(alpha = 0.06f), Color.Transparent),
            center = Offset.Zero,
            radius = PosterUnitGlowRadius,
        )
    }
    val particleGlowUnitBrush = remember {
        Brush.radialGradient(
            listOf(Color(0xFFFFE6AA), Color.Transparent),
            center = Offset.Zero,
            radius = PosterUnitGlowRadius,
        )
    }
    val orbitPulseUnitBrush = remember {
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.12f), Color.Transparent),
            center = Offset.Zero,
            radius = PosterUnitGlowRadius,
        )
    }

    Spacer(
        modifier.drawWithCache {
            val canvasCenter = Offset(size.width * 0.5f, size.height * 0.5f)
            val maxDim = maxOf(size.width, size.height).coerceAtLeast(1f)
            val colorFieldHaloBrush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                center = Offset.Zero,
                radius = (size.width * 0.55f).coerceAtLeast(1f),
            )
            val vignetteBrush = Brush.radialGradient(
                0.0f to Color.Transparent,
                0.60f to Color.Transparent,
                1.0f to Color.Black.copy(alpha = 0.42f),
                center = canvasCenter,
                radius = maxDim * 0.78f,
            )
            val scaledGrain = if (style == PosterLyricStyle.ColorField) {
                grain.map { Offset(it.x * size.width, it.y * size.height) }
            } else {
                emptyList()
            }
            val grainStrokePx = 1.1.dp.toPx()
            val stroke1 = Stroke(1.dp.toPx())
            val stroke08 = Stroke(0.8.dp.toPx())
            val stroke07 = Stroke(0.7.dp.toPx())
            val stroke06 = Stroke(0.6.dp.toPx())

            onDrawBehind {
                val phase = time.value

                // ── 1. 动态氛围流体底色（所有风格共享，按风格调强度，确保轻暗主题下皆高对比可读）──
                val baseColor = ambientColors.getOrNull(3) ?: Color(0xFF07080C)
                drawRect(baseColor)

                val blobAlpha = when (style) {
                    PosterLyricStyle.ColorField -> 0.72f
                    PosterLyricStyle.Glow -> 0.30f
                    PosterLyricStyle.Orbit -> 0.28f
                    PosterLyricStyle.Clock -> 0.24f
                    PosterLyricStyle.RainyWindow -> 0.22f
                }
                val blobMotion = if (style == PosterLyricStyle.ColorField) 1.0f else 0.72f
                for (i in 0..2) {
                    val blobColor = ambientColors.getOrNull(i) ?: DefaultPosterAmbientColors[i]
                    val cx = (0.5f + sin(phase * PosterBlobFreqX[i] * blobMotion + PosterBlobPhaseX[i]) * 0.30f) * size.width
                    val cy = (0.5f + cos(phase * PosterBlobFreqY[i] * blobMotion + PosterBlobPhaseY[i]) * 0.26f) * size.height
                    val breath = 0.90f + sin(phase * 0.53f + PosterBlobPhaseX[i]) * 0.12f
                    val radius = maxDim * 0.78f * breath
                    val unitScale = radius / PosterUnitGlowRadius
                    val brush = blobBrushes.obtain(i, blobColor)
                    translate(cx, cy) {
                        scale(unitScale, unitScale, Offset.Zero) {
                            drawCircle(
                                brush = brush,
                                radius = PosterUnitGlowRadius,
                                center = Offset.Zero,
                                alpha = blobAlpha,
                                blendMode = BlendMode.Screen,
                            )
                        }
                    }
                }

                // ── 2. 各风格专属动态几何与光效 ──
                when (style) {
                    PosterLyricStyle.Orbit -> {
                        val axisDeg = POSTER_ORBIT_AXIS_DEGREES + sin(phase * 0.24f) * 2.5f
                        rotate(axisDeg, canvasCenter) {
                            drawLine(
                                Color.White.copy(alpha = 0.24f),
                                canvasCenter - Offset(0f, size.height * 0.62f),
                                canvasCenter + Offset(0f, size.height * 0.62f),
                                1.dp.toPx(),
                            )
                            val pulseY = sin(phase * 0.55f) * size.height * 0.42f
                            val pulsePos = canvasCenter + Offset(0f, pulseY)
                            val pulseScale = 22.dp.toPx() / PosterUnitGlowRadius
                            translate(pulsePos.x, pulsePos.y) {
                                scale(pulseScale, pulseScale, Offset.Zero) {
                                    drawCircle(orbitPulseUnitBrush, PosterUnitGlowRadius, Offset.Zero)
                                }
                            }
                            drawCircle(Color.White.copy(alpha = 0.65f), 2.5.dp.toPx(), pulsePos)
                        }
                        for (ring in 0..2) {
                            val ringRot = POSTER_ORBIT_AXIS_DEGREES + ring * 24f + phase * (if (ring % 2 == 0) 4.5f else -3.2f)
                            val rx = size.height * (0.20f + ring * 0.10f)
                            val ry = (16f + ring * 18f).dp.toPx() * (1f + sin(phase * 0.4f + ring) * 0.10f)
                            rotate(ringRot, canvasCenter) {
                                drawOval(
                                    Color.White.copy(alpha = 0.12f - ring * 0.025f),
                                    canvasCenter - Offset(rx, ry),
                                    Size(rx * 2f, ry * 2f),
                                    style = stroke07,
                                )
                                if (ring < 2) {
                                    val satAngle = phase * (0.55f + ring * 0.30f) + ring * 2.1f
                                    val sat = canvasCenter + Offset(cos(satAngle) * rx, sin(satAngle) * ry)
                                    val satGlowScale = 14.dp.toPx() / PosterUnitGlowRadius
                                    translate(sat.x, sat.y) {
                                        scale(satGlowScale, satGlowScale, Offset.Zero) {
                                            drawCircle(orbitPulseUnitBrush, PosterUnitGlowRadius, Offset.Zero, alpha = 0.7f)
                                        }
                                    }
                                    drawCircle(Color.White.copy(alpha = 0.72f), 2.2.dp.toPx(), sat)
                                }
                            }
                        }
                    }
                    PosterLyricStyle.Clock -> {
                        val wheel = Offset(size.width * 0.04f, size.height * 0.56f)
                        val radius = size.height * 0.65f
                        rotate(phase * 6f, wheel) {
                            for (i in PosterClockRingRatios.indices) {
                                val ring = PosterClockRingRatios[i]
                                drawCircle(Color.White.copy(alpha = 0.21f), radius * ring, wheel, style = stroke08)
                            }
                            for (tick in 0 until 72) {
                                val angle = tick * PI.toFloat() / 36f
                                val direction = Offset(cos(angle), sin(angle))
                                drawLine(
                                    Color.White.copy(alpha = if (tick % 6 == 0) 0.48f else 0.21f),
                                    wheel + direction * radius * 0.86f,
                                    wheel + direction * radius * if (tick % 6 == 0) 0.97f else 0.91f,
                                    0.7.dp.toPx(),
                                )
                            }
                            drawPath(posterGearPath(gearPath, wheel, radius * 0.79f, 30), Color.White.copy(alpha = 0.30f), style = stroke1)
                            drawPath(posterGearPath(gearPath, wheel, radius * 0.36f, 18), Color.White.copy(alpha = 0.22f), style = stroke08)
                        }
                        val small = wheel + Offset(radius * 0.40f, -radius * 0.69f)
                        rotate(-phase * 11.25f, small) {
                            drawPath(posterGearPath(gearPath, small, radius * 0.24f, 16), Color.White.copy(alpha = 0.30f), style = stroke1)
                            drawCircle(Color.White.copy(alpha = 0.24f), radius * 0.17f, small, style = stroke07)
                        }
                        // Sweeping luminous second hand
                        rotate(phase * 14f, wheel) {
                            drawLine(
                                Color.White.copy(alpha = 0.45f),
                                wheel,
                                wheel + Offset(radius * 0.86f, 0f),
                                1.1.dp.toPx(),
                            )
                            drawCircle(Color.White.copy(alpha = 0.7f), 2.5.dp.toPx(), wheel + Offset(radius * 0.86f, 0f))
                        }
                        drawLine(Color.White.copy(alpha = 0.36f), wheel, Offset(size.width * 0.30f, wheel.y), 0.7.dp.toPx())
                    }
                    PosterLyricStyle.ColorField -> {
                        val haloCenter = canvasCenter + Offset(
                            sin(phase * 0.32f) * size.width * 0.16f,
                            cos(phase * 0.25f) * size.height * 0.12f,
                        )
                        translate(haloCenter.x, haloCenter.y) {
                            drawCircle(colorFieldHaloBrush, size.width * 0.55f, Offset.Zero)
                        }
                        if (scaledGrain.isNotEmpty()) {
                            drawPoints(
                                points = scaledGrain,
                                pointMode = PointMode.Points,
                                color = Color.White.copy(alpha = 0.035f),
                                strokeWidth = grainStrokePx,
                                cap = StrokeCap.Round,
                            )
                        }
                        val shiftX = sin(phase * 0.28f) * 14.dp.toPx()
                        rotate(8f + sin(phase * 0.35f) * 2.4f, canvasCenter) {
                            drawLine(Color.White.copy(alpha = 0.26f), Offset(size.width * 0.80f + shiftX, -size.height), Offset(size.width * 0.80f + shiftX, size.height * 2), 0.8.dp.toPx())
                            drawLine(Color.White.copy(alpha = 0.18f), Offset(-size.width, size.height * 0.48f), Offset(size.width * 2, size.height * 0.48f), 0.6.dp.toPx())
                            for (tick in 0..10) {
                                val y = size.height * tick / 10f
                                drawLine(Color.White.copy(alpha = 0.16f), Offset(size.width * 0.77f + shiftX, y), Offset(size.width * 0.83f + shiftX, y), 0.6.dp.toPx())
                            }
                        }
                    }
                    PosterLyricStyle.Glow -> {
                        val light = canvasCenter + Offset(
                            sin(phase * 0.34f) * size.width * 0.14f,
                            cos(phase * 0.26f) * size.height * 0.09f,
                        )
                        val mainGlowScale = (size.width * 0.48f) / PosterUnitGlowRadius
                        translate(light.x, light.y) {
                            scale(mainGlowScale, mainGlowScale, Offset.Zero) {
                                drawCircle(mainGlowUnitBrush, PosterUnitGlowRadius, Offset.Zero)
                            }
                        }
                        val ringBreath = 1f + sin(phase * 0.50f) * 0.045f
                        rotate(-18f + phase * 4.5f, light) {
                            for (ring in 0 until 5) {
                                val w = size.width * (0.08f + ring * 0.08f) * ringBreath
                                val h = w * 0.24f
                                drawOval(Color(0xFFFFE2A3).copy(alpha = 0.11f), light - Offset(w / 2f, h / 2f), Size(w, h), style = stroke07)
                            }
                        }
                        for (index in points.indices) {
                            val point = points[index]
                            val driftX = sin(phase * 0.75f + index * 0.7f) * 12.dp.toPx()
                            val x = point.first * size.width + driftX
                            val y = (1f - ((point.second + phase * (0.016f + point.third * 0.024f)) % 1f)) * size.height
                            val alpha = (0.18f + (sin(phase * 1.1f + index) + 1f) * 0.32f).coerceIn(0f, 1f)
                            val spot = Offset(x, y)
                            val r = (1.1f + point.third * 2.2f).dp.toPx()
                            val pScale = (r * 4.2f) / PosterUnitGlowRadius
                            translate(spot.x, spot.y) {
                                scale(pScale, pScale, Offset.Zero) {
                                    drawCircle(
                                        brush = particleGlowUnitBrush,
                                        radius = PosterUnitGlowRadius,
                                        center = Offset.Zero,
                                        alpha = alpha * 0.38f,
                                    )
                                }
                            }
                            drawCircle(Color(0xFFFFF3D8).copy(alpha = alpha), r * 0.48f, spot)
                            if (index % 4 == 0) {
                                drawLine(Color(0xFFFFEABF).copy(alpha = alpha * 0.35f), spot - Offset(0f, r * 12f), spot + Offset(0f, r * 12f), 0.5.dp.toPx())
                                drawLine(Color(0xFFFFEABF).copy(alpha = alpha * 0.50f), spot - Offset(r * 3f, 0f), spot + Offset(r * 3f, 0f), 0.5.dp.toPx())
                            }
                        }
                    }
                    PosterLyricStyle.RainyWindow -> Unit
                }
                if (style != PosterLyricStyle.ColorField && style != PosterLyricStyle.Glow) {
                    val count = minOf(24, points.size)
                    for (index in 0 until count) {
                        val point = points[index]
                        val px = ((point.first + phase * (0.008f + point.third * 0.011f)) % 1f) * size.width
                        val py = ((point.second + phase * (0.005f + (1f - point.third) * 0.009f)) % 1f) * size.height
                        val at = Offset(px, py)
                        val twinkle = 0.65f + 0.35f * sin(phase * 0.9f + index * 1.3f)
                        val radius = (10f + point.third * 26f).dp.toPx()
                        rotate(phase * 8f + index * 31f, at) {
                            when (index % 3) {
                                0 -> drawCircle(Color.White.copy(alpha = 0.065f * twinkle), radius, at, style = stroke06)
                                1 -> {
                                    drawLine(Color.White.copy(alpha = 0.075f * twinkle), at - Offset(radius, 0f), at + Offset(radius, 0f), radius * 0.32f)
                                    drawLine(Color.White.copy(alpha = 0.075f * twinkle), at - Offset(0f, radius), at + Offset(0f, radius), radius * 0.32f)
                                }
                                else -> {
                                    trianglePath.rewind()
                                    trianglePath.moveTo(at.x, at.y - radius)
                                    trianglePath.lineTo(at.x + radius, at.y + radius)
                                    trianglePath.lineTo(at.x - radius, at.y + radius)
                                    trianglePath.close()
                                    drawPath(trianglePath, Color.White.copy(alpha = 0.055f * twinkle))
                                }
                            }
                        }
                    }
                }
                drawRect(vignetteBrush)
            }
        },
    )
}

private const val PosterUnitGlowRadius = 100f
private val PosterClockRingRatios = floatArrayOf(0.25f, 0.58f, 0.68f, 0.83f, 1f)
private val PosterBlobFreqX = floatArrayOf(0.37f, 0.29f, 0.43f)
private val PosterBlobFreqY = floatArrayOf(0.51f, 0.41f, 0.33f)
private val PosterBlobPhaseX = floatArrayOf(0.0f, 2.0944f, 4.1888f)
private val PosterBlobPhaseY = floatArrayOf(1.0472f, 3.1416f, 5.2360f)

private class PosterBlobBrushCache {
    private val lastColors = arrayOf(Color.Unspecified, Color.Unspecified, Color.Unspecified)
    private val brushes = arrayOfNulls<Brush>(3)

    fun obtain(slot: Int, color: Color): Brush {
        val idx = slot.coerceIn(0, 2)
        val cached = brushes[idx]
        if (cached != null && lastColors[idx] == color) return cached
        lastColors[idx] = color
        return Brush.radialGradient(
            0.0f to color.copy(alpha = 0.76f),
            0.40f to color.copy(alpha = 0.42f),
            0.75f to color.copy(alpha = 0.14f),
            1.0f to Color.Transparent,
            center = Offset.Zero,
            radius = PosterUnitGlowRadius,
        ).also { brushes[idx] = it }
    }
}

private fun posterGearPath(out: Path, center: Offset, radius: Float, teeth: Int): Path {
    out.rewind()
    val steps = teeth * 4
    val stepAngle = PI.toFloat() * 2f / steps
    for (step in 0 until steps) {
        val angle = step * stepAngle
        val r = radius * if (step % 4 < 2) 1f else 0.94f
        val x = center.x + cos(angle) * r
        val y = center.y + sin(angle) * r
        if (step == 0) out.moveTo(x, y) else out.lineTo(x, y)
    }
    out.close()
    return out
}
