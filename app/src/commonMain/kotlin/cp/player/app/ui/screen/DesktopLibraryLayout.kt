package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightSource
import cp.player.app.ui.component.AlbumCoverCard
import cp.player.app.ui.component.AlbumItem
import cp.player.app.ui.component.AlbumMenuActions
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpHoverRevealPlacement
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.ProvideCpTextFullDisplay
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.desktopScrollbarGutter
import cp.player.app.ui.component.playlistContextMenuItems
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.model.LibraryUiState
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.wall.PosterWallIcon
import cp.player.core.music.AlbumSummary
import cp.player.core.music.PlaylistSummary

internal class DesktopLibraryActions(
    val onSelectTab: (Int) -> Unit,
    val onCreatePlaylist: () -> Unit,
    val onSearch: () -> Unit,
    val onImport: () -> Unit,
    val onRecentPlays: () -> Unit,
    val onInsights: () -> Unit,
    val onDownloads: () -> Unit,
    val onLocal: () -> Unit,
    /** 私人 FM：跳全屏私人 FM 页；本地模式下入口不出现，字段可空占位。 */
    val onPersonalFm: (() -> Unit)? = null,
    /** 心动模式：按当前上下文开生成歌单页；本地模式下入口不出现，字段可空占位。 */
    val onIntelligence: (() -> Unit)? = null,
    val onCloud: () -> Unit,
    val onAlbumWall: () -> Unit,
    val onRetry: () -> Unit,
    val onOpenPlaylist: (PlaylistSummary) -> Unit,
    val onPlaylistOptions: (PlaylistSummary) -> Unit,
    val isOwner: (PlaylistSummary) -> Boolean,
    val menuActionsOf: (PlaylistSummary) -> PlaylistMenuActions?,
    val onRetryAlbums: () -> Unit = {},
    val onOpenAlbum: (AlbumSummary) -> Unit = {},
    val onAlbumOptions: (AlbumSummary) -> Unit = {},
    val albumMenuActionsOf: (AlbumSummary) -> AlbumMenuActions? = { null },
)

/** 传入的宽度已扣除导航、页面边距与滚动条。 */
internal fun libraryCoverColumns(width: Dp, fontScale: Float): Int {
    val scale = fontScale.coerceAtLeast(1f)
    return CpSpacing.gridColumns(
        contentWidth = width,
        target = 180.dp * scale,
        min = if (width >= 264.dp * scale) 2 else 1,
    )
}

/** 桌面和移动端共享页面、动作与滚动恢复，按实际可用空间排版。 */
@Composable
internal fun DesktopLibraryLayout(
    state: LibraryUiState,
    profile: LibraryProfileUi,
    overview: LibraryOverview,
    supportsCloud: Boolean,
    isLocalMode: Boolean,
    actions: DesktopLibraryActions,
    gridView: Boolean,
    onGridViewChange: (Boolean) -> Unit,
    compact: Boolean = false,
    localContent: @Composable () -> Unit,
) {
    val s = cpStrings()
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = LocalContentLayout.current ?: contentLayout(maxWidth, maxHeight, scale)
        val contentMaxWidth = minOf(maxWidth - desktopScrollbarGutter, CpSpacing.pageMaxWidth)
        val columns = libraryCoverColumns(contentMaxWidth - layout.sidePadding * 2, scale)
        val gridGap = if (compact || layout.short) 12.dp else 16.dp
        val rowGap = when {
            !gridView && state.selectedTab == 0 -> CpSpacing.playlistRowGap
            !gridView && state.selectedTab == 1 -> CpSpacing.listRowGap
            else -> gridGap
        }
        val sectionTail = (layout.sectionGap - rowGap).coerceAtLeast(0.dp)
        val subKey = "tab=${state.selectedTab}:grid=$gridView"
        // 第三方音源可能反复返回相同的占位 ID。滚动记忆和实际条目使用同一份去重键。
        val entryKeys = remember(state.playlists, state.favoriteAlbums, state.selectedTab) {
            when (state.selectedTab) {
                0 -> uniqueLazyKeys(state.playlists) { it.resourceId.ifBlank { it.id.toString() } }
                1 -> uniqueLazyKeys(state.favoriteAlbums) { it.resourceId.ifBlank { it.id.toString() } }
                else -> emptyList()
            }
        }
        val itemKeys = remember(entryKeys, gridView, columns) {
            if (gridView) entryKeys.filterIndexed { index, _ -> index % columns == 0 } else entryKeys
        }
        // 固定三段页头。仅列表上方独立的刷新错误项需要占用索引。
        val headerCount = 3 +
            (if (state.selectedTab == 0 && state.error != null && state.playlists.isNotEmpty()) 1 else 0) +
            (if (state.selectedTab == 1 && state.albumsError != null && state.favoriteAlbums.isNotEmpty()) 1 else 0)
        val smartScroll = rememberSmartLazyListState(
            routeKey = "tab:library",
            subKey = subKey,
            itemKeys = itemKeys,
            headerCount = headerCount,
            isContentReady = when (state.selectedTab) {
                0 -> !state.loading || state.playlists.isNotEmpty()
                1 -> !state.albumsLoading || state.favoriteAlbums.isNotEmpty()
                else -> true
            },
            respondToActiveTabTap = true,
            hintOnlyRestore = true,
        )
        val listState = smartScroll.listState
        val itemBounds = Modifier
            .widthIn(max = CpSpacing.pageMaxWidth)
            .fillMaxWidth()
            .padding(horizontal = layout.sidePadding)

        LazyScrollColumn(
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(bottom = CpSpacing.pageTop),
            verticalArrangement = Arrangement.spacedBy(rowGap),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "profile") {
                LibraryProfileHero(
                    profile = profile,
                    overview = overview,
                    compact = compact,
                    modifier = itemBounds.padding(
                        top = layout.topPadding,
                        bottom = sectionTail,
                    ),
                )
            }
            // ② 快捷入口：位于抽屉式背景台面顶部（topStart/topEnd = 32dp）。
            item(key = "quick") {
                val quickEntries = buildList {
                    add(
                        LibraryQuickEntry(
                            title = s.library.recentPlays,
                            subtitle = s.library.recentPlaysNote,
                            icon = Icons.Filled.History,
                            onClick = actions.onRecentPlays,
                            featured = true,
                        ),
                    )
                    add(
                        LibraryQuickEntry(
                            title = s.downloads.tabLocalLibrary,
                            subtitle = s.downloads.localSongCount(overview.localSongs),
                            icon = Icons.Filled.FolderOpen,
                            onClick = actions.onLocal,
                            featured = true,
                        ),
                    )
                    // 私人 FM / 心动模式紧跟最近播放、本地媒体库（同一行提级卡的
                    // 后两张），与首页快捷入口同序同图标：在线且音源支持推荐时才出现，
                    // 本地模式整条不出现。文案复用首页那套（`s.home.*`），不新造字符串。
                    if (!isLocalMode && actions.onPersonalFm != null) {
                        add(
                            LibraryQuickEntry(
                                title = s.home.personalFm,
                                subtitle = s.home.personalFmNote,
                                icon = Icons.Rounded.Radio,
                                onClick = actions.onPersonalFm,
                                featured = true,
                            ),
                        )
                    }
                    if (!isLocalMode && actions.onIntelligence != null) {
                        add(
                            LibraryQuickEntry(
                                title = s.home.intelligenceTitle,
                                subtitle = s.home.intelligenceNote,
                                icon = Icons.Rounded.Favorite,
                                onClick = actions.onIntelligence,
                                featured = true,
                            ),
                        )
                    }
                    add(
                        LibraryQuickEntry(
                            title = s.library.tabDownloads,
                            subtitle = s.downloads.downloadedCount(overview.downloads),
                            icon = Icons.Filled.Download,
                            onClick = actions.onDownloads,
                        ),
                    )
                    if (supportsCloud) {
                        add(
                            LibraryQuickEntry(
                                title = s.library.cloudDrive,
                                subtitle = s.library.cloudDriveNote,
                                icon = Icons.Filled.CloudQueue,
                                onClick = actions.onCloud,
                            ),
                        )
                    }
                    add(
                        LibraryQuickEntry(
                            title = s.wall.screenTitle,
                            subtitle = null,
                            icon = PosterWallIcon,
                            onClick = actions.onAlbumWall,
                        ),
                    )
                    add(
                        LibraryQuickEntry(
                            title = s.library.insights,
                            subtitle = null,
                            icon = Icons.Filled.Insights,
                            onClick = actions.onInsights,
                        ),
                    )
                }
                LibraryQuickEntries(
                    entries = quickEntries,
                    compact = compact,
                    modifier = itemBounds.padding(bottom = sectionTail),
                )
            }
            item(key = "collection-toolbar") {
                LibraryCollectionToolbar(
                    selectedTab = state.selectedTab,
                    playlists = state.playlists.size,
                    albums = state.favoriteAlbums.size,
                    gridView = gridView,
                    onGridViewChange = onGridViewChange,
                    onSelectTab = actions.onSelectTab,
                    onSearch = actions.onSearch,
                    onImport = actions.onImport,
                    onCreatePlaylist = actions.onCreatePlaylist,
                    modifier = itemBounds.padding(bottom = (gridGap - rowGap).coerceAtLeast(0.dp)),
                )
            }
            when {
                state.selectedTab == 2 -> item(key = "local") {
                    Box(itemBounds) { localContent() }
                }
                state.selectedTab == 1 -> when {
                    state.albumsLoading && state.favoriteAlbums.isEmpty() -> item(key = "albums-loading") {
                        Column(itemBounds.padding(vertical = 4.dp)) {
                            CpText(
                                text = s.library.syncingAlbumsNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                            CpSongRowSkeleton(rows = 4)
                        }
                    }
                    state.favoriteAlbums.isEmpty() -> item(key = "albums-empty") {
                        Box(itemBounds) {
                            ProvideCpTextFullDisplay {
                                ContentState(
                                    title = when {
                                        state.albumsError != null -> s.library.albumsLoadFailed
                                        isLocalMode -> s.downloads.tabLocalLibrary
                                        else -> s.library.noAlbums
                                    },
                                    message = state.albumsError ?: if (isLocalMode) s.library.libraryOffline else s.library.noAlbumsNote,
                                    error = state.albumsError != null,
                                    actionLabel = when {
                                        state.albumsError != null -> s.library.retry
                                        isLocalMode -> s.downloads.tabLocalLibrary
                                        else -> null
                                    },
                                    onAction = when {
                                        state.albumsError != null -> actions.onRetryAlbums
                                        isLocalMode -> actions.onLocal
                                        else -> null
                                    },
                                )
                            }
                        }
                    }
                    else -> {
                        if (state.albumsError != null) {
                            item(key = "albums-refresh-error") {
                                Row(itemBounds, verticalAlignment = Alignment.CenterVertically) {
                                    CpText(
                                        state.albumsError,
                                        Modifier.weight(1f),
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 3,
                                    )
                                    TextButton(onClick = actions.onRetryAlbums) { CpText(s.library.retry) }
                                }
                            }
                        }
                        if (gridView) {
                            items(itemKeys.size, key = { "album-grid-${itemKeys[it]}" }) { row ->
                                val start = row * columns
                                val size = minOf(columns, state.favoriteAlbums.size - start)
                                Row(itemBounds, horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                                    repeat(size) { column ->
                                        val album = state.favoriteAlbums[start + column]
                                        val key = entryKeys[start + column]
                                        AlbumCoverCard(
                                            album = album,
                                            fillWidth = true,
                                            onClick = {
                                                smartScroll.markNavigateForward(key)
                                                actions.onOpenAlbum(album)
                                            },
                                            onOptionsClick = { actions.onAlbumOptions(album) },
                                            menuActions = actions.albumMenuActionsOf(album),
                                            modifier = Modifier
                                                .weight(1f)
                                                .smartScrollHighlight(smartScroll.highlightedItemKey == key),
                                        )
                                    }
                                    repeat(columns - size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        } else {
                            itemsIndexed(
                                state.favoriteAlbums,
                                key = { index, _ -> "album-list-${entryKeys[index]}" },
                            ) { index, album ->
                                val key = entryKeys[index]
                                AlbumItem(
                                    album = album,
                                    index = index,
                                    total = state.favoriteAlbums.size,
                                    onClick = {
                                        smartScroll.markNavigateForward(key)
                                        actions.onOpenAlbum(album)
                                    },
                                    onOptionsClick = { actions.onAlbumOptions(album) },
                                    actions = actions.albumMenuActionsOf(album),
                                    modifier = itemBounds.smartScrollHighlight(smartScroll.highlightedItemKey == key),
                                )
                            }
                        }
                    }
                }
                state.loading && state.playlists.isEmpty() -> item(key = "loading") {
                    Box(itemBounds) { CpSongRowSkeleton(rows = 4) }
                }
                state.playlists.isEmpty() -> item(key = "empty") {
                    Box(itemBounds) {
                        ProvideCpTextFullDisplay {
                            ContentState(
                                title = when {
                                    state.error != null -> s.library.libraryLoadFailed
                                    isLocalMode -> s.downloads.tabLocalLibrary
                                    else -> s.library.noPlaylists
                                },
                                message = state.error ?: if (isLocalMode) s.library.libraryOffline else s.library.noPlaylistsNote,
                                error = state.error != null,
                                actionLabel = when {
                                    state.error != null -> s.library.retry
                                    isLocalMode -> s.downloads.tabLocalLibrary
                                    else -> s.library.newPlaylist
                                },
                                onAction = when {
                                    state.error != null -> actions.onRetry
                                    isLocalMode -> actions.onLocal
                                    else -> actions.onCreatePlaylist
                                },
                            )
                        }
                    }
                }
                else -> {
                    if (state.error != null) {
                        item(key = "refresh-error") {
                            Row(itemBounds, verticalAlignment = Alignment.CenterVertically) {
                                // 刷新失败的原因（后端返回体 / 网络异常）是用户唯一线索，
                                // 单行会把「HTTP 500 …」之后的内容全裁掉。
                                CpText(
                                    state.error,
                                    Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 3,
                                )
                                TextButton(onClick = actions.onRetry) { CpText(s.library.retry) }
                            }
                        }
                    }
                    if (gridView) {
                        items(itemKeys.size, key = { "grid-${itemKeys[it]}" }) { row ->
                            val start = row * columns
                            val size = minOf(columns, state.playlists.size - start)
                            Row(itemBounds, horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                                repeat(size) { column ->
                                    val playlist = state.playlists[start + column]
                                    val key = entryKeys[start + column]
                                    DesktopLibraryPlaylist(
                                        playlist = playlist,
                                        onOpen = {
                                            smartScroll.markNavigateForward(key)
                                            actions.onOpenPlaylist(playlist)
                                        },
                                        onOptions = { actions.onPlaylistOptions(playlist) },
                                        menuActions = actions.menuActionsOf(playlist),
                                        modifier = Modifier
                                            .weight(1f)
                                            .smartScrollHighlight(smartScroll.highlightedItemKey == key),
                                    )
                                }
                                repeat(columns - size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    } else {
                        itemsIndexed(state.playlists, key = { index, _ -> "list-${entryKeys[index]}" }) { index, playlist ->
                            val key = entryKeys[index]
                            PlaylistItem(
                                playlist = playlist,
                                isOwner = actions.isOwner(playlist),
                                modifier = itemBounds.smartScrollHighlight(smartScroll.highlightedItemKey == key),
                                onClick = {
                                    smartScroll.markNavigateForward(key)
                                    actions.onOpenPlaylist(playlist)
                                },
                                onOptionsClick = { actions.onPlaylistOptions(playlist) },
                                menuActions = actions.menuActionsOf(playlist),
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
            compactCircle = true,
        )
    }
}

@Composable
internal fun DesktopLibraryPlaylist(
    playlist: PlaylistSummary,
    onOpen: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
    menuActions: PlaylistMenuActions? = null,
) {
    val s = cpStrings()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var menuExpanded by remember { mutableStateOf(false) }
    val desktopMenu = menuActions != null && LocalWindowChromeActive.current
    val resolvedItems = menuActions?.let { playlistContextMenuItems(it) }
        ?: listOf(CpContextMenuItem(s.player.more, Icons.Filled.MoreVert, onClick = onOptions))
    val moreButton: @Composable () -> Unit = {
        DesktopLibraryIcon(s.player.more, Icons.Filled.MoreVert) {
            if (desktopMenu) menuExpanded = true else onOptions()
        }
    }
    val coverScale by animateFloatAsState(
        targetValue = if (hovered) 1.03f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "playlistCoverScale",
    )
    CpContextMenu(
        items = resolvedItems,
        modifier = modifier.hoverable(interaction),
    ) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .clip(MaterialTheme.shapes.large)
                .clickable {
                    CoverFlight.openPlaylist(playlist.resourceId, playlist.coverUrl)
                    onOpen()
                }
                // Matches the theme's large corner; flight API takes a Dp.
                .coverFlightSource(CoverFlight.playlistKey(playlist.resourceId), 16.dp),
        ) {
            CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 16.dp, animated = false)
            if (!playlist.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(playlist.coverUrl, targetPx = 512),
                    contentDescription = playlist.name,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    },
                    contentScale = ContentScale.Crop,
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = hovered,
                enter = fadeIn(CpMotion.effects()),
                exit = fadeOut(CpMotion.effects()),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.28f),
                        ),
                    ),
                )
            }
            val playAction = menuActions?.onPlay
            androidx.compose.animation.AnimatedVisibility(
                visible = hovered,
                enter = fadeIn(CpMotion.effects()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.88f),
                exit = fadeOut(CpMotion.effects()) + scaleOut(CpMotion.effects(), targetScale = 0.88f),
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            ) {
                if (playAction != null) {
                    Surface(
                        onClick = {
                            CoverFlight.openPlaylist(playlist.resourceId, playlist.coverUrl)
                            onOpen()
                            playAction()
                        },
                        modifier = Modifier
                            .size(CpSpacing.touchTarget)
                            .cpPressScale(),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shadowElevation = 4.dp,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, s.library.playAll, Modifier.size(22.dp))
                        }
                    }
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = cpNestedSurface(),
                    ) {
                        Icon(Icons.Filled.ChevronRight, null, Modifier.padding(8.dp).size(24.dp))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                CpText(
                    playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
                CpText(
                    s.account.songCount(playlist.trackCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (desktopMenu) {
                CpAnchoredMenu(
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    items = resolvedItems,
                ) { moreButton() }
            } else {
                moreButton()
            }
        }
    }
    }
}

/** 搜索、新建和导入始终在收藏区内。字号很大时让标题与动作各占一行。 */
@Composable
internal fun LibraryCollectionToolbar(
    selectedTab: Int,
    playlists: Int,
    albums: Int,
    gridView: Boolean,
    onGridViewChange: (Boolean) -> Unit,
    onSelectTab: (Int) -> Unit,
    onSearch: () -> Unit,
    onImport: () -> Unit,
    onCreatePlaylist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val room = maxWidth / scale
        val splitActions = room >= 540.dp && scale < 1.4f
        val iconsOnly = room < if (s === CpStrings.en) 368.dp else 286.dp
        val stackActions = maxWidth < 164.dp + 116.dp * scale
        val title: @Composable (Modifier) -> Unit = { bounds ->
            Column(bounds) {
                CpText(
                    s.library.libraryTitle,
                    style = if (room < 360.dp) Type.titleLargeEmphasized else Type.headlineSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
                CpText(
                    when (selectedTab) {
                        1 -> s.library.libraryAlbumsCount(albums)
                        2 -> s.library.libraryOffline
                        else -> s.library.libraryPlaylistsCount(playlists)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
        val actions: @Composable () -> Unit = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (splitActions) 12.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DesktopLibraryActionButton(s.library.searchLibrary, Icons.Filled.Search, onSearch)
                if (splitActions) {
                    CpSplitButton(
                        onLeadingClick = onCreatePlaylist,
                        leadingContent = {
                            Icon(Icons.Filled.Add, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            CpText(s.library.newPlaylist)
                        },
                        onTrailingClick = onImport,
                        trailingContent = { Icon(Icons.Filled.FileUpload, s.library.importPlaylist) },
                        modifier = Modifier.width(244.dp * scale).height(CpSpacing.touchTarget),
                    )
                } else {
                    DesktopLibraryActionButton(s.library.importPlaylist, Icons.Filled.FileUpload, onImport)
                    DesktopLibraryActionButton(s.library.newPlaylist, Icons.Filled.Add, onCreatePlaylist, primary = true)
                }
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (stackActions) {
                title(Modifier.fillMaxWidth())
                actions()
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    title(Modifier.weight(1f))
                    actions()
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CpConnectedChoice(
                    selectedIndex = selectedTab.coerceIn(0, 2),
                    labels = listOf(s.library.tabPlaylists, s.library.tabAlbums, s.downloads.tabLocalLibrary),
                    onSelect = onSelectTab,
                    modifier = Modifier.weight(1f),
                    iconOnly = iconsOnly,
                    icons = if (iconsOnly) {
                        listOf(Icons.AutoMirrored.Filled.QueueMusic, Icons.Filled.Album, Icons.Filled.FolderOpen)
                    } else {
                        emptyList()
                    },
                )
                if (selectedTab != 2) {
                    if (room >= 508.dp) {
                        DesktopLibraryViewToggle(gridView, onGridViewChange)
                    } else {
                        DesktopLibraryActionButton(
                            label = if (gridView) s.library.listView else s.library.gridView,
                            icon = if (gridView) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                            onClick = { onGridViewChange(!gridView) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopLibraryViewToggle(gridView: Boolean, onChange: (Boolean) -> Unit) {
    val s = cpStrings()
    CpConnectedChoice(
        selectedIndex = if (gridView) 0 else 1,
        labels = listOf(s.library.gridView, s.library.listView),
        icons = listOf(Icons.Filled.GridView, Icons.AutoMirrored.Filled.ViewList),
        iconOnly = true,
        onSelect = { onChange(it == 0) },
    )
}

@Composable
private fun DesktopLibraryActionButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    primary: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    DesktopLibraryTooltip(label) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(CpSpacing.touchTarget).cpPressScale(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (primary) colors.primary else cpCardSurface(),
                contentColor = if (primary) colors.onPrimary else colors.onSurface,
            ),
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun DesktopLibraryIcon(label: String, icon: ImageVector, onClick: () -> Unit) {
    DesktopLibraryTooltip(label) {
        IconButton(onClick = onClick) {
            Icon(icon, label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DesktopLibraryTooltip(label: String, content: @Composable () -> Unit) {
    CpHoverReveal(
        fullText = label,
        placement = CpHoverRevealPlacement.Above,
        content = content,
    )
}
