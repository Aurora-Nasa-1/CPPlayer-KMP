package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.PluginRepositoryStrings
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpConfirmState
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.PluginDownloadVisualState
import cp.player.app.ui.component.PluginIconWithDownloadProgress
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.isActive
import cp.player.app.ui.component.toVisualState
import cp.player.app.ui.theme.cpCardSurface
import cp.player.core.pluginrepo.PluginCatalogEntry
import cp.player.core.pluginrepo.PluginInstallPhase
import cp.player.core.pluginrepo.PluginInstallTask
import cp.player.core.pluginrepo.RepositoryPluginKind
import cp.player.core.pluginrepo.requireRepositoryHttpsUrl
import cp.player.core.provider.BackendProvider

internal fun requestPluginHubInstall(
    entry: PluginCatalogEntry,
    t: PluginRepositoryStrings,
    confirm: CpConfirmState,
    actions: PluginHubActions,
) {
    val installed = entry.installed
    val managed = entry.managed
    val local = installed != null && (managed == null || managed.version != installed.version)
    confirm.request(
        title = t.installTitle(entry.plugin.name),
        message = listOf(
            t.identity(entry.plugin.id, entry.plugin.version, entry.source.url),
            entry.plugin.changelog.takeIf { it.isNotBlank() }?.let { "${t.changelog}\n$it" }.orEmpty(),
            if (local) t.replaceLocal else "",
            if (entry.plugin.kind == RepositoryPluginKind.PROVIDER) t.providerActivationNote else t.lyricsActivationNote,
            t.trustNote,
        ).filter { it.isNotBlank() }.joinToString("\n\n"),
        confirmLabel = if (local) t.replaceLocal else if (entry.installed == null) t.install else t.update,
        destructive = false,
        onConfirm = { actions.install(entry, local) },
    )
}

// ============================================================ 状态提示

internal fun hasHubBanners(state: PluginHubUiState): Boolean =
    !state.repository.networkEnabled ||
        state.error != null ||
        state.pendingError != null ||
        state.repository.sourceErrors.isNotEmpty() ||
        state.repository.task != null ||
        state.message != null ||
        state.busy != null ||
        state.repository.refreshing ||
        state.checkingAll ||
        state.checkResult != null

@Composable
internal fun HubBanners(
    state: PluginHubUiState,
    t: PluginRepositoryStrings,
    actions: PluginHubActions,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
    ) {
        if (!state.repository.networkEnabled) {
            SettingsNote(t.offlineNote, emphasis = SettingsNoteEmphasis.WARNING)
        }
        if (state.repository.refreshing || state.checkingAll) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CpSpacing.formHorizontal, vertical = CpSpacing.listRowGap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpLoadingIndicator(Modifier.size(20.dp))
                CpText(t.refreshing, style = MaterialTheme.typography.bodySmall)
            }
        }
        state.checkResult?.let { SettingsNote(it) }
        state.error?.let {
            SettingsNote("${t.failed}: $it", emphasis = SettingsNoteEmphasis.ERROR)
        }
        state.pendingError?.let {
            SettingsNote(t.pendingFailed(it), emphasis = SettingsNoteEmphasis.ERROR)
        }
        state.repository.sourceErrors.forEach { (url, message) ->
            SettingsNote(
                t.sourceFailed(state.repository.sources.find { it.url == url }?.name ?: url, message),
                emphasis = SettingsNoteEmphasis.ERROR,
            )
        }
        state.repository.task?.let { task ->
            val matchingEntry = state.repository.entries.find {
                it.plugin.key == task.key && it.source.url == task.sourceUrl
            }
            val displayName = matchingEntry?.plugin?.name ?: task.key
            if (task.isActive()) {
                val cancellable = task.phase in setOf(PluginInstallPhase.DOWNLOADING, PluginInstallPhase.VERIFYING)
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = cpCardSurface(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CpSpacing.formHorizontal, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CpSpacing.formRowHorizontal, vertical = CpSpacing.formRowVertical),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CpSpacing.formRowGap),
                    ) {
                        PluginIconWithDownloadProgress(
                            icon = matchingEntry?.let { resolveCatalogEntryIcon(it, state) }
                                ?: state.providers.find { "provider:${it.id}" == task.key }?.icon,
                            downloadState = task.toVisualState(),
                            size = 44.dp,
                            versionHint = matchingEntry?.plugin?.version,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            CpText(
                                text = displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                            )
                            CpText(
                                text = activeTaskStatusLabel(task, t),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                        if (cancellable) {
                            TextButton(onClick = actions.cancelDownload) {
                                CpText(t.cancel, maxLines = 1)
                            }
                        }
                    }
                }
            } else {
                val label = when (task.phase) {
                    PluginInstallPhase.COMPLETE -> listOfNotNull(t.complete, task.message).joinToString("\n")
                    PluginInstallPhase.RESTART_REQUIRED -> t.pendingRestart
                    PluginInstallPhase.FAILED -> "${t.failed}: ${task.message.orEmpty()}"
                    else -> ""
                }
                if (label.isNotEmpty()) {
                    SettingsNote(
                        "$displayName\n$label",
                        emphasis = when {
                            task.phase == PluginInstallPhase.FAILED -> SettingsNoteEmphasis.ERROR
                            task.phase == PluginInstallPhase.RESTART_REQUIRED || task.message != null ->
                                SettingsNoteEmphasis.WARNING
                            else -> SettingsNoteEmphasis.INFO
                        },
                    )
                }
            }
        }
        state.message?.let { SettingsNote(it) }
        state.busy?.let { label ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CpSpacing.formHorizontal, vertical = CpSpacing.listRowGap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpLoadingIndicator(Modifier.size(20.dp))
                CpText(label, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

internal fun providerDownloadVisualState(
    state: PluginHubUiState,
    providerId: String,
): PluginDownloadVisualState {
    if (state.updatingProviderId != providerId) return PluginDownloadVisualState.Idle
    val progress = state.updatingProviderProgress
    return if (progress != null && progress > 0f) {
        PluginDownloadVisualState.Progress(progress)
    } else {
        PluginDownloadVisualState.Indeterminate
    }
}

internal fun resolveCatalogEntryIcon(
    entry: PluginCatalogEntry,
    state: PluginHubUiState,
): String? = entry.plugin.icon
    ?: if (entry.plugin.kind == RepositoryPluginKind.PROVIDER) {
        state.providers.find { it.id == entry.plugin.id }?.icon
    } else {
        null
    }

internal fun resolveInstalledProviderIcons(
    provider: BackendProvider,
    state: PluginHubUiState,
): Pair<String?, String?> {
    val localIcon = provider.icon?.trim()?.takeIf { it.isNotEmpty() }
    val catalogIcon = state.repository.entries.firstNotNullOfOrNull { entry ->
        entry.plugin.icon?.trim()?.takeIf {
            it.isNotEmpty() &&
                entry.plugin.kind == RepositoryPluginKind.PROVIDER &&
                entry.plugin.id == provider.id
        }
    }
    return if (localIcon != null) {
        localIcon to catalogIcon?.takeIf { it != localIcon }
    } else {
        catalogIcon to null
    }
}

internal fun activeTaskStatusLabel(
    task: PluginInstallTask,
    t: PluginRepositoryStrings,
): String = when (task.phase) {
    PluginInstallPhase.DOWNLOADING -> if (task.totalBytes > 0L) {
        val pct = ((task.downloadedBytes * 100L) / task.totalBytes).coerceIn(0L, 100L)
        "${t.downloading} · $pct% (${task.downloadedBytes} / ${task.totalBytes})"
    } else {
        "${t.downloading} · ${task.downloadedBytes}"
    }
    PluginInstallPhase.VERIFYING -> t.verifying
    PluginInstallPhase.INSTALLING -> t.installing
    else -> ""
}

// ============================================================ 对话框

@Composable
internal fun PluginDetailsDialog(
    entry: PluginCatalogEntry,
    t: PluginRepositoryStrings,
    icon: String?,
    downloadState: PluginDownloadVisualState,
    canCancel: Boolean,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    CpAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            PluginIconWithDownloadProgress(
                icon = icon,
                downloadState = downloadState,
                size = 56.dp,
                versionHint = entry.plugin.version,
            )
        },
        title = { CpText(entry.plugin.name, maxLines = Int.MAX_VALUE) },
        text = {
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.formSectionGap),
                ) {
                    CpText(
                        t.identity(entry.plugin.id, entry.plugin.version, entry.source.url),
                        maxLines = Int.MAX_VALUE,
                    )
                    CpText(entry.plugin.description, maxLines = Int.MAX_VALUE)
                    entry.artifact?.let {
                        CpText(t.packageInfo(it.platform, it.arch, it.runtime, it.bytes), maxLines = Int.MAX_VALUE)
                        it.sha256?.let { digest ->
                            CpText("SHA-256: $digest", style = MaterialTheme.typography.bodySmall, maxLines = Int.MAX_VALUE)
                        }
                    }
                    entry.plugin.minAppVersion?.let {
                        CpText(t.minimumAppVersion(it), maxLines = Int.MAX_VALUE)
                    }
                    if (entry.plugin.changelog.isNotBlank()) {
                        CpText("${t.changelog}\n${entry.plugin.changelog}", maxLines = Int.MAX_VALUE)
                    }
                    entry.blockReason(t)?.let { CpText(it, maxLines = Int.MAX_VALUE) }
                    CpText(t.trustNote, maxLines = Int.MAX_VALUE)
                }
            }
        },
        confirmButton = {
            if (downloadState != PluginDownloadVisualState.Idle) {
                Button(
                    onClick = { if (canCancel) onCancel() },
                    enabled = canCancel,
                ) {
                    CpText(if (canCancel) t.cancel else t.installing)
                }
            } else {
                Button(
                    onClick = onInstall,
                    enabled = enabled && (entry.installed == null || entry.updateAvailable),
                ) {
                    CpText(
                        when {
                            entry.installed == null -> t.install
                            entry.updateAvailable -> t.update
                            else -> t.close
                        },
                    )
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { CpText(t.close) } },
    )
}

@Composable
internal fun AddRepositoryDialog(
    t: PluginRepositoryStrings,
    error: String?,
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    val valid = runCatching { requireRepositoryHttpsUrl(url.trim()) }.isSuccess
    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(t.addSource) },
        text = {
            Column {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { CpText(t.sourceUrl) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = url.isNotBlank() && !valid,
                )
                if (url.isNotBlank() && !valid) CpText(t.invalidUrl, maxLines = Int.MAX_VALUE)
                error?.let { CpText(it, color = MaterialTheme.colorScheme.error, maxLines = Int.MAX_VALUE) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(url) }, enabled = valid) { CpText(t.addSource) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { CpText(t.close) } },
    )
}
