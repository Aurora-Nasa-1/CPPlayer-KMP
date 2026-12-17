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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * AI 曲库搜索：混合「意图解析 + 中文分词/词法与属性匹配 + 向量语义 / 以歌搜歌 + RRF 融合排序」的多来源检索。
 *
 * 优化要点：
 * - 并发流水线：本地候选、60s 个人库快照、向量索引预热与 LLM 意图解析（5s 超时快退）并行执行；
 * - 提示词缓存友好：系统提示词保持静态，仅向用户提示词动态注入最多 15 条高相关曲风；启用严格 JSON Schema 与 `<think>` 剥离；
 * - 以歌搜歌（Song-to-Song）：识别「类似《X》的歌」并直接用库内参考曲目向量做最近邻召回；
 * - 跨模型鲁棒融合：采用查询内相对归一化相似度 + RRF（倒数排名融合），兼容不同嵌入模型的余弦量纲差异。
 */
class AiSearchEngine(
    private val vectorIndex: LibraryVectorIndex = LibraryVectorIndex.shared,
    private val profileStore: SongProfileStore = SongProfileStore.shared,
    private val styleCatalogProvider: suspend () -> List<StyleTag> = {
        runCatching { AppModel.musicRepository.getStyleTags() }
            .getOrNull()
            .let { (it as? BackendResult.Success)?.data }
            .orEmpty()
    },
    private val candidatesCollector: (suspend (AiSearchIntent, List<StyleTag>, List<PlaylistSummary>, Boolean) -> List<Candidate>)? = null,
    private val llmRequester: suspend (String, String, AiConfig, Boolean) -> String? = { prompt, systemPrompt, config, isFollowUp ->
        AiConfigManager.instance.requestTextChat(
            prompt = prompt,
            systemPrompt = systemPrompt,
            modelOverride = config.effectiveModelFor(AiFeatureId.AI_SEARCH),
            temperatureOverride = INTENT_TEMPERATURE,
            jsonMode = true,
            jsonSchema = if (isFollowUp) FOLLOW_UP_INTENT_SCHEMA else INTENT_SCHEMA,
            schemaName = if (isFollowUp) "ai_search_followup_intent" else "ai_search_intent",
            timeoutMs = LLM_TIMEOUT_MS - 500L,
            debugFeature = if (isFollowUp) "AI 搜索追问解析" else "AI 搜索意图解析",
            config = config,
        ).getOrNull()
    },
    private val embedder: suspend (List<String>, AiConfig) -> Result<List<List<Float>>> = { texts, config ->
        AiConfigManager.instance.embedTexts(texts, config)
    },
    private val accountScopeProvider: () -> String = {
        "${AppModel.activeProviderId()}|${AppModel.userProfileFlow.value?.resourceId.orEmpty()}"
    },
) {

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
        private const val SNAPSHOT_CACHE_TTL_MS = 60_000L
        private const val LLM_TIMEOUT_MS = 5_000L
        private const val MIN_SEMANTIC_SIM = 0.28
        private const val SEMANTIC_BAND = 0.25
        private const val RRF_K = 12.0
        private const val INTENT_TEMPERATURE = 0.1f
        private const val MAX_BIGRAM_SCORE = 3.2

        private val INTENT_SCHEMA: JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                fun strArr() = buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                }
                put("artists", strArr())
                put("styles", strArr())
                put("moods", strArr())
                put("keywords", strArr())
                put("excludeTerms", strArr())
                put("eras", strArr())
                put("languages", strArr())
                put("referenceTracks", strArr())
                put("searchKeyword", buildJsonObject { put("type", "string") })
            })
            put("required", buildJsonArray {
                listOf("artists", "styles", "moods", "keywords", "excludeTerms", "eras", "languages", "referenceTracks", "searchKeyword")
                    .forEach { add(JsonPrimitive(it)) }
            })
            put("additionalProperties", false)
        }

        private val FOLLOW_UP_INTENT_SCHEMA: JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                fun strArr() = buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                }
                put("artists", strArr())
                put("styles", strArr())
                put("moods", strArr())
                put("keywords", strArr())
                put("excludeTerms", strArr())
                put("eras", strArr())
                put("languages", strArr())
                put("referenceTracks", strArr())
                put("searchKeyword", buildJsonObject { put("type", "string") })
                put("refinedQuery", buildJsonObject { put("type", "string") })
                put("excludePrevious", buildJsonObject { put("type", "boolean") })
            })
            put("required", buildJsonArray {
                listOf(
                    "artists", "styles", "moods", "keywords", "excludeTerms", "eras",
                    "languages", "referenceTracks", "searchKeyword", "refinedQuery", "excludePrevious",
                ).forEach { add(JsonPrimitive(it)) }
            })
            put("additionalProperties", false)
        }

        /** 静态系统提示词（保持前缀稳定以最大化模型服务端 Prompt Cache 命中率）。 */
        private val SYSTEM_PROMPT_SINGLE = """
你是音乐搜索意图解析器。把用户的找歌描述解析为严格 JSON（不要解释）：
{"artists":[],"styles":[],"moods":[],"keywords":[],"excludeTerms":[],"eras":[],"languages":[],"referenceTracks":[],"searchKeyword":""}
规则：
1. artists 只放用户明确提到或可唯一确定的歌手，禁止臆造。
2. styles 放曲风/流派（如 民谣、City Pop、电子）；moods 放情绪与场景（如 雨天、通勤、写代码、失恋）；languages 放语种或「纯音乐」；eras 放年代（如 90年代、00年代）。
3. referenceTracks 放参考曲名（如「类似《夜曲》的歌」提取「夜曲」）。
4. 否定条件（如「不要说唱」「别放周杰伦」「不要纯音乐」）放到 excludeTerms，绝不要放进正向字段。
5. searchKeyword 不超过 12 个字，是适合直接丢给音乐搜索框的核心词（不含否定词）。
示例1：想听90年代周杰伦的慢歌 不要说唱 → {"artists":["周杰伦"],"styles":["抒情"],"moods":[],"keywords":["慢歌"],"excludeTerms":["说唱"],"eras":["90年代"],"languages":["华语"],"referenceTracks":[],"searchKeyword":"周杰伦 抒情"}
示例2：类似夜曲的深夜纯音乐 → {"artists":[],"styles":["轻音乐"],"moods":["深夜"],"keywords":[],"excludeTerms":[],"eras":[],"languages":["纯音乐"],"referenceTracks":["夜曲"],"searchKeyword":"轻音乐 深夜"}
""".trimIndent()

        private val SYSTEM_PROMPT_FOLLOW_UP = """
你是支持多轮追问的音乐搜索意图解析器。结合历史检索上下文与当前追问，输出最新完整检索意图为严格 JSON（不要解释）：
{"artists":[],"styles":[],"moods":[],"keywords":[],"excludeTerms":[],"eras":[],"languages":[],"referenceTracks":[],"searchKeyword":"","refinedQuery":"","excludePrevious":false}
规则：
1. 补充条件时保留历史有效条件并合并新条件；
2. 修改或否定条件时将新排除条件加入 excludeTerms 并从正向字段移除冲突项；
3. 要求换一批/换几首时保留核心条件并设 excludePrevious=true；
4. 风格尽量用常见中文名。
""".trimIndent()

        /** 常见口语风格词 → 目录风格名称候选。 */
        private val STYLE_ALIASES: Map<String, List<String>> = mapOf(
            "电音" to listOf("电子", "Electronic", "Electronica", "电音", "EDM"),
            "电子" to listOf("电子", "Electronic", "电音"),
            "kpop" to listOf("K-Pop", "KPop", "韩国流行", "韩流"),
            "k-pop" to listOf("K-Pop", "KPop", "韩国流行"),
            "rap" to listOf("说唱", "Rap", "Hip-Hop", "HipHop"),
            "说唱" to listOf("说唱", "Rap", "Hip-Hop", "HipHop"),
            "hiphop" to listOf("说唱", "Hip-Hop", "Rap"),
            "hip-hop" to listOf("说唱", "Hip-Hop", "Rap"),
            "rnb" to listOf("R&B", "节奏布鲁斯"),
            "r&b" to listOf("R&B", "节奏布鲁斯"),
            "摇滚" to listOf("摇滚", "Rock"),
            "民谣" to listOf("民谣", "Folk"),
            "爵士" to listOf("爵士", "Jazz"),
            "古典" to listOf("古典", "Classical"),
            "轻音乐" to listOf("轻音乐", "Easy Listening", "New Age", "纯音乐"),
            "古风" to listOf("古风", "中国风"),
            "二次元" to listOf("二次元", "ACG", "Anime"),
            "acg" to listOf("二次元", "ACG", "Anime"),
            "lofi" to listOf("Lo-Fi", "Lofi"),
            "lo-fi" to listOf("Lo-Fi", "Lofi"),
            "氛围" to listOf("氛围", "Ambient"),
            "金属" to listOf("金属", "Metal"),
            "朋克" to listOf("朋克", "Punk"),
            "舞曲" to listOf("舞曲", "Dance", "EDM"),
            "edm" to listOf("电子", "EDM", "Dance", "电音"),
            "city pop" to listOf("City Pop", "城市流行", "复古"),
            "citypop" to listOf("City Pop", "城市流行", "复古"),
            "流行" to listOf("流行", "Pop"),
            "抒情" to listOf("抒情", "情歌", "慢歌", "Ballad"),
            "蓝调" to listOf("蓝调", "Blues"),
            "雷鬼" to listOf("雷鬼", "Reggae"),
            "迪斯科" to listOf("迪斯科", "Disco"),
            "disco" to listOf("迪斯科", "Disco"),
        )

        private val MOOD_SCENE_HINTS = listOf(
            "下雨天", "雨天", "深夜", "失眠", "睡前", "写代码", "学习", "自习", "专注",
            "通勤", "地铁", "开车", "车载", "跑步", "健身", "运动", "下午茶", "咖啡馆",
            "发呆", "一个人", "散步", "治愈", "温柔", "安静", "舒缓", "轻松", "欢快",
            "轻快", "动感", "热血", "伤感", "悲伤", "失恋", "怀旧", "浪漫", "复古", "燃",
        )

        private val LANGUAGE_PATTERNS: List<Pair<Regex, String>> = listOf(
            Regex("华语|国语|普通话|中文歌|中文") to "华语",
            Regex("粤语|广东话|港乐") to "粤语",
            Regex("英语|英文|欧美") to "英语",
            Regex("日语|日文|日系|j-?pop", RegexOption.IGNORE_CASE) to "日语",
            Regex("韩语|韩文|韩国|k-?pop", RegexOption.IGNORE_CASE) to "韩语",
            Regex("纯音乐|器乐|无人声|instrumental", RegexOption.IGNORE_CASE) to "纯音乐",
        )

        private val LANGUAGE_SYNONYMS: Map<String, List<String>> = mapOf(
            "华语" to listOf("华语", "国语", "普通话", "中文", "mandarin", "chinese"),
            "粤语" to listOf("粤语", "广东话", "港乐", "cantonese"),
            "英语" to listOf("英语", "英文", "欧美", "english"),
            "日语" to listOf("日语", "日文", "日系", "jpop", "j-pop", "japanese"),
            "韩语" to listOf("韩语", "韩文", "韩国", "kpop", "k-pop", "korean"),
            "纯音乐" to listOf("纯音乐", "器乐", "无人声", "轻音乐", "instrumental", "piano", "solo"),
        )

        private val ERA_REGEX = Regex(
            "(?:19|20)?(?:[5-9]0|00|10|20)年代|\\b(?:19\\d0|20[0-2]0)s?\\b|\\b(?:70|80|90|00|10|20)s\\b|怀旧老歌|经典老歌|老歌",
            RegexOption.IGNORE_CASE,
        )

        private val REFERENCE_TRACK_REGEX = Regex(
            "(?:类似|像|和|跟)\\s*《?([\\u4e00-\\u9fffA-Za-z0-9\\s·-]{2,20}?)》?\\s*(?:那样|一样|风格|类似|差不多)?(?:的歌|歌曲|音乐|$)",
        )

        private val NEGATION_CN_REGEX = Regex(
            "(?:不要|别放|别推|别来|别|排除|去掉|不含|不听|不喜欢|除了)([\\u4e00-\\u9fffA-Za-z0-9&+-]{1,18})",
        )
        private val NEGATION_EN_REGEX = Regex(
            "\\b(?:without|exclude|no|not)\\s+([a-z0-9&+-]{2,20})",
            RegexOption.IGNORE_CASE,
        )

        private val EXCLUDE_ALIASES: Map<String, List<String>> = mapOf(
            "纯音乐" to listOf("纯音乐", "器乐", "无人声", "instrumental", "钢琴曲", "轻音乐"),
            "说唱" to listOf("说唱", "rap", "hip-hop", "hiphop", "饶舌"),
            "电音" to listOf("电音", "电子", "edm", "electronic", "舞曲", "dj"),
            "摇滚" to listOf("摇滚", "rock", "金属", "metal", "朋克", "punk"),
            "悲伤" to listOf("悲伤", "伤感", "失恋", "苦情", "难过", "sad"),
            "伤感" to listOf("悲伤", "伤感", "失恋", "苦情", "难过", "sad"),
            "吵" to listOf("重金属", "metal", "硬核", "朋克", "punk", "电音", "edm", "dj", "舞曲", "爆裂"),
        )

        private val STOP_WORDS = setOf(
            "我", "我们", "想要", "想听", "我想", "我要", "一些", "一点", "的", "歌", "歌曲", "音乐",
            "风格", "类型", "歌手", "艺人", "唱", "唱的", "类似", "像", "那种", "找", "搜索", "推荐",
            "来点", "适合", "不要", "排除", "去掉", "不含", "可以", "能", "比较", "有点", "一点点",
            "artist", "artists", "song", "songs", "music", "style", "like", "some",
            "want", "find", "by", "the", "a", "an", "of", "and", "or", "play", "with", "for",
        )

        private val CJK_GLUE_CHARS = setOf(
            '的', '了', '和', '与', '或', '在', '里', '中', '听', '找', '想', '要',
            '点', '首', '歌', '曲', '把', '给', '我', '偏', '较', '更', '很', '太',
            '着', '是', '有', '能', '让',
        )

        private val QUERY_SPLIT = Regex("[\\s,，、;；/|·+。！？!?()（）【】「」]+")
        private val UNKNOWN_ARTIST_NAMES = setOf("unknown", "未知", "未知歌手", "various artists", "va")
        private val FRESH_BATCH_HINTS = listOf(
            "换一批", "换几首", "再来一批", "换点别的", "换一些", "换一换", "换歌",
            "other", "another batch", "different", "something else",
        )
        private const val MAX_HISTORY_TURNS = 4
    }

    private data class TimedValue<T>(val value: T, val atMs: Long)

    data class TokenizedQuery(
        val phrases: List<String>,
        val bigrams: List<String>,
    )

    class Candidate(
        val track: TrackSummary,
        val source: AiSearchSource,
        var detail: String? = null,
        val extraTags: MutableSet<String> = LinkedHashSet(),
        var year: Int? = null,
        var language: String? = null,
        var era: String? = null,
        val profileStyles: MutableSet<String> = LinkedHashSet(),
        val profileMoods: MutableSet<String> = LinkedHashSet(),
        val profileScenes: MutableSet<String> = LinkedHashSet(),
        var lyricsSnippet: String? = null,
        var profileSummary: String? = null,
        var lexicalScore: Double = 0.0,
        var semanticSim: Double = 0.0,
        var excluded: Boolean = false,
        val matchedTags: LinkedHashSet<String> = LinkedHashSet(),
        val matchedArtists: LinkedHashSet<String> = LinkedHashSet(),
        val matchedStyles: LinkedHashSet<String> = LinkedHashSet(),
        val matchedMoods: LinkedHashSet<String> = LinkedHashSet(),
        val matchedKeywords: LinkedHashSet<String> = LinkedHashSet(),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val lock = Any()
    private val embeddingCache = LinkedHashMap<String, FloatArray>()
    private val resultCache = LinkedHashMap<String, TimedValue<AiSearchResult>>()
    private val librarySnapshotCache = LinkedHashMap<String, TimedValue<List<Candidate>>>()

    /** 清空向量、画像、候选快照与结果缓存（设置页「清除 AI 搜索缓存」）。 */
    fun clearCaches() {
        platformSynchronized(lock) {
            embeddingCache.clear()
            resultCache.clear()
            librarySnapshotCache.clear()
        }
        vectorIndex.clear()
        profileStore.clear()
    }

    fun embeddingCacheSize(): Int = platformSynchronized(lock) { embeddingCache.size }

    /**
     * 执行一次 AI 曲库搜索。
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
    ): AiSearchResult = coroutineScope {
        val catalog = styleCatalogProvider()
        val rawLocalIntent = parseIntentLocally(query, catalog)
        val fallbackIntent = if (history.isEmpty()) {
            rawLocalIntent
        } else {
            mergeFollowUpLocally(query, rawLocalIntent, history)
        }

        // 并发启动：1) LLM 意图解析（5s 快退）；2) 向量索引轻推与原始 query 预嵌入；3) 自定义或个人库候选收集。
        val llmDeferred = if (llmReady) {
            async {
                runCatching {
                    withTimeoutOrNull(LLM_TIMEOUT_MS) { parseIntentWithLlm(query, catalog, config, history) }
                }.getOrNull()
            }
        } else {
            null
        }
        val rawQueryEmbedDeferred = if (embeddingReady) {
            vectorIndex.requestSync()
            async {
                val rawText = buildQueryEmbeddingText(
                    query = fallbackIntent.refinedQuery.ifBlank { query },
                    intent = fallbackIntent,
                    model = config.effectiveEmbeddingModel(),
                )
                runCatching { embedWithCache(listOf(rawText), config) }.getOrNull()?.firstOrNull()
            }
        } else {
            null
        }
        val baseSnapshotDeferred = if (candidatesCollector == null) {
            async { gatherPersonalLibrarySnapshot(AppModel.musicRepository, playlists) }
        } else {
            null
        }

        val llmIntent = llmDeferred?.await()
        var usedLlm = false
        val intent = if (llmIntent != null) {
            usedLlm = true
            if (history.isEmpty()) {
                mergeIntent(llmIntent, rawLocalIntent)
            } else {
                finalizeFollowUpLlmIntent(llmIntent, query, history)
            }
        } else {
            fallbackIntent
        }

        val effectiveQuery = intent.refinedQuery.ifBlank {
            if (history.isEmpty()) query else (history.map { it.query } + query).joinToString(" ").trim()
        }
        val matchedStyleTags = resolveStyleTags(intent, catalog)
        val candidates = if (candidatesCollector != null) {
            candidatesCollector.invoke(intent, matchedStyleTags, playlists, includeOnline).toMutableList()
        } else {
            val baseSnapshot = baseSnapshotDeferred!!.await()
            val dynamic = gatherDynamicOnlineCandidates(AppModel.musicRepository, intent, matchedStyleTags, includeOnline)
            dedupeCandidates(baseSnapshot + dynamic).take(MAX_CANDIDATES).toMutableList()
        }

        enrichCandidatesFromProfiles(candidates)
        scoreLexically(candidates, intent, matchedStyleTags, effectiveQuery)

        val precomputedQueryVec = rawQueryEmbedDeferred?.await()
        val usedEmbedding = if (embeddingReady) {
            applySemanticScores(candidates, intent, effectiveQuery, config, precomputedQueryVec)
        } else {
            false
        }
        val excludedIds = if (intent.excludePrevious && history.isNotEmpty()) {
            history.flatMapTo(HashSet()) { it.hitTrackIds }
        } else {
            emptySet()
        }
        val hits = rankHits(candidates, usedEmbedding, excludedIds)
        AiSearchResult(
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
            accountScopeProvider(),
            query.lowercase(),
            stableHash64(historyKey),
            stableHash64(playlistKey),
            config.effectiveEmbeddingModel(),
            config.effectiveEmbeddingDimensions().toString(),
            stableHash64("${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}"),
            config.effectiveModelFor(AiFeatureId.AI_SEARCH),
            config.songProfilingEnabled.toString(),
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
        val systemPrompt = if (history.isEmpty()) SYSTEM_PROMPT_SINGLE else SYSTEM_PROMPT_FOLLOW_UP
        // 仅挑选与当前检索最相关的 <=15 条风格参考放入 User Prompt，保持 System Prompt 静态命中缓存。
        val relevantStyles = pickRelevantStyleNames(query, catalog)
        val prompt = if (history.isEmpty()) {
            buildString {
                append(query)
                if (relevantStyles.isNotEmpty()) {
                    append("\n可选曲库风格参考：").append(relevantStyles.joinToString("、"))
                }
            }
        } else {
            buildString {
                appendLine("历史检索：")
                history.forEachIndexed { idx, turn ->
                    append("${idx + 1}. 「${turn.query}」")
                    val parts = listOfNotNull(
                        turn.intent.artists.takeIf { it.isNotEmpty() }?.let { "歌手=${it.joinToString(",")}" },
                        turn.intent.styles.takeIf { it.isNotEmpty() }?.let { "风格=${it.joinToString(",")}" },
                        turn.intent.moods.takeIf { it.isNotEmpty() }?.let { "情绪=${it.joinToString(",")}" },
                        turn.intent.languages.takeIf { it.isNotEmpty() }?.let { "语种=${it.joinToString(",")}" },
                        turn.intent.eras.takeIf { it.isNotEmpty() }?.let { "年代=${it.joinToString(",")}" },
                        turn.intent.referenceTracks.takeIf { it.isNotEmpty() }?.let { "参考=${it.joinToString(",")}" },
                        turn.intent.excludeTerms.takeIf { it.isNotEmpty() }?.let { "排除=${it.joinToString(",")}" },
                        turn.intent.keywords.takeIf { it.isNotEmpty() }?.let { "关键词=${it.joinToString(",")}" },
                    )
                    if (parts.isNotEmpty()) append("（${parts.joinToString("；")}）")
                    if (idx == history.lastIndex && turn.hitSummary.isNotEmpty()) {
                        append("｜上轮已展示：${turn.hitSummary.joinToString("，")}")
                    }
                    appendLine()
                }
                append("当前追问：").append(query)
                if (relevantStyles.isNotEmpty()) {
                    append("\n可选曲库风格参考：").append(relevantStyles.joinToString("、"))
                }
            }
        }
        val raw = llmRequester(prompt, systemPrompt, config, history.isNotEmpty())?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val jsonText = extractJsonObject(AiConfigManager.stripThinkingTags(raw)) ?: return null
        val obj = runCatching { json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null
        fun strings(key: String): List<String> = when (val value = obj[key]) {
            is JsonArray -> value.mapNotNull { element ->
                (element as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
            }
            is JsonPrimitive -> value.contentOrNull?.trim()?.takeIf(String::isNotEmpty)?.let(::listOf).orEmpty()
            else -> emptyList()
        }
        val artists = strings("artists").distinct().take(8)
        val styles = strings("styles").distinct().take(8)
        val moods = strings("moods").distinct().take(8)
        val keywords = strings("keywords").distinct().take(12)
        val excludeTerms = strings("excludeTerms").distinct().take(8)
        val eras = strings("eras").distinct().take(4)
        val languages = strings("languages").distinct().take(4)
        val referenceTracks = strings("referenceTracks").distinct().take(4)
        val searchKeyword = (obj["searchKeyword"] as? JsonPrimitive)
            ?.contentOrNull?.trim().orEmpty()
            .ifEmpty { (artists + styles + languages + referenceTracks + keywords).joinToString(" ").trim() }
        val refinedQuery = (obj["refinedQuery"] as? JsonPrimitive)
            ?.contentOrNull?.trim().orEmpty()
        val excludePrevious = (obj["excludePrevious"] as? JsonPrimitive)
            ?.booleanOrNull ?: false
        return AiSearchIntent(
            artists = artists,
            styles = styles,
            moods = moods,
            keywords = keywords,
            excludeTerms = excludeTerms,
            eras = eras,
            languages = languages,
            referenceTracks = referenceTracks,
            searchKeyword = searchKeyword,
            refinedQuery = refinedQuery,
            excludePrevious = excludePrevious,
            fromLlm = true,
        )
    }

    private fun pickRelevantStyleNames(query: String, catalog: List<StyleTag>): List<String> {
        if (catalog.isEmpty()) return emptyList()
        val qLower = query.lowercase()
        val matched = catalog.filter { tag ->
            val names = listOfNotNull(tag.name, tag.englishName).map { it.trim().lowercase() }
            names.any { n -> n.length >= 2 && (qLower.contains(n) || n.any { it in qLower && it.code > 128 }) }
        }.map { it.name }.distinct()
        if (matched.size >= 8) return matched.take(15)
        return (matched + catalog.map { it.name }).distinct().take(15)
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
        val excludeTerms = (prev.excludeTerms + local.excludeTerms).distinct()
        val excludeLower = excludeTerms.map { it.lowercase() }.toSet()
        fun keepPositive(items: List<String>) = items.filter { item ->
            val lower = item.lowercase()
            excludeLower.none { ex -> lower == ex || lower.contains(ex) || ex.contains(lower) }
        }
        val artists = keepPositive((local.artists + prev.artists).distinct())
        val styles = keepPositive((local.styles + prev.styles).distinct())
        val moods = keepPositive((local.moods + prev.moods).distinct())
        val keywords = keepPositive((local.keywords + prev.keywords).distinct())
        val eras = (local.eras + prev.eras).distinct()
        val languages = keepPositive((local.languages + prev.languages).distinct())
        val referenceTracks = keepPositive((local.referenceTracks + prev.referenceTracks).distinct())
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
            excludeTerms = excludeTerms,
            eras = eras,
            languages = languages,
            referenceTracks = referenceTracks,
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

    private fun mergeIntent(llm: AiSearchIntent, local: AiSearchIntent): AiSearchIntent {
        val excludeTerms = (llm.excludeTerms + local.excludeTerms).distinct()
        val excludeLower = excludeTerms.map { it.lowercase() }.toSet()
        fun keepPositive(items: List<String>) = items.filter { item ->
            val lower = item.lowercase()
            excludeLower.none { ex -> lower == ex || lower.contains(ex) || ex.contains(lower) }
        }
        return AiSearchIntent(
            artists = keepPositive((llm.artists + local.artists).distinct()),
            styles = keepPositive((llm.styles + local.styles).distinct()),
            moods = keepPositive((llm.moods + local.moods).distinct()),
            keywords = keepPositive((llm.keywords + local.keywords).distinct()),
            excludeTerms = excludeTerms,
            eras = (llm.eras + local.eras).distinct(),
            languages = keepPositive((llm.languages + local.languages).distinct()),
            referenceTracks = keepPositive((llm.referenceTracks + local.referenceTracks).distinct()),
            searchKeyword = llm.searchKeyword.ifBlank { local.searchKeyword },
            fromLlm = true,
        )
    }

    /** 本地规则意图提取（覆盖排除项、参考曲目、年代、语种、曲风别名、情绪场景与中文分词关键词）。 */
    internal fun parseIntentLocally(query: String, catalog: List<StyleTag> = emptyList()): AiSearchIntent {
        // 1) 先抽取否定排除项，并从剩余文本中剥离否定片段，防止「不要说唱」反被当成正向曲风。
        val excludes = LinkedHashSet<String>()
        var remaining = query
        NEGATION_CN_REGEX.findAll(query).forEach { match ->
            val cleaned = cleanExclusionTerm(match.groupValues[1])
            if (cleaned.isNotEmpty()) excludes += cleaned
            remaining = remaining.replace(match.value, " ")
        }
        NEGATION_EN_REGEX.findAll(query).forEach { match ->
            val cleaned = cleanExclusionTerm(match.groupValues[1])
            if (cleaned.isNotEmpty()) excludes += cleaned
            remaining = remaining.replace(match.value, " ")
        }

        // 2) 参考曲目（「类似《夜曲》的歌」/「像晴天一样的歌」）
        val referenceTracks = LinkedHashSet<String>()
        REFERENCE_TRACK_REGEX.findAll(remaining).forEach { match ->
            val candidateRef = stripFillers(match.groupValues[1])
                .trim('《', '》', '"', '\'', '“', '”', ' ')
            if (candidateRef.length >= 2 &&
                candidateRef.lowercase() !in STOP_WORDS &&
                candidateRef !in MOOD_SCENE_HINTS &&
                !STYLE_ALIASES.containsKey(candidateRef.lowercase()) &&
                LANGUAGE_PATTERNS.none { it.first.matches(candidateRef) }
            ) {
                referenceTracks += candidateRef
            }
        }

        // 3) 年代约束
        val eras = LinkedHashSet<String>()
        ERA_REGEX.findAll(remaining).forEach { match ->
            val rawEra = match.value.trim()
            if (rawEra.isNotEmpty()) eras += rawEra
            remaining = remaining.replace(rawEra, " ")
        }

        // 4) 语种 / 纯音乐约束
        val languages = LinkedHashSet<String>()
        for ((pattern, canonical) in LANGUAGE_PATTERNS) {
            val found = pattern.find(remaining)
            if (found != null) {
                languages += canonical
                val raw = found.value
                if (!raw.contains("pop", ignoreCase = true)) {
                    remaining = remaining.replace(pattern, " ")
                }
            }
        }

        // 5) 情绪 / 场景词
        val moods = LinkedHashSet<String>()
        for (hint in MOOD_SCENE_HINTS) {
            if (remaining.contains(hint, ignoreCase = true)) {
                moods += hint
            }
        }

        // 6) 风格 / 目录标签
        val remainingLower = remaining.lowercase()
        val (matchedTags, styleTerms) = matchStyleTags(remainingLower, catalog)
        val stripWords = LinkedHashSet<String>()
        styleTerms.forEach { stripWords += it }
        matchedTags.forEach { tag ->
            stripWords += tag.name
            tag.englishName?.takeIf { it.isNotBlank() }?.let { stripWords += it }
        }
        STYLE_ALIASES.keys.forEach { alias -> if (remainingLower.contains(alias)) stripWords += alias }
        moods.forEach { stripWords += it }
        var keywordRegion = remaining
        stripWords.map { it.trim() }.filter { it.length >= 2 }.sortedByDescending { it.length }
            .forEach { word -> keywordRegion = keywordRegion.replace(word, " ", ignoreCase = true) }

        val tokenized = tokenizeQuery(keywordRegion)
        val keywords = (tokenized.phrases + tokenized.bigrams.take(6))
            .map { stripFillers(it) }
            .filter { it.isNotEmpty() && it.lowercase() !in STOP_WORDS && it.length >= 2 }
            .distinct()
            .take(10)

        val coreSearchTerms = (styleTerms.take(2) + languages.take(1) + referenceTracks.take(1) + tokenized.phrases.take(3))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val searchKeyword = coreSearchTerms.joinToString(" ").trim()
            .ifEmpty { remaining.trim().take(24) }
            .ifEmpty { query.trim().take(24) }

        return AiSearchIntent(
            styles = styleTerms,
            moods = moods.toList(),
            keywords = keywords,
            excludeTerms = excludes.toList(),
            eras = eras.toList(),
            languages = languages.toList(),
            referenceTracks = referenceTracks.toList(),
            searchKeyword = searchKeyword,
            fromLlm = false,
        )
    }

    private fun cleanExclusionTerm(raw: String): String {
        var text = raw.trim()
        val prefixes = listOf("太", "很", "非常", "那种", "这些", "什么")
        val suffixes = listOf("的歌", "歌曲", "风格", "类型", "音乐", "的")
        var changed = true
        while (changed) {
            changed = false
            for (p in prefixes) {
                if (text.startsWith(p) && text.length > p.length) {
                    text = text.removePrefix(p).trim()
                    changed = true
                }
            }
            for (s in suffixes) {
                if (text.endsWith(s) && text.length > s.length) {
                    text = text.removeSuffix(s).trim()
                    changed = true
                }
            }
        }
        return if (text.lowercase() in STOP_WORDS) "" else text
    }

    /** 中英文混合分词：空格/标点切分 + 汉字停用词切段 + 重叠 CJK 二元词组（bigrams）。 */
    internal fun tokenizeQuery(raw: String): TokenizedQuery {
        val phrases = LinkedHashSet<String>()
        val bigrams = LinkedHashSet<String>()
        val parts = raw.split(QUERY_SPLIT)
        for (part in parts) {
            val cleaned = stripFillers(part.trim())
            if (cleaned.length < 2) continue
            val lower = cleaned.lowercase()
            if (lower in STOP_WORDS) continue

            val asciiMatches = Regex("[a-z0-9][a-z0-9&+.-]*", RegexOption.IGNORE_CASE).findAll(cleaned)
            for (m in asciiMatches) {
                val token = m.value.lowercase()
                if (token.length >= 2 && token !in STOP_WORDS) {
                    phrases += token
                }
            }

            val cjkRuns = Regex("[\\u4e00-\\u9fff]+").findAll(cleaned)
            for (runMatch in cjkRuns) {
                val run = runMatch.value
                if (run.length < 2) continue
                val subPhrase = StringBuilder()
                fun flushSub() {
                    val sub = stripFillers(subPhrase.toString())
                    subPhrase.clear()
                    if (sub.length < 2 || sub in STOP_WORDS) return
                    if (sub.length <= 5) {
                        phrases += sub
                    }
                    if (sub.length >= 3) {
                        for (i in 0 until sub.length - 1) {
                            val bg = sub.substring(i, i + 2)
                            if (bg !in STOP_WORDS) {
                                bigrams += bg
                            }
                        }
                    }
                }
                for (ch in run) {
                    if (ch in CJK_GLUE_CHARS) {
                        flushSub()
                    } else {
                        subPhrase.append(ch)
                    }
                }
                flushSub()
            }
        }
        return TokenizedQuery(phrases = phrases.toList(), bigrams = bigrams.toList())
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

    // ======================== 候选收集与个人库 60s 快照 ========================

    private suspend fun gatherPersonalLibrarySnapshot(
        repo: MusicRepository,
        playlists: List<PlaylistSummary>,
    ): List<Candidate> {
        val playlistKey = playlists.filter { it.isRemote }.take(MAX_PLAYLISTS)
            .map { it.resourceId }.sorted().joinToString(",")
        val snapKey = "${accountScopeProvider()}|${stableHash64(playlistKey)}"
        val now = currentTimeMillis()
        val cached = platformSynchronized(lock) {
            val entry = librarySnapshotCache[snapKey]
            if (entry != null && now - entry.atMs < SNAPSHOT_CACHE_TTL_MS) entry.value else null
        }
        if (cached != null) {
            // 返回全新 Candidate 实例（复用 TrackSummary 引用），保证多轮打分互不污染状态。
            return cached.map {
                Candidate(
                    track = it.track,
                    source = it.source,
                    detail = it.detail,
                    extraTags = it.extraTags.toMutableSet(),
                    year = it.year,
                    lyricsSnippet = it.lyricsSnippet,
                )
            }
        }

        val fresh = coroutineScope {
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
            val all = ArrayList<Candidate>()
            playlistDeferred.forEach { all += it.await() }
            all += cloudDeferred.await()
            all += localCandidates()
            all += cacheCandidates()
            dedupeCandidates(all)
        }

        platformSynchronized(lock) {
            librarySnapshotCache[snapKey] = TimedValue(fresh, currentTimeMillis())
            while (librarySnapshotCache.size > 6) {
                librarySnapshotCache.remove(librarySnapshotCache.keys.first())
            }
        }
        return fresh.map {
            Candidate(
                track = it.track,
                source = it.source,
                detail = it.detail,
                extraTags = it.extraTags.toMutableSet(),
                year = it.year,
                lyricsSnippet = it.lyricsSnippet,
            )
        }
    }

    private suspend fun gatherDynamicOnlineCandidates(
        repo: MusicRepository,
        intent: AiSearchIntent,
        matchedStyleTags: List<StyleTag>,
        includeOnline: Boolean,
    ): List<Candidate> = coroutineScope {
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
        val list = ArrayList<Candidate>()
        styleDeferred.forEach { list += it.await() }
        if (onlineDeferred != null) list += onlineDeferred.await()
        list
    }

    private fun localCandidates(): List<Candidate> {
        val items = runCatching { AppModel.localMedia.items().value }.getOrNull().orEmpty()
        return items.filter { it.mediaType == MediaType.AUDIO }.mapNotNull { item ->
            val path = item.path.trim()
            if (path.isEmpty()) return@mapNotNull null
            val genre = item.metadata?.genre?.trim()?.takeIf { it.isNotEmpty() }
            val year = item.metadata?.year?.takeIf { it in 1900..2100 }
            val lyricsSnippet = AiDocText.cleanLyricsSnippet(item.metadata?.lyrics)
            val track = TrackSummary(
                id = "local://audio/$path",
                name = item.title.ifBlank { path.substringAfterLast('/') },
                artist = item.artist.orEmpty(),
                album = item.album,
                coverUrl = item.coverUri,
                durationMs = item.durationMs,
                originalMediaId = item.originalMediaId,
            )
            Candidate(
                track = track,
                source = AiSearchSource.LOCAL,
                extraTags = linkedSetOfNotNull(genre),
                year = year,
                lyricsSnippet = lyricsSnippet,
            )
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
            Candidate(track, AiSearchSource.CACHE)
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
                candidate.profileStyles += existing.profileStyles
                candidate.profileMoods += existing.profileMoods
                candidate.profileScenes += existing.profileScenes
                if (candidate.detail == null) candidate.detail = existing.detail
                if (candidate.year == null) candidate.year = existing.year
                if (candidate.language == null) candidate.language = existing.language
                if (candidate.era == null) candidate.era = existing.era
                if (candidate.lyricsSnippet == null) candidate.lyricsSnippet = existing.lyricsSnippet
                if (candidate.profileSummary == null) candidate.profileSummary = existing.profileSummary
                byKey[key] = candidate
            } else {
                existing.extraTags += candidate.extraTags
                existing.profileStyles += candidate.profileStyles
                existing.profileMoods += candidate.profileMoods
                existing.profileScenes += candidate.profileScenes
                if (existing.detail == null) existing.detail = candidate.detail
                if (existing.year == null) existing.year = candidate.year
                if (existing.language == null) existing.language = candidate.language
                if (existing.era == null) existing.era = candidate.era
                if (existing.lyricsSnippet == null) existing.lyricsSnippet = candidate.lyricsSnippet
                if (existing.profileSummary == null) existing.profileSummary = candidate.profileSummary
            }
        }
        return byKey.values.toList()
    }

    private fun enrichCandidatesFromProfiles(candidates: List<Candidate>) {
        val profiles = runCatching { profileStore.snapshot() }.getOrNull().orEmpty()
        if (profiles.isEmpty()) return
        for (candidate in candidates) {
            val key = AiIndexKeys.of(candidate.track)
            val profile = profiles[key] ?: continue
            candidate.profileStyles += profile.styles
            candidate.profileMoods += profile.moods
            candidate.profileScenes += profile.scenes
            if (candidate.language.isNullOrBlank()) candidate.language = profile.language
            if (candidate.era.isNullOrBlank()) candidate.era = profile.era
            if (candidate.profileSummary.isNullOrBlank()) candidate.profileSummary = profile.summary
        }
    }

    // ======================== 打分与过滤 ========================

    private fun scoreLexically(
        candidates: List<Candidate>,
        intent: AiSearchIntent,
        matchedStyleTags: List<StyleTag>,
        rawQuery: String,
    ) {
        val queryLower = rawQuery.lowercase()
        val tokenized = tokenizeQuery(rawQuery)
        val styleTerms = LinkedHashSet<String>()
        intent.styles.forEach { if (it.isNotBlank()) styleTerms += it.trim() }
        matchedStyleTags.forEach { tag ->
            if (tag.name.isNotBlank()) styleTerms += tag.name.trim()
            tag.englishName?.takeIf { it.isNotBlank() }?.let { styleTerms += it.trim() }
        }
        val styleExpanded = styleTerms.map { term ->
            val lower = term.lowercase()
            val aliases = STYLE_ALIASES[lower].orEmpty().map { it.lowercase() }
            term to (listOf(lower) + aliases).distinct()
        }
        val artistTerms = intent.artists.map { it.trim() }.filter { it.length >= 2 }
        val keywordTerms = intent.keywords.map { it.trim() }.filter { it.length >= 2 }
        val moodTerms = intent.moods.map { it.trim() }.filter { it.length >= 2 }
        val eraFilters = intent.eras.mapNotNull { era -> parseEraRange(era)?.let { era to it } }
        val languageFilters = intent.languages.mapNotNull { lang ->
            canonicalLanguage(lang)?.let { canon -> lang to canon }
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
                val moodLower = mood.lowercase()
                if (text.contains(moodLower)) {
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
                val kwLower = keyword.lowercase()
                if (text.contains(kwLower)) {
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

    private fun buildExclusionTerms(excludeTerms: List<String>): List<List<String>> =
        excludeTerms.mapNotNull { raw ->
            val clean = raw.trim().lowercase()
            if (clean.isEmpty()) return@mapNotNull null
            val expanded = LinkedHashSet<String>()
            expanded += clean
            EXCLUDE_ALIASES[clean]?.forEach { expanded += it.lowercase() }
            STYLE_ALIASES[clean]?.forEach { expanded += it.lowercase() }
            LANGUAGE_SYNONYMS[clean]?.forEach { expanded += it.lowercase() }
            for ((k, values) in EXCLUDE_ALIASES) {
                if (values.any { it.equals(clean, ignoreCase = true) }) {
                    expanded += k.lowercase()
                    values.forEach { expanded += it.lowercase() }
                }
            }
            for ((k, values) in STYLE_ALIASES) {
                if (values.any { it.equals(clean, ignoreCase = true) }) {
                    expanded += k.lowercase()
                    values.forEach { expanded += it.lowercase() }
                }
            }
            for ((k, values) in LANGUAGE_SYNONYMS) {
                if (values.any { it.equals(clean, ignoreCase = true) }) {
                    expanded += k.lowercase()
                    values.forEach { expanded += it.lowercase() }
                }
            }
            expanded.toList()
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
                if (lowerText.contains(term)) return true
                if (term in inferredLangs) return true
                val canonical = canonicalLanguage(term)?.lowercase()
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
        if (exactYear != null) return exactYear..exactYear
        return null
    }

    private fun candidateEraRange(candidate: Candidate, lowerText: String): IntRange? {
        candidate.year?.let { y -> if (y in 1900..2100) return y..y }
        candidate.era?.let { e -> parseEraRange(e)?.let { return it } }
        val inText = Regex("(?:19\\d0|20[0-2]0)年代?|(?:[789]0|00|10|20)年代").find(lowerText)?.value
        if (inText != null) parseEraRange(inText)?.let { return it }
        return null
    }

    private fun rangesOverlap(a: IntRange, b: IntRange): Boolean =
        a.first <= b.last && b.first <= a.last

    private fun canonicalLanguage(raw: String): String? {
        val lower = raw.trim().lowercase()
        for ((canon, synonyms) in LANGUAGE_SYNONYMS) {
            if (synonyms.any { lower == it || lower.contains(it) }) return canon
        }
        return null
    }

    private fun inferCandidateLanguages(candidate: Candidate, lowerText: String): Set<String> {
        val langs = LinkedHashSet<String>()
        candidate.language?.let { lang -> canonicalLanguage(lang)?.let { langs += it } }
        for (tag in candidate.extraTags + candidate.profileStyles) {
            canonicalLanguage(tag)?.let { langs += it }
        }
        candidate.detail?.let { canonicalLanguage(it)?.let { c -> langs += c } }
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

    // ======================== 向量语义与以歌搜歌（Song-to-Song） ========================

    private suspend fun applySemanticScores(
        candidates: MutableList<Candidate>,
        intent: AiSearchIntent,
        query: String,
        config: AiConfig,
        precomputedQueryVector: FloatArray? = null,
    ): Boolean {
        vectorIndex.requestSync()

        val model = config.effectiveEmbeddingModel()
        val queryText = buildQueryEmbeddingText(query, intent, model)
        val queryVector = precomputedQueryVector?.takeIf { !intent.fromLlm }
            ?: runCatching { embedWithCache(listOf(queryText), config) }.getOrNull()?.firstOrNull()
            ?: precomputedQueryVector
        if (queryVector == null || queryVector.isEmpty()) return false

        // 1) 若存在参考曲目（「类似《夜曲》」），优先取库内参考曲向量做 Song-to-Song 相似召回
        val seedVectors = resolveReferenceTrackVectors(candidates, intent.referenceTracks, config, model)

        fun mergeIndexHits(hits: List<IndexHit>, referenceTrackName: String?) {
            if (hits.isEmpty()) return
            val existingByKey = LinkedHashMap<String, Candidate>()
            candidates.associateByTo(existingByKey) { AiIndexKeys.of(it.track) }
            for (hit in hits) {
                val existing = existingByKey[hit.key]
                if (existing != null) {
                    if (hit.similarity > existing.semanticSim) {
                        existing.semanticSim = hit.similarity.coerceIn(0.0, 1.0)
                    }
                    if (referenceTrackName != null &&
                        !existing.track.name.equals(referenceTrackName, ignoreCase = true)
                    ) {
                        existing.matchedKeywords += "相似曲目:$referenceTrackName"
                        existing.matchedTags += "相似曲目:$referenceTrackName"
                    }
                    if (existing.year == null) existing.year = hit.year
                    if (existing.language == null) existing.language = hit.language
                    if (existing.era == null) existing.era = hit.era
                    if (existing.lyricsSnippet == null) existing.lyricsSnippet = hit.lyricsSnippet
                    existing.profileStyles += hit.profileStyles
                    existing.profileMoods += hit.profileMoods
                    existing.profileScenes += hit.profileScenes
                } else {
                    val candidate = Candidate(
                        track = hit.track,
                        source = hit.source,
                        detail = hit.detail,
                        extraTags = hit.tags.toMutableSet(),
                        year = hit.year,
                        language = hit.language,
                        era = hit.era,
                        profileStyles = hit.profileStyles.toMutableSet(),
                        profileMoods = hit.profileMoods.toMutableSet(),
                        profileScenes = hit.profileScenes.toMutableSet(),
                        lyricsSnippet = hit.lyricsSnippet,
                    )
                    candidate.semanticSim = hit.similarity.coerceIn(0.0, 1.0)
                    if (referenceTrackName != null &&
                        !candidate.track.name.equals(referenceTrackName, ignoreCase = true)
                    ) {
                        candidate.matchedKeywords += "相似曲目:$referenceTrackName"
                        candidate.matchedTags += "相似曲目:$referenceTrackName"
                    }
                    candidates += candidate
                    existingByKey[hit.key] = candidate
                }
            }
        }

        val globalHits = runCatching { vectorIndex.nearest(queryVector, minSim = MIN_SEMANTIC_SIM) }
            .getOrDefault(emptyList())
        mergeIndexHits(globalHits, referenceTrackName = null)

        for ((seedName, seedVec) in seedVectors) {
            val s2sHits = runCatching { vectorIndex.nearest(seedVec, topK = 50, minSim = MIN_SEMANTIC_SIM) }
                .getOrDefault(emptyList())
            mergeIndexHits(s2sHits, referenceTrackName = seedName)
        }

        // 2) 实时小候选池重排
        val lexicalSorted = candidates.filter { !it.excluded }.sortedWith(
            compareByDescending<Candidate> { it.lexicalScore }.thenBy { sourcePriority(it.source) },
        )
        val pool = ArrayList<Candidate>()
        pool += lexicalSorted.filter { it.lexicalScore > 0.0 }.take(EMBED_POOL_MAX)
        if (pool.size < EMBED_POOL_MIN_FILL) {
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
            val texts = missing.map { candidateEmbeddingText(it, model) }
            val vectors = runCatching { embedWithCache(texts, config) }.getOrNull()
            if (vectors != null && vectors.size == missing.size && vectors.none { it.isEmpty() }) {
                missing.forEachIndexed { index, candidate ->
                    val vec = vectors[index]
                    var bestSim = AiVectorMath.dotProduct(queryVector, vec).coerceIn(0.0, 1.0)
                    for ((seedName, seedVec) in seedVectors) {
                        val s2s = AiVectorMath.dotProduct(seedVec, vec).coerceIn(0.0, 1.0)
                        if (s2s > bestSim) {
                            bestSim = s2s
                            if (!candidate.track.name.equals(seedName, ignoreCase = true)) {
                                candidate.matchedKeywords += "相似曲目:$seedName"
                                candidate.matchedTags += "相似曲目:$seedName"
                            }
                        }
                    }
                    if (bestSim > candidate.semanticSim) candidate.semanticSim = bestSim
                }
            }
        }
        return true
    }

    private suspend fun resolveReferenceTrackVectors(
        candidates: List<Candidate>,
        referenceTracks: List<String>,
        config: AiConfig,
        model: String,
    ): List<Pair<String, FloatArray>> {
        if (referenceTracks.isEmpty()) return emptyList()
        val resolved = ArrayList<Pair<String, FloatArray>>()
        val toEmbed = ArrayList<Pair<String, String>>()
        for (ref in referenceTracks.take(2)) {
            val refClean = ref.trim()
            if (refClean.length < 2) continue
            val seedCandidate = candidates.firstOrNull { it.track.name.equals(refClean, ignoreCase = true) }
                ?: candidates.firstOrNull { it.track.name.contains(refClean, ignoreCase = true) }
                ?: continue
            val key = AiIndexKeys.of(seedCandidate.track)
            val existingVec = vectorIndex.vectorOf(key)
            if (existingVec != null) {
                resolved += seedCandidate.track.name to existingVec
            } else {
                toEmbed += seedCandidate.track.name to candidateEmbeddingText(seedCandidate, model)
            }
        }
        if (toEmbed.isNotEmpty()) {
            val vecs = runCatching { embedWithCache(toEmbed.map { it.second }, config) }.getOrNull()
            if (vecs != null && vecs.size == toEmbed.size) {
                toEmbed.forEachIndexed { idx, (name, _) ->
                    if (vecs[idx].isNotEmpty()) resolved += name to vecs[idx]
                }
            }
        }
        return resolved
    }

    private suspend fun embedWithCache(texts: List<String>, config: AiConfig): List<FloatArray> {
        val model = config.effectiveEmbeddingModel()
        val dims = config.effectiveEmbeddingDimensions()
        val endpointNamespace = stableHash64("${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}|dim=$dims")
        val keys = texts.map { "$model|$endpointNamespace|${stableHash64(it)}" }
        val resolved = arrayOfNulls<FloatArray>(texts.size)
        val keyToText = LinkedHashMap<String, String>()
        keys.forEachIndexed { index, key ->
            val cached = platformSynchronized(lock) { embeddingCache[key] }
            if (cached != null) resolved[index] = cached else keyToText[key] = texts[index]
        }
        val fetchedByKey: Map<String, FloatArray> = if (keyToText.isEmpty()) {
            emptyMap()
        } else {
            val resolvedFetched = LinkedHashMap<String, FloatArray>(keyToText.size)
            for (chunk in keyToText.entries.chunked(EMBED_REQUEST_BATCH)) {
                val chunkTexts = chunk.map { it.value }
                val fetched = embedder(chunkTexts, config).getOrThrow()
                require(fetched.size == chunk.size) { "向量化响应数量不匹配" }
                val paired = chunk.map { it.key }.zip(fetched.map { AiVectorMath.normalizeL2(it) })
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

    private fun buildQueryEmbeddingText(query: String, intent: AiSearchIntent, model: String): String = buildString {
        append(AiDocText.queryPrefix(model))
        append(query)
        if (intent.artists.isNotEmpty()) append(" 歌手: ").append(intent.artists.joinToString(" "))
        if (intent.styles.isNotEmpty()) append(" 风格: ").append(intent.styles.joinToString(" "))
        if (intent.moods.isNotEmpty()) append(" 情绪: ").append(intent.moods.joinToString(" "))
        if (intent.languages.isNotEmpty()) append(" 语种: ").append(intent.languages.joinToString(" "))
        if (intent.eras.isNotEmpty()) append(" 年代: ").append(intent.eras.joinToString(" "))
        if (intent.referenceTracks.isNotEmpty()) append(" 相似曲目: ").append(intent.referenceTracks.joinToString(" "))
        if (intent.keywords.isNotEmpty()) append(" 关键词: ").append(intent.keywords.joinToString(" "))
    }.take(600)

    private fun candidateEmbeddingText(candidate: Candidate, model: String): String = AiDocText.build(
        name = candidate.track.name,
        artist = candidate.track.artist,
        album = candidate.track.album,
        tags = candidate.extraTags,
        context = candidate.detail,
        styles = candidate.profileStyles,
        moods = candidate.profileMoods,
        scenes = candidate.profileScenes,
        language = candidate.language,
        year = candidate.year,
        era = candidate.era,
        lyricsSnippet = candidate.lyricsSnippet,
        summary = candidate.profileSummary,
        model = model,
    )

    private fun rankHits(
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
