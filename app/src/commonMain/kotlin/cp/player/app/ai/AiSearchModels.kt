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
)

/** 查询意图：优先由 LLM 解析，失败或未配置时退回本地规则提取。 */
data class AiSearchIntent(
    val artists: List<String> = emptyList(),
    val styles: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    /** 给在线搜索用的精简关键词。 */
    val searchKeyword: String = "",
    val fromLlm: Boolean = false,
) {
    val isEmpty: Boolean
        get() = artists.isEmpty() && styles.isEmpty() && moods.isEmpty() && keywords.isEmpty()
}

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
)
