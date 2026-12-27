package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.rememberDirectoryPicker
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.AddToLocalPlaylistDialog
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpConfirmDialog
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchFieldHeight
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.PlaylistOptionsSheet
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongMetadataEditorDialog
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.component.isCompactHeight
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.model.DownloadsScreenModel
import cp.player.app.ui.model.DownloadsUiState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.util.UiEvents
import cp.player.core.local.LocalAlbum
import cp.player.core.local.LocalArtist
import cp.player.core.local.LocalFolderNode
import cp.player.core.local.LocalFolderTree
import cp.player.core.local.LocalLibraryAggregator
import cp.player.core.local.LocalPlaylist
import cp.player.core.media.LocalMediaItem
import cp.player.core.media.LocalMediaOrigin
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 本地音乐库独立页面。
 *
 * 作为一等公民页面，支持手机端路由压栈（push）以及桌面端双栏面板嵌入（embedded = true）。
 */
class LocalLibraryScreen(
    private val embedded: Boolean = false,
    private val initialTab: Int = 0,
) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val model = pageModel { DownloadsScreenModel() }
        val state by model.state.collectAsState()
        val s = cpStrings()

        androidx.compose.runtime.LaunchedEffect(initialTab) {
            if (initialTab != 0) model.setLibraryTab(initialTab)
        }

        CpRouteScaffold(
            title = s.downloads.tabLocalLibrary,
            onBack = { navigator.pop() },
            embedded = embedded,
        ) { pageModifier ->
            Box(pageModifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Surface(
                    Modifier.fillMaxSize(),
                    color = if (cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current) {
                        Color.Transparent
                    } else {
                        cp.player.app.ui.theme.cpPageSurface()
                    },
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    LocalLibraryTab(state = state, model = model, strings = s)
                }
            }
        }
    }
}

/**
 * 本地曲库浏览面板（下载页 Tab 3 / 本地音乐独立页核心）。
 *
 * 子页结构：
 * 0: 全部歌曲 (`songs`)
 * 1: 专辑 (`albums`)
 * 2: 艺术家 (`artists`)
 * 3: 本地喜欢 (`pureLocalFavorites`，仅展示纯本地收藏，与云端喜欢隔离)
 * 4: 本地歌单 (`localPlaylists`，自定义本地歌单体系)
 * 5: 文件夹 (`folders`)
 */
@Composable
internal fun LocalLibraryTab(
    state: DownloadsUiState,
    model: DownloadsScreenModel,
    strings: CpStrings,
) {
    val s = strings.downloads
    val scope = rememberCoroutineScope()
    val navigator = LocalAppNavigator.current
    val confirm = rememberConfirmState()
    val pickFolder = rememberDirectoryPicker { path ->
        if (path != null) model.importFolder(path, strings)
    }

    var openedAlbum by remember { mutableStateOf<LocalAlbum?>(null) }
    var openedArtist by remember { mutableStateOf<LocalArtist?>(null) }
    var openedFolder by remember { mutableStateOf<LocalFolderNode?>(null) }
    var openedLocalPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }

    // 交互弹窗状态
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renamePlaylistTarget by remember { mutableStateOf<LocalPlaylist?>(null) }
    var addToCloudPlaylistTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var addToLocalPlaylistPath by remember { mutableStateOf<String?>(null) }
    var deleteTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    var removeTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    var showInfoTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var editTargetTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var optionsTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    var optionsTargetPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }

    val likedIds by AppModel.playback.likedIds.collectAsState()
    val currentPlayingTrackId by remember {
        AppModel.playback.state.map { it.currentTrack?.id }.distinctUntilChanged()
    }.collectAsState(initial = AppModel.playback.state.value.currentTrack?.id)

    /**
     * 四个二级视图（专辑 / 艺术家 / 文件夹 / 本地歌单详情）共用的**行内动作**。
     *
     * 此前这四组闭包在调用点上**逐字复制了四份**（每份六行）—— 改一处措辞就得改四处，
     * 漏一处就是「同一个动作在两个详情页提示不一样」。提到这里只此一份。
     * 它们不依赖任何二级视图的状态，所以可以直接在组合里建一次、四处复用。
     *
     * `remember(likedIds)`：闭包里判的是「收藏前后的目标态」，拿到的必须是**最新**的
     * 收藏集合；不换 key 会读到过期的 likedIds —— 连点两次会两次都判成「收藏」。
     */
    val toggleCloudFav: (String) -> Unit = remember(likedIds) {
        { cloudId: String ->
            scope.launch {
                val cloudFavId = runCatching {
                    cp.player.core.music.CPMediaId.parse(cloudId).resourceId
                }.getOrDefault(cloudId)
                val target = cloudFavId !in likedIds
                AppModel.playback.toggleFavoriteFor(cloudId)
                UiEvents.notify(strings.downloads.favoriteCloudDone(target))
            }
        }
    }
    val toggleLocalFav: (String) -> Unit = {
        val now = AppModel.localMedia.favorites.toggle(it)
        UiEvents.notify(if (now) s.addedToFavorites else s.removedFromFavorites)
    }

    // 聚合过滤与搜索
    val query = state.libraryQuery
    val filter = state.libraryFilter
    val base = remember(state.localItems, filter) {
        LocalLibraryAggregator.applyFilter(state.localAudioItems, filter)
    }
    val songs = remember(base, query, state.songSort, state.songSortDescending) {
        LocalLibraryAggregator.sortSongs(
            LocalLibraryAggregator.search(base, query),
            state.songSort,
            state.songSortDescending,
        )
    }
    val albums = remember(base, query, state.gridSort) {
        LocalLibraryAggregator.albums(base, state.gridSort, query)
    }
    val artists = remember(base, query, state.gridSort) {
        LocalLibraryAggregator.artists(base, state.gridSort, query)
    }
    // 纯本地喜欢：仅保留纯本地导入且在 favoritePaths 中的曲目
    val pureLocalFavorites = remember(base, state.favoritePaths, state.songSort, state.songSortDescending) {
        val pure = base.filter {
            it.path in state.favoritePaths &&
                (it.source == LocalMediaOrigin.IMPORTED || it.originalMediaId.isNullOrBlank())
        }
        LocalLibraryAggregator.sortSongs(
            pure,
            state.songSort,
            state.songSortDescending,
        )
    }
    val folders = remember(base) { LocalFolderTree.build(base) }

    // 页面内二级视图：专辑 / 艺术家 / 文件夹 / 本地歌单详情
    val currentSubView: (@Composable () -> Unit)? = when {
        openedAlbum != null -> {
            {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    LocalAlbumDetail(
                        album = openedAlbum!!,
                        items = state.localAudioItems,
                        model = model,
                        strings = strings,
                        onBack = { openedAlbum = null },
                        currentPlayingId = currentPlayingTrackId,
                        likedIds = likedIds,
                        favoritePaths = state.favoritePaths,
                        onToggleCloudFav = toggleCloudFav,
                        onToggleLocalFav = toggleLocalFav,
                        onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                        onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                        onRemoveSong = { removeTargetSong = it },
                        onDeleteSong = { deleteTargetSong = it },
                        onShowInfo = { showInfoTrack = it },
                        onSongOptions = { optionsTargetSong = it },
                    )
                }
            }
        }
        openedArtist != null -> {
            {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    LocalArtistDetail(
                        artist = openedArtist!!,
                        items = state.localAudioItems,
                        model = model,
                        strings = strings,
                        onBack = { openedArtist = null },
                        currentPlayingId = currentPlayingTrackId,
                        likedIds = likedIds,
                        favoritePaths = state.favoritePaths,
                        onToggleCloudFav = toggleCloudFav,
                        onToggleLocalFav = toggleLocalFav,
                        onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                        onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                        onRemoveSong = { removeTargetSong = it },
                        onDeleteSong = { deleteTargetSong = it },
                        onShowInfo = { showInfoTrack = it },
                        onSongOptions = { optionsTargetSong = it },
                    )
                }
            }
        }
        openedFolder != null -> {
            {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    LocalFolderDetail(
                        node = openedFolder!!,
                        items = base,
                        model = model,
                        strings = strings,
                        onBack = { openedFolder = null },
                        currentPlayingId = currentPlayingTrackId,
                        likedIds = likedIds,
                        favoritePaths = state.favoritePaths,
                        onToggleCloudFav = toggleCloudFav,
                        onToggleLocalFav = toggleLocalFav,
                        onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                        onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                        onRemoveSong = { removeTargetSong = it },
                        onDeleteSong = { deleteTargetSong = it },
                        onShowInfo = { showInfoTrack = it },
                        onSongOptions = { optionsTargetSong = it },
                    )
                }
            }
        }
        openedLocalPlaylist != null -> {
            val pl = openedLocalPlaylist!!
            val latestPlaylist = state.localPlaylists.find { it.id == pl.id } ?: pl
            {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    LocalPlaylistDetail(
                        playlist = latestPlaylist,
                        items = state.localAudioItems,
                        model = model,
                        strings = strings,
                        onBack = { openedLocalPlaylist = null },
                        onRename = { renamePlaylistTarget = latestPlaylist },
                        onDelete = {
                            confirm.request(
                                title = strings.library.deletePlaylist,
                                message = s.deleteLocalPlaylistMessage(latestPlaylist.name),
                                confirmLabel = s.delete,
                                destructive = true,
                                onConfirm = {
                                    model.deleteLocalPlaylist(latestPlaylist.id)
                                    openedLocalPlaylist = null
                                },
                            )
                        },
                        onRemoveFromPlaylist = { path ->
                            model.removeTrackFromLocalPlaylist(latestPlaylist.id, path)
                        },
                        currentPlayingId = currentPlayingTrackId,
                        likedIds = likedIds,
                        favoritePaths = state.favoritePaths,
                        onToggleCloudFav = toggleCloudFav,
                        onToggleLocalFav = toggleLocalFav,
                        onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                        onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                        onRemoveSong = { removeTargetSong = it },
                        onDeleteSong = { deleteTargetSong = it },
                        onShowInfo = { showInfoTrack = it },
                        onSongOptions = { optionsTargetSong = it },
                    )
                }
            }
        }
        else -> null
    }

    if (currentSubView != null) {
        currentSubView()
    } else {
        LocalLibraryFrame(
            hasActions = state.localAudioItems.isNotEmpty(),
            toolbar = {
                LocalLibraryToolbar(
                    state = state,
                    model = model,
                    strings = strings,
                    albumCount = albums.size,
                    onScan = { model.startScan(strings) },
                    onImport = { pickFolder() },
                )
            },
            tabs = {
                if (state.localAudioItems.isNotEmpty() || query.isNotBlank()) {
                    LocalLibrarySubTabs(
                        selected = state.libraryTab,
                        songCount = songs.size,
                        albumCount = albums.size,
                        artistCount = artists.size,
                        favoriteCount = pureLocalFavorites.size,
                        playlistCount = state.localPlaylists.size,
                        folderCount = folders.size,
                        strings = strings,
                        onSelect = { model.setLibraryTab(it) },
                    )
                }
            },
            actions = {
                val queue = if (state.libraryTab == 3) pureLocalFavorites else songs
                LocalLibraryQuickActions(
                    actions = listOf(
                        LocalLibraryQuickAction(
                            label = s.playAll,
                            icon = Icons.Filled.PlayArrow,
                            onClick = { model.playAll(queue) },
                            enabled = queue.isNotEmpty(),
                        ),
                        LocalLibraryQuickAction(
                            label = s.shuffleAll,
                            icon = Icons.Filled.Shuffle,
                            onClick = { model.shuffleAll(queue) },
                            enabled = queue.isNotEmpty(),
                        ),
                        LocalLibraryQuickAction(
                            label = if (state.scanning) s.scanning else s.scanDevice,
                            icon = Icons.Filled.Refresh,
                            onClick = { model.startScan(strings) },
                            enabled = !state.scanning,
                            loading = state.scanning,
                            emphasis = LocalQuickActionEmphasis.UTILITY,
                        ),
                        LocalLibraryQuickAction(
                            label = if (state.importing) s.importing else s.importFolder,
                            icon = Icons.Filled.FolderOpen,
                            onClick = { pickFolder() },
                            enabled = !state.importing,
                            loading = state.importing,
                            emphasis = LocalQuickActionEmphasis.UTILITY,
                        ),
                    ),
                    modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
                        .padding(
                            horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                            vertical = if (isCompactHeight()) 0.dp else 4.dp,
                        ),
                    compactNarrow = true,
                )
            },
        ) {
            when {
                // 四块空态共用同一份**度量**，只是文案不同 —— 此前四个分支各写一遍
                // `StateSurface(Modifier.padding(CpSpacing.pageHorizontal))`，页尾那个
                // 「此歌单暂无歌曲」也是同一种写法：五处必须一起改才不出偏差，所以收成一个槽。
                state.localItems.isEmpty() -> LibraryEmptyState {
                    ContentState(
                        title = s.emptyLocalTitle,
                        message = s.emptyLocalNote,
                        actionLabel = s.scanDevice,
                        onAction = { model.startScan(strings) },
                    )
                }

                state.libraryTab == 3 && pureLocalFavorites.isEmpty() -> LibraryEmptyState {
                    ContentState(
                        title = s.emptyLocalFavoritesTitle,
                        message = s.emptyLocalFavoritesNote,
                    )
                }

                state.libraryTab == 4 && state.localPlaylists.isEmpty() -> LibraryEmptyState {
                    ContentState(
                        title = s.emptyLocalPlaylistsTitle,
                        message = s.emptyLocalPlaylistsNote,
                        actionLabel = s.newLocalPlaylist,
                        onAction = { showCreatePlaylistDialog = true },
                    )
                }

                query.isNotBlank() && songs.isEmpty() && albums.isEmpty() && artists.isEmpty() -> LibraryEmptyState {
                    ContentState(title = s.emptySearchTitle, message = "")
                }

                else -> when (state.libraryTab) {
                    1 -> AlbumGrid(
                        albums = albums,
                        gridSort = state.gridSort,
                        onSort = model::setGridSort,
                        strings = strings,
                        onClick = { openedAlbum = it },
                    )
                    2 -> ArtistGrid(
                        artists = artists,
                        gridSort = state.gridSort,
                        onSort = model::setGridSort,
                        strings = strings,
                        onClick = { openedArtist = it },
                    )
                    3 -> SongList(
                        title = s.tabLocalFavorites,
                        songs = pureLocalFavorites,
                        model = model,
                        strings = strings,
                        showSort = true,
                        state = state,
                        currentPlayingId = currentPlayingTrackId,
                        likedIds = likedIds,
                        favoritePaths = state.favoritePaths,
                        onToggleCloudFav = toggleCloudFav,
                        onToggleLocalFav = toggleLocalFav,
                        onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                        onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                        onRemoveSong = { removeTargetSong = it },
                        onDeleteSong = { deleteTargetSong = it },
                        onShowInfo = { showInfoTrack = it },
                        onSongOptions = { optionsTargetSong = it },
                    )
                    4 -> LocalPlaylistGrid(
                        playlists = state.localPlaylists,
                        items = state.localAudioItems,
                        strings = strings,
                        onCreatePlaylist = { showCreatePlaylistDialog = true },
                        onClick = { openedLocalPlaylist = it },
                        onOptionsClick = { optionsTargetPlaylist = it },
                    )
                    5 -> FolderTreeView(
                        nodes = folders,
                        items = base,
                        model = model,
                        strings = strings,
                        onOpenFolder = { openedFolder = it },
                    )
                    else -> SongList(
                        title = null,
                        songs = songs,
                        model = model,
                        strings = strings,
                        showSort = true,
                        state = state,
                        currentPlayingId = currentPlayingTrackId,
                        likedIds = likedIds,
                        favoritePaths = state.favoritePaths,
                        onToggleCloudFav = toggleCloudFav,
                        onToggleLocalFav = toggleLocalFav,
                        onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                        onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                        onRemoveSong = { removeTargetSong = it },
                        onDeleteSong = { deleteTargetSong = it },
                        onShowInfo = { showInfoTrack = it },
                        onSongOptions = { optionsTargetSong = it },
                    )
                }
            }
        }
    }

    CpConfirmHost(confirm)

    if (showCreatePlaylistDialog) {
        CreateLocalPlaylistDialog(
            strings = strings,
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name ->
                showCreatePlaylistDialog = false
                model.createLocalPlaylist(name)
            },
        )
    }

    renamePlaylistTarget?.let { pl ->
        RenameLocalPlaylistDialog(
            currentName = pl.name,
            strings = strings,
            onDismiss = { renamePlaylistTarget = null },
            onConfirm = { newName ->
                renamePlaylistTarget = null
                model.renameLocalPlaylist(pl.id, newName)
            },
        )
    }

    addToCloudPlaylistTrack?.let { track ->
        val cloudId = track.originalMediaId ?: track.id
        AddToPlaylistSheet(
            trackIds = listOf(cloudId),
            onDismiss = { addToCloudPlaylistTrack = null },
        )
    }

    addToLocalPlaylistPath?.let { path ->
        AddToLocalPlaylistDialog(
            trackPaths = listOf(path),
            onDismiss = { addToLocalPlaylistPath = null },
        )
    }

    removeTargetSong?.let { song ->
        CpConfirmDialog(
            title = s.removeConfirmTitle,
            message = s.removeConfirmMessage(song.title),
            confirmLabel = s.removeFromLibrary,
            destructive = false,
            onConfirm = {
                model.removeLocalItem(song, strings)
                removeTargetSong = null
            },
            onDismiss = { removeTargetSong = null },
        )
    }

    deleteTargetSong?.let { song ->
        CpConfirmDialog(
            title = s.deleteLocalFile,
            message = s.deleteLocalFileMessage(song.title),
            confirmLabel = s.delete,
            destructive = true,
            onConfirm = {
                model.deleteLocalFile(song, strings)
                deleteTargetSong = null
            },
            onDismiss = { deleteTargetSong = null },
        )
    }

    showInfoTrack?.let { track ->
        SongDetailInfoDialog(
            track = track,
            onDismiss = { showInfoTrack = null },
        )
    }

    editTargetTrack?.let { track ->
        SongMetadataEditorDialog(
            track = AppModel.trackMetadata.applyTo(track),
            onDismiss = { editTargetTrack = null },
        )
    }

    optionsTargetPlaylist?.let { pl ->
        val itemsByPath = remember(state.localAudioItems) { state.localAudioItems.associateBy { it.path } }
        val tracks = remember(pl.trackPaths, itemsByPath) {
            pl.trackPaths.mapNotNull { itemsByPath[it] }
        }
        val coverUri = remember(pl, itemsByPath) {
            pl.trackPaths.firstNotNullOfOrNull { itemsByPath[it]?.coverUri }
        }
        PlaylistOptionsSheet(
            playlistName = pl.name,
            isOwner = true,
            coverUrl = coverUri,
            onDismiss = { optionsTargetPlaylist = null },
            onPlay = {
                if (tracks.isNotEmpty()) model.playAll(tracks)
            },
            onAddToQueue = {
                if (tracks.isNotEmpty()) {
                    scope.launch {
                        tracks.forEach {
                            val id = if (it.mediaType == cp.player.core.media.MediaType.VIDEO) {
                                "local://video/${it.path}"
                            } else {
                                "local://audio/${it.path}"
                            }
                            AppModel.playback.addToQueue(id)
                        }
                        UiEvents.notify(strings.library.queuedToPlay)
                    }
                }
            },
            onRename = {
                renamePlaylistTarget = pl
            },
            onDelete = {
                confirm.request(
                    title = strings.library.deletePlaylist,
                    message = s.deleteLocalPlaylistMessage(pl.name),
                    confirmLabel = s.delete,
                    destructive = true,
                    onConfirm = {
                        model.deleteLocalPlaylist(pl.id)
                        if (openedLocalPlaylist?.id == pl.id) {
                            openedLocalPlaylist = null
                        }
                    },
                )
            },
            isFavorite = false,
        )
    }

    optionsTargetSong?.let { song ->
        val isVideo = song.mediaType == cp.player.core.media.MediaType.VIDEO
        // ⚠️ 这里必须带 path：不带的话 id 是 `local://audio/` 这种空资源 ID，
        // 「歌曲信息」按 id 反查本地文件时什么都找不到。
        val mediaId = if (isVideo) "local://video/${song.path}" else "local://audio/${song.path}"
        val isDownloaded = song.source == LocalMediaOrigin.DOWNLOADED || !song.originalMediaId.isNullOrBlank()
        val cloudMediaId = song.originalMediaId
        val cloudFavId = cloudMediaId?.let { runCatching { cp.player.core.music.CPMediaId.parse(it).resourceId }.getOrDefault(it) }
        val isCloudFav = cloudFavId != null && cloudFavId in likedIds
        val isLocalFav = song.path in state.favoritePaths
        val isFav = if (isDownloaded && cloudMediaId != null) isCloudFav else isLocalFav
        val trackSummary = remember(song) {
            TrackSummary(
                id = mediaId,
                name = song.title,
                artist = song.artist ?: s.unknownArtist,
                album = song.album,
                coverUrl = song.coverUri,
                durationMs = song.durationMs,
                originalMediaId = song.originalMediaId,
            )
        }

        SongOptionsSheet(
            songName = song.title,
            artistName = song.artist ?: s.unknownArtist,
            trackInfo = trackSummary,
            isFavorite = isFav,
            isDownloaded = true,
            onDismiss = { optionsTargetSong = null },
            onPlay = {
                if (isVideo) {
                    navigator.push(AppRoute.VideoPlayer(mediaId, title = song.title))
                } else {
                    model.playAll(listOf(song), 0)
                }
            },
            onToggleFavorite = {
                if (isDownloaded && cloudMediaId != null) {
                    toggleCloudFav(cloudMediaId)
                } else {
                    toggleLocalFav(song.path)
                }
            },
            onAddToQueue = {
                if (!isVideo) {
                    scope.launch {
                        AppModel.playback.addToQueue(mediaId)
                        UiEvents.notify(strings.library.queuedToPlay)
                    }
                }
            },
            onPlayNext = {
                if (!isVideo) {
                    scope.launch {
                        AppModel.playback.addNextToQueue(mediaId)
                        UiEvents.notify(strings.library.playNext)
                    }
                }
            },
            onAddToPlaylist = {
                if (isDownloaded && cloudMediaId != null) {
                    addToCloudPlaylistTrack = trackSummary
                } else {
                    addToLocalPlaylistPath = song.path
                }
            },
            onAddToLocalPlaylist = if (isDownloaded && cloudMediaId != null) {
                { addToLocalPlaylistPath = song.path }
            } else null,
            onDownload = {},
            onShowInfo = {
                showInfoTrack = trackSummary
            },
            onEditMetadata = {
                editTargetTrack = trackSummary
            },
            onShare = {
                if (!song.originalMediaId.isNullOrBlank()) {
                    val share = songShareText(trackSummary)
                    cp.player.app.platform.shareText(share)
                } else {
                    cp.player.app.platform.shareText(" - ")
                }
            },
            onPlayMv = if (isVideo) {
                { navigator.push(AppRoute.VideoPlayer(mediaId, title = song.title)) }
            } else null,
            coverUrl = song.coverUri,
            onOpenInFileManager = {
                cp.player.app.ui.util.revealInFileManager(song.path, strings.downloads)
            },
            onRemoveFromPlaylist = if (openedLocalPlaylist != null) {
                {
                    openedLocalPlaylist?.let { pl ->
                        model.removeTrackFromLocalPlaylist(pl.id, song.path)
                    }
                }
            } else null,
            onRemoveFromLibrary = {
                removeTargetSong = song
            },
            onDelete = {
                deleteTargetSong = song
            },
            deleteLabel = s.deleteLocalFile,
        )
    }
}

// 顶部工具行、筛选与子页签见 LocalLibraryControls.kt
// 歌曲与本地歌单视图见 LocalLibrarySongAndPlaylistViews.kt
// 专辑 / 艺术家网格、文件夹树与详情组件见 LocalLibraryCollectionViews.kt

/**
 * 搜索、筛选与播放键共享首屏空间。横屏将播放键提到搜索框旁，字体放大或输入法
 * 压缩高度时允许头部独立滚动，给曲目列表和排序键保留可操作的视口。
 */
@Composable
internal fun LocalLibraryFrame(
    hasActions: Boolean,
    toolbar: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale
        val room = contentLayout(maxWidth, maxHeight, scale)
        val inline = false
        // 统计、搜索框、分类和播放键各占一行，超出高度的部分仍可滚动。
        val headerHeight = if (hasActions && !inline) 20.dp + CpSearchFieldHeight + CpSpacing.touchTarget * 2 else 112.dp
        val controlsLimit = (maxHeight - 160.dp).coerceAtLeast(headerHeight).coerceAtMost(maxHeight * 0.62f)
        CompositionLocalProvider(LocalContentLayout provides room) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
                        .heightIn(max = controlsLimit)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (inline) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { toolbar() }
                            Box(Modifier.width(406.dp * scale.coerceAtLeast(1f))) { actions() }
                        }
                    } else {
                        toolbar()
                    }
                    tabs()
                    if (hasActions && !inline) actions()
                }
                content()
            }
        }
    }
}
