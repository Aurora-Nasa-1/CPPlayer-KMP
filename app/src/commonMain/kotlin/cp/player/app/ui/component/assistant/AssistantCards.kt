package cp.player.app.ui.component.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cp.player.app.ai.assistant.AssistantPendingApproval
import cp.player.app.ai.assistant.AssistantPendingQuestion
import cp.player.app.ai.assistant.AssistantToolCallRecord
import cp.player.app.ai.assistant.ToolCallUiStatus
import cp.player.app.ui.a2ui.A2uiSurfaceHost
import cp.player.app.ui.a2ui.rememberA2uiActionHandler
import cp.player.app.ui.a2ui.rememberA2uiRuntime
import cp.player.core.ai.AgentApprovalDecision
import cp.player.core.ai.AgentChoicePrompt
import cp.player.core.ai.AgentPlanItem
import cp.player.core.ai.ToolRiskLevel

/** 格式化工作耗时文案（如 `12 秒` / `2 分钟` / `1 分 23 秒`）。 */
internal fun formatWorkedDuration(elapsedMs: Long): String {
    val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
    if (totalSec < 60L) return "${totalSec.coerceAtLeast(1L)} 秒"
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (secs == 0L || mins >= 10L) "$mins 分钟" else "$mins 分 $secs 秒"
}

/**
 * 统一的工作步骤折叠行（无卡片边框，纯文字 + 细竖线缩进）：
 * - 将思考过程、执行计划、所有工具调用收敛到单一折叠栏「已工作 x 分钟」；
 * - 完成后默认折叠，点击即可逐层展开。
 */
@Composable
internal fun WorkStepsAccordion(
    reasoning: String,
    toolCalls: List<AssistantToolCallRecord>,
    planItems: List<AgentPlanItem>,
    startedAtMs: Long,
    completedAtMs: Long,
    isStreaming: Boolean,
    onUndo: (callId: String, undoId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasSteps = reasoning.isNotBlank() || toolCalls.isNotEmpty() || planItems.isNotEmpty()
    if (!hasSteps) return

    var expanded by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(isStreaming, startedAtMs) {
        if (isStreaming) {
            while (true) {
                nowMs = currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val cs = MaterialTheme.colorScheme
    val summedToolMs = toolCalls.sumOf { it.elapsedMs }
    val rawElapsedMs = when {
        startedAtMs > 0L && !isStreaming && completedAtMs >= startedAtMs -> completedAtMs - startedAtMs
        startedAtMs > 0L && isStreaming -> (nowMs - startedAtMs).coerceAtLeast(0L)
        else -> summedToolMs
    }
    val durationLabel = formatWorkedDuration(rawElapsedMs)
    val runningTool = toolCalls.lastOrNull { it.status == ToolCallUiStatus.RUNNING }
    val headerText = if (isStreaming) {
        val doing = runningTool?.displayLabel?.let { " · $it" }.orEmpty()
        "已工作 $durationLabel$doing"
    } else {
        val detailParts = buildList {
            if (toolCalls.isNotEmpty()) add("${toolCalls.size} 次调用")
            if (reasoning.isNotBlank()) add("含思考")
        }
        if (detailParts.isEmpty()) "已工作 $durationLabel"
        else "已工作 $durationLabel · ${detailParts.joinToString(" · ")}"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (isStreaming) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.6.dp,
                    color = cs.primary,
                )
            }
            Text(
                text = headerText,
                style = MaterialTheme.typography.labelMedium,
                color = if (isStreaming) cs.primary else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起步骤" else "展开步骤",
                modifier = Modifier.size(15.dp),
                tint = cs.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(start = 5.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .fillMaxHeight()
                        .background(cs.outlineVariant.copy(alpha = 0.55f)),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (reasoning.isNotBlank()) {
                        ReasoningAccordion(reasoning = reasoning, isStreaming = isStreaming)
                    }
                    if (planItems.isNotEmpty()) {
                        TodoPlanCard(items = planItems)
                    }
                    if (toolCalls.isNotEmpty()) {
                        ToolTraceTimeline(calls = toolCalls, onUndo = onUndo)
                    }
                }
            }
        }
    }
}

/** 轻量无卡片思考过程折叠行。 */
@Composable
internal fun ReasoningAccordion(
    reasoning: String,
    isStreaming: Boolean,
    modifier: Modifier = Modifier,
) {
    if (reasoning.isBlank()) return
    var expanded by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (isStreaming) "思考中…" else "思考 · ${reasoning.length} 字",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant.copy(alpha = 0.85f),
            )
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = cs.onSurfaceVariant.copy(alpha = 0.65f),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Text(
                text = reasoning,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant.copy(alpha = 0.88f),
                modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 4.dp),
            )
        }
    }
}

/** 无卡片文字 + 折叠工具调用步骤列表（支持展开详情与一键撤销）。 */
@Composable
internal fun ToolTraceTimeline(
    calls: List<AssistantToolCallRecord>,
    onUndo: (callId: String, undoId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (calls.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        calls.forEach { rec ->
            ToolTraceItemCard(rec = rec, onUndo = onUndo)
        }
    }
}

@Composable
private fun ToolTraceItemCard(
    rec: AssistantToolCallRecord,
    onUndo: (callId: String, undoId: String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val statusColor = when (rec.status) {
        ToolCallUiStatus.SUCCEEDED -> cs.primary.copy(alpha = 0.85f)
        ToolCallUiStatus.FAILED -> cs.error
        ToolCallUiStatus.AWAITING_APPROVAL -> cs.tertiary
        ToolCallUiStatus.CANCELLED -> cs.outline
        ToolCallUiStatus.RUNNING -> cs.secondary
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (rec.status) {
                ToolCallUiStatus.RUNNING -> CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.6.dp,
                    color = statusColor,
                )
                ToolCallUiStatus.AWAITING_APPROVAL -> Icon(
                    Icons.Rounded.HourglassTop, null, Modifier.size(12.dp), tint = statusColor,
                )
                ToolCallUiStatus.SUCCEEDED -> Icon(
                    Icons.Rounded.CheckCircle, null, Modifier.size(12.dp), tint = statusColor,
                )
                ToolCallUiStatus.FAILED -> Icon(
                    Icons.Rounded.ErrorOutline, null, Modifier.size(12.dp), tint = statusColor,
                )
                ToolCallUiStatus.CANCELLED -> Icon(
                    Icons.Rounded.Cancel, null, Modifier.size(12.dp), tint = statusColor,
                )
            }
            Text(
                text = buildString {
                    append(rec.displayLabel)
                    if (rec.resultSummary.isNotBlank()) {
                        append("  ")
                        append(rec.resultSummary)
                    }
                    if (rec.elapsedMs > 0L) {
                        append(" · ${rec.elapsedMs}ms")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (rec.isError) cs.error else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val undoId = rec.undoId
            if (undoId != null && !rec.undone && rec.status == ToolCallUiStatus.SUCCEEDED) {
                Text(
                    text = "撤销",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                    modifier = Modifier
                        .clickable { onUndo(rec.callId, undoId) }
                        .padding(horizontal = 4.dp),
                )
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = cs.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(start = 5.dp, top = 2.dp, bottom = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(cs.outlineVariant.copy(alpha = 0.4f)),
                )
                Column(
                    modifier = Modifier.padding(start = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${rec.name} (${rec.category.label})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                    if (rec.argumentsJson.isNotBlank() && rec.argumentsJson != "{}") {
                        Text(
                            text = rec.argumentsJson.take(400),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = cs.onSurfaceVariant.copy(alpha = 0.78f),
                        )
                    }
                    if (rec.resultPreview.isNotBlank()) {
                        Text(
                            text = rec.resultPreview.take(500),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (rec.isError) cs.error else cs.onSurfaceVariant.copy(alpha = 0.78f),
                        )
                    }
                }
            }
        }
    }
}

/** 风险操作内联审批确认卡（用户选择 1.A：MUTATION 默认内联确认，可勾选会话信任此类）。 */
@Composable
internal fun AssistantApprovalCard(
    approval: AssistantPendingApproval,
    onDecision: (AgentApprovalDecision) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val isDestructive = approval.riskLevel == ToolRiskLevel.DESTRUCTIVE
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (isDestructive) cs.errorContainer.copy(alpha = 0.85f) else cs.tertiaryContainer.copy(alpha = 0.85f),
        border = BorderStroke(
            1.dp,
            if (isDestructive) cs.error.copy(alpha = 0.5f) else cs.tertiary.copy(alpha = 0.45f),
        ),
        modifier = modifier.fillMaxWidth(),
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
                    if (isDestructive) Icons.Rounded.WarningAmber else Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = if (isDestructive) cs.error else cs.tertiary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isDestructive) "高风险操作确认：${approval.displayLabel}" else "确认执行：${approval.displayLabel}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isDestructive) cs.onErrorContainer else cs.onTertiaryContainer,
                    )
                    Text(
                        text = approval.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isDestructive) cs.onErrorContainer else cs.onTertiaryContainer,
                    )
                }
            }
            if (approval.argumentsJson.isNotBlank() && approval.argumentsJson != "{}") {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = cs.surface.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = approval.argumentsJson.take(280),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { onDecision(AgentApprovalDecision.ALLOW_ONCE) },
                    colors = if (isDestructive) {
                        ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) {
                    Text("允许一次")
                }
                if (!isDestructive) {
                    FilledTonalButton(
                        onClick = { onDecision(AgentApprovalDecision.ALLOW_CATEGORY_FOR_SESSION) },
                    ) {
                        Text("本会话信任「${approval.category.label}」")
                    }
                }
                OutlinedButton(
                    onClick = { onDecision(AgentApprovalDecision.DENY) },
                ) {
                    Text("取消")
                }
            }
        }
    }
}

/** 无卡片多步任务进度清单（紧凑文字 + 状态图标）。 */
@Composable
internal fun TodoPlanCard(
    items: List<AgentPlanItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (item.status) {
                    "done" -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(12.dp), tint = cs.primary.copy(alpha = 0.85f))
                    "in_progress" -> CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.6.dp)
                    "failed" -> Icon(Icons.Rounded.Close, null, Modifier.size(12.dp), tint = cs.error)
                    else -> Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(12.dp), tint = cs.outline)
                }
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.status == "done") cs.onSurfaceVariant.copy(alpha = 0.72f) else cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** 阻塞式 AI Ask 提问卡片（支持单题/多题、单选/多选与自由补充输入，回答后原路续跑 Agent）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AskUserQuestionCard(
    pending: AssistantPendingQuestion,
    onAnswer: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val questions = remember(pending.callId) { pending.prompt.effectiveQuestions() }
    val selectedByQ = remember(pending.callId) { androidx.compose.runtime.mutableStateMapOf<String, Set<String>>() }
    val freeTextByQ = remember(pending.callId) { androidx.compose.runtime.mutableStateMapOf<String, String>() }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cs.secondaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.4f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Psychology, null, Modifier.size(18.dp), tint = cs.secondary)
                Text(
                    text = "AI 想先和你确认",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSecondaryContainer,
                )
            }
            questions.forEach { q ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = q.question,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = cs.onSecondaryContainer,
                    )
                    if (q.options.isNotEmpty()) {
                        val picked = selectedByQ[q.id].orEmpty()
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            q.options.forEach { opt ->
                                val isSel = opt in picked
                                androidx.compose.material3.FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        selectedByQ[q.id] = if (q.multiSelect) {
                                            if (isSel) picked - opt else picked + opt
                                        } else {
                                            setOf(opt)
                                        }
                                        // 单题单选无自由补充时可留给用户确认按钮统一提交
                                    },
                                    label = { Text(opt, style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                        }
                    }
                    if (q.allowFreeText) {
                        androidx.compose.material3.OutlinedTextField(
                            value = freeTextByQ[q.id].orEmpty(),
                            onValueChange = { freeTextByQ[q.id] = it },
                            placeholder = { Text("补充说明或自定义回答（可选）", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        val composed = if (questions.size == 1) {
                            val q = questions.first()
                            val parts = selectedByQ[q.id].orEmpty().toMutableList()
                            freeTextByQ[q.id]?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
                            parts.joinToString("、")
                        } else {
                            questions.mapIndexed { idx, q ->
                                val parts = selectedByQ[q.id].orEmpty().toMutableList()
                                freeTextByQ[q.id]?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
                                "${idx + 1}. ${q.question} -> ${parts.joinToString("、").ifBlank { "(未填)" }}"
                            }.joinToString("\n")
                        }
                        onAnswer(composed.ifBlank { "按你的推荐方案继续" })
                    },
                ) {
                    Text("提交并继续")
                }
                OutlinedButton(onClick = { onAnswer(null) }) {
                    Text("跳过")
                }
            }
        }
    }
}

/** Agent 交互追问选项卡片。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoicePromptCard(
    prompt: AgentChoicePrompt,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.secondaryContainer.copy(alpha = 0.6f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = cs.secondary)
                Text(
                    text = prompt.question,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = cs.onSecondaryContainer,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                prompt.options.forEach { option ->
                    FilledTonalButton(onClick = { onSelect(option) }) {
                        Text(option)
                    }
                }
            }
        }
    }
}

/** 对话内联 A2UI Surface 卡片（直接复用 `ui/a2ui` 渲染引擎）。 */
@Composable
internal fun InlineA2uiBlock(
    messages: List<String>,
    onFollowUpPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (messages.isEmpty()) return
    val runtime = rememberA2uiRuntime()
    val handler = rememberA2uiActionHandler(
        runtime = runtime,
        onPrompt = { prompt, _ -> onFollowUpPrompt(prompt) },
    )
    LaunchedEffect(messages) {
        runtime.deleteAllSurfaces()
        runtime.feed(messages.joinToString("\n"))
        runtime.flush()
    }
    A2uiSurfaceHost(
        runtime = runtime,
        actionHandler = handler,
        modifier = modifier.fillMaxWidth(),
    )
}
