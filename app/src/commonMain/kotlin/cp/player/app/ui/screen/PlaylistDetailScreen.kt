package cp.player.app.ui.screen

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import cp.player.app.AppModel
import cp.player.app.auth.AccountStore
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.BackHandler
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.presentation.playlistdetail.PlaylistDetailContract
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope
import cp.player.app.ui.anim.coverFlightTarget
import cp.player.app.ui.component.AddSongsOptionsSheet
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AppScaffold
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpAppBarIcons
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpIconSize
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTopBarActionButton
import cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.PlaylistOptionsSheet
import cp.player.app.ui.component.PlaylistPickerSheet
import cp.player.app.ui.component.RenamePlaylistDialog
import cp.player.app.ui.component.SaveDailyToPlaylistDialog
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.SourceSongsSelectionSheet
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.TrackSelectionFloatingBar
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.cpTopBarButtonSurface
import cp.player.app.ui.component.playlistContextMenuItems
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.model.PlaylistDetailScreenModel
import cp.player.app.ui.model.PlaylistDetailUiState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.util.CoverPrefetcher
import cp.player.app.ui.util.DesktopRouteTitle
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.PageSearchFocusRegistry
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatPublishDate
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.BackendResult
import cp.player.core.music.CPMediaId
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.SongDetailInfo
import cp.player.core.music.TrackSummary
import cp.player.core.music.isCloudDrive
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalInPlaylistSearchFocusNonce = compositionLocalOf { 0 }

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
            onDislike = if (isDailyRecommend) {
                {
                    scope.launch {
                        val pbState = AppModel.playback.state.value
                        val rawTrackId = CPMediaId.toRawResourceId(track.id)
                        val cur = pbState.currentTrack
                        val playedSec = if (
                            cur != null &&
                            CPMediaId.toRawResourceId(cur.id) == rawTrackId
                        ) {
                            (pbState.positionMs / 1000L).toInt().coerceAtLeast(0)
                        } else {
                            null
                        }
                        when (
                            val res = AppModel.musicRepository.dislikeRecommendation(
                                songId = track.id,
                                scene = "daily",
                                playedSeconds = playedSec,
                            )
                        ) {
                            is BackendResult.Success -> {
                                UiEvents.notify(s.player.disliked)
                                val sort = model.state.value.sortType
                                val remaining = model.state.value.tracks.filterNot {
                                    CPMediaId.toRawResourceId(it.id) == rawTrackId
                                }
                                val existingIds = remaining.mapTo(HashSet()) { CPMediaId.toRawResourceId(it.id) }
                                val extras = res.data.filter { CPMediaId.toRawResourceId(it.id) !in existingIds }
                                model.loadLocal(playlist, remaining + extras, force = true)
                                model.setSort(sort)
                                if (
                                    cur != null &&
                                    CPMediaId.toRawResourceId(cur.id) == rawTrackId
                                ) {
                                    AppModel.playback.skipNext()
                                }
                            }
                            else -> UiEvents.notify(s.library.operationFailed)
                        }
                    }
                }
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
                    mvId = track.mvId,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NarrowLayout(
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
    val playlistPageVisibility: Float? = if (
        !windowChromeActive && LocalShellTopBarHost.current != null
    ) {
        val navScope = LocalNavAnimatedVisibilityScope.current
        if (navScope == null) {
            null
        } else {
            val transition = navScope.transition
            val visibility = transition.animateFloat(
                transitionSpec = {
                    tween<Float>(
                        durationMillis = CpMotion.PageExitMs,
                        easing = CpMotion.EmphasizedAccelerateEasing,
                    )
                },
                label = "playlistPageVisibility",
            ) { enterExitState ->
                if (enterExitState == EnterExitState.Visible) 1f else 0f
            }
            visibility.value
        }
    } else {
        null
    }
    val playlistTopBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state = playlistTopBarState)
    val onToggleSelectionMode: () -> Unit = {
        if (state.selectionMode) model.exitSelection() else model.enterSelection()
    }
    val allSelected = displayTracks.isNotEmpty() && displayTracks.all { it.id in state.selectedIds }
    val miniTail = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)
    val floatingBottomOffset = (if (miniTail > 0.dp) miniTail + 8.dp else 16.dp).coerceAtLeast(0.dp)
    val hasNavigationIcon = state.selectionMode || !windowChromeActive
    // 搜索展开时右侧仍保留多选按钮（4dp 间距 + 40dp 按钮），从可用宽度里扣掉，
    // 避免展开后的搜索栏把多选按钮挤出顶栏。
    val retainedSelectWidth = 44.dp
    val searchExpandedWidth = minOf(
        maxWidth - (if (hasNavigationIcon) 56.dp else 16.dp) - retainedSelectWidth - 20.dp,
        400.dp,
    ).coerceAtLeast(160.dp)
    val searchProgress by animateFloatAsState(
        targetValue = if (isSearchActive) 1f else 0f,
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "playlistTopBarSearch",
    )
    val statusLabel = when {
        isCloudDrive -> s.library.cloudDrive
        isOwner -> "我创建的"
        isFavorite -> "已收藏"
        else -> "公开歌单"
    }
    val trackCountLabel = s.library.trackCountLabel(trackCount, durationStr)
    val headerCoverUrl = summary.coverUrl?.takeIf { it.isNotBlank() } ?: displayTracks.firstOrNull()?.coverUrl

    AppScaffold(
        title = {
            if (state.selectionMode) {
                CpText(text = s.library.selectedCount(state.selectedIds.size), maxLines = 1)
            } else {
                CpAutoSizeText(text = summary.name, maxLines = 1, minFontSize = 14.sp)
            }
        },
        appBarStyle = if (state.selectionMode) CpAppBarStyle.Small else CpAppBarStyle.TwoRows,
        isContextual = state.selectionMode,
        twoRowsTitle = if (state.selectionMode) null else { expanded ->
            if (expanded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val hideCover = CoverFlight.isFlyingTo(CoverFlight.TARGET_PLAYLIST_HEADER)
                    Surface(
                        modifier = Modifier
                            .size(56.dp)
                            .coverFlightTarget(CoverFlight.TARGET_PLAYLIST_HEADER, 12.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = cpNestedSurface(),
                        shadowElevation = 2.dp,
                    ) {
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (hideCover) 0f else 1f }) {
                            CpCoverPlaceholder(modifier = Modifier.fillMaxSize(), corner = 12.dp, animated = false)
                            if (!headerCoverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = rememberCoverImageRequest(
                                        headerCoverUrl,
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
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CpAutoSizeText(
                            text = summary.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            minFontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(shape = CircleShape, color = cpNestedSurface()) {
                                CpText(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            CpText(
                                text = trackCountLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                CpAutoSizeText(
                    text = summary.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    minFontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        twoRowsSubtitle = null,
        navigationIcon = if (state.selectionMode) {
            {
                CpHoverReveal(fullText = s.library.exitSelection) {
                    IconButton(
                        onClick = { model.exitSelection() },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            CpAppBarIcons.Close,
                            contentDescription = s.library.exitSelection,
                            modifier = Modifier.size(CpIconSize.list),
                        )
                    }
                }
            }
        } else null,
        onBackPressed = if (state.selectionMode) { { model.exitSelection() } } else onBack,
        scrollBehavior = scrollBehavior,
        pageVisibility = playlistPageVisibility,
        containerColor = if (LocalCustomInterfaceBackgroundActive.current) Color.Transparent else cpPageSurface(),
        actions = {
            // 多选态同样保留搜索入口；搜索激活时搜索栏在两种模式下都可用。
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

            // 搜索展开时只收起「更多」，多选按钮始终保留且可点击。
            val moreSlotWidth = 44.dp * (1f - searchProgress)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .width(retainedSelectWidth + moreSlotWidth)
                    .clipToBounds(),
            ) {
                Spacer(Modifier.width(4.dp))
                CpTopBarActionButton(
                    action = TopBarAction(
                        icon = {
                            Icon(
                                imageVector = CpAppBarIcons.SelectAll,
                                contentDescription = if (state.selectionMode) s.library.exitSelection else s.library.selectAll,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = onToggleSelectionMode,
                    ),
                    selected = state.selectionMode,
                )
                Box(
                    modifier = Modifier
                        .width(moreSlotWidth)
                        .clipToBounds()
                        .graphicsLayer {
                            alpha = (1f - searchProgress * 1.5f).coerceIn(0f, 1f)
                            scaleX = 1f - searchProgress * 0.08f
                            scaleY = 1f - searchProgress * 0.08f
                        },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.requiredWidth(44.dp),
                    ) {
                        Spacer(Modifier.width(4.dp))
                        CpTopBarActionButton(
                            action = TopBarAction(
                                icon = {
                                    Icon(
                                        imageVector = CpAppBarIcons.MoreVert,
                                        contentDescription = s.library.moreOptions,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = onOpenPlaylistSheet,
                            ),
                            enabled = searchProgress < 0.5f,
                        )
                    }
                }
            }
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

// 宽屏布局见 PlaylistDetailLayouts.kt，曲目列表与 Hero/动作控件见 PlaylistDetailTrackList.kt

/**
 * 顶栏无缝伸缩搜索栏（旧版自实现，回退自 M3E AppBarWithSearch）。
 *
 * 未激活时：作为一个普通的 40dp 纯图标圆钮嵌入顶栏右侧动作区，不为展开态预留固定空间；
 * 点击激活时：随 [progress] 平滑向左扩展成带输入框、清空按钮、结果计数徽标与关闭按钮的完整搜索栏。
 */
@Composable
internal fun PlaylistTopBarSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isActive: Boolean,
    onToggleActive: () -> Unit,
    resultCount: Int,
    expandedWidth: Dp,
    progress: Float,
    modifier: Modifier = Modifier,
    searchContentDescription: String = cpStrings().common.search,
    hint: String = cpStrings().library.trackSearchHint,
    countLabel: (Int) -> String = cpStrings().library::trackSearchResultCount,
    clearContentDescription: String = cpStrings().library.trackSearchClear,
    closeContentDescription: String = cpStrings().library.trackSearchClose,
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
        color = cpTopBarButtonSurface().copy(alpha = progress.coerceIn(0f, 1f)),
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
                imageVector = CpAppBarIcons.Search,
                contentDescription = if (isActive) null else searchContentDescription,
                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
                    BasicTextField(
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
                                        text = hint,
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
                                text = countLabel(resultCount),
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
                                contentDescription = clearContentDescription,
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
                            contentDescription = closeContentDescription,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
