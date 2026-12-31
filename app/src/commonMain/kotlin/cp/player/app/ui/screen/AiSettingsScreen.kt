package cp.player.app.ui.screen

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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.ai.AiSearchEngine
import cp.player.app.ai.LibraryVectorIndex
import cp.player.app.ai.SongProfileStore
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.a2ui.rememberA2uiEntryEnabled
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsDropdownItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsTextInputItem
import cp.player.app.ui.component.settingsSearchTarget
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.util.UiEvents
import cp.player.core.MusicBackend
import cp.player.core.ai.AiAlignmentProgress
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiDebugEntry
import cp.player.core.ai.AiDebugLog
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AiLyricsTargetLanguage
import cp.player.core.ai.AiLyricsTranslationProgress
import cp.player.core.ai.AiProviderType
import kotlinx.coroutines.launch

/**
 * AI 服务中心化配置与多功能开关页。
 *
 * ## 分层定位
 * - **全局配置（中心化）**：接口预设、基地址、API Key、默认模型与基础生成参数在此统一管理，
 *   所有 AI 子功能共用同一份凭证与模型路由；
 * - **多功能化开关**：各个 AI 能力以独立功能开关挂载于「AI 功能开关」分组，可按需开启或单独指定模型，
 *   先期提供「多模态逐字歌词高精度对齐」，并在开启 A2UI 入口时纳管「私人 DJ 台」。
 *
 * ## 版式
 * 全部走 [SettingsPage] + [SettingsSection] / [SettingsDynamicSection] + `Settings*Item`，
 * 与其余设置页同宽同距。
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
        var pendingKaraokeConfirm by remember { mutableStateOf(false) }
        var probeNotice by remember { mutableStateOf<String?>(null) }
        val clipboardManager = LocalClipboardManager.current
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
        val scope = rememberCoroutineScope()
        val haptics = LocalCpHaptics.current

        var isTesting by remember { mutableStateOf(false) }
        var testResult by remember { mutableStateOf<String?>(null) }
        var testIsSuccess by remember { mutableStateOf<Boolean?>(null) }
        var isFetchingModels by remember { mutableStateOf(false) }
        var availableModels by remember(config.provider) {
            mutableStateOf(config.provider.presetModels)
        }
        var modelError by remember { mutableStateOf<String?>(null) }
        var isGeneratingTest by remember { mutableStateOf(false) }
        var generationOutput by remember { mutableStateOf("") }
        var generationNotice by remember { mutableStateOf<String?>(null) }
        var generationError by remember { mutableStateOf<String?>(null) }

        val providerOptions = AiProviderType.entries.map(s.ai::providerName)
        val selectedProviderIndex = AiProviderType.entries
            .indexOfFirst { it == config.provider }
            .coerceAtLeast(0)
        val modelOptions = remember(availableModels, config.model, config.provider) {
            (availableModels + config.model + config.provider.defaultModel)
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
        }
        val selectedModelIndex = modelOptions
            .indexOfFirst { it == config.model }
            .takeIf { it >= 0 } ?: 0
        var temperatureDraft by remember(config.temperature) {
            mutableStateOf(config.temperature)
        }

        fun confirmHaptic() {
            if (config.hapticFeedback) haptics.perform(CpHaptic.Confirm)
        }

        CpRouteScaffold(
            title = s.ai.settingsTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                SettingsHeroCard(
                    title = when {
                        !config.enabled -> s.ai.heroDisabled
                        !config.hasValidCredentials() -> s.ai.heroNoKey
                        else -> config.model
                    },
                    subtitle = if (config.enabled) {
                        s.ai.heroSubtitle(
                            provider = s.ai.providerName(config.provider),
                            baseUri = config.baseUri,
                        )
                    } else {
                        s.ai.masterNote
                    },
                    icon = Icons.Rounded.Tune,
                    badgeText = if (config.enabled && config.hasValidCredentials()) {
                        s.ai.providerName(config.provider)
                    } else {
                        null
                    },
                )
                SettingsNote(s.ai.settingsIntro)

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

                SettingsSection(s.ai.sectionConnection) {
                    val modelRowTotal = 5
                    SettingsDropdownItem(
                        title = s.ai.providerTitle,
                        subtitle = s.ai.providerNote(config.provider),
                        options = providerOptions,
                        selectedIndex = selectedProviderIndex,
                        icon = Icons.Rounded.Link,
                        modifier = Modifier.settingsSearchTarget("ai_provider", targetSettingId),
                        onSelect = { index ->
                            confirmHaptic()
                            val preset = AiProviderType.entries[index]
                            manager.selectProviderPreset(preset)
                            availableModels = preset.presetModels
                            modelError = null
                            testResult = null
                            testIsSuccess = null
                            generationOutput = ""
                            generationNotice = null
                            generationError = null
                        },
                        index = 0,
                        total = modelRowTotal,
                    )
                    SettingsTextInputItem(
                        title = s.ai.baseUriTitle,
                        value = config.baseUri,
                        onCommit = { value ->
                            manager.updateConfig(config.copy(baseUri = value.trim()))
                        },
                        validate = { value ->
                            if (value.isBlank()) s.ai.baseUriRequired else null
                        },
                        subtitle = s.ai.baseUriNote,
                        index = 1,
                        total = modelRowTotal,
                    )
                    SettingsTextInputItem(
                        title = s.ai.apiKeyTitle,
                        value = config.apiKey,
                        onCommit = { value ->
                            manager.updateConfig(config.copy(apiKey = value.trim()))
                            if (value.isNotBlank()) {
                                // 填完 Key 自动验证连通并探测能力，避免用户用到某个功能时才发现 Key 不对
                                isTesting = true
                                testResult = null
                                testIsSuccess = null
                                probeNotice = null
                                scope.launch {
                                    val result = manager.verifyAndProbe()
                                    isTesting = false
                                    result.fold(
                                        onSuccess = { probe ->
                                            testIsSuccess = true
                                            testResult = s.ai.testConnectionSucceeded(probe.latencyMs)
                                            availableModels = probe.availableModels.ifEmpty { config.provider.presetModels }
                                            probeNotice = buildString {
                                                probe.autoEmbeddingModel?.let { append("已自动采用向量化模型：$it。") }
                                                if (!probe.supportsAudioInput) append("当前服务商可能不支持音频输入，「逐字歌词对齐」不可用。")
                                            }.ifBlank { null }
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
                        index = 2,
                        total = modelRowTotal,
                    )
                    SettingsDropdownItem(
                        title = s.ai.modelTitle,
                        subtitle = config.model,
                        options = modelOptions,
                        selectedIndex = selectedModelIndex,
                        icon = Icons.Rounded.AutoAwesome,
                        onSelect = { index ->
                            confirmHaptic()
                            manager.updateConfig(config.copy(model = modelOptions[index]))
                        },
                        index = 3,
                        total = modelRowTotal,
                    )
                    SettingsButtonItem(
                        text = if (isFetchingModels) s.ai.fetchingModels else s.ai.fetchModels,
                        subtitle = s.ai.fetchModelsNote,
                        icon = Icons.Rounded.Download,
                        enabled = !isFetchingModels,
                        index = 4,
                        total = modelRowTotal,
                        onClick = {
                            isFetchingModels = true
                            modelError = null
                            confirmHaptic()
                            scope.launch {
                                val result = manager.fetchAvailableModels()
                                isFetchingModels = false
                                result.fold(
                                    onSuccess = { models ->
                                        availableModels = models
                                    },
                                    onFailure = { failure ->
                                        modelError = failure.message ?: s.ai.fetchModelsFailed
                                    },
                                )
                            }
                        },
                    )
                }

                SettingsDynamicSection(s.ai.sectionFeatures) {
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.ai.karaokeAlignmentTitle,
                            subtitle = s.ai.karaokeAlignmentNote,
                            icon = Icons.Rounded.GraphicEq,
                            checked = config.karaokeAlignmentEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    pendingKaraokeConfirm = true
                                } else {
                                    confirmHaptic()
                                    manager.setFeatureEnabled(AiFeatureId.KARAOKE_ALIGNMENT, false)
                                }
                            },
                            index = index,
                            total = total,
                            modifier = Modifier.settingsSearchTarget("ai_karaoke_alignment", targetSettingId),
                        )
                    }
                    if (config.karaokeAlignmentEnabled) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.ai.karaokeAlignmentSkipExistingTitle,
                                subtitle = s.ai.karaokeAlignmentSkipExistingNote,
                                checked = config.karaokeAlignmentSkipExistingWordLevel,
                                onCheckedChange = { skip ->
                                    confirmHaptic()
                                    manager.updateConfig(
                                        config.copy(karaokeAlignmentSkipExistingWordLevel = skip),
                                    )
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsTextInputItem(
                                title = s.ai.karaokeAlignmentModelTitle,
                                value = config.karaokeAlignmentModel,
                                onCommit = { value ->
                                    manager.updateConfig(
                                        config.copy(karaokeAlignmentModel = value.trim()),
                                    )
                                },
                                validate = { null },
                                subtitle = s.ai.karaokeAlignmentModelNote,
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
                    if (a2uiEntryEnabled) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.ai.a2uiFeatureTitle,
                                subtitle = s.ai.a2uiFeatureNote,
                                icon = Icons.Rounded.AutoAwesome,
                                checked = config.a2uiEnabled,
                                onCheckedChange = { enabled ->
                                    confirmHaptic()
                                    manager.setFeatureEnabled(AiFeatureId.A2UI_DJ_DESK, enabled)
                                },
                                index = index,
                                total = total,
                            )
                        }
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.ai.lyricsTranslationTitle,
                            subtitle = s.ai.lyricsTranslationNote,
                            icon = Icons.Rounded.Translate,
                            checked = config.lyricsTranslationEnabled,
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.LYRICS_TRANSLATION, enabled)
                            },
                            index = index,
                            total = total,
                            modifier = Modifier.settingsSearchTarget("ai_lyrics_translation", targetSettingId),
                        )
                    }
                    if (config.lyricsTranslationEnabled) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.ai.lyricsTranslationAutoTitle,
                                subtitle = s.ai.lyricsTranslationAutoNote,
                                checked = config.lyricsTranslationAutoTranslate,
                                onCheckedChange = { auto ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(lyricsTranslationAutoTranslate = auto))
                                },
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
                                    val chosen = targetOptions[idx]
                                    manager.updateConfig(config.copy(lyricsTranslationTargetLanguage = chosen.code))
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
                                onCheckedChange = { skip ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(lyricsTranslationSkipExisting = skip))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsTextInputItem(
                                title = s.ai.lyricsTranslationModelTitle,
                                value = config.lyricsTranslationModel,
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(lyricsTranslationModel = value.trim()))
                                },
                                validate = { null },
                                subtitle = s.ai.lyricsTranslationModelNote,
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
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.ai.aiSearchFeatureTitle,
                            subtitle = s.ai.aiSearchFeatureNote,
                            icon = Icons.Rounded.Search,
                            checked = config.aiSearchEnabled,
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.AI_SEARCH, enabled)
                            },
                            index = index,
                            total = total,
                        )
                    }
                    if (config.aiSearchEnabled) {
                        item { index, total ->
                            SettingsTextInputItem(
                                title = s.ai.embeddingBaseUriTitle,
                                value = config.embeddingBaseUri,
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(embeddingBaseUri = value.trim()))
                                },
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
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(embeddingApiKey = value.trim()))
                                },
                                validate = { null },
                                subtitle = s.ai.embeddingApiKeyNote,
                                obscureText = true,
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsTextInputItem(
                                title = s.ai.embeddingModelTitle,
                                value = config.embeddingModel,
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(embeddingModel = value.trim()))
                                },
                                validate = { null },
                                subtitle = s.ai.embeddingModelNote,
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            val dimValues = listOf(0, 256, 512, 768, 1024, 1536)
                            val dimOptions = dimValues.map { d ->
                                if (d == 0) s.ai.embeddingDimensionsDefault else "$d"
                            }
                            val selectedDimIdx = dimValues.indexOf(config.embeddingDimensions).let {
                                if (it >= 0) it else 0
                            }
                            SettingsDropdownItem(
                                title = s.ai.embeddingDimensionsTitle,
                                subtitle = s.ai.embeddingDimensionsNote,
                                options = dimOptions,
                                selectedIndex = selectedDimIdx,
                                onSelect = { pickedIdx ->
                                    confirmHaptic()
                                    val targetDim = dimValues.getOrElse(pickedIdx) { 0 }
                                    manager.updateConfig(config.copy(embeddingDimensions = targetDim))
                                    LibraryVectorIndex.shared.requestSync()
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsTextInputItem(
                                title = s.ai.aiSearchModelTitle,
                                value = config.aiSearchModel,
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(aiSearchModel = value.trim()))
                                },
                                validate = { null },
                                subtitle = s.ai.aiSearchModelNote,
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
                                    if (enabled) {
                                        LibraryVectorIndex.shared.requestSync()
                                    }
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSwitchItem(
                                title = "优先使用 OpenAI Responses API",
                                subtitle = "进阶搜索 Agent 多轮工具调用优先走 /responses；遇不支持的端点自动回退 /chat/completions 或 JSON 动作协议。",
                                checked = config.openAiResponsesApiEnabled,
                                onCheckedChange = { enabled ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(openAiResponsesApiEnabled = enabled))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSwitchItem(
                                title = "进阶搜索挂载外部 MCP 工具",
                                subtitle = "通过 Streamable HTTP 连接远端 MCP Server（例如 Web 搜索、音乐百科），全平台通用。开启后查询词可能发送至该服务。",
                                checked = config.aiSearchMcpEnabled,
                                onCheckedChange = { enabled ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(aiSearchMcpEnabled = enabled))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        if (config.aiSearchMcpEnabled) {
                            item { index, total ->
                                SettingsTextInputItem(
                                    title = "MCP Server 地址",
                                    value = config.aiSearchMcpServerUrl,
                                    onCommit = { value ->
                                        manager.updateConfig(config.copy(aiSearchMcpServerUrl = value.trim()))
                                    },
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
                                    onCommit = { value ->
                                        manager.updateConfig(config.copy(aiSearchMcpAuthToken = value.trim()))
                                    },
                                    validate = { null },
                                    subtitle = "如远端 MCP 服务需要鉴权，填写访问令牌（本地加密存储）",
                                    obscureText = true,
                                    index = index,
                                    total = total,
                                )
                            }
                        }
                        item { index, total ->
                            val hasAnyCache = cachedEmbeddingCount > 0 ||
                                cachedVectorIndexCount > 0 ||
                                cachedProfileCount > 0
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
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.ai.queueContinueTitle,
                            subtitle = s.ai.queueContinueNote,
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            checked = config.queueContinueEnabled,
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.QUEUE_CONTINUE, enabled)
                            },
                            index = index,
                            total = total,
                            modifier = Modifier.settingsSearchTarget("ai_queue_continue", targetSettingId),
                        )
                    }
                    if (config.queueContinueEnabled) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.ai.queueContinueAutoTitle,
                                subtitle = s.ai.queueContinueAutoNote,
                                checked = config.queueContinueAuto,
                                onCheckedChange = { auto ->
                                    confirmHaptic()
                                    manager.updateConfig(config.copy(queueContinueAuto = auto))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsTextInputItem(
                                title = s.ai.queueContinueModelTitle,
                                value = config.queueContinueModel,
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(queueContinueModel = value.trim()))
                                },
                                validate = { null },
                                subtitle = s.ai.queueContinueModelNote,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.ai.annualInsightsTitle,
                            subtitle = s.ai.annualInsightsNote,
                            icon = Icons.Rounded.AutoAwesome,
                            checked = config.annualInsightsEnabled,
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.ANNUAL_INSIGHTS, enabled)
                            },
                            index = index,
                            total = total,
                            modifier = Modifier.settingsSearchTarget("ai_annual_insights", targetSettingId),
                        )
                    }
                    if (config.annualInsightsEnabled) {
                        item { index, total ->
                            SettingsTextInputItem(
                                title = s.ai.annualInsightsModelTitle,
                                value = config.annualInsightsModel,
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(annualInsightsModel = value.trim()))
                                },
                                validate = { null },
                                subtitle = s.ai.annualInsightsModelNote,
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
                    item { index, total ->
                        SettingsSwitchItem(
                            title = "AI 助手（Agent 工作台）",
                            subtitle = "独立多会话界面，支持即时问答、按需加载工具与领域指南、内联审批与撤销",
                            icon = Icons.Rounded.AutoAwesome,
                            checked = config.aiAssistantEnabled,
                            onCheckedChange = { enabled ->
                                confirmHaptic()
                                manager.setFeatureEnabled(AiFeatureId.AI_ASSISTANT, enabled)
                            },
                            index = index,
                            total = total,
                            modifier = Modifier.settingsSearchTarget("ai_assistant", targetSettingId),
                        )
                    }
                    if (config.aiAssistantEnabled) {
                        item { index, total ->
                            val modeKeys = listOf("AUTO", "CHAT", "AGENT")
                            val modeLabels = listOf("自动（推荐）", "即时问答（无工具）", "完整 Agent 循环")
                            SettingsDropdownItem(
                                title = "AI 助手默认模式",
                                subtitle = "可在助手输入框上方随时切换",
                                options = modeLabels,
                                selectedIndex = modeKeys.indexOf(config.aiAssistantDefaultMode).coerceAtLeast(0),
                                onSelect = { idx ->
                                    manager.updateConfig(config.copy(aiAssistantDefaultMode = modeKeys[idx]))
                                },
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
                                onSelect = { idx ->
                                    manager.updateConfig(config.copy(aiAssistantPermissionPolicy = policyKeys[idx]))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsTextInputItem(
                                title = "AI 助手专用模型（可选）",
                                value = config.aiAssistantModel,
                                onCommit = { value ->
                                    manager.updateConfig(config.copy(aiAssistantModel = value.trim()))
                                },
                                validate = { null },
                                subtitle = "留空则复用全局主模型；建议选择支持 tool_calls 的强推理模型",
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsButtonItem(
                                text = "打开 AI 助手工作台",
                                subtitle = "进入独立对话与 Agent 操作界面（快捷键 Ctrl+Shift+A / ⌘+Shift+A）",
                                icon = Icons.Rounded.AutoAwesome,
                                index = index,
                                total = total,
                                onClick = {
                                    navigator.push(cp.player.app.presentation.navigation.AppRoute.AiAssistant())
                                },
                            )
                        }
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

                cacheClearFeedback?.let { message ->
                    SettingsNote(
                        text = message,
                        emphasis = SettingsNoteEmphasis.INFO,
                    )
                }

                probeNotice?.let { SettingsNote(text = it, emphasis = SettingsNoteEmphasis.INFO) }

                SettingsNote(
                    text = "数据外发与成本说明\n" + AiFeatureId.entries.joinToString("\n") {
                        "· ${it.displayName}：${it.summaryLine()}"
                    },
                    emphasis = SettingsNoteEmphasis.INFO,
                )

                run {
                    fun fmt(n: Long) = if (n >= 10_000) "${n / 10_000}.${(n % 10_000) / 1_000} 万" else n.toString()
                    val budgetValues = listOf(0L, 100_000L, 500_000L, 2_000_000L, 10_000_000L)
                    val budgetOptions = listOf("不限制", "10 万 tokens", "50 万 tokens", "200 万 tokens", "1000 万 tokens")
                    SettingsSection("用量与预算") {
                        SettingsDropdownItem(
                            title = "近 30 天用量预算",
                            subtitle = "达到上限后 AI 功能暂停（已用 约 ${fmt(usageSnapshot.windowTokens)} tokens）",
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
                            subtitle = "今天 ${usageSnapshot.todayRequests} 次 · 约 ${fmt(usageSnapshot.todayTokens)} tokens；近 30 天 ${usageSnapshot.windowRequests} 次",
                            icon = Icons.Rounded.DeleteSweep,
                            enabled = usageSnapshot.windowRequests > 0,
                            index = 1,
                            total = 2,
                            onClick = { confirmHaptic(); manager.usage.clear() },
                        )
                    }
                    if (usageSnapshot.byFeature.isNotEmpty()) {
                        SettingsNote(
                            text = "各功能用量（近 30 天，“约”表示部分为估算）\n" +
                                usageSnapshot.byFeature.entries.sortedByDescending { it.value.tokens }.joinToString("\n") { (k, v) ->
                                    val approx = if (v.exactTokens < v.tokens) "约 " else ""
                                    "· $k：${v.requests} 次 · $approx${fmt(v.tokens)} tokens"
                                },
                            emphasis = SettingsNoteEmphasis.INFO,
                        )
                    }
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

                SettingsSection(s.ai.sectionDiagnostics) {
                    SettingsButtonItem(
                        text = if (isTesting) s.ai.testingConnection else s.ai.testConnection,
                        subtitle = s.ai.testConnectionNote,
                        icon = Icons.Rounded.Speed,
                        enabled = !isTesting,
                        index = 0,
                        total = 3,
                        modifier = Modifier.settingsSearchTarget("ai_test_connection", targetSettingId),
                        onClick = {
                            isTesting = true
                            testResult = null
                            testIsSuccess = null
                            confirmHaptic()
                            scope.launch {
                                val result = manager.testConnection()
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
                        },
                    )
                    SettingsButtonItem(
                        text = if (isGeneratingTest) {
                            s.ai.runningGenerationTest
                        } else {
                            s.ai.runGenerationTest
                        },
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

                // 诊断结果只在这里出现一次：按钮副标题保持静态说明。
                testResult?.let { message ->
                    SettingsNote(
                        text = message,
                        emphasis = if (testIsSuccess == true) {
                            SettingsNoteEmphasis.INFO
                        } else {
                            SettingsNoteEmphasis.ERROR
                        },
                    )
                }

                modelError?.let { message ->
                    SettingsNote(
                        text = message,
                        emphasis = SettingsNoteEmphasis.ERROR,
                    )
                }

                generationError?.let { message ->
                    SettingsNote(
                        text = message,
                        emphasis = SettingsNoteEmphasis.ERROR,
                    )
                }

                generationNotice?.let { notice ->
                    SettingsNote(notice)
                }

                if (generationOutput.isNotBlank()) {
                    SettingsNote(generationOutput)
                }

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
