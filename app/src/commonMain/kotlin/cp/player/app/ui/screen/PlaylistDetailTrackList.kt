package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.playlistdetail.PlaylistDetailContract
import cp.player.app.ui.component.AdaptiveSecondaryActionsFlow
import cp.player.app.ui.component.CpAppBarIcons
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import cp.player.app.ui.component.CpExpandableText
import cp.player.app.ui.component.CpExpressiveFastScrollbar
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpLocatePlayingButton
import cp.player.app.ui.component.CpPlaylistHeroSkeleton
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistSortType
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SecondaryActionItem
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.cpScrollViewport
import cp.player.app.ui.component.desktopScrollbarGutter
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.model.PlaylistDetailUiState
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.isCloudDrive
import cp.player.core.music.isRemote
import kotlinx.coroutines.launch

// ============ 歌曲列表与 M3E Header 组件 ============

@Composable
internal fun TrackList(
    model: PlaylistDetailContract,
    state: PlaylistDetailUiState,
    allTracks: List<TrackSummary>,
    displayTracks: List<TrackSummary>,
    currentTrackId: String?,
    wide: Boolean,
    summary: PlaylistSummary,
    onFavorite: (() -> Unit)?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isSearchActive: Boolean,
    onToggleSearch: () -> Unit,
    onSongOptions: (TrackSummary) -> Unit,
    onAddTracks: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    onMore: () -> Unit,
    buildSongActions: @Composable (TrackSummary, Int) -> SongMenuActions,
    canDeleteTracks: Boolean,
    onAddSelectedToPlaylist: () -> Unit,
    onRemoveSelected: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val withHero = !wide && !state.selectionMode
    val showInlineSearchBar = wide && isSearchActive
    val layoutKey = if (wide) "wide" else "narrow"
    // 宽屏双栏右栏已包进抽屉台面，左右统一留 20dp 呼吸边距；窄屏同样保留页面水平边距。
    val trackListHorizontalStart = CpSpacing.pageHorizontal
    val drawerFirstItemTop = if (wide) 8.dp else if (withHero) 20.dp else 24.dp
    when {
        state.loading && allTracks.isEmpty() -> {
            // 曲目还没回来，但「这一页有几首、从哪开始」的结构已经定了：
            // 用行骨架替代居中加载器，数据到位时只是灰块变文字，不会整屏重画。
            ScrollColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = if (wide) 8.dp else 0.dp, bottom = 0.dp),
            ) {
                if (withHero) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = trackListHorizontalStart,
                                end = 20.dp,
                                top = 14.dp,
                                bottom = 16.dp,
                            ),
                    ) {
                        CpPlaylistHeroSkeleton()
                    }
                }
                val skeletonContent: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = trackListHorizontalStart,
                                end = 20.dp,
                                top = if (wide) 8.dp else 20.dp,
                                bottom = 96.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                    ) {
                        CpSongRowSkeleton(rows = 9)
                    }
                }
                if (wide) {
                    skeletonContent()
                } else {
                    TrackListDrawerSurface(
                        modifier = Modifier.fillMaxWidth(),
                        drawSideStrokes = false,
                    ) {
                        skeletonContent()
                    }
                }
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
                    val retryable = state.summary?.let { it.isRemote || it.isCloudDrive } == true
                    if (retryable) {
                        TextButton(onClick = { state.summary?.let { model.load(it, s, force = true) } }) {
                            CpText(s.library.retry)
                        }
                    }
                }
            }
        }
        else -> {
            val isDesktop = LocalWindowChromeActive.current
            val doubleClickToPlay by AppModel.desktopPlaylistDoubleClickFlow.collectAsState()
            val trackKeys = remember(displayTracks) { uniqueLazyKeys(displayTracks) { it.id } }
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

            // 多选态会把 Hero 整块从列表里摘掉。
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
                                val targets = state.selectedIds.toList().ifEmpty { listOfNotNull(focusedTrackId) }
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
            val drawerModifier = if (!wide) {
                Modifier.trackListDrawerBackdrop(
                    listState = listState,
                    heroKey = if (withHero) "__hero_header__" else null,
                    topGap = 6.dp,
                )
            } else {
                Modifier
            }
            Box(modifier.fillMaxSize()) {
                LazyScrollColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .cpScrollViewport()
                        .then(drawerModifier)
                        .then(listKeyModifier),
                    contentPadding = PaddingValues(
                        start = trackListHorizontalStart,
                        end = 20.dp,
                        // 窄屏置 0 交由首项内部控制，使 drawBehind 与 visibleItemsInfo.offset 对齐。
                        top = if (wide) 8.dp else 0.dp,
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
                                hasTracks = allTracks.isNotEmpty(),
                                description = state.description,
                                onFavorite = onFavorite,
                                currentSort = state.sortType,
                                onPlayAll = { model.playAll() },
                                onShuffle = { model.playShuffle() },
                                onAdd = onAddTracks,
                                onDownloadAll = onDownloadAll,
                                onMore = onMore,
                            )
                        }
                    } else if (showInlineSearchBar) {
                        // 宽屏模式下若搜索展开，顶部渲染搜索栏
                        item(key = "__inline_search__") {
                            TrackListInlineSearchBar(
                                query = searchQuery,
                                onQueryChange = onSearchQueryChange,
                                onClose = onToggleSearch,
                                resultCount = displayTracks.size,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                    }

                    itemsIndexed(items = displayTracks, key = { index, _ -> trackKeys[index] }) { index, track ->
                        if (index >= displayTracks.size - 5 && state.hasMore && !state.fetchingMore && state.loadMoreError == null) {
                            LaunchedEffect(index) { model.loadMore(s) }
                        }
                        val originalIndex = if (searchQuery.isBlank()) index else allTracks.indexOf(track).takeIf { it >= 0 } ?: index
                        val isRowSelected = track.id in state.selectedIds
                        val firstTrackTop = if (index == 0 && !wide && !showInlineSearchBar) drawerFirstItemTop else 0.dp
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
                                    if (explicitCheckboxMode || ctrlOrMeta || shift || doubleClickToPlay) {
                                        listFocusRequester.requestFocus()
                                    }
                                    when {
                                        explicitCheckboxMode -> model.toggleSelection(track.id)
                                        ctrlOrMeta -> {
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
                                            val anchor = selectionAnchorId ?: focusedTrackId ?: state.selectedIds.firstOrNull() ?: track.id
                                            val aIdx = displayTracks.indexOfFirst { it.id == anchor }.takeIf { it >= 0 } ?: index
                                            val rangeIds = displayTracks
                                                .subList(minOf(aIdx, index), maxOf(aIdx, index) + 1)
                                                .mapTo(LinkedHashSet()) { it.id }
                                            focusedTrackId = track.id
                                            model.setSelection(rangeIds, selectionMode = rangeIds.isNotEmpty())
                                        }
                                        doubleClickToPlay -> {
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
                                .padding(top = firstTrackTop)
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
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        top = if (!wide && !showInlineSearchBar) drawerFirstItemTop + 28.dp else 48.dp,
                                        bottom = 48.dp,
                                    ),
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
                                CpLoadingIndicator(Modifier.size(32.dp))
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
                                top = 16.dp,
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
 * 包含播放操作、快捷操作和可展开的歌单简介。
 */
@Composable
private fun NarrowPlaylistHero(
    hasTracks: Boolean,
    description: String?,
    onFavorite: (() -> Unit)?,
    currentSort: PlaylistSortType,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onAdd: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    onMore: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 1. PixelPlayer / M3E 风格 SplitButton 主播放组（全部播放 + 随机播放）
        M3EPlayShufflePillGroup(
            onPlayAll = onPlayAll,
            onShuffle = onShuffle,
            hasTracks = hasTracks,
        )

        Spacer(Modifier.height(10.dp))

        // 2. 次级快捷动作轨：全平铺展开，无横向滚动条，完整展现所有操作
        PlaylistSecondaryActions(
            onAdd = onAdd,
            onFavorite = onFavorite,
            currentSort = currentSort,
            onDownloadAll = onDownloadAll,
            onOpenOptions = onMore,
        )

        // 3. 歌单简介：首屏只留 4 行，避免把曲目列表挤到屏幕外；超出时
        // 「查看全部」可展开 —— 简介是唯一无法从别处得到的说明文字。
        CpExpandableText(
            text = description.orEmpty(),
            collapsedMaxLines = 4,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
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
internal fun M3EPlayShufflePillGroup(
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    hasTracks: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(),
    isDesktopWide: Boolean = false,
    playLabel: String = cpStrings().library.playAll,
    shuffleDescription: String = cpStrings().player.shuffle,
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
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(playIconSize),
            )
            Spacer(Modifier.width(10.dp))
            // SplitButton 先查询子项固有尺寸，不能在槽内使用基于 BoxWithConstraints 的自动字号。
            CpText(
                text = playLabel,
                maxLines = 1,
                style = if (isDesktopWide && LocalDensity.current.fontScale < 1.3f) {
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
                contentDescription = shuffleDescription,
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

@Composable
private fun PlaylistSecondaryActions(
    onAdd: (() -> Unit)?,
    onFavorite: (() -> Unit)?,
    currentSort: PlaylistSortType,
    onDownloadAll: () -> Unit,
    onOpenOptions: () -> Unit,
) {
    val s = cpStrings()
    val items = buildList {
        // 虚拟每日推荐无添加歌曲操作。
        if (onAdd != null) {
            add(
                SecondaryActionItem(
                    id = "add",
                    label = s.library.trackAdd,
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    onClick = onAdd,
                )
            )
        }

        // 仅真实歌单在快捷轨展现收藏，每日推荐一键转歌单收纳于「更多」。
        if (onFavorite != null) {
            add(
                SecondaryActionItem(
                    id = "favorite",
                    label = s.contextMenu.favorite,
                    icon = Icons.Filled.BookmarkAdd,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = onFavorite,
                )
            )
        }

        val sortLabel = when (currentSort) {
            PlaylistSortType.DEFAULT -> s.contextMenu.sortDefaultShort
            PlaylistSortType.NAME -> s.library.sortByName
            PlaylistSortType.ARTIST -> s.library.sortByArtist
        }
        add(
            SecondaryActionItem(
                id = "sort",
                label = sortLabel,
                icon = Icons.AutoMirrored.Filled.Sort,
                onClick = onOpenOptions,
            )
        )

        add(
            SecondaryActionItem(
                id = "download",
                label = s.library.downloadAll,
                icon = Icons.Filled.Download,
                onClick = onDownloadAll,
            )
        )
    }
    AdaptiveSecondaryActionsFlow(
        items = items,
        moreItem = SecondaryActionItem(
            id = "more",
            label = s.library.more,
            icon = Icons.Filled.MoreVert,
            onClick = onOpenOptions,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun TrackListInlineSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    resultCount: Int,
    modifier: Modifier = Modifier,
    hint: String = cpStrings().library.trackSearchHint,
    resultLabel: String = cpStrings().library.trackSearchResultCount(resultCount),
) {
    val s = cpStrings()
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val focusRequester = remember { FocusRequester() }
    val focusNonce = LocalInPlaylistSearchFocusNonce.current
    LaunchedEffect(focusNonce) {
        focusRequester.requestFocus()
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
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .semantics { if (query.isNotEmpty()) stateDescription = resultLabel }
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
                                text = hint,
                                maxLines = 1,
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
                        text = if (largeText) resultCount.toString() else resultLabel,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = s.library.trackSearchClear,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = CpAppBarIcons.Back,
                    contentDescription = s.library.trackSearchClose,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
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
        state.scrollToItem(index, offset)
    }
}
