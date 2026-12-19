package cp.player.app

import cp.player.app.version.AppVersion
import cp.player.core.MusicBackend
import cp.player.core.flags.InstallIdentity
import cp.player.core.insights.PlayRecord
import cp.player.core.sync.DeviceIdentity
import cp.player.core.sync.DiscoveryStats
import cp.player.core.sync.HANDOFF_MAX_START_TIMEOUT_MS
import cp.player.core.sync.HandoffRequest
import cp.player.core.sync.HandoffResult
import cp.player.core.sync.HandoffTrack
import cp.player.core.sync.PeerState
import cp.player.core.sync.Peers
import cp.player.core.sync.SYNC_DEFAULT_CHUNK_SIZE
import cp.player.core.sync.SyncDiscovery
import cp.player.core.sync.SyncMerge
import cp.player.core.sync.SyncSnapshot
import cp.player.core.sync.SyncTransport
import cp.player.core.sync.createSyncDiscovery
import cp.player.core.sync.currentPlatformLabel
import cp.player.core.sync.defaultDeviceName
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 局域网设备发现、听歌记录无感同步与无缝转移播放控制器（从 [AppModel] 拆出）。
 */
internal class AppLanSyncController(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
    private val streamPortProvider: () -> Int,
    private val insightsProvider: () -> AppInsightsController,
) {
    private val settings: SettingsStorage get() = settingsProvider()
    private val playback get() = backendProvider().playbackController

    private companion object {
        const val KEY_DEVICE_NAME = "device_name"
        const val KEY_LAN_VISIBLE = "lan_visible"
        const val KEY_LAN_SYNC = "lan_sync_enabled"
        const val SYNC_INTERVAL_MS = 60_000L
        const val SYNC_CHUNK_SIZE = SYNC_DEFAULT_CHUNK_SIZE
        const val SYNC_MAX_PAGES = 200
    }

    val deviceIdentity: DeviceIdentity by lazy {
        val deviceId = InstallIdentity.getOrCreate(settings)
        val name = settings.getString(KEY_DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: defaultDeviceName().also { settings.putString(KEY_DEVICE_NAME, it) }
        DeviceIdentity(
            deviceId = deviceId,
            name = name,
            platform = currentPlatformLabel(),
            appVersion = AppVersion.fullVersion,
        )
    }

    private val deviceDiscovery: SyncDiscovery by lazy {
        createSyncDiscovery(
            identity = deviceIdentity,
            resolveStreamPort = streamPortProvider,
        )
    }

    val discoveredPeersFlow: StateFlow<List<PeerState>> get() = deviceDiscovery.peers
    val deviceDiscoveryRunningFlow: StateFlow<Boolean> get() = deviceDiscovery.running
    val deviceDiscoveryErrorFlow: StateFlow<String?> get() = deviceDiscovery.lastError
    val deviceDiscoveryStatsFlow: StateFlow<DiscoveryStats> get() = deviceDiscovery.stats

    val lanVisiblePref = boolPref(settingsProvider, KEY_LAN_VISIBLE, default = true) { visible ->
        if (visible) startDeviceDiscovery() else deviceDiscovery.stop()
    }

    fun restoreLanVisibility() {
        if (lanVisiblePref.value) startDeviceDiscovery()
    }

    fun startDeviceDiscovery() {
        deviceDiscovery.start()
    }

    fun stopDeviceDiscovery() {
        if (!lanVisiblePref.value) deviceDiscovery.stop()
    }

    val lanSyncEnabledPref = boolPref(settingsProvider, KEY_LAN_SYNC, default = false) { enabled ->
        if (enabled) startLanSync() else stopLanSync()
    }

    private val _lanSyncState = MutableStateFlow(AppModel.LanSyncState())
    val lanSyncStateFlow: StateFlow<AppModel.LanSyncState> = _lanSyncState.asStateFlow()

    private var syncServer: SyncTransport.Server? = null
    private var syncLoopJob: Job? = null

    fun restoreLanSync() {
        if (lanSyncEnabledPref.value) startLanSync()
    }

    private val _handoffState = MutableStateFlow<AppModel.HandoffState?>(null)
    val handoffStateFlow: StateFlow<AppModel.HandoffState?> = _handoffState.asStateFlow()
    private val handoffSending = MutableStateFlow(false)

    fun handoffTo(address: String, deviceName: String) {
        val st = playback.state.value
        val track = st.currentTrack ?: run {
            _handoffState.value = AppModel.HandoffState.NoTrack
            return
        }
        val wasPlaying = st.isPlaying
        val positionMs = st.positionMs
        val queue = st.queue.map {
            HandoffTrack(
                mediaId = it.mediaId,
                title = it.title,
                artist = it.artist,
                album = it.album,
                coverUrl = it.coverUrl,
                durationMs = it.durationMs,
            )
        }
        val queueIndex = st.currentIndex
            .takeIf { queue.isNotEmpty() && it in queue.indices && queue[it].mediaId == track.id }
            ?: -1
        if (!handoffSending.compareAndSet(expect = false, update = true)) return
        _handoffState.value = AppModel.HandoffState.Starting(deviceName)
        scope.launch(Dispatchers.Main) {
            try {
                val result = withContext(PlatformDispatchers.IO) {
                    SyncTransport.handoff(
                        address,
                        HandoffRequest(
                            fromDeviceId = deviceIdentity.deviceId,
                            fromName = deviceIdentity.name,
                            mediaId = track.id,
                            trackName = track.name,
                            artist = track.artist,
                            positionMs = positionMs,
                            wasPlaying = wasPlaying,
                            sentAt = currentTimeMillis(),
                            queue = queue,
                            queueIndex = queueIndex,
                            startTimeoutMs = HANDOFF_MAX_START_TIMEOUT_MS,
                        ),
                    )
                }
                if (result?.accepted == true) {
                    val current = playback.state.value
                    if (wasPlaying && current.currentTrack?.id == track.id && current.isPlaying) {
                        playback.pause()
                    }
                    _handoffState.value = AppModel.HandoffState.Done(deviceName)
                } else {
                    _handoffState.value = AppModel.HandoffState.Failed(result?.message)
                }
            } finally {
                handoffSending.value = false
            }
        }
    }

    private suspend fun receiveHandoff(req: HandoffRequest): HandoffResult {
        val result = withContext(Dispatchers.Main) {
            val queueIndex = req.queueIndex.takeIf { req.queue.getOrNull(it)?.mediaId == req.mediaId }
            val accepted = withTimeoutOrNull(req.startTimeoutMs) {
                playback.takeOverQueue(
                    mediaIds = if (queueIndex != null) req.queue.map { it.mediaId } else listOf(req.mediaId),
                    startIndex = queueIndex ?: 0,
                    positionMs = req.positionMs,
                    playWhenReady = req.wasPlaying,
                )
            }
            when (accepted) {
                true -> HandoffResult(accepted = true)
                false -> HandoffResult(message = "本机未能接管该曲目")
                null -> HandoffResult(message = "本机播放未能在时限内启动")
            }
        }
        val from = req.fromName.ifBlank { req.fromDeviceId.take(8) }
        _handoffState.value = if (result.accepted) {
            AppModel.HandoffState.TakenOver(from, req.trackName)
        } else {
            AppModel.HandoffState.TakeOverFailed(req.fromName.ifBlank { from }, result.message.orEmpty())
        }
        return result
    }

    private fun startLanSync() {
        if (syncServer == null) {
            val server = SyncTransport.Server(
                snapshotProvider = {
                    SyncSnapshot(
                        deviceId = deviceIdentity.deviceId,
                        name = deviceIdentity.name,
                        records = insightsProvider().recordsSnapshot(),
                    )
                },
                onIncoming = { snapshot -> ingestRemote(snapshot) },
                onHandoff = { req -> receiveHandoff(req) },
                onStateChanged = { running, err ->
                    _lanSyncState.value = _lanSyncState.value.copy(serverRunning = running, error = err)
                },
            )
            server.start()
            syncServer = server
        }
        startDeviceDiscovery()
        if (syncLoopJob == null) {
            syncLoopJob = scope.launch(PlatformDispatchers.IO) {
                syncWithOnlinePeers()
                while (true) {
                    delay(SYNC_INTERVAL_MS)
                    syncWithOnlinePeers()
                }
            }
        }
    }

    private fun stopLanSync() {
        syncLoopJob?.cancel()
        syncLoopJob = null
        syncServer?.stop()
        syncServer = null
        _lanSyncState.value = _lanSyncState.value.copy(serverRunning = false)
    }

    fun syncNow() {
        scope.launch(PlatformDispatchers.IO) { syncWithOnlinePeers() }
    }

    private suspend fun syncWithOnlinePeers() {
        val now = currentTimeMillis()
        val online = Peers.online(deviceDiscovery.peers.value, now)
        if (online.isEmpty()) {
            _lanSyncState.value = _lanSyncState.value.copy(lastSyncAt = now, lastSyncSummary = "没有在线设备")
            return
        }
        val insights = insightsProvider()
        var contacted = 0
        var pushed = 0
        val collected = ArrayList<PlayRecord>()
        online.forEach { peer ->
            val theirsRaw = pullAllRecords(peer.address) ?: return@forEach
            contacted++
            val mine = insights.recordsSnapshot()
            val theirs = SyncMerge.sanitize(theirsRaw, now)
            val missingOnPeer = SyncMerge.missing(theirs, mine)
            if (missingOnPeer.isNotEmpty()) {
                val totalToPush = missingOnPeer.size
                missingOnPeer.chunked(SYNC_CHUNK_SIZE).forEachIndexed { idx, chunk ->
                    val offset = idx * SYNC_CHUNK_SIZE
                    pushed += SyncTransport.push(
                        peer.address,
                        SyncSnapshot(
                            deviceId = deviceIdentity.deviceId,
                            name = deviceIdentity.name,
                            records = chunk,
                            totalCount = totalToPush,
                            offset = offset,
                            hasMore = offset + chunk.size < totalToPush,
                        ),
                    )
                }
            }
            collected.addAll(SyncMerge.missing(mine, theirs))
        }
        val incoming = SyncMerge.deduplicate(collected)
        val received = insights.appendSyncedRecords(incoming, sorted = true)
        _lanSyncState.value = _lanSyncState.value.copy(
            lastSyncAt = now,
            lastSyncSummary = "联系 $contacted 台 · 收到 $received 条 · 推送 $pushed 条",
        )
    }

    /** 分页拉取对端全部听歌记录；旧对端不支持分页时自动兼容全量返回。 */
    private fun pullAllRecords(address: String): List<PlayRecord>? {
        val all = ArrayList<PlayRecord>()
        var offset = 0
        repeat(SYNC_MAX_PAGES) {
            val page = SyncTransport.pullPage(address, offset, SYNC_CHUNK_SIZE)
                ?: return if (offset == 0) null else SyncMerge.deduplicate(all)
            if (page.records.isEmpty()) return SyncMerge.deduplicate(all)
            all.addAll(page.records)
            val nextOffset = offset + page.records.size
            // 兼容旧对端：若对方未返回 totalCount 且未标 hasMore，视为单页全量返回。
            if (!page.hasMore && (page.totalCount <= 0 || nextOffset >= page.totalCount)) {
                return SyncMerge.deduplicate(all)
            }
            if (page.records.size < SYNC_CHUNK_SIZE && !page.hasMore) {
                return SyncMerge.deduplicate(all)
            }
            offset = nextOffset
        }
        return SyncMerge.deduplicate(all)
    }

    private fun ingestRemote(snapshot: SyncSnapshot): Int {
        val now = currentTimeMillis()
        val insights = insightsProvider()
        val valid = SyncMerge.sanitize(snapshot.records, now)
        val missing = SyncMerge.missing(insights.recordsSnapshot(), valid)
        if (missing.isEmpty()) return 0
        return insights.appendSyncedRecords(missing, sorted = true, errorOnPartial = "部分听歌记录写入失败")
    }
}
