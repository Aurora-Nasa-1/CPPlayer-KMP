package cp.player.app.ai

import cp.player.core.music.TrackSummary

/** AI 搜索命中的候选来源。 */
enum class AiSearchSource {
    /** 我的歌单内歌曲 */
    PLAYLIST,

    /** 已落盘的播放缓存 */
    CACHE,

    /** 本地下载 / 导入的音频 */
    LOCAL,

    /** 账号云盘 */
    CLOUD,

    /** 在线曲风标签下的曲目 */
    STYLE,

    /** 在线曲库搜索 */
    ONLINE,
}

/** 一条可播放的 AI 搜索命中。 */
data class AiSearchHit(
    /** 可直接交给播放队列的 canonical mediaId。 */
    val track: TrackSummary,
    val source: AiSearchSource,
    /** 来源补充说明：歌单名 / 音质档位 / 曲风标签名等。 */
    val sourceDetail: String? = null,
    val score: Double = 0.0,
    /** 命中的曲风 / 标签名称，用于界面说明命中原因。 */
    val matchedTags: List<String> = emptyList(),
    /** 命中的歌手名（用于展示「歌手命中」）。 */
    val matchedArtists: List<String> = emptyList(),
    /** 命中的风格/流派名（用于展示「风格命中」）。 */
    val matchedStyles: List<String> = emptyList(),
    /** 命中的情绪/场景标签（用于展示「情绪/场景」）。 */
    val matchedMoods: List<String> = emptyList(),
    /** 命中的其他关键词/年代/语种/歌词片段。 */
    val matchedKeywords: List<String> = emptyList(),
    /** 向量语义相似度（0.0..1.0；未启用向量或未过阈值时为 null）。 */
    val semanticSimilarity: Double? = null,
)

/** 查询意图：优先由 LLM 解析，失败或未配置时退回本地规则提取。 */
data class AiSearchIntent(
    val artists: List<String> = emptyList(),
    val styles: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    /** 需要排除的歌手、风格或关键词（如「不要说唱」「不要纯音乐」）。 */
    val excludeTerms: List<String> = emptyList(),
    /** 年代约束（如「90年代」「00年代」「2010s」「怀旧老歌」）。 */
    val eras: List<String> = emptyList(),
    /** 语种或人声约束（如「华语」「粤语」「英语」「日语」「韩语」「纯音乐」）。 */
    val languages: List<String> = emptyList(),
    /** 参考曲目名（如「类似夜曲的歌」抽取的「夜曲」，用于 Song-to-Song 相似向量检索）。 */
    val referenceTracks: List<String> = emptyList(),
    /** 给在线搜索用的精简关键词。 */
    val searchKeyword: String = "",
    /** 结合多轮追问上下文合并后的完整找歌描述（用于词法与向量检索）。 */
    val refinedQuery: String = "",
    /** 追问要求「换一批」等排除上一轮曲目时置为 true。 */
    val excludePrevious: Boolean = false,
    val fromLlm: Boolean = false,
) {
    val isEmpty: Boolean
        get() = artists.isEmpty() && styles.isEmpty() && moods.isEmpty() &&
            keywords.isEmpty() && excludeTerms.isEmpty() && eras.isEmpty() &&
            languages.isEmpty() && referenceTracks.isEmpty()
}

/** AI 搜索追问的一轮上下文记录。 */
data class AiSearchTurn(
    val query: String,
    val intent: AiSearchIntent = AiSearchIntent(),
    val hitTrackIds: Set<String> = emptySet(),
    val hitSummary: List<String> = emptyList(),
)

/** 进阶微型 Agent 搜索的实时进度快照。 */
data class AiSearchAgentProgress(
    val step: Int,
    val maxSteps: Int,
    val message: String,
    val toolNames: List<String> = emptyList(),
)

/** 一次 AI 搜索的完整结果，包含降级状态与候选规模。 */
data class AiSearchResult(
    val query: String = "",
    val hits: List<AiSearchHit> = emptyList(),
    val intent: AiSearchIntent = AiSearchIntent(),
    val usedLlm: Boolean = false,
    val usedEmbedding: Boolean = false,
    val llmConfigured: Boolean = false,
    val embeddingConfigured: Boolean = false,
    /** 合并去重后的候选总数（歌单 / 缓存 / 本地 / 云盘 / 曲风 / 在线）。 */
    val candidateCount: Int = 0,
    val searchedAtMs: Long = 0L,
    val fromCache: Boolean = false,
    /** 是否由进阶微型 Agent 执行。 */
    val usedAgent: Boolean = false,
    /** Agent 实际使用的底层协议名称。 */
    val agentProtocol: String? = null,
    /** Agent 规划与筛选的简短摘要。 */
    val agentSummary: String? = null,
    /** Agent 实际调用的工具名列表（去重保留顺序）。 */
    val agentToolsUsed: List<String> = emptyList(),
)

/** 从单次 AI 搜索结果提取追问所需的紧凑上下文快照。 */
fun AiSearchResult.toSearchTurn(queryOverride: String = query): AiSearchTurn = AiSearchTurn(
    query = queryOverride.trim().ifEmpty { query.trim() },
    intent = intent,
    hitTrackIds = hits.take(24).mapTo(LinkedHashSet()) { hit ->
        hit.track.originalMediaId?.takeIf { it.isNotBlank() } ?: hit.track.id
    },
    hitSummary = hits.take(8).map { hit ->
        if (hit.track.artist.isBlank()) hit.track.name else "${hit.track.name} - ${hit.track.artist}"
    },
)
