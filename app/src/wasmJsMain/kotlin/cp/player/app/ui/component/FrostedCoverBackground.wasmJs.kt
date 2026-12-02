package cp.player.app.ui.component

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

internal actual fun frostedCoverBitmap(width: Int, height: Int, pixels: IntArray): ImageBitmap {
    val bytes = ByteArray(pixels.size * 4)
    for (i in pixels.indices) {
        val argb = pixels[i]
        val alpha = argb ushr 24
        bytes[i * 4] = premultiply(argb ushr 16 and 255, alpha)
        bytes[i * 4 + 1] = premultiply(argb ushr 8 and 255, alpha)
        bytes[i * 4 + 2] = premultiply(argb and 255, alpha)
        bytes[i * 4 + 3] = alpha.toByte()
    }
    val image = Image.makeRaster(
        ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL),
        bytes,
        width * 4,
    )
    return try {
        image.toComposeImageBitmap()
    } finally {
        image.close()
    }
}

private fun premultiply(channel: Int, alpha: Int): Byte =
    ((channel * alpha + 127) / 255).toByte()
