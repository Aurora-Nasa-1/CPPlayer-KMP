package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cp.player.app.ui.component.CpAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.i18n.cpStrings
import cp.player.app.AppModel
import cp.player.app.platform.downloadAndInstallUpdate
import cp.player.app.platform.openUrl
import cp.player.app.ui.component.CpIconSize
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpText
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.AppUpdateDialog
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsTextInputItem
import cp.player.app.ui.component.SponsorDialog
import cp.player.app.ui.component.SponsorInlineCard
import cp.player.app.ui.component.SponsorPaymentType
import cp.player.app.update.AppUpdateSettings
import cp.player.app.update.AppUpdateSource
import cp.player.app.update.AppUpdateChecker
import cp.player.app.update.ClientIntegrityManager
import cp.player.app.update.IntegrityResult
import cp.player.app.update.IntegrityStatus
import cp.player.app.update.RepoUrlError
import cp.player.app.update.RepoUrlValidation
import cp.player.app.version.AppUpstream
import cp.player.app.version.AppVersion
import cp.player.app.version.UpstreamRepository
import cp.player.core.BackendResult
import cp.player.core.flags.RemoteConfigManager
import cp.player.core.network.MirrorSourceConfig
import cp.player.core.network.NetworkMirrorMode
import cp.player.core.provider.LegacyProviderModule
import kotlinx.coroutines.launch

/**
 * 关于与支持页面。
 */
class AboutScreen : RoutePage {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val s = cpStrings().about
        val navigator = LocalAppNavigator.current
        val scope = rememberCoroutineScope()

        var isChecking by remember { mutableStateOf(false) }
        var updateResult by remember { mutableStateOf<AppUpdateChecker.UpdateResult?>(null) }
        var updateCheckError by remember { mutableStateOf<String?>(null) }
        var showUpdateDialog by remember { mutableStateOf(false) }
        var showDestructiveConfirm by remember { mutableStateOf(false) }
        var legacyModules by remember { mutableStateOf<List<LegacyProviderModule>>(emptyList()) }
        var pendingAsset by remember { mutableStateOf<AppUpdateChecker.UpdateAsset?>(null) }
        var showSponsorDialog by remember { mutableStateOf(false) }
        var sponsorDialogType by remember { mutableStateOf(SponsorPaymentType.WECHAT) }
        val updateStorage = remember { AppUpdateSettings.storage() }
        var activeRepo by remember { mutableStateOf(AppUpdateSource.activeRepository(updateStorage)) }
        var customRepoInput by remember {
            mutableStateOf(AppUpdateSource.customRepository(updateStorage)?.displayUrl.orEmpty())
        }
        var integrityResult by remember { mutableStateOf(ClientIntegrityManager.loadPersisted(updateStorage)) }
        var showIntegrityWarning by remember { mutableStateOf(false) }
        var mirrorEnabled by remember { mutableStateOf(MirrorSourceConfig.isMirrorEnabled()) }

        fun reverifyIntegrity() {
            scope.launch {
                val verified = ClientIntegrityManager.verify()
                integrityResult = verified
                if (verified.warningRequired && verified.status == IntegrityStatus.MISMATCH) {
                    showIntegrityWarning = true
                }
            }
        }

        LaunchedEffect(Unit) {
            val verified = ClientIntegrityManager.verify()
            integrityResult = verified
            if (verified.warningRequired && verified.status == IntegrityStatus.MISMATCH) {
                showIntegrityWarning = true
            }
        }

        val unofficialLabel = buildString {
            if (!AppUpstream.isOfficialBuild) append(s.unofficialVersion)
            if (AppUpdateSource.isCustomRepoActive(updateStorage)) {
                if (isNotEmpty()) append(" · ")
                append(s.customSourceTag)
            }
        }.takeIf { it.isNotEmpty() }

        CpRouteScaffold(
            title = s.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                AboutHero(s, activeRepo, unofficialLabel)
                SettingsSection(s.versionSection) {
                    SettingsClickItem(
                        index = 0,
                        total = 3,
                        icon = Icons.Default.Code,
                        title = s.commitSha,
                        subtitle = AppVersion.shortSha,
                    )
                    SettingsClickItem(
                        index = 1,
                        total = 3,
                        icon = Icons.Default.Info,
                        title = s.integrityCheck,
                        subtitle = integritySubtitle(integrityResult, s),
                        onClick = { reverifyIntegrity() },
                    )
                    SettingsClickItem(
                        index = 2,
                        total = 3,
                        icon = if (isChecking) null else Icons.Default.SystemUpdate,
                        title = s.checkUpdate,
                        subtitle = when {
                            isChecking -> s.checkingUpdate
                            updateResult != null -> s.foundUpdate(updateResult!!.versionName)
                            updateCheckError != null -> s.updateCheckFailed(updateCheckError!!)
                            else -> s.alreadyLatest
                        },
                        enabled = !isChecking,
                        trailingContent = if (isChecking) {
                            {
                                // 统一走 Expressive 变形加载器：全应用只剩这一种「等待中」的样子。
                                // 混用转圈的 CircularProgressIndicator 会让「这块是后补的」一眼可见。
                                CpLoadingIndicator(modifier = Modifier.size(CpIconSize.action))
                            }
                        } else {
                            null
                        },
                        onClick = {
                            scope.launch {
                                isChecking = true
                                updateCheckError = null
                                val status = AppUpdateChecker.checkStatus(forceRefresh = true)
                                updateResult = status.update
                                updateCheckError = if (status.update == null) status.errorMessage else null
                                isChecking = false
                                if (status.update != null) showUpdateDialog = true
                            }
                        },
                    )
                }

                SettingsSection(s.mirrorSection) {
                    SettingsSwitchItem(
                        title = s.mirrorSwitchTitle,
                        subtitle = if (mirrorEnabled) s.mirrorSwitchSubtitleOn else s.mirrorSwitchSubtitleOff,
                        checked = mirrorEnabled,
                        onCheckedChange = { enabled ->
                            mirrorEnabled = enabled
                            MirrorSourceConfig.setMode(
                                if (enabled) NetworkMirrorMode.MIRROR else NetworkMirrorMode.GITHUB,
                            )
                            MirrorSourceConfig.markChinaPromptShown()
                            scope.launch { RemoteConfigManager.refresh(force = true) }
                        },
                        index = 0,
                        total = 1,
                    )
                }

                if (!AppUpstream.isOfficialBuild) {
                    SettingsSection(s.updateSourceSection) {
                        SettingsClickItem(
                            index = 0,
                            total = 3,
                            icon = Icons.Default.Link,
                            title = s.currentUpdateSource,
                            subtitle = activeRepo.displayUrl,
                            onClick = { openUrl(activeRepo.repoPageUrl) },
                        )
                        SettingsTextInputItem(
                            title = s.customRepoTitle,
                            subtitle = s.customRepoSubtitle,
                            value = customRepoInput,
                            placeholder = s.customRepoPlaceholder,
                            keyboardType = KeyboardType.Uri,
                            validate = { draft ->
                                if (draft.isBlank()) {
                                    null
                                } else when (val validation = AppUpdateSource.validateCustomRepoUrl(draft)) {
                                    is RepoUrlValidation.Valid -> null
                                    is RepoUrlValidation.Invalid -> when (validation.error) {
                                        RepoUrlError.EMPTY -> null
                                        RepoUrlError.NOT_HTTPS -> s.repoErrorNotHttps
                                        RepoUrlError.INVALID_FORMAT -> s.repoErrorInvalid
                                        RepoUrlError.UNSUPPORTED_HOST -> s.repoErrorUnsafeHost
                                    }
                                }
                            },
                            onCommit = { draft ->
                                if (draft.isBlank()) {
                                    AppUpdateSource.clearCustomRepository(updateStorage)
                                    activeRepo = AppUpdateSource.activeRepository(updateStorage)
                                    customRepoInput = ""
                                    reverifyIntegrity()
                                } else {
                                    when (val validation = AppUpdateSource.saveCustomRepository(draft, updateStorage)) {
                                        is RepoUrlValidation.Valid -> {
                                            activeRepo = validation.repository
                                            customRepoInput = validation.repository.displayUrl
                                            reverifyIntegrity()
                                        }
                                        is RepoUrlValidation.Invalid -> Unit
                                    }
                                }
                            },
                            index = 1,
                            total = 3,
                        )
                        SettingsClickItem(
                            index = 2,
                            total = 3,
                            icon = Icons.Default.Link,
                            title = s.resetUpdateSource,
                            subtitle = s.resetUpdateSourceSubtitle,
                            enabled = AppUpdateSource.isCustomRepoActive(updateStorage),
                            onClick = {
                                AppUpdateSource.clearCustomRepository(updateStorage)
                                activeRepo = AppUpdateSource.activeRepository(updateStorage)
                                customRepoInput = ""
                                reverifyIntegrity()
                            },
                        )
                        SettingsNote(s.updateSourceNote)
                    }
                }

                SettingsSection(s.projectSection) {
                    SettingsClickItem(
                        index = 0,
                        total = 3,
                        icon = Icons.Default.Link,
                        title = s.githubProject,
                        subtitle = activeRepo.ownerRepo,
                        onClick = { openUrl(activeRepo.repoPageUrl) },
                    )
                    SettingsClickItem(
                        index = 1,
                        total = 3,
                        icon = Icons.Default.Link,
                        title = s.qqGroup,
                        subtitle = s.qqGroupSubtitle,
                        onClick = { openUrl("http://qm.qq.com/cgi-bin/qm/qr?_wv=1027&k=Eyb3q40OHLbQHa_pOmhKw7N3ojysVEfi&authKey=%2BjCJ%2FfJh0xDcfCrrMWKzyTmIxmZdWG8o4NYRFzzvjebkxq67IQveOVvwZGJkSpIb&noverify=0&group_code=1095919920") },
                    )
                    SettingsClickItem(
                        index = 2,
                        total = 3,
                        icon = Icons.Default.Info,
                        title = s.licensesAndThanks,
                        subtitle = s.licensesAndThanksSubtitle,
                        onClick = { openUrl("${activeRepo.repoPageUrl}/blob/main/THIRD_PARTY_LICENSES.md") },
                    )
                }

                SettingsSection(s.maintainerSection) {
                    SettingsClickItem(
                        index = 0,
                        total = 1,
                        icon = Icons.Default.Info,
                        title = "Aurora-Nasa-1",
                        subtitle = s.maintainerRole,
                        onClick = { openUrl("https://github.com/Aurora-Nasa-1") },
                    )
                }

                SettingsSection(s.supportSection) {
                    SettingsClickItem(
                        index = 0,
                        total = 2,
                        icon = Icons.Default.Favorite,
                        title = s.sponsorDeveloper,
                        subtitle = s.sponsorDeveloperSubtitle,
                        onClick = {
                            sponsorDialogType = SponsorPaymentType.WECHAT
                            showSponsorDialog = true
                        },
                    )
                    SettingsClickItem(
                        index = 1,
                        total = 2,
                        icon = Icons.Default.Link,
                        title = s.supportProject,
                        subtitle = s.supportProjectSubtitle,
                        onClick = { openUrl("https://github.com/Aurora-Nasa-1/CPPlayer-KMP") },
                    )
                }

                SponsorInlineCard(
                    onOpenDialog = { type ->
                        sponsorDialogType = type
                        showSponsorDialog = true
                    },
                )

                SettingsNote(s.footerNote)
            }
        }

        if (showSponsorDialog) {
            SponsorDialog(
                initialType = sponsorDialogType,
                onDismiss = { showSponsorDialog = false },
            )
        }

        if (showUpdateDialog && updateResult != null) {
            val result = updateResult!!
            fun requestDownload(asset: AppUpdateChecker.UpdateAsset?) {
                if (result.destructivePolicy != null) {
                    pendingAsset = asset
                    legacyModules = if (result.destructivePolicy.removeLegacyProviders) {
                        AppModel.legacyProviderModulesToRemove()
                    } else emptyList()
                    showDestructiveConfirm = true
                } else {
                    val url = asset?.downloadUrl ?: result.downloadUrl
                    if (url == null) openUrl(result.releaseUrl) else scope.launch {
                        downloadAndInstallUpdate(
                            url = url,
                            fileName = asset?.name ?: result.assetName ?: "CPPlayer-${result.versionName}",
                            expectedSha256 = asset?.sha256 ?: result.assetSha256,
                            expectedSize = asset?.size ?: result.assetSize,
                            beforeInstall = { true },
                        )
                    }
                }
                showUpdateDialog = false
            }

            AppUpdateDialog(
                result = result,
                onDismiss = { showUpdateDialog = false },
                onDownload = { requestDownload(null) },
                onDownloadAsset = { requestDownload(it) },
            )
        }

        if (showDestructiveConfirm && updateResult?.destructivePolicy != null) {
            val result = updateResult!!
            val policy = result.destructivePolicy!!
            CpAlertDialog(
                onDismissRequest = { showDestructiveConfirm = false },
                title = { CpText(policy.title) },
                text = {
                    Column {
                        CpText(policy.message, maxLines = Int.MAX_VALUE)
                        Spacer(Modifier.height(10.dp))
                        if (legacyModules.isEmpty()) {
                            CpText(
                                s.legacyCleanupNone,
                                maxLines = Int.MAX_VALUE,
                            )
                        } else {
                            CpText(
                                s.legacyCleanupHint,
                                maxLines = Int.MAX_VALUE,
                            )
                            legacyModules.forEach {
                                CpText(
                                    "${it.name} · API V${it.apiVersion} · ${it.id}",
                                    maxLines = Int.MAX_VALUE,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        showDestructiveConfirm = false
                        val ids = legacyModules.map { it.id }.toSet()
                        val url = pendingAsset?.downloadUrl ?: result.downloadUrl
                        if (url == null) openUrl(result.releaseUrl) else scope.launch {
                            downloadAndInstallUpdate(
                                url = url,
                                fileName = pendingAsset?.name ?: result.assetName ?: "CPPlayer-${result.versionName}",
                                expectedSha256 = pendingAsset?.sha256 ?: result.assetSha256,
                                expectedSize = pendingAsset?.size ?: result.assetSize,
                                beforeInstall = {
                                    if (!policy.removeLegacyProviders || ids.isEmpty()) true
                                    else AppModel.scheduleLegacyProviderCleanup(ids, result.versionName) is BackendResult.Success
                                },
                            )
                        }
                    }) { CpText(s.updateConfirmDownload) }
                },
                dismissButton = {
                    TextButton(onClick = { showDestructiveConfirm = false }) { CpText(cpStrings().common.dismiss) }
                },
            )
        }
        if (showIntegrityWarning) {
            val failed = integrityResult
            CpAlertDialog(
                onDismissRequest = { showIntegrityWarning = false },
                title = { CpText(s.integrityWarningTitle) },
                text = {
                    Column {
                        CpText(s.integrityWarningBody, maxLines = Int.MAX_VALUE)
                        val local = failed.localSha256
                        val expected = failed.expectedSha256
                        if (!local.isNullOrBlank() && !expected.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            CpText(
                                s.integrityWarningHashes(local, expected),
                                maxLines = Int.MAX_VALUE,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showIntegrityWarning = false }) {
                        CpText(s.integrityWarningConfirm)
                    }
                },
            )
        }
    }
}

private fun integritySubtitle(result: IntegrityResult, s: cp.player.app.i18n.AboutStrings): String =
    when (result.status) {
        IntegrityStatus.VERIFIED -> s.integrityVerified
        IntegrityStatus.MISMATCH -> s.integrityMismatch
        IntegrityStatus.UNAVAILABLE -> s.integrityUnavailable
        IntegrityStatus.UNVERIFIED -> s.integrityUnverified
        IntegrityStatus.UNOFFICIAL -> s.integrityUnofficial
        IntegrityStatus.UNKNOWN -> s.integrityUnknown
    }

/**
 * 「关于」页顶部 Hero 区域：展示应用标识、版本号与更新日志入口。
 */
@Composable
private fun AboutHero(
    s: cp.player.app.i18n.AboutStrings,
    activeRepo: UpstreamRepository,
    unofficialLabel: String?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = CpSpacing.formRowHorizontal,
                end = CpSpacing.formRowHorizontal,
                top = CpSpacing.formVertical,
            ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CpText(
            text = "CPPlayer",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        CpText(
            text = AppVersion.fullVersion,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!unofficialLabel.isNullOrBlank()) {
            CpText(
                text = unofficialLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        CpText(
            text = s.appSubtitle,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(4.dp))
        // 内边距清零，让文字左边缘与上面的标题对齐 —— TextButton 默认有 12dp 横向内边距，
        // 直接用会让这一行比标题右缩 12dp，一眼看出没对齐。
        TextButton(
            onClick = { openUrl(activeRepo.releasePageUrl) },
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
        ) {
            CpText(s.changelog)
        }
    }
}
