package cp.player.app.ui.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import coil3.Extras
import coil3.ImageLoader
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.getExtra
import coil3.request.Options
import coil3.svg.SvgDecoder
import cp.player.core.provider.MAX_PROVIDER_SVG_ICON_BYTES
import cp.player.core.provider.isSafeProviderSvgText
import okio.Buffer
import okio.BufferedSource

/**
 * SVG 图标主题取色板。
 *
 * 规则：
 * 1. `currentColor` 替换为 [currentColorHex]（兼容 Iconify / Material Symbols 等单色矢量图标）；
 * 2. CSS 变量 `var(--cp-<token>[, fallback])` 按名称替换为当前 Material You 配色令牌：
 *    `--cp-primary`、`--cp-on-primary`、`--cp-primary-container`、`--cp-on-primary-container`、
 *    `--cp-secondary`、`--cp-surface`、`--cp-on-surface`；
 * 3. 其余固定颜色（`#RRGGBB`、`rgb(...)` 等）保持原样，不破坏多色品牌图标。
 */
data class CpSvgThemePalette(
    val currentColorHex: String,
    val primaryHex: String,
    val onPrimaryHex: String,
    val primaryContainerHex: String,
    val onPrimaryContainerHex: String,
    val secondaryHex: String,
    val surfaceHex: String,
    val onSurfaceHex: String,
) {
    val cacheKey: String
        get() = listOf(
            currentColorHex,
            primaryHex,
            onPrimaryHex,
            primaryContainerHex,
            onPrimaryContainerHex,
            secondaryHex,
            surfaceHex,
            onSurfaceHex,
        ).joinToString(":")
}

val CpSvgThemePaletteExtraKey = Extras.Key<CpSvgThemePalette?>(default = null)

fun Color.toSvgHex(): String {
    val argb = toArgb()
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    return "#${hexByte(r)}${hexByte(g)}${hexByte(b)}"
}

private fun hexByte(value: Int): String =
    value.toString(16).padStart(2, '0')

private val CURRENT_COLOR_PATTERN = Regex("\\bcurrentColor\\b", RegexOption.IGNORE_CASE)
private val CP_CSS_VAR_PATTERN = Regex(
    "var\\(\\s*--cp-(primary|on-primary|primary-container|on-primary-container|secondary|surface|on-surface)(?:\\s*,\\s*[^)]+)?\\s*\\)",
    RegexOption.IGNORE_CASE,
)
private val SVG_SNIFF_PATTERN = Regex("<svg\\b", RegexOption.IGNORE_CASE)

internal fun applySvgThemePalette(
    svgText: String,
    palette: CpSvgThemePalette,
): String {
    var result = CURRENT_COLOR_PATTERN.replace(svgText, palette.currentColorHex)
    result = CP_CSS_VAR_PATTERN.replace(result) { match ->
        when (match.groupValues[1].lowercase()) {
            "primary" -> palette.primaryHex
            "on-primary" -> palette.onPrimaryHex
            "primary-container" -> palette.primaryContainerHex
            "on-primary-container" -> palette.onPrimaryContainerHex
            "secondary" -> palette.secondaryHex
            "surface" -> palette.surfaceHex
            "on-surface" -> palette.onSurfaceHex
            else -> match.value
        }
    }
    return result
}

internal fun isSvgSource(
    mimeType: String?,
    source: BufferedSource,
): Boolean {
    if (mimeType?.equals("image/svg+xml", ignoreCase = true) == true) return true
    val peek = source.peek()
    val buffer = ByteArray(1024)
    val read = peek.read(buffer, 0, buffer.size)
    if (read <= 0) return false
    val header = buffer.decodeToString(startIndex = 0, endIndex = read, throwOnInvalidSequence = false)
    return SVG_SNIFF_PATTERN.containsMatchIn(header)
}

/**
 * 为携带 [CpSvgThemePaletteExtraKey] 的 SVG 图标请求注入软件主题取色后再交由 [SvgDecoder] 渲染。
 */
class ThemedSvgDecoder(
    private val source: ImageSource,
    private val options: Options,
    private val palette: CpSvgThemePalette,
) : Decoder {
    override suspend fun decode(): DecodeResult? {
        val rawBytes = source.use {
            val buffered = it.source()
            val bytes = buffered.readByteArray()
            require(bytes.size <= MAX_PROVIDER_SVG_ICON_BYTES) {
                "SVG icon exceeds $MAX_PROVIDER_SVG_ICON_BYTES bytes"
            }
            bytes
        }
        val svgText = rawBytes.decodeToString(throwOnInvalidSequence = true)
        require(isSafeProviderSvgText(svgText)) {
            "Unsafe SVG icon rejected"
        }
        val themedBytes = applySvgThemePalette(svgText, palette).encodeToByteArray()
        val rewrittenSource = ImageSource(
            source = Buffer().write(themedBytes),
            fileSystem = options.fileSystem,
        )
        return SvgDecoder(rewrittenSource, options).decode()
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            val palette = options.getExtra(CpSvgThemePaletteExtraKey) ?: return null
            if (!isSvgSource(result.mimeType, result.source.source())) return null
            return ThemedSvgDecoder(result.source, options, palette)
        }
    }
}
