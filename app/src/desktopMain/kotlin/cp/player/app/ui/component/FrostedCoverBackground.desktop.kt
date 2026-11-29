package cp.player.app.ui.component

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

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
