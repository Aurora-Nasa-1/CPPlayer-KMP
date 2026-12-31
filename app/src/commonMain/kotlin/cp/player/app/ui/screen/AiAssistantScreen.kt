package cp.player.app.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.ai.assistant.AiAssistantController
import cp.player.app.ai.assistant.AssistantMessage
import cp.player.app.ai.assistant.AssistantMessageRole
import cp.player.app.ai.assistant.AssistantSeedContext
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.assistant.AskUserQuestionCard
import cp.player.app.ui.component.assistant.AssistantApprovalCard
import cp.player.app.ui.component.assistant.AssistantComposerBar
import cp.player.app.platform.rememberDirectoryPicker
import cp.player.app.ui.component.assistant.AssistantContextInspector
import cp.player.app.ui.component.assistant.AssistantMarkdown
import cp.player.app.ui.component.assistant.AssistantSessionListPane
import cp.player.app.ui.component.assistant.AssistantWelcomeView
import cp.player.app.ui.component.assistant.ChoicePromptCard
import cp.player.app.ui.component.assistant.InlineA2uiBlock
import cp.player.app.ui.component.assistant.WorkStepsAccordion
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.util.UiEvents
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import kotlinx.coroutines.launch

/**
 * 独立 AI 助手全能 Agent 工作台（自适应三栏桌面 / 双栏抽屉平板 / 单栏手机）。
 *
 * - 支持即时问答（Chat）、自动（Auto）与完整多步 Agent 循环（Agent）；
 * - 初始系统提示词极小，工具与领域指南按需加载；
 * - 内联渲染思考轨迹、工具步骤、审批确认卡、撤销按钮、任务计划与 A2UI 卡片。
 */
class AiAssistantScreen(
    private val initialPrompt: String = "",
    private val sessionId: String? = null,
    private val seedContext: AssistantSeedContext? = null,
    private val embedded: Boolean = false,
) : RoutePage {

    @Composable
    override fun Content() {
        val controller = remember { AiAssistantController.shared }
        val navigator = LocalAppNavigator.current
        val state by controller.state.collectAsState()
        val aiConfig by AiConfigManager.instance.configFlow.collectAsState()
        val isExpanded = LocalIsExpanded.current
        val scope = rememberCoroutineScope()
        val clipboard = LocalClipboardManager.current

        var input by remember { mutableStateOf(initialPrompt) }
        var showInspector by remember { mutableStateOf(false) }
        var showMobileProfileSheet by remember { mutableStateOf(false) }
        var showDesktopHistory by remember { mutableStateOf(true) }
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val listState = rememberLazyListState()
        val pickWorkspaceDir = rememberDirectoryPicker { dir ->
            if (!dir.isNullOrBlank()) {
                controller.attachExternalDirectory(dir)
                UiEvents.notify("已挂载工作区：${dir.substringAfterLast('/').substringAfterLast('\\')}")
            }
        }

        DisposableEffect(Unit) {
            cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = true
            onDispose {
                cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = false
            }
        }

        SideEffect {
            controller.bindHost(
                navigatorProvider = { navigator },
                routeSummaryProvider = { navigator.currentKey ?: "ai_assistant" },
            )
        }

        LaunchedEffect(Unit) {
            controller.ensureInitialized()
            sessionId?.takeIf { it.isNotBlank() }?.let { controller.selectSession(it) }
            if (seedContext != null) {
                controller.applySeed(seedContext)
                if (seedContext.initialPrompt.isNotBlank() && !seedContext.autoSend) {
                    input = seedContext.initialPrompt
                }
            } else if (initialPrompt.isNotBlank()) {
                input = initialPrompt
            }
        }

        // 流式输出时自动保持底部可见
        val lastContentLen = state.messages.lastOrNull()?.content?.length ?: 0
        val lastToolCount = state.messages.lastOrNull()?.toolCalls?.size ?: 0
        LaunchedEffect(state.messages.size, lastContentLen, lastToolCount, state.pendingApproval, state.pendingQuestion) {
            if (state.messages.isNotEmpty()) {
                runCatching { listState.animateScrollToItem(state.messages.lastIndex) }
            }
        }

        fun submit(text: String = input) {
            val clean = text.trim()
            if (clean.isEmpty() || state.isRunning) return
            input = ""
            controller.sendMessage(clean)
        }

        val chatBody: @Composable (Modifier) -> Unit = { bodyModifier ->
            Column(
                modifier = bodyModifier
                    .fillMaxSize()
                    .imePadding(),
            ) {
                if (!aiConfig.hasValidCredentials() || !aiConfig.isFeatureEnabled(AiFeatureId.AI_ASSISTANT)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Info, null, Modifier.size(18.dp))
                            Text(
                                text = when {
                                    !aiConfig.enabled -> "全局 AI 总开关已关闭"
                                    !aiConfig.isFeatureEnabled(AiFeatureId.AI_ASSISTANT) -> "AI 助手开关已关闭"
                                    else -> "尚未配置 API Key，配置后即可开启完整问答与 Agent 操控"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { navigator.push(AppRoute.AiSettings) }) {
                                Text("去配置")
                            }
                        }
                    }
                }

                val activePersonaName = if (state.profile.persona == cp.player.app.ai.assistant.AssistantPersonaPreset.CUSTOM) {
                    state.profile.customPersonaName.ifBlank { "助手" }
                } else {
                    state.profile.persona.defaultCallName
                }
                // 简洁内联控制条：历史 / 新对话 / 当前人设胶囊（不再堆在顶栏）
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(
                        onClick = {
                            if (isExpanded) showDesktopHistory = !showDesktopHistory
                            else scope.launch { drawerState.open() }
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = "历史会话", modifier = Modifier.size(20.dp))
                    }
                    Text(
                        text = state.activeSessionTitle.ifBlank { "新对话" },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    if (!state.activeWorkspaceRoot.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(
                                    text = state.workspaceLabel.ifBlank { "工作区" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                )
                                IconButton(
                                    onClick = { controller.bindSessionWorkspace(null) },
                                    modifier = Modifier.size(18.dp),
                                ) {
                                    Icon(Icons.Rounded.Close, "解绑工作区", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (showInspector || showMobileProfileSheet) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        onClick = {
                            if (isExpanded) showInspector = !showInspector
                            else showMobileProfileSheet = true
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Tune, null, Modifier.size(14.dp))
                            Text(activePersonaName, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    IconButton(
                        onClick = { controller.createNewSession() },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "新对话", modifier = Modifier.size(20.dp))
                    }
                }
                if (state.isRunning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (state.messages.isEmpty()) {
                    AssistantWelcomeView(
                        personaName = activePersonaName,
                        onPickPrompt = { prompt, mode ->
                            mode?.let(controller::setMode)
                            submit(prompt)
                        },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize().widthIn(max = 880.dp),
                        ) {
                            items(state.messages, key = { it.id }) { msg ->
                                AssistantMessageRow(
                                    message = msg,
                                    isLast = msg.id == state.messages.lastOrNull()?.id,
                                    isRunning = state.isRunning,
                                    onCopy = {
                                        clipboard.setText(AnnotatedString(msg.content))
                                        UiEvents.notify("已复制内容")
                                    },
                                    onRegenerate = controller::regenerateLastResponse,
                                    onFork = {
                                        controller.forkSessionFromMessage(msg.id)
                                        UiEvents.notify("已分叉到新会话")
                                    },
                                    onEditUser = { newText, resend ->
                                        controller.editUserMessage(msg.id, newText, resend = resend)
                                    },
                                    onEditAssistant = { newText ->
                                        controller.editAssistantMessage(msg.id, newText)
                                    },
                                    onUndo = { callId, undoId -> controller.undoToolAction(msg.id, callId, undoId) },
                                    onPickChoice = { choice -> submit(choice) },
                                    onFollowUpPrompt = { prompt -> submit(prompt) },
                                )
                            }
                            state.pendingApproval?.let { approval ->
                                item(key = "approval_${approval.callId}") {
                                    AssistantApprovalCard(
                                        approval = approval,
                                        onDecision = controller::resolveApproval,
                                    )
                                }
                            }
                            state.pendingQuestion?.let { question ->
                                item(key = "question_${question.callId}") {
                                    AskUserQuestionCard(
                                        pending = question,
                                        onAnswer = controller::resolveQuestion,
                                    )
                                }
                            }
                        }
                    }
                }

                AssistantComposerBar(
                    input = input,
                    onInputChange = { input = it },
                    mode = state.mode,
                    onModeChange = controller::setMode,
                    attachedChips = state.attachedChips,
                    onToggleQuickChip = controller::toggleChip,
                    onRemoveChip = controller::removeChip,
                    isRunning = state.isRunning,
                    pausedCanContinue = state.pausedCanContinue,
                    onSend = { submit() },
                    onStop = controller::stopGeneration,
                    onContinue = controller::continuePausedTask,
                    availableSkills = state.availableSkills,
                    onPickExternalDirectory = pickWorkspaceDir,
                    onAttachSkill = controller::attachSkillChip,
                    reasoningEffort = aiConfig.reasoningEffort,
                    onReasoningEffortChange = { effort ->
                        AiConfigManager.instance.setReasoningEffort(effort)
                        UiEvents.notify("推理强度已切为：${effort.displayName}")
                    },
                )
            }
        }

        val sessionPane: @Composable () -> Unit = {
            AssistantSessionListPane(
                sessions = state.sessions,
                activeSessionId = state.activeSessionId,
                knownWorkspaces = state.knownWorkspaces,
                onSelect = {
                    controller.selectSession(it)
                    scope.launch { drawerState.close() }
                },
                onNewSession = {
                    controller.createNewSession(workspaceRoot = null)
                    scope.launch { drawerState.close() }
                },
                onNewWorkspaceSession = { ws ->
                    controller.createNewSession(workspaceRoot = ws)
                    scope.launch { drawerState.close() }
                },
                onPickWorkspace = pickWorkspaceDir,
                onTogglePin = controller::togglePinSession,
                onDelete = controller::deleteSession,
                onClearAll = controller::clearAllSessions,
                onOpenAiSettings = {
                    scope.launch { drawerState.close() }
                    navigator.push(AppRoute.AiSettings)
                },
            )
        }

        val contentWithChrome: @Composable (Modifier) -> Unit = { scaffoldModifier ->
            if (isExpanded) {
                Row(scaffoldModifier.fillMaxSize()) {
                    if (showDesktopHistory) {
                        Box(
                            Modifier
                                .width(248.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.5f)),
                        ) {
                            sessionPane()
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                    chatBody(Modifier.weight(1f))
                    if (showInspector) {
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Box(
                            Modifier
                                .width(264.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.4f)),
                        ) {
                            AssistantContextInspector(
                                state = state,
                                onSelectPersona = controller::selectPersona,
                                onUpdateCustomPersona = controller::updateCustomPersona,
                                onUpdateUserName = controller::updatePreferredUserName,
                                onToggleAutoLearn = controller::setAutoLearnEnabled,
                                onRemoveTrait = controller::removeUserTrait,
                                onClearTraits = controller::clearUserTraits,
                                onOpenAiSettings = { navigator.push(AppRoute.AiSettings) },
                            )
                        }
                    }
                }
            } else {
                chatBody(scaffoldModifier)
            }
        }

        val scaffoldContent: @Composable () -> Unit = {
            CpRouteScaffold(
                title = "AI 助手",
                onBack = if (embedded) null else ({ navigator.pop() }),
                embedded = embedded,
            ) { pageModifier ->
                contentWithChrome(pageModifier)
            }
        }

        if (isExpanded) {
            scaffoldContent()
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(modifier = Modifier.width(280.dp)) {
                        sessionPane()
                    }
                },
            ) {
                scaffoldContent()
            }
            if (showMobileProfileSheet) {
                @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
                ModalBottomSheet(
                    onDismissRequest = { showMobileProfileSheet = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    AssistantContextInspector(
                        state = state,
                        onSelectPersona = controller::selectPersona,
                        onUpdateCustomPersona = controller::updateCustomPersona,
                        onUpdateUserName = controller::updatePreferredUserName,
                        onToggleAutoLearn = controller::setAutoLearnEnabled,
                        onRemoveTrait = controller::removeUserTrait,
                        onClearTraits = controller::clearUserTraits,
                        onOpenAiSettings = {
                            showMobileProfileSheet = false
                            navigator.push(AppRoute.AiSettings)
                        },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantMessageRow(
    message: AssistantMessage,
    isLast: Boolean,
    isRunning: Boolean,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onFork: () -> Unit,
    onEditUser: (newText: String, resend: Boolean) -> Unit,
    onEditAssistant: (newText: String) -> Unit,
    onUndo: (callId: String, undoId: String) -> Unit,
    onPickChoice: (String) -> Unit,
    onFollowUpPrompt: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var isEditing by remember(message.id) { mutableStateOf(false) }
    var draftText by remember(message.id, message.content) { mutableStateOf(message.content) }

    if (message.role == AssistantMessageRole.USER) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (isEditing) {
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        minLines = 2,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { isEditing = false; draftText = message.content }) { Text("取消") }
                        TextButton(
                            enabled = draftText.isNotBlank(),
                            onClick = {
                                isEditing = false
                                onEditUser(draftText, false)
                            },
                        ) { Text("仅保存") }
                        Button(
                            enabled = draftText.isNotBlank() && !isRunning,
                            onClick = {
                                isEditing = false
                                onEditUser(draftText, true)
                            },
                        ) { Text("保存并重发") }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                    color = cs.primaryContainer,
                    modifier = Modifier.widthIn(max = 620.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (message.contextChips.isNotEmpty()) {
                            Text(
                                text = message.contextChips.joinToString("  ") { "@${it.label}" },
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                        }
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onPrimaryContainer,
                        )
                    }
                }
                if (!isRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (message.isEdited) {
                            Text("已编辑", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant.copy(alpha = 0.6f))
                        }
                        IconButton(onClick = { draftText = message.content; isEditing = true }, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.Edit, "修改消息", Modifier.size(13.dp), tint = cs.onSurfaceVariant.copy(alpha = 0.7f))
                        }
                        IconButton(onClick = onFork, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.CallSplit, "从此分叉", Modifier.size(13.dp), tint = cs.onSurfaceVariant.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WorkStepsAccordion(
                reasoning = message.reasoning,
                toolCalls = message.toolCalls,
                planItems = message.planItems,
                startedAtMs = message.startedAtMs.takeIf { it > 0L } ?: message.createdAtMs,
                completedAtMs = message.completedAtMs,
                isStreaming = message.isStreaming,
                onUndo = onUndo,
            )
            if (isEditing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        minLines = 3,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { isEditing = false; draftText = message.content }) { Text("取消") }
                        Button(
                            onClick = {
                                isEditing = false
                                onEditAssistant(draftText)
                            },
                        ) { Text("保存") }
                    }
                }
            } else if (message.content.isNotBlank() || message.isStreaming) {
                if (message.isError) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.errorContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            AssistantMarkdown(markdown = message.content)
                        }
                    }
                } else if (message.content.isBlank() && message.isStreaming) {
                    Text(
                        text = "正在生成回复…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                } else {
                    AssistantMarkdown(markdown = message.content)
                }
            }
            if (message.a2uiMessages.isNotEmpty()) {
                InlineA2uiBlock(messages = message.a2uiMessages, onFollowUpPrompt = onFollowUpPrompt)
            }
            message.choicePrompt?.let { prompt ->
                ChoicePromptCard(prompt = prompt, onSelect = onPickChoice)
            }
            if (!message.isStreaming && !isEditing && (message.content.isNotBlank() || message.toolCalls.isNotEmpty())) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (message.content.isNotBlank()) {
                        IconButton(onClick = onCopy, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.ContentCopy, "复制", Modifier.size(13.dp), tint = cs.onSurfaceVariant.copy(alpha = 0.72f))
                        }
                    }
                    if (!isRunning) {
                        IconButton(onClick = { draftText = message.content; isEditing = true }, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.Edit, "修改消息", Modifier.size(13.dp), tint = cs.onSurfaceVariant.copy(alpha = 0.72f))
                        }
                        IconButton(onClick = onFork, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.CallSplit, "从此分叉", Modifier.size(13.dp), tint = cs.onSurfaceVariant.copy(alpha = 0.72f))
                        }
                    }
                    if (isLast && !isRunning) {
                        IconButton(onClick = onRegenerate, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.Refresh, "重新生成", Modifier.size(13.dp), tint = cs.onSurfaceVariant.copy(alpha = 0.72f))
                        }
                    }
                    val metaParts = listOfNotNull(
                        message.mode.label,
                        if (message.isEdited) "已编辑" else null,
                        message.protocolLabel,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Normal),
                        color = cs.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
            }
        }
    }
}
