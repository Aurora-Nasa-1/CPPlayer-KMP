package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpSelectionTopAppBar
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTopAppBar
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistSortType
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.TrackSelectionFloatingBar
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberBackContextMenuItem
import cp.player.app.ui.component.rememberCpListDetailPaneScaffoldNavigator
import cp.player.app.ui.model.PlaylistDetailUiState
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary

/** 两种宽度共用曲目、多选和滚动行为，只有标题及播放操作的位置不同。 */

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistDetailLayout(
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
    onFavorite: (() -> Unit)?,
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

    val canDeleteTracks = isOwner || isCloudDrive
    val trackPane: @Composable (Boolean) -> Unit = { wide ->
        val allSelected = displayTracks.isNotEmpty() && displayTracks.all { it.id in state.selectedIds }
        val miniTail = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)
        // 窄屏的 AppScaffold 已处理系统栏。双栏需要自行避让。
        val navInset = if (wide) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
        val floatingBottomOffset = navInset + if (miniTail > 0.dp) miniTail + 8.dp else 16.dp
        val trackListContent: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize()) {
                if (wide && state.selectionMode) {
                    CpSelectionTopAppBar(
                        selectedCount = state.selectedIds.size,
                        onExitSelection = { model.exitSelection() },
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    )
                } else if (wide) {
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
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                TrackList(
                    model = model,
                    state = state,
                    allTracks = displayTracks,
                    displayTracks = filteredTracks,
                    currentTrackId = currentTrackId,
                    wide = wide,
                    summary = summary,
                    onFavorite = onFavorite,
                    searchQuery = searchQuery,
                    onSearchQueryChange = onSearchQueryChange,
                    isSearchActive = isSearchActive,
                    onToggleSearch = onToggleSearch,
                    onSongOptions = onSongOptions,
                    onAddTracks = onAddTracks,
                    onDownloadAll = onDownloadAll,
                    onMore = onOpenPlaylistSheet,
                    buildSongActions = buildSongActions,
                    canDeleteTracks = canDeleteTracks,
                    onAddSelectedToPlaylist = onAddSelectedToPlaylist,
                    onRemoveSelected = onRemoveSelected,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            if (wide) {
                TrackListDrawerSurface(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 12.dp, end = 16.dp),
                ) {
                    trackListContent()
                }
            } else {
                trackListContent()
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
    }
    val adaptiveNavigator = rememberCpListDetailPaneScaffoldNavigator<Unit>(
        horizontalPartitionSpacerSize = 0.dp,
    )
    CpAdaptiveListDetailScaffold(
        navigator = adaptiveNavigator,
        listPane = { isDetailVisible ->
            if (!isDetailVisible) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    PlaylistNarrowScaffold(
                        model = model,
                        state = state,
                        summary = summary,
                        displayTracks = displayTracks,
                        resultCount = filteredTracks.size,
                        trackCount = trackCount,
                        durationStr = durationStr,
                        isOwner = isOwner,
                        isCloudDrive = isCloudDrive,
                        searchQuery = searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        isSearchActive = isSearchActive,
                        onToggleSearch = onToggleSearch,
                        onBack = onBack,
                        onOpenPlaylistSheet = onOpenPlaylistSheet,
                        maxWidth = maxWidth,
                    ) { trackPane(false) }
                }
            } else {
                val coverSize = trackListRailCoverSize()
                val backItem = rememberBackContextMenuItem()
                val railMenu = playlistMenu?.let { items ->
                    if (backItem == null) items else listOf(backItem) + items
                }
                CpContextMenu(items = railMenu, modifier = Modifier.fillMaxSize()) {
                    ScrollColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 12.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 24.dp),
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
                        Surface(
                            modifier = Modifier.widthIn(max = coverSize).fillMaxWidth().aspectRatio(1f)
                                .coverFlightTarget(CoverFlight.TARGET_PLAYLIST_HEADER, 28.dp),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = cpNestedSurface(),
                            shadowElevation = 3.dp,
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

                        Spacer(Modifier.height(20.dp))
                        CpAutoSizeText(
                            text = summary.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            minFontSize = 15.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().semantics { heading() }.padding(horizontal = 8.dp),
                        )
                        Spacer(Modifier.height(12.dp))

                        // 创建者较长时，曲目统计独占下一行。
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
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

                        Spacer(Modifier.height(24.dp))

                        // 3. PixelPlayer 标志性非对称双胶囊主播放操作组（撑满左栏，桌面端更大）
                        M3EPlayShufflePillGroup(
                            onPlayAll = { model.playAll() },
                            onShuffle = { model.playShuffle() },
                            hasTracks = displayTracks.isNotEmpty(),
                            isDesktopWide = true,
                        )

                        Spacer(Modifier.height(18.dp))

                        // 4. M3E 表现性次级操作簇：无外框背景，圆形 / 圆角方形不规则交错排列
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
                                M3EPlaylistExpressiveActionCluster(
                                    onAdd = onAddTracks,
                                    onFavorite = onFavorite,
                                    searchActive = isSearchActive,
                                    onToggleSearch = onToggleSearch,
                                    currentSort = state.sortType,
                                    onSortClick = {
                                        if (windowChromeActive) sortMenuExpanded = true
                                        else onOpenPlaylistSheet()
                                    },
                                    onDownloadAll = onDownloadAll,
                                    selectionMode = state.selectionMode,
                                    onToggleSelection = onToggleSelectionMode,
                                    onOpenOptions = {
                                        if (windowChromeActive && !playlistMenu.isNullOrEmpty()) moreMenuExpanded = true
                                        else onOpenPlaylistSheet()
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                )
                            }
                        }
                        CpExpandableText(
                            text = state.description,
                            collapsedMaxLines = 4,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                        )
                    }
                }
            }
        },
        detailPane = { trackPane(true) },
    )
}

internal enum class ExpressiveActionShape {
    /** 圆形图标钮（46dp × 46dp，按压收缩为 12dp 圆角）。 */
    Circle,
    /** 圆角方形图标钮（46dp × 46dp，14dp 圆角，按压收缩为 8dp）。 */
    Square,
    /** 宽圆角矩形钮（46dp 高，图标 + 文案，14dp 圆角，按压收缩为 8dp）。 */
    WideSquare,
}

internal data class ExpressiveClusterAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val shape: ExpressiveActionShape,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val containerColor: Color? = null,
    val contentColor: Color? = null,
    val onClick: () -> Unit,
)

/**
 * 桌面端歌单左栏的 M3E 表现性次级操作簇。
 *
 * 去掉外层卡片底色后，直接悬浮在左栏表面上，以圆形、圆角方形与宽圆角矩形
 * 交替排布（居中流式折行），按压与切换态带 `MotionScheme.fastSpatialSpec()` 形变动画。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun M3EPlaylistExpressiveActionCluster(
    onAdd: (() -> Unit)?,
    onFavorite: (() -> Unit)?,
    searchActive: Boolean,
    onToggleSearch: () -> Unit,
    currentSort: PlaylistSortType,
    onSortClick: () -> Unit,
    onDownloadAll: () -> Unit,
    selectionMode: Boolean,
    onToggleSelection: () -> Unit,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val s = cpStrings()
    val sortLabel = when (currentSort) {
        PlaylistSortType.DEFAULT -> s.contextMenu.sortDefaultShort
        PlaylistSortType.NAME -> s.library.sortByName
        PlaylistSortType.ARTIST -> s.library.sortByArtist
    }

    val actions = buildList {
        if (onAdd != null) {
            add(
                ExpressiveClusterAction(
                    id = "add",
                    label = s.library.trackAdd,
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    shape = ExpressiveActionShape.WideSquare,
                    containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                    onClick = onAdd,
                ),
            )
        }
        if (onFavorite != null) {
            add(
                ExpressiveClusterAction(
                    id = "favorite",
                    label = s.contextMenu.favorite,
                    icon = Icons.Filled.BookmarkAdd,
                    shape = ExpressiveActionShape.Circle,
                    containerColor = colors.tertiaryContainer,
                    contentColor = colors.onTertiaryContainer,
                    onClick = onFavorite,
                ),
            )
        }
        add(
            ExpressiveClusterAction(
                id = "search",
                label = s.common.search,
                icon = Icons.Filled.Search,
                shape = if (searchActive) ExpressiveActionShape.Square else ExpressiveActionShape.Circle,
                active = searchActive,
                onClick = onToggleSearch,
            ),
        )
        add(
            ExpressiveClusterAction(
                id = "sort",
                label = sortLabel,
                icon = Icons.AutoMirrored.Filled.Sort,
                shape = ExpressiveActionShape.WideSquare,
                onClick = onSortClick,
            ),
        )
        add(
            ExpressiveClusterAction(
                id = "download",
                label = s.library.downloadAll,
                icon = Icons.Filled.Download,
                shape = ExpressiveActionShape.Circle,
                onClick = onDownloadAll,
            ),
        )
        add(
            ExpressiveClusterAction(
                id = "select",
                label = s.library.multiSelect,
                icon = Icons.Filled.SelectAll,
                shape = if (selectionMode) ExpressiveActionShape.Circle else ExpressiveActionShape.Square,
                active = selectionMode,
                onClick = onToggleSelection,
            ),
        )
        add(
            ExpressiveClusterAction(
                id = "more",
                label = s.library.more,
                icon = Icons.Filled.MoreVert,
                shape = ExpressiveActionShape.Circle,
                onClick = onOpenOptions,
            ),
        )
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { action ->
            ExpressiveClusterButton(action = action)
        }
    }
}

@Composable
internal fun ExpressiveClusterButton(
    action: ExpressiveClusterAction,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val targetCorner = when (action.shape) {
        ExpressiveActionShape.Circle -> if (pressed && action.enabled) 12.dp else 24.dp
        ExpressiveActionShape.Square, ExpressiveActionShape.WideSquare -> if (pressed && action.enabled) 8.dp else 14.dp
    }
    val cornerRadius by animateDpAsState(
        targetValue = targetCorner,
        animationSpec = CpMotion.spatialFast(),
        label = "playlist_action_corner_${action.id}",
    )
    val shape = cp.player.app.ui.theme.rememberCpCornerShape(cornerRadius)

    val targetContainer = when {
        action.active -> colors.primaryContainer
        action.containerColor != null -> action.containerColor
        else -> cpCardSurface()
    }
    val baseContent = when {
        action.active -> colors.onPrimaryContainer
        action.contentColor != null -> action.contentColor
        else -> colors.onSurface
    }
    val targetContent = if (action.enabled) baseContent else baseContent.copy(alpha = 0.38f)
    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = CpMotion.effects(),
        label = "playlist_action_bg_${action.id}",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContent,
        animationSpec = CpMotion.effects(),
        label = "playlist_action_fg_${action.id}",
    )

    val isIconOnly = action.shape != ExpressiveActionShape.WideSquare
    val buttonContent: @Composable () -> Unit = {
        Surface(
            onClick = action.onClick,
            enabled = action.enabled,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            interactionSource = interactionSource,
            modifier = modifier
                .semantics { role = Role.Button }
                .heightIn(min = 48.dp)
                .then(if (isIconOnly) Modifier.width(48.dp) else Modifier)
                .then(if (action.enabled) Modifier.cpPressScale(interactionSource, pressedScale = 0.94f) else Modifier),
        ) {
            if (isIconOnly) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = action.label,
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    CpText(
                        text = action.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = contentColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    if (isIconOnly) {
        CpHoverReveal(fullText = action.label) {
            buttonContent()
        }
    } else {
        buttonContent()
    }
}
