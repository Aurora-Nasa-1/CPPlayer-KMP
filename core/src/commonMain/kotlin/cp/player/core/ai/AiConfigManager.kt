package cp.player.core.ai

import cp.player.core.util.SettingsStorage
import cp.player.core.util.createHttpClient
import cp.player.core.util.defaultSettingsStorage
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
 * AI 服务与多功能能力的中心化配置与通信管理器。
 */
class AiConfigManager(
    private val storage: SettingsStorage = defaultSettingsStorage(SETTINGS_NAMESPACE),
    private val httpClient: HttpClient = createHttpClient(),
) {
    companion object {
        const val SETTINGS_NAMESPACE = "cp_ai_settings"
        private const val EMBEDDING_BATCH_SIZE = 32

        private const val KEY_ENABLED = "ai_enabled"
        private const val KEY_PROVIDER = "ai_provider"
        private const val KEY_BASE_URI = "ai_base_uri"
        private const val KEY_API_KEY = "ai_api_key"
        private const val KEY_MODEL = "ai_model"
        private const val KEY_TEMPERATURE = "ai_temperature"
        private const val KEY_STREAM = "ai_stream_enabled"
        private const val KEY_EXPRESSIVE_MOTION = "ai_expressive_motion"
        private const val KEY_HAPTIC = "ai_haptic_feedback"
        private const val KEY_OFFLINE_SIMULATION = "ai_offline_simulation"
        private const val KEY_KARAOKE_ALIGNMENT_ENABLED = "ai_karaoke_alignment_enabled"
        private const val KEY_KARAOKE_ALIGNMENT_MODEL = "ai_karaoke_alignment_model"
        private const val KEY_KARAOKE_ALIGNMENT_SKIP_EXISTING = "ai_karaoke_alignment_skip_existing"
        private const val KEY_A2UI_ENABLED = "ai_a2ui_enabled"
        private const val KEY_AI_SEARCH_ENABLED = "ai_search_enabled"
        private const val KEY_EMBEDDING_BASE_URI = "ai_embedding_base_uri"
        private const val KEY_EMBEDDING_API_KEY = "ai_embedding_api_key"
        private const val KEY_EMBEDDING_MODEL = "ai_embedding_model"
        private const val KEY_AI_SEARCH_MODEL = "ai_search_model"
        private const val KEY_LYRICS_TRANSLATION_ENABLED = "ai_lyrics_translation_enabled"
        private const val KEY_LYRICS_TRANSLATION_MODEL = "ai_lyrics_translation_model"
        private const val KEY_LYRICS_TRANSLATION_TARGET_LANG = "ai_lyrics_translation_target_lang"
        private const val KEY_LYRICS_TRANSLATION_AUTO = "ai_lyrics_translation_auto"
        private const val KEY_LYRICS_TRANSLATION_SKIP_EXISTING = "ai_lyrics_translation_skip_existing"
        private const val KEY_DEBUG_LOGGING = "ai_debug_logging"
        private const val KEY_QUEUE_CONTINUE_ENABLED = "ai_queue_continue_enabled"
        private const val KEY_QUEUE_CONTINUE_MODEL = "ai_queue_continue_model"
        private const val KEY_QUEUE_CONTINUE_AUTO = "ai_queue_continue_auto"

        val instance: AiConfigManager by lazy { AiConfigManager() }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val _configFlow = MutableStateFlow(loadConfig().also {
        AiDebugLog.consoleLoggingEnabled = it.debugLogging
    })
    val configFlow: StateFlow<AiConfig> = _configFlow.asStateFlow()

    val currentConfig: AiConfig get() = _configFlow.value

    /**
     * 从本地持久化存储加载配置。
     */
    private fun loadConfig(): AiConfig {
        val providerStr = storage.getString(KEY_PROVIDER)
        val provider = runCatching {
            if (providerStr != null) AiProviderType.valueOf(providerStr) else AiProviderType.CUSTOM
        }.getOrDefault(AiProviderType.CUSTOM)

        fun getBool(key: String, def: Boolean): Boolean =
            storage.getString(key)?.toBooleanStrictOrNull() ?: def

        return AiConfig(
            enabled = getBool(KEY_ENABLED, true),
            provider = provider,
            baseUri = storage.getString(KEY_BASE_URI) ?: provider.defaultBaseUri,
            apiKey = storage.getString(KEY_API_KEY).orEmpty(),
            model = storage.getString(KEY_MODEL) ?: provider.defaultModel,
            temperature = storage.getString(KEY_TEMPERATURE)?.toFloatOrNull() ?: 0.7f,
            streamEnabled = getBool(KEY_STREAM, true),
            expressiveMotion = getBool(KEY_EXPRESSIVE_MOTION, true),
            hapticFeedback = getBool(KEY_HAPTIC, true),
            offlineSimulation = getBool(KEY_OFFLINE_SIMULATION, true),
            karaokeAlignmentEnabled = getBool(KEY_KARAOKE_ALIGNMENT_ENABLED, false),
            karaokeAlignmentModel = storage.getString(KEY_KARAOKE_ALIGNMENT_MODEL).orEmpty(),
            karaokeAlignmentSkipExistingWordLevel = getBool(KEY_KARAOKE_ALIGNMENT_SKIP_EXISTING, true),
            a2uiEnabled = getBool(KEY_A2UI_ENABLED, true),
            aiSearchEnabled = getBool(KEY_AI_SEARCH_ENABLED, true),
            embeddingBaseUri = storage.getString(KEY_EMBEDDING_BASE_URI).orEmpty(),
            embeddingApiKey = storage.getString(KEY_EMBEDDING_API_KEY).orEmpty(),
            embeddingModel = storage.getString(KEY_EMBEDDING_MODEL).orEmpty(),
            aiSearchModel = storage.getString(KEY_AI_SEARCH_MODEL).orEmpty(),
            lyricsTranslationEnabled = getBool(KEY_LYRICS_TRANSLATION_ENABLED, true),
            lyricsTranslationModel = storage.getString(KEY_LYRICS_TRANSLATION_MODEL).orEmpty(),
            lyricsTranslationTargetLanguage = storage.getString(KEY_LYRICS_TRANSLATION_TARGET_LANG) ?: "auto",
            lyricsTranslationAutoTranslate = getBool(KEY_LYRICS_TRANSLATION_AUTO, false),
            lyricsTranslationSkipExisting = getBool(KEY_LYRICS_TRANSLATION_SKIP_EXISTING, true),
            debugLogging = getBool(KEY_DEBUG_LOGGING, false),
            queueContinueEnabled = getBool(KEY_QUEUE_CONTINUE_ENABLED, true),
            queueContinueModel = storage.getString(KEY_QUEUE_CONTINUE_MODEL).orEmpty(),
            queueContinueAuto = getBool(KEY_QUEUE_CONTINUE_AUTO, false),
        )
    }

    /**
     * 更新全局配置并持久化保存。
     */
    fun updateConfig(config: AiConfig) {
        storage.putString(KEY_ENABLED, config.enabled.toString())
        storage.putString(KEY_PROVIDER, config.provider.name)
        storage.putString(KEY_BASE_URI, config.baseUri)
        storage.putString(KEY_API_KEY, config.apiKey)
        storage.putString(KEY_MODEL, config.model)
        storage.putString(KEY_TEMPERATURE, config.temperature.toString())
        storage.putString(KEY_STREAM, config.streamEnabled.toString())
        storage.putString(KEY_EXPRESSIVE_MOTION, config.expressiveMotion.toString())
        storage.putString(KEY_HAPTIC, config.hapticFeedback.toString())
        storage.putString(KEY_OFFLINE_SIMULATION, config.offlineSimulation.toString())
        storage.putString(KEY_KARAOKE_ALIGNMENT_ENABLED, config.karaokeAlignmentEnabled.toString())
        storage.putString(KEY_KARAOKE_ALIGNMENT_MODEL, config.karaokeAlignmentModel)
        storage.putString(KEY_KARAOKE_ALIGNMENT_SKIP_EXISTING, config.karaokeAlignmentSkipExistingWordLevel.toString())
        storage.putString(KEY_A2UI_ENABLED, config.a2uiEnabled.toString())
        storage.putString(KEY_AI_SEARCH_ENABLED, config.aiSearchEnabled.toString())
        storage.putString(KEY_EMBEDDING_BASE_URI, config.embeddingBaseUri)
        storage.putString(KEY_EMBEDDING_API_KEY, config.embeddingApiKey)
        storage.putString(KEY_EMBEDDING_MODEL, config.embeddingModel)
        storage.putString(KEY_AI_SEARCH_MODEL, config.aiSearchModel)
        storage.putString(KEY_LYRICS_TRANSLATION_ENABLED, config.lyricsTranslationEnabled.toString())
        storage.putString(KEY_LYRICS_TRANSLATION_MODEL, config.lyricsTranslationModel)
        storage.putString(KEY_LYRICS_TRANSLATION_TARGET_LANG, config.lyricsTranslationTargetLanguage)
        storage.putString(KEY_LYRICS_TRANSLATION_AUTO, config.lyricsTranslationAutoTranslate.toString())
        storage.putString(KEY_LYRICS_TRANSLATION_SKIP_EXISTING, config.lyricsTranslationSkipExisting.toString())
        storage.putString(KEY_DEBUG_LOGGING, config.debugLogging.toString())
        storage.putString(KEY_QUEUE_CONTINUE_ENABLED, config.queueContinueEnabled.toString())
        storage.putString(KEY_QUEUE_CONTINUE_MODEL, config.queueContinueModel)
        storage.putString(KEY_QUEUE_CONTINUE_AUTO, config.queueContinueAuto.toString())
        AiDebugLog.consoleLoggingEnabled = config.debugLogging
        _configFlow.value = config
    }

    /** 按中心化功能标识快捷切换启用状态并落盘。 */
    fun setFeatureEnabled(feature: AiFeatureId, enabled: Boolean) {
        updateConfig(currentConfig.withFeatureEnabled(feature, enabled))
    }

    /**
     * 切换供应商预设配置。
     */
    fun selectProviderPreset(provider: AiProviderType) {
        val current = _configFlow.value
        val updated = current.copy(
            provider = provider,
            baseUri = provider.defaultBaseUri,
            model = provider.defaultModel,
        )
        updateConfig(updated)
    }

    /**
     * 测试与当前 Base URI 及 API Key 的连通性。
     *
     * @return 成功返回网络延迟 (ms)，失败返回对应异常。
     */
    suspend fun testConnection(config: AiConfig = currentConfig): Result<Long> = runCatching {
        val timeSource = TimeSource.Monotonic
        val base = config.normalizedBaseUri()
        val mark = timeSource.markNow()

        // 优先探测 /models 端点（标准 OpenAI 规范）
        val modelsUrl = "$base/models"
        val response = runCatching {
            httpClient.get(modelsUrl) {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey.trim()}")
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

        // 备用探测：发送最简 chat completion 探针
        val chatUrl = "$base/chat/completions"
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
            if (config.apiKey.isNotBlank()) {
                header("Authorization", "Bearer ${config.apiKey.trim()}")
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

    /**
     * 获取当前服务商支持或开放的可用模型标识符列表。
     *
     * 优先尝试调用 `/models` 或 Ollama 的 `/api/tags`；若失败或端点不支持，
     * 自动回退并返回当前供应商预置的常用推荐模型列表，确保界面随时可用。
     */
    suspend fun fetchAvailableModels(config: AiConfig = currentConfig): Result<List<String>> = runCatching {
        val base = config.normalizedBaseUri()
        val fetchedModels = mutableListOf<String>()

        // 1. 尝试标准 OpenAI /models 端点
        runCatching {
            val modelsUrl = "$base/models"
            val response = httpClient.get(modelsUrl) {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey.trim()}")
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

    /**
     * 批量向量化文本（OpenAI 兼容 `/embeddings` 接口）。
     *
     * 返回与 [texts] 等长、同序的向量；未配置向量化模型/凭证或响应格式异常时返回失败。
     * 内部按 [EMBEDDING_BATCH_SIZE] 分批请求，避免单次请求体过大。
     */
    suspend fun embedTexts(
        texts: List<String>,
        config: AiConfig = currentConfig,
    ): Result<List<List<Float>>> = runCatching {
        require(texts.isNotEmpty()) { "没有需要向量化的文本" }
        require(config.hasEmbeddingConfig()) { "请先在 AI 设置中配置向量化模型与接口" }
        val model = config.effectiveEmbeddingModel()
        val base = config.effectiveEmbeddingBaseUri()
        val key = config.effectiveEmbeddingApiKey()
        val url = "$base/embeddings"
        val startedAt = TimeSource.Monotonic.markNow()
        val all = ArrayList<List<Float>>(texts.size)
        for (batch in texts.chunked(EMBEDDING_BATCH_SIZE)) {
            val payload = buildJsonObject {
                put("model", model)
                put("input", buildJsonArray { batch.forEach { add(JsonPrimitive(it)) } })
            }.toString()
            val response = httpClient.post(url) {
                if (key.isNotBlank()) header("Authorization", "Bearer $key")
                contentType(ContentType.Application.Json)
                setBody(payload)
                timeout {
                    requestTimeoutMillis = 30_000
                    connectTimeoutMillis = 8_000
                    socketTimeoutMillis = 30_000
                }
            }
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                throw IllegalStateException("HTTP ${response.status.value}: ${body.take(200)}")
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

    /**
     * 发起 OpenAI 兼容格式的流式对话请求。
     *
     * @param prompt 用户或上下文提示词
     * @param systemPrompt 可选系统指令
     * @param onChunk 实时增量文本回调
     * @return 最终聚合的完整响应内容
     */
    suspend fun streamChat(
        prompt: String,
        systemPrompt: String? = null,
        onChunk: (String) -> Unit,
        config: AiConfig = currentConfig,
        debugFeature: String? = null,
        modelOverride: String? = null,
    ): Result<String> {
        val mark = TimeSource.Monotonic.markNow()
        val base = config.normalizedBaseUri()
        val chatUrl = "$base/chat/completions"
        val rawBodyForLog = StringBuilder()
        val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()

        val result = runCatching {
            require(config.hasValidCredentials()) { "请先在设置中填写 API Key" }

            val requestPayload = buildJsonObject {
                put("model", effectiveModel)
                put("stream", config.streamEnabled)
                put("temperature", config.temperature)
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
                val response = httpClient.post(chatUrl) {
                    if (config.apiKey.isNotBlank()) {
                        header("Authorization", "Bearer ${config.apiKey.trim()}")
                    }
                    contentType(ContentType.Application.Json)
                    setBody(requestPayload)
                }
                val text = response.bodyAsText()
                rawBodyForLog.append(text)
                if (!response.status.isSuccess()) {
                    throw IllegalStateException("HTTP ${response.status.value}: ${text.take(200)}")
                }
                val parsed = json.parseToJsonElement(text).jsonObject
                val content = parsed["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("message")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                onChunk(content)
                return@runCatching content
            }

            val response = httpClient.post(chatUrl) {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey.trim()}")
                }
                contentType(ContentType.Application.Json)
                setBody(requestPayload)
                timeout {
                    requestTimeoutMillis = 60000
                    socketTimeoutMillis = 30000
                }
            }

            if (!response.status.isSuccess()) {
                val errBody = runCatching { response.bodyAsText() }.getOrDefault("")
                rawBodyForLog.append(errBody)
                throw IllegalStateException("HTTP ${response.status.value}: ${errBody.take(200)}")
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

    /**
     * 发起非流式文本对话请求（支持 OpenAI 兼容 `/chat/completions` 与原生 Gemini `generateContent`，
     * 支持可选 `jsonMode` 与 400/422 自动回退，以及可控 temperature 与超时）。
     */
    suspend fun requestTextChat(
        prompt: String,
        systemPrompt: String? = null,
        modelOverride: String? = null,
        temperatureOverride: Float? = null,
        jsonMode: Boolean = false,
        timeoutMs: Long = 60_000L,
        debugFeature: String? = null,
        config: AiConfig = currentConfig,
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

            if (isGeminiNative) {
                val url = "$endpointUrl?key=${config.apiKey.trim()}"
                val payload = buildJsonObject {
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
                        put("temperature", temperature)
                        if (jsonMode) {
                            put("responseMimeType", "application/json")
                        }
                    })
                }.toString()
                val response = httpClient.post(url) {
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 15_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
                val bodyText = response.bodyAsText()
                rawBodyForLog.append(bodyText)
                if (!response.status.isSuccess()) {
                    throw IllegalStateException("HTTP ${response.status.value}: ${bodyText.take(400)}")
                }
                val content = extractGeminiNativeText(bodyText)
                rawBodyForLog.clear()
                rawBodyForLog.append(content)
                content
            } else {
                suspend fun postOpenAi(withResponseFormat: Boolean): io.ktor.client.statement.HttpResponse {
                    val payload = buildJsonObject {
                        put("model", effectiveModel)
                        put("stream", false)
                        put("temperature", temperature)
                        if (withResponseFormat) {
                            put("response_format", buildJsonObject {
                                put("type", "json_object")
                            })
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
                    return httpClient.post(endpointUrl) {
                        if (config.apiKey.isNotBlank()) {
                            header("Authorization", "Bearer ${config.apiKey.trim()}")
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

                var response = postOpenAi(withResponseFormat = jsonMode)
                var bodyText = response.bodyAsText()
                if (jsonMode && (response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.UnprocessableEntity)) {
                    response = postOpenAi(withResponseFormat = false)
                    bodyText = response.bodyAsText()
                }
                rawBodyForLog.append(bodyText)
                if (!response.status.isSuccess()) {
                    throw IllegalStateException("HTTP ${response.status.value}: ${bodyText.take(400)}")
                }
                val content = extractOpenAiChatText(bodyText)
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
        return result
    }

    /**
     * 发起真实的 AI 文本与乐理生成能力测试。
     *
     * 测量首字响应延迟（TTFT）与总执行延迟。无 Key 时直接失败，不生成占位内容。
     *
     * @param prompt 测试提示词
     * @param config 目标配置
     * @param onChunk 增量内容回调
     * @return 生成测试综合结果
     */
    suspend fun runGenerationTest(
        prompt: String = "请用严谨专业且生动的一句话，介绍适合夜间沉浸的音乐风格及其声场均衡特征。",
        config: AiConfig = currentConfig,
        onChunk: (String) -> Unit = {},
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

    /**
     * 发起带音频输入的多模态模型请求（兼容 OpenAI `input_audio` 与原生 Gemini `generateContent`）。
     * 内部采用流式 Base64 编码直写请求体，避免将超大 Base64 与 JSON 字符串同时保留在堆内存中。
     */
    suspend fun requestMultimodalAudioChat(
        prompt: String,
        systemPrompt: String? = null,
        audioBytes: ByteArray,
        audioFormat: String,
        modelOverride: String? = null,
        temperatureOverride: Float? = null,
        jsonMode: Boolean = true,
        timeoutMs: Long = 120_000L,
        config: AiConfig = currentConfig,
    ): Result<String> = sendMultimodalAudioRequest(
        prompt = prompt,
        systemPrompt = systemPrompt,
        audioBytes = audioBytes,
        audioFilePath = null,
        audioByteCount = audioBytes.size.toLong(),
        audioFormat = audioFormat,
        modelOverride = modelOverride,
        temperatureOverride = temperatureOverride,
        jsonMode = jsonMode,
        timeoutMs = timeoutMs,
        config = config,
    )

    /**
     * 基于磁盘音频文件流式发起多模态模型请求（48 KB 分块 Base64 编码，堆内存峰值 < 512 KB）。
     */
    suspend fun requestMultimodalAudioFileChat(
        prompt: String,
        systemPrompt: String? = null,
        audioFilePath: String,
        audioByteCount: Long,
        audioFormat: String,
        modelOverride: String? = null,
        temperatureOverride: Float? = null,
        jsonMode: Boolean = true,
        timeoutMs: Long = 120_000L,
        config: AiConfig = currentConfig,
    ): Result<String> = sendMultimodalAudioRequest(
        prompt = prompt,
        systemPrompt = systemPrompt,
        audioBytes = null,
        audioFilePath = audioFilePath,
        audioByteCount = audioByteCount,
        audioFormat = audioFormat,
        modelOverride = modelOverride,
        temperatureOverride = temperatureOverride,
        jsonMode = jsonMode,
        timeoutMs = timeoutMs,
        config = config,
    )

    internal fun prefersStrictMp3OrWavAudio(config: AiConfig = currentConfig): Boolean {
        val base = config.normalizedBaseUri().lowercase()
        if (isNativeGeminiEndpoint(config.provider, base)) return false
        return config.provider == AiProviderType.OPENAI || base.contains("api.openai.com")
    }

    private suspend fun sendMultimodalAudioRequest(
        prompt: String,
        systemPrompt: String?,
        audioBytes: ByteArray?,
        audioFilePath: String?,
        audioByteCount: Long,
        audioFormat: String,
        modelOverride: String?,
        temperatureOverride: Float?,
        jsonMode: Boolean,
        timeoutMs: Long,
        config: AiConfig,
    ): Result<String> = runCatching {
        require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
        require(audioByteCount > 0L) { "音频数据为空" }
        val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
        val normalizedFormat = normalizeAudioFormat(audioFormat)
        val base = config.normalizedBaseUri()
        val sentinel = findUniqueSentinel(prompt, systemPrompt)

        if (isNativeGeminiEndpoint(config.provider, base)) {
            val url = "$base/models/$effectiveModel:generateContent?key=${config.apiKey.trim()}"
            val template = buildGeminiNativeAudioPayload(
                prompt = prompt,
                systemPrompt = systemPrompt,
                audioBase64 = sentinel,
                mimeType = audioMimeTypeOf(normalizedFormat),
                temperature = temperature,
                jsonMode = jsonMode,
            ).toString()
            val (prefixBytes, suffixBytes) = splitPayloadAroundSentinel(template, sentinel)
            val response = httpClient.post(url) {
                setBody(
                    createStreamingJsonAudioContent(
                        prefixBytes = prefixBytes,
                        suffixBytes = suffixBytes,
                        audioBytes = audioBytes,
                        audioFilePath = audioFilePath,
                        audioByteCount = audioByteCount,
                    ),
                )
                timeout {
                    requestTimeoutMillis = timeoutMs
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = timeoutMs
                }
            }
            val bodyText = response.bodyAsText()
            if (!response.status.isSuccess()) {
                throw IllegalStateException("HTTP ${response.status.value}: ${bodyText.take(400)}")
            }
            extractGeminiNativeText(bodyText)
        } else {
            val chatUrl = "$base/chat/completions"

            suspend fun postOpenAi(withResponseFormat: Boolean): io.ktor.client.statement.HttpResponse {
                val template = buildOpenAiMultimodalAudioPayload(
                    model = effectiveModel,
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    audioBase64 = sentinel,
                    audioFormat = normalizedFormat,
                    temperature = temperature,
                    jsonMode = withResponseFormat,
                ).toString()
                val (prefixBytes, suffixBytes) = splitPayloadAroundSentinel(template, sentinel)
                return httpClient.post(chatUrl) {
                    if (config.apiKey.isNotBlank()) {
                        header("Authorization", "Bearer ${config.apiKey.trim()}")
                    }
                    setBody(
                        createStreamingJsonAudioContent(
                            prefixBytes = prefixBytes,
                            suffixBytes = suffixBytes,
                            audioBytes = audioBytes,
                            audioFilePath = audioFilePath,
                            audioByteCount = audioByteCount,
                        ),
                    )
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = 15_000
                        socketTimeoutMillis = timeoutMs
                    }
                }
            }

            var response = postOpenAi(withResponseFormat = jsonMode)
            var bodyText = response.bodyAsText()
            // 部分第三方代理或旧版 audio 模型不支持 response_format=json_object，遇 400/422 自动回退一次
            if (jsonMode && (response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.UnprocessableEntity)) {
                response = postOpenAi(withResponseFormat = false)
                bodyText = response.bodyAsText()
            }
            if (!response.status.isSuccess()) {
                throw IllegalStateException("HTTP ${response.status.value}: ${bodyText.take(400)}")
            }
            extractOpenAiChatText(bodyText)
        }
    }

    private fun findUniqueSentinel(prompt: String, systemPrompt: String?): String {
        var idx = 0
        while (true) {
            val candidate = "__CP_AUDIO_B64_SLOT_${idx}__"
            if (!prompt.contains(candidate) && (systemPrompt == null || !systemPrompt.contains(candidate))) {
                return candidate
            }
            idx++
        }
    }

    private fun splitPayloadAroundSentinel(template: String, sentinel: String): Pair<ByteArray, ByteArray> {
        val pos = template.indexOf(sentinel)
        require(pos >= 0) { "无法构造流式音频 JSON 模板" }
        val prefix = template.substring(0, pos).encodeToByteArray()
        val suffix = template.substring(pos + sentinel.length).encodeToByteArray()
        return prefix to suffix
    }

    internal fun isNativeGeminiEndpoint(provider: AiProviderType, normalizedBaseUri: String): Boolean {
        val clean = normalizedBaseUri.trim().trimEnd('/').lowercase()
        if (clean.endsWith("/openai")) return false
        return provider == AiProviderType.GEMINI ||
            clean.contains("generativelanguage.googleapis.com")
    }

    internal fun buildOpenAiMultimodalAudioPayload(
        model: String,
        prompt: String,
        systemPrompt: String?,
        audioBase64: String,
        audioFormat: String,
        temperature: Float,
        jsonMode: Boolean = false,
    ): JsonObject = buildJsonObject {
        put("model", model)
        put("stream", false)
        put("temperature", temperature)
        if (jsonMode) {
            put("response_format", buildJsonObject {
                put("type", "json_object")
            })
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
                put("content", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", prompt)
                    })
                    add(buildJsonObject {
                        put("type", "input_audio")
                        put("input_audio", buildJsonObject {
                            put("data", audioBase64)
                            put("format", normalizeAudioFormat(audioFormat))
                        })
                    })
                })
            })
        })
    }

    internal fun buildGeminiNativeAudioPayload(
        prompt: String,
        systemPrompt: String?,
        audioBase64: String,
        mimeType: String,
        temperature: Float,
        jsonMode: Boolean,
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
                    add(buildJsonObject {
                        put("inline_data", buildJsonObject {
                            put("mime_type", mimeType)
                            put("data", audioBase64)
                        })
                    })
                })
            })
        })
        put("generationConfig", buildJsonObject {
            put("temperature", temperature)
            if (jsonMode) {
                put("responseMimeType", "application/json")
            }
        })
    }

    private fun extractOpenAiChatText(rawJson: String): String {
        val parsed = json.parseToJsonElement(rawJson).jsonObject
        val contentElement = parsed["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject
            ?.get("content")
        return when {
            contentElement == null -> ""
            contentElement is kotlinx.serialization.json.JsonPrimitive -> contentElement.contentOrNull.orEmpty()
            contentElement is kotlinx.serialization.json.JsonArray -> contentElement.joinToString("") { part ->
                runCatching { part.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
            }
            else -> ""
        }
    }

    private fun extractGeminiNativeText(rawJson: String): String {
        val parsed = json.parseToJsonElement(rawJson).jsonObject
        val parts = parsed["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray ?: return ""
        return parts.joinToString("") { part ->
            runCatching { part.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")
        }
    }

    internal fun normalizeAudioFormat(format: String): String = when (format.trim().lowercase().removePrefix(".")) {
        "mpeg", "mp3" -> "mp3"
        "wave", "wav" -> "wav"
        "flac" -> "flac"
        "ogg", "opus" -> "ogg"
        "aac", "adts" -> "aac"
        "m4a", "mp4" -> "m4a"
        else -> "mp3"
    }

    private fun audioMimeTypeOf(format: String): String = when (normalizeAudioFormat(format)) {
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        "aac" -> "audio/aac"
        "m4a" -> "audio/mp4"
        else -> "audio/mpeg"
    }
}
