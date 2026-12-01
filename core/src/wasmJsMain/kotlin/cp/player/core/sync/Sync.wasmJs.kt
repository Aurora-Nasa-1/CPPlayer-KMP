package cp.player.core.sync

import cp.player.core.util.PlatformSupport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

private const val WEB_DEVICE_ID_PATH = "/cpplayer/data/device-id"

actual fun newDeviceId(): String {
    PlatformSupport.readTextFile(WEB_DEVICE_ID_PATH)?.takeIf { it.isNotBlank() }?.let { return it }
    val generated = buildString(24) {
        val hex = "0123456789abcdef"
        repeat(24) { append(hex[Random.nextInt(16)]) }
    }
    PlatformSupport.writeTextFile(WEB_DEVICE_ID_PATH, generated)
    return generated
}

actual fun defaultDeviceName(): String = "CPPlayer Web"

actual fun currentPlatformLabel(): String = "wasm"

private class NoopSyncDiscovery : SyncDiscovery {
    private val _peers = MutableStateFlow<List<PeerState>>(emptyList())
    override val peers: StateFlow<List<PeerState>> = _peers.asStateFlow()

    private val _running = MutableStateFlow(false)
    override val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _stats = MutableStateFlow(DiscoveryStats())
    override val stats: StateFlow<DiscoveryStats> = _stats.asStateFlow()

    override fun start() {}
    override fun stop() {}
}

actual fun createSyncDiscovery(
    identity: DeviceIdentity,
    resolveStreamPort: () -> Int,
    resolveFingerprint: () -> String?,
): SyncDiscovery = NoopSyncDiscovery()

actual object SyncTransport {
    actual class Server actual constructor(
        bindHost: String,
        bindPort: Int,
        snapshotProvider: () -> SyncSnapshot,
        onIncoming: (SyncSnapshot) -> Int,
        private val onStateChanged: (Boolean, String?) -> Unit,
        onHandoff: suspend (HandoffRequest) -> HandoffResult,
    ) {
        actual fun start() {
            onStateChanged(false, "Web/Wasm 端不支持启动局域网同步服务端")
        }

        actual fun stop() {
            onStateChanged(false, null)
        }
    }

    actual fun pull(address: String): SyncSnapshot? = null

    actual fun push(address: String, snapshot: SyncSnapshot): Int = 0

    actual fun handoff(address: String, request: HandoffRequest): HandoffResult? = null
}
