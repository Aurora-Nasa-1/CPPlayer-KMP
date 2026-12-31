package cp.player.core.ai

import cp.player.core.util.SecretCipher
import cp.player.core.util.SettingsStorage
import cp.player.core.util.createHttpClient
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.defaultSecretCipher
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.readSecret
import cp.player.core.util.sealSecret
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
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
        private const val KEY_API_FORMAT = "ai_api_format"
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
        private const val KEY_MAX_CONTEXT_TOKENS = "ai_max_context_tokens"
        private const val KEY_REASONING_EFFORT = "ai_reasoning_effort"
        private const val KEY_CUSTOM_MODELS = "ai_custom_models"
        private const val KEY_ACTIVE_PRESET_ID = "ai_active_preset_id"
        private const val KEY_CUSTOM_PRESETS = "ai_custom_presets"
        private const val KEY_AI_SEARCH_MCP_ENABLED = "ai_search_mcp_enabled"
        private const val KEY_AI_SEARCH_MCP_SERVER_URL = "ai_search_mcp_server_url"
        private const val KEY_AI_SEARCH_MCP_AUTH_TOKEN = "ai_search_mcp_auth_token"
        private const val KEY_AI_ASSISTANT_ENABLED = "ai_assistant_enabled"
        private const val KEY_AI_ASSISTANT_MODEL = "ai_assistant_model"
        private const val KEY_AI_ASSISTANT_DEFAULT_MODE = "ai_assistant_default_mode"
        private const val KEY_AI_ASSISTANT_MAX_STEPS = "ai_assistant_max_steps"
        private const val KEY_AI_ASSISTANT_PERMISSION_POLICY = "ai_assistant_permission_policy"
        private const val KEY_AI_ASSISTANT_SKILLS_ENABLED = "ai_assistant_skills_enabled"
        private const val KEY_AI_ASSISTANT_FILES_ENABLED = "ai_assistant_files_enabled"
        private const val KEY_AI_ASSISTANT_SHELL_ENABLED = "ai_assistant_shell_enabled"
        private const val KEY_AI_ASSISTANT_JS_ENABLED = "ai_assistant_js_enabled"
        private const val KEY_AI_ASSISTANT_JS_TIMEOUT_SEC = "ai_assistant_js_timeout_sec"
        private const val KEY_AI_ASSISTANT_WORKSPACE_ROOTS = "ai_assistant_workspace_roots"
        private const val KEY_AI_ASSISTANT_NATIVE_TOOLS_ENABLED = "ai_assistant_native_tools_enabled"
        private const val KEY_AI_ASSISTANT_PROMPT_TOOLS_ENABLED = "ai_assistant_prompt_tools_enabled"
        private const val KEY_PROMPT_CACHING_ENABLED = "ai_prompt_caching_enabled"
        private const val KEY_OPENAI_RESPONSES_CHAINING_ENABLED = "ai_openai_responses_chaining_enabled"
        private const val KEY_MCP_SERVERS = "ai_mcp_servers"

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
        val apiFormatStr = storage.getString(KEY_API_FORMAT)
        val apiFormat = runCatching {
            if (apiFormatStr != null) AiApiFormat.valueOf(apiFormatStr) else AiApiFormat.AUTO
        }.getOrDefault(AiApiFormat.AUTO)
        val reasoningEffortStr = storage.getString(KEY_REASONING_EFFORT)
        val reasoningEffort = runCatching {
            if (reasoningEffortStr != null) AiReasoningEffort.valueOf(reasoningEffortStr) else AiReasoningEffort.AUTO
        }.getOrDefault(AiReasoningEffort.AUTO)
        val customModels = runCatching {
            storage.getString(KEY_CUSTOM_MODELS)
                ?.takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString(ListSerializer(String.serializer()), it) }
        }.getOrNull().orEmpty().map(String::trim).filter(String::isNotEmpty).distinct()
        val customPresets = runCatching {
            storage.getString(KEY_CUSTOM_PRESETS)
                ?.takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString(ListSerializer(AiProviderPreset.serializer()), it) }
        }.getOrNull().orEmpty().map { preset ->
            preset.copy(apiKey = cipher.readSecret(preset.apiKey))
        }
        val activePresetId = storage.getString(KEY_ACTIVE_PRESET_ID).orEmpty()
            .takeIf { id -> customPresets.any { it.id == id } }.orEmpty()
        val mcpServers = runCatching {
            storage.getString(KEY_MCP_SERVERS)
                ?.takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString(ListSerializer(McpServerConfig.serializer()), it) }
        }.getOrNull().orEmpty().map { s ->
            s.copy(authToken = cipher.readSecret(s.authToken))
        }
        val workspaceRoots = runCatching {
            storage.getString(KEY_AI_ASSISTANT_WORKSPACE_ROOTS)
                ?.takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString(ListSerializer(String.serializer()), it) }
        }.getOrNull().orEmpty().map(String::trim).filter(String::isNotEmpty).distinct()

        fun getBool(key: String, def: Boolean): Boolean =
            storage.getString(key)?.toBooleanStrictOrNull() ?: def

        return AiConfig(
            enabled = getBool(KEY_ENABLED, true),
            provider = provider,
            apiFormat = apiFormat,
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
            maxContextTokens = (storage.getString(KEY_MAX_CONTEXT_TOKENS)?.toIntOrNull() ?: 0).coerceAtLeast(0),
            reasoningEffort = reasoningEffort,
            customModels = customModels,
            activePresetId = activePresetId,
            customPresets = customPresets,
            aiSearchMcpEnabled = getBool(KEY_AI_SEARCH_MCP_ENABLED, false),
            aiSearchMcpServerUrl = storage.getString(KEY_AI_SEARCH_MCP_SERVER_URL).orEmpty(),
            aiSearchMcpAuthToken = cipher.readSecret(storage.getString(KEY_AI_SEARCH_MCP_AUTH_TOKEN)),
            aiAssistantEnabled = getBool(KEY_AI_ASSISTANT_ENABLED, true),
            aiAssistantModel = storage.getString(KEY_AI_ASSISTANT_MODEL).orEmpty(),
            aiAssistantDefaultMode = storage.getString(KEY_AI_ASSISTANT_DEFAULT_MODE) ?: "AUTO",
            aiAssistantMaxSteps = (storage.getString(KEY_AI_ASSISTANT_MAX_STEPS)?.toIntOrNull() ?: 12).coerceIn(2, 30),
            aiAssistantPermissionPolicy = storage.getString(KEY_AI_ASSISTANT_PERMISSION_POLICY) ?: "ASK_MUTATIONS",
            mcpServers = mcpServers,
            aiAssistantSkillsEnabled = getBool(KEY_AI_ASSISTANT_SKILLS_ENABLED, true),
            aiAssistantFilesEnabled = getBool(KEY_AI_ASSISTANT_FILES_ENABLED, true),
            aiAssistantShellEnabled = getBool(KEY_AI_ASSISTANT_SHELL_ENABLED, true),
            aiAssistantJsEnabled = getBool(KEY_AI_ASSISTANT_JS_ENABLED, true),
            aiAssistantJsTimeoutSec = (storage.getString(KEY_AI_ASSISTANT_JS_TIMEOUT_SEC)?.toIntOrNull() ?: 5).coerceIn(1, 15),
            aiAssistantWorkspaceRoots = workspaceRoots,
            aiAssistantNativeToolsEnabled = getBool(KEY_AI_ASSISTANT_NATIVE_TOOLS_ENABLED, true),
            aiAssistantPromptToolsEnabled = getBool(KEY_AI_ASSISTANT_PROMPT_TOOLS_ENABLED, true),
            promptCachingEnabled = getBool(KEY_PROMPT_CACHING_ENABLED, true),
            openAiResponsesChainingEnabled = getBool(KEY_OPENAI_RESPONSES_CHAINING_ENABLED, false),
        )
    }

    /**
     * 更新全局配置并持久化保存（若当前激活了自定义预设，自动同步其参数）。
     */
    fun updateConfig(config: AiConfig) {
        val syncedPresets = if (config.activePresetId.isNotBlank() && config.customPresets.any { it.id == config.activePresetId }) {
            config.customPresets.map { preset ->
                if (preset.id == config.activePresetId) {
                    preset.copy(
                        provider = config.provider,
                        apiFormat = config.apiFormat,
                        baseUri = config.baseUri,
                        apiKey = config.apiKey,
                        model = config.model,
                        models = config.customModels,
                        useResponsesApi = config.openAiResponsesApiEnabled,
                        maxContextTokens = config.maxContextTokens.coerceAtLeast(0),
                        reasoningEffort = config.reasoningEffort,
                    )
                } else {
                    preset
                }
            }
        } else {
            config.customPresets
        }
        val normalizedConfig = config.copy(
            maxContextTokens = config.maxContextTokens.coerceAtLeast(0),
            customModels = config.customModels.map(String::trim).filter(String::isNotEmpty).distinct(),
            customPresets = syncedPresets,
        )
        persistConfig(normalizedConfig)
    }

    private fun persistConfig(config: AiConfig) {
        storage.putString(KEY_ENABLED, config.enabled.toString())
        storage.putString(KEY_PROVIDER, config.provider.name)
        storage.putString(KEY_API_FORMAT, config.apiFormat.name)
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
        storage.putString(KEY_MAX_CONTEXT_TOKENS, config.maxContextTokens.coerceAtLeast(0).toString())
        storage.putString(KEY_REASONING_EFFORT, config.reasoningEffort.name)
        storage.putString(
            KEY_CUSTOM_MODELS,
            json.encodeToString(ListSerializer(String.serializer()), config.customModels),
        )
        storage.putString(KEY_ACTIVE_PRESET_ID, config.activePresetId)
        val sealedPresets = config.customPresets.map { it.copy(apiKey = cipher.sealSecret(it.apiKey)) }
        storage.putString(
            KEY_CUSTOM_PRESETS,
            json.encodeToString(ListSerializer(AiProviderPreset.serializer()), sealedPresets),
        )
        storage.putString(KEY_AI_SEARCH_MCP_ENABLED, config.aiSearchMcpEnabled.toString())
        storage.putString(KEY_AI_SEARCH_MCP_SERVER_URL, config.aiSearchMcpServerUrl.trim())
        storage.putString(KEY_AI_SEARCH_MCP_AUTH_TOKEN, cipher.sealSecret(config.aiSearchMcpAuthToken))
        storage.putString(KEY_AI_ASSISTANT_ENABLED, config.aiAssistantEnabled.toString())
        storage.putString(KEY_AI_ASSISTANT_MODEL, config.aiAssistantModel)
        storage.putString(KEY_AI_ASSISTANT_DEFAULT_MODE, config.aiAssistantDefaultMode)
        storage.putString(KEY_AI_ASSISTANT_MAX_STEPS, config.aiAssistantMaxSteps.coerceIn(2, 30).toString())
        storage.putString(KEY_AI_ASSISTANT_PERMISSION_POLICY, config.aiAssistantPermissionPolicy)
        val sealedMcp = config.mcpServers.map { it.copy(authToken = cipher.sealSecret(it.authToken)) }
        storage.putString(KEY_MCP_SERVERS, json.encodeToString(ListSerializer(McpServerConfig.serializer()), sealedMcp))
        storage.putString(KEY_AI_ASSISTANT_SKILLS_ENABLED, config.aiAssistantSkillsEnabled.toString())
        storage.putString(KEY_AI_ASSISTANT_FILES_ENABLED, config.aiAssistantFilesEnabled.toString())
        storage.putString(KEY_AI_ASSISTANT_SHELL_ENABLED, config.aiAssistantShellEnabled.toString())
        storage.putString(KEY_AI_ASSISTANT_JS_ENABLED, config.aiAssistantJsEnabled.toString())
        storage.putString(KEY_AI_ASSISTANT_JS_TIMEOUT_SEC, config.aiAssistantJsTimeoutSec.coerceIn(1, 15).toString())
        storage.putString(KEY_AI_ASSISTANT_WORKSPACE_ROOTS, json.encodeToString(ListSerializer(String.serializer()), config.aiAssistantWorkspaceRoots))
        storage.putString(KEY_AI_ASSISTANT_NATIVE_TOOLS_ENABLED, config.aiAssistantNativeToolsEnabled.toString())
        storage.putString(KEY_AI_ASSISTANT_PROMPT_TOOLS_ENABLED, config.aiAssistantPromptToolsEnabled.toString())
        storage.putString(KEY_PROMPT_CACHING_ENABLED, config.promptCachingEnabled.toString())
        storage.putString(KEY_OPENAI_RESPONSES_CHAINING_ENABLED, config.openAiResponsesChainingEnabled.toString())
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
            apiFormat = AiApiFormat.AUTO,
            baseUri = provider.defaultBaseUri,
            model = provider.defaultModel,
            customModels = emptyList(),
            activePresetId = "",
        )
        updateConfig(updated)
    }

    /** 保存或更新自定义供应商预设，并可选立即切换激活。 */
    fun saveCustomPreset(preset: AiProviderPreset, activate: Boolean = true) {
        val current = _configFlow.value
        val cleaned = preset.copy(
            name = preset.name.trim().ifBlank { preset.provider.displayName },
            baseUri = preset.baseUri.trim(),
            apiKey = preset.apiKey.trim(),
            model = preset.model.trim().ifBlank { preset.provider.defaultModel },
            models = preset.models.map(String::trim).filter(String::isNotEmpty).distinct(),
            maxContextTokens = preset.maxContextTokens.coerceAtLeast(0),
        )
        val exists = current.customPresets.any { it.id == cleaned.id }
        val nextList = if (exists) {
            current.customPresets.map { if (it.id == cleaned.id) cleaned else it }
        } else {
            current.customPresets + cleaned
        }
        val nextConfig = if (activate || current.activePresetId == cleaned.id) {
            current.copy(
                provider = cleaned.provider,
                apiFormat = cleaned.apiFormat,
                baseUri = cleaned.baseUri,
                apiKey = cleaned.apiKey,
                model = cleaned.model,
                customModels = cleaned.models,
                openAiResponsesApiEnabled = cleaned.useResponsesApi,
                maxContextTokens = cleaned.maxContextTokens,
                reasoningEffort = cleaned.reasoningEffort,
                activePresetId = cleaned.id,
                customPresets = nextList,
            )
        } else {
            current.copy(customPresets = nextList)
        }
        persistConfig(nextConfig)
    }

    /** 基于当前生效配置创建并激活一个新自定义预设。 */
    fun createPresetFromCurrent(name: String): AiProviderPreset {
        val cur = _configFlow.value
        val preset = AiProviderPreset(
            id = "preset_${currentTimeMillis()}",
            name = name.trim().ifBlank { "${cur.provider.displayName} 预设" },
            provider = cur.provider,
            apiFormat = cur.apiFormat,
            baseUri = cur.baseUri.trim(),
            apiKey = cur.apiKey.trim(),
            model = cur.model.trim(),
            models = cur.customModels.ifEmpty { listOfNotNull(cur.model.trim().ifEmpty { null }) },
            useResponsesApi = cur.openAiResponsesApiEnabled,
            maxContextTokens = cur.maxContextTokens,
            reasoningEffort = cur.reasoningEffort,
        )
        saveCustomPreset(preset, activate = true)
        return preset
    }

    /** 切换至指定的自定义预设。 */
    fun selectCustomPreset(presetId: String): Boolean {
        val current = _configFlow.value
        val target = current.customPresets.firstOrNull { it.id == presetId } ?: return false
        persistConfig(
            current.copy(
                provider = target.provider,
                apiFormat = target.apiFormat,
                baseUri = target.baseUri,
                apiKey = target.apiKey,
                model = target.model,
                customModels = target.models,
                openAiResponsesApiEnabled = target.useResponsesApi,
                maxContextTokens = target.maxContextTokens,
                reasoningEffort = target.reasoningEffort,
                activePresetId = target.id,
            ),
        )
        return true
    }

    /** 删除指定自定义预设。 */
    fun deleteCustomPreset(presetId: String) {
        val current = _configFlow.value
        val nextList = current.customPresets.filterNot { it.id == presetId }
        val nextActive = if (current.activePresetId == presetId) "" else current.activePresetId
        persistConfig(current.copy(customPresets = nextList, activePresetId = nextActive))
    }

    /** 批量手动添加模型 ID（支持逗号、分号、换行分隔）。 */
    fun addCustomModels(rawInput: String): List<String> {
        val parsed = rawInput.split(Regex("[,;\\n\\r]+"))
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
        if (parsed.isEmpty()) return emptyList()
        val current = _configFlow.value
        val merged = (current.customModels + parsed).distinct()
        val added = parsed.filterNot { it in current.customModels }
        updateConfig(
            current.copy(
                customModels = merged,
                model = current.model.ifBlank { parsed.first() },
            ),
        )
        return added
    }

    /** 移除某个自定义/已保存的模型 ID。 */
    fun removeCustomModel(modelId: String) {
        val current = _configFlow.value
        val next = current.customModels.filterNot { it == modelId }
        updateConfig(current.copy(customModels = next))
    }

    /** 快捷设置推理强度（供 AI 助手输入栏与设置页复用）。 */
    fun setReasoningEffort(effort: AiReasoningEffort) {
        updateConfig(currentConfig.copy(reasoningEffort = effort))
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

    /** 多 MCP Server 聚合客户端池（默认 Pure-Lazy，按需拉取工具清单）。 */
    val mcpPool: McpClientPool by lazy { McpClientPool(httpClientProvider = { httpClient }) }

    /** 基于当前配置创建用于进阶 AI 搜索的 Streamable HTTP MCP 客户端（未启用或地址无效返回 null）。 */
    fun createAiSearchMcpClient(config: AiConfig = currentConfig): McpHttpClient? {
        val searchServer = config.effectiveMcpServers(McpServerScope.AI_SEARCH).firstOrNull()
        if (searchServer != null) return mcpPool.getOrCreateClient(searchServer)
        if (!config.aiSearchMcpEnabled) return null
        val url = config.aiSearchMcpServerUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        return McpHttpClient(
            serverUrl = url,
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
        previousResponseId: String? = null,
    ): Result<AiAgentTurnResponse> = performRequestAgentTurn(
        systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config, previousResponseId,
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
        previousResponseId: String? = null,
        onEvent: (AiAgentStreamEvent) -> Unit = {},
    ): Result<AiAgentTurnResponse> = performStreamAgentTurn(
        systemPrompt, messages, tools, modelOverride, temperatureOverride, timeoutMs, debugFeature, config, onEvent, previousResponseId,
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

    internal fun isNativeClaudeEndpoint(config: AiConfig): Boolean = config.isClaudeNative()

    internal fun isNativeClaudeEndpoint(
        provider: AiProviderType,
        normalizedBaseUri: String,
        apiFormat: AiApiFormat = AiApiFormat.AUTO,
    ): Boolean = when (apiFormat) {
        AiApiFormat.AUTO -> inferApiFormat(provider, normalizedBaseUri) == AiApiFormat.ANTHROPIC
        AiApiFormat.ANTHROPIC -> true
        else -> false
    }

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
