package cp.player.app.ui.component.assistant

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cp.player.app.ai.assistant.AssistantContextChip
import cp.player.app.ai.assistant.AssistantContextChipKind
import cp.player.app.ai.assistant.AssistantGuides
import cp.player.app.ai.assistant.AssistantMode
import cp.player.app.ai.assistant.AssistantPersonaPreset
import cp.player.app.ai.assistant.AssistantSessionMeta
import cp.player.app.ai.assistant.AssistantUiState
import cp.player.app.ai.assistant.AssistantUserProfile

/** 会话历史侧栏 / 抽屉内容。 */
@Composable
internal fun AssistantSessionListPane(
    sessions: List<AssistantSessionMeta>,
    activeSessionId: String,
    onSelect: (String) -> Unit,
    onNewSession: () -> Unit,
    onTogglePin: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxHeight().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "历史会话",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
            )
            FilledTonalButton(
                onClick = onNewSession,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新对话", style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(sessions, key = { it.id }) { meta ->
                val selected = meta.id == activeSessionId
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) cs.secondaryContainer else cs.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(meta.id) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = meta.title.ifBlank { "新对话" },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) cs.onSecondaryContainer else cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (meta.preview.isNotBlank()) {
                                Text(
                                    text = meta.preview,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) cs.onSecondaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        IconButton(
                            onClick = { onTogglePin(meta.id) },
                            modifier = Modifier.size(26.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PushPin,
                                contentDescription = "置顶",
                                modifier = Modifier.size(14.dp),
                                tint = if (meta.pinned) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                        IconButton(
                            onClick = { onDelete(meta.id) },
                            modifier = Modifier.size(26.dp),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "删除",
                                modifier = Modifier.size(14.dp),
                                tint = cs.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }
        if (sessions.size > 1) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = cs.outlineVariant.copy(alpha = 0.5f))
            TextButton(onClick = onClearAll, modifier = Modifier.fillMaxWidth()) {
                Text("清空全部会话", style = MaterialTheme.typography.labelMedium, color = cs.error)
            }
        }
    }
}

/** 桌面右侧人设、了解我（自适应画像）与能力监控面板。 */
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
    Column(
        modifier = modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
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
            text = if (profile.persona == AssistantPersonaPreset.CUSTOM) profile.customPersonaPrompt.ifBlank { "可在下方自定义昵称和性格" } else profile.persona.tagline,
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
        )
        if (profile.persona == AssistantPersonaPreset.CUSTOM) {
            OutlinedTextField(
                value = profile.customPersonaName,
                onValueChange = { onUpdateCustomPersona(it, profile.customPersonaPrompt) },
                label = { Text("自定义昵称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = profile.customPersonaPrompt,
                onValueChange = { onUpdateCustomPersona(profile.customPersonaName, it) },
                label = { Text("语气与性格描述") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("越来越懂你（${profile.interactionCount} 轮）", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            FilterChip(
                selected = profile.autoLearnEnabled,
                onClick = { onToggleAutoLearn(!profile.autoLearnEnabled) },
                label = { Text(if (profile.autoLearnEnabled) "自动学习" else "已暂停", style = MaterialTheme.typography.labelSmall) },
            )
        }
        OutlinedTextField(
            value = profile.preferredUserName,
            onValueChange = onUpdateUserName,
            label = { Text("希望我怎么称呼你") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (profile.recentImpression.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Text(profile.recentImpression, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(10.dp))
            }
        }
        if (profile.traits.isEmpty()) {
            Text("多聊聊你的口味、讨厌的类型或听歌习惯，我会慢慢记住。", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                profile.traits.forEach { t ->
                    Surface(shape = RoundedCornerShape(999.dp), color = cs.secondaryContainer) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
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

        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
        Text("已加载能力包（${state.loadedPacks.size}/${AssistantGuides.allPacks.size}）", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistantGuides.allPacks.forEach { pack ->
                val loaded = pack.id in state.loadedPacks
                Surface(shape = RoundedCornerShape(999.dp), color = if (loaded) cs.primaryContainer else cs.surfaceContainerHigh) {
                    Text(
                        if (loaded) "✓ ${pack.title}" else pack.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (loaded) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (state.statusLine.isNotBlank()) {
            Text("${state.statusLine} · 步数 ${state.currentStep}/${state.maxSteps}", style = MaterialTheme.typography.labelSmall, color = cs.primary)
        }
        FilledTonalButton(onClick = onOpenAiSettings, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Settings, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("AI 与助手设置")
        }
    }
}

/** 欢迎空态与快捷操作卡。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantWelcomeView(
    onPickPrompt: (String, AssistantMode?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    data class Starter(val title: String, val prompt: String, val icon: ImageVector, val mode: AssistantMode? = null)
    val starters = listOf(
        Starter("搜歌并新建歌单", "帮我找 10 首适合深夜写代码的纯音乐或氛围电音，创建一个叫「深夜专注」的新歌单并加进去。", Icons.Rounded.QueueMusic, AssistantMode.AGENT),
        Starter("调整声场与 EQ", "看看当前这首歌的风格，帮我把 EQ 调得人声更通透温暖，并展示几种可切换方案。", Icons.Rounded.GraphicEq, AssistantMode.AUTO),
        Starter("分析我的听歌统计", "查一下我最近和累计的听歌概览，总结我的偏好风格和常听歌手。", Icons.Rounded.AutoAwesome, AssistantMode.AUTO),
        Starter("修改应用设置", "把我的主题切换为深色并开启 OLED 纯黑模式。", Icons.Rounded.Tune, AssistantMode.AGENT),
        Starter("打开指定页面", "有哪些音频和外观相关的设置页？顺便帮我打开音效设置页。", Icons.Rounded.Route, AssistantMode.AUTO),
        Starter("快速乐理问答", "用简短易懂的方式解释什么是压缩器里的 Attack 和 Release。", Icons.Rounded.Bolt, AssistantMode.CHAT),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = cs.primaryContainer,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.SmartToy,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("你好，我是 CPPlayer AI 助手", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = cs.onSurface)
            Text("自带性格、随对话越聊越懂你 · 工具与指南按需加载 · 几乎能操作播放器的一切", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
        FlowRow(
            maxItemsInEachRow = 2,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            starters.forEach { item ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLow,
                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(0.48f)
                        .clickable { onPickPrompt(item.prompt, item.mode) },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(item.icon, null, Modifier.size(20.dp), tint = cs.primary)
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                        )
                        Text(
                            text = item.prompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 底部悬浮输入舱（双模切换 + 上下文芯片 + 多行输入 + 发送/停止/继续）。 */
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
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val quickChips = listOf(
        AssistantContextChip("ctx_track", AssistantContextChipKind.CURRENT_TRACK, "当前曲目"),
        AssistantContextChip("ctx_lyrics", AssistantContextChipKind.CURRENT_LYRICS, "当前歌词"),
        AssistantContextChip("ctx_queue", AssistantContextChipKind.CURRENT_QUEUE, "当前队列"),
        AssistantContextChip("ctx_route", AssistantContextChipKind.CURRENT_ROUTE, "当前页面"),
        AssistantContextChip("ctx_health", AssistantContextChipKind.HEALTH_LOGS, "诊断日志"),
    )

    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pausedCanContinue && !isRunning) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.primaryContainer.copy(alpha = 0.8f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "任务已达到本轮步数上限并暂停",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer,
                    )
                    FilledTonalButton(onClick = onContinue, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("继续执行")
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AssistantMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { onModeChange(m) },
                    label = { Text(m.label, style = MaterialTheme.typography.labelMedium) },
                )
            }
            Spacer(Modifier.width(4.dp))
            quickChips.forEach { chip ->
                val attached = attachedChips.any { it.id == chip.id }
                val icon = when (chip.kind) {
                    AssistantContextChipKind.CURRENT_TRACK -> Icons.Rounded.MusicNote
                    AssistantContextChipKind.CURRENT_LYRICS -> Icons.Rounded.Lyrics
                    AssistantContextChipKind.CURRENT_QUEUE -> Icons.Rounded.QueueMusic
                    AssistantContextChipKind.CURRENT_ROUTE -> Icons.Rounded.Route
                    else -> Icons.Rounded.AutoAwesome
                }
                AssistChip(
                    onClick = { onToggleQuickChip(chip) },
                    leadingIcon = { Icon(icon, null, Modifier.size(15.dp)) },
                    label = { Text(if (attached) "✓ ${chip.label}" else chip.label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }

        if (attachedChips.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                attachedChips.forEach { chip ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = cs.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("@${chip.label}", style = MaterialTheme.typography.labelSmall, color = cs.onSecondaryContainer)
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "移除",
                                modifier = Modifier.size(14.dp).clickable { onRemoveChip(chip.id) },
                                tint = cs.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cs.surfaceContainerHigh,
            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    placeholder = {
                        Text(
                            when (mode) {
                                AssistantMode.CHAT -> "即时提问音乐、歌词、乐理…"
                                AssistantMode.AGENT -> "交给 Agent：建歌单、改设置、跳页面、调音效…"
                                AssistantMode.AUTO -> "输入问题或指令，自动判断是否调用工具…"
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
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                if (isRunning) {
                    FilledTonalIconButton(
                        onClick = onStop,
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "停止")
                    }
                } else {
                    FilledIconButton(
                        onClick = onSend,
                        enabled = input.isNotBlank(),
                        colors = IconButtonDefaults.filledIconButtonColors(),
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送")
                    }
                }
            }
        }
    }
}
