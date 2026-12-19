package cp.player.core.sync

import cp.player.core.util.isTcpPortBindable
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * 局域网同步的传输层（Android / Desktop 共用 `jvmMain`）。
 *
 * ### 为什么是 public 而不是 internal
 * 调用方是应用层的 `AppModel`（不在 core 模块里）—— 与发现层不同：
 * 发现层藏在 expect/actual 工厂后面，可以 internal；传输层没有那样的间接层，
 * 强行 internal 只会让 app 层编译不过。public 的同时把安全边界写在类 KDoc 里，
 * 让读代码的人第一眼就看到「这是未认证的」。
 *
 * ### 安全模型（v1，如实说明）
 * **未认证**。开关默认关；开启即意味着「同一局域网内的任何设备都能读写本机的听歌记录」。
 * 之所以这样取舍：用户要的是「无感」—— 每台设备都要输一遍配对码的方案做出来
 * 就是「入口不明确」的另一种形态。防线落在三处：
 * 1. 开关默认关、进入设备页即知即改；
 * 2. 能被读写的**只有听歌记录**（无账号、无凭据、无歌单收藏）；
 * 3. 入站记录过 [SyncMerge.sanitize] 严格校验，畸形/越界数据直接丢弃。
 * 配对（方案 §3.3）落地后应替换成令牌鉴权 —— 那是下一步，不是现在。
 */
actual object SyncTransport {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // ============ 服务端 ============

    /**
     * 嵌入式同步服务。
     *
     * 独立于 `LocalServer`：端口、生命周期、开关都是自己的。
     * 绑定 `0.0.0.0` —— 局域网同步的本意就是让别的设备连进来；
     * 关闭开关即整个服务停掉、端口释放。
     */
    actual class Server actual constructor(
        private val bindHost: String,
        private val bindPort: Int,
        private val snapshotProvider: () -> SyncSnapshot,
        private val onIncoming: (SyncSnapshot) -> Int,
        private val onStateChanged: (Boolean, String?) -> Unit,
        private val onHandoff: suspend (HandoffRequest) -> HandoffResult,
    ) {
        private var server: EmbeddedServer<*, *>? = null

        actual fun start() {
            if (server != null) return
            // ⚠️ 必须先探测：CIO 的绑定发生在引擎内部 accept 协程里，
            // `start(wait = false)` 的 try/catch 接不住 BindException（会直达全局
            // 未捕获处理器，Android 上直接杀进程）。占不上就降级为状态报错，
            // 用户感知是「同步不可用」，而不是整个 App 闪退。见 isTcpPortBindable。
            if (!isTcpPortBindable(bindHost, bindPort)) {
                onStateChanged(
                    false,
                    "同步服务端口 $bindPort 被占用（可能有另一个 CPPlayer 实例正在运行）",
                )
                return
            }
            try {
                val s = embeddedServer(CIO, port = bindPort, host = bindHost) {
                    routing {
                        get(SYNC_ROUTE_RECORDS) {
                            val base = snapshotProvider()
                            val offsetParam = call.request.queryParameters["offset"]?.toIntOrNull()
                            val limitParam = call.request.queryParameters["limit"]?.toIntOrNull()
                            val payload = if (offsetParam != null || limitParam != null) {
                                val all = base.records
                                val safeOffset = (offsetParam ?: 0).coerceIn(0, all.size)
                                val safeLimit = (limitParam ?: SYNC_DEFAULT_CHUNK_SIZE).coerceIn(1, SYNC_DEFAULT_CHUNK_SIZE * 5)
                                val slice = all.subList(safeOffset, minOf(safeOffset + safeLimit, all.size))
                                base.copy(
                                    records = slice,
                                    totalCount = all.size,
                                    offset = safeOffset,
                                    hasMore = safeOffset + slice.size < all.size,
                                )
                            } else {
                                base.copy(totalCount = base.records.size, offset = 0, hasMore = false)
                            }
                            call.respondJson(json.encodeToString(payload))
                        }
                        post(SYNC_ROUTE_RECORDS) {
                            val body = call.receiveText()
                            val snapshot = runCatching {
                                json.decodeFromString(SyncSnapshot.serializer(), body)
                            }.getOrNull()
                            if (snapshot == null) {
                                call.respondJson(
                                    json.encodeToString(SyncAck(accepted = 0, error = "无法解析")),
                                    HttpStatusCode.BadRequest,
                                )
                                return@post
                            }
                            if (snapshot.deviceId.isBlank()) {
                                call.respondJson(
                                    json.encodeToString(SyncAck(accepted = 0, error = "缺少 deviceId")),
                                    HttpStatusCode.BadRequest,
                                )
                                return@post
                            }
                            val accepted = onIncoming(snapshot)
                            call.respondJson(json.encodeToString(SyncAck(accepted = accepted)))
                        }
                        post(SYNC_ROUTE_HANDOFF) {
                            val body = call.receiveText()
                            val raw = runCatching {
                                json.decodeFromString(HandoffRequest.serializer(), body)
                            }.getOrNull()
                            val req = raw?.let { HandoffGuard.sanitized(it) }
                            if (req == null) {
                                call.respondJson(
                                    json.encodeToString(HandoffResult(accepted = false, message = "请求无效")),
                                    HttpStatusCode.BadRequest,
                                )
                                return@post
                            }
                            val result = onHandoff(req)
                            call.respondJson(json.encodeToString(result))
                        }
                    }
                }
                s.start(wait = false)
                server = s
                onStateChanged(true, null)
            } catch (t: Throwable) {
                server = null
                onStateChanged(false, "同步服务启动失败：${t.message ?: t.javaClass.simpleName}")
            }
        }

        actual fun stop() {
            runCatching { server?.stop(gracePeriodMillis = 200, timeoutMillis = 500) }
            server = null
            onStateChanged(false, null)
        }
    }

    // ============ 客户端 ============

    /**
     * 拉取对端记录。
     *
     * 用 `HttpURLConnection` 而不是 Ktor client：只需「发一个请求读响应」，
     * 与 `ExternalPusher.jvm.kt` 同一条既有路径，不为它引入第二个 HTTP 客户端。
     */
    actual fun pull(address: String): SyncSnapshot? {
        val body = request("GET", "http://$address:$SYNC_HTTP_PORT$SYNC_ROUTE_RECORDS", null, readTimeoutMs = 20_000) ?: return null
        return runCatching { json.decodeFromString(SyncSnapshot.serializer(), body) }.getOrNull()
    }

    /** 分页拉取对端记录，确保全量历史不会因单响应过大而超时或被截断。 */
    actual fun pullPage(address: String, offset: Int, limit: Int): SyncSnapshot? {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, SYNC_DEFAULT_CHUNK_SIZE * 5)
        val url = "http://$address:$SYNC_HTTP_PORT$SYNC_ROUTE_RECORDS?offset=$safeOffset&limit=$safeLimit"
        val body = request("GET", url, null, readTimeoutMs = 20_000) ?: return null
        return runCatching { json.decodeFromString(SyncSnapshot.serializer(), body) }.getOrNull()
    }

    /**
     * 把**合并后的并集**推给对端。
     *
     * 推并集（而不是只推自己的新增）是双向同步的关键：对端收到后按 id 去重，
     * 缺的那部分正好是它没有的 —— 一来一回，两边都齐了。
     */
    actual fun push(address: String, snapshot: SyncSnapshot): Int {
        val body = request(
            "POST",
            "http://$address:$SYNC_HTTP_PORT$SYNC_ROUTE_RECORDS",
            json.encodeToString(snapshot),
            readTimeoutMs = 20_000,
        ) ?: return 0
        return runCatching {
            json.decodeFromString(SyncAck.serializer(), body).accepted
        }.getOrDefault(0)
    }

    /**
     * 发起无缝转移。
     *
     * ⚠️ **调用方在收到 `accepted=true` 之前绝不能停本机播放** —— 目标端是
     * 「真的出声了」才应答的，所以这个调用的返回就是 READY 信号本身。
     * 读超时比目标端的起播窗口多几秒，给回包留出余量。
     * 返回 null = 设备无响应/超时 —— 调用方应保持本机播放不动并如实提示。
     */
    actual fun handoff(address: String, request: HandoffRequest): HandoffResult? {
        val body = request(
            "POST",
            "http://$address:$SYNC_HTTP_PORT$SYNC_ROUTE_HANDOFF",
            json.encodeToString(request),
            readTimeoutMs = (request.startTimeoutMs.coerceAtMost(HANDOFF_MAX_START_TIMEOUT_MS) + 5_000)
                .coerceAtLeast(10_000).toInt(),
        ) ?: return null
        return runCatching { json.decodeFromString(HandoffResult.serializer(), body) }.getOrNull()
    }

    private fun request(method: String, url: String, body: String?, readTimeoutMs: Int = 8_000): String? = runCatching {
        val conn = (java.net.URI.create(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 3_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            setRequestProperty("Accept", "application/json")
        }
        if (body != null) {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = runCatching {
            (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use(BufferedReader::readText)
        }.getOrNull().orEmpty()
        runCatching { conn.disconnect() }
        if (code !in 200..299) return@runCatching null
        text
    }.getOrNull()
}

/** 推送的应答。 */
@kotlinx.serialization.Serializable
data class SyncAck(val accepted: Int = 0, val error: String? = null)

/** 两个路由处理里的公共小工具：统一 JSON 响应。 */
private suspend fun io.ktor.server.application.ApplicationCall.respondJson(text: String) {
    respondText(text, io.ktor.http.ContentType.Application.Json)
}

private suspend fun io.ktor.server.application.ApplicationCall.respondJson(
    text: String,
    status: HttpStatusCode,
) {
    respondText(text, io.ktor.http.ContentType.Application.Json, status)
}

