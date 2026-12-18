package cp.player.app.ui.screen

import cp.player.app.ui.component.CpText
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import cp.player.app.ui.navigation.pageModel
import androidx.lifecycle.viewModelScope
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.i18n.cpStrings
import cp.player.app.AppModel
import cp.player.app.platform.BackHandler
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AlbumMenuActions
import cp.player.app.ui.component.AlbumOptionsSheet
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpDetailHeroSkeleton
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpSectionHeaderSkeleton
import cp.player.app.ui.component.CpSelectionTopAppBar
import cp.player.app.ui.component.CpSkeletonCaption
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.epochMillisToYear
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.TrackSelectionFloatingBar
import cp.player.app.ui.component.albumContextMenuItems
import cp.player.app.ui.component.albumShareText
import cp.player.app.ui.component.rememberBackContextMenuItem
import cp.player.app.ui.component.songShareText
import cp.player.app.platform.shareText
import cp.player.app.ui.util.UiEvents
import cp.player.core.music.AlbumSummary
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 专辑详情页面：展示专辑元数据、曲目列表与播放控制。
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
            // ⚠️ `pageModel` 是**定义在 `RoutePage` 上的扩展函数**
            // （`javap` 核实：`pageModel(RoutePage, String, Function0, ...)`），
            // 只有在 RoutePage 子类的成员里才有接收者。放到顶层的私有 @Composable 里会
            // 直接报 `Unresolved reference`。所以模型一律在这里建好往下传 ——
            // 与 [PlaylistDetailScreen] 同一套写法。
            model = pageModel { AlbumDetailModel().apply { primeFromCache(resolvedId) } },
            onBack = { navigator.pop() },
        )
    }
}

private typealias AlbumUiState = cp.player.app.presentation.albumdetail.AlbumUiState

/** 专辑详情页的 Voyager 适配层（Thin Adapter）。 */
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
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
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
    val playbackState by AppModel.playback.state.collectAsState()
    val currentTrackId = playbackState.currentTrack?.id
    val likedIds by AppModel.playback.likedIds.collectAsState()
    var optionsTarget by remember { mutableStateOf<TrackSummary?>(null) }
    var addToPlaylistIds by remember { mutableStateOf<List<String>?>(null) }
    // 「歌曲信息」的目标：与其余页面同款，走共享的 SongDetailInfoDialog。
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

    // 取消收藏的二次确认。**可恢复**操作 ⇒ destructive = false（确认键不走 error 色，
    // 见 AGENTS.md §6）。收藏（加法）不需要确认，只有取消才问。
    val confirm = cp.player.app.ui.component.rememberConfirmState()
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
    val filteredTracks = remember(allTracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allTracks
        else allTracks.filter { track ->
            track.name.contains(q, ignoreCase = true) ||
            track.artist.contains(q, ignoreCase = true) ||
            (track.album?.contains(q, ignoreCase = true) == true)
        }
    }
    val mediaIds = filteredTracks.map { AppModel.toMediaId(it.id, provider) }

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
                        )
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
    val narrowHeaderCount = (if (!state.selectionMode) 1 else 0) + 1 + (if (isSearchActive) 1 else 0)
    val detailHeaderCount = 1 + (if (isSearchActive) 1 else 0)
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

    val adaptiveNavigator = rememberListDetailPaneScaffoldNavigator<Unit>()
    val albumHeader: @Composable (wide: Boolean) -> Unit = { wide ->
        AlbumHeader(
            detail = detail!!,
            trackCount = allTracks.size,
            totalDurationMs = allTracks.sumOf { it.durationMs },
            wide = wide,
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
        )
    }
    val albumTrackItems: LazyListScope.() -> Unit = {
        item(key = "album-tracks-header") {
            SectionHeader(
                title = s.album.tracks,
                supportingText = if (allTracks.isEmpty()) {
                    state.error ?: s.album.noPlayableTracks
                } else if (searchQuery.isNotBlank()) {
                    "${filteredTracks.size} / ${allTracks.size}"
                } else {
                    s.album.trackCount(allTracks.size)
                },
                action = {
                    if (allTracks.isNotEmpty() && !state.selectionMode) {
                        androidx.compose.material3.IconButton(onClick = toggleSearch) {
                            androidx.compose.material3.Icon(
                                imageVector = if (isSearchActive) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = s.album.searchAlbum,
                                tint = if (isSearchActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (isSearchActive) {
            item(key = "album-search-bar") {
                val searchFocusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    runCatching { searchFocusRequester.requestFocus() }
                }
                androidx.compose.material3.Surface(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = cpCardSurface(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.weight(1f).focusRequester(searchFocusRequester),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            singleLine = true,
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (searchQuery.isEmpty()) {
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
                        if (searchQuery.isNotEmpty()) {
                            androidx.compose.material3.IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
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
            items(filteredTracks.size, key = { filteredTracks[it].id }) { index ->
                val track = filteredTracks[index]
                SongItem(
                    track = track,
                    index = index,
                    total = filteredTracks.size,
                    isCurrentlyPlaying = track.id == currentTrackId,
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

    val mobileTopBarActions = if (!windowChromeActive && detail != null) {
        if (state.selectionMode) {
            listOf(
                TopBarAction(
                    icon = {
                        Icon(
                            imageVector = if (allSelected) Icons.Filled.Deselect else Icons.Filled.SelectAll,
                            contentDescription = if (allSelected) s.library.deselectAll else s.library.selectAll,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = { model.toggleSelectAll() },
                ),
            )
        } else {
            buildList {
                if (allTracks.isNotEmpty()) {
                    add(
                        TopBarAction(
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = s.common.search,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = toggleSearch,
                        ),
                    )
                    add(
                        TopBarAction(
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.SelectAll,
                                    contentDescription = s.library.multiSelect,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = toggleSelectionMode,
                        ),
                    )
                }
                add(
                    TopBarAction(
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = s.library.moreOptions,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = openMore,
                    ),
                )
            }
        }
    } else {
        emptyList()
    }

    val backItem = rememberBackContextMenuItem()
    val railMenu = albumMenuItems?.let { items ->
        if (backItem == null) items else listOf(backItem) + items
    }

    val albumSubtitle = if (state.selectionMode && !windowChromeActive) {
        null
    } else {
        val artist = detail?.artistName?.takeIf { it.isNotBlank() }
            ?: fallback?.artistName?.takeIf { it.isNotBlank() }
        val year = detail?.publishTimeMs?.let(::epochMillisToYear)?.let(s.album::releasedYear)
        val count = (allTracks.size.takeIf { it > 0 } ?: fallback?.trackCount?.takeIf { it > 0 })
            ?.let(s.album::trackCount)
        listOfNotNull(artist, year, count).joinToString(" · ").takeIf { it.isNotBlank() }
    }

    CpRouteScaffold(
        title = if (state.selectionMode && !windowChromeActive) {
            s.library.selectedCount(state.selectedIds.size)
        } else {
            detail?.name ?: fallback?.name ?: s.album.fallbackTitle
        },
        subtitle = albumSubtitle,
        appBarStyle = if (state.selectionMode && !windowChromeActive) {
            CpAppBarStyle.Small
        } else {
            CpAppBarStyle.MediumFlexible
        },
        isContextual = state.selectionMode && !windowChromeActive,
        onBack = if (state.selectionMode && !windowChromeActive) {
            { model.exitSelection() }
        } else {
            onBack
        },
        topBarActions = mobileTopBarActions,
    ) { pageModifier ->
        CpAdaptiveListDetailScaffold(
            navigator = adaptiveNavigator,
            modifier = pageModifier,
            listPane = { isDetailVisible ->
                when {
                    state.loading && detail == null -> ScrollColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = CpSpacing.pageHorizontal,
                            end = CpSpacing.pageHorizontal,
                            bottom = CpSpacing.formBottomInset,
                        ),
                        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                    ) {
                        CpSkeletonCaption(s.album.loadingNote)
                        CpDetailHeroSkeleton(wide = isDetailVisible)
                        Spacer(Modifier.height(8.dp))
                        CpSectionHeaderSkeleton(titleWidth = 64.dp, subtitleWidth = 150.dp, trailing = true)
                        CpSongRowSkeleton(rows = 8)
                    }
                    detail == null -> ContentState(
                        title = s.album.notOpened,
                        message = state.error?.takeIf { it.isNotBlank() } ?: s.album.loadFailed,
                        error = true,
                        actionLabel = s.album.retry,
                        onAction = { model.load(albumId, fallback) },
                    )
                    isDetailVisible -> CpContextMenu(items = railMenu, modifier = Modifier.fillMaxSize()) {
                        LazyScrollColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                bottom = CpSpacing.formBottomInset,
                            ),
                            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                        ) {
                            item { albumHeader(true) }
                        }
                    }
                    else -> Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            if (windowChromeActive && state.selectionMode) {
                                AlbumSelectionTopHeader(
                                    selectedCount = state.selectedIds.size,
                                    onExitSelection = { model.exitSelection() },
                                )
                            }
                            LazyScrollColumn(
                                state = narrowListState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = CpSpacing.pageHorizontal,
                                    end = CpSpacing.pageHorizontal,
                                    bottom = CpSpacing.formBottomInset + safeSelectionExtra,
                                ),
                                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                                scrollbarBottomPadding = safeSelectionExtra,
                            ) {
                                if (!state.selectionMode) {
                                    item { albumHeader(false) }
                                }
                                albumTrackItems()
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
                            pill = narrowSmartScroll.activePill,
                            onAction = narrowSmartScroll::triggerPill,
                            onDismiss = narrowSmartScroll::dismissPill,
                            bottomPadding = if (state.selectionMode) 84.dp else 16.dp,
                        )
                    }
                }
            },
            detailPane = {
                if (state.loading && detail == null) {
                    ScrollColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = CpSpacing.pageHorizontal,
                            end = CpSpacing.pageHorizontal,
                            bottom = CpSpacing.formBottomInset,
                        ),
                        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                    ) {
                        CpSectionHeaderSkeleton(titleWidth = 64.dp, subtitleWidth = 150.dp, trailing = true)
                        CpSongRowSkeleton(rows = 8)
                    }
                } else if (detail == null) {
                    ContentState(
                        title = s.album.notOpened,
                        message = state.error?.takeIf { it.isNotBlank() } ?: s.album.loadFailed,
                        error = true,
                        actionLabel = s.album.retry,
                        onAction = { model.load(albumId, fallback) },
                    )
                } else {
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            if (state.selectionMode) {
                                AlbumSelectionTopHeader(
                                    selectedCount = state.selectedIds.size,
                                    onExitSelection = { model.exitSelection() },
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
                                content = albumTrackItems,
                            )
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
        cp.player.app.ui.component.SongDetailInfoDialog(
            track = track,
            onDismiss = { showInfoTarget = null },
        )
    }

    // 确认框宿主放在页面组合**末尾**（与其余弹层同级）——见 CpConfirmHost 的约定。
    cp.player.app.ui.component.CpConfirmHost(confirm)
}

@Composable
private fun AlbumSelectionTopHeader(
    selectedCount: Int,
    onExitSelection: () -> Unit,
) {
    CpSelectionTopAppBar(
        selectedCount = selectedCount,
        onExitSelection = onExitSelection,
        windowInsets = WindowInsets(0, 0, 0, 0),
    )
}

// 头部（封面 / 标题 / 元信息 / 说明 / 收藏 / 动作组）在 `AlbumHeaderParts.kt`：
// 拆出去的唯一理由是**可出图** —— 整页要 AppModel + 网络才能起来，而头部是纯数据驱动的。
