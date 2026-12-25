package cp.player.app.ui.screen

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.key
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.PluginRepositoryStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpConfirmState
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.PluginIconWithDownloadProgress
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.isActive
import cp.player.app.ui.component.visualStateFor
import cp.player.app.update.ProviderUpdateState
import cp.player.core.pluginrepo.PluginCatalogEntry
import cp.player.core.pluginrepo.PluginInstallPhase

// ============================================================ 已安装

internal fun LazyListScope.installedItems(
    state: PluginHubUiState,
    actions: PluginHubActions,
    t: PluginRepositoryStrings,
    confirm: CpConfirmState,
    onShowDetails: (PluginCatalogEntry) -> Unit,
    onOpenView: (PluginHubView) -> Unit,
) {
    if (hasHubBanners(state)) {
        item(key = "banners") { HubBanners(state, t, actions) }
    }
    if (state.providers.isEmpty() && state.lyricsSources.isEmpty()) {
        item(key = "intro") { SettingsNote(t.hubSubtitle) }
    }

    item(key = "providers") {
        SettingsSection(t.providersSection) {
            if (state.providers.isEmpty()) {
                SettingsButtonItem(
                    text = t.importProvider,
                    subtitle = t.noProvidersHint,
                    onClick = actions.importProvider,
                    index = 0,
                    total = 2,
                    icon = Icons.Filled.Add,
                )
                SettingsButtonItem(
                    text = t.discoverPlugins,
                    subtitle = t.discoverPluginsNote,
                    onClick = { onOpenView(PluginHubView.DISCOVER) },
                    index = 1,
                    total = 2,
                    icon = Icons.Filled.Search,
                )
            } else {
                val total = state.providers.size + 2
                state.providers.forEachIndexed { index, provider ->
                    key(provider.id) {
                        val (primaryIcon, fallbackIconUrl) = resolveInstalledProviderIcons(provider, state)
                        ProviderRow(
                            provider = provider,
                            index = index,
                            total = total,
                            isActive = provider.id == state.activeProviderId,
                            icon = primaryIcon,
                            fallbackIconUrl = fallbackIconUrl,
                            updateState = state.providerUpdates[provider.id],
                            hasPendingUpdate = provider.id in state.providerPendingUpdates,
                            downloadState = providerDownloadVisualState(state, provider.id),
                            onActivate = { actions.activateProvider(provider.id) },
                            onDelete = {
                                confirm.request(
                                    title = t.deleteProviderTitle,
                                    message = t.deleteProviderMessage(
                                        provider.name,
                                        provider.id,
                                        provider.id == state.activeProviderId,
                                    ),
                                    confirmLabel = t.deleteProvider,
                                    onConfirm = { actions.deleteProvider(provider.id) },
                                )
                            },
                            onExport = { dest -> actions.exportProvider(provider.id, dest) },
                            onUpdate = { actions.updateProvider(provider.id) },
                            onCheckUpdate = { actions.checkProviderUpdate(provider.id) },
                            onShowUpdateDetails = { info -> actions.showProviderUpdateDetails(provider.id, info) },
                            onConfigureUpdateSource = { actions.configureProviderUpdateSource(provider.id) },
                            onOpenSettings = provider.settingsSchema?.takeIf { it.isNotEmpty() }?.let {
                                { actions.openProviderSettings(provider.id) }
                            },
                        )
                    }
                }
                SettingsButtonItem(
                    text = t.importProvider,
                    subtitle = t.importProviderNote,
                    onClick = actions.importProvider,
                    index = state.providers.size,
                    total = total,
                    icon = Icons.Filled.Add,
                )
                SettingsSwitchItem(
                    title = t.autoCheckProvider,
                    subtitle = t.autoCheckProviderNote,
                    checked = state.providerAutoCheck,
                    onCheckedChange = actions.setProviderAutoCheck,
                    index = state.providers.size + 1,
                    total = total,
                    icon = Icons.Filled.Sync,
                )
            }
        }
    }

    item(key = "lyrics") {
        val lyricsStrings = cpStrings().lyricsPlugin
        SettingsSection(t.lyricsSection) {
            if (state.lyricsSources.isEmpty()) {
                SettingsButtonItem(
                    text = t.importLyrics,
                    subtitle = t.noLyricsHint,
                    onClick = actions.importLyrics,
                    index = 0,
                    total = 2,
                    icon = Icons.Filled.FileUpload,
                )
                SettingsButtonItem(
                    text = t.discoverPlugins,
                    subtitle = t.discoverPluginsNote,
                    onClick = { onOpenView(PluginHubView.DISCOVER) },
                    index = 1,
                    total = 2,
                    icon = Icons.Filled.Search,
                )
            } else {
                val total = state.lyricsSources.size + 1
                state.lyricsSources.forEachIndexed { index, source ->
                    SettingsSwitchItem(
                        title = sourceTitle(source, lyricsStrings),
                        subtitle = sourceSubtitle(source, lyricsStrings),
                        checked = source.enabled,
                        onCheckedChange = { actions.setLyricsEnabled(source.id, it) },
                        index = index,
                        total = total,
                        icon = Icons.Filled.Extension,
                        leadingTrailingContent = {
                            LyricsSourceRowActions(
                                source = source,
                                isFirst = index == 0,
                                isLast = index == state.lyricsSources.lastIndex,
                                t = lyricsStrings,
                                onMoveUp = { actions.moveLyrics(source.id, -1) },
                                onMoveDown = { actions.moveLyrics(source.id, +1) },
                                onDelete = {
                                    confirm.request(
                                        title = lyricsStrings.deleteConfirmTitle,
                                        message = lyricsStrings.deleteConfirmMessage(source.name),
                                        onConfirm = { actions.deleteLyrics(source.id) },
                                    )
                                },
                            )
                        },
                    )
                }
                SettingsButtonItem(
                    text = t.importLyrics,
                    subtitle = t.importLyricsNote,
                    onClick = actions.importLyrics,
                    index = state.lyricsSources.size,
                    total = total,
                    icon = Icons.Filled.FileUpload,
                )
            }
        }
    }

    item(key = "repository-plugins") {
        val represented = buildSet {
            state.providers.forEach { add("provider:${it.id}") }
            state.lyricsSources.forEach { add("lyrics:${it.id}") }
        }
        val remaining = state.repository.installedPlugins.filterNot { it.key in represented }
        if (remaining.isNotEmpty()) {
            SettingsSection(t.repositoryPluginsSection) {
                val total = remaining.size + 1
                remaining.forEachIndexed { index, plugin ->
                    val record = state.repository.managedInstalls.find { it.key == plugin.key }
                    val entry = state.repository.entries.find {
                        it.plugin.key == plugin.key && it.source.url == record?.sourceUrl
                    }
                    SettingsClickItem(
                        title = plugin.name,
                        subtitle = listOf(
                            "${plugin.key} · v${plugin.version}",
                            when {
                                record?.pendingRestart == true -> t.pendingRestartShort
                                plugin.bundled -> t.bundled
                                record != null -> record.sourceUrl
                                else -> t.local
                            },
                        ).joinToString("\n"),
                        leadingContent = {
                            PluginIconWithDownloadProgress(
                                icon = entry?.let { resolveCatalogEntryIcon(it, state) }
                                    ?: state.providers.find { "provider:${it.id}" == plugin.key }?.icon,
                                downloadState = state.repository.task.visualStateFor(plugin.key),
                                size = 44.dp,
                                versionHint = plugin.version,
                            )
                        },
                        index = index,
                        total = total,
                        showChevron = entry != null,
                        onClick = entry?.let { target -> { onShowDetails(target) } },
                    )
                }
                SettingsButtonItem(
                    text = t.discoverPlugins,
                    subtitle = t.discoverPluginsNote,
                    onClick = { onOpenView(PluginHubView.DISCOVER) },
                    index = remaining.size,
                    total = total,
                    icon = Icons.Filled.Search,
                )
            }
        }
    }
}

// ============================================================ 发现

internal fun LazyListScope.discoverItems(
    state: PluginHubUiState,
    actions: PluginHubActions,
    t: PluginRepositoryStrings,
    query: String,
    kind: Int,
    confirm: CpConfirmState,
    onShowDetails: (PluginCatalogEntry) -> Unit,
    onOpenView: (PluginHubView) -> Unit,
    installBusy: Boolean,
) {
    if (!state.repository.networkEnabled) {
        item {
            SettingsButtonItem(
                text = t.network,
                subtitle = t.offlineNote,
                onClick = { onOpenView(PluginHubView.REPOSITORIES) },
                index = 0,
                total = 1,
                icon = Icons.Filled.Dns,
            )
        }
    }
    if (state.repository.sources.none { it.enabled }) {
        item {
            SettingsButtonItem(
                text = t.repositories,
                subtitle = t.noSourcesHint,
                onClick = { onOpenView(PluginHubView.REPOSITORIES) },
                index = 0,
                total = 1,
                icon = Icons.Filled.Add,
            )
        }
    }

    // 放在联网/仓库引导之后：断网时先给可执行的入口，再解释当前状态。
    if (hasHubBanners(state)) item { HubBanners(state, t, actions) }

    val entries = filterRepositoryEntries(state.repository, PluginRepositoryTab.BROWSE, query, kind)
    if (entries.isEmpty()) {
        item {
            ContentState(
                title = if (query.isNotBlank() || kind != 0) t.noMatches else t.emptyCatalog,
                message = if (query.isNotBlank() || kind != 0) null else t.discoverHint,
                actionLabel = t.refresh,
                onAction = actions.refreshRepository,
            )
        }
    } else {
        itemsIndexed(entries, key = { _, entry -> "${entry.source.url}:${entry.plugin.key}" }) { index, entry ->
            val blocked = entry.blockReason(t)
            val activeTask = state.repository.task?.takeIf {
                it.key == entry.plugin.key && it.sourceUrl == entry.source.url && it.isActive()
            }
            val downloadState = state.repository.task.visualStateFor(entry.plugin.key, entry.source.url)
            SettingsClickItem(
                title = entry.plugin.name,
                subtitle = buildString {
                    append("v${entry.plugin.version}")
                    if (entry.updateAvailable) append(" · ${t.updateAvailable}")
                    listOf(entry.plugin.author, entry.source.name)
                        .filter { it.isNotBlank() }
                        .forEach { append(" · ").append(it) }
                    activeTask?.let { append("\n").append(activeTaskStatusLabel(it, t)) }
                    // 行副标题最多 4 行（见 SettingsKit.RowSubtitle）：拦截原因必须排在
                    // 简介**前面**，否则长简介会把它挤出可视区 —— 用户只看到「安装」是灰的，
                    // 却看不到为什么。完整简介在详情弹窗里仍可读。
                    blocked?.let { append("\n").append(it) }
                    if (entry.plugin.description.isNotBlank()) {
                        append("\n").append(entry.plugin.description)
                    }
                },
                leadingContent = {
                    PluginIconWithDownloadProgress(
                        icon = resolveCatalogEntryIcon(entry, state),
                        downloadState = downloadState,
                        size = 44.dp,
                        versionHint = entry.plugin.version,
                    )
                },
                index = index,
                total = entries.size,
                mergeSemantics = false,
                onClick = { onShowDetails(entry) },
                trailingContent = {
                    if (activeTask != null) {
                        val cancellable = activeTask.phase in setOf(
                            PluginInstallPhase.DOWNLOADING,
                            PluginInstallPhase.VERIFYING,
                        )
                        TextButton(
                            onClick = { if (cancellable) actions.cancelDownload() },
                            enabled = cancellable,
                        ) {
                            CpText(
                                if (cancellable) t.cancel else t.installing,
                                maxLines = 1,
                            )
                        }
                    } else {
                        TextButton(
                            onClick = { requestPluginHubInstall(entry, t, confirm, actions) },
                            enabled = blocked == null && state.repository.networkEnabled && !installBusy,
                        ) {
                            CpText(
                                when {
                                    entry.installed == null -> t.install
                                    entry.updateAvailable -> t.update
                                    else -> t.installed
                                },
                                maxLines = 1,
                            )
                        }
                    }
                },
            )
        }
    }
}

// ============================================================ 更新

internal fun LazyListScope.updatesItems(
    state: PluginHubUiState,
    actions: PluginHubActions,
    t: PluginRepositoryStrings,
    confirm: CpConfirmState,
    onShowDetails: (PluginCatalogEntry) -> Unit,
    installBusy: Boolean,
) {
    if (hasHubBanners(state)) item { HubBanners(state, t, actions) }
    item { SettingsNote(t.updatesHint) }

    val pluginUpdates = state.repository.entries.filter { it.updateAvailable }
    val providerUpdates = state.providers.mapNotNull { provider ->
        when (val update = state.providerUpdates[provider.id]) {
            is ProviderUpdateState.UpdateAvailable -> Triple(provider, update.info, false)
            is ProviderUpdateState.UpdateRequired -> Triple(provider, update.info, true)
            else -> null
        }
    }

    if (pluginUpdates.isEmpty() && providerUpdates.isEmpty()) {
        item {
            ContentState(
                title = if (state.checkingAll || state.repository.refreshing) t.refreshing else t.noUpdates,
                message = t.noUpdatesHint,
                actionLabel = t.checkAllUpdates,
                onAction = actions.checkAllUpdates,
            )
        }
        return
    }

    if (pluginUpdates.isNotEmpty()) {
        item { SettingsSection(t.updateSectionPlugins) {} }
        itemsIndexed(pluginUpdates, key = { _, entry -> "update:${entry.source.url}:${entry.plugin.key}" }) { index, entry ->
            val blocked = entry.blockReason(t)
            val activeTask = state.repository.task?.takeIf {
                it.key == entry.plugin.key && it.sourceUrl == entry.source.url && it.isActive()
            }
            val downloadState = state.repository.task.visualStateFor(entry.plugin.key, entry.source.url)
            SettingsClickItem(
                title = entry.plugin.name,
                subtitle = buildString {
                    append(t.updateFromTo(entry.installed?.version ?: t.local, entry.plugin.version))
                    listOf(entry.plugin.author, entry.source.name)
                        .filter { it.isNotBlank() }
                        .forEach { append(" · ").append(it) }
                    activeTask?.let { append("\n").append(activeTaskStatusLabel(it, t)) }
                    blocked?.let { append("\n").append(it) }
                },
                leadingContent = {
                    PluginIconWithDownloadProgress(
                        icon = resolveCatalogEntryIcon(entry, state),
                        downloadState = downloadState,
                        size = 44.dp,
                        fallbackIcon = Icons.Filled.Download,
                        versionHint = entry.plugin.version,
                    )
                },
                index = index,
                total = pluginUpdates.size,
                mergeSemantics = false,
                onClick = { onShowDetails(entry) },
                trailingContent = {
                    if (activeTask != null) {
                        val cancellable = activeTask.phase in setOf(
                            PluginInstallPhase.DOWNLOADING,
                            PluginInstallPhase.VERIFYING,
                        )
                        TextButton(
                            onClick = { if (cancellable) actions.cancelDownload() },
                            enabled = cancellable,
                        ) {
                            CpText(if (cancellable) t.cancel else t.installing, maxLines = 1)
                        }
                    } else {
                        TextButton(
                            onClick = { requestPluginHubInstall(entry, t, confirm, actions) },
                            enabled = blocked == null && state.repository.networkEnabled && !installBusy,
                        ) {
                            CpText(t.update, maxLines = 1)
                        }
                    }
                },
            )
        }
    }

    if (providerUpdates.isNotEmpty()) {
        item { SettingsSection(t.updateSectionProviders) {} }
        item { SettingsNote(t.updateSectionProvidersHint) }
        itemsIndexed(providerUpdates, key = { _, item -> "provider-update:${item.first.id}" }) { index, item ->
            val (provider, info, critical) = item
            SettingsClickItem(
                title = provider.name,
                subtitle = buildString {
                    append(t.providerUpdateSummary(provider.name, provider.version, info.version))
                    if (critical) {
                        append("\n")
                        append(t.providerUpdateUnusable(info.minUsableVersion.orEmpty()))
                    }
                },
                leadingContent = {
                    val (primaryIcon, fallbackIconUrl) = resolveInstalledProviderIcons(provider, state)
                    PluginIconWithDownloadProgress(
                        icon = primaryIcon,
                        fallbackIconUrl = fallbackIconUrl,
                        downloadState = providerDownloadVisualState(state, provider.id),
                        size = 44.dp,
                        fallbackIcon = if (critical) Icons.Filled.Warning else Icons.Filled.Download,
                        versionHint = provider.version,
                    )
                },
                index = index,
                total = providerUpdates.size,
                mergeSemantics = false,
                onClick = { actions.showProviderUpdateDetails(provider.id, info) },
                trailingContent = {
                    TextButton(onClick = { actions.showProviderUpdateDetails(provider.id, info) }) {
                        CpText(t.update, maxLines = 1)
                    }
                },
            )
        }
    }

    item {
        SettingsButtonItem(
            text = t.checkAllUpdates,
            subtitle = if (state.checkingAll || state.repository.refreshing) t.refreshing else null,
            onClick = actions.checkAllUpdates,
            index = 0,
            total = 1,
            icon = Icons.Filled.Refresh,
            enabled = !state.checkingAll && !state.repository.refreshing,
        )
    }
}

// ============================================================ 仓库

internal fun LazyListScope.repositoryItems(
    state: PluginHubUiState,
    actions: PluginHubActions,
    t: PluginRepositoryStrings,
    confirm: CpConfirmState,
    onAddSource: () -> Unit,
) {
    val repository = state.repository
    if (hasHubBanners(state)) item { HubBanners(state, t, actions) }
    item { SettingsNote(t.repositoriesHint) }

    item {
        SettingsSection(t.repositories) {
            SettingsSwitchItem(
                title = t.network,
                subtitle = t.networkNote,
                checked = repository.networkEnabled,
                onCheckedChange = actions.allowNetwork,
                index = 0,
                total = 2,
            )
            SettingsSwitchItem(
                title = t.autoCheck,
                subtitle = t.autoCheckNote,
                checked = repository.autoCheck,
                onCheckedChange = actions.autoCheckRepository,
                index = 1,
                total = 2,
                enabled = repository.networkEnabled,
            )
        }
    }
    item { SettingsNote(t.trustNote) }

    if (repository.sources.isEmpty()) {
        item {
            SettingsButtonItem(
                text = t.addSource,
                subtitle = t.noSourcesHint,
                onClick = onAddSource,
                index = 0,
                total = 1,
                icon = Icons.Filled.Add,
            )
        }
    } else {
        val total = repository.sources.size + 1
        itemsIndexed(repository.sources, key = { _, source -> source.url }) { index, source ->
            SettingsSwitchItem(
                title = source.name,
                subtitle = source.url,
                checked = source.enabled,
                onCheckedChange = { actions.enableSource(source.url, it) },
                index = index,
                total = total,
                leadingTrailingContent = {
                    IconButton(
                        onClick = {
                            confirm.request(
                                title = t.removeSource,
                                message = t.removeSourceMessage(source.url),
                                destructive = false,
                                onConfirm = { actions.removeSource(source.url) },
                            )
                        },
                    ) {
                        Icon(Icons.Filled.DeleteOutline, "${t.removeSource} ${source.name}")
                    }
                },
            )
        }
        item {
            SettingsButtonItem(
                text = t.addSource,
                subtitle = t.sourceUrl,
                onClick = onAddSource,
                index = repository.sources.size,
                total = total,
                icon = Icons.Filled.Add,
            )
        }
    }
}
