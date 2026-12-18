package cp.player.app.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.RoundedStarShape
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqFilterType
import cp.player.core.playback.EqualizerViewMode
import cp.player.core.playback.FlickPeqMapper
import kotlin.math.abs
import kotlin.math.roundToInt

// ===== 均衡器三视图与响应曲线 =====

@Composable
internal fun EqualizerViewBody(
    bands: List<EqBand>,
    enabled: Boolean,
    viewMode: EqualizerViewMode,
    s: CpStrings,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    when (viewMode) {
        EqualizerViewMode.SLIDERS -> {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val perPage = if (maxWidth >= 520.dp) 10 else 5
                val pageCount = ((bands.size + perPage - 1) / perPage).coerceAtLeast(1)
                if (pageCount == 1) {
                    EqualizerFaderConsole(
                        bands = bands,
                        enabled = enabled,
                        compact = false,
                        onBandGainChange = onBandGainChange,
                        onBandGainChangeFinished = onBandGainChangeFinished,
                    )
                } else {
                    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
                            val start = page * perPage
                            val pageBands = bands.drop(start).take(perPage)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                pageBands.forEachIndexed { localIndex, band ->
                                    val globalIndex = start + localIndex
                                    VerticalFaderColumn(
                                        bandIndex = globalIndex,
                                        band = band,
                                        enabled = enabled,
                                        compact = false,
                                        starThumb = true,
                                        onGainChange = { gain ->
                                            onBandGainChange(globalIndex, gain)
                                        },
                                        onGainChangeFinished = onBandGainChangeFinished,
                                    )
                                }
                            }
                        }
                        PageDots(count = pageCount, selected = pagerState.currentPage)
                    }
                }
            }
        }
        EqualizerViewMode.GRAPH -> {
            GraphFaderView(
                bands = bands,
                enabled = enabled,
                onBandGainChange = onBandGainChange,
                onBandGainChangeFinished = onBandGainChangeFinished,
            )
        }
        EqualizerViewMode.HYBRID -> {
            HybridView(
                bands = bands,
                enabled = enabled,
                s = s,
                onBandGainChange = onBandGainChange,
                onBandGainChangeFinished = onBandGainChangeFinished,
            )
        }
    }
}

internal fun slidersPageCount(bandCount: Int): Int = ((bandCount + 4) / 5).coerceAtLeast(1)

internal fun bandsForSlidersPage(bands: List<EqBand>, page: Int): List<EqBand> {
    if (bands.size <= 5) return bands
    val start = slidersPageStart(page, bands.size)
    return bands.drop(start).take(5)
}

internal fun slidersPageStart(page: Int, bandCount: Int): Int =
    if (bandCount <= 5) 0 else page.coerceAtLeast(0) * 5

@Composable
private fun PageDots(count: Int, selected: Int) {
    if (count <= 1) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { index ->
            Box(
                modifier = Modifier
                    .size(if (index == selected) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (index == selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
            )
        }
    }
}

@Composable
private fun GraphFaderView(
    bands: List<EqBand>,
    enabled: Boolean,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    val graphPrimaryColor = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(290.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val count = bands.size.coerceAtLeast(1)
        val columnWidth = maxOf(42.dp, maxWidth / count)
        val contentWidth = columnWidth * count
        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(rememberScrollState()),
        ) {
            Box(modifier = Modifier.width(contentWidth).fillMaxHeight()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    bands.forEachIndexed { index, band ->
                        Box(modifier = Modifier.width(columnWidth).fillMaxSize()) {
                            VerticalFaderColumn(
                                bandIndex = index,
                                band = band,
                                enabled = enabled,
                                compact = true,
                                starThumb = false,
                                onGainChange = { gain -> onBandGainChange(index, gain) },
                                onGainChangeFinished = onBandGainChangeFinished,
                                fillHeight = true,
                            )
                        }
                    }
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = GRAPH_GAIN_LABEL_HEIGHT + GRAPH_COLUMN_GAP),
                ) {
                    if (bands.isEmpty()) return@Canvas
                    val primary = if (enabled) {
                        graphPrimaryColor
                    } else {
                        graphPrimaryColor.copy(alpha = 0.4f)
                    }
                    val points = bands.mapIndexed { index, band ->
                        val x = if (bands.size == 1) size.width / 2f else {
                            columnWidth.toPx() * (index.toFloat() + 0.5f)
                        }
                        val y = graphYForGain(band.gainDb, GRAPH_TRACK_HEIGHT.toPx())
                        Offset(x, y)
                    }
                    val stroke = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            val prev = points[i - 1]
                            val curr = points[i]
                            val dx = (curr.x - prev.x) * 0.2f
                            cubicTo(
                                prev.x + dx, prev.y,
                                curr.x - dx, curr.y,
                                curr.x, curr.y,
                            )
                        }
                    }
                    val fill = Path().apply {
                        addPath(stroke)
                        lineTo(points.last().x, GRAPH_TRACK_HEIGHT.toPx())
                        lineTo(points.first().x, GRAPH_TRACK_HEIGHT.toPx())
                        close()
                    }
                    drawPath(
                        path = fill,
                        brush = Brush.verticalGradient(
                            colors = listOf(primary.copy(alpha = 0.3f), Color.Transparent),
                            startY = 0f,
                            endY = GRAPH_TRACK_HEIGHT.toPx(),
                        ),
                    )
                    drawPath(path = stroke, color = primary, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
    }
}

internal fun graphYForGain(gainDb: Float, heightPx: Float): Float {
    if (heightPx <= 0f) return 0f
    val ratio = ((gainDb - EqBand.EQ_GAIN_MIN_DB) /
        (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
    return heightPx * (1f - ratio)
}

@Composable
private fun HybridView(
    bands: List<EqBand>,
    enabled: Boolean,
    s: CpStrings,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    val itemsPerPage = 3
    val groups = remember(bands) {
        if (bands.isEmpty()) listOf(emptyList()) else bands.chunked(itemsPerPage)
    }
    var selectedGroup by remember { mutableStateOf(0) }
    val safeGroup = selectedGroup.coerceIn(0, groups.lastIndex.coerceAtLeast(0))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CpText(
                text = s.audioEffect.frequencyResponseTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            CpText(
                text = s.audioEffect.frequencyResponseNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            EqualizerCurveCard(
                bands = bands,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().height(190.dp),
            )
        }

        if (groups.size > 1) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                groups.forEachIndexed { idx, group ->
                    val label = when {
                        groups.size == 2 && idx == 0 -> s.audioEffect.hybridBandLowTitle
                        groups.size == 2 && idx == 1 -> s.audioEffect.hybridBandHighTitle
                        group.size == 1 -> formatHzShort(group.first().frequencyHz)
                        else -> "${formatHzShort(group.first().frequencyHz)}–${formatHzShort(group.last().frequencyHz)}"
                    }
                    PresetTabPill(
                        label = label,
                        selected = safeGroup == idx,
                        showStar = false,
                        onClick = { selectedGroup = idx },
                    )
                }
            }
        }

        val groupBands = groups.getOrElse(safeGroup) { emptyList() }
        val startIndex = safeGroup * itemsPerPage
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groupBands.forEachIndexed { localIndex, band ->
                val globalIndex = startIndex + localIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.widthIn(min = 52.dp)) {
                        CpText(
                            text = formatHzShort(band.frequencyHz),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        val meta = buildList {
                            if (band.type != EqFilterType.PEAKING) add(band.type.token)
                            band.q?.let { add("${FlickPeqMapper.bandwidthForQ(it)}oct") }
                        }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            CpText(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Slider(
                        value = band.gainDb,
                        onValueChange = { gain -> onBandGainChange(globalIndex, gain) },
                        onValueChangeFinished = onBandGainChangeFinished,
                        valueRange = EqBand.EQ_GAIN_MIN_DB..EqBand.EQ_GAIN_MAX_DB,
                        enabled = enabled && band.type.gainBased,
                        modifier = Modifier.weight(1f),
                    )
                    CpText(
                        text = if (band.type.gainBased) formatGain(band.gainDb) else band.type.token,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (abs(band.gainDb) > 0.05f && enabled && band.type.gainBased) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.widthIn(min = 38.dp),
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

@Composable
private fun EqualizerFaderConsole(
    bands: List<EqBand>,
    enabled: Boolean,
    compact: Boolean = false,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bands.forEachIndexed { index, band ->
            VerticalFaderColumn(
                bandIndex = index,
                band = band,
                enabled = enabled,
                compact = compact,
                starThumb = true,
                onGainChange = { gain -> onBandGainChange(index, gain) },
                onGainChangeFinished = onBandGainChangeFinished,
            )
        }
    }
}

@Composable
private fun VerticalFaderColumn(
    bandIndex: Int,
    band: EqBand,
    enabled: Boolean,
    compact: Boolean,
    starThumb: Boolean,
    onGainChange: (Float) -> Unit,
    onGainChangeFinished: () -> Unit,
    fillHeight: Boolean = false,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val railColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val isNonZero = abs(band.gainDb) > 0.05f

    val liveGainDb = rememberUpdatedState(band.gainDb)
    val liveOnGainChange = rememberUpdatedState(onGainChange)
    val liveOnGainChangeFinished = rememberUpdatedState(onGainChangeFinished)
    val haptics = LocalCpHaptics.current
    val liveHaptics = rememberUpdatedState(haptics)
    var lastHapticStep by remember(bandIndex) { mutableStateOf(0) }

    val trackHeight = if (fillHeight) GRAPH_TRACK_HEIGHT else if (compact) 150.dp else 200.dp
    // GRAPH 的 16dp 圆球要画在 4dp 轨道之外，所以手势盒按 40dp 宽量、
    // 轨道线只画在盒中央 4dp；若盒子本身就 4dp 宽，圆球会被 clip 裁成竖条。
    val trackWidth = 40.dp
    val thumbSize = if (starThumb) 28.dp else 16.dp
    val density = LocalDensity.current
    val railWidthPx = with(density) { if (starThumb) 8.dp.toPx() else 4.dp.toPx() }
    val thumbRadiusPx = with(density) { thumbSize.toPx() / 2f }
    val centerDotRadiusPx = with(density) { 3.dp.toPx() }
    val starThumbOffsetPx = if (starThumb) {
        val normalizedNow = ((band.gainDb - EqBand.EQ_GAIN_MIN_DB) /
            (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
        ((1f - normalizedNow) * with(density) { trackHeight.toPx() } - thumbRadiusPx).roundToInt()
    } else {
        0
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (starThumb) 8.dp else 4.dp),
        modifier = if (fillHeight) Modifier.fillMaxSize() else Modifier,
    ) {
        if (starThumb) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                CpText(
                    text = formatGainShort(band.gainDb),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        } else {
            Box(modifier = Modifier.height(GRAPH_GAIN_LABEL_HEIGHT), contentAlignment = Alignment.Center) {
                CpText(
                    text = formatGain(band.gainDb),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isNonZero && enabled) {
                        primaryColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }

        Box(
            modifier = Modifier
                .width(trackWidth)
                .height(trackHeight)
                .clip(CircleShape)
                .pointerInput(bandIndex, enabled, starThumb) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val startY = down.position.y
                        val trackPx = size.height.toFloat()
                        liveOnGainChange.value(faderGainAtY(startY, trackPx))
                        lastHapticStep = faderHapticStep(liveGainDb.value)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: break
                            if (!change.pressed) break
                            change.consume()
                            val gain = faderGainAtY(change.position.y, trackPx)
                            liveOnGainChange.value(gain)
                            val step = faderHapticStep(gain)
                            if (step != lastHapticStep) {
                                lastHapticStep = step
                                liveHaptics.value.perform(CpHaptic.Tick)
                            }
                        }
                        liveOnGainChangeFinished.value()
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val normalized = ((band.gainDb - EqBand.EQ_GAIN_MIN_DB) /
                    (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
                val thumbY = size.height * (1f - normalized)
                val active = if (enabled) primaryColor else primaryColor.copy(alpha = 0.4f)
                val railWidth = railWidthPx
                val railRadius = railWidth / 2f
                drawRoundRect(
                    color = railColor,
                    topLeft = Offset((size.width - railWidth) / 2f, 0f),
                    size = Size(railWidth, size.height),
                    cornerRadius = CornerRadius(railRadius, railRadius),
                )
                // 星钮推子按原版画法：填充从轨道底色下方一直画到星钮中心（整条上色），
                // 不从 0dB 中线起算 —— 从中线起算会在星钮下方留一截没接上的小尾巴。
                // 非星钮（GRAPH）只留轨道与圆球，填充线会在球下方留一截突兀短线。
                if (starThumb && thumbY > 1f) {
                    drawRoundRect(
                        color = active,
                        topLeft = Offset((size.width - railWidth) / 2f, 0f),
                        size = Size(railWidth, thumbY),
                        cornerRadius = CornerRadius(railRadius, railRadius),
                    )
                }
                if (!starThumb) {
                    drawCircle(
                        color = active,
                        radius = thumbRadiusPx,
                        center = Offset(size.width / 2f, thumbY),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = centerDotRadiusPx,
                        center = Offset(size.width / 2f, thumbY),
                    )
                }
            }
            if (starThumb) {
                val rotation = starRotationDegrees(band.gainDb)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset {
                            IntOffset(
                                0,
                                starThumbOffsetPx,
                            )
                        }
                        .size(thumbSize)
                        .rotate(rotation)
                        .clip(RoundedStarShape(sides = 8, curve = 0.1))
                        .background(if (enabled) primaryColor else primaryColor.copy(alpha = 0.4f)),
                )
            }
        }

        CpText(
            text = if (starThumb) formatHz(band.frequencyHz) else formatHzShort(band.frequencyHz),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
internal fun EqualizerCurveCard(
    bands: List<EqBand>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    highlightedBandIndex: Int? = null,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val containerBg = MaterialTheme.colorScheme.surfaceContainerLowest
    val disabledAlpha = if (enabled) 1f else 0.45f

    val sampledDb = remember(bands) { samplePeqResponse(bands, CURVE_SAMPLE_COUNT) }
    val markers = remember(bands) {
        bands.map { band ->
            peqFrequencyRatio(band.frequencyHz) to peqResponseDb(bands, band.frequencyHz)
        }
    }

    val measurer = rememberTextMeasurer()
    val tickStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 9.sp,
    )
    val tickLabels = remember(measurer, tickStyle) {
        FREQUENCY_TICKS.map { (hz, text) -> hz to measurer.measure(text, tickStyle) }
    }

    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(containerBg)
            .border(1.dp, outlineVariant.copy(alpha = 0.5f), MaterialTheme.shapes.extraLarge)
            .padding(12.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val midY = height / 2f

            tickLabels.forEach { (hz, layout) ->
                val x = peqFrequencyRatio(hz) * width
                drawLine(
                    color = outlineVariant.copy(alpha = 0.16f * disabledAlpha),
                    start = Offset(x, 0f),
                    end = Offset(x, height),
                    strokeWidth = 1.dp.toPx(),
                )
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        (x - layout.size.width / 2f)
                            .coerceIn(0f, (width - layout.size.width).coerceAtLeast(0f)),
                        height - layout.size.height,
                    ),
                )
            }

            drawLine(
                color = outlineVariant.copy(alpha = 0.8f * disabledAlpha),
                start = Offset(0f, midY),
                end = Offset(width, midY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f),
            )
            drawLine(
                color = outlineVariant.copy(alpha = 0.25f * disabledAlpha),
                start = Offset(0f, 0f),
                end = Offset(width, 0f),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = outlineVariant.copy(alpha = 0.25f * disabledAlpha),
                start = Offset(0f, height),
                end = Offset(width, height),
                strokeWidth = 1.dp.toPx(),
            )

            if (sampledDb.size < 2) return@Canvas
            val lastIndex = sampledDb.size - 1
            fun xAt(index: Int): Float = width * index / lastIndex
            fun yOfDb(db: Float): Float {
                val ratio = ((db - EqBand.EQ_GAIN_MIN_DB) /
                    (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
                return height * (1f - ratio)
            }

            val curvePath = Path()
            val fillPath = Path()
            curvePath.moveTo(0f, yOfDb(sampledDb[0]))
            fillPath.moveTo(0f, midY)
            fillPath.lineTo(0f, yOfDb(sampledDb[0]))
            for (i in 1..lastIndex) {
                val x = xAt(i)
                val y = yOfDb(sampledDb[i])
                curvePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            fillPath.lineTo(width, midY)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.28f * disabledAlpha),
                        primaryColor.copy(alpha = 0.05f * disabledAlpha),
                    ),
                    startY = 0f,
                    endY = height,
                ),
            )
            drawPath(
                path = curvePath,
                color = if (enabled) primaryColor else primaryColor.copy(alpha = 0.4f),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )

            markers.forEachIndexed { index, (ratio, db) ->
                val center = Offset(ratio * width, yOfDb(db))
                val isHighlighted = highlightedBandIndex == index
                if (isHighlighted) {
                    drawCircle(
                        color = tertiaryColor.copy(alpha = 0.25f * disabledAlpha),
                        radius = 8.dp.toPx(),
                        center = center,
                    )
                }
                drawCircle(
                    color = containerBg,
                    radius = if (isHighlighted) 5.dp.toPx() else 4.dp.toPx(),
                    center = center,
                )
                drawCircle(
                    color = when {
                        isHighlighted -> tertiaryColor
                        enabled -> primaryColor
                        else -> primaryColor.copy(alpha = 0.5f)
                    },
                    radius = if (isHighlighted) 3.8.dp.toPx() else 3.dp.toPx(),
                    center = center,
                )
            }
        }

        CpText(
            text = "+12 dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.TopStart).background(containerBg),
        )
        CpText(
            text = "0 dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterStart).background(containerBg),
        )
        CpText(
            text = "-12 dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomStart).background(containerBg),
        )
    }
}
