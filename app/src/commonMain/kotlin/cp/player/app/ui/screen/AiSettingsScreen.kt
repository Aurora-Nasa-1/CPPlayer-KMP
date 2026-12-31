package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.ai.AiSearchEngine
import cp.player.app.ai.LibraryVectorIndex
import cp.player.app.ai.SongProfileStore
import cp.player.app.ai.assistant.AiAssistantController
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.BackHandler
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.a2ui.rememberA2uiEntryEnabled
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalSettingsDetailHeader
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDropdownItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsNoteGroup
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSectionScope
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsTextInputItem
import cp.player.app.ui.component.assistant.AiExtensionSettingsSection
import cp.player.app.ui.component.settingsSearchTarget
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.UiEvents
import cp.player.core.MusicBackend
import cp.player.core.ai.AiAlignmentProgress
import cp.player.core.ai.AiApiFormat
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiDebugEntry
import cp.player.core.ai.AiDebugLog
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AiLyricsTargetLanguage
import cp.player.core.ai.AiLyricsTranslationProgress
import cp.player.core.ai.AiProviderPreset
import cp.player.core.ai.AiProviderType
import cp.player.core.ai.AiReasoningEffort
import cp.player.core.ai.inferApiFormat
import kotlinx.coroutines.launch

/**
 * AI 设置页分类层级（参考 RikkaHub：总览 → 供应商列表 / 供应商详情 → 模型与参数 / 功能 / 扩展 / 诊断）。
 */
internal enum class AiSettingsCategory {
    HOME,
    PROVIDERS,
    PROVIDER_DETAIL,
    MODELS,
    FEATURES,
    EXTENSIONS,
    DIAGNOSTICS,
}

private val EMBEDDING_RECOMMENDED_MODELS = listOf(
    "text-embedding-3-small",
    "text-embedding-3-large",
    "bge-m3",
    "nomic-embed-text",
    "mxbai-embed-large",
)

private fun initialCategoryFor(targetSettingId: String?): AiSettingsCategory = when (targetSettingId) {
    "ai_provider", "ai_responses_api", "ai_custom_presets" -> AiSettingsCategory.PROVIDERS
    "ai_expressive_motion", "ai_reasoning_effort", "ai_max_context" -> AiSettingsCategory.MODELS
    "ai_karaoke_alignment",
    "ai_lyrics_translation",
    "ai_queue_continue",
    "ai_annual_insights",
    "ai_assistant",
    -> AiSettingsCategory.FEATURES
    "ai_test_connection",
    "ai_debug_logging",
    -> AiSettingsCategory.DIAGNOSTICS
    else -> AiSettingsCategory.HOME
}

private fun formatTokenCount(n: Long): String =
    if (n >= 10_000) "${n / 10_000}.${(n % 10_000) / 1_000} 万" else n.toString()

private fun formatContextLimit(tokens: Int): String = when {
    tokens <= 0 -> "默认"
    tokens >= 1_000_000 && tokens % 1_000_000 == 0 -> "${tokens / 1_000_000}M"
    tokens >= 1_000 -> "${tokens / 1_000}K"
    else -> "$tokens"
}

/**
 * AI 服务中心化配置与分类管理页（参考 RikkaHub 分层结构）。
 *
 * - **总览（HOME）**：状态摘要卡、总开关、分类入口与快捷操作；
 * - **供应商列表（PROVIDERS）**：当前使用卡、自定义供应商列表（点卡片编辑 / 右侧按钮切换）、`+ 添加供应商` 模板弹窗与内置快速切换；
 * - **供应商详情（PROVIDER_DETAIL）**：单个供应商的连接、协议、Responses API、Key、推理与上下文，以及逐行管理的模型列表（拉取勾选 / 手动添加弹窗 / 点选设默认 / 删除）；
 * - **模型与参数（MODELS）**：全局默认模型（统一搜索选择器）、推理强度、最大上下文窗口、Temperature 与行为偏好；
 * - **AI 功能（FEATURES）**：可折叠功能卡片，所有模型覆写均使用统一的搜索选择弹窗；
 * - **扩展与工具（EXTENSIONS）**：SKILL.md、外部工作区、桌面命令检查、QuickJS 沙箱与多 MCP Server；
 * - **用量与诊断（DIAGNOSTICS）**：预算限额、用量明细、连通/生成测试与原文调试面板。
 */
class AiSettingsScreen(private val targetSettingId: String? = null) : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val manager = remember { AiConfigManager.instance }
        val config by manager.configFlow.collectAsState()
        val a2uiEntryEnabled = rememberA2uiEntryEnabled()
        val alignmentService = remember { runCatching { MusicBackend.instance.aiKaraokeAlignment }.getOrNull() }
        val alignmentProgress = alignmentService?.statusFlow?.collectAsState()?.value ?: AiAlignmentProgress.Idle
        val translationService = remember { runCatching { MusicBackend.instance.aiLyricsTranslation }.getOrNull() }
        val translationProgress = translationService?.statusFlow?.collectAsState()?.value ?: AiLyricsTranslationProgress.Idle
        val debugEntries by AiDebugLog.entriesFlow.collectAsState()
        val usageSnapshot by manager.usage.snapshot.collectAsState()
        val assistantState by remember { AiAssistantController.shared.state }.collectAsState()
        val clipboardManager = LocalClipboardManager.current
        val scope = rememberCoroutineScope()
        val haptics = LocalCpHaptics.current

        var category by remember(targetSettingId) {
            mutableStateOf(initialCategoryFor(targetSettingId))
        }
        // 非空表示正在编辑某个自定义预设；为空表示编辑当前激活的内置供应商配置
        var editingPresetId by remember { mutableStateOf<String?>(null) }
        var expandedFeature by remember(targetSettingId) {
            mutableStateOf(
                when (targetSettingId) {
                    "ai_karaoke_alignment" -> AiFeatureId.KARAOKE_ALIGNMENT
                    "ai_lyrics_translation" -> AiFeatureId.LYRICS_TRANSLATION
                    "ai_queue_continue" -> AiFeatureId.QUEUE_CONTINUE
                    "ai_annual_insights" -> AiFeatureId.ANNUAL_INSIGHTS
                    "ai_assistant" -> AiFeatureId.AI_ASSISTANT
                    else -> null
                },
            )
        }
        var pendingKaraokeConfirm by remember { mutableStateOf(false) }
        var showAddProviderDialog by remember { mutableStateOf(false) }
        var showAddModelsDialog by remember { mutableStateOf(false) }
        var showRenameDialog by remember { mutableStateOf(false) }
        var fetchedModelPicker by remember { mutableStateOf<List<String>?>(null) }
        var probeNotice by remember { mutableStateOf<String?>(null) }

        var cachedAlignmentCount by remember(alignmentProgress) {
            mutableIntStateOf(runCatching { alignmentService?.cache?.countCachedEntries() ?: 0 }.getOrDefault(0))
        }
        var cachedTranslationCount by remember(translationProgress, config.lyricsTranslationEnabled) {
            mutableIntStateOf(runCatching { translationService?.cache?.countCachedEntries() ?: 0 }.getOrDefault(0))
        }
        var cacheClearFeedback by remember { mutableStateOf<String?>(null) }
        var cachedEmbeddingCount by remember(config.aiSearchEnabled) {
            mutableIntStateOf(runCatching { AiSearchEngine.shared.embeddingCacheSize() }.getOrDefault(0))
        }
        var cachedVectorIndexCount by remember(config.aiSearchEnabled) {
            mutableIntStateOf(runCatching { LibraryVectorIndex.shared.size() }.getOrDefault(0))
        }
        var cachedProfileCount by remember(config.aiSearchEnabled, config.songProfilingEnabled) {
            mutableIntStateOf(runCatching { SongProfileStore.shared.size() }.getOrDefault(0))
        }
        var aiSearchCacheFeedback by remember { mutableStateOf<String?>(null) }
        val annualAiCache = remember { runCatching { MusicBackend.instance.annualAiCache }.getOrNull() }
        var cachedAnnualCount by remember(config.annualInsightsEnabled) {
            mutableIntStateOf(runCatching { annualAiCache?.countCachedEntries() ?: 0 }.getOrDefault(0))
        }

        var isTesting by remember { mutableStateOf(false) }
        var testResult by remember { mutableStateOf<String?>(null) }
        var testIsSuccess by remember { mutableStateOf<Boolean?>(null) }
        var isFetchingModels by remember { mutableStateOf(false) }
        var fetchedModels by remember(config.provider, config.activePresetId, editingPresetId) {
            mutableStateOf<List<String>>(emptyList())
        }
        var modelError by remember { mutableStateOf<String?>(null) }
        var isGeneratingTest by remember { mutableStateOf(false) }
        var generationOutput by remember { mutableStateOf("") }
        var generationNotice by remember { mutableStateOf<String?>(null) }
        var generationError by remember { mutableStateOf<String?>(null) }
        var temperatureDraft by remember(config.temperature) { mutableStateOf(config.temperature) }

        val resolvedApiFormat = config.effectiveApiFormat()
        val activeCustomPreset = config.activeCustomPreset()
        val activeSourceLabel = activeCustomPreset?.name ?: s.ai.providerName(config.provider)

        // 供所有功能模型选择器使用的合并清单（已保存模型优先，跨所有自定义预设聚合去重）
        val allSavedModelsGlobal = remember(config.customModels, config.customPresets) {
            (config.customModels + config.customPresets.flatMap { it.models })
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
        }
        val embeddingRecommended = remember(fetchedModels, allSavedModelsGlobal) {
            val embedFromFetched = fetchedModels.filter { it.contains("embed", ignoreCase = true) }
            val embedFromSaved = allSavedModelsGlobal.filter { it.contains("embed", ignoreCase = true) }
            (embedFromFetched + embedFromSaved + EMBEDDING_RECOMMENDED_MODELS).distinct()
        }

        // 正在详情页编辑的对象（自定义预设优先，否则为当前生效配置）
        val editingPreset: AiProviderPreset? = editingPresetId?.let { id ->
            config.customPresets.firstOrNull { it.id == id }
        }
        val detailProviderType = editingPreset?.provider ?: config.provider
        val detailApiFormat = editingPreset?.apiFormat ?: config.apiFormat
        val detailBaseUri = editingPreset?.baseUri ?: config.baseUri
        val detailResolvedFormat = if (detailApiFormat == AiApiFormat.AUTO) {
            inferApiFormat(detailProviderType, detailBaseUri)
        } else {
            detailApiFormat
        }
        val detailApiKey = editingPreset?.apiKey ?: config.apiKey
        val detailModel = editingPreset?.model ?: config.model
        val detailSavedModels = editingPreset?.models ?: config.customModels
        val detailUseResponses = editingPreset?.useResponsesApi ?: config.openAiResponsesApiEnabled
        val detailMaxContext = editingPreset?.maxContextTokens ?: config.maxContextTokens
        val detailReasoningEffort = editingPreset?.reasoningEffort ?: config.reasoningEffort
        val detailIsActive = editingPreset == null || editingPreset.id == config.activePresetId

        fun confirmHaptic() {
            if (config.hapticFeedback) haptics.perform(CpHaptic.Confirm)
        }

        fun updateDetailPresetOrLive(
            provider: AiProviderType = detailProviderType,
            apiFormat: AiApiFormat = detailApiFormat,
            baseUri: String = detailBaseUri,
            apiKey: String = detailApiKey,
            model: String = detailModel,
            models: List<String> = detailSavedModels,
            useResponsesApi: Boolean = detailUseResponses,
            maxContextTokens: Int = detailMaxContext,
            reasoningEffort: AiReasoningEffort = detailReasoningEffort,
        ) {
            if (editingPreset != null) {
                manager.saveCustomPreset(
                    editingPreset.copy(
                        provider = provider,
                        apiFormat = apiFormat,
                        baseUri = baseUri,
                        apiKey = apiKey,
                        model = model,
                        models = models.map(String::trim).filter(String::isNotEmpty).distinct(),
                        useResponsesApi = useResponsesApi,
                        maxContextTokens = maxContextTokens.coerceAtLeast(0),
                        reasoningEffort = reasoningEffort,
                    ),
                    activate = editingPreset.id == config.activePresetId,
                )
            } else {
                manager.updateConfig(
                    config.copy(
                        provider = provider,
                        apiFormat = apiFormat,
                        baseUri = baseUri,
                        apiKey = apiKey,
                        model = model,
                        customModels = models.map(String::trim).filter(String::isNotEmpty).distinct(),
                        openAiResponsesApiEnabled = useResponsesApi,
                        maxContextTokens = maxContextTokens.coerceAtLeast(0),
                        reasoningEffort = reasoningEffort,
                    ),
                )
            }
        }

        fun buildProbeConfig() = config.copy(
            provider = detailProviderType,
            apiFormat = detailApiFormat,
            baseUri = detailBaseUri,
            apiKey = detailApiKey,
            model = detailModel,
            openAiResponsesApiEnabled = detailUseResponses,
        )

        fun runConnectionTest(useDetail: Boolean = false) {
            isTesting = true
            testResult = null
            testIsSuccess = null
            confirmHaptic()
            scope.launch {
                val targetCfg = if (useDetail) buildProbeConfig() else config
                val result = manager.testConnection(targetCfg)
                isTesting = false
                result.fold(
                    onSuccess = { latency ->
                        testIsSuccess = true
                        testResult = s.ai.testConnectionSucceeded(latency)
                    },
                    onFailure = { failure ->
                        testIsSuccess = false
                        testResult = failure.message ?: s.ai.testConnectionFailed
                    },
                )
            }
        }

        fun fetchModelsForDetail() {
            isFetchingModels = true
            modelError = null
            confirmHaptic()
            scope.launch {
                val result = manager.fetchAvailableModels(buildProbeConfig())
                isFetchingModels = false
                result.fold(
                    onSuccess = { models ->
                        fetchedModels = models
                        fetchedModelPicker = models
                    },
                    onFailure = { failure ->
                        modelError = failure.message ?: s.ai.fetchModelsFailed
                    },
                )
            }
        }

        fun toggleExpand(feature: AiFeatureId) {
            expandedFeature = if (expandedFeature == feature) null else feature
        }

        val pageTitle = when (category) {
            AiSettingsCategory.HOME -> s.ai.settingsTitle
            AiSettingsCategory.PROVIDERS -> s.ai.sectionConnection
            AiSettingsCategory.PROVIDER_DETAIL -> editingPreset?.name ?: s.ai.providerName(config.provider)
            AiSettingsCategory.MODELS -> "模型与参数"
            AiSettingsCategory.FEATURES -> "AI 功能"
            AiSettingsCategory.EXTENSIONS -> "扩展与工具"
            AiSettingsCategory.DIAGNOSTICS -> "用量与诊断"
        }

        val navigateBack: () -> Unit = {
            when (category) {
                AiSettingsCategory.HOME -> navigator.pop()
                AiSettingsCategory.PROVIDER_DETAIL -> {
                    editingPresetId = null
                    category = AiSettingsCategory.PROVIDERS
                }
                else -> category = AiSettingsCategory.HOME
            }
        }
        val latestNavigateBack by rememberUpdatedState(navigateBack)
        val stableSubBack = remember { { latestNavigateBack() } }

        BackHandler(enabled = category != AiSettingsCategory.HOME, onBack = stableSubBack)

        val detailHeader = LocalSettingsDetailHeader.current
        SideEffect {
            if (detailHeader != null) {
                if (category == AiSettingsCategory.HOME) {
                    if (detailHeader.title != null) detailHeader.title = null
                    if (detailHeader.onBack != null) detailHeader.onBack = null
                } else {
                    if (detailHeader.title != pageTitle) detailHeader.title = pageTitle
                    if (detailHeader.onBack !== stableSubBack) detailHeader.onBack = stableSubBack
                }
            }
        }
        DisposableEffect(detailHeader) {
            onDispose {
                detailHeader?.title = null
                detailHeader?.onBack = null
            }
        }

        CpRouteScaffold(
            title = pageTitle,
            onBack = navigateBack,
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                if (pendingKaraokeConfirm) {
                    AlertDialog(
                        onDismissRequest = { pendingKaraokeConfirm = false },
                        title = { Text("开启「${AiFeatureId.KARAOKE_ALIGNMENT.displayName}」？") },
                        text = {
                            Text(
                                AiFeatureId.KARAOKE_ALIGNMENT.disclosure + "\n\n" +
                                    AiFeatureId.KARAOKE_ALIGNMENT.summaryLine(),
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                pendingKaraokeConfirm = false
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.KARAOKE_ALIGNMENT, true)
                            }) { Text("我已了解，开启") }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingKaraokeConfirm = false }) { Text("取消") }
                        },
                    )
                }

                if (showAddProviderDialog) {
                    AddProviderTemplateDialog(
                        onDismiss = { showAddProviderDialog = false },
                        onCreate = { preset ->
                            manager.saveCustomPreset(preset, activate = false)
                            showAddProviderDialog = false
                            editingPresetId = preset.id
                            testResult = null
                            probeNotice = null
                            modelError = null
                            category = AiSettingsCategory.PROVIDER_DETAIL
                            UiEvents.notify("已创建「${preset.name}」，请填写 Key 与模型")
                        },
                    )
                }

                if (showAddModelsDialog) {
                    AddModelsDialog(
                        onDismiss = { showAddModelsDialog = false },
                        onAdd = { addedIds ->
                            val merged = (detailSavedModels + addedIds).distinct()
                            val nextDefault = detailModel.ifBlank { addedIds.first() }
                            updateDetailPresetOrLive(models = merged, model = nextDefault)
                            showAddModelsDialog = false
                            UiEvents.notify("已添加 ${addedIds.size} 个模型")
                        },
                    )
                }

                if (showRenameDialog && editingPreset != null) {
                    RenamePresetDialog(
                        initialName = editingPreset.name,
                        onDismiss = { showRenameDialog = false },
                        onConfirm = { newName ->
                            manager.saveCustomPreset(editingPreset.copy(name = newName), activate = detailIsActive)
                            showRenameDialog = false
                        },
                    )
                }

                fetchedModelPicker?.let { list ->
                    SelectFetchedModelsDialog(
                        models = list,
                        initiallySelected = detailSavedModels.toSet(),
                        onDismiss = { fetchedModelPicker = null },
                        onConfirm = { picked ->
                            val nextDefault = detailModel.takeIf { it.isNotBlank() } ?: picked.firstOrNull().orEmpty()
                            updateDetailPresetOrLive(models = picked, model = nextDefault)
                            fetchedModelPicker = null
                            UiEvents.notify("已保存 ${picked.size} 个模型")
                        },
                    )
                }

                when (category) {
                    AiSettingsCategory.HOME -> {
                        SettingsHeroCard(
                            title = when {
                                !config.enabled -> s.ai.heroDisabled
                                !config.hasValidCredentials() -> s.ai.heroNoKey
                                else -> config.model
                            },
                            subtitle = if (config.enabled) {
                                buildString {
                                    append(activeSourceLabel)
                                    append(" · ")
                                    append(s.ai.apiFormatName(resolvedApiFormat))
                                    if (config.openAiResponsesApiEnabled && resolvedApiFormat == AiApiFormat.OPENAI) {
                                        append(" (Responses)")
                                    }
                                }
                            } else {
                                s.ai.masterNote
                            },
                            icon = Icons.Rounded.Tune,
                            badgeText = if (config.enabled && config.hasValidCredentials()) activeSourceLabel else null,
                        )

                        SettingsSection(s.ai.sectionMaster) {
                            SettingsSwitchItem(
                                title = s.ai.masterTitle,
                                subtitle = s.ai.masterNote,
                                checked = config.enabled,
                                onCheckedChange = { manager.updateConfig(config.copy(enabled = it)) },
                                index = 0,
                                total = 1,
                            )
                        }

                        if (!config.enabled) return@SettingsPage

                        val keyStateText = when {
                            config.provider == AiProviderType.OLLAMA -> "本地无需 Key"
                            config.apiKey.isNotBlank() -> "已配置 Key"
                            else -> "未配置 API Key"
                        }
                        val allFeatures = buildList {
                            add(AiFeatureId.LYRICS_TRANSLATION to "翻译")
                            add(AiFeatureId.AI_SEARCH to "搜索")
                            add(AiFeatureId.KARAOKE_ALIGNMENT to "逐字对齐")
                            add(AiFeatureId.QUEUE_CONTINUE to "续播")
                            add(AiFeatureId.ANNUAL_INSIGHTS to "年度总结")
                            add(AiFeatureId.AI_ASSISTANT to "助手")
                            if (a2uiEntryEnabled) add(AiFeatureId.A2UI_DJ_DESK to "DJ 台")
                        }
                        val activeLabels = allFeatures.filter { config.isFeatureEnabled(it.first) }.map { it.second }
                        val featuresSummary = if (activeLabels.isEmpty()) {
                            "全部已关闭"
                        } else {
                            "已开启 ${activeLabels.size}/${allFeatures.size} 项（${activeLabels.take(4).joinToString("、")}${if (activeLabels.size > 4) "…" else ""}）"
                        }
                        val mcpCount = config.effectiveMcpServers().size
                        val customCountSuffix = if (config.customPresets.isNotEmpty()) " · ${config.customPresets.size} 个自定义" else ""

                        SettingsSection("模型与连接") {
                            SettingsClickItem(
                                title = s.ai.sectionConnection,
                                subtitle = "$activeSourceLabel · $keyStateText$customCountSuffix",
                                icon = Icons.Rounded.Link,
                                showChevron = true,
                                subtitleMaxLines = 2,
                                index = 0,
                                total = 2,
                                onClick = { category = AiSettingsCategory.PROVIDERS },
                            )
                            SettingsClickItem(
                                title = "模型与参数",
                                subtitle = "${config.model} · 推理:${config.reasoningEffort.shortLabel} · 上下文:${formatContextLimit(config.maxContextTokens)}",
                                icon = Icons.Rounded.AutoAwesome,
                                showChevron = true,
                                subtitleMaxLines = 2,
                                index = 1,
                                total = 2,
                                onClick = { category = AiSettingsCategory.MODELS },
                            )
                        }

                        SettingsSection("能力与扩展") {
                            SettingsClickItem(
                                title = "AI 功能",
                                subtitle = featuresSummary,
                                icon = Icons.Rounded.Tune,
                                showChevron = true,
                                subtitleMaxLines = 2,
                                index = 0,
                                total = 2,
                                onClick = { category = AiSettingsCategory.FEATURES },
                            )
                            SettingsClickItem(
                                title = "扩展与工具",
                                subtitle = "MCP $mcpCount 个 · 技能 ${assistantState.availableSkills.size} 个 · 工作区 ${config.aiAssistantWorkspaceRoots.size} 个",
                                icon = Icons.Rounded.Extension,
                                showChevron = true,
                                subtitleMaxLines = 2,
                                index = 1,
                                total = 2,
                                onClick = { category = AiSettingsCategory.EXTENSIONS },
                            )
                        }

                        SettingsSection("用量与诊断") {
                            SettingsClickItem(
                                title = "用量与诊断",
                                subtitle = "近 30 天 约 ${formatTokenCount(usageSnapshot.windowTokens)} tokens · 连通测试与调试原文",
                                icon = Icons.Rounded.Speed,
                                showChevron = true,
                                subtitleMaxLines = 2,
                                index = 0,
                                total = 1,
                                onClick = { category = AiSettingsCategory.DIAGNOSTICS },
                            )
                        }

                        SettingsDynamicSection("快捷操作") {
                            if (config.aiAssistantEnabled) {
                                item { index, total ->
                                    SettingsClickItem(
                                        title = "打开 AI 助手工作台",
                                        subtitle = "Ctrl+Shift+A / ⌘+Shift+A",
                                        icon = Icons.Rounded.AutoAwesome,
                                        showChevron = true,
                                        index = index,
                                        total = total,
                                        onClick = { navigator.push(AppRoute.AiAssistant()) },
                                    )
                                }
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = if (isTesting) s.ai.testingConnection else s.ai.testConnection,
                                    subtitle = s.ai.testConnectionNote,
                                    icon = Icons.Rounded.Speed,
                                    enabled = !isTesting,
                                    index = index,
                                    total = total,
                                    onClick = { runConnectionTest(useDetail = false) },
                                )
                            }
                        }

                        testResult?.let { message ->
                            SettingsNote(
                                text = message,
                                emphasis = if (testIsSuccess == true) SettingsNoteEmphasis.SUCCESS else SettingsNoteEmphasis.ERROR,
                            )
                        }
                    }

                    AiSettingsCategory.PROVIDERS -> {
                        SettingsSection("当前使用") {
                            SettingsClickItem(
                                title = activeSourceLabel,
                                subtitle = buildString {
                                    append(s.ai.apiFormatName(resolvedApiFormat))
                                    if (config.openAiResponsesApiEnabled && resolvedApiFormat == AiApiFormat.OPENAI) {
                                        append(" · Responses")
                                    }
                                    append(" · ")
                                    append(config.model.ifBlank { "未设模型" })
                                    if (config.customModels.isNotEmpty()) append("（共 ${config.customModels.size} 模型）")
                                },
                                icon = Icons.Rounded.Check,
                                selected = true,
                                showChevron = true,
                                subtitleMaxLines = 2,
                                modifier = Modifier.settingsSearchTarget("ai_provider", targetSettingId),
                                index = 0,
                                total = 1,
                                onClick = {
                                    editingPresetId = activeCustomPreset?.id
                                    testResult = null
                                    probeNotice = null
                                    modelError = null
                                    category = AiSettingsCategory.PROVIDER_DETAIL
                                },
                            )
                        }

                        SettingsDynamicSection("已添加的供应商") {
                            config.customPresets.forEach { preset ->
                                val isActive = preset.id == config.activePresetId
                                val resolved = if (preset.apiFormat == AiApiFormat.AUTO) {
                                    inferApiFormat(preset.provider, preset.baseUri)
                                } else {
                                    preset.apiFormat
                                }
                                item { index, total ->
                                    SettingsClickItem(
                                        title = preset.name,
                                        subtitle = buildString {
                                            append(s.ai.apiFormatName(resolved))
                                            if (preset.useResponsesApi && resolved == AiApiFormat.OPENAI) append(" · Responses")
                                            append(" · ${preset.models.size.coerceAtLeast(if (preset.model.isNotBlank()) 1 else 0)} 个模型")
                                            if (preset.apiKey.isBlank() && preset.provider != AiProviderType.OLLAMA) append(" · 未填 Key")
                                        },
                                        icon = Icons.Rounded.Link,
                                        selected = isActive,
                                        mergeSemantics = false,
                                        subtitleMaxLines = 2,
                                        index = index,
                                        total = total,
                                        onClick = {
                                            editingPresetId = preset.id
                                            testResult = null
                                            probeNotice = null
                                            modelError = null
                                            category = AiSettingsCategory.PROVIDER_DETAIL
                                        },
                                        trailingContent = {
                                            if (isActive) {
                                                TextButton(
                                                    onClick = {
                                                        editingPresetId = preset.id
                                                        category = AiSettingsCategory.PROVIDER_DETAIL
                                                    },
                                                ) { Text("管理") }
                                            } else {
                                                TextButton(
                                                    onClick = {
                                                        confirmHaptic()
                                                        manager.selectCustomPreset(preset.id)
                                                        UiEvents.notify("已切换至「${preset.name}」")
                                                    },
                                                ) { Text("使用") }
                                            }
                                        },
                                    )
                                }
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = "添加供应商",
                                    subtitle = "从 OpenAI / Claude / DeepSeek / Gemini / Ollama 或自定义模板创建",
                                    icon = Icons.Rounded.Add,
                                    modifier = Modifier.settingsSearchTarget("ai_custom_presets", targetSettingId),
                                    index = index,
                                    total = total,
                                    onClick = { showAddProviderDialog = true },
                                )
                            }
                        }

                        SettingsSection("快速切换内置供应商") {
                            AiProviderType.entries.forEachIndexed { idx, presetType ->
                                val isActive = activeCustomPreset == null && config.provider == presetType
                                SettingsClickItem(
                                    title = s.ai.providerName(presetType),
                                    subtitle = s.ai.providerNote(presetType),
                                    icon = if (isActive) Icons.Rounded.Check else Icons.Rounded.Link,
                                    selected = isActive,
                                    showChevron = true,
                                    subtitleMaxLines = 2,
                                    index = idx,
                                    total = AiProviderType.entries.size,
                                    onClick = {
                                        confirmHaptic()
                                        if (!isActive) {
                                            manager.selectProviderPreset(presetType)
                                            UiEvents.notify("已切换至 ${s.ai.providerName(presetType)}")
                                        }
                                        editingPresetId = null
                                        testResult = null
                                        probeNotice = null
                                        modelError = null
                                        category = AiSettingsCategory.PROVIDER_DETAIL
                                    },
                                )
                            }
                        }
                    }

                    AiSettingsCategory.PROVIDER_DETAIL -> {
                        val apiFormatOptions = AiApiFormat.entries.map(s.ai::apiFormatName)
                        val selectedApiFormatIndex = AiApiFormat.entries.indexOfFirst { it == detailApiFormat }.coerceAtLeast(0)

                        SettingsDynamicSection("连接与协议") {
                            if (editingPreset != null) {
                                item { index, total ->
                                    SettingsClickItem(
                                        title = "供应商名称",
                                        subtitle = editingPreset.name,
                                        icon = Icons.Rounded.Edit,
                                        showChevron = true,
                                        index = index,
                                        total = total,
                                        onClick = { showRenameDialog = true },
                                    )
                                }
                            }
                            item { index, total ->
                                SettingsDropdownItem(
                                    title = s.ai.apiFormatTitle,
                                    subtitle = s.ai.apiFormatNote(detailApiFormat, detailResolvedFormat),
                                    options = apiFormatOptions,
                                    selectedIndex = selectedApiFormatIndex,
                                    icon = Icons.Rounded.Tune,
                                    onSelect = { idx ->
                                        confirmHaptic()
                                        updateDetailPresetOrLive(apiFormat = AiApiFormat.entries[idx])
                                        testResult = null
                                        testIsSuccess = null
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            if (detailResolvedFormat == AiApiFormat.OPENAI) {
                                item { index, total ->
                                    SettingsSwitchItem(
                                        title = "启用 OpenAI Responses API (/responses)",
                                        subtitle = "开启后 AI 助手与搜索 Agent 优先走 /responses（携带 reasoning.effort），不支持时自动回退 /chat/completions",
                                        icon = Icons.Rounded.AutoAwesome,
                                        checked = detailUseResponses,
                                        onCheckedChange = { enabled ->
                                            confirmHaptic()
                                            updateDetailPresetOrLive(useResponsesApi = enabled)
                                        },
                                        modifier = Modifier.settingsSearchTarget("ai_responses_api", targetSettingId),
                                        index = index,
                                        total = total,
                                    )
                                }
                            }
                            item { index, total ->
                                SettingsTextInputItem(
                                    title = s.ai.baseUriTitle,
                                    value = detailBaseUri,
                                    onCommit = { value -> updateDetailPresetOrLive(baseUri = value.trim()) },
                                    validate = { value -> if (value.isBlank()) s.ai.baseUriRequired else null },
                                    subtitle = s.ai.baseUriNote,
                                    placeholder = when (detailResolvedFormat) {
                                        AiApiFormat.ANTHROPIC -> "https://api.anthropic.com/v1"
                                        AiApiFormat.GEMINI_NATIVE -> "https://generativelanguage.googleapis.com/v1beta"
                                        else -> "https://api.openai.com/v1"
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsTextInputItem(
                                    title = s.ai.apiKeyTitle,
                                    value = detailApiKey,
                                    onCommit = { value ->
                                        val trimmed = value.trim()
                                        updateDetailPresetOrLive(apiKey = trimmed)
                                        if (trimmed.isNotBlank()) {
                                            isTesting = true
                                            testResult = null
                                            testIsSuccess = null
                                            probeNotice = null
                                            scope.launch {
                                                val probeCfg = buildProbeConfig().copy(apiKey = trimmed)
                                                val result = manager.testConnection(probeCfg)
                                                isTesting = false
                                                result.fold(
                                                    onSuccess = { latency ->
                                                        testIsSuccess = true
                                                        testResult = s.ai.testConnectionSucceeded(latency)
                                                        val pulled = manager.fetchAvailableModels(probeCfg).getOrDefault(emptyList())
                                                        if (pulled.isNotEmpty()) {
                                                            fetchedModels = pulled
                                                            probeNotice = "已探测到 ${pulled.size} 个可用模型，可在下方「拉取模型」中勾选保存。"
                                                        }
                                                    },
                                                    onFailure = { failure ->
                                                        testIsSuccess = false
                                                        testResult = failure.message ?: s.ai.testConnectionFailed
                                                    },
                                                )
                                            }
                                        }
                                    },
                                    validate = { null },
                                    subtitle = s.ai.apiKeyNote,
                                    obscureText = true,
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = if (isTesting) s.ai.testingConnection else s.ai.testConnection,
                                    subtitle = s.ai.testConnectionNote,
                                    icon = Icons.Rounded.Speed,
                                    enabled = !isTesting,
                                    index = index,
                                    total = total,
                                    onClick = { runConnectionTest(useDetail = true) },
                                )
                            }
                        }

                        if (detailResolvedFormat == AiApiFormat.ANTHROPIC) {
                            SettingsNote(
                                text = "Claude 原生 Messages 协议（x-api-key + anthropic-version）。官方填 https://api.anthropic.com 即可，第三方中转带或不带 /v1 均可。",
                                emphasis = SettingsNoteEmphasis.TIP,
                            )
                        }
                        testResult?.let { message ->
                            SettingsNote(
                                text = message,
                                emphasis = if (testIsSuccess == true) SettingsNoteEmphasis.SUCCESS else SettingsNoteEmphasis.ERROR,
                            )
                        }
                        probeNotice?.let { SettingsNote(text = it, emphasis = SettingsNoteEmphasis.INFO) }

                        // 模型管理（RikkaHub 风格：清晰操作按钮 + 逐行模型清单）
                        SettingsDynamicSection("模型管理（${detailSavedModels.size}）") {
                            item { index, total ->
                                AiModelPickerRow(
                                    title = "默认模型",
                                    selectedModel = detailModel,
                                    globalDefaultModel = detailModel,
                                    savedModels = detailSavedModels,
                                    fetchedModels = fetchedModels,
                                    recommendedModels = detailProviderType.presetModels,
                                    allowFollowDefault = false,
                                    onSelectModel = { picked -> updateDetailPresetOrLive(model = picked) },
                                    onAddManualModel = { newModel ->
                                        updateDetailPresetOrLive(
                                            models = (detailSavedModels + newModel).distinct(),
                                            model = newModel,
                                        )
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = if (isFetchingModels) s.ai.fetchingModels else "拉取模型并勾选保存",
                                    subtitle = s.ai.fetchModelsNote,
                                    icon = Icons.Rounded.Download,
                                    enabled = !isFetchingModels,
                                    index = index,
                                    total = total,
                                    onClick = ::fetchModelsForDetail,
                                )
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = "手动添加模型…",
                                    subtitle = "弹窗输入一个或多个模型 ID（逗号或换行分隔）",
                                    icon = Icons.Rounded.Add,
                                    index = index,
                                    total = total,
                                    onClick = { showAddModelsDialog = true },
                                )
                            }
                            detailSavedModels.forEach { modelId ->
                                val isDefault = modelId == detailModel
                                item { index, total ->
                                    SettingsClickItem(
                                        title = modelId,
                                        subtitle = if (isDefault) "默认使用" else "点击设为默认模型",
                                        icon = if (isDefault) Icons.Rounded.Check else Icons.Rounded.AutoAwesome,
                                        selected = isDefault,
                                        mergeSemantics = false,
                                        index = index,
                                        total = total,
                                        onClick = {
                                            confirmHaptic()
                                            updateDetailPresetOrLive(model = modelId)
                                        },
                                        trailingContent = {
                                            IconButton(
                                                onClick = {
                                                    val nextList = detailSavedModels.filterNot { it == modelId }
                                                    val nextDefault = if (isDefault) nextList.firstOrNull() ?: detailProviderType.defaultModel else detailModel
                                                    updateDetailPresetOrLive(models = nextList, model = nextDefault)
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "删除模型",
                                                    tint = if (isDefault) {
                                                        MaterialTheme.colorScheme.onSecondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        modelError?.let { SettingsNote(text = it, emphasis = SettingsNoteEmphasis.ERROR) }

                        val effortEntries = AiReasoningEffort.entries
                        val effortIdx = effortEntries.indexOf(detailReasoningEffort).coerceAtLeast(0)
                        val contextPresets = listOf(0, 32_000, 64_000, 128_000, 200_000, 1_000_000)
                        val contextLabels = listOf("默认（自动）", "32K tokens", "64K tokens", "128K tokens", "200K tokens", "1M tokens")
                        val contextIdx = contextPresets.indexOf(detailMaxContext).takeIf { it >= 0 } ?: 0

                        SettingsSection("默认推理与上下文") {
                            SettingsDropdownItem(
                                title = "推理强度（Thinking / Effort）",
                                subtitle = "${detailReasoningEffort.displayName} · ${detailReasoningEffort.description}",
                                options = effortEntries.map { "${it.displayName} — ${it.description}" },
                                selectedIndex = effortIdx,
                                icon = Icons.Rounded.Tune,
                                onSelect = { idx ->
                                    confirmHaptic()
                                    updateDetailPresetOrLive(reasoningEffort = effortEntries[idx])
                                },
                                index = 0,
                                total = 3,
                            )
                            SettingsDropdownItem(
                                title = "最大上下文窗口（预设）",
                                subtitle = "当前：${formatContextLimit(detailMaxContext)}",
                                options = contextLabels,
                                selectedIndex = contextIdx,
                                icon = Icons.Rounded.Speed,
                                onSelect = { idx ->
                                    confirmHaptic()
                                    updateDetailPresetOrLive(maxContextTokens = contextPresets[idx])
                                },
                                index = 1,
                                total = 3,
                            )
                            SettingsTextInputItem(
                                title = "自定义最大上下文（tokens）",
                                value = if (detailMaxContext > 0) detailMaxContext.toString() else "",
                                onCommit = { value ->
                                    updateDetailPresetOrLive(maxContextTokens = (value.trim().toIntOrNull() ?: 0).coerceAtLeast(0))
                                },
                                validate = { value ->
                                    if (value.isBlank()) null
                                    else if (value.trim().toIntOrNull() == null || value.trim().toInt() < 0) "请输入非负整数"
                                    else null
                                },
                                subtitle = "留空或 0 使用默认策略；如 131072、200000、1000000",
                                placeholder = "0",
                                index = 2,
                                total = 3,
                            )
                        }

                        if (editingPreset != null) {
                            SettingsDynamicSection("管理预设") {
                                if (!detailIsActive) {
                                    item { index, total ->
                                        SettingsButtonItem(
                                            text = "设为当前使用",
                                            subtitle = "所有 AI 功能与助手将切换到「${editingPreset.name}」",
                                            icon = Icons.Rounded.Check,
                                            index = index,
                                            total = total,
                                            onClick = {
                                                confirmHaptic()
                                                manager.selectCustomPreset(editingPreset.id)
                                                UiEvents.notify("已切换至「${editingPreset.name}」")
                                            },
                                        )
                                    }
                                }
                                item { index, total ->
                                    SettingsButtonItem(
                                        text = "删除此供应商",
                                        subtitle = "移除「${editingPreset.name}」及其保存的模型列表",
                                        icon = Icons.Rounded.DeleteOutline,
                                        index = index,
                                        total = total,
                                        onClick = {
                                            val removedName = editingPreset.name
                                            manager.deleteCustomPreset(editingPreset.id)
                                            editingPresetId = null
                                            category = AiSettingsCategory.PROVIDERS
                                            UiEvents.notify("已删除「$removedName」")
                                        },
                                    )
                                }
                            }
                        }
                    }

                    AiSettingsCategory.MODELS -> {
                        SettingsSection("默认模型") {
                            AiModelPickerRow(
                                title = s.ai.modelTitle,
                                selectedModel = config.model,
                                globalDefaultModel = config.model,
                                savedModels = allSavedModelsGlobal,
                                fetchedModels = fetchedModels,
                                recommendedModels = config.provider.presetModels,
                                allowFollowDefault = false,
                                hintSubtitle = activeSourceLabel,
                                onSelectModel = { picked ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(model = picked))
                                },
                                onAddManualModel = { newModel ->
                                    manager.addCustomModels(newModel)
                                },
                                index = 0,
                                total = 2,
                            )
                            SettingsClickItem(
                                title = "管理当前供应商与模型",
                                subtitle = "$activeSourceLabel · 已保存 ${config.customModels.size} 个模型 · 拉取或增删",
                                icon = Icons.Rounded.Link,
                                showChevron = true,
                                index = 1,
                                total = 2,
                                onClick = {
                                    editingPresetId = activeCustomPreset?.id
                                    category = AiSettingsCategory.PROVIDER_DETAIL
                                },
                            )
                        }

                        val effortEntries = AiReasoningEffort.entries
                        val effortIndex = effortEntries.indexOf(config.reasoningEffort).coerceAtLeast(0)
                        val contextPresets = listOf(0, 32_000, 64_000, 128_000, 200_000, 1_000_000)
                        val contextLabels = listOf("默认（自动）", "32K tokens", "64K tokens", "128K tokens", "200K tokens", "1M tokens")
                        val contextSelectedIdx = contextPresets.indexOf(config.maxContextTokens).takeIf { it >= 0 } ?: 0

                        SettingsSection("推理与上下文") {
                            SettingsDropdownItem(
                                title = "推理强度（Thinking / Effort）",
                                subtitle = "${config.reasoningEffort.displayName} · ${config.reasoningEffort.description}",
                                options = effortEntries.map { "${it.displayName} — ${it.description}" },
                                selectedIndex = effortIndex,
                                icon = Icons.Rounded.Tune,
                                modifier = Modifier.settingsSearchTarget("ai_reasoning_effort", targetSettingId),
                                onSelect = { idx ->
                                    confirmHaptic()
                                    manager.setReasoningEffort(effortEntries[idx])
                                },
                                index = 0,
                                total = 3,
                            )
                            SettingsDropdownItem(
                                title = "最大上下文窗口（预设）",
                                subtitle = "当前：${formatContextLimit(config.maxContextTokens)}（Agent 会话按此阈值自动折叠旧工具输出）",
                                options = contextLabels,
                                selectedIndex = contextSelectedIdx,
                                icon = Icons.Rounded.Speed,
                                modifier = Modifier.settingsSearchTarget("ai_max_context", targetSettingId),
                                onSelect = { idx ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(maxContextTokens = contextPresets[idx]))
                                },
                                index = 1,
                                total = 3,
                            )
                            SettingsTextInputItem(
                                title = "自定义最大上下文（tokens）",
                                value = if (config.maxContextTokens > 0) config.maxContextTokens.toString() else "",
                                onCommit = { value ->
                                    val parsed = value.trim().toIntOrNull()
                                    manager.updateConfig(config.copy(maxContextTokens = (parsed ?: 0).coerceAtLeast(0)))
                                },
                                validate = { value ->
                                    if (value.isBlank()) null
                                    else if (value.trim().toIntOrNull() == null || value.trim().toInt() < 0) "请输入非负整数"
                                    else null
                                },
                                subtitle = "留空或填 0 使用默认策略；如 131072、200000、1000000",
                                placeholder = "0",
                                index = 2,
                                total = 3,
                            )
                        }

                        SettingsSection(s.ai.sectionGeneration) {
                            SettingsSliderItem(
                                title = s.ai.temperatureTitle,
                                subtitle = s.ai.temperatureNote,
                                value = temperatureDraft,
                                onValueChange = { value -> temperatureDraft = value },
                                onValueChangeFinished = {
                                    manager.updateConfig(config.copy(temperature = temperatureDraft))
                                },
                                valueRange = 0f..1f,
                                steps = 9,
                                valueLabel = "${(temperatureDraft * 100).toInt()}%",
                                index = 0,
                                total = 1,
                            )
                        }

                        SettingsDynamicSection(s.ai.sectionBehavior) {
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.ai.streamTitle,
                                    subtitle = s.ai.streamNote,
                                    checked = config.streamEnabled,
                                    onCheckedChange = {
                                        manager.updateConfig(config.copy(streamEnabled = it))
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            if (a2uiEntryEnabled) {
                                item { index, total ->
                                    SettingsSwitchItem(
                                        title = s.ai.offlineTitle,
                                        subtitle = s.ai.offlineNote,
                                        checked = config.offlineSimulation,
                                        onCheckedChange = {
                                            manager.updateConfig(config.copy(offlineSimulation = it))
                                        },
                                        index = index,
                                        total = total,
                                    )
                                }
                                item { index, total ->
                                    SettingsSwitchItem(
                                        title = s.ai.motionTitle,
                                        subtitle = s.ai.motionNote,
                                        checked = config.expressiveMotion,
                                        onCheckedChange = {
                                            manager.updateConfig(config.copy(expressiveMotion = it))
                                        },
                                        index = index,
                                        total = total,
                                        modifier = Modifier.settingsSearchTarget("ai_expressive_motion", targetSettingId),
                                    )
                                }
                                item { index, total ->
                                    SettingsSwitchItem(
                                        title = s.ai.hapticTitle,
                                        subtitle = s.ai.hapticNote,
                                        checked = config.hapticFeedback,
                                        onCheckedChange = {
                                            manager.updateConfig(config.copy(hapticFeedback = it))
                                        },
                                        index = index,
                                        total = total,
                                    )
                                }
                            }
                        }
                    }

                    AiSettingsCategory.FEATURES -> {
                        SettingsNote(
                            text = "点击任意功能行展开细项；所有专用模型均通过统一选择器切换。",
                            flat = true,
                        )

                        // 1. 歌词翻译
                        ExpandableFeatureSection(
                            title = s.ai.lyricsTranslationTitle,
                            subtitle = featureSummary(
                                enabled = config.lyricsTranslationEnabled,
                                modelOverride = config.lyricsTranslationModel,
                                extra = if (config.lyricsTranslationAutoTranslate) "自动翻译" else "手动触发",
                            ),
                            icon = Icons.Rounded.Translate,
                            checked = config.lyricsTranslationEnabled,
                            expanded = expandedFeature == AiFeatureId.LYRICS_TRANSLATION,
                            modifier = Modifier.settingsSearchTarget("ai_lyrics_translation", targetSettingId),
                            onToggleExpand = { toggleExpand(AiFeatureId.LYRICS_TRANSLATION) },
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.LYRICS_TRANSLATION, enabled)
                            },
                        ) {
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.ai.lyricsTranslationAutoTitle,
                                    subtitle = s.ai.lyricsTranslationAutoNote,
                                    checked = config.lyricsTranslationAutoTranslate,
                                    onCheckedChange = { manager.updateConfig(config.copy(lyricsTranslationAutoTranslate = it)) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                val targetOptions = AiLyricsTargetLanguage.entries
                                val selectedLang = AiLyricsTargetLanguage.fromCode(config.lyricsTranslationTargetLanguage)
                                SettingsDropdownItem(
                                    title = s.ai.lyricsTranslationTargetLanguageTitle,
                                    subtitle = s.ai.lyricsTranslationTargetLanguageName(selectedLang),
                                    options = targetOptions.map(s.ai::lyricsTranslationTargetLanguageName),
                                    selectedIndex = targetOptions.indexOf(selectedLang).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        confirmHaptic()
                                        manager.updateConfig(config.copy(lyricsTranslationTargetLanguage = targetOptions[idx].code))
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.ai.lyricsTranslationSkipExistingTitle,
                                    subtitle = s.ai.lyricsTranslationSkipExistingNote,
                                    checked = config.lyricsTranslationSkipExisting,
                                    onCheckedChange = { manager.updateConfig(config.copy(lyricsTranslationSkipExisting = it)) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                AiModelPickerRow(
                                    title = s.ai.lyricsTranslationModelTitle,
                                    selectedModel = config.lyricsTranslationModel,
                                    globalDefaultModel = config.model,
                                    savedModels = allSavedModelsGlobal,
                                    fetchedModels = fetchedModels,
                                    recommendedModels = config.provider.presetModels,
                                    onSelectModel = { picked -> manager.updateConfig(config.copy(lyricsTranslationModel = picked)) },
                                    onAddManualModel = { manager.addCustomModels(it) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = s.ai.lyricsTranslationClearCache,
                                    subtitle = s.ai.lyricsTranslationCacheNote(cachedTranslationCount),
                                    icon = Icons.Rounded.DeleteSweep,
                                    enabled = cachedTranslationCount > 0,
                                    index = index,
                                    total = total,
                                    onClick = {
                                        confirmHaptic()
                                        val removed = runCatching { translationService?.clearCache() ?: 0 }.getOrDefault(0)
                                        cachedTranslationCount = 0
                                        cacheClearFeedback = s.ai.lyricsTranslationCacheCleared(removed)
                                    },
                                )
                            }
                        }

                        // 2. AI 曲库搜索
                        ExpandableFeatureSection(
                            title = s.ai.aiSearchFeatureTitle,
                            subtitle = featureSummary(
                                enabled = config.aiSearchEnabled,
                                modelOverride = config.aiSearchModel,
                                extra = if (config.hasEmbeddingConfig()) "已配向量" else "关键词/意图",
                            ),
                            icon = Icons.Rounded.Search,
                            checked = config.aiSearchEnabled,
                            expanded = expandedFeature == AiFeatureId.AI_SEARCH,
                            onToggleExpand = { toggleExpand(AiFeatureId.AI_SEARCH) },
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.AI_SEARCH, enabled)
                            },
                        ) {
                            item { index, total ->
                                AiModelPickerRow(
                                    title = s.ai.aiSearchModelTitle,
                                    selectedModel = config.aiSearchModel,
                                    globalDefaultModel = config.model,
                                    savedModels = allSavedModelsGlobal,
                                    fetchedModels = fetchedModels,
                                    recommendedModels = config.provider.presetModels,
                                    onSelectModel = { picked -> manager.updateConfig(config.copy(aiSearchModel = picked)) },
                                    onAddManualModel = { manager.addCustomModels(it) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                AiModelPickerRow(
                                    title = s.ai.embeddingModelTitle,
                                    selectedModel = config.embeddingModel,
                                    globalDefaultModel = "",
                                    savedModels = allSavedModelsGlobal.filter { it.contains("embed", ignoreCase = true) },
                                    fetchedModels = fetchedModels.filter { it.contains("embed", ignoreCase = true) },
                                    recommendedModels = embeddingRecommended,
                                    followDefaultLabel = "不使用向量化",
                                    onSelectModel = { picked -> manager.updateConfig(config.copy(embeddingModel = picked)) },
                                    onAddManualModel = { manager.addCustomModels(it) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsTextInputItem(
                                    title = s.ai.embeddingBaseUriTitle,
                                    value = config.embeddingBaseUri,
                                    onCommit = { manager.updateConfig(config.copy(embeddingBaseUri = it.trim())) },
                                    validate = { null },
                                    subtitle = s.ai.embeddingBaseUriNote,
                                    placeholder = config.baseUri,
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsTextInputItem(
                                    title = s.ai.embeddingApiKeyTitle,
                                    value = config.embeddingApiKey,
                                    onCommit = { manager.updateConfig(config.copy(embeddingApiKey = it.trim())) },
                                    validate = { null },
                                    subtitle = s.ai.embeddingApiKeyNote,
                                    obscureText = true,
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                val dimValues = listOf(0, 256, 512, 768, 1024, 1536)
                                val dimOptions = dimValues.map { d -> if (d == 0) s.ai.embeddingDimensionsDefault else "$d" }
                                val selectedDimIdx = dimValues.indexOf(config.embeddingDimensions).coerceAtLeast(0)
                                SettingsDropdownItem(
                                    title = s.ai.embeddingDimensionsTitle,
                                    subtitle = s.ai.embeddingDimensionsNote,
                                    options = dimOptions,
                                    selectedIndex = selectedDimIdx,
                                    onSelect = { pickedIdx ->
                                        confirmHaptic()
                                        manager.updateConfig(config.copy(embeddingDimensions = dimValues.getOrElse(pickedIdx) { 0 }))
                                        LibraryVectorIndex.shared.requestSync()
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.ai.aiSearchProfilingTitle,
                                    subtitle = s.ai.aiSearchProfilingNote,
                                    checked = config.songProfilingEnabled,
                                    onCheckedChange = { enabled ->
                                        confirmHaptic()
                                        manager.updateConfig(config.copy(songProfilingEnabled = enabled))
                                        if (enabled) LibraryVectorIndex.shared.requestSync()
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = "进阶搜索挂载外部 MCP 工具",
                                    subtitle = "通过 Streamable HTTP 连接远端 MCP Server（全平台通用）",
                                    checked = config.aiSearchMcpEnabled,
                                    onCheckedChange = { manager.updateConfig(config.copy(aiSearchMcpEnabled = it)) },
                                    index = index,
                                    total = total,
                                )
                            }
                            if (config.aiSearchMcpEnabled) {
                                item { index, total ->
                                    SettingsTextInputItem(
                                        title = "MCP Server 地址",
                                        value = config.aiSearchMcpServerUrl,
                                        onCommit = { manager.updateConfig(config.copy(aiSearchMcpServerUrl = it.trim())) },
                                        validate = { null },
                                        subtitle = "Streamable HTTP 端点（如 https://your-mcp.example/mcp）",
                                        placeholder = "https://.../mcp",
                                        index = index,
                                        total = total,
                                    )
                                }
                                item { index, total ->
                                    SettingsTextInputItem(
                                        title = "MCP Bearer Token（可选）",
                                        value = config.aiSearchMcpAuthToken,
                                        onCommit = { manager.updateConfig(config.copy(aiSearchMcpAuthToken = it.trim())) },
                                        validate = { null },
                                        subtitle = "如远端 MCP 需要鉴权，填写访问令牌（本地加密存储）",
                                        obscureText = true,
                                        index = index,
                                        total = total,
                                    )
                                }
                            }
                            item { index, total ->
                                val hasAnyCache = cachedEmbeddingCount > 0 || cachedVectorIndexCount > 0 || cachedProfileCount > 0
                                SettingsButtonItem(
                                    text = s.ai.aiSearchClearCache,
                                    subtitle = aiSearchCacheFeedback ?: s.ai.aiSearchIndexCacheNote(
                                        cachedCount = cachedEmbeddingCount,
                                        vectorCount = cachedVectorIndexCount,
                                        profileCount = cachedProfileCount,
                                    ),
                                    icon = Icons.Rounded.DeleteSweep,
                                    enabled = hasAnyCache,
                                    index = index,
                                    total = total,
                                    onClick = {
                                        confirmHaptic()
                                        AiSearchEngine.shared.clearCaches()
                                        cachedEmbeddingCount = 0
                                        cachedVectorIndexCount = 0
                                        cachedProfileCount = 0
                                        aiSearchCacheFeedback = s.ai.aiSearchCacheCleared
                                    },
                                )
                            }
                        }

                        // 3. 逐字歌词对齐
                        ExpandableFeatureSection(
                            title = s.ai.karaokeAlignmentTitle,
                            subtitle = featureSummary(
                                enabled = config.karaokeAlignmentEnabled,
                                modelOverride = config.karaokeAlignmentModel,
                                extra = "需音频输入模型",
                            ),
                            icon = Icons.Rounded.GraphicEq,
                            checked = config.karaokeAlignmentEnabled,
                            expanded = expandedFeature == AiFeatureId.KARAOKE_ALIGNMENT,
                            modifier = Modifier.settingsSearchTarget("ai_karaoke_alignment", targetSettingId),
                            onToggleExpand = { toggleExpand(AiFeatureId.KARAOKE_ALIGNMENT) },
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    pendingKaraokeConfirm = true
                                } else {
                                    confirmHaptic()
                                    manager.setFeatureEnabled(AiFeatureId.KARAOKE_ALIGNMENT, false)
                                }
                            },
                        ) {
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.ai.karaokeAlignmentSkipExistingTitle,
                                    subtitle = s.ai.karaokeAlignmentSkipExistingNote,
                                    checked = config.karaokeAlignmentSkipExistingWordLevel,
                                    onCheckedChange = { manager.updateConfig(config.copy(karaokeAlignmentSkipExistingWordLevel = it)) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                AiModelPickerRow(
                                    title = s.ai.karaokeAlignmentModelTitle,
                                    selectedModel = config.karaokeAlignmentModel,
                                    globalDefaultModel = config.model,
                                    savedModels = allSavedModelsGlobal,
                                    fetchedModels = fetchedModels,
                                    recommendedModels = (AiProviderType.GEMINI.presetModels + AiProviderType.OPENAI.presetModels).distinct(),
                                    hintSubtitle = "需支持音频输入",
                                    onSelectModel = { picked -> manager.updateConfig(config.copy(karaokeAlignmentModel = picked)) },
                                    onAddManualModel = { manager.addCustomModels(it) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = s.ai.karaokeAlignmentClearCache,
                                    subtitle = s.ai.karaokeAlignmentCacheNote(cachedAlignmentCount),
                                    icon = Icons.Rounded.DeleteSweep,
                                    enabled = cachedAlignmentCount > 0,
                                    index = index,
                                    total = total,
                                    onClick = {
                                        confirmHaptic()
                                        val removed = runCatching { alignmentService?.clearCache() ?: 0 }.getOrDefault(0)
                                        cachedAlignmentCount = 0
                                        cacheClearFeedback = s.ai.karaokeAlignmentCacheCleared(removed)
                                    },
                                )
                            }
                        }

                        // 4. 队列「接着听」
                        ExpandableFeatureSection(
                            title = s.ai.queueContinueTitle,
                            subtitle = featureSummary(
                                enabled = config.queueContinueEnabled,
                                modelOverride = config.queueContinueModel,
                                extra = if (config.queueContinueAuto) "队尾自动续播" else "手动触发",
                            ),
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            checked = config.queueContinueEnabled,
                            expanded = expandedFeature == AiFeatureId.QUEUE_CONTINUE,
                            modifier = Modifier.settingsSearchTarget("ai_queue_continue", targetSettingId),
                            onToggleExpand = { toggleExpand(AiFeatureId.QUEUE_CONTINUE) },
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.QUEUE_CONTINUE, enabled)
                            },
                        ) {
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.ai.queueContinueAutoTitle,
                                    subtitle = s.ai.queueContinueAutoNote,
                                    checked = config.queueContinueAuto,
                                    onCheckedChange = { manager.updateConfig(config.copy(queueContinueAuto = it)) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                AiModelPickerRow(
                                    title = s.ai.queueContinueModelTitle,
                                    selectedModel = config.queueContinueModel,
                                    globalDefaultModel = config.model,
                                    savedModels = allSavedModelsGlobal,
                                    fetchedModels = fetchedModels,
                                    recommendedModels = config.provider.presetModels,
                                    onSelectModel = { picked -> manager.updateConfig(config.copy(queueContinueModel = picked)) },
                                    onAddManualModel = { manager.addCustomModels(it) },
                                    index = index,
                                    total = total,
                                )
                            }
                        }

                        // 5. 年度声音编年史
                        ExpandableFeatureSection(
                            title = s.ai.annualInsightsTitle,
                            subtitle = featureSummary(
                                enabled = config.annualInsightsEnabled,
                                modelOverride = config.annualInsightsModel,
                                extra = "缓存 $cachedAnnualCount 份",
                            ),
                            icon = Icons.Rounded.AutoAwesome,
                            checked = config.annualInsightsEnabled,
                            expanded = expandedFeature == AiFeatureId.ANNUAL_INSIGHTS,
                            modifier = Modifier.settingsSearchTarget("ai_annual_insights", targetSettingId),
                            onToggleExpand = { toggleExpand(AiFeatureId.ANNUAL_INSIGHTS) },
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.ANNUAL_INSIGHTS, enabled)
                            },
                        ) {
                            item { index, total ->
                                AiModelPickerRow(
                                    title = s.ai.annualInsightsModelTitle,
                                    selectedModel = config.annualInsightsModel,
                                    globalDefaultModel = config.model,
                                    savedModels = allSavedModelsGlobal,
                                    fetchedModels = fetchedModels,
                                    recommendedModels = config.provider.presetModels,
                                    onSelectModel = { picked -> manager.updateConfig(config.copy(annualInsightsModel = picked)) },
                                    onAddManualModel = { manager.addCustomModels(it) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = s.ai.annualInsightsClearCache,
                                    subtitle = s.ai.annualInsightsCacheNote(cachedAnnualCount),
                                    icon = Icons.Rounded.DeleteSweep,
                                    enabled = cachedAnnualCount > 0,
                                    index = index,
                                    total = total,
                                    onClick = {
                                        confirmHaptic()
                                        val removed = runCatching { annualAiCache?.clear() ?: 0 }.getOrDefault(0)
                                        cp.player.app.insights.AnnualAiNarrativeService.shared.clearCachedStates()
                                        cachedAnnualCount = 0
                                        cacheClearFeedback = s.ai.annualInsightsCacheCleared(removed)
                                    },
                                )
                            }
                        }

                        // 6. AI 助手
                        ExpandableFeatureSection(
                            title = "AI 助手（Agent 工作台）",
                            subtitle = featureSummary(
                                enabled = config.aiAssistantEnabled,
                                modelOverride = config.aiAssistantModel,
                                extra = when (config.aiAssistantDefaultMode) {
                                    "CHAT" -> "问答模式"
                                    "AGENT" -> "Agent 循环"
                                    else -> "自动模式"
                                },
                            ),
                            icon = Icons.Rounded.AutoAwesome,
                            checked = config.aiAssistantEnabled,
                            expanded = expandedFeature == AiFeatureId.AI_ASSISTANT,
                            modifier = Modifier.settingsSearchTarget("ai_assistant", targetSettingId),
                            onToggleExpand = { toggleExpand(AiFeatureId.AI_ASSISTANT) },
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.AI_ASSISTANT, enabled)
                            },
                        ) {
                            item { index, total ->
                                val modeKeys = listOf("AUTO", "CHAT", "AGENT")
                                val modeLabels = listOf("自动（推荐）", "问答 / Ask（只读）", "完整 Agent 循环")
                                SettingsDropdownItem(
                                    title = "AI 助手默认模式",
                                    subtitle = "可在助手输入框上方随时切换",
                                    options = modeLabels,
                                    selectedIndex = modeKeys.indexOf(config.aiAssistantDefaultMode).coerceAtLeast(0),
                                    onSelect = { idx -> manager.updateConfig(config.copy(aiAssistantDefaultMode = modeKeys[idx])) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                val policyKeys = listOf("ASK_MUTATIONS", "ASK_DESTRUCTIVE_ONLY")
                                val policyLabels = listOf("修改与高风险操作均内联确认", "仅高风险/破坏性操作确认")
                                SettingsDropdownItem(
                                    title = "工具执行权限策略",
                                    subtitle = "破坏性操作始终强制确认",
                                    options = policyLabels,
                                    selectedIndex = policyKeys.indexOf(config.aiAssistantPermissionPolicy).coerceAtLeast(0),
                                    onSelect = { idx -> manager.updateConfig(config.copy(aiAssistantPermissionPolicy = policyKeys[idx])) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                AiModelPickerRow(
                                    title = "AI 助手专用模型（可选）",
                                    selectedModel = config.aiAssistantModel,
                                    globalDefaultModel = config.model,
                                    savedModels = allSavedModelsGlobal,
                                    fetchedModels = fetchedModels,
                                    recommendedModels = config.provider.presetModels,
                                    hintSubtitle = "建议选支持 tool_calls 的模型",
                                    onSelectModel = { picked -> manager.updateConfig(config.copy(aiAssistantModel = picked)) },
                                    onAddManualModel = { manager.addCustomModels(it) },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsButtonItem(
                                    text = "打开 AI 助手工作台",
                                    subtitle = "进入独立对话与 Agent 操作界面（Ctrl+Shift+A / ⌘+Shift+A）",
                                    icon = Icons.Rounded.AutoAwesome,
                                    index = index,
                                    total = total,
                                    onClick = { navigator.push(AppRoute.AiAssistant()) },
                                )
                            }
                        }

                        // 7. 私人 DJ 台（按入口开关显示）
                        if (a2uiEntryEnabled) {
                            SettingsSection(s.ai.a2uiFeatureTitle) {
                                SettingsSwitchItem(
                                    title = s.ai.a2uiFeatureTitle,
                                    subtitle = s.ai.a2uiFeatureNote,
                                    icon = Icons.Rounded.AutoAwesome,
                                    checked = config.a2uiEnabled,
                                    onCheckedChange = { enabled ->
                                        confirmHaptic()
                                        manager.setFeatureEnabled(AiFeatureId.A2UI_DJ_DESK, enabled)
                                    },
                                    index = 0,
                                    total = 1,
                                )
                            }
                        }

                        when (val progress = alignmentProgress) {
                            AiAlignmentProgress.Idle -> Unit
                            is AiAlignmentProgress.Aligning -> SettingsNote(
                                text = s.ai.karaokeAlignmentStatusAligning(progress.trackTitle, progress.model),
                                emphasis = SettingsNoteEmphasis.INFO,
                            )
                            is AiAlignmentProgress.Succeeded -> {
                                val audioSuffix = if (progress.audioNote.isNotBlank()) " · ${progress.audioNote}" else ""
                                SettingsNote(
                                    text = s.ai.karaokeAlignmentStatusSucceeded(
                                        trackTitle = progress.trackTitle,
                                        model = progress.model,
                                        alignedLines = progress.alignedLines,
                                        totalLines = progress.totalLines,
                                        elapsedMs = progress.elapsedMs,
                                        fromCache = progress.fromCache,
                                    ) + audioSuffix,
                                    emphasis = SettingsNoteEmphasis.SUCCESS,
                                )
                            }
                            is AiAlignmentProgress.Skipped -> SettingsNote(
                                text = s.ai.karaokeAlignmentStatusSkipped(progress.trackTitle, progress.reason),
                                emphasis = SettingsNoteEmphasis.WARNING,
                            )
                            is AiAlignmentProgress.Failed -> SettingsNote(
                                text = s.ai.karaokeAlignmentStatusFailed(progress.trackTitle, progress.reason),
                                emphasis = SettingsNoteEmphasis.ERROR,
                            )
                        }

                        when (val tProgress = translationProgress) {
                            AiLyricsTranslationProgress.Idle -> Unit
                            is AiLyricsTranslationProgress.Translating -> SettingsNote(
                                text = s.ai.lyricsTranslationStatusTranslating(
                                    tProgress.trackTitle,
                                    tProgress.model,
                                    tProgress.targetLanguage,
                                ),
                                emphasis = SettingsNoteEmphasis.INFO,
                            )
                            is AiLyricsTranslationProgress.Succeeded -> SettingsNote(
                                text = s.ai.lyricsTranslationStatusSucceeded(
                                    trackTitle = tProgress.trackTitle,
                                    model = tProgress.model,
                                    translatedLines = tProgress.translatedLines,
                                    totalLines = tProgress.totalLines,
                                    elapsedMs = tProgress.elapsedMs,
                                    fromCache = tProgress.fromCache,
                                ),
                                emphasis = SettingsNoteEmphasis.SUCCESS,
                            )
                            is AiLyricsTranslationProgress.Skipped -> SettingsNote(
                                text = s.ai.lyricsTranslationStatusSkipped(tProgress.trackTitle, tProgress.reason),
                                emphasis = SettingsNoteEmphasis.WARNING,
                            )
                            is AiLyricsTranslationProgress.Failed -> SettingsNote(
                                text = s.ai.lyricsTranslationStatusFailed(tProgress.trackTitle, tProgress.reason),
                                emphasis = SettingsNoteEmphasis.ERROR,
                            )
                        }

                        cacheClearFeedback?.let { SettingsNote(text = it, emphasis = SettingsNoteEmphasis.INFO) }

                        SettingsNoteGroup(
                            title = "数据外发与成本说明（点击展开）",
                            notes = AiFeatureId.entries.map { "${it.displayName}：${it.summaryLine()}" },
                            emphasis = SettingsNoteEmphasis.INFO,
                            collapsible = true,
                            initiallyExpanded = false,
                        )
                    }

                    AiSettingsCategory.EXTENSIONS -> {
                        if (!config.aiAssistantEnabled) {
                            SettingsNote(
                                text = "当前已关闭「AI 助手」，开启后可使用技能、工作区文件与沙箱工具。多 MCP Server 配置仍可用于 AI 搜索。",
                                emphasis = SettingsNoteEmphasis.WARNING,
                            )
                        }
                        AiExtensionSettingsSection(config = config, manager = manager)
                    }

                    AiSettingsCategory.DIAGNOSTICS -> {
                        val budgetValues = listOf(0L, 100_000L, 500_000L, 2_000_000L, 10_000_000L)
                        val budgetOptions = listOf("不限制", "10 万 tokens", "50 万 tokens", "200 万 tokens", "1000 万 tokens")
                        SettingsSection("用量与预算") {
                            SettingsDropdownItem(
                                title = "近 30 天用量预算",
                                subtitle = "达到上限后 AI 功能暂停（已用 约 ${formatTokenCount(usageSnapshot.windowTokens)} tokens）",
                                options = budgetOptions,
                                selectedIndex = budgetValues.indexOf(config.tokenBudget).coerceAtLeast(0),
                                icon = Icons.Rounded.Speed,
                                onSelect = { index ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(tokenBudget = budgetValues[index]))
                                },
                                index = 0,
                                total = 2,
                            )
                            SettingsButtonItem(
                                text = "清零用量统计",
                                subtitle = "今天 ${usageSnapshot.todayRequests} 次 · 约 ${formatTokenCount(usageSnapshot.todayTokens)} tokens；近 30 天 ${usageSnapshot.windowRequests} 次",
                                icon = Icons.Rounded.DeleteSweep,
                                enabled = usageSnapshot.windowRequests > 0,
                                index = 1,
                                total = 2,
                                onClick = { confirmHaptic(); manager.usage.clear() },
                            )
                        }

                        if (usageSnapshot.byFeature.isNotEmpty()) {
                            SettingsNoteGroup(
                                title = "各功能用量明细（近 30 天，“约”表示部分为估算）",
                                notes = usageSnapshot.byFeature.entries
                                    .sortedByDescending { it.value.tokens }
                                    .map { (k, v) ->
                                        val approx = if (v.exactTokens < v.tokens) "约 " else ""
                                        "$k：${v.requests} 次 · $approx${formatTokenCount(v.tokens)} tokens"
                                    },
                                emphasis = SettingsNoteEmphasis.INFO,
                                collapsible = true,
                                initiallyExpanded = false,
                            )
                        }

                        SettingsSection(s.ai.sectionDiagnostics) {
                            SettingsButtonItem(
                                text = if (isTesting) s.ai.testingConnection else s.ai.testConnection,
                                subtitle = s.ai.testConnectionNote,
                                icon = Icons.Rounded.Speed,
                                enabled = !isTesting,
                                index = 0,
                                total = 3,
                                modifier = Modifier.settingsSearchTarget("ai_test_connection", targetSettingId),
                                onClick = { runConnectionTest(useDetail = false) },
                            )
                            SettingsButtonItem(
                                text = if (isGeneratingTest) s.ai.runningGenerationTest else s.ai.runGenerationTest,
                                subtitle = s.ai.generationTestNote,
                                icon = Icons.Rounded.AutoAwesome,
                                enabled = !isGeneratingTest,
                                index = 1,
                                total = 3,
                                onClick = {
                                    isGeneratingTest = true
                                    generationOutput = ""
                                    generationNotice = null
                                    generationError = null
                                    confirmHaptic()
                                    scope.launch {
                                        val result = manager.runGenerationTest(
                                            onChunk = { chunk -> generationOutput += chunk },
                                        )
                                        isGeneratingTest = false
                                        result.fold(
                                            onSuccess = { test ->
                                                generationOutput = test.content
                                                generationNotice = s.ai.generationTestSummary(
                                                    model = test.model,
                                                    firstTokenMs = test.firstTokenLatencyMs,
                                                    totalMs = test.totalLatencyMs,
                                                )
                                            },
                                            onFailure = { failure ->
                                                generationError = failure.message ?: s.ai.generationTestFailed
                                            },
                                        )
                                    }
                                },
                            )
                            SettingsSwitchItem(
                                title = s.ai.debugLoggingTitle,
                                subtitle = s.ai.debugLoggingNote,
                                icon = Icons.Rounded.BugReport,
                                checked = config.debugLogging,
                                onCheckedChange = { enabled ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(debugLogging = enabled))
                                },
                                index = 2,
                                total = 3,
                                modifier = Modifier.settingsSearchTarget("ai_debug_logging", targetSettingId),
                            )
                        }

                        testResult?.let { message ->
                            SettingsNote(
                                text = message,
                                emphasis = if (testIsSuccess == true) SettingsNoteEmphasis.SUCCESS else SettingsNoteEmphasis.ERROR,
                            )
                        }
                        generationError?.let { SettingsNote(text = it, emphasis = SettingsNoteEmphasis.ERROR) }
                        generationNotice?.let { SettingsNote(it) }
                        if (generationOutput.isNotBlank()) SettingsNote(generationOutput)

                        if (config.debugLogging || debugEntries.isNotEmpty()) {
                            AiDebugRawOutputPanel(
                                entries = debugEntries,
                                onCopy = { text ->
                                    clipboardManager.setText(AnnotatedString(text))
                                    UiEvents.notify(s.ai.debugCopied)
                                },
                                onClear = {
                                    confirmHaptic()
                                    AiDebugLog.clear()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun featureSummary(enabled: Boolean, modelOverride: String, extra: String): String {
    if (!enabled) return "已关闭"
    val modelPart = modelOverride.trim().ifEmpty { "跟随全局默认" }
    return "已开启 · $modelPart · $extra"
}

/**
 * 可折叠的 AI 功能卡片（默认收起高级配置，点标题行展开/收起，右侧开关独立控制启停）。
 */
@Composable
private fun ExpandableFeatureSection(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: SettingsSectionScope.() -> Unit,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "featureExpandRotate",
    )
    Column(modifier = modifier.fillMaxWidth()) {
        SettingsClickItem(
            title = title,
            subtitle = subtitle,
            icon = icon,
            index = 0,
            total = if (expanded) 2 else 1,
            mergeSemantics = false,
            subtitleMaxLines = 2,
            onClick = onToggleExpand,
            trailingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(onClick = onToggleExpand) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = if (expanded) "收起选项" else "展开选项",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.graphicsLayer { rotationZ = rotation },
                        )
                    }
                    Switch(
                        checked = checked,
                        onCheckedChange = onCheckedChange,
                    )
                }
            },
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(CpMotion.spatial()) + fadeIn(),
            exit = shrinkVertically(CpMotion.spatialFast()) + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = CpSpacing.listRowGap),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                val scope = SettingsSectionScope().apply(content)
                val total = scope.rows.size
                scope.rows.forEachIndexed { index, renderRow ->
                    renderRow(index, total)
                }
            }
        }
    }
}

@Composable
private fun AiDebugRawOutputPanel(
    entries: List<AiDebugEntry>,
    onCopy: (String) -> Unit,
    onClear: () -> Unit,
) {
    val s = cpStrings()
    var selectedEntryIndex by remember(entries.size) { mutableIntStateOf(0) }
    var showPrompt by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CpSpacing.formHorizontal, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BugReport,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                CpText(
                    text = s.ai.debugSectionTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (entries.isNotEmpty()) {
                    TextButton(onClick = onClear) {
                        CpText(s.ai.debugClearLogs, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (entries.isEmpty()) {
                CpText(
                    text = s.ai.debugEmpty,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val safeIndex = selectedEntryIndex.coerceIn(0, entries.lastIndex)
                val entry = entries[safeIndex]

                if (entries.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        entries.take(4).forEachIndexed { idx, item ->
                            TextButton(onClick = { selectedEntryIndex = idx }) {
                                val prefix = if (item.success) "✓" else "✕"
                                CpText(
                                    text = "$prefix ${item.feature.take(12)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (idx == safeIndex) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }

                CpText(
                    text = buildString {
                        append(if (entry.success) "✓ " else "✕ ")
                        append(entry.feature)
                        append(" · ")
                        append(entry.model)
                        append(" · ")
                        append(entry.elapsedMs)
                        append("ms")
                        if (entry.requestMeta.isNotBlank()) {
                            append("\n")
                            append(entry.requestMeta)
                        }
                        if (entry.statusSummary.isNotBlank()) {
                            append("\n")
                            append(entry.statusSummary)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.success) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    maxLines = Int.MAX_VALUE,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpText(
                        text = s.ai.debugRawResponseLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    if (entry.promptPreview.isNotBlank()) {
                        TextButton(onClick = { showPrompt = !showPrompt }) {
                            CpText(
                                text = if (showPrompt) s.ai.debugHidePrompt else s.ai.debugShowPrompt,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    TextButton(onClick = { onCopy(AiDebugLog.formatEntry(entry, includePrompt = showPrompt)) }) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        CpText(s.ai.debugCopyRaw, style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (showPrompt && entry.promptPreview.isNotBlank()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 160.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                        ) {
                            SelectionContainer {
                                CpText(
                                    text = "${s.ai.debugPromptLabel}:\n${entry.promptPreview}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = Int.MAX_VALUE,
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        SelectionContainer {
                            CpText(
                                text = entry.rawResponse.ifBlank { "<empty>" },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = Int.MAX_VALUE,
                            )
                        }
                    }
                }
            }
        }
    }
}
