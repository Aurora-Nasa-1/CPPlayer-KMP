package cp.player.app.presentation.account

import cp.player.app.AppModel
import cp.player.app.auth.ParsedQrPayload
import cp.player.app.auth.QrPayloadRouter
import cp.player.app.platform.AuthorizedWebWaitRequest
import cp.player.app.platform.AuthorizedWebWaitResult
import cp.player.app.platform.QrScanCaptureResult
import cp.player.app.platform.decodeQrCodeFromImageFile
import cp.player.app.platform.launchAuthorizedWebWait
import cp.player.app.platform.openUrl
import cp.player.app.platform.scanQrCodeWithCamera
import cp.player.app.platform.supportsCameraQrScan
import cp.player.core.provider.BackendProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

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

/**
 * 统一的「扫一扫授权」协调器，供账号页与手机端侧栏复用。
 *
 * 严格遵循既有安全规则：
 * - 发起时绑定音源代际与凭据版本，切源后不再回写旧结果；
 * - 仅在命中音源 `qrAuthorizeUrlPrefixes` 白名单的 https URL 下临时注入已登录 Cookie；
 * - 未知内容仅展示复制，绝不自动跳转或注入凭证。
 */
class QrScanCoordinator(
    private val scope: CoroutineScope,
    private val activeProvider: () -> BackendProvider?,
    private val isLogged: () -> Boolean,
    private val onMessage: (String) -> Unit,
) {
    val canCameraScan: Boolean get() = supportsCameraQrScan
    val pendingQrAuth = MutableStateFlow<PendingQrAuthorization?>(null)
    val webWaitState = MutableStateFlow<WebWaitState?>(null)
    val showScanSheet = MutableStateFlow(false)

    private var authorizedWebWaitJob: Job? = null

    private data class ProviderBinding(
        val providerId: String,
        val generation: Int,
        val credentialRevision: Long,
    )

    private fun providerId(): String = activeProvider()?.id ?: AppModel.activeProviderId()

    private fun bindProvider(): ProviderBinding {
        val id = providerId()
        return ProviderBinding(id, AppModel.sourceGeneration.value, AppModel.cookieStorage.revision(id, "default"))
    }

    private fun ProviderBinding.isCurrent(): Boolean =
        generation == AppModel.sourceGeneration.value && providerId == providerId()

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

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
                is QrScanCaptureResult.Unavailable -> onMessage(res.reason)
            }
        }
    }

    fun pickQrImageAndScan() {
        showScanSheet.value = false
        scope.launch {
            when (val res = decodeQrCodeFromImageFile()) {
                is QrScanCaptureResult.Scanned -> handleScannedQrPayload(res.payload)
                QrScanCaptureResult.Cancelled -> Unit
                is QrScanCaptureResult.Unavailable -> onMessage(res.reason)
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
        val prefixes = activeProvider()?.webviewLogin?.resolvedQrAuthorizeUrlPrefixes.orEmpty()
        val parsed = QrPayloadRouter.parse(raw, prefixes)
        when (parsed) {
            is ParsedQrPayload.ProviderLoginQr -> {
                scope.launch {
                    val precheck = attempt {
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
                        injectCookie = allowed && isLogged(),
                    )
                    if (precheck?.message != null) {
                        onMessage(precheck.message)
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
                    injectCookie = allowed && isLogged(),
                )
            }
            is ParsedQrPayload.TrustedWebUrl -> {
                pendingQrAuth.value = PendingQrAuthorization(
                    rawPayload = parsed.raw,
                    title = "受信任网页授权",
                    targetHost = parsed.host,
                    confirmUrl = parsed.url,
                    codekey = null,
                    injectCookie = isLogged(),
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
            attempt { AppModel.authRepository.cancelQrCode(key) }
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
                val res = attempt {
                    AppModel.authRepository.confirmQrCode(codekey, pending.rawPayload)
                }
                if (!binding.isCurrent()) return@launch
                if (res != null && res.ok && !res.requiresWebWait) {
                    onMessage(res.message ?: "已完成授权登录")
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
        val prefixes = activeProvider()?.webviewLogin?.resolvedQrAuthorizeUrlPrefixes.orEmpty()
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
                onMessage("网页授权流程已完成")
            }
            AuthorizedWebWaitResult.Cancelled -> {
                webWaitState.value = null
                onMessage("已取消网页授权")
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
        onMessage("已完成网页等待")
    }

    fun cancelWebWait() {
        authorizedWebWaitJob?.cancel()
        authorizedWebWaitJob = null
        webWaitState.value = null
        onMessage("已取消网页等待")
    }
}
