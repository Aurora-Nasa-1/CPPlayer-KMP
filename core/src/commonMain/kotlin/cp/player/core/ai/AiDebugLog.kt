package cp.player.core.ai

import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile

/**
 * 单次 AI 调用的调试快照（包含请求摘要、提示词节选与模型返回原文）。
 */
data class AiDebugEntry(
    val id: Long,
    val timestampMs: Long,
    val feature: String,
    val model: String,
    val endpoint: String,
    val requestMeta: String,
    val promptPreview: String,
    val rawResponse: String,
    val success: Boolean,
    val elapsedMs: Long,
    val statusSummary: String,
)

/**
 * AI 服务调用调试记录中心（内存有界环形缓存 + 可选控制台原文输出）。
 *
 * 始终保留最近 [MAX_ENTRIES] 条调用结果与模型返回原文，便于在设置页「诊断」与
 * 私人 DJ 台即时排查 JSON 格式错误、接口报错或提示词偏差；当开启 [consoleLoggingEnabled] 时，
 * 同时向标准输出打印完整原文摘要。
 */
object AiDebugLog {
    private const val MAX_ENTRIES = 12
    private const val MAX_PROMPT_CHARS = 16_000
    private const val MAX_RESPONSE_CHARS = 64_000

    private val lock = Any()
    private var nextId = 1L
    private val entries = ArrayDeque<AiDebugEntry>(MAX_ENTRIES)
    private val _entriesFlow = MutableStateFlow<List<AiDebugEntry>>(emptyList())

    val entriesFlow: StateFlow<List<AiDebugEntry>> = _entriesFlow.asStateFlow()

    @Volatile
    var consoleLoggingEnabled: Boolean = false

    fun record(
        feature: String,
        model: String,
        endpoint: String,
        requestMeta: String = "",
        promptPreview: String = "",
        rawResponse: String = "",
        success: Boolean,
        elapsedMs: Long = 0L,
        statusSummary: String = "",
    ): AiDebugEntry {
        val entry = AiDebugEntry(
            id = platformSynchronized(lock) { nextId++ },
            timestampMs = currentTimeMillis(),
            feature = feature,
            model = model,
            endpoint = redactSecrets(endpoint),
            requestMeta = requestMeta.take(2_000),
            promptPreview = truncateWithNotice(promptPreview, MAX_PROMPT_CHARS),
            rawResponse = truncateWithNotice(redactSecrets(rawResponse), MAX_RESPONSE_CHARS),
            success = success,
            elapsedMs = elapsedMs.coerceAtLeast(0L),
            statusSummary = redactSecrets(statusSummary).take(1_000),
        )
        platformSynchronized(lock) {
            entries.addFirst(entry)
            while (entries.size > MAX_ENTRIES) {
                entries.removeLast()
            }
            _entriesFlow.value = entries.toList()
        }
        if (consoleLoggingEnabled) {
            println(formatForConsole(entry))
        }
        return entry
    }

    fun clear() {
        platformSynchronized(lock) {
            entries.clear()
            _entriesFlow.value = emptyList()
        }
    }

    fun formatEntry(entry: AiDebugEntry, includePrompt: Boolean = true): String = buildString {
        appendLine("[AI] ${entry.feature} | ${if (entry.success) "SUCCESS" else "FAILED"} | model=${entry.model} | ${entry.elapsedMs}ms")
        if (entry.endpoint.isNotBlank()) appendLine("Endpoint: ${entry.endpoint}")
        if (entry.requestMeta.isNotBlank()) appendLine("Meta: ${entry.requestMeta}")
        if (entry.statusSummary.isNotBlank()) appendLine("Status: ${entry.statusSummary}")
        if (includePrompt && entry.promptPreview.isNotBlank()) {
            appendLine("--- Prompt ---")
            appendLine(entry.promptPreview)
        }
        appendLine("--- Raw Response (原文) ---")
        appendLine(entry.rawResponse.ifBlank { "<empty>" })
    }.trimEnd()

    private fun formatForConsole(entry: AiDebugEntry): String = buildString {
        appendLine("========== [AI-DEBUG #${entry.id}] ==========")
        appendLine(formatEntry(entry, includePrompt = false))
        append("========================================")
    }

    private fun truncateWithNotice(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val omitted = text.length - maxChars
        return text.take(maxChars) + "\n...[truncated $omitted chars]"
    }
}
