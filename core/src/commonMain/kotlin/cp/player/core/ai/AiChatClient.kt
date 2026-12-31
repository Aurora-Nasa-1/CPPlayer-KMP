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
    val chatUrl = "$base/chat/completions"
    val rawBodyForLog = StringBuilder()
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()

    val result = runCatching {
        require(config.hasValidCredentials()) { "请先在设置中填写 API Key" }
        guardBudget(config)

        val requestPayload = buildJsonObject {
            put("model", effectiveModel)
            put("stream", config.streamEnabled)
            if (!AiConfigManager.isReasoningModel(effectiveModel)) {
                put("temperature", config.temperature)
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

        val fullResponse = StringBuilder()

        if (!config.streamEnabled) {
            val text = aiRetry {
                val response = httpClient.post(chatUrl) {
                    aiAuth(config.apiKey)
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
            val parsed = json.parseToJsonElement(text).jsonObject
            val content = parsed["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            onChunk(content)
            recordUsage(debugFeature, text, arrayOf(prompt, systemPrompt, content))
            return@runCatching content
        }

        // 仅「建立连接 + 状态码检查」阶段重试；流一旦开始读取就不再重试，避免重复输出
        val response = aiRetry {
            val r = httpClient.post(chatUrl) {
                aiAuth(config.apiKey)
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
                        val delta = element["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                            ?.get("delta")?.jsonObject
                            ?.get("content")?.jsonPrimitive?.contentOrNull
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
): JsonObject = buildJsonObject {
    put("model", model)
    put("stream", false)
    if (!AiConfigManager.isReasoningModel(model)) {
        put("temperature", temperature)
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

internal fun buildGeminiNativeTextChatPayloadJson(
    prompt: String,
    systemPrompt: String?,
    temperature: Float,
    jsonMode: Boolean,
    jsonSchema: JsonObject? = null,
    model: String = "",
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
): Result<AiAgentTurnResponse> {
    val mark = TimeSource.Monotonic.markNow()
    val base = config.normalizedBaseUri()
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
    val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
    val isGeminiNative = isNativeGeminiEndpoint(config.provider, base)
    var usedEndpoint = ""

    val result = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        guardBudget(config)

        if (isGeminiNative) {
            usedEndpoint = "$base/models/$effectiveModel:generateContent"
            val payload = AiAgentProtocol.buildGeminiNativeToolsPayload(
                model = effectiveModel,
                systemPrompt = systemPrompt,
                messages = messages,
                tools = tools,
                temperature = temperature,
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

            suspend fun postChatTools(): Pair<HttpStatusCode, String> {
                val url = "$base/chat/completions"
                usedEndpoint = url
                val payload = AiAgentProtocol.buildOpenAiChatToolsPayload(
                    model = effectiveModel,
                    systemPrompt = systemPrompt,
                    messages = messages,
                    tools = tools,
                    temperature = temperature,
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
                val (chatStatus, chatBody) = postChatTools()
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
): Result<AiAgentTurnResponse> {
    if (!config.streamEnabled) {
        return performRequestAgentTurn(
            systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config,
        ).onSuccess { turn ->
            if (turn.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(turn.reasoningText))
            if (turn.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(turn.text))
        }
    }

    val mark = TimeSource.Monotonic.markNow()
    val base = config.normalizedBaseUri()
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
    val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
    val isGeminiNative = isNativeGeminiEndpoint(config.provider, base)

    // Gemini 原生或启用 Responses API 时，优先复用经过验证的稳定非流式协议并把结果推流给 UI；
    // OpenAI Chat Completions 走真 SSE 逐字流式 + 增量 tool_calls 聚合。
    if (isGeminiNative) {
        return performRequestAgentTurn(
            systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config,
        ).onSuccess { turn ->
            if (turn.reasoningText.isNotBlank()) onEvent(AiAgentStreamEvent.ReasoningDelta(turn.reasoningText))
            if (turn.text.isNotBlank()) onEvent(AiAgentStreamEvent.TextDelta(turn.text))
        }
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
    val isGeminiNative = isNativeGeminiEndpoint(config.provider, base)
    val endpointUrl = if (isGeminiNative) {
        "$base/models/$effectiveModel:generateContent"
    } else {
        "$base/chat/completions"
    }
    val rawBodyForLog = StringBuilder()

    val result = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        guardBudget(config)

        if (isGeminiNative) {
            val url = endpointUrl
            suspend fun postGemini(schema: JsonObject?): HttpResponse {
                val payload = buildGeminiNativeTextChatPayloadJson(
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    temperature = temperature,
                    jsonMode = jsonMode,
                    jsonSchema = schema,
                    model = effectiveModel,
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
            suspend fun postOpenAi(useJsonMode: Boolean, useSchema: Boolean): HttpResponse {
                val payload = buildOpenAiTextChatPayloadJson(
                    model = effectiveModel,
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    temperature = temperature,
                    jsonMode = useJsonMode,
                    jsonSchema = if (useSchema) jsonSchema else null,
                    schemaName = schemaName,
                    useJsonObjectFallback = !useSchema,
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

internal fun AiConfigManager.extractGeminiNativeText(rawJson: String): String {
    val parsed = json.parseToJsonElement(rawJson).jsonObject
    val parts = parsed["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
        ?.get("content")?.jsonObject
        ?.get("parts")?.jsonArray ?: return ""
    return parts.joinToString("") { part ->
        runCatching { part.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
    }
}
