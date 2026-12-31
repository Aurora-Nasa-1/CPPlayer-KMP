package cp.player.app.ui.component.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cp.player.app.ai.assistant.*
import cp.player.core.ai.AiReasoningEffort

/** 会话历史侧栏 / 抽屉（无工作区时保持极简平铺列表；添加外部文件夹后自动分工作区展示）。 */
@Composable
internal fun AssistantSessionListPane(
    sessions: List<AssistantSessionMeta>,
    activeSessionId: String,
    knownWorkspaces: List<String> = emptyList(),
    onSelect: (String) -> Unit,
    onNewSession: () -> Unit,
    onNewWorkspaceSession: ((String) -> Unit)? = null,
    onPickWorkspace: (() -> Unit)? = null,
    onTogglePin: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onOpenAiSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var confirmClearAll by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf<String?>(null) } // null=全部, ""=日常, 其他=工作区路径
    val collapsedGroups = remember { mutableStateMapOf<String, Boolean>() }
    val showWorkspaceGrouping = knownWorkspaces.isNotEmpty() || sessions.any { !it.workspaceRoot.isNullOrBlank() }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("清空全部会话？") },
            text = { Text("将永久删除全部 ${sessions.size} 个历史对话，此操作无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        onClearAll()
                    },
                ) {
                    Text("清空", color = cs.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("取消") }
            },
        )
    }

    @Composable
    fun SessionRow(meta: AssistantSessionMeta) {
        val selected = meta.id == activeSessionId
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (selected) cs.secondaryContainer else Color.Transparent,
            modifier = Modifier.fillMaxWidth().clickable { onSelect(meta.id) },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = meta.title.ifBlank { "新对话" },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (selected) cs.onSecondaryContainer else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (meta.pinned || selected) {
                    IconButton(onClick = { onTogglePin(meta.id) }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.PushPin, "置顶", Modifier.size(13.dp), tint = if (meta.pinned) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.55f))
                    }
                }
                IconButton(onClick = { onDelete(meta.id) }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, "删除", Modifier.size(13.dp), tint = cs.onSurfaceVariant.copy(alpha = 0.65f))
                }
            }
        }
    }

    fun folderName(path: String): String =
        path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { path }

    Column(modifier = modifier.fillMaxHeight().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("历史会话", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = cs.onSurface)
            FilledTonalButton(onClick = onNewSession, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新对话", style = MaterialTheme.typography.labelMedium)
            }
        }
        if (showWorkspaceGrouping) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = selectedFilter == null,
                    onClick = { selectedFilter = null },
                    label = { Text("全部", style = MaterialTheme.typography.labelSmall) },
                )
                FilterChip(
                    selected = selectedFilter == "",
                    onClick = { selectedFilter = "" },
                    label = { Text("日常", style = MaterialTheme.typography.labelSmall) },
                )
                knownWorkspaces.forEach { ws ->
                    FilterChip(
                        selected = selectedFilter == ws,
                        onClick = { selectedFilter = ws },
                        label = { Text(folderName(ws), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!showWorkspaceGrouping) {
                items(sessions, key = { it.id }) { meta ->
                    SessionRow(meta)
                }
            } else {
                val generalSessions = sessions.filter { it.workspaceRoot.isNullOrBlank() }
                if ((selectedFilter == null || selectedFilter == "") && generalSessions.isNotEmpty()) {
                    item(key = "ws_header_general") {
                        val collapsed = collapsedGroups[""] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { collapsedGroups[""] = !collapsed }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                                null, Modifier.size(14.dp), tint = cs.onSurfaceVariant,
                            )
                            Text(
                                "日常对话 (${generalSessions.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (collapsedGroups[""] != true) {
                        items(generalSessions, key = { it.id }) { meta -> SessionRow(meta) }
                    }
                }
                val allGroups = (knownWorkspaces + sessions.mapNotNull { it.workspaceRoot }).distinct()
                allGroups.forEach { ws ->
                    if (selectedFilter != null && selectedFilter != ws) return@forEach
                    val wsSessions = sessions.filter { it.workspaceRoot == ws }
                    item(key = "ws_header_$ws") {
                        val collapsed = collapsedGroups[ws] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { collapsedGroups[ws] = !collapsed }
                                .padding(start = 4.dp, end = 2.dp, top = 6.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(13.dp), tint = cs.primary)
                            Text(
                                "${folderName(ws)} (${wsSessions.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (onNewWorkspaceSession != null) {
                                IconButton(
                                    onClick = { onNewWorkspaceSession(ws) },
                                    modifier = Modifier.size(22.dp),
                                ) {
                                    Icon(Icons.Rounded.Add, "在此工作区新建对话", Modifier.size(13.dp), tint = cs.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (collapsedGroups[ws] != true) {
                        items(wsSessions, key = { it.id }) { meta -> SessionRow(meta) }
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = cs.outlineVariant.copy(alpha = 0.45f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onOpenAiSettings, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Icon(Icons.Rounded.Settings, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("设置", style = MaterialTheme.typography.labelMedium)
                }
                if (onPickWorkspace != null) {
                    IconButton(onClick = onPickWorkspace, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.CreateNewFolder, "打开工作区文件夹", Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                    }
                }
            }
            if (sessions.size > 1) {
                TextButton(onClick = { confirmClearAll = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text("清空", style = MaterialTheme.typography.labelMedium, color = cs.error)
                }
            }
        }
    }
}

/** 人设、越来越懂你（自适应画像）与已加载能力精简面板。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantContextInspector(
    state: AssistantUiState,
    onSelectPersona: (AssistantPersonaPreset) -> Unit,
    onUpdateCustomPersona: (String, String) -> Unit,
    onUpdateUserName: (String) -> Unit,
    onToggleAutoLearn: (Boolean) -> Unit,
    onRemoveTrait: (String) -> Unit,
    onClearTraits: () -> Unit,
    onOpenAiSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val profile = state.profile
    var showPacks by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("人设与性格", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistantPersonaPreset.entries.forEach { preset ->
                FilterChip(
                    selected = profile.persona == preset,
                    onClick = { onSelectPersona(preset) },
                    label = { Text(preset.displayName, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        Text(
            if (profile.persona == AssistantPersonaPreset.CUSTOM) profile.customPersonaPrompt.ifBlank { "自定义昵称和性格" } else profile.persona.tagline,
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
        )
        if (profile.persona == AssistantPersonaPreset.CUSTOM) {
            OutlinedTextField(profile.customPersonaName, { onUpdateCustomPersona(it, profile.customPersonaPrompt) }, label = { Text("自定义昵称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(profile.customPersonaPrompt, { onUpdateCustomPersona(profile.customPersonaName, it) }, label = { Text("语气与性格") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
        }

        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("越来越懂你", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            FilterChip(
                selected = profile.autoLearnEnabled,
                onClick = { onToggleAutoLearn(!profile.autoLearnEnabled) },
                label = { Text(if (profile.autoLearnEnabled) "自动学习" else "已暂停", style = MaterialTheme.typography.labelSmall) },
            )
        }
        OutlinedTextField(profile.preferredUserName, onUpdateUserName, label = { Text("希望我怎么称呼你") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (profile.recentImpression.isNotBlank()) {
            Text(profile.recentImpression, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
        if (profile.traits.isEmpty()) {
            Text("聊聊你喜欢的风格、雷点或习惯，我会慢慢记住。", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                profile.traits.forEach { t ->
                    Surface(shape = RoundedCornerShape(999.dp), color = cs.secondaryContainer) {
                        Row(Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${AssistantUserProfile.categoryLabel(t.category)}·${t.note}", style = MaterialTheme.typography.labelSmall, color = cs.onSecondaryContainer)
                            Icon(Icons.Rounded.Close, "忘掉", Modifier.size(13.dp).clickable { onRemoveTrait(t.id) }, tint = cs.onSecondaryContainer)
                        }
                    }
                }
            }
            TextButton(onClick = onClearTraits, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                Text("清空已学偏好", style = MaterialTheme.typography.labelSmall, color = cs.error)
            }
        }

        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
        Row(
            modifier = Modifier.fillMaxWidth().clickable { showPacks = !showPacks }.padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "扩展与账单（${state.loadedPacks.size}/${AssistantGuides.allPacks.size}）",
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(if (showPacks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
        }
        if (showPacks) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "技能 ${state.loadedSkills.size}/${state.availableSkills.size} · MCP ${state.loadedMcpServers.size} · 工作区 ${state.workspaceRoots.size} · JS ${if (state.jsAvailable) "就绪" else "不可用"} · Shell ${if (state.shellAvailable) "就绪" else "不可用"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                if (state.workspaceChanges.isNotEmpty()) {
                    Text(
                        "本会话变更：${state.workspaceChanges.size} 个文件（+${state.workspaceChanges.sumOf { it.addedLines }} -${state.workspaceChanges.sumOf { it.removedLines }}）",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                    )
                }
                if (state.metrics.turns > 0 || state.metrics.blindReadBlocked > 0 || state.metrics.spilledOutputs > 0) {
                    Text(
                        "账单：${state.metrics.turns} 轮 · 拦盲读 ${state.metrics.blindReadBlocked} · 溢盘 ${state.metrics.spilledOutputs}",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistantGuides.allPacks.forEach { pack ->
                    val loaded = pack.id in state.loadedPacks
                    Surface(shape = RoundedCornerShape(999.dp), color = if (loaded) cs.primaryContainer else cs.surfaceContainerHigh) {
                        Text(if (loaded) "✓ ${pack.title}" else pack.title, style = MaterialTheme.typography.labelSmall, color = if (loaded) cs.onPrimaryContainer else cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
            }
        }
        FilledTonalButton(onClick = onOpenAiSettings, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Settings, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("AI 与助手设置")
        }
    }
}

/** 极简欢迎空态（居中 4 张等宽双列卡）。 */
@Composable
internal fun AssistantWelcomeView(
    personaName: String,
    onPickPrompt: (String, AssistantMode?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    data class Starter(val title: String, val prompt: String, val icon: ImageVector, val mode: AssistantMode? = null)
    val starters = listOf(
        Starter("搜歌建歌单", "帮我找 10 首适合深夜专注的纯音乐，新建「深夜专注」歌单并加进去。", Icons.Rounded.QueueMusic, AssistantMode.AGENT),
        Starter("调声场 EQ", "看看当前这首歌，帮我把 EQ 调得更温暖通透，并给几种方案。", Icons.Rounded.GraphicEq, AssistantMode.AUTO),
        Starter("听歌统计", "分析我最近和累计的听歌偏好与常听歌手。", Icons.Rounded.AutoAwesome, AssistantMode.AUTO),
        Starter("改设置 / 跳页", "把主题切为深色并开启 OLED 纯黑模式。", Icons.Rounded.Tune, AssistantMode.AGENT),
    )

    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Surface(shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.size(56.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(28.dp))
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("你好，我是$personaName", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold), color = cs.onSurface, textAlign = TextAlign.Center)
                Text("聊聊音乐、操控播放器，或处理文件与任务", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = if (maxWidth < 300.dp) 1 else 2
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    starters.chunked(columns).forEach { rowItems ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowItems.forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = cs.surfaceContainerLow,
                                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                                    modifier = Modifier.weight(1f).clickable { onPickPrompt(item.prompt, item.mode) },
                                ) {
                                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(item.icon, null, Modifier.size(18.dp).padding(top = 2.dp), tint = cs.primary)
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(item.prompt, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

/** 极简底部输入舱（模式切换 + `+` 上下文菜单 + 干净输入框）。 */
@Composable
internal fun AssistantComposerBar(
    input: String,
    onInputChange: (String) -> Unit,
    mode: AssistantMode,
    onModeChange: (AssistantMode) -> Unit,
    attachedChips: List<AssistantContextChip>,
    onToggleQuickChip: (AssistantContextChip) -> Unit,
    onRemoveChip: (String) -> Unit,
    isRunning: Boolean,
    pausedCanContinue: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onContinue: () -> Unit,
    availableSkills: List<AssistantSkillManifest> = emptyList(),
    onPickExternalDirectory: (() -> Unit)? = null,
    onAttachSkill: ((AssistantSkillManifest) -> Unit)? = null,
    reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO,
    onReasoningEffortChange: ((AiReasoningEffort) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var contextMenuExpanded by remember { mutableStateOf(false) }
    var reasoningMenuExpanded by remember { mutableStateOf(false) }
    val slashQuery = if (input.startsWith("/") && !input.contains(' ') && !input.contains('\n')) {
        input.removePrefix("/").trim().lowercase()
    } else null
    val slashMatches = remember(slashQuery, availableSkills) {
        if (slashQuery == null) emptyList()
        else availableSkills.filter {
            slashQuery.isEmpty() || it.id.lowercase().contains(slashQuery) || it.name.lowercase().contains(slashQuery)
        }.take(5)
    }
    val quickChips = listOf(
        AssistantContextChip("ctx_track", AssistantContextChipKind.CURRENT_TRACK, "当前曲目"),
        AssistantContextChip("ctx_lyrics", AssistantContextChipKind.CURRENT_LYRICS, "当前歌词"),
        AssistantContextChip("ctx_queue", AssistantContextChipKind.CURRENT_QUEUE, "当前队列"),
        AssistantContextChip("ctx_route", AssistantContextChipKind.CURRENT_ROUTE, "当前页面"),
        AssistantContextChip("ctx_health", AssistantContextChipKind.HEALTH_LOGS, "诊断日志"),
    )

    Column(
        modifier = modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (pausedCanContinue && !isRunning) {
            Surface(shape = RoundedCornerShape(14.dp), color = cs.primaryContainer.copy(alpha = 0.85f), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("已达步数上限并暂停", style = MaterialTheme.typography.bodySmall, color = cs.onPrimaryContainer)
                    TextButton(onClick = onContinue) { Text("继续执行") }
                }
            }
        }
        if (attachedChips.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                attachedChips.forEach { chip ->
                    Surface(shape = RoundedCornerShape(999.dp), color = cs.secondaryContainer) {
                        Row(Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("@${chip.label}", style = MaterialTheme.typography.labelSmall, color = cs.onSecondaryContainer)
                            Icon(Icons.Rounded.Close, "移除", Modifier.size(13.dp).clickable { onRemoveChip(chip.id) }, tint = cs.onSecondaryContainer)
                        }
                    }
                }
            }
        }
        if (slashMatches.isNotEmpty() && onAttachSkill != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.surfaceContainerHigh,
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    slashMatches.forEach { sk ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onAttachSkill(sk)
                                    onInputChange("")
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("/${sk.id}", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                            Text(sk.description, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cs.surfaceContainerHigh,
            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    placeholder = {
                        Text(
                            when (mode) {
                                AssistantMode.CHAT -> "即时提问…"
                                AssistantMode.AGENT -> "交给 Agent 执行任务…"
                                AssistantMode.AUTO -> "发消息或下指令…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (!isRunning && input.isNotBlank()) onSend() }),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box {
                        IconButton(onClick = { contextMenuExpanded = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Add, "附着上下文", Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = contextMenuExpanded, onDismissRequest = { contextMenuExpanded = false }) {
                            quickChips.forEach { chip ->
                                val attached = attachedChips.any { it.id == chip.id }
                                DropdownMenuItem(
                                    text = { Text(if (attached) "✓ ${chip.label}" else chip.label) },
                                    onClick = {
                                        onToggleQuickChip(chip)
                                        contextMenuExpanded = false
                                    },
                                )
                            }
                            if (onPickExternalDirectory != null) {
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text("附加外部目录 / 工作区…") },
                                    onClick = {
                                        contextMenuExpanded = false
                                        onPickExternalDirectory()
                                    },
                                )
                            }
                            if (availableSkills.isNotEmpty() && onAttachSkill != null) {
                                availableSkills.take(4).forEach { sk ->
                                    DropdownMenuItem(
                                        text = { Text("技能：${sk.name}") },
                                        onClick = {
                                            onAttachSkill(sk)
                                            contextMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                    AssistantMode.entries.forEach { m ->
                        val selected = mode == m
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) cs.secondaryContainer else Color.Transparent,
                            modifier = Modifier.clickable { onModeChange(m) },
                        ) {
                            Text(
                                text = when (m) { AssistantMode.AUTO -> "自动"; AssistantMode.CHAT -> "问答"; AssistantMode.AGENT -> "Agent" },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                    if (onReasoningEffortChange != null) {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (reasoningEffort != AiReasoningEffort.AUTO) {
                                    cs.primaryContainer.copy(alpha = 0.85f)
                                } else {
                                    cs.surfaceContainerHighest.copy(alpha = 0.7f)
                                },
                                modifier = Modifier.clickable { reasoningMenuExpanded = true },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = "推理强度",
                                        modifier = Modifier.size(13.dp),
                                        tint = if (reasoningEffort != AiReasoningEffort.AUTO) {
                                            cs.onPrimaryContainer
                                        } else {
                                            cs.onSurfaceVariant
                                        },
                                    )
                                    Text(
                                        text = if (reasoningEffort == AiReasoningEffort.AUTO) "推理" else "推理:${reasoningEffort.shortLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (reasoningEffort != AiReasoningEffort.AUTO) {
                                            cs.onPrimaryContainer
                                        } else {
                                            cs.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = reasoningMenuExpanded,
                                onDismissRequest = { reasoningMenuExpanded = false },
                            ) {
                                AiReasoningEffort.entries.forEach { eff ->
                                    val selected = eff == reasoningEffort
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = if (selected) "✓ ${eff.displayName}" else eff.displayName,
                                                    style = MaterialTheme.typography.labelLarge,
                                                )
                                                Text(
                                                    text = eff.description,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = cs.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        onClick = {
                                            reasoningMenuExpanded = false
                                            onReasoningEffortChange(eff)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (isRunning) {
                        FilledTonalIconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Stop, "停止", Modifier.size(18.dp))
                        }
                    } else {
                        FilledIconButton(onClick = onSend, enabled = input.isNotBlank(), modifier = Modifier.size(36.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.Send, "发送", Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
