package cp.player.core.ai

import kotlinx.serialization.Serializable

/**
 * AI 服务支持的供应商类型。
 */
@Serializable
enum class AiProviderType(
    val displayName: String,
    val defaultBaseUri: String,
    val defaultModel: String,
    val presetModels: List<String>,
    val note: String,
    val supportsAudioInput: Boolean = false,
) {
    OPENAI(
        displayName = "OpenAI",
        defaultBaseUri = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        presetModels = listOf(
            "gpt-4o-mini",
            "gpt-4o",
            "gpt-4o-audio-preview",
            "gpt-4o-mini-audio-preview",
            "o1-mini",
            "o3-mini",
            "gpt-3.5-turbo",
        ),
        note = "标准 OpenAI 兼容接口，支持 GPT-4o 与音频多模态模型",
        supportsAudioInput = true,
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        defaultBaseUri = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        presetModels = listOf("deepseek-chat", "deepseek-reasoner"),
        note = "深度求索（DeepSeek V3 / R1），高性价比且乐理知识丰富",
        supportsAudioInput = false,
    ),
    GEMINI(
        displayName = "Google Gemini",
        defaultBaseUri = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-1.5-flash",
        presetModels = listOf(
            "gemini-1.5-flash",
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini-2.0-flash",
            "gemini-1.5-pro",
        ),
        note = "Google Gemini 多模态与 OpenAI 兼容端点，原生支持音频理解与长上下文",
        supportsAudioInput = true,
    ),
    OLLAMA(
        displayName = "Ollama (本地)",
        defaultBaseUri = "http://localhost:11434/v1",
        defaultModel = "llama3",
        presetModels = listOf("llama3", "llama3.1", "qwen2.5", "mistral", "deepseek-r1"),
        note = "本地离线大语言模型服务，保护隐私且无需外部网络",
        supportsAudioInput = false,
    ),
    CUSTOM(
        displayName = "自定义 (Custom)",
        defaultBaseUri = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        presetModels = listOf(
            "gpt-4o-mini",
            "gpt-4o",
            "gpt-4o-audio-preview",
            "gemini-2.5-flash",
            "deepseek-chat",
            "claude-3-5-sonnet",
        ),
        note = "兼容任何 OpenAI 规范的第三方中转或企业私有部署端点",
        supportsAudioInput = true,
    );
}

/**
 * AI 中心化全局配置模型（统一连接配置 + 多功能开关与按需覆写）。
 */
@Serializable
data class AiConfig(
    /** 全局 AI 服务总开关：关闭后所有 AI 功能均暂停调用模型 */
    val enabled: Boolean = true,
    /** 当前选中的供应商类型 */
    val provider: AiProviderType = AiProviderType.CUSTOM,
    /** OpenAI 兼容端点基地址 (Base URI) */
    val baseUri: String = AiProviderType.CUSTOM.defaultBaseUri,
    /** 访问密钥 API Key */
    val apiKey: String = "",
    /** 全局默认模型标识符 */
    val model: String = AiProviderType.CUSTOM.defaultModel,
    /** 生成随机性 Temperature (0.0 ~ 1.0) */
    val temperature: Float = 0.7f,
    /** 是否启用流式输出 (Server-Sent Events) */
    val streamEnabled: Boolean = true,
    /** 是否启用 M3 Expressive 弹性动效与波形律动 */
    val expressiveMotion: Boolean = true,
    /** 是否启用触觉反馈 */
    val hapticFeedback: Boolean = true,
    /** 无 API Key 或在线失败时，是否允许用当前音源的真实曲目做本地编排 */
    val offlineSimulation: Boolean = true,
    /** 功能开关：是否启用多模态模型逐字歌词卡拉 OK 高精度对齐（默认关闭） */
    val karaokeAlignmentEnabled: Boolean = false,
    /** 逐字歌词对齐专用模型覆写（留空则复用全局主模型） */
    val karaokeAlignmentModel: String = "",
    /** 逐字歌词对齐时是否跳过已有原生逐字时间戳的曲目（如 TTML/YRC） */
    val karaokeAlignmentSkipExistingWordLevel: Boolean = true,
    /** 功能开关：是否启用私人 DJ 台生成式界面（A2UI） */
    val a2uiEnabled: Boolean = true,
    /** 功能开关：是否启用 AI 语义搜索（按歌手 / 风格 / 语义检索歌单、缓存、本地、云盘与在线曲风） */
    val aiSearchEnabled: Boolean = true,
    /** 向量化（Embedding）接口基地址；留空复用全局 [baseUri] */
    val embeddingBaseUri: String = "",
    /** 向量化接口 API Key；留空复用全局 [apiKey] */
    val embeddingApiKey: String = "",
    /** 向量化模型标识（如 text-embedding-3-small / bge-m3）；留空时不做向量语义匹配 */
    val embeddingModel: String = "",
    /** 可选向量输出维度（如 512；0 表示使用模型默认维度，适合 text-embedding-3 等支持降维的模型） */
    val embeddingDimensions: Int = 0,
    /** AI 搜索意图解析模型覆写；留空复用全局 [model] */
    val aiSearchModel: String = "",
    /** 功能开关：是否启用后台「歌曲画像」生成（默认关闭，开启后会用 LLM 批量补全风格、情绪与场景标签） */
    val songProfilingEnabled: Boolean = false,
    /** 功能开关：是否启用 AI 歌词翻译 */
    val lyricsTranslationEnabled: Boolean = true,
    /** 歌词翻译专用模型覆写（留空则复用全局 [model]） */
    val lyricsTranslationModel: String = "",
    /** 歌词翻译目标语言（"auto" 表示跟随应用语言，或 "zh-Hans" / "zh-Hant" / "en" / "ja" / "ko"） */
    val lyricsTranslationTargetLanguage: String = "auto",
    /** 播放无译文歌词时是否自动触发 AI 翻译（关闭时仍可在播放器手动触发） */
    val lyricsTranslationAutoTranslate: Boolean = false,
    /** 歌词行已包含原生或插件译文时是否跳过 AI 翻译 */
    val lyricsTranslationSkipExisting: Boolean = true,
    /** 调试开关：向控制台输出模型请求摘要与返回原文，并在界面内展示原文调试面板 */
    val debugLogging: Boolean = false,
    /** 功能开关：是否启用 AI 队列「接着听」智能续播 */
    val queueContinueEnabled: Boolean = true,
    /** 队列「接着听」专用模型覆写（留空则复用全局 [model]） */
    val queueContinueModel: String = "",
    /** 队列接近末尾时是否自动触发「接着听」续播（关闭时仍可在队列界面手动点击触发） */
    val queueContinueAuto: Boolean = false,
    /** 功能开关：是否启用年度总结 AI 编年史旁白与歌词题记 */
    val annualInsightsEnabled: Boolean = true,
    /** 年度总结 AI 专用模型覆写（留空则复用全局 [model]） */
    val annualInsightsModel: String = "",
    /** 近 30 天 token 用量预算（0 = 不限制）；达到后所有 AI 功能暂停并提示 */
    val tokenBudget: Long = 0L,
    /** 是否优先使用 OpenAI Responses API (`/responses`) 执行多轮工具调用（不可用时自动回退 Chat Completions） */
    val openAiResponsesApiEnabled: Boolean = false,
    /** 是否在进阶 AI 搜索中挂载外部 MCP Server 工具（如 Web 搜索 MCP） */
    val aiSearchMcpEnabled: Boolean = false,
    /** 外部 MCP Server 的 Streamable HTTP 地址（例：https://example.com/mcp） */
    val aiSearchMcpServerUrl: String = "",
    /** 功能开关：是否启用独立 AI 助手界面与 Agent 工作台 */
    val aiAssistantEnabled: Boolean = true,
    /** AI 助手专用模型覆写（留空则复用全局 [model]） */
    val aiAssistantModel: String = "",
    /** AI 助手默认交互模式（"AUTO" / "CHAT" / "AGENT"） */
    val aiAssistantDefaultMode: String = "AUTO",
    /** AI 助手 Agent 循环单轮最大步数（2..30） */
    val aiAssistantMaxSteps: Int = 12,
    /** AI 助手工具权限策略（"ASK_MUTATIONS" / "ASK_DESTRUCTIVE_ONLY"） */
    val aiAssistantPermissionPolicy: String = "ASK_MUTATIONS",
    /** 外部 MCP Server 的可选 Bearer 访问令牌 */
    val aiSearchMcpAuthToken: String = "",
) {
    /** API Key 的脱敏显示（如 sk-****abcd） */
    fun maskedApiKey(): String {
        if (apiKey.isBlank()) return ""
        val trimmed = apiKey.trim()
        return if (trimmed.length <= 8) {
            "****"
        } else {
            val prefix = trimmed.take(3)
            val suffix = trimmed.takeLast(4)
            "$prefix****$suffix"
        }
    }

    /** 规范化后的 Base URI（去除末尾斜杠） */
    fun normalizedBaseUri(): String {
        return baseUri.trim().trimEnd('/')
    }

    /** 向量化端点生效基地址（专用配置优先，否则复用全局）。 */
    fun effectiveEmbeddingBaseUri(): String =
        embeddingBaseUri.trim().ifEmpty { baseUri.trim() }.trimEnd('/')

    /** 向量化端点生效 API Key（专用配置优先，否则复用全局）。 */
    fun effectiveEmbeddingApiKey(): String =
        embeddingApiKey.trim().ifEmpty { apiKey.trim() }

    /** 向量化模型标识（空白表示未配置向量化）。 */
    fun effectiveEmbeddingModel(): String = embeddingModel.trim()

    /** 生效向量输出维度（0 表示不指定，沿用模型默认维度）。 */
    fun effectiveEmbeddingDimensions(): Int = embeddingDimensions.coerceAtLeast(0)

    /** 向量化端点是否已配置到可发起请求的程度（无 Key 仅允许本机 / Ollama 端点）。 */
    fun hasEmbeddingConfig(): Boolean {
        if (effectiveEmbeddingModel().isEmpty()) return false
        val base = effectiveEmbeddingBaseUri()
        if (base.isEmpty()) return false
        if (effectiveEmbeddingApiKey().isNotEmpty()) return true
        val lower = base.lowercase()
        return provider == AiProviderType.OLLAMA ||
            lower.contains("localhost") || lower.contains("127.0.0.1") || lower.contains("0.0.0.0")
    }

    /** 外部 MCP Server 是否已配置到可发起连接的状态 */
    fun hasAiSearchMcpConfig(): Boolean {
        val url = aiSearchMcpServerUrl.trim()
        return aiSearchMcpEnabled && (url.startsWith("http://") || url.startsWith("https://"))
    }

    /** 当前连接凭证是否具备发起在线/本地模型请求的基本条件 */
    fun hasValidCredentials(): Boolean {
        if (baseUri.isBlank()) return false
        return provider == AiProviderType.OLLAMA || apiKey.isNotBlank()
    }

    /** 查询指定 AI 功能在中心配置与自身开关下是否已开启 */
    fun isFeatureEnabled(feature: AiFeatureId): Boolean {
        if (!enabled) return false
        return when (feature) {
            AiFeatureId.KARAOKE_ALIGNMENT -> karaokeAlignmentEnabled
            AiFeatureId.A2UI_DJ_DESK -> a2uiEnabled
            AiFeatureId.AI_SEARCH -> aiSearchEnabled
            AiFeatureId.LYRICS_TRANSLATION -> lyricsTranslationEnabled
            AiFeatureId.QUEUE_CONTINUE -> queueContinueEnabled
            AiFeatureId.ANNUAL_INSIGHTS -> annualInsightsEnabled
            AiFeatureId.AI_ASSISTANT -> aiAssistantEnabled
        }
    }

    /** 查询指定 AI 功能的综合就绪状态 */
    fun featureStatus(feature: AiFeatureId): AiFeatureStatus {
        if (!enabled) return AiFeatureStatus.DISABLED_BY_MASTER
        val selfEnabled = when (feature) {
            AiFeatureId.KARAOKE_ALIGNMENT -> karaokeAlignmentEnabled
            AiFeatureId.A2UI_DJ_DESK -> a2uiEnabled
            AiFeatureId.AI_SEARCH -> aiSearchEnabled
            AiFeatureId.LYRICS_TRANSLATION -> lyricsTranslationEnabled
            AiFeatureId.QUEUE_CONTINUE -> queueContinueEnabled
            AiFeatureId.ANNUAL_INSIGHTS -> annualInsightsEnabled
            AiFeatureId.AI_ASSISTANT -> aiAssistantEnabled
        }
        if (!selfEnabled) return AiFeatureStatus.DISABLED_BY_FEATURE
        if (!hasValidCredentials() || effectiveModelFor(feature).isBlank()) {
            return AiFeatureStatus.NOT_CONFIGURED
        }
        return AiFeatureStatus.READY
    }

    /** 指定 AI 功能是否已就绪（总开关开 + 功能开关开 + 凭证与模型有效） */
    fun isFeatureReady(feature: AiFeatureId): Boolean =
        featureStatus(feature) == AiFeatureStatus.READY

    /** 获取指定 AI 功能生效的模型标识符（优先使用功能专用覆写，否则回落到全局模型） */
    fun effectiveModelFor(feature: AiFeatureId): String = when (feature) {
        AiFeatureId.KARAOKE_ALIGNMENT -> karaokeAlignmentModel.trim().ifEmpty { model.trim() }
        AiFeatureId.A2UI_DJ_DESK -> model.trim()
        AiFeatureId.AI_SEARCH -> aiSearchModel.trim().ifEmpty { model.trim() }
        AiFeatureId.LYRICS_TRANSLATION -> lyricsTranslationModel.trim().ifEmpty { model.trim() }
        AiFeatureId.QUEUE_CONTINUE -> queueContinueModel.trim().ifEmpty { model.trim() }
        AiFeatureId.ANNUAL_INSIGHTS -> annualInsightsModel.trim().ifEmpty { model.trim() }
        AiFeatureId.AI_ASSISTANT -> aiAssistantModel.trim().ifEmpty { model.trim() }
    }

    /** 更新指定 AI 功能的开关状态并返回新配置 */
    fun withFeatureEnabled(feature: AiFeatureId, featureEnabled: Boolean): AiConfig = when (feature) {
        AiFeatureId.KARAOKE_ALIGNMENT -> copy(karaokeAlignmentEnabled = featureEnabled)
        AiFeatureId.A2UI_DJ_DESK -> copy(a2uiEnabled = featureEnabled)
        AiFeatureId.AI_SEARCH -> copy(aiSearchEnabled = featureEnabled)
        AiFeatureId.LYRICS_TRANSLATION -> copy(lyricsTranslationEnabled = featureEnabled)
        AiFeatureId.QUEUE_CONTINUE -> copy(queueContinueEnabled = featureEnabled)
        AiFeatureId.ANNUAL_INSIGHTS -> copy(annualInsightsEnabled = featureEnabled)
        AiFeatureId.AI_ASSISTANT -> copy(aiAssistantEnabled = featureEnabled)
    }
}

/**
 * AI 模型生成测试的执行结果。
 */
@Serializable
data class GenerationTestResult(
    /** 测试是否成功 */
    val success: Boolean,
    /** 模型实际返回的文本或 A2UI 结构内容 */
    val content: String,
    /** 执行测试的模型标识符 */
    val model: String,
    /** 首字返回延迟 (Time to First Token, ms) */
    val firstTokenLatencyMs: Long,
    /** 完整响应总耗时 (ms) */
    val totalLatencyMs: Long,
    /** 失败时的错误详情 */
    val errorMessage: String? = null,
)


/**
 * [AiConfigManager.quickSetup] 的结果：连通延迟与探测到的能力。
 */
data class AiSetupResult(
    val latencyMs: Long,
    val availableModels: List<String>,
    /** 自动采用的向量化模型（未自动采用时为 null） */
    val autoEmbeddingModel: String?,
    /** 服务商列表里探测到的音频输入模型 */
    val audioCapableModel: String?,
    /** 该服务商是否可能支持音频输入（逐字对齐依赖） */
    val supportsAudioInput: Boolean,
)
