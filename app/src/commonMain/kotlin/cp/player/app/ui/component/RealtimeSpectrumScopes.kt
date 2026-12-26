package cp.player.app.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.core.spectrum.RealtimeSpectrumSnapshot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun RealtimeSpectrumCanvas(
    isZh: Boolean,
    snapshot: RealtimeSpectrumSnapshot?,
    engineUnsupported: Boolean,
    viewMode: RealtimeViewMode,
    renderStyle: RealtimeRenderStyle,
    logScale: Boolean,
    minHz: Float,
    maxHz: Float,
    realBins: FloatArray,
    outBins: FloatArray,
    peakReal: FloatArray,
    peakOut: FloatArray,
    cursorX: Float,
    onCursorMove: (Float) -> Unit,
    onWheelZoom: (Float) -> Unit,
    compact: Boolean = false,
) {
    val cursorIdx = (cursorX * (RT_BIN_COUNT - 1)).roundToInt().coerceIn(0, RT_BIN_COUNT - 1)
    val cursorFreq = rtFreqAt(cursorX, minHz, maxHz, logScale)
    val realDbAtCursor = realBins.getOrElse(cursorIdx) { RT_MIN_DB }
    val outDbAtCursor = outBins.getOrElse(cursorIdx) { RT_MIN_DB }
    val deltaDb = outDbAtCursor - realDbAtCursor

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 200.dp else 240.dp)
            .clip(RoundedCornerShape(if (compact) 14.dp else 16.dp))
            .background(ScopeBackground)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(if (compact) 14.dp else 16.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onCursorMove((down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        onCursorMove((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                        change.consume()
                    }
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Scroll) {
                            val change = event.changes.firstOrNull() ?: continue
                            val dy = change.scrollDelta.y
                            if (abs(dy) > 0.01f) {
                                onCursorMove((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                                onWheelZoom(if (dy > 0f) 1.25f else 0.78f)
                                change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padTop = 26f
            val padBottom = 22f
            val plotH = (h - padTop - padBottom).coerceAtLeast(1f)

            fun dbToY(db: Float): Float {
                val frac = ((RT_MAX_DB - db) / RT_DB_SPAN).coerceIn(0f, 1f)
                return padTop + frac * plotH
            }

            // 水平 dB 网格线
            val dbLines = listOf(0f, -18f, -36f, -54f, -72f, -90f)
            for (db in dbLines) {
                val y = dbToY(db)
                drawLine(
                    color = Color.White.copy(alpha = if (db == 0f) 0.14f else 0.07f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f,
                )
            }

            // 垂直频率网格线
            val freqTicks = if (logScale && maxHz / max(minHz, 1f) > 3f) {
                listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10_000f, 15_000f, 20_000f, 22_050f, 24_000f, 30_000f, 40_000f, 48_000f, 96_000f)
            } else {
                listOf(0.2f, 0.4f, 0.6f, 0.8f).map { minHz + it * (maxHz - minHz) }
            }
            for (hz in freqTicks) {
                if (hz <= minHz || hz >= maxHz) continue
                val x = rtFracOf(hz, minHz, maxHz, logScale) * w
                drawLine(
                    color = Color.White.copy(alpha = 0.07f),
                    start = Offset(x, padTop),
                    end = Offset(x, padTop + plotH),
                    strokeWidth = 1f,
                )
            }

            val isCompare = viewMode == RealtimeViewMode.CompareResample || viewMode == RealtimeViewMode.CompareFinal
            val showReal = isCompare || viewMode == RealtimeViewMode.RealOnly
            val showOut = isCompare || viewMode == RealtimeViewMode.FinalOnly

            if (renderStyle == RealtimeRenderStyle.Curve) {
                if (showReal) {
                    drawSpectrumCurve(
                        bins = realBins,
                        peakBins = peakReal,
                        w = w,
                        plotBottom = padTop + plotH,
                        dbToY = ::dbToY,
                        lineColor = RealColor,
                        fillAlphaTop = if (isCompare) 0.22f else 0.34f,
                        peakColor = PeakHoldRealColor,
                    )
                }
                if (showOut) {
                    drawSpectrumCurve(
                        bins = outBins,
                        peakBins = peakOut,
                        w = w,
                        plotBottom = padTop + plotH,
                        dbToY = ::dbToY,
                        lineColor = ResampledColor,
                        fillAlphaTop = if (isCompare) 0.16f else 0.34f,
                        peakColor = PeakHoldOutColor,
                    )
                }
            } else {
                drawSpectrumBars(
                    realBins = realBins,
                    outBins = outBins,
                    peakReal = peakReal,
                    peakOut = peakOut,
                    showReal = showReal,
                    showOut = showOut,
                    compare = isCompare,
                    barCount = if (compact) 48 else 64,
                    w = w,
                    plotBottom = padTop + plotH,
                    dbToY = ::dbToY,
                )
            }

            // 源 / 输出 Nyquist 截止线
            snapshot?.let { s ->
                if (s.sourceNyquistHz > minHz && s.sourceNyquistHz <= maxHz * 1.001f) {
                    val x = rtFracOf(s.sourceNyquistHz, minHz, maxHz, logScale) * w
                    drawLine(
                        color = RealColor.copy(alpha = 0.78f),
                        start = Offset(x, padTop),
                        end = Offset(x, padTop + plotH),
                        strokeWidth = 1.6f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                }
                if (s.isResampling && s.outputNyquistHz > minHz && s.outputNyquistHz <= maxHz * 1.001f && abs(s.outputNyquistHz - s.sourceNyquistHz) > 50f) {
                    val x = rtFracOf(s.outputNyquistHz, minHz, maxHz, logScale) * w
                    drawLine(
                        color = ResampledColor.copy(alpha = 0.78f),
                        start = Offset(x, padTop),
                        end = Offset(x, padTop + plotH),
                        strokeWidth = 1.6f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                }
            }

            // 交互式十字准星
            val cx = cursorX * w
            drawLine(
                color = Color.White.copy(alpha = 0.42f),
                start = Offset(cx, padTop),
                end = Offset(cx, padTop + plotH),
                strokeWidth = 1.1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
            )
            if (showReal) {
                drawCircle(color = RealColor, radius = 4f, center = Offset(cx, dbToY(realDbAtCursor)))
            }
            if (showOut) {
                drawCircle(color = ResampledColor, radius = 4f, center = Offset(cx, dbToY(outDbAtCursor)))
            }
        }

        // 左上角 dBFS 标尺
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .padding(start = 6.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("0", "-36", "-72", "-102").forEach { tick ->
                Text(
                    text = tick,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.46f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // 顶部读数浮标（预留左侧 dBFS 刻度宽度避免重叠）
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(start = 34.dp, end = 6.dp, top = 6.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color.Black.copy(alpha = 0.68f))
                .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(7.dp))
                .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = 3.dp),
        ) {
            val freqLabel = if (compact) rtFormatFreq(cursorFreq).replace(" ", "") else rtFormatFreq(cursorFreq)
            val sign = if (deltaDb >= 0f) "+" else ""
            val readout = when (viewMode) {
                RealtimeViewMode.RealOnly ->
                    if (compact) "$freqLabel S ${rtFmt1(realDbAtCursor)}"
                    else "$freqLabel  SRC ${rtFmt1(realDbAtCursor)} dB"
                RealtimeViewMode.FinalOnly ->
                    if (compact) "$freqLabel F ${rtFmt1(outDbAtCursor)}"
                    else "$freqLabel  FINAL ${rtFmt1(outDbAtCursor)} dB"
                RealtimeViewMode.CompareFinal ->
                    if (compact) "$freqLabel P ${rtFmt1(realDbAtCursor)} F ${rtFmt1(outDbAtCursor)} Δ$sign${rtFmt1(deltaDb)}"
                    else "$freqLabel  PRE ${rtFmt1(realDbAtCursor)}  FINAL ${rtFmt1(outDbAtCursor)}  Δ$sign${rtFmt1(deltaDb)} dB"
                RealtimeViewMode.CompareResample ->
                    if (compact) "$freqLabel S ${rtFmt1(realDbAtCursor)} R ${rtFmt1(outDbAtCursor)} Δ$sign${rtFmt1(deltaDb)}"
                    else "$freqLabel  SRC ${rtFmt1(realDbAtCursor)}  RES ${rtFmt1(outDbAtCursor)}  Δ$sign${rtFmt1(deltaDb)} dB"
            }
            Text(
                text = readout,
                fontSize = if (compact) 9.sp else 10.sp,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 底部频率刻度角标
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val labels = listOf(0f, 0.25f, 0.5f, 0.75f, 1f).map { f ->
                val raw = rtFormatFreq(rtFreqAt(f, minHz, maxHz, logScale))
                if (compact) raw.replace(" ", "") else raw
            }
            labels.forEach { label ->
                Text(
                    text = label,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.52f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (engineUnsupported || snapshot == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(
                    text = when {
                        engineUnsupported && isZh -> "当前后端不支持实时双采样点 FFT"
                        engineUnsupported -> "Real-time dual-tap FFT unavailable"
                        isZh -> "等待音频流…"
                        else -> "Waiting for audio…"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        }
    }
}

/**
 * 独立残差差异示波器：绘制 `Δ = OUT − SRC`（单位 dB），放大查看通带纹波与阻带衰减。
 */
@Composable
internal fun RealtimeDiffScope(
    isZh: Boolean,
    viewMode: RealtimeViewMode,
    minHz: Float,
    maxHz: Float,
    logScale: Boolean,
    realBins: FloatArray,
    outBins: FloatArray,
    diffScale: DiffScale,
    onCycleScale: () -> Unit,
    cursorX: Float,
    onCursorMove: (Float) -> Unit,
    compact: Boolean = false,
) {
    val halfSpan = diffScale.halfSpanDb
    // Bins below this level in both taps are noise-floor estimates: their dB
    // difference is dominated by random periodogram variance, not filter response.
    val gateDb = RT_MIN_DB + 22f
    fun diffAt(index: Int): Float {
        val r = realBins.getOrElse(index) { RT_MIN_DB }
        val o = outBins.getOrElse(index) { RT_MIN_DB }
        return if (max(r, o) <= gateDb) 0f else o - r
    }
    val cursorIdx = (cursorX * (RT_BIN_COUNT - 1)).roundToInt().coerceIn(0, RT_BIN_COUNT - 1)
    val deltaAtCursor = diffAt(cursorIdx)

    var maxAbsDelta = 0f
    for (i in 0 until min(realBins.size, outBins.size)) {
        val d = abs(diffAt(i))
        if (d > maxAbsDelta) maxAbsDelta = d
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 84.dp else 96.dp)
            .clip(RoundedCornerShape(if (compact) 12.dp else 14.dp))
            .background(ScopeBackground)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(if (compact) 12.dp else 14.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onCursorMove((down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        onCursorMove((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                        change.consume()
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padTop = 24f
            val padBottom = 8f
            val plotH = (h - padTop - padBottom).coerceAtLeast(1f)
            val zeroY = padTop + plotH * 0.5f

            fun diffToY(delta: Float): Float {
                val norm = (delta / halfSpan).coerceIn(-1f, 1f)
                return zeroY - norm * (plotH * 0.5f)
            }

            // 基准 0 dB 与 ±半量程虚线
            drawLine(
                color = Color.White.copy(alpha = 0.24f),
                start = Offset(0f, zeroY),
                end = Offset(w, zeroY),
                strokeWidth = 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            )
            drawLine(
                color = Color.White.copy(alpha = 0.06f),
                start = Offset(0f, padTop),
                end = Offset(w, padTop),
                strokeWidth = 1f,
            )
            drawLine(
                color = Color.White.copy(alpha = 0.06f),
                start = Offset(0f, padTop + plotH),
                end = Offset(w, padTop + plotH),
                strokeWidth = 1f,
            )

            val n = min(realBins.size, outBins.size)
            if (n >= 2) {
                val last = n - 1
                val barStep = w / n
                for (i in 0 until n) {
                    val d = diffAt(i)
                    if (abs(d) < 0.05f) continue
                    val x = i * barStep
                    val y = diffToY(d)
                    val top = min(zeroY, y)
                    val bh = abs(y - zeroY).coerceAtLeast(1f)
                    val col = if (d >= 0f) ResampledColor else DiffNegColor
                    drawRect(
                        color = col.copy(alpha = 0.42f),
                        topLeft = Offset(x, top),
                        size = Size(max(barStep, 1.2f), bh),
                    )
                }

                val path = Path()
                for (i in 0..last) {
                    val x = (i.toFloat() / last) * w
                    val y = diffToY(diffAt(i))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = Color.White.copy(alpha = 0.85f),
                    style = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            // 同步十字准星
            val cx = cursorX * w
            drawLine(
                color = Color.White.copy(alpha = 0.42f),
                start = Offset(cx, padTop),
                end = Offset(cx, padTop + plotH),
                strokeWidth = 1.1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
            )
            drawCircle(
                color = if (deltaAtCursor >= 0f) ResampledColor else DiffNegColor,
                radius = 3.5f,
                center = Offset(cx, diffToY(deltaAtCursor)),
            )
        }

        // 顶部单行标题与量程切换（避免窄屏左右浮标重叠）
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val diffTitle = when (viewMode) {
                    RealtimeViewMode.CompareFinal ->
                        if (compact) "Δ FIN−PRE" else if (isZh) "差异 Δ (FINAL − PRE)" else "Diff Δ (FINAL − PRE)"
                    else ->
                        if (compact) "Δ RES−SRC" else if (isZh) "差异 Δ (RES − SRC)" else "Diff Δ (RES − SRC)"
                }
                Text(
                    text = diffTitle,
                    fontSize = if (compact) 9.sp else 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (compact) "MAX ${rtFmt1(maxAbsDelta)}" else "MAX ${rtFmt1(maxAbsDelta)} dB",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.50f),
                    maxLines = 1,
                    softWrap = false,
                )
            }

            // 右侧量程切换按钮（点击循环 ±3 / ±12 / ±36 dB）
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable(onClick = onCycleScale)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                val sign = if (deltaAtCursor >= 0f) "+" else ""
                val readout = if (compact) {
                    "$sign${rtFmt1(deltaAtCursor)} · ${diffScale.label.replace(" ", "")}"
                } else {
                    "${rtFormatFreq(rtFreqAt(cursorX, minHz, maxHz, logScale))}  $sign${rtFmt1(deltaAtCursor)} dB  [${diffScale.label}]"
                }
                Text(
                    text = readout,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private fun DrawScope.drawSpectrumCurve(
    bins: FloatArray,
    peakBins: FloatArray,
    w: Float,
    plotBottom: Float,
    dbToY: (Float) -> Float,
    lineColor: Color,
    fillAlphaTop: Float,
    peakColor: Color,
) {
    if (bins.size < 2) return
    val path = Path()
    val fill = Path()
    val peakPath = Path()
    val last = bins.size - 1

    for (i in 0..last) {
        val x = (i.toFloat() / last) * w
        val y = dbToY(bins[i])
        val py = dbToY(peakBins[i])
        if (i == 0) {
            path.moveTo(x, y)
            fill.moveTo(x, plotBottom)
            fill.lineTo(x, y)
            peakPath.moveTo(x, py)
        } else {
            path.lineTo(x, y)
            fill.lineTo(x, y)
            peakPath.lineTo(x, py)
        }
    }
    fill.lineTo(w, plotBottom)
    fill.close()

    drawPath(
        path = fill,
        brush = Brush.verticalGradient(
            colors = listOf(lineColor.copy(alpha = fillAlphaTop), Color.Transparent),
            startY = 0f,
            endY = plotBottom,
        ),
    )
    drawPath(
        path = peakPath,
        color = peakColor,
        style = Stroke(width = 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = path,
        color = lineColor,
        style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawSpectrumBars(
    realBins: FloatArray,
    outBins: FloatArray,
    peakReal: FloatArray,
    peakOut: FloatArray,
    showReal: Boolean,
    showOut: Boolean,
    compare: Boolean,
    barCount: Int,
    w: Float,
    plotBottom: Float,
    dbToY: (Float) -> Float,
) {
    val step = w / barCount
    val groupPad = 1.5f
    val binsPerBar = (RT_BIN_COUNT / barCount).coerceAtLeast(1)

    for (b in 0 until barCount) {
        val start = b * binsPerBar
        val end = min(RT_BIN_COUNT, start + binsPerBar)
        var rMax = RT_MIN_DB
        var oMax = RT_MIN_DB
        var prMax = RT_MIN_DB
        var poMax = RT_MIN_DB
        for (i in start until end) {
            if (realBins[i] > rMax) rMax = realBins[i]
            if (outBins[i] > oMax) oMax = outBins[i]
            if (peakReal[i] > prMax) prMax = peakReal[i]
            if (peakOut[i] > poMax) poMax = peakOut[i]
        }

        val xBase = b * step + groupPad * 0.5f
        val availW = (step - groupPad).coerceAtLeast(1f)
        if (compare && showReal && showOut) {
            val halfW = (availW - 1f) * 0.5f
            val ry = dbToY(rMax)
            val oy = dbToY(oMax)
            drawRoundRect(
                color = RealColor.copy(alpha = 0.85f),
                topLeft = Offset(xBase, ry),
                size = Size(halfW, (plotBottom - ry).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(1.5f, 1.5f),
            )
            drawRoundRect(
                color = ResampledColor.copy(alpha = 0.85f),
                topLeft = Offset(xBase + halfW + 1f, oy),
                size = Size(halfW, (plotBottom - oy).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(1.5f, 1.5f),
            )
            val pry = dbToY(prMax)
            val poy = dbToY(poMax)
            drawRect(PeakHoldRealColor, Offset(xBase, pry), Size(halfW, 1.8f))
            drawRect(PeakHoldOutColor, Offset(xBase + halfW + 1f, poy), Size(halfW, 1.8f))
        } else {
            val valDb = if (showReal) rMax else oMax
            val pkDb = if (showReal) prMax else poMax
            val col = if (showReal) RealColor else ResampledColor
            val pkCol = if (showReal) PeakHoldRealColor else PeakHoldOutColor
            val y = dbToY(valDb)
            drawRoundRect(
                color = col.copy(alpha = 0.88f),
                topLeft = Offset(xBase, y),
                size = Size(availW, (plotBottom - y).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(2f, 2f),
            )
            drawRect(pkCol, Offset(xBase, dbToY(pkDb)), Size(availW, 2f))
        }
    }
}
