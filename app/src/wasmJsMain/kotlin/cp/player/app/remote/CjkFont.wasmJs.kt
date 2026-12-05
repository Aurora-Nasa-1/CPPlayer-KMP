package cp.player.app.remote

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess

/** 取 `/web/fonts/cjk.ttf`；任何失败都返回 null（见 [rememberCjkFontFamily]）。 */
internal suspend fun loadCjkFont(baseUrl: String): FontFamily? = runCatching {
    val client = HttpClient()
    try {
        val response = client.get(baseUrl.trimEnd('/') + "/web/fonts/cjk.ttf")
        if (!response.status.isSuccess()) return@runCatching null
        FontFamily(Font("remote-cjk", response.readRawBytes()))
    } finally {
        client.close()
    }
}.getOrNull()
