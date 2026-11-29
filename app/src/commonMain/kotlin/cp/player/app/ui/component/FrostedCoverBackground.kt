package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cp.player.app.AppModel
import cp.player.app.ui.theme.CoverSampleSizePx
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.loadCoverBitmap
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.canonicalCoverBaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Apple Music 风格的毛玻璃封面背景：模糊封面图并叠加遮罩。
 */
@Composable
internal fun Modifier.cpFrostedCoverBackground(
    coverUrl: String?,
    fallback: Brush,
    pauseShaderAnimation: Boolean,
    playing: Boolean?,
): Modifier {
    val url = coverUrl?.takeIf { it.isNotBlank() }
    var target by remember { mutableStateOf<FrostedCoverFrame?>(null) }
    var displayed by remember { mutableStateOf<FrostedCoverFrame?>(null) }
    var incoming by remember { mutableStateOf<FrostedCoverFrame?>(null) }
    val mix = remember { Animatable(0f) }
    val paused = pauseShaderAnimation || DesktopShell.isWindowHidden

    LaunchedEffect(url) {
        val bitmap = url?.let { FrostedCoverCache.load(it) }
        currentCoroutineContext().ensureActive()
        target = bitmap?.let(::FrostedCoverFrame)
    }

    LaunchedEffect(paused) {
        if (paused) return@LaunchedEffect
        snapshotFlow { target }.collect { next ->
            if (displayed?.bitmap === next?.bitmap && mix.value == 0f) return@collect
            if (incoming !== next) {
                if (mix.value > 0f) {
                    mix.animateTo(1f, tween(FrostedCoverFadeMillis))
                    displayed = incoming
                }
                mix.snapTo(0f)
                incoming = next
            }
            if (displayed?.bitmap === next?.bitmap) {
                mix.snapTo(0f)
                return@collect
            }
            mix.animateTo(1f, tween(FrostedCoverFadeMillis))
            displayed = next
            mix.snapTo(0f)
        }
    }

    val dark = LocalIsDarkTheme.current
    val pureBlack by AppModel.pureBlackFlow.collectAsState()
    val darkOverlay = if (dark) AppModel.fluidBackgroundDarkOverlayFlow.collectAsState() else null
    val neutral = if (dark) Color.Black else MaterialTheme.colorScheme.surface
    val dither = remember { createAppleMusicDither() }

    return drawWithCache {
        // Apple Music 风格的遮罩
        val topScrim = Brush.verticalGradient(
            0f to neutral.copy(alpha = 0.15f),
            0.20f to Color.Transparent,
        )
        val bottomScrim = Brush.verticalGradient(
            0.75f to Color.Transparent,
            1f to neutral.copy(alpha = 0.20f),
        )

        onDrawBehind {
            if (size.isEmpty()) return@onDrawBehind
            val from = displayed
            val to = incoming
            val fraction = mix.value

            // 1. 绘制模糊的封面背景
            if (from == null || (to == null && fraction > 0f)) drawRect(fallback)
            if (from != null && fraction < 1f) {
                drawFrostedCover(from, if (to == null) 1f - fraction else 1f)
            }
            if (to != null && fraction > 0f) drawFrostedCover(to, fraction)

            val coverage = when {
                from == null -> if (to == null) 0f else fraction
                to == null -> 1f - fraction
                else -> 1f
            }

            // 2. Apple Music 风格的覆盖层
            if (coverage > 0f) {
                val veil = if (dark) {
                    when {
                        pureBlack -> 0.30f
                        darkOverlay?.value == true -> 0.22f
                        else -> 0.15f
                    }
                } else 0.25f
                drawRect(neutral, alpha = veil * coverage)
            }

            // 3. 渐变遮罩
            if (coverage > 0f) {
                drawRect(topScrim, alpha = coverage)
                drawRect(bottomScrim, alpha = coverage)
            }

            // 4. 细腻的噪点
            drawRect(dither)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFrostedCover(
    frame: FrostedCoverFrame,
    alpha: Float,
) {
    // 保持封面比例，居中裁剪填充
    val bitmapRatio = frame.bitmap.width.toFloat() / frame.bitmap.height
    val viewportRatio = size.width / size.height

    val (width, height) = if (bitmapRatio > viewportRatio) {
        // 封面更宽，按高度适配
        val h = size.height
        val w = h * bitmapRatio
        w to h
    } else {
        // 封面更高，按宽度适配
        val w = size.width
        val h = w / bitmapRatio
        w to h
    }

    clipRect {
        drawImage(
            frame.bitmap,
            dstOffset = IntOffset(
                ((size.width - width) * 0.5f).roundToInt(),
                ((size.height - height) * 0.5f).roundToInt(),
            ),
            dstSize = IntSize(width.roundToInt(), height.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.High,
        )
    }
}

private fun createAppleMusicDither(): Brush {
    val random = Random(0xABCD)
    val side = 256
    val pixels = IntArray(side * side) { i ->
        val noise = random.nextFloat()
        val alpha = when {
            noise < 0.33f -> 1
            noise < 0.67f -> 2
            else -> 3
        }
        (alpha shl 24) or (if (random.nextBoolean()) 0x00ffffff else 0)
    }
    return ShaderBrush(ImageShader(frostedCoverBitmap(side, side, pixels), TileMode.Repeated, TileMode.Repeated))
}

internal class FrostedCoverFrame(val bitmap: ImageBitmap)

internal expect fun frostedCoverBitmap(width: Int, height: Int, pixels: IntArray): ImageBitmap

private const val FrostedCoverFadeMillis = 800

private object FrostedCoverCache {
    private const val MaxEntries = 16
    private val lock = Mutex()
    private val covers = LinkedHashMap<String, ImageBitmap>()

    suspend fun load(url: String): ImageBitmap? {
        val key = canonicalCoverBaseUrl(url)
        lock.withLock {
            covers.remove(key)?.let {
                covers[key] = it
                return it
            }
        }

        val source = loadCoverBitmap(url, CoverSampleSizePx) ?: return null
        val blurred = withContext(Dispatchers.Default) { blurFrostedCover(source) }
        return lock.withLock {
            covers[key] ?: blurred.also {
                covers[key] = it
                if (covers.size > MaxEntries) covers.remove(covers.keys.first())
            }
        }
    }
}

/** Apple Music 风格：中等强度模糊 + 适度饱和度提升 */
private fun blurFrostedCover(source: ImageBitmap): ImageBitmap {
    val srcWidth = source.width
    val srcHeight = source.height
    // 保持适中的分辨率，既模糊又保留色彩分布
    val scale = minOf(1f, 120f / maxOf(srcWidth, srcHeight))
    val width = (srcWidth * scale).roundToInt().coerceAtLeast(1)
    val height = (srcHeight * scale).roundToInt().coerceAtLeast(1)
    val src = IntArray(srcWidth * srcHeight)
    source.readPixels(src)
    val pixels = IntArray(width * height) { i ->
        val x = (i % width) * srcWidth / width
        val y = (i / width) * srcHeight / height
        val argb = src[y * srcWidth + x]
        val a = argb ushr 24
        val r = argb ushr 16 and 255
        val g = argb ushr 8 and 255
        val b = argb and 255

        // 适度提升饱和度和亮度
        fun enhance(channel: Int, avg: Int): Int {
            val satDiff = channel - avg
            val saturated = channel + satDiff * 0.4f
            val brightened = saturated * 1.1f
            return brightened.toInt().coerceIn(0, 255)
        }

        val avg = (r + g + b) / 3
        val sr = enhance(r, avg)
        val sg = enhance(g, avg)
        val sb = enhance(b, avg)

        fun opaque(channel: Int) = (channel * a + 112 * (255 - a) + 127) / 255
        (0xff shl 24) or (opaque(sr) shl 16) or (opaque(sg) shl 8) or opaque(sb)
    }
    val scratch = IntArray(pixels.size)
    // 适中的模糊强度
    val radius = (minOf(width, height) * 0.18f).roundToInt().coerceAtLeast(1)
    repeat(3) {
        blurCoverLines(pixels, scratch, width, height, 1, width, radius)
        blurCoverLines(scratch, pixels, height, width, width, 1, radius)
    }
    return frostedCoverBitmap(width, height, pixels)
}

private fun blurCoverLines(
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
            target[start + i * step] = (0xff shl 24) or (((r + radius) / window) shl 16) or
                (((g + radius) / window) shl 8) or ((b + radius) / window)
            val add = at(i + radius + 1)
            val remove = at(i - radius)
            r += (add ushr 16 and 255) - (remove ushr 16 and 255)
            g += (add ushr 8 and 255) - (remove ushr 8 and 255)
            b += (add and 255) - (remove and 255)
        }
    }
}
