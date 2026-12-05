package cp.player.app.ui.poster

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import cp.player.core.playback.SyncedLyricLine
import io.github.alexzhirkevich.qrose.ImageFormat
import io.github.alexzhirkevich.qrose.QrCodePainter
import io.github.alexzhirkevich.qrose.toByteArray
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 把歌词海报离线渲染为高清 PNG 字节，供系统相册 / 桌面另存为导出使用。
 *
 * 与预览界面的 `Canvas` 共享同一套 [drawLyricPoster] 绘制函数，保证「所见即所得」。
 */
internal fun renderLyricPosterPng(
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    spDivisor: Float = 1f,
): ByteArray? = runCatching {
    val width = config.template.widthPx
    val height = config.template.heightPx
    val bitmap = ImageBitmap(width, height)
    val qrPainter = if (config.showQrCode && !payload.shareUrl.isNullOrBlank()) {
        QrCodePainter(payload.shareUrl)
    } else {
        null
    }
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = GraphicsCanvas(bitmap),
        size = Size(width.toFloat(), height.toFloat()),
    ) {
        drawLyricPoster(
            payload = payload,
            palette = palette,
            config = config,
            coverBitmap = coverBitmap,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            qrPainter = qrPainter,
            spDivisor = spDivisor,
        )
    }
    bitmap.toByteArray(ImageFormat.PNG)
}.getOrNull()

/**
 * 词境工坊统一画布绘制入口。
 *
 * 所有坐标均以模板基准宽度 [LyricPosterTemplate.widthPx] 等比缩放，
 * 因此小尺寸预览 `Canvas` 与高清离屏 `ImageBitmap` 的比例、边距、字号完全一致。
 * [spDivisor] 用于抵消 `TextMeasurer` 内部绑定的 `density * fontScale`，保证不同 DPI 屏幕下像素字号精确一致。
 */
internal fun DrawScope.drawLyricPoster(
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    qrPainter: QrCodePainter?,
    spDivisor: Float = 1f,
) {
    val s = size.width / config.template.widthPx.toFloat()
    val safeDivisor = spDivisor.coerceAtLeast(0.1f)
    when (config.template) {
        LyricPosterTemplate.CINEMA -> drawCinemaTemplate(
            s = s,
            spDivisor = safeDivisor,
            payload = payload,
            palette = palette,
            config = config,
            coverBitmap = coverBitmap,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            qrPainter = qrPainter,
        )

        LyricPosterTemplate.VINYL -> drawVinylTemplate(
            s = s,
            spDivisor = safeDivisor,
            payload = payload,
            palette = palette,
            config = config,
            coverBitmap = coverBitmap,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            qrPainter = qrPainter,
        )

        LyricPosterTemplate.FLUID_GLASS -> drawFluidGlassTemplate(
            s = s,
            spDivisor = safeDivisor,
            payload = payload,
            palette = palette,
            config = config,
            coverBitmap = coverBitmap,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            qrPainter = qrPainter,
        )

        LyricPosterTemplate.EDITORIAL -> drawEditorialTemplate(
            s = s,
            spDivisor = safeDivisor,
            payload = payload,
            palette = palette,
            config = config,
            coverBitmap = coverBitmap,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            qrPainter = qrPainter,
        )
    }
}

// =====================================================================
// 版式一：电影宽银幕（1440 x 960，内嵌 2.39:1 宽银幕画幅）
// =====================================================================

private fun DrawScope.drawCinemaTemplate(
    s: Float,
    spDivisor: Float,
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    qrPainter: QrCodePainter?,
) {
    val barColor = if (palette.isDark) Color(0xFF0A0B0E) else Color(0xFF141519)
    val barText = Color(0xFFF3EFE6)
    val barMuted = Color(0xA6E6E1D6)

    // 外层电影黑边底
    drawRect(barColor)

    // 2.39:1 宽银幕画幅区域（1440 x 602 居中）
    val frameTop = 179f * s
    val frameHeight = 602f * s
    val frameRect = Rect(0f, frameTop, size.width, frameTop + frameHeight)

    clipPath(Path().apply { addRect(frameRect) }) {
        // 封面暗房铺底 + 柔和氛围染色
        drawRect(palette.base, topLeft = Offset(0f, frameTop), size = Size(size.width, frameHeight))
        if (coverBitmap != null) {
            drawImageCenterCropped(
                image = coverBitmap,
                topLeft = Offset(0f, frameTop),
                size = Size(size.width, frameHeight),
                alpha = 0.88f,
            )
        } else {
            drawFluidBackdrop(palette, origin = Offset(0f, frameTop), area = Size(size.width, frameHeight))
        }

        // 电影暗角 + 底部字幕可读性渐隐遮罩
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.36f),
                0.35f to palette.blob1.copy(alpha = 0.12f),
                0.70f to Color.Black.copy(alpha = 0.56f),
                1f to Color.Black.copy(alpha = 0.84f),
                startY = frameTop,
                endY = frameTop + frameHeight,
            ),
            topLeft = Offset(0f, frameTop),
            size = Size(size.width, frameHeight),
        )
        drawFilmGrain(alpha = 0.045f, stepPx = 12f * s, origin = Offset(0f, frameTop), area = Size(size.width, frameHeight))

        // 取景框角标
        drawViewfinderCorners(
            rect = Rect(44f * s, frameTop + 28f * s, size.width - 44f * s, frameTop + frameHeight - 28f * s),
            color = Color.White.copy(alpha = 0.34f),
            armLength = 22f * s,
            strokeWidth = 2f * s,
        )

        // 右上角时间码水印
        if (config.showTimestamp) {
            val stamp = buildString {
                payload.firstTimestampMs?.let { append(formatPosterTimecode(it)).append(" · ") }
                append("24FPS · CPPLAYER")
            }
            val stampLayout = measureSingleLine(
                textMeasurer = textMeasurer,
                text = stamp,
                sizeSp = 17f * s / spDivisor,
                weight = FontWeight.Medium,
                color = Color(0xCCF5EFE2),
                fontFamily = FontFamily.Monospace,
                maxWidth = (size.width * 0.5f).roundToInt(),
            )
            drawText(
                stampLayout,
                topLeft = Offset(size.width - 68f * s - stampLayout.size.width, frameTop + 34f * s),
            )
        }

        // 电影双语字幕（底部居中）
        val linesToDraw = payload.lines.take(3)
        if (linesToDraw.isNotEmpty()) {
            val maxSubWidth = (size.width - 220f * s).roundToInt().coerceAtLeast(100)
            val mainSp = when (linesToDraw.size) {
                1 -> 44f
                2 -> 38f
                else -> 32f
            } * s / spDivisor
            val transSp = mainSp * 0.58f
            val blocks = linesToDraw.map { line ->
                val mainLayout = measureWrapped(
                    textMeasurer = textMeasurer,
                    text = line.text,
                    sizeSp = mainSp,
                    weight = FontWeight.SemiBold,
                    color = Color(0xFFFDF3D7),
                    fontFamily = fontFamily,
                    maxWidth = maxSubWidth,
                    align = TextAlign.Center,
                    lineHeightMultiplier = 1.25f,
                )
                val transLayout = if (config.showTranslation && !line.translation.isNullOrBlank()) {
                    measureWrapped(
                        textMeasurer = textMeasurer,
                        text = line.translation!!,
                        sizeSp = transSp,
                        weight = FontWeight.Normal,
                        color = Color(0xE0ECE8DF),
                        fontFamily = fontFamily,
                        maxWidth = maxSubWidth,
                        align = TextAlign.Center,
                        lineHeightMultiplier = 1.25f,
                    )
                } else null
                mainLayout to transLayout
            }

            val lineGap = 14f * s
            val transGap = 4f * s
            val totalHeight = blocks.sumOf { (main, trans) ->
                main.size.height + (trans?.let { it.size.height + transGap.roundToInt() } ?: 0)
            } + (blocks.size - 1).coerceAtLeast(0) * lineGap.roundToInt()

            var cursorY = frameTop + frameHeight - 44f * s - totalHeight
            blocks.forEach { (main, trans) ->
                val mainX = (size.width - main.size.width) * 0.5f
                drawShadowedText(main, Offset(mainX, cursorY), shadowOffset = 2.5f * s)
                cursorY += main.size.height
                if (trans != null) {
                    cursorY += transGap
                    val transX = (size.width - trans.size.width) * 0.5f
                    drawShadowedText(trans, Offset(transX, cursorY), shadowOffset = 2f * s)
                    cursorY += trans.size.height
                }
                cursorY += lineGap
            }
        }
    }

    // 顶栏信息
    val editionLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = "CPPLAYER · CINEMA SCOPE 2.39:1",
        sizeSp = 19f * s / spDivisor,
        weight = FontWeight.Medium,
        color = barMuted,
        fontFamily = FontFamily.Monospace,
        maxWidth = (size.width * 0.6f).roundToInt(),
    )
    drawText(
        editionLayout,
        topLeft = Offset(64f * s, (frameTop - editionLayout.size.height) * 0.5f),
    )

    if (config.showQualityBadge && !payload.qualityBadge.isNullOrBlank()) {
        drawQualityPill(
            textMeasurer = textMeasurer,
            label = payload.qualityBadge,
            rightEdge = size.width - 64f * s,
            centerY = frameTop * 0.5f,
            scale = s,
            spDivisor = spDivisor,
            bgColor = palette.accent.copy(alpha = 0.20f),
            borderColor = palette.accent.copy(alpha = 0.55f),
            textColor = palette.accent,
        )
    }

    // 底栏：歌名 + 歌手 + 可选二维码
    val bottomBarTop = frameTop + frameHeight
    val bottomBarHeight = size.height - bottomBarTop
    val qrSize = if (qrPainter != null) 114f * s else 0f
    val textMaxW = (size.width - 128f * s - (if (qrPainter != null) qrSize + 36f * s else 0f)).roundToInt().coerceAtLeast(100)

    val titleLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = payload.trackName,
        sizeSp = 36f * s / spDivisor,
        weight = FontWeight.Bold,
        color = barText,
        fontFamily = fontFamily,
        maxWidth = textMaxW,
    )
    val metaText = buildMetaLine(payload.artist, payload.album)
    val metaLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = metaText,
        sizeSp = 22f * s / spDivisor,
        weight = FontWeight.Normal,
        color = barMuted,
        fontFamily = fontFamily,
        maxWidth = textMaxW,
    )
    val metaBlockH = titleLayout.size.height + 6f * s + metaLayout.size.height
    val metaTop = bottomBarTop + (bottomBarHeight - metaBlockH) * 0.5f
    drawText(titleLayout, topLeft = Offset(64f * s, metaTop))
    drawText(metaLayout, topLeft = Offset(64f * s, metaTop + titleLayout.size.height + 6f * s))

    if (qrPainter != null) {
        drawOptionalQrBadge(
            qrPainter = qrPainter,
            topLeft = Offset(size.width - 64f * s - qrSize, bottomBarTop + (bottomBarHeight - qrSize) * 0.5f),
            boxSize = qrSize,
            scale = s,
        )
    }
}

// =====================================================================
// 版式二：黑胶封套（1080 x 1350）
// =====================================================================

private fun DrawScope.drawVinylTemplate(
    s: Float,
    spDivisor: Float,
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    qrPainter: QrCodePainter?,
) {
    drawFluidBackdrop(palette)
    // 压稳背景对比度，呈现唱片暗房/艺术纸张质感
    drawRect(palette.base.copy(alpha = if (palette.isDark) 0.52f else 0.42f))
    drawFilmGrain(alpha = 0.035f, stepPx = 12f * s)

    // 顶部黑胶唱片（半露于封套右侧）
    val sleeveLeft = 82f * s
    val sleeveTop = 94f * s
    val sleeveSize = 532f * s
    val discCenter = Offset(sleeveLeft + sleeveSize * 0.96f, sleeveTop + sleeveSize * 0.5f)
    val discRadius = 248f * s

    // 唱片外圈阴影与盘面
    drawCircle(
        color = Color.Black.copy(alpha = 0.42f),
        radius = discRadius + 10f * s,
        center = discCenter + Offset(6f * s, 12f * s),
    )
    drawCircle(color = Color(0xFF131417), radius = discRadius, center = discCenter)

    // 同心音轨微纹
    var ringR = 110f * s
    while (ringR < discRadius - 10f * s) {
        drawCircle(
            color = Color.White.copy(alpha = if (((ringR / s).toInt() % 14) < 7) 0.045f else 0.02f),
            radius = ringR,
            center = discCenter,
            style = Stroke(width = 1.2f * s),
        )
        ringR += 7f * s
    }
    // 唱片高光扇形反光
    drawArc(
        brush = Brush.sweepGradient(
            0.00f to Color.Transparent,
            0.12f to Color.White.copy(alpha = 0.14f),
            0.24f to Color.Transparent,
            0.62f to Color.White.copy(alpha = 0.10f),
            0.75f to Color.Transparent,
            center = discCenter,
        ),
        startAngle = 0f,
        sweepAngle = 360f,
        useCenter = true,
        topLeft = Offset(discCenter.x - discRadius, discCenter.y - discRadius),
        size = Size(discRadius * 2f, discRadius * 2f),
    )
    // 中心圆标与轴孔
    drawCircle(
        brush = Brush.linearGradient(listOf(palette.blob1, palette.blob2)),
        radius = 86f * s,
        center = discCenter,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.25f),
        radius = 86f * s,
        center = discCenter,
        style = Stroke(width = 1.5f * s),
    )
    drawCircle(color = Color(0xFF0E0F12), radius = 13f * s, center = discCenter)

    // 左侧专辑封套投影 + 封面
    val sleeveCorner = 24f * s
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.44f),
        topLeft = Offset(sleeveLeft + 6f * s, sleeveTop + 14f * s),
        size = Size(sleeveSize, sleeveSize),
        cornerRadius = CornerRadius(sleeveCorner, sleeveCorner),
    )
    drawRoundRect(
        color = palette.base,
        topLeft = Offset(sleeveLeft, sleeveTop),
        size = Size(sleeveSize, sleeveSize),
        cornerRadius = CornerRadius(sleeveCorner, sleeveCorner),
    )
    if (coverBitmap != null) {
        drawImageCenterCropped(
            image = coverBitmap,
            topLeft = Offset(sleeveLeft, sleeveTop),
            size = Size(sleeveSize, sleeveSize),
            cornerRadius = sleeveCorner,
        )
    } else {
        drawRoundRect(
            brush = Brush.linearGradient(listOf(palette.blob1, palette.blob2)),
            topLeft = Offset(sleeveLeft, sleeveTop),
            size = Size(sleeveSize, sleeveSize),
            cornerRadius = CornerRadius(sleeveCorner, sleeveCorner),
        )
    }
    drawRoundRect(
        color = Color.White.copy(alpha = 0.22f),
        topLeft = Offset(sleeveLeft, sleeveTop),
        size = Size(sleeveSize, sleeveSize),
        cornerRadius = CornerRadius(sleeveCorner, sleeveCorner),
        style = Stroke(width = 1.8f * s),
    )

    // 歌词正文区域
    val contentLeft = 84f * s
    val contentWidth = size.width - 168f * s
    val lyricsTop = sleeveTop + sleeveSize + 52f * s
    val footerTop = size.height - 230f * s

    // 装饰引号 + 可选时间码
    val quoteLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = "“",
        sizeSp = 74f * s / spDivisor,
        weight = FontWeight.Bold,
        color = palette.accent,
        fontFamily = FontFamily.Serif,
        maxWidth = (120f * s).roundToInt(),
    )
    drawText(quoteLayout, topLeft = Offset(contentLeft - 4f * s, lyricsTop - 16f * s))

    if (config.showTimestamp && payload.firstTimestampMs != null) {
        val tsLayout = measureSingleLine(
            textMeasurer = textMeasurer,
            text = formatPosterTimecode(payload.firstTimestampMs),
            sizeSp = 22f * s / spDivisor,
            weight = FontWeight.Medium,
            color = palette.onSurfaceMuted,
            fontFamily = FontFamily.Monospace,
            maxWidth = (200f * s).roundToInt(),
        )
        drawText(tsLayout, topLeft = Offset(size.width - contentLeft - tsLayout.size.width, lyricsTop + 8f * s))
    }

    drawLyricStack(
        lines = payload.lines,
        showTranslation = config.showTranslation,
        topLeft = Offset(contentLeft, lyricsTop + 56f * s),
        area = Size(contentWidth, (footerTop - (lyricsTop + 68f * s)).coerceAtLeast(120f * s)),
        palette = palette,
        textMeasurer = textMeasurer,
        fontFamily = fontFamily,
        scale = s,
        spDivisor = spDivisor,
        align = TextAlign.Start,
        centerVertically = false,
    )

    // 底部曲目栏
    drawLine(
        color = palette.onSurface.copy(alpha = 0.16f),
        start = Offset(contentLeft, footerTop),
        end = Offset(size.width - contentLeft, footerTop),
        strokeWidth = 1.5f * s,
    )

    val qrSize = if (qrPainter != null) 132f * s else 0f
    val footerTextW = (contentWidth - (if (qrPainter != null) qrSize + 28f * s else 0f)).roundToInt().coerceAtLeast(100)
    val titleLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = payload.trackName,
        sizeSp = 38f * s / spDivisor,
        weight = FontWeight.Bold,
        color = palette.onSurface,
        fontFamily = fontFamily,
        maxWidth = footerTextW,
    )
    val metaLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = buildMetaLine(payload.artist, payload.album),
        sizeSp = 24f * s / spDivisor,
        weight = FontWeight.Normal,
        color = palette.onSurfaceMuted,
        fontFamily = fontFamily,
        maxWidth = footerTextW,
    )
    val infoY = footerTop + 26f * s
    drawText(titleLayout, topLeft = Offset(contentLeft, infoY))
    drawText(metaLayout, topLeft = Offset(contentLeft, infoY + titleLayout.size.height + 6f * s))

    val badgeY = infoY + titleLayout.size.height + 6f * s + metaLayout.size.height + 16f * s
    if (config.showQualityBadge && !payload.qualityBadge.isNullOrBlank()) {
        drawQualityPillLeft(
            textMeasurer = textMeasurer,
            label = payload.qualityBadge,
            leftEdge = contentLeft,
            topY = badgeY,
            scale = s,
            spDivisor = spDivisor,
            bgColor = palette.accent.copy(alpha = 0.16f),
            borderColor = palette.accent.copy(alpha = 0.42f),
            textColor = palette.accent,
        )
    } else {
        val brandLayout = measureSingleLine(
            textMeasurer = textMeasurer,
            text = "CPPLAYER · HI-RES AUDIO",
            sizeSp = 18f * s / spDivisor,
            weight = FontWeight.SemiBold,
            color = palette.onSurfaceMuted.copy(alpha = 0.7f),
            fontFamily = FontFamily.Monospace,
            maxWidth = footerTextW,
        )
        drawText(brandLayout, topLeft = Offset(contentLeft, badgeY + 4f * s))
    }

    if (qrPainter != null) {
        drawOptionalQrBadge(
            qrPainter = qrPainter,
            topLeft = Offset(size.width - contentLeft - qrSize, footerTop + 26f * s),
            boxSize = qrSize,
            scale = s,
        )
    }
}

// =====================================================================
// 版式三：流光磨砂卡（1080 x 1350）
// =====================================================================

private fun DrawScope.drawFluidGlassTemplate(
    s: Float,
    spDivisor: Float,
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    qrPainter: QrCodePainter?,
) {
    drawFluidBackdrop(palette)
    drawFilmGrain(alpha = 0.03f, stepPx = 12f * s)

    // 居中磨砂玻璃卡片
    val cardMarginX = 68f * s
    val cardMarginY = 82f * s
    val cardWidth = size.width - cardMarginX * 2f
    val cardHeight = size.height - cardMarginY * 2f
    val cardCorner = 48f * s

    drawRoundRect(
        color = Color.Black.copy(alpha = if (palette.isDark) 0.34f else 0.14f),
        topLeft = Offset(cardMarginX, cardMarginY + 14f * s),
        size = Size(cardWidth, cardHeight),
        cornerRadius = CornerRadius(cardCorner, cardCorner),
    )

    val glassSurface = if (palette.isDark) Color(0xA613161E) else Color(0xBDFFFFFF)
    val glassHighlight = if (palette.isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.45f)
    drawRoundRect(
        color = glassSurface,
        topLeft = Offset(cardMarginX, cardMarginY),
        size = Size(cardWidth, cardHeight),
        cornerRadius = CornerRadius(cardCorner, cardCorner),
    )
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(glassHighlight, Color.Transparent),
            start = Offset(cardMarginX, cardMarginY),
            end = Offset(cardMarginX + cardWidth * 0.7f, cardMarginY + cardHeight * 0.5f),
        ),
        topLeft = Offset(cardMarginX, cardMarginY),
        size = Size(cardWidth, cardHeight),
        cornerRadius = CornerRadius(cardCorner, cardCorner),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = if (palette.isDark) 0.22f else 0.65f),
        topLeft = Offset(cardMarginX, cardMarginY),
        size = Size(cardWidth, cardHeight),
        cornerRadius = CornerRadius(cardCorner, cardCorner),
        style = Stroke(width = 2f * s),
    )

    val innerPad = 56f * s
    val innerLeft = cardMarginX + innerPad
    val innerRight = cardMarginX + cardWidth - innerPad
    val innerW = innerRight - innerLeft

    // 顶部：正方形小封面 + 歌名/歌手 + 音质徽章
    val thumbSize = 148f * s
    val thumbTop = cardMarginY + innerPad
    val thumbCorner = 28f * s
    if (coverBitmap != null) {
        drawImageCenterCropped(
            image = coverBitmap,
            topLeft = Offset(innerLeft, thumbTop),
            size = Size(thumbSize, thumbSize),
            cornerRadius = thumbCorner,
        )
    } else {
        drawRoundRect(
            brush = Brush.linearGradient(listOf(palette.blob1, palette.blob2)),
            topLeft = Offset(innerLeft, thumbTop),
            size = Size(thumbSize, thumbSize),
            cornerRadius = CornerRadius(thumbCorner, thumbCorner),
        )
    }
    drawRoundRect(
        color = Color.White.copy(alpha = 0.24f),
        topLeft = Offset(innerLeft, thumbTop),
        size = Size(thumbSize, thumbSize),
        cornerRadius = CornerRadius(thumbCorner, thumbCorner),
        style = Stroke(width = 1.5f * s),
    )

    val headerTextLeft = innerLeft + thumbSize + 28f * s
    val headerTextMaxW = (innerRight - headerTextLeft).roundToInt().coerceAtLeast(80)
    val titleLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = payload.trackName,
        sizeSp = 36f * s / spDivisor,
        weight = FontWeight.Bold,
        color = palette.onSurface,
        fontFamily = fontFamily,
        maxWidth = headerTextMaxW,
    )
    val artistLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = buildMetaLine(payload.artist, payload.album),
        sizeSp = 23f * s / spDivisor,
        weight = FontWeight.Normal,
        color = palette.onSurfaceMuted,
        fontFamily = fontFamily,
        maxWidth = headerTextMaxW,
    )
    drawText(titleLayout, topLeft = Offset(headerTextLeft, thumbTop + 12f * s))
    drawText(artistLayout, topLeft = Offset(headerTextLeft, thumbTop + 12f * s + titleLayout.size.height + 6f * s))

    if (config.showQualityBadge && !payload.qualityBadge.isNullOrBlank()) {
        drawQualityPillLeft(
            textMeasurer = textMeasurer,
            label = payload.qualityBadge,
            leftEdge = headerTextLeft,
            topY = thumbTop + thumbSize - 38f * s,
            scale = s,
            spDivisor = spDivisor,
            bgColor = palette.accent.copy(alpha = 0.18f),
            borderColor = palette.accent.copy(alpha = 0.45f),
            textColor = palette.accent,
        )
    }

    // 中部：左侧流光竖条 + 居中歌词排版
    val lyricsAreaTop = thumbTop + thumbSize + 48f * s
    val footerTop = cardMarginY + cardHeight - innerPad - 134f * s
    val lyricsAreaHeight = (footerTop - lyricsAreaTop - 32f * s).coerceAtLeast(160f * s)

    drawRoundRect(
        brush = Brush.verticalGradient(listOf(palette.blob1, palette.accent, palette.blob3)),
        topLeft = Offset(innerLeft, lyricsAreaTop + 16f * s),
        size = Size(7f * s, lyricsAreaHeight - 32f * s),
        cornerRadius = CornerRadius(4f * s, 4f * s),
    )

    drawLyricStack(
        lines = payload.lines,
        showTranslation = config.showTranslation,
        topLeft = Offset(innerLeft + 30f * s, lyricsAreaTop),
        area = Size(innerW - 30f * s, lyricsAreaHeight),
        palette = palette,
        textMeasurer = textMeasurer,
        fontFamily = fontFamily,
        scale = s,
        spDivisor = spDivisor,
        align = TextAlign.Start,
        centerVertically = true,
    )

    // 底部：装饰音波条 + 时间码 + 品牌标识 + 可选二维码
    val qrSize = if (qrPainter != null) 124f * s else 0f
    drawWaveBars(
        topLeft = Offset(innerLeft, footerTop + 20f * s),
        width = innerW - (if (qrPainter != null) qrSize + 32f * s else 0f),
        maxBarHeight = 40f * s,
        accent = palette.accent,
        muted = palette.onSurfaceMuted.copy(alpha = 0.36f),
        scale = s,
    )

    val brandText = buildString {
        append("CPPLAYER")
        if (config.showTimestamp && payload.firstTimestampMs != null) {
            append(" · ").append(formatPosterTimecode(payload.firstTimestampMs))
        }
    }
    val brandLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = brandText,
        sizeSp = 20f * s / spDivisor,
        weight = FontWeight.SemiBold,
        color = palette.onSurfaceMuted,
        fontFamily = FontFamily.Monospace,
        maxWidth = (innerW - qrSize).roundToInt().coerceAtLeast(80),
    )
    drawText(brandLayout, topLeft = Offset(innerLeft, footerTop + 82f * s))

    if (qrPainter != null) {
        drawOptionalQrBadge(
            qrPainter = qrPainter,
            topLeft = Offset(innerRight - qrSize, footerTop + 4f * s),
            boxSize = qrSize,
            scale = s,
        )
    }
}

// =====================================================================
// 版式四：先锋杂志海报（1080 x 1440）
// =====================================================================

private fun DrawScope.drawEditorialTemplate(
    s: Float,
    spDivisor: Float,
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    qrPainter: QrCodePainter?,
) {
    val bgColor = if (palette.isDark) Color(0xFF0D0E12) else Color(0xFFF6F3EC)
    drawRect(bgColor)

    // 角落高雅氛围光斑
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(palette.blob1.copy(alpha = if (palette.isDark) 0.34f else 0.24f), Color.Transparent),
            center = Offset(size.width * 0.85f, size.height * 0.16f),
            radius = size.width * 0.65f,
        ),
        center = Offset(size.width * 0.85f, size.height * 0.16f),
        radius = size.width * 0.65f,
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(palette.blob3.copy(alpha = if (palette.isDark) 0.26f else 0.18f), Color.Transparent),
            center = Offset(size.width * 0.15f, size.height * 0.84f),
            radius = size.width * 0.55f,
        ),
        center = Offset(size.width * 0.15f, size.height * 0.84f),
        radius = size.width * 0.55f,
    )
    drawFilmGrain(alpha = 0.03f, stepPx = 12f * s)

    val margin = 76f * s
    val contentW = size.width - margin * 2f

    // 顶部杂志刊头
    val mastheadLeft = measureSingleLine(
        textMeasurer = textMeasurer,
        text = "CPPLAYER · LYRIC ARCHIVE",
        sizeSp = 20f * s / spDivisor,
        weight = FontWeight.SemiBold,
        color = palette.onSurfaceMuted,
        fontFamily = FontFamily.Monospace,
        maxWidth = (contentW * 0.65f).roundToInt(),
    )
    drawText(mastheadLeft, topLeft = Offset(margin, 72f * s))

    val rightHeader = buildString {
        if (config.showTimestamp && payload.firstTimestampMs != null) {
            append(formatPosterTimecode(payload.firstTimestampMs))
        }
        if (config.showQualityBadge && !payload.qualityBadge.isNullOrBlank()) {
            if (isNotEmpty()) append(" · ")
            append(payload.qualityBadge)
        }
    }
    if (rightHeader.isNotBlank()) {
        val mastheadRight = measureSingleLine(
            textMeasurer = textMeasurer,
            text = rightHeader,
            sizeSp = 19f * s / spDivisor,
            weight = FontWeight.Medium,
            color = palette.accent,
            fontFamily = FontFamily.Monospace,
            maxWidth = (contentW * 0.5f).roundToInt(),
        )
        drawText(mastheadRight, topLeft = Offset(size.width - margin - mastheadRight.size.width, 72f * s))
    }

    val topRuleY = 122f * s
    drawLine(
        color = palette.onSurface.copy(alpha = 0.22f),
        start = Offset(margin, topRuleY),
        end = Offset(size.width - margin, topRuleY),
        strokeWidth = 1.8f * s,
    )

    // 中部：先锋杂志大字排版
    val bottomRuleY = size.height - 296f * s
    val heroTop = topRuleY + 56f * s
    val heroHeight = (bottomRuleY - heroTop - 36f * s).coerceAtLeast(240f * s)

    if (payload.lines.isNotEmpty()) {
        val lead = payload.lines.first()
        val rest = payload.lines.drop(1)
        val leadSp = when {
            payload.lines.size <= 2 && lead.text.length <= 22 -> 56f
            payload.lines.size <= 3 -> 48f
            else -> 42f
        } * s / spDivisor
        val leadLayout = measureWrapped(
            textMeasurer = textMeasurer,
            text = lead.text,
            sizeSp = leadSp,
            weight = FontWeight.ExtraBold,
            color = palette.onSurface,
            fontFamily = fontFamily,
            maxWidth = contentW.roundToInt(),
            align = TextAlign.Start,
            lineHeightMultiplier = 1.18f,
        )
        var cursorY = heroTop
        drawText(leadLayout, topLeft = Offset(margin, cursorY))
        cursorY += leadLayout.size.height

        if (config.showTranslation && !lead.translation.isNullOrBlank()) {
            cursorY += 10f * s
            val leadTrans = measureWrapped(
                textMeasurer = textMeasurer,
                text = lead.translation!!,
                sizeSp = 26f * s / spDivisor,
                weight = FontWeight.Normal,
                color = palette.accent,
                fontFamily = fontFamily,
                maxWidth = contentW.roundToInt(),
                align = TextAlign.Start,
                lineHeightMultiplier = 1.25f,
            )
            drawText(leadTrans, topLeft = Offset(margin, cursorY))
            cursorY += leadTrans.size.height
        }

        if (rest.isNotEmpty()) {
            cursorY += 32f * s
            val remainingH = (heroTop + heroHeight - cursorY).coerceAtLeast(80f * s)
            drawLyricStack(
                lines = rest,
                showTranslation = config.showTranslation,
                topLeft = Offset(margin, cursorY),
                area = Size(contentW, remainingH),
                palette = palette,
                textMeasurer = textMeasurer,
                fontFamily = fontFamily,
                scale = s,
                spDivisor = spDivisor,
                align = TextAlign.Start,
                centerVertically = false,
            )
        }
    } else {
        // 无歌词时退化为封面大字海报
        val fallbackQuote = measureWrapped(
            textMeasurer = textMeasurer,
            text = payload.trackName,
            sizeSp = 56f * s / spDivisor,
            weight = FontWeight.ExtraBold,
            color = palette.onSurface,
            fontFamily = fontFamily,
            maxWidth = contentW.roundToInt(),
            align = TextAlign.Start,
            lineHeightMultiplier = 1.16f,
        )
        drawText(fallbackQuote, topLeft = Offset(margin, heroTop))
    }

    // 底栏分割线与封面/二维码组合
    drawLine(
        color = palette.onSurface.copy(alpha = 0.22f),
        start = Offset(margin, bottomRuleY),
        end = Offset(size.width - margin, bottomRuleY),
        strokeWidth = 1.8f * s,
    )

    val artSize = 180f * s
    val qrSize = if (qrPainter != null) 140f * s else 0f
    val rightClusterW = artSize + (if (qrPainter != null) qrSize + 20f * s else 0f)
    val leftTextW = (contentW - rightClusterW - 28f * s).roundToInt().coerceAtLeast(100)

    val footerTop = bottomRuleY + 34f * s
    val titleLayout = measureWrapped(
        textMeasurer = textMeasurer,
        text = payload.trackName,
        sizeSp = 36f * s / spDivisor,
        weight = FontWeight.Bold,
        color = palette.onSurface,
        fontFamily = fontFamily,
        maxWidth = leftTextW,
        align = TextAlign.Start,
        lineHeightMultiplier = 1.2f,
        maxLines = 2,
    )
    drawText(titleLayout, topLeft = Offset(margin, footerTop))

    val artistLayout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = buildMetaLine(payload.artist, payload.album),
        sizeSp = 23f * s / spDivisor,
        weight = FontWeight.Normal,
        color = palette.onSurfaceMuted,
        fontFamily = fontFamily,
        maxWidth = leftTextW,
    )
    drawText(artistLayout, topLeft = Offset(margin, footerTop + titleLayout.size.height + 8f * s))

    val artX = size.width - margin - artSize
    if (coverBitmap != null) {
        drawImageCenterCropped(
            image = coverBitmap,
            topLeft = Offset(artX, footerTop),
            size = Size(artSize, artSize),
            cornerRadius = 22f * s,
        )
    } else {
        drawRoundRect(
            brush = Brush.linearGradient(listOf(palette.blob1, palette.blob2)),
            topLeft = Offset(artX, footerTop),
            size = Size(artSize, artSize),
            cornerRadius = CornerRadius(22f * s, 22f * s),
        )
    }
    drawRoundRect(
        color = palette.onSurface.copy(alpha = 0.16f),
        topLeft = Offset(artX, footerTop),
        size = Size(artSize, artSize),
        cornerRadius = CornerRadius(22f * s, 22f * s),
        style = Stroke(width = 1.5f * s),
    )

    if (qrPainter != null) {
        drawOptionalQrBadge(
            qrPainter = qrPainter,
            topLeft = Offset(artX - 20f * s - qrSize, footerTop + (artSize - qrSize) * 0.5f),
            boxSize = qrSize,
            scale = s,
        )
    }
}

// =====================================================================
// 共用绘图与排版辅助函数
// =====================================================================

private fun DrawScope.drawFluidBackdrop(
    palette: LyricPosterPalette,
    origin: Offset = Offset.Zero,
    area: Size = size,
) {
    drawRect(palette.base, topLeft = origin, size = area)
    val c1 = Offset(origin.x + area.width * 0.18f, origin.y + area.height * 0.22f)
    val r1 = area.width * 0.78f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(palette.blob1.copy(alpha = 0.78f), Color.Transparent),
            center = c1,
            radius = r1,
        ),
        center = c1,
        radius = r1,
    )

    val c2 = Offset(origin.x + area.width * 0.84f, origin.y + area.height * 0.36f)
    val r2 = area.width * 0.72f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(palette.blob2.copy(alpha = 0.70f), Color.Transparent),
            center = c2,
            radius = r2,
        ),
        center = c2,
        radius = r2,
    )

    val c3 = Offset(origin.x + area.width * 0.45f, origin.y + area.height * 0.86f)
    val r3 = area.width * 0.85f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(palette.blob3.copy(alpha = 0.65f), Color.Transparent),
            center = c3,
            radius = r3,
        ),
        center = c3,
        radius = r3,
    )
}

private fun DrawScope.drawFilmGrain(
    alpha: Float,
    stepPx: Float,
    origin: Offset = Offset.Zero,
    area: Size = size,
) {
    val step = stepPx.coerceAtLeast(6f)
    var seed = 0x5A17C3u
    var y = origin.y
    while (y < origin.y + area.height) {
        var x = origin.x
        while (x < origin.x + area.width) {
            seed = seed * 1664525u + 1013904223u
            val v = ((seed shr 24) and 0xFFu).toInt()
            if (v > 180) {
                val tone = if ((v and 1) == 0) Color.White else Color.Black
                drawRect(
                    color = tone.copy(alpha = alpha),
                    topLeft = Offset(x, y),
                    size = Size(step * 0.45f, step * 0.45f),
                )
            }
            x += step
        }
        y += step
    }
}

private fun DrawScope.drawImageCenterCropped(
    image: ImageBitmap,
    topLeft: Offset,
    size: Size,
    cornerRadius: Float = 0f,
    alpha: Float = 1f,
) {
    val imgW = image.width.toFloat().coerceAtLeast(1f)
    val imgH = image.height.toFloat().coerceAtLeast(1f)
    val dstRatio = size.width / size.height.coerceAtLeast(1f)
    val srcRatio = imgW / imgH

    val srcW: Int
    val srcH: Int
    val srcX: Int
    val srcY: Int
    if (srcRatio > dstRatio) {
        srcH = image.height
        srcW = (srcH * dstRatio).roundToInt().coerceIn(1, image.width)
        srcX = ((image.width - srcW) / 2).coerceAtLeast(0)
        srcY = 0
    } else {
        srcW = image.width
        srcH = (srcW / dstRatio).roundToInt().coerceIn(1, image.height)
        srcX = 0
        srcY = ((image.height - srcH) / 2).coerceAtLeast(0)
    }

    val rect = Rect(topLeft, size)
    val clip = Path().apply {
        if (cornerRadius > 0f) {
            addRoundRect(RoundRect(rect, CornerRadius(cornerRadius, cornerRadius)))
        } else {
            addRect(rect)
        }
    }
    clipPath(clip) {
        drawImage(
            image = image,
            srcOffset = IntOffset(srcX, srcY),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
            dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
            alpha = alpha,
        )
    }
}

private fun DrawScope.drawOptionalQrBadge(
    qrPainter: QrCodePainter,
    topLeft: Offset,
    boxSize: Float,
    scale: Float,
) {
    val corner = 14f * scale
    drawRoundRect(
        color = Color.White,
        topLeft = topLeft,
        size = Size(boxSize, boxSize),
        cornerRadius = CornerRadius(corner, corner),
    )
    val pad = boxSize * 0.10f
    translate(topLeft.x + pad, topLeft.y + pad) {
        with(qrPainter) {
            draw(Size(boxSize - pad * 2f, boxSize - pad * 2f))
        }
    }
}

private fun DrawScope.drawQualityPill(
    textMeasurer: TextMeasurer,
    label: String,
    rightEdge: Float,
    centerY: Float,
    scale: Float,
    spDivisor: Float,
    bgColor: Color,
    borderColor: Color,
    textColor: Color,
) {
    val layout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = label,
        sizeSp = 17f * scale / spDivisor,
        weight = FontWeight.SemiBold,
        color = textColor,
        fontFamily = FontFamily.Monospace,
        maxWidth = (420f * scale).roundToInt(),
    )
    val padX = 16f * scale
    val padY = 8f * scale
    val pillW = layout.size.width + padX * 2f
    val pillH = layout.size.height + padY * 2f
    val pillTopLeft = Offset(rightEdge - pillW, centerY - pillH * 0.5f)
    val r = pillH * 0.5f
    drawRoundRect(
        color = bgColor,
        topLeft = pillTopLeft,
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(r, r),
    )
    drawRoundRect(
        color = borderColor,
        topLeft = pillTopLeft,
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(r, r),
        style = Stroke(width = 1.5f * scale),
    )
    drawText(layout, topLeft = Offset(pillTopLeft.x + padX, pillTopLeft.y + padY))
}

private fun DrawScope.drawQualityPillLeft(
    textMeasurer: TextMeasurer,
    label: String,
    leftEdge: Float,
    topY: Float,
    scale: Float,
    spDivisor: Float,
    bgColor: Color,
    borderColor: Color,
    textColor: Color,
) {
    val layout = measureSingleLine(
        textMeasurer = textMeasurer,
        text = label,
        sizeSp = 17f * scale / spDivisor,
        weight = FontWeight.SemiBold,
        color = textColor,
        fontFamily = FontFamily.Monospace,
        maxWidth = (440f * scale).roundToInt(),
    )
    val padX = 14f * scale
    val padY = 7f * scale
    val pillW = layout.size.width + padX * 2f
    val pillH = layout.size.height + padY * 2f
    val r = pillH * 0.5f
    drawRoundRect(
        color = bgColor,
        topLeft = Offset(leftEdge, topY),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(r, r),
    )
    drawRoundRect(
        color = borderColor,
        topLeft = Offset(leftEdge, topY),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(r, r),
        style = Stroke(width = 1.4f * scale),
    )
    drawText(layout, topLeft = Offset(leftEdge + padX, topY + padY))
}

private fun DrawScope.drawViewfinderCorners(
    rect: Rect,
    color: Color,
    armLength: Float,
    strokeWidth: Float,
) {
    // 左上
    drawLine(color, rect.topLeft, rect.topLeft + Offset(armLength, 0f), strokeWidth)
    drawLine(color, rect.topLeft, rect.topLeft + Offset(0f, armLength), strokeWidth)
    // 右上
    drawLine(color, rect.topRight, rect.topRight - Offset(armLength, 0f), strokeWidth)
    drawLine(color, rect.topRight, rect.topRight + Offset(0f, armLength), strokeWidth)
    // 左下
    drawLine(color, rect.bottomLeft, rect.bottomLeft + Offset(armLength, 0f), strokeWidth)
    drawLine(color, rect.bottomLeft, rect.bottomLeft - Offset(0f, armLength), strokeWidth)
    // 右下
    drawLine(color, rect.bottomRight, rect.bottomRight - Offset(armLength, 0f), strokeWidth)
    drawLine(color, rect.bottomRight, rect.bottomRight - Offset(0f, armLength), strokeWidth)
}

private fun DrawScope.drawWaveBars(
    topLeft: Offset,
    width: Float,
    maxBarHeight: Float,
    accent: Color,
    muted: Color,
    scale: Float,
) {
    val heights = floatArrayOf(
        0.28f, 0.52f, 0.85f, 0.44f, 0.72f, 0.96f, 0.62f, 0.35f,
        0.78f, 0.55f, 0.88f, 0.42f, 0.64f, 0.30f, 0.58f, 0.82f,
        0.48f, 0.70f, 0.36f, 0.52f, 0.24f,
    )
    val barW = 4.5f * scale
    val gap = 7f * scale
    val count = min(heights.size, ((width) / (barW + gap)).toInt().coerceAtLeast(1))
    val activeLimit = (count * 0.55f).toInt()
    for (i in 0 until count) {
        val h = (maxBarHeight * heights[i]).coerceAtLeast(6f * scale)
        val x = topLeft.x + i * (barW + gap)
        val y = topLeft.y + (maxBarHeight - h) * 0.5f
        drawLine(
            color = if (i <= activeLimit) accent else muted,
            start = Offset(x + barW * 0.5f, y),
            end = Offset(x + barW * 0.5f, y + h),
            strokeWidth = barW,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawLyricStack(
    lines: List<SyncedLyricLine>,
    showTranslation: Boolean,
    topLeft: Offset,
    area: Size,
    palette: LyricPosterPalette,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    scale: Float,
    spDivisor: Float,
    align: TextAlign,
    centerVertically: Boolean,
) {
    if (lines.isEmpty()) return
    val maxWidth = area.width.roundToInt().coerceAtLeast(80)
    val totalChars = lines.sumOf { it.text.length }
    var baseSp = when {
        lines.size == 1 && totalChars <= 20 -> 44f
        lines.size <= 2 && totalChars <= 42 -> 38f
        lines.size <= 4 && totalChars <= 96 -> 32f
        else -> 27f
    } * scale / spDivisor

    // 若文本偏长超出可用高度，平滑缩小一档字号防止截断
    repeat(3) {
        val measured = measureLyricBlocks(
            lines = lines,
            showTranslation = showTranslation,
            baseSp = baseSp,
            maxWidth = maxWidth,
            palette = palette,
            textMeasurer = textMeasurer,
            fontFamily = fontFamily,
            align = align,
            scale = scale,
        )
        if (measured.totalHeight <= area.height || it == 2) {
            val startY = if (centerVertically && measured.totalHeight < area.height) {
                topLeft.y + (area.height - measured.totalHeight) * 0.5f
            } else {
                topLeft.y
            }
            var y = startY
            measured.blocks.forEach { block ->
                if (y + block.main.size.height > topLeft.y + area.height + 4f * scale) return
                drawText(block.main, topLeft = Offset(topLeft.x, y))
                y += block.main.size.height
                val trans = block.translation
                if (trans != null && y + trans.size.height <= topLeft.y + area.height + 4f * scale) {
                    y += measured.transGap
                    drawText(trans, topLeft = Offset(topLeft.x, y))
                    y += trans.size.height
                }
                y += measured.lineGap
            }
            return
        }
        baseSp *= 0.86f
    }
}

private data class MeasuredLyricBlock(
    val main: TextLayoutResult,
    val translation: TextLayoutResult?,
)

private data class MeasuredLyricStack(
    val blocks: List<MeasuredLyricBlock>,
    val totalHeight: Float,
    val lineGap: Float,
    val transGap: Float,
)

private fun measureLyricBlocks(
    lines: List<SyncedLyricLine>,
    showTranslation: Boolean,
    baseSp: Float,
    maxWidth: Int,
    palette: LyricPosterPalette,
    textMeasurer: TextMeasurer,
    fontFamily: FontFamily?,
    align: TextAlign,
    scale: Float,
): MeasuredLyricStack {
    val lineGap = 18f * scale
    val transGap = 6f * scale
    val blocks = lines.map { line ->
        val main = measureWrapped(
            textMeasurer = textMeasurer,
            text = line.text,
            sizeSp = baseSp,
            weight = FontWeight.Bold,
            color = palette.onSurface,
            fontFamily = fontFamily,
            maxWidth = maxWidth,
            align = align,
            lineHeightMultiplier = 1.28f,
        )
        val trans = if (showTranslation && !line.translation.isNullOrBlank()) {
            measureWrapped(
                textMeasurer = textMeasurer,
                text = line.translation!!,
                sizeSp = baseSp * 0.62f,
                weight = FontWeight.Normal,
                color = palette.onSurfaceMuted,
                fontFamily = fontFamily,
                maxWidth = maxWidth,
                align = align,
                lineHeightMultiplier = 1.28f,
            )
        } else null
        MeasuredLyricBlock(main, trans)
    }
    val totalH = blocks.sumOf { b ->
        b.main.size.height + (b.translation?.let { it.size.height + transGap.roundToInt() } ?: 0)
    }.toFloat() + (blocks.size - 1).coerceAtLeast(0) * lineGap
    return MeasuredLyricStack(blocks, totalH, lineGap, transGap)
}

private fun DrawScope.drawShadowedText(
    layout: TextLayoutResult,
    topLeft: Offset,
    shadowOffset: Float,
) {
    // 用半透明暗底文本轻描一次作为电影字幕描边阴影，保证在任何明亮封面上清晰可读
    drawText(
        textLayoutResult = layout,
        color = Color.Black.copy(alpha = 0.72f),
        topLeft = topLeft + Offset(0f, shadowOffset),
    )
    drawText(
        textLayoutResult = layout,
        topLeft = topLeft,
    )
}

private fun measureSingleLine(
    textMeasurer: TextMeasurer,
    text: String,
    sizeSp: Float,
    weight: FontWeight,
    color: Color,
    fontFamily: FontFamily?,
    maxWidth: Int,
): TextLayoutResult = textMeasurer.measure(
    text = AnnotatedString(text),
    style = TextStyle(
        color = color,
        fontSize = sizeSp.sp,
        fontWeight = weight,
        fontFamily = fontFamily,
    ),
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    constraints = Constraints(maxWidth = maxWidth.coerceAtLeast(1)),
)

private fun measureWrapped(
    textMeasurer: TextMeasurer,
    text: String,
    sizeSp: Float,
    weight: FontWeight,
    color: Color,
    fontFamily: FontFamily?,
    maxWidth: Int,
    align: TextAlign,
    lineHeightMultiplier: Float,
    maxLines: Int = 4,
): TextLayoutResult = textMeasurer.measure(
    text = AnnotatedString(text),
    style = TextStyle(
        color = color,
        fontSize = sizeSp.sp,
        lineHeight = (sizeSp * lineHeightMultiplier).sp,
        fontWeight = weight,
        fontFamily = fontFamily,
        textAlign = align,
    ),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    constraints = Constraints(maxWidth = maxWidth.coerceAtLeast(1)),
)

private fun buildMetaLine(artist: String, album: String?): String {
    val cleanAlbum = album?.takeIf { it.isNotBlank() }
    return if (cleanAlbum != null) "$artist · $cleanAlbum" else artist
}

private fun formatPosterTimecode(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    val mStr = if (min < 10L) "0$min" else "$min"
    val sStr = if (sec < 10L) "0$sec" else "$sec"
    return "$mStr:$sStr"
}
