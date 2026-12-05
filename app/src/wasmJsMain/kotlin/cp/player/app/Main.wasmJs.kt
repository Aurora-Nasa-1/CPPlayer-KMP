package cp.player.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import cp.player.app.version.AppVersion
import cp.player.core.MusicBackend
import cp.player.core.util.PlatformContext
import cp.player.core.util.defaultSettingsStorage
import cp.player.app.remote.RemoteMiniApp
import cp.player.app.remote.normalizeBaseUrl
import cp.player.app.remote.parseFragmentParams
import kotlinx.browser.document
import kotlinx.browser.window

/** 原生服务托管网页客户端的前缀，与 core 的 `WEB_CLIENT_PREFIX` 一致。 */
private const val REMOTE_PATH_PREFIX = "/web"

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    // 由原生服务托管在 `/web/` 下时，作为轻量遥控器 / 播放终端运行：
    // 不初始化本地 MusicBackend（音源与解码都在原生端），数据全走 /api/v1。
    //
    // 三种进入方式，都落到同一个遥控界面：
    // 1. 扫码/点链接进来：`http://192.168.1.7:8080/web/#token=<32hex>` —— 路径已带 /web；
    // 2. 把页面部署到别的静态站（没有 /web 前缀），但链接片段里带了令牌；
    // 3. 显式 `#remote` 标记（令牌稍后在界面上填）。
    val pairing = parseFragmentParams(window.location.hash)
    val pairedToken = pairing["token"]?.takeIf { it.isNotBlank() }
    val remoteMode = window.location.pathname.startsWith(REMOTE_PATH_PREFIX) ||
        pairedToken != null ||
        pairing.containsKey("remote")
    if (remoteMode) {
        val body = document.body ?: return
        ComposeViewport(body) {
            RemoteMiniApp(baseUrl = resolveBaseUrl(pairing), initialToken = pairedToken)
        }
        return
    }
    AppVersion.init(
        versionName = "1.9.4",
        versionCode = 1_009_004,
        gitSha = "wasm",
        isDesktop = false,
        releaseChannel = "stable",
        isDesktopRun = false,
    )
    MusicBackend.init(
        context = PlatformContext(),
        settings = defaultSettingsStorage(),
        applicationVersionName = AppVersion.versionName,
    )
    AppModel.markInitialized()

    val body = document.body ?: return
    ComposeViewport(body) {
        App()
    }
}

/** 页面要连的服务地址；`#host=` 优先，否则用页面自身 origin（同源托管的情况）。 */
private fun resolveBaseUrl(pairing: Map<String, String>): String {
    val host = pairing["host"]?.takeIf { it.isNotBlank() }
    return if (host != null) normalizeBaseUrl(host) else window.location.origin
}
