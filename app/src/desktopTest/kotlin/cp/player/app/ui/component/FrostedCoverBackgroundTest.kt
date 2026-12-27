package cp.player.app.ui.component

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Frosted Cover 背景回归测试：封面作为色彩来源，不直接展示模糊原图。
 */
class FrostedCoverBackgroundTest {

    // 独立运行的 JVM 测试没有 Compose 窗口，需在构造 Path 或 ImageBitmap 之前注册图形实现。
    @OptIn(InternalComposeUiApi::class)
    @BeforeTest
    fun registerGraphics() {
        registerSkikoComposeImplementation()
    }

    private val red = 0xFF9B2226.toInt()
    private val purple = 0xFF6A2D70.toInt()
    private val blue = 0xFF2A6F97.toInt()

    @Test
    fun `left-right split cover maps to matching left-right ambient field`() {
        val bitmap = gridImage(List(3) { listOf(red, purple, blue) })
        val output = assertNotNull(buildFrostedCoverFrame(bitmap, dark = true)).bitmap
        val field = output.pixels()
        assertTrue(output.width > 1)
        for (y in listOf(0, output.height / 2, output.height - 1)) {
            val start = y * output.width
            assertOrderedHues(field[start], field[start + output.width - 1])
        }
    }

    @Test
    fun `top-bottom split cover retains the vertical hue distribution`() {
        val bitmap = gridImage(listOf(red, purple, blue).map { color -> List(3) { color } })
        val output = assertNotNull(buildFrostedCoverFrame(bitmap, dark = true)).bitmap
        val field = output.pixels()
        assertTrue(output.height > 1)
        for (x in listOf(0, output.width / 2, output.width - 1)) {
            assertOrderedHues(field[x], field[(output.height - 1) * output.width + x])
        }
    }

    private fun assertOrderedHues(start: Int, end: Int) {
        val first = hueOf(start)
        val last = hueOf(end)
        val warm = hueOf(red)
        val cool = hueOf(blue)
        assertTrue(hueDistance(first, warm) < hueDistance(last, warm), "暖色应靠近起点，实际 $first° → $last°")
        assertTrue(hueDistance(last, cool) < hueDistance(first, cool), "冷色应靠近终点，实际 $first° → $last°")
        assertTrue(hueDistance(first, warm) < hueDistance(first, cool), "起点偏离暖色，实际 $first°")
        assertTrue(hueDistance(last, cool) < hueDistance(last, warm), "终点偏离冷色，实际 $last°")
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
        for (argb in frame.bitmap.pixels()) {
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
        for (argb in frame.bitmap.pixels()) {
            val chroma = chromaOf(argb)
            assertTrue(chroma < 6.0, "灰阶封面不应被注入彩色背景，实际 chroma=$chroma")
        }
    }

    private fun gridImage(rows: List<List<Int>>): ImageBitmap {
        // 由 Compose 绘制测试图，避免 Skia N32 的本地通道顺序与传入的 RGBA 字节不一致。
        val cell = 32f
        val bitmap = ImageBitmap(96, 96)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, argb ->
                paint.color = Color(argb)
                canvas.drawRect(x * cell, y * cell, (x + 1) * cell, (y + 1) * cell, paint)
            }
        }
        val pixels = bitmap.pixels()
        assertEquals(rows.first().first(), pixels.first())
        assertEquals(rows.last().last(), pixels.last())
        return bitmap
    }

    private fun ImageBitmap.pixels(): IntArray = IntArray(width * height).also { readPixels(it) }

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
        return com.materialkolor.hct.Hct.fromInt(argb).tone
    }

    private fun chromaOf(argb: Int): Double {
        return com.materialkolor.hct.Hct.fromInt(argb).chroma
    }
}
