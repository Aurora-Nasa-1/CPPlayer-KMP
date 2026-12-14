package cp.player.app.i18n

import cp.player.core.ai.AiProviderType

/**
 * AI 接入与 A2UI 生成式界面的文案。
 *
 * 单独成组的原因：这批文案同时被三处消费 —— 设置页、播放器「私人 DJ 台」弹层、
 * 以及运行期的生成状态（`A2uiRuntime` 在组合外写状态行）。三者必须用同一套说法，
 * 否则「私人 DJ 台」在入口、标题和空态里会出现三种叫法。
 */
interface AiStrings {
    // —— 设置入口 ——
    val settingsTitle: String
    val settingsSubtitle: String

    // —— 设置页总览 ——
    val settingsIntro: String
    val heroNoKey: String
    val heroDisabled: String
    fun heroSubtitle(provider: String, baseUri: String): String
    val sectionMaster: String
    val masterTitle: String
    val masterNote: String

    // —— 接口与模型 ——
    val sectionConnection: String
    val providerTitle: String
    fun providerName(provider: AiProviderType): String
    fun providerNote(provider: AiProviderType): String
    val baseUriTitle: String
    val baseUriNote: String
    val baseUriRequired: String
    val apiKeyTitle: String
    val apiKeyNote: String
    val modelTitle: String
    val fetchModels: String
    val fetchingModels: String
    val fetchModelsNote: String
    val fetchModelsFailed: String

    // —— 生成偏好与行为 ——
    val sectionGeneration: String
    val temperatureTitle: String
    val temperatureNote: String
    val sectionBehavior: String
    val streamTitle: String
    val streamNote: String
    val offlineTitle: String
    val offlineNote: String
    val motionTitle: String
    val motionNote: String
    val hapticTitle: String
    val hapticNote: String

    // —— AI 功能中心（多功能化开关） ——
    val sectionFeatures: String
    val karaokeAlignmentTitle: String
    val karaokeAlignmentNote: String
    val karaokeAlignmentSkipExistingTitle: String
    val karaokeAlignmentSkipExistingNote: String
    val karaokeAlignmentModelTitle: String
    val karaokeAlignmentModelNote: String
    val karaokeAlignmentClearCache: String
    fun karaokeAlignmentCacheNote(cachedCount: Int): String
    fun karaokeAlignmentCacheCleared(removedCount: Int): String
    fun karaokeAlignmentStatusAligning(trackTitle: String, model: String): String
    fun karaokeAlignmentStatusSucceeded(
        trackTitle: String,
        model: String,
        alignedLines: Int,
        totalLines: Int,
        elapsedMs: Long,
        fromCache: Boolean,
    ): String
    fun karaokeAlignmentStatusSkipped(trackTitle: String, reason: String): String
    fun karaokeAlignmentStatusFailed(trackTitle: String, reason: String): String
    val a2uiFeatureTitle: String
    val a2uiFeatureNote: String

    // —— 诊断 ——
    val sectionDiagnostics: String
    val debugLoggingTitle: String
    val debugLoggingNote: String
    val testConnection: String
    val testingConnection: String
    val testConnectionNote: String
    fun testConnectionSucceeded(latencyMs: Long): String
    val testConnectionFailed: String
    val runGenerationTest: String
    val runningGenerationTest: String
    val generationTestNote: String
    fun generationTestSummary(model: String, firstTokenMs: Long, totalMs: Long): String
    val generationTestFailed: String
    val debugSectionTitle: String
    val debugClearLogs: String
    val debugCopyRaw: String
    val debugCopied: String
    val debugShowPrompt: String
    val debugHidePrompt: String
    val debugEmpty: String
    val debugRawResponseLabel: String
    val debugPromptLabel: String
    val djRawOutputTitle: String

    // —— 私人 DJ 台 ——
    val djDeskTitle: String
    val djDeskEntryNote: String
    val djNowPlayingFallback: String
    val djPlayNow: String
    val djPlayNext: String
    val djFindSimilar: String
    val djAskAi: String
    fun djAskAiPrompt(title: String, artist: String): String
    fun djFindSimilarPrompt(title: String, artist: String): String
    val djAiSectionTitle: String
    val djSoundTitle: String
    val djEqVocal: String
    val djEqNight: String
    val djEqFlat: String
    val djQueueTitle: String
    val djPlay: String
    val djEnqueue: String
    val djEmptyNoTrack: String
    val djEmptyDisabled: String
    val djGenerating: String

    // —— 本地编排 Surface ——
    fun djSynthTitle(prompt: String): String
    val djSynthSearchedIntro: String
    val djSynthContextIntro: String
    val djSynthNowTitle: String
    val djSynthRecommendedTitle: String
    val djSynthEmptyTracks: String
    val djSynthSearchAction: String

    // —— 运行状态 ——
    val statusPromptRequired: String
    val statusDisabled: String
    val statusPreparing: String
    val statusNoKeyOfflineDisabled: String
    val statusLocalSearching: String
    fun statusConnecting(provider: String): String
    val statusReceiving: String
    val statusOnlineFallback: String
    val statusNoSurfaceFallback: String
    val statusNoSurface: String
    fun statusReceived(count: Int): String
    val statusFailed: String
    val statusParseFailed: String

    // —— 动作反馈 ——
    val actionPlayStarted: String
    fun actionPlayStartedCount(count: Int): String
    val actionEnqueued: String
    fun actionEnqueuedCount(count: Int): String
    fun actionEqApplied(preset: String): String

    /** 供 A2UI 系统提示词声明「界面文案该用哪种语言、哪些措辞不要出现」。 */
    val interfaceLanguageDirective: String
}

object AiStringsZh : AiStrings {
    override val settingsTitle = "AI 服务"
    override val settingsSubtitle = "中心化模型接入 · 多模态逐字歌词对齐与智能功能"

    override val settingsIntro =
        "此处集中管理全局 AI 接口、密钥与默认模型，下方各智能功能共享同一套凭证与端点配置。" +
            "预设仅负责填入基地址与推荐模型，之后仍可按需手动修改。"
    override val heroNoKey = "等待填写 API Key"
    override val heroDisabled = "AI 服务已关闭"
    override fun heroSubtitle(provider: String, baseUri: String) = "$provider · $baseUri"
    override val sectionMaster = "总开关"
    override val masterTitle = "启用 AI 服务"
    override val masterNote = "关闭后将暂停所有 AI 功能与模型请求"

    override val sectionConnection = "接口与模型"
    override val providerTitle = "接口预设"
    override fun providerName(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "OpenAI"
        AiProviderType.DEEPSEEK -> "DeepSeek"
        AiProviderType.GEMINI -> "Gemini"
        AiProviderType.OLLAMA -> "Ollama"
        AiProviderType.CUSTOM -> "自定义端点"
    }
    override fun providerNote(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "OpenAI 官方端点，兼容 GPT 系列"
        AiProviderType.DEEPSEEK -> "DeepSeek 官方端点，中文与乐理表现稳定"
        AiProviderType.GEMINI -> "Google Gemini 的 OpenAI 兼容端点，长上下文"
        AiProviderType.OLLAMA -> "本机运行的离线模型，不需要外部网络"
        AiProviderType.CUSTOM -> "任意兼容 OpenAI 规范的第三方或私有端点"
    }
    override val baseUriTitle = "基地址"
    override val baseUriNote = "OpenAI 兼容端点，例如 https://api.openai.com/v1"
    override val baseUriRequired = "请输入接口基地址"
    override val apiKeyTitle = "API Key"
    override val apiKeyNote = "只保存在本机私有存储，不会上传"
    override val modelTitle = "模型"
    override val fetchModels = "获取模型列表"
    override val fetchingModels = "获取模型中"
    override val fetchModelsNote = "从当前端点读取可用模型，失败时回退到内置推荐"
    override val fetchModelsFailed = "获取模型列表失败"

    override val sectionGeneration = "生成偏好"
    override val temperatureTitle = "Temperature"
    override val temperatureNote = "数值越高，编排越自由；越低越贴近固定结构"
    override val sectionBehavior = "行为"
    override val streamTitle = "流式输出"
    override val streamNote = "边接收边解析输出消息，首屏响应更快"
    override val offlineTitle = "无 Key 时用真实曲目编排"
    override val offlineNote = "未配置密钥或在线失败时，只从当前音源的真实结果编排，不生成假曲目"
    override val motionTitle = "界面动效"
    override val motionNote = "关闭后不再播放 A2UI 结构切换动画"
    override val hapticTitle = "触觉反馈"
    override val hapticNote = "播放、入队与声场动作的确认反馈（仅支持的设备）"

    override val sectionFeatures = "AI 功能开关"
    override val karaokeAlignmentTitle = "多模态逐字歌词高精度对齐"
    override val karaokeAlignmentNote =
        "将歌曲音频与行级歌词发往多模态模型（如 Gemini / GPT-4o Audio），按实际人声切分毫秒级卡拉 OK 逐字时间戳"
    override val karaokeAlignmentSkipExistingTitle = "跳过已有原生逐字歌词"
    override val karaokeAlignmentSkipExistingNote =
        "曲目已包含 TTML / YRC 等原生逐字时间轴时不重复请求模型"
    override val karaokeAlignmentModelTitle = "对齐专用模型（可选）"
    override val karaokeAlignmentModelNote =
        "留空则复用上方全局模型；若主模型不支持音频，可在此单独指定如 gemini-2.5-flash"
    override val karaokeAlignmentClearCache = "清除逐字对齐缓存"
    override fun karaokeAlignmentCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "已缓存 $cachedCount 首曲目的 AI 对齐结果，重播免重复计费"
        else "当前暂无本地对齐缓存"
    override fun karaokeAlignmentCacheCleared(removedCount: Int) =
        "已清除 $removedCount 条 AI 逐字对齐缓存"
    override fun karaokeAlignmentStatusAligning(trackTitle: String, model: String) =
        "正在使用 $model 对齐《$trackTitle》的逐字歌词…"
    override fun karaokeAlignmentStatusSucceeded(
        trackTitle: String,
        model: String,
        alignedLines: Int,
        totalLines: Int,
        elapsedMs: Long,
        fromCache: Boolean,
    ) = if (fromCache) {
        "已命中《$trackTitle》的对齐缓存（$alignedLines/$totalLines 行 · $model）"
    } else {
        "《$trackTitle》逐字对齐完成：$alignedLines/$totalLines 行 · $model · ${elapsedMs}ms"
    }
    override fun karaokeAlignmentStatusSkipped(trackTitle: String, reason: String) =
        "已跳过《$trackTitle》：$reason"
    override fun karaokeAlignmentStatusFailed(trackTitle: String, reason: String) =
        "《$trackTitle》逐字对齐失败：$reason"
    override val a2uiFeatureTitle = "私人 DJ 台（A2UI）"
    override val a2uiFeatureNote = "在播放器更多操作中生成式编排相似推荐、解读与声场"

    override val sectionDiagnostics = "诊断"
    override val debugLoggingTitle = "AI 调试模式（输出原文）"
    override val debugLoggingNote = "开启后向控制台输出调用日志，并在 DJ 台与设置页内展示模型返回的原始文本（原文）"
    override val testConnection = "测试连接"
    override val testingConnection = "测试中"
    override val testConnectionNote = "检查认证、配额与端点延迟"
    override fun testConnectionSucceeded(latencyMs: Long) = "连接成功 · ${latencyMs}ms"
    override val testConnectionFailed = "连接失败"
    override val runGenerationTest = "生成测试"
    override val runningGenerationTest = "发送中"
    override val generationTestNote = "检查模型是否能按 A2UI 结构返回内容"
    override fun generationTestSummary(model: String, firstTokenMs: Long, totalMs: Long) =
        "$model · 首字 ${firstTokenMs}ms · 总计 ${totalMs}ms"
    override val generationTestFailed = "生成测试失败"
    override val debugSectionTitle = "最近 AI 调用原文"
    override val debugClearLogs = "清空记录"
    override val debugCopyRaw = "复制原文"
    override val debugCopied = "已复制原文"
    override val debugShowPrompt = "查看提示词"
    override val debugHidePrompt = "收起提示词"
    override val debugEmpty = "暂无 AI 调用记录"
    override val debugRawResponseLabel = "模型返回原文"
    override val debugPromptLabel = "发送提示词"
    override val djRawOutputTitle = "调试原文（模型输出）"

    override val djDeskTitle = "私人 DJ 台"
    override val djDeskEntryNote = "A2UI 实时编排 · 歌曲解读 · 队列与声场"
    override val djNowPlayingFallback = "正在播放"
    override val djPlayNow = "立即播放"
    override val djPlayNext = "下一首播放"
    override val djFindSimilar = "找相似"
    override val djAskAi = "让 AI 解读这首歌"
    override fun djAskAiPrompt(title: String, artist: String) =
        "请从编曲、声场、情绪和适合的聆听场景出发，解读《$title》（$artist）。不要编造曲目数据。"
    override fun djFindSimilarPrompt(title: String, artist: String) =
        "请围绕《$title》（$artist）的听感，从当前音源里找几首真正相似、可以直接播放的曲目。不要编造曲目。"
    override val djAiSectionTitle = "AI 解读与编排"
    override val djSoundTitle = "快速声场"
    override val djEqVocal = "人声"
    override val djEqNight = "夜间"
    override val djEqFlat = "平直"
    override val djQueueTitle = "队列接下来"
    override val djPlay = "播放"
    override val djEnqueue = "加入队列"
    override val djEmptyNoTrack = "暂无播放曲目。先播放一首歌，再打开私人 DJ 台。"
    override val djEmptyDisabled = "AI 生成式界面已在设置中关闭。"
    override val djGenerating = "正在生成"

    override fun djSynthTitle(prompt: String) = "为「$prompt」编排"
    override val djSynthSearchedIntro = "以下曲目来自当前音源的真实搜索结果，可直接播放或加入队列。"
    override val djSynthContextIntro =
        "已读取当前播放上下文；没有检索到新的真实曲目时只提供搜索入口，不会生成假曲目。"
    override val djSynthNowTitle = "当前播放"
    override val djSynthRecommendedTitle = "推荐曲目"
    override val djSynthEmptyTracks = "当前音源没有返回可播放曲目。可以继续搜索，或换一个音源后再试。"
    override val djSynthSearchAction = "用这个描述去搜索"

    override val statusPromptRequired = "请输入听歌场景"
    override val statusDisabled = "AI 生成式界面已在设置中关闭"
    override val statusPreparing = "正在准备 A2UI 上下文"
    override val statusNoKeyOfflineDisabled = "未配置 API Key，且无 Key 编排已关闭"
    override val statusLocalSearching = "未配置 API Key，正在从真实音乐库检索并编排"
    override fun statusConnecting(provider: String) = "正在连接 $provider"
    override val statusReceiving = "正在接收 A2UI v0.9 消息"
    override val statusOnlineFallback = "在线推理失败，已回退到真实曲目本地编排"
    override val statusNoSurfaceFallback = "模型未返回可渲染界面，已改用真实曲目本地编排"
    override val statusNoSurface = "没有收到可渲染的 A2UI v0.9 消息"
    override fun statusReceived(count: Int) = "已接收 $count 条 A2UI 消息"
    override val statusFailed = "生成失败"
    override val statusParseFailed = "无法解析 A2UI 消息"

    override val actionPlayStarted = "开始播放所选曲目"
    override fun actionPlayStartedCount(count: Int) = "已开始播放 $count 首曲目"
    override val actionEnqueued = "已加入播放队列"
    override fun actionEnqueuedCount(count: Int) = "已加入 $count 首曲目"
    override fun actionEqApplied(preset: String) = "已应用 $preset 声场"

    override val interfaceLanguageDirective =
        "界面文案必须使用简体中文，简洁、可扫读；不要写“模拟”“假数据”之类的占位内容。"
}

object AiStringsEn : AiStrings {
    override val settingsTitle = "AI Services"
    override val settingsSubtitle = "Centralized model access · multimodal karaoke alignment & smart features"

    override val settingsIntro =
        "Configure your AI endpoint, API key and default model in one place. " +
            "All AI features below share these credentials. Presets only populate a base URI and suggested model; both remain editable."
    override val heroNoKey = "Waiting for an API key"
    override val heroDisabled = "AI services are off"
    override fun heroSubtitle(provider: String, baseUri: String) = "$provider · $baseUri"
    override val sectionMaster = "Master switch"
    override val masterTitle = "Enable AI services"
    override val masterNote = "When off, all AI features pause model requests"

    override val sectionConnection = "Endpoint & model"
    override val providerTitle = "Endpoint preset"
    override fun providerName(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "OpenAI"
        AiProviderType.DEEPSEEK -> "DeepSeek"
        AiProviderType.GEMINI -> "Gemini"
        AiProviderType.OLLAMA -> "Ollama"
        AiProviderType.CUSTOM -> "Custom endpoint"
    }
    override fun providerNote(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "Official OpenAI endpoint, GPT model family"
        AiProviderType.DEEPSEEK -> "Official DeepSeek endpoint, solid Chinese and music knowledge"
        AiProviderType.GEMINI -> "Google Gemini's OpenAI-compatible endpoint, long context"
        AiProviderType.OLLAMA -> "Models running locally; no external network needed"
        AiProviderType.CUSTOM -> "Any third-party or private endpoint that follows the OpenAI spec"
    }
    override val baseUriTitle = "Base URI"
    override val baseUriNote = "OpenAI-compatible endpoint, e.g. https://api.openai.com/v1"
    override val baseUriRequired = "Enter the endpoint base URI"
    override val apiKeyTitle = "API key"
    override val apiKeyNote = "Stored only in this device's private storage"
    override val modelTitle = "Model"
    override val fetchModels = "Fetch model list"
    override val fetchingModels = "Fetching models"
    override val fetchModelsNote = "Read models from the endpoint; falls back to built-in suggestions"
    override val fetchModelsFailed = "Could not fetch the model list"

    override val sectionGeneration = "Generation"
    override val temperatureTitle = "Temperature"
    override val temperatureNote = "Higher values allow freer layouts; lower values stay closer to a fixed structure"
    override val sectionBehavior = "Behavior"
    override val streamTitle = "Streaming"
    override val streamNote = "Parse streaming tokens as they arrive for a faster response"
    override val offlineTitle = "Arrange real tracks without a key"
    override val offlineNote =
        "Without a key, or when the online request fails, arrange only real results from the active provider"
    override val motionTitle = "Surface motion"
    override val motionNote = "Turn off to disable A2UI structure transitions"
    override val hapticTitle = "Haptic feedback"
    override val hapticNote = "Confirmation feedback for playback, queue and sound-field actions where supported"

    override val sectionFeatures = "AI features"
    override val karaokeAlignmentTitle = "Multimodal karaoke alignment"
    override val karaokeAlignmentNote =
        "Send track audio and line-level lyrics to a multimodal model (e.g. Gemini / GPT-4o Audio) for millisecond word-by-word timing"
    override val karaokeAlignmentSkipExistingTitle = "Skip tracks with native word timing"
    override val karaokeAlignmentSkipExistingNote =
        "Do not call the model when TTML or YRC already provides word-level karaoke timing"
    override val karaokeAlignmentModelTitle = "Alignment model override (optional)"
    override val karaokeAlignmentModelNote =
        "Leave blank to use the global model above, or specify an audio-capable model such as gemini-2.5-flash"
    override val karaokeAlignmentClearCache = "Clear karaoke alignment cache"
    override fun karaokeAlignmentCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "$cachedCount track alignments cached locally to avoid repeat token usage"
        else "No cached AI karaoke alignments yet"
    override fun karaokeAlignmentCacheCleared(removedCount: Int) =
        "Cleared $removedCount cached AI karaoke alignments"
    override fun karaokeAlignmentStatusAligning(trackTitle: String, model: String) =
        "Aligning \"$trackTitle\" with $model..."
    override fun karaokeAlignmentStatusSucceeded(
        trackTitle: String,
        model: String,
        alignedLines: Int,
        totalLines: Int,
        elapsedMs: Long,
        fromCache: Boolean,
    ) = if (fromCache) {
        "Loaded cached alignment for \"$trackTitle\" ($alignedLines/$totalLines lines · $model)"
    } else {
        "Aligned \"$trackTitle\": $alignedLines/$totalLines lines · $model · ${elapsedMs}ms"
    }
    override fun karaokeAlignmentStatusSkipped(trackTitle: String, reason: String) =
        "Skipped \"$trackTitle\": $reason"
    override fun karaokeAlignmentStatusFailed(trackTitle: String, reason: String) =
        "Alignment failed for \"$trackTitle\": $reason"
    override val a2uiFeatureTitle = "Private DJ desk (A2UI)"
    override val a2uiFeatureNote = "Generate track notes, recommendations and quick sound-field cards in the player sheet"

    override val sectionDiagnostics = "Diagnostics"
    override val debugLoggingTitle = "AI debug mode (raw output)"
    override val debugLoggingNote = "Log requests to console and display the raw unmodified model output in Settings and DJ desk"
    override val testConnection = "Test connection"
    override val testingConnection = "Testing"
    override val testConnectionNote = "Check authentication, quota and endpoint latency"
    override fun testConnectionSucceeded(latencyMs: Long) = "Connected · ${latencyMs}ms"
    override val testConnectionFailed = "Connection failed"
    override val runGenerationTest = "Test generation"
    override val runningGenerationTest = "Sending"
    override val generationTestNote = "Check whether the model can answer in the A2UI structure"
    override fun generationTestSummary(model: String, firstTokenMs: Long, totalMs: Long) =
        "$model · first token ${firstTokenMs}ms · total ${totalMs}ms"
    override val generationTestFailed = "Generation test failed"
    override val debugSectionTitle = "Recent AI raw output"
    override val debugClearLogs = "Clear logs"
    override val debugCopyRaw = "Copy raw"
    override val debugCopied = "Copied raw output"
    override val debugShowPrompt = "Show prompt"
    override val debugHidePrompt = "Hide prompt"
    override val debugEmpty = "No AI calls recorded yet"
    override val debugRawResponseLabel = "Raw model response"
    override val debugPromptLabel = "Prompt sent"
    override val djRawOutputTitle = "Debug raw output"

    override val djDeskTitle = "Private DJ desk"
    override val djDeskEntryNote = "Live A2UI arrangement · track notes · queue and sound field"
    override val djNowPlayingFallback = "Now playing"
    override val djPlayNow = "Play now"
    override val djPlayNext = "Play next"
    override val djFindSimilar = "Find similar"
    override val djAskAi = "Ask AI about this track"
    override fun djAskAiPrompt(title: String, artist: String) =
        "Describe \"$title\" by $artist in terms of arrangement, sound stage, mood and listening context. " +
            "Do not invent track data."
    override fun djFindSimilarPrompt(title: String, artist: String) =
        "Find a few genuinely similar, playable tracks from the active provider for \"$title\" by $artist. " +
            "Do not invent tracks."
    override val djAiSectionTitle = "AI notes & arrangement"
    override val djSoundTitle = "Quick sound field"
    override val djEqVocal = "Vocal"
    override val djEqNight = "Night"
    override val djEqFlat = "Flat"
    override val djQueueTitle = "Up next"
    override val djPlay = "Play"
    override val djEnqueue = "Add to queue"
    override val djEmptyNoTrack = "Nothing is playing. Start a track before opening the private DJ desk."
    override val djEmptyDisabled = "AI-generated interfaces are disabled in Settings."
    override val djGenerating = "Generating"

    override fun djSynthTitle(prompt: String) = "Arranged for \"$prompt\""
    override val djSynthSearchedIntro =
        "These tracks come from real search results on the active provider. Play them or add them to the queue."
    override val djSynthContextIntro =
        "The current playback context was read. When no new real tracks are found, only a search entry is offered."
    override val djSynthNowTitle = "Now playing"
    override val djSynthRecommendedTitle = "Recommended tracks"
    override val djSynthEmptyTracks =
        "The active provider returned no playable tracks. Search again or switch providers and retry."
    override val djSynthSearchAction = "Search with this description"

    override val statusPromptRequired = "Describe the listening scenario"
    override val statusDisabled = "AI-generated interfaces are disabled in Settings"
    override val statusPreparing = "Preparing the A2UI context"
    override val statusNoKeyOfflineDisabled = "No API key configured, and local arranging is turned off"
    override val statusLocalSearching = "No API key; arranging real results from the music library"
    override fun statusConnecting(provider: String) = "Connecting to $provider"
    override val statusReceiving = "Receiving A2UI v0.9 messages"
    override val statusOnlineFallback = "Online request failed; fell back to real local tracks"
    override val statusNoSurfaceFallback = "The model returned no renderable surface; using real local tracks"
    override val statusNoSurface = "No renderable A2UI v0.9 messages were received"
    override fun statusReceived(count: Int) =
        if (count == 1) "Received 1 A2UI message" else "Received $count A2UI messages"
    override val statusFailed = "Generation failed"
    override val statusParseFailed = "Could not parse the A2UI message"

    override val actionPlayStarted = "Playing the selected track"
    override fun actionPlayStartedCount(count: Int) =
        if (count == 1) "Playing 1 track" else "Playing $count tracks"
    override val actionEnqueued = "Added to the queue"
    override fun actionEnqueuedCount(count: Int) =
        if (count == 1) "Added 1 track to the queue" else "Added $count tracks to the queue"
    override fun actionEqApplied(preset: String) = "Applied the $preset sound field"

    override val interfaceLanguageDirective =
        "Write every user-visible string in English. Keep it concise and scannable, " +
            "and never use placeholder wording such as \"mock\" or \"fake data\"."
}
