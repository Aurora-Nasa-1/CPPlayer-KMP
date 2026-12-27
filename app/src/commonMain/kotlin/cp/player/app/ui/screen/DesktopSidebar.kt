package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import cp.player.app.ui.component.CpShellCornerRadius
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LiquidGlassPreset
import cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive
import cp.player.app.ui.component.LocalLiquidGlassEnabled
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.cpLiquidGlass
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.model.HomeScreenModel
import cp.player.app.ui.navigation.MainDestination
import cp.player.app.ui.navigation.compositionModel
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.LocalPureBlack
import cp.player.app.ui.theme.cpChromeSurface
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardScrollPriority
import cp.player.core.model.DownloadStatus
import cp.player.core.music.PlaylistSummary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val SIDEBAR_PLAYLIST_LIMIT = 8

/**
 * 桌面宽屏 M3 Expressive 可折叠导航面板（`WideNavigationRail` 形态）：
 * - **贴窗口左边缘**：零 gutter、零圆角、无描边，与标题栏同取 chrome 档（[cpChromeSurface]），
 *   右侧 1dp 分隔线是它与内容区之间唯一的边界。桌面端左边缘是一条「无限宽」的命中区，
 *   gutter 会把它变成点不中的死区；而且 28dp 圆角 + 四周留白会让侧栏比窗口矮一截，
 *   与标题栏、底栏错位成三个色块 —— 那套形态属于**临时**抽屉（modal drawer），
 *   常驻侧栏用它在 M3 里没有对应物；
 * - 顶部遵循 M3E 结构：左上角固定位置折叠开关 + 无边框色调化账号名片胶囊；
 * - 导航项统一采用 M3E 胶囊指示器（按压微形变 + Outlined/Filled 图标切换 + 高对比强调色）
 *   —— 表达力留在条目与动效上，容器本身保持稳定矩形；
 * - 「我的歌单」采用同心圆角（`largeIncreased` 20dp 容器 + `medium` 12dp 封面），正在播放时
 *   封面形变为 `Cookie9Sided` 并附带动态均衡器波纹；
 * - 滚动内容直通底边（MiniPlayer 已按 `DesktopShell.sidebarOccupiedWidthPx` 让位），
 *   纤细悬浮滚动条悬停/滚动时渐显。
 */
@Composable
internal fun DesktopSidebar(
    tabs: List<TabItem>,
    selectedDestination: MainDestination,
    /** 内容区当前栈深度：壳层顶栏是否可见取决于它（见 showMessagesEntry）。 */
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
    onOpenInsights: () -> Unit = {},
    /**
     * 上报侧栏当前认得哪些歌单（含收藏夹）。右侧面板正开着的不在这批 id 里时，
     * 宿主应当把它收掉 —— 换账号 / 删除后那份歌单已经不存在了。
     */
    onSidebarPlaylistsChanged: (Set<String>) -> Unit = {},
) {
    val profile by AppModel.userProfileFlow.collectAsState()
    val insightsSummary by AppModel.insightsSummaryFlow.collectAsState()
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
    val selectedPlaylistId = (selectedDestination as? MainDestination.Playlist)?.playlist?.resourceId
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
            // 危险区（删除 / 取消收藏）与分享分开：分享是无副作用动作，
            // 删除带确认框，分组间多留一道呼吸，避免手滑点错。
            add(CpContextMenuSeparator)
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
        val px = with(densityForSidebarWidth) { sidebarWidth.toPx() }
        // 量化到 8px 再发布：动画期间每帧写一次，会让读它的 App / 标题栏 / MiniPlayer
        // 每帧重组（MiniPlayer 尤其重，它自己还有一层 animateDpAsState 在追）。
        // 8px 粒度把写入次数降到约 1/8，而让位边界与标题栏那条 1dp 线看不出跳。
        DesktopShell.sidebarOccupiedWidthPx = (px / 8f).toInt() * 8f
    }
    DisposableEffect(Unit) {
        onDispose { DesktopShell.sidebarOccupiedWidthPx = 0f }
    }
    // ⚠️ 不做插值：这是个**每帧变化**的量，一插值就等于让整棵侧栏（含 Lazy 里的每一行）
    // 每帧重组一次 —— 展开 / 折叠卡顿的主因之一。两档只差 4dp，离散切换肉眼看不出来，
    // 因为同一时间内容本身在做交叉淡化。
    val horizontalPadding = if (collapsed) {
        SidebarMetrics.contentHorizontalCollapsed
    } else {
        SidebarMetrics.contentHorizontalExpanded
    }

    // 外壳取 chrome 档（surfaceContainerLow，与标题栏同色），而不是卡片档：
    // 导航是背景层，浮起层留给内容卡片。取卡片色时它是整窗最亮的一块白，
    // 浅色下比内容卡还抢眼 —— 层级会整个反过来。
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val sidebarContainerColor = if (liquidGlass) {
        Color.Transparent
    } else {
        cpChromeSurface().let {
            if (customInterfaceBg) it.copy(alpha = 0.72f) else it
        }
    }
    // 贴边后这条 1dp 是侧栏与内容区之间唯一的边界，透明度比「浮卡描边」时提一档，
    // 否则分隔线会被两侧接近的明度吃掉。
    val sidebarBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(
        alpha = when {
            pureBlack -> 0.55f
            isDark -> 0.45f
            else -> 0.50f
        },
    )
    // 只有自绘标题栏在场才有「外壳内角」可言 —— 平板 / 手机版没有那条顶栏，
    // 侧栏顶上直接就是内容，硬画一段弧只会在半空里悬着一根线。
    val shellCornerActive = LocalWindowChromeActive.current
    // MiniPlayer 已被限制在侧栏右侧的内容区（见 DesktopShell.sidebarOccupiedWidthPx），
    // 侧栏不再需要为它让出底边，也不需要渐变遮罩掩盖穿到栏底的内容。
    // 贴边后连外层 bottom gutter 也一并去掉：底边直通窗口下沿，与标题栏构成完整外壳。

    // 折叠进度：0 = 收起，1 = 展开。**所有**逐帧连续的量都从它派生 ——
    // 图标与文字的间距、文字透明度、封面尺寸、「我的歌单」标题的高度、条目内边距。
    // 单一来源意味着只有一套布局在变形，不再有两套内容互相淡入淡出。
    val collapseProgress by animateFloatAsState(
        targetValue = if (collapsed) 0f else 1f,
        animationSpec = CpMotion.effects(),
        label = "desktopSidebarCollapseProgress",
    )

    // 内容宽度不再固定：宽度动画逐帧驱动约束，条目里的文字用 `weight(1f)` 自然被挤到 0 ——
    // 这正是「逐帧连续」的来源（没有第二套内容，也就不需要固定宽度去躲重排）。

    Box(
        modifier = Modifier
            .width(sidebarWidth)
            .fillMaxHeight()
            // 贴窗口左边缘：不留 gutter。桌面端左边缘是一条「无限宽」的命中区，
            // 留白会把它变成点不中的死区（Fitts），也避免侧栏比窗口矮一截、
            // 与标题栏和底栏错位成三个色块。
            .cpLiquidGlass(preset = LiquidGlassPreset.Chrome)
            .background(sidebarContainerColor)
            // 抬一层：右上角那个「外壳内角」要画到侧栏**外面**的一小格里（见下方 Canvas），
            // 而 Row 里侧栏排在内容区前面，不抬 z 就会被 Scaffold 盖掉。
            .zIndex(1f),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            // 常驻导航用矩形：M3 里只有临时抽屉（modal drawer）才有圆角，
            // `WideNavigationRail` / `NavigationDrawer` 都是贴边直角面板。
            shape = RectangleShape,
            color = Color.Transparent,
        ) {
            Column(
                modifier = Modifier
                    // 宽度跟随外层的宽度动画：约束逐帧变化，条目里的 `weight(1f)` 文字
                    // 因此逐帧收窄 / 展开。没有固定的两档宽度，也就没有「切换那一帧被压扁」。
                    .fillMaxSize()
                    .clipToBounds()
                    .padding(
                        horizontal = horizontalPadding,
                        vertical = 12.dp,
                    ),
            ) {
                SidebarHeader(
                    profileName = profile?.nickname,
                    avatarUrl = profile?.avatarUrl,
                    progress = collapseProgress,
                    onToggleCollapse = onToggleCollapse,
                    onOpenAccount = onOpenAccount,
                    onOpenUserProfile = profile?.let { user -> { onOpenUserProfile(user) } },
                )
                Spacer(Modifier.height(8.dp + (SidebarMetrics.headerGap - 8.dp) * collapseProgress))

                CompositionLocalProvider(
                    LocalKeyboardScrollPriority provides KeyboardScrollPriority.SIDEBAR,
                    LocalSidebarProgress provides collapseProgress,
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val sidebarScroll = rememberSmartLazyListState(
                            routeKey = "desktop_sidebar",
                            isContentReady = true,
                        )
                        LazyScrollColumn(
                            state = sidebarScroll.listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            autoHideScrollbar = true,
                            // 账号下方与底部的微型羽化过渡：取侧栏自身底色（而非黑影），
                            // 仅在内容滚出视口边缘时柔和淡出，避免硬切或割裂自定义背景图，且零额外模糊开销。
                            topScrimColor = sidebarContainerColor.copy(alpha = if (customInterfaceBg) 0.88f else 0.96f),
                            topScrimHeight = 10.dp + 8.dp * collapseProgress,
                            bottomScrimColor = sidebarContainerColor.copy(alpha = if (customInterfaceBg) 0.88f else 0.96f),
                            bottomScrimHeight = 10.dp + 8.dp * collapseProgress,
                        ) {
                            // 单一列表：折叠与展开**共用同一套条目**。
                            // 间距、文字透明度、封面尺寸、标题高度都由 LocalSidebarProgress
                            // 逐帧驱动，不再有「两套内容交叉淡化」—— 所以看不见东西消失或出现。
                            items(tabs.size) { index ->
                                val tab = tabs[index]
                                val selected = selectedDestination.id == tab.destination.id
                                SidebarNavItemRow(
                                    icon = tab.unselectedIcon,
                                    selectedIcon = tab.selectedIcon,
                                    label = tab.labelOf(s.navigation),
                                    selected = selected,
                                    onClick = { onSelect(tab.key) },
                                )
                            }

                            item { SidebarSectionDivider() }

                            item {
                                val isLocalFav = selectedDestination is MainDestination.LocalLibrary &&
                                    selectedDestination.initialTab == 3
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
                                val selected = selectedDestination is MainDestination.LocalLibrary &&
                                    !(likedPlaylist == null && selectedDestination.initialTab == 3)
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
                                    selected = selectedDestination is MainDestination.RecentPlays,
                                    onClick = onOpenRecentPlays,
                                )
                            }
                            item {
                                SidebarNavItemRow(
                                    icon = Icons.Outlined.Download,
                                    selectedIcon = Icons.Filled.Download,
                                    label = s.navigation.downloads,
                                    badge = activeDownloadCount,
                                    selected = selectedDestination is MainDestination.Downloads,
                                    onClick = onOpenDownloads,
                                )
                            }
                            if (showMessagesEntry) {
                                item {
                                    SidebarNavItemRow(
                                        icon = Icons.AutoMirrored.Outlined.Message,
                                        selectedIcon = Icons.AutoMirrored.Filled.Message,
                                        label = s.navigation.messages,
                                        selected = selectedDestination is MainDestination.Messages,
                                        onClick = onOpenMessages,
                                    )
                                }
                            }

                            item {
                                SidebarListeningOverviewCard(
                                    todayDuration = formatDurationCompact(insightsSummary.todayMs, s),
                                    totalDuration = formatDurationCompact(insightsSummary.totalMs, s),
                                    streakDays = insightsSummary.currentStreak,
                                    progress = collapseProgress,
                                    onClick = onOpenInsights,
                                )
                            }

                            // 资料尚未恢复（切源瞬间）时列表为空，先把分区标题留住，
                            // 避免整块凭空消失再跳回来；列表本身无数据时不绘制任何行。
                            if (shownPlaylists.isNotEmpty() || (profile == null && likedPlaylist == null)) {
                                item { SidebarSectionDivider() }
                                item {
                                    SidebarPlaylistsHeader(
                                        label = s.navigation.sectionMyPlaylists,
                                        totalCount = allPlaylists.size,
                                        showAllAction = allPlaylists.size > shownPlaylists.size,
                                        onOpenAll = onOpenAllPlaylists,
                                        // 折叠态这一行**高度收到 0**（不是靠 alpha 藏起来）：
                                        // 列表因此是连续收起的，不会「凭空多出一行 / 少一行」。
                                        modifier = Modifier
                                            .height(48.dp * collapseProgress)
                                            .alpha(collapseProgress)
                                            .clipToBounds(),
                                    )
                                }
                                val shownPlaylistKeys = uniqueLazyKeys(shownPlaylists) { it.resourceId }
                                items(shownPlaylists.size, key = { shownPlaylistKeys[it] }) { index ->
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

                if (showSettingsEntry) {
                    Spacer(Modifier.height(8.dp))
                    SidebarNavItemRow(
                        icon = Icons.Outlined.Settings,
                        selectedIcon = Icons.Filled.Settings,
                        label = s.navigation.settings,
                        selected = selectedDestination is MainDestination.Settings,
                        onClick = onOpenSettings,
                    )
                }
            }
            CpConfirmHost(confirm)
        }
        // 侧栏与内容区之间唯一的边界。画在 Surface 之后（同级、后绘制在上层），
        // 所以不会被内容 Column 的内边距吃掉，也不随折叠宽度动画抖动。
        // 顶部与（贴边底栏开启时的）底部各让出内角半径：竖线两端要接在圆弧的终点上 ——
        // 直插进圆角里会留一小段硬边，那条 1dp 的直线就会从优雅的弧里「穿」出来。
        val bottomShellCornerActive = shellCornerActive && DesktopShell.isDockedDesktopMiniPlayerVisible
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(
                    top = if (shellCornerActive) CpShellCornerRadius else 0.dp,
                    bottom = if (bottomShellCornerActive) CpShellCornerRadius else 0.dp,
                )
                .width(1.dp)
                .background(sidebarBorderColor),
        )
        if (shellCornerActive) {
            // 外壳内角（inverted corner）：内容区左上角的四分之一圆被外壳色「咬」掉，
            // 标题栏的底边与侧栏的右边于是不是硬直角相交，而是经这段圆弧转折 ——
            // 视觉上标题栏与侧栏仍是同一块外壳，只是内角被磨圆了。
            //
            // 本格画在侧栏**之外**（x ∈ [自身宽, 自身宽 + r]），靠上面的 zIndex 压在内容区之上。
            // 圆心就落在角点上（本格左上角）：弧从 (r, 0) 走到 (0, r)，
            // 恰好接住标题栏那条水平线的左端与侧栏那条竖线的上端，三条线段拼成同一个转折。
            Canvas(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = CpShellCornerRadius)
                    .size(CpShellCornerRadius),
            ) {
                val radius = size.width
                val quarter = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(radius, 0f)
                    // 圆心必须在格子的**右下角** (r, r)：弧从 (r, 0) 走到 (0, r)，凸向角点。
                    // 圆心若放在角点 (0, 0)，得到的是另一条弧 —— 边界被鼓进内容区，
                    // 角落看起来是「凹」进去的一块，正是「圆角反了」的那种观感。
                    arcTo(
                        rect = Rect(0f, 0f, radius * 2f, radius * 2f),
                        startAngleDegrees = 270f,
                        sweepAngleDegrees = -90f,
                        forceMoveTo = false,
                    )
                    close()
                }
                // 圆盘填外壳色：把内容区的直角削掉，剩下的就是「外壳包住内容」。
                drawPath(quarter, sidebarContainerColor)
                // 弧线画在与分隔线同一档的 1dp 上，转折处才不会粗细跳一下。
                drawArc(
                    color = sidebarBorderColor,
                    startAngle = 270f,
                    sweepAngle = -90f,
                    useCenter = false,
                    topLeft = Offset(0f, 0f),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
        if (bottomShellCornerActive) {
            // 底部外壳内角：与上方对称，使贴边底栏的顶边与侧栏右缘以 6dp 圆弧融合（╰）。
            Canvas(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = CpShellCornerRadius)
                    .size(CpShellCornerRadius),
            ) {
                val radius = size.width
                val quarter = Path().apply {
                    moveTo(0f, radius)
                    lineTo(radius, radius)
                    arcTo(
                        rect = Rect(0f, -radius, radius * 2f, radius),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    close()
                }
                drawPath(quarter, sidebarContainerColor)
                drawArc(
                    color = sidebarBorderColor,
                    startAngle = 90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(0f, -radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
    }
}
