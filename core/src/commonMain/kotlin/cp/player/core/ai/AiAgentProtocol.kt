package cp.player.core.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Agent 可调用的单个工具定义（跨 Responses API / Chat Completions / Gemini 原生通用）。 */
data class AiToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

/** 模型返回的单次工具调用请求。 */
data class AiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String = "{}",
)

/** 工具执行后的回传结果。 */
data class AiToolResult(
    val callId: String,
    val name: String,
    val content: String,
    val isError: Boolean = false,
)

/** Claude 扩展思考块（保留 `signature` 以便在多步工具调用循环中原样回传）。 */
data class AiThinkingBlock(
    val thinking: String,
    val signature: String = "",
)

/** 多轮 Agent 对话消息（协议无关的中间表示）。 */
sealed class AiAgentMessage {
    data class User(val text: String) : AiAgentMessage()

    data class Assistant(
        val text: String = "",
        val toolCalls: List<AiToolCall> = emptyList(),
        val thinkingBlocks: List<AiThinkingBlock> = emptyList(),
    ) : AiAgentMessage()

    data class Tool(
        val results: List<AiToolResult>,
    ) : AiAgentMessage()
}

/** 实际执行该轮 Agent 请求所使用的底层协议。 */
enum class AiAgentTurnProtocol(val label: String) {
    OPENAI_RESPONSES("OpenAI Responses API"),
    OPENAI_CHAT("OpenAI Chat Completions"),
    ANTHROPIC_MESSAGES("Anthropic Messages (Claude)"),
    GEMINI_NATIVE("Gemini Native"),
    JSON_FALLBACK("JSON 动作回退"),
}

/** 单轮 Agent 推理响应。 */
data class AiAgentTurnResponse(
    val text: String,
    val toolCalls: List<AiToolCall>,
    val protocol: AiAgentTurnProtocol,
    val rawResponse: String = "",
    val reasoningText: String = "",
    /** OpenAI Responses API 返回的 `id`（用于 `previous_response_id` 串联） */
    val responseId: String? = null,
    /** 命中前缀缓存的输入 Token 数（OpenAI `cached_tokens` / Claude `cache_read_input_tokens`） */
    val cachedInputTokens: Int = 0,
    /** Claude 写入前缀缓存的输入 Token 数（`cache_creation_input_tokens`） */
    val cacheCreationTokens: Int = 0,
    /** Claude 扩展思考块（含 signature，多步工具调用回传防 400） */
    val thinkingBlocks: List<AiThinkingBlock> = emptyList(),
)

/** 流式 Agent 单轮增量事件。 */
sealed interface AiAgentStreamEvent {
    data class TextDelta(val text: String) : AiAgentStreamEvent
    data class ReasoningDelta(val text: String) : AiAgentStreamEvent
    data class ToolCallStarted(val index: Int, val name: String) : AiAgentStreamEvent
}

/** 分离正文与 `<think>...</think>` 思考文本（供推理模型展示折叠轨迹）。 */
internal fun splitThinkingAndContent(raw: String): Pair<String, String> {
    val thinkRegex = Regex("(?is)<think>(.*?)</think>")
    val thoughts = thinkRegex.findAll(raw).mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf(String::isNotEmpty) }
        .joinToString("\n\n")
    val cleaned = thinkRegex.replace(raw, "").trim()
    return cleaned to thoughts
}

/**
 * 跨协议的 Agent `tool_calls` 载荷构造与响应解析工具。
 *
 * 支持：
 * - OpenAI Responses API (`/responses`)：无状态 `input` 数组 + 扁平 `tools` + `function_call`/`function_call_output`
 * - OpenAI Chat Completions API (`/chat/completions`)：`messages` + `tools` + `tool_calls`/`role: "tool"`
 * - Gemini Native API (`:generateContent`)：`contents` + `functionDeclarations` + `functionCall`/`functionResponse`
 */
internal object AiAgentProtocol {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** 构造 OpenAI Responses API (`/responses`) 请求体（融合 reasoning.summary、previous_response_id、store 与流式）。 */
    fun buildOpenAiResponsesPayload(
        model: String,
        systemPrompt: String?,
        messages: List<AiAgentMessage>,
        tools: List<AiToolSpec>,
        temperature: Float,
        reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
        stream: Boolean = false,
        previousResponseId: String? = null,
        store: Boolean = false,
    ): JsonObject = buildJsonObject {
        put("model", model)
        if (stream) put("stream", true)
        if (store || !previousResponseId.isNullOrBlank()) {
            put("store", true)
        } else {
            put("store", false)
        }
        if (!previousResponseId.isNullOrBlank()) {
            put("previous_response_id", previousResponseId)
        }
        if (!AiConfigManager.isReasoningModel(model) && reasoningEffort.openAiWireValue == null) {
            put("temperature", temperature)
        }
        reasoningEffort.openAiWireValue?.let { effort ->
            put("reasoning", buildJsonObject {
                put("effort", effort)
                if (effort != "none") put("summary", "auto")
            })
        }
        if (!systemPrompt.isNullOrBlank()) {
            put("instructions", systemPrompt)
        }
        if (tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                for (tool in tools) {
                    add(buildJsonObject {
                        put("type", "function")
                        put("name", tool.name)
                        put("description", tool.description)
                        put("parameters", tool.parameters)
                    })
                }
            })
            put("tool_choice", "auto")
            put("parallel_tool_calls", true)
        }
        // 使用 previous_response_id 串联时，仅发送最后一轮新增的 tool output 或 user 消息
        val inputMessages = if (!previousResponseId.isNullOrBlank()) {
            listOfNotNull(messages.lastOrNull())
        } else {
            messages
        }
        put("input", buildJsonArray {
            for (msg in inputMessages) {
                when (msg) {
                    is AiAgentMessage.User -> add(buildJsonObject {
                        put("role", "user")
                        put("content", msg.text)
                    })
                    is AiAgentMessage.Assistant -> {
                        if (msg.text.isNotBlank()) {
                            add(buildJsonObject {
                                put("type", "message")
                                put("role", "assistant")
                                put("content", buildJsonArray {
                                    add(buildJsonObject {
                                        put("type", "output_text")
                                        put("text", msg.text)
                                    })
                                })
                            })
                        }
                        for (call in msg.toolCalls) {
                            add(buildJsonObject {
                                put("type", "function_call")
                                put("call_id", call.id)
                                put("name", call.name)
                                put("arguments", call.argumentsJson.ifBlank { "{}" })
                            })
                        }
                    }
                    is AiAgentMessage.Tool -> {
                        for (res in msg.results) {
                            add(buildJsonObject {
                                put("type", "function_call_output")
                                put("call_id", res.callId)
                                put("output", res.content)
                            })
                        }
                    }
                }
            }
        })
    }

    /** 解析 OpenAI Responses API 响应 JSON。 */
    fun parseOpenAiResponsesOutput(rawJson: String): AiAgentTurnResponse {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val textParts = ArrayList<String>()
        val toolCalls = ArrayList<AiToolCall>()

        val output = root["output"]?.jsonArray
        if (output != null) {
            var callSeq = 0
            for (element in output) {
                val item = element as? JsonObject ?: continue
                when (item["type"]?.jsonPrimitive?.contentOrNull) {
                    "function_call" -> {
                        val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        if (name.isEmpty()) continue
                        val callId = item["call_id"]?.jsonPrimitive?.contentOrNull?.trim()
                            ?.ifEmpty { null }
                            ?: item["id"]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
                            ?: "resp_call_${callSeq++}"
                        val args = when (val rawArgs = item["arguments"]) {
                            is JsonPrimitive -> rawArgs.contentOrNull.orEmpty().ifBlank { "{}" }
                            is JsonObject -> rawArgs.toString()
                            else -> "{}"
                        }
                        toolCalls += AiToolCall(id = callId, name = name, argumentsJson = args)
                    }
                    "message" -> {
                        val content = item["content"]
                        when (content) {
                            is JsonArray -> {
                                for (part in content) {
                                    val p = part as? JsonObject ?: continue
                                    val pType = p["type"]?.jsonPrimitive?.contentOrNull
                                    if (pType == "output_text" || pType == "text" || pType == null) {
                                        val txt = p["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                        if (txt.isNotEmpty()) textParts += txt
                                    }
                                }
                            }
                            is JsonPrimitive -> content.contentOrNull?.takeIf { it.isNotEmpty() }?.let { textParts += it }
                            else -> Unit
                        }
                    }
                }
            }
        }
        if (textParts.isEmpty()) {
            root["output_text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                textParts += it
            }
        }
        val (text, thinkText) = splitThinkingAndContent(textParts.joinToString("\n").trim())
        val apiReasoning = buildString {
            output?.forEach { element ->
                val item = element as? JsonObject ?: return@forEach
                if (item["type"]?.jsonPrimitive?.contentOrNull == "reasoning") {
                    item["summary"]?.jsonArray?.forEach { s ->
                        val st = (s as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                        if (!st.isNullOrBlank()) {
                            if (isNotEmpty()) append('\n')
                            append(st)
                        }
                    }
                }
            }
        }
        val combinedReasoning = listOf(apiReasoning, thinkText).filter { it.isNotBlank() }.joinToString("\n\n")
        val responseId = root["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val cachedTokens = root["usage"]?.jsonObject
            ?.get("input_tokens_details")?.jsonObject
            ?.get("cached_tokens")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        return AiAgentTurnResponse(
            text = text,
            toolCalls = toolCalls,
            protocol = AiAgentTurnProtocol.OPENAI_RESPONSES,
            rawResponse = rawJson,
            reasoningText = combinedReasoning,
            responseId = responseId,
            cachedInputTokens = cachedTokens,
        )
    }

    /** 构造 OpenAI Chat Completions API (`/chat/completions`) 带工具请求体。 */
    fun buildOpenAiChatToolsPayload(
        model: String,
        systemPrompt: String?,
        messages: List<AiAgentMessage>,
        tools: List<AiToolSpec>,
        temperature: Float,
        stream: Boolean = false,
        reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
    ): JsonObject = buildJsonObject {
        put("model", model)
        put("stream", stream)
        if (!AiConfigManager.isReasoningModel(model)) {
            put("temperature", temperature)
        }
        reasoningEffort.openAiWireValue?.let { effort ->
            put("reasoning_effort", effort)
        }
        if (tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                for (tool in tools) {
                    add(buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", tool.parameters)
                        })
                    })
                }
            })
            put("tool_choice", "auto")
        }
        put("messages", buildJsonArray {
            if (!systemPrompt.isNullOrBlank()) {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
            }
            for (msg in messages) {
                when (msg) {
                    is AiAgentMessage.User -> add(buildJsonObject {
                        put("role", "user")
                        put("content", msg.text)
                    })
                    is AiAgentMessage.Assistant -> add(buildJsonObject {
                        put("role", "assistant")
                        put("content", msg.text.ifBlank { "" })
                        if (msg.toolCalls.isNotEmpty()) {
                            put("tool_calls", buildJsonArray {
                                for (call in msg.toolCalls) {
                                    add(buildJsonObject {
                                        put("id", call.id)
                                        put("type", "function")
                                        put("function", buildJsonObject {
                                            put("name", call.name)
                                            put("arguments", call.argumentsJson.ifBlank { "{}" })
                                        })
                                    })
                                }
                            })
                        }
                    })
                    is AiAgentMessage.Tool -> {
                        for (res in msg.results) {
                            add(buildJsonObject {
                                put("role", "tool")
                                put("tool_call_id", res.callId)
                                put("content", res.content)
                            })
                        }
                    }
                }
            }
        })
    }

    /** 解析 OpenAI Chat Completions 响应 JSON（含 `tool_calls`）。 */
    fun parseOpenAiChatToolsOutput(rawJson: String): AiAgentTurnResponse {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val message = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject
        val contentText = when (val contentEl = message?.get("content")) {
            is JsonPrimitive -> contentEl.contentOrNull.orEmpty()
            is JsonArray -> contentEl.joinToString("") { part ->
                runCatching { part.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
            }
            else -> ""
        }
        val toolCalls = ArrayList<AiToolCall>()
        val rawCalls = message?.get("tool_calls")?.jsonArray
        if (rawCalls != null) {
            var seq = 0
            for (el in rawCalls) {
                val obj = el as? JsonObject ?: continue
                val fn = obj["function"]?.jsonObject ?: continue
                val name = fn["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) continue
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
                    ?: "chat_call_${seq++}"
                val args = when (val rawArgs = fn["arguments"]) {
                    is JsonPrimitive -> rawArgs.contentOrNull.orEmpty().ifBlank { "{}" }
                    is JsonObject -> rawArgs.toString()
                    else -> "{}"
                }
                toolCalls += AiToolCall(id = id, name = name, argumentsJson = args)
            }
        }
        val apiReasoning = message?.get("reasoning_content")?.jsonPrimitive?.contentOrNull.orEmpty()
            .ifBlank { message?.get("reasoning")?.jsonPrimitive?.contentOrNull.orEmpty() }
        val (cleanText, thinkText) = splitThinkingAndContent(contentText.trim())
        val combinedReasoning = listOf(apiReasoning, thinkText).filter { it.isNotBlank() }.joinToString("\n\n")
        val cachedTokens = root["usage"]?.jsonObject
            ?.get("prompt_tokens_details")?.jsonObject
            ?.get("cached_tokens")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        return AiAgentTurnResponse(
            text = cleanText,
            toolCalls = toolCalls,
            protocol = AiAgentTurnProtocol.OPENAI_CHAT,
            rawResponse = rawJson,
            reasoningText = combinedReasoning,
            cachedInputTokens = cachedTokens,
        )
    }

    /** 构造 Gemini 原生 `generateContent` 带工具请求体。 */
    fun buildGeminiNativeToolsPayload(
        model: String,
        systemPrompt: String?,
        messages: List<AiAgentMessage>,
        tools: List<AiToolSpec>,
        temperature: Float,
        reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
    ): JsonObject = buildJsonObject {
        if (!systemPrompt.isNullOrBlank()) {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", systemPrompt) })
                })
            })
        }
        if (tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                add(buildJsonObject {
                    put("functionDeclarations", buildJsonArray {
                        for (tool in tools) {
                            add(buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", sanitizeGeminiSchema(tool.parameters))
                            })
                        }
                    })
                })
            })
        }
        put("contents", buildJsonArray {
            for (msg in messages) {
                when (msg) {
                    is AiAgentMessage.User -> add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", msg.text) })
                        })
                    })
                    is AiAgentMessage.Assistant -> add(buildJsonObject {
                        put("role", "model")
                        put("parts", buildJsonArray {
                            if (msg.text.isNotBlank()) {
                                add(buildJsonObject { put("text", msg.text) })
                            }
                            for (call in msg.toolCalls) {
                                val parsedArgs = runCatching {
                                    json.parseToJsonElement(call.argumentsJson.ifBlank { "{}" }).jsonObject
                                }.getOrElse { buildJsonObject {} }
                                add(buildJsonObject {
                                    put("functionCall", buildJsonObject {
                                        put("name", call.name)
                                        put("args", parsedArgs)
                                    })
                                })
                            }
                        })
                    })
                    is AiAgentMessage.Tool -> add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            for (res in msg.results) {
                                val responseObj = runCatching {
                                    json.parseToJsonElement(res.content).jsonObject
                                }.getOrElse {
                                    buildJsonObject { put("result", res.content) }
                                }
                                add(buildJsonObject {
                                    put("functionResponse", buildJsonObject {
                                        put("name", res.name)
                                        put("response", responseObj)
                                    })
                                })
                            }
                        })
                    })
                }
            }
        })
        put("generationConfig", buildJsonObject {
            if (!AiConfigManager.isReasoningModel(model)) {
                put("temperature", temperature)
            }
            reasoningEffort.geminiThinkingBudget?.let { budget ->
                put("thinkingConfig", buildJsonObject {
                    put("thinkingBudget", budget)
                })
            }
        })
    }

    /** 解析 Gemini 原生 `generateContent` 响应 JSON（含 `functionCall`）。 */
    fun parseGeminiNativeToolsOutput(rawJson: String): AiAgentTurnResponse {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val parts = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray
        val textParts = ArrayList<String>()
        val toolCalls = ArrayList<AiToolCall>()
        if (parts != null) {
            var seq = 0
            for (part in parts) {
                val obj = part as? JsonObject ?: continue
                obj["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                    textParts += it
                }
                val fc = obj["functionCall"]?.jsonObject ?: continue
                val name = fc["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) continue
                val argsJson = fc["args"]?.toString() ?: "{}"
                toolCalls += AiToolCall(id = "gemini_call_${seq++}", name = name, argumentsJson = argsJson)
            }
        }
        return AiAgentTurnResponse(
            text = AiConfigManager.stripThinkingTags(textParts.joinToString("\n").trim()),
            toolCalls = toolCalls,
            protocol = AiAgentTurnProtocol.GEMINI_NATIVE,
            rawResponse = rawJson,
        )
    }

    /** 构造 Anthropic Messages API (`/v1/messages`) 带工具请求体（融合 Prompt Caching 与 Thinking signature 回传）。 */
    fun buildAnthropicMessagesPayload(
        model: String,
        systemPrompt: String?,
        messages: List<AiAgentMessage>,
        tools: List<AiToolSpec>,
        temperature: Float,
        maxTokens: Int = 4096,
        stream: Boolean = false,
        reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
        enablePromptCaching: Boolean = false,
    ): JsonObject = buildJsonObject {
        val thinkingBudget = reasoningEffort.anthropicBudgetTokens?.takeIf { it > 0 }
        val effectiveMaxTokens = if (thinkingBudget != null) {
            maxOf(maxTokens, thinkingBudget + 2048).coerceAtMost(64_000)
        } else {
            maxTokens.coerceAtLeast(1)
        }
        put("model", model)
        put("max_tokens", effectiveMaxTokens)
        if (stream) {
            put("stream", true)
        }
        if (thinkingBudget != null) {
            put("thinking", buildJsonObject {
                put("type", "enabled")
                put("budget_tokens", thinkingBudget)
            })
        } else if (!AiConfigManager.isReasoningModel(model)) {
            put("temperature", temperature)
        }
        if (!systemPrompt.isNullOrBlank()) {
            if (enablePromptCaching) {
                put("system", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", systemPrompt)
                        put("cache_control", buildJsonObject { put("type", "ephemeral") })
                    })
                })
            } else {
                put("system", systemPrompt)
            }
        }
        if (tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                tools.forEachIndexed { idx, tool ->
                    add(buildJsonObject {
                        put("name", tool.name)
                        put("description", tool.description)
                        put("input_schema", tool.parameters)
                        if (enablePromptCaching && idx == tools.lastIndex) {
                            put("cache_control", buildJsonObject { put("type", "ephemeral") })
                        }
                    })
                }
            })
        }
        // Anthropic 要求消息以 user/assistant 交替出现，且 tool_result 位于紧随 assistant tool_use 之后的 user 消息内。
        val normalized = ArrayList<Pair<String, MutableList<JsonObject>>>()
        fun appendRoleBlocks(role: String, blocks: List<JsonObject>) {
            if (blocks.isEmpty()) return
            val last = normalized.lastOrNull()
            if (last != null && last.first == role) {
                last.second.addAll(blocks)
            } else {
                normalized += role to blocks.toMutableList()
            }
        }
        for (msg in messages) {
            when (msg) {
                is AiAgentMessage.User -> appendRoleBlocks(
                    "user",
                    listOf(buildJsonObject {
                        put("type", "text")
                        put("text", msg.text)
                    }),
                )
                is AiAgentMessage.Assistant -> {
                    val blocks = ArrayList<JsonObject>()
                    for (tb in msg.thinkingBlocks) {
                        if (tb.signature.isNotBlank()) {
                            blocks += buildJsonObject {
                                put("type", "thinking")
                                put("thinking", tb.thinking)
                                put("signature", tb.signature)
                            }
                        }
                    }
                    if (msg.text.isNotBlank()) {
                        blocks += buildJsonObject {
                            put("type", "text")
                            put("text", msg.text)
                        }
                    }
                    for (call in msg.toolCalls) {
                        val parsedInput = runCatching {
                            json.parseToJsonElement(call.argumentsJson.ifBlank { "{}" }).jsonObject
                        }.getOrElse { buildJsonObject {} }
                        blocks += buildJsonObject {
                            put("type", "tool_use")
                            put("id", call.id)
                            put("name", call.name)
                            put("input", parsedInput)
                        }
                    }
                    appendRoleBlocks("assistant", blocks)
                }
                is AiAgentMessage.Tool -> {
                    val blocks = msg.results.map { res ->
                        buildJsonObject {
                            put("type", "tool_result")
                            put("tool_use_id", res.callId)
                            put("content", res.content)
                            if (res.isError) put("is_error", true)
                        }
                    }
                    appendRoleBlocks("user", blocks)
                }
            }
        }
        // 多轮对话中为倒数第二条 user 消息打 cache_control 断点，实现滚动上下文缓存
        if (enablePromptCaching && normalized.size >= 4) {
            val prevUserIdx = normalized.dropLast(1).indexOfLast { it.first == "user" }
            if (prevUserIdx >= 0) {
                val blocks = normalized[prevUserIdx].second
                val lastIdx = blocks.lastIndex
                if (lastIdx >= 0) {
                    val lastBlock = blocks[lastIdx]
                    blocks[lastIdx] = buildJsonObject {
                        lastBlock.forEach { (k, v) -> put(k, v) }
                        put("cache_control", buildJsonObject { put("type", "ephemeral") })
                    }
                }
            }
        }
        put("messages", buildJsonArray {
            for ((role, blocks) in normalized) {
                add(buildJsonObject {
                    put("role", role)
                    put("content", buildJsonArray { blocks.forEach { add(it) } })
                })
            }
        })
    }

    /** 解析 Anthropic Messages API 响应 JSON（支持 `text`、`thinking` 含 `signature`、`tool_use` 与缓存统计）。 */
    fun parseAnthropicMessagesOutput(rawJson: String): AiAgentTurnResponse {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val contentBlocks = root["content"]?.jsonArray
        val textParts = ArrayList<String>()
        val thinkingParts = ArrayList<String>()
        val thinkingBlocks = ArrayList<AiThinkingBlock>()
        val toolCalls = ArrayList<AiToolCall>()
        if (contentBlocks != null) {
            var seq = 0
            for (el in contentBlocks) {
                val block = el as? JsonObject ?: continue
                when (block["type"]?.jsonPrimitive?.contentOrNull) {
                    "text" -> block["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                        textParts += it
                    }
                    "thinking" -> {
                        val th = block["thinking"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val sig = block["signature"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (th.isNotEmpty()) thinkingParts += th
                        if (th.isNotEmpty() || sig.isNotEmpty()) {
                            thinkingBlocks += AiThinkingBlock(thinking = th, signature = sig)
                        }
                    }
                    "tool_use" -> {
                        val name = block["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        if (name.isEmpty()) continue
                        val id = block["id"]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { null }
                            ?: "claude_call_${seq++}"
                        val args = block["input"]?.toString() ?: "{}"
                        toolCalls += AiToolCall(id = id, name = name, argumentsJson = args)
                    }
                }
            }
        }
        val usageObj = root["usage"]?.jsonObject
        val cacheRead = usageObj?.get("cache_read_input_tokens")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        val cacheCreate = usageObj?.get("cache_creation_input_tokens")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        val (cleanText, thinkTagText) = splitThinkingAndContent(textParts.joinToString("\n").trim())
        val combinedReasoning = (thinkingParts + thinkTagText).filter { it.isNotBlank() }.joinToString("\n\n")
        return AiAgentTurnResponse(
            text = cleanText,
            toolCalls = toolCalls,
            protocol = AiAgentTurnProtocol.ANTHROPIC_MESSAGES,
            rawResponse = rawJson,
            reasoningText = combinedReasoning,
            cachedInputTokens = cacheRead,
            cacheCreationTokens = cacheCreate,
            thinkingBlocks = thinkingBlocks,
        )
    }

    /** Gemini Schema 不接受 `additionalProperties` 等字段，递归剔除以防 400。 */
    private fun sanitizeGeminiSchema(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> buildJsonObject {
            for ((k, v) in element) {
                if (k == "additionalProperties" || k == "\$schema") continue
                put(k, sanitizeGeminiSchema(v))
            }
        }
        is JsonArray -> buildJsonArray {
            for (item in element) add(sanitizeGeminiSchema(item))
        }
        else -> element
    }
}
