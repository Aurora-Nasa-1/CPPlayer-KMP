package cp.player.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.toArgb
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.sin

internal object WidgetArtworkLoader {
    private const val CACHE_BYTES = 4 * 1024 * 1024
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(context: Context, coverUrl: String?, targetPx: Int = 256): Bitmap? {
        val raw = coverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val key = "$raw@$targetPx"
        cache.get(key)?.let { if (!it.isRecycled) return it }

        val decoded = withContext(Dispatchers.IO) {
            runCatching { decodeFromUrl(context, raw, targetPx) }.getOrNull()
        }
        if (decoded != null) {
            cache.put(key, decoded)
        }
        return decoded
    }

    private fun decodeFromUrl(context: Context, url: String, targetPx: Int): Bitmap? {
        val bytes: ByteArray = when {
            url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true) -> {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 6000
                    instanceFollowRedirects = true
                }
                try {
                    conn.inputStream.use { it.readBytes() }
                } finally {
                    conn.disconnect()
                }
            }
            url.startsWith("content://", ignoreCase = true) -> {
                context.contentResolver.openInputStream(Uri.parse(url))?.use { it.readBytes() }
                    ?: return null
            }
            url.startsWith("file://", ignoreCase = true) -> {
                val path = Uri.parse(url).path ?: return null
                val f = File(path)
                if (!f.isFile) return null
                f.readBytes()
            }
            else -> {
                val f = File(url)
                if (!f.isFile) return null
                f.readBytes()
            }
        }
        if (bytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val halfW = bounds.outWidth / 2
        val halfH = bounds.outHeight / 2
        while (halfW / sample >= targetPx && halfH / sample >= targetPx) {
            sample *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}

/**
 * 为 Android Glance 小组件绘制 M3 Expressive 波浪 / 线性进度条位图。
 *
 * 播放态展示带终止圆点的柔和 M3E 正弦波形进度轨；暂停态展示简洁圆头线性进度轨。
 */
internal object WidgetWavyProgressRenderer {

    fun render(
        context: Context,
        progress: Float,
        isPlaying: Boolean,
        activeColorProvider: ColorProvider,
        trackColorProvider: ColorProvider,
        widthDp: Int = 280,
        heightDp: Int = 14,
    ): Bitmap {
        val density = context.resources.displayMetrics.density.coerceIn(1.5f, 4f)
        val w = (widthDp * density).toInt().coerceAtLeast(120)
        val h = (heightDp * density).toInt().coerceAtLeast(16)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val activeArgb = activeColorProvider.getColor(context).toArgb()
        val baseTrackArgb = trackColorProvider.getColor(context).toArgb()
        val trackAlpha = if (isNight) 0x38 else 0x26
        val trackArgb = (baseTrackArgb and 0x00FFFFFF) or (trackAlpha shl 24)

        val strokePx = 3f * density
        val padX = strokePx
        val usableW = (w - padX * 2f).coerceAtLeast(8f)
        val centerY = h / 2f
        val safeProgress = progress.coerceIn(0f, 1f)
        val activeEndX = padX + usableW * safeProgress

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = trackArgb
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
        }
        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activeArgb
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = activeArgb
            style = Paint.Style.FILL
        }

        // 未播放轨道（从进度端点留出小间隙到右端）
        val gapPx = if (safeProgress > 0.01f && safeProgress < 0.99f) 4f * density else 0f
        val trackStartX = (activeEndX + gapPx).coerceAtMost(w - padX)
        if (trackStartX < w - padX) {
            canvas.drawLine(trackStartX, centerY, w - padX, centerY, trackPaint)
        }

        // 已播放进度：播放中且进度在 3%..97% 时绘制 M3E 正弦波浪线
        if (safeProgress > 0.005f) {
            if (isPlaying && safeProgress in 0.03f..0.97f) {
                val amp = (h * 0.26f).coerceAtMost(3.5f * density)
                val wavelength = 22f * density
                val path = Path()
                val step = 2f
                var x = padX
                var first = true
                while (x <= activeEndX) {
                    val dist = x - padX
                    // 两端渐隐避免端点跳变
                    val edgeFade = ((dist / (8f * density)).coerceIn(0f, 1f)) *
                        (((activeEndX - x) / (6f * density)).coerceIn(0f, 1f))
                    val y = centerY + sin((dist / wavelength) * 2.0 * PI).toFloat() * amp * edgeFade
                    if (first) {
                        path.moveTo(x, y)
                        first = false
                    } else {
                        path.lineTo(x, y)
                    }
                    x += step
                }
                path.lineTo(activeEndX, centerY)
                canvas.drawPath(path, activePaint)
            } else {
                canvas.drawLine(padX, centerY, activeEndX, centerY, activePaint)
            }
        }

        // M3E 轨道末端终止圆点（Stop indicator）
        if (safeProgress < 0.99f) {
            canvas.drawCircle(w - padX, centerY, strokePx * 0.55f, dotPaint)
        }
        return bitmap
    }
}
