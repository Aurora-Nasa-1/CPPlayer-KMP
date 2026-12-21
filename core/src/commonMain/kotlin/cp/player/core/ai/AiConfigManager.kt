package cp.player.core.ai

import cp.player.core.util.SecretCipher
import cp.player.core.util.SettingsStorage
import cp.player.core.util.createHttpClient
import cp.player.core.util.defaultSecretCipher
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.readSecret
import cp.player.core.util.sealSecret
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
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
    private val cipher: SecretCipher = defaultSecretCipher(),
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
        private const val KEY_EMBEDDING_DIMENSIONS = "ai_embedding_dimensions"
        private const val KEY_AI_SEARCH_MODEL = "ai_search_model"
        private const val KEY_SONG_PROFILING_ENABLED = "ai_song_profiling_enabled"
        private const val KEY_LYRICS_TRANSLATION_ENABLED = "ai_lyrics_translation_enabled"
        private const val KEY_LYRICS_TRANSLATION_MODEL = "ai_lyrics_translation_model"
        private const val KEY_LYRICS_TRANSLATION_TARGET_LANG = "ai_lyrics_translation_target_lang"
        private const val KEY_LYRICS_TRANSLATION_AUTO = "ai_lyrics_translation_auto"
        private const val KEY_LYRICS_TRANSLATION_SKIP_EXISTING = "ai_lyrics_translation_skip_existing"
        private const val KEY_DEBUG_LOGGING = "ai_debug_logging"
        private const val KEY_QUEUE_CONTINUE_ENABLED = "ai_queue_continue_enabled"
        private const val KEY_QUEUE_CONTINUE_MODEL = "ai_queue_continue_model"
        private const val KEY_QUEUE_CONTINUE_AUTO = "ai_queue_continue_auto"
        private const val KEY_ANNUAL_INSIGHTS_ENABLED = "ai_annual_insights_enabled"
        private const val KEY_ANNUAL_INSIGHTS_MODEL = "ai_annual_insights_model"
        private const val KEY_TOKEN_BUDGET = "ai_token_budget"
        private const val KEY_OPENAI_RESPONSES_API_ENABLED = "ai_openai_responses_api_enabled"
        private const val KEY_AI_SEARCH_MCP_ENABLED = "ai_search_mcp_enabled"
        private const val KEY_AI_SEARCH_MCP_SERVER_URL = "ai_search_mcp_server_url"
        private const val KEY_AI_SEARCH_MCP_AUTH_TOKEN = "ai_search_mcp_auth_token"

        private val THINK_BLOCK_REGEX = Regex("(?is)<think>.*?</think>\\s*")

        val instance: AiConfigManager by lazy { AiConfigManager() }

        /** 判断模型是否为推理型模型（o1/o3/o4/deepseek-reasoner/r1 等，通常不支持或忽略 temperature）。 */
        fun isReasoningModel(model: String): Boolean {
            val m = model.trim().lowercase()
            if (m.isEmpty()) return false
            return Regex("(^|[/:-])(o1|o3|o4)($|[-:])").containsMatchIn(m) ||
                "reasoner" in m ||
                Regex("(^|[/:-])r1($|[-:])").containsMatchIn(m)
        }

        /** 剥离推理模型输出的 `<think>...</think>` 思考过程，便于下游提取 JSON 或正文。 */
        fun stripThinkingTags(raw: String): String =
            THINK_BLOCK_REGEX.replace(raw, "").trim()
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

    /** 用量记录（仅聚合计数）与预算守卫。 */
    val usage: AiUsageTracker = AiUsageTracker(storage)

    private fun guardBudget(config: AiConfig) {
        if (usage.isOverBudget(config.tokenBudget)) {
            throw AiException(
                AiErrorKind.QUOTA, null,
                "已达到近 30 天 AI 用量预算上限，请在 AI 设置中调高预算或清零统计后重试",
            )
        }
    }

    private fun recordUsage(label: String?, body: String?, estimateFrom: Array<String?>) {
        val exact = body?.let { AiUsageTracker.parseUsageTokens(it) }
        usage.record(label ?: "其他", exact ?: AiUsageTracker.estimateTokens(*estimateFrom), exact != null)
    }
    init {
        migratePlaintextSecrets()
    }

    /** 一次性迁移：把历史明文 Key 就地加密（加密不可用时保持原样）。 */
    private fun migratePlaintextSecrets() {
        for (k in listOf(KEY_API_KEY, KEY_EMBEDDING_API_KEY, KEY_AI_SEARCH_MCP_AUTH_TOKEN)) {
            val stored = storage.getString(k)
            if (stored.isNullOrEmpty() || stored.startsWith(SecretCipher.PREFIX)) continue
            val sealed = cipher.sealSecret(stored)
            if (sealed != stored) storage.putString(k, sealed)
        }
    }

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
            apiKey = cipher.readSecret(storage.getString(KEY_API_KEY)),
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
            embeddingApiKey = cipher.readSecret(storage.getString(KEY_EMBEDDING_API_KEY)),
            embeddingModel = storage.getString(KEY_EMBEDDING_MODEL).orEmpty(),
            embeddingDimensions = storage.getString(KEY_EMBEDDING_DIMENSIONS)?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            aiSearchModel = storage.getString(KEY_AI_SEARCH_MODEL).orEmpty(),
            songProfilingEnabled = getBool(KEY_SONG_PROFILING_ENABLED, false),
            lyricsTranslationEnabled = getBool(KEY_LYRICS_TRANSLATION_ENABLED, true),
            lyricsTranslationModel = storage.getString(KEY_LYRICS_TRANSLATION_MODEL).orEmpty(),
            lyricsTranslationTargetLanguage = storage.getString(KEY_LYRICS_TRANSLATION_TARGET_LANG) ?: "auto",
            lyricsTranslationAutoTranslate = getBool(KEY_LYRICS_TRANSLATION_AUTO, false),
            lyricsTranslationSkipExisting = getBool(KEY_LYRICS_TRANSLATION_SKIP_EXISTING, true),
            debugLogging = getBool(KEY_DEBUG_LOGGING, false),
            queueContinueEnabled = getBool(KEY_QUEUE_CONTINUE_ENABLED, true),
            queueContinueModel = storage.getString(KEY_QUEUE_CONTINUE_MODEL).orEmpty(),
            queueContinueAuto = getBool(KEY_QUEUE_CONTINUE_AUTO, false),
            annualInsightsEnabled = getBool(KEY_ANNUAL_INSIGHTS_ENABLED, true),
            annualInsightsModel = storage.getString(KEY_ANNUAL_INSIGHTS_MODEL).orEmpty(),
            tokenBudget = storage.getString(KEY_TOKEN_BUDGET)?.toLongOrNull() ?: 0L,
            openAiResponsesApiEnabled = getBool(KEY_OPENAI_RESPONSES_API_ENABLED, false),
            aiSearchMcpEnabled = getBool(KEY_AI_SEARCH_MCP_ENABLED, false),
            aiSearchMcpServerUrl = storage.getString(KEY_AI_SEARCH_MCP_SERVER_URL).orEmpty(),
            aiSearchMcpAuthToken = cipher.readSecret(storage.getString(KEY_AI_SEARCH_MCP_AUTH_TOKEN)),
        )
    }

    /**
     * 更新全局配置并持久化保存。
     */
    fun updateConfig(config: AiConfig) {
        storage.putString(KEY_ENABLED, config.enabled.toString())
        storage.putString(KEY_PROVIDER, config.provider.name)
        storage.putString(KEY_BASE_URI, config.baseUri)
        storage.putString(KEY_API_KEY, cipher.sealSecret(config.apiKey))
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
        storage.putString(KEY_EMBEDDING_API_KEY, cipher.sealSecret(config.embeddingApiKey))
        storage.putString(KEY_EMBEDDING_MODEL, config.embeddingModel)
        storage.putString(KEY_EMBEDDING_DIMENSIONS, config.embeddingDimensions.coerceAtLeast(0).toString())
        storage.putString(KEY_AI_SEARCH_MODEL, config.aiSearchModel)
        storage.putString(KEY_SONG_PROFILING_ENABLED, config.songProfilingEnabled.toString())
        storage.putString(KEY_LYRICS_TRANSLATION_ENABLED, config.lyricsTranslationEnabled.toString())
        storage.putString(KEY_LYRICS_TRANSLATION_MODEL, config.lyricsTranslationModel)
        storage.putString(KEY_LYRICS_TRANSLATION_TARGET_LANG, config.lyricsTranslationTargetLanguage)
        storage.putString(KEY_LYRICS_TRANSLATION_AUTO, config.lyricsTranslationAutoTranslate.toString())
        storage.putString(KEY_LYRICS_TRANSLATION_SKIP_EXISTING, config.lyricsTranslationSkipExisting.toString())
        storage.putString(KEY_DEBUG_LOGGING, config.debugLogging.toString())
        storage.putString(KEY_QUEUE_CONTINUE_ENABLED, config.queueContinueEnabled.toString())
        storage.putString(KEY_QUEUE_CONTINUE_MODEL, config.queueContinueModel)
        storage.putString(KEY_QUEUE_CONTINUE_AUTO, config.queueContinueAuto.toString())
        storage.putString(KEY_ANNUAL_INSIGHTS_ENABLED, config.annualInsightsEnabled.toString())
        storage.putString(KEY_ANNUAL_INSIGHTS_MODEL, config.annualInsightsModel)
        storage.putString(KEY_TOKEN_BUDGET, config.tokenBudget.toString())
        storage.putString(KEY_OPENAI_RESPONSES_API_ENABLED, config.openAiResponsesApiEnabled.toString())
        storage.putString(KEY_AI_SEARCH_MCP_ENABLED, config.aiSearchMcpEnabled.toString())
        storage.putString(KEY_AI_SEARCH_MCP_SERVER_URL, config.aiSearchMcpServerUrl.trim())
        storage.putString(KEY_AI_SEARCH_MCP_AUTH_TOKEN, cipher.sealSecret(config.aiSearchMcpAuthToken))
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
     * 对当前已保存的配置做「连通测试 + 能力探测」（填完 Key 后自动调用）。
     * 测试通过且尚未配置向量化模型时，自动采用服务商列表里的 embedding 模型。
     */
    suspend fun verifyAndProbe(): Result<AiSetupResult> = runCatching {
        val config = currentConfig
        val latency = testConnection(config).getOrThrow()
        val models = fetchAvailableModels(config).getOrDefault(emptyList())
        val embeddingModel = models.firstOrNull { it.contains("embed", ignoreCase = true) }
        val audioModel = models.firstOrNull { it.contains("audio", ignoreCase = true) }
        var adopted: String? = null
        if (config.embeddingModel.isBlank() && embeddingModel != null) {
            updateConfig(currentConfig.copy(embeddingModel = embeddingModel))
            adopted = embeddingModel
        }
        AiSetupResult(
            latencyMs = latency,
            availableModels = models,
            autoEmbeddingModel = adopted,
            audioCapableModel = audioModel,
            supportsAudioInput = config.provider.supportsAudioInput && (audioModel != null || config.provider == AiProviderType.GEMINI),
        )
    }

    /**
     * 一步式配置：选择服务商预设 + 只填 API Key，其余字段用预设带出。
     *
     * 先用新配置测试连通性，**成功后才保存**；随后拉取模型列表，探测向量化 / 音频能力；
     * 尚未配置向量化模型时自动采用服务商提供的 embedding 模型。
     */
    suspend fun quickSetup(provider: AiProviderType, apiKey: String): Result<AiSetupResult> = runCatching {
        val candidate = currentConfig.copy(
            provider = provider,
            baseUri = provider.defaultBaseUri,
            model = provider.defaultModel,
            apiKey = apiKey.trim(),
        )
        val latency = testConnection(candidate).getOrThrow()
        val models = fetchAvailableModels(candidate).getOrDefault(emptyList())
        val embeddingModel = models.firstOrNull { it.contains("embed", ignoreCase = true) }
        val audioModel = models.firstOrNull { it.contains("audio", ignoreCase = true) }
        val saved = candidate.copy(
            embeddingModel = candidate.embeddingModel.ifBlank { embeddingModel.orEmpty() },
        )
        updateConfig(saved)
        AiSetupResult(
            latencyMs = latency,
            availableModels = models,
            autoEmbeddingModel = embeddingModel?.takeIf { saved.embeddingModel == it },
            audioCapableModel = audioModel,
            supportsAudioInput = provider.supportsAudioInput && (audioModel != null || provider == AiProviderType.GEMINI),
        )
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
        guardBudget(config)
        val model = config.effectiveEmbeddingModel()
        val dims = config.effectiveEmbeddingDimensions()
        val base = config.effectiveEmbeddingBaseUri()
        val key = config.effectiveEmbeddingApiKey()
        val url = "$base/embeddings"
        val startedAt = TimeSource.Monotonic.markNow()
        val all = ArrayList<List<Float>>(texts.size)
        for (batch in texts.chunked(EMBEDDING_BATCH_SIZE)) {
            suspend fun postEmbeddings(includeDimensions: Boolean): io.ktor.client.statement.HttpResponse {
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
            guardBudget(config)

            val requestPayload = buildJsonObject {
                put("model", effectiveModel)
                put("stream", config.streamEnabled)
                if (!isReasoningModel(effectiveModel)) {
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

    internal fun buildOpenAiTextChatPayload(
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
        if (!isReasoningModel(model)) {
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

    internal fun buildGeminiNativeTextChatPayload(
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
            if (!isReasoningModel(model)) {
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

    /** 基于当前配置创建用于进阶 AI 搜索的 Streamable HTTP MCP 客户端（未启用或地址无效返回 null）。 */
    fun createAiSearchMcpClient(config: AiConfig = currentConfig): McpHttpClient? {
        if (!config.hasAiSearchMcpConfig()) return null
        return McpHttpClient(
            serverUrl = config.aiSearchMcpServerUrl.trim(),
            authToken = config.aiSearchMcpAuthToken.trim(),
            httpClient = httpClient,
        )
    }

    /**
     * 发起单轮多工具 Agent 请求（支持 OpenAI Responses API、Chat Completions、Gemini 原生工具调用）。
     *
     * - Gemini 原生端点：走 `:generateContent` + `functionDeclarations`
     * - 启用 [AiConfig.openAiResponsesApiEnabled] 时：优先尝试 OpenAI `/responses`，
     *   遇 404/405/400/422 自动回退至 `/chat/completions`
     * - 其余情况：走 `/chat/completions` + `tools` / `tool_calls`
     */
    suspend fun requestAgentTurn(
        systemPrompt: String?,
        messages: List<AiAgentMessage>,
        tools: List<AiToolSpec>,
        modelOverride: String? = null,
        temperatureOverride: Float? = null,
        timeoutMs: Long = 20_000L,
        debugFeature: String? = null,
        config: AiConfig = currentConfig,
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

    /**
     * 发起非流式文本对话请求（支持 OpenAI 兼容 `/chat/completions` 与原生 Gemini `generateContent`，
     * 支持可选严格 `jsonSchema` + 400/422 逐级回退至 `json_object` 与纯文本，并兼容推理模型）。
     */
    suspend fun requestTextChat(
        prompt: String,
        systemPrompt: String? = null,
        modelOverride: String? = null,
        temperatureOverride: Float? = null,
        jsonMode: Boolean = false,
        jsonSchema: JsonObject? = null,
        schemaName: String = "response",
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
            guardBudget(config)

            if (isGeminiNative) {
                val url = endpointUrl
                suspend fun postGemini(schema: JsonObject?): io.ktor.client.statement.HttpResponse {
                    val payload = buildGeminiNativeTextChatPayload(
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
                val content = stripThinkingTags(extractGeminiNativeText(bodyText))
                recordUsage(debugFeature, bodyText, arrayOf(prompt, systemPrompt, content))
                rawBodyForLog.clear()
                rawBodyForLog.append(content)
                content
            } else {
                suspend fun postOpenAi(useJsonMode: Boolean, useSchema: Boolean): io.ktor.client.statement.HttpResponse {
                    val payload = buildOpenAiTextChatPayload(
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
                val content = stripThinkingTags(extractOpenAiChatText(bodyText))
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
        guardBudget(config)
        val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
        require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
        val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
        val normalizedFormat = normalizeAudioFormat(audioFormat)
        val base = config.normalizedBaseUri()
        val sentinel = findUniqueSentinel(prompt, systemPrompt)

        if (isNativeGeminiEndpoint(config.provider, base)) {
            val url = "$base/models/$effectiveModel:generateContent"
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
                aiAuth(config.apiKey, gemini = true)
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
                throw aiHttpError(response.status.value, bodyText, response.headers["Retry-After"])
            }
            extractGeminiNativeText(bodyText).also { recordUsage("逐字对齐", bodyText, arrayOf(prompt, it)) }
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
                        aiAuth(config.apiKey)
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
                throw aiHttpError(response.status.value, bodyText, response.headers["Retry-After"])
            }
            extractOpenAiChatText(bodyText).also { recordUsage("逐字对齐", bodyText, arrayOf(prompt, it)) }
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
