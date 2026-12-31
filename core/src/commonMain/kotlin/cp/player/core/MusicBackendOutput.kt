package cp.player.core

import cp.player.core.control.LocalServerConfig
import cp.player.core.control.LocalServerStatus
import cp.player.core.control.PushResult
import cp.player.core.control.PushTrack
import cp.player.core.control.StreamTarget
import cp.player.core.control.createLocalServer
import cp.player.core.control.resolveAdvertisedHost
import cp.player.core.dlna.DlnaMediaItem
import cp.player.core.integration.createIntegrationRoutes
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.launch

/**
 * 本地流输出服务、对外集成描述符与外部接收端推送逻辑（从 [MusicBackend] 拆出）。
 */
internal fun MusicBackend.performApplyOutputConfig(config: LocalServerConfig) {
    val previous = activeOutputConfig
    activeOutputConfig = config

    // 静默输出：本机不出声，音频只从接收端出。可运行时切换，不影响队列。
    outputGate?.setMuted(config.silentLocalOutput)

    val streamChanged = localServer == null ||
        previous.enabled != config.enabled ||
        previous.bindAddress != config.bindAddress ||
        previous.streamPort != config.streamPort ||
        previous.accessToken != config.accessToken

    if (streamChanged) {
        localServerStatusJob?.cancel()
        localServerStatusJob = null
        localServer?.stop()
        localServer = null

        if (config.enabled) {
            // 数据面**始终挂载**、由闸门按请求判定：exposeDataApi 是路由级开关，
            // 改它不该重启端口 —— 所以这里不能按开关决定是否挂路由。
            val server = createLocalServer(
                config = config,
                integration = createIntegrationRoutes(integrationService),
                activeConfig = { activeOutputConfig },
                resolveStreamUrl = ::resolveStreamTarget,
            )
            localServer = server
            localServerStatusJob = backendScope.launch {
                server.status.collect { status ->
                    _localServerStatus.value = status
                    // 描述符只在**确认在跑之后**才写：start() 把绑定失败吞进
                    // status.error 而不抛异常，所以「调用过 start()」≠「服务可用」。
                    if (status.running) publishIntegrationDescriptor()
                }
            }
            server.start()
        } else {
            integrationDescriptorWriter.clear()
            _localServerStatus.value = LocalServerStatus(
                running = false,
                bindAddress = config.bindAddress,
                streamPort = config.streamPort,
            )
        }
    }

    if (config.enabled && config.pushEnabled) startAutoPush() else stopAutoPush()
}

internal suspend fun MusicBackend.performPushCurrentTrack(): PushResult {
    val track = playbackController.state.value.currentTrack
        ?: return PushResult.Failed("当前没有播放中的曲目")
    return pushTrack(track).also { _lastPushResult.value = it }
}

internal suspend fun MusicBackend.performPushQueue(): PushResult {
    val queue = playbackController.state.value.queue
    if (queue.isEmpty()) return PushResult.Failed("队列为空")
    val tracks = queue.mapNotNull { item ->
        item.mediaId.takeIf { it.isNotBlank() }?.let { mediaId ->
            PushTrack(
                url = activeOutputConfig.streamUrlFor(mediaId, advertisedHost()),
                title = item.title,
                artist = item.artist,
                durationMs = item.durationMs.takeIf { it > 0 },
            )
        }
    }
    if (tracks.isEmpty()) return PushResult.Failed("队列中没有可推送的曲目")
    val index = playbackController.state.value.currentIndex.coerceIn(0, tracks.lastIndex)
    return pusher.pushQueue(tracks, autoplay = true, startIndex = index)
        .also { _lastPushResult.value = it }
}

/** 广播地址：绑定 0.0.0.0 时不能把 0.0.0.0 当目标地址下发。 */
private fun MusicBackend.advertisedHost(): String = resolveAdvertisedHost(activeOutputConfig.bindAddress)

/**
 * 写出端点描述符（`~/.cpplayer/integration.json`），让集成方不必手抄地址与令牌。
 *
 * 只在**服务确认在跑之后**调用 —— 否则会留下一个指向不存在服务的描述符，
 * 而集成方只能靠 `pid` 判断进程是否还活着，看到的是一个**活着但没监听**的进程，
 * 比「没有描述符」更难排查。
 */
private fun MusicBackend.publishIntegrationDescriptor() {
    val cfg = activeOutputConfig
    // baseUrl 不带路径：集成方要能直接拼出 /api/v1/...，不做字符串截断
    integrationDescriptorWriter.publish(cfg.baseUrl(advertisedHost()), cfg.accessToken)
}

private suspend fun MusicBackend.pushTrack(track: TrackSummary): PushResult =
    pusher.playUrl(
        PushTrack(
            url = activeOutputConfig.streamUrlFor(track.id, advertisedHost()),
            title = track.name,
            artist = track.artist,
            album = track.album,
            artworkUrl = track.coverUrl,
            durationMs = track.durationMs.takeIf { it > 0 },
        ),
    )

/**
 * 曲目变化时自动推送，并同步传输状态。
 *
 * 只在 [LocalServerConfig.enabled] 且 [LocalServerConfig.pushEnabled] 时生效。
 * 推送失败不影响本机播放（[cp.player.core.control.ExternalPusher] 不抛异常）。
 */
private fun MusicBackend.startAutoPush() {
    if (autoPushJob?.isActive == true) return
    autoPushJob = backendScope.launch {
        var lastPushedId: String? = null
        var lastPlaying: Boolean? = null
        playbackController.state.collect { st ->
            if (!activeOutputConfig.enabled || !activeOutputConfig.pushEnabled) return@collect
            val track = st.currentTrack
            if (track != null && st.isPlaying && track.id != lastPushedId) {
                lastPushedId = track.id
                _lastPushResult.value = pushTrack(track)
            }
            // 只在状态真正翻转时下发，避免每帧重复请求
            val playing = st.isPlaying
            if (lastPlaying != null && lastPlaying != playing) {
                pusher.transport(if (playing) "play" else "pause")
            }
            lastPlaying = playing
        }
    }
}

internal fun MusicBackend.stopAutoPush() {
    autoPushJob?.cancel()
    autoPushJob = null
}

/**
 * 流输出服务的目标解析：mediaId → 上游可播放地址。
 *
 * mediaId 为空时取当前曲目。音质沿用播放控制器当前等级，
 * SDK 返回的显式请求头只由本机中继转发，不下发给接收端。
 */
private suspend fun MusicBackend.resolveStreamTarget(mediaId: String?): StreamTarget? {
    val targetId = mediaId?.takeIf { it.isNotBlank() }
        ?: playbackController.state.value.currentTrack?.id
        ?: return null
    val level = playbackController.state.value.qualityLevel.ifBlank { "exhigh" }
    val songUrl = (unifiedSource.getSongUrl(targetId, level) as? BackendResult.Success)?.data
        ?: return null
    // Encrypted streams cannot be relayed: the receiver has no CDM session
    // and the local server must never expose ciphertext as a playable URL.
    if (songUrl.drm != null) return null
    if (songUrl.url.isBlank()) return null
    return StreamTarget(url = songUrl.url, headers = songUrl.headers.orEmpty())
}

/**
 * 解析当前曲目为 DLNA 可投送媒体描述（含本地文件与在线流；拒绝 DRM 加密流）。
 */
internal suspend fun MusicBackend.performResolveDlnaMedia(track: TrackSummary): DlnaMediaItem? {
    val level = playbackController.state.value.qualityLevel.ifBlank { "exhigh" }
    val songUrl = (unifiedSource.getSongUrl(track.id, level) as? BackendResult.Success)?.data
        ?: return null
    if (songUrl.drm != null || songUrl.url.isBlank()) return null
    val mime = guessDlnaMimeType(songUrl.codec, songUrl.url)
    return DlnaMediaItem(
        uri = songUrl.url,
        title = track.name,
        artist = track.artist,
        album = track.album.orEmpty(),
        coverUrl = track.coverUrl,
        mimeType = mime,
        durationMs = track.durationMs.coerceAtLeast(0L),
        headers = songUrl.headers.orEmpty(),
    )
}

private fun guessDlnaMimeType(codec: String?, url: String): String {
    val normCodec = codec?.trim()?.lowercase().orEmpty()
    val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
    return when {
        normCodec.contains("flac") || ext == "flac" -> "audio/flac"
        normCodec.contains("wav") || normCodec.contains("pcm") || ext == "wav" -> "audio/wav"
        normCodec.contains("ogg") || normCodec.contains("vorbis") || ext == "ogg" -> "audio/ogg"
        normCodec.contains("opus") || ext == "opus" -> "audio/opus"
        normCodec.contains("aac") || ext == "aac" -> "audio/aac"
        normCodec.contains("alac") || normCodec.contains("m4a") || normCodec.contains("mp4") ||
            ext == "m4a" || ext == "mp4" -> "audio/mp4"
        normCodec.contains("wma") || ext == "wma" -> "audio/x-ms-wma"
        normCodec.contains("ape") || ext == "ape" -> "audio/x-ape"
        normCodec.contains("dsd") || ext == "dsf" || ext == "dff" -> "audio/x-dsf"
        else -> "audio/mpeg"
    }
}
