package cp.player.app.ui.screen

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.auth.CookieLogin
import cp.player.app.i18n.AccountStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpIconSize
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface

/**
 * 未登录时的紧凑标题。
 *
 * 刻意不再放大卡片和 72dp 图标：登录页的主角是登录动作本身。大卡片只留给
 * 登录后的 [AccountHeroCard]，未登录时用「音源徽标 + 标题 + 权益说明 + 两个轻量入口」
 * 即可 —— 徽标让用户先确认「正在登录哪个音源」，这一步比什么都重要。
 */
@Composable
internal fun LoginCompactHeader(
    providerName: String?,
    onSwitchProvider: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
) {
    val s = cpStrings()
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!providerName.isNullOrBlank()) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.Extension, contentDescription = null, modifier = Modifier.size(CpIconSize.inline))
                    CpText(
                        text = providerName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        CpText(
            text = providerName?.let { s.account.loginAs(it) } ?: s.account.loginAccount,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
        )
        Spacer(Modifier.height(6.dp))
        CpText(
            text = s.account.loginBenefitsNote,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = Int.MAX_VALUE,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LoginHeaderPill(icon = Icons.Filled.SwapHoriz, label = s.account.switchProvider, onClick = onSwitchProvider)
            if (onOpenSettings != null) {
                LoginHeaderPill(icon = Icons.Filled.Tune, label = s.account.providerSettings, onClick = onOpenSettings)
            }
        }
    }
}

/** 未登录标题下的轻量入口胶囊（换音源 / 音源设置）。 */
@Composable
private fun LoginHeaderPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = cpNestedSurface(),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(CpIconSize.inline))
            CpText(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/**
 * 登录面板（通道切换器 + 当前通道表单）。
 *
 * 账号页未登录态、账号页「添加新账号」与引导登录步骤共用。标题、游客入口和
 * 状态提示由各自页面负责，这里只关心登录动作本身。
 *
 * @param wrapChannels 引导页里用可换行胶囊，避免内层横向滚动与 pager 抢手势。
 */
@Composable
internal fun AccountLoginPane(
    model: AccountScreenModel,
    modifier: Modifier = Modifier,
    wrapChannels: Boolean = false,
) {
    val method by model.method.collectAsState()
    val loginChannels by model.loginChannels.collectAsState()
    val isLoading by model.isLoading.collectAsState()
    val qrUrl by model.qrUrl.collectAsState()
    val isSavingQr by model.isSavingQr.collectAsState()
    val targetAppName by model.targetAppName.collectAsState()
    val targetAppInstalled by model.targetAppInstalled.collectAsState()
    val supportsCaptchaImage by model.supportsCaptchaImage.collectAsState()
    val defaultCountryCode by model.defaultCountryCode.collectAsState()
    val captchaImage by model.captchaImage.collectAsState()
    val imageCaptcha by model.imageCaptcha.collectAsState()
    val webviewRule by model.webviewRule.collectAsState()
    val webviewHosts by model.webviewHostDisclosure.collectAsState()
    val webviewInProgress by model.webviewInProgress.collectAsState()
    val webviewUnavailableUrl by model.webviewUnavailableUrl.collectAsState()

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var countryCode by rememberSaveable { mutableStateOf("") }
    var captcha by rememberSaveable { mutableStateOf("") }
    var cookieText by rememberSaveable { mutableStateOf("") }

    Column(modifier = modifier.fillMaxWidth()) {
        LoginChannelSelector(
            channels = loginChannels,
            selected = method,
            onSelect = { model.setChannel(it) },
            wrap = wrapChannels,
        )

        Spacer(Modifier.height(12.dp))

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cpCardSurface(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(CpSpacing.formRowHorizontal),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val normalizedCookie = CookieLogin.normalize(cookieText)

                when (method) {
                    LoginChannel.QR -> QrLoginPanel(
                        qrUrl = qrUrl,
                        isLoading = isLoading,
                        isSavingQr = isSavingQr,
                        targetAppName = targetAppName,
                        targetAppInstalled = targetAppInstalled,
                        onSaveQr = { model.saveQrCode() },
                        onOpenTargetApp = { model.openTargetApp() },
                        onRefresh = { model.fetchQrCode() },
                    )
                    LoginChannel.EMAIL -> EmailLoginPanel(
                        email = email,
                        onEmailChange = { email = it },
                        password = password,
                        onPasswordChange = { password = it },
                        isLoading = isLoading,
                        onSubmit = { model.loginEmail(email, password) },
                    )
                    LoginChannel.PHONE -> PhoneLoginPanel(
                        phone = phone,
                        onPhoneChange = { phone = it },
                        countryCode = countryCode,
                        onCountryCodeChange = { countryCode = it },
                        fixedCountryCode = defaultCountryCode,
                        captcha = captcha,
                        onCaptchaChange = { captcha = it },
                        isLoading = isLoading,
                        captchaImageUrl = captchaImage.takeIf { supportsCaptchaImage },
                        imageCaptcha = imageCaptcha,
                        onImageCaptchaChange = { model.imageCaptcha.value = it },
                        onRefreshCaptcha = { model.fetchCaptchaImage() },
                        onSendCaptcha = { model.sendCaptcha(phone, defaultCountryCode ?: countryCode) },
                        onSubmit = { useSmsCode ->
                            model.loginPhone(phone, captcha, useSmsCode, defaultCountryCode ?: countryCode)
                        },
                    )
                    LoginChannel.WEBVIEW -> WebViewLoginPanel(
                        hosts = webviewHosts,
                        localStorageKeys = webviewRule?.resolvedLocalStorageKeys.orEmpty(),
                        hasCustomScript = webviewRule?.resolvedCookieScript != null,
                        inProgress = webviewInProgress,
                        isLoading = isLoading,
                        unavailableUrl = webviewUnavailableUrl,
                        onStart = { model.startWebViewLogin() },
                        onCancel = { model.cancelWebViewLogin() },
                        onFallbackBrowser = { model.openWebViewFallbackInBrowser() },
                    )
                    LoginChannel.COOKIE -> CookieLoginPanel(
                        raw = cookieText,
                        onRawChange = { cookieText = it },
                        normalized = normalizedCookie,
                        isLoading = isLoading,
                        onSubmit = { model.loginWithCookie(cookieText) },
                    )
                }
            }
        }
    }
}

/**
 * M3E login channel selector: official connected ToggleButton group via CpViewSwitcher.
 * Compact mode stacks icon over label so 4 channels fit narrow widths without a nested scroller.
 */
@Composable
private fun LoginChannelSelector(
    channels: List<LoginChannel>,
    selected: LoginChannel,
    onSelect: (LoginChannel) -> Unit,
    wrap: Boolean = false,
) {
    val s = cpStrings()
    val items = channels.map { channel ->
        CpViewSwitcherItem(
            label = channel.labelOf(s),
            icon = when (channel) {
                LoginChannel.QR -> Icons.Filled.QrCode2
                LoginChannel.PHONE -> Icons.Filled.Phone
                LoginChannel.EMAIL -> Icons.Filled.Email
                LoginChannel.WEBVIEW -> Icons.Filled.Language
                LoginChannel.COOKIE -> Icons.Filled.Key
            },
        )
    }
    val selectedIndex = channels.indexOf(selected).coerceAtLeast(0)
    CpViewSwitcher(
        items = items,
        selectedIndex = selectedIndex,
        onSelect = { index -> channels.getOrNull(index)?.let(onSelect) },
        modifier = Modifier.fillMaxWidth(),
        compact = wrap || channels.size > 3,
        containerColor = cpCardSurface(),
    )
}

/**
 * 扫码登录面板。
 */
@Composable
private fun QrLoginPanel(
    qrUrl: String?,
    isLoading: Boolean,
    isSavingQr: Boolean = false,
    targetAppName: String?,
    targetAppInstalled: Boolean,
    onSaveQr: () -> Unit,
    onOpenTargetApp: () -> Unit,
    onRefresh: () -> Unit,
) {
    val s = cpStrings().account
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CpText(
            text = s.qrHint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))

        // 二维码白底容器：避免深色主题反色导致摄像头无法扫码
        Surface(
            color = Color.White,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .size(220.dp)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = MaterialTheme.shapes.large,
                ),
        ) {
            Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
                when {
                    isLoading -> CpLoadingIndicator(Modifier.size(44.dp))
                    qrUrl != null -> QrCodeImage(qrUrl, Modifier.size(200.dp))
                    else -> CpText(
                        s.qrLoadFailed,
                        // QR 容器固定为纯白纸底，使用固定深灰确保浅/深色主题下均有高对比度
                        color = Color(0xFF47464F),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onRefresh, enabled = !isLoading) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(CpIconSize.inline))
                Spacer(Modifier.width(6.dp))
                CpText(s.refreshQr)
            }
            if (qrUrl != null) {
                OutlinedButton(onClick = onSaveQr, enabled = !isLoading && !isSavingQr) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(CpIconSize.inline))
                    Spacer(Modifier.width(6.dp))
                    CpText(if (isSavingQr) s.savingQr else s.saveQr)
                }
            }
        }

        if (targetAppName != null) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onOpenTargetApp,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(CpIconSize.inline))
                Spacer(Modifier.width(8.dp))
                CpText(
                    if (targetAppInstalled) s.openApp(targetAppName) else s.installApp(targetAppName),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/**
 * 邮箱登录面板。
 */
@Composable
private fun EmailLoginPanel(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    isLoading: Boolean,
    onSubmit: () -> Unit,
) {
    val s = cpStrings().account
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = email,
            onValueChange = onEmailChange,
            label = { CpText(s.emailLabel) },
            leadingIcon = { Icon(Icons.Filled.Email, null) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = MaterialTheme.shapes.largeIncreased,
        )
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = { CpText(s.passwordLabel) },
            leadingIcon = { Icon(Icons.Filled.Lock, null) },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            shape = MaterialTheme.shapes.largeIncreased,
        )
        CpText(
            text = s.passwordNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        LoginSubmitButton(
            label = s.channelEmail,
            enabled = !isLoading && email.isNotBlank() && password.isNotBlank(),
            isLoading = isLoading,
            onClick = onSubmit,
        )
    }
}

/**
 * 手机号登录面板。
 */
@Composable
private fun PhoneLoginPanel(
    phone: String,
    onPhoneChange: (String) -> Unit,
    countryCode: String,
    onCountryCodeChange: (String) -> Unit,
    fixedCountryCode: String? = null,
    captcha: String,
    onCaptchaChange: (String) -> Unit,
    isLoading: Boolean,
    captchaImageUrl: String? = null,
    imageCaptcha: String = "",
    onImageCaptchaChange: (String) -> Unit = {},
    onRefreshCaptcha: () -> Unit = {},
    onSendCaptcha: () -> Unit,
    onSubmit: (useSmsCode: Boolean) -> Unit,
) {
    val s = cpStrings().account
    var useSmsCode by rememberSaveable { mutableStateOf(true) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(true to s.smsCodeLogin, false to s.passwordLogin).forEach { (sms, label) ->
                CpToggleChip(
                    checked = useSmsCode == sms,
                    onCheckedChange = { if (it) useSmsCode = sms },
                    label = label,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (fixedCountryCode == null) {
                OutlinedTextField(
                    value = countryCode,
                    onValueChange = { onCountryCodeChange(it.filter(Char::isDigit).take(4)) },
                    label = { CpText(s.countryCodeLabel) },
                    placeholder = { CpText("86") },
                    modifier = Modifier.width(110.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = MaterialTheme.shapes.largeIncreased,
                )
            }
            OutlinedTextField(
                value = phone,
                onValueChange = { onPhoneChange(it.filter(Char::isDigit)) },
                label = { CpText(s.phoneLabel) },
                leadingIcon = { Icon(Icons.Filled.Phone, null) },
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                shape = MaterialTheme.shapes.largeIncreased,
            )
        }
        if (captchaImageUrl != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = imageCaptcha,
                    onValueChange = onImageCaptchaChange,
                    label = { CpText(s.imageCaptchaLabel) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = MaterialTheme.shapes.largeIncreased,
                )
                Surface(
                    shape = MaterialTheme.shapes.largeIncreased,
                    color = cpNestedSurface(),
                    modifier = Modifier.width(110.dp).height(54.dp).clip(MaterialTheme.shapes.largeIncreased),
                ) {
                    AsyncImage(
                        model = captchaImageUrl,
                        contentDescription = s.imageCaptchaLabel,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                FilledTonalIconButton(
                    onClick = onRefreshCaptcha,
                    enabled = !isLoading,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = s.refreshCaptcha)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = captcha,
                onValueChange = onCaptchaChange,
                label = { CpText(if (useSmsCode) s.smsCodeLogin else s.passwordLabel) },
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (useSmsCode) KeyboardType.Number else KeyboardType.Password,
                ),
                visualTransformation = if (useSmsCode) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                shape = MaterialTheme.shapes.largeIncreased,
            )
            if (useSmsCode) {
                Button(
                    onClick = onSendCaptcha,
                    enabled = phone.isNotBlank() && !isLoading,
                    modifier = Modifier.height(54.dp),
                ) {
                    CpText(s.sendCaptcha)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        LoginSubmitButton(
            label = s.channelPhone,
            enabled = !isLoading && phone.isNotBlank() && captcha.isNotBlank(),
            isLoading = isLoading,
            onClick = { onSubmit(useSmsCode) },
        )
    }
}

/**
 * 受控 WebView / WebView2 独立窗口登录面板。
 */
@Composable
private fun WebViewLoginPanel(
    hosts: List<String>,
    localStorageKeys: List<String>,
    hasCustomScript: Boolean,
    inProgress: Boolean,
    isLoading: Boolean,
    unavailableUrl: String?,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFallbackBrowser: () -> Unit,
) {
    val s = cpStrings().account
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CpText(
            text = s.webviewIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = Int.MAX_VALUE,
        )
        if (hosts.isNotEmpty() || localStorageKeys.isNotEmpty() || hasCustomScript) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = cpNestedSurface(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (hosts.isNotEmpty()) {
                        CpText(
                            text = s.webviewHostsDisclosure(hosts.joinToString(", ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = Int.MAX_VALUE,
                        )
                    }
                    if (localStorageKeys.isNotEmpty()) {
                        CpText(
                            text = s.webviewStorageDisclosure(localStorageKeys.joinToString(", ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = Int.MAX_VALUE,
                        )
                    }
                    if (hasCustomScript) {
                        CpText(
                            text = s.webviewScriptDisclosure,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = Int.MAX_VALUE,
                        )
                    }
                }
            }
        }
        if (inProgress) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                CpLoadingIndicator(Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                CpText(s.webviewCancelButton)
            }
        } else {
            LoginSubmitButton(
                label = s.webviewOpenButton,
                enabled = !isLoading,
                isLoading = isLoading,
                onClick = onStart,
            )
        }
        if (unavailableUrl != null) {
            OutlinedButton(
                onClick = onFallbackBrowser,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(CpIconSize.inline))
                Spacer(Modifier.width(8.dp))
                CpText(s.webviewOpenInBrowserFallback)
            }
        }
        CpText(
            text = s.webviewFallbackHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = Int.MAX_VALUE,
        )
    }
}

/**
 * Cookie 登录面板。
 */
@Composable
private fun CookieLoginPanel(
    raw: String,
    onRawChange: (String) -> Unit,
    normalized: String?,
    isLoading: Boolean,
    onSubmit: () -> Unit,
) {
    val s = cpStrings().account
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CookieLoginForm(raw = raw, onRawChange = onRawChange, normalized = normalized)
        LoginSubmitButton(
            label = s.channelCookie,
            enabled = !isLoading && normalized != null,
            isLoading = isLoading,
            onClick = onSubmit,
        )
    }
}

/** 登录表单共用的全宽主提交按钮。 */
@Composable
private fun LoginSubmitButton(
    label: String,
    enabled: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
) {
    val s = cpStrings().account
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        if (isLoading) {
            CpLoadingIndicator(Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            CpText(s.loggingIn)
        } else {
            CpText(label, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/**
 * 供测试与外部调用的 Cookie 登录表单。
 */
@Composable
internal fun CookieLoginForm(
    raw: String,
    onRawChange: (String) -> Unit,
    normalized: String?,
) {
    val s = cpStrings().account
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = raw,
            onValueChange = onRawChange,
            label = { CpText(s.cookieLabel) },
            leadingIcon = { Icon(Icons.Filled.Key, null) },
            placeholder = { CpText(s.cookiePlaceholder) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp),
            minLines = 3,
            maxLines = 6,
            singleLine = false,
            shape = MaterialTheme.shapes.extraLarge,
            isError = raw.isNotBlank() && normalized == null,
            // 提示里有「没解析出任何 name=value」这类完整诊断 + 已识别的字段清单，
            // 单行会把原因裁掉，用户只能看到结果看不到为什么。
            supportingText = { CpText(cookieHint(s, raw, normalized), maxLines = Int.MAX_VALUE) },
        )
        CpText(
            text = s.cookieHowTo,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // 这是「怎么获取 Cookie」的完整步骤（F12 → Network → 复制请求头），
            // 单行只剩开头一句，等于没有教程。
            maxLines = Int.MAX_VALUE,
        )
    }
}

private fun cookieHint(strings: AccountStrings, raw: String, normalized: String?): String = when {
    raw.isBlank() -> strings.cookieHintEmpty
    normalized == null -> strings.cookieHintUnparsed
    CookieLogin.isSingleToken(normalized) ->
        strings.cookieTokenAccepted + CookieLogin.mask(normalized)
    !CookieLogin.hasSessionKey(normalized) ->
        strings.cookieNoSessionKey(cookieFieldCount(normalized))
    else -> {
        val masked = CookieLogin.mask(normalized)
        strings.cookieRecognized(cookieFieldCount(normalized)) +
            masked.take(120) + if (masked.length > 120) "…" else ""
    }
}

private fun cookieFieldCount(normalized: String): Int =
    normalized.split(';').count { it.contains('=') }
