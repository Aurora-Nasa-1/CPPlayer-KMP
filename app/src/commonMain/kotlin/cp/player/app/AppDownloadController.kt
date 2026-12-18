package cp.player.app

import cp.player.app.platform.sendPlatformToast
import cp.player.app.ui.util.UiEvents
import cp.player.core.MusicBackend
import cp.player.core.download.DownloadConfig
import cp.player.core.model.DownloadTask
import cp.player.core.download.MediaDownloadManagerImpl
import cp.player.core.media.MediaType
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.SettingsStorage
import cp.player.core.util.runCatchingExceptCancellation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 本地媒体、红心合并状态、下载目录与下载入队控制器（从 [AppModel] 拆出）。
 */
internal class AppDownloadController(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
    private val activeProviderIdProvider: () -> String,
    private val playbackQualityProvider: () -> String,
) {
    private val settings: SettingsStorage get() = settingsProvider()
    private val backend: MusicBackend get() = backendProvider()

    val isLocalOnlyFlow: StateFlow<Boolean> by lazy {
        backend.activeProviderFlow
            .map { it == null }
            .distinctUntilChanged()
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = backend.activeProviderFlow.value == null,
            )
    }

    fun localPathOfMediaId(mediaId: String?): String? {
        if (mediaId.isNullOrBlank()) return null
        val parsed = runCatching { CPMediaId.parse(mediaId) }.getOrNull() ?: return null
        return if (parsed.providerId == "local") parsed.resourceId else null
    }

    val currentFavoriteFlow: StateFlow<Boolean> by lazy {
        val playback = backend.playbackController
        combine(
            playback.state,
            runCatching { backend.localMedia.favorites.paths }.getOrElse { flowOf(emptySet()) },
        ) { st, paths ->
            val localPath = localPathOfMediaId(st.currentTrack?.id)
            if (localPath != null) localPath in paths else st.isFavorite
        }.stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = playback.state.value.isFavorite,
        )
    }

    fun toggleFavoriteOf(mediaId: String?) {
        val localPath = localPathOfMediaId(mediaId)
        if (localPath != null) {
            val now = runCatching { backend.localMedia.favorites.toggle(localPath) }.getOrDefault(false)
            UiEvents.notify(if (now) "已收藏" else "已取消收藏")
            return
        }
        if (mediaId.isNullOrBlank()) return
        scope.launch { backend.playbackController.toggleFavoriteFor(mediaId) }
    }

    private val downloadConfig: DownloadConfig?
        get() = runCatching { backend.downloadManager as? MediaDownloadManagerImpl }
            .getOrNull()?.config

    private val _downloadDir = MutableStateFlow(downloadDir())
    val downloadDirFlow: StateFlow<String> = _downloadDir.asStateFlow()

    fun downloadDir(): String =
        settings.getString(DownloadConfig.KEY_DOWNLOAD_ROOT_DIR)?.takeIf { it.isNotBlank() }
            ?: downloadConfig?.rootDir
            ?: ""

    fun setDownloadDir(path: String) {
        val cfg = downloadConfig
        if (cfg != null) cfg.setRootDir(path.takeIf { it.isNotBlank() })
        else settings.putString(DownloadConfig.KEY_DOWNLOAD_ROOT_DIR, path)
        _downloadDir.value = downloadDir()
    }

    private fun resolveDownloadMediaId(id: String): String =
        if (id.contains("://")) id else "${activeProviderIdProvider()}://song/$id"

    fun isDownloaded(mediaId: String): Boolean =
        runCatching { backend.downloadManager.isDownloaded(resolveDownloadMediaId(mediaId)) }.getOrDefault(false)

    fun cancelDownload(id: String) {
        runCatching { backend.downloadManager.cancel(id) }
    }

    private suspend fun enqueueAudioDownload(track: TrackSummary, level: String): DownloadTask? =
        runCatchingExceptCancellation {
            backend.downloadManager.enqueue(
                mediaId = resolveDownloadMediaId(track.id),
                title = track.name,
                artist = track.artist,
                coverUrl = track.coverUrl,
                mediaType = MediaType.AUDIO,
                level = level,
                album = track.album,
                durationMs = track.durationMs,
            )
        }.getOrNull()

    fun downloadTrack(track: TrackSummary, level: String = playbackQualityProvider()) {
        scope.launch(PlatformDispatchers.IO) {
            val task = enqueueAudioDownload(track, level)
            sendPlatformToast(
                when {
                    task == null -> "加入下载失败"
                    task.fromCache -> "已从歌曲缓存转为下载"
                    else -> "已加入下载"
                },
            )
        }
    }

    fun downloadTracks(tracks: List<TrackSummary>, level: String = playbackQualityProvider()) {
        if (tracks.isEmpty()) {
            sendPlatformToast("没有可下载的歌曲")
            return
        }
        scope.launch(PlatformDispatchers.IO) {
            var count = 0
            var fromCache = 0
            tracks.forEach { track ->
                val task = enqueueAudioDownload(track, level)
                if (task != null) {
                    count++
                    if (task.fromCache) fromCache++
                }
            }
            val message = if (fromCache > 0) "已加入 $count 首下载（$fromCache 首来自缓存）" else "已加入 $count 首下载"
            sendPlatformToast(message)
            UiEvents.notify(message)
        }
    }
}
