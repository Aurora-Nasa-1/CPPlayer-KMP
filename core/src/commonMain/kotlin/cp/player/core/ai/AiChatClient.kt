package cp.player.core.ai

import io.ktor.client.plugins.timeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.TimeSource

/**
 * 流式对话、非流式文本对话与多工具 Agent 通信实现（从 [AiConfigManager] 拆出）。
 */
internal suspend fun AiConfigManager.performStreamChat(
    prompt: String,
    systemPrompt: String?,
    onChunk: (String) -> Unit,
    config: AiConfig,
    debugFeature: String?,
    modelOverride: String?,
): Result<String> {
    val mark = TimeSource.Monotonic.markNow()
    val base = config.normalizedBaseUri()
    val isClaudeNative = config.isClaudeNative()
    val chatUrl = if (isClaudeNative) anthropicMessagesUrl(base) else "$base/chat/completions"
    val rawBodyForLog = StringBuilder()
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()

    val result = runCatching {
        require(config.hasValidCredentials()) { "请先在设置中填写 API Key" }
        guardBudget(config)

        val requestPayload = if (isClaudeNative) {
            buildAnthropicTextChatPayloadJson(
                model = effectiveModel,
                prompt = prompt,
                systemPrompt = systemPrompt,
                temperature = config.temperature,
                jsonMode = false,
                stream = config.streamEnabled,
                reasoningEffort = config.reasoningEffort,
            ).toString()
        } else {
            buildJsonObject {
                put("model", effectiveModel)
                put("stream", config.streamEnabled)
                if (!AiConfigManager.isReasoningModel(effectiveModel)) {
                    put("temperature", config.temperature)
                }
                config.reasoningEffort.openAiWireValue?.let { effort ->
                    put("reasoning_effort", effort)
                }
                put("messages", buildJsonArray {
                    if (!systemPrompt.isNullOrBlank()) {
                        add(buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                    }
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", prompt)
                    })
                })
            }.toString()
        }

        val fullResponse = StringBuilder()

        if (!config.streamEnabled) {
            val text = aiRetry {
                val response = httpClient.post(chatUrl) {
                    if (isClaudeNative) aiAnthropicAuth(config.apiKey) else aiAuth(config.apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(requestPayload)
                }
                val t = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    throw aiHttpError(response.status.value, t, response.headers["Retry-After"])
                }
                t
            }
            rawBodyForLog.append(text)
            val content = if (isClaudeNative) {
                extractAnthropicText(text)
            } else {
                val parsed = json.parseToJsonElement(text).jsonObject
                parsed["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("message")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            onChunk(content)
            recordUsage(debugFeature, text, arrayOf(prompt, systemPrompt, content))
            return@runCatching content
        }

        // 仅「建立连接 + 状态码检查」阶段重试；流一旦开始读取就不再重试，避免重复输出
        val response = aiRetry {
            val r = httpClient.post(chatUrl) {
                if (isClaudeNative) aiAnthropicAuth(config.apiKey) else aiAuth(config.apiKey)
                contentType(ContentType.Application.Json)
                setBody(requestPayload)
                timeout {
                    requestTimeoutMillis = 60000
                    socketTimeoutMillis = 30000
                }
            }
            if (!r.status.isSuccess()) {
                val errBody = runCatching { r.bodyAsText() }.getOrDefault("")
                rawBodyForLog.append(errBody)
                throw aiHttpError(r.status.value, errBody, r.headers["Retry-After"])
            }
            r
        }

        val channel = response.bodyAsChannel()
        while (!channel.isClosedForRead) {
            val line = channel.readUTF8Line() ?: break
            val trimmed = line.trim()
            if (trimmed.startsWith("data:")) {
                val dataPayload = trimmed.removePrefix("data:").trim()
                if (dataPayload == "[DONE]") break
                if (dataPayload.isNotEmpty()) {
                    runCatching {
                        val element = json.parseToJsonElement(dataPayload).jsonObject
                        val delta = if (isClaudeNative) {
                            when (element["type"]?.jsonPrimitive?.contentOrNull) {
                                "content_block_delta" -> element["delta"]?.jsonObject
                                    ?.takeIf { it["type"]?.jsonPrimitive?.contentOrNull == "text_delta" }
                                    ?.get("text")?.jsonPrimitive?.contentOrNull
                                else -> null
                            }
                        } else {
                            element["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                                ?.get("delta")?.jsonObject
                                ?.get("content")?.jsonPrimitive?.contentOrNull
                        }
                        if (!delta.isNullOrEmpty()) {
                            fullResponse.append(delta)
                            onChunk(delta)
                        }
                    }
                }
            }
        }

        rawBodyForLog.clear()
        rawBodyForLog.append(fullResponse)
        recordUsage(debugFeature, null, arrayOf(prompt, systemPrompt, fullResponse.toString()))
        fullResponse.toString()
    }

    if (debugFeature != null) {
        val elapsed = mark.elapsedNow().inWholeMilliseconds
        val promptLog = buildString {
            if (!systemPrompt.isNullOrBlank()) {
                appendLine("[System]")
                appendLine(systemPrompt)
            }
            appendLine("[User]")
            append(prompt)
        }
        val rawOut = result.getOrNull() ?: rawBodyForLog.toString().ifBlank { result.exceptionOrNull()?.message.orEmpty() }
        AiDebugLog.record(
            feature = debugFeature,
            model = effectiveModel,
            endpoint = "POST $chatUrl",
            requestMeta = "stream=${config.streamEnabled}, temp=${config.temperature}",
            promptPreview = promptLog,
            rawResponse = rawOut,
            success = result.isSuccess,
            elapsedMs = elapsed,
            statusSummary = if (result.isSuccess) {
                "返回 ${rawOut.length} 字符"
            } else {
                result.exceptionOrNull()?.message ?: "请求失败"
            },
        )
    }
    return result
}

internal fun buildOpenAiTextChatPayloadJson(
    model: String,
    prompt: String,
    systemPrompt: String?,
    temperature: Float,
    jsonMode: Boolean,
    jsonSchema: JsonObject? = null,
    schemaName: String = "response",
    useJsonObjectFallback: Boolean = false,
    reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
): JsonObject = buildJsonObject {
    put("model", model)
    put("stream", false)
    if (!AiConfigManager.isReasoningModel(model)) {
        put("temperature", temperature)
    }
    reasoningEffort.openAiWireValue?.let { effort ->
        put("reasoning_effort", effort)
    }
    if (jsonMode) {
        if (jsonSchema != null && !useJsonObjectFallback) {
            put("response_format", buildJsonObject {
                put("type", "json_schema")
                put("json_schema", buildJsonObject {
                    put("name", schemaName)
                    put("strict", true)
                    put("schema", jsonSchema)
                })
            })
        } else {
            put("response_format", buildJsonObject {
                put("type", "json_object")
            })
        }
    }
    put("messages", buildJsonArray {
        if (!systemPrompt.isNullOrBlank()) {
            add(buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            })
        }
        add(buildJsonObject {
            put("role", "user")
            put("content", prompt)
        })
    })
}

internal fun buildAnthropicTextChatPayloadJson(
    model: String,
    prompt: String,
    systemPrompt: String?,
    temperature: Float,
    jsonMode: Boolean,
    stream: Boolean = false,
    maxTokens: Int = 4096,
    reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
): JsonObject = buildJsonObject {
    val thinkingBudget = reasoningEffort.anthropicBudgetTokens?.takeIf { it > 0 }
    val effectiveMaxTokens = if (thinkingBudget != null) {
        maxOf(maxTokens, thinkingBudget + 2048).coerceAtMost(64_000)
    } else {
        maxTokens.coerceAtLeast(1)
    }
    put("model", model)
    put("max_tokens", effectiveMaxTokens)
    put("stream", stream)
    if (thinkingBudget != null) {
        put("thinking", buildJsonObject {
            put("type", "enabled")
            put("budget_tokens", thinkingBudget)
        })
    } else if (!AiConfigManager.isReasoningModel(model)) {
        put("temperature", temperature)
    }
    val effectiveSystem = buildString {
        if (!systemPrompt.isNullOrBlank()) append(systemPrompt.trim())
        if (jsonMode) {
            if (isNotEmpty()) append("\n\n")
            append("请仅输出合法的 JSON 对象或数组，不要包含 Markdown 代码块或任何额外解释文字。")
        }
    }
    if (effectiveSystem.isNotBlank()) {
        put("system", effectiveSystem)
    }
    put("messages", buildJsonArray {
        add(buildJsonObject {
            put("role", "user")
            put("content", prompt)
        })
    })
}

internal fun buildGeminiNativeTextChatPayloadJson(
    prompt: String,
    systemPrompt: String?,
    temperature: Float,
    jsonMode: Boolean,
    jsonSchema: JsonObject? = null,
    model: String = "",
    reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
): JsonObject = buildJsonObject {
    if (!systemPrompt.isNullOrBlank()) {
        put("systemInstruction", buildJsonObject {
            put("parts", buildJsonArray {
                add(buildJsonObject { put("text", systemPrompt) })
            })
        })
    }
    put("contents", buildJsonArray {
        add(buildJsonObject {
            put("role", "user")
            put("parts", buildJsonArray {
                add(buildJsonObject { put("text", prompt) })
            })
        })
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
        if (jsonMode) {
            put("responseMimeType", "application/json")
            if (jsonSchema != null) {
                put("responseSchema", jsonSchema)
            }
        }
    })
}

internal suspend fun AiConfigManager.performRequestAgentTurn(
    systemPrompt: String?,
    messages: List<AiAgentMessage>,
    tools: List<AiToolSpec>,
    modelOverride: String?,
    temperatureOverride: Float?,
    timeoutMs: Long,
    debugFeature: String?,
    config: AiConfig,
    previousResponseId: String? = null,
): Result<AiAgentTurnResponse> {
    val mark = TimeSource.Monotonic.markNow()
    val base = config.normalizedBaseUri()
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
    val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
    val isClaudeNative = config.isClaudeNative()
    val isGeminiNative = config.isGeminiNative()
    var usedEndpoint = ""

    val result = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        guardBudget(config)

        if (isClaudeNative) {
            usedEndpoint = anthropicMessagesUrl(base)
            val useThinking = (config.reasoningEffort.anthropicBudgetTokens ?: 0) > 0
            val betaFeatures = buildList {
                if (useThinking && tools.isNotEmpty()) add("interleaved-thinking-2025-05-14")
            }
            suspend fun postAnthropic(withCaching: Boolean, withThinking: Boolean): Pair<HttpStatusCode, String> {
                val payload = AiAgentProtocol.buildAnthropicMessagesPayload(
                    model = effectiveModel,
                    systemPrompt = systemPrompt,
                    messages = messages,
                    tools = tools,
                    temperature = temperature,
                    reasoningEffort = if (withThinking) config.reasoningEffort else AiReasoningEffort.AUTO,
                    enablePromptCaching = withCaching,
                ).toString()
                val response = httpClient.post(usedEndpoint) {
                    aiAnthropicAuth(config.apiKey, betaFeatures = if (withThinking) betaFeatures else emptyList())
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 12_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
                return response.status to response.bodyAsText()
            }
            val bodyText = aiRetry {
                var (status, t) = postAnthropic(withCaching = config.promptCachingEnabled, withThinking = useThinking)
                if (!status.isSuccess() && (status == HttpStatusCode.BadRequest || status == HttpStatusCode.UnprocessableEntity) && (config.promptCachingEnabled || useThinking)) {
                    val retry = postAnthropic(withCaching = false, withThinking = false)
                    status = retry.first
                    t = retry.second
                }
                if (!status.isSuccess()) {
                    throw aiHttpError(status.value, t)
                }
                t
            }
            val parsed = AiAgentProtocol.parseAnthropicMessagesOutput(bodyText)
            recordUsage(debugFeature, bodyText, arrayOf(systemPrompt, parsed.text))
            parsed
        } else if (isGeminiNative) {
            usedEndpoint = "$base/models/$effectiveModel:generateContent"
            val payload = AiAgentProtocol.buildGeminiNativeToolsPayload(
                model = effectiveModel,
                systemPrompt = systemPrompt,
                messages = messages,
                tools = tools,
                temperature = temperature,
                reasoningEffort = config.reasoningEffort,
            ).toString()
            val bodyText = aiRetry {
                val response = httpClient.post(usedEndpoint) {
                    aiAuth(config.apiKey, gemini = true)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 12_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
                val t = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    throw aiHttpError(response.status.value, t, response.headers["Retry-After"])
                }
                t
            }
            val parsed = AiAgentProtocol.parseGeminiNativeToolsOutput(bodyText)
            recordUsage(debugFeature, bodyText, arrayOf(systemPrompt, parsed.text))
            parsed
        } else {
            suspend fun postResponses(): Pair<HttpStatusCode, String> {
                val url = "$base/responses"
                usedEndpoint = url
                val payload = AiAgentProtocol.buildOpenAiResponsesPayload(
                    model = effectiveModel,
                    systemPrompt = systemPrompt,
                    messages = messages,
                    tools = tools,
                    temperature = temperature,
                    reasoningEffort = config.reasoningEffort,
                    previousResponseId = if (config.openAiResponsesChainingEnabled) previousResponseId else null,
                    store = config.openAiResponsesChainingEnabled,
                ).toString()
                val response = httpClient.post(url) {
                    if (config.apiKey.isNotBlank()) aiAuth(config.apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 12_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
                return response.status to response.bodyAsText()
            }

            suspend fun postChatTools(includeReasoning: Boolean = true): Pair<HttpStatusCode, String> {
                val url = "$base/chat/completions"
                usedEndpoint = url
                val payload = AiAgentProtocol.buildOpenAiChatToolsPayload(
                    model = effectiveModel,
                    systemPrompt = systemPrompt,
                    messages = messages,
                    tools = tools,
                    temperature = temperature,
                    reasoningEffort = if (includeReasoning) config.reasoningEffort else AiReasoningEffort.AUTO,
                ).toString()
                val response = httpClient.post(url) {
                    if (config.apiKey.isNotBlank()) aiAuth(config.apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 12_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
                return response.status to response.bodyAsText()
            }

            val parsed = aiRetry {
                if (config.openAiResponsesApiEnabled) {
                    val (respStatus, respBody) = postResponses()
                    if (respStatus.isSuccess()) {
                        return@aiRetry AiAgentProtocol.parseOpenAiResponsesOutput(respBody)
                    }
                    val canFallbackToChat = respStatus == HttpStatusCode.NotFound ||
                        respStatus == HttpStatusCode.MethodNotAllowed ||
                        respStatus == HttpStatusCode.BadRequest ||
                        respStatus == HttpStatusCode.UnprocessableEntity ||
                        respStatus == HttpStatusCode.NotImplemented
                    if (!canFallbackToChat) {
                        throw aiHttpError(respStatus.value, respBody)
                    }
                }
                var (chatStatus, chatBody) = postChatTools(includeReasoning = true)
                if (config.reasoningEffort != AiReasoningEffort.AUTO &&
                    (chatStatus == HttpStatusCode.BadRequest || chatStatus == HttpStatusCode.UnprocessableEntity)
                ) {
                    val retry = postChatTools(includeReasoning = false)
                    chatStatus = retry.first
                    chatBody = retry.second
                }
                if (!chatStatus.isSuccess()) {
                    throw aiHttpError(chatStatus.value, chatBody)
                }
                AiAgentProtocol.parseOpenAiChatToolsOutput(chatBody)
            }
            recordUsage(debugFeature, parsed.rawResponse, arrayOf(systemPrompt, parsed.text))
            parsed
        }
    }

    if (debugFeature != null) {
        val elapsed = mark.elapsedNow().inWholeMilliseconds
        val turn = result.getOrNull()
        val summary = if (turn != null) {
            "${turn.protocol.label} · 工具=${turn.toolCalls.size} · 文本=${turn.text.length} 字符"
        } else {
            result.exceptionOrNull()?.message ?: "请求失败"
        }
        AiDebugLog.record(
            feature = debugFeature,
            model = effectiveModel,
            endpoint = "POST $usedEndpoint",
            requestMeta = "agent=true, tools=${tools.size}, messages=${messages.size}",
            promptPreview = systemPrompt.orEmpty().take(400),
            rawResponse = turn?.let { "calls=${it.toolCalls.map { c -> c.name }}\n${it.text}" }
                ?: result.exceptionOrNull()?.message.orEmpty(),
            success = result.isSuccess,
            elapsedMs = elapsed,
            statusSummary = summary,
        )
    }
    result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
    return result
}

internal suspend fun AiConfigManager.performStreamAgentTurn(
    systemPrompt: String?,
    messages: List<AiAgentMessage>,
    tools: List<AiToolSpec>,
    modelOverride: String?,
    temperatureOverride: Float?,
    timeoutMs: Long,
    debugFeature: String?,
    config: AiConfig,
    onEvent: (AiAgentStreamEvent) -> Unit,
    previousResponseId: String? = null,
): Result<AiAgentTurnResponse> {
    if (!config.streamEnabled) {
        return performRequestAgentTurn(
            systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config, previousResponseId,
        ).onSuccess { turn ->
            if (turn.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(turn.reasoningText))
            if (turn.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(turn.text))
        }
    }

    val mark = TimeSource.Monotonic.markNow()
    val base = config.normalizedBaseUri()
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
    val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
    val isClaudeNative = config.isClaudeNative()
    val isGeminiNative = config.isGeminiNative()

    if (isGeminiNative) {
        return performRequestAgentTurn(
            systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config,
        ).onSuccess { turn ->
            if (turn.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(turn.reasoningText))
            if (turn.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(turn.text))
        }
    }

    if (!isClaudeNative && config.openAiResponsesApiEnabled) {
        return performStreamOpenAiResponsesAgentTurn(
            systemPrompt, messages, tools, effectiveModel, temperature, timeoutMs, debugFeature, config, onEvent, previousResponseId,
        )
    }

    if (isClaudeNative) {
        return performStreamAnthropicAgentTurn(
            systemPrompt, messages, tools, effectiveModel, temperature, timeoutMs, debugFeature, config, onEvent,
        )
    }

    val chatUrl = "$base/chat/completions"
    val streamResult = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        guardBudget(config)

        val payload = AiAgentProtocol.buildOpenAiChatToolsPayload(
            model = effectiveModel,
            systemPrompt = systemPrompt,
            messages = messages,
            tools = tools,
            temperature = temperature,
            stream = true,
            reasoningEffort = config.reasoningEffort,
        ).toString()

        val response = aiRetry {
            val r = httpClient.post(chatUrl) {
                if (config.apiKey.isNotBlank()) aiAuth(config.apiKey)
                contentType(ContentType.Application.Json)
                setBody(payload)
                timeout {
                    requestTimeoutMillis = timeoutMs
                    connectTimeoutMillis = 12_000
                    socketTimeoutMillis = timeoutMs
                }
            }
            if (!r.status.isSuccess()) {
                val errBody = runCatching { r.bodyAsText() }.getOrDefault("")
                throw aiHttpError(r.status.value, errBody, r.headers["Retry-After"])
            }
            r
        }

        val textBuf = StringBuilder()
        val reasoningBuf = StringBuilder()
        val callIds = LinkedHashMap<Int, String>()
        val callNames = LinkedHashMap<Int, String>()
        val callArgs = LinkedHashMap<Int, StringBuilder>()
        val announcedCalls = HashSet<Int>()
        var lastUsageBody: String? = null
        var rawFallback = StringBuilder()
        var sawSseData = false

        val channel = response.bodyAsChannel()
        while (!channel.isClosedForRead) {
            val line = channel.readUTF8Line() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (!trimmed.startsWith("data:")) {
                if (!sawSseData && rawFallback.length < 200_000) rawFallback.append(line)
                continue
            }
            sawSseData = true
            val dataPayload = trimmed.removePrefix("data:").trim()
            if (dataPayload == "[DONE]") break
            if (dataPayload.isEmpty()) continue
            runCatching {
                val element = json.parseToJsonElement(dataPayload).jsonObject
                if (element["usage"] is JsonObject) lastUsageBody = dataPayload
                val delta = element["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("delta")?.jsonObject ?: return@runCatching
                val reasoningDelta = delta["reasoning_content"]?.jsonPrimitive?.contentOrNull
                    ?: delta["reasoning"]?.jsonPrimitive?.contentOrNull
                if (!reasoningDelta.isNullOrEmpty()) {
                    reasoningBuf.append(reasoningDelta)
                    onEvent(AiAgentStreamEvent.ReasoningDelta(reasoningDelta))
                }
                val contentDelta = delta["content"]?.jsonPrimitive?.contentOrNull
                if (!contentDelta.isNullOrEmpty()) {
                    textBuf.append(contentDelta)
                    onEvent(AiAgentStreamEvent.TextDelta(contentDelta))
                }
                val toolCallDeltas = delta["tool_calls"]?.jsonArray
                if (toolCallDeltas != null) {
                    for (tcEl in toolCallDeltas) {
                        val tc = tcEl as? JsonObject ?: continue
                        val idx = tc["index"]?.jsonPrimitive?.intOrNull ?: 0
                        tc["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                            callIds[idx] = it
                        }
                        val fn = tc["function"] as? JsonObject
                        val namePart = fn?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (namePart.isNotEmpty()) {
                            callNames[idx] = (callNames[idx].orEmpty()) + namePart
                            if (announcedCalls.add(idx)) {
                                onEvent(AiAgentStreamEvent.ToolCallStarted(idx, callNames[idx].orEmpty()))
                            }
                        }
                        val argsPart = fn?.get("arguments")?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (argsPart.isNotEmpty()) {
                            callArgs.getOrPut(idx) { StringBuilder() }.append(argsPart)
                        }
                    }
                }
            }
        }

        val parsed = if (!sawSseData && rawFallback.isNotEmpty()) {
            // 某些代理忽略 stream=true 直接返回完整 JSON
            AiAgentProtocol.parseOpenAiChatToolsOutput(rawFallback.toString()).also {
                if (it.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(it.reasoningText))
                if (it.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(it.text))
            }
        } else {
            val sortedIndices = (callIds.keys + callNames.keys + callArgs.keys).distinct().sorted()
            val toolCalls = sortedIndices.mapNotNull { idx ->
                val name = callNames[idx]?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val id = callIds[idx]?.trim()?.ifEmpty { null } ?: "stream_call_$idx"
                val args = callArgs[idx]?.toString()?.ifBlank { "{}" } ?: "{}"
                AiToolCall(id = id, name = name, argumentsJson = args)
            }
            val (cleanText, thinkText) = splitThinkingAndContent(textBuf.toString().trim())
            val combinedReasoning = listOf(reasoningBuf.toString().trim(), thinkText)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
            AiAgentTurnResponse(
                text = cleanText,
                toolCalls = toolCalls,
                protocol = AiAgentTurnProtocol.OPENAI_CHAT,
                rawResponse = lastUsageBody.orEmpty(),
                reasoningText = combinedReasoning,
            )
        }
        recordUsage(debugFeature, lastUsageBody, arrayOf(systemPrompt, parsed.text, parsed.reasoningText))
        parsed
    }

    streamResult.exceptionOrNull()?.let { if (it is CancellationException) throw it }

    val finalResult = if (streamResult.isFailure && !streamResult.exceptionOrNull().let { it is AiException && it.kind == AiErrorKind.QUOTA }) {
        // 仅在端点不支持流式工具调用时回退到非流式；若明确超预算则直接报错
        performRequestAgentTurn(
            systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config,
        ).onSuccess { turn ->
            if (turn.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(turn.reasoningText))
            if (turn.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(turn.text))
        }
    } else {
        streamResult
    }

    if (debugFeature != null) {
        val elapsed = mark.elapsedNow().inWholeMilliseconds
        val turn = finalResult.getOrNull()
        AiDebugLog.record(
            feature = debugFeature,
            model = effectiveModel,
            endpoint = "POST $chatUrl (stream)",
            requestMeta = "stream=true, tools=${tools.size}, messages=${messages.size}",
            promptPreview = systemPrompt.orEmpty().take(400),
            rawResponse = turn?.let { "calls=${it.toolCalls.map { c -> c.name }}\n${it.text}" }
                ?: finalResult.exceptionOrNull()?.message.orEmpty(),
            success = finalResult.isSuccess,
            elapsedMs = elapsed,
            statusSummary = if (turn != null) {
                "${turn.protocol.label} · 工具=${turn.toolCalls.size} · 文本=${turn.text.length} 字符"
            } else {
                finalResult.exceptionOrNull()?.message ?: "请求失败"
            },
        )
    }
    return finalResult
}

internal suspend fun AiConfigManager.performRequestTextChat(
    prompt: String,
    systemPrompt: String?,
    modelOverride: String?,
    temperatureOverride: Float?,
    jsonMode: Boolean,
    jsonSchema: JsonObject?,
    schemaName: String,
    timeoutMs: Long,
    debugFeature: String?,
    config: AiConfig,
): Result<String> {
    val mark = TimeSource.Monotonic.markNow()
    val base = config.normalizedBaseUri()
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
    val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
    val isClaudeNative = config.isClaudeNative()
    val isGeminiNative = config.isGeminiNative()
    val endpointUrl = when {
        isClaudeNative -> anthropicMessagesUrl(base)
        isGeminiNative -> "$base/models/$effectiveModel:generateContent"
        else -> "$base/chat/completions"
    }
    val rawBodyForLog = StringBuilder()

    val result = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        guardBudget(config)

        if (isClaudeNative) {
            val payload = buildAnthropicTextChatPayloadJson(
                model = effectiveModel,
                prompt = prompt,
                systemPrompt = systemPrompt,
                temperature = temperature,
                jsonMode = jsonMode,
                stream = false,
                reasoningEffort = config.reasoningEffort,
            ).toString()
            val bodyText = aiRetry {
                val response = httpClient.post(endpointUrl) {
                    aiAnthropicAuth(config.apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 15_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
                val t = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    throw aiHttpError(response.status.value, t, response.headers["Retry-After"])
                }
                t
            }
            rawBodyForLog.append(bodyText)
            val content = AiConfigManager.stripThinkingTags(extractAnthropicText(bodyText))
            recordUsage(debugFeature, bodyText, arrayOf(prompt, systemPrompt, content))
            rawBodyForLog.clear()
            rawBodyForLog.append(content)
            content
        } else if (isGeminiNative) {
            val url = endpointUrl
            suspend fun postGemini(schema: JsonObject?): HttpResponse {
                val payload = buildGeminiNativeTextChatPayloadJson(
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    temperature = temperature,
                    jsonMode = jsonMode,
                    jsonSchema = schema,
                    model = effectiveModel,
                    reasoningEffort = config.reasoningEffort,
                ).toString()
                return httpClient.post(url) {
                    aiAuth(config.apiKey, gemini = true)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 15_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
            }
            val bodyText = aiRetry {
                var response = postGemini(schema = if (jsonMode) jsonSchema else null)
                var t = response.bodyAsText()
                if (jsonMode && jsonSchema != null &&
                    (response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.UnprocessableEntity)
                ) {
                    response = postGemini(schema = null)
                    t = response.bodyAsText()
                }
                if (!response.status.isSuccess()) {
                    throw aiHttpError(response.status.value, t, response.headers["Retry-After"])
                }
                t
            }
            rawBodyForLog.append(bodyText)
            val content = AiConfigManager.stripThinkingTags(extractGeminiNativeText(bodyText))
            recordUsage(debugFeature, bodyText, arrayOf(prompt, systemPrompt, content))
            rawBodyForLog.clear()
            rawBodyForLog.append(content)
            content
        } else {
            suspend fun postOpenAi(
                useJsonMode: Boolean,
                useSchema: Boolean,
                includeReasoning: Boolean = true,
            ): HttpResponse {
                val payload = buildOpenAiTextChatPayloadJson(
                    model = effectiveModel,
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    temperature = temperature,
                    jsonMode = useJsonMode,
                    jsonSchema = if (useSchema) jsonSchema else null,
                    schemaName = schemaName,
                    useJsonObjectFallback = !useSchema,
                    reasoningEffort = if (includeReasoning) config.reasoningEffort else AiReasoningEffort.AUTO,
                ).toString()
                return httpClient.post(endpointUrl) {
                    if (config.apiKey.isNotBlank()) {
                        aiAuth(config.apiKey)
                    }
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 15_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
            }

            val bodyText = aiRetry {
                var response = postOpenAi(useJsonMode = jsonMode, useSchema = jsonSchema != null)
                var text = response.bodyAsText()
                fun isFormatError() =
                    response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.UnprocessableEntity
                if (jsonMode && jsonSchema != null && isFormatError()) {
                    response = postOpenAi(useJsonMode = true, useSchema = false)
                    text = response.bodyAsText()
                }
                if (jsonMode && isFormatError()) {
                    response = postOpenAi(useJsonMode = false, useSchema = false)
                    text = response.bodyAsText()
                }
                if (config.reasoningEffort != AiReasoningEffort.AUTO && isFormatError()) {
                    response = postOpenAi(useJsonMode = false, useSchema = false, includeReasoning = false)
                    text = response.bodyAsText()
                }
                if (!response.status.isSuccess()) {
                    throw aiHttpError(response.status.value, text, response.headers["Retry-After"])
                }
                text
            }
            rawBodyForLog.append(bodyText)
            val content = AiConfigManager.stripThinkingTags(extractOpenAiChatText(bodyText))
            recordUsage(debugFeature, bodyText, arrayOf(prompt, systemPrompt, content))
            rawBodyForLog.clear()
            rawBodyForLog.append(content)
            content
        }
    }

    if (debugFeature != null) {
        val elapsed = mark.elapsedNow().inWholeMilliseconds
        val promptLog = buildString {
            if (!systemPrompt.isNullOrBlank()) {
                appendLine("[System]")
                appendLine(systemPrompt)
            }
            appendLine("[User]")
            append(prompt)
        }
        val rawOut = result.getOrNull() ?: rawBodyForLog.toString().ifBlank { result.exceptionOrNull()?.message.orEmpty() }
        AiDebugLog.record(
            feature = debugFeature,
            model = effectiveModel,
            endpoint = "POST $endpointUrl",
            requestMeta = "stream=false, temp=$temperature, json=$jsonMode",
            promptPreview = promptLog,
            rawResponse = rawOut,
            success = result.isSuccess,
            elapsedMs = elapsed,
            statusSummary = if (result.isSuccess) {
                "返回 ${rawOut.length} 字符"
            } else {
                result.exceptionOrNull()?.message ?: "请求失败"
            },
        )
    }
    result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
    return result
}

internal fun isNativeGeminiUrl(provider: AiProviderType, normalizedBaseUri: String): Boolean {
    val clean = normalizedBaseUri.trim().trimEnd('/').lowercase()
    if (clean.endsWith("/openai")) return false
    return provider == AiProviderType.GEMINI ||
        clean.contains("generativelanguage.googleapis.com")
}

internal fun AiConfigManager.extractOpenAiChatText(rawJson: String): String {
    val parsed = json.parseToJsonElement(rawJson).jsonObject
    val contentElement = parsed["choices"]?.jsonArray?.firstOrNull()?.jsonObject
        ?.get("message")?.jsonObject
        ?.get("content")
    return when {
        contentElement == null -> ""
        contentElement is JsonPrimitive -> contentElement.contentOrNull.orEmpty()
        contentElement is JsonArray -> contentElement.joinToString("") { part ->
            runCatching { part.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
        }
        else -> ""
    }
}

internal fun AiConfigManager.extractAnthropicText(rawJson: String): String {
    val parsed = json.parseToJsonElement(rawJson).jsonObject
    val blocks = parsed["content"]?.jsonArray ?: return ""
    return blocks.joinToString("") { el ->
        val obj = el as? JsonObject ?: return@joinToString ""
        if (obj["type"]?.jsonPrimitive?.contentOrNull == "text") {
            obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        } else {
            ""
        }
    }
}

private suspend fun AiConfigManager.performStreamOpenAiResponsesAgentTurn(
    systemPrompt: String?,
    messages: List<AiAgentMessage>,
    tools: List<AiToolSpec>,
    effectiveModel: String,
    temperature: Float,
    timeoutMs: Long,
    debugFeature: String?,
    config: AiConfig,
    onEvent: (AiAgentStreamEvent) -> Unit,
    previousResponseId: String? = null,
): Result<AiAgentTurnResponse> {
    val mark = TimeSource.Monotonic.markNow()
    val url = "${config.normalizedBaseUri()}/responses"

    val streamResult = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        guardBudget(config)

        val payload = AiAgentProtocol.buildOpenAiResponsesPayload(
            model = effectiveModel,
            systemPrompt = systemPrompt,
            messages = messages,
            tools = tools,
            temperature = temperature,
            reasoningEffort = config.reasoningEffort,
            stream = true,
            previousResponseId = if (config.openAiResponsesChainingEnabled) previousResponseId else null,
            store = config.openAiResponsesChainingEnabled,
        ).toString()

        val response = aiRetry {
            val r = httpClient.post(url) {
                if (config.apiKey.isNotBlank()) aiAuth(config.apiKey)
                contentType(ContentType.Application.Json)
                setBody(payload)
                timeout {
                    requestTimeoutMillis = timeoutMs
                    connectTimeoutMillis = 12_000
                    socketTimeoutMillis = timeoutMs
                }
            }
            if (!r.status.isSuccess()) {
                val errBody = runCatching { r.bodyAsText() }.getOrDefault("")
                throw aiHttpError(r.status.value, errBody, r.headers["Retry-After"])
            }
            r
        }

        val textBuf = StringBuilder()
        val reasoningBuf = StringBuilder()
        val callIds = LinkedHashMap<String, String>()
        val callNames = LinkedHashMap<String, String>()
        val callArgs = LinkedHashMap<String, StringBuilder>()
        val itemOrder = ArrayList<String>()
        var responseId: String? = null
        var cachedTokens = 0
        var lastUsageBody: String? = null
        var completedTurn: AiAgentTurnResponse? = null
        val rawFallback = StringBuilder()
        var sawSseData = false

        val channel = response.bodyAsChannel()
        while (!channel.isClosedForRead) {
            val line = channel.readUTF8Line() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("event:")) continue
            if (!trimmed.startsWith("data:")) {
                if (!sawSseData && rawFallback.length < 200_000) rawFallback.append(line)
                continue
            }
            sawSseData = true
            val dataPayload = trimmed.removePrefix("data:").trim()
            if (dataPayload == "[DONE]" || dataPayload.isEmpty()) continue
            runCatching {
                val el = json.parseToJsonElement(dataPayload).jsonObject
                when (el["type"]?.jsonPrimitive?.contentOrNull) {
                    "response.created" -> {
                        el["response"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                            responseId = it
                        }
                    }
                    "response.output_text.delta" -> {
                        val delta = el["delta"]?.jsonPrimitive?.contentOrNull
                        if (!delta.isNullOrEmpty()) {
                            textBuf.append(delta)
                            onEvent(AiAgentStreamEvent.TextDelta(delta))
                        }
                    }
                    "response.reasoning_summary_text.delta" -> {
                        val delta = el["delta"]?.jsonPrimitive?.contentOrNull
                        if (!delta.isNullOrEmpty()) {
                            reasoningBuf.append(delta)
                            onEvent(AiAgentStreamEvent.ReasoningDelta(delta))
                        }
                    }
                    "response.output_item.added" -> {
                        val item = el["item"] as? JsonObject ?: return@runCatching
                        if (item["type"]?.jsonPrimitive?.contentOrNull == "function_call") {
                            val itemId = item["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                .ifBlank { "idx_${el["output_index"]?.jsonPrimitive?.intOrNull ?: itemOrder.size}" }
                            val callId = item["call_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { itemId }
                            val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            if (itemId !in itemOrder) itemOrder += itemId
                            callIds[itemId] = callId
                            if (name.isNotEmpty()) {
                                callNames[itemId] = name
                                onEvent(AiAgentStreamEvent.ToolCallStarted(itemOrder.indexOf(itemId), name))
                            }
                            callArgs.getOrPut(itemId) { StringBuilder() }
                        }
                    }
                    "response.function_call_arguments.delta" -> {
                        val itemId = el["item_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val delta = el["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (itemId.isNotEmpty() && delta.isNotEmpty()) {
                            if (itemId !in itemOrder) itemOrder += itemId
                            callArgs.getOrPut(itemId) { StringBuilder() }.append(delta)
                        }
                    }
                    "response.completed" -> {
                        val respObj = el["response"] as? JsonObject
                        if (respObj != null) {
                            lastUsageBody = respObj.toString()
                            respObj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { responseId = it }
                            cachedTokens = respObj["usage"]?.jsonObject
                                ?.get("input_tokens_details")?.jsonObject
                                ?.get("cached_tokens")?.jsonPrimitive?.intOrNull ?: cachedTokens
                            completedTurn = AiAgentProtocol.parseOpenAiResponsesOutput(respObj.toString())
                        }
                    }
                }
            }
        }

        val parsed = if (!sawSseData && rawFallback.isNotEmpty()) {
            AiAgentProtocol.parseOpenAiResponsesOutput(rawFallback.toString()).also {
                if (it.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(it.reasoningText))
                if (it.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(it.text))
            }
        } else {
            val callsFromStream = itemOrder.mapIndexedNotNull { idx, itemId ->
                val name = callNames[itemId]?.trim().orEmpty()
                if (name.isEmpty()) return@mapIndexedNotNull null
                val cid = callIds[itemId]?.ifBlank { null } ?: "resp_call_$idx"
                val args = callArgs[itemId]?.toString()?.ifBlank { "{}" } ?: "{}"
                AiToolCall(id = cid, name = name, argumentsJson = args)
            }
            val finalCalls = if (callsFromStream.isNotEmpty()) callsFromStream else completedTurn?.toolCalls.orEmpty()
            val (cleanText, thinkText) = splitThinkingAndContent(
                textBuf.toString().ifBlank { completedTurn?.text.orEmpty() }.trim(),
            )
            val combinedReasoning = listOf(
                reasoningBuf.toString().ifBlank { completedTurn?.reasoningText.orEmpty() }.trim(),
                thinkText,
            ).filter { it.isNotBlank() }.joinToString("\n\n")
            AiAgentTurnResponse(
                text = cleanText,
                toolCalls = finalCalls,
                protocol = AiAgentTurnProtocol.OPENAI_RESPONSES,
                rawResponse = lastUsageBody.orEmpty(),
                reasoningText = combinedReasoning,
                responseId = responseId ?: completedTurn?.responseId,
                cachedInputTokens = if (cachedTokens > 0) cachedTokens else (completedTurn?.cachedInputTokens ?: 0),
            )
        }
        recordUsage(debugFeature, lastUsageBody, arrayOf(systemPrompt, parsed.text, parsed.reasoningText))
        parsed
    }

    streamResult.exceptionOrNull()?.let { if (it is CancellationException) throw it }

    val finalResult = if (streamResult.isFailure && !streamResult.exceptionOrNull().let { it is AiException && it.kind == AiErrorKind.QUOTA }) {
        performRequestAgentTurn(
            systemPrompt, messages, tools, effectiveModel, temperature, timeoutMs, debugFeature, config, previousResponseId,
        ).onSuccess { turn ->
            if (turn.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(turn.reasoningText))
            if (turn.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(turn.text))
        }
    } else {
        streamResult
    }

    if (debugFeature != null) {
        val elapsed = mark.elapsedNow().inWholeMilliseconds
        val turn = finalResult.getOrNull()
        AiDebugLog.record(
            feature = debugFeature,
            model = effectiveModel,
            endpoint = "POST $url (stream)",
            requestMeta = "stream=true, tools=${tools.size}, messages=${messages.size}, prev=${previousResponseId != null}",
            promptPreview = systemPrompt.orEmpty().take(400),
            rawResponse = turn?.let { "id=${it.responseId} cached=${it.cachedInputTokens} calls=${it.toolCalls.map { c -> c.name }}\n${it.text}" }
                ?: finalResult.exceptionOrNull()?.message.orEmpty(),
            success = finalResult.isSuccess,
            elapsedMs = elapsed,
            statusSummary = if (turn != null) {
                "${turn.protocol.label} · 工具=${turn.toolCalls.size} · 文本=${turn.text.length} 字符" +
                    if (turn.cachedInputTokens > 0) " · 缓存=${turn.cachedInputTokens}" else ""
            } else {
                finalResult.exceptionOrNull()?.message ?: "请求失败"
            },
        )
    }
    return finalResult
}

private suspend fun AiConfigManager.performStreamAnthropicAgentTurn(
    systemPrompt: String?,
    messages: List<AiAgentMessage>,
    tools: List<AiToolSpec>,
    effectiveModel: String,
    temperature: Float,
    timeoutMs: Long,
    debugFeature: String?,
    config: AiConfig,
    onEvent: (AiAgentStreamEvent) -> Unit,
): Result<AiAgentTurnResponse> {
    val mark = TimeSource.Monotonic.markNow()
    val url = anthropicMessagesUrl(config.normalizedBaseUri())

    val streamResult = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        guardBudget(config)

        val useThinking = (config.reasoningEffort.anthropicBudgetTokens ?: 0) > 0
        val betaFeatures = buildList {
            if (useThinking && tools.isNotEmpty()) add("interleaved-thinking-2025-05-14")
        }
        val payload = AiAgentProtocol.buildAnthropicMessagesPayload(
            model = effectiveModel,
            systemPrompt = systemPrompt,
            messages = messages,
            tools = tools,
            temperature = temperature,
            stream = true,
            reasoningEffort = config.reasoningEffort,
            enablePromptCaching = config.promptCachingEnabled,
        ).toString()

        val response = aiRetry {
            val r = httpClient.post(url) {
                aiAnthropicAuth(config.apiKey, betaFeatures = betaFeatures)
                contentType(ContentType.Application.Json)
                setBody(payload)
                timeout {
                    requestTimeoutMillis = timeoutMs
                    connectTimeoutMillis = 12_000
                    socketTimeoutMillis = timeoutMs
                }
            }
            if (!r.status.isSuccess()) {
                val errBody = runCatching { r.bodyAsText() }.getOrDefault("")
                throw aiHttpError(r.status.value, errBody, r.headers["Retry-After"])
            }
            r
        }

        val textBuf = StringBuilder()
        val reasoningBuf = StringBuilder()
        val thinkingTextByIdx = LinkedHashMap<Int, StringBuilder>()
        val thinkingSigByIdx = LinkedHashMap<Int, StringBuilder>()
        val callIds = LinkedHashMap<Int, String>()
        val callNames = LinkedHashMap<Int, String>()
        val callArgs = LinkedHashMap<Int, StringBuilder>()
        var lastUsageBody: String? = null
        var anthropicInputTokens = 0
        var anthropicOutputTokens = 0
        var cacheReadTokens = 0
        var cacheCreateTokens = 0
        var streamStopped = false
        val rawFallback = StringBuilder()
        var sawSseData = false

        val channel = response.bodyAsChannel()
        while (!channel.isClosedForRead && !streamStopped) {
            val line = channel.readUTF8Line() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("event:")) continue
            if (!trimmed.startsWith("data:")) {
                if (!sawSseData && rawFallback.length < 200_000) rawFallback.append(line)
                continue
            }
            sawSseData = true
            val dataPayload = trimmed.removePrefix("data:").trim()
            if (dataPayload.isEmpty()) continue
            runCatching {
                val element = json.parseToJsonElement(dataPayload).jsonObject
                when (element["type"]?.jsonPrimitive?.contentOrNull) {
                    "message_start" -> {
                        val u = element["message"]?.jsonObject?.get("usage")?.jsonObject
                        if (u != null) {
                            cacheReadTokens = u["cache_read_input_tokens"]?.jsonPrimitive?.intOrNull ?: 0
                            cacheCreateTokens = u["cache_creation_input_tokens"]?.jsonPrimitive?.intOrNull ?: 0
                            anthropicInputTokens = (u["input_tokens"]?.jsonPrimitive?.intOrNull ?: 0) +
                                cacheReadTokens + cacheCreateTokens
                            lastUsageBody = dataPayload
                        }
                    }
                    "message_delta" -> {
                        val u = element["usage"]?.jsonObject
                        if (u != null) {
                            u["output_tokens"]?.jsonPrimitive?.intOrNull?.let { anthropicOutputTokens = it }
                            lastUsageBody = dataPayload
                        }
                    }
                    "content_block_start" -> {
                        val idx = element["index"]?.jsonPrimitive?.intOrNull ?: 0
                        val block = element["content_block"] as? JsonObject
                        when (block?.get("type")?.jsonPrimitive?.contentOrNull) {
                            "tool_use" -> {
                                val id = block["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                                    .ifEmpty { "claude_call_$idx" }
                                val name = block["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                                if (name.isNotEmpty()) {
                                    callIds[idx] = id
                                    callNames[idx] = name
                                    callArgs.getOrPut(idx) { StringBuilder() }
                                    onEvent(AiAgentStreamEvent.ToolCallStarted(idx, name))
                                }
                            }
                            "thinking" -> {
                                thinkingTextByIdx.getOrPut(idx) { StringBuilder() }
                                thinkingSigByIdx.getOrPut(idx) { StringBuilder() }
                            }
                        }
                    }
                    "content_block_delta" -> {
                        val idx = element["index"]?.jsonPrimitive?.intOrNull ?: 0
                        val delta = element["delta"] as? JsonObject ?: return@runCatching
                        when (delta["type"]?.jsonPrimitive?.contentOrNull) {
                            "text_delta" -> {
                                val t = delta["text"]?.jsonPrimitive?.contentOrNull
                                if (!t.isNullOrEmpty()) {
                                    textBuf.append(t)
                                    onEvent(AiAgentStreamEvent.TextDelta(t))
                                }
                            }
                            "thinking_delta" -> {
                                val th = delta["thinking"]?.jsonPrimitive?.contentOrNull
                                if (!th.isNullOrEmpty()) {
                                    reasoningBuf.append(th)
                                    thinkingTextByIdx.getOrPut(idx) { StringBuilder() }.append(th)
                                    onEvent(AiAgentStreamEvent.ReasoningDelta(th))
                                }
                            }
                            "signature_delta" -> {
                                val sig = delta["signature"]?.jsonPrimitive?.contentOrNull
                                if (!sig.isNullOrEmpty()) {
                                    thinkingSigByIdx.getOrPut(idx) { StringBuilder() }.append(sig)
                                }
                            }
                            "input_json_delta" -> {
                                val part = delta["partial_json"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                if (part.isNotEmpty()) {
                                    callArgs.getOrPut(idx) { StringBuilder() }.append(part)
                                }
                            }
                        }
                    }
                    "message_stop" -> streamStopped = true
                }
            }
        }

        val parsed = if (!sawSseData && rawFallback.isNotEmpty()) {
            AiAgentProtocol.parseAnthropicMessagesOutput(rawFallback.toString()).also {
                if (it.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(it.reasoningText))
                if (it.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(it.text))
            }
        } else {
            val sortedIndices = (callIds.keys + callNames.keys + callArgs.keys).distinct().sorted()
            val toolCalls = sortedIndices.mapNotNull { idx ->
                val name = callNames[idx]?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val id = callIds[idx]?.trim()?.ifEmpty { null } ?: "claude_call_$idx"
                val args = callArgs[idx]?.toString()?.ifBlank { "{}" } ?: "{}"
                AiToolCall(id = id, name = name, argumentsJson = args)
            }
            val thinkingBlocks = (thinkingTextByIdx.keys + thinkingSigByIdx.keys).distinct().sorted().mapNotNull { idx ->
                val th = thinkingTextByIdx[idx]?.toString().orEmpty()
                val sig = thinkingSigByIdx[idx]?.toString().orEmpty()
                if (th.isEmpty() && sig.isEmpty()) null else AiThinkingBlock(thinking = th, signature = sig)
            }
            val (cleanText, thinkText) = splitThinkingAndContent(textBuf.toString().trim())
            val combinedReasoning = listOf(reasoningBuf.toString().trim(), thinkText)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
            AiAgentTurnResponse(
                text = cleanText,
                toolCalls = toolCalls,
                protocol = AiAgentTurnProtocol.ANTHROPIC_MESSAGES,
                rawResponse = lastUsageBody.orEmpty(),
                reasoningText = combinedReasoning,
                cachedInputTokens = cacheReadTokens,
                cacheCreationTokens = cacheCreateTokens,
                thinkingBlocks = thinkingBlocks,
            )
        }
        val combinedUsageTokens = (anthropicInputTokens + anthropicOutputTokens).toLong()
        if (combinedUsageTokens > 0L) {
            usage.record(debugFeature ?: "其他", combinedUsageTokens, exact = true)
        } else {
            recordUsage(debugFeature, lastUsageBody, arrayOf(systemPrompt, parsed.text, parsed.reasoningText))
        }
        parsed
    }

    streamResult.exceptionOrNull()?.let { if (it is CancellationException) throw it }

    val finalResult = if (streamResult.isFailure && !streamResult.exceptionOrNull().let { it is AiException && it.kind == AiErrorKind.QUOTA }) {
        performRequestAgentTurn(
            systemPrompt, messages, tools, effectiveModel, temperature, timeoutMs, debugFeature, config,
        ).onSuccess { turn ->
            if (turn.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(turn.reasoningText))
            if (turn.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(turn.text))
        }
    } else {
        streamResult
    }

    if (debugFeature != null) {
        val elapsed = mark.elapsedNow().inWholeMilliseconds
        val turn = finalResult.getOrNull()
        AiDebugLog.record(
            feature = debugFeature,
            model = effectiveModel,
            endpoint = "POST $url (stream)",
            requestMeta = "stream=true, tools=${tools.size}, messages=${messages.size}",
            promptPreview = systemPrompt.orEmpty().take(400),
            rawResponse = turn?.let { "calls=${it.toolCalls.map { c -> c.name }}\n${it.text}" }
                ?: finalResult.exceptionOrNull()?.message.orEmpty(),
            success = finalResult.isSuccess,
            elapsedMs = elapsed,
            statusSummary = if (turn != null) {
                "${turn.protocol.label} · 工具=${turn.toolCalls.size} · 文本=${turn.text.length} 字符"
            } else {
                finalResult.exceptionOrNull()?.message ?: "请求失败"
            },
        )
    }
    return finalResult
}

internal fun AiConfigManager.extractGeminiNativeText(rawJson: String): String {
    val parsed = json.parseToJsonElement(rawJson).jsonObject
    val parts = parsed["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
        ?.get("content")?.jsonObject
        ?.get("parts")?.jsonArray ?: return ""
    return parts.joinToString("") { part ->
        runCatching { part.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
    }
}
