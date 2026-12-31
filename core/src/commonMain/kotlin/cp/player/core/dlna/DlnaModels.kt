package cp.player.core.dlna

import cp.player.core.util.PlatformContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 局域网中发现的 DLNA / UPnP MediaRenderer 设备。
 */
data class DlnaDevice(
    /** UPnP UDN（唯一标识，跨次发现稳定）。 */
    val id: String,
    /** 设备友好名称（如「客厅音箱」「Kodi」）。 */
    val friendlyName: String,
    val host: String,
    val locationUrl: String,
    val avTransportControlUrl: String,
    val renderingControlUrl: String? = null,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val lastSeenAt: Long = 0L,
)

/**
 * 待投送到 DLNA 设备的媒体条目。
 */
data class DlnaMediaItem(
    val uri: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val coverUrl: String? = null,
    val mimeType: String = "audio/mpeg",
    val durationMs: Long = 0L,
    /** 仅当远端无法直接携带自定义头或为本地文件/HTTPS 时由本地 HTTP 代理转发使用。 */
    val headers: Map<String, String> = emptyMap(),
)

/**
 * 当前活跃的 DLNA 投屏会话快照。
 */
data class DlnaCastSession(
    val device: DlnaDevice,
    val trackId: String,
    val trackTitle: String,
    val artist: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** 0..100，若设备不支持 RenderingControl 读取则为 null。 */
    val volume: Int? = null,
    val muted: Boolean = false,
    val transportState: String = "",
    val lastError: String? = null,
)

sealed interface DlnaCastResult {
    data object Ok : DlnaCastResult
    data class Failed(val message: String) : DlnaCastResult
}

/**
 * DLNA 发送端（DMC: Digital Media Controller）控制器契约。
 */
interface DlnaController {
    val devices: StateFlow<List<DlnaDevice>>
    val scanning: StateFlow<Boolean>
    val lastError: StateFlow<String?>
    val activeSession: StateFlow<DlnaCastSession?>

    fun startDiscovery()
    fun stopDiscovery()
    fun refreshDiscovery()

    suspend fun cast(
        device: DlnaDevice,
        media: DlnaMediaItem,
        startPlaying: Boolean = true,
        trackId: String = "",
    ): DlnaCastResult

    suspend fun play(): DlnaCastResult
    suspend fun pause(): DlnaCastResult
    suspend fun stopCasting(): DlnaCastResult
    suspend fun seekTo(positionMs: Long): DlnaCastResult
    suspend fun setVolume(percent: Int): DlnaCastResult
    suspend fun setMute(muted: Boolean): DlnaCastResult
}

object NoOpDlnaController : DlnaController {
    private val emptyDevices = MutableStateFlow<List<DlnaDevice>>(emptyList())
    private val notScanning = MutableStateFlow(false)
    private val noError = MutableStateFlow<String?>(null)
    private val noSession = MutableStateFlow<DlnaCastSession?>(null)

    override val devices: StateFlow<List<DlnaDevice>> = emptyDevices
    override val scanning: StateFlow<Boolean> = notScanning
    override val lastError: StateFlow<String?> = noError
    override val activeSession: StateFlow<DlnaCastSession?> = noSession

    override fun startDiscovery() {}
    override fun stopDiscovery() {}
    override fun refreshDiscovery() {}

    override suspend fun cast(
        device: DlnaDevice,
        media: DlnaMediaItem,
        startPlaying: Boolean,
        trackId: String,
    ): DlnaCastResult = DlnaCastResult.Failed("DLNA not supported on this platform")

    override suspend fun play(): DlnaCastResult = DlnaCastResult.Failed("DLNA not supported")
    override suspend fun pause(): DlnaCastResult = DlnaCastResult.Failed("DLNA not supported")
    override suspend fun stopCasting(): DlnaCastResult = DlnaCastResult.Ok
    override suspend fun seekTo(positionMs: Long): DlnaCastResult = DlnaCastResult.Failed("DLNA not supported")
    override suspend fun setVolume(percent: Int): DlnaCastResult = DlnaCastResult.Failed("DLNA not supported")
    override suspend fun setMute(muted: Boolean): DlnaCastResult = DlnaCastResult.Failed("DLNA not supported")
}

expect fun createDlnaController(context: PlatformContext? = null): DlnaController
