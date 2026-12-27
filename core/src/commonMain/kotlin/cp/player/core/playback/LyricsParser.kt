package cp.player.core.playback

import com.mocharealm.accompanist.lyrics.core.model.ISyncedLine
import com.mocharealm.accompanist.lyrics.core.model.SyncedLyrics
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeAlignment
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeLine
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import com.mocharealm.accompanist.lyrics.core.parser.AutoParser
import com.mocharealm.accompanist.lyrics.core.parser.EnhancedLrcParser
import com.mocharealm.accompanist.lyrics.core.parser.NeteaseYrcParser
import com.mocharealm.accompanist.lyrics.core.parser.TTMLParser
import cp.player.core.music.TrackLyrics
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 歌词解析与装配器：
 * 将音源 JSON 负载、多轨流媒体响应及独立文本文件装配解析为统一的 [SyncedLyricLine] 列表。
 *
 * 语法与文本解析全面委托给官方 [com.mocharealm.accompanist.lyrics.core.parser]，
 * 本类负责多轨合并（如网易云 yrc/lrc 与分离的 tlyric/romalrc 缝合）以及业务数据投影。
 */
object LyricsParser {

    private val autoParser = AutoParser()

    /**
     * 直接解析强类型 [TrackLyrics] 数据，避免在 JSON 字符串与对象之间来回序列化。
     */
    fun parseTrackLyrics(lyrics: TrackLyrics, durationMs: Long = 0L): List<SyncedLyricLine> {
        val ttml = lyrics.ttml
        if (!ttml.isNullOrBlank()) {
            val lines = parseTtml(ttml, durationMs)
            if (lines.isNotEmpty()) return finalize(lines)
        }

        val yrc = lyrics.yrc
        val tlyricRaw = lyrics.translation
        val romalrcRaw = lyrics.romanization

        if (!yrc.isNullOrBlank()) {
            val yrcLines = parseYrc(yrc)
            if (yrcLines.isNotEmpty()) {
                val merged = mergeTranslation(yrcLines, tlyricRaw, romalrcRaw, durationMs)
                return finalize(merged)
            }
        }

        val lyricRaw = lyrics.lrc
        if (lyricRaw.isNullOrBlank()) return emptyList()

        val lyricText = LyricsTimeRepair.stripBom(lyricRaw)

        if (lyricText.trimStart().startsWith("<tt") || lyricText.trimStart().startsWith("<?xml")) {
            val lines = parseTtml(lyricText, durationMs)
            if (lines.isNotEmpty()) return finalize(lines)
        }

        val mainRaw = LyricsTimeRepair.repairColonDialect(
            lyricText,
            durationMs,
            ::parseEnhancedLrc,
        )
        val mainLines = parseEnhancedLrc(mainRaw)
        if (mainLines.isEmpty()) return emptyList()

        val merged = mergeTranslation(mainLines, tlyricRaw, romalrcRaw, durationMs)
        return finalize(merged)
    }

    /**
     * 智能识别单文本歌词格式并解析（支持 TTML、YRC、KRC、Enhanced LRC、LRC、Lyricify）。
     *
     * ⚠️ 这条路的 `AutoParser` **只认标准方言**，实测两种常见写法会直接返回 0 行
     * （边车 `.lrc` 于是静默落空、转去在线来源，用户看到的是「本地歌词文件没生效」）：
     * - `[mm:ss]`（**没有百分秒**）—— `AutoParser.canParse` 要求 `\d{2}\.\d{2,3}`；
     * - `[mm:ss:cc]`（百分秒用冒号）—— 同上。
     *
     * 所以这里按代价从低到高兜两刀：
     * 1. 冒号方言且有**硬证据**（第三段 ≥ 60）⇒ 改写成 `mm:ss.cc` 再走 `AutoParser`；
     * 2. 否则退回行级解析器 [parseEnhancedLrc]（它认无百分秒的写法）。
     *    ⚠️ 必须排在 ① 之后：冒号方言它也能解析，但会按 `h:mm:ss` 读成错误的 60 倍时间。
     */
    fun parseText(raw: String): List<SyncedLyricLine> {
        val text = LyricsTimeRepair.stripBom(raw)
        if (text.isBlank()) return emptyList()
        // TTML 先走兼容层：AutoParser 只在正文含 `http://www.w3.org/ns/ttml` 时才选它，
        // 而边车 / 插件导出的 TTML 经常省略命名空间，还会省掉 `p` 的 `end`。
        if (looksLikeTtml(text)) {
            val ttml = parseTtml(text)
            if (ttml.isNotEmpty()) return ttml
        }
        val parsed = finalize(autoParser.parse(text).toSyncedLyricLines())
        if (parsed.isNotEmpty()) return parsed
        if (LyricsTimeRepair.hasImpossibleSeconds(text)) {
            val repaired = finalize(
                autoParser.parse(LyricsTimeRepair.rewriteColonAsCentiseconds(text)).toSyncedLyricLines(),
            )
            if (repaired.isNotEmpty()) return repaired
        }
        return finalize(parseEnhancedLrc(text))
    }

    private fun looksLikeTtml(text: String): Boolean {
        val head = text.trimStart().take(600)
        return head.startsWith("<?xml") && head.contains("<tt") ||
            head.startsWith("<tt") || head.startsWith("<tt:") ||
            head.contains("<tt ") || head.contains("<tt:tt")
    }

    // ============ Core 委托解析 ============

    /**
     * 解析 TTML。
     *
     * ### 为什么先过 [TtmlCompat]
     * 歌词库的 `TTMLParser` 只认 Apple Music / AMLL 的标准产出，实测这些**语法合法**的写法
     * 会整份返回 0 行（播放页于是显示「暂无歌词」）：
     * - `<p begin="1.0">`（省略 `end`，靠下一行推导）；
     * - `<p>` 里只有裸文本，没有 `<span>`；
     * - 时间写成 `1500ms`；
     * - 数字字符引用 `&#39;`（会原样显示）。
     *
     * [TtmlCompat.normalize] 只补结构、不改语义；归一化失败时回退原始文本，
     * 保证原本能解析的文件行为不变。
     */
    internal fun parseTtml(raw: String, durationMs: Long = 0L): List<SyncedLyricLine> {
        val text = LyricsTimeRepair.stripBom(raw)
        if (text.isBlank()) return emptyList()

        // ⚠️ 归一化必须排在「直接解析」之前：库能把 `1500ms` 解析成 0ms 并返回非空结果，
        // 若先信直接解析，兼容层永远不会被执行。归一化失败（不是 TTML / 结构损坏）时才回退原文。
        val normalized = TtmlCompat.normalize(text, durationMs)
        if (normalized != null) {
            val normalizedLines = runCatching {
                TTMLParser().parse(normalized).toSyncedLyricLines()
            }.getOrDefault(emptyList())
            val enriched = TtmlCompat.applyHints(normalizedLines, normalized)
            if (enriched.isNotEmpty()) {
                return TtmlCompat.decodeNumericEntities(enriched)
            }
        }

        // 兼容层改坏了某些标准文件的边缘情况时，仍保留原行为；数字实体由后处理补解。
        val direct = runCatching { TTMLParser().parse(text).toSyncedLyricLines() }.getOrDefault(emptyList())
        val enrichedDirect = TtmlCompat.applyHints(direct, text)
        return TtmlCompat.decodeNumericEntities(enrichedDirect)
    }

    internal fun parseYrc(raw: String): List<SyncedLyricLine> {
        val text = normalizeNewlines(LyricsTimeRepair.stripBom(raw))
        if (text.isBlank()) return emptyList()
        val direct = runCatching {
            NeteaseYrcParser.parse(text).toSyncedLyricLines()
        }.getOrDefault(emptyList())
        if (direct.isNotEmpty()) return direct

        val withoutJson = text.lineSequence()
            .filterNot { it.trimStart().startsWith("{") }
            .joinToString("\n")
        if (withoutJson != text && withoutJson.isNotBlank()) {
            val retried = runCatching {
                NeteaseYrcParser.parse(withoutJson).toSyncedLyricLines()
            }.getOrDefault(emptyList())
            if (retried.isNotEmpty()) return retried
        }
        return parseTolerantYrc(text)
    }

    internal fun parseEnhancedLrc(raw: String): List<SyncedLyricLine> {
        val text = LyricsTimeRepair.stripBom(raw)
        val parsed = runCatching { EnhancedLrcParser.parse(text).toSyncedLyricLines() }
            .getOrDefault(emptyList())
        if (parsed.isNotEmpty()) return parsed
        // 兜底：库遇到**逆序**时间戳会抛异常（"Failed requirement."），而外层 runCatching
        // 会把整份歌词吞成空列表 —— 上层于是以为「没有歌词」，转去打别的来源。
        // 按行首时间戳重排一次通常就能救回来；已经有序时它原样返回，不做第二次解析。
        val sorted = LyricsTimeRepair.sortLinesByLeadingTimestamp(text)
        if (sorted == text) return emptyList()
        return runCatching { EnhancedLrcParser.parse(sorted).toSyncedLyricLines() }
            .getOrDefault(emptyList())
    }

    internal fun parseLrc(raw: String): List<SyncedLyricLine> {
        return parseEnhancedLrc(raw)
    }

    // ============ 多轨合并与辅助 ============

    /** 按时间戳把翻译/罗马音合并到主歌词（容错解析不规范轨，并按最邻近一对一匹配）。 */
    private fun mergeTranslation(
        main: List<SyncedLyricLine>,
        tlyricRaw: String?,
        romalrcRaw: String?,
        durationMs: Long = 0L,
    ): List<SyncedLyricLine> {
        if (tlyricRaw.isNullOrBlank() && romalrcRaw.isNullOrBlank()) return main
        val effectiveDuration = if (durationMs > 0L) {
            durationMs
        } else {
            (main.maxOfOrNull { it.endTime ?: it.time } ?: 0L).let { if (it > 0L) it + 5_000L else 0L }
        }
        val trans = if (!tlyricRaw.isNullOrBlank()) parseAuxiliaryLrc(tlyricRaw, effectiveDuration) else emptyList()
        val roma = if (!romalrcRaw.isNullOrBlank()) parseAuxiliaryLrc(romalrcRaw, effectiveDuration) else emptyList()
        if (trans.isEmpty() && roma.isEmpty()) return main

        val matchedTrans = if (trans.isNotEmpty()) matchAuxiliaryTrack(main, trans) else emptyMap()
        val matchedRoma = if (roma.isNotEmpty()) matchAuxiliaryTrack(main, roma) else emptyMap()
        return main.mapIndexed { index, line ->
            line.copy(
                translation = line.translation ?: matchedTrans[index],
                romanization = line.romanization ?: matchedRoma[index],
            )
        }
    }

    /**
     * 解析辅助轨（翻译 `tlyric` / 罗马音 `romalrc`）：
     * - 剥离 BOM、修复字面 `\\n` 与混入的网易云 JSON 元数据行；
     * - 归一化全角冒号/逗号/单双位分秒，并修复 `[mm:ss:cc]` 冒号方言；
     * - 若标准库因单行格式不规范或行内多时间戳丢行/整体失败，退回容错逐行 LRC 解析器。
     */
    internal fun parseAuxiliaryLrc(raw: String, durationMs: Long = 0L): List<SyncedLyricLine> {
        val cleaned = preprocessAuxiliaryRaw(raw)
        if (cleaned.isBlank()) return emptyList()
        // 混用 [mm:ss:cc] 和 [mm:ss.cc] 时，按时分秒读会造成逆序，严格解析可能整轨失败。
        // 用逐行解析结果判断两种读法是否落在曲目时长内，再按原有策略选择最终轨道。
        val repaired = LyricsTimeRepair.repairColonDialect(cleaned, durationMs, ::parseTolerantAuxiliaryLrc)

        val strict = TtmlCompat.decodeNumericEntities(parseEnhancedLrc(repaired))
            .filter { isMeaningfulAuxiliaryText(it.text) }
        val tolerant = TtmlCompat.decodeNumericEntities(parseTolerantAuxiliaryLrc(repaired))
            .filter { isMeaningfulAuxiliaryText(it.text) }

        return if (tolerant.size > strict.size) tolerant else strict
    }

    private fun preprocessAuxiliaryRaw(raw: String): String {
        val stripped = normalizeNewlines(LyricsTimeRepair.stripBom(raw))
        if (stripped.isBlank()) return ""
        val out = ArrayList<String>()
        for (rawLine in stripped.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("{")) {
                parseNeteaseJsonLine(line)?.let { (timeMs, text) ->
                    if (isMeaningfulAuxiliaryText(text)) {
                        out += "[${formatLrcTime(timeMs)}]$text"
                    }
                }
                continue
            }
            out += normalizeBracketTimestamps(line)
        }
        return out.joinToString("\n")
    }

    private fun normalizeBracketTimestamps(line: String): String {
        var idx = 0
        val sb = StringBuilder(line.length)
        while (idx < line.length) {
            if (line[idx] == '[') {
                val close = line.indexOf(']', idx + 1)
                if (close > idx + 1) {
                    val inner = line.substring(idx + 1, close)
                    val normalizedTag = normalizeTimeTagOrNull(inner)
                    if (normalizedTag != null) {
                        sb.append('[').append(normalizedTag).append(']')
                        idx = close + 1
                        continue
                    }
                }
            }
            sb.append(line.substring(idx))
            break
        }
        return sb.toString()
    }

    private fun normalizeTimeTagOrNull(inner: String): String? {
        val compact = inner.trim()
            .replace('：', ':')
            .replace('．', '.')
            .replace(',', '.')
            .replace(" ", "")
        // 保留 `[mm:ss:cc]` 三段冒号给 LyricsTimeRepair.repairColonDialect 判定。
        if (COLON_THREE_PART.matches(compact)) return compact
        val m = FLEXIBLE_MS_TAG.matchEntire(compact) ?: return null
        val min = m.groupValues[1].padStart(2, '0')
        val sec = m.groupValues[2].padStart(2, '0')
        val fracRaw = m.groupValues[3]
        val frac = when (fracRaw.length) {
            0 -> "00"
            1 -> "${fracRaw}0"
            2, 3 -> fracRaw
            else -> fracRaw.substring(0, 3)
        }
        return "$min:$sec.$frac"
    }

    private fun parseTolerantAuxiliaryLrc(raw: String): List<SyncedLyricLine> {
        var offsetMs = 0L
        val entries = mutableListOf<SyncedLyricLine>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val offsetMatch = OFFSET_TAG.matchEntire(line)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }
            val times = mutableListOf<Long>()
            var pos = 0
            while (pos < line.length && line[pos] == '[') {
                val close = line.indexOf(']', pos + 1)
                if (close <= pos + 1) break
                val tag = line.substring(pos + 1, close)
                val parsedMs = parseFlexibleTagMs(tag) ?: break
                times += parsedMs
                pos = close + 1
                while (pos < line.length && line[pos] == ' ') pos++
            }
            if (times.isEmpty()) continue
            val content = ENHANCED_WORD_TAG.replace(line.substring(pos), "").trim()
            if (!isMeaningfulAuxiliaryText(content)) continue
            for (t in times) {
                entries += SyncedLyricLine(
                    time = (t - offsetMs).coerceAtLeast(0L),
                    text = content,
                )
            }
        }
        return entries.sortedBy { it.time }
    }

    private fun parseTolerantYrc(raw: String): List<SyncedLyricLine> {
        val out = mutableListOf<SyncedLyricLine>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("{")) continue
            val header = YRC_LINE_HEADER.find(line) ?: continue
            val lineStart = header.groupValues[1].toLongOrNull() ?: continue
            val lineDur = (header.groupValues[2].toLongOrNull() ?: 0L).coerceAtLeast(0L)
            val rest = line.substring(header.range.last + 1)
            val words = mutableListOf<SyncedLyricLine.SyncedWord>()
            val plain = StringBuilder()
            var maxEnd = lineStart + lineDur
            for (m in YRC_WORD_TAG.findAll(rest)) {
                val ws = m.groupValues[1].toLongOrNull() ?: continue
                val wd = (m.groupValues[2].toLongOrNull() ?: 0L).coerceAtLeast(0L)
                val wText = m.groupValues[3]
                if (wText.isEmpty()) continue
                val we = ws + wd
                words += SyncedLyricLine.SyncedWord(wText, ws, we)
                plain.append(wText)
                if (we > maxEnd) maxEnd = we
            }
            val text = if (words.isNotEmpty()) plain.toString() else rest.trim()
            if (text.isBlank()) continue
            out += SyncedLyricLine(
                time = lineStart,
                text = text,
                endTime = maxOf(lineStart, maxEnd),
                words = words,
            )
        }
        return out.sortedBy { it.time }
    }

    private fun matchAuxiliaryTrack(
        main: List<SyncedLyricLine>,
        aux: List<SyncedLyricLine>,
    ): Map<Int, String> {
        data class CandidatePair(val mainIdx: Int, val auxIdx: Int, val diff: Long)

        val candidates = ArrayList<CandidatePair>()
        for (m in main.indices) {
            val mainLine = main[m]
            val mainIsCredit = CREDIT_LINE_REGEX.containsMatchIn(mainLine.text)
            for (a in aux.indices) {
                val auxLine = aux[a]
                val diff = kotlin.math.abs(auxLine.time - mainLine.time)
                if (diff > MAX_AUX_MATCH_DIFF_MS) continue
                if (diff > 200L && !mainIsCredit && CREDIT_LINE_REGEX.containsMatchIn(auxLine.text)) continue
                candidates += CandidatePair(m, a, diff)
            }
        }
        candidates.sortWith(compareBy<CandidatePair>({ it.diff }, { it.mainIdx }, { it.auxIdx }))

        val mainMatched = BooleanArray(main.size)
        val auxMatched = BooleanArray(aux.size)
        val out = HashMap<Int, String>()
        for (pair in candidates) {
            if (mainMatched[pair.mainIdx] || auxMatched[pair.auxIdx]) continue
            mainMatched[pair.mainIdx] = true
            auxMatched[pair.auxIdx] = true
            out[pair.mainIdx] = aux[pair.auxIdx].text.trim()
        }
        return out
    }

    private fun parseNeteaseJsonLine(line: String): Pair<Long, String>? {
        val obj = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: return null
        val t = (obj["t"] as? JsonPrimitive)?.longOrNull ?: return null
        val chunks = obj["c"] as? JsonArray ?: return null
        val text = buildString {
            for (chunk in chunks) {
                val chunkObj = chunk as? JsonObject ?: continue
                val tx = (chunkObj["tx"] as? JsonPrimitive)?.contentOrNull ?: continue
                append(tx)
            }
        }.trim()
        return if (text.isNotEmpty()) t to text else null
    }

    private fun parseFlexibleTagMs(inner: String): Long? {
        val compact = inner.trim()
            .replace('：', ':')
            .replace('．', '.')
            .replace(',', '.')
            .replace(" ", "")
        val three = COLON_THREE_PART.matchEntire(compact)
        if (three != null) {
            val h = three.groupValues[1].toLongOrNull() ?: return null
            val m = three.groupValues[2].toLongOrNull() ?: return null
            val s = three.groupValues[3].toLongOrNull() ?: return null
            return (h * 3_600_000L) + (m * 60_000L) + (s * 1_000L)
        }
        val m = FLEXIBLE_MS_TAG.matchEntire(compact) ?: return null
        val minutes = m.groupValues[1].toLongOrNull() ?: return null
        val seconds = m.groupValues[2].toLongOrNull() ?: return null
        val fracRaw = m.groupValues[3]
        val millis = when (fracRaw.length) {
            0 -> 0L
            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
            3 -> fracRaw.toLongOrNull() ?: 0L
            else -> fracRaw.substring(0, 3).toLongOrNull() ?: 0L
        }
        return minutes * 60_000L + seconds * 1_000L + millis
    }

    private fun normalizeNewlines(raw: String): String {
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        return if ('\n' !in normalized && normalized.contains("\\n")) {
            normalized.replace("\\r\\n", "\n").replace("\\n", "\n")
        } else {
            normalized
        }
    }

    private fun formatLrcTime(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        val minutes = (total / 60_000L).toString().padStart(2, '0')
        val seconds = ((total % 60_000L) / 1_000L).toString().padStart(2, '0')
        val millis = (total % 1_000L).toString().padStart(3, '0')
        return "$minutes:$seconds.$millis"
    }

    private fun isMeaningfulAuxiliaryText(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.isNotEmpty() && trimmed != "//"
    }

    private const val MAX_AUX_MATCH_DIFF_MS = 1_500L
    private val COLON_THREE_PART = Regex("""(\d{1,3}):(\d{1,2}):(\d{1,2})""")
    private val FLEXIBLE_MS_TAG = Regex("""(\d{1,3}):(\d{1,2})(?:\.(\d{1,6}))?""")
    private val OFFSET_TAG = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val ENHANCED_WORD_TAG = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,6})?>""")
    private val YRC_LINE_HEADER = Regex("""^\[(\d+),(\d+)]""")
    private val YRC_WORD_TAG = Regex("""\((\d+),(\d+),\d+\)([^()\[\]]*)""")
    private val CREDIT_LINE_REGEX = Regex(
        """^(?:作词|作曲|编曲|制作人|混音|和声|吉他|贝斯|鼓|录音|母带|监制|策划|统筹|出品|lyrics?\s+by|composed\s+by|arranged\s+by|produced\s+by|纯音乐[，,]?\s*请欣赏)\s*[:：]?""",
        RegexOption.IGNORE_CASE,
    )

    // ============ 后处理 ============

    private fun finalize(lines: List<SyncedLyricLine>): List<SyncedLyricLine> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedBy { it.time }
        // 补齐 endTime（对唱同时起唱时跳过相同 time 的伴行，避免算出 0ms 时长）
        return sorted.mapIndexed { i, line ->
            if (line.endTime != null) line
            else {
                val next = sorted.drop(i + 1).firstOrNull { it.time > line.time }?.time ?: (line.time + 4_000L)
                line.copy(endTime = next)
            }
        }
    }
}

/** 将 Core 的 [SyncedLyrics] 映射为播放器统一的 [SyncedLyricLine] 列表。 */
fun SyncedLyrics.toSyncedLyricLines(): List<SyncedLyricLine> {
    return lines.mapNotNull { it.toSyncedLyricLine() }
}

private fun KaraokeAlignment.toLyricAlignment(): LyricAlignment = when (this) {
    KaraokeAlignment.Start -> LyricAlignment.START
    KaraokeAlignment.End -> LyricAlignment.END
    else -> LyricAlignment.UNSPECIFIED
}

/** 将 Core 的单行 [ISyncedLine] 转换为 [SyncedLyricLine]。 */
fun ISyncedLine.toSyncedLyricLine(): SyncedLyricLine? {
    return when (this) {
        is KaraokeLine.MainKaraokeLine -> {
            val isSingleCoveringWholeLine = syllables.size == 1 &&
                syllables.first().start == start &&
                syllables.first().end == end
            val words = if (isSingleCoveringWholeLine) {
                emptyList()
            } else {
                syllables.map {
                    SyncedLyricLine.SyncedWord(
                        text = it.content,
                        beginTime = it.start.toLong(),
                        endTime = it.end.toLong(),
                    )
                }
            }
            val lineText = syllables.joinToString("") { it.content }
            SyncedLyricLine(
                time = start.toLong(),
                endTime = end.toLong(),
                text = lineText,
                words = words,
                translation = translation?.takeIf { it.isNotBlank() },
                romanization = phonetic?.takeIf { it.isNotBlank() }
                    ?: buildString {
                        for (syllable in syllables) {
                            val reading = syllable.phonetic?.takeIf { it.isNotBlank() } ?: continue
                            append(syllable.phoneticSeparatorBefore)
                            append(reading)
                        }
                    }.trim().takeIf { it.isNotEmpty() },
                alignment = alignment.toLyricAlignment(),
                accompaniments = accompanimentLines?.mapNotNull { it.toSyncedLyricLine() }.orEmpty(),
            )
        }
        is SyncedLine -> {
            SyncedLyricLine(
                time = start.toLong(),
                endTime = end.toLong(),
                text = content,
                words = emptyList(),
                translation = translation?.takeIf { it.isNotBlank() },
                romanization = phonetic?.takeIf { it.isNotBlank() },
            )
        }
        is KaraokeLine.AccompanimentKaraokeLine -> {
            val isSingleCoveringWholeLine = syllables.size == 1 &&
                syllables.first().start == start &&
                syllables.first().end == end
            val words = if (isSingleCoveringWholeLine) {
                emptyList()
            } else {
                syllables.map {
                    SyncedLyricLine.SyncedWord(
                        text = it.content,
                        beginTime = it.start.toLong(),
                        endTime = it.end.toLong(),
                    )
                }
            }
            SyncedLyricLine(
                time = start.toLong(),
                endTime = end.toLong(),
                text = syllables.joinToString("") { it.content },
                words = words,
                translation = null,
                romanization = null,
                isBackground = true,
            )
        }
        else -> null
    }
}
