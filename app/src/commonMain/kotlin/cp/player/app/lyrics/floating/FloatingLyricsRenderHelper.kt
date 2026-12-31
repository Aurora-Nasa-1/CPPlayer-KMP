package cp.player.app.lyrics.floating

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import cp.player.core.lyrics.RubyText
import cp.player.core.playback.SyncedLyricLine

/**
 * 悬浮/桌面歌词共用的行定位、副行选取与逐字进度计算工具。
 */
internal object FloatingLyricsRenderHelper {

    fun activeIndexAt(lines: List<SyncedLyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val exact = lines.indexOfFirst { line ->
            !line.isBackground && line.time <= positionMs && (line.endTime?.let { positionMs < it } ?: false)
        }
        if (exact >= 0) return exact
        return lines.indexOfLast { !it.isBackground && it.time <= positionMs }
    }

    fun resolveSecondaryText(
        lines: List<SyncedLyricLine>,
        activeIndex: Int,
        activeLine: SyncedLyricLine?,
        mode: FloatingLyricsSecondaryMode,
    ): String {
        if (activeLine == null) return ""
        return when (mode) {
            FloatingLyricsSecondaryMode.NONE -> ""
            FloatingLyricsSecondaryMode.TRANSLATION ->
                activeLine.translation?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
            FloatingLyricsSecondaryMode.ROMANIZATION ->
                activeLine.romanization?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
            FloatingLyricsSecondaryMode.NEXT_LINE ->
                lines.drop((activeIndex + 1).coerceAtLeast(0))
                    .firstOrNull { !it.isBackground }
                    ?.let { RubyText.strip(it.text).trim() }
                    ?.takeIf { it.isNotEmpty() }
                    .orEmpty()
        }
    }

    /**
     * 计算整句的归一化逐字进度 `[0f, 1f]`，供 Android 原生 `LinearGradient` 扫光渲染使用。
     * 无逐字时间戳时返回 `-1f`（表示直接整句高亮）。
     */
    fun computeLineProgress(
        text: String,
        words: List<SyncedLyricLine.SyncedWord>,
        positionMs: Long,
    ): Float {
        if (text.isEmpty() || words.isEmpty()) return -1f
        var cursor = 0
        var totalChars = 0
        var litChars = 0f
        for (word in words) {
            val wordText = RubyText.strip(word.text)
            if (wordText.isEmpty()) continue
            val start = when {
                text.startsWith(wordText, cursor) -> cursor
                else -> text.indexOf(wordText, cursor)
            }
            if (start < 0) continue
            val end = start + wordText.length
            cursor = end
            val len = wordText.length
            totalChars += len
            when {
                positionMs >= word.endTime -> litChars += len
                positionMs > word.beginTime -> {
                    val dur = (word.endTime - word.beginTime).coerceAtLeast(1L)
                    val frac = ((positionMs - word.beginTime).toFloat() / dur).coerceIn(0f, 1f)
                    litChars += len * frac
                }
            }
        }
        if (totalChars <= 0) return -1f
        return (litChars / totalChars.toFloat()).coerceIn(0f, 1f)
    }

    fun buildKaraokeAnnotatedString(
        text: String,
        words: List<SyncedLyricLine.SyncedWord>,
        positionMs: Long,
        dim: Color,
        bright: Color,
        karaokeEnabled: Boolean,
    ): AnnotatedString = buildAnnotatedString {
        append(text)
        if (!karaokeEnabled || words.isEmpty() || text.isEmpty()) return@buildAnnotatedString
        addStyle(SpanStyle(color = dim), 0, text.length)
        var cursor = 0
        for (word in words) {
            val wordText = RubyText.strip(word.text)
            if (wordText.isEmpty()) continue
            val start = when {
                text.startsWith(wordText, cursor) -> cursor
                else -> text.indexOf(wordText, cursor)
            }
            if (start < 0) continue
            val end = start + wordText.length
            cursor = end
            val duration = (word.endTime - word.beginTime).coerceAtLeast(1L)
            when {
                positionMs >= word.endTime -> addStyle(SpanStyle(color = bright), start, end)
                positionMs > word.beginTime -> {
                    val fraction = ((positionMs - word.beginTime).toFloat() / duration).coerceIn(0f, 1f)
                    val charCount = wordText.length
                    if (charCount <= 1) {
                        addStyle(SpanStyle(color = lerpColor(dim, bright, fraction)), start, end)
                    } else {
                        val scaled = fraction * charCount
                        val litCount = scaled.toInt().coerceIn(0, charCount)
                        if (litCount > 0) addStyle(SpanStyle(color = bright), start, start + litCount)
                        if (litCount < charCount) {
                            val charFraction = (scaled - litCount).coerceIn(0f, 1f)
                            addStyle(
                                SpanStyle(color = lerpColor(dim, bright, charFraction)),
                                start + litCount,
                                start + litCount + 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun FloatingLyricsColorPreset.resolveHighlightColor(themePrimary: Color): Color {
    val raw = argb ?: return themePrimary
    return Color(raw)
}
