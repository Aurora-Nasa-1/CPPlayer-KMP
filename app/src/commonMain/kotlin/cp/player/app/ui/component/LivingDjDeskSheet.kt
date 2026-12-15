@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package cp.player.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import cp.player.app.ui.a2ui.rememberA2uiRuntime
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.UiEvents
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import kotlinx.coroutines.launch

/**
 * 私人 DJ 台（全自研 M3E A2UI 编排弹层）。
 *
 * 相比旧版「原生外壳 + 狭小 Basic Catalog 框」，新版将整套动态内容——
 * HeroBanner 氛围卡、SplitButton 播放/入队、5 段 EQ 频率可视化预设、
 * 分段 M3E 曲目列表、听歌洞察与自由提问交互——全部交由自研 M3E A2UI 引擎渲染，
 * 在 Android / Desktop / WasmJS 上保持一致的 M3 Expressive 视觉与动效。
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

    val actionHandler = rememberA2uiActionHandler(
        runtime = runtime,
        onPrompt = { prompt, scene ->
            scope.launch { runtime.generate(prompt, scene) }
        },
    )

    val a2uiFeatureEnabled = config.isFeatureEnabled(AiFeatureId.A2UI_DJ_DESK)

    LaunchedEffect(track?.mediaId, a2uiFeatureEnabled) {
        runtime.deleteAllSurfaces()
        if (a2uiFeatureEnabled && track != null) {
            val contextTracks = (listOf(track) + queue).distinctBy { it.mediaId }
            runtime.registerVerifiedTracks(contextTracks)
            runtime.feed(A2uiAgent.djMessages(track, queue, s.ai).joinToString("\n"))
            runtime.flush()
        }
    }

    LegacyModalBottomSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CpSpacing.pageHorizontal, vertical = 8.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = CpSpacing.formMaxWidth)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                DjDeskTopConsole(
                    statusLine = runtime.statusLine.ifBlank { s.ai.djDeskEntryNote },
                    isGenerating = runtime.isGenerating,
                    activeScene = runtime.activeScene,
                    enabled = a2uiFeatureEnabled,
                    promptInput = promptInput,
                    onPromptChange = { promptInput = it },
                    onSubmitPrompt = { query, scene ->
                        val trimmed = query.trim()
                        if (trimmed.isNotEmpty()) {
                            promptInput = ""
                            scope.launch { runtime.generate(trimmed, scene) }
                        }
                    },
                    onResetDefault = {
                        if (a2uiFeatureEnabled && track != null) {
                            runtime.deleteAllSurfaces()
                            runtime.registerVerifiedTracks((listOf(track) + queue).distinctBy { it.mediaId })
                            runtime.feed(A2uiAgent.djMessages(track, queue, s.ai).joinToString("\n"))
                            runtime.flush()
                        }
                    },
                    track = track,
                )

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

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun DjDeskTopConsole(
    statusLine: String,
    isGenerating: Boolean,
    activeScene: A2uiScene,
    enabled: Boolean,
    promptInput: String,
    onPromptChange: (String) -> Unit,
    onSubmitPrompt: (String, A2uiScene) -> Unit,
    onResetDefault: () -> Unit,
    track: A2uiTrackRef?,
) {
    val s = cpStrings()
    Surface(
        shape = MaterialTheme.shapes.largeIncreased,
        color = cpSheetInnerSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    CpText(
                        text = s.ai.djDeskTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                    )
                    CpText(
                        text = statusLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (isGenerating) {
                    CpLoadingIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (track != null && enabled) {
                    TextButton(
                        onClick = onResetDefault,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (enabled) {
                val scenePresets = listOf(
                    Triple(
                        A2uiScene.DJ_DESK,
                        Icons.Rounded.AutoAwesome,
                        s.ai.djAskAi to (track?.let { s.ai.djAskAiPrompt(it.title, it.artist) } ?: s.ai.djSceneDefaultPrompt),
                    ),
                    Triple(
                        A2uiScene.AUDIO_TUNING,
                        Icons.Rounded.Equalizer,
                        s.ai.djSceneTuneAction to (track?.let { s.ai.djTunePrompt(it.title, it.artist) } ?: s.ai.djSceneTuneFallbackPrompt),
                    ),
                    Triple(
                        A2uiScene.CURATE_PLAYLIST,
                        Icons.AutoMirrored.Rounded.QueueMusic,
                        s.ai.djSceneCurateAction to (track?.let { s.ai.djCuratePrompt(it.title, it.artist) } ?: s.ai.djSceneCurateFallbackPrompt),
                    ),
                    Triple(
                        A2uiScene.SEARCH_COPILOT,
                        Icons.Rounded.Search,
                        s.ai.djFindSimilar to (track?.let { s.ai.djFindSimilarPrompt(it.title, it.artist) } ?: s.ai.djSceneSearchFallbackPrompt),
                    ),
                    Triple(
                        A2uiScene.LISTENING_INSIGHTS,
                        Icons.Rounded.Insights,
                        s.ai.djSceneInsightsAction to s.ai.djInsightsPrompt,
                    ),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    scenePresets.forEach { (scene, icon, labelPrompt) ->
                        val (label, presetPrompt) = labelPrompt
                        CpToggleChip(
                            checked = activeScene == scene && isGenerating,
                            onCheckedChange = { onSubmitPrompt(presetPrompt, scene) },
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
                        keyboardActions = KeyboardActions(
                            onSend = { onSubmitPrompt(promptInput, activeScene) },
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    FilledIconButton(
                        onClick = { onSubmitPrompt(promptInput, activeScene) },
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
