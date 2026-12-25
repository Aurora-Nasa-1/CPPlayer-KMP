package cp.player.core

import cp.player.core.download.DownloadCompanionFiles
import cp.player.core.insights.AnnualAiNarrativeEngine
import cp.player.core.lyrics.LyricsEngine
import cp.player.core.lyrics.LyricsRequest
import cp.player.core.media.MediaType
import cp.player.core.model.DownloadStatus
import cp.player.core.music.CPMediaId
import cp.player.core.music.SongUrl
import cp.player.core.music.TrackSummary
import cp.player.core.playback.EmbeddedLyricLoader
import cp.player.core.playback.SidecarLyricLoader
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 本地已下载音频定位、紧凑流地址解析与年度总结歌词读取逻辑（从 [MusicBackend] 拆出）。
 */
internal fun MusicBackend.resolveDownloadedAudioPath(mediaId: String): String? {
    val identity = CPMediaId.parseOrNull(mediaId)
    return downloadManager.tasksFlow.value.firstOrNull {
        (it.mediaId == mediaId || (identity != null &&
            it.providerId == identity.providerId && it.mediaId == identity.resourceId)) &&
            it.mediaType == MediaType.AUDIO &&
            it.status == DownloadStatus.COMPLETED &&
            it.localPath != null &&
            PlatformSupport.exists(it.localPath)
    }?.localPath
        ?: localMedia.items().value.firstOrNull {
            it.originalMediaId == mediaId && it.mediaType == MediaType.AUDIO &&
                PlatformSupport.exists(it.path)
        }?.path
}

internal fun MusicBackend.resolveDownloadedTrackSummary(mediaId: String): TrackSummary? {
    val identity = CPMediaId.parseOrNull(mediaId)
    val task = downloadManager.tasksFlow.value.firstOrNull {
        (it.mediaId == mediaId || (identity != null &&
            it.providerId == identity.providerId && it.mediaId == identity.resourceId)) &&
            it.mediaType == MediaType.AUDIO &&
            it.status == DownloadStatus.COMPLETED
    }
    return if (task != null && task.localPath != null && PlatformSupport.exists(task.localPath)) {
        val localCover = DownloadCompanionFiles.findCoverUri(task.localPath)
        TrackSummary(
            id = mediaId,
            name = task.title,
            artist = task.artist.orEmpty(),
            album = task.album,
            coverUrl = localCover ?: task.coverUrl,
            durationMs = task.durationMs,
            originalMediaId = mediaId,
        )
    } else {
        localMedia.items().value.firstOrNull {
            it.originalMediaId == mediaId && it.mediaType == MediaType.AUDIO &&
                PlatformSupport.exists(it.path)
        }?.let { item ->
            TrackSummary(
                id = mediaId,
                name = item.title,
                artist = item.artist ?: "Unknown",
                album = item.album,
                coverUrl = item.coverUri,
                durationMs = item.durationMs,
                originalMediaId = item.originalMediaId,
            )
        }
    }
}

/** 拉取紧凑音质流地址（用于多模态对齐 / 原曲能量分析等本地分析链路）。 */
internal suspend fun MusicBackend.resolveCompactSongUrl(mediaId: String): SongUrl? {
    val levels = listOf("standard", "higher", "exhigh")
    for (level in levels) {
        val result = unifiedSource.getSongUrl(mediaId, level = level)
        val candidate = (result as? BackendResult.Success)?.data
        if (candidate != null && candidate.url.isNotBlank()) {
            return candidate
        }
        if (result is BackendResult.Unsupported) break
    }
    return null
}

internal suspend fun MusicBackend.fetchCleanLyricsForInsights(
    mediaId: String,
    title: String,
    artist: String,
    album: String? = null,
    durationMs: Long = 0L,
    allowNetworkLookup: Boolean = true,
): List<String> = withContext(PlatformDispatchers.IO) {
    if (title.isBlank()) return@withContext emptyList()
    val parsedId = runCatching { CPMediaId.parse(mediaId) }.getOrNull()
    val downloadedPath = resolveDownloadedAudioPath(mediaId)
    val localPath = if (parsedId?.providerId == "local") parsedId.resourceId else downloadedPath
    if (!localPath.isNullOrBlank()) {
        SidecarLyricLoader.load(localPath)?.first?.let { lines ->
            val clean = AnnualAiNarrativeEngine.extractCleanLyricLines(lines)
            if (clean.isNotEmpty()) return@withContext clean
        }
        EmbeddedLyricLoader.load(localPath)?.first?.let { lines ->
            val clean = AnnualAiNarrativeEngine.extractCleanLyricLines(lines)
            if (clean.isNotEmpty()) return@withContext clean
        }
    }
    if (!allowNetworkLookup || parsedId == null) return@withContext emptyList()
    val lines = withTimeoutOrNull(2_500L) {
        val request = LyricsRequest(
            mediaId = parsedId,
            originalMediaId = null,
            title = title,
            artist = artist,
            album = album.orEmpty(),
            durationMs = durationMs,
            isLocal = parsedId.providerId == "local",
            localFilePath = downloadedPath,
        )
        runCatching {
            LyricsEngine(lyricsSourceRegistry).resolve(request)?.lines
        }.getOrNull()
    }.orEmpty()
    AnnualAiNarrativeEngine.extractCleanLyricLines(lines)
}
