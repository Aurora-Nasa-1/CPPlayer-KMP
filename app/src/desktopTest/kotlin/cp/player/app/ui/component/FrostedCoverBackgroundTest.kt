package cp.player.app.ui.component

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * Frosted Cover 背景回归测试：封面作为色彩来源，不直接展示模糊原图。
 */
class FrostedCoverBackgroundTest {

    @Test
    fun `left-right split cover maps to matching left-right ambient field`() {
        val bitmap = gridImage(
            listOf(
                listOf(0xFF9B2226.toInt(), 0xFF9B2226.toInt(), 0xFF9B2226.toInt()),
                listOf(0xFF6A2D70.toInt(), 0xFF6A2D70.toInt(), 0xFF6A2D70.toInt()),
                listOf(0xFF2A6F97.toInt(), 0xFF2A6F97.toInt(), 0xFF2A6F97.toInt()),
            ),
        )

        val frame = buildFrostedCoverFrame(bitmap, dark = true)
        assertNotNull(frame)

        val topLeft = readBitmap(frame.bitmap, 0, 0)
        val bottomRight = readBitmap(frame.bitmap, 1, 1)
        val leftHue = hueOf(topLeft)
        val rightHue = hueOf(bottomRight)
        val sourceLeftHue = hueOf(0xFF9B2226.toInt())
        val sourceRightHue = hueOf(0xFF2A6F97.toInt())

        assertTrue(
            hueDistance(leftHue, sourceLeftHue) < hueDistance(rightHue, sourceLeftHue),
            "左上背景色相应更接近封面左侧",
        )
        assertTrue(
            hueDistance(rightHue, sourceRightHue) < hueDistance(leftHue, sourceRightHue),
            "右下背景色相应更接近封面右侧",
        )
    }

    @Test
    fun `dark ambient colors stay dim and moderate`() {
        val bitmap = gridImage(
            listOf(
                listOf(0xFFFFD700.toInt(), 0xFFFFD700.toInt(), 0xFFFFD700.toInt()),
                listOf(0xFFFFD700.toInt(), 0xFFFFD700.toInt(), 0xFFFFD700.toInt()),
                listOf(0xFF2A6F97.toInt(), 0xFF2A6F97.toInt(), 0xFF2A6F97.toInt()),
            ),
        )

        val frame = buildFrostedCoverFrame(bitmap, dark = true)
        assertNotNull(frame)
        val field = IntArray(4) { i ->
            readBitmap(frame.bitmap, i % 2, i / 2)
        }
        for (argb in field) {
            val tone = toneOf(argb)
            val chroma = chromaOf(argb)
            assertTrue(tone in 12.0..52.0, "深色背景 tone 应压暗，实际 $tone")
            assertTrue(chroma in 0.0..58.0, "深色背景 chroma 应收敛，实际 $chroma")
        }
    }

    @Test
    fun `greyscale cover does not introduce fake colour`() {
        val bitmap = gridImage(
            listOf(
                listOf(0xFF101010.toInt(), 0xFF404040.toInt(), 0xFF707070.toInt()),
                listOf(0xFF202020.toInt(), 0xFF505050.toInt(), 0xFF808080.toInt()),
                listOf(0xFF303030.toInt(), 0xFF606060.toInt(), 0xFF909090.toInt()),
            ),
        )

        val frame = buildFrostedCoverFrame(bitmap, dark = true)
        assertNotNull(frame)
        for (y in 0 until frame.bitmap.height) {
            for (x in 0 until frame.bitmap.width) {
                val argb = readBitmap(frame.bitmap, x, y)
                assertTrue(chromaOf(argb) < 6.0, "灰阶封面不应被注入彩色背景，实际 chroma=${chromaOf(argb)}")
            }
        }
    }

    private fun gridImage(rows: List<List<Int>>): ImageBitmap {
        val size = 96
        val argb = IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            rows[y * 3 / size][x * 3 / size]
        }
        val bitmap = Bitmap()
        bitmap.allocPixels(ImageInfo.makeN32(size, size, ColorAlphaType.OPAQUE))
        bitmap.installPixels(argb.asByteArray())
        return bitmap.asComposeImageBitmap()
    }

    private fun readBitmap(bitmap: ImageBitmap, x: Int, y: Int): Int {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        return pixels[y * bitmap.width + x]
    }

    private fun hueOf(argb: Int): Double = hueFromRgb(
        argb ushr 16 and 255,
        argb ushr 8 and 255,
        argb and 255,
    )

    private fun hueFromRgb(r: Int, g: Int, b: Int): Double {
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        if (max == min) return 0.0
        val span = max - min
        return when {
            max == r -> 60.0 * (((g - b).toDouble() / span).mod(6.0))
            max == g -> 60.0 * (((b - r).toDouble() / span) + 2.0)
            else -> 60.0 * (((r - g).toDouble() / span) + 4.0)
        }
    }

    private fun hueDistance(a: Double, b: Double): Double {
        val diff = (a - b).mod(360.0)
        return minOf(diff, 360.0 - diff)
    }

    private fun toneOf(argb: Int): Double {
        val color = androidx.compose.ui.graphics.Color(argb)
        return com.materialkolor.hct.Hct.fromInt(color.toArgb()).tone
    }

    private fun chromaOf(argb: Int): Double {
        val color = androidx.compose.ui.graphics.Color(argb)
        return com.materialkolor.hct.Hct.fromInt(color.toArgb()).chroma
    }
}

private fun IntArray.asByteArray(): ByteArray = ByteArray(size * 4) { byteIndex ->
    val color = this[byteIndex / 4]
    val shift = when (byteIndex % 4) {
        0 -> 16
        1 -> 8
        2 -> 0
        else -> 24
    }
    (color ushr shift and 255).toByte()
}
