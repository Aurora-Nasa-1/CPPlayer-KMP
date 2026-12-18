package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ApiCallRecord
import cp.player.app.AppModel
import cp.player.app.HealthLevel
import cp.player.app.diagnostics.AppDiagnostics
import cp.player.app.diagnostics.ProbeOperation
import cp.player.app.diagnostics.ProbeResult
import cp.player.app.i18n.HealthStrings
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.settingsRowContainer
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSemanticColors
import cp.player.app.ui.util.UiEvents
import cp.player.core.monitor.HealthMonitor
import cp.player.core.util.localDateTimeOf
import kotlinx.coroutines.launch

// ======================== Tab 2: 接口测试 (API Probe Workbench) ========================

internal fun LazyListScope.probeTabContent(
    s: HealthStrings,
) {
    item(key = "probe_workbench") {
        ProbeWorkbenchCard(s)
    }
}

@Composable
private fun ProbeWorkbenchCard(s: HealthStrings) {
    val providers = AppModel.availableProviders()
    val activeProvider = AppModel.activeProvider()
    var selectedOp by remember { mutableStateOf(ProbeOperation.SEARCH) }
    var paramText by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf("standard") }

    var isRunning by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<ProbeResult?>(null) }
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    fun launchProbe(
        op: ProbeOperation,
        param: String,
        targetQuality: String = quality,
        clearPrevious: Boolean = false,
    ) {
        selectedOp = op
        paramText = param
        isRunning = true
        if (clearPrevious) {
            probeResult = null
        }
        scope.launch {
            probeResult = AppDiagnostics.probeOperation(op, param, targetQuality)
            isRunning = false
        }
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(containerColor = settingsRowContainer()),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                s.probeTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                s.probeSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(14.dp))

            // 1. 目标音源与即时切换
            if (providers.isNotEmpty()) {
                Text(
                    s.probeTargetProvider,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    providers.forEach { prov ->
                        val isCurrent = prov.id == activeProvider?.id
                        CpToggleChip(
                            checked = isCurrent,
                            onCheckedChange = {
                                if (!isCurrent) {
                                    val ok = AppModel.switchOrReport(prov)
                                    if (ok) {
                                        UiEvents.notify("${s.probeSwitchDone}: ${prov.name}")
                                    }
                                }
                            },
                            label = prov.name,
                            icon = if (isCurrent) Icons.Filled.CheckCircle else null,
                            containerColor = cpNestedSurface(),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            // 2. 测试接口选择
            Text(
                s.probeOperation,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProbeOperation.entries.forEach { op ->
                    val label = when (op) {
                        ProbeOperation.SEARCH -> s.probeOpSearch
                        ProbeOperation.TRACK_DETAIL -> s.probeOpDetail
                        ProbeOperation.STREAM_URL -> s.probeOpStream
                        ProbeOperation.LYRIC -> s.probeOpLyric
                        ProbeOperation.RANKINGS -> s.probeOpRankings
                        ProbeOperation.PLAYLISTS -> s.probeOpPlaylists
                    }
                    val selected = selectedOp == op
                    CpToggleChip(
                        checked = selected,
                        onCheckedChange = {
                            selectedOp = op
                            if (op == ProbeOperation.SEARCH && paramText.isEmpty()) {
                                paramText = "周杰伦"
                            }
                        },
                        label = label,
                        containerColor = cpNestedSurface(),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 3. 参数输入
            when (selectedOp) {
                ProbeOperation.SEARCH -> {
                    OutlinedTextField(
                        value = paramText,
                        onValueChange = { paramText = it },
                        label = { Text(s.probeInputKeywordLabel) },
                        placeholder = { Text("周杰伦") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                ProbeOperation.TRACK_DETAIL, ProbeOperation.STREAM_URL, ProbeOperation.LYRIC -> {
                    OutlinedTextField(
                        value = paramText,
                        onValueChange = { paramText = it },
                        label = { Text(s.probeInputMediaIdLabel) },
                        placeholder = { Text("186016 或 netease://song/186016") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                ProbeOperation.RANKINGS, ProbeOperation.PLAYLISTS -> {
                    // 无需必填参数
                }
            }

            // 音质档位选择 (仅流直链测试有效)
            if (selectedOp == ProbeOperation.STREAM_URL) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(s.probeQualityLabel, style = MaterialTheme.typography.labelSmall)
                    listOf("standard", "exhigh", "lossless").forEach { q ->
                        CpToggleChip(
                            checked = quality == q,
                            onCheckedChange = { quality = q },
                            label = q,
                            containerColor = cpNestedSurface(),
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 4. 执行按钮
            Button(
                onClick = { launchProbe(selectedOp, paramText, quality, clearPrevious = true) },
                enabled = !isRunning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isRunning) {
                    CpLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(s.probeExecuting)
                } else {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s.probeExecute)
                }
            }

            Spacer(Modifier.height(14.dp))

            // 5. 响应结果展示
            val res = probeResult
            if (res != null) {
                val semanticColors = cpSemanticColors()
                val resStatusColor = when (res) {
                    is ProbeResult.Success -> semanticColors.success
                    is ProbeResult.Unsupported -> semanticColors.warning
                    is ProbeResult.Error -> MaterialTheme.colorScheme.error
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = cpNestedSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(resStatusColor),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    when (res) {
                                        is ProbeResult.Success -> s.probeSuccess
                                        is ProbeResult.Unsupported -> s.probeUnsupported
                                        is ProbeResult.Error -> s.probeFailed
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = resStatusColor,
                                )
                            }

                            val duration = when (res) {
                                is ProbeResult.Success -> res.durationMs
                                is ProbeResult.Unsupported -> res.durationMs
                                is ProbeResult.Error -> res.durationMs
                            }
                            DurationBadge(
                                durationMs = duration,
                                color = resStatusColor,
                                horizontalPadding = 8.dp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        val summary = when (res) {
                            is ProbeResult.Success -> res.summary
                            is ProbeResult.Unsupported -> res.message
                            is ProbeResult.Error -> res.error
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        // 搜索结果快捷联动测试
                        if (res is ProbeResult.Success && res.songs.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "采样歌曲快捷接口探测联动:",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                res.songs.take(4).forEach { song ->
                                    Surface(
                                        shape = MaterialTheme.shapes.extraSmall,
                                        color = cpNestedSurface(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    song.name,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    "${song.artist} [${song.id}]",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                ProbeQuickActionButton(
                                                    label = s.probeSearchQuickStream,
                                                    onClick = { launchProbe(ProbeOperation.STREAM_URL, song.id, quality) },
                                                )
                                                ProbeQuickActionButton(
                                                    label = s.probeSearchQuickLyric,
                                                    onClick = { launchProbe(ProbeOperation.LYRIC, song.id, "standard") },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val details = when (res) {
                            is ProbeResult.Success -> res.details
                            is ProbeResult.Unsupported -> null
                            is ProbeResult.Error -> null
                        }

                        if (!details.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    s.diagnosticDetailsLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                OutlinedButton(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(details))
                                        UiEvents.notify(s.probeResultCopied)
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(s.probeCopyResult, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            SelectionContainer {
                                Text(
                                    details,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            } else if (!isRunning) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = cpNestedSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            s.probeEmptyPrompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProbeQuickActionButton(
    label: String,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

// ======================== Tab 3: 方法统计 (Methods) ========================

internal fun LazyListScope.methodsTabContent(
    records: List<ApiCallRecord>,
    s: HealthStrings,
) {
    val operationStats = HealthMonitor.getStatsByOperation()

    if (operationStats.isEmpty()) {
        item(key = "methods_empty") {
            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                Text(s.noOperationStats, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        item(key = "methods_header") {
            Text(
                s.operationStatsHeader,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        val sorted = operationStats.values.sortedByDescending { it.totalCalls }
        items(sorted, key = { "op_${it.operation}" }) { stat ->
            MethodStatCard(stat, records, s)
        }
    }
}

@Composable
internal fun MethodStatCard(
    stat: HealthMonitor.OperationStats,
    allRecords: List<ApiCallRecord>,
    s: HealthStrings,
    initialExpanded: Boolean = false,
) {
    var expanded by remember { mutableStateOf(initialExpanded) }
    val successRate = if (stat.totalCalls > 0) stat.successCount * 100f / stat.totalCalls else 0f

    OutlinedCard(
        onClick = { expanded = !expanded },
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.outlinedCardColors(containerColor = settingsRowContainer()),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stat.operation, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                    Text(
                        s.operationSummary(stat.totalCalls, successRate.toInt(), stat.avgResponseMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (stat.failCount > 0) {
                    Text(s.failCount(stat.failCount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(6.dp))
                }
                if (stat.warningCount > 0) {
                    Text(s.warningCount(stat.warningCount), style = MaterialTheme.typography.labelSmall, color = cpSemanticColors().warning)
                    Spacer(Modifier.width(6.dp))
                }

                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val recentCalls = remember(allRecords, stat.operation) {
                        allRecords.filter { it.operation == stat.operation }.takeLast(5).reversed()
                    }
                    if (recentCalls.isNotEmpty()) {
                        Text(s.recentSamples, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        recentCalls.forEach { record ->
                            CallRecordItem(record, compact = true, s = s)
                        }
                    }
                }
            }
        }
    }
}

// ======================== Tab 4: 调用日志 (Logs) ========================

internal fun LazyListScope.logsTabContent(
    records: List<ApiCallRecord>,
    s: HealthStrings,
) {
    item(key = "logs_filter_chips") {
        LogsFilterHeader(records, s)
    }
}

private enum class LogFilter { ALL, ERRORS, WARNINGS, SUCCESS }

@Composable
private fun LogsFilterHeader(records: List<ApiCallRecord>, s: HealthStrings) {
    var activeFilter by remember { mutableStateOf(LogFilter.ALL) }

    val filteredRecords = remember(records, activeFilter) {
        val base = records.reversed()
        when (activeFilter) {
            LogFilter.ALL -> base
            LogFilter.ERRORS -> base.filter { it.level == HealthLevel.ERROR }
            LogFilter.WARNINGS -> base.filter { it.level == HealthLevel.WARNING }
            LogFilter.SUCCESS -> base.filter { it.level == HealthLevel.OK }
        }
    }

    val filterChips = remember(records, s) {
        var errCount = 0
        var warnCount = 0
        var okCount = 0
        records.forEach { record ->
            when (record.level) {
                HealthLevel.ERROR -> errCount++
                HealthLevel.WARNING -> warnCount++
                HealthLevel.OK -> okCount++
            }
        }
        listOf(
            LogFilter.ALL to "${s.filterAll} (${records.size})",
            LogFilter.ERRORS to "${s.filterErrors} ($errCount)",
            LogFilter.WARNINGS to "${s.filterWarnings} ($warnCount)",
            LogFilter.SUCCESS to "${s.filterSuccess} ($okCount)",
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.history(filteredRecords.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            filterChips.forEach { (filter, label) ->
                CpToggleChip(
                    checked = activeFilter == filter,
                    onCheckedChange = { activeFilter = filter },
                    label = label,
                )
            }
        }

        if (filteredRecords.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                Text(s.noCalls, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            filteredRecords.forEach { record ->
                CallRecordItem(record, compact = false, s = s)
            }
        }
    }
}

@Composable
internal fun CallRecordItem(
    record: ApiCallRecord,
    compact: Boolean,
    s: HealthStrings,
    initialExpanded: Boolean = false,
) {
    var expanded by remember { mutableStateOf(initialExpanded) }

    val statusIcon = when (record.level) {
        HealthLevel.OK -> "✅"
        HealthLevel.WARNING -> "⚠️"
        HealthLevel.ERROR -> "❌"
    }

    val timeStr = runCatching {
        val t = localDateTimeOf(record.timestamp)
        "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}:${t.second.toString().padStart(2, '0')}"
    }.getOrDefault("--:--:--")

    Surface(
        onClick = { if (!compact) expanded = !expanded },
        shape = MaterialTheme.shapes.extraSmall,
        color = settingsRowContainer(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(statusIcon, fontSize = 13.sp)
                Spacer(Modifier.width(6.dp))
                Text(timeStr, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(record.providerId, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(record.operation, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                Text("${record.durationMs}ms", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (!compact && expanded) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = cpNestedSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            s.resultPrefix + when (record.level) {
                                HealthLevel.OK -> s.resultSuccess
                                HealthLevel.WARNING -> s.resultUnsupported
                                HealthLevel.ERROR -> s.resultFailed
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (record.level == HealthLevel.OK)
                                MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                        record.errorMessage?.let { msg ->
                            SelectionContainer {
                                Text(
                                    s.errorMessage(msg),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
