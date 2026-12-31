package cp.player.core.dlna

import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 基于 SSDP（UDP M-SEARCH）+ UPnP SOAP + 本地 HTTP 代理的 JVM 共享 DLNA 发送端实现。
 * Android 与 Desktop 共用同一份代码；平台侧仅注入 MulticastLock 与 `content://` 读取器。
 */
internal class JvmDlnaController(
    private val onAcquireMulticast: (() -> Unit)? = null,
    private val onReleaseMulticast: (() -> Unit)? = null,
    contentOpener: ((uri: String) -> DlnaMediaProxy.ContentStream?)? = null,
) : DlnaController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val soap = DlnaSoapClient()
    private val proxy = DlnaMediaProxy(contentOpener)

    private val _devices = MutableStateFlow<List<DlnaDevice>>(emptyList())
    override val devices: StateFlow<List<DlnaDevice>> = _devices.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    override val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _activeSession = MutableStateFlow<DlnaCastSession?>(null)
    override val activeSession: StateFlow<DlnaCastSession?> = _activeSession.asStateFlow()

    private val discoveryRefCount = AtomicInteger(0)
    private val discoveredById = ConcurrentHashMap<String, DlnaDevice>()
    private val fetchingLocations = ConcurrentHashMap.newKeySet<String>()

    private var discoveryJob: Job? = null
    private var pollJob: Job? = null

    @Synchronized
    override fun startDiscovery() {
        discoveryRefCount.incrementAndGet()
        if (discoveryJob?.isActive == true) return
        runCatching { onAcquireMulticast?.invoke() }
        discoveryJob = scope.launch { runDiscoveryLoop() }
    }

    @Synchronized
    override fun stopDiscovery() {
        val left = discoveryRefCount.decrementAndGet().coerceAtLeast(0)
        discoveryRefCount.set(left)
        if (left > 0) return
        discoveryJob?.cancel()
        discoveryJob = null
        _scanning.value = false
        runCatching { onReleaseMulticast?.invoke() }
    }

    override fun refreshDiscovery() {
        scope.launch { sendSearchBurst() }
    }

    override suspend fun cast(
        device: DlnaDevice,
        media: DlnaMediaItem,
        startPlaying: Boolean,
        trackId: String,
    ): DlnaCastResult = withContext(Dispatchers.IO) {
        val resolvedUrl = try {
            proxy.prepareMediaUrl(media, device.host)
        } catch (t: Throwable) {
            return@withContext DlnaCastResult.Failed("Proxy start failed: ${t.message ?: t.javaClass.simpleName}")
        }
        val metadata = DlnaXml.buildDidlLite(
            mediaUrl = resolvedUrl,
            title = media.title,
            artist = media.artist,
            album = media.album,
            coverUrl = media.coverUrl,
            mimeType = media.mimeType,
            durationMs = media.durationMs,
        )

        val setResp = soap.setAvTransportUri(device, resolvedUrl, metadata)
        if (!setResp.ok) {
            return@withContext DlnaCastResult.Failed(
                setResp.errorMessage ?: "SetAVTransportURI failed",
            )
        }

        if (startPlaying) {
            val playResp = soap.play(device)
            if (!playResp.ok) {
                return@withContext DlnaCastResult.Failed(
                    playResp.errorMessage ?: "Play failed",
                )
            }
        }

        val initialVolume = soap.getVolume(device)
        _activeSession.value = DlnaCastSession(
            device = device,
            trackId = trackId,
            trackTitle = media.title,
            artist = media.artist,
            isPlaying = startPlaying,
            positionMs = 0L,
            durationMs = media.durationMs,
            volume = initialVolume,
            transportState = if (startPlaying) "PLAYING" else "STOPPED",
        )
        startPolling(device)
        DlnaCastResult.Ok
    }

    override suspend fun play(): DlnaCastResult = withContext(Dispatchers.IO) {
        val session = _activeSession.value ?: return@withContext DlnaCastResult.Failed("No active DLNA session")
        val resp = soap.play(session.device)
        if (resp.ok) {
            _activeSession.value = _activeSession.value?.copy(isPlaying = true, transportState = "PLAYING", lastError = null)
            DlnaCastResult.Ok
        } else {
            DlnaCastResult.Failed(resp.errorMessage ?: "Play failed")
        }
    }

    override suspend fun pause(): DlnaCastResult = withContext(Dispatchers.IO) {
        val session = _activeSession.value ?: return@withContext DlnaCastResult.Failed("No active DLNA session")
        val resp = soap.pause(session.device)
        if (resp.ok) {
            _activeSession.value = _activeSession.value?.copy(isPlaying = false, transportState = "PAUSED_PLAYBACK", lastError = null)
            DlnaCastResult.Ok
        } else {
            DlnaCastResult.Failed(resp.errorMessage ?: "Pause failed")
        }
    }

    override suspend fun stopCasting(): DlnaCastResult = withContext(Dispatchers.IO) {
        val session = _activeSession.value
        pollJob?.cancel()
        pollJob = null
        _activeSession.value = null
        proxy.clear()
        if (session != null) {
            val resp = soap.stop(session.device)
            if (!resp.ok) {
                return@withContext DlnaCastResult.Failed(resp.errorMessage ?: "Stop failed")
            }
        }
        DlnaCastResult.Ok
    }

    override suspend fun seekTo(positionMs: Long): DlnaCastResult = withContext(Dispatchers.IO) {
        val session = _activeSession.value ?: return@withContext DlnaCastResult.Failed("No active DLNA session")
        val target = positionMs.coerceAtLeast(0L)
        val resp = soap.seek(session.device, target)
        if (resp.ok) {
            _activeSession.value = _activeSession.value?.copy(positionMs = target, lastError = null)
            DlnaCastResult.Ok
        } else {
            DlnaCastResult.Failed(resp.errorMessage ?: "Seek failed")
        }
    }

    override suspend fun setVolume(percent: Int): DlnaCastResult = withContext(Dispatchers.IO) {
        val session = _activeSession.value ?: return@withContext DlnaCastResult.Failed("No active DLNA session")
        val clamped = percent.coerceIn(0, 100)
        val resp = soap.setVolume(session.device, clamped)
        if (resp.ok) {
            _activeSession.value = _activeSession.value?.copy(volume = clamped, lastError = null)
            DlnaCastResult.Ok
        } else {
            DlnaCastResult.Failed(resp.errorMessage ?: "SetVolume failed")
        }
    }

    override suspend fun setMute(muted: Boolean): DlnaCastResult = withContext(Dispatchers.IO) {
        val session = _activeSession.value ?: return@withContext DlnaCastResult.Failed("No active DLNA session")
        val resp = soap.setMute(session.device, muted)
        if (resp.ok) {
            _activeSession.value = _activeSession.value?.copy(muted = muted, lastError = null)
            DlnaCastResult.Ok
        } else {
            DlnaCastResult.Failed(resp.errorMessage ?: "SetMute failed")
        }
    }

    private fun startPolling(device: DlnaDevice) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (currentCoroutineContext().isActive) {
                delay(POLL_INTERVAL_MS)
                val current = _activeSession.value ?: break
                if (current.device.id != device.id) break
                val pos = soap.getPositionInfo(device)
                val state = soap.getTransportState(device)
                val vol = soap.getVolume(device)
                _activeSession.value = _activeSession.value?.let { s ->
                    if (s.device.id != device.id) s
                    else s.copy(
                        positionMs = pos?.relTimeMs ?: s.positionMs,
                        durationMs = pos?.trackDurationMs?.takeIf { it > 0L } ?: s.durationMs,
                        transportState = state ?: s.transportState,
                        isPlaying = when (state) {
                            "PLAYING", "TRANSITIONING" -> true
                            "PAUSED_PLAYBACK", "STOPPED", "NO_MEDIA_PRESENT" -> false
                            else -> s.isPlaying
                        },
                        volume = vol ?: s.volume,
                    )
                }
            }
        }
    }

    private suspend fun runDiscoveryLoop() {
        _scanning.value = true
        _lastError.value = null
        try {
            while (currentCoroutineContext().isActive) {
                sendSearchBurst()
                pruneStaleDevices()
                delay(DISCOVERY_INTERVAL_MS)
            }
        } catch (t: Throwable) {
            if (currentCoroutineContext().isActive) {
                _lastError.value = t.message ?: t.javaClass.simpleName
            }
        } finally {
            _scanning.value = false
        }
    }

    private suspend fun sendSearchBurst() {
        val groupAddr = InetSocketAddress(InetAddress.getByName(SSDP_HOST), SSDP_PORT)
        val targets = listOf(
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:service:AVTransport:1",
        )
        val bindAddresses = localIpv4Addresses().ifEmpty { listOf<InetAddress?>(null) }

        val sockets = ArrayList<DatagramSocket>()
        try {
            for (localIp in bindAddresses) {
                val sock = runCatching {
                    DatagramSocket(null).apply {
                        reuseAddress = true
                        bind(if (localIp != null) InetSocketAddress(localIp, 0) else InetSocketAddress(0))
                        soTimeout = 400
                    }
                }.getOrNull() ?: continue
                sockets.add(sock)

                for (st in targets) {
                    val payload = buildMSearch(st).toByteArray(Charsets.US_ASCII)
                    runCatching { sock.send(DatagramPacket(payload, payload.size, groupAddr)) }
                }
            }

            if (sockets.isEmpty()) {
                _lastError.value = "No available network socket for SSDP discovery"
                return
            }

            val deadline = currentTimeMillis() + SEARCH_LISTEN_WINDOW_MS
            val buffer = ByteArray(4096)
            while (currentCoroutineContext().isActive && currentTimeMillis() < deadline) {
                for (sock in sockets) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    val got = runCatching { sock.receive(packet) }.isSuccess
                    if (got) {
                        val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        handleSsdpPacket(text)
                    }
                }
            }
            _lastError.value = null
        } catch (t: Throwable) {
            if (currentCoroutineContext().isActive) {
                _lastError.value = t.message ?: t.javaClass.simpleName
            }
        } finally {
            sockets.forEach { runCatching { it.close() } }
        }
    }

    private fun handleSsdpPacket(raw: String) {
        val headers = LinkedHashMap<String, String>()
        for (line in raw.lineSequence()) {
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        val location = headers["location"]?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: return

        val now = currentTimeMillis()
        // 已缓存的同一 location 只需刷新 lastSeenAt，不必反复拉 XML
        val existing = discoveredById.values.firstOrNull { it.locationUrl == location }
        if (existing != null) {
            discoveredById[existing.id] = existing.copy(lastSeenAt = now)
            publishDevices()
            return
        }

        if (!fetchingLocations.add(location)) return
        scope.launch {
            try {
                val xml = fetchText(location) ?: return@launch
                val device = DlnaXml.parseDeviceDescription(location, xml, currentTimeMillis()) ?: return@launch
                discoveredById[device.id] = device
                publishDevices()
            } finally {
                fetchingLocations.remove(location)
            }
        }
    }

    private fun fetchText(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 4_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CPPlayer-DLNA/1.0 UPnP/1.1")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun publishDevices() {
        _devices.value = discoveredById.values.sortedBy { it.friendlyName.lowercase() }
    }

    private fun pruneStaleDevices() {
        val cutoff = currentTimeMillis() - DEVICE_STALE_MS
        var removed = false
        val iter = discoveredById.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.value.lastSeenAt < cutoff) {
                iter.remove()
                removed = true
            }
        }
        if (removed) publishDevices()
    }

    private fun localIpv4Addresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { nif ->
                runCatching { nif.isUp && !nif.isLoopback && nif.supportsMulticast() }.getOrDefault(false)
            }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet4Address>()
            .filter { it.isSiteLocalAddress }
    }.getOrDefault(emptyList())

    private fun buildMSearch(st: String): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $SSDP_HOST:$SSDP_PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: $st\r\n" +
            "USER-AGENT: CPPlayer-DLNA/1.0 UPnP/1.1\r\n" +
            "\r\n"

    private companion object {
        const val SSDP_HOST = "239.255.255.250"
        const val SSDP_PORT = 1900
        const val SEARCH_LISTEN_WINDOW_MS = 2_400L
        const val DISCOVERY_INTERVAL_MS = 8_000L
        const val DEVICE_STALE_MS = 45_000L
        const val POLL_INTERVAL_MS = 1_500L
    }
}
