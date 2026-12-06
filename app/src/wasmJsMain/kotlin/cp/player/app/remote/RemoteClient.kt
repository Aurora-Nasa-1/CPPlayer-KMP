package cp.player.app.remote

import cp.player.core.integration.ApiErrorDto
import cp.player.core.integration.MetaDto
import cp.player.core.integration.PlaybackDto
import cp.player.core.integration.QueueMode
import cp.player.core.integration.QueueRequestDto
import cp.player.core.integration.SearchRequestDto
import cp.player.core.integration.SearchResponseDto
import io.ktor.client.HttpClient
import io.ktor.client.engine.js.Js
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** 服务端返回的结构化错误；[code] 取自 `ApiErrorCodes`，可分支。 */
class RemoteException(val code: String, message: String) : Exception(message)

/**
 * CPPlayer 数据面（`/api/v1`）的浏览器端客户端。
 *
 * 只依赖 core 里**已发布的对外契约**（DTO 与路由），不碰 Provider 运行时 ——
 * 音源、鉴权头与解码都由原生端完成，网页只是遥控器 / 播放终端。
 *
 * @param baseUrl 形如 `http://192.168.1.2:8080`；网页由同一服务托管时就是 `location.origin`。
 * @param token 访问令牌；回环地址且未配置令牌时可为空。
 */
class RemoteClient(
    private val baseUrl: String,
    private val token: String?,
) {
    private val http = HttpClient(Js) {
        install(HttpTimeout) {
            connectTimeoutMillis = 4_000
            requestTimeoutMillis = 8_000
            socketTimeoutMillis = 8_000
        }
    }
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun meta(): MetaDto = get("/api/v1/meta", MetaDto.serializer())

    suspend fun playback(): PlaybackDto = get("/api/v1/playback", PlaybackDto.serializer())

    /** `play` / `pause` / `next` / `previous`；需要服务端 `allowRemoteControl`。 */
    suspend fun action(name: String): PlaybackDto =
        decode(http.post(url("/api/v1/playback/$name")) { auth() }, PlaybackDto.serializer())

    suspend fun search(keywords: String, limit: Int = 30): SearchResponseDto {
        val body = json.encodeToString(SearchRequestDto.serializer(), SearchRequestDto(keywords, limit = limit))
        return decode(
            http.post(url("/api/v1/search")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(body)
            },
            SearchResponseDto.serializer(),
        )
    }

    /**
     * 点播 / 入队（`POST /api/v1/playback/queue`，能力 `playbackQueue`）。
     * [mode] 取 [QueueMode] 的 `replace` / `append` / `next`。
     */
    suspend fun queue(mediaIds: List<String>, startIndex: Int = 0, mode: String = QueueMode.REPLACE): PlaybackDto {
        val body = json.encodeToString(
            QueueRequestDto.serializer(),
            QueueRequestDto(mediaIds, startIndex = startIndex, mode = mode),
        )
        return decode(
            http.post(url("/api/v1/playback/queue")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(body)
            },
            PlaybackDto.serializer(),
        )
    }

    fun close() = http.close()

    private suspend fun <T> get(path: String, serializer: KSerializer<T>): T =
        decode(http.get(url(path)) { auth() }, serializer)

    private suspend fun <T> decode(response: HttpResponse, serializer: KSerializer<T>): T {
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val error = runCatching { json.decodeFromString(ApiErrorDto.serializer(), text).error }.getOrNull()
            throw RemoteException(
                error?.code ?: "http_${response.status.value}",
                error?.message ?: "HTTP ${response.status.value}",
            )
        }
        return json.decodeFromString(serializer, text)
    }

    private fun url(path: String) = baseUrl.trimEnd('/') + path

    private fun io.ktor.client.request.HttpRequestBuilder.auth() {
        token?.takeIf { it.isNotEmpty() }?.let { header(HttpHeaders.Authorization, "Bearer $it") }
    }
}
