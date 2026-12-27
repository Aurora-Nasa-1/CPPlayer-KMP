package cp.player.app.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.AddToLocalPlaylistDialog
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AlbumMenuActions
import cp.player.app.ui.component.AlbumOptionsSheet
import cp.player.app.ui.component.CpConfirmDialog
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabScaffold
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.PlaylistOptionsSheet
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.albumShareText
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.legacySegmentGridShape
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.model.DownloadsScreenModel
import cp.player.app.ui.model.DownloadsUiState
import cp.player.app.ui.model.LibraryScreenModel
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.compositionModel
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.UiEvents
import cp.player.core.local.LocalFolderTree
import cp.player.core.local.LocalGridSort
import cp.player.core.local.LocalLibraryAggregator
import cp.player.core.media.LocalMediaItem
import cp.player.core.media.LocalMediaOrigin
import cp.player.core.music.AlbumSummary
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.core.provider.ProviderCapability
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 桌面与移动共用 [DesktopLibraryLayout]。曲库内嵌本地概览，完整本地库和云盘独立导航。 */
class LibraryScreen(private val initialPlaylistId: Long? = null) : RoutePage {
    @Composable
    override fun Content() {
        val model = pageModel { LibraryScreenModel() }
        LaunchedEffect(initialPlaylistId) {
            if (initialPlaylistId != null) model.selectPlaylist(initialPlaylistId)
        }
        LibraryScreenContent(model)
    }
}

@Composable
private fun LibraryScreenContent(model: LibraryScreenModel) {
    val s = cpStrings()
    val state by model.state.collectAsState()
    var selectedPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var selectedAlbum by remember { mutableStateOf<AlbumSummary?>(null) }
    // 「删除歌单 / 取消收藏」的二次确认。此前本页自己写了一份 AlertDialog，
    // 现在收敛到全应用统一的 [CpConfirmHost] —— 与歌单详情页、侧栏、用户主页同一份文案。
    val confirm = cp.player.app.ui.component.rememberConfirmState()
    var showCreateDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        cp.player.app.ui.util.UiEvents.createPlaylistEvents.collect {
            showCreateDialog = true
        }
    }
    // 重命名目标（只有 owner 能看到入口）。与「删除 / 取消收藏」共用同一个选项弹层，
    // 但重命名不是破坏性操作，走独立的输入框而不是 CpConfirmHost。
    var renameTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    val navigator = LocalAppNavigator.current
    val downloadsModel = compositionModel { DownloadsScreenModel() }
    val downloadsState by downloadsModel.state.collectAsState()
    val wide = LocalContentLayout.current?.useWideFeed ?: LocalIsExpanded.current
    var gridOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val supportsCloud = rememberActiveProviderSupports(ProviderCapability.CLOUD_DRIVE)
    // 私人 FM 与首页同门槛：在线且音源支持推荐才出现（与首页 `rememberHomeQuickEntries`
    // 的 RECOMMEND 判据一致），本地模式下整条不出现。
    val supportsRecommend = rememberActiveProviderSupports(ProviderCapability.RECOMMEND)
    val isLocalMode = AppModel.activeProvider() == null
    // 心动模式的封面：虚拟歌单没有自己的图，借在播曲目封面，退回第一首歌单的封面。
    val intelligenceCover = AppModel.playback.state.value.currentTrack?.coverUrl
        ?: state.playlists.firstOrNull()?.coverUrl
    // 页头身份区：昵称 / 头像 / 三格账目。四个数字全部从**已经订阅**的状态里取，
    // 不新增任何请求 —— 「我的」页对自己的描述必须和它下面列出来的内容同源，
    // 否则页头会先于列表一帧报出一个不存在的数字。
    val profile by AppModel.userProfileFlow.collectAsState()
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val overview = LibraryOverview(
        playlists = state.playlists.size,
        liked = likedIds.size,
        localSongs = downloadsState.localAudioItems.size,
        downloads = downloadsState.completedTasks.size,
    )
    val profileUi = LibraryProfileUi(
        greeting = homeTimeGreeting(),
        name = profile?.nickname?.takeIf { it.isNotBlank() } ?: s.account.notLoggedIn,
        subtitle = when {
            profile == null -> s.account.loggedInHint
            else -> profile?.accountType?.takeIf { it.isNotBlank() } ?: s.account.loggedIn
        },
        avatarUrl = profile?.avatarUrl,
        onOpenAccount = { navigator.push(AppRoute.Account) },
    )

    // 心动模式上下文（与首页 onOpenIntelligence 同款回退链，但种子来源不同）：
    // pid = 队列来源歌单 → 收藏夹 → 第一个用户歌单；种子 = 在播曲目 → 任一红心曲目 →
    // 最近播放最后一首。这里没有日推队列，红心集就是自然的种子源，且都是本页已有状态。
    fun openIntelligence() {
        if (isLocalMode) {
            navigator.push(AppRoute.LocalLibrary())
            return
        }
        val queueSource = AppModel.playback.state.value.sourceId
            ?.toLongOrNull()?.takeIf { it > 0 }
        val likedPlaylist = state.playlists.firstOrNull {
            cp.player.app.presentation.home.isLikedPlaylistName(it.name)
        } ?: state.playlists.firstOrNull {
            it.name.contains("喜欢", ignoreCase = true) || it.name.contains("Like", ignoreCase = true)
        }
        val pid = queueSource
            ?: likedPlaylist?.id
            ?: state.playlists.firstOrNull()?.id ?: 0L
        val playingSeed = AppModel.playback.state.value.currentTrack?.id?.let { id ->
            runCatching { cp.player.core.music.CPMediaId.parse(id).resourceId }.getOrDefault(id)
        }
        val seedId = playingSeed
            ?: likedIds.shuffled().firstOrNull()
            ?: AppModel.recentTracksFlow.value.lastOrNull()?.id?.let { id ->
                runCatching { cp.player.core.music.CPMediaId.parse(id).resourceId }.getOrDefault(id)
            }
        navigator.push(
            AppRoute.HomeGeneratedPlaylist(
                PlaylistSummary(
                    id = -104L,
                    name = s.home.intelligenceTitle,
                    coverUrl = intelligenceCover,
                    trackCount = 0,
                    creatorName = "CPPlayer",
                ),
                emptyList(),
                // 不传 startIndex：打开心动模式只浏览，点了具体曲目才播。
                kind = AppRoute.HomeGeneratedKind.IntelligenceFromDaily,
                seedTrackId = seedId,
                seedPlaylistId = pid,
            ),
        )
    }

    LaunchedEffect(state.selectedPlaylistId, state.playlists) {
        val target = state.selectedPlaylistId ?: return@LaunchedEffect
        state.playlists.firstOrNull { it.resourceId == target }?.let { navigator.push(AppRoute.PlaylistDetail(it)) }
    }

    // 页面级刷新入口：桌面 = 空白处右键「刷新」；Android = 下拉刷新。
    // 静默刷新（已有歌单时不置 loading）走模型单独的 refreshing 标记驱动指示器。
    val refreshing by model.refreshing.collectAsState()
    // 曲库列表 / 栅格共用的歌单动作：桌面右键与「更多」读同一份，
    // 手机端仍由 onOptionsClick 打开 PlaylistOptionsSheet。
    val playlistMenuActions: (PlaylistSummary) -> PlaylistMenuActions? = { playlist ->
        if (!playlist.isRemote) {
            null
        } else {
            val owner = model.isOwner(playlist)
            PlaylistMenuActions(
                isOwner = owner,
                isFavorite = true,
                onRefresh = { model.refresh() },
                onPlay = { model.play(playlist) },
                onAddToQueue = { model.play(playlist, addOnly = true) },
                onDownload = {
                    confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                        model.download(playlist)
                    }
                },
                onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
                onToggleFavorite = if (!owner) {
                    { askDeleteOrUnsubscribe(playlist, model, confirm, s) }
                } else {
                    null
                },
                onRename = if (owner) {
                    { renameTarget = playlist }
                } else {
                    null
                },
                onDelete = { askDeleteOrUnsubscribe(playlist, model, confirm, s) },
            )
        }
    }
    val albumMenuActions: (AlbumSummary) -> AlbumMenuActions = { album ->
        val albumId = album.resourceId.ifBlank { album.id.toString() }
        val validArtistResId = album.artistResourceId?.takeIf { it.isNotBlank() && it != "0" }
            ?: album.artistId?.takeIf { it > 0L }?.toString()
        val validArtistId = album.artistId?.takeIf { it > 0L }
        AlbumMenuActions(
            isFavorite = true,
            onPlay = { model.playAlbum(album) },
            onPlayNext = { model.playAlbum(album, playNext = true) },
            onAddToQueue = { model.playAlbum(album, addOnly = true) },
            onDownload = {
                confirm.requestDownloadAll(s, album.name, album.trackCount) {
                    model.downloadAlbum(album)
                }
            },
            onOpenArtist = if (validArtistResId != null) {
                {
                    navigator.push(
                        AppRoute.UserProfile(
                            uid = validArtistId ?: 0L,
                            displayName = album.artistName,
                            resourceId = validArtistResId,
                        ),
                    )
                }
            } else {
                null
            },
            onToggleFavorite = {
                confirm.request(
                    title = s.album.unfavoriteAlbumAction,
                    message = s.album.unfavoriteAlbumMessage(album.name),
                    confirmLabel = s.album.unfavoriteAlbumAction,
                    destructive = false,
                    onConfirm = { model.unfavoriteAlbum(album) },
                )
            },
            onShare = { shareText(albumShareText(albumId, album.name)) },
        )
    }
    val useMobileTabScaffold = !LocalIsExpanded.current &&
        LocalMobileTabChrome.current != null &&
        LocalShellTopBarHost.current == null &&
        !LocalWindowChromeActive.current
    val libraryBody: @Composable () -> Unit = {
        cp.player.app.ui.component.CpRefreshablePage(
            isRefreshing = refreshing,
            onRefresh = { model.refresh() },
        ) {
            DesktopLibraryLayout(
                state = state,
                profile = profileUi,
                overview = overview,
                supportsCloud = supportsCloud,
                isLocalMode = isLocalMode,
                // 未选择过布局时，手机歌单优先列表，专辑和宽窗优先封面。用户选择跨窗口大小保留。
                gridView = gridOverride ?: (wide || state.selectedTab == 1),
                onGridViewChange = { gridOverride = it },
                compact = !wide,
                actions = DesktopLibraryActions(
                    onSelectTab = model::selectTab,
                    onCreatePlaylist = { showCreateDialog = true },
                    onSearch = { navigator.push(AppRoute.LibrarySearch()) },
                    onImport = { navigator.push(AppRoute.ImportPlaylist) },
                    onRecentPlays = { navigator.push(AppRoute.Insights(recent = true)) },
                    onInsights = { navigator.push(AppRoute.Insights()) },
                    onDownloads = { navigator.push(AppRoute.Downloads()) },
                    onLocal = { navigator.push(AppRoute.LocalLibrary()) },
                    onPersonalFm = if (supportsRecommend) {
                        { navigator.push(AppRoute.PersonalFm) }
                    } else {
                        null
                    },
                    onIntelligence = { openIntelligence() },
                    onCloud = { navigator.push(AppRoute.PlaylistDetail(PlaylistSummary.cloudDrive(s.library.cloudDrive))) },
                    onAlbumWall = { navigator.push(AppRoute.AlbumWall()) },
                    onRetry = model::refresh,
                    onOpenPlaylist = { navigator.push(AppRoute.PlaylistDetail(it)) },
                    onPlaylistOptions = { selectedPlaylist = it },
                    isOwner = model::isOwner,
                    menuActionsOf = playlistMenuActions,
                    onRetryAlbums = model::refreshAlbums,
                    onOpenAlbum = { album -> navigator.push(AppRoute.AlbumDetail(album.id, album)) },
                    onAlbumOptions = { selectedAlbum = it },
                    albumMenuActionsOf = albumMenuActions,
                ),
            ) {
                LocalLibrarySection(
                    s = s,
                    state = downloadsState,
                    model = downloadsModel,
                    onOpenLocal = { initialTab -> navigator.push(AppRoute.LocalLibrary(initialTab = initialTab)) },
                    onOpenDownloads = { navigator.push(AppRoute.Downloads()) },
                )
            }
        } // CpRefreshablePage
    }
    if (useMobileTabScaffold) {
        MobileTabScaffold(title = s.navigation.tabLibrary) {
            libraryBody()
        }
    } else {
        libraryBody()
    }

    selectedPlaylist?.let { playlist ->
        PlaylistOptionsSheet(
            playlistName = playlist.name,
            isOwner = model.isOwner(playlist),
            onDismiss = { selectedPlaylist = null },
            onPlay = { model.play(playlist) },
            onAddToQueue = { model.play(playlist, addOnly = true) },
            onRefresh = { model.refresh() },
            onDownload = {
                confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                    model.download(playlist)
                }
            },
            onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
            onDelete = { askDeleteOrUnsubscribe(playlist, model, confirm, s) },
            onRename = if (model.isOwner(playlist)) {
                { renameTarget = playlist }
            } else {
                null
            },
            coverUrl = playlist.coverUrl,
            // 媒体库中的歌单均为已收藏/自建；非 owner 时复用同一个确认弹窗（文案按 owner 区分）
            isFavorite = true,
            onToggleFavorite = if (!model.isOwner(playlist)) {
                { askDeleteOrUnsubscribe(playlist, model, confirm, s) }
            } else {
                null
            },
        )
    }

    selectedAlbum?.let { album ->
        AlbumOptionsSheet(
            album = album,
            actions = albumMenuActions(album),
            onDismiss = { selectedAlbum = null },
        )
    }

    cp.player.app.ui.component.CpConfirmHost(confirm)

    renameTarget?.let { target ->
        cp.player.app.ui.component.RenamePlaylistDialog(
            playlistId = target.resourceId,
            currentName = target.name,
            onDismiss = { renameTarget = null },
            onRenamed = {
                renameTarget = null
                model.refresh()
            },
        )
    }

    if (showCreateDialog) {
        cp.player.app.ui.component.CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onCreated = { created ->
                showCreateDialog = false
                if (created != null) model.refresh()
            },
        )
    }
}

/**
 * 发起「删除歌单 / 取消收藏」的二次确认。
 *
 * 抽出来是因为同一个确认框被两个入口触发（owner 的「删除歌单」、非 owner 的
 * 「取消收藏」）—— 文案只写一处，两边不会漂。
 */
/** 非 composable（确认框的请求构造）：[CpStrings] 由组合内的调用方传入。 */
private fun askDeleteOrUnsubscribe(
    playlist: PlaylistSummary,
    model: LibraryScreenModel,
    confirm: cp.player.app.ui.component.CpConfirmState,
    s: CpStrings,
) {
    val owner = model.isOwner(playlist)
    confirm.request(
        title = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
        message = if (owner) {
            s.library.deletePlaylistMessage(playlist.name)
        } else {
            s.library.unfavoritePlaylistMessage(playlist.name)
        },
        confirmLabel = if (owner) s.common.confirm else s.library.unfavoritePlaylist,
        destructive = owner,
        onConfirm = { model.deleteOrUnsubscribe(playlist) },
    )
}

/**
 * 「本地音乐」分段的内联概览（M3 Expressive 风格）。
 *
 * 完整清单在 [LocalLibraryScreen]（歌曲 / 专辑 / 艺术家 / 收藏 / 文件夹）。
 * 这里提供本地曲库的直达控制台、分类磁贴导航与最近添加歌曲速览，将下载管理作为配套辅助入口保留。
 */
@Composable
private fun LocalLibrarySection(
    s: CpStrings,
    state: DownloadsUiState,
    model: DownloadsScreenModel,
    onOpenLocal: (Int) -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val localCount = state.localAudioItems.size
    val completedCount = state.completedTasks.size
    val activeCount = state.activeTasks.size
    val currentPlayingTrackId by remember {
        AppModel.playback.state.map { it.currentTrack?.id }.distinctUntilChanged()
    }.collectAsState(initial = AppModel.playback.state.value.currentTrack?.id)
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val confirm = cp.player.app.ui.component.rememberConfirmState()

    var optionsTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    var showInfoTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var addToCloudPlaylistTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var addToLocalPlaylistPath by remember { mutableStateOf<String?>(null) }
    var deleteTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    var removeTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }

    val albumsCount = remember(state.localAudioItems) {
        LocalLibraryAggregator.albums(state.localAudioItems, LocalGridSort.NAME).size
    }
    val artistsCount = remember(state.localAudioItems) {
        LocalLibraryAggregator.artists(state.localAudioItems, LocalGridSort.NAME).size
    }
    val foldersCount = remember(state.localAudioItems) {
        LocalFolderTree.build(state.localAudioItems).size
    }
    val favoritesCount = state.favoritePaths.size
    val playlistsCount = state.localPlaylists.size

    val toggleCloudFav: (String) -> Unit = remember(likedIds) {
        { cloudId: String ->
            scope.launch {
                val cloudFavId = runCatching {
                    cp.player.core.music.CPMediaId.parse(cloudId).resourceId
                }.getOrDefault(cloudId)
                val target = cloudFavId !in likedIds
                AppModel.playback.toggleFavoriteFor(cloudId)
                UiEvents.notify(s.downloads.favoriteCloudDone(target))
            }
        }
    }
    val toggleLocalFav: (String) -> Unit = {
        val now = AppModel.localMedia.favorites.toggle(it)
        UiEvents.notify(if (now) s.downloads.addedToFavorites else s.downloads.removedFromFavorites)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (localCount == 0) {
            CpText(
                s.downloads.emptyLocalNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LocalCategoryGrid(
            items = listOf(
                LocalCategoryItem(s.downloads.tabSongs, localCount, Icons.Filled.MusicNote, 0),
                LocalCategoryItem(s.downloads.tabAlbums, albumsCount, Icons.Filled.Album, 1),
                LocalCategoryItem(s.downloads.tabArtists, artistsCount, Icons.Filled.Person, 2),
                LocalCategoryItem(s.downloads.tabLocalFavorites, favoritesCount, Icons.Filled.Favorite, 3),
                LocalCategoryItem(
                    s.downloads.tabLocalPlaylists,
                    playlistsCount,
                    Icons.AutoMirrored.Filled.QueueMusic,
                    4,
                ),
                LocalCategoryItem(s.downloads.tabFolders, foldersCount, Icons.Filled.FolderOpen, 5),
            ),
            onOpenLocal = onOpenLocal,
        )

        LocalLibraryQuickActions(
            actions = listOf(
                LocalLibraryQuickAction(
                    label = s.downloads.playAll,
                    icon = Icons.Filled.PlayArrow,
                    onClick = { model.playAll(state.localAudioItems) },
                    enabled = localCount > 0,
                ),
                LocalLibraryQuickAction(
                    label = s.downloads.shuffleAll,
                    icon = Icons.Filled.Shuffle,
                    onClick = { model.shuffleAll(state.localAudioItems) },
                    enabled = localCount > 0,
                ),
                LocalLibraryQuickAction(
                    label = if (state.scanning) s.downloads.scanning else s.downloads.scanDevice,
                    icon = Icons.Filled.Refresh,
                    onClick = { model.startScan(s) },
                    enabled = !state.scanning,
                    loading = state.scanning,
                    emphasis = LocalQuickActionEmphasis.UTILITY,
                ),
                LocalLibraryQuickAction(
                    label = s.downloads.browseLibrary,
                    icon = Icons.Filled.ChevronRight,
                    onClick = { onOpenLocal(0) },
                    emphasis = LocalQuickActionEmphasis.UTILITY,
                ),
            ),
        )

        if (state.recentAudioItems.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader(
                    title = s.downloads.recentAdded,
                    compact = true,
                    action = {
                        TextButton(onClick = { onOpenLocal(0) }) {
                            CpText(s.downloads.viewAll, style = MaterialTheme.typography.labelMedium)
                            Icon(Icons.Filled.ChevronRight, null, Modifier.size(16.dp))
                        }
                    },
                )
                Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                    state.recentAudioItems.forEachIndexed { index, song ->
                        val isVideo = song.mediaType == cp.player.core.media.MediaType.VIDEO
                        val mediaId = if (isVideo) "local://video/${song.path}" else "local://audio/${song.path}"
                        LocalSongRow(
                            song = song,
                            isCurrentlyPlaying = currentPlayingTrackId == mediaId,
                            likedIds = likedIds,
                            favoritePaths = state.favoritePaths,
                            strings = s,
                            onPlay = {
                                val allIdx = state.localAudioItems.indexOfFirst { it.path == song.path }.coerceAtLeast(0)
                                model.playAll(state.localAudioItems, allIdx)
                            },
                            onToggleCloudFav = toggleCloudFav,
                            onToggleLocalFav = toggleLocalFav,
                            onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                            onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                            onRemoveSong = { removeTargetSong = it },
                            onDeleteSong = { deleteTargetSong = it },
                            onShowInfo = { showInfoTrack = it },
                            onOptionsClick = { optionsTargetSong = it },
                            index = index,
                            total = state.recentAudioItems.size,
                        )
                    }
                }
            }
        }

        Surface(
            onClick = onOpenDownloads,
            shape = MaterialTheme.shapes.extraLarge,
            color = cpCardSurface(),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth().cpPressScale(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        s.library.offlineDownloads,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    CpText(
                        s.downloads.downloadedCount(completedCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (activeCount > 0) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                        CpText(
                            s.downloads.downloadingCount(activeCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    optionsTargetSong?.let { song ->
        val isVideo = song.mediaType == cp.player.core.media.MediaType.VIDEO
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
                artist = song.artist ?: s.downloads.unknownArtist,
                album = song.album,
                coverUrl = song.coverUri,
                durationMs = song.durationMs,
                originalMediaId = song.originalMediaId,
            )
        }

        SongOptionsSheet(
            songName = song.title,
            artistName = song.artist ?: s.downloads.unknownArtist,
            trackInfo = trackSummary,
            isFavorite = isFav,
            isDownloaded = true,
            onDismiss = { optionsTargetSong = null },
            onPlay = {
                val allIdx = state.localAudioItems.indexOfFirst { it.path == song.path }.coerceAtLeast(0)
                model.playAll(state.localAudioItems, allIdx)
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
                        UiEvents.notify(s.library.queuedToPlay)
                    }
                }
            },
            onPlayNext = {
                if (!isVideo) {
                    scope.launch {
                        AppModel.playback.addNextToQueue(mediaId)
                        UiEvents.notify(s.library.playNext)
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
            onShare = {
                if (!song.originalMediaId.isNullOrBlank()) {
                    val share = cp.player.app.ui.component.songShareText(trackSummary)
                    cp.player.app.platform.shareText(share)
                } else {
                    cp.player.app.platform.shareText("${song.title} - ${song.artist ?: s.downloads.unknownArtist}")
                }
            },
            coverUrl = song.coverUri,
            onOpenInFileManager = {
                cp.player.app.ui.util.revealInFileManager(song.path, s.downloads)
            },
            onRemoveFromLibrary = {
                removeTargetSong = song
            },
            onDelete = {
                deleteTargetSong = song
            },
            deleteLabel = s.downloads.deleteLocalFile,
        )
    }

    cp.player.app.ui.component.CpConfirmHost(confirm)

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
            title = s.downloads.removeConfirmTitle,
            message = s.downloads.removeConfirmMessage(song.title),
            confirmLabel = s.downloads.removeFromLibrary,
            destructive = false,
            onConfirm = {
                model.removeLocalItem(song, s)
                removeTargetSong = null
            },
            onDismiss = { removeTargetSong = null },
        )
    }

    deleteTargetSong?.let { song ->
        CpConfirmDialog(
            title = s.downloads.deleteLocalFile,
            message = s.downloads.deleteLocalFileMessage(song.title),
            confirmLabel = s.downloads.delete,
            destructive = true,
            onConfirm = {
                model.deleteLocalFile(song, s)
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
}

/** 分类磁贴的一格。 */
internal data class LocalCategoryItem(
    val title: String,
    val count: Int,
    val icon: ImageVector,
    val tab: Int,
)

/** 六个本地分类始终整行排列，并给大字号预留文字宽度。 */
internal fun localCategoryColumns(width: Dp, fontScale: Float): Int {
    val room = width / fontScale.coerceAtLeast(1f)
    return when {
        room >= 1040.dp -> 6
        room >= 516.dp -> 3
        room >= 272.dp -> 2
        else -> 1
    }
}

@Composable
internal fun LocalCategoryGrid(
    items: List<LocalCategoryItem>,
    onOpenLocal: (Int) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = localCategoryColumns(maxWidth, LocalDensity.current.fontScale)
        val rows = items.chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { rowIndex, row ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    row.forEachIndexed { columnIndex, item ->
                        LocalCategoryTile(
                            item = item,
                            shape = legacySegmentGridShape(
                                rowIndex,
                                rows.size,
                                columnIndex,
                                row.size,
                                smooth = cp.player.app.ui.theme.LocalSmoothCornersEnabled.current,
                            ),
                            onClick = { onOpenLocal(item.tab) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalCategoryTile(
    item: LocalCategoryItem,
    shape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val accents = listOf(
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
    )
    val (accent, onAccent) = accents[item.tab.mod(accents.size)]
    Surface(
        onClick = onClick,
        shape = shape,
        color = cpCardSurface(),
        modifier = modifier.heightIn(min = 96.dp).cpPressScale(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = accent,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            item.icon,
                            contentDescription = null,
                            tint = onAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                CpText(
                    item.count.toString(),
                    style = CpTypography.timecode(MaterialTheme.typography.headlineSmall),
                    fontWeight = FontWeight.Medium,
                    color = if (item.count > 0) scheme.onSurface else scheme.onSurfaceVariant,
                )
            }
            CpText(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
            )
        }
    }
}
