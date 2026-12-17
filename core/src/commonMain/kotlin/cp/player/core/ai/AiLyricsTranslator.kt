package cp.player.core.ai

import cp.player.core.lyrics.RubyText
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.stableHash64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * AI 歌词翻译支持的目标语言。
 */
enum class AiLyricsTargetLanguage(
    val code: String,
    val promptName: String,
) {
    AUTO("auto", "Simplified Chinese"),
    ZH_HANS("zh-Hans", "Simplified Chinese (简体中文)"),
    ZH_HANT("zh-Hant", "Traditional Chinese (繁體中文)"),
    EN("en", "English"),
    JA("ja", "Japanese (日本語)"),
    KO("ko", "Korean (한국어)"),
    ;

    companion object {
        fun fromCode(code: String?): AiLyricsTargetLanguage =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: AUTO

        /**
         * 将配置里的语言代码（含 `"auto"`）解析为具体目标语言。
         */
        fun resolve(code: String?, appLanguageCode: String = "zh-Hans"): AiLyricsTargetLanguage {
            val parsed = fromCode(code)
            if (parsed != AUTO) return parsed
            val lower = appLanguageCode.trim().lowercase()
            return when {
                lower.startsWith("en") -> EN
                lower.contains("hant") || lower.contains("tw") || lower.contains("hk") -> ZH_HANT
                else -> ZH_HANS
            }
        }
    }
}

/**
 * AI 歌词翻译的纯逻辑引擎（槽位抽取、语言检测、提示词构建、JSON 容错解析与安全合入）。
 *
 * 与网络和文件 IO 解耦，便于单测验证所有边界条件：
 * 1. **时间与逐字信息绝对守恒**：只填充 `translation`，不改动 `text`、`time`、`endTime`、`words`、`romanization`；
 * 2. **伴唱行同步覆盖**：支持主行与 `accompaniments` 子行；
 * 3. **容错解析**：复用 [AiKaraokeAligner.parseResilientRootElement] 处理代码块、思考标签、尾随逗号等常见格式偏移。
 */
object AiLyricsTranslator {

    data class TranslatableSlot(
        val id: Int,
        val lineIndex: Int,
        val accompanimentIndex: Int,
        val text: String,
    )

    data class TranslationApplyOutput(
        val lines: List<SyncedLyricLine>,
        val translatedCount: Int,
        val totalCandidateCount: Int,
    )

    /**
     * 计算基础歌词文本摘要（用于翻译缓存键，独立于逐字时间戳变动）。
     */
    fun computeLyricsDigest(lines: List<SyncedLyricLine>): String {
        val canonical = buildString {
            for (line in lines) {
                append(line.time)
                append('|')
                append(line.text)
                if (line.accompaniments.isNotEmpty()) {
                    for (acc in line.accompaniments) {
                        append('{')
                        append(acc.time)
                        append(':')
                        append(acc.text)
                        append('}')
                    }
                }
                append('\n')
            }
        }
        return stableHash64(canonical)
    }

    /**
     * 从歌词列表提取待翻译的文本槽位（自动剥离日文注音标记、跳过空白或纯符号行）。
     */
    fun collectTranslatableSlots(
        lines: List<SyncedLyricLine>,
        skipExisting: Boolean,
    ): List<TranslatableSlot> {
        val slots = ArrayList<TranslatableSlot>(lines.size)
        var nextId = 0
        lines.forEachIndexed { lineIdx, line ->
            if (!skipExisting || line.translation.isNullOrBlank()) {
                val clean = RubyText.strip(line.text).trim()
                if (hasTranslatableContent(clean)) {
                    slots += TranslatableSlot(
                        id = nextId++,
                        lineIndex = lineIdx,
                        accompanimentIndex = -1,
                        text = clean,
                    )
                }
            }
            line.accompaniments.forEachIndexed { accIdx, acc ->
                if (!skipExisting || acc.translation.isNullOrBlank()) {
                    val cleanAcc = RubyText.strip(acc.text).trim()
                    if (hasTranslatableContent(cleanAcc)) {
                        slots += TranslatableSlot(
                            id = nextId++,
                            lineIndex = lineIdx,
                            accompanimentIndex = accIdx,
                            text = cleanAcc,
                        )
                    }
                }
            }
        }
        return slots
    }

    /**
     * 判断待翻译歌词是否整体已经属于目标语言（仅在自动翻译模式下用于省去无意义的 Token 消耗）。
     */
    fun isLikelyAlreadyInTargetLanguage(
        slots: List<TranslatableSlot>,
        target: AiLyricsTargetLanguage,
    ): Boolean {
        if (slots.isEmpty()) return false
        var han = 0
        var kana = 0
        var hangul = 0
        var latin = 0
        var otherLetters = 0

        for (slot in slots) {
            for (ch in slot.text) {
                when {
                    isHanChar(ch) -> han++
                    isKanaChar(ch) -> kana++
                    isHangulChar(ch) -> hangul++
                    ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
                    ch.isLetter() -> otherLetters++
                }
            }
        }
        val total = han + kana + hangul + latin + otherLetters
        if (total == 0) return false

        return when (target) {
            AiLyricsTargetLanguage.ZH_HANS,
            AiLyricsTargetLanguage.ZH_HANT,
            -> kana == 0 && hangul == 0 && otherLetters == 0 && han.toFloat() / total >= 0.75f

            AiLyricsTargetLanguage.EN ->
                han == 0 && kana == 0 && hangul == 0 && otherLetters == 0 && latin.toFloat() / total >= 0.85f

            AiLyricsTargetLanguage.JA ->
                kana > 0 && hangul == 0 && otherLetters == 0 && (han + kana).toFloat() / total >= 0.75f

            AiLyricsTargetLanguage.KO ->
                hangul.toFloat() / total >= 0.70f

            AiLyricsTargetLanguage.AUTO -> false
        }
    }

    fun systemPrompt(target: AiLyricsTargetLanguage): String =
        "You are a professional music lyric translator. " +
            "Translate song lyrics into ${target.promptName} accurately, naturally, and poetically while preserving the original meaning and emotional tone. " +
            "Keep translations concise so they fit cleanly beneath each lyric line in a music player. " +
            "Return ONLY a single valid JSON object with no markdown commentary."

    fun buildPrompt(
        title: String,
        artist: String,
        target: AiLyricsTargetLanguage,
        slotsBatch: List<TranslatableSlot>,
    ): String {
        val entriesJson = buildJsonArray {
            for (slot in slotsBatch) {
                add(buildJsonObject {
                    put("id", slot.id)
                    put("text", slot.text)
                })
            }
        }
        return buildString {
            appendLine("Translate the following lyric lines into ${target.promptName}.")
            if (title.isNotBlank() || artist.isNotBlank()) {
                appendLine("Track: \"${title.trim()}\" - ${artist.trim()}")
            }
            appendLine()
            appendLine("Input lines (JSON):")
            appendLine(entriesJson.toString())
            appendLine()
            appendLine(
                "Output strict RFC-8259 JSON matching this schema:\n" +
                    "{\"translations\":[{\"id\":0,\"t\":\"...\"}]}\n" +
                    "Rules:\n" +
                    "1. Preserve every `id` from the input in exact order.\n" +
                    "2. Put the translated lyric line in `t`.\n" +
                    "3. If a line is already naturally in ${target.promptName}, or is purely non-lexical vocalization/onomatopoeia (e.g. \"La la la\", \"Oh yeah\"), set `t` to \"\".\n" +
                    "4. Output ONLY the raw JSON object without markdown ``` fences or extra commentary."
            )
        }
    }

    /**
     * 解析单个批次模型返回的翻译 JSON，返回 `slotId -> translatedText`。
     */
    fun parseBatchTranslations(
        rawResponse: String,
        batchSlots: List<TranslatableSlot>,
    ): Result<Map<Int, String>> = runCatching {
        val root = AiKaraokeAligner.parseResilientRootElement(rawResponse)
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> listOf("translations", "lines", "items", "data", "result")
                .firstNotNullOfOrNull { key -> root[key] as? JsonArray }
                ?: root.values.firstOrNull { it is JsonArray } as? JsonArray
                ?: throw IllegalArgumentException("翻译结果缺少 translations 数组")
            else -> throw IllegalArgumentException("模型未返回有效的翻译 JSON 对象或数组")
        }

        val validSlotIds = batchSlots.map { it.id }.toSet()
        val byId = LinkedHashMap<Int, String>(batchSlots.size)
        val sequentialTexts = ArrayList<String>(array.size)

        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val text = extractTranslationText(obj)
            val id = extractSlotId(obj)
            if (id != null && id in validSlotIds) {
                if (text != null) {
                    byId[id] = text
                }
            } else if (text != null) {
                sequentialTexts += text
            }
        }

        if (byId.isEmpty() && sequentialTexts.isNotEmpty()) {
            batchSlots.forEachIndexed { pos, slot ->
                if (pos < sequentialTexts.size) {
                    byId[slot.id] = sequentialTexts[pos]
                }
            }
        }

        if (byId.isEmpty() && array.isNotEmpty()) {
            throw IllegalArgumentException("未能从翻译响应中提取有效的歌词行译文")
        }
        byId
    }

    /**
     * 将翻译映射应用到原始歌词列表（仅更新 `translation`，其余字段原样保留）。
     */
    fun applyTranslations(
        originalLines: List<SyncedLyricLine>,
        slots: List<TranslatableSlot>,
        translationsBySlotId: Map<Int, String>,
        skipExisting: Boolean,
    ): TranslationApplyOutput {
        val slotByCoord = HashMap<Long, String>(translationsBySlotId.size)
        for (slot in slots) {
            val translated = translationsBySlotId[slot.id]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            slotByCoord[coordKey(slot.lineIndex, slot.accompanimentIndex)] = translated
        }

        var appliedCount = 0
        val updatedLines = originalLines.mapIndexed { lineIdx, line ->
            val mainTrans = if (!skipExisting || line.translation.isNullOrBlank()) {
                val candidate = slotByCoord[coordKey(lineIdx, -1)]
                if (!candidate.isNullOrBlank()) {
                    appliedCount++
                    candidate
                } else {
                    line.translation
                }
            } else {
                line.translation
            }

            val updatedAccompaniments = if (line.accompaniments.isEmpty()) {
                line.accompaniments
            } else {
                line.accompaniments.mapIndexed { accIdx, acc ->
                    if (!skipExisting || acc.translation.isNullOrBlank()) {
                        val accCandidate = slotByCoord[coordKey(lineIdx, accIdx)]
                        if (!accCandidate.isNullOrBlank()) {
                            appliedCount++
                            acc.copy(translation = accCandidate)
                        } else {
                            acc
                        }
                    } else {
                        acc
                    }
                }
            }

            if (mainTrans == line.translation && updatedAccompaniments == line.accompaniments) {
                line
            } else {
                line.copy(
                    translation = mainTrans,
                    accompaniments = updatedAccompaniments,
                )
            }
        }

        return TranslationApplyOutput(
            lines = updatedLines,
            translatedCount = appliedCount,
            totalCandidateCount = slots.size,
        )
    }

    /**
     * 将 [translatedLines] 的译文安全合入当前的 [targetLines]，保留 [targetLines] 上已有的逐字时间戳。
     */
    fun mergeTranslationsOnto(
        targetLines: List<SyncedLyricLine>,
        translatedLines: List<SyncedLyricLine>,
        overwriteExisting: Boolean = false,
    ): List<SyncedLyricLine> {
        if (targetLines.size != translatedLines.size) return targetLines
        return targetLines.mapIndexed { idx, target ->
            val src = translatedLines[idx]
            if (target.text != src.text) return@mapIndexed target

            val nextTranslation = when {
                src.translation.isNullOrBlank() -> target.translation
                overwriteExisting || target.translation.isNullOrBlank() -> src.translation
                else -> target.translation
            }

            val nextAccompaniments = if (
                target.accompaniments.isNotEmpty() &&
                target.accompaniments.size == src.accompaniments.size
            ) {
                target.accompaniments.mapIndexed { accIdx, targetAcc ->
                    val srcAcc = src.accompaniments[accIdx]
                    if (targetAcc.text != srcAcc.text || srcAcc.translation.isNullOrBlank()) {
                        targetAcc
                    } else if (overwriteExisting || targetAcc.translation.isNullOrBlank()) {
                        targetAcc.copy(translation = srcAcc.translation)
                    } else {
                        targetAcc
                    }
                }
            } else {
                target.accompaniments
            }

            if (nextTranslation == target.translation && nextAccompaniments == target.accompaniments) {
                target
            } else {
                target.copy(
                    translation = nextTranslation,
                    accompaniments = nextAccompaniments,
                )
            }
        }
    }

    private fun coordKey(lineIndex: Int, accIndex: Int): Long =
        (lineIndex.toLong() shl 32) or (accIndex.toLong() and 0xFFFF_FFFFL)

    private fun extractSlotId(obj: JsonObject): Int? {
        for (key in listOf("id", "index", "i", "lineIndex")) {
            val prim = obj[key] as? JsonPrimitive ?: continue
            prim.intOrNull?.let { return it }
            prim.contentOrNull?.trim()?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun extractTranslationText(obj: JsonObject): String? {
        for (key in listOf("t", "translation", "trans", "text", "target", "translated")) {
            val prim = obj[key] as? JsonPrimitive ?: continue
            val content = prim.contentOrNull ?: continue
            return content.trim()
        }
        return null
    }

    private fun hasTranslatableContent(text: String): Boolean {
        if (text.isBlank()) return false
        return text.any { it.isLetterOrDigit() }
    }

    private fun isHanChar(c: Char): Boolean =
        c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF'

    private fun isKanaChar(c: Char): Boolean =
        c in '\u3040'..'\u309F' || c in '\u30A0'..'\u30FF'

    private fun isHangulChar(c: Char): Boolean =
        c in '\uAC00'..'\uD7AF' || c in '\u1100'..'\u11FF' || c in '\u3130'..'\u318F'
}
