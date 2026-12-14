package cp.player.app.ui.screen

import cp.player.app.ui.component.CpText
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SortByAlpha
import cp.player.app.ui.component.AdaptiveSecondaryActionsFlow
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.SecondaryActionChip
import cp.player.app.ui.component.SecondaryActionItem
import cp.player.app.ui.component.TrackSelectionFloatingBar
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpMotion
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.theme.cpNestedSurface
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.AppModel
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.platform.BackHandler
import cp.player.app.platform.shareText
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightTarget
import cp.player.app.ui.util.formatPublishDate
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AddSongsOptionsSheet
import cp.player.app.ui.component.AppScaffold
import cp.player.app.ui.component.LocalTopBarCollapsed
import cp.player.app.ui.component.isTopBarCollapsed
import cp.player.app.ui.component.readCollapsedFraction
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import cp.player.app.ui.component.CpExpandableText
import cp.player.app.ui.component.CpExpressiveFastScrollbar
import cp.player.app.ui.component.desktopScrollbarGutter
import cp.player.app.ui.component.CpLocatePlayingButton
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.cpScrollViewport
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.rememberCpListDetailPaneScaffoldNavigator
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import cp.player.app.ui.component.PlaylistSortType
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.CpPlaylistHeroSkeleton
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.PlaylistOptionsSheet
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.PlaylistPickerSheet
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.SourceSongsSelectionSheet
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.CpTopBarActionButton
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.playlistContextMenuItems
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.model.PlaylistDetailScreenModel
import cp.player.app.ui.model.PlaylistDetailUiState
import cp.player.app.presentation.playlistdetail.PlaylistDetailContract
import cp.player.app.ui.util.CoverPrefetcher
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import coil3.compose.LocalPlatformContext
import cp.player.core.BackendResult
import cp.player.core.music.CPMediaId
import cp.player.core.music.SongDetailInfo
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.isCloudDrive
import cp.player.core.music.isRemote
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LocalInPlaylistSearchFocusNonce = compositionLocalOf { 0 }

class PlaylistDetailScreen(
    val playlist: PlaylistSummary,
    private val embedded: Boolean = false,
    private val onEmbeddedBack: (() -> Unit)? = null,
) : RoutePage {
    override val key: String = "playlist:${playlist.resourceId}"

    @Composable
    override fun Content() {
        val model = pageModel {
            PlaylistDetailScreenModel().apply { primeFromCache(playlist) }
        }
        PlaylistDetailContent(
            playlist = playlist,
            model = model,
            embedded = embedded,
            onEmbeddedBack = onEmbeddedBack,
        )
    }
}

@Composable
fun PlaylistDetailContent(
    playlist: PlaylistSummary,
    model: PlaylistDetailContract,
    embedded: Boolean = false,
    onEmbeddedBack: (() -> Unit)? = null,
    initialOverrideTracks: List<TrackSummary>? = null,
    autoPlayIndex: Int? = null,
    /** 该歌单是首页生成的本地虚拟歌单（id 为负数），没有服务端实体。 */
    isLocalPlaylist: Boolean = false,
    /** 调用方仍在拉取曲目：以加载态起步，避免先闪一屏"歌单暂无歌曲"。 */
    loadingOverride: Boolean = false,
) {
    val s = cpStrings()
    val navigator = LocalAppNavigator.current
    val state by model.state.collectAsState()
    // 仅订阅当前曲目身份（而不是整份 playback.state），避免播放中每 200ms 位置推送触发整页重组。
    // TrackSummary.id 可能被解析成带命名空间的 mediaId；歌单行保存的是裸 id。
    // 当前队列项才是播放身份真值，取路径尾段用于与歌单裸 id 比较。
    val currentTrackId by remember {
        AppModel.playback.state
            .map { st ->
                st.queue.getOrNull(st.currentIndex)?.mediaId
                    ?.substringAfterLast('/')
                    ?: st.currentTrack?.id?.substringAfterLast('/')
            }
            .distinctUntilChanged()
    }.collectAsState(
        initial = AppModel.playback.state.value.let { st ->
            st.queue.getOrNull(st.currentIndex)?.mediaId?.substringAfterLast('/')
                ?: st.currentTrack?.id?.substringAfterLast('/')
        },
    )
    val scope = rememberCoroutineScope()

    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showSaveDailyDialog by remember { mutableStateOf(false) }
    val isDailyRecommend = playlist.id == -101L || (isLocalPlaylist && playlist.name == "每日推荐")
    var dailyByStyle by remember { mutableStateOf(false) }
    var dailyFeedLoading by remember { mutableStateOf(false) }
    val isCloudDrive = playlist.isCloudDrive
    var optionsTarget by remember { mutableStateOf<TrackSummary?>(null) }
    var showInfoTarget by remember { mutableStateOf<TrackSummary?>(null) }
    var addToPlaylistIds by remember { mutableStateOf<List<String>?>(null) }
    // 添加歌曲来源流程（移植旧项目）：来源选项 → 歌单选择器/队列 → 歌曲多选
    var showAddSongsOptions by remember { mutableStateOf(false) }
    var showImportPicker by remember { mutableStateOf(false) }
    var importSource by remember { mutableStateOf<PlaylistSummary?>(null) }
    var showQueueSelection by remember { mutableStateOf(false) }
    // 非 owner 歌单的收藏态（由 Model 统一拉取与维护）
    val playlistFavorite = state.isFavorite

    // 歌单内即时搜索过滤状态（对标 PixelPlayer）
    var inPlaylistSearchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchFocusNonce by remember { mutableStateOf(0) }
    val searchSurfaceActive = cp.player.app.ui.util.LocalKeyboardSurfaceActive.current
    val searchFocusEntry = remember {
        cp.player.app.ui.util.PageSearchFocusRegistry.Entry(
            surfaceActive = searchSurfaceActive,
            isVisibleAndLaidOut = true,
            onFocusSearch = {
                isSearchActive = true
                searchFocusNonce += 1
                true
            },
        )
    }
    SideEffect { searchFocusEntry.surfaceActive = searchSurfaceActive }
    DisposableEffect(searchFocusEntry) {
        cp.player.app.ui.util.PageSearchFocusRegistry.register(searchFocusEntry)
        onDispose { cp.player.app.ui.util.PageSearchFocusRegistry.unregister(searchFocusEntry) }
    }

    // 破坏性操作（删除歌单 / 取消收藏 / 移除曲目）的二次确认。
    // 本页面有三个入口能触发删除（右键菜单、选项弹层、多选工具条），
    // 用一个挂起态保证它们共用同一份文案、且不会同时弹两个框。
    val confirm = cp.player.app.ui.component.rememberConfirmState()

    // 首页生成的虚拟歌单（每日推荐 / 相似歌曲 / 心动模式）id 为负数，服务端并不存在，
    // 曲目已随导航传入，必须跳过远端加载，否则接口 404 会让详情页只剩空白。
    if (!isLocalPlaylist && !loadingOverride) {
        remember(playlist.resourceId) { model.primeFromCache(playlist) }
    }
    LaunchedEffect(playlist.resourceId, isLocalPlaylist) {
        if (isLocalPlaylist) model.loadLocal(playlist, initialOverrideTracks.orEmpty(), loadingOverride)
        else model.load(playlist, s)
    }

    val platformContext = LocalPlatformContext.current
    LaunchedEffect(playlist.resourceId, state.summary?.coverUrl, playlist.coverUrl) {
        val cover = state.summary?.coverUrl ?: playlist.coverUrl
        CoverPrefetcher.prefetchCover(platformContext, cover, targetPx = 512, writeMemoryCache = true)
    }
    LaunchedEffect(playlist.resourceId, state.tracks) {
        if (state.tracks.isNotEmpty()) {
            CoverPrefetcher.prefetchCovers(
                context = platformContext,
                urls = state.tracks.asSequence().map { it.coverUrl }.asIterable(),
                targetPx = 128,
                limit = 12,
                writeMemoryCache = true,
            )
        }
    }

    // 曲目就绪后从 autoPlayIndex 开始播放（为 null 时只浏览不播放）。
    // 用 rememberSaveable 记录本页面实例是否已消费自动播放，避免从大播放器/其他页面 pop
    // 回来时重组重新触发导致重放。
    var autoPlayConsumed by rememberSaveable(playlist.resourceId) { mutableStateOf(false) }
    LaunchedEffect(autoPlayIndex, state.tracks) {
        val index = autoPlayIndex ?: return@LaunchedEffect
        if (autoPlayConsumed) return@LaunchedEffect
        if (state.tracks.isNotEmpty()) {
            autoPlayConsumed = true
            model.autoPlayAt(index, animateCover = false)
        }
    }

    // 多选模式下返回键退出多选
    BackHandler(enabled = state.selectionMode) { model.exitSelection() }
    // 搜索模式下返回键退出搜索
    BackHandler(enabled = isSearchActive && !state.selectionMode) {
        isSearchActive = false
        inPlaylistSearchQuery = ""
    }

    val displayTracks = remember(state.tracks, state.sortType) { model.displayTracks() }
    val filteredDisplayTracks = remember(displayTracks, inPlaylistSearchQuery) {
        val q = inPlaylistSearchQuery.trim()
        if (q.isEmpty()) displayTracks
        else displayTracks.filter { track ->
            track.name.contains(q, ignoreCase = true) ||
            track.artist.contains(q, ignoreCase = true) ||
            (track.album?.contains(q, ignoreCase = true) == true)
        }
    }

    val totalDurationMs = remember(state.tracks) { state.tracks.sumOf { it.durationMs } }
    val summary = state.summary ?: playlist
    // 虚拟歌单没有"创建者"概念，一律按非本人处理，避免出现删除 / 添加等必然失败的操作
    val isOwner = !isLocalPlaylist && !isCloudDrive && model.isOwner()
    val summaryTrackCount = state.summary?.trackCount ?: playlist.trackCount
    val trackCount = when {
        state.tracks.isEmpty() -> summaryTrackCount
        state.hasMore -> maxOf(state.tracks.size, summaryTrackCount)
        else -> state.tracks.size
    }
    val durationStr = if (state.tracks.isEmpty()) "…" else formatTimeMs(totalDurationMs)

    // "添加"按钮：仅创建者可向歌单导入歌曲；云盘不是歌单，没有"向云盘导入"这个动作。
    val openAddSongs: (() -> Unit)? = if (isCloudDrive) null else {
        {
        if (isOwner) showAddSongsOptions = true
        else UiEvents.notify(s.library.creatorOnlyHint)
        }
    }

    val togglePlaylistFavorite: () -> Unit = {
        if (isDailyRecommend) showSaveDailyDialog = true
        else model.togglePlaylistFavorite(s)
    }

    // 云盘单曲删除（破坏性，走统一确认）。
    val confirmDeleteCloudTrack: (TrackSummary) -> Unit = { track ->
        confirm.request(
            title = s.account.cloudDelete,
            message = s.account.cloudDeleteMessage(track.name),
            confirmLabel = s.account.cloudDelete,
            destructive = true,
            onConfirm = { model.removeTracks(listOf(track.id), s) },
        )
    }

    // 歌单单曲移除（仅 owner 有效，走统一确认）。
    val confirmRemoveTrack: (TrackSummary) -> Unit = { track ->
        confirm.request(
            title = s.library.removeFromPlaylist,
            message = s.library.removeTrackMessage(summary.name, track.name),
            confirmLabel = s.library.removeSelected,
            destructive = false,
            onConfirm = { model.removeTracks(listOf(track.id), s) },
        )
    }

    // 「全部下载」的统一确认入口（菜单 / 选项弹层 / 工具条 / 左栏动作轨共用）。
    val confirmDownloadAll: () -> Unit = {
        confirm.requestDownloadAll(s, summary.name, displayTracks.size) {
            AppModel.downloadTracks(displayTracks)
        }
    }

    // 「删除歌单 / 取消收藏」的统一确认入口
    val confirmDeletePlaylist: () -> Unit = {
        confirm.request(
            title = if (isOwner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
            message = if (isOwner) {
                s.library.deletePlaylistMessage(summary.name)
            } else {
                s.library.unfavoritePlaylistMessage(summary.name)
            },
            confirmLabel = if (isOwner) s.common.confirm else s.library.unfavoritePlaylist,
            destructive = isOwner,
            onConfirm = { model.deleteOrUnsubscribe(s) { navigator.pop() } },
        )
    }

    // 桌面端右键菜单：歌曲行动作集合与 SongOptionsSheet 完全对齐
    val buildSongActions: @Composable (TrackSummary, Int) -> SongMenuActions = { track, index ->
        SongMenuActions(
            onPlay = if (index >= 0) ({ model.playAt(index) }) else null,
            onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
                { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, trackId = track.id), title = "${track.name} - MV")) }
            },
            isFavorite = model.isLiked(track.id),
            onToggleFavorite = { model.toggleLike(track, s) },
            onAddToQueue = {
                scope.launch {
                    AppModel.playback.addToQueue(AppModel.toMediaId(track.id))
                    UiEvents.notify(s.library.queuedToPlay)
                }
            },
            onPlayNext = {
                scope.launch {
                    AppModel.playback.addNextToQueue(AppModel.toMediaId(track.id))
                    UiEvents.notify(s.library.playNext)
                }
            },
            isDownloaded = AppModel.isDownloaded(track.id),
            onDownload = { AppModel.downloadTrack(track) },
            onAddToPlaylist = { addToPlaylistIds = listOf(track.id) },
            onShare = { shareText(songShareText(track)) },
            onShowInfo = { showInfoTarget = track },
            onRemoveFromPlaylist = if (isOwner) {
                { confirmRemoveTrack(track) }
            } else {
                null
            },
            onDelete = if (isCloudDrive) {
                { confirmDeleteCloudTrack(track) }
            } else {
                null
            },
            deleteLabel = if (isCloudDrive) s.account.cloudDelete else null,
        )
    }

    fun loadDailyFeed(byStyle: Boolean) {
        if (dailyFeedLoading) return
        dailyFeedLoading = true
        val providerId = AppModel.activeProviderId()
        val uid = cp.player.app.auth.AccountStore.activeUid(providerId)
        scope.launch {
            try {
                val result = AppModel.musicRepository.refreshDailyRecommendations(byStyle)
                if (providerId != AppModel.activeProviderId() ||
                    uid != cp.player.app.auth.AccountStore.activeUid(providerId)
                ) return@launch
                when (result) {
                    is BackendResult.Success -> {
                        if (result.data.isEmpty()) {
                            UiEvents.notify(s.playlistSheet.noTracksFound)
                        } else {
                            val sort = model.state.value.sortType
                            model.loadLocal(playlist, result.data, force = true)
                            model.setSort(sort)
                            dailyByStyle = byStyle
                        }
                    }
                    is BackendResult.Error -> UiEvents.notify(result.message)
                    is BackendResult.Unsupported -> UiEvents.notify(result.message)
                }
            } finally {
                dailyFeedLoading = false
            }
        }
    }
    val isNeteaseProvider = when (AppModel.activeProviderId()) {
        "netease", "netease-cloudmusic-rs" -> true
        else -> false
    }
    val dailyFeedAction = if (isDailyRecommend && isNeteaseProvider) {
        CpContextMenuItem(
            label = if (dailyByStyle) s.contextMenu.showDailyRecommendations else s.contextMenu.showDailyStyleRecommendations,
            icon = Icons.Filled.SwapHoriz,
            onClick = { loadDailyFeed(!dailyByStyle) },
            enabled = !dailyFeedLoading,
        )
    } else null

    // 桌面端歌单动作菜单：与手机弹层、搜索 / 曲库共用同一份动作定义。
    val playlistMenu: List<CpContextMenuItem>? = when {
        isLocalPlaylist && !isDailyRecommend -> null
        isCloudDrive -> buildList {
            add(CpContextMenuItem(s.common.refresh, Icons.Filled.Refresh, onClick = { model.refresh(s) }))
            add(CpContextMenuItem(s.library.playAll, Icons.Filled.PlayArrow, onClick = { model.playAll() }))
            add(CpContextMenuItem(s.library.addToQueue, Icons.AutoMirrored.Filled.QueueMusic, onClick = { model.queueAll(s) }))
            add(CpContextMenuItem(s.library.downloadAll, Icons.Filled.Download, onClick = confirmDownloadAll))
        }
        isDailyRecommend -> buildList {
            add(
                CpContextMenuItem(
                    if (playlistFavorite) s.contextMenu.alreadyConverted else s.contextMenu.convertToPlaylist,
                    if (playlistFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkAdd,
                    onClick = { showSaveDailyDialog = true },
                )
            )
            dailyFeedAction?.let { add(it) }
            add(CpContextMenuItem(s.common.refresh, Icons.Filled.Refresh, onClick = { loadDailyFeed(dailyByStyle) }, enabled = !dailyFeedLoading))
            add(CpContextMenuItem(s.library.playAll, Icons.Filled.PlayArrow, onClick = { model.playAll() }))
            add(CpContextMenuItem(s.library.addToQueue, Icons.AutoMirrored.Filled.QueueMusic, onClick = { model.queueAll(s) }))
            add(CpContextMenuItem(s.library.downloadAll, Icons.Filled.Download, onClick = confirmDownloadAll))
        }
        else -> playlistContextMenuItems(
            PlaylistMenuActions(
                isOwner = isOwner,
                isFavorite = playlistFavorite,
                onRefresh = { model.refresh(s) },
                onPlay = { model.playAll() },
                onAddToQueue = { model.queueAll(s) },
                onDownload = confirmDownloadAll,
                onShare = {
                    shareText(playlistShareText(playlist.resourceId, summary.name))
                },
                onToggleFavorite = if (!isOwner) togglePlaylistFavorite else null,
                onRename = if (isOwner) {
                    { showRenameDialog = true }
                } else {
                    null
                },
                onDelete = if (isOwner) confirmDeletePlaylist else null,
            )
        )
    }

    // 多选工具条的「从歌单移除」
    val confirmRemoveTracks: (List<String>) -> Unit = { ids ->
        if (ids.isNotEmpty()) {
            confirm.request(
                title = if (isCloudDrive) s.account.cloudDelete else s.library.removeFromPlaylist,
                message = if (isCloudDrive) {
                    s.account.cloudDeleteManyMessage(ids.size)
                } else {
                    s.library.removeSelectedMessage(summary.name, ids.size)
                },
                confirmLabel = if (isCloudDrive) s.account.cloudDelete else s.library.removeSelected,
                destructive = isCloudDrive,
                onConfirm = { model.removeTracks(ids, s) },
            )
        }
    }

    val onSharePlaylist: (() -> Unit)? = if (isLocalPlaylist || isCloudDrive) null else {
        { shareText(playlistShareText(playlist.resourceId, summary.name)) }
    }

    if (!embedded) cp.player.app.ui.util.DesktopRouteTitle(summary.name)

    CompositionLocalProvider(LocalInPlaylistSearchFocusNonce provides searchFocusNonce) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val compactContent: @Composable () -> Unit = {
            NarrowLayout(
                model = model,
                state = state,
                summary = summary,
                displayTracks = displayTracks,
                filteredTracks = filteredDisplayTracks,
                trackCount = trackCount,
                durationStr = durationStr,
                currentTrackId = currentTrackId,
                isOwner = isOwner,
                isCloudDrive = isCloudDrive,
                canDeleteTracks = isOwner || isCloudDrive,
                isFavorite = playlistFavorite,
                onToggleFavorite = if (isDailyRecommend) {
                    { showSaveDailyDialog = true }
                } else if (!isOwner && !isLocalPlaylist && !isCloudDrive) togglePlaylistFavorite else null,
                onShare = onSharePlaylist,
                onDelete = if (isOwner) confirmDeletePlaylist else null,
                searchQuery = inPlaylistSearchQuery,
                onSearchQueryChange = { inPlaylistSearchQuery = it },
                isSearchActive = isSearchActive,
                onToggleSearch = {
                    isSearchActive = !isSearchActive
                    if (!isSearchActive) inPlaylistSearchQuery = ""
                },
                onBack = { if (embedded) onEmbeddedBack?.invoke() else navigator.pop() },
                onSongOptions = { optionsTarget = it },
                onOpenPlaylistSheet = { showPlaylistSheet = true },
                onAddSelectedToPlaylist = { addToPlaylistIds = state.selectedIds.toList() },
                onAddTracks = openAddSongs,
                onDownloadAll = confirmDownloadAll,
                onRemoveSelected = confirmRemoveTracks,
                buildSongActions = buildSongActions,
                maxWidth = maxWidth,
                isDailyRecommend = isDailyRecommend,
                onSaveDailyToPlaylist = { showSaveDailyDialog = true },
            )
        }
        WideLayout(
            model = model,
            state = state,
            summary = summary,
            playlist = playlist,
            displayTracks = displayTracks,
            filteredTracks = filteredDisplayTracks,
            trackCount = trackCount,
            durationStr = durationStr,
            currentTrackId = currentTrackId,
            isOwner = isOwner,
            isCloudDrive = isCloudDrive,
            canDeleteTracks = isOwner || isCloudDrive,
            isFavorite = playlistFavorite,
            onToggleFavorite = if (isDailyRecommend) {
                { showSaveDailyDialog = true }
            } else if (!isOwner && !isLocalPlaylist && !isCloudDrive) togglePlaylistFavorite else null,
            onShare = onSharePlaylist,
            onDelete = if (isOwner) confirmDeletePlaylist else null,
            searchQuery = inPlaylistSearchQuery,
            onSearchQueryChange = { inPlaylistSearchQuery = it },
            isSearchActive = isSearchActive,
            onToggleSearch = {
                isSearchActive = !isSearchActive
                if (!isSearchActive) inPlaylistSearchQuery = ""
            },
            showBackButton = !embedded && !LocalWindowChromeActive.current,
            onBack = { if (embedded) onEmbeddedBack?.invoke() else navigator.pop() },
            onSongOptions = { optionsTarget = it },
            onOpenPlaylistSheet = { showPlaylistSheet = true },
            onAddSelectedToPlaylist = { addToPlaylistIds = state.selectedIds.toList() },
            onAddTracks = openAddSongs,
            onDownloadAll = confirmDownloadAll,
            onRemoveSelected = confirmRemoveTracks,
            playlistMenu = playlistMenu,
            buildSongActions = buildSongActions,
            isDailyRecommend = isDailyRecommend,
            onSaveDailyToPlaylist = { showSaveDailyDialog = true },
            compactContent = compactContent,
        )
        }
    }

    // 歌单选项弹层
    if (showPlaylistSheet) {
        PlaylistOptionsSheet(
            playlistName = summary.name,
            isOwner = isOwner,
            onDismiss = { showPlaylistSheet = false },
            onPlay = { model.playAll() },
            onAddToQueue = { model.queueAll(s) },
            onDownload = confirmDownloadAll,
            onRefresh = when {
                isDailyRecommend && !dailyFeedLoading -> { { loadDailyFeed(dailyByStyle) } }
                isLocalPlaylist -> null
                else -> { { model.refresh(s) } }
            },
            onDelete = if (isOwner) confirmDeletePlaylist else null,
            onShare = onSharePlaylist,
            statusOverride = if (isCloudDrive) s.library.cloudDrive else null,
            onRename = if (isOwner) {
                { showRenameDialog = true }
            } else {
                null
            },
            coverUrl = summary.coverUrl,
            isFavorite = playlistFavorite,
            onToggleFavorite = if (isDailyRecommend || isCloudDrive) {
                null
            } else if (!isOwner && !isLocalPlaylist) {
                togglePlaylistFavorite
            } else {
                null
            },
            currentSort = state.sortType,
            onSortChange = { model.setSort(it) },
            onConvertToPlaylist = if (isDailyRecommend) { { showSaveDailyDialog = true } } else null,
            dailyFeedAction = dailyFeedAction,
        )
    }

    if (showRenameDialog) {
        cp.player.app.ui.component.RenamePlaylistDialog(
            playlistId = summary.resourceId,
            currentName = summary.name,
            onDismiss = { showRenameDialog = false },
            onRenamed = {
                showRenameDialog = false
                model.refresh(s)
            },
        )
    }

    if (showSaveDailyDialog) {
        cp.player.app.ui.component.SaveDailyToPlaylistDialog(
            tracks = displayTracks.ifEmpty { state.tracks },
            isAlreadySaved = playlistFavorite,
            onDismiss = { showSaveDailyDialog = false },
            onSaved = { _ ->
                showSaveDailyDialog = false
                model.markDailyConverted()
            },
        )
    }

    // 触屏更多菜单、桌面菜单和滑动共用歌曲动作。
    optionsTarget?.let { track ->
        SongOptionsSheet(
            track = track,
            actions = buildSongActions(track, displayTracks.indexOf(track)),
            onDismiss = { optionsTarget = null },
        )
    }

    // 多选 / 单曲：加入歌单
    addToPlaylistIds?.let { ids ->
        AddToPlaylistSheet(trackIds = ids, onDismiss = { addToPlaylistIds = null })
    }

    // 添加歌曲：来源选项
    if (showAddSongsOptions) {
        AddSongsOptionsSheet(
            onDismiss = { showAddSongsOptions = false },
            onImportFromPlaylist = {
                showAddSongsOptions = false
                showImportPicker = true
            },
            onAddFromQueue = {
                showAddSongsOptions = false
                showQueueSelection = true
            },
        )
    }

    // 从歌单导入：源歌单选择器
    if (showImportPicker) {
        PlaylistPickerSheet(
            title = s.library.importFromPlaylist,
            excludePlaylistId = playlist.resourceId,
            onDismiss = { showImportPicker = false },
            onSelected = { source ->
                showImportPicker = false
                importSource = source
            },
        )
    }

    // 从歌单导入：源歌曲多选
    importSource?.let { source ->
        SourceSongsSelectionSheet(
            sourceName = source.name,
            fetchSongs = {
                withContext(cp.player.core.util.PlatformDispatchers.IO) {
                    val page = AppModel.musicRepository.getPlaylistTracks(source.id, limit = 300, offset = 0)
                    (page as? BackendResult.Success)?.data?.tracks.orEmpty()
                }
            },
            onDismiss = { importSource = null },
            onAddSelected = { tracks ->
                model.addTracks(tracks, s)
                importSource = null
            },
        )
    }

    // 从播放队列添加
    if (showQueueSelection) {
        val playbackQueue by remember {
            AppModel.playback.state
                .map { it.queue }
                .distinctUntilChanged()
        }.collectAsState(initial = AppModel.playback.state.value.queue)
        val queueTracks = playbackQueue.mapNotNull { item ->
            val rawId = runCatching { CPMediaId.parse(item.mediaId) }
                .getOrNull()
                ?.takeIf { it.providerId != "local" }
                ?.resourceId
                ?: item.mediaId.takeIf { !it.contains("://") && it.isNotBlank() }
            if (rawId == null) return@mapNotNull null
            TrackSummary(
                id = rawId,
                name = item.title,
                artist = item.artist,
                album = item.album,
                coverUrl = item.coverUrl,
                durationMs = item.durationMs,
            )
        }
        SourceSongsSelectionSheet(
            sourceName = s.library.sourceNowPlaying,
            initialSongs = queueTracks,
            onDismiss = { showQueueSelection = false },
            onAddSelected = { tracks ->
                model.addTracks(tracks, s)
                showQueueSelection = false
            },
        )
    }

    // INFO 弹窗
    showInfoTarget?.let { track ->
        var info by remember(track.id) { mutableStateOf<SongDetailInfo?>(null) }
        LaunchedEffect(track.id) {
            info = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                val fallback = SongDetailInfo(
                    songId = track.id,
                    name = track.name,
                    artist = track.artist,
                    album = track.album ?: "",
                    durationMs = track.durationMs,
                )
                (runCatching { AppModel.musicRepository.getSongDetailInfo(track.id, fallback) }.getOrNull()
                        as? BackendResult.Success)?.data
            }
            if (info == null) {
                UiEvents.notify(s.library.loadTrackInfoFailed)
                showInfoTarget = null
            }
        }
        CpAlertDialog(
            onDismissRequest = { showInfoTarget = null },
            title = { CpText(s.library.songDetails, maxLines = 1) },
            text = {
                val current = info
                if (current == null) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        cp.player.app.ui.component.CpLoadingIndicator(Modifier.size(32.dp))
                    }
                } else {
                    CpText(
                        buildString {
                            append(
                                s.library.shareTrack(
                                    name = current.name,
                                    artist = current.artist,
                                    album = current.album.ifBlank { s.player.unknownAlbum },
                                    duration = formatTimeMs(current.durationMs),
                                    extra = buildString {
                                        current.publishTimeMs?.let {
                                            append(
                                                s.library.songShareLine(
                                                    s.library.publishDate,
                                                    formatPublishDate(it),
                                                ),
                                            )
                                        }
                                        current.commentCount?.let {
                                            append(s.library.songShareLine(s.library.commentCount, "$it"))
                                        }
                                        current.mvId?.let { append(s.library.songShareLine("MV ID", "$it")) }
                                        current.maxBitrate?.let {
                                            append(
                                                s.library.songShareLine(
                                                    s.library.maxBitrate,
                                                    "${it / 1000}kbps",
                                                ),
                                            )
                                        }
                                        current.fee?.let { fee ->
                                            append(
                                                s.library.songShareLine(
                                                    s.library.paidType,
                                                    when (fee) {
                                                        0 -> s.library.paidFree
                                                        1 -> "VIP"
                                                        4 -> s.library.paidPurchased
                                                        8 -> s.library.paidLowQualityFree
                                                        else -> s.library.paidUnknown
                                                    },
                                                ),
                                            )
                                        }
                                    },
                                ),
                            )
                            append(s.library.songShareLine("ID", current.songId))
                        },
                        maxLines = Int.MAX_VALUE,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoTarget = null }) { CpText(s.common.dismiss) }
            },
        )
    }

    // 二次确认框
    cp.player.app.ui.component.CpConfirmHost(confirm)
}

// ============ 窄屏布局 ============

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NarrowLayout(
    model: PlaylistDetailContract,
    state: PlaylistDetailUiState,
    summary: PlaylistSummary,
    displayTracks: List<TrackSummary>,
    filteredTracks: List<TrackSummary>,
    trackCount: Int,
    durationStr: String,
    currentTrackId: String?,
    isOwner: Boolean,
    isCloudDrive: Boolean,
    canDeleteTracks: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isSearchActive: Boolean,
    onToggleSearch: () -> Unit,
    onBack: () -> Unit,
    onSongOptions: (TrackSummary) -> Unit,
    onOpenPlaylistSheet: () -> Unit,
    onAddSelectedToPlaylist: () -> Unit,
    onAddTracks: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    onRemoveSelected: (List<String>) -> Unit,
    buildSongActions: @Composable (TrackSummary, Int) -> SongMenuActions,
    isDailyRecommend: Boolean = false,
    onSaveDailyToPlaylist: (() -> Unit)? = null,
    maxWidth: Dp = 360.dp,
) {
    val s = cpStrings()
    val windowChromeActive = LocalWindowChromeActive.current
    // 页面转场可见度：正文在 AnimatedContent 里横移淡出（mobilePage 退场），
    // 顶栏却登记在壳层（ShellTopBarClaim）—— 不接这个进度，退出时正文滑走了
    // 顶栏纹丝不动。读当前条目的 AnimatedVisibilityScope.transition，
    // 按 EnterExitState 把可见度映射成 1f/0f 进度，登记给壳层顶栏一起跟随。
    // ⚠️ 必须在本页组合作用域里读 LocalNavAnimatedVisibilityScope（由
    // CpNavEntriesDisplay / NavDisplay 按条目下发），读不到就回退 1f（静止）。
    // transitionSpec 与正文退场同拍：pageExit 只喂给这条进度，不另起 animateFloatAsState，
    // 否则两条动画曲线错拍、顶栏与正文边沿对不齐。
    val playlistPageVisibility: Float? = if (
        !windowChromeActive && cp.player.app.ui.component.LocalShellTopBarHost.current != null
    ) {
        val navScope = cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope.current
        if (navScope == null) {
            null
        } else {
            val transition = navScope.transition
            // transitionSpec 必须与正文共享同一条曲线：用 pageExit 的
            // EmphasizedAccelerate + 280ms，与 mobilePage(isPop=true) 的退场侧一致。
            // 这里直接读 transition 的目标状态做线性进度，动画时长由
            // AnimatedContent 的 ContentTransform 驱动（transition 本身在播动画），
            // animateFloat 只负责把 Enter/Exit 两态插值成连续进度。
            val visibility = transition.animateFloat(
                transitionSpec = {
                    tween<Float>(
                        durationMillis = cp.player.app.ui.theme.CpMotion.PageExitMs,
                        easing = cp.player.app.ui.theme.CpMotion.EmphasizedAccelerateEasing,
                    )
                },
                label = "playlistPageVisibility",
            ) { state ->
                if (state == EnterExitState.Visible) 1f else 0f
            }
            visibility.value
        }
    } else {
        null
    }
    // 歌单页顶栏不跟随壳层共享的收缩状态：自带一份 TopAppBarState，
    // 进入时从展开态开始，滚动收缩只影响本页的大标题动画。
    val playlistTopBarState = androidx.compose.material3.rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state = playlistTopBarState)
        val collapsedFraction = scrollBehavior.state.readCollapsedFraction()
        val topBarStateCollapsed = scrollBehavior.state.isTopBarCollapsed()
        // 滑动开始时封面与副信息逐步淡出并缩减，滚动超 40% 深度时完全收缩取消封面
        val coverFraction = (1f - collapsedFraction * 2.5f).coerceIn(0f, 1f)
        val hasNavigationIcon = state.selectionMode || !windowChromeActive
        val searchExpandedWidth = minOf(
            maxWidth - (if (hasNavigationIcon) 56.dp else 16.dp) - 20.dp,
            400.dp,
        ).coerceAtLeast(160.dp)
        val searchProgress by animateFloatAsState(
            targetValue = if (isSearchActive) 1f else 0f,
            animationSpec = tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            label = "playlistTopBarSearch",
        )
        val onToggleSelectionMode: () -> Unit = {
            if (state.selectionMode) {
                model.exitSelection()
            } else {
                model.enterSelection()
            }
        }

        // 仅在折叠态（标题移入顶栏且与展开的搜索框同层冲突时）随搜索展开渐隐；
        // 展开态下标题与副信息/描述处于下层独立区域，不因顶栏搜索展开而消失。
        val titleSearchFadeAlpha = if (collapsedFraction > 0.1f) {
            (1f - searchProgress * 2f * ((collapsedFraction - 0.1f) / 0.4f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
        } else {
            1f
        }

        val allSelected = displayTracks.isNotEmpty() && displayTracks.all { it.id in state.selectedIds }
        val miniTail = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)
        val floatingBottomOffset = (if (miniTail > 0.dp) miniTail + 8.dp else 16.dp).coerceAtLeast(0.dp)

        AppScaffold(
            title = {
                if (state.selectionMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(end = 8.dp)
                            .graphicsLayer { alpha = titleSearchFadeAlpha },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        CpAutoSizeText(
                            text = s.library.selectedCount(state.selectedIds.size),
                            style = if (collapsedFraction > 0.4f) {
                                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            } else {
                                MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            },
                            maxLines = 1,
                            minFontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                } else {
                val isTopBarCollapsed = LocalTopBarCollapsed.current || topBarStateCollapsed
                val hideCollapsedMeta = isTopBarCollapsed || (isDailyRecommend && collapsedFraction > 0.01f) || collapsedFraction >= 0.4f
                val effectiveCoverFraction = if (hideCollapsedMeta) 0f else coverFraction
                val useCollapsedTitle = hideCollapsedMeta || collapsedFraction > 0.4f
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(end = 8.dp)
                        .graphicsLayer { alpha = titleSearchFadeAlpha },
                ) {
                    // 封面槽位随封面一起收起，但保持 AsyncImage 常驻组合树，避免折叠展开时反复重建重载。
                    Box(
                        modifier = Modifier
                            .width(if (effectiveCoverFraction > 0.01f) 70.dp * effectiveCoverFraction else 0.dp)
                            .height(if (effectiveCoverFraction > 0.01f) 56.dp else 0.dp)
                            .clipToBounds(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        val hideCover = CoverFlight.isFlyingTo(CoverFlight.TARGET_PLAYLIST_HEADER)
                        Surface(
                            modifier = Modifier
                                .size(56.dp)
                                .graphicsLayer {
                                    alpha = effectiveCoverFraction
                                    scaleX = effectiveCoverFraction
                                    scaleY = effectiveCoverFraction
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                                .coverFlightTarget(CoverFlight.TARGET_PLAYLIST_HEADER, 12.dp),
                            shape = MaterialTheme.shapes.medium,
                            color = cpNestedSurface(),
                            shadowElevation = if (effectiveCoverFraction > 0.01f) (2 * effectiveCoverFraction).dp else 0.dp,
                        ) {
                            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (hideCover) 0f else 1f }) {
                                CpCoverPlaceholder(
                                    modifier = Modifier.fillMaxSize(),
                                    corner = 12.dp,
                                    animated = false,
                                )
                                if (!summary.coverUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = rememberCoverImageRequest(
                                            summary.coverUrl,
                                            targetSizeDp = 56.dp,
                                            placeholderBucketPx = 256,
                                        ),
                                        contentDescription = summary.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CpAutoSizeText(
                            text = summary.name,
                            style = if (useCollapsedTitle) {
                                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            } else {
                                MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            },
                            maxLines = if (useCollapsedTitle) 1 else 2,
                            minFontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (effectiveCoverFraction > 0.1f) {
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.graphicsLayer { alpha = effectiveCoverFraction },
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = cpNestedSurface(),
                                ) {
                                    CpText(
                                        // 与右侧「N 首歌曲」共用 12sp / 16sp 字阶，避免标签基线偏高。
                                        text = when {
                                            isCloudDrive -> s.library.cloudDrive
                                            isOwner -> "我创建的"
                                            isFavorite -> "已收藏"
                                            else -> "公开歌单"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                CpText(
                                    text = s.library.trackCountLabel(trackCount, durationStr),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                }
            },
            navigationIcon = if (state.selectionMode) {
                {
                    CpTopBarActionButton(
                        action = TopBarAction(
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = s.library.exitSelection,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = { model.exitSelection() },
                        ),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            } else {
                null
            },
            onBackPressed = if (state.selectionMode) {
                { model.exitSelection() }
            } else {
                onBack
            },
            scrollBehavior = scrollBehavior,
            pageVisibility = playlistPageVisibility,
            containerColor = if (cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current) {
                androidx.compose.ui.graphics.Color.Transparent
            } else {
                cpPageSurface()
            },
            actions = {
                PlaylistTopBarSearchBar(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    isActive = isSearchActive,
                    onToggleActive = onToggleSearch,
                    resultCount = filteredTracks.size,
                    expandedWidth = searchExpandedWidth,
                    progress = searchProgress,
                    searchContentDescription = s.common.search,
                )

                val buttonsRowWidth = 88.dp * (1f - searchProgress)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .width(buttonsRowWidth)
                        .clipToBounds()
                        .graphicsLayer {
                            alpha = (1f - searchProgress * 1.5f).coerceIn(0f, 1f)
                            scaleX = 1f - searchProgress * 0.08f
                            scaleY = 1f - searchProgress * 0.08f
                        },
                ) {
                    Spacer(Modifier.width(4.dp))
                    CpTopBarActionButton(
                        action = TopBarAction(
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.SelectAll,
                                    contentDescription = if (state.selectionMode) s.library.exitSelection else s.library.selectAll,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = onToggleSelectionMode,
                        ),
                        selected = state.selectionMode,
                        enabled = searchProgress < 0.5f,
                    )
                    Spacer(Modifier.width(4.dp))
                    CpTopBarActionButton(
                        action = TopBarAction(
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = s.library.moreOptions,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = onOpenPlaylistSheet,
                        ),
                        enabled = searchProgress < 0.5f,
                    )
                }
                Spacer(Modifier.width(8.dp))
            },
        ) { _ ->
            Box(Modifier.fillMaxSize()) {
                TrackList(
                    model = model,
                    state = state,
                    allTracks = displayTracks,
                    displayTracks = filteredTracks,
                    currentTrackId = currentTrackId,
                    withHero = !state.selectionMode,
                    layoutKey = "narrow",
                    showInlineSearchBar = false,
                    summary = summary,
                    isOwner = isOwner,
                    isFavorite = isFavorite,
                    onToggleFavorite = onToggleFavorite,
                    onShare = onShare,
                    onDelete = onDelete,
                    searchQuery = searchQuery,
                    onSearchQueryChange = onSearchQueryChange,
                    isSearchActive = isSearchActive,
                    onToggleSearch = onToggleSearch,
                    onSongOptions = onSongOptions,
                    onSortClick = onOpenPlaylistSheet,
                    onAddTracks = onAddTracks,
                    onDownloadAll = onDownloadAll,
                    onEnterSelection = onToggleSelectionMode,
                    onMore = onOpenPlaylistSheet,
                    buildSongActions = buildSongActions,
                    canDeleteTracks = canDeleteTracks,
                    onAddSelectedToPlaylist = onAddSelectedToPlaylist,
                    onRemoveSelected = onRemoveSelected,
                    isDailyRecommend = isDailyRecommend,
                    onSaveDailyToPlaylist = onSaveDailyToPlaylist,
                )

                TrackSelectionFloatingBar(
                    visible = state.selectionMode,
                    allSelected = allSelected,
                    canSelectAll = displayTracks.isNotEmpty(),
                    hasSelection = state.selectedIds.isNotEmpty(),
                    canDeleteTracks = canDeleteTracks,
                    deleteLabel = if (isCloudDrive) s.account.cloudDelete else s.library.removeFromPlaylist,
                    onToggleSelectAll = { model.toggleSelectAll() },
                    onQueueSelected = {
                        model.queueSelected(s)
                        model.exitSelection()
                    },
                    onDownloadSelected = {
                        val selectedTracks = displayTracks.filter { it.id in state.selectedIds }
                        if (selectedTracks.isNotEmpty()) {
                            AppModel.downloadTracks(selectedTracks)
                            model.exitSelection()
                        }
                    },
                    onAddSelectedToPlaylist = onAddSelectedToPlaylist,
                    onRemoveSelected = { onRemoveSelected(state.selectedIds.toList()) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = floatingBottomOffset),
                )
            }
        }
}

// ============ 宽屏布局 ============

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun WideLayout(
    model: PlaylistDetailContract,
    state: PlaylistDetailUiState,
    summary: PlaylistSummary,
    playlist: PlaylistSummary,
    displayTracks: List<TrackSummary>,
    filteredTracks: List<TrackSummary>,
    trackCount: Int,
    durationStr: String,
    currentTrackId: String?,
    isOwner: Boolean,
    isCloudDrive: Boolean,
    canDeleteTracks: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isSearchActive: Boolean,
    onToggleSearch: () -> Unit,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onSongOptions: (TrackSummary) -> Unit,
    onOpenPlaylistSheet: () -> Unit,
    onAddSelectedToPlaylist: () -> Unit,
    onAddTracks: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    onRemoveSelected: (List<String>) -> Unit,
    playlistMenu: List<CpContextMenuItem>?,
    buildSongActions: @Composable (TrackSummary, Int) -> SongMenuActions,
    isDailyRecommend: Boolean = false,
    onSaveDailyToPlaylist: (() -> Unit)? = null,
    compactContent: @Composable () -> Unit,
) {
    val s = cpStrings()
    val windowChromeActive = LocalWindowChromeActive.current
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    val onToggleSelectionMode: () -> Unit = {
        if (state.selectionMode) {
            model.exitSelection()
        } else {
            model.enterSelection()
        }
    }

    val sortMenuItems = listOf(
        CpContextMenuItem(
            s.library.sortDefault, Icons.AutoMirrored.Filled.List,
            onClick = { model.setSort(PlaylistSortType.DEFAULT) },
            isSelected = state.sortType == PlaylistSortType.DEFAULT,
        ),
        CpContextMenuItem(
            s.library.sortByName, Icons.Filled.SortByAlpha,
            onClick = { model.setSort(PlaylistSortType.NAME) },
            isSelected = state.sortType == PlaylistSortType.NAME,
        ),
        CpContextMenuItem(
            s.library.sortByArtist, Icons.Filled.Person,
            onClick = { model.setSort(PlaylistSortType.ARTIST) },
            isSelected = state.sortType == PlaylistSortType.ARTIST,
        ),
    )

    val adaptiveNavigator = rememberCpListDetailPaneScaffoldNavigator<Unit>(
        horizontalPartitionSpacerSize = 0.dp,
    )
    CpAdaptiveListDetailScaffold(
        navigator = adaptiveNavigator,
        listPane = { isDetailVisible ->
            if (!isDetailVisible) {
                compactContent()
            } else {
                val coverSize = 208.dp
                val backItem = cp.player.app.ui.component.rememberBackContextMenuItem()
                val railMenu = playlistMenu?.let { items ->
                    if (backItem == null) items else listOf(backItem) + items
                }
                CpContextMenu(items = railMenu, modifier = Modifier.fillMaxSize()) {
                    ScrollColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        autoHideScrollbar = true,
                    ) {
                        // ⚠️ 这里**不要**再画返回钮：非嵌入态的返回已由壳层顶栏承担
                        //（AppScaffold 的 onBackPressed 登记给 ShellTopBarClaim），
                        // 页内再放一颗就是「两个返回按钮」。桌面窗口 chrome 接管时
                        // showBackButton 为 false，本来就不画；平板双栏详情窗的
                        // 返回归窗口 chrome / 左栏选中态（见 CpRouteScaffold 的 embedded 分支）。
                        if (!showBackButton) {
                            Spacer(Modifier.height(16.dp))
                        }
                        // 1. M3E 宽屏超大封面（桌面端 240dp / 中屏 208dp，extraLarge 28dp 圆角，8dp 阴影）
                        Surface(
                            modifier = Modifier.size(coverSize)
                                .coverFlightTarget(CoverFlight.TARGET_PLAYLIST_HEADER, 28.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = cpNestedSurface(),
                        shadowElevation = 8.dp,
                    ) {
                        val hideCover = CoverFlight.isFlyingTo(CoverFlight.TARGET_PLAYLIST_HEADER)
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (hideCover) 0f else 1f }) {
                            CpCoverPlaceholder(
                                modifier = Modifier.fillMaxSize(),
                                corner = 28.dp,
                                animated = false,
                            )
                            if (!summary.coverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = rememberCoverImageRequest(
                                        summary.coverUrl,
                                        targetSizeDp = coverSize,
                                        placeholderBucketPx = 256,
                                    ),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    CpAutoSizeText(
                        text = summary.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        minFontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    )
                    Spacer(Modifier.height(8.dp))

                    // 2. 元数据药丸行
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!summary.creatorName.isNullOrBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = cpCardSurface(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.Person, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(4.dp))
                                    CpText(
                                        text = summary.creatorName.orEmpty(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = cpCardSurface(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.MusicNote, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(4.dp))
                                CpText(
                                    text = s.library.playlistCountLabel(trackCount, durationStr),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    // 2.5 歌单简介。宽栏本身可滚动 ⇒ 不截断，让用户一次读全
                    // （窄屏为了不把曲目挤出首屏，另限 4 行，见 NarrowPlaylistHero）。
                    CpExpandableText(
                        text = state.description,
                        // 左栏自身可滚动 ⇒ 不折叠，简介一次读全。
                        collapsedMaxLines = Int.MAX_VALUE,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!state.description.isNullOrBlank()) Spacer(Modifier.height(16.dp))

                    // 3. PixelPlayer 标志性非对称双胶囊主播放操作组（撑满左栏，桌面端更大）
                    M3EPlayShufflePillGroup(
                        onPlayAll = { model.playAll() },
                        onShuffle = { model.playShuffle() },
                        hasTracks = displayTracks.isNotEmpty(),
                        isDesktopWide = true,
                    )

                    Spacer(Modifier.height(14.dp))

                    // 4. 次级快捷胶囊动作轨（包含分享、删除、取消收藏等）
                    CpAnchoredMenu(
                        expanded = sortMenuExpanded,
                        onDismiss = { sortMenuExpanded = false },
                        items = sortMenuItems,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        CpAnchoredMenu(
                            expanded = moreMenuExpanded,
                            onDismiss = { moreMenuExpanded = false },
                            items = playlistMenu,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.largeIncreased)
                                    .background(cpNestedSurface())
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                            M3ESecondaryActionsRail(
                                isOwner = isOwner,
                                onAdd = onAddTracks,
                                isFavorite = isFavorite,
                                onToggleFavorite = onToggleFavorite,
                                onShare = onShare,
                                onDelete = onDelete,
                                searchActive = isSearchActive,
                                onToggleSearch = onToggleSearch,
                                currentSort = state.sortType,
                                onSortClick = {
                                    if (windowChromeActive) sortMenuExpanded = true
                                    else onOpenPlaylistSheet()
                                },
                                onDownloadAll = onDownloadAll,
                                selectionMode = state.selectionMode,
                                onEnterSelection = onToggleSelectionMode,
                                onOpenOptions = {
                                    if (windowChromeActive && !playlistMenu.isNullOrEmpty()) moreMenuExpanded = true
                                    else onOpenPlaylistSheet()
                                },
                                isDailyRecommend = isDailyRecommend,
                                onSaveDailyToPlaylist = onSaveDailyToPlaylist,
                                useFlowLayout = true,
                            )
                            }
                        }
                    }
                }
            }
            }
        },
        detailPane = { _ ->
            val allSelected = displayTracks.isNotEmpty() && displayTracks.all { it.id in state.selectedIds }
            val miniTail = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(0.dp)
            val floatingBottomOffset = (navInset + if (miniTail > 0.dp) miniTail + 8.dp else 16.dp).coerceAtLeast(0.dp)
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 0.dp, end = CpSpacing.pageHorizontal, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.selectionMode) {
                            CpTopBarActionButton(
                                action = TopBarAction(
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = s.library.exitSelection,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = { model.exitSelection() },
                                ),
                            )
                            Spacer(Modifier.width(12.dp))
                            CpText(
                                text = s.library.selectedCount(state.selectedIds.size),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Column(modifier = Modifier.weight(1f)) {
                                CpText(
                                    text = "曲目",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                                CpText(
                                    text = s.library.trackCountLabel(trackCount, durationStr),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    TrackList(
                        model = model,
                        state = state,
                        allTracks = displayTracks,
                        displayTracks = filteredTracks,
                        currentTrackId = currentTrackId,
                        withHero = false,
                        layoutKey = "wide",
                        showInlineSearchBar = isSearchActive,
                        summary = summary,
                        isOwner = isOwner,
                        isFavorite = isFavorite,
                        onToggleFavorite = onToggleFavorite,
                        onShare = onShare,
                        onDelete = onDelete,
                        searchQuery = searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        isSearchActive = isSearchActive,
                        onToggleSearch = onToggleSearch,
                        onSongOptions = onSongOptions,
                        onSortClick = onOpenPlaylistSheet,
                        onAddTracks = onAddTracks,
                        onDownloadAll = onDownloadAll,
                        onEnterSelection = onToggleSelectionMode,
                        onMore = onOpenPlaylistSheet,
                        buildSongActions = buildSongActions,
                        canDeleteTracks = canDeleteTracks,
                        onAddSelectedToPlaylist = onAddSelectedToPlaylist,
                        onRemoveSelected = onRemoveSelected,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        topContentPadding = 0.dp,
                    )
                }

                TrackSelectionFloatingBar(
                    visible = state.selectionMode,
                    allSelected = allSelected,
                    canSelectAll = displayTracks.isNotEmpty(),
                    hasSelection = state.selectedIds.isNotEmpty(),
                    canDeleteTracks = canDeleteTracks,
                    deleteLabel = if (isCloudDrive) s.account.cloudDelete else s.library.removeFromPlaylist,
                    onToggleSelectAll = { model.toggleSelectAll() },
                    onQueueSelected = {
                        model.queueSelected(s)
                        model.exitSelection()
                    },
                    onDownloadSelected = {
                        val selectedTracks = displayTracks.filter { it.id in state.selectedIds }
                        if (selectedTracks.isNotEmpty()) {
                            AppModel.downloadTracks(selectedTracks)
                            model.exitSelection()
                        }
                    },
                    onAddSelectedToPlaylist = onAddSelectedToPlaylist,
                    onRemoveSelected = { onRemoveSelected(state.selectedIds.toList()) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = floatingBottomOffset),
                )
            }
        },
    )
}

// ============ 歌曲列表与 M3E Header 组件 ============

@Composable
private fun TrackList(
    model: PlaylistDetailContract,
    state: PlaylistDetailUiState,
    allTracks: List<TrackSummary>,
    displayTracks: List<TrackSummary>,
    currentTrackId: String?,
    withHero: Boolean,
    layoutKey: String = if (withHero) "narrow" else "wide",
    showInlineSearchBar: Boolean = false,
    summary: PlaylistSummary,
    isOwner: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isSearchActive: Boolean,
    onToggleSearch: () -> Unit,
    onSongOptions: (TrackSummary) -> Unit,
    onSortClick: () -> Unit,
    onAddTracks: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    onEnterSelection: () -> Unit,
    onMore: () -> Unit,
    buildSongActions: @Composable (TrackSummary, Int) -> SongMenuActions,
    canDeleteTracks: Boolean = false,
    onAddSelectedToPlaylist: () -> Unit = {},
    onRemoveSelected: (List<String>) -> Unit = {},
    isDailyRecommend: Boolean = false,
    onSaveDailyToPlaylist: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    topContentPadding: Dp = 0.dp,
) {
    val s = cpStrings()
    val trackListHorizontalStart = if (withHero) 20.dp else 0.dp
    when {
        state.loading && allTracks.isEmpty() -> {
            // 曲目还没回来，但「这一页有几首、从哪开始」的结构已经定了：
            // 用行骨架替代居中加载器，数据到位时只是灰块变文字，不会整屏重画。
            ScrollColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = trackListHorizontalStart,
                    end = 20.dp,
                    top = topContentPadding + 8.dp,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                if (withHero) CpPlaylistHeroSkeleton()
                CpSongRowSkeleton(rows = 9)
            }
        }
        state.error != null && allTracks.isEmpty() -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CpText(
                        text = state.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { state.summary?.let { model.load(it, s, force = true) } }) {
                        CpText(s.library.retry)
                    }
                }
            }
        }
        else -> {
            val isDesktop = LocalWindowChromeActive.current
            val doubleClickToPlay by AppModel.desktopPlaylistDoubleClickFlow.collectAsState()
            val trackKeys = remember(displayTracks) { displayTracks.map { it.id } }
            val headerCount = if (withHero || showInlineSearchBar) 1 else 0
            val smartScroll = rememberSmartLazyListState(
                routeKey = "playlist:${summary.resourceId}",
                subKey = "$layoutKey:${state.sortType.name}",
                itemKeys = trackKeys,
                headerCount = headerCount,
                isContentReady = !state.loading || displayTracks.isNotEmpty(),
                queueSourceKey = if (summary.isRemote) "src:${summary.resourceId}" else null,
            )
            val listState = smartScroll.listState
            val listFocusRequester = remember { FocusRequester() }
            val scope = rememberCoroutineScope()
            var listHasFocus by remember { mutableStateOf(false) }
            var focusedTrackId by remember(summary.resourceId) { mutableStateOf<String?>(null) }
            var selectionAnchorId by remember(summary.resourceId) { mutableStateOf<String?>(null) }
            var explicitCheckboxMode by remember(summary.resourceId) { mutableStateOf(false) }
            LaunchedEffect(doubleClickToPlay) {
                if (!doubleClickToPlay) {
                    focusedTrackId = null
                    selectionAnchorId = null
                }
            }
            LaunchedEffect(state.selectionMode) {
                if (!state.selectionMode) {
                    explicitCheckboxMode = false
                } else if (state.selectedIds.isEmpty()) {
                    explicitCheckboxMode = true
                }
            }
            val selectionExtraBottom by animateDpAsState(
                targetValue = if (state.selectionMode) 76.dp else 0.dp,
                animationSpec = CpMotion.spatial(),
                label = "playlistSelectionExtraBottom",
            )
            val safeSelectionExtra = selectionExtraBottom.coerceAtLeast(0.dp)

            // 多选态会把 Hero 整块从列表里摘掉（调用点是 `withHero = !state.selectionMode`）。
            // LazyList 按「首屏项的 key」记住滚动位置：Hero 一走，它记下的首屏项就变成第一首曲目；
            // 退出多选时 Hero 虽然回到 index 0，那首曲目却被顶到 index 1 —— 列表于是锚在它身上，
            // 「全部播放 / 随机播放 / 快捷胶囊」整块留在视口上方，用户看到的就是
            // 「取消多选之后顶部那些按钮消失了」。所以记住非多选态的位置，退出时原样还原。
            //
            // 用 snapshotFlow 而不是 SideEffect：单纯滚动不会触发重组，SideEffect 里记的位置
            // 会一直停在「上一次重组」那一刻，还原出来反而会跳。
            val selectionScrollAnchor = remember(summary.resourceId) { SelectionScrollAnchor() }
            val selectingNow = rememberUpdatedState(state.selectionMode)
            val trackCountNow = rememberUpdatedState(displayTracks.size)
            LaunchedEffect(listState) {
                var wasSelecting = selectingNow.value
                var userScrolledWhileSelecting = false
                snapshotFlow {
                    SelectionScrollTick(
                        selecting = selectingNow.value,
                        index = listState.firstVisibleItemIndex,
                        offset = listState.firstVisibleItemScrollOffset,
                        userScrolling = listState.isScrollInProgress,
                    )
                }.collect { tick ->
                    when {
                        // 多选进行中：列表里根本没有 Hero，这个位置对退出后没有意义，不许覆盖。
                        // 但用户自己滚过（去挑靠后的歌）就别再还原，否则取消时会被拽回原处。
                        tick.selecting -> if (tick.userScrolling) userScrolledWhileSelecting = true
                        // 刚退出多选：还原到进入前的位置（曲目数变了说明删过歌，旧位置已无意义）。
                        wasSelecting -> {
                            if (!userScrolledWhileSelecting) {
                                selectionScrollAnchor.restoreInto(listState, trackCountNow.value)
                            }
                            userScrolledWhileSelecting = false
                        }
                        else -> selectionScrollAnchor.capture(tick.index, tick.offset, trackCountNow.value)
                    }
                    wasSelecting = tick.selecting
                }
            }
            LaunchedEffect(showInlineSearchBar) {
                if (showInlineSearchBar) {
                    listState.animateScrollToItem(0)
                }
            }
            val listKeyModifier = if (isDesktop) {
                Modifier
                    .focusRequester(listFocusRequester)
                    .onFocusChanged { listHasFocus = it.hasFocus }
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || displayTracks.isEmpty()) return@onPreviewKeyEvent false
                        val ctrlOrMeta = event.isCtrlPressed || event.isMetaPressed
                        when {
                            ctrlOrMeta && event.key == Key.A && listHasFocus -> {
                                val allIds = displayTracks.mapTo(LinkedHashSet()) { it.id }
                                model.setSelection(allIds, selectionMode = allIds.isNotEmpty())
                                true
                            }
                            event.key == Key.Escape && (state.selectionMode || focusedTrackId != null) -> {
                                explicitCheckboxMode = false
                                focusedTrackId = null
                                selectionAnchorId = null
                                if (state.selectionMode) model.exitSelection()
                                true
                            }
                            (event.key == Key.DirectionDown || event.key == Key.DirectionUp) && listHasFocus -> {
                                val step = if (event.key == Key.DirectionDown) 1 else -1
                                val currIdx = displayTracks.indexOfFirst { it.id == focusedTrackId }
                                val nextIdx = if (currIdx < 0) {
                                    if (step > 0) 0 else displayTracks.lastIndex
                                } else {
                                    (currIdx + step).coerceIn(0, displayTracks.lastIndex)
                                }
                                val nextTrack = displayTracks[nextIdx]
                                focusedTrackId = nextTrack.id
                                if (event.isShiftPressed) {
                                    val anchor = selectionAnchorId ?: displayTracks.getOrNull(currIdx)?.id ?: nextTrack.id
                                    selectionAnchorId = anchor
                                    val aIdx = displayTracks.indexOfFirst { it.id == anchor }.coerceAtLeast(0)
                                    val rangeIds = displayTracks
                                        .subList(minOf(aIdx, nextIdx), maxOf(aIdx, nextIdx) + 1)
                                        .mapTo(LinkedHashSet()) { it.id }
                                    model.setSelection(rangeIds, selectionMode = rangeIds.isNotEmpty())
                                } else {
                                    selectionAnchorId = nextTrack.id
                                }
                                scope.launch { listState.animateScrollToItem(nextIdx) }
                                true
                            }
                            (event.key == Key.Enter || event.key == Key.NumPadEnter) && listHasFocus -> {
                                val idx = displayTracks.indexOfFirst { it.id == focusedTrackId }
                                if (idx >= 0) {
                                    val track = displayTracks[idx]
                                    val originalIndex = if (searchQuery.isBlank()) idx else allTracks.indexOf(track).takeIf { it >= 0 } ?: idx
                                    model.playAt(originalIndex)
                                    true
                                } else false
                            }
                            (event.key == Key.Delete || event.key == Key.Backspace) && listHasFocus && canDeleteTracks -> {
                                val targets = when {
                                    state.selectedIds.isNotEmpty() -> state.selectedIds.toList()
                                    focusedTrackId != null -> listOf(focusedTrackId!!)
                                    else -> emptyList()
                                }
                                if (targets.isNotEmpty()) {
                                    onRemoveSelected(targets)
                                    true
                                } else false
                            }
                            else -> false
                        }
                    }
            } else {
                Modifier
            }
            val batchContextMenu: List<CpContextMenuItem>? = if (isDesktop && state.selectedIds.size > 1) {
                val selectedCount = state.selectedIds.size
                val selectedTracks = displayTracks.filter { it.id in state.selectedIds }
                buildList {
                    add(
                        CpContextMenuItem(
                            "${s.library.addToQueue} ($selectedCount)",
                            Icons.AutoMirrored.Filled.QueueMusic,
                            onClick = {
                                model.queueSelected(s)
                                model.exitSelection()
                            },
                        ),
                    )
                    add(
                        CpContextMenuItem(
                            "${s.player.addToPlaylist} ($selectedCount)",
                            Icons.AutoMirrored.Filled.PlaylistAdd,
                            onClick = onAddSelectedToPlaylist,
                        ),
                    )
                    add(
                        CpContextMenuItem(
                            "${s.player.download} ($selectedCount)",
                            Icons.Filled.Download,
                            onClick = {
                                if (selectedTracks.isNotEmpty()) {
                                    AppModel.downloadTracks(selectedTracks)
                                    model.exitSelection()
                                }
                            },
                        ),
                    )
                    if (canDeleteTracks) {
                        // 危险区单独成组：下载之后先隔一道，手滑不会直接点到删除。
                        add(CpContextMenuSeparator)
                        add(
                            CpContextMenuItem(
                                "${if (summary.isCloudDrive) s.account.cloudDelete else s.library.removeFromPlaylist} ($selectedCount)",
                                Icons.Filled.Delete,
                                onClick = { onRemoveSelected(state.selectedIds.toList()) },
                                danger = true,
                            ),
                        )
                    }
                    add(CpContextMenuSeparator)
                    add(
                        CpContextMenuItem(
                            s.library.exitSelection,
                            Icons.Filled.Close,
                            onClick = { model.exitSelection() },
                        ),
                    )
                }
            } else null
            val playingTrackIndex = remember(displayTracks, currentTrackId) {
                if (currentTrackId.isNullOrBlank()) -1 else displayTracks.indexOfFirst { it.id == currentTrackId }
            }
            val fastScrollbarEnabled by AppModel.playlistFastScrollbarFlow.collectAsState()
            val showFastScrollbar = fastScrollbarEnabled && displayTracks.size >= 24 && !state.selectionMode
            val fastScrollLabels = remember(displayTracks) {
                displayTracks.map { track -> track.name.trim().take(1).uppercase() }
            }
            val showLocatePlaying by remember(listState, playingTrackIndex, headerCount, state.selectionMode, smartScroll.activePill) {
                derivedStateOf {
                    !state.selectionMode &&
                        smartScroll.activePill == null &&
                        playingTrackIndex >= 0 &&
                        listState.layoutInfo.visibleItemsInfo.none { it.index == playingTrackIndex + headerCount }
                }
            }
            Box(modifier.fillMaxSize()) {
                LazyScrollColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().cpScrollViewport().then(listKeyModifier),
                    contentPadding = PaddingValues(
                        start = trackListHorizontalStart,
                        end = 20.dp,
                        top = topContentPadding + 8.dp,
                        bottom = 96.dp + safeSelectionExtra,
                    ),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                    showScrollbar = !showFastScrollbar,
                    scrollbarBottomPadding = safeSelectionExtra,
                ) {
                // 窄屏 Hero 头部
                if (withHero) {
                    item(key = "__hero_header__") {
                        NarrowPlaylistHero(
                            summary = summary,
                            displayTracks = allTracks,
                            description = state.description,
                            isOwner = isOwner,
                            isFavorite = isFavorite,
                            onToggleFavorite = onToggleFavorite,
                            onShare = onShare,
                            onDelete = onDelete,
                            searchQuery = searchQuery,
                            onSearchQueryChange = onSearchQueryChange,
                            isSearchActive = isSearchActive,
                            onToggleSearch = onToggleSearch,
                            currentSort = state.sortType,
                            onSortClick = onSortClick,
                            onPlayAll = { model.playAll() },
                            onShuffle = { model.playShuffle() },
                            onAdd = onAddTracks,
                            onDownloadAll = onDownloadAll,
                            onEnterSelection = onEnterSelection,
                            onMore = onMore,
                            isDailyRecommend = isDailyRecommend,
                            onSaveDailyToPlaylist = onSaveDailyToPlaylist,
                        )
                    }
                } else if (showInlineSearchBar) {
                    // 宽屏模式下若搜索展开，顶部渲染搜索栏
                    item(key = "__inline_search__") {
                        InPlaylistSearchBar(
                            query = searchQuery,
                            onQueryChange = onSearchQueryChange,
                            onClose = onToggleSearch,
                            resultCount = displayTracks.size,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }

                itemsIndexed(items = displayTracks, key = { _, track -> track.id }) { index, track ->
                    if (index >= displayTracks.size - 5 && state.hasMore && !state.fetchingMore && state.loadMoreError == null) {
                        LaunchedEffect(index) { model.loadMore(s) }
                    }
                    val originalIndex = if (searchQuery.isBlank()) index else allTracks.indexOf(track).takeIf { it >= 0 } ?: index
                    val isRowSelected = track.id in state.selectedIds
                    SongItem(
                        track = track,
                        index = index,
                        total = displayTracks.size,
                        isCurrentlyPlaying = track.id == currentTrackId,
                        selectionMode = state.selectionMode && (!isDesktop || explicitCheckboxMode),
                        isSelected = isRowSelected,
                        isFocused = isDesktop && focusedTrackId == track.id,
                        actions = if (!state.selectionMode || isDesktop) buildSongActions(track, originalIndex) else null,
                        contextMenuOverride = if (isDesktop && isRowSelected && batchContextMenu != null) batchContextMenu else null,
                        onPlayCoverClick = if (isDesktop) {
                            {
                                smartScroll.markOpenedPlayer(track.id)
                                model.playAt(originalIndex)
                            }
                        } else null,
                        onDoubleClick = if (isDesktop && doubleClickToPlay && !explicitCheckboxMode) {
                            {
                                smartScroll.markOpenedPlayer(track.id)
                                model.playAt(originalIndex)
                            }
                        } else null,
                        onModifiedClick = if (isDesktop) {
                            { ctrlOrMeta, shift ->
                                when {
                                    explicitCheckboxMode -> {
                                        runCatching { listFocusRequester.requestFocus() }
                                        model.toggleSelection(track.id)
                                    }
                                    ctrlOrMeta -> {
                                        runCatching { listFocusRequester.requestFocus() }
                                        val nextIds = state.selectedIds.toMutableSet().apply {
                                            if (track.id in this) remove(track.id)
                                            else {
                                                if (isEmpty()) {
                                                    focusedTrackId?.takeIf { it != track.id }?.let { add(it) }
                                                }
                                                add(track.id)
                                            }
                                        }
                                        selectionAnchorId = track.id
                                        focusedTrackId = track.id
                                        model.setSelection(nextIds, selectionMode = nextIds.isNotEmpty())
                                    }
                                    shift -> {
                                        runCatching { listFocusRequester.requestFocus() }
                                        val anchor = selectionAnchorId ?: focusedTrackId ?: state.selectedIds.firstOrNull() ?: track.id
                                        val aIdx = displayTracks.indexOfFirst { it.id == anchor }.takeIf { it >= 0 } ?: index
                                        val rangeIds = displayTracks
                                            .subList(minOf(aIdx, index), maxOf(aIdx, index) + 1)
                                            .mapTo(LinkedHashSet()) { it.id }
                                        focusedTrackId = track.id
                                        model.setSelection(rangeIds, selectionMode = rangeIds.isNotEmpty())
                                    }
                                    doubleClickToPlay -> {
                                        runCatching { listFocusRequester.requestFocus() }
                                        if (state.selectionMode) model.exitSelection()
                                        focusedTrackId = track.id
                                        selectionAnchorId = track.id
                                    }
                                    else -> {
                                        if (state.selectionMode) model.exitSelection()
                                        focusedTrackId = null
                                        selectionAnchorId = null
                                        smartScroll.markOpenedPlayer(track.id)
                                        model.playAt(originalIndex)
                                    }
                                }
                            }
                        } else null,
                        modifier = Modifier
                            .animateItem()
                            .smartScrollHighlight(smartScroll.highlightedItemKey == track.id),
                        onClick = {
                            if (state.selectionMode) model.toggleSelection(track.id)
                            else {
                                smartScroll.markOpenedPlayer(track.id)
                                model.playAt(originalIndex)
                            }
                        },
                        onOptionsClick = if (!state.selectionMode) {
                            { onSongOptions(track) }
                        } else null,
                        onLongClick = if (!state.selectionMode) {
                            {
                                explicitCheckboxMode = true
                                model.enterSelection(track.id)
                            }
                        } else null,
                    )
                }
                if (displayTracks.isEmpty()) {
                    item(key = "__empty__") {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CpText(
                                    if (searchQuery.isNotBlank()) "未在歌单中找到与“$searchQuery”匹配的歌曲"
                                    else if (summary.isCloudDrive) s.account.cloudEmpty
                                    else s.library.playlistEmpty,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (summary.isCloudDrive && searchQuery.isBlank()) {
                                    CpText(
                                        s.account.cloudEmptyNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (searchQuery.isNotBlank()) {
                                    TextButton(onClick = { onSearchQueryChange("") }) {
                                        CpText("清空搜索")
                                    }
                                }
                            }
                        }
                    }
                }
            if (state.fetchingMore) {
                item(key = "__loading_more__") {
                    Box(
                        Modifier.fillMaxWidth().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        cp.player.app.ui.component.CpLoadingIndicator(Modifier.size(32.dp))
                    }
                }
            } else if (state.loadMoreError != null) {
                item(key = "__load_more_error__") {
                    Surface(
                        onClick = {
                            model.clearLoadMoreError()
                            model.loadMore(s)
                        },
                        shape = MaterialTheme.shapes.large,
                        color = cpCardSurface(),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CpText(
                                s.library.loadFailedRetry,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            CpText(
                                state.loadMoreError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            }
            SmartScrollActionPill(
                pill = smartScroll.activePill,
                onAction = smartScroll::triggerPill,
                onDismiss = smartScroll::dismissPill,
                bottomPadding = if (state.selectionMode) 84.dp else 16.dp,
            )
            if (showFastScrollbar) {
                CpExpressiveFastScrollbar(
                    state = listState,
                    labels = fastScrollLabels,
                    headerCount = headerCount,
                    contentDescription = summary.name,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(
                            top = topContentPadding + 16.dp,
                            bottom = 96.dp + safeSelectionExtra,
                            end = if (desktopScrollbarGutter > 0.dp) 6.dp else 4.dp,
                        ),
                )
            }
            if (showLocatePlaying) {
                CpLocatePlayingButton(
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem((playingTrackIndex + headerCount).coerceAtLeast(0))
                        }
                    },
                    contentDescription = if (s.library.playAll == "全部播放") "定位正在播放" else "Locate current track",
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 20.dp),
                )
            }
            }
        }
    }
}



/**
 * 窄屏模式下的 M3E Hero 头部区。
 * 包含沉浸式封面、歌单元数据药丸、双胶囊播放组、横向快捷动作轨以及即时搜索栏。
 */
@Composable
private fun NarrowPlaylistHero(
    summary: PlaylistSummary,
    displayTracks: List<TrackSummary>,
    description: String?,
    isOwner: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isSearchActive: Boolean,
    onToggleSearch: () -> Unit,
    currentSort: PlaylistSortType,
    onSortClick: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onAdd: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    onEnterSelection: () -> Unit,
    onMore: () -> Unit,
    isDailyRecommend: Boolean = false,
    onSaveDailyToPlaylist: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 1. PixelPlayer / M3E 风格 SplitButton 主播放组（全部播放 + 随机播放）
        M3EPlayShufflePillGroup(
            onPlayAll = onPlayAll,
            onShuffle = onShuffle,
            hasTracks = displayTracks.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))

        // 2. 次级快捷动作轨：全平铺展开，无横向滚动条，完整展现所有操作
        M3ESecondaryActionsRail(
            isOwner = isOwner,
            onAdd = onAdd,
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onShare = onShare,
            onDelete = onDelete,
            searchActive = isSearchActive,
            onToggleSearch = onToggleSearch,
            showSearch = false, // 搜索按钮已移至顶栏并支持无缝拉伸
            showSelect = false, // 多选按钮已移至顶栏并参与搜索伸缩动画
            currentSort = currentSort,
            onSortClick = onSortClick,
            onDownloadAll = onDownloadAll,
            selectionMode = false,
            onEnterSelection = onEnterSelection,
            onOpenOptions = onMore,
            isDailyRecommend = isDailyRecommend,
            onSaveDailyToPlaylist = onSaveDailyToPlaylist,
            useFlowLayout = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // 3. 歌单简介：首屏只留 4 行，避免把曲目列表挤到屏幕外；超出时
        // 「查看全部」可展开 —— 简介是唯一无法从别处得到的说明文字。
        CpExpandableText(
            text = description.orEmpty(),
            collapsedMaxLines = 4,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

/**
 * Material 3 Expressive 风格的非对称双胶囊主播放控制组（全部播放 + 随机播放）。
 *
 * 饱满填满左右两侧：
 * - 左侧为 PrimaryContainer 的“全部播放”大胶囊（weight 1f 占满剩余宽度）；
 * - 右侧为 SecondaryContainer 的“随机播放”胶囊；
 * - 桌面端双栏模式下进一步放大尺寸（高度 64dp，图标 28dp/26dp），视觉分量感显著提升。
 */
@Composable
private fun M3EPlayShufflePillGroup(
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    hasTracks: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(),
    isDesktopWide: Boolean = false,
) {
    val height = if (isDesktopWide) 64.dp else 54.dp
    val playIconSize = if (isDesktopWide) 28.dp else 24.dp
    val shuffleIconSize = if (isDesktopWide) 26.dp else 22.dp
    val trailingWidth = if (isDesktopWide) 80.dp else 66.dp

    CpSplitButton(
        onLeadingClick = onPlayAll,
        leadingContent = {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "播放全部",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(playIconSize),
            )
            Spacer(Modifier.width(10.dp))
            CpText(
                text = "全部播放",
                style = if (isDesktopWide) {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                },
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
        onTrailingClick = onShuffle,
        trailingContent = {
            Icon(
                imageVector = Icons.Filled.Shuffle,
                contentDescription = "随机播放",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(shuffleIconSize),
            )
        },
        enabled = hasTracks,
        trailingWidth = trailingWidth,
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    )
}

/**
 * M3E 次级横向快捷操作轨。
 * 包含添加、分享、删除（创建者红底）、取消收藏（非创建者红底）/收藏、搜索、排序、下载全部、多选、更多。
 * 支持在宽屏侧边栏折行平铺（[useFlowLayout] = true）。
 * 移动端若折成两行且第二行多出 1 或 2 个选项时，自适应将“更多”文字去掉变为紧凑图标圆钮并塞入上一行。
 */
@Composable
private fun M3ESecondaryActionsRail(
    isOwner: Boolean,
    onAdd: (() -> Unit)?,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    searchActive: Boolean,
    onToggleSearch: () -> Unit,
    showSearch: Boolean = true,
    showSelect: Boolean = true,
    currentSort: PlaylistSortType,
    onSortClick: () -> Unit,
    onDownloadAll: () -> Unit,
    selectionMode: Boolean,
    onEnterSelection: () -> Unit,
    onOpenOptions: () -> Unit,
    /**
     * 每日推荐这类**虚拟歌单**（id 为负数 / 本地生成的「每日推荐」）：
     * 服务端根本没有这张歌单，所以「收藏」是个假动作 —— 收藏位换成「转歌单」。
     */
    isDailyRecommend: Boolean = false,
    /** 「转歌单」入口。为 null 时不显示（默认值保证老调用点不用改）。 */
    onSaveDailyToPlaylist: (() -> Unit)? = null,
    useFlowLayout: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val items = buildList {
        // 1. 添加歌曲（虚拟每日推荐无添加歌曲操作）
        if (!isDailyRecommend && onAdd != null) {
            add(
                SecondaryActionItem(
                    id = "add",
                    label = "添加",
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    onClick = onAdd,
                )
            )
        }

        // 2. 收藏（仅真实歌单在快捷轨展现收藏；每日推荐一键转歌单统一收纳于「更多」界面中）
        if (!isDailyRecommend && !isOwner && onToggleFavorite != null && !isFavorite) {
            add(
                SecondaryActionItem(
                    id = "favorite",
                    label = "收藏",
                    icon = Icons.Filled.BookmarkAdd,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = onToggleFavorite,
                )
            )
        }

        // 4. 搜索（仅在未提升至顶栏时在快捷轨展现）
        if (showSearch) {
            add(
                SecondaryActionItem(
                    id = "search",
                    label = "搜索",
                    icon = Icons.Filled.Search,
                    containerColor = if (searchActive) MaterialTheme.colorScheme.primaryContainer else cpCardSurface(),
                    contentColor = if (searchActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    onClick = onToggleSearch,
                )
            )
        }

        // 5. 排序
        val sortLabel = when (currentSort) {
            PlaylistSortType.DEFAULT -> "默认"
            PlaylistSortType.NAME -> "按名称"
            PlaylistSortType.ARTIST -> "按歌手"
        }
        add(
            SecondaryActionItem(
                id = "sort",
                label = sortLabel,
                icon = Icons.AutoMirrored.Filled.Sort,
                onClick = onSortClick,
            )
        )

        // 6. 下载全部
        add(
            SecondaryActionItem(
                id = "download",
                label = "下载全部",
                icon = Icons.Filled.Download,
                onClick = onDownloadAll,
            )
        )

        // 7. 多选
        if (showSelect) {
            add(
                SecondaryActionItem(
                    id = "select",
                    label = "多选",
                    icon = Icons.Filled.SelectAll,
                    containerColor = if (selectionMode) MaterialTheme.colorScheme.primaryContainer else cpCardSurface(),
                    contentColor = if (selectionMode) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    onClick = onEnterSelection,
                )
            )
        }
    }

    val moreItem = SecondaryActionItem(
        id = "more",
        label = "更多",
        icon = Icons.Filled.MoreVert,
        onClick = onOpenOptions,
    )

    if (useFlowLayout) {
        AdaptiveSecondaryActionsFlow(
            items = items,
            moreItem = moreItem,
            modifier = modifier,
        )
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                SecondaryActionChip(
                    label = item.label,
                    icon = item.icon,
                    onClick = item.onClick,
                    containerColor = item.containerColor ?: cpCardSurface(),
                    contentColor = item.contentColor ?: MaterialTheme.colorScheme.onSurface,
                )
            }
            SecondaryActionChip(
                label = moreItem.label,
                icon = moreItem.icon,
                onClick = moreItem.onClick,
                containerColor = moreItem.containerColor ?: cpCardSurface(),
                contentColor = moreItem.contentColor ?: MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * 顶栏无缝伸缩搜索栏（对标 Material 3 Expressive 动画）。
 *
 * 未激活时：作为一个普通的 40dp 纯图标圆钮嵌入顶栏右侧动作区，不为展开态预留固定空间（避免截断歌单标题文字）；
 * 点击激活时：随 [progress] 平滑向左扩展成带输入框、清空按钮、结果计数徽标与关闭按钮的完整搜索栏。
 */
@Composable
private fun PlaylistTopBarSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isActive: Boolean,
    onToggleActive: () -> Unit,
    resultCount: Int,
    expandedWidth: Dp,
    progress: Float,
    modifier: Modifier = Modifier,
    searchContentDescription: String = "搜索",
) {
    val width = 40.dp + (expandedWidth - 40.dp) * progress
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    val focusNonce = LocalInPlaylistSearchFocusNonce.current

    LaunchedEffect(isActive, focusNonce) {
        if (isActive) {
            if (width < expandedWidth * 0.95f) {
                kotlinx.coroutines.delay(260)
            }
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    Surface(
        modifier = modifier
            .width(width)
            .height(40.dp)
            .then(if (!isActive) Modifier.cpPressScale(interactionSource) else Modifier),
        shape = CircleShape,
        color = cp.player.app.ui.component.cpTopBarButtonSurface(),
        interactionSource = interactionSource,
        onClick = {
            if (!isActive) onToggleActive()
        },
    ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = if (isActive) null else searchContentDescription,
                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(start = 10.dp + 2.dp * progress)
                        .size(20.dp),
                )

                if (progress > 0.05f) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 38.dp, end = 6.dp)
                            .graphicsLayer { alpha = ((progress - 0.05f) / 0.65f).coerceIn(0f, 1f) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            singleLine = true,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (query.isEmpty()) {
                                        CpText(
                                            text = "搜索歌曲、歌手、专辑...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        if (query.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = cpNestedSurface(),
                            ) {
                                CpText(
                                    text = "$resultCount 首",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { onQueryChange("") },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "清除",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = onToggleActive,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "关闭搜索",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }

/**
 * 歌单内即时搜索过滤胶囊栏。
 */
@Composable
private fun InPlaylistSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    resultCount: Int,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val focusNonce = LocalInPlaylistSearchFocusNonce.current
    LaunchedEffect(focusNonce) {
        runCatching { focusRequester.requestFocus() }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = cpCardSurface(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            androidx.compose.foundation.text.BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                singleLine = true,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            CpText(
                                text = "在歌单中搜索歌曲、歌手、专辑...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Surface(
                    shape = CircleShape,
                    color = cpNestedSurface(),
                ) {
                    CpText(
                        text = "$resultCount 首",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = CircleShape,
                    color = cpNestedSurface(),
                    modifier = Modifier.size(26.dp).clip(CircleShape).clickable { onQueryChange("") },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "清除",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            } else {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "关闭",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/** [SelectionScrollAnchor] 的采样：滚动位置，以及这次变化是不是用户自己在滚。 */
private data class SelectionScrollTick(
    val selecting: Boolean,
    val index: Int,
    val offset: Int,
    val userScrolling: Boolean,
)

/**
 * 「进入多选之前」的列表滚动位置。
 *
 * 只为了修一件事：多选态会把 Hero（封面 / 全部播放 / 快捷胶囊）从列表里摘掉，退出时 Hero 回到
 * index 0，而 LazyList 已经按首屏项的 key 把列表锚在某一首曲目上 —— Hero 于是留在视口上方。
 * 记下进入多选前的位置、退出时还原，Hero 才会跟着回到眼前。
 *
 * 用普通可变字段而不是 `mutableStateOf`：这两个值只在协程里读写，写成快照状态会让每一帧滚动
 * 都额外触发一次重组。
 */
private class SelectionScrollAnchor {
    private var index = 0
    private var offset = 0
    private var trackCount = -1

    fun capture(index: Int, offset: Int, trackCount: Int) {
        this.index = index
        this.offset = offset
        this.trackCount = trackCount
    }

    /**
     * 曲目数变了说明多选里删过歌：只有「原本就停在顶部」还值得回到顶部（Hero 在那儿）；
     * 其余位置指向的已经不是同一批行，硬跳过去只会让用户看到一段无关的列表。
     */
    suspend fun restoreInto(state: LazyListState, trackCount: Int) {
        if (this.trackCount != trackCount && (index != 0 || offset != 0)) return
        runCatching { state.scrollToItem(index, offset) }
    }
}
