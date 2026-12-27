package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.HealthStrings
import cp.player.app.ui.component.CpConfirmState
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.settingsRowContainer
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSemanticColors
import cp.player.app.ui.util.UiEvents
import cp.player.core.monitor.AppLog

// ⚠️ 与 HealthScreen 同约定：全部使用 material3 的裸 `Text`，不限制行数、不用 `CpText`，
// 确保诊断日志中的 Tag / 路径 / 错误堆栈完整自然换行展示。

internal fun LazyListScope.runtimeLogsTabContent(
    s: HealthStrings,
    confirm: CpConfirmState,
    entries: List<AppLog.Entry>,
    paused: Boolean,
    onTogglePaused: () -> Unit,
    selectedCategory: AppLog.Category?,
    onSelectCategory: (AppLog.Category?) -> Unit,
    minLevel: AppLog.Level?,
    onSelectMinLevel: (AppLog.Level?) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    newestFirst: Boolean,
    onToggleOrder: () -> Unit,
) {
    val trimmed = searchQuery.trim().lowercase()
    val filtered = entries.asSequence()
        .filter { entry -> selectedCategory == null || entry.category == selectedCategory }
        .filter { entry -> minLevel == null || entry.level.severity >= minLevel.severity }
        .filter { entry ->
            trimmed.isEmpty() ||
                entry.tag.lowercase().contains(trimmed) ||
                entry.message.lowercase().contains(trimmed) ||
                entry.category.shortLabel.lowercase().contains(trimmed) ||
                (entry.detail?.lowercase()?.contains(trimmed) == true)
        }
        .toList()
        .let { if (newestFirst) it.asReversed() else it }

    item(key = "runtime_logs_controls") {
        RuntimeLogsControls(
            s = s,
            confirm = confirm,
            totalCount = entries.size,
            filteredEntries = filtered,
            paused = paused,
            onTogglePaused = onTogglePaused,
            selectedCategory = selectedCategory,
            onSelectCategory = onSelectCategory,
            minLevel = minLevel,
            onSelectMinLevel = onSelectMinLevel,
            searchQuery = searchQuery,
            onSearchQueryChange = onSearchQueryChange,
            newestFirst = newestFirst,
            onToggleOrder = onToggleOrder,
        )
    }

    if (filtered.isEmpty()) {
        item(key = "runtime_logs_empty") {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (entries.isEmpty()) s.runtimeLogsEmpty else s.runtimeLogsNoMatch,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        items(filtered, key = { "rt_log_${it.seq}" }) { entry ->
            RuntimeLogEntryCard(entry = entry, s = s)
        }
    }
}

@Composable
internal fun rememberRuntimeLogSnapshot(paused: Boolean): List<AppLog.Entry> {
    val liveEntries by AppLog.entriesFlow.collectAsState()
    var frozenEntries by remember { mutableStateOf(liveEntries) }
    LaunchedEffect(paused, liveEntries) {
        if (!paused) {
            frozenEntries = liveEntries
        }
    }
    return if (paused) frozenEntries else liveEntries
}

@Composable
private fun RuntimeLogsControls(
    s: HealthStrings,
    confirm: CpConfirmState,
    totalCount: Int,
    filteredEntries: List<AppLog.Entry>,
    paused: Boolean,
    onTogglePaused: () -> Unit,
    selectedCategory: AppLog.Category?,
    onSelectCategory: (AppLog.Category?) -> Unit,
    minLevel: AppLog.Level?,
    onSelectMinLevel: (AppLog.Level?) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    newestFirst: Boolean,
    onToggleOrder: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.runtimeLogsTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(s.runtimeLogsCount(filteredEntries.size, totalCount))
                        if (paused) {
                            append(" · ")
                            append(s.runtimeLogsPausedHint)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (paused) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 快捷操作栏
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HealthActionButton(
                icon = Icons.Filled.ContentCopy,
                label = s.runtimeLogsCopy,
                enabled = filteredEntries.isNotEmpty(),
                onClick = {
                    val exported = AppLog.exportText(filteredEntries)
                    clipboard.setText(AnnotatedString(exported))
                    UiEvents.notify(s.runtimeLogsCopied)
                },
            )
            HealthActionButton(
                icon = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                label = if (paused) s.runtimeLogsResume else s.runtimeLogsPause,
                onClick = onTogglePaused,
            )
            HealthActionButton(
                icon = Icons.Filled.SwapVert,
                label = if (newestFirst) s.runtimeLogsNewestFirst else s.runtimeLogsOldestFirst,
                onClick = onToggleOrder,
            )
            HealthActionButton(
                icon = Icons.Filled.DeleteSweep,
                label = s.clearLogAction,
                enabled = totalCount > 0,
                onClick = {
                    confirm.request(
                        title = s.runtimeLogsClearTitle,
                        message = s.runtimeLogsClearMessage(totalCount),
                        confirmLabel = s.clearConfirm,
                        onConfirm = { AppLog.clear() },
                    )
                },
            )
        }

        // 搜索框
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = null)
                    }
                }
            },
            placeholder = { Text(s.runtimeLogsSearchPlaceholder, style = MaterialTheme.typography.bodySmall) },
        )

        // 分类筛选
        val categories = remember(s) {
            listOf(
                null to s.runtimeLogsCatAll,
                AppLog.Category.FLICK_ENGINE to s.runtimeLogsCatFlick,
                AppLog.Category.USB_EXCLUSIVE to s.runtimeLogsCatUsb,
                AppLog.Category.AUDIO to s.runtimeLogsCatAudio,
                AppLog.Category.PLAYBACK to s.runtimeLogsCatPlayback,
                AppLog.Category.PROVIDER to s.runtimeLogsCatProvider,
                AppLog.Category.NETWORK to s.runtimeLogsCatNetwork,
                AppLog.Category.APP to s.runtimeLogsCatApp,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            categories.forEach { (cat, label) ->
                CpToggleChip(
                    checked = selectedCategory == cat,
                    onCheckedChange = { onSelectCategory(cat) },
                    label = label,
                )
            }
        }

        // 级别筛选（按最低严重级别过滤）
        val levels = remember(s) {
            listOf(
                null to s.runtimeLogsLevelAll,
                AppLog.Level.DEBUG to "DEBUG+",
                AppLog.Level.INFO to "INFO+",
                AppLog.Level.WARN to "WARN+",
                AppLog.Level.ERROR to "ERROR",
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            levels.forEach { (level, label) ->
                CpToggleChip(
                    checked = minLevel == level,
                    onCheckedChange = { onSelectMinLevel(level) },
                    label = label,
                )
            }
        }
    }
}

@Composable
private fun RuntimeLogEntryCard(
    entry: AppLog.Entry,
    s: HealthStrings,
) {
    var expanded by remember(entry.seq) { mutableStateOf(entry.level == AppLog.Level.ERROR && !entry.detail.isNullOrBlank()) }
    val semantic = cpSemanticColors()
    val levelColor = when (entry.level) {
        AppLog.Level.ERROR -> MaterialTheme.colorScheme.error
        AppLog.Level.WARN -> semantic.warning
        AppLog.Level.INFO -> MaterialTheme.colorScheme.primary
        AppLog.Level.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val categoryColor = when (entry.category) {
        AppLog.Category.USB_EXCLUSIVE -> MaterialTheme.colorScheme.primary
        AppLog.Category.FLICK_ENGINE -> MaterialTheme.colorScheme.tertiary
        AppLog.Category.PROVIDER -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val hasDetail = !entry.detail.isNullOrBlank()
    val timeStr = remember(entry.timestampMs) { AppLog.formatTime(entry.timestampMs) }

    Surface(
        onClick = { if (hasDetail) expanded = !expanded },
        shape = MaterialTheme.shapes.extraSmall,
        color = settingsRowContainer(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LogBadge(text = entry.level.shortLabel, color = levelColor)
                LogBadge(text = entry.category.shortLabel, color = categoryColor)
                Text(
                    text = timeStr,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = entry.tag,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (hasDetail) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = s.runtimeLogsDetailLabel,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            SelectionContainer {
                Text(
                    text = entry.message,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = if (entry.level == AppLog.Level.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AnimatedVisibility(visible = hasDetail && expanded) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = cpNestedSurface(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SelectionContainer {
                            Text(
                                text = entry.detail.orEmpty(),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogBadge(
    text: String,
    color: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = color.copy(alpha = 0.14f),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}
