package cp.player.app.ui.component.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cp.player.app.ai.assistant.AssistantPendingApproval
import cp.player.app.ai.assistant.AssistantToolCallRecord
import cp.player.app.ai.assistant.ToolCallUiStatus
import cp.player.app.ui.a2ui.A2uiSurfaceHost
import cp.player.app.ui.a2ui.rememberA2uiActionHandler
import cp.player.app.ui.a2ui.rememberA2uiRuntime
import cp.player.core.ai.AgentApprovalDecision
import cp.player.core.ai.AgentChoicePrompt
import cp.player.core.ai.AgentPlanItem
import cp.player.core.ai.ToolRiskLevel

/** 可折叠的思考推理轨迹卡片。 */
@Composable
internal fun ReasoningAccordion(
    reasoning: String,
    isStreaming: Boolean,
    modifier: Modifier = Modifier,
) {
    if (reasoning.isBlank()) return
    var expanded by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerHigh.copy(alpha = 0.7f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.Psychology,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = cs.tertiary,
                )
                Text(
                    text = if (isStreaming) "正在思考…" else "思考过程（${reasoning.length} 字）",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = cs.onSurfaceVariant,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = reasoning,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                )
            }
        }
    }
}

/** 可折叠的工具调用步骤时间线（支持展开详情与一键撤销）。 */
@Composable
internal fun ToolTraceTimeline(
    calls: List<AssistantToolCallRecord>,
    onUndo: (callId: String, undoId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (calls.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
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
        ToolCallUiStatus.SUCCEEDED -> cs.primary
        ToolCallUiStatus.FAILED -> cs.error
        ToolCallUiStatus.AWAITING_APPROVAL -> cs.tertiary
        ToolCallUiStatus.CANCELLED -> cs.outline
        ToolCallUiStatus.RUNNING -> cs.secondary
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (rec.status) {
                    ToolCallUiStatus.RUNNING -> CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = statusColor,
                    )
                    ToolCallUiStatus.AWAITING_APPROVAL -> Icon(
                        Icons.Rounded.HourglassTop, null, Modifier.size(16.dp), tint = statusColor,
                    )
                    ToolCallUiStatus.SUCCEEDED -> Icon(
                        Icons.Rounded.CheckCircle, null, Modifier.size(16.dp), tint = statusColor,
                    )
                    ToolCallUiStatus.FAILED -> Icon(
                        Icons.Rounded.ErrorOutline, null, Modifier.size(16.dp), tint = statusColor,
                    )
                    ToolCallUiStatus.CANCELLED -> Icon(
                        Icons.Rounded.Cancel, null, Modifier.size(16.dp), tint = statusColor,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rec.displayLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (rec.resultSummary.isNotBlank()) {
                        Text(
                            text = rec.resultSummary + if (rec.elapsedMs > 0) " · ${rec.elapsedMs}ms" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (rec.isError) cs.error else cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val undoId = rec.undoId
                if (undoId != null && !rec.undone && rec.status == ToolCallUiStatus.SUCCEEDED) {
                    TextButton(
                        onClick = { onUndo(rec.callId, undoId) },
                        modifier = Modifier.height(28.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("撤销", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = cs.onSurfaceVariant,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "工具：${rec.name} (${rec.category.label})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant,
                    )
                    if (rec.argumentsJson.isNotBlank() && rec.argumentsJson != "{}") {
                        Text(
                            text = "参数：${rec.argumentsJson}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (rec.resultPreview.isNotBlank()) {
                        Text(
                            text = "返回：${rec.resultPreview}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (rec.isError) cs.error else cs.onSurfaceVariant,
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

/** 多步任务进度清单卡片。 */
@Composable
internal fun TodoPlanCard(
    items: List<AgentPlanItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Build, null, Modifier.size(16.dp), tint = cs.primary)
                Text(
                    "执行计划",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                )
            }
            items.forEach { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (item.status) {
                        "done" -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(16.dp), tint = cs.primary)
                        "in_progress" -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        "failed" -> Icon(Icons.Rounded.Close, null, Modifier.size(16.dp), tint = cs.error)
                        else -> Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(16.dp), tint = cs.outline)
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.status == "done") cs.onSurfaceVariant else cs.onSurface,
                    )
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
