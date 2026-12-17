package cp.player.core.lyrics

import kotlin.math.roundToLong

/**
 * 逐字「咬音」策略：把一个 token 展开成时间轴上的**暗区 · 弹性段 · 收势**。
 *
 * ## 为什么是暗区而不是缓动曲线
 * 渲染器（`com.mocharealm.accompanist:lyrics-core`）的 `KaraokeSyllable.progress()` 就是
 * `clamp((now - start) / duration, 0, 1)` —— **线性扫光，没有 easing 参数**。
 * 所以「日语/汉语/英语咬音不同」只能在**时间轴**上表达：
 * - [ArticulatedToken.onsetMs]：字前暗区（声母还没出声，字形不亮）；
 * - [ArticulatedToken.releaseMs]：字尾收势（韵尾/词尾辅音，字形提前停笔）；
 * - [ArticulatedToken.weight]：弹性段权重（元音能拖多长）。
 *
 * 这三件事合起来，就是真实卡拉 OK 最像的那道「暗缝」，而它恰好是线性渲染器能如实画出的。
 *
 * ## 三种语言的差异
 * | | 暗区 | 收势 | 弹性权重 |
 * |---|---|---|---|
 * | 汉语 | 声母按发音部位分 8 档（送气塞音最长、零声母 0） | 无（韵尾已含在韵母里） | 韵母开合 × 声调 × 虚词弱化 |
 * | 日语 | 0（清音起音极短） | 0 | **拍数**（涙=3 拍、木=1 拍）；促音整拍空槽 |
 * | 英语 | 0 | CMUdict 尾音收势 0~45ms | CMUdict 音节重读位置（主重读 1.0 / 次重读 0.8 / 弱读 0.58） |
 */
internal object KaraokeArticulation {

    /** 汉语声母类 → 辅音耗时基准（ms，正常语速）。索引与 [PinyinTimingTable.initialClass] 对齐。 */
    internal val ZH_ONSET_MS = longArrayOf(
        0L,   // 0 零声母：啊/爱/我（y/w 起头）
        45L,  // 1 不送气塞音：b d g
        85L,  // 2 送气塞音：p t k
        65L,  // 3 塞擦音：z c zh ch j q
        75L,  // 4 擦音：f s sh x h
        55L,  // 5 鼻音：m n
        45L,  // 6 边音 / 日：l r
        20L,  // 7 半元音：y w
    )

    /** 汉语韵母类 → 弹性权重基准。索引与 [PinyinTimingTable.finalClass] 对齐。 */
    internal val ZH_FINAL_WEIGHT = floatArrayOf(
        1.30f, // 0 大开：a ia ua
        1.15f, // 1 中：o uo e ie
        0.80f, // 2 闭前：i ü
        0.85f, // 3 闭后：u
        1.20f, // 4 前响双元音：ai ei ui
        1.15f, // 5 后响双元音：ao ou iu
        1.05f, // 6 前鼻音：an en in un
        1.10f, // 7 后鼻音：ang eng ing ong
    )

    /**
     * 汉语闭集虚词：歌唱里严重弱化，永远比实词短。
     *
     * 这是**闭集**（几十个语法词），不是「常用字白名单」—— 后者覆盖不到生僻字与繁体，
     * 而语法词是可穷举的。
     */
    private val ZH_WEAK = setOf(
        '的', '地', '得', '了', '着', '过', '在', '是', '有', '和', '与', '跟',
        '就', '都', '也', '还', '又', '把', '被', '给', '让', '使', '这', '那',
        '个', '们', '吗', '呢', '吧', '之', '其', '而', '且', '所', '以', '于',
        '为', '从', '向', '对', '会', '要', '能', '很', '更', '最',
    )

    /** 英语词尾辅音的收势上限（ms）。 */
    private const val MAX_CODA_MS = 45L

    fun isChineseWeakWord(ch: Char): Boolean = ch in ZH_WEAK

    fun languageOf(text: String): KaraokeLanguage = when {
        text.any { PhoneticPriors.isJapaneseKana(it) } -> KaraokeLanguage.JA
        text.any { it in '\u4E00'..'\u9FFF' } -> KaraokeLanguage.ZH
        else -> KaraokeLanguage.EN
    }

    /**
     * 把 token 流展开成可上时间轴的段。
     *
     * 末字延长音统一由 [SmartKaraokeLrcSynthesizer] 的 `endLiftMs` 控制，这里不再叠加乘数，
     * 避免被算两次。
     *
     * @param rate 语速系数（1.0 = 正常，越大越快）：只压缩辅音与气口，不动元音权重。
     */
    fun articulate(
        tokens: List<LyricToken>,
        language: KaraokeLanguage,
        rate: Float,
        zhOnsetMs: LongArray = ZH_ONSET_MS,
        zhFinalWeight: FloatArray = ZH_FINAL_WEIGHT,
    ): List<ArticulatedToken> {
        val out = mutableListOf<ArticulatedToken>()

        for ((idx, token) in tokens.withIndex()) {
            val pause = token.pauseAfterMs
            when {
                !token.isPronounced ->
                    out += ArticulatedToken(token.text, 0L, 0L, 0f, pause)
                token.kind == TokenKind.SOKUON ->
                    // 促音是**一拍静默**：占时间但不点亮（渲染器上表现为 1ms 字形 + 整拍空槽）
                    out += ArticulatedToken(token.text, 0L, 0L, 1f, pause, silent = true)
                token.kind == TokenKind.LATIN ->
                    // 行内夹杂的英文词：按音节切开，词尾辅音留收势
                    out += englishWord(token.text, pause, rate)
                language == KaraokeLanguage.JA && token.kind == TokenKind.HAN ->
                    out += ArticulatedToken(token.text, 0L, 0L, japaneseKanjiWeight(tokens, idx), pause)
                language == KaraokeLanguage.JA ->
                    // 假名 / 长音符：一拍，不改暗区
                    out += ArticulatedToken(token.text, 0L, 0L, 1f, pause)
                language == KaraokeLanguage.ZH && token.kind == TokenKind.HAN ->
                    out += chineseHan(token.text, pause, rate, zhOnsetMs, zhFinalWeight)
                else ->
                    out += ArticulatedToken(token.text, 0L, 0L, 1f, pause)
            }
        }
        return out
    }

    // ============ 汉语 ============

    private fun chineseHan(
        token: String,
        pause: Long,
        rate: Float = 1f,
        zhOnsetMs: LongArray = ZH_ONSET_MS,
        zhFinalWeight: FloatArray = ZH_FINAL_WEIGHT,
    ): ArticulatedToken {
        val ch = token.first()
        val rawOnset = zhOnsetMs[PinyinTimingTable.initialClass(ch)]
        // 快歌（rate > 1.0）压缩辅音起音，避免暗区挤占过多元音发音窗口；零声母保持 0ms
        val onset = when {
            rawOnset <= 0L -> 0L
            rate > 1.0f -> (rawOnset / rate).roundToLong().coerceAtLeast(15L)
            else -> rawOnset
        }
        var weight = zhFinalWeight[PinyinTimingTable.finalClass(ch)]
        // 三声最长（低平调可拖），四声略短（降调收得快），轻声最弱
        weight *= when (PinyinTimingTable.tone(ch)) {
            3 -> 1.10f
            4 -> 1.05f
            0 -> 0.85f
            else -> 1f
        }
        if (ch in ZH_WEAK) weight *= 0.65f
        return ArticulatedToken(token, onset, 0L, weight, pause)
    }

    // ============ 日语 ============

    private val JA_PARTICLE_KANA = setOf('が', 'の', 'を', 'に', 'へ', 'と', 'で', 'は', 'も', 'や', 'か')

    /**
     * 汉字拍数：后接假名 / 孤字 ⇒ 训读，汉字连写 ⇒ 音读（见 [KanjiMoraTable.moraFor]）。
     * 若紧跟的假名是动词/形容词送假名（非助词），扣减 1 拍避免把已拆出的送假名重复算给汉字。
     */
    private fun japaneseKanjiWeight(tokens: List<LyricToken>, idx: Int): Float {
        val token = tokens[idx]
        if (token.text.length != 1) return 1f
        val ch = token.text[0]
        if (!KanjiMoraTable.contains(ch)) return 1f
        val next = tokens.getOrNull(idx + 1)?.text?.firstOrNull()
        val prev = tokens.getOrNull(idx - 1)?.text?.lastOrNull()
        val followedByKana = next != null && PhoneticPriors.isJapaneseKana(next)
        val inRun = (prev != null && isKanji(prev)) || (next != null && isKanji(next))
        val mora = KanjiMoraTable.moraFor(ch, followedByKana, inRun)
        val adjusted = if (followedByKana && next != null && next !in JA_PARTICLE_KANA && mora >= 3) {
            mora - 1
        } else {
            mora
        }
        return adjusted.toFloat()
    }

    private fun isKanji(c: Char): Boolean = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF'

    // ============ 英语 ============

    /**
     * 一个英文词 → 若干音节段。
     *
     * 切分：先找元音核（连续元音算一个核，词首 `y` 与夹在辅音间的 `y` 也算元音），
     * 在每个核之后切开，再把纯辅音碎片并回前一段（`forever` → `fo|re|ver`）。
     * **切分结果拼回去必须等于原文**，否则整体退化成一段。
     */
    private fun englishWord(raw: String, pause: Long, rate: Float): List<ArticulatedToken> {
        val lexical = raw.trim()
        val trailing = raw.substring(lexical.length)
        // 词典命中用词典权重（重读/弱读差一倍以上），否则退回音节数估算
        val total = PhoneticPriors.lexiconWeight(lexical)
            ?: maxOf(PhoneticPriors.estimateEnglishSyllables(lexical).toFloat() * 1.05f, 1f)
        val rawCoda = PhoneticPriors.englishCodaMs(lexical) ?: codaMs(lexical)
        val coda = when {
            rawCoda <= 0L -> 0L
            rate > 1.0f -> (rawCoda / rate).roundToLong().coerceAtLeast(10L)
            else -> rawCoda
        }
        val pieces = splitEnglishPieces(lexical)
        if (pieces.size <= 1) {
            return listOf(ArticulatedToken(lexical + trailing, 0L, coda, total, pause))
        }
        // 优先使用 CMUdict 重读位置分配音节占比；未命中时回退首音节重读
        val stresses = PhoneticPriors.englishStressPattern(lexical)
        val ratios = if (stresses != null && stresses.isNotEmpty()) {
            List(pieces.size) { i ->
                val stressIdx = (i * stresses.size) / pieces.size
                when (stresses.getOrElse(stressIdx) { 0 }) {
                    1 -> 1.00f
                    2 -> 0.80f
                    else -> 0.58f
                }
            }
        } else {
            List(pieces.size) { if (it == 0) 1.00f else 0.72f }
        }
        val ratioSum = ratios.sum()
        return pieces.mapIndexed { i, piece ->
            val last = i == pieces.lastIndex
            ArticulatedToken(
                text = if (last) piece + trailing else piece,
                onsetMs = 0L,
                releaseMs = if (last) coda else 0L,
                weight = total * ratios[i] / ratioSum,
                pauseMs = if (last) pause else 0L,
            )
        }
    }

    /** 词尾辅音（收势）：未命中 CMUdict 时的拼写兜底。 */
    private fun codaMs(raw: String): Long {
        val letters = raw.trim().lowercase().filter { it in 'a'..'z' }
        if (letters.isEmpty()) return 0L
        val last = letters.last()
        return if (last in "aeiou" || last == 'y' || last == 'w') 0L else MAX_CODA_MS
    }

    internal fun splitEnglishPieces(raw: String): List<String> {
        val body = raw.trimEnd()
        val tail = raw.substring(body.length)
        if (body.length <= 2) return listOf(raw)
        val isVowel = { c: Char -> c.lowercaseChar() in "aeiou" }
        val lower = body.lowercase()
        // 元音或 y 接 -ing（going / being / crying / flying）：避免把 -ing 的 i 并入前一个元音核
        val ingBoundary = if (lower.endsWith("ing") && body.length >= 4) body.length - 3 else body.length
        val nuclei = mutableListOf<IntRange>()
        var i = 0
        while (i < body.length) {
            val c = body[i]
            val vowel = isVowel(c) ||
                (c.lowercaseChar() == 'y' && (i == 0 || !isVowel(body[i - 1])))
            if (!vowel) {
                i++
                continue
            }
            var j = i
            val limit = if (i < ingBoundary) ingBoundary else body.length
            while (j + 1 < limit && isVowel(body[j + 1])) j++
            nuclei += i..j
            i = j + 1
        }
        // 词尾不发音的 e / -ed / -es 不单独成音节（are / time / love / walked / loves）
        if (nuclei.size > 1) {
            val lastNucleus = nuclei.last()
            val singleE = lastNucleus.first == lastNucleus.last &&
                body[lastNucleus.first].lowercaseChar() == 'e'
            if (singleE && lastNucleus.last == body.lastIndex) {
                val lower = body.lowercase()
                val syllabicLe = lower.endsWith("le") && lower.length >= 3 && lower[lower.length - 3] !in "aeiouy"
                if (!syllabicLe) {
                    nuclei.removeAt(nuclei.lastIndex)
                }
            } else if (singleE && lastNucleus.last == body.lastIndex - 1 && body.length >= 4) {
                val lower = body.lowercase()
                val tailChar = lower.last()
                val prev = lower[lower.length - 3]
                val beforePrev = lower[lower.length - 4]
                val silentEd = tailChar == 'd' && prev !in "aeiouytd" && !(prev == 'l' && beforePrev !in "aeiouy")
                val sibilant = prev in "sxz" ||
                    lower.endsWith("shes") || lower.endsWith("ches") ||
                    lower.endsWith("ces") || lower.endsWith("ges")
                val silentEs = tailChar == 's' && prev !in "aeiouy" && !sibilant && !(prev == 'l' && beforePrev !in "aeiouy")
                if (silentEd || silentEs) {
                    nuclei.removeAt(nuclei.lastIndex)
                }
            }
        }
        if (nuclei.size <= 1) return listOf(raw)

        val pieces = mutableListOf<String>()
        var from = 0
        for (nucleus in nuclei) {
            val cut = nucleus.last + 1
            if (cut <= from) continue
            pieces += body.substring(from, cut)
            from = cut
        }
        if (from < body.length) pieces += body.substring(from)
        // 纯辅音碎片（如 forever 尾部的 r）并回前一段
        val merged = mutableListOf<String>()
        for (piece in pieces) {
            val consonantOnly = piece.none { isVowel(it) || it.lowercaseChar() == 'y' }
            if (merged.isNotEmpty() && consonantOnly) {
                merged[merged.lastIndex] = merged.last() + piece
            } else {
                merged += piece
            }
        }
        if (merged.isEmpty() || merged.size > 6) return listOf(raw)
        if (merged.joinToString("") != body) return listOf(raw)
        merged[merged.lastIndex] = merged.last() + tail
        return merged
    }
}

/** 逐字段：暗区 + 弹性 + 收势 + 气口。 */
internal data class ArticulatedToken(
    val text: String,
    val onsetMs: Long,
    val releaseMs: Long,
    val weight: Float,
    val pauseMs: Long,
    /** 促音这类「占时间但不点亮」的段。 */
    val silent: Boolean = false,
)

internal enum class KaraokeLanguage { ZH, JA, EN }
