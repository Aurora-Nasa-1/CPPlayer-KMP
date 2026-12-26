package cp.player.app.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStringsEn
import cp.player.app.i18n.CpStringsZh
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
}
