package cp.player.app.presentation.library

import cp.player.app.AppModel
import cp.player.app.presentation.UiPresenter
import cp.player.core.BackendResult
import cp.player.core.music.AlbumSummary
import cp.player.core.music.PlaylistSummary
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryUiState(
    val playlists: List<PlaylistSummary> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val favoriteAlbums: List<AlbumSummary> = emptyList(),
    val albumsLoading: Boolean = false,
    val albumsError: String? = null,
    val selectedPlaylistId: String? = null,
    /** 0 = 歌单, 1 = 收藏专辑, 2 = 本地音乐 */
    val selectedTab: Int = 0,
)

/**
 * 框架无关的媒体库业务状态呈现器。
 *
 * 负责歌单与收藏专辑加载、自动响应登录/音源/收藏变更、播放与下载等业务逻辑，
 * 脱离 Voyager / Compose 依赖，可直接用于任何前端框架。
 */
class LibraryPresenter(
    private val initialPlaylistId: Long? = null,
    override val scope: CoroutineScope,
    private val notify: (String) -> Unit = {},
) : UiPresenter<LibraryUiState> {

    private companion object {
        const val ALBUMS_FETCH_LIMIT = 300
    }

    private val _state = MutableStateFlow(
        LibraryUiState(selectedPlaylistId = initialPlaylistId?.toString()),
    )
    override val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private var refreshJob: Job? = null
    private var albumsRefreshJob: Job? = null
    private var refreshGen = 0
    private var albumsRefreshGen = 0

    init {
        val cached = runCatching { AppModel.musicRepository.peekCurrentUserPlaylists() }.getOrNull()
        if (cached != null) {
            _state.value = _state.value.copy(playlists = cached.value, loading = false, error = null)
        }
        val cachedAlbums = runCatching {
            AppModel.musicRepository.peekCurrentUserAlbums(limit = ALBUMS_FETCH_LIMIT)
        }.getOrNull()
        if (cachedAlbums != null) {
            _state.value = _state.value.copy(
                favoriteAlbums = cachedAlbums.value,
                albumsLoading = false,
                albumsError = null,
            )
        }
        if (cached == null || !cached.isFresh) {
            refresh()
        } else if (cachedAlbums == null || !cachedAlbums.isFresh) {
            refreshAlbums()
        }
        scope.launch {
            AppModel.userProfileFlow.drop(1).collect { refresh() }
        }
        scope.launch {
            AppModel.sourceGeneration.drop(1).collect { refresh() }
        }
        scope.launch {
            AppModel.playlistGeneration.drop(1).collect { refresh() }
        }
        scope.launch {
            AppModel.albumFavoriteGeneration.drop(1).collect { refreshAlbums() }
        }
    }

    fun selectPlaylist(playlistId: Long?) {
        _state.value = _state.value.copy(
            selectedPlaylistId = playlistId?.toString(),
            selectedTab = 0,
        )
    }

    fun selectTab(index: Int) {
        _state.value = _state.value.copy(selectedTab = index)
        if (index == 1 && _state.value.favoriteAlbums.isEmpty() && !_state.value.albumsLoading) {
            refreshAlbums()
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        val gen = ++refreshGen
        refreshJob = scope.launch {
            val silent = _state.value.playlists.isNotEmpty()
            if (!silent) _state.value = _state.value.copy(loading = true, error = null)
            _refreshing.value = true
            try {
                if (AppModel.activeProvider() == null) {
                    if (gen == refreshGen) {
                        _state.update { s ->
                            s.copy(
                                playlists = emptyList(),
                                loading = false,
                                error = null,
                                favoriteAlbums = emptyList(),
                                albumsLoading = false,
                                albumsError = null,
                            )
                        }
                    }
                    return@launch
                }
                refreshAlbums()
                val result = withContext(PlatformDispatchers.IO) {
                    runCatching { AppModel.musicRepository.getCurrentUserPlaylists() }.getOrNull()
                }
                if (gen != refreshGen) return@launch
                _state.update { s ->
                    when (result) {
                        is BackendResult.Success ->
                            if (silent && result.data == s.playlists) {
                                s.copy(loading = false)
                            } else {
                                s.copy(playlists = result.data, loading = false)
                            }
                        is BackendResult.Error ->
                            if (s.playlists.isNotEmpty()) s.copy(loading = false)
                            else s.copy(loading = false, error = result.message)
                        is BackendResult.Unsupported -> s.copy(loading = false, error = result.message)
                        null ->
                            if (s.playlists.isNotEmpty()) s.copy(loading = false)
                            else s.copy(loading = false, error = AppModel.strings().library.libraryLoadFailed)
                    }
                }
            } finally {
                if (gen == refreshGen) _refreshing.value = false
            }
        }
    }

    fun refreshAlbums() {
        albumsRefreshJob?.cancel()
        val gen = ++albumsRefreshGen
        albumsRefreshJob = scope.launch {
            if (AppModel.activeProvider() == null) {
                if (gen == albumsRefreshGen) {
                    _state.update { s ->
                        s.copy(favoriteAlbums = emptyList(), albumsLoading = false, albumsError = null)
                    }
                }
                return@launch
            }
            val silent = _state.value.favoriteAlbums.isNotEmpty()
            if (!silent) {
                _state.update { it.copy(albumsLoading = true, albumsError = null) }
            }
            val result = withContext(PlatformDispatchers.IO) {
                runCatching { AppModel.musicRepository.getUserAlbums(limit = ALBUMS_FETCH_LIMIT) }.getOrNull()
            }
            if (gen != albumsRefreshGen) return@launch
            _state.update { s ->
                when (result) {
                    is BackendResult.Success ->
                        if (silent && result.data == s.favoriteAlbums) {
                            s.copy(albumsLoading = false, albumsError = null)
                        } else {
                            s.copy(favoriteAlbums = result.data, albumsLoading = false, albumsError = null)
                        }
                    is BackendResult.Unsupported ->
                        // 音源未声明收藏专辑能力时不报错，按空态展示。
                        s.copy(favoriteAlbums = emptyList(), albumsLoading = false, albumsError = null)
                    is BackendResult.Error ->
                        if (s.favoriteAlbums.isNotEmpty()) s.copy(albumsLoading = false)
                        else s.copy(albumsLoading = false, albumsError = result.message)
                    null ->
                        if (s.favoriteAlbums.isNotEmpty()) s.copy(albumsLoading = false)
                        else s.copy(albumsLoading = false, albumsError = AppModel.strings().library.albumsLoadFailed)
                }
            }
        }
    }

    fun isOwner(playlist: PlaylistSummary): Boolean {
        val nickname = AppModel.userProfileFlow.value?.nickname
        return nickname != null && playlist.creatorName == nickname
    }

    fun deleteOrUnsubscribe(playlist: PlaylistSummary) {
        scope.launch {
            val ok = runCatching {
                if (isOwner(playlist)) AppModel.musicRepository.deletePlaylist(playlist.resourceId)
                else AppModel.musicRepository.unsubscribePlaylist(playlist.resourceId)
            }.getOrDefault(false)
            val s = AppModel.strings()
            notify(
                if (ok) {
                    if (isOwner(playlist)) s.library.playlistDeleted(playlist.name)
                    else s.library.playlistUnsubscribed(playlist.name)
                } else {
                    s.library.operationFailed
                },
            )
            if (ok) refresh()
        }
    }

    fun play(playlist: PlaylistSummary, addOnly: Boolean = false) {
        scope.launch {
            val result = AppModel.musicRepository.getPlaylistDetail(playlist.resourceId)
            if (result !is BackendResult.Success) return@launch
            val provider = AppModel.activeProviderId()
            val ids = result.data.tracks.map { AppModel.toMediaId(it.id, provider) }
            if (ids.isEmpty()) return@launch
            if (addOnly) {
                ids.forEach { AppModel.playback.addToQueue(it) }
                notify(AppModel.strings().library.queuedToPlay)
            } else {
                AppModel.playback.playQueue(
                    ids,
                    startIndex = 0,
                    sourceId = playlist.resourceId,
                )
            }
        }
    }

    fun download(playlist: PlaylistSummary) {
        scope.launch {
            val result = AppModel.musicRepository.getPlaylistDetail(playlist.resourceId)
            if (result !is BackendResult.Success) return@launch
            AppModel.downloadTracks(result.data.tracks)
        }
    }

    fun playAlbum(album: AlbumSummary, addOnly: Boolean = false, playNext: Boolean = false) {
        scope.launch {
            val albumId = album.resourceId.ifBlank { album.id.toString() }
            val result = AppModel.musicRepository.getAlbumDetail(albumId)
            if (result !is BackendResult.Success) return@launch
            val provider = AppModel.activeProviderId()
            val ids = result.data.tracks.map { AppModel.toMediaId(it.id, provider) }
            if (ids.isEmpty()) return@launch
            val s = AppModel.strings()
            when {
                playNext -> {
                    ids.asReversed().forEach { AppModel.playback.addNextToQueue(it) }
                    notify(s.contextMenu.albumPlayNext(album.name))
                }
                addOnly -> {
                    ids.forEach { AppModel.playback.addToQueue(it) }
                    notify(s.library.queuedToPlay)
                }
                else -> {
                    AppModel.playback.playQueue(ids, startIndex = 0, sourceId = albumId)
                }
            }
        }
    }

    fun downloadAlbum(album: AlbumSummary) {
        scope.launch {
            val albumId = album.resourceId.ifBlank { album.id.toString() }
            val result = AppModel.musicRepository.getAlbumDetail(albumId)
            if (result !is BackendResult.Success) return@launch
            AppModel.downloadTracks(result.data.tracks)
        }
    }

    fun unfavoriteAlbum(album: AlbumSummary) {
        scope.launch {
            val albumId = album.resourceId.ifBlank { album.id.toString() }
            val ok = runCatching { AppModel.musicRepository.subscribeAlbum(albumId, false) }.getOrDefault(false)
            val s = AppModel.strings()
            if (ok) {
                _state.update { cur ->
                    cur.copy(favoriteAlbums = cur.favoriteAlbums.filterNot { it.resourceId == albumId || (album.id > 0L && it.id == album.id) })
                }
                notify(s.album.favoriteAlbumDone(false))
            } else {
                notify(s.album.favoriteAlbumFailed)
            }
        }
    }
}
