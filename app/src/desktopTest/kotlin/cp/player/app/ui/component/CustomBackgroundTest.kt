package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.readPng
import cp.player.app.ui.theme.ColorSource
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.CustomBackgroundScope
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.extractSeedColor
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CustomBackgroundTest {

    @Test
    fun `scope flags combine and toggle independently`() {
        assertEquals(CustomBackgroundScope.BOTH, CustomBackgroundScope.fromFlags(player = true, ui = true))
        assertEquals(CustomBackgroundScope.PLAYER, CustomBackgroundScope.fromFlags(player = true, ui = false))
        assertEquals(CustomBackgroundScope.INTERFACE, CustomBackgroundScope.fromFlags(player = false, ui = true))
        assertEquals(CustomBackgroundScope.OFF, CustomBackgroundScope.fromFlags(player = false, ui = false))

        assertEquals(CustomBackgroundScope.INTERFACE, CustomBackgroundScope.BOTH.withPlayer(false))
        assertEquals(CustomBackgroundScope.PLAYER, CustomBackgroundScope.BOTH.withInterface(false))
        assertEquals(CustomBackgroundScope.BOTH, CustomBackgroundScope.DEFAULT)
        assertEquals(CustomBackgroundScope.DEFAULT, CustomBackgroundScope.fromPreference("UNKNOWN"))
    }

    @Test
    fun `target gating respects enabled switch, scope, and non-blank path`() {
        assertFalse(
            shouldEnableCustomBackgroundFor(
                enabled = false,
                scope = CustomBackgroundScope.BOTH,
                imagePath = "/tmp/bg.png",
                target = CustomBackgroundTarget.PLAYER,
            ),
        )
        assertFalse(
            shouldEnableCustomBackgroundFor(
                enabled = true,
                scope = CustomBackgroundScope.BOTH,
                imagePath = "   ",
                target = CustomBackgroundTarget.INTERFACE,
            ),
        )
        assertTrue(
            shouldEnableCustomBackgroundFor(
                enabled = true,
                scope = CustomBackgroundScope.PLAYER,
                imagePath = "/tmp/bg.png",
                target = CustomBackgroundTarget.PLAYER,
            ),
        )
        assertFalse(
            shouldEnableCustomBackgroundFor(
                enabled = true,
                scope = CustomBackgroundScope.PLAYER,
                imagePath = "/tmp/bg.png",
                target = CustomBackgroundTarget.INTERFACE,
            ),
        )
    }

    @Test
    fun `extracts file name across windows and unix paths`() {
        assertEquals("wallpaper.png", extractCustomBackgroundFileName("C:\\Users\\demo\\Pictures\\wallpaper.png"))
        assertEquals("bg.webp", extractCustomBackgroundFileName("/home/demo/bg.webp"))
    }

    @Test
    fun `dimming darkens white background without affecting foreground child`() {
        val whiteBitmap = solidImageBitmap(width = 64, height = 64, argb = 0xFFFFFFFF.toInt())
        val scene = ImageComposeScene(width = 120, height = 120, density = Density(1f)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawCustomBackgroundLayer(
                        bitmap = whiteBitmap,
                        blurFraction = 0f,
                        dimAlpha = 0.5f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(24.dp).background(Color.Red))
            }
        }
        try {
            val encoded = scene.render().encodeToData() ?: error("PNG encode failed")
            val rendered = readPng(encoded.bytes)

            val cornerPixel = rendered.getRGB(4, 4)
            val cornerRed = (cornerPixel ushr 16) and 0xFF
            val cornerAlpha = (cornerPixel ushr 24) and 0xFF
            assertEquals(255, cornerAlpha)
            assertTrue(cornerRed in 120..136, "50% dim over white should be ~128, got $cornerRed")

            // Center foreground red box must remain pure red (not dimmed)
            val centerPixel = rendered.getRGB(60, 60)
            assertEquals(0xFFFF0000.toInt(), centerPixel)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `transparent root surface with explicit onSurface keeps dark mode content light`() {
        var resolvedContentColor = Color.Unspecified
        val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                Surface(
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    resolvedContentColor = LocalContentColor.current
                }
            }
        }
        try {
            scene.render()
            val argb = resolvedContentColor.toArgb()
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            assertTrue(r > 180 && g > 180 && b > 180, "dark mode contentColor should be light, got #$argb")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `custom background seed overrides fixed color source in CpTheme`() {
        var defaultPrimary = Color.Unspecified
        var extractedPrimary = Color.Unspecified
        val emeraldImage = solidImageBitmap(width = 64, height = 64, argb = 0xFF00C853.toInt())
        val seed = extractSeedColor(emeraldImage)
        assertTrue(seed != null, "emerald image should yield a valid seed color")

        val defaultScene = ImageComposeScene(width = 32, height = 32, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK, colorSource = ColorSource.FIXED) {
                defaultPrimary = MaterialTheme.colorScheme.primary
            }
        }
        val customScene = ImageComposeScene(width = 32, height = 32, density = Density(1f)) {
            CpTheme(
                themeMode = ThemeMode.DARK,
                colorSource = ColorSource.FIXED,
                customBackgroundSeed = seed,
            ) {
                extractedPrimary = MaterialTheme.colorScheme.primary
            }
        }
        try {
            defaultScene.render()
            customScene.render()
            assertTrue(defaultPrimary != extractedPrimary, "customBackgroundSeed should update theme primary color")
        } finally {
            defaultScene.close()
            customScene.close()
        }
    }

    @Test
    fun `blur softens split image without blurring foreground or leaving transparent edges`() {
        val splitBitmap = splitVerticalImageBitmap(
            width = 64,
            height = 64,
            leftArgb = 0xFF000000.toInt(),
            rightArgb = 0xFFFFFFFF.toInt(),
        )
        val scene = ImageComposeScene(width = 128, height = 128, density = Density(1f)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawCustomBackgroundLayer(
                        bitmap = splitBitmap,
                        blurFraction = 0.5f,
                        dimAlpha = 0f,
                    ),
                contentAlignment = Alignment.BottomEnd,
            ) {
                Box(Modifier.size(20.dp).background(Color.Green))
            }
        }
        try {
            val encoded = scene.render().encodeToData() ?: error("PNG encode failed")
            val rendered = readPng(encoded.bytes)

            // Edge pixel must remain opaque (CLAMP tile mode, no transparent border)
            val topLeftAlpha = (rendered.getRGB(0, 0) ushr 24) and 0xFF
            assertEquals(255, topLeftAlpha, "blurred edge pixel must remain opaque")

            // Pixel near the center boundary (x = 64) should be blended between black and white
            val boundaryRed = (rendered.getRGB(64, 32) ushr 16) and 0xFF
            assertTrue(boundaryRed in 40..215, "center seam should be blurred mid-gray, got $boundaryRed")

            // Foreground child at bottom-end must stay sharp pure green
            assertEquals(0xFF00FF00.toInt(), rendered.getRGB(118, 118))
        } finally {
            scene.close()
        }
    }

    @Test
    fun `transparent root surface with explicit onSurface keeps dark mode content light`() {
        var resolvedContentColor = Color.Unspecified
        val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                Surface(
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    resolvedContentColor = LocalContentColor.current
                }
            }
        }
        try {
            scene.render()
            val argb = resolvedContentColor.toArgb()
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            assertTrue(r > 180 && g > 180 && b > 180, "dark mode contentColor should be light, got #$argb")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `custom background seed overrides fixed color source in CpTheme`() {
        var defaultPrimary = Color.Unspecified
        var extractedPrimary = Color.Unspecified
        val emeraldImage = solidImageBitmap(width = 64, height = 64, argb = 0xFF00C853.toInt())
        val seed = extractSeedColor(emeraldImage)
        assertTrue(seed != null, "emerald image should yield a valid seed color")

        val defaultScene = ImageComposeScene(width = 32, height = 32, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK, colorSource = ColorSource.FIXED) {
                defaultPrimary = MaterialTheme.colorScheme.primary
            }
        }
        val customScene = ImageComposeScene(width = 32, height = 32, density = Density(1f)) {
            CpTheme(
                themeMode = ThemeMode.DARK,
                colorSource = ColorSource.FIXED,
                customBackgroundSeed = seed,
            ) {
                extractedPrimary = MaterialTheme.colorScheme.primary
            }
        }
        try {
            defaultScene.render()
            customScene.render()
            assertTrue(defaultPrimary != extractedPrimary, "customBackgroundSeed should update theme primary color")
        } finally {
            defaultScene.close()
            customScene.close()
        }
    }

    private fun solidImageBitmap(width: Int, height: Int, argb: Int): ImageBitmap {
        val bytes = ByteArray(width * height * 4)
        val a = (argb ushr 24) and 0xFF
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        for (i in 0 until width * height) {
            bytes[i * 4] = r.toByte()
            bytes[i * 4 + 1] = g.toByte()
            bytes[i * 4 + 2] = b.toByte()
            bytes[i * 4 + 3] = a.toByte()
        }
        return Image.makeRaster(
            ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL),
            bytes,
            width * 4,
        ).use { it.toComposeImageBitmap() }
    }

    private fun splitVerticalImageBitmap(
        width: Int,
        height: Int,
        leftArgb: Int,
        rightArgb: Int,
    ): ImageBitmap {
        val bytes = ByteArray(width * height * 4)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val argb = if (x < width / 2) leftArgb else rightArgb
                val idx = (y * width + x) * 4
                bytes[idx] = ((argb ushr 16) and 0xFF).toByte()
                bytes[idx + 1] = ((argb ushr 8) and 0xFF).toByte()
                bytes[idx + 2] = (argb and 0xFF).toByte()
                bytes[idx + 3] = ((argb ushr 24) and 0xFF).toByte()
            }
        }
        return Image.makeRaster(
            ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL),
            bytes,
            width * 4,
        ).use { it.toComposeImageBitmap() }
    }
}
