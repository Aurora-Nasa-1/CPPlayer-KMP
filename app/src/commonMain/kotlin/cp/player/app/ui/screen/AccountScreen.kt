package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cp.player.app.AppModel
import cp.player.app.auth.AccountStore
import cp.player.app.i18n.AccountStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpAvatar
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpIconSize
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.PluginIconWithDownloadProgress
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.bentoOutline
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.settingsRowHighlightContent
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.formatExpiryDate
import cp.player.app.ui.util.remainingDaysUntil
import cp.player.core.util.currentTimeMillis
import cp.player.sdk.RecoveryAction
import kotlinx.coroutines.delay

/**
 * 账号与登录界面（遵循 Material 3 Expressive 规范重构）。
 *
 * ### 界面清晰分流设计
 *
 * 1. **未登录态（专为登录设计）**：
 *    - 欢迎引导 Hero：展示当前音源品牌信息与登录权益说明，摒弃冰冷的灰色假人头。
 *    - M3E 分段登录通道切换器：横向胶囊切换（扫码 / 手机号 / 邮箱 / Cookie），当前音源支持的方式一目了然。
 *    - 沉浸式登录面板：
 *      - 扫码登录：高对比度白色圆角底板，实时轮询状态徽标，支持刷新、保存相册；
 *        点「打开 客户端 App」跳转前会**自动把当前二维码存一份到相册**（同一张只存一次），
 *        因为跳走之后登录页上的二维码就看不见了。
 *      - 手机号登录：输入框 + 图形验证码（按需）+ 短信验证码 + 全宽主登录按钮。
 *      - 邮箱登录：邮箱 + 密码（密码隐藏遮罩）+ 全宽主登录按钮。
 *      - Cookie 登录：多行文本框带实时清洗识别校验与安全脱敏回显。
 *    - 底部辅助入口：游客模式体验与切换音源入口。
 *
 * 2. **已登录态（账号与个人中心）**：
 *    - M3E 个人信息卡片：圆角头像、加粗昵称、音源徽标与 UID、个人主页与私信快捷入口。
 *    - 已保存账号管理：多账号列表，当前登录项高亮指示，支持一键平滑切号与二次确认移除。
 *    - 添加新账号：可折叠展开的登录面板，保持多账号流程自洽。
 *    - 音源服务信息卡片：展示当前音源状态，支持便捷换源。
 *    - 危险操作区：符合破坏性操作规范的登出按钮，配备二次确认保护。
 *
 * 3. **无用与晦涩设置清理**：
 *    - 移除暴露内部技术细节的「音源账号隔离」设置开关与说明，音源底层自动隔离保持默认良好运作，不在界面滋扰用户。
 */
class AccountScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val model = pageModel { AccountScreenModel(s.account) }
        val provider by model.activeProvider.collectAsState()
        val profile by AppModel.userProfileFlow.collectAsState()
        val isLogged by model.isLogged.collectAsState()
        val isLoading by model.isLoading.collectAsState()
        val message by model.message.collectAsState()
        val verifyUrl by model.verifyUrl.collectAsState()
        val recovery by model.recovery.collectAsState()
        val canRetry by model.canRetry.collectAsState()
        val qrRestored by model.qrRestored.collectAsState()
        val accounts by model.accounts.collectAsState()
        val showForm by model.showForm.collectAsState()
        val pendingQrAuth by model.pendingQrAuth.collectAsState()
        val webWaitState by model.webWaitState.collectAsState()
        val showScanSheet by model.showScanSheet.collectAsState()

        val confirm = rememberConfirmState()
        @Suppress("DEPRECATION")
        val clipboardManager = LocalClipboardManager.current

        val topBarSubtitle = if (isLogged) {
            listOfNotNull(
                provider?.name?.takeIf { it.isNotBlank() },
                profile?.nickname?.takeIf { it.isNotBlank() },
            ).joinToString(" · ").takeIf { it.isNotBlank() }
        } else {
            provider?.let { s.account.providerMeta(it.type.name, it.version) }
        }

        CpRouteScaffold(
            title = if (isLogged) {
                s.account.screenTitle
            } else {
                provider?.name?.let { s.account.loginAs(it) } ?: s.account.loginMethod
            },
            subtitle = topBarSubtitle,
            appBarStyle = CpAppBarStyle.MediumFlexible,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                // 状态消息提醒
                message?.let {
                    SettingsNote(it, color = MaterialTheme.colorScheme.primary)
                }

                recovery?.let { hint ->
                    val currentProvider = provider
                    val schema = currentProvider?.settingsSchema?.takeIf { it.isNotEmpty() }
                    RecoveryHintCard(
                        model = model,
                        action = hint.action,
                        retryAfterMs = hint.retryAfterMs,
                        canRetry = canRetry,
                        onOpenSettings = if (currentProvider != null && schema != null) {
                            {
                                model.clearRecovery()
                                navigator.push(AppRoute.ProviderCustomSettings(currentProvider.id, currentProvider.name, schema))
                            }
                        } else null,
                        onNavigate = { navigator.push(it) },
                    )
                }

                verifyUrl?.let { url ->
                    SecurityVerificationCard(
                        verifyUrl = url,
                        onOpenWebview = { model.openVerifyUrl() },
                        onDismiss = { model.clearVerifyUrl() },
                        onCopyUrl = {
                            clipboardManager.setText(AnnotatedString(url))
                            model.message.value = s.account.verifyCopied
                        },
                    )
                }

                webWaitState?.let { wait ->
                    AuthorizedWebWaitCard(
                        state = wait,
                        onReopen = { model.reopenWebWaitInBrowser() },
                        onComplete = { model.completeWebWaitManually() },
                        onCancel = { model.cancelWebWait() },
                    )
                }

                if (qrRestored && (!isLogged || showForm)) {
                    SettingsNote(s.account.qrRestored, emphasis = SettingsNoteEmphasis.WARNING)
                }

                if (!isLogged) {
                    // ================= 未登录态：明确为登录界面 =================
                    val currentProvider = provider
                    val schema = currentProvider?.settingsSchema
                    LoginCompactHeader(
                        providerName = currentProvider?.name,
                        onSwitchProvider = { navigator.push(AppRoute.PluginHub()) },
                        onOpenSettings = if (currentProvider != null && !schema.isNullOrEmpty()) {
                            { navigator.push(AppRoute.ProviderCustomSettings(currentProvider.id, currentProvider.name, schema)) }
                        } else null,
                    )

                    Spacer(Modifier.height(8.dp))

                    AccountLoginPane(model)

                    Spacer(Modifier.height(12.dp))

                    // 底部辅助入口：游客登录。做成整行描边按钮而不是纯文字链接 ——
                    // 「先不登录」是一个**决定**，得有一个像按钮的落点，用户才敢点。
                    OutlinedButton(
                        onClick = { model.loginAnonymous() },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(CpIconSize.inline))
                        Spacer(Modifier.width(8.dp))
                        CpText(text = s.account.guestLogin, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                } else {
                    // ================= 已登录态：明确为账号与个人中心 =================
                    profile?.let { me ->
                        AccountHeroCard(
                            nickname = me.nickname,
                            avatarUrl = me.avatarUrl,
                            uid = me.resourceId,
                            providerName = provider?.name ?: s.account.currentProvider,
                            accountType = me.accountType,
                            expiresAtEpochMs = me.expiresAtEpochMs,
                            onOpenProfile = { navigator.push(AppRoute.UserProfile(me.uid, me.nickname, me.resourceId)) },
                            onOpenMessages = { navigator.push(AppRoute.Messages) },
                        )
                    }

                    // 扫一扫授权其他设备（支持相机、选图、粘贴链接）
                    SettingsSection("扫一扫授权") {
                        SettingsClickItem(
                            title = "扫描二维码",
                            subtitle = if (model.canCameraScan) {
                                "使用相机扫码、从相册选图或粘贴链接，为其他设备授权登录"
                            } else {
                                "选择二维码图片或粘贴链接，为其他设备授权登录"
                            },
                            icon = Icons.Filled.QrCodeScanner,
                            index = 0,
                            total = 1,
                            onClick = { model.openScanSheet() },
                            trailingContent = {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(CpIconSize.inline),
                                )
                            },
                        )
                    }

                    // 已保存账号列表
                    SettingsSection(
                        s.account.accountsOf(provider?.name ?: s.account.currentProvider),
                    ) {
                        val activeUid = AccountStore.activeUid(model.providerId())
                            ?: profile?.resourceId

                        accounts.forEachIndexed { index, account ->
                            val isActive = account.uid == activeUid
                            val trailingTint = if (isActive) {
                                settingsRowHighlightContent()
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }

                            SettingsClickItem(
                                title = account.nickname.ifBlank { s.account.unknownAccount },
                                subtitle = buildString {
                                    append(s.account.accountId(account.uid))
                                    val accountType = account.accountType?.takeIf { it.isNotBlank() }
                                    if (accountType != null) {
                                        append(" · ")
                                        append(accountType)
                                    }
                                    account.expiresAtEpochMs?.let(::formatExpiryDate)?.takeIf { it.isNotEmpty() }?.let {
                                        append(" · ")
                                        append(s.account.expiresOnDate(it))
                                    }
                                    if (isActive) append(s.account.activeSuffix)
                                },
                                index = index,
                                total = accounts.size + if (!showForm) 1 else 0,
                                selected = isActive,
                                mergeSemantics = false,
                                leadingContent = {
                                    CpAvatar(url = account.avatarUrl, size = 40.dp, shapeKey = account.uid)
                                },
                                onClick = {
                                    if (!isActive) model.switchAccount(account)
                                },
                                trailingContent = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isActive) {
                                            Icon(
                                                Icons.Filled.CheckCircle,
                                                contentDescription = s.account.currentlyLoggedIn,
                                                tint = trailingTint,
                                                modifier = Modifier.size(CpIconSize.list),
                                            )
                                        }
                                        IconButton(onClick = {
                                            confirm.request(
                                                title = s.account.removeAccount,
                                                message = s.account.removeAccountMessage(account.nickname) +
                                                    if (AccountStore.activeUid(model.providerId()) == account.uid) {
                                                        s.account.removeAccountActiveNote
                                                    } else {
                                                        s.account.removeAccountSavedNote
                                                    },
                                                confirmLabel = s.account.removeLabel,
                                                onConfirm = { model.removeAccount(account) },
                                            )
                                        }) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = s.account.removeAccount,
                                                tint = trailingTint,
                                                modifier = Modifier.size(CpIconSize.inline),
                                            )
                                        }
                                    }
                                },
                            )
                        }

                        if (!showForm) {
                            SettingsClickItem(
                                title = s.account.addAccount,
                                subtitle = s.account.addAccountNote,
                                icon = Icons.Filled.Add,
                                index = accounts.size,
                                total = accounts.size + 1,
                                onClick = { model.startAddAccount() },
                            )
                        }
                    }

                    // 展开的「添加新账号」面板
                    AnimatedVisibility(
                        visible = showForm,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = CpSpacing.formRowHorizontal, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CpText(
                                    s.account.addAccount,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                TextButton(onClick = { model.cancelAddAccount() }) {
                                    CpText(s.player.collapse)
                                }
                            }

                            AccountLoginPane(model)
                        }
                    }

                    // 当前音源信息
                    val hasCustomConfig = !provider?.settingsSchema.isNullOrEmpty()
                    val providerTotalItems = if (hasCustomConfig) 2 else 1
                    SettingsSection(s.account.currentProvider) {
                        SettingsClickItem(
                            title = provider?.name ?: s.account.noProvider,
                            subtitle = provider?.let { s.account.providerMeta(it.type.name, it.version) }
                                ?: s.account.noProviderNote,
                            leadingContent = {
                                PluginIconWithDownloadProgress(
                                    icon = provider?.icon,
                                    size = 40.dp,
                                    fallbackIcon = Icons.Filled.Extension,
                                    versionHint = provider?.version,
                                )
                            },
                            index = 0,
                            total = providerTotalItems,
                            onClick = { navigator.push(AppRoute.PluginHub()) },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CpText(
                                        s.account.switchProvider,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(CpIconSize.inline),
                                    )
                                }
                            },
                        )
                        val currentProvider = provider
                        if (hasCustomConfig && currentProvider != null) {
                            val schema = currentProvider.settingsSchema!!
                            SettingsClickItem(
                                title = s.account.providerCustomSettings,
                                subtitle = s.account.providerCustomSettingsNote(currentProvider.name),
                                icon = Icons.Filled.Tune,
                                index = 1,
                                total = providerTotalItems,
                                onClick = {
                                    navigator.push(AppRoute.ProviderCustomSettings(currentProvider.id, currentProvider.name, schema))
                                },
                                trailingContent = {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(CpIconSize.inline),
                                    )
                                },
                            )
                        }
                    }

                    // 账号退出操作
                    SettingsSection(s.account.sectionAccountActions) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.large)
                                .clickable {
                                    confirm.request(
                                        title = s.account.logout,
                                        message = s.account.logoutNote,
                                        confirmLabel = s.account.logout,
                                        destructive = true,
                                        onConfirm = { model.logout() },
                                    )
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = CpSpacing.formRowHorizontal,
                                        vertical = CpSpacing.formRowVertical + 4.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(CpIconSize.inline),
                                )
                                Spacer(Modifier.width(8.dp))
                                CpText(
                                    s.account.logout,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showScanSheet) {
            QrScanActionDialog(
                canCameraScan = model.canCameraScan,
                onCameraScan = { model.startCameraQrScan() },
                onPickImage = { model.pickQrImageAndScan() },
                onSubmitText = { model.submitPastedQrPayload(it) },
                onDismiss = { model.closeScanSheet() },
            )
        }

        pendingQrAuth?.let { pending ->
            PendingQrAuthDialog(
                pending = pending,
                currentAccountName = profile?.nickname?.takeIf { it.isNotBlank() } ?: provider?.name.orEmpty(),
                onConfirm = { model.confirmPendingQrAuth() },
                onCopyRaw = {
                    clipboardManager.setText(AnnotatedString(pending.rawPayload))
                    model.message.value = "已复制二维码内容"
                },
                onDismiss = { model.dismissPendingQrAuth() },
            )
        }

        CpConfirmHost(confirm)
    }
}

@Composable
private fun AuthorizedWebWaitCard(
    state: cp.player.app.presentation.account.AccountPresenter.WebWaitState,
    onReopen: () -> Unit,
    onComplete: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(CpSpacing.formRowHorizontal),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Filled.Language,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(CpIconSize.inline),
                )
                CpText(
                    text = state.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (state.host.isNotBlank()) {
                CpText(
                    text = "目标域: ${state.host}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                )
            }
            CpText(
                text = state.statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = onComplete) {
                    CpText("我已完成")
                }
                OutlinedButton(onClick = onReopen) {
                    CpText(if (state.fallbackBrowserOnly) "打开浏览器" else "重新打开")
                }
                TextButton(onClick = onCancel) {
                    CpText("取消")
                }
            }
        }
    }
}

@Composable
private fun QrScanActionDialog(
    canCameraScan: Boolean,
    onCameraScan: () -> Unit,
    onPickImage: () -> Unit,
    onSubmitText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pasted by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText("扫一扫授权") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canCameraScan) {
                    Button(onClick = onCameraScan, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(CpIconSize.inline))
                        Spacer(Modifier.width(8.dp))
                        CpText("使用相机扫码")
                    }
                }
                OutlinedButton(onClick = onPickImage, modifier = Modifier.fillMaxWidth()) {
                    CpText(if (canCameraScan) "从相册选择二维码图片" else "选择本地二维码图片")
                }
                OutlinedTextField(
                    value = pasted,
                    onValueChange = { pasted = it },
                    label = { CpText("或粘贴二维码链接 / 文本") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmitText(pasted) },
                enabled = pasted.isNotBlank(),
            ) {
                CpText("解析")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                CpText("取消")
            }
        },
    )
}

@Composable
private fun PendingQrAuthDialog(
    pending: cp.player.app.presentation.account.AccountPresenter.PendingQrAuthorization,
    currentAccountName: String,
    onConfirm: () -> Unit,
    onCopyRaw: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(pending.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pending.isUnknown) {
                    CpText("该二维码不在受信任授权白名单中，不会自动跳转或携带登录态。")
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = cpNestedSurface(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        CpText(
                            text = pending.rawPayload,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                } else {
                    CpText("目标域名：${pending.targetHost}")
                    if (currentAccountName.isNotBlank()) {
                        CpText("当前账号：$currentAccountName")
                    }
                    CpText(
                        text = if (pending.injectCookie) {
                            "点击确认后将在受控网页中临时携带当前账号登录态，由你在官方页面完成确认；关闭后立即清理。"
                        } else {
                            "点击确认后将打开官方确认页等待完成（当前未注入登录 Cookie，可在页面中手动核验）。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (pending.isUnknown) {
                TextButton(onClick = onCopyRaw) { CpText("复制内容") }
            } else {
                Button(onClick = onConfirm) { CpText("进入网页确认") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { CpText(if (pending.isUnknown) "关闭" else "取消") }
        },
    )
}

/** 认证失败或需要人工恢复操作时的提示卡片。 */
@Composable
private fun RecoveryHintCard(
    model: AccountScreenModel,
    action: String,
    retryAfterMs: Long?,
    canRetry: Boolean,
    onOpenSettings: (() -> Unit)?,
    onNavigate: (AppRoute) -> Unit,
) {
    val s = cpStrings().account
    var remaining by remember(action, retryAfterMs) {
        mutableStateOf(((retryAfterMs ?: 0L) / 1000).toInt())
    }
    LaunchedEffect(action, retryAfterMs) {
        while (remaining > 0) {
            delay(1000)
            remaining--
        }
    }
    val actionLabel = when (action) {
        RecoveryAction.RELOGIN -> s.recoveryRelogin
        RecoveryAction.OPEN_SETTINGS -> s.recoveryOpenSettings
        RecoveryAction.SWITCH_QUALITY -> s.recoverySwitchQuality
        RecoveryAction.UPDATE_PROVIDER -> s.recoveryUpdateProvider
        RecoveryAction.RETRY_LATER -> s.recoveryRetryLater
        else -> s.pleaseRetry
    }
    val primaryAction: (() -> Unit)? = when (action) {
        RecoveryAction.RELOGIN -> { { model.clearRecovery(); model.startAddAccount() } }
        RecoveryAction.OPEN_SETTINGS -> onOpenSettings
        RecoveryAction.SWITCH_QUALITY -> { { model.clearRecovery(); onNavigate(AppRoute.PlaybackSettings()) } }
        RecoveryAction.UPDATE_PROVIDER -> { { model.clearRecovery(); onNavigate(AppRoute.PluginHub(AppRoute.PluginHubSection.Updates)) } }
        RecoveryAction.RETRY_LATER -> { { model.retryLastAuth() } }
        else -> null
    }
    val primaryEnabled = action != RecoveryAction.RETRY_LATER || (canRetry && remaining <= 0)
    val primaryLabel = when {
        action != RecoveryAction.RETRY_LATER -> actionLabel
        remaining > 0 -> "${s.recoveryRetryNow} (${remaining}s)"
        else -> s.recoveryRetryNow
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(s.recoveryHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(actionLabel, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (primaryAction != null) {
                    OutlinedButton(enabled = primaryEnabled, onClick = primaryAction) { Text(primaryLabel) }
                }
                OutlinedButton(onClick = { model.clearRecovery() }) { Text(s.recoveryDismiss) }
            }
        }
    }
}

/**
 * 安全验证/风控挑战提示卡片。
 * 支持直接唤起系统 WebView / 外部浏览器完成人机或安全核验，并支持复制验证链接。
 */
@Composable
internal fun SecurityVerificationCard(
    verifyUrl: String,
    onOpenWebview: () -> Unit,
    onDismiss: () -> Unit,
    onCopyUrl: () -> Unit,
) {
    val s = cpStrings().account
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(CpSpacing.formRowHorizontal),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Filled.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(22.dp),
                )
                CpText(
                    text = s.verifyRequiredTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = s.clearVerify,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            CpText(
                text = s.verifyUrlHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onOpenWebview, modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(Icons.Filled.Language, null, Modifier.size(CpIconSize.inline))
                    Spacer(Modifier.width(6.dp))
                    CpText(s.openVerifyUrl)
                }
                OutlinedButton(onClick = onCopyUrl, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(CpIconSize.inline))
                    Spacer(Modifier.width(4.dp))
                    CpText(s.copyVerifyUrl)
                }
            }
        }
    }
}

/**
 * 已登录状态下的 M3E 个人信息 Hero 卡片。
 */
@Composable
private fun AccountHeroCard(
    nickname: String?,
    avatarUrl: String?,
    uid: String?,
    providerName: String,
    accountType: String?,
    expiresAtEpochMs: Long?,
    onOpenProfile: () -> Unit,
    onOpenMessages: () -> Unit,
) {
    val s = cpStrings()
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                CpAvatar(
                    url = avatarUrl,
                    size = 88.dp,
                    shapeKey = uid,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            CpText(
                text = nickname.orEmpty().ifBlank { s.account.loggedIn },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(4.dp))

            Surface(
                shape = CircleShape,
                color = cpNestedSurface(),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                CpText(
                    text = buildString {
                        append(providerName)
                        if (uid != null) {
                            append(" · ")
                            append(s.account.accountId(uid))
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            val normalizedType = accountType?.takeIf { it.isNotBlank() }
            val validExpiresAtMs = expiresAtEpochMs?.takeIf { it >= 0L }
            if (normalizedType != null || validExpiresAtMs != null) {
                var nowEpochMs by remember(validExpiresAtMs) { mutableStateOf(currentTimeMillis()) }
                LaunchedEffect(validExpiresAtMs) {
                    if (validExpiresAtMs != null) {
                        while (nowEpochMs < validExpiresAtMs) {
                            delay((validExpiresAtMs - nowEpochMs).coerceAtMost(60_000L))
                            nowEpochMs = currentTimeMillis()
                        }
                    }
                }
                val remainingDays = validExpiresAtMs?.let { remainingDaysUntil(it, nowEpochMs) }
                val formattedExpiry = validExpiresAtMs?.let { formatExpiryDate(it).takeIf { d -> d.isNotEmpty() } }
                val isExpired = remainingDays == 0
                val isExpiringSoon = remainingDays != null && remainingDays in 1..7

                val (badgeContainerColor, badgeContentColor) = when {
                    isExpired -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    isExpiringSoon -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                }

                Spacer(Modifier.height(10.dp))

                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = cpNestedSurface(),
                    border = bentoOutline(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = badgeContainerColor,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.WorkspacePremium,
                                    contentDescription = null,
                                    tint = badgeContentColor,
                                    modifier = Modifier.size(CpIconSize.list),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            CpText(
                                text = normalizedType ?: s.account.accountTypeDefault,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val secondaryText = when {
                                formattedExpiry != null && isExpired -> s.account.expiredOnDate(formattedExpiry)
                                formattedExpiry != null -> s.account.expiresOnDate(formattedExpiry)
                                else -> s.account.accountTierNote
                            }
                            CpText(
                                text = secondaryText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (remainingDays != null) {
                            val statusText = when {
                                isExpired -> s.account.expiryStatusExpired
                                isExpiringSoon -> s.account.expiryRemainingDays(remainingDays)
                                else -> s.account.expiryStatusActive
                            }
                            Surface(shape = CircleShape, color = badgeContainerColor) {
                                CpText(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeContentColor,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(
                    Triple(Icons.Filled.Person, s.account.myProfile, onOpenProfile),
                    Triple(Icons.AutoMirrored.Filled.Message, s.account.messages, onOpenMessages),
                ).forEach { (icon, label, onClick) ->
                    FilledTonalButton(
                        onClick = onClick,
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(CpIconSize.inline))
                        Spacer(Modifier.width(6.dp))
                        CpText(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

/** 账号页的 Voyager 适配层（Thin Adapter）。状态机在 [cp.player.app.presentation.account.AccountPresenter]。 */
class AccountScreenModel(account: AccountStrings) : ViewModel() {
    private val presenter = cp.player.app.presentation.account.AccountPresenter(
        account = account,
        scope = viewModelScope,
        qrPngBytes = ::qrCodePngBytes,
    )

    val activeProvider get() = presenter.activeProvider
    val isLoading get() = presenter.isLoading
    val isSavingQr get() = presenter.isSavingQr
    val isLogged get() = presenter.isLogged
    val message get() = presenter.message
    val qrUrl get() = presenter.qrUrl
    val qrImgBase64 get() = presenter.qrImgBase64
    val qrRestored get() = presenter.qrRestored
    val targetAppName get() = presenter.targetAppName
    val targetAppInstalled get() = presenter.targetAppInstalled
    val accounts get() = presenter.accounts
    val method get() = presenter.method
    val showForm get() = presenter.showForm
    val loginChannels get() = presenter.loginChannels
    val supportsCaptchaImage get() = presenter.supportsCaptchaImage
    val defaultCountryCode get() = presenter.defaultCountryCode
    val captchaImage get() = presenter.captchaImage
    val imageCaptcha get() = presenter.imageCaptcha
    val verifyUrl get() = presenter.verifyUrl
    val webviewRule get() = presenter.webviewRule
    val webviewHostDisclosure get() = presenter.webviewHostDisclosure
    val webviewInProgress get() = presenter.webviewInProgress
    val webviewUnavailableUrl get() = presenter.webviewUnavailableUrl
    val canCameraScan: Boolean get() = presenter.canCameraScan
    val pendingQrAuth get() = presenter.pendingQrAuth
    val webWaitState get() = presenter.webWaitState
    val showScanSheet get() = presenter.showScanSheet
    val recovery get() = presenter.recovery
    val canRetry get() = presenter.canRetry

    fun providerId(): String = presenter.providerId()
    fun setChannel(channel: LoginChannel) = presenter.setChannel(channel)
    fun openVerifyUrl() = presenter.openVerifyUrl()
    fun clearVerifyUrl() = presenter.clearVerifyUrl()
    fun startWebViewLogin() = presenter.startWebViewLogin()
    fun cancelWebViewLogin() = presenter.cancelWebViewLogin()
    fun openWebViewFallbackInBrowser() = presenter.openWebViewFallbackInBrowser()
    fun openScanSheet() = presenter.openScanSheet()
    fun closeScanSheet() = presenter.closeScanSheet()
    fun startCameraQrScan() = presenter.startCameraQrScan()
    fun pickQrImageAndScan() = presenter.pickQrImageAndScan()
    fun submitPastedQrPayload(raw: String) = presenter.submitPastedQrPayload(raw)
    fun confirmPendingQrAuth() = presenter.confirmPendingQrAuth()
    fun dismissPendingQrAuth() = presenter.dismissPendingQrAuth()
    fun reopenWebWaitInBrowser() = presenter.reopenWebWaitInBrowser()
    fun completeWebWaitManually() = presenter.completeWebWaitManually()
    fun cancelWebWait() = presenter.cancelWebWait()
    fun retryLastAuth() = presenter.retryLast()
    fun clearRecovery() = presenter.clearRecovery()
    fun fetchCaptchaImage() = presenter.fetchCaptchaImage()
    fun startAddAccount() = presenter.startAddAccount()
    fun cancelAddAccount() = presenter.cancelAddAccount()
    fun fetchQrCode() = presenter.fetchQrCode()
    fun loginEmail(email: String, password: String) = presenter.loginEmail(email, password)
    fun loginPhone(phone: String, codeOrPass: String, useSmsCode: Boolean, countryCode: String? = null) =
        presenter.loginPhone(phone, codeOrPass, useSmsCode, countryCode)
    fun loginWithCookie(raw: String) = presenter.loginWithCookie(raw)
    fun sendCaptcha(phone: String, countryCode: String? = null) = presenter.sendCaptcha(phone, countryCode)
    fun loginAnonymous() = presenter.loginAnonymous()
    fun switchAccount(account: AccountStore.SavedAccount) = presenter.switchAccount(account)
    fun removeAccount(account: AccountStore.SavedAccount) = presenter.removeAccount(account)
    fun logout() = presenter.logout()
    fun saveQrCode() = presenter.saveQrCode()
    fun openTargetApp() = presenter.openTargetApp()
}

typealias LoginChannel = cp.player.app.presentation.account.LoginChannel
