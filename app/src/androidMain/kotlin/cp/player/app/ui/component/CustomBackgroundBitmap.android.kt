package cp.player.app.ui.component

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cp.player.app.platform.ctxOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.roundToInt

internal actual suspend fun loadCustomBackgroundBitmap(
    path: String,
    maxSizePx: Int,
): ImageBitmap? = withContext(Dispatchers.IO) {
    val ctx = ctxOrNull
    val isContentUri = path.startsWith("content://")
    if (!isContentUri && !File(path).isFile) return@withContext null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val decoded = runCatching {
            val source = if (isContentUri) {
                val context = ctx ?: return@runCatching null
                ImageDecoder.createSource(context.contentResolver, Uri.parse(path))
            } else {
                ImageDecoder.createSource(File(path))
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val maxDim = max(w, h)
                if (maxDim > maxSizePx && maxDim > 0) {
                    val scale = maxSizePx.toFloat() / maxDim.toFloat()
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        }.getOrNull()
        if (decoded != null) return@withContext decoded.asImageBitmap()
    }

    runCatching {
        fun openStream() = if (isContentUri) {
            ctx?.contentResolver?.openInputStream(Uri.parse(path))
        } else {
            FileInputStream(File(path))
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return@runCatching null
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return@runCatching null

        var sampleSize = 1
        while (max(srcW, srcH) / sampleSize > maxSizePx * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            ?: return@runCatching null
        val maxDim = max(raw.width, raw.height)
        val finalBitmap = if (maxDim > maxSizePx) {
            val scale = maxSizePx.toFloat() / maxDim.toFloat()
            val dstW = (raw.width * scale).roundToInt().coerceAtLeast(1)
            val dstH = (raw.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(raw, dstW, dstH, true).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }
        finalBitmap.asImageBitmap()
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
    val safeBlur = blurFraction.coerceIn(0f, 1f)
    // 量化到 50 档（2% 步进）防止滑杆拖动期间无意义的重复软模糊计算。
    val blurStep = (safeBlur * 50f).roundToInt()
    var blurredBitmap by remember(bitmap) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(bitmap, blurStep) {
        if (bitmap == null || blurStep <= 0) {
            blurredBitmap = null
            return@LaunchedEffect
        }
        val blurred = withContext(Dispatchers.Default) {
            blurCustomBackgroundBitmap(bitmap, blurStep / 50f)
        }
        currentCoroutineContext().ensureActive()
        blurredBitmap = blurred
    }

    val activeBitmap = if (blurStep > 0) (blurredBitmap ?: bitmap) else bitmap

    return drawBehind {
        if (size.isEmpty()) return@drawBehind
        if (activeBitmap == null || activeBitmap.width <= 0 || activeBitmap.height <= 0) {
            when {
                fallbackBrush != null -> drawRect(fallbackBrush)
                fallbackColor != Color.Unspecified -> drawRect(fallbackColor)
            }
            return@drawBehind
        }

        val srcW = activeBitmap.width
        val srcH = activeBitmap.height
        val dstW = size.width
        val dstH = size.height
        val srcRatio = srcW.toFloat() / srcH.toFloat()
        val dstRatio = dstW / dstH

        val (srcOffset, srcSize) = if (srcRatio > dstRatio) {
            val cropW = (srcH * dstRatio).roundToInt().coerceIn(1, srcW)
            IntOffset((srcW - cropW) / 2, 0) to IntSize(cropW, srcH)
        } else {
            val cropH = (srcW / dstRatio).roundToInt().coerceIn(1, srcH)
            IntOffset(0, (srcH - cropH) / 2) to IntSize(srcW, cropH)
        }

        clipRect {
            drawImage(
                image = activeBitmap,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(dstW.roundToInt().coerceAtLeast(1), dstH.roundToInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Medium,
            )
            val safeDim = dimAlpha.coerceIn(0f, 1f)
            if (safeDim > 0f) {
                drawRect(Color.Black, alpha = safeDim)
            }
        }
    }
}

private const val ANDROID_BLUR_SAMPLE_MAX_PX = 420
private const val ANDROID_BLUR_PASSES = 3
private const val ANDROID_MAX_BOX_RADIUS_RATIO = 0.085f

private fun blurCustomBackgroundBitmap(source: ImageBitmap, fraction: Float): ImageBitmap? {
    val srcW = source.width
    val srcH = source.height
    if (srcW <= 0 || srcH <= 0) return null
    val srcPixels = IntArray(srcW * srcH)
    source.readPixels(srcPixels)

    val scale = minOf(1f, ANDROID_BLUR_SAMPLE_MAX_PX.toFloat() / max(srcW, srcH))
    val outW = (srcW * scale).roundToInt().coerceAtLeast(1)
    val outH = (srcH * scale).roundToInt().coerceAtLeast(1)
    val working = IntArray(outW * outH) { i ->
        val x = (i % outW) * srcW / outW
        val y = (i / outW) * srcH / outH
        srcPixels[y * srcW + x]
    }

    val radius = (minOf(outW, outH) * ANDROID_MAX_BOX_RADIUS_RATIO * fraction.coerceIn(0f, 1f))
        .roundToInt()
        .coerceAtLeast(1)
    val scratch = IntArray(working.size)
    repeat(ANDROID_BLUR_PASSES) {
        boxBlurLines(working, scratch, outW, outH, 1, outW, radius)
        boxBlurLines(scratch, working, outH, outW, outW, 1, radius)
    }
    return Bitmap.createBitmap(working, outW, outH, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun boxBlurLines(
    source: IntArray,
    target: IntArray,
    length: Int,
    lines: Int,
    step: Int,
    lineStep: Int,
    radius: Int,
) {
    val window = radius * 2 + 1
    for (line in 0 until lines) {
        val start = line * lineStep
        var r = 0
        var g = 0
        var b = 0
        fun at(index: Int) = source[start + index.coerceIn(0, length - 1) * step]
        for (offset in -radius..radius) {
            val c = at(offset)
            r += c ushr 16 and 255
            g += c ushr 8 and 255
            b += c and 255
        }
        for (i in 0 until length) {
            target[start + i * step] = (0xff shl 24) or
                (((r + radius) / window) shl 16) or
                (((g + radius) / window) shl 8) or
                ((b + radius) / window)
            val add = at(i + radius + 1)
            val remove = at(i - radius)
            r += (add ushr 16 and 255) - (remove ushr 16 and 255)
            g += (add ushr 8 and 255) - (remove ushr 8 and 255)
            b += (add and 255) - (remove and 255)
        }
    }
}
