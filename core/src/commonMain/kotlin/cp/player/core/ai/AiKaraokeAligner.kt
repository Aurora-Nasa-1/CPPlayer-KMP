package cp.player.core.ai

import cp.player.core.lyrics.LyricToken
import cp.player.core.lyrics.RubyText
import cp.player.core.lyrics.SmartKaraokeLrcSynthesizer
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.stableHash64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * 多模态 AI 逐字歌词对齐的纯逻辑引擎（提示词构建、JSON 解析、文本守恒与时间戳校直）。
 *
 * 与网络/文件 IO 解耦，保证可在无外部环境的单测中验证全部边界与不变量：
 * 1. **文本绝对守恒**：对齐后的每行 `words.joinToString("") { it.text }` 必须与对应展示文本完全一致；
 * 2. **时间严格单调**：同句内 `0 <= beginTime < endTime` 且 `words[i].beginTime >= words[i-1].endTime`；
 * 3. **行界保护**：末字不越过下一行起点，同时在合理漂移窗口内修正原 LRC 行首的起音偏差。
 */
object AiKaraokeAligner {

    private const val MAX_LINE_START_DRIFT_MS = 3_000L
    private const val NEXT_LINE_GUARD_MS = 20L
    private const val DEFAULT_LINE_SPAN_MS = 6_000L

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        allowTrailingComma = true
    }

    data class AlignmentStats(
        val alignedLineCount: Int,
        val totalCandidateLineCount: Int,
    )

    data class AlignmentOutput(
        val lines: List<SyncedLyricLine>,
        val stats: AlignmentStats,
    )

    internal data class ParsedWordTiming(
        val text: String,
        val beginTime: Long,
        val endTime: Long,
    )

    internal data class ParsedLineAlignment(
        val index: Int,
        val words: List<ParsedWordTiming>,
    )

    /**
     * 计算基础歌词列表的内容摘要（用于缓存键，歌词内容或行时间戳变化时自动失效）。
     */
    fun computeLyricsDigest(lines: List<SyncedLyricLine>): String {
        val canonical = buildString {
            for (line in lines) {
                append(line.time)
                append('|')
                append(line.endTime ?: -1L)
                append('|')
                append(line.text)
                append('\n')
            }
        }
        return stableHash64(canonical)
    }

    /**
     * 构建发送给多模态音频模型的系统指令。
     */
    fun systemPrompt(): String =
        "You are a precision vocal-to-lyrics forced alignment engine for karaoke playback. " +
            "Listen carefully to the actual singing vocals in the provided audio (not instrumental intros or echoes) " +
            "and determine exact millisecond start/end timestamps (b, e) for every token in each lyric line. " +
            "Account for vocal onset, sustained notes, melisma, breath pauses, and syncopation, " +
            "and refine slight LRC line-start timing errors when the vocals clearly enter earlier or later. " +
            "Return ONLY a single valid JSON object with no markdown commentary."

    /**
     * 构建包含曲目信息、近似行区间与预切分音节 token 的用户提示词。
     */
    fun buildPrompt(
        title: String,
        artist: String,
        durationMs: Long,
        lines: List<SyncedLyricLine>,
    ): String {
        val lineEntries = buildJsonArray {
            lines.forEachIndexed { index, line ->
                if (line.text.isBlank()) return@forEachIndexed
                val baseText = baseDisplayText(line.text)
                val tokens = SmartKaraokeLrcSynthesizer.tokenize(baseText)
                if (tokens.isEmpty()) return@forEachIndexed
                val approxEnd = approximateLineEndMs(lines, index, durationMs)
                add(buildJsonObject {
                    put("index", index)
                    put("approxStartMs", line.time)
                    put("approxEndMs", approxEnd)
                    put("tokens", buildJsonArray {
                        for (token in tokens) {
                            add(kotlinx.serialization.json.JsonPrimitive(token.text))
                        }
                    })
                })
            }
        }
        return buildString {
            appendLine("Align the provided audio track to these lyric lines at token granularity.")
            if (title.isNotBlank() || artist.isNotBlank()) {
                appendLine("Track: \"${title.trim()}\" - ${artist.trim()}")
            }
            if (durationMs > 0L) {
                appendLine("DurationMs: $durationMs")
            }
            appendLine()
            appendLine("Input lines (JSON):")
            appendLine(lineEntries.toString())
            appendLine()
            appendLine(
                "Output strict RFC-8259 JSON matching this schema:\n" +
                    "{\"lines\":[{\"index\":0,\"words\":[{\"t\":\"tok\",\"b\":12450,\"e\":12810}]}]}\n" +
                    "Rules:\n" +
                    "1. Keep every line's `index` and emit one entry in `words` for every token in `tokens` in exact order.\n" +
                    "2. `b` (beginMs) and `e` (endMs) must be integer milliseconds aligned to the singing voice in the audio, with b < e.\n" +
                    "3. Do not translate, omit, or paraphrase token text; properly escape any quotes inside `t`.\n" +
                    "4. Output ONLY the raw JSON object (no markdown ``` fences, no comments, no trailing commas)."
            )
        }
    }

    /**
     * 解析模型返回的对齐 JSON，并与原始 [originalLines] 校直合并。
     * 内置容错提取与语法修复，兼容 Markdown 代码块、`<think>` 推理块、尾随逗号、注释、
     * 浮点/字符串毫秒数、顶层数组与截断 JSON 抢救。
     */
    fun parseAndApply(
        rawResponse: String,
        originalLines: List<SyncedLyricLine>,
        durationMs: Long = 0L,
    ): Result<AlignmentOutput> = runCatching {
        val rootElement = parseResilientRootElement(rawResponse)
        val linesArray = extractLinesArray(rootElement)
            ?: throw IllegalArgumentException("对齐结果缺少 lines 数组")

        val parsedByIndex = HashMap<Int, ParsedLineAlignment>(linesArray.size)
        val sequentialFallback = ArrayList<List<ParsedWordTiming>>()
        for (item in linesArray) {
            val lineObj = item as? JsonObject ?: continue
            val parsedLine = parseLineObject(lineObj)
            if (parsedLine != null) {
                parsedByIndex[parsedLine.index] = parsedLine
            } else {
                extractWordsArray(lineObj)?.let { arr ->
                    val words = arr.mapNotNull(::parseWordElement)
                    if (words.isNotEmpty()) sequentialFallback.add(words)
                }
            }
        }

        if (parsedByIndex.isEmpty() && sequentialFallback.isNotEmpty()) {
            val nonBlankIndices = originalLines.indices.filter { originalLines[it].text.isNotBlank() }
            if (sequentialFallback.size == nonBlankIndices.size ||
                sequentialFallback.size <= nonBlankIndices.size
            ) {
                sequentialFallback.forEachIndexed { pos, words ->
                    if (pos < nonBlankIndices.size) {
                        val targetIdx = nonBlankIndices[pos]
                        parsedByIndex[targetIdx] = ParsedLineAlignment(index = targetIdx, words = words)
                    }
                }
            }
        }

        if (parsedByIndex.isEmpty()) {
            throw IllegalArgumentException("模型未返回任何有效的逐字时间戳行")
        }

        val candidateCount = originalLines.count { it.text.isNotBlank() }
        var alignedCount = 0
        var prevLineTime = 0L
        var prevLineEnd = 0L

        val result = originalLines.mapIndexed { index, line ->
            if (line.text.isBlank()) {
                prevLineTime = max(prevLineTime, line.time)
                prevLineEnd = max(prevLineEnd, line.endTime ?: line.time)
                return@mapIndexed line
            }

            val parsed = parsedByIndex[index]
            if (parsed == null || parsed.words.isEmpty()) {
                val safeTime = max(prevLineTime, line.time)
                prevLineTime = safeTime
                prevLineEnd = max(prevLineEnd, line.endTime ?: safeTime)
                return@mapIndexed if (safeTime == line.time) line else line.copy(time = safeTime)
            }

            val nextLineStart = nextNonBlankLineTime(originalLines, index, durationMs)
            val reconciled = reconcileLine(
                line = line,
                parsedWords = parsed.words,
                prevLineTime = prevLineTime,
                prevLineEnd = prevLineEnd,
                nextLineStart = nextLineStart,
            )
            if (reconciled != null) {
                alignedCount++
                prevLineTime = reconciled.time
                prevLineEnd = reconciled.endTime ?: reconciled.words.lastOrNull()?.endTime ?: reconciled.time
                reconciled
            } else {
                val safeTime = max(prevLineTime, line.time)
                prevLineTime = safeTime
                prevLineEnd = max(prevLineEnd, line.endTime ?: safeTime)
                if (safeTime == line.time) line else line.copy(time = safeTime)
            }
        }

        if (alignedCount == 0) {
            throw IllegalStateException("模型返回结果无法匹配任何歌词行")
        }

        AlignmentOutput(
            lines = result,
            stats = AlignmentStats(
                alignedLineCount = alignedCount,
                totalCandidateLineCount = candidateCount,
            ),
        )
    }

    private fun extractLinesArray(rootElement: JsonElement): JsonArray? = when (rootElement) {
        is JsonArray -> rootElement
        is JsonObject -> {
            val preferredKeys = listOf("lines", "lyrics", "aligned", "data", "result", "items")
            preferredKeys.firstNotNullOfOrNull { key -> rootElement[key] as? JsonArray }
                ?: rootElement.values.firstOrNull { it is JsonArray } as? JsonArray
                ?: if (extractWordsArray(rootElement) != null) JsonArray(listOf(rootElement)) else null
        }
        else -> null
    }

    private fun extractWordsArray(obj: JsonObject): JsonArray? =
        obj["words"] as? JsonArray
            ?: obj["w"] as? JsonArray
            ?: obj["tokens"] as? JsonArray
            ?: obj["syllables"] as? JsonArray

    private fun parseLineObject(obj: JsonObject): ParsedLineAlignment? {
        val index = parseIntFlexible(obj["index"])
            ?: parseIntFlexible(obj["i"])
            ?: parseIntFlexible(obj["lineIndex"])
            ?: parseIntFlexible(obj["line"])
            ?: return null
        val wordsArr = extractWordsArray(obj) ?: return null
        val words = ArrayList<ParsedWordTiming>(wordsArr.size)
        for (elem in wordsArr) {
            val w = parseWordElement(elem) ?: continue
            words.add(w)
        }
        return if (words.isEmpty()) null else ParsedLineAlignment(index = index, words = words)
    }

    private fun parseWordElement(elem: JsonElement): ParsedWordTiming? = when (elem) {
        is JsonObject -> {
            val text = elem["t"]?.jsonPrimitive?.contentOrNull
                ?: elem["text"]?.jsonPrimitive?.contentOrNull
                ?: elem["word"]?.jsonPrimitive?.contentOrNull
                ?: elem["token"]?.jsonPrimitive?.contentOrNull
                ?: elem["char"]?.jsonPrimitive?.contentOrNull
                ?: elem["s"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val begin = parseTimestampMs(elem["b"])
                ?: parseTimestampMs(elem["beginTime"])
                ?: parseTimestampMs(elem["beginMs"])
                ?: parseTimestampMs(elem["begin_ms"])
                ?: parseTimestampMs(elem["begin"])
                ?: parseTimestampMs(elem["startTime"])
                ?: parseTimestampMs(elem["startMs"])
                ?: parseTimestampMs(elem["start_ms"])
                ?: parseTimestampMs(elem["start"])
                ?: return null
            val end = parseTimestampMs(elem["e"])
                ?: parseTimestampMs(elem["endTime"])
                ?: parseTimestampMs(elem["endMs"])
                ?: parseTimestampMs(elem["end_ms"])
                ?: parseTimestampMs(elem["end"])
                ?: return null
            val safeBegin = begin.coerceAtLeast(0L)
            val safeEnd = max(safeBegin + 1L, end)
            ParsedWordTiming(text = text, beginTime = safeBegin, endTime = safeEnd)
        }
        is JsonArray -> {
            if (elem.size >= 3) {
                val firstNum = parseTimestampMs(elem[0])
                val secondNum = parseTimestampMs(elem[1])
                val thirdNum = parseTimestampMs(elem[2])
                if (firstNum != null && secondNum != null && thirdNum == null) {
                    val text = runCatching { elem[2].jsonPrimitive.contentOrNull }.getOrNull().orEmpty()
                    val safeBegin = firstNum.coerceAtLeast(0L)
                    ParsedWordTiming(text = text, beginTime = safeBegin, endTime = max(safeBegin + 1L, secondNum))
                } else {
                    val text = runCatching { elem[0].jsonPrimitive.contentOrNull }.getOrNull().orEmpty()
                    val begin = secondNum ?: return null
                    val end = thirdNum ?: return null
                    val safeBegin = begin.coerceAtLeast(0L)
                    ParsedWordTiming(text = text, beginTime = safeBegin, endTime = max(safeBegin + 1L, end))
                }
            } else if (elem.size == 2) {
                val begin = parseTimestampMs(elem[0]) ?: return null
                val end = parseTimestampMs(elem[1]) ?: return null
                val safeBegin = begin.coerceAtLeast(0L)
                ParsedWordTiming(text = "", beginTime = safeBegin, endTime = max(safeBegin + 1L, end))
            } else {
                null
            }
        }
        else -> null
    }

    private fun parseIntFlexible(elem: JsonElement?): Int? =
        parseTimestampMs(elem)?.toInt()

    private fun parseTimestampMs(elem: JsonElement?): Long? {
        val prim = elem as? JsonPrimitive ?: return null
        prim.longOrNull?.let { return it }
        prim.doubleOrNull?.let { d ->
            if (d.isFinite()) return d.roundToLong()
        }
        val raw = prim.contentOrNull?.trim()?.removeSuffix("ms")?.trim() ?: return null
        if (raw.isEmpty()) return null
        raw.toLongOrNull()?.let { return it }
        raw.toDoubleOrNull()?.let { d ->
            if (d.isFinite()) return d.roundToLong()
        }
        if (raw.contains(':')) {
            return parseClockTimestampMs(raw)
        }
        return null
    }

    private fun parseClockTimestampMs(text: String): Long? {
        val parts = text.split(':')
        if (parts.size !in 2..3) return null
        val secondsPart = parts.last().toDoubleOrNull() ?: return null
        val minutes = parts[parts.size - 2].toLongOrNull() ?: return null
        val hours = if (parts.size == 3) (parts[0].toLongOrNull() ?: return null) else 0L
        if (!secondsPart.isFinite() || minutes < 0L || hours < 0L) return null
        return ((hours * 3600L + minutes * 60L) * 1000.0 + secondsPart * 1000.0).roundToLong()
    }

    private fun reconcileLine(
        line: SyncedLyricLine,
        parsedWords: List<ParsedWordTiming>,
        prevLineTime: Long,
        prevLineEnd: Long,
        nextLineStart: Long,
    ): SyncedLyricLine? {
        val baseText = baseDisplayText(line.text)
        val rawTokens = SmartKaraokeLrcSynthesizer.tokenize(baseText)
        if (rawTokens.isEmpty()) return null

        val mapped = mapTokens(rawTokens, parsedWords, line.time, nextLineStart)
            ?: return null

        val normalized = normalizeWordTimings(
            words = mapped,
            originalLineTime = line.time,
            prevLineTime = prevLineTime,
            prevLineEnd = prevLineEnd,
            nextLineStart = nextLineStart,
        )
        if (normalized.isEmpty()) return null

        val firstBegin = normalized.first().beginTime
        val adjustedLineTime = if (
            kotlin.math.abs(firstBegin - line.time) <= MAX_LINE_START_DRIFT_MS &&
            firstBegin >= prevLineTime
        ) {
            min(line.time.coerceAtLeast(prevLineTime), firstBegin)
        } else {
            line.time.coerceAtLeast(prevLineTime)
        }

        return line.copy(
            time = adjustedLineTime,
            endTime = normalized.last().endTime,
            words = normalized,
        )
    }

    private fun mapTokens(
        rawTokens: List<LyricToken>,
        parsedWords: List<ParsedWordTiming>,
        originalLineTime: Long,
        nextLineStart: Long,
    ): List<SyncedLyricLine.SyncedWord>? {
        // 策略 1：token 数量完全一致（且文本匹配或模型按无文本 [b, e] 数组返回）
        if (parsedWords.size == rawTokens.size) {
            val textMatches = parsedWords.indices.all { idx ->
                val aiText = parsedWords[idx].text
                aiText.isEmpty() || normalizeComparable(aiText) == normalizeComparable(rawTokens[idx].text)
            }
            if (textMatches) {
                return rawTokens.mapIndexed { idx, token ->
                    val w = parsedWords[idx]
                    SyncedLyricLine.SyncedWord(
                        text = token.text,
                        beginTime = w.beginTime,
                        endTime = w.endTime,
                    )
                }
            }
        }

        // 策略 2：模型省略了纯标点 token，但发音 token 数量一致
        val pronouncedIndices = rawTokens.indices.filter { rawTokens[it].isPronounced }
        if (parsedWords.size == pronouncedIndices.size && pronouncedIndices.isNotEmpty()) {
            val textMatches = pronouncedIndices.indices.all { k ->
                val aiText = parsedWords[k].text
                aiText.isEmpty() || normalizeComparable(aiText) == normalizeComparable(rawTokens[pronouncedIndices[k]].text)
            }
            if (textMatches) {
                val out = ArrayList<SyncedLyricLine.SyncedWord>(rawTokens.size)
                var pronouncedCursor = 0
                var lastEnd = originalLineTime
                for (token in rawTokens) {
                    if (token.isPronounced) {
                        val w = parsedWords[pronouncedCursor++]
                        out += SyncedLyricLine.SyncedWord(token.text, w.beginTime, w.endTime)
                        lastEnd = w.endTime
                    } else {
                        out += SyncedLyricLine.SyncedWord(token.text, lastEnd, lastEnd + 1L)
                        lastEnd += 1L
                    }
                }
                return out
            }
        }

        // 策略 3：拼接去空白后字符序列一致（模型把词拆细或合并了），按字符时间线重投影到 rawTokens
        val rawNoSpace = rawTokens.joinToString("") { normalizeComparable(it.text) }
        val aiNoSpace = parsedWords.joinToString("") { normalizeComparable(it.text) }
        if (rawNoSpace.isNotEmpty() && rawNoSpace == aiNoSpace) {
            return projectByCharacterTimeline(rawTokens, parsedWords, originalLineTime)
        }

        // 策略 4：若整句有较高字符重合度或时间戳区间合理，取 AI 识别到的起止歌唱窗口按 token 权重平摊
        val similarity = trigramOrCharOverlap(rawNoSpace, aiNoSpace)
        if (similarity >= 0.5f || parsedWords.all { it.text.isEmpty() }) {
            val spanStart = parsedWords.first().beginTime
            val spanEnd = parsedWords.last().endTime.coerceAtMost((nextLineStart - NEXT_LINE_GUARD_MS).coerceAtLeast(spanStart + rawTokens.size))
            if (spanEnd > spanStart) {
                return distributeTokensAcrossSpan(rawTokens, spanStart, spanEnd)
            }
        }

        return null
    }

    private fun projectByCharacterTimeline(
        rawTokens: List<LyricToken>,
        parsedWords: List<ParsedWordTiming>,
        fallbackStart: Long,
    ): List<SyncedLyricLine.SyncedWord> {
        val charBegins = mutableListOf<Long>()
        val charEnds = mutableListOf<Long>()
        for (w in parsedWords) {
            val compact = normalizeComparable(w.text)
            if (compact.isEmpty()) continue
            val totalDur = (w.endTime - w.beginTime).coerceAtLeast(compact.length.toLong())
            val n = compact.length
            for (k in 0 until n) {
                val cBegin = w.beginTime + (totalDur * k) / n
                val cEnd = max(cBegin + 1L, w.beginTime + (totalDur * (k + 1)) / n)
                charBegins += cBegin
                charEnds += cEnd
            }
        }

        val out = ArrayList<SyncedLyricLine.SyncedWord>(rawTokens.size)
        var charOffset = 0
        var lastEnd = charBegins.firstOrNull() ?: fallbackStart
        for (token in rawTokens) {
            val compact = normalizeComparable(token.text)
            if (compact.isEmpty()) {
                out += SyncedLyricLine.SyncedWord(token.text, lastEnd, lastEnd + 1L)
                lastEnd += 1L
            } else {
                val endOffset = (charOffset + compact.length - 1).coerceIn(charOffset, charEnds.lastIndex)
                val b = charBegins[charOffset]
                val e = max(b + 1L, charEnds[endOffset])
                out += SyncedLyricLine.SyncedWord(token.text, b, e)
                charOffset += compact.length
                lastEnd = e
            }
        }
        return out
    }

    private fun distributeTokensAcrossSpan(
        rawTokens: List<LyricToken>,
        spanStart: Long,
        spanEnd: Long,
    ): List<SyncedLyricLine.SyncedWord> {
        val totalSpan = max(rawTokens.size.toLong(), spanEnd - spanStart)
        val weights = rawTokens.map { token ->
            if (!token.isPronounced) 0.15f
            else max(1f, normalizeComparable(token.text).length.toFloat())
        }
        val weightSum = weights.sum().coerceAtLeast(1f)
        val out = ArrayList<SyncedLyricLine.SyncedWord>(rawTokens.size)
        var cursor = spanStart
        for (i in rawTokens.indices) {
            val remainingTokens = rawTokens.size - 1 - i
            val maxAllowedEnd = (spanStart + totalSpan - remainingTokens).coerceAtLeast(cursor + 1L)
            val estDur = if (i == rawTokens.lastIndex) {
                max(1L, spanStart + totalSpan - cursor)
            } else {
                max(1L, ((totalSpan * weights[i]) / weightSum).toLong())
            }
            val end = min(maxAllowedEnd, cursor + estDur)
            out += SyncedLyricLine.SyncedWord(rawTokens[i].text, cursor, end)
            cursor = end
        }
        return out
    }

    private fun normalizeWordTimings(
        words: List<SyncedLyricLine.SyncedWord>,
        originalLineTime: Long,
        prevLineTime: Long,
        prevLineEnd: Long,
        nextLineStart: Long,
    ): List<SyncedLyricLine.SyncedWord> {
        if (words.isEmpty()) return emptyList()
        val floorStart = max(0L, prevLineTime)
        val result = ArrayList<SyncedLyricLine.SyncedWord>(words.size)

        var prevEnd = floorStart
        for (i in words.indices) {
            val w = words[i]
            val begin = if (i == 0) {
                max(w.beginTime, max(floorStart, min(originalLineTime, prevLineEnd)))
            } else {
                max(w.beginTime, prevEnd)
            }
            val end = max(begin + 1L, w.endTime)
            result += w.copy(beginTime = begin, endTime = end)
            prevEnd = end
        }

        // 钳制末字不超过下一行边界
        val hardLimit = nextLineStart - NEXT_LINE_GUARD_MS
        if (hardLimit > result.first().beginTime + result.size && result.last().endTime > hardLimit) {
            val firstBegin = result.first().beginTime
            val oldTotal = (result.last().endTime - firstBegin).coerceAtLeast(1L)
            val targetTotal = (hardLimit - firstBegin).coerceAtLeast(result.size.toLong())
            var cursor = firstBegin
            for (i in result.indices) {
                val origDur = (result[i].endTime - result[i].beginTime).coerceAtLeast(1L)
                val scaledDur = if (i == result.lastIndex) {
                    max(1L, hardLimit - cursor)
                } else {
                    max(1L, (origDur * targetTotal) / oldTotal)
                }
                result[i] = result[i].copy(beginTime = cursor, endTime = cursor + scaledDur)
                cursor += scaledDur
            }
        }
        return result
    }

    private fun baseDisplayText(raw: String): String =
        if (RubyText.hasRuby(raw)) RubyText.strip(raw) else raw

    private fun normalizeComparable(text: String): String = buildString(text.length) {
        for (c in text) {
            if (!c.isWhitespace()) append(c.lowercaseChar())
        }
    }

    private fun trigramOrCharOverlap(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val aCounts = HashMap<Char, Int>()
        for (c in a) aCounts[c] = (aCounts[c] ?: 0) + 1
        var matched = 0
        for (c in b) {
            val remain = aCounts[c] ?: 0
            if (remain > 0) {
                matched++
                aCounts[c] = remain - 1
            }
        }
        return (2f * matched) / (a.length + b.length)
    }

    private fun approximateLineEndMs(
        lines: List<SyncedLyricLine>,
        index: Int,
        durationMs: Long,
    ): Long {
        val current = lines[index]
        val next = lines.drop(index + 1).firstOrNull { it.time > current.time }
        return next?.time
            ?: current.endTime?.takeIf { it > current.time }
            ?: durationMs.takeIf { it > current.time }
            ?: (current.time + DEFAULT_LINE_SPAN_MS)
    }

    private fun nextNonBlankLineTime(
        lines: List<SyncedLyricLine>,
        index: Int,
        durationMs: Long,
    ): Long {
        val current = lines[index]
        val next = lines.drop(index + 1).firstOrNull { it.text.isNotBlank() && it.time > current.time }
        return next?.time
            ?: durationMs.takeIf { it > current.time }
            ?: (current.time + 30_000L)
    }

    /**
     * 从模型原文中容错提取、清洗并解析 JSON 根节点（支持代码块、推理标签、语法修补与截断恢复）。
     */
    internal fun parseResilientRootElement(raw: String, depthGuard: Int = 0): JsonElement {
        val trimmedRaw = raw.trim()
        if (trimmedRaw.startsWith("\"") && depthGuard < 2) {
            val unwrapped = runCatching { json.parseToJsonElement(trimmedRaw) }.getOrNull()
            if (unwrapped is JsonPrimitive && unwrapped.isString) {
                val inner = unwrapped.content
                if (inner.contains('{') || inner.contains('[')) {
                    return parseResilientRootElement(inner, depthGuard + 1)
                }
            }
        }
        val candidates = collectJsonCandidates(raw)
        var lastError: Throwable? = null
        for (candidate in candidates) {
            val sanitized = sanitizeJsonSyntax(candidate)
            val parsed = runCatching { json.parseToJsonElement(sanitized) }
            if (parsed.isSuccess) {
                val elem = parsed.getOrThrow()
                if (elem is JsonPrimitive && elem.isString && depthGuard < 2) {
                    val inner = elem.content
                    if (inner.contains('{') || inner.contains('[')) {
                        return parseResilientRootElement(inner, depthGuard + 1)
                    }
                }
                if (elem is JsonObject || elem is JsonArray) {
                    return elem
                }
            } else {
                lastError = parsed.exceptionOrNull()
            }

            // 若可能因输出超长被截断，尝试自动截断残缺尾部并闭合括号抢救已生成歌词行
            val repairedTruncated = repairTruncatedJson(sanitized)
            if (repairedTruncated != null && repairedTruncated != sanitized) {
                val reparsed = runCatching { json.parseToJsonElement(repairedTruncated) }
                if (reparsed.isSuccess) {
                    val elem = reparsed.getOrThrow()
                    if (elem is JsonObject || elem is JsonArray) {
                        return elem
                    }
                } else if (lastError == null) {
                    lastError = reparsed.exceptionOrNull()
                }
            }
        }
        val detail = lastError?.message?.let { "（$it）" }.orEmpty()
        throw IllegalArgumentException("模型未返回可解析的 JSON 对齐结构$detail")
    }

    /**
     * 兼容旧接口：提取完整 JSON 对象/数组片段。
     */
    internal fun extractJsonObject(raw: String): String? =
        collectJsonCandidates(raw).firstOrNull()

    private fun collectJsonCandidates(raw: String): List<String> {
        val cleaned = stripReasoningTags(raw).trim()
        if (cleaned.isEmpty()) return emptyList()

        val candidates = ArrayList<String>(4)
        // 1. 优先提取 Markdown 代码块 ```json ... ``` 或 ``` ... ```
        val fenceRegex = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        for (match in fenceRegex.findAll(cleaned)) {
            val block = match.groupValues[1].trim()
            if (block.isNotEmpty()) {
                extractBalancedJson(block)?.let(candidates::add)
                if (block.startsWith("{") || block.startsWith("[")) {
                    candidates.add(block)
                }
            }
        }

        // 2. 从全文首个 '{' 或 '[' 提取完整或未闭合片段
        extractBalancedJson(cleaned)?.let(candidates::add)
        val firstBrace = cleaned.indexOf('{')
        val firstBracket = cleaned.indexOf('[')
        val start = when {
            firstBrace >= 0 && firstBracket >= 0 -> min(firstBrace, firstBracket)
            firstBrace >= 0 -> firstBrace
            firstBracket >= 0 -> firstBracket
            else -> -1
        }
        if (start >= 0) {
            candidates.add(cleaned.substring(start))
        }
        return candidates.distinct()
    }

    private fun stripReasoningTags(raw: String): String {
        var text = raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
        val unclosedThink = text.indexOf("<think>", ignoreCase = true)
        if (unclosedThink >= 0) {
            val fenceAfter = text.indexOf("```", startIndex = unclosedThink)
            val jsonAfter = text.indexOf("{\"lines\"", startIndex = unclosedThink)
            val cutEnd = listOf(fenceAfter, jsonAfter).filter { it >= 0 }.minOrNull()
            text = if (cutEnd != null) text.removeRange(unclosedThink, cutEnd) else text.substring(0, unclosedThink)
        }
        return text
    }

    private fun extractBalancedJson(text: String): String? {
        val firstBrace = text.indexOf('{')
        val firstBracket = text.indexOf('[')
        val start = when {
            firstBrace >= 0 && firstBracket >= 0 -> min(firstBrace, firstBracket)
            firstBrace >= 0 -> firstBrace
            firstBracket >= 0 -> firstBracket
            else -> return null
        }
        val stack = ArrayList<Char>(16)
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inString) {
                escaped = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                when (c) {
                    '{', '[' -> stack.add(c)
                    '}' -> if (stack.lastOrNull() == '{') {
                        stack.removeAt(stack.lastIndex)
                        if (stack.isEmpty()) return text.substring(start, i + 1)
                    }
                    ']' -> if (stack.lastOrNull() == '[') {
                        stack.removeAt(stack.lastIndex)
                        if (stack.isEmpty()) return text.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    /**
     * 清洗 LLM 常见 JSON 语法错误：
     * - 去除对象/数组末尾多余逗号（`,}` / `,]`）
     * - 去除 JS 注释（`// ...` 与 `/* ... */`）
     * - 转义字符串内部未转义的换行/制表符
     * - 修正正号数字（`: +123`）与中文全角双引号（`“` / `”`）
     */
    internal fun sanitizeJsonSyntax(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        var inString = false
        var escaped = false

        while (i < raw.length) {
            val c = raw[i]
            if (inString) {
                if (escaped) {
                    out.append(c)
                    escaped = false
                    i++
                    continue
                }
                when (c) {
                    '\\' -> {
                        out.append(c)
                        escaped = true
                    }
                    '"' -> {
                        out.append('"')
                        inString = false
                    }
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> if (c.code < 0x20) out.append(' ') else out.append(c)
                }
                i++
                continue
            }

            when {
                c == '"' -> {
                    out.append('"')
                    inString = true
                    i++
                }
                c == '“' || c == '”' -> {
                    out.append('"')
                    inString = true
                    i++
                }
                c == '/' && i + 1 < raw.length && raw[i + 1] == '/' -> {
                    i += 2
                    while (i < raw.length && raw[i] != '\n' && raw[i] != '\r') i++
                }
                c == '/' && i + 1 < raw.length && raw[i + 1] == '*' -> {
                    i += 2
                    while (i + 1 < raw.length && !(raw[i] == '*' && raw[i + 1] == '/')) i++
                    i = min(raw.length, i + 2)
                }
                c == ',' -> {
                    var j = i + 1
                    while (j < raw.length && raw[j].isWhitespace()) j++
                    if (j < raw.length && (raw[j] == '}' || raw[j] == ']')) {
                        // skip trailing comma
                    } else {
                        out.append(',')
                    }
                    i++
                }
                c == '+' && i + 1 < raw.length && raw[i + 1].isDigit() -> {
                    // skip leading '+' on numeric literal
                    i++
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    /**
     * 当响应被 `max_tokens` 截断导致括号未闭合时，回退到最后一个完整闭合的节点边界并补齐缺失括号。
     */
    internal fun repairTruncatedJson(sanitized: String): String? {
        val trimmed = sanitized.trim()
        if (trimmed.isEmpty() || (trimmed[0] != '{' && trimmed[0] != '[')) return null

        val stack = ArrayList<Char>(16)
        var inString = false
        var escaped = false
        var lastSafeCutEnd = -1
        var lastSafeStackSize = 0

        for (i in trimmed.indices) {
            val c = trimmed[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inString) {
                escaped = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                when (c) {
                    '{', '[' -> stack.add(c)
                    '}' -> if (stack.lastOrNull() == '{') {
                        stack.removeAt(stack.lastIndex)
                        lastSafeCutEnd = i + 1
                        lastSafeStackSize = stack.size
                        if (stack.isEmpty()) return trimmed.substring(0, i + 1)
                    }
                    ']' -> if (stack.lastOrNull() == '[') {
                        stack.removeAt(stack.lastIndex)
                        lastSafeCutEnd = i + 1
                        lastSafeStackSize = stack.size
                        if (stack.isEmpty()) return trimmed.substring(0, i + 1)
                    }
                }
            }
        }

        if (lastSafeCutEnd <= 0) return null

        // 重新回放至 lastSafeCutEnd 的栈状态，避免尾部残缺元素导致解析失败
        val replayStack = ArrayList<Char>(lastSafeStackSize + 4)
        inString = false
        escaped = false
        for (i in 0 until lastSafeCutEnd) {
            val c = trimmed[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inString) {
                escaped = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                when (c) {
                    '{', '[' -> replayStack.add(c)
                    '}', ']' -> if (replayStack.isNotEmpty()) replayStack.removeAt(replayStack.lastIndex)
                }
            }
        }
        if (replayStack.isEmpty()) return null

        return buildString(lastSafeCutEnd + replayStack.size) {
            append(trimmed, 0, lastSafeCutEnd)
            for (k in replayStack.lastIndex downTo 0) {
                append(if (replayStack[k] == '{') '}' else ']')
            }
        }
    }
}
