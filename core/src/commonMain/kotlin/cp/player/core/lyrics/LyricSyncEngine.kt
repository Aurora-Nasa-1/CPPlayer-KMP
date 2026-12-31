package cp.player.core.lyrics

import cp.player.core.playback.LyricAlignment
import cp.player.core.playback.LyricsParser
import cp.player.core.playback.SyncedLyricLine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.max

/** 打轴粒度：逐行 / 逐词 / 音节。 */
enum class LyricSyncGranularity {
    LINE,
    WORD,
    SYLLABLE,
}

/** 导出格式。 */
enum class LyricSyncExportFormat(
    val extension: String,
    val label: String,
) {
    ELRC("lrc", "Enhanced LRC"),
    LRC("lrc", "LRC"),
    TTML("ttml", "TTML"),
    SRT("srt", "SRT"),
    JSON("json", "JSON"),
}

/** 逐字时间戳来源，用于在 UI 上区分手打与智能合成。 */
enum class LyricSyncWordSource {
    NONE,
    MANUAL,
    SMART,
}

/** 单个可打轴的词 / 音节。 */
data class LyricSyncWord(
    val id: Long,
    val text: String,
    val beginMs: Long? = null,
    val endMs: Long? = null,
    val source: LyricSyncWordSource = LyricSyncWordSource.NONE,
) {
    val isTimed: Boolean get() = beginMs != null
}

/** 一行打轴草稿（保留未打轴状态、对唱/伴唱标记、翻译与罗马音）。 */
data class LyricSyncDraftLine(
    val id: Long,
    val text: String,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val translation: String? = null,
    val romanization: String? = null,
    val words: List<LyricSyncWord> = emptyList(),
    val wordSource: LyricSyncWordSource = LyricSyncWordSource.NONE,
    val alignment: LyricAlignment = LyricAlignment.UNSPECIFIED,
    val isBackground: Boolean = false,
    val agentId: String? = null,
) {
    val isTimed: Boolean get() = startMs != null

    val hasCompleteWordTiming: Boolean
        get() = words.isNotEmpty() && words.all { it.beginMs != null }

    val hasAnyWordTiming: Boolean
        get() = words.any { it.beginMs != null }

    val effectiveAgentLabel: String
        get() = when {
            isBackground -> "BG"
            alignment == LyricAlignment.START -> "v1"
            alignment == LyricAlignment.END -> "v2"
            agentId == "v1000" -> "v1000"
            !agentId.isNullOrBlank() -> agentId
            else -> ""
        }
}

/** 当前打轴光标。 */
data class LyricSyncCursor(
    val lineIndex: Int = 0,
    val wordIndex: Int = 0,
)

/** 打点后的状态转移结果。 */
data class LyricSyncStepResult(
    val lines: List<LyricSyncDraftLine>,
    val cursor: LyricSyncCursor,
    val stampedMs: Long?,
    val completed: Boolean = false,
    val suggestedSeekMs: Long? = null,
)

/** 智能逐字合成的结果摘要。 */
data class LyricSyncSmartResult(
    val lines: List<LyricSyncDraftLine>,
    val updatedLineCount: Int,
    val anomalies: Map<Int, LongLineAnomaly>,
)

/** 歌词打轴草稿与导入/导出/智能逐字融合引擎（纯 Kotlin，无 UI 依赖）。 */
object LyricSyncEngine {

    private var nextSyntheticId = 1L

    private fun allocateId(): Long = nextSyntheticId++

    private val prettyJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    /** 最小词/行可见时长（毫秒）。 */
    private const val MIN_SEGMENT_MS = 80L

    /** 末行默认兜底时长（毫秒）。 */
    private const val DEFAULT_LAST_LINE_DURATION_MS = 3_800L

    /** 无上一时间戳时，退回试听的前滚时长。 */
    private const val DEFAULT_PREROLL_MS = 1_500L

    // ============ 导入与解析 ============

    /** 从当前播放器的 [SyncedLyricLine] 列表构建打轴草稿。 */
    fun fromSyncedLines(
        syncedLines: List<SyncedLyricLine>,
        preserveTimestamps: Boolean = true,
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncDraftLine> {
        if (syncedLines.isEmpty()) return emptyList()
        val flattened = mutableListOf<SyncedLyricLine>()
        for (line in syncedLines) {
            flattened += line
            if (line.accompaniments.isNotEmpty()) {
                for (bg in line.accompaniments) {
                    flattened += bg.copy(
                        isBackground = true,
                        alignment = if (bg.alignment != LyricAlignment.UNSPECIFIED) bg.alignment else line.alignment,
                    )
                }
            }
        }
        return flattened.map { line ->
            val hasWords = preserveTimestamps && line.words.isNotEmpty()
            val draftWords = when {
                hasWords -> line.words.map { w ->
                    LyricSyncWord(
                        id = allocateId(),
                        text = w.text,
                        beginMs = w.beginTime.coerceAtLeast(0L),
                        endMs = w.endTime.coerceAtLeast(w.beginTime),
                        source = LyricSyncWordSource.MANUAL,
                    )
                }
                else -> tokenizeLine(line.text, granularity)
            }
            LyricSyncDraftLine(
                id = allocateId(),
                text = line.text,
                startMs = if (preserveTimestamps) line.time.coerceAtLeast(0L) else null,
                endMs = if (preserveTimestamps) line.endTime?.coerceAtLeast(line.time) else null,
                translation = line.translation?.takeIf { it.isNotBlank() },
                romanization = line.romanization?.takeIf { it.isNotBlank() },
                words = draftWords,
                wordSource = if (hasWords) LyricSyncWordSource.MANUAL else LyricSyncWordSource.NONE,
                alignment = line.alignment,
                isBackground = line.isBackground,
                agentId = line.agentId,
            )
        }
    }

    /**
     * 自动识别原始文本格式（JSON / TTML / SRT / ELRC / LRC / 纯文本）并生成草稿。
     *
     * 支持 LySy 风格的纯文本行内前缀标记：
     * - `[v1]` / `[L]` 主唱左对齐
     * - `[v2]` / `[R]` / `[duet]` 对唱右对齐
     * - `[bg]` 伴唱/和声
     */
    fun fromRawText(
        raw: String,
        preserveTimestamps: Boolean = true,
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncDraftLine> {
        val cleaned = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
        if (cleaned.isEmpty()) return emptyList()

        // 1. JSON 格式（SyncedLyricLine 数组）
        if (cleaned.startsWith('[')) {
            val fromJson = runCatching {
                prettyJson.decodeFromString<List<SyncedLyricLine>>(cleaned)
            }.getOrNull()
            if (!fromJson.isNullOrEmpty()) {
                return fromSyncedLines(fromJson, preserveTimestamps = preserveTimestamps, granularity = granularity)
            }
        }

        // 2. SRT 字幕格式
        val fromSrt = parseSrt(cleaned)
        if (fromSrt.isNotEmpty()) {
            return fromSyncedLines(fromSrt, preserveTimestamps = preserveTimestamps, granularity = granularity)
        }

        // 3. TTML / YRC / ELRC / LRC
        val looksLikeTimed = cleaned.startsWith("<tt", ignoreCase = true) ||
            cleaned.startsWith("<?xml", ignoreCase = true) ||
            TIME_TAG_REGEX.containsMatchIn(cleaned)
        if (looksLikeTimed) {
            val parsed = runCatching { LyricsParser.parseText(cleaned) }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                return fromSyncedLines(parsed, preserveTimestamps = preserveTimestamps, granularity = granularity)
            }
        }

        // 4. 纯文本逐行切分（支持 [v1]/[v2]/[duet]/[bg] 轻标记）
        return cleaned.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { rawLine -> parsePlainTaggedLine(rawLine, granularity) }
            .toList()
    }

    private fun parsePlainTaggedLine(
        rawLine: String,
        granularity: LyricSyncGranularity,
    ): LyricSyncDraftLine {
        var text = rawLine
        var alignment = LyricAlignment.UNSPECIFIED
        var isBackground = false
        var agentId: String? = null

        var matched = true
        while (matched) {
            matched = false
            val prefixMatch = INLINE_ROLE_PREFIX_REGEX.find(text)
            if (prefixMatch != null) {
                val tag = prefixMatch.groupValues[1].lowercase()
                when (tag) {
                    "v1", "l", "left" -> {
                        alignment = LyricAlignment.START
                        agentId = "v1"
                    }
                    "v2", "r", "right", "duet" -> {
                        alignment = LyricAlignment.END
                        agentId = "v2"
                    }
                    "v1000", "all", "chorus", "group" -> {
                        alignment = LyricAlignment.UNSPECIFIED
                        agentId = "v1000"
                    }
                    "bg", "backing" -> {
                        isBackground = true
                    }
                }
                text = text.substring(prefixMatch.range.last + 1).trimStart()
                matched = true
            }
        }

        val finalText = text.ifBlank { rawLine }
        return LyricSyncDraftLine(
            id = allocateId(),
            text = finalText,
            words = tokenizeLine(finalText, granularity),
            alignment = alignment,
            isBackground = isBackground,
            agentId = agentId,
        )
    }

    private fun parseSrt(raw: String): List<SyncedLyricLine> {
        if (!SRT_RANGE_REGEX.containsMatchIn(raw)) return emptyList()
        val blocks = raw.split(Regex("\n{2,}"))
        val out = mutableListOf<SyncedLyricLine>()
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.size < 2) continue
            val timeLineIndex = lines.indexOfFirst { SRT_RANGE_REGEX.containsMatchIn(it) }
            if (timeLineIndex < 0 || timeLineIndex >= lines.lastIndex) continue
            val match = SRT_RANGE_REGEX.find(lines[timeLineIndex]) ?: continue
            val startMs = parseSrtTime(match.groupValues[1]) ?: continue
            val endMs = parseSrtTime(match.groupValues[2]) ?: continue
            val body = lines.subList(timeLineIndex + 1, lines.size)
            val mainText = body.first()
            val translation = body.getOrNull(1)?.takeIf { it.isNotBlank() }
            out += SyncedLyricLine(
                time = startMs,
                endTime = max(startMs, endMs),
                text = mainText,
                translation = translation,
            )
        }
        return out
    }

    private fun parseSrtTime(token: String): Long? {
        val m = SRT_TIME_REGEX.matchEntire(token.trim()) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: return null
        val min = m.groupValues[2].toLongOrNull() ?: return null
        val sec = m.groupValues[3].toLongOrNull() ?: return null
        val ms = m.groupValues[4].padEnd(3, '0').take(3).toLongOrNull() ?: return null
        return h * 3_600_000L + min * 60_000L + sec * 1_000L + ms
    }

    // ============ 分词（复用智能逐字分词器） ============

    /** 按打轴粒度切分单行文本。 */
    fun tokenizeLine(
        text: String,
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncWord> {
        if (text.isBlank()) return emptyList()
        if (granularity == LyricSyncGranularity.LINE) return emptyList()
        val tokens = SmartKaraokeLrcSynthesizer.tokenize(text)
        if (tokens.isEmpty()) return emptyList()
        val out = mutableListOf<LyricSyncWord>()
        for (token in tokens) {
            if (granularity == LyricSyncGranularity.SYLLABLE && token.kind == TokenKind.LATIN) {
                val parts = splitEnglishIntoSyllables(token.text)
                for (p in parts) {
                    out += LyricSyncWord(id = allocateId(), text = p)
                }
            } else {
                out += LyricSyncWord(id = allocateId(), text = token.text)
            }
        }
        return out
    }

    /** 切换草稿的打轴粒度；未手打逐字的行会按新粒度重新分词，已手打的行保留。 */
    fun retokenizeUntimedOrEmpty(
        lines: List<LyricSyncDraftLine>,
        granularity: LyricSyncGranularity,
    ): List<LyricSyncDraftLine> {
        if (granularity == LyricSyncGranularity.LINE) return lines
        return lines.map { line ->
            if (line.hasAnyWordTiming && line.wordSource == LyricSyncWordSource.MANUAL) {
                line
            } else if (line.words.isNotEmpty() && line.wordSource == LyricSyncWordSource.SMART) {
                line
            } else {
                line.copy(words = tokenizeLine(line.text, granularity), wordSource = LyricSyncWordSource.NONE)
            }
        }
    }

    /** 轻量英文音节切分（用于手动音节打轴模式，保留末尾空格与标点）。 */
    internal fun splitEnglishIntoSyllables(tokenText: String): List<String> {
        val leadingEnd = tokenText.indexOfFirst { it.isLetter() }.takeIf { it >= 0 } ?: return listOf(tokenText)
        val trailingStart = tokenText.indexOfLast { it.isLetter() } + 1
        val leading = tokenText.substring(0, leadingEnd)
        val core = tokenText.substring(leadingEnd, trailingStart)
        val trailing = tokenText.substring(trailingStart)
        if (core.length <= 3) return listOf(tokenText)

        val chunks = mutableListOf<String>()
        val vowels = "aeiouyAEIOUY"
        var start = 0
        var i = 0
        while (i < core.length) {
            if (core[i] in vowels) {
                // 连续元音合并为一个音节核
                while (i + 1 < core.length && core[i + 1] in vowels) i++
                // 后接辅音簇：保留 1 个辅音给下一音节
                val consStart = i + 1
                var consEnd = consStart
                while (consEnd < core.length && core[consEnd] !in vowels) consEnd++
                val consCount = consEnd - consStart
                if (consEnd < core.length) {
                    val splitAt = when {
                        consCount == 0 -> consStart
                        consCount == 1 -> consStart
                        else -> consStart + 1
                    }
                    chunks += core.substring(start, splitAt)
                    start = splitAt
                    i = splitAt - 1
                } else {
                    chunks += core.substring(start)
                    start = core.length
                    break
                }
            }
            i++
        }
        if (start < core.length) {
            if (chunks.isNotEmpty() && core.length - start <= 1) {
                chunks[chunks.lastIndex] = chunks.last() + core.substring(start)
            } else {
                chunks += core.substring(start)
            }
        }
        if (chunks.size <= 1) return listOf(tokenText)
        return chunks.mapIndexed { idx, part ->
            buildString {
                if (idx == 0) append(leading)
                append(part)
                if (idx == chunks.lastIndex) append(trailing)
            }
        }
    }

    // ============ 核心打轴动作（不可变纯函数） ============

    /** 规范化光标到有效范围内。 */
    fun clampCursor(
        lines: List<LyricSyncDraftLine>,
        cursor: LyricSyncCursor,
        granularity: LyricSyncGranularity,
    ): LyricSyncCursor {
        if (lines.isEmpty()) return LyricSyncCursor(0, 0)
        val li = cursor.lineIndex.coerceIn(0, lines.lastIndex)
        if (granularity == LyricSyncGranularity.LINE) return LyricSyncCursor(li, 0)
        val words = lines[li].words.ifEmpty { tokenizeLine(lines[li].text, granularity) }
        val wi = if (words.isEmpty()) 0 else cursor.wordIndex.coerceIn(0, words.lastIndex)
        return LyricSyncCursor(li, wi)
    }

    /**
     * 在当前光标处打下时间戳 [timestampMs] 并自动推进。
     *
     * 同时自动收口上一行 / 上一词的 `endMs`，保证时间轴连续且不重叠。
     */
    fun stampAt(
        lines: List<LyricSyncDraftLine>,
        cursor: LyricSyncCursor,
        timestampMs: Long,
        granularity: LyricSyncGranularity,
        autoAdvance: Boolean = true,
    ): LyricSyncStepResult {
        if (lines.isEmpty()) {
            return LyricSyncStepResult(lines, LyricSyncCursor(0, 0), null, completed = true)
        }
        val ts = timestampMs.coerceAtLeast(0L)
        val mutable = lines.toMutableList()
        val safeCursor = clampCursor(mutable, cursor, granularity)
        val li = safeCursor.lineIndex

        if (granularity == LyricSyncGranularity.LINE) {
            val current = mutable[li]
            // 收口上一行
            if (li > 0) {
                val prev = mutable[li - 1]
                val prevStart = prev.startMs
                if (prevStart != null && ts > prevStart && (prev.endMs == null || prev.endMs > ts)) {
                    mutable[li - 1] = prev.copy(endMs = ts)
                }
            }
            val clearedEnd = current.endMs?.takeIf { it > ts }
            mutable[li] = current.copy(startMs = ts, endMs = clearedEnd)
            val completed = li >= mutable.lastIndex
            val nextCursor = if (autoAdvance && !completed) {
                LyricSyncCursor(li + 1, 0)
            } else {
                LyricSyncCursor(li, 0)
            }
            return LyricSyncStepResult(
                lines = mutable,
                cursor = nextCursor,
                stampedMs = ts,
                completed = completed,
            )
        }

        // WORD / SYLLABLE 模式
        val current = mutable[li]
        val words = (if (current.words.isNotEmpty() && current.wordSource != LyricSyncWordSource.SMART) {
            current.words
        } else if (current.words.isNotEmpty()) {
            current.words
        } else {
            tokenizeLine(current.text, granularity)
        }).toMutableList()

        if (words.isEmpty()) {
            // 空词行退化为行级打点
            return stampAt(lines, safeCursor, ts, LyricSyncGranularity.LINE, autoAdvance)
        }

        val wi = safeCursor.wordIndex.coerceIn(0, words.lastIndex)
        val prevWordInLine = if (wi > 0) words[wi - 1] else null
        if (prevWordInLine != null && prevWordInLine.beginMs != null && ts > prevWordInLine.beginMs) {
            words[wi - 1] = prevWordInLine.copy(endMs = max(prevWordInLine.beginMs + MIN_SEGMENT_MS, ts))
        }

        // 如果从上一行跨过来打本行第一个词，收口上一行的尾词与行尾
        if (wi == 0 && li > 0) {
            val prevLine = mutable[li - 1]
            val prevWords = prevLine.words.toMutableList()
            if (prevWords.isNotEmpty()) {
                val last = prevWords.last()
                if (last.beginMs != null && (last.endMs == null || last.endMs > ts)) {
                    prevWords[prevWords.lastIndex] = last.copy(endMs = max(last.beginMs, ts))
                }
            }
            val newPrevEnd = if (prevLine.startMs != null && ts > prevLine.startMs) {
                if (prevLine.endMs == null || prevLine.endMs > ts) ts else prevLine.endMs
            } else {
                prevLine.endMs
            }
            mutable[li - 1] = prevLine.copy(words = prevWords, endMs = newPrevEnd)
        }

        val targetWord = words[wi]
        val keptEnd = targetWord.endMs?.takeIf { it > ts }
        words[wi] = targetWord.copy(
            beginMs = ts,
            endMs = keptEnd,
            source = LyricSyncWordSource.MANUAL,
        )

        val newLineStart = if (wi == 0 || current.startMs == null || ts < current.startMs) ts else current.startMs
        mutable[li] = current.copy(
            startMs = newLineStart,
            words = words,
            wordSource = LyricSyncWordSource.MANUAL,
        )

        var completed = false
        val nextCursor = if (!autoAdvance) {
            LyricSyncCursor(li, wi)
        } else if (wi < words.lastIndex) {
            LyricSyncCursor(li, wi + 1)
        } else if (li < mutable.lastIndex) {
            val nextLine = mutable[li + 1]
            val ensuredWords = nextLine.words.ifEmpty { tokenizeLine(nextLine.text, granularity) }
            if (nextLine.words.isEmpty() && ensuredWords.isNotEmpty()) {
                mutable[li + 1] = nextLine.copy(words = ensuredWords)
            }
            LyricSyncCursor(li + 1, 0)
        } else {
            completed = true
            LyricSyncCursor(li, wi)
        }

        return LyricSyncStepResult(
            lines = mutable,
            cursor = nextCursor,
            stampedMs = ts,
            completed = completed,
        )
    }

    /** 显式收口当前行（及最后一个已打点词）的结束时间戳（对应 Enter / 标定收尾）。 */
    fun stampLineEnd(
        lines: List<LyricSyncDraftLine>,
        cursor: LyricSyncCursor,
        timestampMs: Long,
        advanceToNextLine: Boolean = true,
    ): LyricSyncStepResult {
        if (lines.isEmpty()) return LyricSyncStepResult(lines, cursor, null, completed = true)
        val li = cursor.lineIndex.coerceIn(0, lines.lastIndex)
        val current = lines[li]
        val startMs = current.startMs ?: timestampMs
        val endMs = max(startMs + MIN_SEGMENT_MS, timestampMs)
        val updatedWords = if (current.words.isNotEmpty()) {
            val lastTimedIdx = current.words.indexOfLast { it.beginMs != null }
            if (lastTimedIdx >= 0) {
                current.words.toMutableList().apply {
                    val last = this[lastTimedIdx]
                    this[lastTimedIdx] = last.copy(endMs = max(last.beginMs ?: endMs, endMs))
                }
            } else {
                current.words
            }
        } else {
            current.words
        }
        val mutable = lines.toMutableList()
        mutable[li] = current.copy(startMs = startMs, endMs = endMs, words = updatedWords)
        val completed = li >= mutable.lastIndex
        val nextCursor = if (advanceToNextLine && !completed) LyricSyncCursor(li + 1, 0) else LyricSyncCursor(li, 0)
        return LyricSyncStepResult(
            lines = mutable,
            cursor = nextCursor,
            stampedMs = endMs,
            completed = completed,
        )
    }

    /**
     * 回退一步并撤销上一个时间戳（对应 LySy 的 Back / Shift+Space）。
     *
     * 返回建议回滚试听的播放位置（前滚 [DEFAULT_PREROLL_MS]），便于立即重打。
     */
    fun stepBackAndUndo(
        lines: List<LyricSyncDraftLine>,
        cursor: LyricSyncCursor,
        granularity: LyricSyncGranularity,
    ): LyricSyncStepResult {
        if (lines.isEmpty()) return LyricSyncStepResult(lines, LyricSyncCursor(0, 0), null)
        val mutable = lines.toMutableList()
        val safeCursor = clampCursor(mutable, cursor, granularity)

        if (granularity == LyricSyncGranularity.LINE) {
            val targetIdx = when {
                safeCursor.lineIndex > 0 && !mutable[safeCursor.lineIndex].isTimed -> safeCursor.lineIndex - 1
                mutable[safeCursor.lineIndex].isTimed -> safeCursor.lineIndex
                safeCursor.lineIndex > 0 -> safeCursor.lineIndex - 1
                else -> 0
            }
            val cleared = mutable[targetIdx]
            mutable[targetIdx] = cleared.copy(startMs = null, endMs = null)
            val prevAnchor = (targetIdx - 1 downTo 0).firstNotNullOfOrNull { mutable[it].startMs }
            val seekMs = prevAnchor?.let { (it - DEFAULT_PREROLL_MS).coerceAtLeast(0L) } ?: 0L
            return LyricSyncStepResult(
                lines = mutable,
                cursor = LyricSyncCursor(targetIdx, 0),
                stampedMs = null,
                suggestedSeekMs = seekMs,
            )
        }

        // WORD / SYLLABLE 模式
        var targetLineIdx = safeCursor.lineIndex
        var targetWordIdx = safeCursor.wordIndex
        val curWords = mutable[targetLineIdx].words
        val curTimed = curWords.getOrNull(targetWordIdx)?.isTimed == true
        if (!curTimed) {
            if (targetWordIdx > 0) {
                targetWordIdx -= 1
            } else if (targetLineIdx > 0) {
                targetLineIdx -= 1
                val prevWords = mutable[targetLineIdx].words
                targetWordIdx = (prevWords.size - 1).coerceAtLeast(0)
            }
        }

        val line = mutable[targetLineIdx]
        val words = line.words.toMutableList()
        var seekAnchor: Long? = null
        if (words.isNotEmpty() && targetWordIdx in words.indices) {
            val w = words[targetWordIdx]
            seekAnchor = w.beginMs
            words[targetWordIdx] = w.copy(beginMs = null, endMs = null, source = LyricSyncWordSource.NONE)
            val anyTimed = words.any { it.beginMs != null }
            val firstTimedMs = words.firstOrNull { it.beginMs != null }?.beginMs
            mutable[targetLineIdx] = line.copy(
                words = words,
                startMs = if (targetWordIdx == 0 && !anyTimed) null else firstTimedMs ?: line.startMs,
                wordSource = if (anyTimed) LyricSyncWordSource.MANUAL else LyricSyncWordSource.NONE,
            )
        } else {
            seekAnchor = line.startMs
            mutable[targetLineIdx] = line.copy(startMs = null, endMs = null)
        }

        val fallbackAnchor = seekAnchor
            ?: (targetLineIdx - 1 downTo 0).firstNotNullOfOrNull { mutable[it].startMs }
        val seekMs = fallbackAnchor?.let { (it - DEFAULT_PREROLL_MS).coerceAtLeast(0L) } ?: 0L
        return LyricSyncStepResult(
            lines = mutable,
            cursor = LyricSyncCursor(targetLineIdx, targetWordIdx),
            stampedMs = null,
            suggestedSeekMs = seekMs,
        )
    }

    /** 微调当前行或当前词的时间戳（[deltaMs] 可正可负）。 */
    fun nudgeTimestamp(
        lines: List<LyricSyncDraftLine>,
        cursor: LyricSyncCursor,
        granularity: LyricSyncGranularity,
        deltaMs: Long,
    ): List<LyricSyncDraftLine> {
        if (lines.isEmpty() || deltaMs == 0L) return lines
        val li = cursor.lineIndex.coerceIn(0, lines.lastIndex)
        val line = lines[li]
        val mutable = lines.toMutableList()
        if (granularity == LyricSyncGranularity.LINE || line.words.isEmpty()) {
            val start = line.startMs ?: return lines
            val nextStart = (start + deltaMs).coerceAtLeast(0L)
            val shift = nextStart - start
            val shiftedWords = line.words.map { w ->
                w.copy(
                    beginMs = w.beginMs?.let { (it + shift).coerceAtLeast(0L) },
                    endMs = w.endMs?.let { (it + shift).coerceAtLeast(0L) },
                )
            }
            mutable[li] = line.copy(
                startMs = nextStart,
                endMs = line.endMs?.let { max(nextStart, it + shift) },
                words = shiftedWords,
            )
        } else {
            val wi = cursor.wordIndex.coerceIn(0, line.words.lastIndex)
            val words = line.words.toMutableList()
            val w = words[wi]
            val begin = w.beginMs ?: return lines
            val nextBegin = (begin + deltaMs).coerceAtLeast(0L)
            val nextEnd = w.endMs?.let { max(nextBegin + MIN_SEGMENT_MS, it + deltaMs) }
            words[wi] = w.copy(beginMs = nextBegin, endMs = nextEnd, source = LyricSyncWordSource.MANUAL)
            mutable[li] = line.copy(
                startMs = if (wi == 0) nextBegin else line.startMs,
                words = words,
                wordSource = LyricSyncWordSource.MANUAL,
            )
        }
        return mutable
    }

    /** 清除单行的时间戳（保留歌词文本与翻译）。 */
    fun clearLineTiming(
        lines: List<LyricSyncDraftLine>,
        index: Int,
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncDraftLine> {
        if (index !in lines.indices) return lines
        val mutable = lines.toMutableList()
        val line = mutable[index]
        mutable[index] = line.copy(
            startMs = null,
            endMs = null,
            words = line.words.map { it.copy(beginMs = null, endMs = null, source = LyricSyncWordSource.NONE) }
                .ifEmpty { tokenizeLine(line.text, granularity) },
            wordSource = LyricSyncWordSource.NONE,
        )
        return mutable
    }

    /** 清除全曲所有时间戳。 */
    fun clearAllTiming(
        lines: List<LyricSyncDraftLine>,
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncDraftLine> = lines.mapIndexed { i, _ -> clearLineTiming(lines, i, granularity)[i] }

    // ============ 智能逐字歌词深度融合 ============

    /**
     * 对所有已打行轴但未手打逐字的行运行 [SmartKaraokeLrcSynthesizer]。
     *
     * @param overwriteManual 为 true 时覆盖手打逐字，默认 false 保护用户手工成果。
     */
    fun smartSynthesizeAll(
        lines: List<LyricSyncDraftLine>,
        overwriteManual: Boolean = false,
    ): LyricSyncSmartResult {
        val timedIndices = lines.indices.filter { lines[it].startMs != null }
        if (timedIndices.isEmpty()) {
            return LyricSyncSmartResult(lines, updatedLineCount = 0, anomalies = emptyMap())
        }

        val syncedInput = timedIndices.map { idx ->
            val line = lines[idx]
            val keepWords = !overwriteManual && line.wordSource == LyricSyncWordSource.MANUAL && line.hasCompleteWordTiming
            SyncedLyricLine(
                time = line.startMs!!,
                text = line.text,
                endTime = line.endMs,
                translation = line.translation,
                romanization = line.romanization,
                words = if (keepWords) {
                    line.words.mapNotNull { w ->
                        val b = w.beginMs ?: return@mapNotNull null
                        SyncedLyricLine.SyncedWord(w.text, b, max(b, w.endMs ?: b))
                    }
                } else {
                    emptyList()
                },
                alignment = line.alignment,
                isBackground = line.isBackground,
                agentId = line.agentId,
            )
        }

        val report = SmartKaraokeLrcSynthesizer.synthesizeWithReport(syncedInput)
        val mutable = lines.toMutableList()
        var updatedCount = 0

        report.lines.forEachIndexed { compactIdx, synthesized ->
            val origIdx = timedIndices[compactIdx]
            val orig = mutable[origIdx]
            val keepManual = !overwriteManual && orig.wordSource == LyricSyncWordSource.MANUAL && orig.hasCompleteWordTiming
            if (!keepManual && synthesized.words.isNotEmpty()) {
                mutable[origIdx] = orig.copy(
                    words = synthesized.words.map { w ->
                        LyricSyncWord(
                            id = allocateId(),
                            text = w.text,
                            beginMs = w.beginTime,
                            endMs = max(w.beginTime, w.endTime),
                            source = LyricSyncWordSource.SMART,
                        )
                    },
                    wordSource = LyricSyncWordSource.SMART,
                )
                updatedCount++
            }
        }

        val anomalyMap = report.anomalies.associate { anomaly ->
            timedIndices[anomaly.lineIndex] to anomaly
        }

        return LyricSyncSmartResult(
            lines = mutable,
            updatedLineCount = updatedCount,
            anomalies = anomalyMap,
        )
    }

    /** 利用全曲语速上下文，仅对指定行 [targetIndex] 进行智能逐字补全。 */
    fun smartSynthesizeLine(
        lines: List<LyricSyncDraftLine>,
        targetIndex: Int,
    ): LyricSyncSmartResult {
        if (targetIndex !in lines.indices || lines[targetIndex].startMs == null) {
            return LyricSyncSmartResult(lines, updatedLineCount = 0, anomalies = detectAnomalies(lines))
        }
        val full = smartSynthesizeAll(lines, overwriteManual = true)
        val mutable = lines.toMutableList()
        val updatedLine = full.lines[targetIndex]
        val changed = updatedLine.words.isNotEmpty()
        if (changed) {
            mutable[targetIndex] = updatedLine
        }
        return LyricSyncSmartResult(
            lines = mutable,
            updatedLineCount = if (changed) 1 else 0,
            anomalies = detectAnomalies(mutable),
        )
    }

    /** 仅清除智能合成的逐字时间，完整保留行轴与手打逐字。 */
    fun clearSmartWords(
        lines: List<LyricSyncDraftLine>,
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncDraftLine> = lines.map { line ->
        if (line.wordSource == LyricSyncWordSource.SMART) {
            line.copy(
                words = tokenizeLine(line.text, granularity),
                wordSource = LyricSyncWordSource.NONE,
            )
        } else {
            line
        }
    }

    /** 检测异常超长歌词行（映射回原始草稿行下标）。 */
    fun detectAnomalies(lines: List<LyricSyncDraftLine>): Map<Int, LongLineAnomaly> {
        val timedIndices = lines.indices.filter { lines[it].startMs != null }
        if (timedIndices.isEmpty()) return emptyMap()
        val synced = timedIndices.map { idx ->
            val l = lines[idx]
            SyncedLyricLine(
                time = l.startMs!!,
                text = l.text,
                endTime = l.endMs,
                words = emptyList(),
            )
        }
        return SmartKaraokeLrcSynthesizer.detectLongLineAnomalies(synced).associate { a ->
            timedIndices[a.lineIndex] to a
        }
    }

    /** 按预期歌唱时长一键截断异常超长行的尾部留白。 */
    fun clampAnomalyTail(
        lines: List<LyricSyncDraftLine>,
        index: Int,
        anomaly: LongLineAnomaly,
    ): List<LyricSyncDraftLine> {
        if (index !in lines.indices) return lines
        val line = lines[index]
        val startMs = line.startMs ?: return lines
        val clampedEnd = startMs + (anomaly.expectedSingMs * 1.15f).toLong().coerceAtLeast(600L)
        val clampedWords = line.words.map { w ->
            val b = w.beginMs ?: return@map w
            val e = w.endMs ?: return@map w
            if (b > clampedEnd) {
                w.copy(beginMs = clampedEnd - MIN_SEGMENT_MS, endMs = clampedEnd)
            } else if (e > clampedEnd) {
                w.copy(endMs = clampedEnd)
            } else {
                w
            }
        }
        return lines.toMutableList().apply {
            this[index] = line.copy(endMs = clampedEnd, words = clampedWords)
        }
    }

    // ============ 行编辑操作（LySy 核心能力） ============

    fun updateLineText(
        lines: List<LyricSyncDraftLine>,
        index: Int,
        newText: String,
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncDraftLine> {
        if (index !in lines.indices) return lines
        val line = lines[index]
        if (line.text == newText) return lines
        return lines.toMutableList().apply {
            this[index] = line.copy(
                text = newText,
                words = tokenizeLine(newText, granularity),
                wordSource = LyricSyncWordSource.NONE,
            )
        }
    }

    fun updateLineTranslation(
        lines: List<LyricSyncDraftLine>,
        index: Int,
        translation: String?,
    ): List<LyricSyncDraftLine> {
        if (index !in lines.indices) return lines
        return lines.toMutableList().apply {
            this[index] = this[index].copy(translation = translation?.takeIf { it.isNotBlank() })
        }
    }

    fun cycleAlignment(lines: List<LyricSyncDraftLine>, index: Int): List<LyricSyncDraftLine> {
        if (index !in lines.indices) return lines
        val cur = lines[index]
        val (nextAlign, nextAgent) = when (cur.alignment) {
            LyricAlignment.UNSPECIFIED -> if (cur.agentId == "v1000") {
                LyricAlignment.START to "v1"
            } else {
                LyricAlignment.START to "v1"
            }
            LyricAlignment.START -> LyricAlignment.END to "v2"
            LyricAlignment.END -> LyricAlignment.UNSPECIFIED to null
        }
        return lines.toMutableList().apply {
            this[index] = cur.copy(alignment = nextAlign, agentId = nextAgent)
        }
    }

    fun toggleBackground(lines: List<LyricSyncDraftLine>, index: Int): List<LyricSyncDraftLine> {
        if (index !in lines.indices) return lines
        return lines.toMutableList().apply {
            this[index] = this[index].copy(isBackground = !this[index].isBackground)
        }
    }

    fun insertLineAfter(
        lines: List<LyricSyncDraftLine>,
        afterIndex: Int,
        text: String = "",
        granularity: LyricSyncGranularity = LyricSyncGranularity.WORD,
    ): List<LyricSyncDraftLine> {
        val insertAt = (afterIndex + 1).coerceIn(0, lines.size)
        return lines.toMutableList().apply {
            add(
                insertAt,
                LyricSyncDraftLine(
                    id = allocateId(),
                    text = text,
                    words = tokenizeLine(text, granularity),
                ),
            )
        }
    }

    fun removeLine(lines: List<LyricSyncDraftLine>, index: Int): List<LyricSyncDraftLine> {
        if (index !in lines.indices) return lines
        return lines.toMutableList().apply { removeAt(index) }
    }

    fun moveLine(lines: List<LyricSyncDraftLine>, fromIndex: Int, toIndex: Int): List<LyricSyncDraftLine> {
        if (fromIndex !in lines.indices || toIndex !in lines.indices || fromIndex == toIndex) return lines
        return lines.toMutableList().apply {
            val item = removeAt(fromIndex)
            add(toIndex, item)
        }
    }

    /** 按时间升序整理已打轴行（未打轴行保持在末尾原序）。 */
    fun sortByTimestamp(lines: List<LyricSyncDraftLine>): List<LyricSyncDraftLine> {
        val timed = lines.filter { it.startMs != null }.sortedBy { it.startMs }
        val untimed = lines.filter { it.startMs == null }
        return timed + untimed
    }

    // ============ 转换与多格式导出 ============

    /** 将已打轴草稿转化为宿主标准 [SyncedLyricLine] 列表。 */
    fun toSyncedLyricLines(
        lines: List<LyricSyncDraftLine>,
        trackDurationMs: Long = 0L,
    ): List<SyncedLyricLine> {
        val timed = lines.filter { it.startMs != null }.sortedBy { it.startMs }
        return timed.mapIndexed { i, line ->
            val startMs = line.startMs!!.coerceAtLeast(0L)
            val nextStartMs = timed.getOrNull(i + 1)?.startMs?.takeIf { it > startMs }
            val lastWordEnd = line.words.lastOrNull { it.endMs != null }?.endMs?.takeIf { it > startMs }
            val endMs = line.endMs?.takeIf { it > startMs }
                ?: lastWordEnd
                ?: nextStartMs
                ?: trackDurationMs.takeIf { it > startMs }
                ?: (startMs + DEFAULT_LAST_LINE_DURATION_MS)

            val syncedWords = if (line.words.any { it.beginMs != null }) {
                val timedWords = line.words.filter { it.beginMs != null }
                timedWords.mapIndexed { wi, w ->
                    val wb = w.beginMs!!.coerceAtLeast(startMs)
                    val nextWb = timedWords.getOrNull(wi + 1)?.beginMs?.takeIf { it > wb }
                    val we = w.endMs?.takeIf { it >= wb }
                        ?: nextWb
                        ?: endMs.takeIf { it >= wb }
                        ?: (wb + MIN_SEGMENT_MS)
                    SyncedLyricLine.SyncedWord(
                        text = w.text,
                        beginTime = wb,
                        endTime = max(wb, we),
                    )
                }
            } else {
                emptyList()
            }

            SyncedLyricLine(
                time = startMs,
                text = line.text,
                endTime = max(startMs, endMs),
                translation = line.translation,
                romanization = line.romanization,
                words = syncedWords,
                alignment = line.alignment,
                isBackground = line.isBackground,
                agentId = line.agentId,
            )
        }
    }

    /** 导出为指定格式文本。 */
    fun export(
        lines: List<LyricSyncDraftLine>,
        format: LyricSyncExportFormat,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        trackDurationMs: Long = 0L,
        includeHeaderTags: Boolean = true,
    ): String {
        val synced = toSyncedLyricLines(lines, trackDurationMs)
        return when (format) {
            LyricSyncExportFormat.LRC -> buildString {
                if (includeHeaderTags) appendLrcHeader(title, artist, album)
                append(TtmlSerializer.toLrc(synced).trimEnd())
            }
            LyricSyncExportFormat.ELRC -> buildString {
                if (includeHeaderTags) appendLrcHeader(title, artist, album)
                for (line in synced) {
                    append(formatLrcTag(line.time))
                    if (line.words.isNotEmpty()) {
                        for (w in line.words) {
                            append(formatEnhancedWordTag(w.beginTime))
                            append(w.text)
                        }
                        val lastEnd = line.words.last().endTime
                        if (lastEnd > line.words.last().beginTime) {
                            append(formatEnhancedWordTag(lastEnd))
                        }
                    } else {
                        append(line.text)
                    }
                    appendLine()
                }
            }.trimEnd()
            LyricSyncExportFormat.TTML -> TtmlSerializer.serialize(synced, title = title, artist = artist)
            LyricSyncExportFormat.SRT -> buildString {
                synced.forEachIndexed { idx, line ->
                    val begin = formatSrtTime(line.time)
                    val end = formatSrtTime(max(line.time + 100L, line.endTime ?: (line.time + DEFAULT_LAST_LINE_DURATION_MS)))
                    appendLine(idx + 1)
                    appendLine("$begin --> $end")
                    appendLine(line.text)
                    if (!line.translation.isNullOrBlank()) {
                        appendLine(line.translation)
                    }
                    appendLine()
                }
            }.trimEnd()
            LyricSyncExportFormat.JSON -> prettyJson.encodeToString(synced)
        }
    }

    private fun StringBuilder.appendLrcHeader(title: String?, artist: String?, album: String?) {
        if (!title.isNullOrBlank()) appendLine("[ti:$title]")
        if (!artist.isNullOrBlank()) appendLine("[ar:$artist]")
        if (!album.isNullOrBlank()) appendLine("[al:$album]")
        if (!title.isNullOrBlank() || !artist.isNullOrBlank() || !album.isNullOrBlank()) {
            appendLine("[by:CPPlayer Lyric Sync Studio]")
        }
    }

    /** 格式化 `[mm:ss.xx]`。 */
    fun formatLrcTag(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val m = safe / 60_000L
        val s = (safe % 60_000L) / 1_000L
        val cs = (safe % 1_000L) / 10L
        return "[${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}.${cs.toString().padStart(2, '0')}]"
    }

    /** 格式化 `<mm:ss.xx>`。 */
    private fun formatEnhancedWordTag(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val m = safe / 60_000L
        val s = (safe % 60_000L) / 1_000L
        val cs = (safe % 1_000L) / 10L
        return "<${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}.${cs.toString().padStart(2, '0')}>"
    }

    /** 格式化 `HH:MM:SS,mmm`。 */
    private fun formatSrtTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val h = safe / 3_600_000L
        val m = (safe % 3_600_000L) / 60_000L
        val s = (safe % 60_000L) / 1_000L
        val rem = safe % 1_000L
        return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')},${rem.toString().padStart(3, '0')}"
    }

    /** UI 展示用紧凑时间码（`mm:ss.xx`）。 */
    fun formatDisplayTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val m = safe / 60_000L
        val s = (safe % 60_000L) / 1_000L
        val cs = (safe % 1_000L) / 10L
        return "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}.${cs.toString().padStart(2, '0')}"
    }

    private val TIME_TAG_REGEX = Regex("""\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?\]""")
    private val INLINE_ROLE_PREFIX_REGEX = Regex("""^\s*\[(v1|v2|v1000|l|r|left|right|duet|bg|backing|all|chorus|group)]\s*""", RegexOption.IGNORE_CASE)
    private val SRT_RANGE_REGEX = Regex("""(\d{2}:\d{2}:\d{2}[,.]\d{1,3})\s*-->\s*(\d{2}:\d{2}:\d{2}[,.]\d{1,3})""")
    private val SRT_TIME_REGEX = Regex("""(\d{2}):(\d{2}):(\d{2})[,.](\d{1,3})""")
}
