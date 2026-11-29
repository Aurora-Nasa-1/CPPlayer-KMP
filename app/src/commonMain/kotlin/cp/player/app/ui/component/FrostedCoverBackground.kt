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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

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
        // Finish the visible blend before starting the newest requested one. Intermediate
        // requests are conflated, so skipping songs never snaps to a partly hidden cover.
        snapshotFlow { target }.collect { next ->
            if (displayed?.bitmap === next?.bitmap && mix.value == 0f) return@collect
            if (incoming !== next) {
                // On resume, finish the interrupted blend even if another cover has loaded.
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

    val targetFps by AppModel.fluidBackgroundFpsFlow.collectAsState()
    val time = rememberFluidTime(
        fpsConfig = rememberFluidFpsConfig(targetFps),
        paused = paused,
        speed = 0.15f, // Apple Music 几乎不动
        velocity = rememberFluidVelocity(playing ?: rememberPlaybackIsPlaying()),
    )
    val warp = rememberFrostedCoverWarp()
    val dark = LocalIsDarkTheme.current
    val pureBlack by AppModel.pureBlackFlow.collectAsState()
    val darkOverlay = if (dark) AppModel.fluidBackgroundDarkOverlayFlow.collectAsState() else null
    val neutral = if (dark) Color.Black else MaterialTheme.colorScheme.surface
    val dither = remember { createAppleMusicDither() }

    return drawWithCache {
        // Apple Music 风格：几乎没有遮罩，让色彩充分展现
        val topScrim = Brush.verticalGradient(
            0f to neutral.copy(alpha = 0.12f),
            0.20f to Color.Transparent,
        )
        val bottomScrim = Brush.verticalGradient(
            0.75f to Color.Transparent,
            1f to neutral.copy(alpha = 0.18f),
        )

        onDrawBehind {
            if (size.isEmpty()) return@onDrawBehind
            val from = displayed
            val to = incoming
            val fraction = mix.value
            val phase = time.floatValue * FrostedCoverRadiansPerSecond

            // 1. 绘制极度模糊的封面背景
            if (from == null || (to == null && fraction > 0f)) drawRect(fallback)
            if (from != null && fraction < 1f) {
                drawFrostedCover(warp, from, phase, if (to == null) 1f - fraction else 1f)
            }
            if (to != null && fraction > 0f) drawFrostedCover(warp, to, phase, fraction)

            val coverage = when {
                from == null -> if (to == null) 0f else fraction
                to == null -> 1f - fraction
                else -> 1f
            }

            // 2. Apple Music 风格：极轻的覆盖层，只是稍微降低亮度
            if (coverage > 0f) {
                val veil = if (dark) {
                    when {
                        pureBlack -> 0.25f // 纯黑模式也要轻
                        darkOverlay?.value == true -> 0.18f
                        else -> 0.12f // 默认几乎透明
                    }
                } else 0.20f
                drawRect(neutral, alpha = veil * coverage)
            }

            // 3. 极轻的渐变遮罩，只保护控件区域
            if (coverage > 0f) {
                drawRect(topScrim, alpha = coverage)
                drawRect(bottomScrim, alpha = coverage)
            }

            // 4. 细腻的噪点
            drawRect(dither)
        }
    }
}

private fun createAppleMusicDither(): Brush {
    // Apple Music 风格：更细腻的噪点，使用更小的强度和更高的密度
    val random = Random(0xABCD)
    val side = 256 // 更大的纹理尺寸，提供更细腻的噪点
    val pixels = IntArray(side * side) { i ->
        // 使用更细腻的随机分布
        val noise = random.nextFloat()
        val alpha = when {
            noise < 0.33f -> 1
            noise < 0.67f -> 2
            else -> 3
        }
        // 50/50 黑白分布
        (alpha shl 24) or (if (random.nextBoolean()) 0x00ffffff else 0)
    }
    return ShaderBrush(ImageShader(frostedCoverBitmap(side, side, pixels), TileMode.Repeated, TileMode.Repeated))
}

internal class FrostedCoverFrame(val bitmap: ImageBitmap)

internal fun interface FrostedCoverWarp {
    fun DrawScope.draw(frame: FrostedCoverFrame, phase: Float, alpha: Float)
}

@Composable
internal expect fun rememberFrostedCoverWarp(): FrostedCoverWarp?

internal expect fun frostedCoverBitmap(width: Int, height: Int, pixels: IntArray): ImageBitmap

// Apple Music：显示尽可能多的封面内容
internal fun frostedCoverSamplingExtent(viewport: Size, frame: FrostedCoverFrame): Size {
    val ratio = (viewport.width / viewport.height) / (frame.bitmap.width.toFloat() / frame.bitmap.height)
    return Size(
        0.90f * (0.70f + 0.30f * ratio.coerceAtMost(1f)),
        0.90f * (0.70f + 0.30f * (1f / ratio).coerceAtMost(1f)),
    )
}

private fun DrawScope.drawFrostedCover(
    warp: FrostedCoverWarp?,
    frame: FrostedCoverFrame,
    phase: Float,
    alpha: Float,
) {
    if (warp != null) {
        with(warp) { draw(frame, phase, alpha) }
        return
    }

    val extent = frostedCoverSamplingExtent(size, frame)
    val width = size.width / extent.width
    val height = size.height / extent.height
    clipRect {
        // Apple Music：几乎静止，只有极微的缩放呼吸
        val breathScale = 1f + 0.008f * sin(phase * 0.5f)
        val scaledWidth = width * breathScale
        val scaledHeight = height * breathScale
        drawImage(
            frame.bitmap,
            dstOffset = IntOffset(
                ((size.width - scaledWidth) * 0.5f).roundToInt(),
                ((size.height - scaledHeight) * 0.5f).roundToInt(),
            ),
            dstSize = IntSize(scaledWidth.roundToInt(), scaledHeight.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.High, // Apple Music 使用高质量过滤
        )
    }
}

// Apple Music 风格：几乎静止，只有极微的呼吸感
internal const val FrostedCoverWarpSource = """
    uniform shader uCover;
    uniform float2 uViewport;
    uniform float2 uTextureSize;
    uniform float2 uExtent;
    uniform float uPhase;
    half4 main(float2 fragCoord) {
        float2 p = fragCoord / uViewport;
        // 极微的缩放呼吸，模仿 Apple Music 的细微变化
        float scale = 1.0 + 0.008 * sin(uPhase * 0.5);
        float2 uv = 0.5 + (p - 0.5) * uExtent * scale;
        return uCover.eval(uv * uTextureSize);
    }
"""

private const val FrostedCoverFadeMillis = 800 // Apple Music 的快速过渡
private val FrostedCoverRadiansPerSecond = (2 * PI / 40).toFloat() // 极慢的周期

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

/** Apple Music 风格：极强的模糊 + 饱和度和亮度提升 */
private fun blurFrostedCover(source: ImageBitmap): ImageBitmap {
    val srcWidth = source.width
    val srcHeight = source.height
    // Apple Music 使用非常小的尺寸来获得极强的模糊效果
    val scale = minOf(1f, 64f / maxOf(srcWidth, srcHeight))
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

        // 提升饱和度和亮度 - Apple Music 的关键特征
        fun saturateAndBrighten(channel: Int, avg: Int): Int {
            // 饱和度：增强与平均值的差异
            val satDiff = channel - avg
            val saturated = channel + satDiff * 0.5f
            // 亮度：整体提升
            val brightened = saturated * 1.15f
            return brightened.toInt().coerceIn(0, 255)
        }

        val avg = (r + g + b) / 3
        val sr = saturateAndBrighten(r, avg)
        val sg = saturateAndBrighten(g, avg)
        val sb = saturateAndBrighten(b, avg)

        fun opaque(channel: Int) = (channel * a + 112 * (255 - a) + 127) / 255
        (0xff shl 24) or (opaque(sr) shl 16) or (opaque(sg) shl 8) or opaque(sb)
    }
    val scratch = IntArray(pixels.size)
    // 超大模糊半径 - Apple Music 的模糊非常强
    val radius = (minOf(width, height) * 0.35f).roundToInt().coerceAtLeast(1)
    // 5 次迭代产生极强的模糊
    repeat(5) {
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
