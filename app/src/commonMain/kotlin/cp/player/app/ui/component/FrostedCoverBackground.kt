package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.materialkolor.hct.Hct
import cp.player.app.AppModel
import cp.player.app.ui.theme.CoverSampleSizePx
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.loadCoverBitmap
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.canonicalCoverBaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Apple Music 风格封面氛围背景。
 *
 * 背景不直接展示模糊后的封面图：把封面降采样为 3×3 色彩网格，取四角
 * （各融入中心色）经 tone mapping 后映射为全屏双线性色场。封面提供色彩与
 * 空间关系，背景本身是重新渲染的柔和氛围。切歌时新色场带轻微缩放淡入，
 * 叠加缓慢呼吸缩放与细颗粒噪点，还原 AM 的「颜色在呼吸」质感。
 *
 * @param palette 未使用（保留签名兼容）；色场完全由封面派生。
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
    val breath = remember { Animatable(1f) }
    val paused = pauseShaderAnimation || DesktopShell.isWindowHidden
    val dark = LocalIsDarkTheme.current

    LaunchedEffect(url, dark) {
        val frame = url?.let { FrostedCoverCache.load(it, dark) }
        currentCoroutineContext().ensureActive()
        target = frame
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

    LaunchedEffect(paused) {
        if (paused) return@LaunchedEffect
        while (isActive) {
            breath.animateTo(
                FrostedCoverBreathMax,
                tween(FrostedCoverBreathHalfMillis, easing = FrostedCoverSineEasing),
            )
            breath.animateTo(
                1f,
                tween(FrostedCoverBreathHalfMillis, easing = FrostedCoverSineEasing),
            )
        }
    }

    val pureBlack by AppModel.pureBlackFlow.collectAsState()
    val darkOverlay = if (dark) AppModel.fluidBackgroundDarkOverlayFlow.collectAsState() else null
    val dither = remember { createAppleMusicDither() }
    val extraVeil = if (dark && pureBlack) FrostedCoverPureBlackVeil else 0f

    return drawBehind {
        if (size.isEmpty()) return@drawBehind
        val from = displayed
        val to = incoming
        val fraction = mix.value

        if (from == null || (to == null && fraction > 0f)) drawRect(fallback)
        if (from != null && fraction < 1f) {
            val alpha = if (to == null) 1f - fraction else 1f
            drawFrostedCover(from, alpha, breath.value)
            drawRect(from.tint, alpha = FrostedCoverTintAlpha * alpha)
        }
        if (to != null && fraction > 0f) {
            val zoom = 1f + FrostedCoverEntryZoom * (1f - fraction)
            drawFrostedCover(to, fraction, breath.value * zoom)
            drawRect(to.tint, alpha = FrostedCoverTintAlpha * fraction)
        }

        val coverage = when {
            from == null -> if (to == null) 0f else fraction
            to == null -> 1f - fraction
            else -> 1f
        }
        if (coverage > 0f && extraVeil > 0f) {
            drawRect(Color.Black, alpha = extraVeil * coverage)
        }
        drawRect(dither)
    }.fluidVignetteAndScrim(isDark = dark, darkOverlay = darkOverlay)
}

private fun DrawScope.drawFrostedCover(
    frame: FrostedCoverFrame,
    alpha: Float,
    scale: Float,
) {
    val bitmapRatio = frame.bitmap.width.toFloat() / frame.bitmap.height
    val viewportRatio = size.width / size.height

    val (width, height) = if (bitmapRatio > viewportRatio) {
        size.height * scale to size.height * scale * bitmapRatio
    } else {
        size.width * scale * bitmapRatio to size.width * scale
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
            filterQuality = FilterQuality.Medium,
        )
    }
}

private fun createAppleMusicDither(): Brush {
    val random = kotlin.random.Random(0xABCD)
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

internal class FrostedCoverFrame(val bitmap: ImageBitmap, val tint: Color)

internal expect fun frostedCoverBitmap(width: Int, height: Int, pixels: IntArray): ImageBitmap

private const val FrostedCoverFadeMillis = 800
private const val FrostedCoverBreathHalfMillis = 16_000
private const val FrostedCoverBreathMax = 1.05f
private const val FrostedCoverEntryZoom = 0.06f
private const val FrostedCoverTintAlpha = 0.16f
private const val FrostedCoverPureBlackVeil = 0.12f
private const val AmbientSizePx = 128
private const val AmbientBlurRatio = 0.35f
private const val AmbientBlurPasses = 3

private val FrostedCoverSineEasing = Easing { fraction ->
    (1f - cos(PI.toFloat() * fraction)) / 2f
}

private object FrostedCoverCache {
    private const val MaxEntries = 16
    private val lock = Mutex()
    private val covers = LinkedHashMap<String, FrostedCoverFrame>()

    suspend fun load(url: String, dark: Boolean): FrostedCoverFrame? {
        val key = "${canonicalCoverBaseUrl(url)}:$dark"
        lock.withLock {
            covers.remove(key)?.let {
                covers[key] = it
                return it
            }
        }

        val source = loadCoverBitmap(url, CoverSampleSizePx) ?: return null
        val frame = withContext(Dispatchers.Default) {
            buildFrostedCoverFrame(source, dark)
        } ?: return null
        return lock.withLock {
            covers[key] ?: frame.also {
                covers[key] = it
                if (covers.size > MaxEntries) covers.remove(covers.keys.first())
            }
        }
    }
}

/**
 * 从封面生成重度模糊的氛围位图：先降采样到 [AmbientSizePx]，再用强 box blur
 * 破坏所有可辨认内容但保留空间色彩分布，逐像素 tone mapping 后输出。
 */
internal fun buildFrostedCoverFrame(source: ImageBitmap, dark: Boolean): FrostedCoverFrame? {
    val srcWidth = source.width
    val srcHeight = source.height
    if (srcWidth <= 0 || srcHeight <= 0) return null
    val pixels = IntArray(srcWidth * srcHeight)
    source.readPixels(pixels)

    val scale = minOf(1f, AmbientSizePx.toFloat() / maxOf(srcWidth, srcHeight))
    val outWidth = (srcWidth * scale).roundToInt().coerceAtLeast(1)
    val outHeight = (srcHeight * scale).roundToInt().coerceAtLeast(1)
    val resized = IntArray(outWidth * outHeight) { i ->
        val x = (i % outWidth) * srcWidth / outWidth
        val y = (i / outWidth) * srcHeight / outHeight
        pixels[y * srcWidth + x]
    }

    // 三遍 box blur 近似高斯；半径取 minDim 的 0.35，足以摧毁内容但保留色相分布
    val radius = (minOf(outWidth, outHeight) * AmbientBlurRatio).roundToInt().coerceAtLeast(1)
    val scratch = IntArray(resized.size)
    repeat(AmbientBlurPasses) {
        blurAmbientLines(resized, scratch, outWidth, outHeight, 1, outWidth, radius)
        blurAmbientLines(scratch, resized, outHeight, outWidth, outWidth, 1, radius)
    }

    val mapped = IntArray(resized.size) { i -> mapFrostedAmbientColor(resized[i], dark, isTint = false) }
    var sr = 0; var sg = 0; var sb = 0
    for (c in mapped) {
        sr += c ushr 16 and 255
        sg += c ushr 8 and 255
        sb += c and 255
    }
    val tint = Color(
        mapFrostedAmbientColor(
            opaqueRgb(sr / mapped.size, sg / mapped.size, sb / mapped.size),
            dark, isTint = true,
        ),
    )
    return FrostedCoverFrame(frostedCoverBitmap(outWidth, outHeight, mapped), tint)
}

private fun blurAmbientLines(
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
        var r = 0; var g = 0; var b = 0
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

/**
 * 封面颜色 → 背景氛围色的 tone mapping。
 * 深色：压暗到 tone 18~42、温和降饱和，保留封面原始色彩性格；
 * 浅色：提亮到 tone 78~93、柔和化；黑白封面不注入假色。
 */
private fun mapFrostedAmbientColor(argb: Int, dark: Boolean, isTint: Boolean): Int {
    val hct = Hct.fromInt(argb)
    val mapped = when {
        isTint && hct.chroma < 4.0 -> {
            val tone = if (dark) 10.0 else 97.5
            Hct.from(hct.hue, 0.0, tone)
        }
        isTint && dark -> Hct.from(hct.hue, 12.0, 10.0)
        isTint -> Hct.from(hct.hue, 2.0, 97.5)
        dark -> Hct.from(
            hct.hue,
            (hct.chroma * 0.85).coerceIn(0.0, 45.0),
            (hct.tone * 0.55).coerceIn(18.0, 42.0),
        )
        else -> Hct.from(
            hct.hue,
            (hct.chroma * 0.5).coerceIn(0.0, 30.0),
            (hct.tone * 0.85 + 15.0).coerceIn(78.0, 93.0),
        )
    }
    return mapped.toInt()
}

private fun opaqueRgb(r: Int, g: Int, b: Int): Int =
    (0xff shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
