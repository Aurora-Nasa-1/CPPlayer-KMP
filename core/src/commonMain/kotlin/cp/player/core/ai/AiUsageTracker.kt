package cp.player.core.ai

import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 单个功能在一段时间内的累计用量。 */
@Serializable
data class AiUsageBucket(
    val requests: Int = 0,
    val tokens: Long = 0L,
    /** 其中由接口返回精确 usage 的 token 数（其余为按字符数估算） */
    val exactTokens: Long = 0L,
    val inputTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val outputTokens: Long = 0L,
)

/** 用量汇总快照（近 [AiUsageTracker.WINDOW_DAYS] 天，按功能标签聚合）。 */
data class AiUsageSnapshot(
    val byFeature: Map<String, AiUsageBucket> = emptyMap(),
    val todayRequests: Int = 0,
    val todayTokens: Long = 0L,
) {
    val windowRequests: Int get() = byFeature.values.sumOf { it.requests }
    val windowTokens: Long get() = byFeature.values.sumOf { it.tokens }
}

@Serializable
private data class UsageFile(
    /** dayIndex(UTC 天数) → 功能标签 → 用量 */
    val days: Map<Long, Map<String, AiUsageBucket>> = emptyMap(),
)

/**
 * AI 用量记录与预算守卫。
 *
 * - 记录每次请求的 token（优先取接口 `usage`，缺失时按字符数估算）。
 * - 滚动统计近 [WINDOW_DAYS] 天；配置了 token 预算时，超限后由 [AiConfigManager] 拒绝新请求。
 * - 仅落盘聚合计数，不记录任何提示词或响应内容。
 */
class AiUsageTracker(private val storage: SettingsStorage) {
    companion object {
        const val WINDOW_DAYS = 30
        private const val KEY_USAGE = "ai_usage_v1"
        private const val DAY_MS = 86_400_000L
        private val json = Json { ignoreUnknownKeys = true }

        /** 无接口 usage 时的粗略估算：中英混合文本约 2 字符 ≈ 1 token（偏保守）。 */
        fun estimateTokens(vararg texts: String?): Long =
            texts.sumOf { ((it?.length ?: 0) + 1) / 2 }.toLong()

        /** 从 OpenAI（`usage.total_tokens`）、Anthropic（`usage.input_tokens + output_tokens`）或 Gemini（`usageMetadata.totalTokenCount`）响应里取精确 token 数。 */
        fun parseUsageTokens(body: String): Long? = runCatching {
            val root: JsonObject = json.parseToJsonElement(body).jsonObject
            val usageObj = root["usage"]?.jsonObject ?: root["message"]?.jsonObject?.get("usage")?.jsonObject
            val openAi = usageObj?.get("total_tokens")?.jsonPrimitive?.intOrNull
            val anthropic = if (openAi == null && usageObj != null) {
                val input = usageObj["input_tokens"]?.jsonPrimitive?.intOrNull
                val output = usageObj["output_tokens"]?.jsonPrimitive?.intOrNull
                val cacheRead = usageObj["cache_read_input_tokens"]?.jsonPrimitive?.intOrNull ?: 0
                val cacheCreate = usageObj["cache_creation_input_tokens"]?.jsonPrimitive?.intOrNull ?: 0
                if (input != null || output != null) {
                    (input ?: 0) + (output ?: 0) + cacheRead + cacheCreate
                } else {
                    null
                }
            } else {
                null
            }
            val gemini = root["usageMetadata"]?.jsonObject?.get("totalTokenCount")?.jsonPrimitive?.intOrNull
            (openAi ?: anthropic ?: gemini)?.toLong()
        }.getOrNull()
    }

    private val lock = Any()
    private var file: UsageFile = load()
    private val _snapshot = MutableStateFlow(buildSnapshot(file))
    val snapshot: StateFlow<AiUsageSnapshot> = _snapshot.asStateFlow()

    private fun load(): UsageFile = runCatching {
        storage.getString(KEY_USAGE)?.let { json.decodeFromString(UsageFile.serializer(), it) }
    }.getOrNull() ?: UsageFile()

    private fun today(): Long = currentTimeMillis() / DAY_MS

    private fun buildSnapshot(f: UsageFile): AiUsageSnapshot {
        val today = today()
        val merged = HashMap<String, AiUsageBucket>()
        var todayReq = 0
        var todayTok = 0L
        for ((day, features) in f.days) {
            if (day <= today - WINDOW_DAYS || day > today) continue
            for ((label, b) in features) {
                val cur = merged[label] ?: AiUsageBucket()
                merged[label] = AiUsageBucket(cur.requests + b.requests, cur.tokens + b.tokens, cur.exactTokens + b.exactTokens)
                if (day == today) {
                    todayReq += b.requests
                    todayTok += b.tokens
                }
            }
        }
        return AiUsageSnapshot(merged.toMap(), todayReq, todayTok)
    }

    /** 记录一次请求。[exact] 为 true 表示 [tokens] 来自接口返回。 */
    fun record(label: String, tokens: Long, exact: Boolean) {
        platformSynchronized(lock) {
            val today = today()
            val dayMap = (file.days[today] ?: emptyMap()).toMutableMap()
            val cur = dayMap[label] ?: AiUsageBucket()
            dayMap[label] = AiUsageBucket(
                requests = cur.requests + 1,
                tokens = cur.tokens + tokens.coerceAtLeast(0),
                exactTokens = cur.exactTokens + if (exact) tokens.coerceAtLeast(0) else 0L,
            )
            val days = file.days.filterKeys { it > today - WINDOW_DAYS }.toMutableMap()
            days[today] = dayMap
            file = UsageFile(days)
            runCatching { storage.putString(KEY_USAGE, json.encodeToString(UsageFile.serializer(), file)) }
            _snapshot.value = buildSnapshot(file)
        }
    }

    /** 近 [WINDOW_DAYS] 天 token 用量是否已达预算（[budgetTokens] ≤ 0 表示不限制）。 */
    fun isOverBudget(budgetTokens: Long): Boolean =
        budgetTokens > 0 && _snapshot.value.windowTokens >= budgetTokens

    fun clear() {
        platformSynchronized(lock) {
            file = UsageFile()
            storage.remove(KEY_USAGE)
            _snapshot.value = AiUsageSnapshot()
        }
    }
}
