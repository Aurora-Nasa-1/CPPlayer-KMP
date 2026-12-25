package cp.player.app.ai

import cp.player.app.ai.AiSearchEngine.Candidate
import cp.player.core.music.StyleTag

/**
 * AI 搜索的候选去重、词法/属性打分、否定过滤与 RRF 融合排序模块。
 */
internal object AiSearchScoring {
    private const val MAX_HITS = 60
    private const val MIN_SEMANTIC_SIM = 0.28
    private const val SEMANTIC_BAND = 0.25
    private const val RRF_K = 12.0
    private const val MAX_BIGRAM_SCORE = 3.2
    private val UNKNOWN_ARTIST_NAMES = setOf("unknown", "未知", "未知歌手", "various artists", "va")

    const val MIN_SIM_THRESHOLD = MIN_SEMANTIC_SIM

    fun dedupeCandidates(candidates: List<Candidate>): List<Candidate> {
        val byKey = LinkedHashMap<String, Candidate>()
        for (candidate in candidates) {
            val track = candidate.track
            val key = track.originalMediaId?.takeIf { it.isNotBlank() } ?: track.id
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = candidate
                continue
            }
            if (sourcePriority(candidate.source) < sourcePriority(existing.source)) {
                mergeCandidateMetadata(winner = candidate, donor = existing)
                byKey[key] = candidate
            } else {
                mergeCandidateMetadata(winner = existing, donor = candidate)
            }
        }
        return byKey.values.toList()
    }

    private fun mergeCandidateMetadata(winner: Candidate, donor: Candidate) {
        winner.extraTags += donor.extraTags
        winner.profileStyles += donor.profileStyles
        winner.profileMoods += donor.profileMoods
        winner.profileScenes += donor.profileScenes
        if (winner.detail == null) winner.detail = donor.detail
        if (winner.year == null) winner.year = donor.year
        if (winner.language == null) winner.language = donor.language
        if (winner.era == null) winner.era = donor.era
        if (winner.lyricsSnippet == null) winner.lyricsSnippet = donor.lyricsSnippet
        if (winner.profileSummary == null) winner.profileSummary = donor.profileSummary
    }

    fun scoreLexically(
        candidates: List<Candidate>,
        intent: AiSearchIntent,
        matchedStyleTags: List<StyleTag>,
        rawQuery: String,
    ) {
        val queryLower = rawQuery.lowercase()
        val tokenized = AiSearchIntentParser.tokenizeQuery(rawQuery)
        val styleTerms = LinkedHashSet<String>()
        intent.styles.forEach { if (it.isNotBlank()) styleTerms += it.trim() }
        matchedStyleTags.forEach { tag ->
            if (tag.name.isNotBlank()) styleTerms += tag.name.trim()
            tag.englishName?.takeIf { it.isNotBlank() }?.let { styleTerms += it.trim() }
        }
        val styleExpanded = styleTerms.map { term ->
            val lower = term.lowercase()
            val aliases = AiSearchIntentParser.STYLE_ALIASES[lower].orEmpty().map { it.lowercase() }
            term to (listOf(lower) + aliases).distinct()
        }
        val artistTerms = intent.artists.map { it.trim() }.filter { it.length >= 2 }
        val keywordTerms = intent.keywords.map { it.trim() }.filter { it.length >= 2 }
        val moodTerms = intent.moods.map { it.trim() }.filter { it.length >= 2 }
        val eraFilters = intent.eras.mapNotNull { era -> parseEraRange(era)?.let { era to it } }
        val languageFilters = intent.languages.mapNotNull { lang ->
            AiSearchIntentParser.canonicalLanguage(lang)?.let { canon -> lang to canon }
        }
        val exclusionPatterns = buildExclusionTerms(intent.excludeTerms)

        for (candidate in candidates) {
            val track = candidate.track
            val combinedStyles = (candidate.extraTags + candidate.profileStyles).filter { it.isNotBlank() }
            val combinedMoods = (candidate.profileMoods + candidate.profileScenes).filter { it.isNotBlank() }
            val text = buildString {
                append(track.name).append(' ')
                append(track.artist).append(' ')
                append(track.album.orEmpty()).append(' ')
                append(candidate.detail.orEmpty()).append(' ')
                append(combinedStyles.joinToString(" ")).append(' ')
                append(combinedMoods.joinToString(" ")).append(' ')
                append(candidate.language.orEmpty()).append(' ')
                append(candidate.era.orEmpty()).append(' ')
                append(candidate.profileSummary.orEmpty()).append(' ')
                append(candidate.lyricsSnippet.orEmpty())
            }.lowercase()

            if (exclusionPatterns.isNotEmpty() && matchesExclusion(candidate, text, exclusionPatterns)) {
                candidate.excluded = true
                candidate.lexicalScore = -100.0
                continue
            }

            var score = 0.0

            // 1) 歌手命中
            for (artist in artistTerms) {
                if (track.artist.contains(artist, ignoreCase = true) || text.contains(artist.lowercase())) {
                    score += 5.0
                    candidate.matchedArtists += artist
                }
            }
            val artistParts = track.artist.split('/', ',', '，', '、', '&', ';')
                .map { it.trim() }
                .filter { it.length >= 2 && it.lowercase() !in UNKNOWN_ARTIST_NAMES }
            for (part in artistParts) {
                if (queryLower.contains(part.lowercase())) {
                    score += 4.5
                    candidate.matchedArtists += part
                }
            }

            // 2) 风格 / 标签命中
            for ((displayStyle, variants) in styleExpanded) {
                val hitTag = combinedStyles.firstOrNull { tag ->
                    val tagLower = tag.lowercase()
                    variants.any { v -> tagLower == v || tagLower.contains(v) || v.contains(tagLower) }
                }
                if (hitTag != null || variants.any { text.contains(it) }) {
                    score += 4.0
                    candidate.matchedStyles += (hitTag ?: displayStyle)
                }
            }
            for (tag in combinedStyles) {
                val tagLower = tag.trim().lowercase()
                if (tagLower.length >= 2 && queryLower.contains(tagLower)) {
                    score += 3.5
                    candidate.matchedStyles += tag.trim()
                }
            }

            // 3) 情绪 / 场景词命中
            for (mood in moodTerms) {
                if (text.contains(mood.lowercase())) {
                    score += 2.2
                    candidate.matchedMoods += mood
                }
            }
            for (tag in combinedMoods) {
                val tagLower = tag.trim().lowercase()
                if (tagLower.length >= 2 && queryLower.contains(tagLower)) {
                    score += 2.0
                    candidate.matchedMoods += tag.trim()
                }
            }

            // 4) 年代约束匹配
            if (eraFilters.isNotEmpty()) {
                val candidateRange = candidateEraRange(candidate, text)
                if (candidateRange != null) {
                    val matchedEra = eraFilters.firstOrNull { (_, targetRange) ->
                        rangesOverlap(candidateRange, targetRange)
                    }
                    if (matchedEra != null) {
                        score += 3.5
                        candidate.matchedKeywords += matchedEra.first
                    } else {
                        score -= 1.5
                    }
                }
            }

            // 5) 语种 / 纯音乐约束匹配
            if (languageFilters.isNotEmpty()) {
                val candidateLangs = inferCandidateLanguages(candidate, text)
                val matchedLang = languageFilters.firstOrNull { (_, targetCanon) ->
                    targetCanon in candidateLangs
                }
                if (matchedLang != null) {
                    score += 3.2
                    candidate.matchedKeywords += matchedLang.first
                } else if (candidateLangs.isNotEmpty()) {
                    score -= 1.5
                }
            }

            // 6) 意图关键词
            for (keyword in keywordTerms) {
                if (text.contains(keyword.lowercase())) {
                    score += 2.0
                    candidate.matchedKeywords += keyword
                }
            }

            // 7) 中文切词短语与二元词组
            if (queryLower.length >= 2 && text.contains(queryLower)) {
                score += 2.5
            } else {
                for (phrase in tokenized.phrases) {
                    if (text.contains(phrase)) {
                        score += 1.6
                        candidate.matchedKeywords += phrase
                    }
                }
                var bigramPoints = 0.0
                for (bg in tokenized.bigrams) {
                    if (text.contains(bg)) {
                        bigramPoints += 0.8
                        if (bigramPoints >= MAX_BIGRAM_SCORE) {
                            bigramPoints = MAX_BIGRAM_SCORE
                            break
                        }
                    }
                }
                score += bigramPoints
            }

            candidate.matchedTags += candidate.matchedArtists
            candidate.matchedTags += candidate.matchedStyles
            candidate.matchedTags += candidate.matchedMoods
            candidate.matchedTags += candidate.matchedKeywords
            candidate.lexicalScore = score
        }
    }

    private fun buildExclusionTerms(excludeTerms: List<String>): List<List<String>> {
        val symmetricTables = listOf(
            AiSearchIntentParser.STYLE_ALIASES,
            AiSearchIntentParser.LANGUAGE_SYNONYMS,
        )
        return excludeTerms.mapNotNull { raw ->
            val clean = raw.trim().lowercase()
            if (clean.isEmpty()) return@mapNotNull null
            val expanded = LinkedHashSet<String>()
            expanded += clean
            // EXCLUDE_ALIASES 为上位词→下位词映射（如 摇滚→金属），仅做正向展开以免排除「金属」误杀全部「摇滚」。
            AiSearchIntentParser.EXCLUDE_ALIASES[clean]?.forEach { expanded += it.lowercase() }
            for (table in symmetricTables) {
                table[clean]?.forEach { expanded += it.lowercase() }
                for ((k, values) in table) {
                    if (values.any { it.equals(clean, ignoreCase = true) }) {
                        expanded += k.lowercase()
                        values.forEach { expanded += it.lowercase() }
                    }
                }
            }
            expanded.toList()
        }
    }

    private fun matchesExclusion(
        candidate: Candidate,
        lowerText: String,
        exclusionGroups: List<List<String>>,
    ): Boolean {
        val inferredLangs = inferCandidateLanguages(candidate, lowerText).map { it.lowercase() }.toSet()
        for (group in exclusionGroups) {
            for (term in group) {
                if (term.isEmpty()) continue
                if (lowerText.contains(term) || term in inferredLangs) return true
                val canonical = AiSearchIntentParser.canonicalLanguage(term)?.lowercase()
                if (canonical != null && canonical in inferredLangs) return true
            }
        }
        return false
    }

    private fun parseEraRange(raw: String): IntRange? {
        val lower = raw.trim().lowercase()
        if (lower.isEmpty()) return null
        if ("老歌" in lower || "怀旧" in lower || "经典" in lower) return 1950..2012
        val fourDigitDecade = Regex("(19\\d0|20[0-2]0)").find(lower)?.groupValues?.get(1)?.toIntOrNull()
        if (fourDigitDecade != null) return fourDigitDecade..(fourDigitDecade + 9)
        val shortDecade = Regex("\\b([5-9]0|00|10|20)(?:年代|s)?\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("([5-9]0|00|10|20)年代").find(lower)?.groupValues?.get(1)?.toIntOrNull()
        if (shortDecade != null) {
            val base = if (shortDecade >= 50) 1900 + shortDecade else 2000 + shortDecade
            return base..(base + 9)
        }
        val exactYear = Regex("\\b(19\\d{2}|20[0-2]\\d)\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()
        return if (exactYear != null) exactYear..exactYear else null
    }

    private fun candidateEraRange(candidate: Candidate, lowerText: String): IntRange? {
        candidate.year?.let { y -> if (y in 1900..2100) return y..y }
        candidate.era?.let { e -> parseEraRange(e)?.let { return it } }
        val inText = Regex("(?:19\\d0|20[0-2]0)年代?|(?:[789]0|00|10|20)年代").find(lowerText)?.value
        return inText?.let { parseEraRange(it) }
    }

    private fun rangesOverlap(a: IntRange, b: IntRange): Boolean =
        a.first <= b.last && b.first <= a.last

    private fun inferCandidateLanguages(candidate: Candidate, lowerText: String): Set<String> {
        val langs = LinkedHashSet<String>()
        candidate.language?.let { lang -> AiSearchIntentParser.canonicalLanguage(lang)?.let { langs += it } }
        for (tag in candidate.extraTags + candidate.profileStyles) {
            AiSearchIntentParser.canonicalLanguage(tag)?.let { langs += it }
        }
        candidate.detail?.let { AiSearchIntentParser.canonicalLanguage(it)?.let { c -> langs += c } }
        if (langs.isNotEmpty()) return langs

        val sample = buildString {
            append(candidate.track.name).append(' ')
            candidate.lyricsSnippet?.let { append(it) }
        }
        var hasKana = false
        var hasHangul = false
        var hasHanzi = false
        var hasLatin = false
        for (ch in sample) {
            when (ch.code) {
                in 0x3040..0x30FF -> hasKana = true
                in 0xAC00..0xD7AF, in 0x1100..0x11FF -> hasHangul = true
                in 0x4E00..0x9FFF -> hasHanzi = true
                in 'A'.code..'Z'.code, in 'a'.code..'z'.code -> hasLatin = true
            }
        }
        when {
            hasKana -> langs += "日语"
            hasHangul -> langs += "韩语"
            hasHanzi -> langs += "华语"
            hasLatin -> langs += "英语"
        }
        if (lowerText.contains("纯音乐") || lowerText.contains("instrumental") || lowerText.contains("钢琴曲")) {
            langs += "纯音乐"
        }
        return langs
    }

    fun rankHits(
        candidates: List<Candidate>,
        usedEmbedding: Boolean,
        excludedTrackIds: Set<String> = emptySet(),
    ): List<AiSearchHit> {
        val active = candidates.filter { !it.excluded }
        val maxSemantic = if (usedEmbedding) active.maxOfOrNull { it.semanticSim } ?: 0.0 else 0.0
        val semanticFloor = maxOf(MIN_SEMANTIC_SIM, maxSemantic - SEMANTIC_BAND)
        val semanticSpan = (maxSemantic - semanticFloor).coerceAtLeast(0.05)

        val lexicalRankMap = HashMap<String, Int>()
        active.filter { it.lexicalScore > 0.0 }
            .sortedByDescending { it.lexicalScore }
            .forEachIndexed { idx, candidate -> lexicalRankMap[AiIndexKeys.of(candidate.track)] = idx + 1 }

        val semanticRankMap = HashMap<String, Int>()
        if (usedEmbedding) {
            active.filter { it.semanticSim >= semanticFloor }
                .sortedByDescending { it.semanticSim }
                .forEachIndexed { idx, candidate -> semanticRankMap[AiIndexKeys.of(candidate.track)] = idx + 1 }
        }

        val scored = active.mapNotNull { candidate ->
            val lexical = candidate.lexicalScore
            val semanticPassed = usedEmbedding && candidate.semanticSim >= semanticFloor
            val semantic = if (semanticPassed) candidate.semanticSim else 0.0
            if (lexical <= 0.0 && semantic <= 0.0) return@mapNotNull null

            val normSemantic = if (semanticPassed) {
                ((candidate.semanticSim - semanticFloor) / semanticSpan).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            val candidateKey = AiIndexKeys.of(candidate.track)
            val lexRank = lexicalRankMap[candidateKey] ?: 0
            val semRank = semanticRankMap[candidateKey] ?: 0
            val rrfLex = if (lexRank > 0) 1.0 / (RRF_K + lexRank) else 0.0
            val rrfSem = if (semRank > 0) 1.0 / (RRF_K + semRank) else 0.0

            val totalScore = lexical +
                (normSemantic * 3.5 + semantic * 2.5) +
                (rrfLex + rrfSem) * 18.0 +
                sourceBias(candidate.source)

            AiSearchHit(
                track = candidate.track,
                source = candidate.source,
                sourceDetail = candidate.detail,
                score = totalScore,
                matchedTags = candidate.matchedTags.toList(),
                matchedArtists = candidate.matchedArtists.toList(),
                matchedStyles = candidate.matchedStyles.toList(),
                matchedMoods = candidate.matchedMoods.toList(),
                matchedKeywords = candidate.matchedKeywords.toList(),
                semanticSimilarity = if (semanticPassed) candidate.semanticSim else null,
            )
        }.sortedWith(
            compareByDescending<AiSearchHit> { it.score }
                .thenBy { sourcePriority(it.source) }
                .thenBy { it.track.name.length },
        )
        if (excludedTrackIds.isEmpty()) return scored.take(MAX_HITS)
        val fresh = scored.filter { hit ->
            val key = hit.track.originalMediaId?.takeIf { it.isNotBlank() } ?: hit.track.id
            key !in excludedTrackIds
        }
        return if (fresh.isNotEmpty()) fresh.take(MAX_HITS) else scored.take(MAX_HITS)
    }

    fun sourcePriority(source: AiSearchSource): Int = when (source) {
        AiSearchSource.LOCAL -> 0
        AiSearchSource.CACHE -> 1
        AiSearchSource.PLAYLIST -> 2
        AiSearchSource.CLOUD -> 3
        AiSearchSource.STYLE -> 4
        AiSearchSource.ONLINE -> 5
    }

    private fun sourceBias(source: AiSearchSource): Double = when (source) {
        AiSearchSource.LOCAL -> 0.15
        AiSearchSource.CACHE -> 0.12
        AiSearchSource.PLAYLIST -> 0.08
        AiSearchSource.CLOUD -> 0.06
        AiSearchSource.STYLE -> 0.04
        AiSearchSource.ONLINE -> 0.02
    }
}
