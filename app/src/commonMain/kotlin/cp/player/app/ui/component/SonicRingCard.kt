package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.InsightStrings
import cp.player.app.platform.ImageSaveResult
import cp.player.app.platform.saveImageToLocal
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.UiEvents
import cp.player.core.insights.HOURS
import cp.player.core.insights.InsightsSummary
import io.github.alexzhirkevich.qrose.ImageFormat
import io.github.alexzhirkevich.qrose.toByteArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import cp.player.core.util.PlatformDispatchers
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val SonicRingPosterWidth = 1080
private const val SonicRingPosterHeight = 1350

/**
 * 原生「声音年轮（Sonic Color Ring）」卡片：
 * - 24 小时昼夜色谱极坐标环形可视化；
 * - 内圈 7 日周律脉冲弧；
 * - 支持点击任意小时扇区查看精确时长与全天占比；
 * - 支持一键离屏渲染并导出 1080×1350 高清个人听歌年轮卡片 PNG。
 */
@Composable
fun SonicRingCard(
    summary: InsightsSummary,
    strings: CpStrings,
    modifier: Modifier = Modifier,
) {
    val insightStrings = strings.insights
    val isDark = LocalIsDarkTheme.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()
    val fontFamily = MaterialTheme.typography.bodyLarge.fontFamily
    val density = LocalDensity.current
    val spDivisor = remember(density) { (density.density * density.fontScale).coerceAtLeast(0.1f) }

    val peakHour = remember(summary.hourBuckets) { peakHourOf(summary.hourBuckets) }
    val persona = remember(peakHour, insightStrings) { personaForPeakHour(peakHour, insightStrings) }
    val totalHourlyMs = remember(summary.hourBuckets) { summary.hourBuckets.sum() }
    var selectedHour by remember(summary.hourBuckets) { mutableStateOf<Int?>(null) }
    var isExporting by remember { mutableStateOf(false) }

    val reveal = remember { Animatable(0f) }
    LaunchedEffect(summary.totalMs, summary.playCount) {
        reveal.snapTo(0f)
        reveal.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        )
    }

    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceMuted = MaterialTheme.colorScheme.onSurfaceVariant
    val trackColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)
    val accent = remember(peakHour) { circadianColorForHour(peakHour ?: 22) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 顶栏：标题 + 人格徽标 + 导出按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CpText(
                            text = insightStrings.sonicRingTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = onSurface,
                        )
                        Surface(
                            shape = CircleShape,
                            color = accent.copy(alpha = 0.16f),
                        ) {
                            CpText(
                                text = persona,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    CpText(
                        text = insightStrings.sonicRingNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = onSurfaceMuted,
                        maxLines = 2,
                    )
                }

                Spacer(Modifier.width(10.dp))

                FilledTonalButton(
                    onClick = {
                        if (!isExporting) {
                            isExporting = true
                            scope.launch {
                                try {
                                    val bytes = withContext(Dispatchers.Default) {
                                        renderSonicRingPosterPng(
                                            summary = summary,
                                            strings = strings,
                                            textMeasurer = textMeasurer,
                                            fontFamily = fontFamily,
                                            spDivisor = spDivisor,
                                        )
                                    }
                                    val result = if (bytes == null || bytes.isEmpty()) {
                                        ImageSaveResult.Failed
                                    } else {
                                        withContext(PlatformDispatchers.IO) {
                                            saveImageToLocal(
                                                imageBytes = bytes,
                                                fileName = "CPPlayer-SonicRing",
                                                extension = "png",
                                                dialogTitle = insightStrings.sonicRingSaveDialogTitle,
                                            )
                                        }
                                    }
                                    when (result) {
                                        is ImageSaveResult.Saved -> {
                                            val msg = result.location?.let { insightStrings.sonicRingSavedTo(it) }
                                                ?: insightStrings.sonicRingSaved
                                            UiEvents.notify(msg)
                                        }
                                        ImageSaveResult.Cancelled -> Unit
                                        ImageSaveResult.Failed -> UiEvents.notify(insightStrings.sonicRingSaveFailed)
                                    }
                                } finally {
                                    isExporting = false
                                }
                            }
                        }
                    },
                    enabled = !isExporting && summary.totalMs > 0L,
                ) {
                    if (isExporting) {
                        CpLoadingIndicator(modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText(insightStrings.sonicRingExporting, maxLines = 1)
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        CpText(insightStrings.sonicRingExport, maxLines = 1)
                    }
                }
            }

            // 中央原生交互年轮画布
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 340.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f),
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(summary.hourBuckets) {
                                detectTapGestures { offset ->
                                    if (totalHourlyMs <= 0L) return@detectTapGestures
                                    val cx = size.width * 0.5f
                                    val cy = size.height * 0.5f
                                    val r = minOf(size.width, size.height) * 0.45f
                                    val dx = offset.x - cx
                                    val dy = offset.y - cy
                                    val dist = hypot(dx, dy)
                                    if (dist in (r * 0.36f)..(r * 1.05f)) {
                                        val deg = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 90.0 + 360.0) % 360.0
                                        val hour = ((deg + 7.5) / 15.0).toInt() % HOURS
                                        selectedHour = if (selectedHour == hour) null else hour
                                    } else if (dist < r * 0.36f) {
                                        selectedHour = null
                                    }
                                }
                            },
                    ) {
                        val ringRadius = minOf(size.width, size.height) * 0.44f
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val scale = (ringRadius / 150f).coerceAtLeast(0.4f)
                        val centerLabel = selectedHour?.let { h ->
                            "${h.toString().padStart(2, '0')}:00"
                        } ?: persona
                        val centerSub = selectedHour?.let { h ->
                            formatDurationCompact(summary.hourBuckets.getOrElse(h) { 0L }, strings)
                        } ?: peakHour?.let { insightStrings.sonicRingPeakHour(it) }
                            ?: formatDurationCompact(summary.totalMs, strings)

                        drawSonicRing(
                            center = center,
                            radius = ringRadius,
                            hourBuckets = summary.hourBuckets,
                            weekdayBuckets = summary.weekdayBuckets,
                            peakHour = peakHour,
                            selectedHour = selectedHour,
                            revealProgress = reveal.value,
                            centerTitle = centerLabel,
                            centerSubtitle = centerSub,
                            onSurface = onSurface,
                            onSurfaceMuted = onSurfaceMuted,
                            trackColor = trackColor,
                            textMeasurer = textMeasurer,
                            fontFamily = fontFamily,
                            spDivisor = spDivisor,
                            scale = scale,
                        )
                    }
                }
            }

            // 选中时段详情条 / 空态引导
            val inspectedHour = selectedHour
            AnimatedVisibility(visible = inspectedHour != null || totalHourlyMs == 0L) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = cpNestedSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val detailText = if (inspectedHour != null && totalHourlyMs > 0L) {
                        val ms = summary.hourBuckets.getOrElse(inspectedHour) { 0L }
                        val pct = ((ms * 100.0) / totalHourlyMs.toDouble()).roundToInt().coerceIn(0, 100)
                        insightStrings.sonicRingHourDetail(
                            hour = inspectedHour,
                            duration = formatDurationShort(ms, strings),
                            sharePercent = pct,
                        )
                    } else {
                        insightStrings.sonicRingEmptyHint
                    }
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (inspectedHour != null) {
                            val dotColor = circadianColorForHour(inspectedHour)
                            Surface(
                                shape = CircleShape,
                                color = dotColor,
                                modifier = Modifier.size(10.dp),
                            ) {}
                        }
                        CpText(
                            text = detailText,
                            style = MaterialTheme.typography.bodySmall,
                            color = onSurface,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 把「声音年轮」离屏渲染为 1080×1350 高清 PNG 分享卡片。
 */
internal fun renderSonicRingPosterPng(
    summary: InsightsSummary,
    strings: CpStrings,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    spDivisor: Float,
): ByteArray? = runCatching {
    val w = SonicRingPosterWidth
    val h = SonicRingPosterHeight
    val bitmap = ImageBitmap(w, h)
    val peakHour = peakHourOf(summary.hourBuckets)
    val accent = circadianColorForHour(peakHour ?: 22)
    val secondary = circadianColorForHour(((peakHour ?: 22) + 8) % HOURS)
    val persona = personaForPeakHour(peakHour, strings.insights)

    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = GraphicsCanvas(bitmap),
        size = Size(w.toFloat(), h.toFloat()),
    ) {
        // 深邃夜空渐变底 + 昼夜情绪光团
        drawRect(Color(0xFF0A0C12))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.42f), Color.Transparent),
                center = Offset(w * 0.25f, h * 0.28f),
                radius = w * 0.72f,
            ),
            center = Offset(w * 0.25f, h * 0.28f),
            radius = w * 0.72f,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondary.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(w * 0.80f, h * 0.72f),
                radius = w * 0.65f,
            ),
            center = Offset(w * 0.80f, h * 0.72f),
            radius = w * 0.65f,
        )

        val margin = 76f
        val safeDiv = spDivisor.coerceAtLeast(0.1f)
        val headerLabel = measureLine(
            textMeasurer = textMeasurer,
            text = "CPPLAYER · SONIC COLOR RING",
            pxSize = 20f,
            weight = FontWeight.SemiBold,
            color = Color(0x99F5F2EB),
            fontFamily = FontFamily.Monospace,
            maxWidth = w - (margin * 2).roundToInt(),
            spDivisor = safeDiv,
        )
        drawText(headerLabel, topLeft = Offset(margin, 74f))

        val personaLayout = measureLine(
            textMeasurer = textMeasurer,
            text = persona,
            pxSize = 54f,
            weight = FontWeight.ExtraBold,
            color = Color(0xFFF8F5EE),
            fontFamily = fontFamily,
            maxWidth = w - (margin * 2).roundToInt(),
            spDivisor = safeDiv,
        )
        drawText(personaLayout, topLeft = Offset(margin, 118f))

        // 中央声音年轮
        val ringCenter = Offset(w * 0.5f, h * 0.49f)
        val ringRadius = 352f
        val centerTitle = peakHour?.let { strings.insights.sonicRingPeakHour(it) } ?: strings.insights.sonicRingTitle
        val centerSub = formatDurationCompact(summary.totalMs, strings)
        drawSonicRing(
            center = ringCenter,
            radius = ringRadius,
            hourBuckets = summary.hourBuckets,
            weekdayBuckets = summary.weekdayBuckets,
            peakHour = peakHour,
            selectedHour = null,
            revealProgress = 1f,
            centerTitle = centerTitle,
            centerSubtitle = centerSub,
            onSurface = Color(0xFFF8F5EE),
            onSurfaceMuted = Color(0xA6ECE8DF),
            trackColor = Color.White.copy(alpha = 0.08f),
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            spDivisor = safeDiv,
            scale = ringRadius / 150f,
        )

        // 底部个人数据铭牌卡
        val cardTop = 1042f
        val cardW = w - margin * 2f
        val cardH = 228f
        drawRoundRect(
            color = Color(0x88141720),
            topLeft = Offset(margin, cardTop),
            size = Size(cardW, cardH),
            cornerRadius = CornerRadius(32f, 32f),
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.14f),
            topLeft = Offset(margin, cardTop),
            size = Size(cardW, cardH),
            cornerRadius = CornerRadius(32f, 32f),
            style = Stroke(width = 1.6f),
        )

        val colW = (cardW - 72f) / 3f
        val completionPct = if (summary.playCount > 0) {
            "${(summary.completedCount * 100f / summary.playCount).toInt()}%"
        } else {
            strings.insights.noData
        }
        val stats = listOf(
            strings.insights.metricTotal to formatDurationCompact(summary.totalMs, strings),
            strings.insights.metricStreak to strings.insights.daysLabel(summary.currentStreak),
            strings.insights.metricCompletionRate to completionPct,
        )
        stats.forEachIndexed { idx, (label, value) ->
            val x = margin + 36f + idx * colW
            val lLayout = measureLine(
                textMeasurer = textMeasurer,
                text = label,
                pxSize = 20f,
                weight = FontWeight.Medium,
                color = Color(0x99EDEAE3),
                fontFamily = fontFamily,
                maxWidth = colW.roundToInt(),
                spDivisor = safeDiv,
            )
            val vLayout = measureLine(
                textMeasurer = textMeasurer,
                text = value,
                pxSize = 34f,
                weight = FontWeight.Bold,
                color = Color(0xFFF8F5EE),
                fontFamily = fontFamily,
                maxWidth = colW.roundToInt(),
                spDivisor = safeDiv,
            )
            drawText(lLayout, topLeft = Offset(x, cardTop + 32f))
            drawText(vLayout, topLeft = Offset(x, cardTop + 62f))
        }

        val topArtist = summary.topArtists.firstOrNull()?.label
        val topTrack = summary.topTracks.firstOrNull()?.label
        val favSummary = buildList {
            if (!topArtist.isNullOrBlank()) add("${strings.insights.topArtistsTitle}: $topArtist")
            if (!topTrack.isNullOrBlank()) add("${strings.insights.topTracksTitle}: $topTrack")
        }.joinToString("   ·   ")

        if (favSummary.isNotBlank()) {
            val favLayout = measureLine(
                textMeasurer = textMeasurer,
                text = favSummary,
                pxSize = 22f,
                weight = FontWeight.Normal,
                color = accent,
                fontFamily = fontFamily,
                maxWidth = (cardW - 72f).roundToInt(),
                spDivisor = safeDiv,
            )
            drawText(favLayout, topLeft = Offset(margin + 36f, cardTop + 150f))
        }
    }
    bitmap.toByteArray(ImageFormat.PNG)
}.getOrNull()

private fun DrawScope.drawSonicRing(
    center: Offset,
    radius: Float,
    hourBuckets: List<Long>,
    weekdayBuckets: List<Long>,
    peakHour: Int?,
    selectedHour: Int?,
    revealProgress: Float,
    centerTitle: String,
    centerSubtitle: String,
    onSurface: Color,
    onSurfaceMuted: Color,
    trackColor: Color,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    spDivisor: Float,
    scale: Float,
) {
    // 1. 黑胶同心微纹参考圈
    val ringRatios = floatArrayOf(0.36f, 0.50f, 0.64f, 0.78f, 0.90f)
    ringRatios.forEach { ratio ->
        drawCircle(
            color = trackColor,
            radius = radius * ratio,
            center = center,
            style = Stroke(width = 1.2f * scale),
        )
    }

    // 2. 内圈 7 日周律脉冲弧
    val maxWeekday = weekdayBuckets.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val weekdayR = radius * 0.42f
    val arcSpan = 38f
    val arcGap = (360f / 7f) - arcSpan
    for (d in 0 until 7) {
        val ms = weekdayBuckets.getOrElse(d) { 0L }
        val ratio = if (ms <= 0L) 0f else (ms.toFloat() / maxWeekday).coerceIn(0f, 1f)
        val startAngle = -90f + d * (arcSpan + arcGap) + arcGap * 0.5f
        val color = circadianColorForHour((d * 3 + 2) % HOURS).copy(alpha = (0.18f + 0.65f * ratio) * revealProgress)
        drawArc(
            color = color,
            startAngle = startAngle,
            sweepAngle = arcSpan,
            useCenter = false,
            topLeft = Offset(center.x - weekdayR, center.y - weekdayR),
            size = Size(weekdayR * 2f, weekdayR * 2f),
            style = Stroke(width = (3.5f + 4.5f * ratio) * scale, cap = StrokeCap.Round),
        )
    }

    // 3. 外圈 24 小时昼夜声色花瓣
    val maxHourMs = hourBuckets.maxOrNull() ?: 0L
    val innerPetalR = radius * 0.53f
    val maxPetalSpan = radius * 0.35f
    val minPetalSpan = 8f * scale
    val strokeW = 9.5f * scale

    for (h in 0 until HOURS) {
        val ms = hourBuckets.getOrElse(h) { 0L }
        val angleRad = ((-90.0 + h * 15.0) * PI / 180.0).toFloat()
        val cosA = cos(angleRad)
        val sinA = sin(angleRad)
        val color = circadianColorForHour(h)
        val isHighlighted = h == selectedHour || (selectedHour == null && h == peakHour)

        if (maxHourMs > 0L && ms > 0L) {
            val norm = sqrt((ms.toFloat() / maxHourMs.toFloat()).coerceIn(0f, 1f))
            val len = (minPetalSpan + (maxPetalSpan - minPetalSpan) * norm) * revealProgress
            val start = Offset(center.x + cosA * innerPetalR, center.y + sinA * innerPetalR)
            val end = Offset(center.x + cosA * (innerPetalR + len), center.y + sinA * (innerPetalR + len))

            if (isHighlighted) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.42f * revealProgress), Color.Transparent),
                        center = end,
                        radius = 24f * scale,
                    ),
                    center = end,
                    radius = 24f * scale,
                )
            }

            drawLine(
                color = color.copy(alpha = if (selectedHour != null && selectedHour != h) 0.36f else 0.92f),
                start = start,
                end = end,
                strokeWidth = if (isHighlighted) strokeW * 1.28f else strokeW,
                cap = StrokeCap.Round,
            )
        } else {
            val tickStart = Offset(center.x + cosA * innerPetalR, center.y + sinA * innerPetalR)
            val tickEnd = Offset(center.x + cosA * (innerPetalR + 5f * scale), center.y + sinA * (innerPetalR + 5f * scale))
            drawLine(
                color = onSurfaceMuted.copy(alpha = if (h == selectedHour) 0.75f else 0.22f),
                start = tickStart,
                end = tickEnd,
                strokeWidth = if (h == selectedHour) strokeW * 0.9f else 3f * scale,
                cap = StrokeCap.Round,
            )
        }
    }

    // 4. 00 / 06 / 12 / 18 四个昼夜方位刻度
    val labelR = radius * 0.97f
    val cardinals = listOf(0 to "00", 6 to "06", 12 to "12", 18 to "18")
    cardinals.forEach { (h, text) ->
        val angleRad = ((-90.0 + h * 15.0) * PI / 180.0).toFloat()
        val lx = center.x + cos(angleRad) * labelR
        val ly = center.y + sin(angleRad) * labelR
        val layout = measureLine(
            textMeasurer = textMeasurer,
            text = text,
            pxSize = 11f * scale,
            weight = FontWeight.SemiBold,
            color = onSurfaceMuted.copy(alpha = 0.75f),
            fontFamily = FontFamily.Monospace,
            maxWidth = (44f * scale).roundToInt(),
            spDivisor = spDivisor,
        )
        drawText(
            layout,
            topLeft = Offset(lx - layout.size.width * 0.5f, ly - layout.size.height * 0.5f),
        )
    }

    // 5. 中心人格铭牌文字
    val centerMaxW = (radius * 0.62f).roundToInt().coerceAtLeast(40)
    val titleLayout = measureLine(
        textMeasurer = textMeasurer,
        text = centerTitle,
        pxSize = 15.5f * scale,
        weight = FontWeight.Bold,
        color = onSurface,
        fontFamily = fontFamily,
        maxWidth = centerMaxW,
        spDivisor = spDivisor,
        align = TextAlign.Center,
    )
    val subLayout = measureLine(
        textMeasurer = textMeasurer,
        text = centerSubtitle,
        pxSize = 11.5f * scale,
        weight = FontWeight.Medium,
        color = onSurfaceMuted,
        fontFamily = fontFamily,
        maxWidth = centerMaxW,
        spDivisor = spDivisor,
        align = TextAlign.Center,
    )
    val totalTextH = titleLayout.size.height + 3f * scale + subLayout.size.height
    val topY = center.y - totalTextH * 0.5f
    drawText(titleLayout, topLeft = Offset(center.x - titleLayout.size.width * 0.5f, topY))
    drawText(subLayout, topLeft = Offset(center.x - subLayout.size.width * 0.5f, topY + titleLayout.size.height + 3f * scale))
}

internal fun circadianColorForHour(hour: Int): Color {
    val h = ((hour % HOURS) + HOURS) % HOURS
    val midnight = Color(0xFF4E6BFF)
    val dawn = Color(0xFFFF8E7A)
    val noon = Color(0xFFFFBD4A)
    val dusk = Color(0xFFB06CFF)
    return when {
        h < 6 -> lerp(midnight, dawn, h / 6f)
        h < 12 -> lerp(dawn, noon, (h - 6) / 6f)
        h < 18 -> lerp(noon, dusk, (h - 12) / 6f)
        else -> lerp(dusk, midnight, (h - 18) / 6f)
    }
}

internal fun peakHourOf(hourBuckets: List<Long>): Int? {
    var bestHour: Int? = null
    var bestMs = 0L
    for (h in 0 until minOf(HOURS, hourBuckets.size)) {
        val ms = hourBuckets[h]
        if (ms > bestMs) {
            bestMs = ms
            bestHour = h
        }
    }
    return bestHour
}

internal fun personaForPeakHour(peakHour: Int?, s: InsightStrings): String = when (peakHour) {
    null -> s.sonicPersonaIdle
    in 5..10 -> s.sonicPersonaDawn
    in 11..16 -> s.sonicPersonaNoon
    in 17..21 -> s.sonicPersonaDusk
    else -> s.sonicPersonaMidnight
}

private fun measureLine(
    textMeasurer: TextMeasurer,
    text: String,
    pxSize: Float,
    weight: FontWeight,
    color: Color,
    fontFamily: FontFamily?,
    maxWidth: Int,
    spDivisor: Float,
    align: TextAlign = TextAlign.Start,
): androidx.compose.ui.text.TextLayoutResult = textMeasurer.measure(
    text = AnnotatedString(text),
    style = TextStyle(
        color = color,
        fontSize = (pxSize / spDivisor.coerceAtLeast(0.1f)).sp,
        fontWeight = weight,
        fontFamily = fontFamily,
        textAlign = align,
    ),
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    constraints = Constraints(maxWidth = maxWidth.coerceAtLeast(1)),
)
