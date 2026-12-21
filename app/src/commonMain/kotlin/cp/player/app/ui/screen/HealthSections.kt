package cp.player.app.ui.screen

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ApiCallRecord
import cp.player.app.AppModel
import cp.player.app.HealthLevel
import cp.player.app.i18n.HealthStrings
import cp.player.app.platform.openUrl
import cp.player.app.ui.component.CpLinearProgress
import cp.player.app.ui.component.settingsRowContainer
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSemanticColors
import cp.player.app.ui.util.UiEvents
import cp.player.app.version.AppVersion
import cp.player.core.BackendResult
import cp.player.core.monitor.HealthMonitor
import cp.player.core.provider.BackendProvider
import cp.player.core.provider.formatProviderRevisionMismatchHint
import cp.player.core.provider.hasContractRevisionMismatch
import cp.player.core.provider.typed.ProviderDiagnosticsCache
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf
import kotlinx.coroutines.launch

// ======================== 全局概览与音源健康卡片 (Overview & Provider Cards) ========================

// internal：离屏渲染预览测试（desktopTest）直接组合这几张卡片核对「不截断」。
private data class GlobalHealthSummary(
    val totalSuccess: Int,
    val totalUnsupported: Int,
    val avgResponse: Long,
)

@Composable
internal fun GlobalHealthCard(records: List<ApiCallRecord>, overall: HealthLevel, s: HealthStrings) {
    val totalCalls = records.size
    val summary = remember(records) {
        var totalSuccess = 0
        var totalUnsupported = 0
        var totalDuration = 0L
        records.forEach { record ->
            if (record.success) totalSuccess++
            if (record.level == HealthLevel.WARNING) totalUnsupported++
            totalDuration += record.durationMs
        }
        GlobalHealthSummary(
            totalSuccess = totalSuccess,
            totalUnsupported = totalUnsupported,
            avgResponse = if (totalCalls > 0) totalDuration / totalCalls else 0L,
        )
    }
    val totalSuccess = summary.totalSuccess
    val totalFail = totalCalls - totalSuccess
    val totalUnsupported = summary.totalUnsupported
    val globalSuccessRate = if (totalCalls > 0) totalSuccess * 100f / totalCalls else 100f
    val avgResponse = summary.avgResponse

    val semanticColors = cpSemanticColors()
    val accentColor = when (overall) {
        HealthLevel.OK -> semanticColors.success
        HealthLevel.WARNING -> semanticColors.warning
        HealthLevel.ERROR -> MaterialTheme.colorScheme.error
    }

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
                    Text(s.systemStatus, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        s.callsSummary(totalCalls, avgResponse),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))

                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${globalSuccessRate.toInt()}%",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                        )
                        Text(
                            when (overall) {
                                HealthLevel.OK -> s.levelOk
                                HealthLevel.WARNING -> s.levelWarning
                                HealthLevel.ERROR -> s.levelError
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                GlobalMetricChip(s.success, "$totalSuccess", semanticColors.success, Icons.Default.CheckCircle)
                GlobalMetricChip(s.failure, "$totalFail", MaterialTheme.colorScheme.error, Icons.Default.Error)
                GlobalMetricChip(s.unsupported, "$totalUnsupported", semanticColors.warning, Icons.Default.Warning)
            }
        }
    }
}

@Composable
private fun GlobalMetricChip(label: String, value: String, color: Color, icon: ImageVector) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = color.copy(alpha = 0.12f),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = color)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ProviderHealthCard(
    provider: BackendProvider?,
    providerId: String,
    stats: HealthMonitor.ProviderHealthStats?,
    s: HealthStrings,
) {
    val active = AppModel.activeProvider()?.id == providerId
    val score = stats?.healthScore ?: (if (provider?.loadError == null) 1f else 0f)

    val semanticColors = cpSemanticColors()
    val scoreColor = when {
        provider?.loadError != null -> MaterialTheme.colorScheme.error
        score >= 0.8f -> semanticColors.success
        score >= 0.5f -> semanticColors.warning
        else -> MaterialTheme.colorScheme.error
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.outlinedCardColors(containerColor = settingsRowContainer()),
        border = CardDefaults.outlinedCardBorder().copy(
            width = if (active) 1.5.dp else 1.dp,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(scoreColor),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                provider?.name ?: providerId,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (active) {
                                Spacer(Modifier.width(6.dp))
                                ActiveProviderBadge(s.activeNow)
                            }
                        }
                        Text(
                            s.providerMeta(
                                id = providerId,
                                type = provider?.type?.name ?: "UNKNOWN",
                                version = provider?.version ?: "v1.0",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = scoreColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        s.score((score * 100).toInt()),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = scoreColor,
                    )
                }
            }

            // 加载错误报警
            provider?.loadError?.let { err ->
                Spacer(Modifier.height(10.dp))
                ProviderErrorBanner(
                    message = s.loadError(err),
                    icon = Icons.Filled.Error,
                    iconSize = 18.dp,
                    iconSpacing = 8.dp,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(10.dp),
                )
            }

            if (provider != null && provider.hasContractRevisionMismatch()) {
                Spacer(Modifier.height(10.dp))
                ProviderErrorBanner(
                    message = formatProviderRevisionMismatchHint(provider),
                    icon = Icons.Filled.Warning,
                    iconSize = 18.dp,
                    iconSpacing = 8.dp,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(10.dp),
                )
            }

            if (stats == null || stats.totalCalls == 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    s.noCalls,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(12.dp))
                val successRate = stats.successCount.toFloat() / stats.totalCalls
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s.successRate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${(successRate * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = scoreColor)
                    }
                    Spacer(Modifier.height(4.dp))
                    CpLinearProgress(
                        progress = successRate,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.extraSmall),
                        color = scoreColor,
                        trackColor = scoreColor.copy(alpha = 0.15f),
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MiniMetric(s.metricCalls, "${stats.totalCalls}")
                    MiniMetric(s.success, "${stats.successCount}", semanticColors.success)
                    MiniMetric(s.failure, "${stats.failCount}", if (stats.failCount > 0) MaterialTheme.colorScheme.error else Color.Unspecified)
                    MiniMetric(s.metricWarning, "${stats.warningCount}", if (stats.warningCount > 0) semanticColors.warning else Color.Unspecified)
                    MiniMetric(s.metricAverage, "${stats.avgResponseMs}ms")
                    MiniMetric("P95", "${stats.p95ResponseMs}ms")
                }

                stats.lastError?.let { lastErr ->
                    Spacer(Modifier.height(8.dp))
                    ProviderErrorBanner(
                        message = s.recentError(lastErr),
                        icon = Icons.Filled.ErrorOutline,
                        iconSize = 14.dp,
                        iconSpacing = 6.dp,
                        shape = MaterialTheme.shapes.extraSmall,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }

            // 底层诊断信息 (PID / 端口 / 进程状态)
            val diag = provider?.getDiagnostics() ?: emptyMap()
            if (diag.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                ProviderDiagnosticsKeyValueCard(
                    title = s.diagnostics,
                    diagnostics = diag,
                    contentPadding = 8.dp,
                    headerBottomSpacer = 4.dp,
                )
            }

            provider?.let {
                Spacer(Modifier.height(10.dp))
                ProviderDiagnosticActions(it, providerId, stats, s)
                ProviderIssueList(providerId, s)
            }
        }
    }
}

@Composable
private fun ProviderIssueList(providerId: String, s: HealthStrings) {
    val issues = ProviderDiagnosticsCache.latest(providerId)?.issues.orEmpty()
    if (issues.isEmpty()) return
    Surface(
        shape = MaterialTheme.shapes.small,
        color = cpNestedSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                s.providerIssues,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            issues.forEach { issue ->
                Column {
                    Text(
                        "${issue.severity}: ${issue.userMessage ?: issue.message}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (issue.affectedCapabilities.isNotEmpty()) {
                        Text(
                            "${s.affectedCapabilities}: ${issue.affectedCapabilities.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderDiagnosticActions(
    provider: BackendProvider,
    providerId: String,
    stats: HealthMonitor.ProviderHealthStats?,
    s: HealthStrings,
) {
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    val canSelfCheck = AppModel.activeProvider()?.id == providerId

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HealthActionButton(
                icon = Icons.Filled.ContentCopy,
                label = s.copyReport,
                onClick = {
                    clipboardManager.setText(AnnotatedString(buildProviderDiagnosticReport(provider, providerId, stats)))
                    UiEvents.notify(s.copyReportDone)
                },
            )
            if (canSelfCheck) {
                HealthActionButton(
                    icon = Icons.Filled.Speed,
                    label = if (running) s.runningDiagnostics else s.runDiagnostics,
                    enabled = !running,
                    onClick = {
                        scope.launch {
                            running = true
                            resultText = try {
                                when (val result = AppModel.musicRepository.providerDiagnostics(probeUpstream = true)) {
                                    is BackendResult.Success -> result.data.summary?.takeIf { it.isNotBlank() }
                                        ?: "provider.diagnose: ${result.data.status}"
                                    is BackendResult.Unsupported -> result.message
                                    is BackendResult.Error -> result.userMessage ?: result.message
                                }
                            } finally {
                                running = false
                            }
                            resultText?.let(UiEvents::notify)
                        }
                    },
                )
            }
            provider.supportUrl?.let { url ->
                HealthActionButton(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = s.openProviderSupport,
                    onClick = { openUrl(url) },
                )
            }
        }
        resultText?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Human-readable, credential-free snapshot for a provider bug report.
 *
 * Error text has already passed through [cp.player.core.provider.typed.ProviderHost]
 * redaction; settings/credentials are deliberately never included.
 */
private fun buildProviderDiagnosticReport(
    provider: BackendProvider,
    providerId: String,
    stats: HealthMonitor.ProviderHealthStats?,
): String {
    fun stamp(epochMs: Long): String = runCatching {
        val t = localDateTimeOf(epochMs)
        buildString {
            append(t.year.toString().padStart(4, '0')); append('-')
            append(t.month.toString().padStart(2, '0')); append('-')
            append(t.day.toString().padStart(2, '0')); append(' ')
            append(t.hour.toString().padStart(2, '0')); append(':')
            append(t.minute.toString().padStart(2, '0')); append(':')
            append(t.second.toString().padStart(2, '0'))
        }
    }.getOrDefault(epochMs.toString())

    return buildString {
        appendLine("CPPlayer provider diagnostic report")
        appendLine("generatedAt=${stamp(currentTimeMillis())}")
        appendLine("app=${AppVersion.fullVersion}")
        appendLine("provider=$providerId name=${provider.name} version=${provider.version} type=${provider.type.name}")
        appendLine("contract=${provider.contract ?: "-"} apiVersion=${provider.apiVersion}")
        provider.supportUrl?.let { appendLine("supportUrl=$it") }
        provider.loadError?.let { appendLine("loadError=$it") }
        stats?.let {
            appendLine(
                "health=score=${(it.healthScore * 100).toInt()} calls=${it.totalCalls} " +
                    "success=${it.successCount} fail=${it.failCount} warning=${it.warningCount} " +
                    "avgMs=${it.avgResponseMs} p95Ms=${it.p95ResponseMs}",
            )
        }
        val diagnostics = provider.getDiagnostics()
        if (diagnostics.isNotEmpty()) {
            appendLine("diagnostics:")
            // `toSortedMap()` 是 JVM 专有 API（commonMain 里 wasm/JS 编不过），
            // 这里按 key 排序等价，且各平台都可用。
            diagnostics.entries.sortedBy { it.key }.forEach { (key, value) -> appendLine("  $key=$value") }
        }
        val failures = HealthMonitor.getRecentRecords(limit = 20, providerId = providerId, onlyFailures = true)
        if (failures.isNotEmpty()) {
            appendLine("recentFailures:")
            failures.forEach { record ->
                appendLine(
                    "  ${stamp(record.timestamp)} ${record.operation} level=${record.level} " +
                        "category=${record.category ?: "-"} reason=${record.reason ?: "-"} " +
                        "upstream=${record.upstreamCode ?: "-"} message=${record.errorMessage.orEmpty()}",
                )
            }
        }
    }
}

@Composable
private fun MiniMetric(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (valueColor != Color.Unspecified) valueColor else MaterialTheme.colorScheme.onSurface,
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ======================== Tab 5: Provider 状态 (Provider Status) ========================

internal fun LazyListScope.statusTabContent(
    s: HealthStrings,
) {
    val providers = AppModel.availableProviders()
    val activeProvider = AppModel.activeProvider()

    item(key = "status_title") {
        Text(s.providerListSection, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
    }

    if (providers.isEmpty()) {
        item(key = "status_empty") {
            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                Text(s.noRegisteredProviders, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        items(providers, key = { "prov_status_${it.id}" }) { provider ->
            val isActive = provider.id == activeProvider?.id
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.outlinedCardColors(containerColor = settingsRowContainer()),
                border = CardDefaults.outlinedCardBorder().copy(width = if (isActive) 1.5.dp else 1.dp),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Text(
                                provider.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            if (isActive) {
                                Spacer(Modifier.width(8.dp))
                                ActiveProviderBadge(s.activeNow)
                            }
                        }

                        if (!isActive) {
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { AppModel.switchOrReport(provider) },
                            ) {
                                Text(s.switchToProvider, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("ID: ${provider.id}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        s.providerTypeVersion(provider.type.name, provider.version, provider.apiVersion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    provider.apiVersionTag?.let { tag ->
                        Text(s.apiGeneration(tag), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    provider.loadError?.let { err ->
                        Spacer(Modifier.height(8.dp))
                        ProviderErrorBanner(
                            message = s.startupFailed(err),
                            icon = Icons.Filled.Error,
                            iconSize = 16.dp,
                            iconSpacing = 6.dp,
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(8.dp),
                        )
                    }

                    if (provider.hasContractRevisionMismatch()) {
                        Spacer(Modifier.height(8.dp))
                        ProviderErrorBanner(
                            message = formatProviderRevisionMismatchHint(provider),
                            icon = Icons.Filled.Warning,
                            iconSize = 16.dp,
                            iconSpacing = 6.dp,
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(8.dp),
                        )
                    }

                    val diag = provider.getDiagnostics()
                    if (diag.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        ProviderDiagnosticsKeyValueCard(
                            title = s.runtimeDiagnostics,
                            diagnostics = diag,
                            contentPadding = 10.dp,
                            itemSpacing = 2.dp,
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    ProviderDiagnosticActions(provider, provider.id, HealthMonitor.getStats(provider.id, provider.name), s)
                    ProviderIssueList(provider.id, s)
                }
            }
        }
    }
}

@Composable
private fun ActiveProviderBadge(label: String) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun ProviderErrorBanner(
    message: String,
    icon: ImageVector,
    iconSize: Dp,
    iconSpacing: Dp,
    shape: Shape,
    contentPadding: PaddingValues,
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(iconSize),
            )
            Spacer(Modifier.width(iconSpacing))
            Text(
                message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun ProviderDiagnosticsKeyValueCard(
    title: String,
    diagnostics: Map<String, String>,
    contentPadding: Dp,
    headerBottomSpacer: Dp = 0.dp,
    itemSpacing: Dp = 0.dp,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = cpNestedSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (headerBottomSpacer > 0.dp) {
                Spacer(Modifier.height(headerBottomSpacer))
            }
            diagnostics.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        k,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        v,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}
