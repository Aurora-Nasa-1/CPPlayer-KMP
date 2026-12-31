package cp.player.app.ui.component.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.ai.assistant.AiAssistantController
import cp.player.app.platform.rememberDirectoryPicker
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.util.UiEvents
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AssistantJsSandbox
import cp.player.core.ai.AssistantShellRunner
import cp.player.core.ai.McpServerConfig
import cp.player.core.ai.McpServerScope
import cp.player.core.ai.McpTransportType
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.launch

/**
 * AI 助手扩展与编程能力设置区（收拢在 AI 设置页中，默认零干扰音乐主界面）：
 * - SKILL.md 技能导入与开关
 * - 多 MCP Server 聚合配置（Pure-Lazy 按需挂载 + 底座税提示）
 * - 外部文件 / 持久工作区白名单
 * - 桌面端 Shell 命令检查与 QuickJS 沙箱限额
 */
@Composable
internal fun AiExtensionSettingsSection(
    config: AiConfig,
    manager: AiConfigManager,
) {
    val controller = remember { AiAssistantController.shared }
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showAddMcpDialog by remember { mutableStateOf(false) }

    val pickSkillDir = rememberDirectoryPicker { dir ->
        if (!dir.isNullOrBlank()) {
            controller.skillManager.importSkillDirectory(dir).fold(
                onSuccess = {
                    controller.refreshSkills()
                    UiEvents.notify("已导入技能：${it.name}")
                },
                onFailure = { UiEvents.notify("导入失败：${it.message ?: "未找到 SKILL.md"}") },
            )
        }
    }

    val pickWorkspaceRoot = rememberDirectoryPicker { dir ->
        if (!dir.isNullOrBlank()) {
            val next = (config.aiAssistantWorkspaceRoots + dir).distinct()
            manager.updateConfig(config.copy(aiAssistantWorkspaceRoots = next))
            controller.refreshKnownWorkspaces()
            UiEvents.notify("已添加工作区目录")
        }
    }

    if (showAddMcpDialog) {
        AddMcpServerDialog(
            onDismiss = { showAddMcpDialog = false },
            onAdd = { server ->
                manager.updateConfig(config.copy(mcpServers = config.mcpServers + server))
                showAddMcpDialog = false
                UiEvents.notify("已添加 MCP：${server.name}")
            },
        )
    }

    SettingsDynamicSection(
        title = "AI 扩展与编程",
    ) {
        item { index, total ->
            SettingsSwitchItem(
                title = "原生工具调用（Native Tools）",
                subtitle = "优先使用 API 原生 function calling / tool_use",
                icon = Icons.Rounded.Extension,
                checked = config.aiAssistantNativeToolsEnabled,
                onCheckedChange = { manager.updateConfig(config.copy(aiAssistantNativeToolsEnabled = it)) },
                index = index,
                total = total,
            )
        }
        item { index, total ->
            SettingsSwitchItem(
                title = "提示词工具调用（Prompt Tools）",
                subtitle = "关闭原生工具或接口不支持时，使用 JSON / XML 文本协议调用工具",
                icon = Icons.Rounded.Code,
                checked = config.aiAssistantPromptToolsEnabled,
                onCheckedChange = { manager.updateConfig(config.copy(aiAssistantPromptToolsEnabled = it)) },
                index = index,
                total = total,
            )
        }
        item { index, total ->
            SettingsSwitchItem(
                title = "Prompt Caching（前缀缓存）",
                subtitle = "为 Claude Messages API 启用 cache_control，降低多步调用延迟与费用",
                icon = Icons.Rounded.Hub,
                checked = config.promptCachingEnabled,
                onCheckedChange = { manager.updateConfig(config.copy(promptCachingEnabled = it)) },
                index = index,
                total = total,
            )
        }
        if (config.openAiResponsesApiEnabled) {
            item { index, total ->
                SettingsSwitchItem(
                    title = "Responses API 多轮串联",
                    subtitle = "传递 previous_response_id 复用服务端状态（关闭时无状态传输）",
                    icon = Icons.Rounded.Hub,
                    checked = config.openAiResponsesChainingEnabled,
                    onCheckedChange = { manager.updateConfig(config.copy(openAiResponsesChainingEnabled = it)) },
                    index = index,
                    total = total,
                )
            }
        }
        item { index, total ->
            SettingsSwitchItem(
                title = "SKILL.md 技能加载",
                subtitle = "已安装 ${state.availableSkills.size} 个技能 · 默认懒加载，仅首轮 ~1 行索引",
                icon = Icons.Rounded.Extension,
                checked = config.aiAssistantSkillsEnabled,
                onCheckedChange = { manager.updateConfig(config.copy(aiAssistantSkillsEnabled = it)) },
                index = index,
                total = total,
            )
        }
        if (config.aiAssistantSkillsEnabled) {
            item { index, total ->
                SettingsButtonItem(
                    text = "导入 SKILL 目录…",
                    subtitle = "选择包含 SKILL.md 的文件夹（可在输入框输入 `/` 调用）",
                    icon = Icons.Rounded.Add,
                    index = index,
                    total = total,
                    onClick = pickSkillDir,
                )
            }
        }
        item { index, total ->
            SettingsSwitchItem(
                title = "外部文件与编程工作区",
                subtitle = "启用目录浏览、搜索、读写编辑、移动删除、大纲与命令工具",
                icon = Icons.Rounded.FolderOpen,
                checked = config.aiAssistantFilesEnabled,
                onCheckedChange = { manager.updateConfig(config.copy(aiAssistantFilesEnabled = it)) },
                index = index,
                total = total,
            )
        }
        if (config.aiAssistantFilesEnabled) {
            config.aiAssistantWorkspaceRoots.forEach { root ->
                item { index, total ->
                    SettingsButtonItem(
                        text = root.substringAfterLast('/').substringAfterLast('\\').ifBlank { root },
                        subtitle = "已授权目录 · 点击移除：$root",
                        icon = Icons.Rounded.DeleteOutline,
                        index = index,
                        total = total,
                        onClick = {
                            manager.updateConfig(
                                config.copy(aiAssistantWorkspaceRoots = config.aiAssistantWorkspaceRoots - root),
                            )
                            controller.refreshKnownWorkspaces()
                        },
                    )
                }
            }
            item { index, total ->
                SettingsButtonItem(
                    text = "添加持久授权目录…",
                    subtitle = "也可在助手输入框「+ → 附加外部目录」按会话临时授权",
                    icon = Icons.Rounded.Add,
                    index = index,
                    total = total,
                    onClick = pickWorkspaceRoot,
                )
            }
        }
        if (AssistantShellRunner.isAvailable) {
            item { index, total ->
                SettingsSwitchItem(
                    title = "桌面命令检查（run_checks / verify）",
                    subtitle = "默认 compact 压缩长日志；危险命令始终强制确认",
                    icon = Icons.Rounded.Terminal,
                    checked = config.aiAssistantShellEnabled,
                    onCheckedChange = { manager.updateConfig(config.copy(aiAssistantShellEnabled = it)) },
                    index = index,
                    total = total,
                )
            }
        }
        item { index, total ->
            SettingsSwitchItem(
                title = "QuickJS 沙箱脚本",
                subtitle = if (AssistantJsSandbox.isAvailable) {
                    "隔离执行纯计算/JSON处理（24MB 内存，无文件/网络/JVM 权限）"
                } else {
                    "当前运行环境不可用"
                },
                icon = Icons.Rounded.Code,
                checked = config.aiAssistantJsEnabled && AssistantJsSandbox.isAvailable,
                onCheckedChange = { manager.updateConfig(config.copy(aiAssistantJsEnabled = it)) },
                index = index,
                total = total,
            )
        }
        if (config.aiAssistantJsEnabled && AssistantJsSandbox.isAvailable) {
            item { index, total ->
                SettingsSliderItem(
                    title = "JS 沙箱超时",
                    subtitle = "${config.aiAssistantJsTimeoutSec} 秒（超出自动中断）",
                    value = config.aiAssistantJsTimeoutSec.toFloat(),
                    onValueChange = { manager.updateConfig(config.copy(aiAssistantJsTimeoutSec = it.toInt().coerceIn(1, 15))) },
                    valueRange = 1f..15f,
                    steps = 13,
                    valueLabel = "${config.aiAssistantJsTimeoutSec}s",
                    index = index,
                    total = total,
                )
            }
        }
        // 多 MCP Server 聚合管理（Pure-Lazy，显示缓存工具数与测试连接）
        config.mcpServers.forEach { server ->
            item { index, total ->
                val cachedCount = manager.mcpPool.cachedToolCount(server.id)
                val taxHint = if (cachedCount != null) "懒加载 · ${cachedCount} 工具" else "懒加载 · 首轮 ~1 行索引"
                SettingsButtonItem(
                    text = "${if (server.enabled) "● " else "○ "}${server.name} (${server.effectiveAlias()})",
                    subtitle = "${server.serverUrl} · $taxHint · 点击测连",
                    icon = Icons.Rounded.Hub,
                    index = index,
                    total = total,
                    onClick = {
                        scope.launch {
                            manager.mcpPool.listTools(server, forceRefresh = true).fold(
                                onSuccess = { tools -> UiEvents.notify("MCP「${server.name}」连通：${tools.size} 个工具") },
                                onFailure = { err -> UiEvents.notify("连接失败：${err.message ?: "未知错误"}") },
                            )
                        }
                    },
                )
            }
            item { index, total ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (server.enabled) "启用" else "已停用")
                        Switch(
                            checked = server.enabled,
                            onCheckedChange = { enabled ->
                                manager.updateConfig(
                                    config.copy(
                                        mcpServers = config.mcpServers.map {
                                            if (it.id == server.id) it.copy(enabled = enabled) else it
                                        },
                                    ),
                                )
                            },
                        )
                    }
                    IconButton(
                        onClick = {
                            manager.mcpPool.invalidate(server.id)
                            manager.updateConfig(config.copy(mcpServers = config.mcpServers.filterNot { it.id == server.id }))
                        },
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, "删除 MCP")
                    }
                }
            }
        }
        item { index, total ->
            SettingsButtonItem(
                text = "添加外部 MCP Server…",
                subtitle = "支持多个 Streamable HTTP MCP 并存（按需挂载，不增加无用会话底座开销）",
                icon = Icons.Rounded.Add,
                index = index,
                total = total,
                onClick = { showAddMcpDialog = true },
            )
        }
    }
}

@Composable
private fun AddMcpServerDialog(
    onDismiss: () -> Unit,
    onAdd: (McpServerConfig) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加 MCP Server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("名称（如 GitHub）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(alias, { alias = it }, label = { Text("别名（可选，英文如 github）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, label = { Text("Streamable HTTP 地址") }, placeholder = { Text("https://.../mcp") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(token, { token = it }, label = { Text("Bearer Token（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && (url.trim().startsWith("http://") || url.trim().startsWith("https://")),
                onClick = {
                    onAdd(
                        McpServerConfig(
                            id = "mcp_${currentTimeMillis()}",
                            name = name.trim(),
                            alias = alias.trim(),
                            enabled = true,
                            transport = McpTransportType.STREAMABLE_HTTP,
                            serverUrl = url.trim(),
                            authToken = token.trim(),
                            scope = McpServerScope.BOTH,
                        ),
                    )
                },
            ) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
