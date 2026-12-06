package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.CustomBackgroundScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

internal actual suspend fun loadCustomBackgroundBitmap(
    path: String,
    maxSizePx: Int,
): ImageBitmap? = withContext(Dispatchers.IO) {
    val file = File(path)
    if (!file.isFile || !file.canRead()) return@withContext null
    val bytes = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@withContext null
    runCatching {
        val decoded = Image.makeFromEncoded(bytes)
        decoded.use { img ->
            val srcW = img.width
            val srcH = img.height
            if (srcW <= 0 || srcH <= 0) return@use null
            val maxDim = max(srcW, srcH)
            if (maxDim <= maxSizePx) {
                return@use img.toComposeImageBitmap()
            }
            val scale = maxSizePx.toFloat() / maxDim.toFloat()
            val dstW = (srcW * scale).roundToInt().coerceAtLeast(1)
            val dstH = (srcH * scale).roundToInt().coerceAtLeast(1)
            val outBitmap = Bitmap()
            if (!outBitmap.allocN32Pixels(dstW, dstH, opaque = true)) {
                outBitmap.close()
                return@use null
            }
            try {
                Canvas(outBitmap).use { canvas ->
                    canvas.drawImageRect(
                        img,
                        Rect.makeWH(srcW.toFloat(), srcH.toFloat()),
                        Rect.makeWH(dstW.toFloat(), dstH.toFloat()),
                        SamplingMode.LINEAR,
                        null,
                        true,
                    )
                }
                Image.makeFromBitmap(outBitmap).use { scaledImg ->
                    scaledImg.toComposeImageBitmap()
                }
            } finally {
                outBitmap.close()
            }
        }
    }.getOrNull()
}

@Composable
internal actual fun Modifier.drawCustomBackgroundLayer(
    bitmap: ImageBitmap?,
    blurFraction: Float,
    dimAlpha: Float,
    fallbackColor: Color,
    fallbackBrush: Brush?,
): Modifier {
    val density = LocalDensity.current
    val blurDp = (blurFraction.coerceIn(0f, 1f) * CustomBackgroundScope.MAX_BLUR_DP)
    val blurPx = with(density) { blurDp.dp.toPx() }
    val sigma = blurPx * 0.5f

    val skiaImage = remember(bitmap) {
        bitmap?.let { Image.makeFromBitmap(it.asSkiaBitmap()) }
    }
    DisposableEffect(skiaImage) {
        onDispose { skiaImage?.close() }
    }

    // 量化 sigma 到 0.5px 粒度，避免拖动滑杆时高频重建本机 ImageFilter。
    val quantizedSigma = (sigma * 2f).roundToInt() / 2f
    val blurFilter = remember(quantizedSigma) {
        if (quantizedSigma >= 0.5f) {
            ImageFilter.makeBlur(quantizedSigma, quantizedSigma, FilterTileMode.CLAMP)
        } else {
            null
        }
    }
    DisposableEffect(blurFilter) {
        onDispose { blurFilter?.close() }
    }

    val paint = remember { Paint().apply { isAntiAlias = true; isDither = true } }

    return drawBehind {
        if (size.isEmpty()) return@drawBehind
        if (skiaImage == null || skiaImage.width <= 0 || skiaImage.height <= 0) {
            when {
                fallbackBrush != null -> drawRect(fallbackBrush)
                fallbackColor != Color.Unspecified -> drawRect(fallbackColor)
            }
            return@drawBehind
        }

        val srcW = skiaImage.width.toFloat()
        val srcH = skiaImage.height.toFloat()
        val dstW = size.width
        val dstH = size.height

        // CenterCrop 源矩形：将源图裁剪为与目标视口相同宽高比后铺满视口。
        // 这样即使开启模糊并配合 CLAMP，采样边缘也始终在图像像素内，不会在窗边露出黑边或透明边。
        val srcRatio = srcW / srcH
        val dstRatio = dstW / dstH
        val srcRect = if (srcRatio > dstRatio) {
            val cropW = srcH * dstRatio
            val left = (srcW - cropW) * 0.5f
            Rect.makeXYWH(left, 0f, cropW, srcH)
        } else {
            val cropH = srcW / dstRatio
            val top = (srcH - cropH) * 0.5f
            Rect.makeXYWH(0f, top, srcW, cropH)
        }
        val dstRect = Rect.makeWH(dstW, dstH)

        clipRect {
            drawIntoCanvas { canvas ->
                paint.imageFilter = blurFilter
                canvas.skiaCanvas.drawImageRect(
                    skiaImage,
                    srcRect,
                    dstRect,
                    SamplingMode.LINEAR,
                    paint,
                    true,
                )
                paint.imageFilter = null
            }
            val safeDim = dimAlpha.coerceIn(0f, 1f)
            if (safeDim > 0f) {
                drawRect(Color.Black, alpha = safeDim)
            }
        }
    }
}
