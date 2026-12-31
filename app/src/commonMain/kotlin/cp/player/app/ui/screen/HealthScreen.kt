package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ApiCallRecord
import cp.player.app.AppModel
import cp.player.app.HealthLevel
import cp.player.app.diagnostics.AppDiagnostics
import cp.player.app.diagnostics.DiagnosticItem
import cp.player.app.diagnostics.DiagnosticStatus
import cp.player.app.i18n.HealthStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpConfirmState
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpWavyProgressIndeterminate
import cp.player.app.ui.component.SettingsLazyPage
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.settingsRowContainer
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSemanticColors
import cp.player.app.ui.util.UiEvents
import cp.player.core.monitor.AppLog
import cp.player.core.monitor.HealthMonitor
import kotlinx.coroutines.launch

// ⚠️ 本页一律用 material3 的 `Text`，**不要**换成 `CpText`。
//
// `CpText` 的默认档是「单行 + 尾部省略号 + 悬停浮出全文」（见 `CpText.kt`），
// 而诊断页读的就是**原始数据本身**：音源 ID / 操作名 / 错误串 /
// 底层诊断键值都会超过一行。用 `CpText` 的话，用户看到的是一串省略号，
// 只有把鼠标悬上去（触屏根本没有 hover）才读得到 —— 等于把要排查的信息藏起来。
// 所以这一页的每个 `Text` 都**不传** `maxLines` / `overflow`（= 不截断，自然换行），
// 该独占一行的（错误串、原始 JSON、诊断详情）另加 `Modifier.fillMaxWidth()`。

private enum class HealthTab(val icon: ImageVector) {
    OVERVIEW(Icons.Default.Dashboard),
    PROBE(Icons.Default.BugReport),
    METHODS(Icons.Default.Analytics),
    LOGS(Icons.AutoMirrored.Filled.List),
    RUNTIME_LOGS(Icons.Default.Terminal),
    STATUS(Icons.Default.Info),
    ;

    fun label(s: HealthStrings): String = when (this) {
        OVERVIEW -> s.tabOverview
        PROBE -> s.tabProbe
        METHODS -> s.tabMethods
        LOGS -> s.tabLogs
        RUNTIME_LOGS -> s.tabRuntimeLogs
        STATUS -> s.tabStatus
    }
}

/**
 * 诊断与健康监控页面：系统体检、主动接口测试、排障工具箱、概览指标、方法统计、调用日志、Provider 状态。
 */
class HealthScreen : RoutePage {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val records by AppModel.health.recordsFlow.collectAsState()
        val overall by AppModel.health.overallLevelFlow.collectAsState()
        val s = cpStrings().health

        var currentTab by remember { mutableStateOf(HealthTab.OVERVIEW) }
        val confirm = rememberConfirmState()

        var rtPaused by remember { mutableStateOf(false) }
        var rtCategory by remember { mutableStateOf<AppLog.Category?>(null) }
        var rtMinLevel by remember { mutableStateOf<AppLog.Level?>(null) }
        var rtSearchQuery by remember { mutableStateOf("") }
        var rtNewestFirst by remember { mutableStateOf(true) }
        val rtEntries = rememberRuntimeLogSnapshot(paused = rtPaused)

        CpRouteScaffold(
            title = s.screenTitle,
            onBack = { navigator.pop() },
            topBarActions = listOf(
                TopBarAction(
                    icon = { Icon(Icons.Filled.DeleteSweep, s.clearLogAction) },
                    onClick = {
                        if (currentTab == HealthTab.RUNTIME_LOGS) {
                            if (rtEntries.isNotEmpty()) {
                                confirm.request(
                                    title = s.runtimeLogsClearTitle,
                                    message = s.runtimeLogsClearMessage(rtEntries.size),
                                    confirmLabel = s.clearConfirm,
                                    onConfirm = { AppLog.clear() },
                                )
                            }
                        } else if (records.isNotEmpty()) {
                            confirm.request(
                                title = s.clearTitle,
                                message = s.clearMessage(records.size),
                                confirmLabel = s.clearConfirm,
                                onConfirm = { AppModel.health.clearRecords() },
                            )
                        }
                    },
                )
            ),
        ) { pageModifier ->
            SettingsLazyPage(
                pageModifier = pageModifier,
                header = {
                    CpConnectedChoice(
                        selectedIndex = currentTab.ordinal,
                        labels = HealthTab.entries.map { it.label(s) },
                        icons = HealthTab.entries.map { it.icon },
                        onSelect = { idx -> currentTab = HealthTab.entries[idx] },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
            ) {
                when (currentTab) {
                    HealthTab.OVERVIEW -> {
                        overviewTabContent(
                            records = records,
                            overall = overall,
                            s = s,
                            confirm = confirm,
                            onOpenRuntimeLogs = { currentTab = HealthTab.RUNTIME_LOGS },
                        )
                    }
                    HealthTab.PROBE -> {
                        probeTabContent(s)
                    }
                    HealthTab.METHODS -> {
                        methodsTabContent(records, s)
                    }
                    HealthTab.LOGS -> {
                        logsTabContent(records, s)
                    }
                    HealthTab.RUNTIME_LOGS -> {
                        runtimeLogsTabContent(
                            s = s,
                            confirm = confirm,
                            entries = rtEntries,
                            paused = rtPaused,
                            onTogglePaused = { rtPaused = !rtPaused },
                            selectedCategory = rtCategory,
                            onSelectCategory = { rtCategory = it },
                            minLevel = rtMinLevel,
                            onSelectMinLevel = { rtMinLevel = it },
                            searchQuery = rtSearchQuery,
                            onSearchQueryChange = { rtSearchQuery = it },
                            newestFirst = rtNewestFirst,
                            onToggleOrder = { rtNewestFirst = !rtNewestFirst },
                        )
                    }
                    HealthTab.STATUS -> {
                        statusTabContent(s)
                    }
                }
            }
        }

        CpConfirmHost(confirm)
    }
}

// ======================== Tab 1: 概览与自检 (Overview & Diagnostics) ========================

private fun LazyListScope.overviewTabContent(
    records: List<ApiCallRecord>,
    overall: HealthLevel,
    s: HealthStrings,
    confirm: CpConfirmState,
    onOpenRuntimeLogs: () -> Unit,
) {
    // 1. 系统主动诊断与全面体检卡片
    item(key = "overview_diagnostics") {
        SystemDiagnosticSection(s)
    }

    // 2. 排障工具箱
    item(key = "overview_toolkit") {
        Spacer(Modifier.height(8.dp))
        TroubleshootingToolkitCard(s, confirm, onOpenRuntimeLogs)
    }

    // 3. 全局调用历史统计指标
    item(key = "overview_global") {
        Spacer(Modifier.height(8.dp))
        GlobalHealthCard(records, overall, s)
    }

    // 4. 音源健康评分列表标题
    item(key = "overview_provider_title") {
        Spacer(Modifier.height(6.dp))
        Text(
            s.providerHealthSection,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }

    val allStats = HealthMonitor.getAllStats()
    val providers = AppModel.availableProviders()
    val providerMap = providers.associateBy { it.id }
    val providerIds = (allStats.keys + providers.map { it.id }).distinct()

    if (providerIds.isEmpty()) {
        item(key = "overview_no_providers") {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(s.noLoadedProviders, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        items(providerIds, key = { "overview_provider_$it" }) { providerId ->
            val provider = providerMap[providerId]
            val stats = allStats[providerId]
            ProviderHealthCard(
                provider = provider,
                providerId = providerId,
                stats = stats,
                s = s,
            )
        }
    }
}

@Composable
private fun SystemDiagnosticSection(s: HealthStrings) {
    val report by AppDiagnostics.report.collectAsState()
    val isRunning by AppDiagnostics.isRunning.collectAsState()
    val progressMessage by AppDiagnostics.progressMessage.collectAsState()
    val scope = rememberCoroutineScope()

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(containerColor = settingsRowContainer()),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        s.diagnosticTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        s.diagnosticSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.width(12.dp))

                Button(
                    onClick = {
                        scope.launch {
                            AppDiagnostics.runFullDiagnostics()
                        }
                    },
                    enabled = !isRunning,
                ) {
                    if (isRunning) {
                        CpLoadingIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(s.runningDiagnostics)
                    } else {
                        Icon(Icons.Filled.Speed, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (report != null) s.reRunDiagnostics else s.runDiagnostics)
                    }
                }
            }

            if (isRunning) {
                Spacer(Modifier.height(14.dp))
                CpWavyProgressIndeterminate(
                    modifier = Modifier.fillMaxWidth(),
                )
                progressMessage?.let { msg ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(14.dp))

            val currentReport = report
            if (currentReport == null && !isRunning) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = cpNestedSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Info,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                s.diagnosticNotRun,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                s.diagnosticNotRunHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (currentReport != null) {
                // 评分与状态指示
                val semanticColors = cpSemanticColors()
                val scoreColor = when (currentReport.overallStatus) {
                    DiagnosticStatus.OK -> semanticColors.success
                    DiagnosticStatus.WARNING -> semanticColors.warning
                    DiagnosticStatus.ERROR -> MaterialTheme.colorScheme.error
                    DiagnosticStatus.SKIPPED -> MaterialTheme.colorScheme.outline
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(scoreColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${currentReport.score}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = scoreColor,
                        )
                    }

                    Spacer(Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            when (currentReport.overallStatus) {
                                DiagnosticStatus.OK -> s.diagnosticHealthy
                                DiagnosticStatus.WARNING -> s.diagnosticWarning
                                DiagnosticStatus.ERROR -> s.diagnosticError
                                DiagnosticStatus.SKIPPED -> s.diagnosticNotRun
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = scoreColor,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            currentReport.systemSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 明细项列表
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    currentReport.items.forEach { item ->
                        DiagnosticItemCard(item, s)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticItemCard(item: DiagnosticItem, s: HealthStrings) {
    var expanded by remember { mutableStateOf(false) }

    val semanticColors = cpSemanticColors()
    val statusColor = when (item.status) {
        DiagnosticStatus.OK -> semanticColors.success
        DiagnosticStatus.WARNING -> semanticColors.warning
        DiagnosticStatus.ERROR -> MaterialTheme.colorScheme.error
        DiagnosticStatus.SKIPPED -> MaterialTheme.colorScheme.outline
    }

    val statusIcon = when (item.status) {
        DiagnosticStatus.OK -> Icons.Filled.CheckCircle
        DiagnosticStatus.WARNING -> Icons.Filled.Warning
        DiagnosticStatus.ERROR -> Icons.Filled.Error
        DiagnosticStatus.SKIPPED -> Icons.Filled.Info
    }

    OutlinedCard(
        onClick = {
            if (item.details != null || item.suggestion != null) {
                expanded = !expanded
            }
        },
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.outlinedCardColors(containerColor = cpNestedSurface()),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    statusIcon,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        item.latencyMs?.let { latency ->
                            DurationBadge(
                                durationMs = latency,
                                color = statusColor,
                            )
                        }
                    }

                    Spacer(Modifier.height(3.dp))
                    Text(
                        item.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (item.details != null || item.suggestion != null) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item.details?.let { detail ->
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = cpNestedSurface(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Text(
                                    s.diagnosticDetailsLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(2.dp))
                                SelectionContainer {
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item.suggestion?.let { sugg ->
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Text(
                                    s.diagnosticSuggestionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    sugg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TroubleshootingToolkitCard(
    s: HealthStrings,
    confirm: CpConfirmState,
    onOpenRuntimeLogs: () -> Unit,
) {
    val clipboardManager = LocalClipboardManager.current
    val navigator = LocalAppNavigator.current
    val capsStrings = cpStrings().deviceCapabilities
    val report by AppDiagnostics.report.collectAsState()

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(containerColor = settingsRowContainer()),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                s.toolkitTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 1. 复制完整诊断报告
                HealthActionButton(
                    icon = Icons.Filled.ContentCopy,
                    label = s.copyReport,
                    onClick = {
                        val currentReport = report
                        if (currentReport != null) {
                            val md = AppDiagnostics.formatDiagnosticReportMarkdown(currentReport)
                            clipboardManager.setText(AnnotatedString(md))
                            UiEvents.notify(s.copyReportDone)
                        } else {
                            UiEvents.notify(s.diagnosticNotRunHint)
                        }
                    },
                )

                // 2. 重新初始化生效音源
                HealthActionButton(
                    icon = Icons.Filled.Refresh,
                    label = s.reloadActiveProvider,
                    onClick = {
                        val ok = AppDiagnostics.reloadActiveProvider()
                        if (ok) {
                            UiEvents.notify(s.reloadProviderDone)
                        } else {
                            UiEvents.notify(s.noLoadedProviders)
                        }
                    },
                )

                // 3. 清理流缓存
                HealthActionButton(
                    icon = Icons.Filled.DeleteSweep,
                    label = s.clearStreamCacheAction,
                    onClick = {
                        confirm.request(
                            title = s.clearStreamCacheTitle,
                            message = s.clearStreamCacheMessage,
                            confirmLabel = s.clearStreamCacheAction,
                            onConfirm = {
                                val count = AppDiagnostics.clearStreamCache()
                                UiEvents.notify("${s.clearStreamCacheDone} ($count)")
                            },
                        )
                    },
                )

                // 4. 清理图片封面缓存
                HealthActionButton(
                    icon = Icons.Filled.DeleteSweep,
                    label = s.clearImageCacheAction,
                    onClick = {
                        confirm.request(
                            title = s.clearImageCacheTitle,
                            message = s.clearImageCacheMessage,
                            confirmLabel = s.clearImageCacheAction,
                            onConfirm = {
                                val ok = AppDiagnostics.clearCoverImageCache()
                                if (ok) {
                                    UiEvents.notify(s.clearImageCacheDone)
                                }
                            },
                        )
                    },
                )

                // 5. 重置播放引擎
                HealthActionButton(
                    icon = Icons.Filled.PlayArrow,
                    label = s.resetAudioEngineAction,
                    onClick = {
                        AppDiagnostics.resetAudioPlaybackGate()
                        UiEvents.notify(s.resetAudioEngineDone)
                    },
                )

                // 6. 查看运行日志（FlickEngine / USB 独占断点）
                HealthActionButton(
                    icon = Icons.Filled.Terminal,
                    label = s.openRuntimeLogsAction,
                    onClick = onOpenRuntimeLogs,
                )

                // 7. 设备能力与播放链路
                HealthActionButton(
                    icon = Icons.Filled.Memory,
                    label = capsStrings.entryTitle,
                    onClick = { navigator.push(AppRoute.DeviceCapabilities) },
                )
            }
        }
    }
}

@Composable
internal fun HealthActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
    ) {
        Icon(icon, null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun DurationBadge(
    durationMs: Long,
    color: Color,
    horizontalPadding: Dp = 6.dp,
    fontWeight: FontWeight = FontWeight.Medium,
) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = color.copy(alpha = 0.12f),
    ) {
        Text(
            "${durationMs}ms",
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = color,
            fontWeight = fontWeight,
        )
    }
}
