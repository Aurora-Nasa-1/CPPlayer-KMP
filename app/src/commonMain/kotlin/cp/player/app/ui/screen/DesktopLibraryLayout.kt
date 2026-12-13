package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightSource
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpHoverRevealPlacement
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.ProvideCpTextFullDisplay
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.playlistContextMenuItems
import cp.player.app.ui.component.desktopScrollbarGutter
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.model.LibraryUiState
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.wall.PosterWallIcon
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
)

/**
 * 「我的」页的版式骨架（桌面与窄屏共用同一份，靠 [compact] 换档）。
 *
 * 自上而下四段，每段一种**版式族**，不再是一串同构的「标题 + 等分格子」：
 * 1. **身份卡** —— [LibraryProfileHero]，头像 / 昵称 / 歌单·收藏·下载三格账目；
 * 2. **快捷入口** —— [LibraryQuickEntries]，两张彩色提级大卡 + 若干中性小行；
 * 3. **曲库工具栏** —— 分组标题 + 歌单/本地连接式切换 + 视图开关；
 * 4. **曲库内容** —— 歌单栅格 / 列表，或本地媒体库插槽 [localContent]。
 *
 * 桌面把「新建 / 导入 / 搜索」放进第 2 段的标题行尾部（动作贴着它作用的集合），
 * 窄屏仍放在第 3 段分段控件右侧 —— 窄屏那行本来就是满的，多一行按钮等于把
 * 首屏内容再往下推一屏。
 *
 * 本地/离线概览是插槽，这个布局不持有后端状态。
 */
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
    val playlistList = !gridView && state.selectedTab == 0
    val playlistGap = CpSpacing.playlistRowGap
    val sectionTail = if (playlistList) CpSpacing.section - playlistGap else 0.dp
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize()) {
            val columns = CpSpacing.gridColumns(
                maxWidth - CpSpacing.pageHorizontal * 2 - desktopScrollbarGutter,
                min = if (compact) 2 else 3,
            )
            val subKey = "tab=${state.selectedTab}:grid=$gridView"
            val itemKeys = remember(state.playlists, state.selectedTab, gridView, columns) {
                if (state.selectedTab != 0) emptyList()
                else if (gridView) state.playlists.chunked(columns).map { it.first().resourceId }
                else state.playlists.map { it.resourceId }
            }
            // 页头现在固定三段（身份卡 / 快捷入口 / 曲库工具栏），两端一致；
            // 旧版桌面多一段「标题 + 新建导入」，窄屏没有 —— 于是两端的
            // headerCount 差 1，smart scroll 的「回到顶部」落点也跟着差一格。
            val headerCount = 3 + (if (state.error != null) 1 else 0)
            val smartScroll = rememberSmartLazyListState(
                routeKey = "tab:library",
                subKey = subKey,
                itemKeys = itemKeys,
                headerCount = headerCount,
                isContentReady = state.selectedTab != 0 || !state.loading || state.playlists.isNotEmpty(),
                respondToActiveTabTap = true,
                hintOnlyRestore = true,
            )
            val listState = smartScroll.listState
            LazyScrollColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = CpSpacing.pageHorizontal,
                    end = CpSpacing.pageHorizontal,
                    top = CpSpacing.pageTop,
                    bottom = CpSpacing.pageTop,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    if (playlistList) playlistGap else CpSpacing.section,
                ),
            ) {
                // ① 身份卡：头像 / 昵称 / 三格账目。整页唯一「属于用户」的一块，
                // 放在最顶上，让「我的」先回答「我是谁、我攒了多少」再谈内容。
                // 列表模式下 LazyColumn 的行距只有 4dp（歌单要贴紧），页头三段靠
                // [sectionTail] 把行距补回区块级 28dp，否则身份卡会黏在快捷入口上。
                item(key = "profile") {
                    LibraryProfileHero(
                        profile = profile,
                        overview = overview,
                        compact = compact,
                        modifier = Modifier.padding(bottom = sectionTail),
                    )
                }
                // ② 快捷入口：两张彩色提级大卡 + 若干中性小行。
                // 桌面把「新建 / 导入 / 搜索」挂在分组标题行尾部 —— 动作贴着它作用的
                // 集合，不再单独占一行把首屏内容往下推。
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
                    Column(
                        Modifier.padding(bottom = sectionTail),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // 分组标题行自己排，不复用 `SectionHeader`：那一档是 24sp ExtraBold，
                        // 与正上方的身份卡主标题同重，两行粗体叠在一起层级就平了；
                        // 窄屏再降一档，桌面才用展示字排印。
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CpText(
                                s.library.quickAccess,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.weight(1f))
                            if (!compact) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CpSplitButton(
                                        onLeadingClick = actions.onCreatePlaylist,
                                        leadingContent = {
                                            Icon(Icons.Filled.Add, null, Modifier.size(20.dp))
                                            Spacer(Modifier.width(6.dp))
                                            CpText(s.library.newPlaylist)
                                        },
                                        onTrailingClick = actions.onImport,
                                        trailingContent = {
                                            Icon(Icons.Filled.FileUpload, s.library.importPlaylist)
                                        },
                                        modifier = Modifier.width(236.dp).height(CpSpacing.touchTarget),
                                    )
                                    DesktopLibraryActionButton(
                                        s.library.searchLibrary,
                                        Icons.Filled.Search,
                                        actions.onSearch,
                                    )
                                }
                            }
                        }
                        LibraryQuickEntries(entries = quickEntries, compact = compact)
                    }
                }
                item(key = "collection-toolbar") {
                    Column(
                        modifier = Modifier.padding(bottom = sectionTail),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                CpText(
                                    s.library.libraryTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                // 副标题从「有没有离线」扩展成「有多少」：这是这一段的
                                // 唯一量词，用户扫一眼就知道下面这一屏值得滚多久。
                                CpText(
                                    if (state.selectedTab != 0) {
                                        s.library.libraryOffline
                                    } else {
                                        s.library.libraryPlaylistsCount(state.playlists.size)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!compact && state.selectedTab == 0) {
                                DesktopLibraryViewToggle(gridView, onGridViewChange)
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CpConnectedChoice(
                                selectedIndex = state.selectedTab.coerceIn(0, 1),
                                labels = listOf(s.library.tabPlaylists, s.downloads.tabLocalLibrary),
                                onSelect = actions.onSelectTab,
                            )
                            Spacer(Modifier.weight(1f))
                            if (compact) {
                                // 窄屏：三个动作按钮贴着分段右侧。桌面已把它们上移到
                                // 快捷入口标题行，这里不再重复画。
                                DesktopLibraryActionButton(s.library.searchLibrary, Icons.Filled.Search, actions.onSearch)
                                DesktopLibraryActionButton(s.library.importPlaylist, Icons.Filled.FileUpload, actions.onImport)
                                DesktopLibraryActionButton(s.library.newPlaylist, Icons.Filled.Add, actions.onCreatePlaylist)
                            }
                        }
                    }
                }
                when {
                    state.selectedTab != 0 -> item(key = "local") { localContent() }
                    state.loading && state.playlists.isEmpty() -> item(key = "loading") {
                        CpSongRowSkeleton(rows = 4)
                    }
                    state.playlists.isEmpty() -> item(key = "empty") {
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
                    else -> {
                        if (state.error != null) {
                            item(key = "refresh-error") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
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
                            items(state.playlists.chunked(columns), key = { "grid-${it.first().resourceId}" }) { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(CpSpacing.pageHorizontal)) {
                                    row.forEach { playlist ->
                                        DesktopLibraryPlaylist(
                                            playlist = playlist,
                                            onOpen = {
                                                smartScroll.markNavigateForward(playlist.resourceId)
                                                actions.onOpenPlaylist(playlist)
                                            },
                                            onOptions = { actions.onPlaylistOptions(playlist) },
                                            menuActions = actions.menuActionsOf(playlist),
                                            modifier = Modifier
                                                .weight(1f)
                                                .smartScrollHighlight(smartScroll.highlightedItemKey == playlist.resourceId),
                                        )
                                    }
                                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        } else {
                            items(state.playlists, key = { "list-${it.resourceId}" }) { playlist ->
                                PlaylistItem(
                                    playlist = playlist,
                                    isOwner = actions.isOwner(playlist),
                                    modifier = Modifier.smartScrollHighlight(smartScroll.highlightedItemKey == playlist.resourceId),
                                    onClick = {
                                        smartScroll.markNavigateForward(playlist.resourceId)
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
    val coverBorder by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (hovered) 0.55f else 0.20f),
        animationSpec = CpMotion.effects(),
        label = "playlistCoverBorder",
    )
    CpContextMenu(
        items = resolvedItems,
        modifier = modifier.hoverable(interaction),
    ) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .clip(MaterialTheme.shapes.large)
                .border(1.dp, coverBorder, MaterialTheme.shapes.large)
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
                            .size(40.dp)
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
    modifier: Modifier = Modifier,
) {
    DesktopLibraryTooltip(label) {
        FilledIconButton(
            onClick = onClick,
            modifier = modifier
                .size(40.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f), CircleShape)
                .cpPressScale(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = cpCardSurface(),
                contentColor = MaterialTheme.colorScheme.onSurface,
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
