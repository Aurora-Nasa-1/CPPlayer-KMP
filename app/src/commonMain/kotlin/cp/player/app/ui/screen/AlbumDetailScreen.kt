package cp.player.app.ui.screen

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.LocalPlatformContext
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.BackHandler
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AlbumCoverThumb
import cp.player.app.ui.component.AlbumMenuActions
import cp.player.app.ui.component.AlbumOptionsSheet
import cp.player.app.ui.component.AppScaffold
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpAppBarIcons
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpIconSize
import cp.player.app.ui.component.CpPlaylistHeroSkeleton
import cp.player.app.ui.component.CpSectionHeaderSkeleton
import cp.player.app.ui.component.CpSelectionTopAppBar
import cp.player.app.ui.component.CpSkeletonCaption
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTopAppBar
import cp.player.app.ui.component.CpTopBarActionButton
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.TrackSelectionFloatingBar
import cp.player.app.ui.component.albumContextMenuItems
import cp.player.app.ui.component.albumShareText
import cp.player.app.ui.component.epochMillisToYear
import cp.player.app.ui.component.rememberBackContextMenuItem
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.rememberCpListDetailPaneScaffoldNavigator
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.util.CoverPrefetcher
import cp.player.app.ui.util.DesktopRouteTitle
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatTimeMs
import cp.player.core.music.AlbumDetail
import cp.player.core.music.AlbumSummary
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 专辑详情页面：展示专辑元数据、曲目列表与播放控制。
 *
 * 桌面展开态与歌单详情（`PlaylistDetailLayouts`）对齐为双栏：
 * 左栏居中大封面 + 标题与元信息药丸 + 双胶囊播放组 + M3E 表现性操作簇；
 * 右栏小顶栏 + 曲目列表。
 * 移动端与歌单详情（`PlaylistDetailScreen.NarrowLayout`）对齐：
 * `TwoRows` 可折叠顶栏（封面 / 标题 / 收藏状态 / 发行信息 + 伸缩搜索栏）+ 紧凑操作区 + 曲目列表。
 */
class AlbumDetailScreen(
    private val albumId: Long,
    private val fallback: AlbumSummary? = null,
) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val resolvedId = fallback?.resourceId?.takeIf { it.isNotBlank() } ?: albumId.toString()
        AlbumDetailContent(
            albumId = resolvedId,
            fallback = fallback,
            // ⚠️ `pageModel` 是定义在 `RoutePage` 上的扩展函数，
            // 只有在 RoutePage 子类的成员里才有接收者。
            model = pageModel { AlbumDetailModel().apply { primeFromCache(resolvedId) } },
            onBack = { navigator.pop() },
        )
    }
}

private typealias AlbumUiState = cp.player.app.presentation.albumdetail.AlbumUiState

/** 专辑详情页的适配层（Thin Adapter）。 */
private class AlbumDetailModel : ViewModel() {
    private val presenter = cp.player.app.presentation.albumdetail.AlbumDetailPresenter(
        scope = viewModelScope,
        notify = UiEvents::notify,
    )

    val state: StateFlow<AlbumUiState> get() = presenter.state

    fun primeFromCache(albumId: String): Boolean = presenter.primeFromCache(albumId)
    fun resolvedProviderId(): String = presenter.resolvedProviderId()
    fun load(albumId: String, fallback: AlbumSummary?, force: Boolean = false) = presenter.load(albumId, fallback, force)
    fun toggleFavorite() = presenter.toggleFavorite()
    fun enterSelection(trackId: String? = null) = presenter.enterSelection(trackId)
    fun toggleSelection(trackId: String) = presenter.toggleSelection(trackId)
    fun toggleSelectAll() = presenter.toggleSelectAll()
    fun exitSelection() = presenter.exitSelection()
}

@Composable
@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class)
private fun AlbumDetailContent(
    albumId: String,
    fallback: AlbumSummary?,
    model: AlbumDetailModel,
    onBack: () -> Unit,
) {
    val s = cpStrings()
    val navigator = LocalAppNavigator.current
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    val provider = model.resolvedProviderId()
    // 仅订阅当前曲目身份（而不是整份 playback.state），避免播放中每 200ms 位置推送触发整页重组。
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
    val likedIds by AppModel.playback.likedIds.collectAsState()
    var optionsTarget by remember { mutableStateOf<TrackSummary?>(null) }
    var addToPlaylistIds by remember { mutableStateOf<List<String>?>(null) }
    var showInfoTarget by remember { mutableStateOf<TrackSummary?>(null) }
    var showAlbumSheet by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    val windowChromeActive = LocalWindowChromeActive.current

    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }

    BackHandler(enabled = state.selectionMode) { model.exitSelection() }
    BackHandler(enabled = isSearchActive && !state.selectionMode) {
        isSearchActive = false
        searchQuery = ""
    }

    // 取消收藏的二次确认。可恢复操作 ⇒ destructive = false。
    val confirm = rememberConfirmState()
    val requestToggleFavorite: () -> Unit = {
        val target = !state.isFavorite
        if (!target) {
            confirm.request(
                title = s.album.unfavoriteAlbumAction,
                message = s.album.unfavoriteAlbumMessage(state.detail?.name ?: fallback?.name ?: ""),
                confirmLabel = s.album.unfavoriteAlbumAction,
                destructive = false,
                onConfirm = { model.toggleFavorite() },
            )
        } else {
            model.toggleFavorite()
        }
    }

    LaunchedEffect(albumId) { model.load(albumId, fallback) }

    val detail = state.detail
    val allTracks = detail?.tracks.orEmpty()
    val totalDurationMs = remember(allTracks) { allTracks.sumOf { it.durationMs } }
    val filteredTracks = remember(allTracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allTracks
        else allTracks.filter { track ->
            track.name.contains(q, ignoreCase = true) ||
                track.artist.contains(q, ignoreCase = true) ||
                (track.album?.contains(q, ignoreCase = true) == true)
        }
    }
    val mediaIds = remember(filteredTracks, provider) {
        filteredTracks.map { AppModel.toMediaId(it.id, provider) }
    }

    val platformContext = LocalPlatformContext.current
    LaunchedEffect(albumId, detail?.coverUrl, fallback?.coverUrl) {
        val cover = detail?.coverUrl ?: fallback?.coverUrl
        CoverPrefetcher.prefetchCover(platformContext, cover, targetPx = 512, writeMemoryCache = true)
    }
    LaunchedEffect(albumId, allTracks) {
        if (allTracks.isNotEmpty()) {
            CoverPrefetcher.prefetchCovers(
                context = platformContext,
                urls = allTracks.asSequence().map { it.coverUrl }.asIterable(),
                targetPx = 128,
                limit = 12,
                writeMemoryCache = true,
            )
        }
    }

    val playAt: (Int) -> Unit = { index ->
        filteredTracks.getOrNull(index)?.let { CoverFlight.play(it.id, it.coverUrl) }
        val clicked = mediaIds.getOrNull(index)
        if (clicked != null) {
            AppModel.playTrackClicked(clicked) {
                AppModel.playback.playQueue(mediaIds, index.coerceAtLeast(0))
            }
        }
    }
    val shufflePlay: () -> Unit = {
        scope.launch {
            AppModel.playback.playQueue(mediaIds.shuffled(), 0)
            UiEvents.notify(s.album.shufflePlay)
        }
    }
    val queueAll: () -> Unit = {
        scope.launch {
            mediaIds.forEach { AppModel.playback.addToQueue(it) }
            UiEvents.notify(s.library.queuedToPlay)
        }
    }
    val toggleSearch: () -> Unit = {
        isSearchActive = !isSearchActive
        if (!isSearchActive) searchQuery = ""
    }
    val toggleSelectionMode: () -> Unit = {
        if (state.selectionMode) model.exitSelection()
        else model.enterSelection()
    }
    val confirmDownloadAll: () -> Unit = {
        val albumName = detail?.name ?: fallback?.name ?: ""
        confirm.requestDownloadAll(s, albumName, allTracks.size) {
            AppModel.downloadTracks(allTracks)
        }
    }
    val validArtistResId = detail?.artistResourceId?.takeIf { it.isNotBlank() && it != "0" }
        ?: detail?.artistId?.takeIf { it > 0L }?.toString()
    val validArtistId = detail?.artistId?.takeIf { it > 0L }
    val albumActions = detail?.let { currentDetail ->
        AlbumMenuActions(
            isFavorite = state.isFavorite,
            onPlay = if (allTracks.isNotEmpty()) {
                { playAt(0) }
            } else {
                null
            },
            onPlayNext = if (allTracks.isNotEmpty()) {
                {
                    scope.launch {
                        allTracks.asReversed().forEach {
                            AppModel.playback.addNextToQueue(AppModel.toMediaId(it.id, provider))
                        }
                        UiEvents.notify(s.contextMenu.albumPlayNext(currentDetail.name))
                    }
                }
            } else {
                null
            },
            onAddToQueue = if (allTracks.isNotEmpty()) queueAll else null,
            onDownload = if (allTracks.isNotEmpty()) confirmDownloadAll else null,
            onOpenArtist = if (validArtistResId != null) {
                {
                    navigator.push(
                        AppRoute.UserProfile(
                            uid = validArtistId ?: 0L,
                            displayName = currentDetail.artistName,
                            resourceId = validArtistResId,
                        ),
                    )
                }
            } else {
                null
            },
            onToggleFavorite = requestToggleFavorite,
            onShare = {
                shareText(albumShareText(currentDetail.resourceId.ifBlank { albumId }, currentDetail.name))
            },
        )
    }
    val albumMenuItems = albumActions?.let { albumContextMenuItems(it) }
    val openMore: () -> Unit = {
        if (windowChromeActive && !albumMenuItems.isNullOrEmpty()) {
            moreMenuExpanded = true
        } else if (albumActions != null) {
            showAlbumSheet = true
        }
    }

    val narrowHeaderCount = (if (!state.selectionMode) 1 else 0) + 1
    val detailHeaderCount = if (isSearchActive) 1 else 0
    val trackKeys = remember(filteredTracks) { filteredTracks.map { it.id } }
    val albumReady = !state.loading && detail != null
    val narrowSmartScroll = rememberSmartLazyListState(
        routeKey = "album:$albumId",
        subKey = "narrow:${if (isSearchActive) "search" else "all"}",
        itemKeys = trackKeys,
        headerCount = narrowHeaderCount,
        isContentReady = albumReady,
    )
    val detailSmartScroll = rememberSmartLazyListState(
        routeKey = "album:$albumId",
        subKey = "detail:${if (isSearchActive) "search" else "all"}",
        itemKeys = trackKeys,
        headerCount = detailHeaderCount,
        isContentReady = albumReady,
    )
    val narrowListState = narrowSmartScroll.listState
    val detailListState = detailSmartScroll.listState
    LaunchedEffect(isSearchActive) {
        if (isSearchActive) {
            runCatching { detailListState.animateScrollToItem(0) }
        }
    }

    val buildSongActions: @Composable (TrackSummary, Int) -> SongMenuActions = { track, index ->
        val trackMediaId = AppModel.toMediaId(track.id, provider)
        SongMenuActions(
            onPlay = { playAt(index) },
            onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
                { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, provider, track.id), title = "${track.name} - MV")) }
            },
            isFavorite = AppModel.isTrackLiked(track.id, likedIds),
            onToggleFavorite = {
                val target = !AppModel.isTrackLiked(track.id, likedIds)
                scope.launch {
                    AppModel.playback.toggleFavoriteFor(trackMediaId)
                    UiEvents.notify(if (target) s.album.liked else s.album.unliked)
                }
            },
            onAddToQueue = {
                scope.launch { AppModel.playback.addToQueue(trackMediaId) }
                UiEvents.notify(s.library.queuedToPlay)
            },
            onPlayNext = {
                scope.launch { AppModel.playback.addNextToQueue(trackMediaId) }
                UiEvents.notify(s.library.playNext)
            },
            isDownloaded = AppModel.isDownloaded(track.id),
            onDownload = { AppModel.downloadTrack(track) },
            onAddToPlaylist = { addToPlaylistIds = listOf(track.id) },
            onShowInfo = { showInfoTarget = track },
            onShare = { shareText(songShareText(track)) },
        )
    }

    val trackListSubtitle = when {
        allTracks.isEmpty() -> state.error ?: s.album.noPlayableTracks
        searchQuery.isNotBlank() -> "${filteredTracks.size} / ${allTracks.size}"
        else -> s.album.albumMeta(allTracks.size, formatTimeMs(totalDurationMs))
    }
    val narrowTrackListSubtitle = when {
        allTracks.isEmpty() -> state.error ?: s.album.noPlayableTracks
        searchQuery.isNotBlank() -> "${filteredTracks.size} / ${allTracks.size}"
        else -> null
    }

    val albumTrackRows: LazyListScope.() -> Unit = {
        if (filteredTracks.isEmpty()) {
            item(key = "album-empty-state") {
                ContentState(
                    title = s.album.emptyTracks,
                    message = if (searchQuery.isNotBlank()) {
                        s.album.noSearchMatch(searchQuery)
                    } else {
                        state.error ?: s.album.emptyTracksNote
                    },
                )
            }
        } else {
            val trackKeys = uniqueLazyKeys(filteredTracks) { it.id }
            items(filteredTracks.size, key = { trackKeys[it] }) { index ->
                val track = filteredTracks[index]
                val trackBareId = track.id.substringAfterLast('/')
                SongItem(
                    track = track,
                    index = index,
                    total = filteredTracks.size,
                    isCurrentlyPlaying = trackBareId == currentTrackId || track.id == currentTrackId,
                    selectionMode = state.selectionMode,
                    isSelected = track.id in state.selectedIds,
                    modifier = Modifier
                        .animateItem()
                        .smartScrollHighlight(
                            narrowSmartScroll.highlightedItemKey == track.id ||
                                detailSmartScroll.highlightedItemKey == track.id,
                        ),
                    onClick = {
                        if (state.selectionMode) model.toggleSelection(track.id)
                        else {
                            narrowSmartScroll.markOpenedPlayer(track.id)
                            detailSmartScroll.markOpenedPlayer(track.id)
                            playAt(index)
                        }
                    },
                    onOptionsClick = if (!state.selectionMode) {
                        { optionsTarget = track }
                    } else null,
                    onLongClick = if (!state.selectionMode) {
                        { model.enterSelection(track.id) }
                    } else null,
                    actions = if (!state.selectionMode) buildSongActions(track, index) else null,
                )
            }
        }
    }

    val allSelected = allTracks.isNotEmpty() && allTracks.all { it.id in state.selectedIds }
    val miniTail = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(0.dp)
    val floatingBottomOffset = (navInset + if (miniTail > 0.dp) miniTail + 8.dp else 16.dp).coerceAtLeast(0.dp)
    val selectionExtraBottom by animateDpAsState(
        targetValue = if (state.selectionMode) 76.dp else 0.dp,
        animationSpec = CpMotion.spatial(),
        label = "albumSelectionExtraBottom",
    )
    val safeSelectionExtra = selectionExtraBottom.coerceAtLeast(0.dp)

    val queueSelectedTracks: () -> Unit = {
        val selectedTracks = allTracks.filter { it.id in state.selectedIds }
        if (selectedTracks.isNotEmpty()) {
            scope.launch {
                selectedTracks.forEach { AppModel.playback.addToQueue(AppModel.toMediaId(it.id, provider)) }
                UiEvents.notify(s.library.queuedToPlay)
            }
            model.exitSelection()
        }
    }
    val downloadSelectedTracks: () -> Unit = {
        val selectedTracks = allTracks.filter { it.id in state.selectedIds }
        if (selectedTracks.isNotEmpty()) {
            AppModel.downloadTracks(selectedTracks)
            model.exitSelection()
        }
    }

    val backItem = rememberBackContextMenuItem()
    val railMenu = albumMenuItems?.let { items ->
        if (backItem == null) items else listOf(backItem) + items
    }

    val albumTitle = detail?.name ?: fallback?.name ?: s.album.fallbackTitle
    val albumMetaSummary = remember(detail, fallback, allTracks.size, totalDurationMs, s) {
        val artist = detail?.artistName?.takeIf { it.isNotBlank() }
            ?: fallback?.artistName?.takeIf { it.isNotBlank() }
        val year = (detail?.publishTimeMs ?: fallback?.publishTimeMs)?.let(::epochMillisToYear)
        val count = if (allTracks.isNotEmpty()) {
            s.album.albumMeta(allTracks.size, formatTimeMs(totalDurationMs))
        } else {
            fallback?.trackCount?.takeIf { it > 0 }?.let(s.album::trackCount)
        }
        listOfNotNull(artist, year, count).joinToString(" · ")
    }

    if (windowChromeActive) {
        DesktopRouteTitle(albumTitle)
    }

    val adaptiveNavigator = rememberCpListDetailPaneScaffoldNavigator<Unit>(
        horizontalPartitionSpacerSize = 0.dp,
    )

    val pageBody: @Composable (Modifier) -> Unit = { rootModifier ->
        CpAdaptiveListDetailScaffold(
            navigator = adaptiveNavigator,
            modifier = rootModifier,
            listPane = { isDetailVisible ->
                if (!isDetailVisible) {
                    AlbumNarrowLayout(
                        albumTitle = albumTitle,
                        albumCoverUrl = detail?.coverUrl ?: fallback?.coverUrl,
                        albumMetaSummary = albumMetaSummary,
                        detail = detail,
                        loading = state.loading,
                        error = state.error,
                        isFavorite = state.isFavorite,
                        favoritePending = state.favoritePending,
                        allTracks = allTracks,
                        filteredTracks = filteredTracks,
                        selectionMode = state.selectionMode,
                        selectedIds = state.selectedIds,
                        allSelected = allSelected,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        isSearchActive = isSearchActive,
                        onToggleSearch = toggleSearch,
                        onToggleSelection = toggleSelectionMode,
                        onToggleSelectAll = { model.toggleSelectAll() },
                        onExitSelection = { model.exitSelection() },
                        onBack = onBack,
                        onRetry = { model.load(albumId, fallback) },
                        onToggleFavorite = requestToggleFavorite,
                        onPlayAll = { playAt(0) },
                        onShuffle = shufflePlay,
                        onAddToQueue = queueAll,
                        onDownloadAll = confirmDownloadAll,
                        onMore = { showAlbumSheet = true },
                        onOpenArtist = albumActions?.onOpenArtist,
                        trackListSubtitle = narrowTrackListSubtitle,
                        listState = narrowListState,
                        smartScrollPill = narrowSmartScroll.activePill,
                        onTriggerPill = narrowSmartScroll::triggerPill,
                        onDismissPill = narrowSmartScroll::dismissPill,
                        safeSelectionExtra = safeSelectionExtra,
                        floatingBottomOffset = floatingBottomOffset,
                        onQueueSelected = queueSelectedTracks,
                        onDownloadSelected = downloadSelectedTracks,
                        onAddSelectedToPlaylist = { addToPlaylistIds = state.selectedIds.toList() },
                        trackRows = albumTrackRows,
                    )
                } else {
                    when {
                        state.loading && detail == null -> ScrollColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CpSkeletonCaption(s.album.loadingNote)
                            AlbumHeroSkeleton(wide = true)
                        }
                        detail == null -> ContentState(
                            title = s.album.notOpened,
                            message = state.error?.takeIf { it.isNotBlank() } ?: s.album.loadFailed,
                            error = true,
                            actionLabel = s.album.retry,
                            onAction = { model.load(albumId, fallback) },
                        )
                        else -> CpContextMenu(items = railMenu, modifier = Modifier.fillMaxSize()) {
                            ScrollColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                autoHideScrollbar = true,
                            ) {
                                AlbumHeader(
                                    detail = detail,
                                    trackCount = allTracks.size,
                                    totalDurationMs = totalDurationMs,
                                    wide = true,
                                    isFavorite = state.isFavorite,
                                    favoritePending = state.favoritePending,
                                    onToggleFavorite = requestToggleFavorite,
                                    onPlayAll = { playAt(0) },
                                    onShuffle = shufflePlay,
                                    onAddToQueue = queueAll,
                                    onDownloadAll = confirmDownloadAll,
                                    searchActive = isSearchActive,
                                    onToggleSearch = toggleSearch,
                                    selectionMode = state.selectionMode,
                                    onToggleSelection = toggleSelectionMode,
                                    onMore = if (albumActions != null) openMore else null,
                                    moreMenuItems = albumMenuItems,
                                    moreMenuExpanded = moreMenuExpanded,
                                    onDismissMoreMenu = { moreMenuExpanded = false },
                                    onOpenArtist = albumActions?.onOpenArtist,
                                )
                            }
                        }
                    }
                }
            },
            detailPane = {
                when {
                    state.loading && detail == null -> Column(Modifier.fillMaxSize()) {
                        CpTopAppBar(
                            title = { CpText(s.album.tracks, maxLines = 1) },
                            style = CpAppBarStyle.Small,
                            windowInsets = WindowInsets(0, 0, 0, 0),
                        )
                        ScrollColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                bottom = CpSpacing.formBottomInset,
                            ),
                            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                        ) {
                            CpSongRowSkeleton(rows = 8)
                        }
                    }
                    detail == null -> ContentState(
                        title = s.album.notOpened,
                        message = state.error?.takeIf { it.isNotBlank() } ?: s.album.loadFailed,
                        error = true,
                        actionLabel = s.album.retry,
                        onAction = { model.load(albumId, fallback) },
                    )
                    else -> Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            if (state.selectionMode) {
                                CpSelectionTopAppBar(
                                    selectedCount = state.selectedIds.size,
                                    onExitSelection = { model.exitSelection() },
                                    windowInsets = WindowInsets(0, 0, 0, 0),
                                )
                            } else {
                                CpTopAppBar(
                                    title = { CpText(s.album.tracks, maxLines = 1) },
                                    subtitle = { CpText(trackListSubtitle, maxLines = 1) },
                                    style = CpAppBarStyle.Small,
                                    windowInsets = WindowInsets(0, 0, 0, 0),
                                )
                            }
                            LazyScrollColumn(
                                state = detailListState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = CpSpacing.pageHorizontal,
                                    end = CpSpacing.pageHorizontal,
                                    bottom = CpSpacing.formBottomInset + safeSelectionExtra,
                                ),
                                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                                scrollbarBottomPadding = safeSelectionExtra,
                            ) {
                                if (isSearchActive) {
                                    item(key = "album-search-bar") {
                                        AlbumInlineSearchBar(
                                            query = searchQuery,
                                            onQueryChange = { searchQuery = it },
                                            resultCount = filteredTracks.size,
                                            onClose = toggleSearch,
                                        )
                                    }
                                }
                                albumTrackRows()
                            }
                        }
                        TrackSelectionFloatingBar(
                            visible = state.selectionMode,
                            allSelected = allSelected,
                            canSelectAll = allTracks.isNotEmpty(),
                            hasSelection = state.selectedIds.isNotEmpty(),
                            onToggleSelectAll = { model.toggleSelectAll() },
                            onQueueSelected = queueSelectedTracks,
                            onDownloadSelected = downloadSelectedTracks,
                            onAddSelectedToPlaylist = { addToPlaylistIds = state.selectedIds.toList() },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = floatingBottomOffset),
                        )
                        SmartScrollActionPill(
                            pill = detailSmartScroll.activePill,
                            onAction = detailSmartScroll::triggerPill,
                            onDismiss = detailSmartScroll::dismissPill,
                            bottomPadding = if (state.selectionMode) 84.dp else 16.dp,
                        )
                    }
                }
            },
        )
    }

    if (windowChromeActive) {
        CpContextMenu(
            items = listOf(
                CpContextMenuItem(
                    label = s.contextMenu.backOneLevel,
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = onBack,
                ),
            ),
            modifier = Modifier.fillMaxSize(),
            passive = true,
        ) {
            pageBody(Modifier.fillMaxSize())
        }
    } else {
        pageBody(Modifier.fillMaxSize())
    }

    if (showAlbumSheet && detail != null && albumActions != null) {
        AlbumOptionsSheet(
            album = AlbumSummary(
                id = detail.id,
                name = detail.name,
                coverUrl = detail.coverUrl,
                artistName = detail.artistName,
                trackCount = allTracks.size,
                publishTimeMs = detail.publishTimeMs,
                artistId = detail.artistId,
                resourceId = detail.resourceId.ifBlank { albumId },
                artistResourceId = detail.artistResourceId,
            ),
            actions = albumActions,
            onDismiss = { showAlbumSheet = false },
        )
    }

    optionsTarget?.let { track ->
        SongOptionsSheet(
            track = track,
            actions = buildSongActions(
                track,
                filteredTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0),
            ),
            onDismiss = { optionsTarget = null },
        )
    }

    addToPlaylistIds?.let { ids ->
        AddToPlaylistSheet(trackIds = ids, onDismiss = { addToPlaylistIds = null })
    }

    showInfoTarget?.let { track ->
        SongDetailInfoDialog(
            track = track,
            onDismiss = { showInfoTarget = null },
        )
    }

    CpConfirmHost(confirm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumNarrowLayout(
    albumTitle: String,
    albumCoverUrl: String?,
    albumMetaSummary: String,
    detail: AlbumDetail?,
    loading: Boolean,
    error: String?,
    isFavorite: Boolean,
    favoritePending: Boolean,
    allTracks: List<TrackSummary>,
    filteredTracks: List<TrackSummary>,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    allSelected: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isSearchActive: Boolean,
    onToggleSearch: () -> Unit,
    onToggleSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onExitSelection: () -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onAddToQueue: () -> Unit,
    onDownloadAll: () -> Unit,
    onMore: () -> Unit,
    onOpenArtist: (() -> Unit)?,
    trackListSubtitle: String?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    smartScrollPill: cp.player.app.ui.component.SmartScrollPill?,
    onTriggerPill: () -> Unit,
    onDismissPill: () -> Unit,
    safeSelectionExtra: androidx.compose.ui.unit.Dp,
    floatingBottomOffset: androidx.compose.ui.unit.Dp,
    onQueueSelected: () -> Unit,
    onDownloadSelected: () -> Unit,
    onAddSelectedToPlaylist: () -> Unit,
    trackRows: LazyListScope.() -> Unit,
) {
    val s = cpStrings()
    val windowChromeActive = LocalWindowChromeActive.current
    val pageVisibility: Float? = if (!windowChromeActive && LocalShellTopBarHost.current != null) {
        val navScope = LocalNavAnimatedVisibilityScope.current
        if (navScope == null) {
            null
        } else {
            val visibility = navScope.transition.animateFloat(
                transitionSpec = {
                    tween<Float>(
                        durationMillis = CpMotion.PageExitMs,
                        easing = CpMotion.EmphasizedAccelerateEasing,
                    )
                },
                label = "albumPageVisibility",
            ) { enterExitState ->
                if (enterExitState == EnterExitState.Visible) 1f else 0f
            }
            visibility.value
        }
    } else {
        null
    }
    val topBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state = topBarState)
    val searchProgress by animateFloatAsState(
        targetValue = if (isSearchActive) 1f else 0f,
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "albumTopBarSearch",
    )
    val statusLabel = if (isFavorite) s.album.favoriteAlbumActive else s.album.fallbackTitle
    val statusContainer = if (isFavorite) MaterialTheme.colorScheme.primaryContainer else cpNestedSurface()
    val statusContent = if (isFavorite) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val hasNavigationIcon = selectionMode || !windowChromeActive
        val retainedSelectWidth = 44.dp
        val searchExpandedWidth = minOf(
            maxWidth - (if (hasNavigationIcon) 56.dp else 16.dp) - retainedSelectWidth - 20.dp,
            400.dp,
        ).coerceAtLeast(160.dp)

        AppScaffold(
            title = {
                if (selectionMode) {
                    CpText(text = s.library.selectedCount(selectedIds.size), maxLines = 1)
                } else {
                    CpAutoSizeText(text = albumTitle, maxLines = 1, minFontSize = 14.sp)
                }
            },
            appBarStyle = if (selectionMode) CpAppBarStyle.Small else CpAppBarStyle.TwoRows,
            isContextual = selectionMode,
            twoRowsTitle = if (selectionMode) null else { expanded ->
                if (expanded) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Surface(
                            modifier = Modifier.size(56.dp),
                            shape = MaterialTheme.shapes.medium,
                            color = cpNestedSurface(),
                            shadowElevation = 2.dp,
                        ) {
                            AlbumCoverThumb(
                                coverUrl = albumCoverUrl,
                                corner = 12.dp,
                                targetSizeDp = 56.dp,
                                placeholderBucketPx = 256,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CpAutoSizeText(
                                text = albumTitle,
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
                                Surface(shape = CircleShape, color = statusContainer) {
                                    CpText(
                                        text = statusLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = statusContent,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                if (albumMetaSummary.isNotBlank()) {
                                    CpText(
                                        text = albumMetaSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    CpAutoSizeText(
                        text = albumTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        minFontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            twoRowsSubtitle = null,
            navigationIcon = if (selectionMode) {
                {
                    CpHoverReveal(fullText = s.library.exitSelection) {
                        IconButton(
                            onClick = onExitSelection,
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
            } else {
                null
            },
            onBackPressed = if (selectionMode) onExitSelection else onBack,
            scrollBehavior = scrollBehavior,
            pageVisibility = pageVisibility,
            containerColor = if (LocalCustomInterfaceBackgroundActive.current) Color.Transparent else cpPageSurface(),
            actions = {
                if (detail != null && allTracks.isNotEmpty()) {
                    if (selectionMode) {
                        CpTopBarActionButton(
                            action = TopBarAction(
                                icon = {
                                    Icon(
                                        imageVector = if (allSelected) Icons.Filled.Deselect else Icons.Filled.SelectAll,
                                        contentDescription = if (allSelected) s.library.deselectAll else s.library.selectAll,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = onToggleSelectAll,
                            ),
                        )
                    } else {
                        PlaylistTopBarSearchBar(
                            query = searchQuery,
                            onQueryChange = onSearchQueryChange,
                            isActive = isSearchActive,
                            onToggleActive = onToggleSearch,
                            resultCount = filteredTracks.size,
                            expandedWidth = searchExpandedWidth,
                            progress = searchProgress,
                            searchContentDescription = s.common.search,
                            hint = s.album.searchAlbum,
                            countLabel = s.album::trackCount,
                            clearContentDescription = s.library.trackSearchClear,
                            closeContentDescription = s.library.trackSearchClose,
                        )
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
                                            contentDescription = s.library.multiSelect,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    onClick = onToggleSelection,
                                ),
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
                                            onClick = onMore,
                                        ),
                                        enabled = searchProgress < 0.5f,
                                    )
                                }
                            }
                        }
                    }
                } else if (detail != null && !selectionMode) {
                    CpTopBarActionButton(
                        action = TopBarAction(
                            icon = {
                                Icon(
                                    imageVector = CpAppBarIcons.MoreVert,
                                    contentDescription = s.library.moreOptions,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = onMore,
                        ),
                    )
                }
            },
        ) { _ ->
            when {
                loading && detail == null -> ScrollColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = CpSpacing.pageHorizontal,
                        end = CpSpacing.pageHorizontal,
                        bottom = CpSpacing.formBottomInset,
                    ),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                ) {
                    CpSkeletonCaption(s.album.loadingNote)
                    CpPlaylistHeroSkeleton()
                    Spacer(Modifier.height(8.dp))
                    CpSectionHeaderSkeleton(titleWidth = 64.dp, subtitleWidth = 150.dp, trailing = false)
                    CpSongRowSkeleton(rows = 8)
                }
                detail == null -> ContentState(
                    title = s.album.notOpened,
                    message = error?.takeIf { it.isNotBlank() } ?: s.album.loadFailed,
                    error = true,
                    actionLabel = s.album.retry,
                    onAction = onRetry,
                )
                else -> Box(Modifier.fillMaxSize()) {
                    LazyScrollColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = CpSpacing.pageHorizontal,
                            end = CpSpacing.pageHorizontal,
                            bottom = CpSpacing.formBottomInset + safeSelectionExtra,
                        ),
                        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                        scrollbarBottomPadding = safeSelectionExtra,
                    ) {
                        if (!selectionMode) {
                            item(key = "album-compact-hero") {
                                AlbumCompactHero(
                                    detail = detail,
                                    trackCount = allTracks.size,
                                    isFavorite = isFavorite,
                                    favoritePending = favoritePending,
                                    onToggleFavorite = onToggleFavorite,
                                    onPlayAll = onPlayAll,
                                    onShuffle = onShuffle,
                                    onAddToQueue = onAddToQueue,
                                    onDownloadAll = onDownloadAll,
                                    onMore = onMore,
                                    onOpenArtist = onOpenArtist,
                                )
                            }
                        }
                        item(key = "album-tracks-header") {
                            SectionHeader(
                                title = s.album.tracks,
                                supportingText = trackListSubtitle,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        trackRows()
                    }
                    TrackSelectionFloatingBar(
                        visible = selectionMode,
                        allSelected = allSelected,
                        canSelectAll = allTracks.isNotEmpty(),
                        hasSelection = selectedIds.isNotEmpty(),
                        onToggleSelectAll = onToggleSelectAll,
                        onQueueSelected = onQueueSelected,
                        onDownloadSelected = onDownloadSelected,
                        onAddSelectedToPlaylist = onAddSelectedToPlaylist,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = floatingBottomOffset),
                    )
                    SmartScrollActionPill(
                        pill = smartScrollPill,
                        onAction = onTriggerPill,
                        onDismiss = onDismissPill,
                        bottomPadding = if (selectionMode) 84.dp else 16.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumInlineSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    resultCount: Int,
    onClose: () -> Unit,
) {
    val s = cpStrings()
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { searchFocusRequester.requestFocus() }
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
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
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchFocusRequester),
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
                                text = s.album.searchAlbum,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Surface(shape = CircleShape, color = cpNestedSurface()) {
                    CpText(
                        text = s.album.trackCount(resultCount),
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
                        contentDescription = s.library.trackSearchClear,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = s.library.trackSearchClose,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
