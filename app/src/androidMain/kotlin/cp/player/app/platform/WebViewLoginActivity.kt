package cp.player.app.platform

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import cp.player.app.auth.WebViewCookieCollector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Android 端受控 WebView 登录会话桥接器。
 *
 * 凭证只经内存 [CompletableDeferred] 传递，不通过 Intent extra / Bundle / 日志回传，
 * 避免被系统记录或因 Binder 大小限制（1MB）截断。
 */
internal object WebViewLoginBridge {
    data class Session(
        val request: WebViewLoginRequest,
        val deferred: CompletableDeferred<WebViewLoginResult>,
        @Volatile var activityRef: WeakReference<WebViewLoginActivity>? = null,
    )

    private val sessions = ConcurrentHashMap<String, Session>()

    fun register(request: WebViewLoginRequest): Pair<String, Session> {
        val token = UUID.randomUUID().toString()
        val session = Session(request = request, deferred = CompletableDeferred())
        sessions[token] = session
        return token to session
    }

    fun get(token: String?): Session? = token?.let { sessions[it] }

    fun complete(token: String?, result: WebViewLoginResult) {
        if (token == null) return
        val session = sessions.remove(token) ?: return
        session.deferred.complete(result)
    }

    fun cancel(token: String?) {
        if (token == null) return
        val session = sessions.remove(token) ?: return
        session.deferred.complete(WebViewLoginResult.Cancelled)
        val activity = session.activityRef?.get() ?: return
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.finish()
            }
        }
    }
}

/**
 * 隔离的 Android WebView 登录 Activity。
 *
 * - 支持读取 `HttpOnly` Cookie（`CookieManager.getCookie`）；
 * - 仅在匹配 `cookieUrls` 的 origin 内执行声明式 `localStorageKeys` 或音源提供的 `cookieScript`；
 * - 会话开始与结束时清理临时 WebStorage / Cookie，避免不同账号或音源串号；
 * - 绝不记录 Cookie、`localStorage` 或脚本返回内容。
 */
class WebViewLoginActivity : Activity() {

    private var sessionToken: String? = null
    private var request: WebViewLoginRequest? = null
    private var webView: WebView? = null
    private var progressBar: ProgressBar? = null
    private var hostView: TextView? = null
    private var completed = false

    private val handler = Handler(Looper.getMainLooper())
    private val json = Json { isLenient = true }
    private var pollActive = false
    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!pollActive || completed || isFinishing || isDestroyed) return
            captureAndEvaluate(manualTrigger = false)
            if (pollActive && !completed) {
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = intent.getStringExtra(EXTRA_SESSION_TOKEN)
        val session = WebViewLoginBridge.get(token)
        if (token == null || session == null) {
            finish()
            return
        }
        val req = session.request
        if (!req.url.startsWith("https://", ignoreCase = true)) {
            WebViewLoginBridge.complete(token, WebViewLoginResult.Unavailable("登录 URL 必须为 https://"))
            finish()
            return
        }

        sessionToken = token
        request = req
        session.activityRef = WeakReference(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F5F5F7"))
            val hPad = dp(12)
            val vPad = dp(8)
            setPadding(hPad, vPad, hPad, vPad)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val closeBtn = Button(this).apply {
            text = "关闭"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setOnClickListener {
                completeAndFinish(WebViewLoginResult.Cancelled)
            }
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            }
        }
        val titleText = TextView(this).apply {
            text = req.title
            setTextColor(Color.parseColor("#1C1B1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val hostText = TextView(this).apply {
            val hostsLabel = req.disclosureHosts.joinToString(", ").ifBlank { Uri.parse(req.url).host.orEmpty() }
            text = if (req.cookieScript != null) {
                "读取域: $hostsLabel · 含音源脚本"
            } else {
                "读取域: $hostsLabel"
            }
            setTextColor(Color.parseColor("#5C5F66"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        hostView = hostText
        titleCol.addView(titleText)
        titleCol.addView(hostText)

        val doneBtn = Button(this).apply {
            text = "完成"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setOnClickListener {
                captureAndEvaluate(manualTrigger = true)
            }
        }

        topBar.addView(closeBtn)
        topBar.addView(titleCol)
        topBar.addView(doneBtn)

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3),
            )
            visibility = View.GONE
        }
        progressBar = bar

        val view = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            req.userAgent?.let { settings.userAgentString = it }
        }
        webView = view

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(view, true)

        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView?, newProgress: Int) {
                progressBar?.progress = newProgress
                progressBar?.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView?, resourceRequest: WebResourceRequest?): Boolean {
                val uri = resourceRequest?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme != "https") {
                    return true
                }
                return false
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                super.onPageFinished(v, url)
                val host = url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                if (!host.isNullOrBlank()) {
                    hostView?.text = host
                }
                captureAndEvaluate(manualTrigger = false)
            }

            override fun doUpdateVisitedHistory(v: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(v, url, isReload)
                if (url != null && WebViewCookieCollector.matchesCompletionUrl(url, req.completionUrlPrefixes)) {
                    captureAndEvaluate(manualTrigger = false)
                }
            }
        }

        root.addView(topBar)
        root.addView(bar)
        root.addView(view)
        setContentView(root)

        // 先清理旧会话 Cookie 与 WebStorage，防止多账号/多音源串号后再加载登录页。
        clearSessionData {
            if (!completed && !isFinishing && !isDestroyed) {
                webView?.loadUrl(req.url)
                pollActive = true
                handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val view = webView
        if (view != null && view.canGoBack()) {
            view.goBack()
        } else {
            completeAndFinish(WebViewLoginResult.Cancelled)
        }
    }

    override fun onDestroy() {
        pollActive = false
        handler.removeCallbacks(pollRunnable)
        val view = webView
        webView = null
        if (view != null) {
            runCatching {
                view.stopLoading()
                (view.parent as? ViewGroup)?.removeView(view)
                view.clearHistory()
                view.clearCache(true)
                view.destroy()
            }
        }
        clearSessionData {}
        if (!completed) {
            WebViewLoginBridge.complete(sessionToken, WebViewLoginResult.Cancelled)
        }
        super.onDestroy()
    }

    private fun captureAndEvaluate(manualTrigger: Boolean) {
        if (completed) return
        val req = request ?: return
        val view = webView ?: return
        val currentUrl = view.url
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()

        val rawHeaders = req.cookieUrls.mapNotNull { targetUrl ->
            cookieManager.getCookie(targetUrl)?.takeIf { it.isNotBlank() }
        }
        val mergedCookie = WebViewCookieCollector.mergeRawCookieHeaders(
            rawHeaders = rawHeaders,
            allowedKeys = req.cookieKeys,
        )

        val originAllowed = WebViewCookieCollector.isAllowedOrigin(currentUrl, req.cookieUrls)
        val localStorageScript = if (originAllowed) {
            WebViewCookieCollector.buildLocalStorageReadScript(req.localStorageKeys)
        } else {
            null
        }
        val customScript = if (originAllowed) {
            req.cookieScript?.let { WebViewCookieCollector.wrapCookieScript(it) }
        } else {
            null
        }

        if (localStorageScript == null && customScript == null) {
            finishIfSatisfied(req, currentUrl, mergedCookie, emptyMap(), null, manualTrigger)
            return
        }

        val afterStorage: (Map<String, String>) -> Unit = { storageMap ->
            if (customScript == null) {
                finishIfSatisfied(req, currentUrl, mergedCookie, storageMap, null, manualTrigger)
            } else {
                view.evaluateJavascript(customScript) { rawScriptResult ->
                    val decoded = decodeJsString(rawScriptResult)
                    finishIfSatisfied(req, currentUrl, mergedCookie, storageMap, decoded, manualTrigger)
                }
            }
        }

        if (localStorageScript == null) {
            afterStorage(emptyMap())
        } else {
            view.evaluateJavascript(localStorageScript) { rawStorageJson ->
                val decoded = decodeJsString(rawStorageJson)
                val map = WebViewCookieCollector.parseLocalStorageJson(decoded)
                afterStorage(map)
            }
        }
    }

    private fun finishIfSatisfied(
        req: WebViewLoginRequest,
        currentUrl: String?,
        cookieHeader: String?,
        localStorage: Map<String, String>,
        scriptResult: String?,
        manualTrigger: Boolean,
    ) {
        if (completed) return
        val hasAny = !cookieHeader.isNullOrBlank() || localStorage.isNotEmpty() || !scriptResult.isNullOrBlank()
        val hasRequired = req.requiredCookieKeys.isNotEmpty() &&
            WebViewCookieCollector.hasAllRequiredKeys(cookieHeader, req.requiredCookieKeys, localStorage)
        val matchedCompletion = WebViewCookieCollector.matchesCompletionUrl(currentUrl, req.completionUrlPrefixes)

        val shouldFinish = when {
            hasRequired -> true
            matchedCompletion && hasAny -> true
            manualTrigger && hasAny -> true
            manualTrigger && !hasAny -> {
                sendPlatformToast("暂未检测到登录凭据，请先完成登录后再点「完成」")
                false
            }
            else -> false
        }
        if (shouldFinish) {
            completeAndFinish(
                WebViewLoginResult.CookiesCaptured(
                    cookie = cookieHeader.orEmpty(),
                    finalUrl = currentUrl,
                    localStorage = localStorage,
                    scriptResult = scriptResult,
                ),
            )
        }
    }

    private fun completeAndFinish(result: WebViewLoginResult) {
        if (completed) return
        completed = true
        pollActive = false
        handler.removeCallbacks(pollRunnable)
        WebViewLoginBridge.complete(sessionToken, result)
        finish()
    }

    private fun clearSessionData(onDone: () -> Unit) {
        runCatching { WebStorage.getInstance().deleteAllData() }
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            runCatching { cm.flush() }
            handler.post(onDone)
        }
    }

    private fun decodeJsString(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
        val element = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
        return if (element is JsonPrimitive) {
            element.contentOrNull?.takeIf { it.isNotEmpty() }
        } else {
            trimmed.takeIf { it.isNotEmpty() }
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val EXTRA_SESSION_TOKEN = "cp.player.webview.session_token"
        private const val POLL_INTERVAL_MS = 1000L

        fun start(context: android.content.Context, token: String) {
            val intent = Intent(context, WebViewLoginActivity::class.java).apply {
                putExtra(EXTRA_SESSION_TOKEN, token)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
