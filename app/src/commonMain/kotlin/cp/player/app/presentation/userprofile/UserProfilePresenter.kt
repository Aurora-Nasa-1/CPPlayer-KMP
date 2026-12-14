package cp.player.app.presentation.userprofile

import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.presentation.UiPresenter
import cp.player.app.repository.MusicRepository
import cp.player.core.BackendResult
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ProfileBundle
import cp.player.core.music.ProfileRole
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ProfileUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val bundle: ProfileBundle? = null,
    val albumsHasMore: Boolean = false,
    val fetchingMoreAlbums: Boolean = false,
    val albumsLoadMoreError: String? = null,
    val fetchingAllAlbums: Boolean = false,
    val songsHasMore: Boolean = false,
    val fetchingMoreSongs: Boolean = false,
    val songsLoadMoreError: String? = null,
    val fetchingAllSongs: Boolean = false,
)

/**
 * 用户 / 歌手主页状态机（框架无关）。
 *
 * 负责首屏资料与首屏专辑/热门歌曲加载，以及超过 50 张专辑与热门歌曲之外全部曲目的分页拉取。
 */
class UserProfilePresenter(
    override val scope: CoroutineScope,
    private val repository: () -> MusicRepository = { AppModel.musicRepository },
    private val ioDispatcher: CoroutineDispatcher = PlatformDispatchers.IO,
) : UiPresenter<ProfileUiState> {

    companion object {
        const val ARTIST_PAGE_SIZE = 50
        private const val MAX_ARTIST_ALBUMS = 1000
        private const val MAX_ARTIST_SONGS = 3000
    }

    private val _state = MutableStateFlow(ProfileUiState())
    override val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    private var loadedUid: String? = null
    private var loadGeneration = 0
    private val albumsMutex = Mutex()
    private val songsMutex = Mutex()

    /**
     * @param strings 失败兜底文案按**当前语言**组 —— 协程里读不到 CompositionLocal，
     *   由调用侧传进来（见 I18N.md §5.9）。
     */
    fun load(uid: String, fallbackName: String?, strings: CpStrings) {
        if (loadedUid == uid && _state.value.bundle != null) return
        loadedUid = uid
        val generation = ++loadGeneration
        val previousBundle = _state.value.bundle?.takeIf { it.resourceId == uid }
        scope.launch {
            _state.value = ProfileUiState(
                loading = previousBundle == null,
                bundle = previousBundle,
                albumsHasMore = previousBundle?.albumsHasMore == true,
                songsHasMore = previousBundle?.songsHasMore == true,
            )
            val result = try {
                repository().getProfileBundle(
                    uid,
                    onRefresh = { refreshed ->
                        scope.launch {
                            if (generation != loadGeneration || loadedUid != uid) return@launch
                            val freshBundle = (refreshed as? BackendResult.Success)?.data ?: return@launch
                            _state.update { current ->
                                val existing = current.bundle?.takeIf { it.resourceId == uid }
                                    ?: return@update current
                                val merged = mergeRefreshedBundle(existing, freshBundle)
                                current.copy(
                                    bundle = merged,
                                    albumsHasMore = merged.albumsHasMore,
                                    songsHasMore = merged.songsHasMore,
                                )
                            }
                        }
                    },
                    onPartial = { partial ->
                        scope.launch {
                            if (generation != loadGeneration || loadedUid != uid) return@launch
                            val base = (partial as? BackendResult.Success)?.data ?: return@launch
                            _state.update { current ->
                                val previous = current.bundle?.takeIf { it.resourceId == uid }
                                val visible = if (previous == null) base else base.copy(
                                    albums = previous.albums,
                                    songs = previous.songs,
                                    playlists = previous.playlists,
                                    songCount = maxOf(base.songCount, previous.songCount),
                                    albumsHasMore = previous.albumsHasMore,
                                    albumsPaginationSpecified = previous.albumsPaginationSpecified,
                                    albumsNextOffset = previous.albumsNextOffset,
                                    songsHasMore = previous.songsHasMore,
                                    songsPaginationSpecified = previous.songsPaginationSpecified,
                                    songsNextOffset = previous.songsNextOffset,
                                )
                                current.copy(
                                    loading = false,
                                    error = null,
                                    bundle = visible,
                                    albumsHasMore = visible.albumsHasMore,
                                    songsHasMore = visible.songsHasMore,
                                )
                            }
                        }
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                BackendResult.Error(error.message ?: strings.account.profileLoadFailed)
            }
            if (generation != loadGeneration || loadedUid != uid) return@launch
            _state.value = when (result) {
                is BackendResult.Success -> ProfileUiState(
                    loading = false,
                    bundle = result.data,
                    albumsHasMore = result.data.albumsHasMore,
                    songsHasMore = result.data.songsHasMore,
                )
                is BackendResult.Error -> ProfileUiState(
                    loading = false,
                    error = result.message,
                    bundle = previousBundle ?: fallbackName?.let {
                        ProfileBundle(
                            uid = uid.toLongOrNull() ?: 0L, resourceId = uid,
                            roles = setOf(ProfileRole.USER), nickname = it,
                            avatarUrl = null, signature = null,
                            follows = 0, followeds = 0,
                        )
                    },
                    albumsHasMore = previousBundle?.albumsHasMore == true,
                    songsHasMore = previousBundle?.songsHasMore == true,
                )
                is BackendResult.Unsupported -> ProfileUiState(
                    loading = false,
                    error = result.message,
                    bundle = previousBundle,
                    albumsHasMore = previousBundle?.albumsHasMore == true,
                    songsHasMore = previousBundle?.songsHasMore == true,
                )
            }
        }
    }

    fun reload(uid: String, fallbackName: String?, strings: CpStrings) {
        loadedUid = null
        load(uid, fallbackName, strings)
    }

    /** 加载下一页歌手专辑（支持超过 50 张专辑的歌手）。 */
    fun loadMoreAlbums(strings: CpStrings) {
        val current = _state.value
        val bundle = current.bundle ?: return
        if (!bundle.isArtist || !current.albumsHasMore || current.fetchingMoreAlbums ||
            current.loading || current.albumsLoadMoreError != null
        ) {
            return
        }
        val uid = loadedUid ?: bundle.resourceId
        val generation = loadGeneration
        scope.launch {
            albumsMutex.withLock {
                if (generation != loadGeneration || loadedUid != uid) return@withLock
                val locked = _state.value
                if (!locked.albumsHasMore || locked.albumsLoadMoreError != null) return@withLock
                _state.update { it.copy(fetchingMoreAlbums = true, albumsLoadMoreError = null) }
                try {
                    fetchNextAlbumsPage(generation, uid, strings)
                } finally {
                    if (generation == loadGeneration && loadedUid == uid) {
                        _state.update { it.copy(fetchingMoreAlbums = false) }
                    }
                }
            }
        }
    }

    /** 连续拉取剩余全部歌手专辑（有页数上限兜底防死循环）。 */
    fun loadAllAlbums(strings: CpStrings) {
        val current = _state.value
        val bundle = current.bundle ?: return
        if (!bundle.isArtist || !current.albumsHasMore || current.fetchingAllAlbums || current.loading) {
            return
        }
        val uid = loadedUid ?: bundle.resourceId
        val generation = loadGeneration
        _state.update { it.copy(fetchingAllAlbums = true, albumsLoadMoreError = null) }
        scope.launch {
            try {
                albumsMutex.withLock {
                    while (isActive && generation == loadGeneration && loadedUid == uid) {
                        val locked = _state.value
                        val lockedBundle = locked.bundle ?: break
                        if (!locked.albumsHasMore || locked.albumsLoadMoreError != null ||
                            lockedBundle.albums.size >= MAX_ARTIST_ALBUMS
                        ) {
                            break
                        }
                        _state.update { it.copy(fetchingMoreAlbums = true) }
                        val ok = fetchNextAlbumsPage(generation, uid, strings)
                        if (!ok) break
                    }
                }
            } finally {
                if (generation == loadGeneration && loadedUid == uid) {
                    _state.update { it.copy(fetchingMoreAlbums = false, fetchingAllAlbums = false) }
                }
            }
        }
    }

    fun clearAlbumsLoadMoreError() {
        _state.update { it.copy(albumsLoadMoreError = null) }
    }

    /** 加载下一页歌手曲目（获取热门 50 首之外的全部歌曲）。 */
    fun loadMoreSongs(strings: CpStrings) {
        val current = _state.value
        val bundle = current.bundle ?: return
        if (!bundle.isArtist || !current.songsHasMore || current.fetchingMoreSongs ||
            current.loading || current.songsLoadMoreError != null
        ) {
            return
        }
        val uid = loadedUid ?: bundle.resourceId
        val generation = loadGeneration
        scope.launch {
            songsMutex.withLock {
                if (generation != loadGeneration || loadedUid != uid) return@withLock
                val locked = _state.value
                if (!locked.songsHasMore || locked.songsLoadMoreError != null) return@withLock
                _state.update { it.copy(fetchingMoreSongs = true, songsLoadMoreError = null) }
                try {
                    fetchNextSongsPage(generation, uid, strings)
                } finally {
                    if (generation == loadGeneration && loadedUid == uid) {
                        _state.update { it.copy(fetchingMoreSongs = false) }
                    }
                }
            }
        }
    }

    /** 连续拉取剩余全部歌手曲目（用于页内全曲库搜索或一次加载全部）。 */
    fun loadAllSongs(strings: CpStrings) {
        val current = _state.value
        val bundle = current.bundle ?: return
        if (!bundle.isArtist || !current.songsHasMore || current.fetchingAllSongs || current.loading) {
            return
        }
        val uid = loadedUid ?: bundle.resourceId
        val generation = loadGeneration
        _state.update { it.copy(fetchingAllSongs = true, songsLoadMoreError = null) }
        scope.launch {
            try {
                songsMutex.withLock {
                    while (isActive && generation == loadGeneration && loadedUid == uid) {
                        val locked = _state.value
                        val lockedBundle = locked.bundle ?: break
                        if (!locked.songsHasMore || locked.songsLoadMoreError != null ||
                            lockedBundle.songs.size >= MAX_ARTIST_SONGS
                        ) {
                            break
                        }
                        _state.update { it.copy(fetchingMoreSongs = true) }
                        val ok = fetchNextSongsPage(generation, uid, strings)
                        if (!ok) break
                    }
                }
            } finally {
                if (generation == loadGeneration && loadedUid == uid) {
                    _state.update { it.copy(fetchingMoreSongs = false, fetchingAllSongs = false) }
                }
            }
        }
    }

    fun clearSongsLoadMoreError() {
        _state.update { it.copy(songsLoadMoreError = null) }
    }

    private suspend fun fetchNextAlbumsPage(
        generation: Int,
        uid: String,
        strings: CpStrings,
    ): Boolean {
        val currentBundle = _state.value.bundle ?: return false
        val offset = currentBundle.albumsNextOffset
        val artistId = currentBundle.resolvedArtistResourceId
        val result = try {
            withContext(ioDispatcher) {
                repository().getArtistAlbumsPage(artistId, limit = ARTIST_PAGE_SIZE, offset = offset)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            BackendResult.Error(error.message ?: strings.library.loadMoreFailed)
        }
        if (generation != loadGeneration || loadedUid != uid) return false
        return when (result) {
            is BackendResult.Success -> {
                val page = result.data
                var hasMoreAfter = false
                _state.update { state ->
                    val base = state.bundle ?: return@update state
                    val seen = base.albums.mapTo(HashSet()) { it.albumKey() }
                    val appended = page.albums.filter { seen.add(it.albumKey()) }
                    val mergedAlbums = base.albums + appended
                    val hasMore = if (page.albums.isEmpty() || appended.isEmpty()) {
                        false
                    } else {
                        page.hasMore || (!page.paginationSpecified && page.albums.size >= ARTIST_PAGE_SIZE)
                    }
                    hasMoreAfter = hasMore
                    val nextOffset = offset + page.albums.size
                    val updatedTotal = maxOf(
                        base.albumCount,
                        page.total?.toInt() ?: 0,
                        mergedAlbums.size,
                    )
                    state.copy(
                        bundle = base.copy(
                            albums = mergedAlbums,
                            albumCount = updatedTotal,
                            albumsHasMore = hasMore,
                            albumsPaginationSpecified = page.paginationSpecified,
                            albumsNextOffset = nextOffset,
                        ),
                        albumsHasMore = hasMore,
                        albumsLoadMoreError = null,
                    )
                }
                hasMoreAfter
            }
            is BackendResult.Error -> {
                _state.update { it.copy(albumsLoadMoreError = result.message) }
                false
            }
            is BackendResult.Unsupported -> {
                _state.update { it.copy(albumsLoadMoreError = result.message) }
                false
            }
        }
    }

    private suspend fun fetchNextSongsPage(
        generation: Int,
        uid: String,
        strings: CpStrings,
    ): Boolean {
        val currentBundle = _state.value.bundle ?: return false
        val offset = currentBundle.songsNextOffset
        val artistId = currentBundle.resolvedArtistResourceId
        val result = try {
            withContext(ioDispatcher) {
                repository().getArtistTracksPage(artistId, limit = ARTIST_PAGE_SIZE, offset = offset)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            BackendResult.Error(error.message ?: strings.library.loadMoreFailed)
        }
        if (generation != loadGeneration || loadedUid != uid) return false
        return when (result) {
            is BackendResult.Success -> {
                val page = result.data
                var hasMoreAfter = false
                _state.update { state ->
                    val base = state.bundle ?: return@update state
                    val seen = base.songs.mapTo(HashSet()) { it.id }
                    val appended = page.tracks.filter { seen.add(it.id) }
                    val mergedSongs = base.songs + appended
                    val hasMore = if (page.tracks.isEmpty() || appended.isEmpty()) {
                        false
                    } else {
                        page.hasMore || (!page.paginationSpecified && page.tracks.size >= ARTIST_PAGE_SIZE)
                    }
                    hasMoreAfter = hasMore
                    val nextOffset = offset + page.tracks.size
                    val updatedTotal = maxOf(
                        base.songCount,
                        page.total?.toInt() ?: 0,
                        mergedSongs.size,
                    )
                    state.copy(
                        bundle = base.copy(
                            songs = mergedSongs,
                            songCount = updatedTotal,
                            songsHasMore = hasMore,
                            songsPaginationSpecified = page.paginationSpecified,
                            songsNextOffset = nextOffset,
                        ),
                        songsHasMore = hasMore,
                        songsLoadMoreError = null,
                    )
                }
                hasMoreAfter
            }
            is BackendResult.Error -> {
                _state.update { it.copy(songsLoadMoreError = result.message) }
                false
            }
            is BackendResult.Unsupported -> {
                _state.update { it.copy(songsLoadMoreError = result.message) }
                false
            }
        }
    }

    private fun mergeRefreshedBundle(existing: ProfileBundle, fresh: ProfileBundle): ProfileBundle {
        val keepPagedAlbums = existing.albums.size > fresh.albums.size
        val mergedAlbums = if (keepPagedAlbums) {
            (fresh.albums + existing.albums).distinctBy { it.albumKey() }
        } else {
            fresh.albums
        }
        val keepPagedSongs = existing.songs.size > fresh.songs.size
        val mergedSongs = if (keepPagedSongs) {
            (fresh.songs + existing.songs).distinctBy { it.id }
        } else {
            fresh.songs
        }
        return fresh.copy(
            albumCount = maxOf(fresh.albumCount, if (keepPagedAlbums) existing.albumCount else 0, mergedAlbums.size),
            songCount = maxOf(fresh.songCount, if (keepPagedSongs) existing.songCount else 0, mergedSongs.size),
            albums = mergedAlbums,
            songs = mergedSongs,
            albumsHasMore = if (keepPagedAlbums) existing.albumsHasMore else fresh.albumsHasMore,
            albumsPaginationSpecified = if (keepPagedAlbums) existing.albumsPaginationSpecified else fresh.albumsPaginationSpecified,
            albumsNextOffset = if (keepPagedAlbums) existing.albumsNextOffset else fresh.albumsNextOffset,
            songsHasMore = if (keepPagedSongs) existing.songsHasMore else fresh.songsHasMore,
            songsPaginationSpecified = if (keepPagedSongs) existing.songsPaginationSpecified else fresh.songsPaginationSpecified,
            songsNextOffset = if (keepPagedSongs) existing.songsNextOffset else fresh.songsNextOffset,
        )
    }

    private fun AlbumSummary.albumKey(): String = resourceId.ifBlank { id.toString() }
}
