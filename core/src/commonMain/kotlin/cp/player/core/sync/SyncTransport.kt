package cp.player.core.sync

/**
 * 局域网同步传输层跨平台契约。
 *
 * JVM（Android / Desktop）由 `SyncTransport.jvm.kt` 提供 Ktor CIO 服务端与 HTTP 客户端实现；
 * Wasm 等不支持监听端口的平台提供空实现。
 */
expect object SyncTransport {
    class Server(
        bindHost: String = "0.0.0.0",
        bindPort: Int = SYNC_HTTP_PORT,
        snapshotProvider: () -> SyncSnapshot,
        onIncoming: (SyncSnapshot) -> Int,
        onStateChanged: (Boolean, String?) -> Unit,
        onHandoff: suspend (HandoffRequest) -> HandoffResult = {
            HandoffResult(accepted = false, message = "对端不支持转移播放")
        },
    ) {
        fun start()
        fun stop()
    }

    fun pull(address: String): SyncSnapshot?
    fun pullPage(address: String, offset: Int, limit: Int): SyncSnapshot?
    fun push(address: String, snapshot: SyncSnapshot): Int
    fun handoff(address: String, request: HandoffRequest): HandoffResult?
}
