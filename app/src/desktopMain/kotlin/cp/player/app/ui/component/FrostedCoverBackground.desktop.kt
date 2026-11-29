package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader

internal actual fun frostedCoverBitmap(width: Int, height: Int, pixels: IntArray): ImageBitmap {
    val bytes = ByteArray(pixels.size * 4)
    for (i in pixels.indices) {
        val color = pixels[i]
        val alpha = color ushr 24
        bytes[i * 4] = premultiply(color ushr 16 and 255, alpha)
        bytes[i * 4 + 1] = premultiply(color ushr 8 and 255, alpha)
        bytes[i * 4 + 2] = premultiply(color and 255, alpha)
        bytes[i * 4 + 3] = alpha.toByte()
    }
    return Image.makeRaster(
        ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL),
        bytes,
        width * 4,
    ).use { it.toComposeImageBitmap() }
}

private fun premultiply(channel: Int, alpha: Int): Byte = ((channel * alpha + 127) / 255).toByte()

private val frostedCoverEffect by lazy {
    runCatching { RuntimeEffect.makeForShader(FrostedCoverWarpSource) }.getOrNull()
}

@Composable
internal actual fun rememberFrostedCoverWarp(): FrostedCoverWarp? {
    val effect = frostedCoverEffect ?: return null
    val builder = remember(effect) { RuntimeShaderBuilder(effect) }
    val paint = remember { Paint().apply { isDither = true } }
    val textures = remember(effect) { LinkedHashMap<ImageBitmap, Shader>(2) }
    DisposableEffect(builder, paint) {
        onDispose {
            paint.close()
            builder.close()
            textures.values.forEach { it.close() }
        }
    }
    return remember(builder, paint) {
        FrostedCoverWarp { frame, phase, alpha ->
            val extent = frostedCoverSamplingExtent(size, frame)
            val texture = textures.getOrPut(frame.bitmap) {
                if (textures.size >= 2) textures.remove(textures.keys.first())?.close()
                frame.bitmap.asSkiaBitmap().makeShader(
                    FilterTileMode.CLAMP,
                    FilterTileMode.CLAMP,
                    SamplingMode.LINEAR,
                )
            }
            builder.child("uCover", texture)
            builder.uniform("uViewport", size.width, size.height)
            builder.uniform("uTextureSize", frame.bitmap.width.toFloat(), frame.bitmap.height.toFloat())
            builder.uniform("uExtent", extent.width, extent.height)
            builder.uniform("uPhase", phase)
            drawIntoCanvas { canvas ->
                builder.makeShader().use { shader ->
                    paint.shader = shader
                    paint.setAlphaf(alpha)
                    try {
                        canvas.skiaCanvas.drawRect(Rect.makeWH(size.width, size.height), paint)
                    } finally {
                        paint.shader = null
                    }
                }
            }
        }
    }
}
