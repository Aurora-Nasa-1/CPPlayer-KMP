package cp.player.app.platform

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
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
import cp.player.app.auth.QrPayloadRouter
import kotlinx.coroutines.CompletableDeferred
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal object AuthorizedWebWaitBridge {
    data class Session(
        val request: AuthorizedWebWaitRequest,
        val deferred: CompletableDeferred<AuthorizedWebWaitResult>,
        @Volatile var activityRef: WeakReference<AuthorizedWebWaitActivity>? = null,
    )

    private val sessions = ConcurrentHashMap<String, Session>()

    fun register(request: AuthorizedWebWaitRequest): Pair<String, Session> {
        val token = UUID.randomUUID().toString()
        val session = Session(request = request, deferred = CompletableDeferred())
        sessions[token] = session
        return token to session
    }

    fun get(token: String?): Session? = token?.let { sessions[it] }

    fun complete(token: String?, result: AuthorizedWebWaitResult) {
        if (token == null) return
        val session = sessions.remove(token) ?: return
        session.deferred.complete(result)
    }

    fun cancel(token: String?) {
        if (token == null) return
        val session = sessions.remove(token) ?: return
        session.deferred.complete(AuthorizedWebWaitResult.Cancelled)
        val activity = session.activityRef?.get() ?: return
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.finish()
            }
        }
    }
}

/**
 * 受控「网页等待授权」Activity。
 *
 * 与普通登录 [WebViewLoginActivity] 严格分离：
 * - 仅当目标 URL 命中 `request.allowedUrlPrefixes` 白名单时，才临时向 `cookieUrl` 注入当前已登录 Cookie；
 * - 会话开始与结束时彻底清理 WebView Cookie / WebStorage；
 * - 严禁记录 Cookie 值到日志或 Intent extra。
 */
class AuthorizedWebWaitActivity : Activity() {

    private var sessionToken: String? = null
    private var webView: WebView? = null
    private var progressBar: ProgressBar? = null
    private var completed = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = intent.getStringExtra(EXTRA_SESSION_TOKEN)
        val session = AuthorizedWebWaitBridge.get(token)
        if (token == null || session == null) {
            finish()
            return
        }
        val req = session.request
        if (!req.url.startsWith("https://", ignoreCase = true)) {
            AuthorizedWebWaitBridge.complete(token, AuthorizedWebWaitResult.Unavailable("仅支持 https:// 授权链接"))
            finish()
            return
        }

        sessionToken = token
        session.activityRef = WeakReference(this)

        val injectAllowed = !req.initialCookie.isNullOrBlank() &&
            !req.cookieUrl.isNullOrBlank() &&
            QrPayloadRouter.isCookieInjectionAllowed(req.url, req.allowedUrlPrefixes)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F5F5F7"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val cancelBtn = Button(this).apply {
            text = "取消"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setOnClickListener { completeAndFinish(AuthorizedWebWaitResult.Cancelled) }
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
        val hostLabel = req.disclosureHosts.joinToString(", ").ifBlank { Uri.parse(req.url).host.orEmpty() }
        val hostText = TextView(this).apply {
            text = if (injectAllowed) {
                "目标域: $hostLabel · 已临时注入登录态"
            } else {
                "目标域: $hostLabel · 未注入登录态"
            }
            setTextColor(Color.parseColor("#5C5F66"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(titleText)
        titleCol.addView(hostText)

        val doneBtn = Button(this).apply {
            text = "已完成"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setOnClickListener { completeAndFinish(AuthorizedWebWaitResult.Completed) }
        }
        topBar.addView(cancelBtn)
        topBar.addView(titleCol)
        topBar.addView(doneBtn)

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3))
            visibility = View.GONE
        }
        progressBar = bar

        val view = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
        }
        webView = view

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(view, true)
        clearWebSessionState()

        if (injectAllowed) {
            val targetOrigin = req.cookieUrl!!
            req.initialCookie!!.split(';').forEach { segment ->
                val trimmed = segment.trim()
                if (trimmed.contains('=')) {
                    cookieManager.setCookie(targetOrigin, "$trimmed; Path=/; Secure")
                }
            }
            cookieManager.flush()
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView?, newProgress: Int) {
                progressBar?.progress = newProgress
                progressBar?.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView?, resourceRequest: WebResourceRequest?): Boolean {
                val scheme = resourceRequest?.url?.scheme?.lowercase().orEmpty()
                return scheme != "https"
            }
        }

        root.addView(topBar)
        root.addView(bar)
        root.addView(view)
        setContentView(root)
        view.loadUrl(req.url)
    }

    private fun clearWebSessionState() {
        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
        }
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }
    }

    private fun completeAndFinish(result: AuthorizedWebWaitResult) {
        if (completed) return
        completed = true
        clearWebSessionState()
        AuthorizedWebWaitBridge.complete(sessionToken, result)
        finish()
    }

    override fun onDestroy() {
        clearWebSessionState()
        webView?.let { v ->
            runCatching { v.stopLoading() }
            runCatching { v.destroy() }
        }
        webView = null
        if (!completed) {
            completed = true
            AuthorizedWebWaitBridge.complete(sessionToken, AuthorizedWebWaitResult.Cancelled)
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        private const val EXTRA_SESSION_TOKEN = "authorized_web_wait_token"

        fun start(context: Context, token: String) {
            val intent = Intent(context, AuthorizedWebWaitActivity::class.java).apply {
                putExtra(EXTRA_SESSION_TOKEN, token)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
