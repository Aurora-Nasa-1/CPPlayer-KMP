package cp.player.core.ai

import kotlinx.serialization.Serializable

/**
 * AI 服务支持的协议格式（控制实际请求的端点路径、鉴权头与消息格式）。
 */
@Serializable
enum class AiApiFormat(val displayName: String) {
    /** 自动按供应商预设或 Base URI 推断（默认，兼容历史配置） */
    AUTO("自动识别"),
    /** OpenAI 兼容协议（`/chat/completions`、`/responses`、`Authorization: Bearer`） */
    OPENAI("OpenAI 兼容"),
    /** Anthropic Claude 原生 Messages API（`/v1/messages`、`x-api-key`、`anthropic-version`） */
    ANTHROPIC("Claude (Anthropic Messages)"),
    /** Google Gemini 原生 API（`:generateContent`、`x-goog-api-key`） */
    GEMINI_NATIVE("Gemini 原生"),
}

/**
 * AI 服务支持的推理强度档位（参考 RikkaHub，跨 OpenAI / Claude / Gemini 映射）。
 */
@Serializable
enum class AiReasoningEffort(
    val displayName: String,
    val shortLabel: String,
    val description: String,
    val openAiWireValue: String? = null,
    val anthropicBudgetTokens: Int? = null,
    val geminiThinkingBudget: Int? = null,
) {
    AUTO(
        displayName = "默认（自动）",
        shortLabel = "自动",
        description = "不显式覆盖，由模型按默认策略决定",
        openAiWireValue = null,
        anthropicBudgetTokens = null,
        geminiThinkingBudget = null,
    ),
    OFF(
        displayName = "关闭思考",
        shortLabel = "关",
        description = "关闭推理/思考以获得更快响应",
        openAiWireValue = "none",
        anthropicBudgetTokens = 0,
        geminiThinkingBudget = 0,
    ),
    LOW(
        displayName = "低",
        shortLabel = "低",
        description = "轻量思考，适合简单问答与翻译",
        openAiWireValue = "low",
        anthropicBudgetTokens = 2048,
        geminiThinkingBudget = 1024,
    ),
    MEDIUM(
        displayName = "中",
        shortLabel = "中",
        description = "均衡思考深度与响应延迟",
        openAiWireValue = "medium",
        anthropicBudgetTokens = 8192,
        geminiThinkingBudget = 4096,
    ),
    HIGH(
        displayName = "高",
        shortLabel = "高",
        description = "深度推理，适合复杂规划与多步工具调用",
        openAiWireValue = "high",
        anthropicBudgetTokens = 16384,
        geminiThinkingBudget = 8192,
    ),
    XHIGH(
        displayName = "极高",
        shortLabel = "极高",
        description = "最大化思考预算，耗时与 Token 消耗更高",
        openAiWireValue = "xhigh",
        anthropicBudgetTokens = 32768,
        geminiThinkingBudget = 24576,
    );
}

/**
 * 用户自定义保存的供应商预设（支持多中转/多账号并存与一键切换）。
 */
@Serializable
data class AiProviderPreset(
    val id: String,
    val name: String,
    val provider: AiProviderType = AiProviderType.CUSTOM,
    val apiFormat: AiApiFormat = AiApiFormat.AUTO,
    val baseUri: String = AiProviderType.CUSTOM.defaultBaseUri,
    val apiKey: String = "",
    val model: String = AiProviderType.CUSTOM.defaultModel,
    /** 手动添加或拉取后保存的模型列表 */
    val models: List<String> = emptyList(),
    /** 是否优先使用 OpenAI Responses API (`/responses`) */
    val useResponsesApi: Boolean = false,
    /** 自定义最大上下文窗口（tokens，0 表示使用默认值） */
    val maxContextTokens: Int = 0,
    /** 该预设的默认推理强度 */
    val reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
)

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
    CLAUDE(
        displayName = "Claude (Anthropic)",
        defaultBaseUri = "https://api.anthropic.com/v1",
        defaultModel = "claude-sonnet-4-5",
        presetModels = listOf(
            "claude-sonnet-4-5",
            "claude-opus-4-5",
            "claude-haiku-4-5",
            "claude-3-7-sonnet-latest",
            "claude-3-5-sonnet-latest",
            "claude-3-5-haiku-latest",
        ),
        note = "Anthropic Claude 原生 Messages API，支持工具调用与流式输出，亦兼容第三方 Claude 中转端点",
        supportsAudioInput = false,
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
            "claude-sonnet-4-5",
            "claude-3-5-sonnet-latest",
        ),
        note = "兼容 OpenAI / Anthropic Messages / Gemini 协议的第三方中转或私有部署端点",
        supportsAudioInput = true,
    );
}

/** MCP 传输方式。 */
@Serializable
enum class McpTransportType(val label: String) {
    STREAMABLE_HTTP("Streamable HTTP"),
    STDIO("本地命令 (Stdio)"),
}

/** MCP Server 挂载范围。 */
@Serializable
enum class McpServerScope(val label: String) {
    ASSISTANT("AI 助手"),
    AI_SEARCH("AI 搜索"),
    BOTH("助手与搜索"),
}

/** 单个外部 MCP Server 配置（支持多服务并存，默认懒加载零底座税）。 */
@Serializable
data class McpServerConfig(
    val id: String,
    val name: String,
    val alias: String = "",
    val enabled: Boolean = true,
    val transport: McpTransportType = McpTransportType.STREAMABLE_HTTP,
    val serverUrl: String = "",
    val authToken: String = "",
    val command: String = "",
    val args: List<String> = emptyList(),
    val scope: McpServerScope = McpServerScope.BOTH,
    /** 是否信任工具声明的 `annotations.readOnlyHint = true`（关闭时远端工具一律按 MUTATION 审批） */
    val trustReadOnlyHint: Boolean = true,
    val description: String = "",
) {
    fun effectiveAlias(): String {
        val raw = alias.trim().ifBlank { name.trim() }.ifBlank { id }
        return raw.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_').ifBlank { "server" }.take(24)
    }

    fun isConfigured(): Boolean = when (transport) {
        McpTransportType.STREAMABLE_HTTP -> {
            val url = serverUrl.trim()
            enabled && (url.startsWith("http://") || url.startsWith("https://"))
        }
        McpTransportType.STDIO -> enabled && command.trim().isNotEmpty()
    }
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
    /** 接口协议格式（默认 AUTO 自动按供应商与 Base URI 推断） */
    val apiFormat: AiApiFormat = AiApiFormat.AUTO,
    /** 接口基地址 (Base URI) */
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
    /** 自定义最大上下文窗口（tokens，0 表示默认自动策略） */
    val maxContextTokens: Int = 0,
    /** 全局推理强度（参考 RikkaHub：自动 / 关 / 低 / 中 / 高 / 极高） */
    val reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
    /** 当前端点手动添加或保存的模型 ID 列表 */
    val customModels: List<String> = emptyList(),
    /** 当前激活的用户自定义预设 ID（空串表示内置预设） */
    val activePresetId: String = "",
    /** 用户自己创建的供应商预设列表 */
    val customPresets: List<AiProviderPreset> = emptyList(),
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
    /** 多 MCP Server 配置列表（为空时自动兼容旧的 `aiSearchMcp*` 单服务配置） */
    val mcpServers: List<McpServerConfig> = emptyList(),
    /** AI 助手：允许加载本地 `SKILL.md` 技能 */
    val aiAssistantSkillsEnabled: Boolean = true,
    /** AI 助手：允许读取/编辑授权的外部文件与工作区目录 */
    val aiAssistantFilesEnabled: Boolean = true,
    /** AI 助手：允许桌面端执行非交互命令检查（`run_checks` / `apply_edits(verify)`，危险命令强确认） */
    val aiAssistantShellEnabled: Boolean = true,
    /** AI 助手：允许运行 QuickJS 沙箱脚本（纯计算默认免打扰，有超时与内存限额） */
    val aiAssistantJsEnabled: Boolean = true,
    /** AI 助手：JS 沙箱单次执行超时时间（秒，范围 1..15） */
    val aiAssistantJsTimeoutSec: Int = 5,
    /** AI 助手：已持久授权的外部工作区目录列表 */
    val aiAssistantWorkspaceRoots: List<String> = emptyList(),
    /** AI 助手：启用 API 原生工具调用（function calling / tool_use） */
    val aiAssistantNativeToolsEnabled: Boolean = true,
    /** AI 助手：启用提示词工具调用（XML/JSON 动作协议；关闭原生或端点不支持时使用） */
    val aiAssistantPromptToolsEnabled: Boolean = true,
    /** 启用 Prompt Caching（Claude `cache_control: ephemeral` 等），显著降低多步 Agent 延迟与费用 */
    val promptCachingEnabled: Boolean = true,
    /** OpenAI Responses API 多轮状态串联（使用 `previous_response_id`，关闭时为无状态传输） */
    val openAiResponsesChainingEnabled: Boolean = false,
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

    /** 解析实际生效的协议格式（AUTO 时按供应商与 Base URI 推断）。 */
    fun effectiveApiFormat(): AiApiFormat = when (apiFormat) {
        AiApiFormat.AUTO -> inferApiFormat(provider, normalizedBaseUri())
        else -> apiFormat
    }

    /** 当前配置是否应走 Anthropic Claude 原生 Messages API。 */
    fun isClaudeNative(): Boolean = effectiveApiFormat() == AiApiFormat.ANTHROPIC

    /** 当前配置是否应走 Google Gemini 原生 generateContent API。 */
    fun isGeminiNative(): Boolean = effectiveApiFormat() == AiApiFormat.GEMINI_NATIVE

    /** 当前激活的自定义预设（未选用自定义预设时为 null）。 */
    fun activeCustomPreset(): AiProviderPreset? =
        activePresetId.takeIf { it.isNotBlank() }?.let { id -> customPresets.firstOrNull { it.id == id } }

    /** 生效的最大上下文窗口（tokens；0 或负数时返回 null）。 */
    fun effectiveMaxContextTokens(): Int? = maxContextTokens.takeIf { it > 0 }

    /** 合并后的可用模型列表（自定义/已保存模型优先，随后为当前模型与预设推荐）。 */
    fun allAvailableModels(fetched: List<String> = emptyList()): List<String> =
        (customModels + fetched + model + provider.presetModels)
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()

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
        return (aiSearchMcpEnabled && (url.startsWith("http://") || url.startsWith("https://"))) ||
            effectiveMcpServers(McpServerScope.AI_SEARCH).isNotEmpty()
    }

    /** 获取合并并去重后的有效 MCP Server 列表（兼容旧 `aiSearchMcp*` 单地址字段）。 */
    fun effectiveMcpServers(scope: McpServerScope? = null): List<McpServerConfig> {
        val list = ArrayList<McpServerConfig>()
        list.addAll(mcpServers.filter { it.enabled })
        val legacyUrl = aiSearchMcpServerUrl.trim()
        if (aiSearchMcpEnabled && (legacyUrl.startsWith("http://") || legacyUrl.startsWith("https://"))) {
            val dup = list.any { it.serverUrl.trim().equals(legacyUrl, ignoreCase = true) }
            if (!dup) {
                list.add(
                    McpServerConfig(
                        id = "legacy_search_mcp",
                        name = "默认搜索 MCP",
                        alias = "search_mcp",
                        enabled = true,
                        transport = McpTransportType.STREAMABLE_HTTP,
                        serverUrl = legacyUrl,
                        authToken = aiSearchMcpAuthToken.trim(),
                        scope = McpServerScope.BOTH,
                        description = "兼容旧配置挂载的外部 MCP 服务",
                    ),
                )
            }
        }
        return if (scope == null) {
            list.filter { it.isConfigured() }
        } else {
            list.filter { it.isConfigured() && (it.scope == McpServerScope.BOTH || it.scope == scope) }
        }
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
