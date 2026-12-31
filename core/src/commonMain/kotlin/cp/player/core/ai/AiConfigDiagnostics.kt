package cp.player.core.ai

import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.TimeSource

/**
 * AI 连通性测试、模型列表探测、向量化接口与生成测试实现（从 [AiConfigManager] 拆出）。
 */
internal suspend fun AiConfigManager.performTestConnection(config: AiConfig): Result<Long> = runCatching {
    val timeSource = TimeSource.Monotonic
    val base = config.normalizedBaseUri()
    val mark = timeSource.markNow()

    val isClaudeNative = config.isClaudeNative()

    // 优先探测 /models 端点（OpenAI 与 Anthropic Messages API 均支持 GET /v1/models）
    val modelsUrl = if (isClaudeNative) anthropicModelsUrl(base) else "$base/models"
    val response = runCatching {
        httpClient.get(modelsUrl) {
            if (isClaudeNative) {
                aiAnthropicAuth(config.apiKey)
            } else if (config.apiKey.isNotBlank()) {
                aiAuth(config.apiKey)
            }
            timeout {
                requestTimeoutMillis = 8000
                connectTimeoutMillis = 5000
            }
        }
    }.getOrNull()

    if (response != null && (response.status.isSuccess() || response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden)) {
        val latency = mark.elapsedNow().inWholeMilliseconds
        if (response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden) {
            throw IllegalStateException("认证失败 (HTTP ${response.status.value}): 请检查 API Key 是否正确")
        }
        return@runCatching latency
    }

    // 备用探测：发送最简消息探针
    val chatUrl = if (isClaudeNative) anthropicMessagesUrl(base) else "$base/chat/completions"
    val probeBody = buildJsonObject {
        put("model", config.model.trim())
        put("messages", buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", "ping")
            })
        })
        put("max_tokens", 1)
    }.toString()

    val chatResponse = httpClient.post(chatUrl) {
        if (isClaudeNative) {
            aiAnthropicAuth(config.apiKey)
        } else if (config.apiKey.isNotBlank()) {
            aiAuth(config.apiKey)
        }
        contentType(ContentType.Application.Json)
        setBody(probeBody)
        timeout {
            requestTimeoutMillis = 10000
            connectTimeoutMillis = 6000
        }
    }

    val latency = mark.elapsedNow().inWholeMilliseconds
    if (chatResponse.status.isSuccess()) {
        val body = runCatching { chatResponse.bodyAsText() }.getOrDefault("")
        AiDebugLog.record(
            feature = "连接测试",
            model = config.model.trim(),
            endpoint = "POST $chatUrl",
            requestMeta = "probe",
            promptPreview = "ping",
            rawResponse = body,
            success = true,
            elapsedMs = latency,
            statusSummary = "HTTP ${chatResponse.status.value} · ${latency}ms",
        )
        latency
    } else if (chatResponse.status == HttpStatusCode.Unauthorized || chatResponse.status == HttpStatusCode.Forbidden) {
        val body = runCatching { chatResponse.bodyAsText() }.getOrDefault("")
        AiDebugLog.record(
            feature = "连接测试",
            model = config.model.trim(),
            endpoint = "POST $chatUrl",
            rawResponse = body,
            success = false,
            elapsedMs = latency,
            statusSummary = "认证失败 HTTP ${chatResponse.status.value}",
        )
        throw IllegalStateException("认证失败 (HTTP ${chatResponse.status.value}): API Key 无效或配额超限")
    } else {
        val body = runCatching { chatResponse.bodyAsText() }.getOrDefault("")
        AiDebugLog.record(
            feature = "连接测试",
            model = config.model.trim(),
            endpoint = "POST $chatUrl",
            rawResponse = body,
            success = false,
            elapsedMs = latency,
            statusSummary = "HTTP ${chatResponse.status.value}",
        )
        throw IllegalStateException("端点响应异常 (HTTP ${chatResponse.status.value}): ${body.take(120)}")
    }
}

internal suspend fun AiConfigManager.performFetchAvailableModels(config: AiConfig): Result<List<String>> = runCatching {
    val base = config.normalizedBaseUri()
    val isClaudeNative = config.isClaudeNative()
    val fetchedModels = mutableListOf<String>()

    // 1. 尝试标准 /models 端点（OpenAI 与 Anthropic 均返回 data[].id）
    runCatching {
        val modelsUrl = if (isClaudeNative) anthropicModelsUrl(base) else "$base/models"
        val response = httpClient.get(modelsUrl) {
            if (isClaudeNative) {
                aiAnthropicAuth(config.apiKey)
            } else if (config.apiKey.isNotBlank()) {
                aiAuth(config.apiKey)
            }
            timeout {
                requestTimeoutMillis = 10000
                connectTimeoutMillis = 5000
            }
        }
        if (response.status.isSuccess()) {
            val text = response.bodyAsText()
            val parsed = json.parseToJsonElement(text).jsonObject
            val dataArray = parsed["data"]?.jsonArray
            if (dataArray != null) {
                for (item in dataArray) {
                    val obj = item.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull
                        ?: obj["name"]?.jsonPrimitive?.contentOrNull
                    if (!id.isNullOrBlank()) {
                        fetchedModels.add(id.trim())
                    }
                }
            }
        }
    }

    // 2. 如果是 Ollama 且常规获取为空，尝试专用 /api/tags
    if (fetchedModels.isEmpty() && config.provider == AiProviderType.OLLAMA) {
        runCatching {
            val host = if (base.endsWith("/v1")) base.removeSuffix("/v1") else base
            val tagsUrl = "$host/api/tags"
            val response = httpClient.get(tagsUrl) {
                timeout {
                    requestTimeoutMillis = 6000
                    connectTimeoutMillis = 4000
                }
            }
            if (response.status.isSuccess()) {
                val parsed = json.parseToJsonElement(response.bodyAsText()).jsonObject
                val modelsArray = parsed["models"]?.jsonArray
                if (modelsArray != null) {
                    for (item in modelsArray) {
                        val name = item.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                        if (!name.isNullOrBlank()) {
                            fetchedModels.add(name.trim())
                        }
                    }
                }
            }
        }
    }

    // 3. 去重与模型排序
    val distinctList = fetchedModels.distinct()
    if (distinctList.isNotEmpty()) {
        return@runCatching distinctList
    }

    // 4. 若在线获取未果或无返回，回退到当前服务商的内置预设模型列表
    config.provider.presetModels
}

internal suspend fun AiConfigManager.performEmbedTexts(
    texts: List<String>,
    config: AiConfig,
): Result<List<List<Float>>> = runCatching {
    require(texts.isNotEmpty()) { "没有需要向量化的文本" }
    require(config.hasEmbeddingConfig()) { "请先在 AI 设置中配置向量化模型与接口" }
    guardBudget(config)
    val model = config.effectiveEmbeddingModel()
    val dims = config.effectiveEmbeddingDimensions()
    val base = config.effectiveEmbeddingBaseUri()
    val key = config.effectiveEmbeddingApiKey()
    val url = "$base/embeddings"
    val startedAt = TimeSource.Monotonic.markNow()
    val all = ArrayList<List<Float>>(texts.size)
    for (batch in texts.chunked(AiConfigManager.EMBEDDING_BATCH_SIZE)) {
        suspend fun postEmbeddings(includeDimensions: Boolean): HttpResponse {
            val payload = buildJsonObject {
                put("model", model)
                put("input", buildJsonArray { batch.forEach { add(JsonPrimitive(it)) } })
                if (includeDimensions && dims > 0) {
                    put("dimensions", dims)
                }
            }.toString()
            return httpClient.post(url) {
                aiAuth(key)
                contentType(ContentType.Application.Json)
                setBody(payload)
                timeout {
                    requestTimeoutMillis = 30_000
                    connectTimeoutMillis = 8_000
                    socketTimeoutMillis = 30_000
                }
            }
        }

        val body = aiRetry {
            var response = postEmbeddings(includeDimensions = dims > 0)
            var text = response.bodyAsText()
            if (dims > 0 && (response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.UnprocessableEntity)) {
                response = postEmbeddings(includeDimensions = false)
                text = response.bodyAsText()
            }
            if (!response.status.isSuccess()) {
                throw aiHttpError(response.status.value, text, response.headers["Retry-After"])
            }
            text
        }
        val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray
            ?: throw IllegalStateException("向量化响应缺少 data 字段")
        val ordered = data.mapIndexed { fallbackIndex, element ->
            val obj = element.jsonObject
            val index = obj["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: fallbackIndex
            val vector = obj["embedding"]?.jsonArray
                ?.map { it.jsonPrimitive.float }
                ?: throw IllegalStateException("向量化响应缺少 embedding 字段")
            index to vector
        }.sortedBy { it.first }
        require(ordered.size == batch.size) {
            "向量化响应数量不匹配：期望 ${batch.size}，实际 ${ordered.size}"
        }
        all += ordered.map { it.second }
    }
    usage.record("向量化", AiUsageTracker.estimateTokens(*texts.toTypedArray()), false)
    val elapsed = startedAt.elapsedNow().inWholeMilliseconds
    AiDebugLog.record(
        feature = "向量化",
        model = model,
        endpoint = "POST $url",
        requestMeta = "texts=${texts.size}",
        rawResponse = "dim=${all.firstOrNull()?.size ?: 0}",
        success = true,
        elapsedMs = elapsed,
        statusSummary = "向量化 ${texts.size} 条 · ${elapsed}ms",
    )
    all
}

internal suspend fun AiConfigManager.performRunGenerationTest(
    prompt: String,
    config: AiConfig,
    onChunk: (String) -> Unit,
): Result<GenerationTestResult> = runCatching {
    val timeSource = TimeSource.Monotonic
    val startTime = timeSource.markNow()
    var firstTokenTime: Long? = null

    // 在线真实请求测试
    val fullContent = StringBuilder()
    val chatResult = streamChat(
        prompt = prompt,
        systemPrompt = "你是一名资深的音乐声学工程师与乐理评论家，回答严谨精准，不包含表情符号。",
        onChunk = { chunk ->
            if (firstTokenTime == null && chunk.isNotBlank()) {
                firstTokenTime = startTime.elapsedNow().inWholeMilliseconds
            }
            fullContent.append(chunk)
            onChunk(chunk)
        },
        config = config,
        debugFeature = "生成测试",
    )

    val totalTime = startTime.elapsedNow().inWholeMilliseconds
    if (chatResult.isSuccess) {
        GenerationTestResult(
            success = true,
            content = fullContent.toString().ifEmpty { chatResult.getOrDefault("") },
            model = config.model,
            firstTokenLatencyMs = firstTokenTime ?: totalTime,
            totalLatencyMs = totalTime,
        )
    } else {
        val ex = chatResult.exceptionOrNull()
        throw (ex ?: IllegalStateException("生成测试未产生有效响应"))
    }
}
