package cp.player.core.ai

import cp.player.core.util.SecretCipher
import cp.player.core.util.SettingsStorage
import cp.player.core.util.createHttpClient
import cp.player.core.util.defaultSecretCipher
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.readSecret
import cp.player.core.util.sealSecret
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * AI 服务与多功能能力的中心化配置与通信管理器。
 */
class AiConfigManager(
    private val storage: SettingsStorage = defaultSettingsStorage(SETTINGS_NAMESPACE),
    internal val httpClient: HttpClient = createHttpClient(),
    private val cipher: SecretCipher = defaultSecretCipher(),
) {
    companion object {
        const val SETTINGS_NAMESPACE = "cp_ai_settings"
        internal const val EMBEDDING_BATCH_SIZE = 32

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
        private const val KEY_AI_ASSISTANT_ENABLED = "ai_assistant_enabled"
        private const val KEY_AI_ASSISTANT_MODEL = "ai_assistant_model"
        private const val KEY_AI_ASSISTANT_DEFAULT_MODE = "ai_assistant_default_mode"
        private const val KEY_AI_ASSISTANT_MAX_STEPS = "ai_assistant_max_steps"
        private const val KEY_AI_ASSISTANT_PERMISSION_POLICY = "ai_assistant_permission_policy"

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

    internal val json = Json {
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

    internal fun guardBudget(config: AiConfig) {
        if (usage.isOverBudget(config.tokenBudget)) {
            throw AiException(
                AiErrorKind.QUOTA, null,
                "已达到近 30 天 AI 用量预算上限，请在 AI 设置中调高预算或清零统计后重试",
            )
        }
    }

    internal fun recordUsage(label: String?, body: String?, estimateFrom: Array<String?>) {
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
            aiAssistantEnabled = getBool(KEY_AI_ASSISTANT_ENABLED, true),
            aiAssistantModel = storage.getString(KEY_AI_ASSISTANT_MODEL).orEmpty(),
            aiAssistantDefaultMode = storage.getString(KEY_AI_ASSISTANT_DEFAULT_MODE) ?: "AUTO",
            aiAssistantMaxSteps = (storage.getString(KEY_AI_ASSISTANT_MAX_STEPS)?.toIntOrNull() ?: 12).coerceIn(2, 30),
            aiAssistantPermissionPolicy = storage.getString(KEY_AI_ASSISTANT_PERMISSION_POLICY) ?: "ASK_MUTATIONS",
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
        storage.putString(KEY_AI_ASSISTANT_ENABLED, config.aiAssistantEnabled.toString())
        storage.putString(KEY_AI_ASSISTANT_MODEL, config.aiAssistantModel)
        storage.putString(KEY_AI_ASSISTANT_DEFAULT_MODE, config.aiAssistantDefaultMode)
        storage.putString(KEY_AI_ASSISTANT_MAX_STEPS, config.aiAssistantMaxSteps.coerceIn(2, 30).toString())
        storage.putString(KEY_AI_ASSISTANT_PERMISSION_POLICY, config.aiAssistantPermissionPolicy)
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

    /** 基于当前配置创建用于进阶 AI 搜索的 Streamable HTTP MCP 客户端（未启用或地址无效返回 null）。 */
    fun createAiSearchMcpClient(config: AiConfig = currentConfig): McpHttpClient? {
        if (!config.hasAiSearchMcpConfig()) return null
        return McpHttpClient(
            serverUrl = config.aiSearchMcpServerUrl.trim(),
            authToken = config.aiSearchMcpAuthToken.trim(),
            httpClient = httpClient,
        )
    }

    // ============ 连通测试、模型探测与向量化（见 AiConfigDiagnostics.kt） ============

    /**
     * 测试与当前 Base URI 及 API Key 的连通性。
     *
     * @return 成功返回网络延迟 (ms)，失败返回对应异常。
     */
    suspend fun testConnection(config: AiConfig = currentConfig): Result<Long> =
        performTestConnection(config)

    /**
     * 获取当前服务商支持或开放的可用模型标识符列表。
     *
     * 优先尝试调用 `/models` 或 Ollama 的 `/api/tags`；若失败或端点不支持，
     * 自动回退并返回当前供应商预置的常用推荐模型列表，确保界面随时可用。
     */
    suspend fun fetchAvailableModels(config: AiConfig = currentConfig): Result<List<String>> =
        performFetchAvailableModels(config)

    /**
     * 批量向量化文本（OpenAI 兼容 `/embeddings` 接口）。
     *
     * 返回与 [texts] 等长、同序的向量；未配置向量化模型/凭证或响应格式异常时返回失败。
     * 内部按 [EMBEDDING_BATCH_SIZE] 分批请求，避免单次请求体过大。
     */
    suspend fun embedTexts(
        texts: List<String>,
        config: AiConfig = currentConfig,
    ): Result<List<List<Float>>> = performEmbedTexts(texts, config)

    /**
     * 发起真实的 AI 文本与乐理生成能力测试。
     *
     * 测量首字响应延迟（TTFT）与总执行延迟。无 Key 时直接失败，不生成占位内容。
     */
    suspend fun runGenerationTest(
        prompt: String = "请用严谨专业且生动的一句话，介绍适合夜间沉浸的音乐风格及其声场均衡特征。",
        config: AiConfig = currentConfig,
        onChunk: (String) -> Unit = {},
    ): Result<GenerationTestResult> = performRunGenerationTest(prompt, config, onChunk)

    // ============ 文本对话与 Agent 请求（见 AiChatClient.kt） ============

    /**
     * 发起 OpenAI 兼容格式的流式对话请求。
     */
    suspend fun streamChat(
        prompt: String,
        systemPrompt: String? = null,
        onChunk: (String) -> Unit,
        config: AiConfig = currentConfig,
        debugFeature: String? = null,
        modelOverride: String? = null,
    ): Result<String> = performStreamChat(prompt, systemPrompt, onChunk, config, debugFeature, modelOverride)

    internal fun buildOpenAiTextChatPayload(
        model: String,
        prompt: String,
        systemPrompt: String?,
        temperature: Float,
        jsonMode: Boolean,
        jsonSchema: JsonObject? = null,
        schemaName: String = "response",
        useJsonObjectFallback: Boolean = false,
    ): JsonObject = buildOpenAiTextChatPayloadJson(
        model, prompt, systemPrompt, temperature, jsonMode, jsonSchema, schemaName, useJsonObjectFallback,
    )

    internal fun buildGeminiNativeTextChatPayload(
        prompt: String,
        systemPrompt: String?,
        temperature: Float,
        jsonMode: Boolean,
        jsonSchema: JsonObject? = null,
        model: String = "",
    ): JsonObject = buildGeminiNativeTextChatPayloadJson(
        prompt, systemPrompt, temperature, jsonMode, jsonSchema, model,
    )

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
    ): Result<AiAgentTurnResponse> = performRequestAgentTurn(
        systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config,
    )

    /**
     * 发起流式多工具 Agent 请求（实时回调文本/思考增量，并在不支持 SSE 工具流时无感回退非流式 [requestAgentTurn]）。
     */
    suspend fun streamAgentTurn(
        systemPrompt: String?,
        messages: List<AiAgentMessage>,
        tools: List<AiToolSpec>,
        modelOverride: String? = null,
        temperatureOverride: Float? = null,
        timeoutMs: Long = 60_000L,
        debugFeature: String? = null,
        config: AiConfig = currentConfig,
        onEvent: (AiAgentStreamEvent) -> Unit = {},
    ): Result<AiAgentTurnResponse> = performStreamAgentTurn(
        systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config, onEvent,
    )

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
    ): Result<String> = performRequestTextChat(
        prompt, systemPrompt, modelOverride, temperatureOverride, jsonMode,
        jsonSchema, schemaName, timeoutMs, debugFeature, config,
    )

    // ============ 多模态音频请求（见 AiMultimodalAudioClient.kt） ============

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

    internal fun isNativeGeminiEndpoint(provider: AiProviderType, normalizedBaseUri: String): Boolean =
        isNativeGeminiUrl(provider, normalizedBaseUri)

    internal fun buildOpenAiMultimodalAudioPayload(
        model: String,
        prompt: String,
        systemPrompt: String?,
        audioBase64: String,
        audioFormat: String,
        temperature: Float,
        jsonMode: Boolean = false,
    ): JsonObject = buildOpenAiMultimodalAudioPayloadJson(
        model, prompt, systemPrompt, audioBase64, audioFormat, temperature, jsonMode,
    )

    internal fun buildGeminiNativeAudioPayload(
        prompt: String,
        systemPrompt: String?,
        audioBase64: String,
        mimeType: String,
        temperature: Float,
        jsonMode: Boolean,
    ): JsonObject = buildGeminiNativeAudioPayloadJson(
        prompt, systemPrompt, audioBase64, mimeType, temperature, jsonMode,
    )

    internal fun normalizeAudioFormat(format: String): String = normalizeAudioFormatValue(format)
}
