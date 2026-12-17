package cp.player.core.lyrics

/**
 * 声学先验常数库：只放**没有语料也能站得住**的那部分。
 *
 * 历史说明：本文件前身叫 `OpenUtauTimingProfile`，注释里写着「整合 MFA / OpenUtau /
 * Synthesizer V / CASIA / ESD / MASC / JSUT」，但实际代码是一张手挑的几百字白名单 ——
 * 那种命名会误导后来人以为真的接了口气数据库。现在按职责拆开：
 * - 汉语的声母/韵母/声调 → 生成的 [PinyinTimingTable]（Unihan 全量，不再是白名单）；
 * - 日语汉字拍数 → 生成的 [KanjiMoraTable]（Unihan 全量）；
 * - 英语高频词音节数 / 重读位置 / 词尾收势 → 生成的 [EnglishLexiconTable]（CMUdict 6500 词）；
 * - 歌词虚词 / 叹词权重微调、未命中词的后缀音节规则、假名判定留在这里。
 */
internal object PhoneticPriors {

    /** 英文闭集虚词：在句中弱读，且落在行尾时不该大幅拖长。 */
    private val WEAK_FUNCTION_WORDS: Map<String, Float> = mapOf(
        "the" to 0.55f, "a" to 0.50f, "an" to 0.50f, "to" to 0.58f,
        "in" to 0.65f, "of" to 0.60f, "at" to 0.60f, "by" to 0.65f,
        "for" to 0.65f, "on" to 0.65f, "with" to 0.70f, "and" to 0.65f,
        "but" to 0.65f, "or" to 0.60f, "is" to 0.60f, "am" to 0.60f,
        "are" to 0.65f, "was" to 0.65f, "were" to 0.65f, "it" to 0.60f,
        "its" to 0.65f, "that" to 0.75f, "this" to 0.75f, "my" to 0.85f,
        "your" to 0.85f, "me" to 0.85f, "you" to 0.95f, "we" to 0.90f,
        "they" to 0.90f, "he" to 0.85f, "she" to 0.85f, "his" to 0.80f,
        "her" to 0.80f, "as" to 0.65f, "if" to 0.70f, "so" to 0.85f,
        "just" to 0.90f, "now" to 1.05f, "from" to 0.70f, "into" to 1.15f,
    )

    /** 抒情高频咏叹词 / 衬词：比普通实词更容易拖长。 */
    private val SUSTAIN_INTERJECTIONS: Map<String, Float> = mapOf(
        "yeah" to 1.75f, "yea" to 1.65f, "oh" to 1.70f, "ooh" to 1.80f,
        "ah" to 1.65f, "ahh" to 1.75f, "whoa" to 1.75f, "woah" to 1.75f,
        "hey" to 1.55f, "la" to 1.45f, "na" to 1.45f, "uh" to 1.30f,
    )

    /** 少量高频歌词核心实词权重微调。 */
    private val CORE_LYRIC_WEIGHTS: Map<String, Float> = mapOf(
        "love" to 1.40f, "heart" to 1.45f, "night" to 1.50f, "light" to 1.45f,
        "time" to 1.40f, "life" to 1.40f, "dream" to 1.45f, "eyes" to 1.45f,
        "soul" to 1.45f, "hold" to 1.35f, "feel" to 1.40f, "stay" to 1.40f,
        "day" to 1.35f, "way" to 1.35f, "say" to 1.30f, "fly" to 1.40f,
        "cry" to 1.40f, "sky" to 1.40f, "home" to 1.35f, "hope" to 1.35f,
        "pain" to 1.45f, "rain" to 1.40f, "tears" to 1.40f, "lost" to 1.35f,
        "fall" to 1.35f, "call" to 1.30f, "shine" to 1.40f, "free" to 1.40f,
        "world" to 1.40f, "mind" to 1.40f, "find" to 1.35f, "burn" to 1.40f,
        "dark" to 1.35f, "deep" to 1.40f, "keep" to 1.35f, "breathe" to 1.40f,
        "fire" to 1.75f, "desire" to 2.45f,
        "baby" to 1.90f, "never" to 1.65f, "forever" to 2.80f, "together" to 2.70f,
        "always" to 1.80f, "remember" to 2.60f, "beautiful" to 2.55f, "somebody" to 2.45f,
        "everybody" to 3.15f, "without" to 1.70f, "waiting" to 1.75f, "falling" to 1.75f,
        "calling" to 1.75f, "broken" to 1.65f, "lonely" to 1.70f, "shadow" to 1.60f,
        "memories" to 2.50f, "believing" to 2.55f, "reason" to 1.65f, "season" to 1.65f,
        "silence" to 1.70f, "promise" to 1.65f, "heaven" to 1.70f, "angel" to 1.70f,
    )

    internal fun cleanEnglishWord(word: String): String =
        word.lowercase().filter { it in 'a'..'z' }

    fun isWeakEnglishFunctionWord(word: String): Boolean {
        val clean = cleanEnglishWord(word)
        return clean in WEAK_FUNCTION_WORDS && clean != "now" && clean != "you"
    }

    fun isSustainEnglishWord(word: String): Boolean {
        val clean = cleanEnglishWord(word)
        if (clean in SUSTAIN_INTERJECTIONS) return true
        if (clean.length < 2) return false
        return clean.matches(Regex("(o+h*|a+h+|y+e+a+h*|w+o+a+h*|h+e+y+|l+a+|n+a+)"))
    }

    /** 该英文词在词典里的权重（覆盖表优先，其次按 CMUdict 重读模式合成）；未命中返回 null。 */
    fun lexiconWeight(word: String): Float? {
        val clean = cleanEnglishWord(word)
        if (clean.isEmpty()) return null
        WEAK_FUNCTION_WORDS[clean]?.let { return it }
        SUSTAIN_INTERJECTIONS[clean]?.let { return it }
        CORE_LYRIC_WEIGHTS[clean]?.let { return it }

        val stresses = EnglishLexiconTable.stressPattern(clean) ?: return null
        val syllables = EnglishLexiconTable.syllableCount(clean) ?: stresses.size
        if (syllables <= 1) return 1.35f
        var sum = 0f
        for (i in 0 until syllables) {
            val s = stresses.getOrElse(i) { 0 }
            sum += when (s) {
                1 -> 1.15f
                2 -> 0.90f
                else -> 0.68f
            }
        }
        return sum
    }

    /** 查询 CMUdict 音节重读位置数组（`0=非重读, 1=主重读, 2=次重读`）；未命中返回 null。 */
    fun englishStressPattern(word: String): IntArray? {
        val clean = cleanEnglishWord(word)
        if (clean.isEmpty()) return null
        return EnglishLexiconTable.stressPattern(clean)
    }

    /** 查询 CMUdict 词尾辅音收势毫秒数；未命中返回 null。 */
    fun englishCodaMs(word: String): Long? {
        val clean = cleanEnglishWord(word)
        if (clean.isEmpty()) return null
        return when (EnglishLexiconTable.codaClass(clean)) {
            0 -> 0L
            1 -> 15L
            2 -> 30L
            3 -> 45L
            else -> null
        }
    }

    /**
     * 音节数：CMUdict 词典优先，未命中则按元音组 + 常见后缀规则（`-tion` / `-ed` / `-es` / silent `-e`）估算。
     */
    fun estimateEnglishSyllables(word: String): Int {
        val clean = cleanEnglishWord(word)
        if (clean.isEmpty()) return 1
        EnglishLexiconTable.syllableCount(clean)?.let { return it }
        if (clean.length <= 3) return 1

        var count = countVowelGroups(clean)

        // -tion / -sion / -cian 尾缀前的 ia/ea/ua 往往形成元音分立（cre-a-tion, sit-u-a-tion）
        for (suffix in listOf("tion", "sion", "cian")) {
            if (clean.endsWith(suffix) && clean.length > suffix.length + 1) {
                val beforeSuffix = clean.substring(0, clean.length - suffix.length)
                if (beforeSuffix.endsWith("ia") || beforeSuffix.endsWith("ea") || beforeSuffix.endsWith("ua")) {
                    count++
                }
                break
            }
        }

        // 不发音的词尾 -ed：前面是非 t/d/元音 的辅音，且非辅音+led（settled）
        if (clean.endsWith("ed") && count > 1 && clean.length >= 4) {
            val prev = clean[clean.length - 3]
            val beforePrev = clean[clean.length - 4]
            val syllabicLed = prev == 'l' && beforePrev !in "aeiouy"
            if (prev !in "aeiouytd" && !syllabicLed) {
                count--
            }
        } else if (clean.endsWith("es") && count > 1 && clean.length >= 4) {
            // 仅咝音后或辅音+les（candles）的 -es 发音；其余如 loves / makes / smiles 不单独成音节
            val prev = clean[clean.length - 3]
            val beforePrev = clean[clean.length - 4]
            val sibilant = prev in "sxz" ||
                clean.endsWith("shes") || clean.endsWith("ches") ||
                clean.endsWith("ces") || clean.endsWith("ges")
            val syllabicLes = prev == 'l' && beforePrev !in "aeiouy"
            if (prev !in "aeiouy" && !sibilant && !syllabicLes) {
                count--
            }
        } else if (clean.endsWith("e") && !clean.endsWith("ee") && count > 1) {
            // 仅「辅音 + le」（table / little）保留成音节；元音 + le（smile / while）的 e 不发音
            val syllabicLe = clean.endsWith("le") && clean.length >= 3 && clean[clean.length - 3] !in "aeiouy"
            if (!syllabicLe) {
                count--
            }
        }

        return count.coerceAtLeast(1)
    }

    private fun countVowelGroups(clean: String): Int {
        var count = 0
        var prevIsVowel = false
        for (c in clean) {
            val isVowel = c in "aeiouy"
            if (isVowel && !prevIsVowel) count++
            prevIsVowel = isVowel
        }
        return count
    }

    fun isJapaneseKana(c: Char): Boolean = (c in '\u3040'..'\u309F') || (c in '\u30A0'..'\u30FF')

    fun isSmallKana(c: Char): Boolean = c in "ゃゅょぁぃぅぇぉゎャュョァィゥェォヮ"
}
