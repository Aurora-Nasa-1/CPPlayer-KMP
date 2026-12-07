package cp.player.app

import androidx.compose.ui.window.ComposeViewport
import cp.player.app.remote.RemoteMiniApp
import cp.player.app.remote.normalizeBaseUrl
import cp.player.app.remote.parseFragmentParams
import cp.player.app.version.AppVersion
import kotlinx.browser.document
import kotlinx.browser.window
import kotlin.js.ExperimentalWasmJsInterop

private const val COMPOSE_CONTAINER_ID = "compose-app"
private const val SPLASH_ELEMENT_ID = "cp-splash"
private const val DEFAULT_LOOPBACK_SERVER = "http://127.0.0.1:64188"
private const val FONT_FALLBACK_CN = "https://fonts.gstatic.cn/s/"
private const val FONT_FALLBACK_GLOBAL = "https://fonts.gstatic.com/s/"

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsTimeZone(): String =
    js("Intl.DateTimeFormat().resolvedOptions().timeZone || ''")

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsNavigatorLanguage(): String =
    js("navigator.language || ''")

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsIsOnline(): Boolean =
    js("navigator.onLine !== false")

/**
 * 网页端唯一入口：[RemoteMiniApp]（遥控原生端 + 浏览器本机播放）。
 *
 * 刻意不在 wasm 入口引用完整桌面端 `App()` / `MusicBackend`：
 * 1. 让 Kotlin 2.5 Wasm 全程序 DCE + Binaryen 将未达成的桌面 UI、图标全集与服务端协议彻底裁剪，
 *    大幅减小 `.wasm` 体积并避免 GitHub Pages / 移动网络加载超时；
 * 2. 修复此前 `pathname.startsWith("/web")` 在 GitHub Pages 子路径（`/CPPlayer-KMP/web/`）下
 *    误入完整桌面端壳层并因字体 / 后端阻塞导致界面无响应的问题。
 */
fun main() {
    val host = window.location.hostname.lowercase()
    val isLocalHost = host == "localhost" || host == "127.0.0.1"
    AppVersion.init(
        versionName = "1.0.0",
        isDesktop = false,
        releaseChannel = if (isLocalHost) "debug" else "stable",
        isDesktopRun = isLocalHost,
    )
    val pairing = parseFragmentParams(window.location.hash)
    val pairedToken = pairing["token"]?.takeIf { it.isNotBlank() }
    val (initialBaseUrl, autoConnect) = resolveInitialTarget(pairing)

    val container = document.getElementById(COMPOSE_CONTAINER_ID)
    if (container != null) {
        ComposeViewport(
            viewportContainerId = COMPOSE_CONTAINER_ID,
            configure = {
                enableBrowserWindowInsets = true
                isClearFocusOnMouseDownEnabled = true
                // Compose 1.13 默认的 fonts.gstatic.com 在国内常挂起/超时导致字体久拖不出；
                // 离线环境设为 null 避免无意义重试，国内时区/简体中文环境改走 fonts.gstatic.cn 镜像。
                fontFallbackUrl = resolveFontFallbackUrl()
            },
        ) {
            RemoteMiniApp(
                baseUrl = initialBaseUrl,
                initialToken = pairedToken,
                autoConnect = autoConnect,
            )
        }
    } else {
        val body = document.body ?: return
        ComposeViewport(
            viewportContainer = body,
            configure = {
                enableBrowserWindowInsets = true
                isClearFocusOnMouseDownEnabled = true
                fontFallbackUrl = resolveFontFallbackUrl()
            },
        ) {
            RemoteMiniApp(
                baseUrl = initialBaseUrl,
                initialToken = pairedToken,
                autoConnect = autoConnect,
            )
        }
    }
    document.getElementById(SPLASH_ELEMENT_ID)?.let { splash ->
        splash.parentNode?.removeChild(splash)
    }
}

internal data class InitialTarget(
    val baseUrl: String,
    val autoConnect: Boolean,
)

private fun resolveInitialTarget(pairing: Map<String, String>): InitialTarget {
    val host = pairing["host"]?.takeIf { it.isNotBlank() }
    if (host != null) {
        return InitialTarget(baseUrl = normalizeBaseUrl(host), autoConnect = true)
    }
    val hostname = window.location.hostname.lowercase()
    val isPublicStaticHost = hostname.endsWith(".github.io") ||
        hostname.endsWith(".pages.dev") ||
        hostname.endsWith(".vercel.app") ||
        hostname.endsWith(".netlify.app")
    if (isPublicStaticHost) {
        // 静态站点（如 GitHub Pages）自身没有 /api/v1：默认填本机回环地址，等用户填令牌或粘贴配对链接后再连。
        return InitialTarget(baseUrl = DEFAULT_LOOPBACK_SERVER, autoConnect = false)
    }
    return InitialTarget(baseUrl = window.location.origin, autoConnect = true)
}

private fun resolveFontFallbackUrl(): String? {
    if (!jsIsOnline()) return null
    val tz = runCatching { jsTimeZone() }.getOrDefault("")
    val lang = runCatching { jsNavigatorLanguage().lowercase() }.getOrDefault("")
    val preferCnMirror = tz in CHINA_TIMEZONES ||
        lang.startsWith("zh-cn") ||
        lang.startsWith("zh-hans")
    return if (preferCnMirror) FONT_FALLBACK_CN else FONT_FALLBACK_GLOBAL
}

private val CHINA_TIMEZONES = setOf(
    "Asia/Shanghai",
    "Asia/Chongqing",
    "Asia/Harbin",
    "Asia/Urumqi",
    "Asia/Kashgar",
    "PRC",
)
