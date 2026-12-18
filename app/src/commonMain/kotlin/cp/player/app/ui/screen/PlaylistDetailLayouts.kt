package cp.player.app.ui.screen

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.playlistdetail.PlaylistDetailContract
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightTarget
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpExpandableText
import cp.player.app.ui.component.CpSelectionTopAppBar
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTopAppBar
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistSortType
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.TrackSelectionFloatingBar
import cp.player.app.ui.component.rememberBackContextMenuItem
import cp.player.app.ui.component.rememberCpListDetailPaneScaffoldNavigator
import cp.player.app.ui.model.PlaylistDetailUiState
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary

// ============ 宽屏布局 ============

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun WideLayout(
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
                val backItem = rememberBackContextMenuItem()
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
                    if (state.selectionMode) {
                        CpSelectionTopAppBar(
                            selectedCount = state.selectedIds.size,
                            onExitSelection = { model.exitSelection() },
                            windowInsets = WindowInsets(0, 0, 0, 0),
                        )
                    } else {
                        CpTopAppBar(
                            title = { CpText("曲目", maxLines = 1) },
                            subtitle = {
                                CpText(
                                    s.library.trackCountLabel(trackCount, durationStr),
                                    maxLines = 1,
                                )
                            },
                            style = CpAppBarStyle.Small,
                            windowInsets = WindowInsets(0, 0, 0, 0),
                        )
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
