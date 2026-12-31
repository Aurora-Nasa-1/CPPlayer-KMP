@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.a2ui.A2uiAgent
import cp.player.app.ui.a2ui.A2uiScene
import cp.player.app.ui.a2ui.A2uiSurfaceHost
import cp.player.app.ui.a2ui.A2uiTrackRef
import cp.player.app.ui.a2ui.rememberA2uiActionHandler
import cp.player.app.ui.a2ui.detectEqPreset
import cp.player.app.ui.a2ui.rememberA2uiRuntime
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.UiEvents
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import kotlinx.coroutines.launch

/**
 * 私人 DJ 台：极简顶栏 + 可滚动舞台 + 单行意图栏 + 固定底部输入栏。
 *
 * - 手机走底部弹层，桌面（自绘标题栏）走右侧抽屉，与歌曲详情一致。
 * - 总览态随切歌自动刷新；一旦进入 AI 结果态，切歌不再清空，需手动「返回总览」。
 */
@Composable
fun LivingDjDeskSheet(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val runtime = rememberA2uiRuntime()
    val s = cpStrings()
    val playback by AppModel.playback.state.collectAsState()
    val config by AiConfigManager.instance.configFlow.collectAsState()

    val track = remember(playback.currentTrack?.id) {
        playback.currentTrack?.let(A2uiTrackRef::from)
    }
    val queue = remember(playback.queue) { playback.queue.map(A2uiTrackRef::from) }
    var promptInput by remember { mutableStateOf("") }
    var inResult by remember { mutableStateOf(false) }
    val a2uiFeatureEnabled = config.isFeatureEnabled(AiFeatureId.A2UI_DJ_DESK)

    fun showOverview() {
        runtime.deleteAllSurfaces()
        if (a2uiFeatureEnabled && track != null) {
            val effect = AppModel.audioEffect()
            val preset = detectEqPreset(
                eqEnabled = effect.enabled && effect.equalizer.enabled,
                gains = effect.equalizer.bands.take(5).map { it.gainDb },
            )
            runtime.registerVerifiedTracks((listOf(track) + queue).distinctBy { it.mediaId })
            runtime.feed(A2uiAgent.djMessages(track, queue, s.ai, preset).joinToString("\n"))
            runtime.flush()
        }
    }

    fun submit(prompt: String, scene: A2uiScene) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        inResult = true
        promptInput = ""
        scope.launch { runtime.generate(trimmed, scene) }
    }

    val actionHandler = rememberA2uiActionHandler(
        runtime = runtime,
        onPrompt = { prompt, scene -> submit(prompt, scene) },
    )
    val navigator = cp.player.app.ui.navigation.LocalAppNavigator.current
    val aiAssistantEntryEnabled = cp.player.core.flags.FeatureFlags
        .observe(cp.player.core.flags.FeatureFlag.AI_ASSISTANT_ENTRY)
        .collectAsState().value

    LaunchedEffect(track?.mediaId, a2uiFeatureEnabled) {
        if (!inResult) showOverview()
    }

    val body: @Composable ColumnScope.() -> Unit = {
        DjDeskHeader(
            statusLine = if (runtime.isGenerating) runtime.statusLine else s.ai.djDeskEntryNote,
            isGenerating = runtime.isGenerating,
            showBack = inResult && !runtime.isGenerating && a2uiFeatureEnabled && track != null,
            onBack = {
                inResult = false
                showOverview()
            },
            onOpenFullAssistant = if (aiAssistantEntryEnabled && config.isFeatureEnabled(AiFeatureId.AI_ASSISTANT)) {
                {
                    onDismiss()
                    navigator.push(cp.player.app.presentation.navigation.AppRoute.AiAssistant())
                }
            } else null,
        )

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CpSpacing.pageHorizontal, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            runtime.errorText?.let { message ->
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CpText(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = Int.MAX_VALUE,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            A2uiSurfaceHost(
                runtime = runtime,
                actionHandler = actionHandler,
                expressiveMotion = config.expressiveMotion,
                emptyContent = {
                    CpEmptyState(
                        title = if (a2uiFeatureEnabled) s.ai.djDeskTitle else s.ai.djEmptyDisabled,
                        message = if (a2uiFeatureEnabled) s.ai.djEmptyNoTrack else s.ai.djEmptyDisabled,
                        icon = Icons.Rounded.AutoAwesome,
                    )
                },
            )

            if (config.debugLogging && runtime.rawOutput.isNotBlank()) {
                DjDeskDebugPanel(
                    rawOutput = runtime.rawOutput,
                    title = s.ai.djRawOutputTitle,
                    copyLabel = s.ai.debugCopyRaw,
                    copiedMessage = s.ai.debugCopied,
                )
            }
        }

        if (a2uiFeatureEnabled && track != null) {
            DjDeskComposer(
                track = track,
                activeScene = if (inResult) runtime.activeScene else null,
                isGenerating = runtime.isGenerating,
                promptInput = promptInput,
                onPromptChange = { promptInput = it },
                onSubmit = { prompt, scene -> submit(prompt, scene) },
            )
        }
    }

    if (LocalWindowChromeActive.current) {
        DesktopRightSideDrawer(onDismissRequest = onDismiss, width = 440.dp) {
            Spacer(Modifier.height(8.dp))
            body()
            Spacer(Modifier.height(12.dp))
        }
    } else {
        LegacyModalBottomSheet(
            onDismissRequest = onDismiss,
            bottomPadding = 12.dp,
            skipPartiallyExpanded = true,
        ) {
            body()
        }
    }
}

@Composable
private fun DjDeskHeader(
    statusLine: String,
    isGenerating: Boolean,
    showBack: Boolean,
    onBack: () -> Unit,
    onOpenFullAssistant: (() -> Unit)? = null,
) {
    val s = cpStrings()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CpSpacing.pageHorizontal, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            CpText(text = s.ai.djDeskTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            CpText(
                text = statusLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (onOpenFullAssistant != null && !isGenerating) {
            TextButton(
                onClick = onOpenFullAssistant,
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                CpText("完整助手", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        if (isGenerating) {
            CpLoadingIndicator(modifier = Modifier.size(22.dp), color = MaterialTheme.colorScheme.primary)
        } else if (showBack) {
            TextButton(
                onClick = onBack,
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                CpText(s.ai.djBackToOverview, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** 单行横滑意图栏 + 固定在底部的输入框。 */
@Composable
private fun DjDeskComposer(
    track: A2uiTrackRef,
    activeScene: A2uiScene?,
    isGenerating: Boolean,
    promptInput: String,
    onPromptChange: (String) -> Unit,
    onSubmit: (String, A2uiScene) -> Unit,
) {
    val s = cpStrings()
    val presets = listOf(
        Triple(A2uiScene.DJ_DESK, Icons.Rounded.AutoAwesome, s.ai.djAskAi to s.ai.djAskAiPrompt(track.title, track.artist)),
        Triple(A2uiScene.AUDIO_TUNING, Icons.Rounded.Equalizer, s.ai.djSceneTuneAction to s.ai.djTunePrompt(track.title, track.artist)),
        Triple(A2uiScene.CURATE_PLAYLIST, Icons.AutoMirrored.Rounded.QueueMusic, s.ai.djSceneCurateAction to s.ai.djCuratePrompt(track.title, track.artist)),
        Triple(A2uiScene.SEARCH_COPILOT, Icons.Rounded.Search, s.ai.djFindSimilar to s.ai.djFindSimilarPrompt(track.title, track.artist)),
        Triple(A2uiScene.LISTENING_INSIGHTS, Icons.Rounded.Insights, s.ai.djSceneInsightsAction to s.ai.djInsightsPrompt),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = CpSpacing.pageHorizontal)
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { (scene, icon, labelPrompt) ->
                val (label, prompt) = labelPrompt
                CpToggleChip(
                    checked = activeScene == scene,
                    onCheckedChange = { if (!isGenerating) onSubmit(prompt, scene) },
                    label = label,
                    icon = icon,
                    containerColor = cpNestedSurface(),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val sendScene = activeScene ?: A2uiScene.DJ_DESK
            OutlinedTextField(
                value = promptInput,
                onValueChange = onPromptChange,
                placeholder = {
                    CpText(
                        text = s.ai.djPromptPlaceholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                },
                singleLine = true,
                shape = CpShapes.full,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = cpNestedSurface(),
                    unfocusedContainerColor = cpNestedSurface(),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit(promptInput, sendScene) }),
                modifier = Modifier.weight(1f),
            )
            FilledIconButton(
                onClick = { onSubmit(promptInput, sendScene) },
                enabled = promptInput.isNotBlank() && !isGenerating,
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledIconButtonColors(),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = s.ai.djAskAi,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun DjDeskDebugPanel(
    rawOutput: String,
    title: String,
    copyLabel: String,
    copiedMessage: String,
) {
    val clipboard = LocalClipboardManager.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CpText(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(rawOutput))
                        UiEvents.notify(copiedMessage)
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(4.dp))
                    CpText(copyLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
            SelectionContainer {
                CpText(
                    text = rawOutput,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
}
