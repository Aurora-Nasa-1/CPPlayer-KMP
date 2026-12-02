package cp.player.core.control

import cp.player.core.integration.IntegrationRouteMount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private class NoopLocalServer : LocalServer {
    private val _status = MutableStateFlow(LocalServerStatus(running = false))
    override val status: StateFlow<LocalServerStatus> = _status.asStateFlow()
    override fun start() {}
    override fun stop() {}
}

actual fun createLocalServer(
    config: LocalServerConfig,
    integration: IntegrationRouteMount?,
    activeConfig: () -> LocalServerConfig,
    resolveStreamUrl: suspend (mediaId: String?) -> StreamTarget?,
): LocalServer = NoopLocalServer()

actual fun resolveAdvertisedHost(bindAddress: String): String =
    bindAddress.ifBlank { "127.0.0.1" }

private class NoopExternalPusher : ExternalPusher {
    private fun unsupported(): PushResult = PushResult.Failed("Web/Wasm 端不支持向局域网接收端推送")
    override suspend fun health(): PushResult = unsupported()
    override suspend fun playUrl(track: PushTrack): PushResult = unsupported()
    override suspend fun pushQueue(tracks: List<PushTrack>, autoplay: Boolean, startIndex: Int): PushResult = unsupported()
    override suspend fun enqueue(track: PushTrack, playNow: Boolean): PushResult = unsupported()
    override suspend fun clearQueue(): PushResult = unsupported()
    override suspend fun transport(action: String): PushResult = unsupported()
    override suspend fun status(): PushResult = unsupported()
}

actual fun createExternalPusher(configProvider: () -> LocalServerConfig): ExternalPusher = NoopExternalPusher()
