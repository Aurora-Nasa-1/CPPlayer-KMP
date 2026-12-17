package cp.player.app.ui.component

import cp.player.app.ai.AiSearchHit
import cp.player.app.ai.AiSearchIntent
import cp.player.app.i18n.AiStrings
import kotlin.math.roundToInt

/** 将 AI 搜索意图结构化字段整理为可读摘要（含排除项、年代与语种）。 */
internal fun formatAiIntentSummary(intent: AiSearchIntent, ai: AiStrings): String = buildList {
    if (intent.artists.isNotEmpty()) {
        add("${ai.aiSearchIntentArtists}: ${intent.artists.joinToString("、")}")
    }
    if (intent.styles.isNotEmpty()) {
        add("${ai.aiSearchIntentStyles}: ${intent.styles.joinToString("、")}")
    }
    if (intent.moods.isNotEmpty()) {
        add("${ai.aiSearchIntentMoods}: ${intent.moods.joinToString("、")}")
    }
    if (intent.languages.isNotEmpty()) {
        add("${ai.aiSearchIntentLanguages}: ${intent.languages.joinToString("、")}")
    }
    if (intent.eras.isNotEmpty()) {
        add("${ai.aiSearchIntentEras}: ${intent.eras.joinToString("、")}")
    }
    if (intent.referenceTracks.isNotEmpty()) {
        add("${ai.aiSearchIntentReferences}: ${intent.referenceTracks.joinToString("、")}")
    }
    if (intent.excludeTerms.isNotEmpty()) {
        add("${ai.aiSearchIntentExcludes}: ${intent.excludeTerms.joinToString("、")}")
    }
    if (intent.keywords.isNotEmpty()) {
        add("${ai.aiSearchIntentKeywords}: ${intent.keywords.joinToString("、")}")
    }
}.joinToString(" · ")

/**
 * 构建单条 AI 搜索命中的副标题：来源 · 歌手 · 歌手命中 / 风格命中 / 情绪场景 / 关键词命中。
 * 结构化字段为空但保留旧版 `matchedTags` 时，降级展示 `命中标签`。
 */
internal fun formatAiHitSupportingText(hit: AiSearchHit, ai: AiStrings): String = buildList {
    val sourcePart = buildString {
        append(ai.aiSearchSource(hit.source))
        hit.sourceDetail?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
    }
    add(sourcePart)
    if (hit.track.artist.isNotBlank()) add(hit.track.artist)
    if (hit.matchedArtists.isNotEmpty()) {
        add("${ai.aiSearchMatchArtist}: ${hit.matchedArtists.joinToString("/")}")
    }
    if (hit.matchedStyles.isNotEmpty()) {
        add("${ai.aiSearchMatchStyle}: ${hit.matchedStyles.joinToString("/")}")
    }
    if (hit.matchedMoods.isNotEmpty()) {
        add("${ai.aiSearchMatchMood}: ${hit.matchedMoods.joinToString("/")}")
    }
    if (hit.matchedKeywords.isNotEmpty()) {
        add("${ai.aiSearchMatchKeyword}: ${hit.matchedKeywords.take(3).joinToString("/")}")
    }
    if (hit.matchedArtists.isEmpty() && hit.matchedStyles.isEmpty() &&
        hit.matchedMoods.isEmpty() && hit.matchedKeywords.isEmpty() &&
        hit.matchedTags.isNotEmpty()
    ) {
        add("${ai.aiSearchMatchedTags}: ${hit.matchedTags.joinToString("/")}")
    }
}.joinToString(" · ")

/** 返回语义相似度徽标文案（如「语义相似度 84%」）；未启用向量或未过阈值时返回 null。 */
internal fun formatAiHitSemanticBadge(hit: AiSearchHit, ai: AiStrings): String? {
    val sim = hit.semanticSimilarity ?: return null
    val percent = (sim * 100.0).roundToInt().coerceIn(0, 100)
    return ai.aiSearchSemanticSimilarity(percent)
}
