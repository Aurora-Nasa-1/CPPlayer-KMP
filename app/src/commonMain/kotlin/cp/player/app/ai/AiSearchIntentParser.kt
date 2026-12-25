package cp.player.app.ai

import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiConfigManager
import cp.player.core.music.StyleTag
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
 * AI 搜索的意图解析与分词模块（LLM 结构化输出解析 + 本地规则兜底 + 多轮追问合并）。
 */
internal object AiSearchIntentParser {
    private const val LLM_TIMEOUT_MS = 5_000L
    private const val INTENT_TEMPERATURE = 0.1f
    private const val MAX_STYLE_TAGS = 3

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun stringArraySchema(): JsonObject = buildJsonObject {
        put("type", "array")
        put("items", buildJsonObject { put("type", "string") })
    }

    private fun baseIntentProperties(includeFollowUp: Boolean): JsonObject = buildJsonObject {
        listOf(
            "artists", "styles", "moods", "keywords",
            "excludeTerms", "eras", "languages", "referenceTracks",
        ).forEach { put(it, stringArraySchema()) }
        put("searchKeyword", buildJsonObject { put("type", "string") })
        if (includeFollowUp) {
            put("refinedQuery", buildJsonObject { put("type", "string") })
            put("excludePrevious", buildJsonObject { put("type", "boolean") })
        }
    }

    private fun buildIntentSchema(includeFollowUp: Boolean): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", baseIntentProperties(includeFollowUp))
        val required = buildList {
            addAll(
                listOf(
                    "artists", "styles", "moods", "keywords", "excludeTerms",
                    "eras", "languages", "referenceTracks", "searchKeyword",
                ),
            )
            if (includeFollowUp) {
                add("refinedQuery")
                add("excludePrevious")
            }
        }
        put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
        put("additionalProperties", false)
    }

    val INTENT_SCHEMA: JsonObject = buildIntentSchema(includeFollowUp = false)
    val FOLLOW_UP_INTENT_SCHEMA: JsonObject = buildIntentSchema(includeFollowUp = true)
    const val DEFAULT_LLM_TIMEOUT_MS = LLM_TIMEOUT_MS
    const val DEFAULT_INTENT_TEMPERATURE = INTENT_TEMPERATURE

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
    val STYLE_ALIASES: Map<String, List<String>> = mapOf(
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
        Regex("华语|国语|普通话|中文歌|中文|mandarin|chinese", RegexOption.IGNORE_CASE) to "华语",
        Regex("粤语|广东话|港乐|cantonese", RegexOption.IGNORE_CASE) to "粤语",
        Regex("英语|英文|欧美|english", RegexOption.IGNORE_CASE) to "英语",
        Regex("日语|日文|日系|j-?pop|japanese", RegexOption.IGNORE_CASE) to "日语",
        Regex("韩语|韩文|韩国|k-?pop|korean", RegexOption.IGNORE_CASE) to "韩语",
        Regex("纯音乐|器乐|无人声|instrumental", RegexOption.IGNORE_CASE) to "纯音乐",
    )

    val LANGUAGE_SYNONYMS: Map<String, List<String>> = mapOf(
        "华语" to listOf("华语", "国语", "普通话", "中文", "mandarin", "chinese"),
        "粤语" to listOf("粤语", "广东话", "港乐", "cantonese"),
        "英语" to listOf("英语", "英文", "欧美", "english"),
        "日语" to listOf("日语", "日文", "日系", "jpop", "j-pop", "japanese"),
        "韩语" to listOf("韩语", "韩文", "韩国", "kpop", "k-pop", "korean"),
        "纯音乐" to listOf("纯音乐", "器乐", "无人声", "轻音乐", "instrumental", "piano", "solo"),
    )

    val EXCLUDE_ALIASES: Map<String, List<String>> = mapOf(
        "纯音乐" to listOf("纯音乐", "器乐", "无人声", "instrumental", "钢琴曲", "轻音乐"),
        "说唱" to listOf("说唱", "rap", "hip-hop", "hiphop", "饶舌"),
        "电音" to listOf("电音", "电子", "edm", "electronic", "舞曲", "dj"),
        "摇滚" to listOf("摇滚", "rock", "金属", "metal", "朋克", "punk"),
        "悲伤" to listOf("悲伤", "伤感", "失恋", "苦情", "难过", "sad"),
        "伤感" to listOf("悲伤", "伤感", "失恋", "苦情", "难过", "sad"),
        "吵" to listOf("重金属", "metal", "硬核", "朋克", "punk", "电音", "edm", "dj", "舞曲", "爆裂"),
    )

    private val ERA_REGEX = Regex(
        "(?:19|20)?(?:[5-9]0|00|10|20)年代|\\b(?:19\\d0|20[0-2]0)s?\\b|\\b(?:70|80|90|00|10|20)s\\b|怀旧老歌|经典老歌|老歌",
        RegexOption.IGNORE_CASE,
    )
    private val REFERENCE_TRACK_REGEX = Regex(
        "(?:类似|像|和|跟)\\s*《?([\\u4e00-\\u9fffA-Za-z0-9\\s·-]{2,20}?)》?\\s*(?:那样|一样|风格|类似|差不多)?(?:的歌|歌曲|音乐|$)",
    )
    private val NEGATION_CN_REGEX = Regex(
        "(?:不要|别放|别推|别来|别|排除|去掉|不含|不听|不想听|不喜欢|除了|不(?=伤感|悲伤|吵|丧|压抑|忧郁|失恋|苦情))([\\u4e00-\\u9fffA-Za-z0-9&+-]{1,18})",
    )
    private val NEGATION_EN_REGEX = Regex(
        "\\b(?:without|exclude|no|not)\\s+([a-z0-9&+-]{2,20})",
        RegexOption.IGNORE_CASE,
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
    private val FRESH_BATCH_HINTS = listOf(
        "换一批", "换几首", "再来一批", "换点别的", "换一些", "换一换", "换歌",
        "other", "another batch", "different", "something else",
    )

    suspend fun parseIntentWithLlm(
        query: String,
        catalog: List<StyleTag>,
        config: AiConfig,
        history: List<AiSearchTurn>,
        llmRequester: suspend (String, String, AiConfig, Boolean) -> String?,
    ): AiSearchIntent? {
        val systemPrompt = if (history.isEmpty()) SYSTEM_PROMPT_SINGLE else SYSTEM_PROMPT_FOLLOW_UP
        // 仅挑选与当前检索最相关的 <=15 条风格参考放入 User Prompt，保持 System Prompt 静态命中缓存。
        val relevantStyles = pickRelevantStyleNames(query, catalog)
        val prompt = buildLlmPrompt(query, history, relevantStyles)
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

    private fun buildLlmPrompt(
        query: String,
        history: List<AiSearchTurn>,
        relevantStyles: List<String>,
    ): String = buildString {
        if (history.isEmpty()) {
            append(query)
        } else {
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
        }
        if (relevantStyles.isNotEmpty()) {
            append("\n可选曲库风格参考：").append(relevantStyles.joinToString("、"))
        }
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

    fun finalizeFollowUpLlmIntent(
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

    private fun mergePositiveTerms(
        primary: AiSearchIntent,
        secondary: AiSearchIntent,
        excludeTerms: List<String>,
        searchKeyword: String,
        refinedQuery: String = "",
        excludePrevious: Boolean = false,
        fromLlm: Boolean,
    ): AiSearchIntent {
        val excludeLower = excludeTerms.map { it.lowercase() }.toSet()
        fun keepPositive(items: List<String>) = items.filter { item ->
            val lower = item.lowercase()
            excludeLower.none { ex -> lower == ex || lower.contains(ex) || ex.contains(lower) }
        }
        return AiSearchIntent(
            artists = keepPositive((primary.artists + secondary.artists).distinct()),
            styles = keepPositive((primary.styles + secondary.styles).distinct()),
            moods = keepPositive((primary.moods + secondary.moods).distinct()),
            keywords = keepPositive((primary.keywords + secondary.keywords).distinct()),
            excludeTerms = excludeTerms,
            eras = (primary.eras + secondary.eras).distinct(),
            languages = keepPositive((primary.languages + secondary.languages).distinct()),
            referenceTracks = keepPositive((primary.referenceTracks + secondary.referenceTracks).distinct()),
            searchKeyword = searchKeyword,
            refinedQuery = refinedQuery,
            excludePrevious = excludePrevious,
            fromLlm = fromLlm,
        )
    }

    fun mergeFollowUpLocally(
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
        return mergePositiveTerms(
            primary = local,
            secondary = prev,
            excludeTerms = excludeTerms,
            searchKeyword = searchKeyword,
            refinedQuery = refinedQuery,
            excludePrevious = wantsFreshBatch,
            fromLlm = false,
        )
    }

    fun mergeIntent(llm: AiSearchIntent, local: AiSearchIntent): AiSearchIntent = mergePositiveTerms(
        primary = llm,
        secondary = local,
        excludeTerms = (llm.excludeTerms + local.excludeTerms).distinct(),
        searchKeyword = llm.searchKeyword.ifBlank { local.searchKeyword },
        fromLlm = true,
    )

    private fun isFreshBatchFollowUp(query: String): Boolean {
        val lower = query.trim().lowercase()
        return FRESH_BATCH_HINTS.any { lower.contains(it) }
    }

    internal fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }

    /** 本地规则意图提取（覆盖排除项、参考曲目、年代、语种、曲风别名、情绪场景与中文分词关键词）。 */
    fun parseIntentLocally(query: String, catalog: List<StyleTag> = emptyList()): AiSearchIntent {
        // 1) 先抽取否定排除项，并从剩余文本中剥离否定片段，防止「不要说唱」反被当成正向曲风。
        val excludes = LinkedHashSet<String>()
        var remaining = query
        for (regex in listOf(NEGATION_CN_REGEX, NEGATION_EN_REGEX)) {
            regex.findAll(query).forEach { match ->
                val cleaned = cleanExclusionTerm(match.groupValues[1])
                if (cleaned.isNotEmpty()) excludes += cleaned
                remaining = remaining.replace(match.value, " ")
            }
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
                if (!found.value.contains("pop", ignoreCase = true)) {
                    remaining = remaining.replace(pattern, " ")
                }
            }
        }

        // 5) 情绪 / 场景词
        val moods = LinkedHashSet<String>()
        for (hint in MOOD_SCENE_HINTS) {
            if (remaining.contains(hint, ignoreCase = true)) moods += hint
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

    private fun trimAffixes(
        raw: String,
        prefixes: List<String>,
        suffixes: List<String>,
    ): String {
        var text = raw.trim()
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
        return text
    }

    private fun cleanExclusionTerm(raw: String): String {
        val prefixes = listOf("太", "很", "非常", "那种", "这些", "什么")
        var text = trimAffixes(
            raw = raw,
            prefixes = prefixes,
            suffixes = listOf("的歌", "歌曲", "风格", "类型", "的"),
        )
        if (text !in EXCLUDE_ALIASES && text !in LANGUAGE_SYNONYMS && text !in STYLE_ALIASES) {
            text = trimAffixes(
                raw = text,
                prefixes = prefixes,
                suffixes = listOf("音乐"),
            )
        }
        return if (text.lowercase() in STOP_WORDS) "" else text
    }

    /** 中英文混合分词：空格/标点切分 + 汉字停用词切段 + 重叠 CJK 二元词组（bigrams）。 */
    fun tokenizeQuery(raw: String): AiSearchEngine.TokenizedQuery {
        val phrases = LinkedHashSet<String>()
        val bigrams = LinkedHashSet<String>()
        for (part in raw.split(QUERY_SPLIT)) {
            val cleaned = stripFillers(part.trim())
            if (cleaned.length < 2) continue
            if (cleaned.lowercase() in STOP_WORDS) continue

            Regex("[a-z0-9][a-z0-9&+.-]*", RegexOption.IGNORE_CASE).findAll(cleaned).forEach { m ->
                val token = m.value.lowercase()
                if (token.length >= 2 && token !in STOP_WORDS) phrases += token
            }

            // 兼容日文假名与韩文谚文，避免纯日韩查询被完全丢弃
            Regex("[\\u3040-\\u30ff\\uac00-\\ud7af\\u1100-\\u11ff]+").findAll(cleaned).forEach { m ->
                val token = m.value.trim()
                if (token.length >= 2) phrases += token
            }

            Regex("[\\u4e00-\\u9fff\\u3040-\\u30ff]+").findAll(cleaned).forEach { runMatch ->
                val run = runMatch.value
                if (run.length < 2) return@forEach
                val subPhrase = StringBuilder()
                fun flushSub() {
                    val sub = stripFillers(subPhrase.toString())
                    subPhrase.clear()
                    if (sub.length < 2 || sub in STOP_WORDS) return
                    if (sub.length <= 5) phrases += sub
                    if (sub.length >= 3) {
                        for (i in 0 until sub.length - 1) {
                            val bg = sub.substring(i, i + 2)
                            if (bg !in STOP_WORDS) bigrams += bg
                        }
                    }
                }
                for (ch in run) {
                    if (ch in CJK_GLUE_CHARS) flushSub() else subPhrase.append(ch)
                }
                flushSub()
            }
        }
        return AiSearchEngine.TokenizedQuery(phrases = phrases.toList(), bigrams = bigrams.toList())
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

    private fun stripFillers(raw: String): String = trimAffixes(
        raw = raw,
        prefixes = listOf(
            "我想要", "我想听", "我想", "想听", "想要", "来点", "找点", "找一些", "推荐一些",
            "推荐", "搜索", "播放", "适合", "一些", "一点", "给我", "我要", "歌手", "艺人",
        ),
        suffixes = listOf("的歌曲", "的歌", "歌曲", "音乐", "风格", "类型", "作品", "演唱", "唱的", "歌手"),
    )

    fun resolveStyleTags(intent: AiSearchIntent, catalog: List<StyleTag>): List<StyleTag> {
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

    fun canonicalLanguage(raw: String): String? {
        val lower = raw.trim().lowercase()
        for ((canon, synonyms) in LANGUAGE_SYNONYMS) {
            if (synonyms.any { lower == it || lower.contains(it) }) return canon
        }
        return null
    }
}
