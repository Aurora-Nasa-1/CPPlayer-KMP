package cp.player.app.ui.poster

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.component.formatDurationShort
import cp.player.core.insights.AnnualAiNarrative
import cp.player.core.insights.AnnualReportData
import io.github.alexzhirkevich.qrose.ImageFormat
import io.github.alexzhirkevich.qrose.toByteArray
import kotlin.math.roundToInt

private const val POSTER_W = 1080
private const val POSTER_H = 1920

enum class AnnualPosterStyle {
    CLASSIC_DATA,
    LYRIC_CHRONICLE,
}

/**
 * 离屏渲染 1080×1920 M3E 风格年度听歌总结长图海报，返回 PNG 字节数组。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun renderAnnualPosterPng(
    report: AnnualReportData,
    strings: CpStrings,
    primaryAccent: Color,
    tertiaryAccent: Color,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    spDivisor: Float,
    posterStyle: AnnualPosterStyle = AnnualPosterStyle.CLASSIC_DATA,
    narrative: AnnualAiNarrative? = null,
): ByteArray? = runCatching {
    val ins = strings.insights
    val bitmap = ImageBitmap(POSTER_W, POSTER_H)
    val safeDiv = spDivisor.coerceAtLeast(0.1f)
    val margin = 76f
    val contentW = POSTER_W - margin * 2f

    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = GraphicsCanvas(bitmap),
        size = Size(POSTER_W.toFloat(), POSTER_H.toFloat()),
    ) {
        // 1. 深邃沉浸渐变背景 + 双色光晕
        drawRect(Color(0xFF0A0C14))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryAccent.copy(alpha = 0.45f), Color.Transparent),
                center = Offset(POSTER_W * 0.20f, POSTER_H * 0.16f),
                radius = POSTER_W * 0.85f,
            ),
            center = Offset(POSTER_W * 0.20f, POSTER_H * 0.16f),
            radius = POSTER_W * 0.85f,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiaryAccent.copy(alpha = 0.34f), Color.Transparent),
                center = Offset(POSTER_W * 0.86f, POSTER_H * 0.72f),
                radius = POSTER_W * 0.78f,
            ),
            center = Offset(POSTER_W * 0.86f, POSTER_H * 0.72f),
            radius = POSTER_W * 0.78f,
        )

        // 右上角 M3E Sunny 几何徽章水印
        val sunnyPath = Morph(MaterialShapes.Sunny, MaterialShapes.Sunny).toPath(0f, Path())
        val matrix = Matrix().apply {
            translate(POSTER_W - 190f, 220f)
            scale(260f, 260f)
        }
        sunnyPath.transform(matrix)
        drawPath(path = sunnyPath, color = primaryAccent.copy(alpha = 0.16f))

        // 2. 顶部年份与人格标题
        val tagLayout = measurePosterLine(
            textMeasurer = textMeasurer,
            text = "CPPLAYER · YEAR IN MUSIC",
            pxSize = 22f,
            weight = FontWeight.SemiBold,
            color = Color(0xB3F5F2EB),
            fontFamily = FontFamily.Monospace,
            maxWidth = contentW.roundToInt(),
            spDivisor = safeDiv,
        )
        drawText(tagLayout, topLeft = Offset(margin, 86f))

        val yearLayout = measurePosterLine(
            textMeasurer = textMeasurer,
            text = report.year.toString(),
            pxSize = 132f,
            weight = FontWeight.Black,
            color = Color(0xFFFDFBF6),
            fontFamily = fontFamily,
            maxWidth = contentW.roundToInt(),
            spDivisor = safeDiv,
        )
        drawText(yearLayout, topLeft = Offset(margin, 126f))

        val personaTitle = ins.annualPersonaTitle(report.persona.id)
        val personaLayout = measurePosterLine(
            textMeasurer = textMeasurer,
            text = personaTitle,
            pxSize = 52f,
            weight = FontWeight.ExtraBold,
            color = tertiaryAccent,
            fontFamily = fontFamily,
            maxWidth = contentW.roundToInt(),
            spDivisor = safeDiv,
        )
        drawText(personaLayout, topLeft = Offset(margin, 286f))

        val quoteLayout = measurePosterMultiLine(
            textMeasurer = textMeasurer,
            text = ins.annualPersonaQuote(report.persona.id),
            pxSize = 26f,
            weight = FontWeight.Normal,
            color = Color(0xCCF0ECE3),
            fontFamily = fontFamily,
            maxWidth = contentW.roundToInt(),
            spDivisor = safeDiv,
            maxLines = 3,
        )
        drawText(quoteLayout, topLeft = Offset(margin, 360f))

        // 3. Bento 数据卡片区
        val bentoTop = 468f
        val bentoH = 290f
        drawRoundRect(
            color = Color(0x99161924),
            topLeft = Offset(margin, bentoTop),
            size = Size(contentW, bentoH),
            cornerRadius = CornerRadius(42f, 42f),
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.14f),
            topLeft = Offset(margin, bentoTop),
            size = Size(contentW, bentoH),
            cornerRadius = CornerRadius(42f, 42f),
            style = Stroke(width = 1.6f),
        )

        val totalValLayout = measurePosterLine(
            textMeasurer = textMeasurer,
            text = formatDurationShort(report.totalMs, strings),
            pxSize = 60f,
            weight = FontWeight.Bold,
            color = Color(0xFFFDFBF6),
            fontFamily = fontFamily,
            maxWidth = (contentW - 72f).roundToInt(),
            spDivisor = safeDiv,
        )
        drawText(totalValLayout, topLeft = Offset(margin + 36f, bentoTop + 34f))

        val subCells = listOf(
            ins.metricUniqueTracks to ins.tracksLabel(report.uniqueTrackCount),
            ins.annualActiveDays(report.activeDays) to "${report.playCount}x",
            ins.metricNewTracks to ins.tracksLabel(report.newDiscoveryCount),
        )
        val colW = (contentW - 72f) / 3f
        subCells.forEachIndexed { idx, (label, value) ->
            val x = margin + 36f + idx * colW
            val vLayout = measurePosterLine(
                textMeasurer = textMeasurer,
                text = value,
                pxSize = 36f,
                weight = FontWeight.Bold,
                color = primaryAccent,
                fontFamily = fontFamily,
                maxWidth = colW.roundToInt(),
                spDivisor = safeDiv,
            )
            val lLayout = measurePosterLine(
                textMeasurer = textMeasurer,
                text = label,
                pxSize = 20f,
                weight = FontWeight.Medium,
                color = Color(0xA6EAE6DD),
                fontFamily = fontFamily,
                maxWidth = colW.roundToInt(),
                spDivisor = safeDiv,
            )
            drawText(vLayout, topLeft = Offset(x, bentoTop + 150f))
            drawText(lLayout, topLeft = Offset(x, bentoTop + 202f))
        }

        // 4. 年度歌手 & 年度单曲高光双卡
        val duoTop = 794f
        val duoH = 264f
        val gap = 24f
        val cardW = (contentW - gap) / 2f

        val topArtist = report.topArtists.firstOrNull()
        val topTrack = report.topTracks.firstOrNull()

        drawHighlightCard(
            topLeft = Offset(margin, duoTop),
            size = Size(cardW, duoH),
            accent = primaryAccent,
            tag = ins.annualMuseTag,
            headline = topArtist?.name ?: ins.noData,
            detail = topArtist?.let {
                "${formatDurationCompact(it.playedMs, strings)} · ${ins.annualMuseShare(it.sharePercent)}"
            } ?: ins.noData,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            spDivisor = safeDiv,
        )
        drawHighlightCard(
            topLeft = Offset(margin + cardW + gap, duoTop),
            size = Size(cardW, duoH),
            accent = tertiaryAccent,
            tag = ins.annualAnthemTag,
            headline = topTrack?.name ?: ins.noData,
            detail = topTrack?.let {
                "${it.artist} · ${ins.annualAnthemRepeats(it.playCount)}"
            } ?: ins.noData,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            spDivisor = safeDiv,
        )

        if (posterStyle == AnnualPosterStyle.LYRIC_CHRONICLE && narrative != null) {
            drawChronicleSections(
                margin = margin,
                contentW = contentW,
                primaryAccent = primaryAccent,
                tertiaryAccent = tertiaryAccent,
                narrative = narrative,
                strings = strings,
                textMeasurer = textMeasurer,
                fontFamily = fontFamily,
                spDivisor = safeDiv,
            )
        } else {
            // 5. 12 个月胶囊节律条
            val monthTop = 1094f
            val monthH = 310f
            drawRoundRect(
                color = Color(0x88131620),
                topLeft = Offset(margin, monthTop),
                size = Size(contentW, monthH),
                cornerRadius = CornerRadius(38f, 38f),
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                topLeft = Offset(margin, monthTop),
                size = Size(contentW, monthH),
                cornerRadius = CornerRadius(38f, 38f),
                style = Stroke(width = 1.4f),
            )

            val monthTitle = measurePosterLine(
                textMeasurer = textMeasurer,
                text = report.peakMonth?.let { m ->
                    val pts = report.monthly.firstOrNull { it.month == m }
                    ins.annualPeakMonthLabel(m, formatDurationCompact(pts?.playedMs ?: 0L, strings))
                } ?: ins.annualRhythmTag,
                pxSize = 26f,
                weight = FontWeight.Bold,
                color = Color(0xFFF6F3EB),
                fontFamily = fontFamily,
                maxWidth = (contentW - 72f).roundToInt(),
                spDivisor = safeDiv,
            )
            drawText(monthTitle, topLeft = Offset(margin + 36f, monthTop + 28f))

            val maxMonthMs = (report.monthly.maxOfOrNull { it.playedMs } ?: 0L).coerceAtLeast(1L)
            val barAreaW = contentW - 72f
            val slotW = barAreaW / 12f
            val barW = slotW * 0.54f
            val barBaseY = monthTop + 236f
            val barMaxH = 140f

            report.monthly.forEachIndexed { idx, pt ->
                val ratio = (pt.playedMs.toFloat() / maxMonthMs).coerceIn(0.08f, 1f)
                val bh = barMaxH * ratio
                val bx = margin + 36f + idx * slotW + (slotW - barW) * 0.5f
                val isPeak = pt.month == report.peakMonth
                drawRoundRect(
                    color = if (isPeak) tertiaryAccent else primaryAccent.copy(alpha = 0.65f),
                    topLeft = Offset(bx, barBaseY - bh),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
                val mLabel = measurePosterLine(
                    textMeasurer = textMeasurer,
                    text = (idx + 1).toString(),
                    pxSize = 18f,
                    weight = if (isPeak) FontWeight.Bold else FontWeight.Normal,
                    color = if (isPeak) Color.White else Color(0x99ECE8DF),
                    fontFamily = fontFamily,
                    maxWidth = slotW.roundToInt(),
                    spDivisor = safeDiv,
                    align = TextAlign.Center,
                )
                drawText(mLabel, topLeft = Offset(margin + 36f + idx * slotW, barBaseY + 12f))
            }

            // 6. 4 维人格能量条
            val radarTop = 1440f
            val radarH = 310f
            drawRoundRect(
                color = Color(0x88131620),
                topLeft = Offset(margin, radarTop),
                size = Size(contentW, radarH),
                cornerRadius = CornerRadius(38f, 38f),
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                topLeft = Offset(margin, radarTop),
                size = Size(contentW, radarH),
                cornerRadius = CornerRadius(38f, 38f),
                style = Stroke(width = 1.4f),
            )
            val radarVals = listOf(
                report.persona.radar.nocturnal,
                report.persona.radar.exploration,
                report.persona.radar.loyalty,
                report.persona.radar.immersion,
            )
            val radarLabels = ins.annualRadarLabels
            val innerW = contentW - 72f
            radarLabels.forEachIndexed { idx, label ->
                val y = radarTop + 34f + idx * 66f
                val valPct = ((radarVals.getOrElse(idx) { 0.2f }) * 100).roundToInt()
                val lbl = measurePosterLine(
                    textMeasurer = textMeasurer,
                    text = "$label · $valPct%",
                    pxSize = 22f,
                    weight = FontWeight.SemiBold,
                    color = Color(0xFFF3EFE7),
                    fontFamily = fontFamily,
                    maxWidth = innerW.roundToInt(),
                    spDivisor = safeDiv,
                )
                drawText(lbl, topLeft = Offset(margin + 36f, y))
                val trackY = y + 34f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.10f),
                    topLeft = Offset(margin + 36f, trackY),
                    size = Size(innerW, 14f),
                    cornerRadius = CornerRadius(7f, 7f),
                )
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(primaryAccent, tertiaryAccent)),
                    topLeft = Offset(margin + 36f, trackY),
                    size = Size(innerW * radarVals.getOrElse(idx) { 0.2f }.coerceIn(0.08f, 1f), 14f),
                    cornerRadius = CornerRadius(7f, 7f),
                )
            }
        }

        // 7. 底部印记
        val footer = measurePosterLine(
            textMeasurer = textMeasurer,
            text = "CPPLAYER · ${report.year} ANNUAL SOUNDTRACK",
            pxSize = 20f,
            weight = FontWeight.Medium,
            color = Color(0x80F5F2EB),
            fontFamily = FontFamily.Monospace,
            maxWidth = contentW.roundToInt(),
            spDivisor = safeDiv,
            align = TextAlign.Center,
        )
        drawText(footer, topLeft = Offset(margin, 1814f))
    }
    bitmap.toByteArray(ImageFormat.PNG)
}.getOrNull()

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChronicleSections(
    margin: Float,
    contentW: Float,
    primaryAccent: Color,
    tertiaryAccent: Color,
    narrative: AnnualAiNarrative,
    strings: CpStrings,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    spDivisor: Float,
) {
    val ins = strings.insights
    val innerW = (contentW - 72f).roundToInt()

    // 5. 歌词题记卡（无歌词则展示节律/人格洞察）
    val echoTop = 1094f
    val echoH = 326f
    drawRoundRect(
        color = Color(0x99161924),
        topLeft = Offset(margin, echoTop),
        size = Size(contentW, echoH),
        cornerRadius = CornerRadius(38f, 38f),
    )
    drawRoundRect(
        color = tertiaryAccent.copy(alpha = 0.38f),
        topLeft = Offset(margin, echoTop),
        size = Size(contentW, echoH),
        cornerRadius = CornerRadius(38f, 38f),
        style = Stroke(width = 1.6f),
    )

    val echo = narrative.lyricEcho
    val echoTag = measurePosterLine(
        textMeasurer = textMeasurer,
        text = if (echo != null) ins.annualLyricEchoTag else ins.annualPersonaTag,
        pxSize = 20f,
        weight = FontWeight.Bold,
        color = tertiaryAccent,
        fontFamily = FontFamily.Monospace,
        maxWidth = innerW,
        spDivisor = spDivisor,
    )
    drawText(echoTag, topLeft = Offset(margin + 36f, echoTop + 32f))

    if (echo != null) {
        val quoteLayout = textMeasurer.measure(
            text = AnnotatedString("“${echo.quote}”"),
            style = TextStyle(
                color = Color(0xFFFDFBF6),
                fontSize = (36f / spDivisor).sp,
                fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Italic,
                fontFamily = fontFamily,
            ),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = innerW.coerceAtLeast(1)),
        )
        drawText(quoteLayout, topLeft = Offset(margin + 36f, echoTop + 76f))

        val attrLayout = measurePosterMultiLine(
            textMeasurer = textMeasurer,
            text = "《${echo.trackName}》· ${echo.artist} — ${echo.reflection}",
            pxSize = 23f,
            weight = FontWeight.Normal,
            color = Color(0xCCEAE6DD),
            fontFamily = fontFamily,
            maxWidth = innerW,
            spDivisor = spDivisor,
            maxLines = 3,
        )
        drawText(attrLayout, topLeft = Offset(margin + 36f, echoTop + 234f))
    } else {
        val personaInsight = measurePosterMultiLine(
            textMeasurer = textMeasurer,
            text = narrative.personaNote,
            pxSize = 30f,
            weight = FontWeight.SemiBold,
            color = Color(0xFFFDFBF6),
            fontFamily = fontFamily,
            maxWidth = innerW,
            spDivisor = spDivisor,
            maxLines = 6,
        )
        drawText(personaInsight, topLeft = Offset(margin + 36f, echoTop + 82f))
    }

    // 6. 年度声音短笺卡
    val letterTop = 1446f
    val letterH = 304f
    drawRoundRect(
        color = Color(0x88131620),
        topLeft = Offset(margin, letterTop),
        size = Size(contentW, letterH),
        cornerRadius = CornerRadius(38f, 38f),
    )
    drawRoundRect(
        color = primaryAccent.copy(alpha = 0.34f),
        topLeft = Offset(margin, letterTop),
        size = Size(contentW, letterH),
        cornerRadius = CornerRadius(38f, 38f),
        style = Stroke(width = 1.6f),
    )
    val letterTag = measurePosterLine(
        textMeasurer = textMeasurer,
        text = "${ins.annualAiLetterTitle} · ${ins.annualAiLensName(narrative.lens)}",
        pxSize = 21f,
        weight = FontWeight.Bold,
        color = primaryAccent,
        fontFamily = fontFamily,
        maxWidth = innerW,
        spDivisor = spDivisor,
    )
    drawText(letterTag, topLeft = Offset(margin + 36f, letterTop + 32f))

    val letterBody = measurePosterMultiLine(
        textMeasurer = textMeasurer,
        text = narrative.finaleLetter,
        pxSize = 26f,
        weight = FontWeight.Normal,
        color = Color(0xFFF3EFE7),
        fontFamily = fontFamily,
        maxWidth = innerW,
        spDivisor = spDivisor,
        maxLines = 7,
    )
    drawText(letterBody, topLeft = Offset(margin + 36f, letterTop + 82f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHighlightCard(
    topLeft: Offset,
    size: Size,
    accent: Color,
    tag: String,
    headline: String,
    detail: String,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    spDivisor: Float,
) {
    drawRoundRect(
        color = Color(0x99161924),
        topLeft = topLeft,
        size = size,
        cornerRadius = CornerRadius(38f, 38f),
    )
    drawRoundRect(
        color = accent.copy(alpha = 0.35f),
        topLeft = topLeft,
        size = size,
        cornerRadius = CornerRadius(38f, 38f),
        style = Stroke(width = 1.8f),
    )
    val maxW = (size.width - 56f).roundToInt()
    val tagLayout = measurePosterLine(
        textMeasurer = textMeasurer,
        text = tag,
        pxSize = 18f,
        weight = FontWeight.Bold,
        color = accent,
        fontFamily = FontFamily.Monospace,
        maxWidth = maxW,
        spDivisor = spDivisor,
    )
    drawText(tagLayout, topLeft = Offset(topLeft.x + 28f, topLeft.y + 30f))

    val headLayout = measurePosterMultiLine(
        textMeasurer = textMeasurer,
        text = headline,
        pxSize = 36f,
        weight = FontWeight.Bold,
        color = Color(0xFFFDFBF6),
        fontFamily = fontFamily,
        maxWidth = maxW,
        spDivisor = spDivisor,
        maxLines = 2,
    )
    drawText(headLayout, topLeft = Offset(topLeft.x + 28f, topLeft.y + 72f))

    val detLayout = measurePosterMultiLine(
        textMeasurer = textMeasurer,
        text = detail,
        pxSize = 22f,
        weight = FontWeight.Normal,
        color = Color(0xB3ECE8DF),
        fontFamily = fontFamily,
        maxWidth = maxW,
        spDivisor = spDivisor,
        maxLines = 2,
    )
    drawText(detLayout, topLeft = Offset(topLeft.x + 28f, topLeft.y + 186f))
}

private fun measurePosterLine(
    textMeasurer: TextMeasurer,
    text: String,
    pxSize: Float,
    weight: FontWeight,
    color: Color,
    fontFamily: FontFamily?,
    maxWidth: Int,
    spDivisor: Float,
    align: TextAlign = TextAlign.Start,
) = textMeasurer.measure(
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

private fun measurePosterMultiLine(
    textMeasurer: TextMeasurer,
    text: String,
    pxSize: Float,
    weight: FontWeight,
    color: Color,
    fontFamily: FontFamily?,
    maxWidth: Int,
    spDivisor: Float,
    maxLines: Int,
) = textMeasurer.measure(
    text = AnnotatedString(text),
    style = TextStyle(
        color = color,
        fontSize = (pxSize / spDivisor.coerceAtLeast(0.1f)).sp,
        fontWeight = weight,
        fontFamily = fontFamily,
    ),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    constraints = Constraints(maxWidth = maxWidth.coerceAtLeast(1)),
)
