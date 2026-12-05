package cp.player.app.ui.poster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.SyncedLyricLine

/**
 * 词境工坊海报版式。
 *
 * 每套版式都定义了高清导出像素尺寸（同时也是预览画布的精确宽高比基准）。
 */
enum class LyricPosterTemplate(
    val widthPx: Int,
    val heightPx: Int,
) {
    /** 电影宽银幕：3:2 画布，内嵌 2.39:1 宽银幕画幅与上下电影黑边。 */
    CINEMA(widthPx = 1440, heightPx = 960),

    /** 黑胶封套：4:5 拟物唱片封套 + 半露黑胶唱盘。 */
    VINYL(widthPx = 1080, heightPx = 1350),

    /** 流光磨砂：4:5 封面流体渐变 + 毛玻璃卡片。 */
    FLUID_GLASS(widthPx = 1080, heightPx = 1350),

    /** 先锋杂志：3:4 高对比编辑排版海报。 */
    EDITORIAL(widthPx = 1080, heightPx = 1440),
}

/**
 * 海报渲染色盘。
 *
 * 由封面流体色盘（3 个光团色 + 1 个底色）或主题种子色派生，确保主字与辅助字在明/暗氛围下均有清晰可读性。
 */
data class LyricPosterPalette(
    val blob1: Color,
    val blob2: Color,
    val blob3: Color,
    val base: Color,
    val accent: Color,
    val onSurface: Color,
    val onSurfaceMuted: Color,
    val isDark: Boolean,
)

/**
 * 词境工坊用户配置。
 */
data class LyricPosterConfig(
    val template: LyricPosterTemplate = LyricPosterTemplate.FLUID_GLASS,
    val darkMode: Boolean = true,
    val showTranslation: Boolean = true,
    val showQualityBadge: Boolean = true,
    val showQrCode: Boolean = true,
    val showTimestamp: Boolean = true,
)

/**
 * 海报绘制与导出的完整曲目载荷。
 */
data class LyricPosterPayload(
    val trackName: String,
    val artist: String,
    val album: String?,
    val lines: List<SyncedLyricLine>,
    val qualityBadge: String?,
    val shareUrl: String?,
    val firstTimestampMs: Long?,
)

/** 单个海报最多可选歌词行数，兼顾排版留白与阅读节奏。 */
internal const val MaxPosterLyricLines = 6

/**
 * 解析海报色盘。
 *
 * 优先消费封面提取的 4 色流体色盘 `[blob1, blob2, blob3, base]`；
 * 当封面尚未解码完成或为纯灰阶无彩色图时，基于 [seedColor] 或默认主色相用 HCT 色彩空间派生协调色盘。
 */
internal fun resolvePosterPalette(
    fluidPalette: List<Color>?,
    seedColor: Color?,
    dark: Boolean,
): LyricPosterPalette {
    val seedHue = seedColor?.let { Hct.fromInt(it.toArgb()).hue } ?: 224.0
    val defaultPalette = buildFallbackPaletteColors(seedHue, dark)
    val colors = if (fluidPalette != null && fluidPalette.size >= 4) fluidPalette else defaultPalette

    val blob1 = colors[0]
    val blob2 = colors[1]
    val blob3 = colors[2]
    val base = colors[3]

    val accentHct = Hct.fromInt(blob1.toArgb())
    val accent = if (dark) {
        Color(Hct.from(accentHct.hue, accentHct.chroma.coerceAtLeast(56.0), 74.0).toInt())
    } else {
        Color(Hct.from(accentHct.hue, accentHct.chroma.coerceAtLeast(52.0), 42.0).toInt())
    }

    val onSurface = if (dark) Color(0xFFF6F4F0) else Color(0xFF16181D)
    val onSurfaceMuted = if (dark) Color(0xB8EDEAE4) else Color(0xA623262E)

    return LyricPosterPalette(
        blob1 = blob1,
        blob2 = blob2,
        blob3 = blob3,
        base = base,
        accent = accent,
        onSurface = onSurface,
        onSurfaceMuted = onSurfaceMuted,
        isDark = dark,
    )
}

private fun buildFallbackPaletteColors(hue: Double, dark: Boolean): List<Color> {
    return if (dark) {
        listOf(
            Color(Hct.from(hue, 72.0, 50.0).toInt()),
            Color(Hct.from((hue + 38.0) % 360.0, 68.0, 44.0).toInt()),
            Color(Hct.from((hue - 44.0 + 360.0) % 360.0, 66.0, 48.0).toInt()),
            Color(Hct.from(hue, 18.0, 11.0).toInt()),
        )
    } else {
        listOf(
            Color(Hct.from(hue, 40.0, 84.0).toInt()),
            Color(Hct.from((hue + 34.0) % 360.0, 34.0, 87.0).toInt()),
            Color(Hct.from((hue - 38.0 + 360.0) % 360.0, 38.0, 82.0).toInt()),
            Color(Hct.from(hue, 3.0, 97.5).toInt()),
        )
    }
}

/**
 * 格式化海报上的高解析音质铭牌（如 `96kHz / 24-bit · FLAC`）。
 * 优先使用底层解码器给出的真实采样率/位深/编码，缺失时回退音源声明的标签。
 */
internal fun formatPosterQualityBadge(
    formatInfo: AudioFormatInfo?,
    sourceQualityLabel: String?,
): String? {
    if (formatInfo != null) {
        val parts = buildList {
            val sr = formatInfo.sampleRate?.takeIf { it > 0 }
            val bd = formatInfo.bitDepth?.takeIf { it > 0 }
            when {
                sr != null && bd != null -> add("${formatSampleRate(sr)} / ${bd}-bit")
                sr != null -> add(formatSampleRate(sr))
                bd != null -> add("${bd}-bit")
                formatInfo.bitrate != null && formatInfo.bitrate!! > 0 ->
                    add("${formatInfo.bitrate!! / 1000}kbps")
            }
            formatInfo.codecName?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
        }
        if (parts.isNotEmpty()) return parts.joinToString(" · ")
    }
    return sourceQualityLabel?.takeIf { it.isNotBlank() }
}

private fun formatSampleRate(hz: Int): String {
    return if (hz % 1000 == 0) {
        "${hz / 1000}kHz"
    } else {
        val tenth = (hz + 50) / 100
        "${tenth / 10}.${tenth % 10}kHz"
    }
}

/**
 * 从有效歌词列表中围绕当前播放行预选一组连续歌词索引（索引对应传入的过滤后列表）。
 */
internal fun pickInitialLyricIndices(
    selectableLines: List<SyncedLyricLine>,
    activeRawLine: SyncedLyricLine?,
    maxCount: Int = 3,
): Set<Int> {
    if (selectableLines.isEmpty() || maxCount <= 0) return emptySet()
    val anchor = activeRawLine?.let { target ->
        selectableLines.indexOfFirst { it.time == target.time && it.text == target.text }
    }?.takeIf { it >= 0 } ?: 0
    val start = (anchor - 1).coerceAtLeast(0)
    val end = (start + maxCount).coerceAtMost(selectableLines.size)
    val adjustedStart = (end - maxCount).coerceAtLeast(0)
    return (adjustedStart until end).toSet()
}

/**
 * 过滤掉纯空行与伴唱和声行，得到适合在海报上展示的可选歌词。
 */
internal fun filterSelectablePosterLyrics(lines: List<SyncedLyricLine>): List<SyncedLyricLine> =
    lines.filter { !it.isBackground && it.text.isNotBlank() }

/**
 * 清理导出文件名中的平台非法字符，确保跨平台写盘安全。
 */
internal fun sanitizePosterFileName(raw: String): String {
    val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_").trim().trim('.')
    return cleaned.ifBlank { "CPPlayer-Poster" }.take(80)
}
