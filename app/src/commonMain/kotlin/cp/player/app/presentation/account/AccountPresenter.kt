package cp.player.app.presentation.account

import cp.player.app.AppModel
import cp.player.app.auth.AccountStore
import cp.player.app.auth.CookieLogin
import cp.player.app.auth.ParsedQrPayload
import cp.player.app.auth.QrAutoSaveTracker
import cp.player.app.auth.QrLoginSession
import cp.player.app.auth.QrLoginStore
import cp.player.app.auth.QrPayloadRouter
import cp.player.app.auth.WebViewCookieCollector
import cp.player.app.i18n.AccountStrings
import cp.player.app.i18n.CpStrings
import cp.player.app.platform.AuthorizedWebWaitRequest
import cp.player.app.platform.AuthorizedWebWaitResult
import cp.player.app.platform.ImageSaveResult
import cp.player.app.platform.QrScanCaptureResult
import cp.player.app.platform.WebViewLoginMode
import cp.player.app.platform.WebViewLoginRequest
import cp.player.app.platform.WebViewLoginResult
import cp.player.app.platform.decodeQrCodeFromImageFile
import cp.player.app.platform.isPackageInstalled
import cp.player.app.platform.launchAuthorizedWebWait
import cp.player.app.platform.launchWebViewLogin
import cp.player.app.platform.openTargetApp
import cp.player.app.platform.openUrl
import cp.player.app.platform.openWebview
import cp.player.app.platform.saveImageToLocal
import cp.player.app.platform.saveQrCodeToGallery
import cp.player.app.platform.scanQrCodeWithCamera
import cp.player.app.platform.supportsCameraQrScan
import cp.player.app.repository.LoginSessionCheck
import cp.player.app.repository.QrStatusKind
import cp.player.app.repository.toLoginSessionCheck
import cp.player.core.BackendResult
import cp.player.core.provider.ProviderCapability
import cp.player.core.provider.ProviderWebViewLoginRule
import cp.player.sdk.RecoveryAction
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.runCatchingExceptCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.io.encoding.Base64

private fun decodeBase64Image(raw: String): ByteArray? = runCatching {
    Base64.decode(raw.substringAfter("base64,").trim())
}.getOrNull()

/**
 * 账号与登录 ScreenModel。
 */
class AccountPresenter(
    private val account: AccountStrings,
    val scope: CoroutineScope,
    private val qrPngBytes: (String) -> ByteArray? = { null },
) {
    val activeProvider: StateFlow<cp.player.core.provider.BackendProvider?> = AppModel.activeProviderFlow
    val isLoading = MutableStateFlow(false)
    val isSavingQr = MutableStateFlow(false)
    val isLogged = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val qrUrl = MutableStateFlow<String?>(null)
    val qrImgBase64 = MutableStateFlow<String?>(null)
    val qrRestored = MutableStateFlow(false)
    val targetAppName = MutableStateFlow<String?>(null)
    val targetAppInstalled = MutableStateFlow(false)
    val accounts = MutableStateFlow<List<AccountStore.SavedAccount>>(emptyList())
    val method = MutableStateFlow(LoginChannel.QR)
    val showForm = MutableStateFlow(false)

    val loginChannels = MutableStateFlow(LoginChannel.DEFAULT)
    val supportsCaptchaImage = MutableStateFlow(false)
    /** Provider-declared country code; non-null hides the manual input. */
    val defaultCountryCode = MutableStateFlow<String?>(null)
    val captchaImage = MutableStateFlow<String?>(null)
    val imageCaptcha = MutableStateFlow("")
    val verifyUrl = MutableStateFlow<String?>(null)
    val webviewRule = MutableStateFlow<ProviderWebViewLoginRule?>(null)
    val webviewHostDisclosure = MutableStateFlow<List<String>>(emptyList())
    val webviewInProgress = MutableStateFlow(false)
    val webviewUnavailableUrl = MutableStateFlow<String?>(null)
    val canCameraScan: Boolean get() = supportsCameraQrScan
    /** 「扫别人」待二次确认的授权请求（绝不扫码自动确认）。 */
    data class PendingQrAuthorization(
        val rawPayload: String,
        val title: String,
        val targetHost: String,
        val confirmUrl: String?,
        val codekey: String?,
        val injectCookie: Boolean,
        val isUnknown: Boolean = false,
    )
    /** 「进入网页等待」卡片状态。 */
    data class WebWaitState(
        val url: String,
        val host: String,
        val title: String,
        val statusText: String,
        val fallbackBrowserOnly: Boolean = false,
    )
    val pendingQrAuth = MutableStateFlow<PendingQrAuthorization?>(null)
    val webWaitState = MutableStateFlow<WebWaitState?>(null)
    val showScanSheet = MutableStateFlow(false)
    private var authorizedWebWaitJob: Job? = null
    private var captchaSessionCookie: String? = null

    /** Structured recovery hint from the provider's last failed auth action. */
    data class AuthRecovery(val action: String, val retryAfterMs: Long? = null)

    val recovery = MutableStateFlow<AuthRecovery?>(null)
    val canRetry = MutableStateFlow(false)
    private var lastAuthAttempt: (() -> Unit)? = null

    private fun applyAuthFailure(
        reason: String?,
        action: String?,
        retryAfterMs: Long?,
        retryable: Boolean?,
        format: (String) -> String = { account.loginFailed(it) },
    ) {
        val text = reason?.takeIf { it.isNotBlank() } ?: account.pleaseRetry
        message.value = format(text)
        val effective = (action ?: if (retryable == true) RecoveryAction.RETRY_LATER else null)
            ?.takeIf { it != RecoveryAction.NONE }
        recovery.value = effective?.let { AuthRecovery(it, retryAfterMs) }
        canRetry.value = effective == RecoveryAction.RETRY_LATER && lastAuthAttempt != null
    }

    fun retryLast() {
        if (canRetry.value) lastAuthAttempt?.invoke()
    }

    fun clearRecovery() {
        recovery.value = null
        canRetry.value = false
        lastAuthAttempt = null
    }

    private var qrJob: Job? = null
    private var webviewJob: Job? = null

    /**
     * 「跳转前自动保存」的去重账本（同一张二维码只写一次相册）。
     *
     * 与 [qrJob] 同级：随 ScreenModel 生命周期存在，**换音源时**跟着现场一起 reset，
     * 别让上一个音源的「已存过」拦下新音源的第一张二维码。
     * 二维码本身换新（刷新 / 过期重取）不需要 reset —— 账本比的是图片内容，新图自然不同。
     */
    private val qrAutoSave = QrAutoSaveTracker()

    init {
        scope.launch {
            var hasPreviousEmission = false
            var lastProviderId: String? = null
            activeProvider.collectLatest { provider ->
                val currentProviderId = provider?.id
                val isProviderSwitched = hasPreviousEmission && lastProviderId != currentProviderId
                hasPreviousEmission = true
                lastProviderId = currentProviderId

                if (isProviderSwitched || provider == null) {
                    cancelQrPolling()
                    cancelWebViewLogin()
                    qrAutoSave.reset()
                    // 作废的登录任务不会再清加载态（它已经不"属于"当前音源了），
                    // 这里必须自己收掉，否则新音源没有扫码通道时转圈会一直停在屏上。
                    isLoading.value = false
                    qrUrl.value = null
                    qrImgBase64.value = null
                    qrRestored.value = false
                    captchaImage.value = null
                    captchaSessionCookie = null
                    verifyUrl.value = null
                    webviewRule.value = null
                    webviewHostDisclosure.value = emptyList()
                    webviewUnavailableUrl.value = null
                    message.value = null
                    isLogged.value = false
                    accounts.value = emptyList()
                }

                if (provider == null) {
                    targetAppName.value = null
                    targetAppInstalled.value = false
                    loginChannels.value = emptyList()
                    supportsCaptchaImage.value = false
                    defaultCountryCode.value = null
                    webviewRule.value = null
                    webviewHostDisclosure.value = emptyList()
                    return@collectLatest
                }

                val pkg = provider.targetAppPackage?.takeIf { it.isNotBlank() }
                if (pkg != null) {
                    targetAppName.value = provider.name
                    targetAppInstalled.value = isPackageInstalled(pkg)
                } else {
                    targetAppName.value = null
                    targetAppInstalled.value = false
                }
                val rule = provider.webviewLogin
                webviewRule.value = rule
                webviewHostDisclosure.value = rule?.let {
                    WebViewCookieCollector.disclosureHosts(it.resolvedCookieUrls)
                }.orEmpty()
                val declared = provider.loginMethods
                    ?.map { it.trim().lowercase() }
                    ?.filter { it.isNotEmpty() }
                val hasWebViewChannel = rule != null || declared?.contains("webview") == true
                val explicitlyNoAuth = declared == null &&
                    rule == null &&
                    !provider.capabilities.isNullOrEmpty() &&
                    !provider.isFeatureAvailable(ProviderCapability.QR_LOGIN)
                loginChannels.value = when {
                    !declared.isNullOrEmpty() -> buildList {
                        if ("qr" in declared) add(LoginChannel.QR)
                        if ("sms" in declared || "phone" in declared) add(LoginChannel.PHONE)
                        if ("email" in declared) add(LoginChannel.EMAIL)
                        if (hasWebViewChannel) add(LoginChannel.WEBVIEW)
                        add(LoginChannel.COOKIE)
                    }
                    explicitlyNoAuth -> listOf(LoginChannel.COOKIE)
                    else -> buildList {
                        addAll(LoginChannel.DEFAULT)
                        if (rule != null) add(LoginChannel.WEBVIEW)
                    }
                }
                supportsCaptchaImage.value = declared?.contains("captchaimage") == true
                defaultCountryCode.value = provider.defaultCountryCode
                if (method.value !in loginChannels.value) {
                    method.value = loginChannels.value.first()
                }
                val binding = bindProvider()
                checkLoginStatus(binding)
                if (!binding.isCurrent()) return@collectLatest
                if (!isLogged.value && method.value == LoginChannel.QR && LoginChannel.QR in loginChannels.value) {
                    restoreOrFetchQrCode()
                }
            }
        }
    }

    fun providerId(): String = activeProvider.value?.id ?: AppModel.activeProviderId()

    /**
     * 一次登录动作所属的音源现场（音源 id + 音源代际）。
     *
     * ### 为什么登录链路必须带上它
     *
     * 二维码 / 验证码都是**跨音源一定失效**的长事务：请求发出后用户完全可能
     * 正好切了音源（「登录页 → 切换音源」就在同一屏、同一个栈里）。响应回来时「当前音源」
     * 已经换了人，如果这时按**当前**音源回写，就会：
     * 1. 把 A 音源的二维码存成 B 音源的现场（[QrLoginStore]），下次进登录页还会被
     *    **恢复**出来 —— 看起来就是「切了音源，登录页还是上个音源的二维码」，
     *    而且重启后依然在（现场有 5 分钟寿命）；
     * 2. 把 A 音源的 cookie 写进 B 音源的 cookie 槽位（见 [onLoginSucceeded]）。
     *
     * 所以每个登录动作在**发起时**抓一份现场，所有回写前先核对它还是不是当前音源。
     * 注意音源实例用 `!==` 比较是不够的：切走再切回拿到的是**同一个实例**，
     * 必须靠 [AppModel.sourceGeneration] 区分「中间发生过切换」。
     */
    private data class ProviderBinding(val providerId: String, val generation: Int, val credentialRevision: Long)

    private fun bindProvider(): ProviderBinding {
        val id = providerId()
        return ProviderBinding(id, AppModel.sourceGeneration.value, AppModel.cookieStorage.revision(id, "default"))
    }

    private fun ProviderBinding.isCurrent(): Boolean =
        generation == AppModel.sourceGeneration.value && providerId == providerId()

    private fun ProviderBinding.canApplyAccountResult(): Boolean =
        isCurrent() && credentialRevision == AppModel.cookieStorage.revision(providerId, "default")

    /**
     * 调一次登录接口，**不吞协程取消**。
     *
     * `runCatching { … }` 会把 `CancellationException` 一起吞掉：`cancelQrPolling()` 之后
     * 旧任务并不会立刻停，还会继续往下走 —— 把提示改成「获取失败 / 轮询失败」，甚至把
     * 结果写回界面。这里只吞普通异常，取消一律上抛（与取数边界
     * `UnifiedMusicSourceImpl.boundary` 是同一个约定）。
     */
    private suspend fun <T> loginAttempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    fun setChannel(channel: LoginChannel) {
        method.value = channel
        if (channel == LoginChannel.QR) restoreOrFetchQrCode() else cancelQrPolling()
        if (channel != LoginChannel.WEBVIEW) cancelWebViewLogin()
        if (channel == LoginChannel.PHONE && supportsCaptchaImage.value) fetchCaptchaImage()
    }

    fun startWebViewLogin() {
        cancelQrPolling()
        cancelWebViewLogin()
        webviewUnavailableUrl.value = null
        val binding = bindProvider()
        val rule = webviewRule.value
        val providerTitle = activeProvider.value?.name?.let { account.loginAs(it) } ?: account.channelWebview
        webviewJob = scope.launch {
            webviewInProgress.value = true
            isLoading.value = true
            var pollJob: Job? = null
            try {
                val mode = when (rule?.resolvedMode) {
                    "action" -> WebViewLoginMode.ACTION
                    "hybrid" -> WebViewLoginMode.HYBRID
                    null -> WebViewLoginMode.ACTION
                    else -> WebViewLoginMode.COOKIE
                }
                val resolvedUrl: String
                val sessionId: String?
                val effectiveRule: ProviderWebViewLoginRule
                if (mode == WebViewLoginMode.COOKIE && rule != null) {
                    resolvedUrl = rule.loginUrl
                    sessionId = null
                    effectiveRule = rule
                } else {
                    val urlResult = AppModel.authRepository.getWebViewLoginUrl()
                    if (!binding.isCurrent()) return@launch
                    val candidateUrl = urlResult.url?.takeIf { it.startsWith("https://", ignoreCase = true) }
                    if (!urlResult.ok || candidateUrl == null) {
                        message.value = account.loginFailed(urlResult.reason ?: account.pleaseRetry)
                        return@launch
                    }
                    resolvedUrl = candidateUrl
                    sessionId = urlResult.sessionId
                    effectiveRule = WebViewCookieCollector.mergeRules(
                        base = rule,
                        dynamic = urlResult.dynamicRule,
                        resolvedLoginUrl = resolvedUrl,
                    )
                }

                val effectiveMode = when (effectiveRule.resolvedMode) {
                    "action" -> WebViewLoginMode.ACTION
                    "hybrid" -> WebViewLoginMode.HYBRID
                    else -> if (sessionId != null && rule == null) WebViewLoginMode.ACTION else mode
                }

                val cookieUrls = effectiveRule.resolvedCookieUrls.takeIf { it.isNotEmpty() }
                    ?: listOf(resolvedUrl)
                val disclosureHosts = WebViewCookieCollector.disclosureHosts(cookieUrls)
                webviewHostDisclosure.value = disclosureHosts

                val request = WebViewLoginRequest(
                    url = resolvedUrl,
                    title = providerTitle,
                    cookieUrls = cookieUrls,
                    cookieKeys = effectiveRule.resolvedCookieKeys,
                    requiredCookieKeys = effectiveRule.resolvedRequiredCookieKeys,
                    completionUrlPrefixes = effectiveRule.resolvedCompletionUrlPrefixes,
                    localStorageKeys = effectiveRule.resolvedLocalStorageKeys,
                    cookieScript = effectiveRule.resolvedCookieScript,
                    userAgent = effectiveRule.resolvedUserAgent,
                    mode = effectiveMode,
                    disclosureHosts = disclosureHosts,
                )

                var actionSucceeded = false
                if (effectiveMode != WebViewLoginMode.COOKIE && sessionId != null) {
                    pollJob = launch {
                        repeat(WEBVIEW_POLL_MAX) {
                            kotlinx.coroutines.delay(WEBVIEW_POLL_INTERVAL_MS)
                            if (!binding.canApplyAccountResult()) return@launch
                            val check = loginAttempt {
                                AppModel.authRepository.checkWebViewLogin(sessionId = sessionId)
                            } ?: return@repeat
                            if (!binding.canApplyAccountResult()) return@launch
                            if (check.ok && !check.cookie.isNullOrBlank()) {
                                val normalized = CookieLogin.normalize(check.cookie) ?: check.cookie
                                if (onLoginSucceeded(normalized, binding = binding, invalidCredentialMessage = account.cookieInvalid)) {
                                    actionSucceeded = true
                                    return@launch
                                }
                            }
                        }
                    }
                }

                message.value = account.webviewOpening
                val result = launchWebViewLogin(request)
                pollJob?.cancel()
                if (!binding.canApplyAccountResult()) return@launch
                if (actionSucceeded || isLogged.value) return@launch

                when (result) {
                    is WebViewLoginResult.CookiesCaptured -> {
                        val combinedCredential = WebViewCookieCollector.combineCapturedCredential(
                            cookieHeader = result.cookie,
                            localStorage = result.localStorage,
                            scriptResult = result.scriptResult,
                        )
                        val captured = combinedCredential?.let { CookieLogin.normalize(it) ?: it }
                            ?: result.cookie
                        if (effectiveMode == WebViewLoginMode.HYBRID && sessionId != null) {
                            val challengePayload = WebViewCookieCollector.buildHybridChallengePayload(
                                cookieHeader = CookieLogin.normalize(result.cookie) ?: result.cookie.takeIf { it.isNotBlank() },
                                localStorage = result.localStorage,
                                scriptResult = result.scriptResult,
                            ) ?: captured
                            val check = AppModel.authRepository.checkWebViewLogin(
                                sessionId = sessionId,
                                challengeCookie = challengePayload,
                            )
                            if (!binding.canApplyAccountResult()) return@launch
                            val finalCookie = check.cookie?.takeIf { it.isNotBlank() }?.let {
                                CookieLogin.normalize(it) ?: it
                            } ?: if (check.ok) captured else null
                            if (check.ok && finalCookie != null) {
                                onLoginSucceeded(finalCookie, binding = binding, invalidCredentialMessage = account.cookieInvalid)
                            } else {
                                message.value = account.loginFailed(check.reason ?: account.pleaseRetry)
                            }
                        } else {
                            onLoginSucceeded(captured, binding = binding, invalidCredentialMessage = account.cookieInvalid)
                        }
                    }
                    WebViewLoginResult.Cancelled -> {
                        if (effectiveMode != WebViewLoginMode.COOKIE && sessionId != null) {
                            val finalCheck = loginAttempt {
                                AppModel.authRepository.checkWebViewLogin(sessionId = sessionId)
                            }
                            if (!binding.canApplyAccountResult()) return@launch
                            if (finalCheck != null && finalCheck.ok && !finalCheck.cookie.isNullOrBlank()) {
                                val normalized = CookieLogin.normalize(finalCheck.cookie) ?: finalCheck.cookie
                                onLoginSucceeded(normalized, binding = binding, invalidCredentialMessage = account.cookieInvalid)
                                return@launch
                            }
                        }
                        message.value = account.webviewCancelled
                    }
                    is WebViewLoginResult.Unavailable -> {
                        webviewUnavailableUrl.value = resolvedUrl
                        message.value = account.webviewUnavailable(result.reason)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (binding.isCurrent()) {
                    message.value = account.loginFailed(e.message)
                }
            } finally {
                pollJob?.cancel()
                if (binding.isCurrent()) {
                    webviewInProgress.value = false
                    isLoading.value = false
                }
            }
        }
    }

    fun cancelWebViewLogin() {
        webviewJob?.cancel()
        webviewJob = null
        webviewInProgress.value = false
    }

    fun openWebViewFallbackInBrowser() {
        val url = webviewUnavailableUrl.value ?: webviewRule.value?.loginUrl ?: return
        openUrl(url)
        method.value = LoginChannel.COOKIE
    }

    fun openVerifyUrl() {
        verifyUrl.value?.let { openWebview(it, account.verifyRequiredTitle) }
    }

    fun clearVerifyUrl() {
        verifyUrl.value = null
    }

    fun fetchCaptchaImage() {
        if (!supportsCaptchaImage.value) return
        scope.launch {
            val binding = bindProvider()
            val res = loginAttempt { AppModel.authRepository.getCaptchaImage() }
            if (!binding.isCurrent()) return@launch
            if (res != null && res.ok && !res.captchaImage.isNullOrBlank()) {
                captchaImage.value = res.captchaImage
                captchaSessionCookie = res.sessionCookie
            } else {
                captchaImage.value = null
                captchaSessionCookie = null
                message.value = account.captchaImageFailed
            }
        }
    }

    fun startAddAccount() {
        showForm.value = true
        restoreOrFetchQrCode()
    }

    fun cancelAddAccount() {
        showForm.value = false
        cancelQrPolling()
    }

    private fun refreshAccounts() {
        val providerId = providerId()
        val stored = AccountStore.list(providerId)
        val profile = AppModel.userProfileFlow.value
        val currentUid = profile?.resourceId
        val merged = if (isLogged.value && profile != null && stored.none { it.uid == currentUid }) {
            stored + AccountStore.SavedAccount(
                uid = currentUid ?: "",
                nickname = profile.nickname,
                avatarUrl = profile.avatarUrl,
                cookie = AppModel.cookieStorage.getCookie(providerId) ?: "",
                accountType = profile.accountType,
                expiresAtEpochMs = profile.expiresAtEpochMs,
            )
        } else {
            stored
        }
        accounts.value = merged
    }

    private suspend fun checkLoginStatus(binding: ProviderBinding = bindProvider()) {
        val check = try {
            AppModel.authRepository.checkLoginSession()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LoginSessionCheck.Unavailable
        }
        if (!binding.canApplyAccountResult()) return
        when (check) {
            LoginSessionCheck.LoggedIn -> {
                isLogged.value = true
                AppModel.refreshUserProfileAwait()
                if (!binding.canApplyAccountResult()) return
                message.value = account.loginRestored
            }
            LoginSessionCheck.NetworkError -> {
                // 仅保留已知账号；凭证存在本身不能证明登录成功。
                isLogged.value = AppModel.userProfileFlow.value != null || AppModel.getCachedUserProfile() != null
            }
            LoginSessionCheck.Unavailable -> {
                isLogged.value = AppModel.userProfileFlow.value != null
            }
            LoginSessionCheck.LoggedOut -> {
                isLogged.value = false
                AppModel.publishSignedOutAccount(binding.providerId)
                if (!binding.canApplyAccountResult()) return
            }
        }
        refreshAccounts()
    }

    fun fetchQrCode() {
        qrRestored.value = false
        startQrJob(initialKey = null, reuseQr = false)
    }

    private fun restoreOrFetchQrCode() {
        if (qrJob?.isActive == true) return
        if (LoginChannel.QR !in loginChannels.value) {
            fetchQrCode()
            return
        }
        val session = QrLoginStore.load(providerId())
        if (session == null) {
            fetchQrCode()
            return
        }
        method.value = LoginChannel.QR
        qrUrl.value = session.url
        qrImgBase64.value = session.imageBase64
        qrRestored.value = true
        startQrJob(initialKey = session.key, reuseQr = true)
    }

    private fun startQrJob(initialKey: String?, reuseQr: Boolean) {
        cancelQrPolling()
        qrJob = scope.launch {
            // 这一整轮扫码只认发起时的音源（见 [ProviderBinding]）：中途换源 ⇒ 直接作废，
            // 既不上屏、也不落盘，更不会把旧音源的 key 拿去轮询。
            val binding = bindProvider()
            isLoading.value = true
            try {
                var pendingKey = initialKey
                var pendingReuse = reuseQr
                repeat(QR_MAX_ROUNDS) { round ->
                    val key = pendingKey
                        ?: loginAttempt { AppModel.authRepository.getQrKey() }?.key
                    val reuse = pendingReuse
                    pendingKey = null
                    pendingReuse = false
                    if (key == null) {
                        if (binding.isCurrent()) message.value = account.qrKeyFailed
                        return@launch
                    }
                    if (!reuse) {
                        val qrResp = loginAttempt { AppModel.authRepository.createQrCode(key) }
                        // 取二维码期间换了音源 ⇒ 这张图是上一个音源的，不能给用户看，
                        // 更不能记成新音源的现场（否则下次进登录页会被原样"恢复"出来）。
                        if (!binding.isCurrent()) return@launch
                        val url = qrResp?.url
                        val img = qrResp?.imageBase64
                        qrUrl.value = url
                        qrImgBase64.value = img
                        if (url == null) {
                            message.value = account.qrLoadFailed
                            return@launch
                        }
                        qrRestored.value = false
                        QrLoginStore.save(
                            binding.providerId,
                            QrLoginSession(
                                key = key,
                                url = url,
                                imageBase64 = img,
                                createdAtMs = currentTimeMillis(),
                            ),
                        )
                    }
                    isLoading.value = false
                    when (pollQrStatus(key, binding)) {
                        QrPollResult.LOGGED_IN -> return@launch
                        QrPollResult.STOPPED -> {
                            if (!isLogged.value && binding.isCurrent()) {
                                QrLoginStore.clear(binding.providerId)
                            }
                            return@launch
                        }
                        QrPollResult.EXPIRED ->
                            if (round == QR_MAX_ROUNDS - 1) {
                                if (binding.isCurrent()) message.value = account.qrExpiredRetry
                            } else {
                                if (binding.isCurrent()) {
                                    message.value = account.qrRefreshing
                                    isLoading.value = true
                                }
                            }
                    }
                }
            } finally {
                // 换源后新的一轮扫码会自己管加载态，别被作废的旧任务清掉。
                if (binding.isCurrent()) isLoading.value = false
            }
        }
    }

    private fun cancelQrPolling() {
        qrJob?.cancel()
        qrJob = null
    }

    private suspend fun pollQrStatus(key: String, binding: ProviderBinding): QrPollResult {
        var consecutiveFailures = 0
        repeat(QR_POLL_MAX) {
            kotlinx.coroutines.delay(QR_POLL_INTERVAL_MS)
            // 换源后这张二维码在这个音源上根本不存在，继续轮询只会拿到 800/错误。
            if (!binding.isCurrent()) return QrPollResult.STOPPED
            val resp = loginAttempt { AppModel.authRepository.checkQrStatus(key) }
            if (!binding.isCurrent()) return QrPollResult.STOPPED
            if (resp == null) {
                consecutiveFailures++
                if (consecutiveFailures >= QR_FAILURE_LIMIT) {
                    message.value = account.qrPollFailed
                    return QrPollResult.STOPPED
                }
            } else {
                consecutiveFailures = 0
                when (resp.status) {
                    QrStatusKind.WAITING -> message.value = account.qrWaiting
                    QrStatusKind.SCANNED -> message.value = account.qrScanned
                    QrStatusKind.SUCCESS -> {
                        val applied = onLoginSucceeded(resp.cookie, binding = binding)
                        return if (applied) QrPollResult.LOGGED_IN else QrPollResult.STOPPED
                    }
                    QrStatusKind.EXPIRED -> return QrPollResult.EXPIRED
                    QrStatusKind.FAILED -> {
                        message.value = account.loginFailed(resp.reason?.takeIf { it.isNotBlank() } ?: account.pleaseRetry)
                        return QrPollResult.STOPPED
                    }
                    QrStatusKind.UNKNOWN -> Unit
                }
            }
            if (isLogged.value) return QrPollResult.LOGGED_IN
        }
        message.value = account.qrTimedOut
        return QrPollResult.STOPPED
    }

    fun loginEmail(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) return
        lastAuthAttempt = { loginEmail(email, password) }
        cancelQrPolling()
        scope.launch {
            val binding = bindProvider()
            isLoading.value = true
            try {
                val actionResult = AppModel.authRepository.login(email, password)
                // 请求期间换了音源 ⇒ 这是上一个音源发起的登录，cookie 不能记到新音源名下。
                if (!binding.isCurrent()) return@launch
                if (!actionResult.ok) {
                    if (actionResult.verifyUrl != null || actionResult.isVerificationChallenge) {
                        verifyUrl.value = actionResult.verifyUrl
                        message.value = account.verifyRequired
                        return@launch
                    }
                    applyAuthFailure(
                        reason = actionResult.reason,
                        action = actionResult.recoveryAction,
                        retryAfterMs = actionResult.retryAfterMs,
                        retryable = actionResult.retryable,
                    )
                    return@launch
                }
                clearRecovery()
                onLoginSucceeded(actionResult.cookie, binding = binding)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (binding.isCurrent()) {
                    message.value = account.loginFailed(e.message)
                }
            } finally {
                if (binding.isCurrent()) isLoading.value = false
            }
        }
    }

    fun loginPhone(
        phone: String,
        codeOrPass: String,
        useSmsCode: Boolean,
        countryCode: String? = null,
    ) {
        if (phone.isBlank()) return
        lastAuthAttempt = { loginPhone(phone, codeOrPass, useSmsCode, countryCode) }
        cancelQrPolling()
        scope.launch {
            val binding = bindProvider()
            isLoading.value = true
            try {
                val actionResult = AppModel.authRepository.loginWithPhone(
                    phone = phone,
                    codeOrPass = codeOrPass,
                    useSmsCode = useSmsCode,
                    countryCode = countryCode?.takeIf { it.isNotBlank() },
                    imageCaptcha = imageCaptcha.value.ifBlank { null },
                    captchaCookie = captchaSessionCookie,
                )
                if (!binding.isCurrent()) return@launch
                if (!actionResult.ok) {
                    if (actionResult.verifyUrl != null || actionResult.isVerificationChallenge) {
                        verifyUrl.value = actionResult.verifyUrl
                        message.value = account.verifyRequired
                        return@launch
                    }
                    applyAuthFailure(
                        reason = actionResult.reason,
                        action = actionResult.recoveryAction,
                        retryAfterMs = actionResult.retryAfterMs,
                        retryable = actionResult.retryable,
                    )
                    fetchCaptchaImage()
                    return@launch
                }
                clearRecovery()
                onLoginSucceeded(actionResult.cookie, binding = binding)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (binding.isCurrent()) {
                    message.value = account.loginFailed(e.message)
                }
            } finally {
                if (binding.isCurrent()) isLoading.value = false
            }
        }
    }

    fun loginWithCookie(raw: String) {
        val cookie = CookieLogin.normalize(raw)
        if (cookie == null) {
            message.value = account.cookieFormatError
            return
        }
        cancelQrPolling()
        scope.launch {
            val binding = bindProvider()
            isLoading.value = true
            try {
                onLoginSucceeded(cookie, binding = binding, invalidCredentialMessage = account.cookieInvalid)
            } finally {
                if (binding.isCurrent()) isLoading.value = false
            }
        }
    }

    fun sendCaptcha(phone: String, countryCode: String? = null) {
        lastAuthAttempt = { sendCaptcha(phone, countryCode) }
        scope.launch {
            val binding = bindProvider()
            val actionResult = try {
                AppModel.authRepository.sendCaptcha(
                    phone = phone,
                    countryCode = countryCode?.takeIf { it.isNotBlank() },
                    imageCaptcha = imageCaptcha.value.ifBlank { null },
                    captchaCookie = captchaSessionCookie,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (binding.isCurrent()) message.value = account.captchaSendFailed(e.message)
                return@launch
            }
            if (!binding.isCurrent()) return@launch
            if (actionResult.ok) {
                clearRecovery()
                message.value = account.captchaSent
            } else {
                if (actionResult.verifyUrl != null || actionResult.isVerificationChallenge) {
                    verifyUrl.value = actionResult.verifyUrl
                    message.value = account.verifyRequired
                    return@launch
                }
                applyAuthFailure(
                    reason = actionResult.reason,
                    action = actionResult.recoveryAction,
                    retryAfterMs = actionResult.retryAfterMs,
                    retryable = actionResult.retryable,
                    format = { account.captchaSendFailed(it) },
                )
                fetchCaptchaImage()
            }
        }
    }


    fun loginAnonymous() {
        cancelQrPolling()
        scope.launch {
            val binding = bindProvider()
            isLoading.value = true
            try {
                val actionResult = AppModel.authRepository.loginAnonymous()
                if (!binding.isCurrent()) return@launch
                onLoginSucceeded(actionResult.cookie, actionResult.ok, binding = binding)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (binding.isCurrent()) message.value = account.guestLoginFailed(e.message)
            } finally {
                if (binding.isCurrent()) isLoading.value = false
            }
        }
    }

    private enum class CredentialCommit { APPLIED, REJECTED, UNAVAILABLE, STALE }

    /** 校验候选凭证并提交已确认的账号；失败时保留原会话和已保存的账号。 */
    private suspend fun commitCredential(
        binding: ProviderBinding,
        credential: String,
        expectedUserId: String? = null,
    ): CredentialCommit {
        if (!binding.canApplyAccountResult()) return CredentialCommit.STALE
        val result = AppModel.backend.verifyProviderCredential(binding.providerId, credential)
        if (!binding.canApplyAccountResult()) return CredentialCommit.STALE
        val session = when (result) {
            is BackendResult.Success -> result.data
            is BackendResult.Error -> return if (result.toLoginSessionCheck() == LoginSessionCheck.LoggedOut) {
                CredentialCommit.REJECTED
            } else {
                CredentialCommit.UNAVAILABLE
            }
            is BackendResult.Unsupported -> return CredentialCommit.UNAVAILABLE
        }
        val uid = session.userId
        if (!session.loggedIn || uid.isNullOrBlank() || (expectedUserId != null && uid != expectedUserId)) {
            return CredentialCommit.REJECTED
        }
        val profile = AppModel.UserProfile(
            uid = uid.toLongOrNull() ?: 0L,
            nickname = session.nickname.orEmpty(),
            avatarUrl = session.avatarUrl.orEmpty(),
            resourceId = uid,
            accountType = session.accountType,
            expiresAtEpochMs = session.expiresAtEpochMs,
        )
        val providerId = binding.providerId
        AppModel.cookieStorage.saveCookie(providerId, credential)
        AccountStore.save(
            providerId,
            AccountStore.SavedAccount(
                uid = uid,
                nickname = profile.nickname,
                avatarUrl = profile.avatarUrl,
                cookie = credential,
                accountType = profile.accountType,
                expiresAtEpochMs = profile.expiresAtEpochMs,
            ),
        )
        QrLoginStore.clear(providerId)
        val committed = binding.copy(credentialRevision = AppModel.cookieStorage.revision(providerId, "default"))
        isLogged.value = true
        AppModel.publishVerifiedAccount(profile)
        return if (committed.canApplyAccountResult()) CredentialCommit.APPLIED else CredentialCommit.STALE
    }

    private suspend fun onLoginSucceeded(
        cookie: String?,
        ok: Boolean = true,
        binding: ProviderBinding,
        invalidCredentialMessage: String = account.loginCheckFailed,
    ): Boolean {
        if (!binding.canApplyAccountResult()) return false
        if (!ok || cookie.isNullOrBlank()) {
            message.value = if (ok) account.loginCheckFailed else account.loginFailedRetry
            return false
        }
        val result = commitCredential(binding, cookie)
        when (result) {
            CredentialCommit.APPLIED -> {
                showForm.value = false
                message.value = account.loginWelcome(AppModel.userProfileFlow.value?.nickname.orEmpty())
            }
            CredentialCommit.REJECTED -> message.value = invalidCredentialMessage
            CredentialCommit.UNAVAILABLE -> message.value = account.loginCheckFailed
            CredentialCommit.STALE -> return false
        }
        refreshAccounts()
        return result == CredentialCommit.APPLIED
    }

    fun switchAccount(account: AccountStore.SavedAccount) {
        cancelQrPolling()
        scope.launch {
            val binding = bindProvider()
            val result = if (account.cookie.isBlank()) CredentialCommit.REJECTED
            else commitCredential(binding, account.cookie, expectedUserId = account.uid)
            val strings = this@AccountPresenter.account
            when (result) {
                CredentialCommit.APPLIED -> message.value = strings.switchedTo(AppModel.userProfileFlow.value?.nickname.orEmpty())
                CredentialCommit.REJECTED -> message.value = strings.accountExpired(account.nickname)
                CredentialCommit.UNAVAILABLE -> message.value = strings.loginCheckFailed
                CredentialCommit.STALE -> return@launch
            }
            refreshAccounts()
        }
    }

    fun removeAccount(account: AccountStore.SavedAccount) {
        cancelQrPolling()
        scope.launch {
            val binding = bindProvider()
            val providerId = binding.providerId
            val wasActive = AccountStore.activeUid(providerId) == account.uid
            QrLoginStore.clear(providerId)
            if (wasActive) {
                // 先让上游收到旧会话的凭证，再移除本地账号。
                runCatchingExceptCancellation { AppModel.authRepository.logout() }
                if (!binding.canApplyAccountResult()) return@launch
            }
            AccountStore.remove(providerId, account.uid)
            if (wasActive) {
                isLogged.value = false
                AppModel.clearUserProfile()
                if (!binding.isCurrent()) return@launch
                message.value = this@AccountPresenter.account.removedSession(account.nickname)
            } else {
                message.value = this@AccountPresenter.account.removedAccount(account.nickname)
            }
            refreshAccounts()
        }
    }

    fun logout() {
        cancelQrPolling()
        scope.launch {
            val binding = bindProvider()
            val providerId = binding.providerId
            runCatchingExceptCancellation { AppModel.authRepository.logout() }
            if (!binding.canApplyAccountResult()) return@launch
            AppModel.cookieStorage.clear(providerId)
            AccountStore.setActive(providerId, null)
            QrLoginStore.clear(providerId)
            if (!binding.isCurrent()) return@launch
            AppModel.clearUserProfile()
            if (!binding.isCurrent()) return@launch
            isLogged.value = false
            message.value = account.loggedOut
            refreshAccounts()
        }
    }

    fun saveQrCode() {
        if (isSavingQr.value) return
        val url = qrUrl.value
        val base64 = qrImgBase64.value
        if (url == null && base64 == null) return
        val providerName = activeProvider.value?.name ?: "qr"
        isSavingQr.value = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    url?.let(qrPngBytes) ?: base64?.let(::decodeBase64Image)
                }
                val result = if (bytes == null || bytes.isEmpty()) {
                    ImageSaveResult.Failed
                } else {
                    saveImageToLocal(
                        imageBytes = bytes,
                        fileName = "CPPlayer-QR-$providerName",
                        extension = "png",
                        dialogTitle = account.saveQr,
                    )
                }
                message.value = when (result) {
                    is ImageSaveResult.Saved ->
                        result.location?.let { account.qrSavedTo(it) } ?: account.qrSavedToGallery
                    ImageSaveResult.Cancelled -> null
                    ImageSaveResult.Failed -> account.qrSaveFailed
                }
                // 手动保存成功同样记账：用户先点了「保存二维码」再点跳转，不该在相册里再出现一张。
                if (result is ImageSaveResult.Saved && base64 != null) {
                    qrAutoSave.markSaved(base64)
                }
            } finally {
                isSavingQr.value = false
            }
        }
    }

    /**
     * 「打开目标 App」——跳转前**先把当前二维码存进相册**。
     *
     * ### 为什么要在跳转时自动存
     *
     * 用户点这个按钮的本意是「去手机上扫」，跳过去后人就在另一个应用里了，
     * 本应用的登录页看不到；而扫码的通常是**另一台设备**（或者同一台手机的相机 / 系统扫码入口）
     * —— 现场这张二维码一离开登录页就没了。相册是它能落地的、用户回头找得到的地方。
     * 于是这里做两件事：存图（同一张图只存一次，见 [QrAutoSaveTracker]）→ 再跳转。
     *
     * ### 顺序与失败处理
     *
     * 先存后跳：跳转一旦成功，本应用就被切到后台，之后再想写相册会撞上后台限制。
     * 存图失败（桌面端恒失败、Android 7/8/9 缺写权限）**不阻断跳转** ——
     * 跳过去扫码才是用户真正要做的事，相册里没有图只是少了个备份。
     *
     * 成功后的用户提示**不在这里发**：`saveQrCodeToGallery` 的实现自己弹 toast
     * （与手动「保存二维码」同一个文案）。这里再写一条 `message` 只会被 2 秒一次的
     * 轮询状态（「等待扫码…」）立刻盖掉，等于白发。
     */
    fun openTargetApp() {
        val pkg = activeProvider.value?.targetAppPackage ?: return
        val image = qrImgBase64.value?.takeIf { it.isNotBlank() }
        if (image != null && qrAutoSave.needsSave(image)) {
            val providerName = activeProvider.value?.name ?: "qr"
            if (saveQrCodeToGallery(image, "QR_$providerName")) {
                qrAutoSave.markSaved(image)
            }
        }
        openTargetApp(pkg)
    }

    // ================= 扫一扫（扫别人 / 授权登录 / 进入网页等待） =================

    fun openScanSheet() {
        showScanSheet.value = true
    }

    fun closeScanSheet() {
        showScanSheet.value = false
    }

    fun startCameraQrScan() {
        showScanSheet.value = false
        scope.launch {
            when (val res = scanQrCodeWithCamera()) {
                is QrScanCaptureResult.Scanned -> handleScannedQrPayload(res.payload)
                QrScanCaptureResult.Cancelled -> Unit
                is QrScanCaptureResult.Unavailable -> message.value = res.reason
            }
        }
    }

    fun pickQrImageAndScan() {
        showScanSheet.value = false
        scope.launch {
            when (val res = decodeQrCodeFromImageFile()) {
                is QrScanCaptureResult.Scanned -> handleScannedQrPayload(res.payload)
                QrScanCaptureResult.Cancelled -> Unit
                is QrScanCaptureResult.Unavailable -> message.value = res.reason
            }
        }
    }

    fun submitPastedQrPayload(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        showScanSheet.value = false
        handleScannedQrPayload(trimmed)
    }

    /** 解析扫码/选图/粘贴得到的二维码内容；绝不自动确认授权。 */
    fun handleScannedQrPayload(raw: String) {
        val binding = bindProvider()
        val prefixes = activeProvider.value?.webviewLogin?.resolvedQrAuthorizeUrlPrefixes.orEmpty()
        val parsed = QrPayloadRouter.parse(raw, prefixes)
        when (parsed) {
            is ParsedQrPayload.ProviderLoginQr -> {
                scope.launch {
                    val precheck = loginAttempt {
                        AppModel.authRepository.scanQrCode(parsed.raw, key = parsed.codekey)
                    }
                    if (!binding.isCurrent()) return@launch
                    val confirmUrl = precheck?.verifyUrl ?: precheck?.url ?: parsed.confirmUrl
                    val allowed = QrPayloadRouter.isCookieInjectionAllowed(confirmUrl, prefixes)
                    pendingQrAuth.value = PendingQrAuthorization(
                        rawPayload = parsed.raw,
                        title = "授权登录确认",
                        targetHost = parsed.host,
                        confirmUrl = confirmUrl,
                        codekey = precheck?.key ?: parsed.codekey,
                        injectCookie = allowed && isLogged.value,
                    )
                    if (precheck?.message != null) {
                        message.value = precheck.message
                    }
                }
            }
            is ParsedQrPayload.ProviderVerifyQr -> {
                val allowed = QrPayloadRouter.isCookieInjectionAllowed(parsed.verifyUrl, prefixes)
                pendingQrAuth.value = PendingQrAuthorization(
                    rawPayload = parsed.raw,
                    title = "安全验证",
                    targetHost = parsed.host,
                    confirmUrl = parsed.verifyUrl,
                    codekey = null,
                    injectCookie = allowed && isLogged.value,
                )
            }
            is ParsedQrPayload.TrustedWebUrl -> {
                pendingQrAuth.value = PendingQrAuthorization(
                    rawPayload = parsed.raw,
                    title = "受信任网页授权",
                    targetHost = parsed.host,
                    confirmUrl = parsed.url,
                    codekey = null,
                    injectCookie = isLogged.value,
                )
            }
            is ParsedQrPayload.Unknown -> {
                pendingQrAuth.value = PendingQrAuthorization(
                    rawPayload = parsed.raw,
                    title = if (parsed.isUrl) "未信任链接" else "二维码文本",
                    targetHost = "",
                    confirmUrl = null,
                    codekey = null,
                    injectCookie = false,
                    isUnknown = true,
                )
            }
        }
    }

    fun dismissPendingQrAuth() {
        val pending = pendingQrAuth.value ?: return
        pendingQrAuth.value = null
        val key = pending.codekey ?: return
        scope.launch {
            loginAttempt { AppModel.authRepository.cancelQrCode(key) }
        }
    }

    /** 用户显式确认授权：优先尝试音源 `qr.confirm`，需要网页确认时进入受控网页等待页。 */
    fun confirmPendingQrAuth() {
        val pending = pendingQrAuth.value ?: return
        if (pending.isUnknown || pending.confirmUrl == null) {
            pendingQrAuth.value = null
            return
        }
        pendingQrAuth.value = null
        val binding = bindProvider()
        authorizedWebWaitJob?.cancel()
        authorizedWebWaitJob = scope.launch {
            val codekey = pending.codekey
            if (codekey != null) {
                val res = loginAttempt {
                    AppModel.authRepository.confirmQrCode(codekey, pending.rawPayload)
                }
                if (!binding.isCurrent()) return@launch
                if (res != null && res.ok && !res.requiresWebWait) {
                    message.value = res.message ?: "已完成授权登录"
                    return@launch
                }
                val webUrl = res?.verifyUrl ?: res?.url ?: pending.confirmUrl
                enterAuthorizedWebWait(
                    binding = binding,
                    url = webUrl,
                    host = pending.targetHost,
                    title = pending.title,
                    injectCookie = pending.injectCookie,
                )
            } else {
                enterAuthorizedWebWait(
                    binding = binding,
                    url = pending.confirmUrl,
                    host = pending.targetHost,
                    title = pending.title,
                    injectCookie = pending.injectCookie,
                )
            }
        }
    }

    private suspend fun enterAuthorizedWebWait(
        binding: ProviderBinding,
        url: String,
        host: String,
        title: String,
        injectCookie: Boolean,
    ) {
        val prefixes = activeProvider.value?.webviewLogin?.resolvedQrAuthorizeUrlPrefixes.orEmpty()
        val canInject = injectCookie && QrPayloadRouter.isCookieInjectionAllowed(url, prefixes)
        val cookie = if (canInject) AppModel.cookieStorage.getCookie(binding.providerId) else null
        val cookieOrigin = QrPayloadRouter.originOf(url)
        webWaitState.value = WebWaitState(
            url = url,
            host = host,
            title = title,
            statusText = if (canInject && !cookie.isNullOrBlank()) {
                "正在打开受控授权页并等待确认…"
            } else {
                "正在打开网页并等待完成…"
            },
        )
        val result = launchAuthorizedWebWait(
            AuthorizedWebWaitRequest(
                url = url,
                title = title,
                cookieUrl = cookieOrigin,
                initialCookie = cookie,
                allowedUrlPrefixes = prefixes,
                disclosureHosts = listOfNotNull(host.takeIf { it.isNotBlank() }),
            ),
        )
        if (!binding.isCurrent()) return
        when (result) {
            AuthorizedWebWaitResult.Completed -> {
                webWaitState.value = null
                message.value = "网页授权流程已完成"
            }
            AuthorizedWebWaitResult.Cancelled -> {
                webWaitState.value = null
                message.value = "已取消网页授权"
            }
            is AuthorizedWebWaitResult.Unavailable -> {
                webWaitState.value = WebWaitState(
                    url = url,
                    host = host,
                    title = title,
                    statusText = result.reason,
                    fallbackBrowserOnly = true,
                )
            }
        }
    }

    fun reopenWebWaitInBrowser() {
        val state = webWaitState.value ?: return
        openUrl(state.url)
    }

    fun completeWebWaitManually() {
        webWaitState.value = null
        message.value = "已完成网页等待"
    }

    fun cancelWebWait() {
        authorizedWebWaitJob?.cancel()
        authorizedWebWaitJob = null
        webWaitState.value = null
        message.value = "已取消网页等待"
    }
}

private enum class QrPollResult {
    LOGGED_IN,
    EXPIRED,
    STOPPED,
}

enum class LoginChannel(val labelOf: (CpStrings) -> String) {
    QR({ it.account.channelQr }),
    PHONE({ it.account.channelPhone }),
    EMAIL({ it.account.channelEmail }),
    WEBVIEW({ it.account.channelWebview }),
    COOKIE({ it.account.channelCookie }),
    ;

    companion object {
        val DEFAULT = listOf(QR, PHONE, EMAIL, COOKIE)
    }
}


private const val QR_POLL_INTERVAL_MS = 2000L
private const val QR_POLL_MAX = 120
private const val QR_FAILURE_LIMIT = 5
private const val QR_MAX_ROUNDS = 3
private const val WEBVIEW_POLL_INTERVAL_MS = 2000L
private const val WEBVIEW_POLL_MAX = 150
