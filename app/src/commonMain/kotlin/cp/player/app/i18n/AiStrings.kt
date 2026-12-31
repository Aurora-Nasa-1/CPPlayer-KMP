package cp.player.app.i18n

import cp.player.core.ai.AiApiFormat
import cp.player.core.ai.AiLyricsTargetLanguage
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
    val apiFormatTitle: String
    fun apiFormatName(format: AiApiFormat): String
    fun apiFormatNote(format: AiApiFormat, resolved: AiApiFormat): String
    val baseUriTitle: String
    val baseUriNote: String
    val baseUriRequired: String
    val apiKeyTitle: String
    val apiKeyNote: String
    val modelTitle: String
    val modelCustomTitle: String
    val modelCustomNote: String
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

    // —— AI 歌词翻译 ——
    val lyricsTranslationTitle: String
    val lyricsTranslationNote: String
    val lyricsTranslationAutoTitle: String
    val lyricsTranslationAutoNote: String
    val lyricsTranslationTargetLanguageTitle: String
    fun lyricsTranslationTargetLanguageName(language: AiLyricsTargetLanguage): String
    val lyricsTranslationSkipExistingTitle: String
    val lyricsTranslationSkipExistingNote: String
    val lyricsTranslationModelTitle: String
    val lyricsTranslationModelNote: String
    val lyricsTranslationClearCache: String
    fun lyricsTranslationCacheNote(cachedCount: Int): String
    fun lyricsTranslationCacheCleared(removedCount: Int): String
    fun lyricsTranslationStatusTranslating(trackTitle: String, model: String, targetLang: String): String
    fun lyricsTranslationStatusSucceeded(
        trackTitle: String,
        model: String,
        translatedLines: Int,
        totalLines: Int,
        elapsedMs: Long,
        fromCache: Boolean,
    ): String
    fun lyricsTranslationStatusSkipped(trackTitle: String, reason: String): String
    fun lyricsTranslationStatusFailed(trackTitle: String, reason: String): String
    val lyricsTranslationAction: String
    val lyricsTranslationBadgeRunning: String
    val lyricsTranslationBadgeDone: String
    val lyricsTranslationStarting: String
    fun lyricsTranslationSuccessToast(count: Int): String
    val lyricsTranslationNoNewLinesToast: String
    val lyricsTranslationNoLyrics: String
    val lyricsTranslationNeedConfig: String
    val lyricsTranslationDisabled: String
    val lyricsTranslationFailedToast: String

    // —— AI 曲库搜索（设置项与检索页） ——
    val aiSearchFeatureTitle: String
    val aiSearchFeatureNote: String
    val embeddingBaseUriTitle: String
    val embeddingBaseUriNote: String
    val embeddingApiKeyTitle: String
    val embeddingApiKeyNote: String
    val embeddingModelTitle: String
    val embeddingModelNote: String
    val embeddingDimensionsTitle: String
    val embeddingDimensionsNote: String
    val embeddingDimensionsDefault: String
    val aiSearchModelTitle: String
    val aiSearchModelNote: String
    val aiSearchProfilingTitle: String
    val aiSearchProfilingNote: String
    val aiSearchClearCache: String
    fun aiSearchCacheNote(cachedCount: Int): String
    fun aiSearchIndexCacheNote(cachedCount: Int, vectorCount: Int, profileCount: Int): String
    val aiSearchCacheCleared: String
    val aiSearchModeKeyword: String
    val aiSearchModeAi: String
    val aiSearchHint: String
    val aiSearchEmptyNote: String
    fun aiSearchReadyNote(query: String): String
    val aiSearchAction: String
    val aiSearching: String
    val aiSearchNoResults: String
    val aiSearchError: String
    val aiSearchIncludeOnline: String
    val aiSearchSection: String
    fun aiSearchSectionCount(count: Int): String
    fun aiSearchStatus(
        candidates: Int,
        llmUsed: Boolean,
        llmConfigured: Boolean,
        embeddingUsed: Boolean,
        embeddingConfigured: Boolean,
    ): String
    val aiSearchIntentArtists: String
    val aiSearchIntentStyles: String
    val aiSearchIntentKeywords: String
    val aiSearchIntentMoods: String
    val aiSearchIntentExcludes: String
    val aiSearchIntentEras: String
    val aiSearchIntentLanguages: String
    val aiSearchIntentReferences: String
    val aiSearchMatchedTags: String
    val aiSearchMatchArtist: String
    val aiSearchMatchStyle: String
    val aiSearchMatchMood: String
    val aiSearchMatchKeyword: String
    fun aiSearchSemanticSimilarity(percent: Int): String
    fun aiSearchSource(source: cp.player.app.ai.AiSearchSource): String
    val aiSearchFollowUpTitle: String
    val aiSearchFollowUpHint: String
    val aiSearchFollowUpSend: String
    val aiSearchFollowUpReset: String
    val aiSearchFollowUpPresets: List<String>
    fun aiSearchFollowUpTurn(round: Int): String

    // —— AI 队列「接着听」智能续播 ——
    val queueContinueTitle: String
    val queueContinueNote: String
    val queueContinueAutoTitle: String
    val queueContinueAutoNote: String
    val queueContinueModelTitle: String
    val queueContinueModelNote: String
    val queueContinueAction: String
    val queueContinueLoading: String
    val queueContinueAutoChip: String
    val queueContinueDisabled: String
    val queueContinueEmpty: String
    val queueContinueFailed: String
    fun queueContinueAddedToast(count: Int, reason: String? = null): String

    // —— AI 年度声音编年史 ——
    val annualInsightsTitle: String
    val annualInsightsNote: String
    val annualInsightsModelTitle: String
    val annualInsightsModelNote: String
    val annualInsightsClearCache: String
    fun annualInsightsCacheNote(cachedCount: Int): String
    fun annualInsightsCacheCleared(removedCount: Int): String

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
    val djEqBass: String
    val djEqBright: String
    val djQueueTitle: String
    val djPlay: String
    val djEnqueue: String
    val djPlayAll: String
    val djEnqueueAll: String
    val djSceneTuneAction: String
    val djSceneCurateAction: String
    val djSceneInsightsAction: String
    val djPromptPlaceholder: String
    val djOpenAudioEffects: String
    val djOpenInsightsPage: String
    val djSynthTuningIntro: String
    fun djTunePrompt(title: String, artist: String): String
    fun djCuratePrompt(title: String, artist: String): String
    val djSceneDefaultPrompt: String
    val djSceneTuneFallbackPrompt: String
    val djSceneCurateFallbackPrompt: String
    val djSceneSearchFallbackPrompt: String
    val djInsightsPrompt: String
    val djEmptyNoTrack: String
    val djEmptyDisabled: String
    val djGenerating: String
    val djBackToOverview: String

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

    override val sectionConnection = "供应商与端点"
    override val providerTitle = "接口预设"
    override fun providerName(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "OpenAI"
        AiProviderType.CLAUDE -> "Claude (Anthropic)"
        AiProviderType.DEEPSEEK -> "DeepSeek"
        AiProviderType.GEMINI -> "Gemini"
        AiProviderType.OLLAMA -> "Ollama"
        AiProviderType.CUSTOM -> "自定义端点"
    }
    override fun providerNote(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "OpenAI 官方端点，兼容 GPT 系列"
        AiProviderType.CLAUDE -> "Anthropic Messages API，支持官方与 Claude 协议中转"
        AiProviderType.DEEPSEEK -> "DeepSeek 官方端点，中文与乐理表现稳定"
        AiProviderType.GEMINI -> "Google Gemini 的 OpenAI 兼容端点，长上下文"
        AiProviderType.OLLAMA -> "本机运行的离线模型，不需要外部网络"
        AiProviderType.CUSTOM -> "兼容 OpenAI / Claude / Gemini 协议的第三方或私有端点"
    }
    override val apiFormatTitle = "协议格式"
    override fun apiFormatName(format: AiApiFormat) = when (format) {
        AiApiFormat.AUTO -> "自动识别"
        AiApiFormat.OPENAI -> "OpenAI 兼容"
        AiApiFormat.ANTHROPIC -> "Anthropic Messages (Claude)"
        AiApiFormat.GEMINI_NATIVE -> "Gemini 原生"
    }
    override fun apiFormatNote(format: AiApiFormat, resolved: AiApiFormat) = when (format) {
        AiApiFormat.AUTO -> "当前识别为：${apiFormatName(resolved)}"
        AiApiFormat.OPENAI -> "走 /chat/completions 与 Authorization: Bearer"
        AiApiFormat.ANTHROPIC -> "走 /v1/messages、x-api-key 与 anthropic-version"
        AiApiFormat.GEMINI_NATIVE -> "走 :generateContent 与 x-goog-api-key"
    }
    override val baseUriTitle = "基地址"
    override val baseUriNote = "支持 OpenAI /v1 与 Claude https://api.anthropic.com/v1（可省略 /v1）"
    override val baseUriRequired = "请输入接口基地址"
    override val apiKeyTitle = "API Key"
    override val apiKeyNote = "只保存在本机私有存储，不会上传"
    override val modelTitle = "模型"
    override val modelCustomTitle = "手动输入模型 ID"
    override val modelCustomNote = "下拉列表没有目标模型时，可直接在此填写准确标识"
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

    override val lyricsTranslationTitle = "AI 歌词翻译"
    override val lyricsTranslationNote =
        "使用中心化配置的模型为外语或无译文歌词生成逐行翻译，并本地缓存避免重复消耗 Token"
    override val lyricsTranslationAutoTitle = "播放时自动翻译无译文歌词"
    override val lyricsTranslationAutoNote =
        "播放外语且缺少译文的歌曲时自动请求翻译；关闭时仍可在播放器内手动触发"
    override val lyricsTranslationTargetLanguageTitle = "翻译目标语言"
    override fun lyricsTranslationTargetLanguageName(language: AiLyricsTargetLanguage) = when (language) {
        AiLyricsTargetLanguage.AUTO -> "跟随界面语言"
        AiLyricsTargetLanguage.ZH_HANS -> "简体中文"
        AiLyricsTargetLanguage.ZH_HANT -> "繁體中文"
        AiLyricsTargetLanguage.EN -> "English"
        AiLyricsTargetLanguage.JA -> "日本語"
        AiLyricsTargetLanguage.KO -> "한국어"
    }
    override val lyricsTranslationSkipExistingTitle = "跳过已有翻译的歌词"
    override val lyricsTranslationSkipExistingNote =
        "自动翻译时保留歌曲自带或歌词插件已提供的译文"
    override val lyricsTranslationModelTitle = "翻译专用模型（可选）"
    override val lyricsTranslationModelNote =
        "留空则复用上方全局模型，例如 deepseek-chat、gpt-4o-mini"
    override val lyricsTranslationClearCache = "清除歌词翻译缓存"
    override fun lyricsTranslationCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "已缓存 $cachedCount 首曲目的 AI 歌词翻译，重播免重复计费"
        else "当前暂无本地歌词翻译缓存"
    override fun lyricsTranslationCacheCleared(removedCount: Int) =
        "已清除 $removedCount 条 AI 歌词翻译缓存"
    override fun lyricsTranslationStatusTranslating(trackTitle: String, model: String, targetLang: String) =
        "正在使用 $model 翻译《$trackTitle》（目标：$targetLang）…"
    override fun lyricsTranslationStatusSucceeded(
        trackTitle: String,
        model: String,
        translatedLines: Int,
        totalLines: Int,
        elapsedMs: Long,
        fromCache: Boolean,
    ) = if (fromCache) {
        "已命中《$trackTitle》的翻译缓存（$translatedLines/$totalLines 行 · $model）"
    } else {
        "《$trackTitle》歌词翻译完成：$translatedLines/$totalLines 行 · $model · ${elapsedMs}ms"
    }
    override fun lyricsTranslationStatusSkipped(trackTitle: String, reason: String) =
        "已跳过《$trackTitle》：$reason"
    override fun lyricsTranslationStatusFailed(trackTitle: String, reason: String) =
        "《$trackTitle》歌词翻译失败：$reason"
    override val lyricsTranslationAction = "AI 翻译歌词"
    override val lyricsTranslationBadgeRunning = "翻译中"
    override val lyricsTranslationBadgeDone = "已译"
    override val lyricsTranslationStarting = "正在使用 AI 翻译歌词…"
    override fun lyricsTranslationSuccessToast(count: Int) = "AI 歌词翻译完成（共 $count 行）"
    override val lyricsTranslationNoNewLinesToast = "当前歌词无需额外翻译"
    override val lyricsTranslationNoLyrics = "当前曲目暂无可翻译的歌词"
    override val lyricsTranslationNeedConfig = "请先在「设置 → AI 服务」配置接口与 API Key"
    override val lyricsTranslationDisabled = "AI 歌词翻译已在设置中关闭"
    override val lyricsTranslationFailedToast = "AI 歌词翻译失败"

    override val aiSearchFeatureTitle = "AI 曲库搜索"
    override val aiSearchFeatureNote =
        "用自然语言按歌手、风格或语义检索歌单、缓存、本地、云盘与在线曲库；未配置模型时自动降级为关键词与标签匹配"
    override val embeddingBaseUriTitle = "向量化接口基地址"
    override val embeddingBaseUriNote = "OpenAI 兼容 /embeddings 端点；留空复用上方全局基地址"
    override val embeddingApiKeyTitle = "向量化 API Key"
    override val embeddingApiKeyNote = "留空复用上方全局 API Key；仅保存在本机私有存储"
    override val embeddingModelTitle = "向量化模型"
    override val embeddingModelNote = "如 text-embedding-3-small、bge-m3；留空则不启用向量语义匹配"
    override val embeddingDimensionsTitle = "向量输出维度（可选）"
    override val embeddingDimensionsNote = "支持降维的模型（如 text-embedding-3）可设为 512 减小索引体积并提速"
    override val embeddingDimensionsDefault = "模型默认"
    override val aiSearchModelTitle = "AI 搜索 LLM 模型（可选）"
    override val aiSearchModelNote = "用于解析找歌意图；留空复用全局模型"
    override val aiSearchProfilingTitle = "后台歌曲画像增强（可选）"
    override val aiSearchProfilingNote =
        "开启后在后台用 LLM 批量补全曲库的风格、情绪、场景、语种与年代并写入向量索引，会增加额外 Token 消耗（默认关闭）"
    override val aiSearchClearCache = "清除 AI 搜索缓存"
    override fun aiSearchCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "已缓存 $cachedCount 条向量，清除后下次搜索会重新向量化" else "暂无向量缓存"
    override fun aiSearchIndexCacheNote(cachedCount: Int, vectorCount: Int, profileCount: Int): String {
        val parts = buildList {
            if (vectorCount > 0) add("全库索引 $vectorCount 首")
            if (profileCount > 0) add("歌曲画像 $profileCount 首")
            if (cachedCount > 0) add("查询向量 $cachedCount 条")
        }
        return if (parts.isEmpty()) {
            "暂无向量索引或画像缓存"
        } else {
            "${parts.joinToString(" · ")}，清除后将在下次检索或同步时重建"
        }
    }
    override val aiSearchCacheCleared = "已清除 AI 搜索缓存"
    override val aiSearchModeKeyword = "关键词"
    override val aiSearchModeAi = "AI 搜索"
    override val aiSearchHint = "用一句话描述想听的歌，如「周杰伦 电音」"
    override val aiSearchEmptyNote = "描述歌手、风格或场景后按回车或点击搜索，AI 会从歌单、缓存、本地、云盘与在线曲库中找歌"
    override fun aiSearchReadyNote(query: String) = "按回车或点击下方按钮，开始 AI 检索「$query」"
    override val aiSearchAction = "开始 AI 搜索"
    override val aiSearching = "AI 正在检索…"
    override val aiSearchNoResults = "没有找到匹配的歌曲"
    override val aiSearchError = "AI 搜索失败，请稍后重试"
    override val aiSearchIncludeOnline = "包含在线曲库"
    override val aiSearchSection = "AI 推荐结果"
    override fun aiSearchSectionCount(count: Int) = "$count 首"
    override fun aiSearchStatus(
        candidates: Int,
        llmUsed: Boolean,
        llmConfigured: Boolean,
        embeddingUsed: Boolean,
        embeddingConfigured: Boolean,
    ): String {
        val llm = when {
            llmUsed -> "LLM 解析"
            llmConfigured -> "LLM 解析失败，已用本地规则"
            else -> "本地规则解析"
        }
        val embedding = when {
            embeddingUsed -> "语义向量"
            embeddingConfigured -> "向量化失败，仅关键词匹配"
            else -> "关键词与标签匹配"
        }
        return "已检索 ${candidates} 首候选 · $llm · $embedding"
    }
    override val aiSearchIntentArtists = "歌手"
    override val aiSearchIntentStyles = "风格"
    override val aiSearchIntentKeywords = "关键词"
    override val aiSearchIntentMoods = "情绪"
    override val aiSearchIntentExcludes = "排除"
    override val aiSearchIntentEras = "年代"
    override val aiSearchIntentLanguages = "语种"
    override val aiSearchIntentReferences = "相似参考"
    override val aiSearchMatchedTags = "命中标签"
    override val aiSearchMatchArtist = "歌手命中"
    override val aiSearchMatchStyle = "风格命中"
    override val aiSearchMatchMood = "情绪/场景"
    override val aiSearchMatchKeyword = "关键词命中"
    override fun aiSearchSemanticSimilarity(percent: Int) = "语义相似度 $percent%"
    override fun aiSearchSource(source: cp.player.app.ai.AiSearchSource) = when (source) {
        cp.player.app.ai.AiSearchSource.PLAYLIST -> "歌单"
        cp.player.app.ai.AiSearchSource.CACHE -> "缓存"
        cp.player.app.ai.AiSearchSource.LOCAL -> "本地"
        cp.player.app.ai.AiSearchSource.CLOUD -> "云盘"
        cp.player.app.ai.AiSearchSource.STYLE -> "曲风"
        cp.player.app.ai.AiSearchSource.ONLINE -> "在线"
    }
    override val aiSearchFollowUpTitle = "继续追问"
    override val aiSearchFollowUpHint = "补充条件，如「节奏快一点」「不要纯音乐」"
    override val aiSearchFollowUpSend = "发送追问"
    override val aiSearchFollowUpReset = "重置追问"
    override val aiSearchFollowUpPresets = listOf("节奏快一点", "更安静舒缓", "纯音乐", "换一批")
    override fun aiSearchFollowUpTurn(round: Int) = "第 $round 轮"

    override val queueContinueTitle = "AI 队列「接着听」"
    override val queueContinueNote =
        "基于当前队列与近期听歌记录智能续播同调性曲目；未配置大模型时自动使用相似歌曲与曲库特征续接"
    override val queueContinueAutoTitle = "队尾自动续播"
    override val queueContinueAutoNote =
        "顺序播放接近队列末尾时自动补充续播曲目（单曲/列表循环与私人 FM 除外）"
    override val queueContinueModelTitle = "「接着听」专用模型（可选）"
    override val queueContinueModelNote = "留空复用全局默认模型"
    override val queueContinueAction = "接着听"
    override val queueContinueLoading = "续播中"
    override val queueContinueAutoChip = "自动续播"
    override val queueContinueDisabled = "AI 队列「接着听」已在设置中关闭"
    override val queueContinueEmpty = "暂无可续播的候选曲目，请先播放或收藏一些歌曲"
    override val queueContinueFailed = "智能续播失败，请稍后重试"
    override fun queueContinueAddedToast(count: Int, reason: String?) =
        if (!reason.isNullOrBlank()) "已「接着听」续播 $count 首 · $reason"
        else "已「接着听」续播 $count 首歌曲"

    override val annualInsightsTitle = "AI 年度声音编年史"
    override val annualInsightsNote =
        "在年度听歌总结中基于脱敏摘要与真实歌词生成编辑旁白与年度短笺；未配置或失败时自动切换为本地叙事"
    override val annualInsightsModelTitle = "年度编年史专用模型（可选）"
    override val annualInsightsModelNote = "留空复用全局默认模型"
    override val annualInsightsClearCache = "清除年度乐评缓存"
    override fun annualInsightsCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "已缓存 $cachedCount 份年度 AI 乐评（按年份与数据指纹本地存储）"
        else "暂无本地缓存的年度 AI 乐评"
    override fun annualInsightsCacheCleared(removedCount: Int) = "已清除 $removedCount 份年度 AI 乐评缓存"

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
    override val djDeskEntryNote = "曲目解读 · 声场调音 · 队列编排"
    override val djNowPlayingFallback = "正在播放"
    override val djPlayNow = "立即播放"
    override val djPlayNext = "下一首播放"
    override val djFindSimilar = "找相似"
    override val djAskAi = "解读这首歌"
    override fun djAskAiPrompt(title: String, artist: String) =
        "请从编曲、声场、情绪和适合的聆听场景出发，解读《$title》（$artist）。不要编造曲目数据。"
    override fun djFindSimilarPrompt(title: String, artist: String) =
        "请围绕《$title》（$artist）的听感，从当前音源里找几首真正相似、可以直接播放的曲目。不要编造曲目。"
    override val djAiSectionTitle = "AI 解读与编排"
    override val djSoundTitle = "快速声场"
    override val djEqVocal = "人声"
    override val djEqNight = "夜间"
    override val djEqFlat = "平直"
    override val djEqBass = "低频"
    override val djEqBright = "明亮"
    override val djQueueTitle = "接下来"
    override val djPlay = "播放"
    override val djEnqueue = "加入队列"
    override val djPlayAll = "全部播放"
    override val djEnqueueAll = "全部入队"
    override val djSceneTuneAction = "适配声场"
    override val djSceneCurateAction = "编排歌单"
    override val djSceneInsightsAction = "听歌洞察"
    override val djPromptPlaceholder = "说说你想听的场景、情绪或声场…"
    override val djOpenAudioEffects = "打开均衡器与音效设置"
    override val djOpenInsightsPage = "查看完整听歌洞察"
    override val djSynthTuningIntro = "已结合当前曲风与 5 段均衡器，点击任一预设即可实时写入声场。"
    override fun djTunePrompt(title: String, artist: String) =
        "请结合《$title》（$artist）的编曲与配器特点，给出 2 到 3 组可一键应用的 5 段均衡器声场预设（含 gains 数值与听感说明）。"
    override fun djCuratePrompt(title: String, artist: String) =
        "请以《$title》（$artist）为起点，仅使用当前真实曲目上下文编排一组情景歌单并说明过渡顺序。不要编造曲目。"
    override val djSceneDefaultPrompt = "结合当前播放队列，为我解读曲风与聆听氛围，不要编造曲目。"
    override val djSceneTuneFallbackPrompt = "为当前播放氛围定制几组 5 段均衡器声场预设。"
    override val djSceneCurateFallbackPrompt = "从当前真实曲库和队列中编排一组可直接播放的情景歌单，不要编造曲目。"
    override val djSceneSearchFallbackPrompt = "帮我从当前音源发现几首适合此刻聆听的真实曲目。"
    override val djInsightsPrompt = "总结当前播放队列与近期听歌偏好，并用可交互指标与推荐曲目展示。"
    override val djEmptyNoTrack = "暂无播放曲目。先播放一首歌，再打开私人 DJ 台。"
    override val djEmptyDisabled = "AI 生成式界面已在设置中关闭。"
    override val djGenerating = "正在生成"
    override val djBackToOverview = "返回总览"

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
    override val statusPreparing = "正在准备上下文…"
    override val statusNoKeyOfflineDisabled = "未配置 API Key，且无 Key 编排已关闭"
    override val statusLocalSearching = "正在从曲库检索并编排…"
    override fun statusConnecting(provider: String) = "正在连接 $provider…"
    override val statusReceiving = "正在为你编排…"
    override val statusOnlineFallback = "在线推理失败，已改用曲库编排"
    override val statusNoSurfaceFallback = "未生成有效视图，已改用曲库编排"
    override val statusNoSurface = "没有收到可展示的内容"
    override fun statusReceived(count: Int) = "已就绪"
    override val statusFailed = "生成失败"
    override val statusParseFailed = "内容解析失败"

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

    override val sectionConnection = "Providers & endpoints"
    override val providerTitle = "Endpoint preset"
    override fun providerName(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "OpenAI"
        AiProviderType.CLAUDE -> "Claude (Anthropic)"
        AiProviderType.DEEPSEEK -> "DeepSeek"
        AiProviderType.GEMINI -> "Gemini"
        AiProviderType.OLLAMA -> "Ollama"
        AiProviderType.CUSTOM -> "Custom endpoint"
    }
    override fun providerNote(provider: AiProviderType) = when (provider) {
        AiProviderType.OPENAI -> "Official OpenAI endpoint, GPT model family"
        AiProviderType.CLAUDE -> "Anthropic Messages API for official and Claude-compatible relays"
        AiProviderType.DEEPSEEK -> "Official DeepSeek endpoint, solid Chinese and music knowledge"
        AiProviderType.GEMINI -> "Google Gemini's OpenAI-compatible endpoint, long context"
        AiProviderType.OLLAMA -> "Models running locally; no external network needed"
        AiProviderType.CUSTOM -> "Any third-party or private endpoint speaking OpenAI, Claude, or Gemini"
    }
    override val apiFormatTitle = "API protocol"
    override fun apiFormatName(format: AiApiFormat) = when (format) {
        AiApiFormat.AUTO -> "Auto-detect"
        AiApiFormat.OPENAI -> "OpenAI-compatible"
        AiApiFormat.ANTHROPIC -> "Anthropic Messages (Claude)"
        AiApiFormat.GEMINI_NATIVE -> "Gemini Native"
    }
    override fun apiFormatNote(format: AiApiFormat, resolved: AiApiFormat) = when (format) {
        AiApiFormat.AUTO -> "Detected as: ${apiFormatName(resolved)}"
        AiApiFormat.OPENAI -> "Uses /chat/completions with Authorization: Bearer"
        AiApiFormat.ANTHROPIC -> "Uses /v1/messages with x-api-key and anthropic-version"
        AiApiFormat.GEMINI_NATIVE -> "Uses :generateContent with x-goog-api-key"
    }
    override val baseUriTitle = "Base URI"
    override val baseUriNote = "e.g. https://api.openai.com/v1 or https://api.anthropic.com/v1"
    override val baseUriRequired = "Enter the endpoint base URI"
    override val apiKeyTitle = "API key"
    override val apiKeyNote = "Stored only in this device's private storage"
    override val modelTitle = "Model"
    override val modelCustomTitle = "Custom model ID"
    override val modelCustomNote = "Type an exact model ID if it is not listed above"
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

    override val lyricsTranslationTitle = "AI lyrics translation"
    override val lyricsTranslationNote =
        "Translate foreign or untranslated lyrics line by line using your centralized model with local caching"
    override val lyricsTranslationAutoTitle = "Auto-translate during playback"
    override val lyricsTranslationAutoNote =
        "Automatically translate foreign songs missing translations; manual translation in the player stays available when off"
    override val lyricsTranslationTargetLanguageTitle = "Target language"
    override fun lyricsTranslationTargetLanguageName(language: AiLyricsTargetLanguage) = when (language) {
        AiLyricsTargetLanguage.AUTO -> "Follow app language"
        AiLyricsTargetLanguage.ZH_HANS -> "Simplified Chinese (简体中文)"
        AiLyricsTargetLanguage.ZH_HANT -> "Traditional Chinese (繁體中文)"
        AiLyricsTargetLanguage.EN -> "English"
        AiLyricsTargetLanguage.JA -> "Japanese (日本語)"
        AiLyricsTargetLanguage.KO -> "Korean (한국어)"
    }
    override val lyricsTranslationSkipExistingTitle = "Skip lines with existing translation"
    override val lyricsTranslationSkipExistingNote =
        "Keep built-in or plugin-provided translations when auto-translating"
    override val lyricsTranslationModelTitle = "Translation model override (optional)"
    override val lyricsTranslationModelNote =
        "Leave blank to reuse the global model above, e.g. deepseek-chat or gpt-4o-mini"
    override val lyricsTranslationClearCache = "Clear lyrics translation cache"
    override fun lyricsTranslationCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "$cachedCount track translations cached locally to avoid repeat token usage"
        else "No cached AI lyrics translations yet"
    override fun lyricsTranslationCacheCleared(removedCount: Int) =
        "Cleared $removedCount cached AI lyrics translations"
    override fun lyricsTranslationStatusTranslating(trackTitle: String, model: String, targetLang: String) =
        "Translating \"$trackTitle\" with $model ($targetLang)..."
    override fun lyricsTranslationStatusSucceeded(
        trackTitle: String,
        model: String,
        translatedLines: Int,
        totalLines: Int,
        elapsedMs: Long,
        fromCache: Boolean,
    ) = if (fromCache) {
        "Loaded cached translation for \"$trackTitle\" ($translatedLines/$totalLines lines · $model)"
    } else {
        "Translated \"$trackTitle\": $translatedLines/$totalLines lines · $model · ${elapsedMs}ms"
    }
    override fun lyricsTranslationStatusSkipped(trackTitle: String, reason: String) =
        "Skipped \"$trackTitle\": $reason"
    override fun lyricsTranslationStatusFailed(trackTitle: String, reason: String) =
        "Translation failed for \"$trackTitle\": $reason"
    override val lyricsTranslationAction = "Translate lyrics with AI"
    override val lyricsTranslationBadgeRunning = "Translating"
    override val lyricsTranslationBadgeDone = "Translated"
    override val lyricsTranslationStarting = "Translating lyrics with AI…"
    override fun lyricsTranslationSuccessToast(count: Int) =
        if (count == 1) "Translated 1 lyric line with AI" else "Translated $count lyric lines with AI"
    override val lyricsTranslationNoNewLinesToast = "No additional lyric lines needed translation"
    override val lyricsTranslationNoLyrics = "No lyrics available to translate"
    override val lyricsTranslationNeedConfig = "Configure your endpoint and API key in Settings → AI Services first"
    override val lyricsTranslationDisabled = "AI lyrics translation is disabled in Settings"
    override val lyricsTranslationFailedToast = "AI lyrics translation failed"

    override val aiSearchFeatureTitle = "AI library search"
    override val aiSearchFeatureNote =
        "Search playlists, cache, local files, cloud drive and online styles with natural language; falls back to keyword and tag matching when models are not configured"
    override val embeddingBaseUriTitle = "Embedding endpoint"
    override val embeddingBaseUriNote = "OpenAI-compatible /embeddings endpoint; leave blank to reuse the global base URI"
    override val embeddingApiKeyTitle = "Embedding API key"
    override val embeddingApiKeyNote = "Leave blank to reuse the global API key; stored only on this device"
    override val embeddingModelTitle = "Embedding model"
    override val embeddingModelNote = "e.g. text-embedding-3-small, bge-m3; leave blank to disable vector matching"
    override val embeddingDimensionsTitle = "Embedding dimensions (optional)"
    override val embeddingDimensionsNote = "Models supporting Matryoshka truncation (e.g. text-embedding-3) can use 512 for smaller index & faster search"
    override val embeddingDimensionsDefault = "Model default"
    override val aiSearchModelTitle = "AI search LLM model (optional)"
    override val aiSearchModelNote = "Parses search intent; leave blank to reuse the global model"
    override val aiSearchProfilingTitle = "Background song profiling (optional)"
    override val aiSearchProfilingNote =
        "Use LLM in the background to enrich tracks with style, mood, scene, language and era tags for vector search; consumes extra tokens (off by default)"
    override val aiSearchClearCache = "Clear AI search cache"
    override fun aiSearchCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "$cachedCount embedding vectors cached; clearing will re-embed on next search"
        else "No embedding cache yet"
    override fun aiSearchIndexCacheNote(cachedCount: Int, vectorCount: Int, profileCount: Int): String {
        val parts = buildList {
            if (vectorCount > 0) add("$vectorCount indexed tracks")
            if (profileCount > 0) add("$profileCount song profiles")
            if (cachedCount > 0) add("$cachedCount query vectors")
        }
        return if (parts.isEmpty()) {
            "No vector index or song profile cache yet"
        } else {
            "${parts.joinToString(" · ")}; clearing rebuilds on next search/sync"
        }
    }
    override val aiSearchCacheCleared = "AI search cache cleared"
    override val aiSearchModeKeyword = "Keywords"
    override val aiSearchModeAi = "AI search"
    override val aiSearchHint = "Describe what you want, e.g. \"Jay Chou electronic\""
    override val aiSearchEmptyNote =
        "Describe an artist, style or mood, then press Enter or tap Search; AI searches playlists, cache, local files, cloud drive and online styles"
    override fun aiSearchReadyNote(query: String) =
        "Press Enter or tap below to run AI search for \"$query\""
    override val aiSearchAction = "AI Search"
    override val aiSearching = "AI is searching…"
    override val aiSearchNoResults = "No matching songs"
    override val aiSearchError = "AI search failed. Please try again."
    override val aiSearchIncludeOnline = "Include online library"
    override val aiSearchSection = "AI recommendations"
    override fun aiSearchSectionCount(count: Int) = if (count == 1) "1 track" else "$count tracks"
    override fun aiSearchStatus(
        candidates: Int,
        llmUsed: Boolean,
        llmConfigured: Boolean,
        embeddingUsed: Boolean,
        embeddingConfigured: Boolean,
    ): String {
        val llm = when {
            llmUsed -> "LLM intent"
            llmConfigured -> "LLM failed, used local rules"
            else -> "local rules"
        }
        val embedding = when {
            embeddingUsed -> "semantic vectors"
            embeddingConfigured -> "embedding failed, keywords only"
            else -> "keywords & tags"
        }
        return "Scanned $candidates candidates · $llm · $embedding"
    }
    override val aiSearchIntentArtists = "Artist"
    override val aiSearchIntentStyles = "Style"
    override val aiSearchIntentKeywords = "Keywords"
    override val aiSearchIntentMoods = "Mood"
    override val aiSearchIntentExcludes = "Exclude"
    override val aiSearchIntentEras = "Era"
    override val aiSearchIntentLanguages = "Language"
    override val aiSearchIntentReferences = "Similar to"
    override val aiSearchMatchedTags = "Matched tags"
    override val aiSearchMatchArtist = "Artist"
    override val aiSearchMatchStyle = "Style"
    override val aiSearchMatchMood = "Mood"
    override val aiSearchMatchKeyword = "Match"
    override fun aiSearchSemanticSimilarity(percent: Int) = "Semantic $percent%"
    override fun aiSearchSource(source: cp.player.app.ai.AiSearchSource) = when (source) {
        cp.player.app.ai.AiSearchSource.PLAYLIST -> "Playlist"
        cp.player.app.ai.AiSearchSource.CACHE -> "Cache"
        cp.player.app.ai.AiSearchSource.LOCAL -> "Local"
        cp.player.app.ai.AiSearchSource.CLOUD -> "Cloud"
        cp.player.app.ai.AiSearchSource.STYLE -> "Style"
        cp.player.app.ai.AiSearchSource.ONLINE -> "Online"
    }
    override val aiSearchFollowUpTitle = "Follow up"
    override val aiSearchFollowUpHint = "Refine results, e.g. \"faster tempo\" or \"instrumental\""
    override val aiSearchFollowUpSend = "Send follow-up"
    override val aiSearchFollowUpReset = "Reset"
    override val aiSearchFollowUpPresets = listOf("Faster tempo", "Calmer & softer", "Instrumental", "Show different ones")
    override fun aiSearchFollowUpTurn(round: Int) = "Turn $round"

    override val queueContinueTitle = "AI queue Continue Listening"
    override val queueContinueNote =
        "Smartly extend your queue from current tracks and recent listening; falls back to similar tracks and library cues when no LLM is configured"
    override val queueContinueAutoTitle = "Auto-continue at end of queue"
    override val queueContinueAutoNote =
        "Automatically append continuation tracks near the end of the queue (skipped for repeat modes and Personal FM)"
    override val queueContinueModelTitle = "Continue Listening model (optional)"
    override val queueContinueModelNote = "Leave blank to reuse the global default model"
    override val queueContinueAction = "Continue"
    override val queueContinueLoading = "Adding…"
    override val queueContinueAutoChip = "Auto"
    override val queueContinueDisabled = "AI queue Continue Listening is disabled in Settings"
    override val queueContinueEmpty = "No continuation tracks found yet. Play or like a few songs first."
    override val queueContinueFailed = "Failed to build continuation tracks"
    override fun queueContinueAddedToast(count: Int, reason: String?): String {
        val base = if (count == 1) "Added 1 continuation track" else "Added $count continuation tracks"
        return if (!reason.isNullOrBlank()) "$base · $reason" else base
    }

    override val annualInsightsTitle = "AI Annual Sound Chronicle"
    override val annualInsightsNote =
        "Generates personalized chapter liner notes and verbatim lyric echoes from a compact anonymized annual digest; falls back seamlessly to local archive notes when unconfigured"
    override val annualInsightsModelTitle = "Annual Chronicle model (optional)"
    override val annualInsightsModelNote = "Leave blank to reuse the global default model"
    override val annualInsightsClearCache = "Clear annual liner-notes cache"
    override fun annualInsightsCacheNote(cachedCount: Int) =
        if (cachedCount > 0) "$cachedCount cached annual notes stored locally by year and data digest"
        else "No cached annual liner notes yet"
    override fun annualInsightsCacheCleared(removedCount: Int) =
        if (removedCount == 1) "Cleared 1 cached annual note" else "Cleared $removedCount cached annual notes"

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
    override val djDeskEntryNote = "Track notes · sound field · queue"
    override val djNowPlayingFallback = "Now playing"
    override val djPlayNow = "Play now"
    override val djPlayNext = "Play next"
    override val djFindSimilar = "Find similar"
    override val djAskAi = "Explain track"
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
    override val djEqBass = "Bass"
    override val djEqBright = "Bright"
    override val djQueueTitle = "Up next"
    override val djPlay = "Play"
    override val djEnqueue = "Add to queue"
    override val djPlayAll = "Play all"
    override val djEnqueueAll = "Enqueue all"
    override val djSceneTuneAction = "Tune sound"
    override val djSceneCurateAction = "Curate mix"
    override val djSceneInsightsAction = "Insights"
    override val djPromptPlaceholder = "Ask about mood, scene, or EQ…"
    override val djOpenAudioEffects = "Open equalizer & audio effects"
    override val djOpenInsightsPage = "View full listening insights"
    override val djSynthTuningIntro = "Tap any 5-band preset below to apply a tailored sound field immediately."
    override fun djTunePrompt(title: String, artist: String) =
        "Suggest 2 or 3 tailored 5-band EQ presets (with gains in dB and listening notes) for \"$title\" by $artist."
    override fun djCuratePrompt(title: String, artist: String) =
        "Starting from \"$title\" by $artist, curate a playable mood mix using only the real tracks provided."
    override val djSceneDefaultPrompt = "Summarize the current queue's sound and mood without inventing tracks."
    override val djSceneTuneFallbackPrompt = "Suggest a few 5-band EQ presets for the current listening mood."
    override val djSceneCurateFallbackPrompt = "Curate a playable mix from real library and queue tracks without inventing songs."
    override val djSceneSearchFallbackPrompt = "Find real playable tracks from the active provider for right now."
    override val djInsightsPrompt = "Summarize the current queue and listening preferences with interactive metrics and tracks."
    override val djEmptyNoTrack = "Nothing is playing. Start a track before opening the private DJ desk."
    override val djEmptyDisabled = "AI-generated interfaces are disabled in Settings."
    override val djGenerating = "Generating"
    override val djBackToOverview = "Overview"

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
    override val statusPreparing = "Preparing context…"
    override val statusNoKeyOfflineDisabled = "No API key configured, and local arranging is turned off"
    override val statusLocalSearching = "Searching your library…"
    override fun statusConnecting(provider: String) = "Connecting to $provider…"
    override val statusReceiving = "Arranging your view…"
    override val statusOnlineFallback = "Online request failed; fell back to library tracks"
    override val statusNoSurfaceFallback = "Couldn't render the AI reply; using library tracks"
    override val statusNoSurface = "Nothing renderable was returned"
    override fun statusReceived(count: Int) = "Ready"
    override val statusFailed = "Generation failed"
    override val statusParseFailed = "Could not parse response"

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
