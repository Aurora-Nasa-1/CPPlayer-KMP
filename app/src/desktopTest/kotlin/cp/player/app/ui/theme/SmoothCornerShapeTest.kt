package cp.player.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStringsEn
import cp.player.app.i18n.CpStringsZh
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SmoothCornerShapeTest {

    private val density = Density(1f)

    @Test
    fun `zero corners return Rectangle outline`() {
        val shape = SmoothCornerShape(0.dp)
        val outline = shape.createOutline(Size(100f, 100f), LayoutDirection.Ltr, density)
        assertIs<Outline.Rectangle>(outline)
    }

    @Test
    fun `full circle or pill corners relax to Rounded outline`() {
        val circle = SmoothCornerShape(50.dp).createOutline(Size(100f, 100f), LayoutDirection.Ltr, density)
        assertIs<Outline.Rounded>(circle)

        val pill = SmoothCornerShape(32.dp).createOutline(Size(240f, 64f), LayoutDirection.Ltr, density)
        assertIs<Outline.Rounded>(pill)

        val unsmoothed = SmoothCornerShape(28.dp, smoothness = 2f)
            .createOutline(Size(320f, 320f), LayoutDirection.Ltr, density)
        assertIs<Outline.Rounded>(unsmoothed)
    }

    @Test
    fun `card and cover corners return Generic squircle outline with exact bounds`() {
        val outline = SmoothCornerShape(28.dp).createOutline(Size(320f, 320f), LayoutDirection.Ltr, density)
        val generic = assertIs<Outline.Generic>(outline)
        val bounds = generic.path.getBounds()
        assertEquals(0f, bounds.left, 0.5f)
        assertEquals(0f, bounds.top, 0.5f)
        assertEquals(320f, bounds.right, 0.5f)
        assertEquals(320f, bounds.bottom, 0.5f)
    }

    @Test
    fun `asymmetric sheet corners mirror correctly under RTL`() {
        val shape = SmoothCornerShape(topStart = 28.dp, topEnd = 4.dp, bottomEnd = 0.dp, bottomStart = 0.dp)
        val ltr = assertIs<Outline.Generic>(shape.createOutline(Size(200f, 120f), LayoutDirection.Ltr, density))
        val rtl = assertIs<Outline.Generic>(shape.createOutline(Size(200f, 120f), LayoutDirection.Rtl, density))
        assertEquals(ltr.path.getBounds().width, rtl.path.getBounds().width, 0.5f)
        assertEquals(ltr.path.getBounds().height, rtl.path.getBounds().height, 0.5f)
    }

    @Test
    fun `asymmetric mini player corners stay within exact bounds`() {
        val shape = SmoothCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
        val generic = assertIs<Outline.Generic>(shape.createOutline(Size(360f, 64f), LayoutDirection.Ltr, density))
        val bounds = generic.path.getBounds()
        assertEquals(0f, bounds.left, 0.5f)
        assertEquals(0f, bounds.top, 0.5f)
        assertEquals(360f, bounds.right, 0.5f)
        assertEquals(64f, bounds.bottom, 0.5f)
    }

    @Test
    fun `smooth corner apex and cut area match standard RoundedCornerShape`() {
        val sizePx = 160
        val radius = 28.dp

        fun renderCornerStats(shape: androidx.compose.ui.graphics.Shape): Pair<Int, Int> {
            val scene = ImageComposeScene(width = sizePx, height = sizePx, density = density) {
                Box(
                    Modifier
                        .size(sizePx.dp)
                        .background(Color.Black)
                        .clip(shape)
                        .background(Color.White),
                )
            }
            try {
                val bitmap = scene.render().use { it.toComposeImageBitmap() }
                val pixels = IntArray(sizePx * sizePx)
                bitmap.readPixels(pixels)
                // Count cut-off (dark) pixels in top-left quadrant and first lit diagonal pixel.
                var cutPixels = 0
                for (y in 0 until sizePx / 2) {
                    for (x in 0 until sizePx / 2) {
                        val red = (pixels[y * sizePx + x] shr 16) and 0xFF
                        if (red < 128) cutPixels++
                    }
                }
                var firstDiagonal = -1
                for (i in 0 until sizePx / 2) {
                    val red = (pixels[i * sizePx + i] shr 16) and 0xFF
                    if (red >= 128) {
                        firstDiagonal = i
                        break
                    }
                }
                return firstDiagonal to cutPixels
            } finally {
                scene.close()
            }
        }

        val (stdApex, stdCut) = renderCornerStats(RoundedCornerShape(radius))
        val (smoothApex, smoothCut) = renderCornerStats(SmoothCornerShape(radius))

        assertTrue(stdApex > 0 && stdCut > 0)
        // 45-degree apex must match standard rounded corner within 1px.
        assertTrue(
            abs(smoothApex - stdApex) <= 1,
            "Smooth corner apex ($smoothApex) should match standard ($stdApex)",
        )
        // Corner cut area should be very close to standard (Figma s=0.6 is ~104.4%, not old ~34%).
        val areaRatio = smoothCut.toDouble() / stdCut.toDouble()
        assertTrue(
            areaRatio in 0.95..1.12,
            "Smooth corner cut area ratio ($areaRatio) should closely match standard RoundedCornerShape",
        )
    }

    @Test
    fun `smooth corner contour is symmetric across axes and diagonals`() {
        val sizePx = 160
        val scene = ImageComposeScene(width = sizePx, height = sizePx, density = density) {
            Box(
                Modifier
                    .size(sizePx.dp)
                    .background(Color.Black)
                    .clip(SmoothCornerShape(28.dp))
                    .background(Color.White),
            )
        }
        try {
            val bitmap = scene.render().use { it.toComposeImageBitmap() }
            val pixels = IntArray(sizePx * sizePx)
            bitmap.readPixels(pixels)

            fun luminance(x: Int, y: Int): Int = (pixels[y * sizePx + x] shr 16) and 0xFF

            var maxDiagDiff = 0
            var maxHFlipDiff = 0
            var maxVFlipDiff = 0
            for (y in 0 until sizePx) {
                for (x in 0 until sizePx) {
                    val v = luminance(x, y)
                    val dDiff = abs(v - luminance(y, x))
                    val hDiff = abs(v - luminance(sizePx - 1 - x, y))
                    val vDiff = abs(v - luminance(x, sizePx - 1 - y))
                    if (dDiff > maxDiagDiff) maxDiagDiff = dDiff
                    if (hDiff > maxHFlipDiff) maxHFlipDiff = hDiff
                    if (vDiff > maxVFlipDiff) maxVFlipDiff = vDiff
                }
            }
            // Broken P5 control point shifted the outgoing Bézier off-edge by ~3px, causing huge asymmetry.
            assertTrue(maxDiagDiff <= 2, "Expected diagonal symmetry, max diff was $maxDiagDiff")
            assertTrue(maxHFlipDiff <= 2, "Expected horizontal symmetry, max diff was $maxHFlipDiff")
            assertTrue(maxVFlipDiff <= 2, "Expected vertical symmetry, max diff was $maxVFlipDiff")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `full smoothing handles zero circular sweep angle within bounds`() {
        val shape = SmoothCornerShape(28.dp, smoothness = 6f)
        val generic = assertIs<Outline.Generic>(shape.createOutline(Size(200f, 200f), LayoutDirection.Ltr, density))
        val bounds = generic.path.getBounds()
        assertEquals(0f, bounds.left, 0.5f)
        assertEquals(0f, bounds.top, 0.5f)
        assertEquals(200f, bounds.right, 0.5f)
        assertEquals(200f, bounds.bottom, 0.5f)
    }

    @Test
    fun `copy and equality preserve smoothness`() {
        val base = SmoothCornerShape(20.dp, smoothness = 3.5f)
        val copied = base.copy()
        assertEquals(base, copied)
        assertEquals(base.hashCode(), copied.hashCode())
        assertNotEquals(base, SmoothCornerShape(20.dp, smoothness = 4f))
    }

    @Test
    fun `smoothCorners preference toggles and updates state flow`() {
        val original = AppModel.smoothCorners()
        try {
            AppModel.setSmoothCorners(false)
            assertFalse(AppModel.smoothCorners())
            assertFalse(AppModel.smoothCornersFlow.value)

            AppModel.setSmoothCorners(true)
            assertTrue(AppModel.smoothCorners())
            assertTrue(AppModel.smoothCornersFlow.value)
        } finally {
            AppModel.setSmoothCorners(original)
        }
    }

    @Test
    fun `i18n strings for smoothCorners are non-blank`() {
        assertTrue(CpStringsZh.appearance.smoothCorners.isNotBlank())
        assertTrue(CpStringsZh.appearance.smoothCornersNote.isNotBlank())
        assertTrue(CpStringsEn.appearance.smoothCorners.isNotBlank())
        assertTrue(CpStringsEn.appearance.smoothCornersNote.isNotBlank())
    }

    @Test
    fun `CpTheme switches shapes and CompositionLocal with smoothCorners flag`() {
        for (enabled in listOf(true, false)) {
            var observedLocal: Boolean? = null
            var isSmoothExtraLarge: Boolean? = null
            val scene = ImageComposeScene(width = 64, height = 64, density = density) {
                CpTheme(smoothCorners = enabled) {
                    observedLocal = LocalSmoothCornersEnabled.current
                    isSmoothExtraLarge = MaterialTheme.shapes.extraLarge is SmoothCornerShape
                    Box(Modifier.size(64.dp))
                }
            }
            try {
                scene.render()
                assertEquals(enabled, observedLocal)
                assertEquals(enabled, isSmoothExtraLarge)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun `CpTheme disables smooth corners by default`() {
        var observedLocal: Boolean? = null
        var isSmoothExtraLarge: Boolean? = null
        val scene = ImageComposeScene(width = 64, height = 64, density = density) {
            CpTheme {
                observedLocal = LocalSmoothCornersEnabled.current
                isSmoothExtraLarge = MaterialTheme.shapes.extraLarge is SmoothCornerShape
                Box(Modifier.size(64.dp))
            }
        }
        try {
            scene.render()
            assertEquals(false, observedLocal)
            assertEquals(false, isSmoothExtraLarge)
        } finally {
            scene.close()
        }
    }
}
