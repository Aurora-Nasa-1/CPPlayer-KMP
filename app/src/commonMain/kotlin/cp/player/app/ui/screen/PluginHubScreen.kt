package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.rememberZipPicker
import cp.player.app.platform.sendPlatformToast
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.component.ProviderUpdateDetailsDialog
import cp.player.app.ui.component.ProviderUpdateSourceDialog
import cp.player.app.ui.component.SettingsLazyPage
import cp.player.app.ui.component.SettingsSearchBar
import cp.player.app.ui.component.isActive
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.visualStateFor
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.update.ProviderUpdateInfo
import cp.player.app.update.ProviderUpdateState
import cp.player.core.lyrics.LyricsSourceEntry
import cp.player.core.lyrics.LyricsSourceRegistry
import cp.player.core.pluginrepo.PluginCatalogEntry
import cp.player.core.pluginrepo.PluginInstallPhase
import cp.player.core.pluginrepo.PluginRepositoryState
import cp.player.core.provider.BackendProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 合并后的插件中心。
 *
 * 已安装首屏直接列出音源、歌词来源和仓库插件；发现 / 更新 / 仓库是同一页的三个视图，
 * 用 M3 Expressive 连通切换器切换，不再保留 `TabRow`。列表统一走 [SettingsLazyPage]
 * 与 [SettingsSection]，行距 2dp，与设置页其余页面保持一致。
 */
class PluginHubScreen(
    private val initialView: PluginHubView = PluginHubView.INSTALLED,
) : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val scope = rememberCoroutineScope()
        val repoModel = pageModel { PluginRepositoryScreenModel() }
        val providerModel = pageModel { ProviderManagementModel() }
        val p = cpStrings().providerManagement
        val t = cpStrings().pluginRepository

        val repoState by repoModel.repository.state.collectAsState()
        val repoError by repoModel.error.collectAsState()
        val providers by providerModel.providers.collectAsState()
        val active by providerModel.active.collectAsState()
        val busy by providerModel.busy.collectAsState()
        val message by providerModel.message.collectAsState()
        val updateStates by providerModel.updateStates.collectAsState()
        val providerAutoCheck by providerModel.autoCheckEnabled.collectAsState()
        val updatingProviderId by providerModel.updatingProviderId.collectAsState()
        val updatingProviderProgress by providerModel.updatingProgress.collectAsState()
        var checkingAll by remember { mutableStateOf(false) }
        var checkResult by remember { mutableStateOf<String?>(null) }

        val lyricsRegistry: LyricsSourceRegistry = AppModel.lyricsSources
        var lyricsSources by remember { mutableStateOf<List<LyricsSourceEntry>>(emptyList()) }
        val refreshLyrics: suspend () -> Unit = {
            lyricsSources = runCatching { lyricsRegistry.allSources() }.getOrDefault(emptyList())
        }

        fun startCheckAllUpdates(
            checkCatalog: Boolean = repoModel.repository.state.value.networkEnabled,
            checkProviders: Boolean = true,
        ) {
            if (checkingAll) return
            checkResult = null
            checkingAll = true
            scope.launch {
                try {
                    if (checkCatalog) {
                        try {
                            repoModel.error.value = null
                            repoModel.repository.refresh()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            repoModel.reportError(failure)
                        }
                        // tryLock 失败时 refresh() 会立刻返回；等前一次刷新真正结束，
                        // 否则会把旧目录当成这次检查的结果。
                        repoModel.repository.state.first { !it.refreshing }
                    }
                    if (checkProviders) {
                        providerModel.checkAllUpdatesNow(p, silent = true)
                    }
                    val repoUpdates = if (checkCatalog) {
                        repoModel.repository.state.value.entries.count { it.updateAvailable }
                    } else {
                        0
                    }
                    val providerUpdates = if (checkProviders) {
                        providerModel.updateStates.value.values.count {
                            it is ProviderUpdateState.UpdateAvailable ||
                                it is ProviderUpdateState.UpdateRequired
                        }
                    } else {
                        0
                    }
                    val failures = (if (checkCatalog) repoModel.repository.state.value.sourceErrors.size else 0) +
                        if (checkProviders) {
                            providerModel.updateStates.value.values.count { it is ProviderUpdateState.Error }
                        } else {
                            0
                        }
                    val catalogNetworkEnabled = repoModel.repository.state.value.networkEnabled
                    checkResult = when {
                        !checkCatalog && checkProviders && !catalogNetworkEnabled ->
                            t.checkAllCatalogSkipped(providerUpdates)
                        repoUpdates + providerUpdates == 0 && failures == 0 -> t.checkAllUpToDate
                        else -> t.checkAllResult(repoUpdates + providerUpdates, failures)
                    }
                } finally {
                    checkingAll = false
                }
            }
        }

        LaunchedEffect(repoModel) {
            refreshLyrics()
            try {
                repoModel.error.value = null
                repoModel.repository.load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                repoModel.reportError(failure)
            }
            val currentRepo = repoModel.repository.state.value
            val shouldCheckCatalog = currentRepo.networkEnabled &&
                currentRepo.autoCheck &&
                currentRepo.sources.any { it.enabled }
            val shouldCheckProviders = providerModel.isAutoCheckEnabled()
            if (shouldCheckCatalog || shouldCheckProviders) {
                startCheckAllUpdates(
                    checkCatalog = shouldCheckCatalog,
                    checkProviders = shouldCheckProviders,
                )
            }
        }
        LaunchedEffect(repoState.installedPlugins, repoState.task?.phase) {
            refreshLyrics()
        }

        var updateTarget by remember { mutableStateOf<BackendProvider?>(null) }
        var updateDetailTarget by remember { mutableStateOf<Pair<BackendProvider, ProviderUpdateInfo>?>(null) }
        var configSourceTarget by remember { mutableStateOf<BackendProvider?>(null) }
        val shownCriticalUpdates = remember { mutableSetOf<String>() }

        LaunchedEffect(updateStates, providers) {
            if (updateDetailTarget != null || configSourceTarget != null) return@LaunchedEffect
            val target = providers.firstNotNullOfOrNull { provider ->
                (updateStates[provider.id] as? ProviderUpdateState.UpdateRequired)
                    ?.let { provider to it.info }
            } ?: return@LaunchedEffect
            val key = "${target.first.id}@${target.second.version}"
            if (shownCriticalUpdates.add(key)) {
                updateDetailTarget = target
            }
        }

        val pickProviderZip = rememberZipPicker(onPicked = { zipPath ->
            val target = updateTarget
            updateTarget = null
            if (zipPath == null) return@rememberZipPicker
            if (target == null) {
                providerModel.importModule(zipPath, p)
            } else {
                providerModel.updateModule(target, zipPath, p)
            }
        })

        val lyricsStrings = cpStrings().lyricsPlugin
        val pickLyricsZip = rememberZipPicker(onPicked = { zipPath ->
            if (zipPath != null) {
                scope.launch {
                    val msg = runCatching { AppModel.backend.lyricsPlugins.importPluginZip(zipPath) }
                        .fold(
                            onSuccess = { ids ->
                                ids.forEach { AppModel.backend.pluginRepositories.forgetInstall("lyrics:$it") }
                                lyricsRegistry.reload()
                                if (ids.isEmpty()) lyricsStrings.importFailed else lyricsStrings.importSuccessCount(ids.size)
                            },
                            onFailure = { lyricsStrings.importFailed },
                        )
                    sendPlatformToast(msg)
                    refreshLyrics()
                }
            }
        })

        fun moveLyrics(id: String, delta: Int) {
            val ids = lyricsSources.map { it.id }.toMutableList()
            val from = ids.indexOf(id)
            val to = from + delta
            if (from < 0 || to !in ids.indices) return
            ids[from] = ids[to].also { ids[to] = ids[from] }
            scope.launch {
                lyricsRegistry.setOrder(ids)
                refreshLyrics()
            }
        }

        val pendingProviderUpdates = remember(providers) {
            providers.filter { AppModel.backend.hasPendingUpdate(it.id) }.map { it.id }.toSet()
        }
        val uiState = PluginHubUiState(
            repository = repoState,
            providers = providers,
            activeProviderId = active?.id,
            providerUpdates = updateStates,
            providerPendingUpdates = pendingProviderUpdates,
            updatingProviderId = updatingProviderId,
            updatingProviderProgress = updatingProviderProgress,
            lyricsSources = lyricsSources,
            providerAutoCheck = providerAutoCheck,
            busy = busy,
            message = message,
            error = repoError,
            pendingError = repoModel.pendingError,
            checkingAll = checkingAll,
            checkResult = checkResult,
        )

        val actions = PluginHubActions(
            refreshRepository = repoModel::refresh,
            install = repoModel::install,
            allowNetwork = repoModel.repository::allowNetwork,
            autoCheckRepository = repoModel.repository::autoCheck,
            addSource = repoModel::addSource,
            enableSource = { url, enabled -> repoModel.change { enableSource(url, enabled) } },
            removeSource = { url -> repoModel.change { removeSource(url) } },
            cancelDownload = repoModel.repository::cancelDownload,
            checkAllUpdates = { startCheckAllUpdates() },
            importProvider = {
                updateTarget = null
                pickProviderZip()
            },
            activateProvider = { id ->
                providers.firstOrNull { it.id == id }?.let { providerModel.activate(it, p) }
            },
            deleteProvider = { id -> providerModel.delete(id, p) },
            exportProvider = { id, dest ->
                providers.firstOrNull { it.id == id }?.let { providerModel.exportModuleTo(it, dest, p) } ?: false
            },
            updateProvider = { id ->
                providers.firstOrNull { it.id == id }?.let { provider ->
                    updateTarget = provider
                    pickProviderZip()
                }
            },
            checkProviderUpdate = { id ->
                providers.firstOrNull { it.id == id }?.let { providerModel.checkUpdateFor(it, p) }
            },
            showProviderUpdateDetails = { id, info ->
                providers.firstOrNull { it.id == id }?.let { updateDetailTarget = it to info }
            },
            configureProviderUpdateSource = { id ->
                providers.firstOrNull { it.id == id }?.let { configSourceTarget = it }
            },
            openProviderSettings = { id ->
                providers.firstOrNull { it.id == id }?.let { provider ->
                    val schema = provider.settingsSchema
                    if (!schema.isNullOrEmpty()) {
                        navigator.push(AppRoute.ProviderCustomSettings(provider.id, provider.name, schema))
                    }
                }
            },
            setProviderAutoCheck = providerModel::setAutoCheckEnabled,
            importLyrics = { pickLyricsZip() },
            setLyricsEnabled = { id, enabled ->
                scope.launch {
                    lyricsRegistry.setEnabled(id, enabled)
                    if (lyricsSources.firstOrNull { it.id == id }?.bundled == false) {
                        runCatching { AppModel.backend.lyricsPlugins.setEnabled(id, enabled) }
                    }
                    refreshLyrics()
                }
            },
            moveLyrics = ::moveLyrics,
            deleteLyrics = { id ->
                scope.launch {
                    runCatching { AppModel.backend.lyricsPlugins.deletePlugin(id) }
                    lyricsRegistry.reload()
                    refreshLyrics()
                }
            },
        )

        CpRouteScaffold(
            title = cpStrings().pluginRepository.title,
            onBack = { navigator.pop() },
        ) { modifier ->
            PluginHubContent(
                state = uiState,
                modifier = modifier,
                initialView = initialView,
                actions = actions,
            )
        }

        updateDetailTarget?.let { (provider, info) ->
            ProviderUpdateDetailsDialog(
                provider = provider,
                info = info,
                onDismiss = { updateDetailTarget = null },
                onDownloadAndUpdate = {
                    updateDetailTarget = null
                    providerModel.downloadAndInstallUpdate(provider, info, p)
                },
            )
        }

        configSourceTarget?.let { provider ->
            ProviderUpdateSourceDialog(
                provider = provider,
                currentCustomUrl = providerModel.getCustomUpdateUrl(provider.id),
                manifestDefaultUrl = provider.updateUrl,
                onDismiss = { configSourceTarget = null },
                onSave = { newUrl ->
                    providerModel.setCustomUpdateUrl(provider.id, newUrl)
                    configSourceTarget = null
                    providerModel.checkUpdateFor(provider, p)
                },
                onResetDefault = {
                    providerModel.setCustomUpdateUrl(provider.id, null)
                    configSourceTarget = null
                    providerModel.checkUpdateFor(provider, p)
                },
            )
        }
    }
}

enum class PluginHubView { INSTALLED, DISCOVER, UPDATES, REPOSITORIES }

internal data class PluginHubUiState(
    val repository: PluginRepositoryState = PluginRepositoryState(),
    val providers: List<BackendProvider> = emptyList(),
    val activeProviderId: String? = null,
    val providerUpdates: Map<String, ProviderUpdateState> = emptyMap(),
    val providerPendingUpdates: Set<String> = emptySet(),
    val updatingProviderId: String? = null,
    val updatingProviderProgress: Float? = null,
    val lyricsSources: List<LyricsSourceEntry> = emptyList(),
    val providerAutoCheck: Boolean = true,
    val busy: String? = null,
    val message: String? = null,
    val error: String? = null,
    val pendingError: String? = null,
    val checkingAll: Boolean = false,
    val checkResult: String? = null,
)

internal data class PluginHubActions(
    val refreshRepository: () -> Unit = {},
    val install: (PluginCatalogEntry, Boolean) -> Unit = { _, _ -> },
    val allowNetwork: (Boolean) -> Unit = {},
    val autoCheckRepository: (Boolean) -> Unit = {},
    val addSource: (String) -> Boolean = { false },
    val enableSource: (String, Boolean) -> Unit = { _, _ -> },
    val removeSource: (String) -> Unit = {},
    val cancelDownload: () -> Unit = {},
    val checkAllUpdates: () -> Unit = {},
    val importProvider: () -> Unit = {},
    val activateProvider: (String) -> Unit = {},
    val deleteProvider: (String) -> Unit = {},
    val exportProvider: (String, String?) -> Boolean = { _, _ -> false },
    val updateProvider: (String) -> Unit = {},
    val checkProviderUpdate: (String) -> Unit = {},
    val showProviderUpdateDetails: (String, ProviderUpdateInfo) -> Unit = { _, _ -> },
    val configureProviderUpdateSource: (String) -> Unit = {},
    val openProviderSettings: (String) -> Unit = {},
    val setProviderAutoCheck: (Boolean) -> Unit = {},
    val importLyrics: () -> Unit = {},
    val setLyricsEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val moveLyrics: (String, Int) -> Unit = { _, _ -> },
    val deleteLyrics: (String) -> Unit = {},
)

/** Plain-state content is also used by offscreen previews without initializing the backend. */
@Composable
internal fun PluginHubContent(
    state: PluginHubUiState,
    modifier: Modifier = Modifier,
    initialView: PluginHubView = PluginHubView.INSTALLED,
    actions: PluginHubActions = PluginHubActions(),
) {
    val t = cpStrings().pluginRepository
    var view by remember { mutableStateOf(initialView) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(0) }
    var addingSource by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<PluginCatalogEntry?>(null) }
    val confirm = rememberConfirmState()

    val updateCount = remember(state) {
        state.repository.entries.count { it.updateAvailable } +
            state.providers.count {
                val update = state.providerUpdates[it.id]
                update is ProviderUpdateState.UpdateAvailable || update is ProviderUpdateState.UpdateRequired
            }
    }
    val installBusy = state.busy != null || state.repository.task?.phase in setOf(
        PluginInstallPhase.DOWNLOADING,
        PluginInstallPhase.VERIFYING,
        PluginInstallPhase.INSTALLING,
    )

    SettingsLazyPage(
        pageModifier = modifier,
        header = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                CpViewSwitcher(
                    items = listOf(
                        CpViewSwitcherItem(t.installed, Icons.Filled.CheckCircle),
                        CpViewSwitcherItem(t.browse, Icons.Filled.Search),
                        CpViewSwitcherItem(
                            label = t.updates,
                            icon = Icons.Filled.Sync,
                            badge = updateCount.takeIf { it > 0 }?.toString(),
                        ),
                        CpViewSwitcherItem(t.repositories, Icons.Filled.Dns),
                    ),
                    selectedIndex = view.ordinal,
                    onSelect = { index -> view = PluginHubView.entries[index] },
                    compact = maxWidth < 600.dp,
                )
            }
            if (view == PluginHubView.DISCOVER) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = t.search,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalIconButton(
                        onClick = actions.refreshRepository,
                        modifier = Modifier.size(48.dp),
                        enabled = state.repository.networkEnabled &&
                            !state.repository.refreshing &&
                            !state.checkingAll,
                    ) {
                        if (state.repository.refreshing || state.checkingAll) {
                            CpLoadingIndicator(Modifier.size(20.dp))
                        } else {
                            Icon(Icons.Filled.Refresh, t.refresh, Modifier.size(20.dp))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(t.all, t.providers, t.lyrics).forEachIndexed { index, label ->
                        CpToggleChip(
                            checked = kind == index,
                            onCheckedChange = { checked -> if (checked) kind = index },
                            label = label,
                        )
                    }
                }
            }
        },
    ) {
        when (view) {
            PluginHubView.INSTALLED -> installedItems(state, actions, t, confirm, { details = it }, { view = it })
            PluginHubView.DISCOVER -> discoverItems(
                state, actions, t, query, kind, confirm,
                onShowDetails = { details = it },
                onOpenView = { view = it },
                installBusy = installBusy,
            )
            PluginHubView.UPDATES -> updatesItems(
                state, actions, t, confirm,
                onShowDetails = { details = it },
                installBusy = installBusy,
            )
            PluginHubView.REPOSITORIES -> repositoryItems(
                state, actions, t, confirm,
                onAddSource = { addingSource = true },
            )
        }
    }

    details?.let { entry ->
        val activeTask = state.repository.task?.takeIf {
            it.key == entry.plugin.key && it.sourceUrl == entry.source.url && it.isActive()
        }
        PluginDetailsDialog(
            entry = entry,
            t = t,
            icon = resolveCatalogEntryIcon(entry, state),
            downloadState = state.repository.task.visualStateFor(entry.plugin.key, entry.source.url),
            canCancel = activeTask?.phase in setOf(PluginInstallPhase.DOWNLOADING, PluginInstallPhase.VERIFYING),
            enabled = entry.blockReason(t) == null && state.repository.networkEnabled && !installBusy,
            onDismiss = { details = null },
            onInstall = {
                details = null
                requestPluginHubInstall(entry, t, confirm, actions)
            },
            onCancel = actions.cancelDownload,
        )
    }

    if (addingSource) {
        AddRepositoryDialog(
            t = t,
            error = state.error,
            onDismiss = { addingSource = false },
            onAdd = { url ->
                if (actions.addSource(url)) {
                    addingSource = false
                }
            },
        )
    }

    CpConfirmHost(confirm)
}
