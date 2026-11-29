package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphingPlaylistCover
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.model.HomeScreenModel
import cp.player.app.ui.navigation.compositionModel
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.LocalPureBlack
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.model.DownloadStatus
import cp.player.core.music.PlaylistSummary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val SIDEBAR_PLAYLIST_LIMIT = 8

/**
 * 侧栏度量：全部落在 8dp 网格上（4dp 只作条目之间的半格过渡）。
 *
 * **为什么集中成对象**：这些数原先散在 6 个 composable 的 `padding()` / `heightIn()` 里
 * （46 / 22 / 14 / 10 / 6 / 2 …），改一次「条目高度」要同时翻三个函数，很容易出现
 * 「导航项 46dp、歌单项 42dp」这种同一列两种节拍。M3 导航栏的规格是死的：
 * 条目 56dp、图标 24dp、图标与文字 12dp、rail 指示器 56×32。
 */
private object SidebarMetrics {

    /** 展开态总宽：M3E 展开导航栏 220–260dp 档取 256dp。 */
    val expandedWidth = 256.dp

    /**
     * 折叠态总宽 88dp = M3 导航轨 80dp + 容器两侧各 4dp 呼吸。
     *
     * 卡片（`extraLarge` 28dp 圆角）自身宽 72dp，内部再留 8dp ⇒ 指示器正好 56dp。
     * 压到 80dp 会把两侧留白挤成 0，pill 直接贴住卡片圆角 —— 数值对上了，观感反而碎。
     */
    val collapsedWidth = 88.dp

    /** 导航条目高度（M3 导航栏条目规格）。 */
    val itemHeight = 56.dp

    /** 条目水平内边距。 */
    val itemHorizontal = 16.dp

    /** 图标 24dp（M3 导航图标规格）。 */
    val iconSize = 24.dp

    /** 图标与文字间距 12dp（M3 导航条目规格）。 */
    val iconLabelGap = 12.dp

    /** 相邻条目间隙：上下各 2dp ⇒ 条目之间 4dp。 */
    val itemGap = 2.dp

    /** 顶栏（账号名片）与首个分组标题之间。 */
    val headerGap = 16.dp

    /**
     * 分组标题上方留白（第一个分组不加）。
     *
     * 分割线自身上下各 4dp，加上这里的 8dp ⇒ 分组之间约 45dp：
     * 8/16/24 的节奏里，分组是「24dp 量级」的停顿，不再往上堆。
     */
    val groupTop = 8.dp

    /** 分组标题与首个条目之间。 */
    val groupBottom = 8.dp

    /** 折叠态 rail 指示器 56×32（M3 `NavigationRailItem` 规格）。 */
    val railIndicatorWidth = 56.dp
    val railIndicatorHeight = 32.dp

    /** 折叠态条目最小高度：保证 ≥48dp 可点击区（指示器 + 标签）。 */
    val railItemMinHeight = 56.dp

    /** 展开态歌单缩略图 40dp；折叠态 32dp（与容器同心圆角）。 */
    val playlistCover = 40.dp
    val railPlaylistCover = 32.dp

    /** 内容区水平内边距。 */
    val contentHorizontalExpanded = 12.dp
    val contentHorizontalCollapsed = 8.dp

    // —— 形状：数值等于 `MaterialTheme.shapes` 的对应槽位，供 `animateDpAsState` 插值 ——

    /** 未选中条目：`shapes.large` 16dp。 */
    val cornerRest = 16.dp

    /** 账号名片 / 歌单条目：`shapes.largeIncreased` 20dp。 */
    val cornerCard = 20.dp

    /** 选中条目：28dp = 56dp 条目高度的一半 ⇒ 全圆 pill（`shapes.extraLarge`）。 */
    val cornerSelected = 28.dp

    /** 按压瞬间：`shapes.medium` 12dp，松手弹回（M3E 形状形变）。 */
    val cornerPressed = 12.dp
}

/**
 * 桌面宽屏 M3 Expressive 可折叠导航容器（参照 `WideNavigationRail` + 分组表面阶梯）：
 * - 表面阶梯与 `BentoCard` / `MiniPlayer` 同源：[cpCardSurface] 浮在 [cpPageSurface] 画布之上，
 *   `extraLarge`（28dp）圆角配轻量描边，无多余阴影脏边；
 * - 顶部遵循 M3E `WideNavigationRail` 结构：左上角固定位置折叠开关 + 无边框色调化账号名片胶囊；
 * - 导航项统一采用 M3E 胶囊指示器（按压微形变 + Outlined/Filled 图标切换 + 高对比强调色）；
 * - 「我的歌单」采用同心圆角（`largeIncreased` 20dp 容器 + `medium` 12dp 封面），正在播放时
 *   封面形变为 `Cookie9Sided` 并附带动态均衡器波纹；
 * - 底部留白与柔和渐变遮罩贴合悬浮 MiniPlayer，纤细悬浮滚动条悬停/滚动时渐显。
 */
@Composable
internal fun DesktopSidebar(
    tabs: List<TabItem>,
    selectedIndex: Int,
    selectedPane: DesktopPane,
    /** 内容区内嵌 Navigator 的栈深度：壳层顶栏是否可见取决于它（见 showMessagesEntry）。 */
    contentNavSize: Int,
    /** 消息入口是否允许出现（音源支持且用户没隐藏）。 */
    showMessages: Boolean,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenUserProfile: (AppModel.UserProfile) -> Unit,
    onSelect: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalLibrary: () -> Unit,
    onOpenLocalFavorites: () -> Unit = {},
    onOpenRecentPlays: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenAllPlaylists: () -> Unit,
    /**
     * 上报侧栏当前认得哪些歌单（含收藏夹）。右侧面板正开着的不在这批 id 里时，
     * 宿主应当把它收掉 —— 换账号 / 删除后那份歌单已经不存在了。
     */
    onSidebarPlaylistsChanged: (Set<String>) -> Unit = {},
) {
    val profile by AppModel.userProfileFlow.collectAsState()
    // 侧栏只用到 likedPlaylist / userPlaylists，关掉发现内容的加载：
    // 否则首页那一屏七八个并发请求会被整份重打一遍，侧栏还跟着首页一起刷。
    val homeModel = compositionModel { HomeScreenModel(loadDiscovery = false) }
    val homeState by homeModel.state.collectAsState()
    val s = cpStrings()

    // 仅订阅播放源 id 与实际播放态，避开 200ms positionMs 轮询触发侧栏全量重组。
    val playingSourceState by remember(AppModel.playback.state) {
        AppModel.playback.state
            .map { it.sourceId to (it.isPlaying && it.currentTrack != null) }
            .distinctUntilChanged()
    }.collectAsState(initial = null to false)
    val playingSourceId = playingSourceState.first
    val isActivelyPlaying = playingSourceState.second

    val downloadTasks by AppModel.downloads.tasksFlow.collectAsState()
    val activeDownloadCount = downloadTasks.count {
        it.status == DownloadStatus.PENDING || it.status == DownloadStatus.DOWNLOADING
    }

    val chromeActive = LocalWindowChromeActive.current
    val showMessagesEntry = showMessages && !chromeActive && contentNavSize > 1
    val showSettingsEntry = !chromeActive && contentNavSize > 1

    val allPlaylists = homeState.sidebarPlaylists
    val shownPlaylists = allPlaylists.take(SIDEBAR_PLAYLIST_LIMIT)
    val selectedPlaylistId = (selectedPane as? DesktopPane.Playlist)?.playlist?.resourceId
    val likedPlaylist = homeState.likedPlaylist
    val isLikedPlayingSource = likedPlaylist != null && playingSourceId == likedPlaylist.resourceId

    val confirm = rememberConfirmState()

    val playlistMenu: (PlaylistSummary) -> List<CpContextMenuItem> = { playlist ->
        val owner = homeModel.isPlaylistOwner(playlist)
        buildList {
            add(
                CpContextMenuItem(
                    s.library.playAll,
                    Icons.Filled.PlayArrow,
                    onClick = { homeModel.playPlaylist(playlist, s) },
                ),
            )
            add(
                CpContextMenuItem(
                    s.library.addToQueue,
                    Icons.AutoMirrored.Filled.QueueMusic,
                    onClick = { homeModel.queuePlaylist(playlist, s) },
                ),
            )
            add(
                CpContextMenuItem(
                    s.library.downloadAll,
                    Icons.Filled.Download,
                    onClick = {
                        confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                            homeModel.downloadPlaylist(playlist, s)
                        }
                    },
                ),
            )
            add(CpContextMenuSeparator)
            add(
                CpContextMenuItem(
                    s.library.sharePlaylist,
                    Icons.Filled.Share,
                    onClick = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
                ),
            )
            add(
                CpContextMenuItem(
                    if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
                    Icons.Filled.Delete,
                    onClick = {
                        confirm.request(
                            title = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
                            message = if (owner) {
                                s.library.deletePlaylistMessage(playlist.name)
                            } else {
                                s.library.unfavoritePlaylistMessage(playlist.name)
                            },
                            confirmLabel = if (owner) s.common.confirm else s.library.unfavoritePlaylist,
                            destructive = owner,
                            onConfirm = { homeModel.deleteOrUnsubscribePlaylist(playlist, s) },
                        )
                    },
                    danger = true,
                ),
            )
        }
    }

    val visiblePlaylistIds = allPlaylists.mapTo(mutableSetOf()) { it.resourceId }
        .apply { likedPlaylist?.let { add(it.resourceId) } }
    LaunchedEffect(visiblePlaylistIds) {
        onSidebarPlaylistsChanged(visiblePlaylistIds)
    }

    val isDark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val rawSidebarWidth by animateDpAsState(
        targetValue = if (collapsed) SidebarMetrics.collapsedWidth else SidebarMetrics.expandedWidth,
        animationSpec = CpMotion.spatial(),
        label = "desktopSidebarWidth",
    )
    val sidebarWidth = rawSidebarWidth.coerceAtLeast(0.dp)
    // 根层 MiniPlayer 横跨整窗且绘制在页面之上，靠这个宽度把自己限制在内容区，
    // 不再压住 rail 的歌单与设置项。展开 / 折叠动画期间逐帧发布，避免两者错位。
    val densityForSidebarWidth = LocalDensity.current
    SideEffect {
        DesktopShell.sidebarOccupiedWidthPx = with(densityForSidebarWidth) { sidebarWidth.toPx() }
    }
    DisposableEffect(Unit) {
        onDispose { DesktopShell.sidebarOccupiedWidthPx = 0f }
    }
    val rawHorizontalPadding by animateDpAsState(
        targetValue = if (collapsed) {
            SidebarMetrics.contentHorizontalCollapsed
        } else {
            SidebarMetrics.contentHorizontalExpanded
        },
        animationSpec = CpMotion.spatial(),
        label = "desktopSidebarHorizontalPadding",
    )
    val horizontalPadding = rawHorizontalPadding.coerceAtLeast(0.dp)

    val sidebarContainerColor = cpCardSurface()
    val sidebarBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(
        alpha = when {
            pureBlack -> 0.45f
            isDark -> 0.35f
            else -> 0.55f
        },
    )
    // MiniPlayer 已被限制在侧栏右侧的内容区（见 DesktopShell.sidebarOccupiedWidthPx），
    // 侧栏不再需要为它让出底边，也不需要渐变遮罩掩盖穿到栏底的内容。
    val sidebarBottomPadding = 12.dp

    val fadeInSpec = CpMotion.effects<Float>()
    val fadeOutSpec = CpMotion.effectsFast<Float>()

    Box(
        modifier = Modifier
            .width(sidebarWidth)
            .fillMaxHeight()
            .padding(start = 12.dp, top = 8.dp, bottom = sidebarBottomPadding, end = 4.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = MaterialTheme.shapes.extraLarge,
            color = sidebarContainerColor,
            border = BorderStroke(1.dp, sidebarBorderColor),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .padding(
                        horizontal = horizontalPadding,
                        vertical = 12.dp,
                    ),
            ) {
                AnimatedContent(
                    targetState = collapsed,
                    transitionSpec = { fadeIn(fadeInSpec) togetherWith fadeOut(fadeOutSpec) },
                    label = "desktopSidebarHeaderCollapse",
                ) { isCollapsed ->
                    SidebarHeader(
                        profileName = profile?.nickname,
                        avatarUrl = profile?.avatarUrl,
                        collapsed = isCollapsed,
                        onToggleCollapse = onToggleCollapse,
                        onOpenAccount = onOpenAccount,
                        onOpenUserProfile = profile?.let { user -> { onOpenUserProfile(user) } },
                    )
                }
                Spacer(Modifier.height(if (collapsed) 8.dp else SidebarMetrics.headerGap))

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(
                        targetState = collapsed,
                        transitionSpec = { fadeIn(fadeInSpec) togetherWith fadeOut(fadeOutSpec) },
                        modifier = Modifier.fillMaxSize(),
                        label = "desktopSidebarBodyCollapse",
                    ) { isCollapsed ->
                        LazyScrollColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            autoHideScrollbar = true,
                        ) {
                            if (isCollapsed) {
                                // —— 收起态：M3E Compact Navigation Rail ——
                                items(tabs.size) { index ->
                                    val tab = tabs[index]
                                    val selected = selectedIndex == index && selectedPane is DesktopPane.Tabs
                                    val label = tab.labelOf(s.navigation)
                                    CollapsedRailItem(
                                        icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        label = label,
                                        showLabel = true,
                                        selected = selected,
                                        onClick = { onSelect(tab.key) },
                                    )
                                }

                                item { SidebarSectionDivider(compact = true) }

                                item {
                                    val isLocalFav = selectedPane is DesktopPane.LocalLibrary && selectedPane.initialTab == 3
                                    val isOnlineFav = selectedPlaylistId != null &&
                                        selectedPlaylistId == likedPlaylist?.resourceId
                                    val selected = isOnlineFav || (likedPlaylist == null && isLocalFav)
                                    CollapsedRailItem(
                                        icon = if (selected) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        label = s.navigation.likedMusic,
                                        selected = selected,
                                        isPlayingSource = isLikedPlayingSource,
                                        onClick = {
                                            likedPlaylist?.let(onOpenPlaylist) ?: onOpenLocalFavorites()
                                        },
                                    )
                                }
                                item {
                                    val selected = selectedPane is DesktopPane.LocalLibrary &&
                                        !(likedPlaylist == null && selectedPane.initialTab == 3)
                                    CollapsedRailItem(
                                        icon = if (selected) Icons.Filled.FolderOpen else Icons.Outlined.FolderOpen,
                                        label = s.navigation.localMusic,
                                        selected = selected,
                                        onClick = onOpenLocalLibrary,
                                    )
                                }
                                item {
                                    val selected = selectedPane is DesktopPane.RecentPlays
                                    CollapsedRailItem(
                                        icon = if (selected) Icons.Filled.History else Icons.Outlined.History,
                                        label = s.navigation.recentPlays,
                                        selected = selected,
                                        onClick = onOpenRecentPlays,
                                    )
                                }
                                item {
                                    val selected = selectedPane is DesktopPane.Downloads
                                    CollapsedRailItem(
                                        icon = if (selected) Icons.Filled.Download else Icons.Outlined.Download,
                                        label = s.navigation.downloads,
                                        selected = selected,
                                        badge = activeDownloadCount,
                                        onClick = onOpenDownloads,
                                    )
                                }
                                if (showMessagesEntry) {
                                    item {
                                        val selected = selectedPane is DesktopPane.Messages
                                        CollapsedRailItem(
                                            icon = if (selected) {
                                                Icons.AutoMirrored.Filled.Message
                                            } else {
                                                Icons.AutoMirrored.Outlined.Message
                                            },
                                            label = s.navigation.messages,
                                            selected = selected,
                                            onClick = onOpenMessages,
                                        )
                                    }
                                }

                                if (shownPlaylists.isNotEmpty()) {
                                    item { SidebarSectionDivider(compact = true) }
                                    items(shownPlaylists.size) { index ->
                                        val playlist = shownPlaylists[index]
                                        val isPlayingSource = playingSourceId != null &&
                                            playingSourceId == playlist.resourceId
                                        CpContextMenu(items = playlistMenu(playlist)) {
                                            CollapsedRailPlaylistItem(
                                                playlist = playlist,
                                                selected = selectedPlaylistId == playlist.resourceId,
                                                isPlayingSource = isPlayingSource,
                                                onClick = { onOpenPlaylist(playlist) },
                                            )
                                        }
                                    }
                                }
                            } else {
                                // —— 展开态：M3E Expanded Navigation Rail ——
                                item { SidebarSection(s.navigation.sectionDiscover, first = true) }
                                items(tabs.size) { index ->
                                    val tab = tabs[index]
                                    val selected = selectedIndex == index && selectedPane is DesktopPane.Tabs
                                    SidebarNavItemRow(
                                        icon = tab.unselectedIcon,
                                        selectedIcon = tab.selectedIcon,
                                        label = tab.labelOf(s.navigation),
                                        selected = selected,
                                        onClick = { onSelect(tab.key) },
                                    )
                                }

                                item { SidebarSectionDivider() }

                                item { SidebarSection(s.navigation.sectionMyMusic) }
                                item {
                                    val isLocalFav = selectedPane is DesktopPane.LocalLibrary && selectedPane.initialTab == 3
                                    val isOnlineFav = selectedPlaylistId != null &&
                                        selectedPlaylistId == likedPlaylist?.resourceId
                                    SidebarNavItemRow(
                                        icon = Icons.Outlined.FavoriteBorder,
                                        selectedIcon = Icons.Filled.Favorite,
                                        label = s.navigation.likedMusic,
                                        selected = isOnlineFav || (likedPlaylist == null && isLocalFav),
                                        isPlayingSource = isLikedPlayingSource,
                                        isActivelyPlaying = isActivelyPlaying,
                                        onClick = {
                                            likedPlaylist?.let(onOpenPlaylist) ?: onOpenLocalFavorites()
                                        },
                                    )
                                }
                                item {
                                    val selected = selectedPane is DesktopPane.LocalLibrary &&
                                        !(likedPlaylist == null && selectedPane.initialTab == 3)
                                    SidebarNavItemRow(
                                        icon = Icons.Outlined.FolderOpen,
                                        selectedIcon = Icons.Filled.FolderOpen,
                                        label = s.navigation.localMusic,
                                        selected = selected,
                                        onClick = onOpenLocalLibrary,
                                    )
                                }
                                item {
                                    SidebarNavItemRow(
                                        icon = Icons.Outlined.History,
                                        selectedIcon = Icons.Filled.History,
                                        label = s.navigation.recentPlays,
                                        selected = selectedPane is DesktopPane.RecentPlays,
                                        onClick = onOpenRecentPlays,
                                    )
                                }
                                item {
                                    SidebarNavItemRow(
                                        icon = Icons.Outlined.Download,
                                        selectedIcon = Icons.Filled.Download,
                                        label = s.navigation.downloads,
                                        badge = activeDownloadCount,
                                        selected = selectedPane is DesktopPane.Downloads,
                                        onClick = onOpenDownloads,
                                    )
                                }
                                if (showMessagesEntry) {
                                    item {
                                        SidebarNavItemRow(
                                            icon = Icons.AutoMirrored.Outlined.Message,
                                            selectedIcon = Icons.AutoMirrored.Filled.Message,
                                            label = s.navigation.messages,
                                            selected = selectedPane is DesktopPane.Messages,
                                            onClick = onOpenMessages,
                                        )
                                    }
                                }

                                if (shownPlaylists.isNotEmpty()) {
                                    item { SidebarSectionDivider() }
                                    item {
                                        SidebarPlaylistsHeader(
                                            label = s.navigation.sectionMyPlaylists,
                                            totalCount = allPlaylists.size,
                                            showAllAction = allPlaylists.size > shownPlaylists.size,
                                            onOpenAll = onOpenAllPlaylists,
                                        )
                                    }
                                    items(shownPlaylists.size) { index ->
                                        val playlist = shownPlaylists[index]
                                        val isPlayingSource = playingSourceId != null &&
                                            playingSourceId == playlist.resourceId
                                        CpContextMenu(items = playlistMenu(playlist)) {
                                            SidebarPlaylistRow(
                                                playlist = playlist,
                                                selected = selectedPlaylistId == playlist.resourceId,
                                                isPlayingSource = isPlayingSource,
                                                isActivelyPlaying = isActivelyPlaying,
                                                onClick = { onOpenPlaylist(playlist) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                }

                if (showSettingsEntry) {
                    Spacer(Modifier.height(8.dp))
                    if (collapsed) {
                        CollapsedRailItem(
                            icon = if (selectedPane is DesktopPane.Settings) {
                                Icons.Filled.Settings
                            } else {
                                Icons.Outlined.Settings
                            },
                            label = s.navigation.settings,
                            selected = selectedPane is DesktopPane.Settings,
                            onClick = onOpenSettings,
                        )
                    } else {
                        SidebarNavItemRow(
                            icon = Icons.Outlined.Settings,
                            selectedIcon = Icons.Filled.Settings,
                            label = s.navigation.settings,
                            selected = selectedPane is DesktopPane.Settings,
                            onClick = onOpenSettings,
                        )
                    }
                }
            }
            CpConfirmHost(confirm)
        }
    }
}

/**
 * 侧栏选中态配色：直接用主题的 `secondaryContainer` / `onSecondaryContainer`。
 *
 * 这里曾经把 `primaryContainer` 与 `secondaryContainer` 按比例 `lerp` 成「更饱和」的
 * 自定义胶囊 —— 代价是选中色不再可预期：换种子色、换明暗、纯黑模式下都会漂，
 * 而且同一界面里其他选中态（小播放器切换钮、设置行）用的是纯 `secondaryContainer`，
 * 两处对不上。M3 已经把这一组角色定义为「低强调容器 + 同族高对比前景」，直接用即可。
 */
@Composable
private fun sidebarActiveColors(): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return scheme.secondaryContainer to scheme.onSecondaryContainer
}

/**
 * 条目状态层（hover / press）：`surfaceContainerHighest`。
 *
 * 侧栏容器是「恒定浮起」的卡片（浅色=白、深色=`surfaceContainerHigh`），
 * `surfaceContainerHighest` 在两种模式下都恰好离它一档，做状态层不会盖过选中胶囊；
 * 不用 `onSurface.copy(alpha = …)` 是为了让状态层跟着动态取色一起走。
 */
@Composable
private fun sidebarStateLayer(): Color = MaterialTheme.colorScheme.surfaceContainerHighest

/** 分组间 M3E Inset 水平分割线与上下留白（与标题留白合计 24dp 节奏）。 */
@Composable
private fun SidebarSectionDivider(compact: Boolean = false) {
    HorizontalDivider(
        modifier = Modifier.padding(
            horizontal = if (compact) 12.dp else 8.dp,
            vertical = 4.dp,
        ),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(
            alpha = if (LocalIsDarkTheme.current) 0.28f else 0.42f,
        ),
    )
}

/**
 * 侧栏分组标题：`titleSmall`（14/20 Medium）。
 *
 * 之前是 `labelMedium + SemiBold` 再压到 78% 透明度：字小、又加粗，读起来像
 * 「一条被淡化的按钮文案」而不是分组标题。M3 的分组标题就取 `titleSmall`，
 * 与条目的 `labelLarge` 同字号但字重不同，靠形状和位置区分层级。
 */
@Composable
private fun SidebarSection(label: String, first: Boolean = false) {
    CpText(
        label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = SidebarMetrics.itemHorizontal,
            end = SidebarMetrics.itemHorizontal,
            top = if (first) 0.dp else SidebarMetrics.groupTop,
            bottom = SidebarMetrics.groupBottom,
        ),
    )
}

/**
 * 「我的歌单」分组标题行：附带简洁总数 / 全部入口。
 *
 * 入口的**可点击区 48dp、可见胶囊 32dp**：M3 的 chip 就是 32dp 高，
 * 但把点击区一起压到 32dp 会让它在鼠标下难命中，所以外层撑 48dp 命中区、
 * 内层才画胶囊。
 */
@Composable
private fun SidebarPlaylistsHeader(
    label: String,
    totalCount: Int,
    showAllAction: Boolean,
    onOpenAll: () -> Unit,
) {
    val s = cpStrings()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SidebarMetrics.itemHorizontal,
                end = 8.dp,
                top = SidebarMetrics.groupTop,
                bottom = if (showAllAction) 0.dp else SidebarMetrics.groupBottom,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpText(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (showAllAction) {
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .hoverable(interaction)
                    .cpPressScale(interaction, 0.96f)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onOpenAll,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CpShapes.full)
                        .background(if (hovered) sidebarStateLayer() else Color.Transparent)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        totalCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = s.navigation.allPlaylists(totalCount),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * M3E 侧栏顶部：
 * - 顶行左侧锚定折叠/展开开关（展开与收起态同位置，不与桌面标题栏冲突），不再展示音源标志；
 * - 下方放置无边框色调化的个人名片胶囊（`cpNestedSurface`），支持点击切号与右键查看个人主页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SidebarHeader(
    profileName: String?,
    avatarUrl: String?,
    collapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    onOpenUserProfile: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val isDark = LocalIsDarkTheme.current
    val accountMenuItems = remember(onOpenUserProfile, onOpenAccount, s) {
        buildList {
            if (onOpenUserProfile != null) {
                add(
                    CpContextMenuItem(
                        s.navigation.viewProfile,
                        Icons.Filled.Person,
                        onClick = onOpenUserProfile,
                    ),
                )
            }
            add(
                CpContextMenuItem(
                    s.navigation.switchAccount,
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    onClick = onOpenAccount,
                ),
            )
        }
    }

    if (collapsed) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.End),
                tooltip = { PlainTooltip { CpText(s.navigation.expandSidebar) } },
                state = rememberTooltipState(),
            ) {
                IconButton(
                    onClick = onToggleCollapse,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Filled.Menu,
                        contentDescription = s.navigation.expandSidebar,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(SidebarMetrics.iconSize),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.End),
                tooltip = { PlainTooltip { CpText(profileName ?: s.navigation.account) } },
                state = rememberTooltipState(),
            ) {
                val avatarInteraction = remember { MutableInteractionSource() }
                val avatarButton: @Composable () -> Unit = {
                    // 48dp 命中区套 40dp 头像：M3 要求可点击区 ≥48dp，
                    // ripple 裁圆到 48dp，视觉上仍是那颗 40dp 的头像。
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .cpPressScale(avatarInteraction, 0.94f)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = avatarInteraction,
                                indication = androidx.compose.material3.ripple(),
                                onClick = onOpenAccount,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        SidebarAvatar(avatarUrl = avatarUrl, sizeDp = 40)
                    }
                }
                if (onOpenUserProfile != null) {
                    CpContextMenu(items = accountMenuItems) {
                        avatarButton()
                    }
                } else {
                    avatarButton()
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                tooltip = { PlainTooltip { CpText(s.navigation.collapseSidebar) } },
                state = rememberTooltipState(),
            ) {
                IconButton(
                    onClick = onToggleCollapse,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.MenuOpen,
                        contentDescription = s.navigation.collapseSidebar,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(SidebarMetrics.iconSize),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        val cardInteraction = remember { MutableInteractionSource() }
        val cardHovered by cardInteraction.collectIsHoveredAsState()
        val cardPressed by cardInteraction.collectIsPressedAsState()
        val rawCorner by animateDpAsState(
            targetValue = if (cardPressed) {
                SidebarMetrics.cornerPressed
            } else {
                SidebarMetrics.cornerCard
            },
            animationSpec = CpMotion.spatialFast(),
            label = "sidebarAccountCardCorner",
        )
        val cardShape = RoundedCornerShape(rawCorner.coerceAtLeast(0.dp))
        val cardColor by animateColorAsState(
            targetValue = when {
                cardHovered -> MaterialTheme.colorScheme.secondaryContainer.copy(
                    alpha = if (isDark) 0.55f else 0.48f,
                )
                else -> cpNestedSurface()
            },
            animationSpec = CpMotion.effects(),
            label = "sidebarAccountCardColor",
        )
        val arrowShiftPx = with(LocalDensity.current) { 2.dp.roundToPx() }
        val arrowOffsetX by animateIntAsState(
            targetValue = if (cardHovered) arrowShiftPx else 0,
            animationSpec = CpMotion.spatialFast(),
            label = "sidebarAccountArrowOffset",
        )
        val subtitleText = when {
            profileName != null && cardHovered -> s.navigation.profileOrSwitchHint
            profileName != null -> s.navigation.switchAccount
            else -> s.navigation.switchAccountHint
        }
        val subtitleColor by animateColorAsState(
            targetValue = if (cardHovered) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            animationSpec = CpMotion.effects(),
            label = "sidebarAccountSubtitleColor",
        )

        val cardContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .hoverable(cardInteraction)
                    .cpPressScale(cardInteraction, 0.98f)
                    .clip(cardShape)
                    .background(cardColor)
                    .clickable(
                        interactionSource = cardInteraction,
                        indication = androidx.compose.material3.ripple(),
                        onClick = onOpenAccount,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SidebarAvatar(avatarUrl = avatarUrl, sizeDp = 40)
                Spacer(Modifier.width(SidebarMetrics.iconLabelGap))
                Column(Modifier.weight(1f)) {
                    CpText(
                        profileName ?: s.navigation.musicSpace,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    CpText(
                        subtitleText,
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = if (cardHovered) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    },
                    modifier = Modifier
                        .size(20.dp)
                        .offset { IntOffset(arrowOffsetX, 0) },
                )
            }
        }

        if (onOpenUserProfile != null) {
            CpContextMenu(items = accountMenuItems) {
                cardContent()
            }
        } else {
            cardContent()
        }
    }
}

@Composable
private fun SidebarAvatar(avatarUrl: String?, sizeDp: Int) {
    if (!avatarUrl.isNullOrBlank()) {
        AsyncImage(
            model = rememberCoverImageRequest(avatarUrl, targetPx = 128),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(sizeDp.dp).clip(CircleShape),
        )
    } else {
        Surface(
            modifier = Modifier.size(sizeDp.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size((sizeDp * 0.52f).dp),
                )
            }
        }
    }
}

/**
 * 统一的导航条目（展开态），对齐 M3 导航栏条目规格：
 * - 高 56dp、图标 24dp、图标与文字间距 12dp、水平内边距 16dp；
 * - 选中：`secondaryContainer` 胶囊（28dp = 条目高度一半，即全圆）+ `onSecondaryContainer`，
 *   图标从 Outlined 换成 Filled；
 * - 未选中：透明底 + `onSurfaceVariant`；hover 铺一层 `surfaceContainerHighest` 状态层；
 * - 按压：形状从 16dp 收到 12dp 再弹回，叠加 `cpPressScale` 的微缩。
 *
 * 语义走 `selectable(role = Role.Tab)`：读屏能读到「标签页 / 已选中」，
 * 旧版是纯 `clickable`，只有文字、没有选中状态。
 */
@Composable
private fun SidebarNavItemRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    badge: Int = 0,
    selectedIcon: ImageVector = icon,
    isPlayingSource: Boolean = false,
    isActivelyPlaying: Boolean = false,
) {
    val isDark = LocalIsDarkTheme.current
    val (activeContainer, activeContent) = sidebarActiveColors()
    val stateLayer = sidebarStateLayer()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()

    val rawCorner by animateDpAsState(
        targetValue = when {
            pressed -> SidebarMetrics.cornerPressed
            selected -> SidebarMetrics.cornerSelected
            else -> SidebarMetrics.cornerRest
        },
        animationSpec = CpMotion.spatialFast(),
        label = "sidebarNavItemCorner",
    )
    val itemShape = RoundedCornerShape(rawCorner.coerceAtLeast(0.dp))
    val containerColor by animateColorAsState(
        targetValue = when {
            selected -> activeContainer
            hovered || pressed -> stateLayer
            else -> Color.Transparent
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarNavItemContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected -> activeContent
            isPlayingSource -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarNavItemContent",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = SidebarMetrics.itemGap)
            .height(SidebarMetrics.itemHeight)
            .clip(itemShape)
            .background(containerColor)
            .hoverable(interactionSource)
            .cpPressScale(interactionSource, 0.98f)
            // 选中/状态色已经由 containerColor 画在这一层，外层再挂 ripple 会在胶囊上
            // 多叠一层状态色，看起来就是「两层选中」。按压反馈交给 cpPressScale。
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = SidebarMetrics.itemHorizontal),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) selectedIcon else icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(SidebarMetrics.iconSize),
        )
        Spacer(Modifier.width(SidebarMetrics.iconLabelGap))
        CpText(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = when {
                selected -> FontWeight.SemiBold
                isPlayingSource -> FontWeight.Medium
                else -> FontWeight.Normal
            },
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (isPlayingSource) {
            Spacer(Modifier.width(8.dp))
            CpPlayingEqualizer(
                isPlaying = isActivelyPlaying,
                barColor = if (selected) activeContent else MaterialTheme.colorScheme.primary,
                scrimColor = (if (selected) activeContent else MaterialTheme.colorScheme.primary)
                    .copy(alpha = if (isDark) 0.18f else 0.12f),
            )
        }
        if (badge > 0) {
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = CpShapes.full,
                color = MaterialTheme.colorScheme.primary,
            ) {
                CpText(
                    if (badge > 99) "99+" else badge.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * 侧栏**歌单项**（展开态），与导航条目同一节拍：高 56dp、缩略图 40dp、水平内边距 8dp。
 * - 容器 `largeIncreased`（20dp）与 `medium`（12dp）封面保持同心圆角，选中时同款全圆胶囊；
 * - 正在播放时封面形变为 `Cookie9Sided` 并叠均衡器；**未选中**但有播放源时铺一层
 *   `primaryContainer` 淡色底衬 —— 与「选中」的实色 `secondaryContainer` 区分开：
 *   一个是「正在放这张」，一个是「正开着这张」。
 */
@Composable
private fun SidebarPlaylistRow(
    playlist: PlaylistSummary,
    selected: Boolean,
    onClick: () -> Unit,
    isPlayingSource: Boolean = false,
    isActivelyPlaying: Boolean = false,
) {
    val s = cpStrings()
    val isDark = LocalIsDarkTheme.current
    val (activeContainer, activeContent) = sidebarActiveColors()
    val stateLayer = sidebarStateLayer()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()

    val rawCorner by animateDpAsState(
        targetValue = when {
            pressed -> SidebarMetrics.cornerPressed
            selected -> SidebarMetrics.cornerSelected
            else -> SidebarMetrics.cornerCard
        },
        animationSpec = CpMotion.spatialFast(),
        label = "sidebarPlaylistCorner",
    )
    val rowShape = RoundedCornerShape(rawCorner.coerceAtLeast(0.dp))
    val containerColor by animateColorAsState(
        targetValue = when {
            selected -> activeContainer
            isPlayingSource -> MaterialTheme.colorScheme.primaryContainer.copy(
                alpha = if (isDark) 0.28f else 0.34f,
            )
            hovered || pressed -> stateLayer
            else -> Color.Transparent
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarPlaylistContainer",
    )
    val titleColor by animateColorAsState(
        targetValue = when {
            selected -> activeContent
            isPlayingSource -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarPlaylistTitle",
    )
    val subtitleColor by animateColorAsState(
        targetValue = if (selected) {
            activeContent.copy(alpha = 0.80f)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarPlaylistSubtitle",
    )

    Row(
        Modifier.fillMaxWidth()
            .padding(vertical = SidebarMetrics.itemGap)
            .height(SidebarMetrics.itemHeight)
            .clip(rowShape)
            .background(containerColor)
            .hoverable(interactionSource)
            .cpPressScale(interactionSource, 0.98f)
            // 同上：containerColor 已包含选中/状态色，不再叠 ripple（避免两层高亮）。
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpMorphingPlaylistCover(
            active = isPlayingSource,
            idleShape = MaterialTheme.shapes.medium,
            modifier = Modifier.size(SidebarMetrics.playlistCover),
        ) {
            CpCoverPlaceholder(
                modifier = Modifier.fillMaxSize(),
                corner = 0.dp,
                animated = false,
            )
            if (!playlist.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(playlist.coverUrl, targetPx = 128),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(SidebarMetrics.iconLabelGap))
        Column(Modifier.weight(1f)) {
            CpText(
                playlist.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = when {
                    selected || isPlayingSource -> FontWeight.SemiBold
                    else -> FontWeight.Medium
                },
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            CpText(
                s.navigation.playlistTrackCount(playlist.trackCount),
                style = MaterialTheme.typography.labelSmall,
                color = subtitleColor,
                maxLines = 1,
            )
        }
        if (isPlayingSource) {
            Spacer(Modifier.width(8.dp))
            CpPlayingEqualizer(
                isPlaying = isActivelyPlaying,
                barColor = if (selected) activeContent else MaterialTheme.colorScheme.primary,
                scrimColor = (if (selected) activeContent else MaterialTheme.colorScheme.primary)
                    .copy(alpha = if (isDark) 0.18f else 0.12f),
            )
        }
    }
}

/**
 * 折叠态 M3 导航轨条目（`NavigationRailItem` 规格：56×32 胶囊指示器）。
 *
 * **整条都是命中区**：指示器只有 32dp 高，把 clickable 挂在它上面时实际可点击区
 * 不足 48dp（鼠标难命中、读屏框也小一号）。这里把 ripple 与选中语义放在外层 Column，
 * 指示器只负责画胶囊底 —— 与 material3 的 `NavigationRailItem` 行为一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollapsedRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    badge: Int = 0,
    isPlayingSource: Boolean = false,
    showLabel: Boolean = false,
) {
    val (activeContainer, activeContent) = sidebarActiveColors()
    val stateLayer = sidebarStateLayer()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()

    val containerColor by animateColorAsState(
        targetValue = when {
            selected -> activeContainer
            hovered || pressed -> stateLayer
            else -> Color.Transparent
        },
        animationSpec = CpMotion.effects(),
        label = "railItemContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected -> activeContent
            isPlayingSource -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effects(),
        label = "railItemContent",
    )

    val itemColumn: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = SidebarMetrics.itemGap)
                .heightIn(min = SidebarMetrics.railItemMinHeight)
                .clip(RoundedCornerShape(SidebarMetrics.cornerRest))
                .hoverable(interactionSource)
                .cpPressScale(interactionSource, 0.95f)
                // 选中/状态色只画在内层 56×32 指示胶囊上；外层若再挂 ripple，
                // hover 时会多出一层盖过胶囊的大圆角底色，看起来像「两层选中」。
                // 按压反馈由 cpPressScale + 胶囊色变化承担。
                .selectable(
                    selected = selected,
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Tab,
                    onClick = onClick,
                )
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(SidebarMetrics.railIndicatorWidth)
                    .height(SidebarMetrics.railIndicatorHeight)
                    .clip(CpShapes.full)
                    .background(containerColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = if (showLabel) null else label,
                    tint = contentColor,
                    modifier = Modifier.size(SidebarMetrics.iconSize),
                )
                if (badge > 0 || isPlayingSource) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 2.dp, end = 8.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            if (showLabel) {
                Spacer(Modifier.height(4.dp))
                CpText(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showLabel) {
        itemColumn()
    } else {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.End),
            tooltip = { PlainTooltip { CpText(label) } },
            state = rememberTooltipState(),
        ) {
            itemColumn()
        }
    }
}

/** 折叠态导航轨歌单缩略图项（48dp 胶囊 + 32dp 封面，点击区 56dp）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollapsedRailPlaylistItem(
    playlist: PlaylistSummary,
    selected: Boolean,
    isPlayingSource: Boolean,
    onClick: () -> Unit,
) {
    val s = cpStrings()
    val isDark = LocalIsDarkTheme.current
    val (activeContainer, _) = sidebarActiveColors()
    val stateLayer = sidebarStateLayer()
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pillColor by animateColorAsState(
        targetValue = when {
            selected -> activeContainer
            isPlayingSource -> MaterialTheme.colorScheme.primaryContainer.copy(
                alpha = if (isDark) 0.28f else 0.34f,
            )
            hovered -> stateLayer
            else -> Color.Transparent
        },
        animationSpec = CpMotion.effects(),
        label = "railPlaylistContainer",
    )
    val pillShape = if (selected) CpShapes.full else MaterialTheme.shapes.large

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.End),
        tooltip = {
            PlainTooltip {
                CpText("${playlist.name} · ${s.navigation.playlistTrackCount(playlist.trackCount)}")
            }
        },
        state = rememberTooltipState(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = SidebarMetrics.itemGap)
                .heightIn(min = SidebarMetrics.railItemMinHeight)
                .clip(pillShape)
                .hoverable(interactionSource)
                .cpPressScale(interactionSource, 0.95f)
                // 同上：选中色只在内层胶囊，外层不再挂 ripple，避免两层高亮。
                .selectable(
                    selected = selected,
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Tab,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(SidebarMetrics.railIndicatorWidth)
                    .height(48.dp)
                    .clip(pillShape)
                    .background(pillColor),
                contentAlignment = Alignment.Center,
            ) {
                CpMorphingPlaylistCover(
                    active = isPlayingSource,
                    idleShape = MaterialTheme.shapes.medium,
                    modifier = Modifier.size(SidebarMetrics.railPlaylistCover),
                ) {
                    CpCoverPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        corner = 0.dp,
                        animated = false,
                    )
                    if (!playlist.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = rememberCoverImageRequest(playlist.coverUrl, targetPx = 128),
                            contentDescription = playlist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                if (isPlayingSource) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 6.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

/**
 * 临时：侧栏条目的离屏渲染入口。
 *
 * 只为把 [SidebarHeader] / [SidebarSection] / [SidebarNavItemRow] / [SidebarPlaylistRow]
 * 暴露给 desktopTest —— 它们都是 private，而整条 [DesktopSidebar] 依赖 AppModel，
 * 在测试 JVM 里起不来。
 */
@Composable
internal fun SidebarRowsPreview() {
    Column(Modifier.fillMaxWidth()) {
        SidebarHeader(profileName = "听歌的人", avatarUrl = null)
        SidebarSection("我的音乐")
        SidebarNavItemRow(
            icon = Icons.Outlined.FavoriteBorder,
            selectedIcon = Icons.Filled.Favorite,
            label = "我喜欢的音乐",
            selected = false,
            onClick = {},
        )
        SidebarNavItemRow(
            icon = Icons.Outlined.History,
            selectedIcon = Icons.Filled.History,
            label = "最近播放",
            selected = true,
            onClick = {},
        )
        SidebarNavItemRow(
            icon = Icons.Outlined.Download,
            selectedIcon = Icons.Filled.Download,
            label = "下载管理",
            badge = 3,
            selected = false,
            onClick = {},
        )
        SidebarSectionDivider()
        SidebarSection("我的歌单")
        SidebarPlaylistRow(
            playlist = PlaylistSummary(1L, "深夜通勤", null, 128, null),
            selected = false,
            onClick = {},
        )
        SidebarPlaylistRow(
            playlist = PlaylistSummary(2L, "2026 年度最爱的一百首歌单合集", null, 100, null),
            selected = true,
            isPlayingSource = true,
            isActivelyPlaying = true,
            onClick = {},
        )
        SidebarPlaylistRow(
            playlist = PlaylistSummary(3L, "跑步 BPM 170", null, 42, null),
            selected = false,
            onClick = {},
        )
    }
}
