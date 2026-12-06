package cp.player.app.remote

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import io.ktor.client.HttpClient
import io.ktor.client.engine.js.Js
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException

/**
 * 尝试加载部署者提供的可选本地 CJK 字体（`./fonts/cjk.ttf` 或服务端 `/web/fonts/cjk.ttf`）。
 *
 * - 使用短超时（避免不可达主机或静态站卡住）；
 * - 校验 Content-Type 与字体魔数（防止静态站 404 返回 HTML 页误喂给 Skia）；
 * - 加载不到时返回 `null`，由 Compose 1.13 的动态 Noto woff2 回退（已指向快速镜像）接管。
 */
internal suspend fun loadCjkFont(pairedBaseUrl: String?): FontFamily? {
    val candidates = buildList {
        // 优先相对于当前页面路径取 `./fonts/cjk.ttf`：兼容自托管 `/web/` 与 GitHub Pages `/CPPlayer-KMP/web/`。
        add(resolveRelativeFontUrl())
        val base = pairedBaseUrl?.trimEnd('/')?.takeIf { it.isNotBlank() }
        if (base != null && base != window.location.origin && !mixedContentBlocked(window.location.protocol, base)) {
            add("$base/web/fonts/cjk.ttf")
        }
    }.distinct()

    val client = HttpClient(Js) {
        install(HttpTimeout) {
            connectTimeoutMillis = 2_500
            requestTimeoutMillis = 5_000
            socketTimeoutMillis = 5_000
        }
    }
    return try {
        for (url in candidates) {
            val family = tryFetchFont(client, url)
            if (family != null) return family
        }
        null
    } finally {
        client.close()
    }
}

private suspend fun tryFetchFont(client: HttpClient, url: String): FontFamily? = try {
    val response = client.get(url)
    if (!response.status.isSuccess()) return null
    val contentType = response.contentType()
    if (contentType != null && contentType.match(ContentType.Text.Any)) return null
    val bytes = response.readRawBytes()
    if (!looksLikeFont(bytes)) return null
    FontFamily(Font("remote-cjk", bytes))
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Throwable) {
    null
}

private fun resolveRelativeFontUrl(): String {
    val path = window.location.pathname
    val dir = if (path.endsWith('/')) path else path.substringBeforeLast('/', "") + "/"
    return window.location.origin + dir + "fonts/cjk.ttf"
}

/**
 * 校验 OpenType / TrueType / TTC / WOFF / WOFF2 文件头魔数。
 */
private fun looksLikeFont(bytes: ByteArray): Boolean {
    if (bytes.size < 16) return false
    val b0 = bytes[0].toInt() and 0xFF
    val b1 = bytes[1].toInt() and 0xFF
    val b2 = bytes[2].toInt() and 0xFF
    val b3 = bytes[3].toInt() and 0xFF
    // TrueType (0x00010000) or Mac TrueType ('true')
    if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true
    if (b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code) return true
    // OpenType ('OTTO') or TrueType Collection ('ttcf')
    if (b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code) return true
    if (b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code) return true
    // WOFF / WOFF2 ('wOFF' / 'wOF2')
    if (b0 == 'w'.code && b1 == 'O'.code && b2 == 'F'.code && (b3 == 'F'.code || b3 == '2'.code)) return true
    return false
}
