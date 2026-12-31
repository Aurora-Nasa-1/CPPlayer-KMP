package cp.player.app.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsClickItem
import cp.player.core.ai.AiApiFormat
import cp.player.core.ai.AiProviderPreset
import cp.player.core.ai.AiProviderType
import cp.player.core.util.currentTimeMillis

/**
 * 统一的模型选择行（替代散落的文本输入框）：点击弹出可搜索的 [ModelPickerDialog]。
 */
@Composable
internal fun AiModelPickerRow(
    title: String,
    selectedModel: String,
    globalDefaultModel: String,
    savedModels: List<String>,
    fetchedModels: List<String>,
    recommendedModels: List<String>,
    onSelectModel: (String) -> Unit,
    onAddManualModel: (String) -> Unit,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    allowFollowDefault: Boolean = true,
    followDefaultLabel: String = "跟随全局默认",
    hintSubtitle: String? = null,
) {
    var openPicker by remember { mutableStateOf(false) }

    val displayValue = when {
        selectedModel.isNotBlank() -> selectedModel
        allowFollowDefault && globalDefaultModel.isNotBlank() -> "$followDefaultLabel（$globalDefaultModel）"
        allowFollowDefault -> followDefaultLabel
        else -> "未选择"
    }
    val subtitle = if (!hintSubtitle.isNullOrBlank()) {
        "$displayValue · $hintSubtitle"
    } else {
        displayValue
    }

    if (openPicker) {
        ModelPickerDialog(
            title = title,
            currentModel = selectedModel,
            globalDefaultModel = globalDefaultModel,
            savedModels = savedModels,
            fetchedModels = fetchedModels,
            recommendedModels = recommendedModels,
            allowFollowDefault = allowFollowDefault,
            followDefaultLabel = followDefaultLabel,
            onDismiss = { openPicker = false },
            onSelect = { model ->
                openPicker = false
                onSelectModel(model)
            },
            onAddManualModel = { newModel ->
                onAddManualModel(newModel)
                openPicker = false
                onSelectModel(newModel)
            },
        )
    }

    SettingsClickItem(
        title = title,
        subtitle = subtitle,
        icon = Icons.Rounded.AutoAwesome,
        showChevron = true,
        subtitleMaxLines = 2,
        index = index,
        total = total,
        modifier = modifier,
        onClick = { openPicker = true },
    )
}

/**
 * 统一的可搜索模型选择弹窗（参考 RikkaHub）：
 * - 支持「跟随全局默认 / 不启用」（用于子功能模型覆写与向量化模型）
 * - 自动按「已保存 / 已拉取 / 推荐」分组去重展示
 * - 弹窗底部提供「+ 手动添加」入口，方便临时填入未拉取的模型 ID 并立即选中
 */
@Composable
internal fun ModelPickerDialog(
    title: String,
    currentModel: String,
    globalDefaultModel: String,
    savedModels: List<String>,
    fetchedModels: List<String>,
    recommendedModels: List<String>,
    allowFollowDefault: Boolean,
    followDefaultLabel: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onAddManualModel: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var showManualInput by remember { mutableStateOf(false) }
    var manualDraft by remember { mutableStateOf("") }

    val q = query.trim()
    fun matches(id: String) = q.isEmpty() || id.contains(q, ignoreCase = true)

    val savedFiltered = remember(savedModels, q) { savedModels.distinct().filter(::matches) }
    val fetchedFiltered = remember(fetchedModels, savedModels, q) {
        val savedSet = savedModels.toSet()
        fetchedModels.distinct().filter { it !in savedSet && matches(it) }
    }
    val recommendedFiltered = remember(recommendedModels, savedModels, fetchedModels, q) {
        val taken = (savedModels + fetchedModels).toSet()
        recommendedModels.distinct().filter { it !in taken && matches(it) }
    }
    val isEmptyResult = savedFiltered.isEmpty() && fetchedFiltered.isEmpty() && recommendedFiltered.isEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索模型 ID…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (allowFollowDefault && (q.isEmpty() || followDefaultLabel.contains(q, ignoreCase = true))) {
                        ModelPickerOptionRow(
                            label = followDefaultLabel,
                            caption = globalDefaultModel.takeIf { it.isNotBlank() && followDefaultLabel.contains("默认") }
                                ?.let { "当前全局：$it" },
                            selected = currentModel.isBlank(),
                            onClick = { onSelect("") },
                        )
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }

                    if (savedFiltered.isNotEmpty()) {
                        PickerGroupHeader("已保存的模型")
                        savedFiltered.forEach { modelId ->
                            ModelPickerOptionRow(
                                label = modelId,
                                selected = modelId == currentModel,
                                onClick = { onSelect(modelId) },
                            )
                        }
                    }

                    if (fetchedFiltered.isNotEmpty()) {
                        PickerGroupHeader("从端点拉取的模型")
                        fetchedFiltered.forEach { modelId ->
                            ModelPickerOptionRow(
                                label = modelId,
                                selected = modelId == currentModel,
                                onClick = { onSelect(modelId) },
                            )
                        }
                    }

                    if (recommendedFiltered.isNotEmpty()) {
                        PickerGroupHeader("常用推荐")
                        recommendedFiltered.forEach { modelId ->
                            ModelPickerOptionRow(
                                label = modelId,
                                selected = modelId == currentModel,
                                onClick = { onSelect(modelId) },
                            )
                        }
                    }

                    if (isEmptyResult) {
                        CpText(
                            text = if (q.isNotBlank()) "未找到「$q」，可直接点击下方添加" else "暂无可选模型",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }

                HorizontalDivider()

                if (showManualInput) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = manualDraft,
                            onValueChange = { manualDraft = it },
                            placeholder = { Text("输入模型 ID") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = manualDraft.isNotBlank(),
                            onClick = { onAddManualModel(manualDraft.trim()) },
                        ) {
                            Text("添加并选用")
                        }
                    }
                } else {
                    TextButton(
                        onClick = {
                            manualDraft = q
                            showManualInput = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (q.isNotBlank()) "手动添加「$q」并使用" else "列表里没有？手动添加模型")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun PickerGroupHeader(text: String) {
    CpText(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun ModelPickerOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    caption: String? = null,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                if (!caption.isNullOrBlank()) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

/**
 * 清爽的手动添加模型弹窗（支持一次添加一个或多个，逗号或换行分隔）。
 */
@Composable
internal fun AddModelsDialog(
    onDismiss: () -> Unit,
    onAdd: (List<String>) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val parsed = remember(draft) {
        draft.split(Regex("[,;\\n\\r]+"))
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加模型") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CpText(
                    text = "输入一个或多个模型 ID（支持用逗号或换行分隔），添加后可在所有模型选择器中直接选用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("模型 ID") },
                    placeholder = { Text("claude-sonnet-4-5\ngpt-5\ndeepseek-reasoner") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (parsed.isNotEmpty()) {
                    CpText(
                        text = "将添加 ${parsed.size} 个：${parsed.take(4).joinToString("、")}${if (parsed.size > 4) "…" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed.isNotEmpty(),
                onClick = { onAdd(parsed) },
            ) {
                Text(if (parsed.size > 1) "添加 ${parsed.size} 个" else "添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 拉取模型后的搜索多选保存弹窗（含全选当前筛选 / 清空）。
 */
@Composable
internal fun SelectFetchedModelsDialog(
    models: List<String>,
    initiallySelected: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>().apply { addAll(initiallySelected) } }
    val filtered = remember(query, models) {
        if (query.isBlank()) models else models.filter { it.contains(query.trim(), ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从端点拉取模型（已选 ${selected.size}）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索过滤…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = {
                            filtered.forEach { if (it !in selected) selected.add(it) }
                        },
                    ) { Text("全选当前 (${filtered.size})") }
                    TextButton(onClick = { selected.clear() }) { Text("清空已选") }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    filtered.forEach { modelId ->
                        val checked = modelId in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selected.remove(modelId) else selected.add(modelId)
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    if (isChecked) {
                                        if (modelId !in selected) selected.add(modelId)
                                    } else {
                                        selected.remove(modelId)
                                    }
                                },
                            )
                            Text(modelId, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected.toList()) }) { Text("保存已选") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * RikkaHub 风格「添加供应商」模板选择弹窗：
 * 选一个模板即可一键创建供应商预设，随后直接进入详情页填 Key、改地址与管理模型。
 */
@Composable
internal fun AddProviderTemplateDialog(
    onDismiss: () -> Unit,
    onCreate: (AiProviderPreset) -> Unit,
) {
    data class Template(
        val title: String,
        val subtitle: String,
        val provider: AiProviderType,
        val apiFormat: AiApiFormat,
        val baseUri: String,
        val useResponses: Boolean = false,
    )

    val templates = remember {
        listOf(
            Template("OpenAI", "Chat Completions / Responses API", AiProviderType.OPENAI, AiApiFormat.OPENAI, AiProviderType.OPENAI.defaultBaseUri),
            Template("Claude (Anthropic)", "原生 Messages API（官方或中转）", AiProviderType.CLAUDE, AiApiFormat.ANTHROPIC, AiProviderType.CLAUDE.defaultBaseUri),
            Template("DeepSeek", "DeepSeek V3 / R1 兼容端点", AiProviderType.DEEPSEEK, AiApiFormat.OPENAI, AiProviderType.DEEPSEEK.defaultBaseUri),
            Template("Google Gemini", "OpenAI 兼容或原生多模态端点", AiProviderType.GEMINI, AiApiFormat.AUTO, AiProviderType.GEMINI.defaultBaseUri),
            Template("Ollama (本地)", "无需 API Key，本机离线运行", AiProviderType.OLLAMA, AiApiFormat.OPENAI, AiProviderType.OLLAMA.defaultBaseUri),
            Template("自定义 OpenAI 兼容", "第三方聚合、中转或私有部署", AiProviderType.CUSTOM, AiApiFormat.OPENAI, "https://api.openai.com/v1"),
            Template("自定义 Claude 兼容", "第三方 Claude Messages 中转", AiProviderType.CLAUDE, AiApiFormat.ANTHROPIC, "https://api.anthropic.com/v1"),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加供应商") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CpText(
                    text = "选择模板立即创建，随后在详情页填写 Key 与管理模型。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                templates.forEach { tpl ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onCreate(
                                    AiProviderPreset(
                                        id = "preset_${currentTimeMillis()}",
                                        name = tpl.title,
                                        provider = tpl.provider,
                                        apiFormat = tpl.apiFormat,
                                        baseUri = tpl.baseUri,
                                        apiKey = "",
                                        model = tpl.provider.defaultModel,
                                        models = emptyList(),
                                        useResponsesApi = tpl.useResponses,
                                    ),
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.Link, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(tpl.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                Text(tpl.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 从供应商列表中快速重命名自定义预设。 */
@Composable
internal fun RenamePresetDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名供应商") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("显示名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name.trim()) }) {
                Icon(Icons.Rounded.Check, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
