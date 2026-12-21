package cp.player.app.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.BackupStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.rememberTextFilePicker
import cp.player.app.platform.rememberTextFileSaver
import cp.player.app.platform.rememberZipPicker
import cp.player.app.platform.rememberZipSaver
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatBytes
import cp.player.core.backup.BackupArchiveSummary
import cp.player.core.backup.BackupCategory
import cp.player.core.backup.BackupManifest
import cp.player.core.backup.LocalBackupOverview
import cp.player.core.backup.RestoreMode
import cp.player.core.backup.RestoreOptions
import cp.player.core.backup.WebDavBackupService
import cp.player.core.backup.WebDavConfig
import cp.player.core.backup.WebDavRemoteFile
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 全量备份与恢复 + WebDAV 云端同步设置页。
 */
class BackupRestoreSettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        BackupRestoreSettingsContent(onBack = { navigator.pop() })
    }
}

private enum class ExportKind { ZIP, JSON }

private sealed interface PendingRestoreSource {
    data class ZipFile(val summary: BackupArchiveSummary, val deleteAfterDone: Boolean) : PendingRestoreSource
    data class JsonText(val rawJson: String, val manifest: BackupManifest) : PendingRestoreSource
}

@Composable
private fun BackupRestoreSettingsContent(onBack: () -> Unit) {
    val s = cpStrings()
    val bs = s.backup
    val scope = rememberCoroutineScope()
    val confirm = rememberConfirmState()

    val backupService = remember { AppModel.backend.webDavBackupService }
    val backupManager = remember { AppModel.backend.backupManager }
    val configStore = remember { backupService.configStore }
    val appVersion = remember { AppModel.backend.appVersionName() }

    var overview by remember { mutableStateOf(LocalBackupOverview()) }
    var config by remember { mutableStateOf(configStore.load()) }
    var passwordVisible by remember { mutableStateOf(false) }

    var testingConnection by remember { mutableStateOf(false) }
    var backingUp by remember { mutableStateOf(false) }
    var inspectingRemote by remember { mutableStateOf(false) }

    // 导出对话框状态
    var pendingExportKind by remember { mutableStateOf<ExportKind?>(null) }
    var exportCategories by remember { mutableStateOf(BackupCategory.DEFAULT_SELECTION) }
    var exportIncludeSensitive by remember { mutableStateOf(false) }

    // 恢复预览对话框状态
    var pendingRestore by remember { mutableStateOf<PendingRestoreSource?>(null) }
    var restoreCategories by remember { mutableStateOf(BackupCategory.DEFAULT_SELECTION) }
    var restoreMode by remember { mutableStateOf(RestoreMode.MERGE) }
    var restoreIncludeSensitive by remember { mutableStateOf(false) }

    // 云端备份列表对话框状态
    var showRemoteDialog by remember { mutableStateOf(false) }
    var remoteLoading by remember { mutableStateOf(false) }
    var remoteFiles by remember { mutableStateOf<List<WebDavRemoteFile>>(emptyList()) }
    var remoteError by remember { mutableStateOf<String?>(null) }

    fun refreshOverview() {
        scope.launch(PlatformDispatchers.IO) {
            val loaded = runCatching { backupManager.collectOverview() }.getOrDefault(LocalBackupOverview())
            withContext(Dispatchers.Main) { overview = loaded }
        }
    }

    fun updateConfig(next: WebDavConfig) {
        config = next
        configStore.save(next)
    }

    LaunchedEffect(Unit) {
        refreshOverview()
        config = configStore.load()
    }

    val defaultZipName = remember {
        WebDavBackupService.formatBackupFileName(currentTimeMillis())
    }
    val defaultJsonName = remember {
        WebDavBackupService.formatBackupFileName(currentTimeMillis()).removeSuffix(".zip") + ".json"
    }

    val launchZipSaver = rememberZipSaver(fileName = defaultZipName) { destPath ->
        if (destPath == null) return@rememberZipSaver false
        val result = backupManager.exportToZip(
            zipPath = destPath,
            categories = exportCategories,
            includeSensitive = exportIncludeSensitive,
            appVersion = appVersion,
        )
        scope.launch(Dispatchers.Main) {
            result.onSuccess { manifest ->
                UiEvents.notify(bs.exportZipSuccess(manifest.settingsKeyCount, manifest.playRecordCount))
            }.onFailure { err ->
                UiEvents.notify(bs.exportZipFailed(err.message.orEmpty()))
            }
        }
        result.isSuccess
    }

    val launchJsonSaver = rememberTextFileSaver(
        fileName = defaultJsonName,
        provideContent = {
            backupManager.exportToJson(
                categories = exportCategories,
                includeSensitive = exportIncludeSensitive,
                appVersion = appVersion,
            )
        },
        onFinished = { saved ->
            if (saved) {
                UiEvents.notify(bs.exportJsonSuccess(overview.namespaceCount, overview.playRecordCount))
            } else {
                UiEvents.notify(bs.exportJsonFailed)
            }
        },
    )

    val launchZipPicker = rememberZipPicker { pickedPath ->
        if (pickedPath.isNullOrBlank()) return@rememberZipPicker
        scope.launch(PlatformDispatchers.IO) {
            val res = backupManager.inspectBackupZip(pickedPath)
            withContext(Dispatchers.Main) {
                res.onSuccess { summary ->
                    restoreCategories = summary.manifest.categories.toSet()
                        .ifEmpty { BackupCategory.DEFAULT_SELECTION }
                    restoreIncludeSensitive = false
                    restoreMode = RestoreMode.MERGE
                    pendingRestore = PendingRestoreSource.ZipFile(summary, deleteAfterDone = false)
                }.onFailure { err ->
                    UiEvents.notify(bs.inspectFailed(err.message.orEmpty()))
                }
            }
        }
    }

    val launchJsonPicker = rememberTextFilePicker { content ->
        if (content.isNullOrBlank()) return@rememberTextFilePicker
        scope.launch(PlatformDispatchers.IO) {
            val parsed = runCatching {
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                    .decodeFromString<cp.player.core.backup.BackupJsonBundle>(content)
            }
            withContext(Dispatchers.Main) {
                parsed.onSuccess { bundle ->
                    restoreCategories = bundle.manifest.categories.toSet()
                        .ifEmpty { BackupCategory.DEFAULT_SELECTION }
                    restoreIncludeSensitive = false
                    restoreMode = RestoreMode.MERGE
                    pendingRestore = PendingRestoreSource.JsonText(content, bundle.manifest)
                }.onFailure { err ->
                    UiEvents.notify(bs.inspectFailed(err.message.orEmpty()))
                }
            }
        }
    }

    fun loadRemoteList() {
        if (!config.isConfigured) {
            UiEvents.notify(bs.webDavNotConfigured)
            return
        }
        showRemoteDialog = true
        remoteLoading = true
        remoteError = null
        scope.launch {
            val res = backupService.listRemoteBackups(config)
            remoteLoading = false
            res.onSuccess { list ->
                remoteFiles = list
            }.onFailure { err ->
                remoteFiles = emptyList()
                remoteError = err.message ?: "Unknown error"
            }
        }
    }

    val intervalOptions = listOf(24, 168, 720)
    val intervalLabels = listOf(bs.webDavIntervalDaily, bs.webDavIntervalWeekly, bs.webDavIntervalMonthly)
    val intervalIndex = intervalOptions.indexOf(config.autoBackupIntervalHours).takeIf { it >= 0 } ?: 0

    val keepOptions = listOf(5, 10, 20, 0)
    val keepLabels = listOf("5", "10", "20", bs.webDavKeepUnlimited)
    val keepIndex = keepOptions.indexOf(config.maxBackupsToKeep).takeIf { it >= 0 } ?: 1

    val body: @Composable (Modifier) -> Unit = { pageModifier ->
        SettingsPage(pageModifier) {
            // ---- 数据概览 ----
            SettingsSection(bs.sectionOverview) {
                SettingsClickItem(
                    title = bs.overviewLocalTitle,
                    subtitle = bs.overviewLocalSubtitle(
                        overview.namespaceCount,
                        overview.playRecordCount,
                        overview.downloadRecordCount,
                    ),
                    index = 0,
                    total = 2,
                    icon = Icons.Filled.Storage,
                    onClick = { refreshOverview() },
                )
                SettingsClickItem(
                    title = bs.overviewLastBackupTitle,
                    subtitle = when {
                        config.lastBackupAtMs <= 0L -> bs.overviewNeverBackedUp
                        config.lastBackupStatus == "ok" -> bs.overviewLastBackupOk(formatBackupTime(config.lastBackupAtMs))
                        else -> bs.overviewLastBackupFailed(
                            formatBackupTime(config.lastBackupAtMs),
                            config.lastBackupError,
                        )
                    },
                    index = 1,
                    total = 2,
                    icon = if (config.lastBackupStatus == "ok") Icons.Filled.CloudDone else Icons.Filled.CloudQueue,
                    onClick = { loadRemoteList() },
                )
            }

            // ---- 本地导入导出 ----
            SettingsSection(bs.sectionLocal) {
                SettingsClickItem(
                    title = bs.exportZipTitle,
                    subtitle = bs.exportZipSubtitle,
                    index = 0,
                    total = 4,
                    icon = Icons.Filled.FolderZip,
                    onClick = { pendingExportKind = ExportKind.ZIP },
                )
                SettingsClickItem(
                    title = bs.importZipTitle,
                    subtitle = bs.importZipSubtitle,
                    index = 1,
                    total = 4,
                    icon = Icons.Filled.Restore,
                    onClick = { launchZipPicker() },
                )
                SettingsClickItem(
                    title = bs.exportJsonTitle,
                    subtitle = bs.exportJsonSubtitle,
                    index = 2,
                    total = 4,
                    icon = Icons.Filled.Download,
                    onClick = { pendingExportKind = ExportKind.JSON },
                )
                SettingsClickItem(
                    title = bs.importJsonTitle,
                    subtitle = bs.importJsonSubtitle,
                    index = 3,
                    total = 4,
                    icon = Icons.Filled.UploadFile,
                    onClick = { launchJsonPicker() },
                )
                SettingsNote(bs.localNote)
            }

            // ---- WebDAV 配置 ----
            SettingsSection(bs.sectionWebDav) {
                SettingsSwitchItem(
                    title = bs.webDavEnabled,
                    subtitle = bs.webDavEnabledNote,
                    checked = config.enabled,
                    onCheckedChange = { updateConfig(config.copy(enabled = it)) },
                    index = 0,
                    total = 2,
                    icon = Icons.Filled.Backup,
                )
                SettingsClickItem(
                    title = if (testingConnection) bs.webDavTesting else bs.webDavTestConnection,
                    subtitle = bs.webDavTestConnectionNote,
                    index = 1,
                    total = 2,
                    icon = Icons.Filled.WifiTethering,
                    onClick = {
                        if (testingConnection) return@SettingsClickItem
                        if (!config.isConfigured) {
                            UiEvents.notify(bs.webDavNotConfigured)
                            return@SettingsClickItem
                        }
                        testingConnection = true
                        scope.launch {
                            val res = backupService.testConnection(config)
                            testingConnection = false
                            res.onSuccess { msg -> UiEvents.notify(msg) }
                                .onFailure { err -> UiEvents.notify(bs.webDavTestFailed(err.message.orEmpty())) }
                        }
                    },
                )

                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = config.serverUrl,
                            onValueChange = { updateConfig(config.copy(serverUrl = it)) },
                            label = { CpText(bs.webDavServerUrl) },
                            placeholder = { CpText(bs.webDavServerUrlHint) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = config.username,
                            onValueChange = { updateConfig(config.copy(username = it)) },
                            label = { CpText(bs.webDavUsername) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = config.password,
                            onValueChange = { updateConfig(config.copy(password = it)) },
                            label = { CpText(bs.webDavPassword) },
                            placeholder = { CpText(bs.webDavPasswordHint) },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = null,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = config.remoteDir,
                            onValueChange = { updateConfig(config.copy(remoteDir = it)) },
                            label = { CpText(bs.webDavRemoteDir) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                SettingsNote(bs.webDavConfigHint)
            }

            // ---- WebDAV 备份与自动策略 ----
            SettingsSection(bs.sectionWebDavBackup) {
                SettingsClickItem(
                    title = if (backingUp) bs.webDavBackingUp else bs.webDavBackupNow,
                    subtitle = bs.webDavBackupNowNote,
                    index = 0,
                    total = 6,
                    icon = Icons.Filled.CloudUpload,
                    onClick = {
                        if (backingUp) return@SettingsClickItem
                        if (!config.isConfigured) {
                            UiEvents.notify(bs.webDavNotConfigured)
                            return@SettingsClickItem
                        }
                        backingUp = true
                        scope.launch {
                            val res = backupService.backupNow(
                                config = config,
                                includeSensitive = config.includeSensitive,
                                appVersion = appVersion,
                            )
                            backingUp = false
                            config = configStore.load()
                            res.onSuccess { msg -> UiEvents.notify(msg) }
                                .onFailure { err -> UiEvents.notify(bs.webDavBackupFailed(err.message.orEmpty())) }
                        }
                    },
                )
                SettingsClickItem(
                    title = if (inspectingRemote) bs.remoteInspecting else bs.webDavBrowseRemote,
                    subtitle = bs.webDavBrowseRemoteNote,
                    index = 1,
                    total = 6,
                    icon = Icons.Filled.DataObject,
                    onClick = { loadRemoteList() },
                )
                SettingsSwitchItem(
                    title = bs.webDavAutoBackup,
                    subtitle = bs.webDavAutoBackupNote,
                    checked = config.autoBackupEnabled,
                    onCheckedChange = { updateConfig(config.copy(autoBackupEnabled = it)) },
                    index = 2,
                    total = 6,
                    icon = Icons.Filled.Schedule,
                )
                SettingsSegmentedItem(
                    title = bs.webDavInterval,
                    options = intervalLabels,
                    selectedIndex = intervalIndex,
                    onSelect = { i ->
                        updateConfig(config.copy(autoBackupIntervalHours = intervalOptions.getOrElse(i) { 24 }))
                    },
                    index = 3,
                    total = 6,
                    icon = Icons.Filled.Schedule,
                )
                SettingsSegmentedItem(
                    title = bs.webDavKeepCount,
                    options = keepLabels,
                    selectedIndex = keepIndex,
                    onSelect = { i ->
                        updateConfig(config.copy(maxBackupsToKeep = keepOptions.getOrElse(i) { 10 }))
                    },
                    index = 4,
                    total = 6,
                    icon = Icons.Filled.Storage,
                )
                SettingsSwitchItem(
                    title = bs.webDavIncludeSensitive,
                    subtitle = bs.webDavIncludeSensitiveNote,
                    checked = config.includeSensitive,
                    onCheckedChange = { updateConfig(config.copy(includeSensitive = it)) },
                    index = 5,
                    total = 6,
                    icon = Icons.Filled.Security,
                )
            }
        }
    }

    CpRouteScaffold(
        title = bs.screenTitle,
        onBack = onBack,
        content = body,
    )

    // ---- 导出分类选择对话框 ----
    pendingExportKind?.let { kind ->
        CpAlertDialog(
            onDismissRequest = { pendingExportKind = null },
            title = { CpText(bs.dialogExportTitle) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BackupCategory.entries.forEach { cat ->
                        val isSensitive = cat == BackupCategory.SENSITIVE_DATA
                        val checked = if (isSensitive) exportIncludeSensitive else (cat in exportCategories)
                        CategoryCheckboxRow(
                            title = categoryTitle(bs, cat),
                            desc = categoryDesc(bs, cat),
                            checked = checked,
                            onToggle = {
                                if (isSensitive) {
                                    exportIncludeSensitive = !exportIncludeSensitive
                                } else {
                                    exportCategories = if (checked) exportCategories - cat else exportCategories + cat
                                }
                            },
                        )
                    }
                    if (exportIncludeSensitive) {
                        CpText(
                            text = bs.sensitiveWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 6.dp, start = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = exportCategories.isNotEmpty() || exportIncludeSensitive,
                    onClick = {
                        pendingExportKind = null
                        if (kind == ExportKind.ZIP) launchZipSaver() else launchJsonSaver()
                    },
                ) { CpText(bs.dialogConfirmExport) }
            },
            dismissButton = {
                TextButton(onClick = { pendingExportKind = null }) { CpText(bs.dialogCancel) }
            },
        )
    }

    // ---- 恢复预览对话框 ----
    pendingRestore?.let { source ->
        val manifest = when (source) {
            is PendingRestoreSource.ZipFile -> source.summary.manifest
            is PendingRestoreSource.JsonText -> source.manifest
        }
        val sizeText = when (source) {
            is PendingRestoreSource.ZipFile -> formatBytes(source.summary.archiveSizeBytes)
            is PendingRestoreSource.JsonText -> formatBytes(source.rawJson.encodeToByteArray().size.toLong())
        }
        val dismissAndClean = {
            if (source is PendingRestoreSource.ZipFile && source.deleteAfterDone) {
                PlatformSupport.deleteRecursively(source.summary.archivePath)
            }
            pendingRestore = null
        }

        CpAlertDialog(
            onDismissRequest = dismissAndClean,
            title = { CpText(bs.dialogRestoreTitle) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CpText(
                        text = bs.previewMeta(
                            formatBackupTime(manifest.createdAtMs),
                            manifest.platform,
                            manifest.appVersion,
                            sizeText,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CpText(
                        text = bs.previewCounts(
                            manifest.settingsKeyCount,
                            manifest.playRecordCount,
                            manifest.downloadRecordCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    CpText(bs.restoreModeLabel, style = MaterialTheme.typography.labelLarge)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { restoreMode = RestoreMode.MERGE },
                        ) {
                            RadioButton(
                                selected = restoreMode == RestoreMode.MERGE,
                                onClick = { restoreMode = RestoreMode.MERGE },
                            )
                            CpText(bs.restoreModeMerge)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { restoreMode = RestoreMode.REPLACE },
                        ) {
                            RadioButton(
                                selected = restoreMode == RestoreMode.REPLACE,
                                onClick = { restoreMode = RestoreMode.REPLACE },
                            )
                            CpText(bs.restoreModeReplace)
                        }
                    }
                    if (restoreMode == RestoreMode.REPLACE) {
                        CpText(
                            text = bs.restoreModeReplaceWarn,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    BackupCategory.entries.forEach { cat ->
                        val available = cat in manifest.categories
                        if (!available) return@forEach
                        val isSensitive = cat == BackupCategory.SENSITIVE_DATA
                        val checked = if (isSensitive) restoreIncludeSensitive else (cat in restoreCategories)
                        CategoryCheckboxRow(
                            title = categoryTitle(bs, cat),
                            desc = categoryDesc(bs, cat),
                            checked = checked,
                            onToggle = {
                                if (isSensitive) {
                                    restoreIncludeSensitive = !restoreIncludeSensitive
                                } else {
                                    restoreCategories = if (checked) restoreCategories - cat else restoreCategories + cat
                                }
                            },
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = restoreCategories.isNotEmpty() || restoreIncludeSensitive,
                    onClick = {
                        val options = RestoreOptions(
                            selectedCategories = restoreCategories,
                            mode = restoreMode,
                            includeSensitive = restoreIncludeSensitive,
                        )
                        pendingRestore = null
                        scope.launch(PlatformDispatchers.IO) {
                            val res = try {
                                when (source) {
                                    is PendingRestoreSource.ZipFile ->
                                        backupManager.restoreFromZip(source.summary.archivePath, options)
                                    is PendingRestoreSource.JsonText ->
                                        backupManager.restoreFromJson(source.rawJson, options)
                                }
                            } finally {
                                if (source is PendingRestoreSource.ZipFile && source.deleteAfterDone) {
                                    PlatformSupport.deleteRecursively(source.summary.archivePath)
                                }
                            }
                            withContext(Dispatchers.Main) {
                                res.onSuccess { r ->
                                    configStore.updateLastRestore(currentTimeMillis())
                                    UiEvents.notify(
                                        bs.restoreSuccess(
                                            r.restoredKeys,
                                            r.restoredPlayRecords,
                                            r.skippedPlayRecords,
                                            r.restoredFiles,
                                        ),
                                    )
                                    if (r.requiresRestart) {
                                        UiEvents.notify(bs.restoreRestartHint)
                                    }
                                    refreshOverview()
                                }.onFailure { err ->
                                    UiEvents.notify(bs.restoreFailed(err.message.orEmpty()))
                                }
                            }
                        }
                    },
                ) { CpText(bs.dialogConfirmRestore) }
            },
            dismissButton = {
                TextButton(onClick = dismissAndClean) { CpText(bs.dialogCancel) }
            },
        )
    }

    // ---- WebDAV 云端备份列表对话框 ----
    if (showRemoteDialog) {
        CpAlertDialog(
            onDismissRequest = { showRemoteDialog = false },
            title = { CpText(bs.remoteListTitle) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        remoteLoading -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(vertical = 12.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                CpText(bs.remoteListLoading)
                            }
                        }
                        remoteError != null -> {
                            CpText(
                                text = remoteError.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        remoteFiles.isEmpty() -> {
                            CpText(
                                text = bs.remoteListEmpty,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        else -> {
                            remoteFiles.forEach { file ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            CpText(
                                                text = file.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                            CpText(
                                                text = buildString {
                                                    append(formatBytes(file.sizeBytes))
                                                    if (file.lastModified.isNotBlank()) {
                                                        append(" · ")
                                                        append(file.lastModified)
                                                    }
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        TextButton(
                                            enabled = !inspectingRemote,
                                            onClick = {
                                                inspectingRemote = true
                                                scope.launch {
                                                    val res = backupService.downloadAndInspect(file, config)
                                                    inspectingRemote = false
                                                    res.onSuccess { summary ->
                                                        showRemoteDialog = false
                                                        restoreCategories = summary.manifest.categories.toSet()
                                                            .ifEmpty { BackupCategory.DEFAULT_SELECTION }
                                                        restoreIncludeSensitive = false
                                                        restoreMode = RestoreMode.MERGE
                                                        pendingRestore = PendingRestoreSource.ZipFile(
                                                            summary = summary,
                                                            deleteAfterDone = true,
                                                        )
                                                    }.onFailure { err ->
                                                        UiEvents.notify(bs.inspectFailed(err.message.orEmpty()))
                                                    }
                                                }
                                            },
                                        ) { CpText(bs.remoteActionRestore) }
                                        IconButton(
                                            onClick = {
                                                confirm.request(
                                                    title = bs.remoteDeleteConfirmTitle,
                                                    message = bs.remoteDeleteConfirmMsg(file.name),
                                                ) {
                                                    scope.launch {
                                                        val res = backupService.deleteRemoteBackup(file, config)
                                                        res.onSuccess {
                                                            UiEvents.notify(bs.webDavDeleteSuccess(file.name))
                                                            loadRemoteList()
                                                        }.onFailure { err ->
                                                            UiEvents.notify(bs.webDavDeleteFailed(err.message.orEmpty()))
                                                        }
                                                    }
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = bs.remoteActionDelete,
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { loadRemoteList() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    CpText(bs.remoteListRefresh)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoteDialog = false }) { CpText(bs.dialogCancel) }
            },
        )
    }

    CpConfirmHost(confirm)
}

@Composable
private fun CategoryCheckboxRow(
    title: String,
    desc: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
            CpText(title, style = MaterialTheme.typography.bodyMedium)
            CpText(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun categoryTitle(bs: BackupStrings, cat: BackupCategory): String = when (cat) {
    BackupCategory.APP_SETTINGS -> bs.catAppSettings
    BackupCategory.PLAYING_RECORDS -> bs.catPlayingRecords
    BackupCategory.HISTORY_AND_SEARCH -> bs.catHistoryAndSearch
    BackupCategory.LYRICS_AND_AI -> bs.catLyricsAndAi
    BackupCategory.DOWNLOAD_RECORDS -> bs.catDownloadRecords
    BackupCategory.SCROBBLE_DATA -> bs.catScrobbleData
    BackupCategory.SENSITIVE_DATA -> bs.catSensitiveData
}

private fun categoryDesc(bs: BackupStrings, cat: BackupCategory): String = when (cat) {
    BackupCategory.APP_SETTINGS -> bs.catAppSettingsDesc
    BackupCategory.PLAYING_RECORDS -> bs.catPlayingRecordsDesc
    BackupCategory.HISTORY_AND_SEARCH -> bs.catHistoryAndSearchDesc
    BackupCategory.LYRICS_AND_AI -> bs.catLyricsAndAiDesc
    BackupCategory.DOWNLOAD_RECORDS -> bs.catDownloadRecordsDesc
    BackupCategory.SCROBBLE_DATA -> bs.catScrobbleDataDesc
    BackupCategory.SENSITIVE_DATA -> bs.catSensitiveDataDesc
}

private fun formatBackupTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    val dt = localDateTimeOf(epochMillis)
    fun pad(n: Int): String = if (n < 10) "0$n" else n.toString()
    return "${dt.year}-${pad(dt.month)}-${pad(dt.day)} ${pad(dt.hour)}:${pad(dt.minute)}"
}
