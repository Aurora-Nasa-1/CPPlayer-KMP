package cp.player.app.ui.util

import androidx.compose.ui.graphics.Color
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemedSvgDecoderTest {
    private val palette = CpSvgThemePalette(
        currentColorHex = "#6750a4",
        primaryHex = "#6750a4",
        onPrimaryHex = "#ffffff",
        primaryContainerHex = "#eaddff",
        onPrimaryContainerHex = "#21005d",
        secondaryHex = "#625b71",
        surfaceHex = "#f3edf7",
        onSurfaceHex = "#1d1b20",
    )

    @Test
    fun `applySvgThemePalette replaces currentColor and cp variables while preserving fixed colors`() {
        val raw = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
              <circle cx="12" cy="12" r="10" fill="var(--cp-primary, #e60026)"/>
              <path fill="currentColor" stroke="var(--cp-on-surface)" d="M4 4h16v16H4z"/>
              <rect x="0" y="0" width="2" height="2" fill="#123456"/>
            </svg>
        """.trimIndent()
        val themed = applySvgThemePalette(raw, palette)
        assertFalse("currentColor" in themed)
        assertFalse("var(--cp-" in themed)
        assertTrue("""fill="#6750a4"""" in themed)
        assertTrue("""stroke="#1d1b20"""" in themed)
        assertTrue("""fill="#123456"""" in themed)
    }

    @Test
    fun `toSvgHex formats opaque RGB cleanly`() {
        assertEquals("#ff00aa", Color(0xFFFF00AA).toSvgHex())
        assertEquals("#000000", Color.Black.toSvgHex())
    }

    @Test
    fun `themed svg decoder decodes currentColor svg and rejects unsafe svg`() = runBlocking {
        val context = PlatformContext.INSTANCE
        val loader = ImageLoader(context)
        val factory = ThemedSvgDecoder.Factory()

        val validSvg = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="24" height="24">
              <path fill="currentColor" d="M0 12c0 6.627 5.373 12 12 12s12-5.373 12-12S18.627 0 12 0S0 5.373 0 12"/>
            </svg>
        """.trimIndent().encodeToByteArray()
        val options = Options(
            context = context,
            size = Size(64, 64),
        ).let { base ->
            // Build Options through ImageRequest extras via a helper request
            val req = coil3.request.ImageRequest.Builder(context)
                .data("https://example.com/icon.svg")
                .apply { extras[CpSvgThemePaletteExtraKey] = palette }
                .build()
            Options(
                context = context,
                size = Size(64, 64),
                extras = req.extras,
            )
        }
        val fetchResult = SourceFetchResult(
            source = ImageSource(Buffer().write(validSvg), FileSystem.SYSTEM),
            mimeType = "image/svg+xml",
            dataSource = DataSource.MEMORY,
        )
        val decoder = assertNotNull(factory.create(fetchResult, options, loader))
        val decoded = assertNotNull(decoder.decode())
        assertTrue(decoded.image.width > 0 && decoded.image.height > 0)

        val unsafeSvg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><script>alert(1)</script></svg>"""
            .encodeToByteArray()
        val unsafeResult = SourceFetchResult(
            source = ImageSource(Buffer().write(unsafeSvg), FileSystem.SYSTEM),
            mimeType = "image/svg+xml",
            dataSource = DataSource.MEMORY,
        )
        val unsafeDecoder = assertNotNull(factory.create(unsafeResult, options, loader))
        assertFailsWith<IllegalArgumentException> {
            unsafeDecoder.decode()
        }

        // Raster bytes should not match ThemedSvgDecoder
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val pngResult = SourceFetchResult(
            source = ImageSource(Buffer().write(pngBytes), FileSystem.SYSTEM),
            mimeType = "image/png",
            dataSource = DataSource.MEMORY,
        )
        assertNull(factory.create(pngResult, options, loader))
    }
}
