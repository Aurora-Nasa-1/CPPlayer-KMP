package cp.player.app.ai

import cp.player.app.AppModel
import cp.player.app.repository.MusicRepository
import cp.player.app.repository.SearchType
import cp.player.core.BackendResult
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.media.MediaType
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.StyleTag
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import cp.player.core.util.stableHash64
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.sqrt

/**
 * AI 曲库搜索：混合「意图解析 + 关键词/标签匹配 + 可选向量语义相似度」的多来源检索。
 *
 * 候选来源：我的歌单、播放缓存、本地音频、账号云盘、在线曲风标签曲目与在线曲库。
 * 所有 AI 能力都可降级：
 * - 未配置 LLM 或调用失败 → 本地规则解析意图（风格别名 + 关键词切分）；
 * - 未配置向量化模型或调用失败 → 仅用关键词与标签打分；
 * - 任一来源失败 → 忽略该来源，其余来源照常返回。
 *
 * 缓存：
 * - 向量按 `模型 + 文本哈希` 存有界 LRU，跨查询复用，重复搜索不再消耗向量化额度；
 * - 完整结果按 `音源 + 账号 + 查询 + 歌单集合 + 模型配置` 缓存 90 秒，配置或歌单变化自动失效。
 */
class AiSearchEngine {

    companion object {
        val shared: AiSearchEngine by lazy { AiSearchEngine() }

        private const val MAX_PLAYLISTS = 20
        private const val PLAYLIST_TRACK_LIMIT = 150
        private const val MAX_CLOUD_TRACKS = 200
        private const val MAX_STYLE_TAGS = 3
        private const val STYLE_TRACK_LIMIT = 20
        private const val ONLINE_SEARCH_LIMIT = 12
        private const val MAX_CANDIDATES = 4000
        private const val EMBED_POOL_MAX = 60
        private const val EMBED_POOL_MIN_FILL = 24
        private const val MAX_HITS = 60
        private const val EMBED_CACHE_MAX = 1024
        private const val EMBED_REQUEST_BATCH = 32
        private const val RESULT_CACHE_MAX = 32
        private const val RESULT_CACHE_TTL_MS = 90_000L
        private const val LLM_TIMEOUT_MS = 12_000L
        private const val MIN_SEMANTIC_SIM = 0.28

        /** 常见口语风格词 → 目录风格名称候选。 */
        private val STYLE_ALIASES: Map<String, List<String>> = mapOf(
            "电音" to listOf("电子", "Electronic", "Electronica", "电音"),
            "电子" to listOf("电子", "Electronic"),
            "kpop" to listOf("K-Pop", "KPop", "韩国流行", "韩流"),
            "k-pop" to listOf("K-Pop", "KPop", "韩国流行"),
            "rap" to listOf("说唱", "Rap", "Hip-Hop"),
            "说唱" to listOf("说唱", "Rap", "Hip-Hop"),
            "hiphop" to listOf("说唱", "Hip-Hop", "Rap"),
            "hip-hop" to listOf("说唱", "Hip-Hop", "Rap"),
            "rnb" to listOf("R&B", "节奏布鲁斯"),
            "r&b" to listOf("R&B", "节奏布鲁斯"),
            "摇滚" to listOf("摇滚", "Rock"),
            "民谣" to listOf("民谣", "Folk"),
            "爵士" to listOf("爵士", "Jazz"),
            "古典" to listOf("古典", "Classical"),
            "轻音乐" to listOf("轻音乐", "Easy Listening", "New Age"),
            "古风" to listOf("古风", "中国风"),
            "二次元" to listOf("二次元", "ACG", "Anime"),
            "lofi" to listOf("Lo-Fi", "Lofi"),
            "lo-fi" to listOf("Lo-Fi", "Lofi"),
            "氛围" to listOf("氛围", "Ambient"),
            "金属" to listOf("金属", "Metal"),
            "朋克" to listOf("朋克", "Punk"),
            "舞曲" to listOf("舞曲", "Dance", "EDM"),
            "edm" to listOf("电子", "EDM", "Dance"),
        )

        private val STOP_WORDS = setOf(
            "我", "我们", "想要", "想听", "我想", "我要", "一些", "一点", "的", "歌", "歌曲", "音乐",
            "风格", "类型", "歌手", "艺人", "唱", "唱的", "类似", "像", "那种", "找", "搜索", "推荐",
            "来点", "适合", "artist", "artists", "song", "songs", "music", "style", "like", "some",
            "want", "find", "by", "the", "a", "an", "of", "and", "or", "play", "with",
        )

        private val QUERY_SPLIT = Regex("[\\s,，、;；/|·+]+")
        private val UNKNOWN_ARTIST_NAMES = setOf("unknown", "未知", "未知歌手", "various artists", "va")
        private val FRESH_BATCH_HINTS = listOf(
            "换一批", "换几首", "再来一批", "换点别的", "换一些", "换一换", "换歌",
            "other", "another batch", "different", "something else",
        )
        private const val MAX_HISTORY_TURNS = 4
    }

    private data class TimedValue<T>(val value: T, val atMs: Long)

    private class Candidate(
        val track: TrackSummary,
        val source: AiSearchSource,
        var detail: String? = null,
        val extraTags: MutableSet<String> = LinkedHashSet(),
        var lexicalScore: Double = 0.0,
        var semanticSim: Double = 0.0,
        val matchedTags: LinkedHashSet<String> = LinkedHashSet(),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val lock = Any()
    private val embeddingCache = LinkedHashMap<String, List<Float>>()
    private val resultCache = LinkedHashMap<String, TimedValue<AiSearchResult>>()

    /** 清空向量与结果缓存（设置页「清除 AI 搜索缓存」）。 */
    fun clearCaches() {
        platformSynchronized(lock) {
            embeddingCache.clear()
            resultCache.clear()
        }
        // 持久化的全局向量索引（内存 + 磁盘文件）一并清除。
        LibraryVectorIndex.shared.clear()
    }

    fun embeddingCacheSize(): Int = platformSynchronized(lock) { embeddingCache.size }

    /**
     * 执行一次 AI 曲库搜索。
     *
     * @param query 用户自然语言描述，例如「我想要周杰伦的歌，电音风格」
     * @param playlists 当前曲库歌单（用于歌单内歌曲候选）
     * @param config AI 配置（LLM 与向量化端点）
     * @param includeOnline 是否同时检索在线曲库（曲风标签曲目与关键词在线搜索）
     * @param history 多轮追问的历史上下文轮次
     */
    suspend fun search(
        query: String,
        playlists: List<PlaylistSummary>,
        config: AiConfig = AiConfigManager.instance.currentConfig,
        includeOnline: Boolean = true,
        history: List<AiSearchTurn> = emptyList(),
    ): AiSearchResult {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) return AiSearchResult(query = query)

        val llmReady = config.isFeatureReady(AiFeatureId.AI_SEARCH)
        val embeddingReady = config.isFeatureEnabled(AiFeatureId.AI_SEARCH) && config.hasEmbeddingConfig()
        val trimmedHistory = history.takeLast(MAX_HISTORY_TURNS)
        val cacheKey = buildResultKey(normalizedQuery, playlists, config, includeOnline, trimmedHistory)
        val cached = platformSynchronized(lock) {
            val entry = resultCache[cacheKey]
            if (entry != null && currentTimeMillis() - entry.atMs < RESULT_CACHE_TTL_MS) entry.value else null
        }
        if (cached != null) return cached.copy(fromCache = true)

        val result = withContext(PlatformDispatchers.IO) {
            performSearch(normalizedQuery, playlists, config, includeOnline, llmReady, embeddingReady, trimmedHistory)
        }
        platformSynchronized(lock) {
            resultCache.remove(cacheKey)
            resultCache[cacheKey] = TimedValue(result, currentTimeMillis())
            while (resultCache.size > RESULT_CACHE_MAX) {
                resultCache.remove(resultCache.keys.first())
            }
        }
        return result
    }

    private suspend fun performSearch(
        query: String,
        playlists: List<PlaylistSummary>,
        config: AiConfig,
        includeOnline: Boolean,
        llmReady: Boolean,
        embeddingReady: Boolean,
        history: List<AiSearchTurn>,
    ): AiSearchResult {
        val repo = AppModel.musicRepository
        val catalog = runCatching { repo.getStyleTags() }
            .getOrNull()
            .let { (it as? BackendResult.Success)?.data }
            .orEmpty()

        var usedLlm = false
        val rawLocalIntent = parseIntentLocally(query, catalog)
        var intent = if (history.isEmpty()) {
            rawLocalIntent
        } else {
            mergeFollowUpLocally(query, rawLocalIntent, history)
        }
        if (llmReady) {
            val llmIntent = runCatching {
                withTimeoutOrNull(LLM_TIMEOUT_MS) { parseIntentWithLlm(query, catalog, config, history) }
            }.getOrNull()
            if (llmIntent != null) {
                intent = if (history.isEmpty()) {
                    mergeIntent(llmIntent, rawLocalIntent)
                } else {
                    finalizeFollowUpLlmIntent(llmIntent, query, history)
                }
                usedLlm = true
            }
        }

        val effectiveQuery = intent.refinedQuery.ifBlank {
            if (history.isEmpty()) query else (history.map { it.query } + query).joinToString(" ").trim()
        }
        val matchedStyleTags = resolveStyleTags(intent, catalog)
        val candidates = gatherCandidates(repo, playlists, intent, matchedStyleTags, includeOnline).toMutableList()
        scoreLexically(candidates, intent, matchedStyleTags, effectiveQuery)
        val usedEmbedding = if (embeddingReady) {
            applySemanticScores(candidates, intent, effectiveQuery, config)
        } else {
            false
        }
        val excludedIds = if (intent.excludePrevious && history.isNotEmpty()) {
            history.flatMapTo(HashSet()) { it.hitTrackIds }
        } else {
            emptySet()
        }
        val hits = rankHits(candidates, usedEmbedding, excludedIds)
        return AiSearchResult(
            query = query,
            hits = hits,
            intent = intent,
            usedLlm = usedLlm,
            usedEmbedding = usedEmbedding,
            llmConfigured = llmReady,
            embeddingConfigured = embeddingReady,
            candidateCount = candidates.size,
            searchedAtMs = currentTimeMillis(),
        )
    }

    private fun buildResultKey(
        query: String,
        playlists: List<PlaylistSummary>,
        config: AiConfig,
        includeOnline: Boolean,
        history: List<AiSearchTurn>,
    ): String {
        val playlistKey = playlists.map { it.resourceId }.sorted().joinToString(",")
        val historyKey = history.joinToString("->") { turn ->
            "${turn.query.lowercase()}:${turn.hitTrackIds.size}:${turn.hitTrackIds.firstOrNull().orEmpty()}"
        }
        return listOf(
            AppModel.activeProviderId(),
            AppModel.userProfileFlow.value?.resourceId.orEmpty(),
            query.lowercase(),
            stableHash64(historyKey),
            stableHash64(playlistKey),
            config.effectiveEmbeddingModel(),
            stableHash64("${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}"),
            config.effectiveModelFor(AiFeatureId.AI_SEARCH),
            includeOnline.toString(),
        ).joinToString("|")
    }

    // ======================== 意图解析 ========================

    private suspend fun parseIntentWithLlm(
        query: String,
        catalog: List<StyleTag>,
        config: AiConfig,
        history: List<AiSearchTurn>,
    ): AiSearchIntent? {
        val styleHint = catalog.map { it.name }.distinct().take(80).joinToString("、").take(600)
        val systemPrompt = if (history.isEmpty()) {
            buildString {
                appendLine("你是音乐搜索意图解析器。把用户的找歌描述解析为严格 JSON（不要 markdown 代码块，不要解释）：")
                appendLine("""{"artists":["歌手名"],"styles":["风格或曲风"],"moods":["情绪或场景"],"keywords":["其他关键词"],"searchKeyword":"用于在线曲库搜索的精简关键词"}""")
                append("规则：只输出 JSON；没有的字段给空数组或空串；风格尽量用常见中文名")
                if (styleHint.isNotBlank()) append("（可参考：$styleHint）")
                append("。")
            }
        } else {
            buildString {
                appendLine("你是支持多轮追问的音乐搜索意图解析器。结合历史检索上下文与当前追问，输出最新完整检索意图为严格 JSON（不要 markdown 代码块，不要解释）：")
                appendLine("""{"artists":["歌手名"],"styles":["风格或曲风"],"moods":["情绪或场景"],"keywords":["其他关键词"],"searchKeyword":"用于在线曲库搜索的精简关键词","refinedQuery":"合并历史与追问后的完整找歌描述","excludePrevious":false}""")
                appendLine("规则：1. 补充条件时保留历史有效条件并合并新条件；2. 修改或否定条件时替换或移除对应条件；3. 要求换一批/换几首时保留核心条件并设 excludePrevious=true；4. 只输出 JSON；没有的字段给空数组、空串或 false；风格尽量用常见中文名")
                if (styleHint.isNotBlank()) append("（可参考：$styleHint）")
                append("。")
            }
        }
        val prompt = if (history.isEmpty()) {
            query
        } else {
            buildString {
                appendLine("历史检索：")
                history.forEachIndexed { idx, turn ->
                    append("${idx + 1}. 「${turn.query}」")
                    val parts = listOfNotNull(
                        turn.intent.artists.takeIf { it.isNotEmpty() }?.let { "歌手=${it.joinToString(",")}" },
                        turn.intent.styles.takeIf { it.isNotEmpty() }?.let { "风格=${it.joinToString(",")}" },
                        turn.intent.moods.takeIf { it.isNotEmpty() }?.let { "情绪=${it.joinToString(",")}" },
                        turn.intent.keywords.takeIf { it.isNotEmpty() }?.let { "关键词=${it.joinToString(",")}" },
                    )
                    if (parts.isNotEmpty()) append("（${parts.joinToString("；")}）")
                    if (idx == history.lastIndex && turn.hitSummary.isNotEmpty()) {
                        append("｜上轮已展示：${turn.hitSummary.joinToString("，")}")
                    }
                    appendLine()
                }
                append("当前追问：").append(query)
            }
        }
        val raw = AiConfigManager.instance.streamChat(
            prompt = prompt,
            systemPrompt = systemPrompt,
            onChunk = {},
            config = config,
            debugFeature = if (history.isEmpty()) "AI 搜索意图解析" else "AI 搜索追问解析",
            modelOverride = config.effectiveModelFor(AiFeatureId.AI_SEARCH),
        ).getOrNull()?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val jsonText = extractJsonObject(raw) ?: return null
        val obj = runCatching { json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null
        fun strings(key: String): List<String> {
            val array = obj[key] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
            return array.mapNotNull { element ->
                (element as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
            }
        }
        val artists = strings("artists").distinct().take(8)
        val styles = strings("styles").distinct().take(8)
        val moods = strings("moods").distinct().take(8)
        val keywords = strings("keywords").distinct().take(12)
        val searchKeyword = (obj["searchKeyword"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull?.trim().orEmpty()
            .ifEmpty { (artists + styles + keywords).joinToString(" ").trim() }
        val refinedQuery = (obj["refinedQuery"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull?.trim().orEmpty()
        val excludePrevious = (obj["excludePrevious"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.booleanOrNull ?: false
        return AiSearchIntent(
            artists = artists,
            styles = styles,
            moods = moods,
            keywords = keywords,
            searchKeyword = searchKeyword,
            refinedQuery = refinedQuery,
            excludePrevious = excludePrevious,
            fromLlm = true,
        )
    }

    private fun finalizeFollowUpLlmIntent(
        llm: AiSearchIntent,
        query: String,
        history: List<AiSearchTurn>,
    ): AiSearchIntent {
        val wantsFreshBatch = llm.excludePrevious || isFreshBatchFollowUp(query)
        val fallbackRefined = (history.map { it.query } + query).joinToString(" ").trim()
        return llm.copy(
            refinedQuery = llm.refinedQuery.ifBlank { fallbackRefined },
            excludePrevious = wantsFreshBatch,
            fromLlm = true,
        )
    }

    private fun mergeFollowUpLocally(
        query: String,
        local: AiSearchIntent,
        history: List<AiSearchTurn>,
    ): AiSearchIntent {
        val prev = history.last().intent
        val wantsFreshBatch = isFreshBatchFollowUp(query)
        if (wantsFreshBatch && local.isEmpty) {
            return prev.copy(
                refinedQuery = prev.refinedQuery.ifBlank { history.last().query },
                excludePrevious = true,
                fromLlm = false,
            )
        }
        val artists = (local.artists + prev.artists).distinct()
        val styles = (local.styles + prev.styles).distinct()
        val moods = (local.moods + prev.moods).distinct()
        val keywords = (local.keywords + prev.keywords).distinct()
        val searchKeyword = listOf(prev.searchKeyword, local.searchKeyword)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .trim()
        val refinedQuery = (history.map { it.query } + query)
            .filter { !isFreshBatchFollowUp(it) }
            .ifEmpty { listOf(history.last().query) }
            .joinToString(" ")
            .trim()
        return AiSearchIntent(
            artists = artists,
            styles = styles,
            moods = moods,
            keywords = keywords,
            searchKeyword = searchKeyword,
            refinedQuery = refinedQuery,
            excludePrevious = wantsFreshBatch,
            fromLlm = false,
        )
    }

    private fun isFreshBatchFollowUp(query: String): Boolean {
        val lower = query.trim().lowercase()
        return FRESH_BATCH_HINTS.any { lower.contains(it) }
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }

    private fun mergeIntent(llm: AiSearchIntent, local: AiSearchIntent): AiSearchIntent = AiSearchIntent(
        artists = (llm.artists + local.artists).distinct(),
        styles = (llm.styles + local.styles).distinct(),
        moods = llm.moods.distinct(),
        keywords = (llm.keywords + local.keywords).distinct(),
        searchKeyword = llm.searchKeyword.ifBlank { local.searchKeyword },
        fromLlm = true,
    )

    private fun parseIntentLocally(query: String, catalog: List<StyleTag>): AiSearchIntent {
        val queryLower = query.lowercase()
        val (matchedTags, styleTerms) = matchStyleTags(queryLower, catalog)
        val stripWords = LinkedHashSet<String>()
        styleTerms.forEach { stripWords += it }
        matchedTags.forEach { tag ->
            stripWords += tag.name
            tag.englishName?.takeIf { it.isNotBlank() }?.let { stripWords += it }
        }
        STYLE_ALIASES.keys.forEach { alias -> if (queryLower.contains(alias)) stripWords += alias }
        var remaining = query
        stripWords.map { it.trim() }.filter { it.length >= 2 }.sortedByDescending { it.length }
            .forEach { word -> remaining = remaining.replace(word, " ", ignoreCase = true) }
        val keywords = remaining.split(QUERY_SPLIT)
            .map { stripFillers(it) }
            .filter { it.isNotEmpty() && it.lowercase() !in STOP_WORDS && it.length >= 2 }
            .distinct()
        return AiSearchIntent(
            styles = styleTerms,
            keywords = keywords,
            searchKeyword = keywords.joinToString(" ").trim().ifEmpty { query.trim() },
            fromLlm = false,
        )
    }

    private fun matchStyleTags(queryLower: String, catalog: List<StyleTag>): Pair<List<StyleTag>, List<String>> {
        val tags = LinkedHashMap<String, StyleTag>()
        val terms = LinkedHashSet<String>()
        fun addTag(tag: StyleTag) {
            tags[tag.id] = tag
            terms += tag.name
        }
        for (tag in catalog) {
            val names = listOfNotNull(tag.name, tag.englishName).map { it.trim() }.filter { it.length >= 2 }
            if (names.any { queryLower.contains(it.lowercase()) }) addTag(tag)
        }
        for ((alias, targets) in STYLE_ALIASES) {
            if (alias.length < 2 || !queryLower.contains(alias)) continue
            var matched = false
            for (target in targets) {
                val tag = catalog.firstOrNull { candidate ->
                    listOfNotNull(candidate.name, candidate.englishName).any { name ->
                        name.trim().length >= 2 &&
                            (name.contains(target, ignoreCase = true) || target.contains(name, ignoreCase = true))
                    }
                }
                if (tag != null) {
                    addTag(tag)
                    matched = true
                }
            }
            if (!matched) terms += targets.first()
        }
        return tags.values.toList() to terms.toList()
    }

    private fun stripFillers(raw: String): String {
        var text = raw.trim()
        val prefixes = listOf(
            "我想要", "我想听", "我想", "想听", "想要", "来点", "找点", "找一些", "推荐一些",
            "推荐", "搜索", "播放", "适合", "一些", "一点", "给我", "我要", "歌手", "艺人",
        )
        val suffixes = listOf("的歌曲", "的歌", "歌曲", "音乐", "风格", "类型", "作品", "演唱", "唱的", "歌手")
        var changed = true
        while (changed) {
            changed = false
            for (prefix in prefixes) {
                if (text.startsWith(prefix) && text.length > prefix.length) {
                    text = text.removePrefix(prefix).trim()
                    changed = true
                }
            }
            for (suffix in suffixes) {
                if (text.endsWith(suffix) && text.length > suffix.length) {
                    text = text.removeSuffix(suffix).trim()
                    changed = true
                }
            }
        }
        return text
    }

    private fun resolveStyleTags(intent: AiSearchIntent, catalog: List<StyleTag>): List<StyleTag> {
        if (catalog.isEmpty() || intent.styles.isEmpty()) return emptyList()
        val terms = intent.styles.map { it.trim().lowercase() }.filter { it.length >= 2 }
        if (terms.isEmpty()) return emptyList()
        return catalog.mapNotNull { tag ->
            val names = listOfNotNull(tag.name, tag.englishName)
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
            val matched = terms.any { term -> names.any { name -> name == term || name.contains(term) || term.contains(name) } }
            if (matched) tag else null
        }.distinctBy { it.id }.take(MAX_STYLE_TAGS)
    }

    // ======================== 候选收集 ========================

    private suspend fun gatherCandidates(
        repo: MusicRepository,
        playlists: List<PlaylistSummary>,
        intent: AiSearchIntent,
        matchedStyleTags: List<StyleTag>,
        includeOnline: Boolean,
    ): List<Candidate> = coroutineScope {
        val remotePlaylists = playlists.filter { it.isRemote }.take(MAX_PLAYLISTS)
        val playlistDeferred = remotePlaylists.map { playlist ->
            async {
                val tracks = runCatching {
                    (repo.getPlaylistTracks(playlist.resourceId, PLAYLIST_TRACK_LIMIT, 0) as? BackendResult.Success)
                        ?.data?.tracks
                }.getOrNull().orEmpty()
                tracks.map { Candidate(it, AiSearchSource.PLAYLIST, detail = playlist.name) }
            }
        }
        val cloudDeferred = async {
            val tracks = runCatching {
                (repo.getUserCloud(MAX_CLOUD_TRACKS, 0) as? BackendResult.Success)?.data
            }.getOrNull().orEmpty()
            tracks.map { Candidate(it, AiSearchSource.CLOUD) }
        }
        val styleDeferred = matchedStyleTags.map { tag ->
            async {
                val page = runCatching {
                    (repo.getStyleTracks(tag.id, STYLE_TRACK_LIMIT, null) as? BackendResult.Success)?.data
                }.getOrNull()
                page?.tracks.orEmpty().map {
                    Candidate(it, AiSearchSource.STYLE, detail = tag.name, extraTags = linkedSetOf(tag.name))
                }
            }
        }
        val onlineKeyword = intent.searchKeyword.trim()
        val onlineDeferred = if (includeOnline && onlineKeyword.isNotEmpty()) {
            async {
                val tracks = runCatching {
                    (repo.search(onlineKeyword, SearchType.SONG, ONLINE_SEARCH_LIMIT, 0) as? BackendResult.Success)
                        ?.data?.songs
                }.getOrNull().orEmpty()
                tracks.map { Candidate(it, AiSearchSource.ONLINE) }
            }
        } else {
            null
        }

        val candidates = ArrayList<Candidate>()
        playlistDeferred.forEach { candidates += it.await() }
        candidates += cloudDeferred.await()
        styleDeferred.forEach { candidates += it.await() }
        if (onlineDeferred != null) candidates += onlineDeferred.await()
        candidates += localCandidates()
        candidates += cacheCandidates()
        dedupeCandidates(candidates).take(MAX_CANDIDATES)
    }

    private fun localCandidates(): List<Candidate> {
        val items = runCatching { AppModel.localMedia.items().value }.getOrNull().orEmpty()
        return items.filter { it.mediaType == MediaType.AUDIO }.mapNotNull { item ->
            val path = item.path.trim()
            if (path.isEmpty()) return@mapNotNull null
            val genre = item.metadata?.genre?.trim()?.takeIf { it.isNotEmpty() }
            val track = TrackSummary(
                id = "local://audio/$path",
                name = item.title.ifBlank { path.substringAfterLast('/') },
                artist = item.artist.orEmpty(),
                album = item.album,
                coverUrl = item.coverUri,
                durationMs = item.durationMs,
                originalMediaId = item.originalMediaId,
            )
            Candidate(track, AiSearchSource.LOCAL, extraTags = linkedSetOfNotNull(genre))
        }
    }

    private fun cacheCandidates(): List<Candidate> {
        val entries = runCatching { AppModel.backend.songCache.entries() }.getOrNull().orEmpty()
        return entries.mapNotNull { entry ->
            val mediaId = entry.mediaId?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val track = TrackSummary(
                id = mediaId,
                name = entry.title?.trim()?.takeIf { it.isNotEmpty() } ?: entry.id,
                artist = entry.artist?.trim().orEmpty(),
                album = null,
                coverUrl = null,
                durationMs = 0L,
                originalMediaId = mediaId,
            )
            Candidate(track, AiSearchSource.ONLINE)
        }
    }

    private fun dedupeCandidates(candidates: List<Candidate>): List<Candidate> {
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
                candidate.extraTags += existing.extraTags
                if (candidate.detail == null) candidate.detail = existing.detail
                byKey[key] = candidate
            } else {
                existing.extraTags += candidate.extraTags
                if (existing.detail == null) existing.detail = candidate.detail
            }
        }
        return byKey.values.toList()
    }

    // ======================== 打分 ========================

    private fun scoreLexically(
        candidates: List<Candidate>,
        intent: AiSearchIntent,
        matchedStyleTags: List<StyleTag>,
        rawQuery: String,
    ) {
        val queryLower = rawQuery.lowercase()
        val queryTokens = rawQuery.split(QUERY_SPLIT)
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .distinct()
        val styleTerms = LinkedHashSet<String>()
        intent.styles.forEach { if (it.isNotBlank()) styleTerms += it.trim() }
        matchedStyleTags.forEach { tag ->
            if (tag.name.isNotBlank()) styleTerms += tag.name.trim()
            tag.englishName?.takeIf { it.isNotBlank() }?.let { styleTerms += it.trim() }
        }
        val styleLower = styleTerms.map { it.lowercase() }.filter { it.length >= 2 }.distinct()
        val artistTerms = intent.artists.map { it.trim() }.filter { it.length >= 2 }
        val keywordTerms = intent.keywords.map { it.trim() }.filter { it.isNotEmpty() }
        val moodTerms = intent.moods.map { it.trim().lowercase() }.filter { it.length >= 2 }

        for (candidate in candidates) {
            val track = candidate.track
            val text = buildString {
                append(track.name).append(' ')
                append(track.artist).append(' ')
                append(track.album.orEmpty()).append(' ')
                append(candidate.extraTags.joinToString(" "))
            }.lowercase()
            var score = 0.0
            val matchedTags = candidate.matchedTags

            // 1) 意图 / 目录风格词命中曲名、歌手、专辑或本地流派
            for (style in styleLower) {
                if (text.contains(style) || candidate.extraTags.any { it.equals(style, ignoreCase = true) }) {
                    score += 4.0
                    matchedTags += style
                }
            }
            // 2) 本地流派 / 来源标签反向命中查询（如流派写着 K-Pop、查询也提到 K-Pop）
            for (tag in candidate.extraTags) {
                val tagLower = tag.trim().lowercase()
                if (tagLower.length >= 2 && queryLower.contains(tagLower)) {
                    score += 3.5
                    matchedTags += tag.trim()
                }
            }
            // 3) 意图里明确给出的歌手名
            for (artist in artistTerms) {
                if (text.contains(artist.lowercase()) || track.artist.contains(artist, ignoreCase = true)) {
                    score += 5.0
                    matchedTags += artist
                }
            }
            // 4) 候选歌手名反向命中查询（覆盖「我想要周杰伦的歌」这类未显式抽歌手的说法）
            val artistParts = track.artist.split('/', ',', '，', '、', '&', ';')
                .map { it.trim() }
                .filter { it.length >= 2 && it.lowercase() !in UNKNOWN_ARTIST_NAMES }
            for (part in artistParts) {
                if (queryLower.contains(part.lowercase())) {
                    score += 4.5
                    matchedTags += part
                }
            }
            // 5) 意图关键词
            for (keyword in keywordTerms) {
                if (text.contains(keyword.lowercase())) score += 2.0
            }
            // 6) 整句 / 分词直接命中
            if (queryLower.length >= 2 && text.contains(queryLower)) {
                score += 2.5
            } else {
                for (token in queryTokens) {
                    if (text.contains(token)) score += 1.2
                }
            }
            // 7) 情绪 / 场景词
            for (mood in moodTerms) {
                if (text.contains(mood)) score += 1.5
            }
            candidate.lexicalScore = score
        }
    }

    private suspend fun applySemanticScores(
        candidates: MutableList<Candidate>,
        intent: AiSearchIntent,
        query: String,
        config: AiConfig,
    ): Boolean {
        // 空闲预向量化的全局个人库索引：搜索时只嵌入 query，再用全库向量做最近邻召回。
        val vectorIndex = LibraryVectorIndex.shared
        vectorIndex.requestSync()

        val queryText = buildQueryEmbeddingText(query, intent)
        val queryVector = runCatching { embedWithCache(listOf(queryText), config) }
            .getOrNull()?.firstOrNull()
        if (queryVector.isNullOrEmpty()) return false

        // 1) 持久化全局索引召回：覆盖本地 / 歌单 / 云盘 / 日推，包括本次实时候选未拉全的曲目。
        val globalHits = runCatching {
            vectorIndex.nearest(queryVector, minSim = MIN_SEMANTIC_SIM)
        }.getOrDefault(emptyList())
        if (globalHits.isNotEmpty()) {
            val existingByKey = LinkedHashMap<String, Candidate>()
            candidates.associateByTo(existingByKey) { AiIndexKeys.of(it.track) }
            for (hit in globalHits) {
                val existing = existingByKey[hit.key]
                if (existing != null) {
                    if (hit.similarity > existing.semanticSim) {
                        existing.semanticSim = hit.similarity.coerceIn(0.0, 1.0)
                    }
                } else {
                    val candidate = Candidate(
                        track = hit.track,
                        source = hit.source,
                        detail = hit.detail,
                        extraTags = hit.tags.toMutableSet(),
                    )
                    candidate.semanticSim = hit.similarity.coerceIn(0.0, 1.0)
                    candidates += candidate
                    existingByKey[hit.key] = candidate
                }
            }
        }

        // 2) 实时小候选池：已被持久索引覆盖的直接复用全局相似度；在线曲风 / 在线搜索 /
        //    播放缓存等未入库的新鲜候选，仍临时向量化重排，保留在线语义召回能力。
        val lexicalSorted = candidates.sortedWith(
            compareByDescending<Candidate> { it.lexicalScore }.thenBy { sourcePriority(it.source) }
        )
        val pool = ArrayList<Candidate>()
        pool += lexicalSorted.filter { it.lexicalScore > 0.0 }.take(EMBED_POOL_MAX)
        if (pool.size < EMBED_POOL_MIN_FILL) {
            // 语义兜底：按来源交错抽样，避免少量关键词命中把其余来源挤出向量池
            val rest = lexicalSorted.filter { it.lexicalScore <= 0.0 }
            val grouped = rest.groupBy { it.source }
            var index = 0
            var added = true
            while (added && pool.size < EMBED_POOL_MIN_FILL) {
                added = false
                for (list in grouped.values) {
                    if (pool.size >= EMBED_POOL_MIN_FILL) break
                    val item = list.getOrNull(index) ?: continue
                    pool += item
                    added = true
                }
                index++
            }
        }

        val usableIndexKeys = runCatching { vectorIndex.usableKeys(queryVector.size) }
            .getOrDefault(emptySet())
        val missing = pool.filter { AiIndexKeys.of(it.track) !in usableIndexKeys }
        if (missing.isNotEmpty()) {
            val texts = missing.map { candidateEmbeddingText(it) }
            val vectors = runCatching { embedWithCache(texts, config) }.getOrNull()
            if (vectors != null && vectors.size == missing.size && vectors.none { it.isEmpty() }) {
                missing.forEachIndexed { index, candidate ->
                    val sim = cosineSimilarity(queryVector, vectors[index]).coerceIn(0.0, 1.0)
                    if (sim > candidate.semanticSim) candidate.semanticSim = sim
                }
            }
        }
        return true
    }

    private suspend fun embedWithCache(texts: List<String>, config: AiConfig): List<List<Float>> {
        val model = config.effectiveEmbeddingModel()
        val endpointNamespace = stableHash64("${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}")
        val keys = texts.map { "$model|$endpointNamespace|${stableHash64(it)}" }
        val resolved = arrayOfNulls<List<Float>>(texts.size)
        val keyToText = LinkedHashMap<String, String>()
        keys.forEachIndexed { index, key ->
            val cached = platformSynchronized(lock) { embeddingCache[key] }
            if (cached != null) resolved[index] = cached else keyToText[key] = texts[index]
        }
        val fetchedByKey: Map<String, List<Float>> = if (keyToText.isEmpty()) {
            emptyMap()
        } else {
            val resolvedFetched = LinkedHashMap<String, List<Float>>(keyToText.size)
            for (chunk in keyToText.entries.chunked(EMBED_REQUEST_BATCH)) {
                val chunkTexts = chunk.map { it.value }
                val fetched = AiConfigManager.instance.embedTexts(chunkTexts, config).getOrThrow()
                require(fetched.size == chunk.size) { "向量化响应数量不匹配" }
                val paired = chunk.map { it.key }.zip(fetched)
                platformSynchronized(lock) {
                    for ((key, vector) in paired) {
                        embeddingCache.remove(key)
                        embeddingCache[key] = vector
                        while (embeddingCache.size > EMBED_CACHE_MAX) {
                            embeddingCache.remove(embeddingCache.keys.first())
                        }
                    }
                }
                paired.toMap().forEach { (key, vector) -> resolvedFetched[key] = vector }
            }
            resolvedFetched
        }
        return keys.mapIndexed { index, key ->
            resolved[index] ?: fetchedByKey[key] ?: throw IllegalStateException("向量化结果缺失")
        }
    }

    private fun buildQueryEmbeddingText(query: String, intent: AiSearchIntent): String = buildString {
        append(query)
        if (intent.artists.isNotEmpty()) append(" 歌手: ").append(intent.artists.joinToString(" "))
        if (intent.styles.isNotEmpty()) append(" 风格: ").append(intent.styles.joinToString(" "))
        if (intent.moods.isNotEmpty()) append(" 情绪: ").append(intent.moods.joinToString(" "))
        if (intent.keywords.isNotEmpty()) append(" 关键词: ").append(intent.keywords.joinToString(" "))
    }.take(600)

    private fun candidateEmbeddingText(candidate: Candidate): String = AiDocText.build(
        name = candidate.track.name,
        artist = candidate.track.artist,
        album = candidate.track.album,
        tags = candidate.extraTags,
        context = candidate.detail,
    )

    private fun cosineSimilarity(a: List<Float>, b: List<Float>): Double {
        val size = minOf(a.size, b.size)
        if (size == 0) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until size) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            if (!x.isFinite() || !y.isFinite()) continue
            dot += x * y
            normA += x * x
            normB += y * y
        }
        if (normA <= 0.0 || normB <= 0.0) return 0.0
        return dot / (sqrt(normA) * sqrt(normB))
    }

    private fun rankHits(
        candidates: List<Candidate>,
        usedEmbedding: Boolean,
        excludedTrackIds: Set<String> = emptySet(),
    ): List<AiSearchHit> {
        val scored = candidates.mapNotNull { candidate ->
            val lexical = candidate.lexicalScore
            val semantic = candidate.semanticSim
            if (lexical <= 0.0 && (!usedEmbedding || semantic < MIN_SEMANTIC_SIM)) return@mapNotNull null
            AiSearchHit(
                track = candidate.track,
                source = candidate.source,
                sourceDetail = candidate.detail,
                score = lexical + semantic * 6.0 + sourceBias(candidate.source),
                matchedTags = candidate.matchedTags.toList(),
            )
        }.sortedWith(
            compareByDescending<AiSearchHit> { it.score }
                .thenBy { sourcePriority(it.source) }
                .thenBy { it.track.name.length }
        )
        if (excludedTrackIds.isEmpty()) return scored.take(MAX_HITS)
        val fresh = scored.filter { hit ->
            val key = hit.track.originalMediaId?.takeIf { it.isNotBlank() } ?: hit.track.id
            key !in excludedTrackIds
        }
        return if (fresh.isNotEmpty()) fresh.take(MAX_HITS) else scored.take(MAX_HITS)
    }

    private fun sourcePriority(source: AiSearchSource): Int = when (source) {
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

    private fun linkedSetOfNotNull(vararg values: String?): MutableSet<String> =
        values.filterNotNull().filter { it.isNotBlank() }.toMutableSet()
}
