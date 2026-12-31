package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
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
import cp.player.app.ui.component.LocalWindowAdaptiveInfo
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
    /** 消息入口是否允许出现（音源支持且用户没隐藏）。 */
    showMessages: Boolean,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenUserProfile: (AppModel.UserProfile) -> Unit,
    onSelect: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onSelectDestination: (MainDestination) -> Unit,
    onOpenMessages: () -> Unit,
    onOpenAllPlaylists: () -> Unit,
    /**
     * 上报侧栏当前认得哪些歌单（含收藏夹）。右侧面板正开着的不在这批 id 里时，
     * 宿主应当把它收掉 —— 换账号 / 删除后那份歌单已经不存在了。
     */
    onSidebarPlaylistsChanged: (Set<String>) -> Unit,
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
    val showMessagesEntry = showMessages && !chromeActive
    val aiAssistantFlag by cp.player.core.flags.FeatureFlags.observe(cp.player.core.flags.FeatureFlag.AI_ASSISTANT_ENTRY).collectAsState()
    val aiConfig by cp.player.core.ai.AiConfigManager.instance.configFlow.collectAsState()
    val showAiAssistant = aiAssistantFlag && aiConfig.enabled && aiConfig.aiAssistantEnabled

    val allPlaylists = homeState.sidebarPlaylists
    val shownPlaylists = remember(allPlaylists) { allPlaylists.take(SIDEBAR_PLAYLIST_LIMIT) }
    val shownPlaylistKeys = remember(shownPlaylists) { uniqueLazyKeys(shownPlaylists) { it.resourceId } }
    val selectedPlaylistId = (selectedDestination as? MainDestination.Playlist)?.playlist?.resourceId
    val likedPlaylist = homeState.likedPlaylist
    val likedDestination = likedPlaylist?.let { MainDestination.Playlist(it) } ?: LIKED_SHORTCUT.destination
    val likedSelected = selectedDestination.id == likedDestination.id
    val isLikedPlayingSource = likedPlaylist != null && playingSourceId == likedPlaylist.resourceId

    val confirm = rememberConfirmState()

    val playlistMenu: (PlaylistSummary) -> List<CpContextMenuItem> = { playlist ->
        val owner = homeModel.isPlaylistOwner(playlist)
        val removeLabel = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist
        listOf(
            CpContextMenuItem(s.library.playAll, Icons.Filled.PlayArrow, onClick = {
                homeModel.playPlaylist(playlist, s)
            }),
            CpContextMenuItem(s.library.addToQueue, Icons.AutoMirrored.Filled.QueueMusic, onClick = {
                homeModel.queuePlaylist(playlist, s)
            }),
            CpContextMenuItem(s.library.downloadAll, Icons.Filled.Download, onClick = {
                confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                    homeModel.downloadPlaylist(playlist, s)
                }
            }),
            CpContextMenuSeparator,
            CpContextMenuItem(s.library.sharePlaylist, Icons.Filled.Share, onClick = {
                shareText(playlistShareText(playlist.resourceId, playlist.name))
            }),
            CpContextMenuSeparator,
            CpContextMenuItem(
                removeLabel,
                Icons.Filled.Delete,
                onClick = {
                    confirm.request(
                        title = removeLabel,
                        message = if (owner) {
                            s.library.deletePlaylistMessage(playlist.name)
                        } else {
                            s.library.unfavoritePlaylistMessage(playlist.name)
                        },
                        confirmLabel = if (owner) s.common.confirm else removeLabel,
                        destructive = owner,
                        onConfirm = { homeModel.deleteOrUnsubscribePlaylist(playlist, s) },
                    )
                },
                danger = true,
            ),
        )
    }

    val visiblePlaylistIds = remember(allPlaylists, likedPlaylist?.resourceId) {
        buildSet {
            allPlaylists.mapTo(this) { it.resourceId }
            likedPlaylist?.let { add(it.resourceId) }
        }
    }
    LaunchedEffect(visiblePlaylistIds) {
        onSidebarPlaylistsChanged(visiblePlaylistIds)
    }

    val sidebarScroll = rememberSmartLazyListState(routeKey = "desktop_sidebar", isContentReady = true)
    DesktopSidebarPanel(
        tabs = tabs,
        selectedDestination = selectedDestination,
        collapsed = collapsed,
        onToggleCollapse = onToggleCollapse,
        onSelect = onSelect,
        listState = sidebarScroll.listState,
        onSettings = if (chromeActive) null else onOpenSettings,
        account = {
            SidebarAccountCard(
                profileName = profile?.nickname,
                avatarUrl = profile?.avatarUrl,
                onOpenAccount = onOpenAccount,
                onOpenUserProfile = profile?.let { user -> { onOpenUserProfile(user) } },
            )
        },
    ) {
        item { SidebarSectionDivider() }

        item {
            SidebarNavItemRow(
                LIKED_SHORTCUT,
                selected = likedSelected,
                isPlayingSource = isLikedPlayingSource,
                isActivelyPlaying = isActivelyPlaying,
                onClick = { onSelectDestination(likedDestination) },
            )
        }
        item {
            SidebarNavItemRow(
                LOCAL_SHORTCUT,
                selected = selectedDestination is MainDestination.LocalLibrary && !likedSelected,
                onClick = { onSelectDestination(LOCAL_SHORTCUT.destination) },
            )
        }
        item {
            SidebarNavItemRow(
                RECENT_SHORTCUT,
                selected = selectedDestination == RECENT_SHORTCUT.destination,
                onClick = { onSelectDestination(RECENT_SHORTCUT.destination) },
            )
        }
        item {
            SidebarNavItemRow(
                DOWNLOADS_SHORTCUT,
                badge = activeDownloadCount,
                selected = selectedDestination == DOWNLOADS_SHORTCUT.destination,
                onClick = { onSelectDestination(DOWNLOADS_SHORTCUT.destination) },
            )
        }
        if (showMessagesEntry) {
            item {
                SidebarNavItemRow(
                    MESSAGES_SHORTCUT,
                    selected = selectedDestination == MESSAGES_SHORTCUT.destination,
                    onClick = onOpenMessages,
                )
            }
        }
        if (showAiAssistant) {
            item {
                SidebarNavItemRow(
                    AI_ASSISTANT_SHORTCUT,
                    selected = selectedDestination == AI_ASSISTANT_SHORTCUT.destination,
                    onClick = { onSelectDestination(AI_ASSISTANT_SHORTCUT.destination) },
                )
            }
        }

        item {
            SidebarListeningOverviewCard(
                todayDuration = formatDurationCompact(insightsSummary.todayMs, s),
                totalDuration = formatDurationCompact(insightsSummary.totalMs, s),
                streakDays = insightsSummary.currentStreak,
                selected = selectedDestination is MainDestination.Insights,
                onClick = { onSelectDestination(INSIGHTS_SHORTCUT.destination) },
            )
        }

        // 无在线歌单时不保留悬空的分组标题和分隔线。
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
            items(shownPlaylists.size, key = { shownPlaylistKeys[it] }) { index ->
                val playlist = shownPlaylists[index]
                CpContextMenu(items = playlistMenu(playlist)) {
                    SidebarPlaylistRow(
                        playlist = playlist,
                        selected = selectedPlaylistId == playlist.resourceId,
                        isPlayingSource = playingSourceId == playlist.resourceId,
                        isActivelyPlaying = isActivelyPlaying,
                        onClick = { onSelectDestination(MainDestination.Playlist(playlist)) },
                    )
                }
            }
        }
    }
    CpConfirmHost(confirm)
}

/** 将后端状态和窗口布局分离，主导航、滚动与边界绘制都按实际窗口约束测量。 */
@Composable
internal fun DesktopSidebarPanel(
    tabs: List<TabItem>,
    selectedDestination: MainDestination,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onSelect: (String) -> Unit,
    listState: LazyListState,
    account: @Composable () -> Unit,
    onSettings: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val expandedWidth = SidebarMetrics.expandedWidthFor(
        LocalWindowAdaptiveInfo.current?.windowSizeClass,
        LocalDensity.current.fontScale,
    )
    val targetWidth = if (collapsed) SidebarMetrics.collapsedWidth else expandedWidth
    val rawSidebarWidth by animateDpAsState(
        targetValue = targetWidth,
        animationSpec = CpMotion.spatial(),
        label = "desktopSidebarWidth",
    )
    // 弹簧回弹不能小于原生导航轨。展开端切换宽度时，已经可见的标签保持清晰。
    val sidebarWidth = rawSidebarWidth.coerceAtLeast(SidebarMetrics.collapsedWidth)
    val widthSpan = expandedWidth - SidebarMetrics.collapsedWidth
    val collapseProgress = ((sidebarWidth - SidebarMetrics.collapsedWidth) / widthSpan).coerceIn(0f, 1f)
    // 根层 MiniPlayer 横跨整窗且绘制在页面之上，靠这个宽度把自己限制在内容区，
    // 不再压住 rail 的歌单与设置项。展开 / 折叠动画期间逐帧发布，避免两者错位。
    val densityForSidebarWidth = LocalDensity.current
    SideEffect {
        val px = with(densityForSidebarWidth) { sidebarWidth.toPx() }
        // 量化到 8px 再发布：动画期间每帧写一次，会让读它的 App / 标题栏 / MiniPlayer
        // 每帧重组（MiniPlayer 尤其重，它自己还有一层 animateDpAsState 在追）。
        // 8px 粒度把写入次数降到约 1/8，而让位边界与标题栏那条 1dp 线看不出跳。
        DesktopShell.sidebarOccupiedWidthPx = if (sidebarWidth == targetWidth) px else (px / 8f).toInt() * 8f
    }
    DisposableEffect(Unit) {
        onDispose { DesktopShell.sidebarOccupiedWidthPx = 0f }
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

    Box(
        modifier = Modifier
            // 背景延伸到系统区，内容避让开孔与手势条。桌面系统边距为零。
            .cpLiquidGlass(preset = LiquidGlassPreset.Chrome)
            .background(sidebarContainerColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .width(sidebarWidth)
            .fillMaxHeight()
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
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            CompositionLocalProvider(
                LocalKeyboardScrollPriority provides KeyboardScrollPriority.SIDEBAR,
                LocalSidebarProgress provides collapseProgress,
                LocalSidebarExpandedWidth provides expandedWidth,
            ) {
                Column(Modifier.fillMaxSize().clipToBounds().padding(vertical = 8.dp)) {
                    SidebarHeader(progress = collapseProgress, onToggleCollapse = onToggleCollapse)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyScrollColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().selectableGroup(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            autoHideScrollbar = true,
                            // 玻璃背景不能用不透明的遮罩，否则滚动时会露出一条黑边。
                            topScrimColor = sidebarContainerColor.takeUnless { liquidGlass },
                            topScrimHeight = 10.dp + 8.dp * collapseProgress,
                            bottomScrimColor = sidebarContainerColor.takeUnless { liquidGlass },
                            bottomScrimHeight = 10.dp + 8.dp * collapseProgress,
                        ) {
                            item { account() }
                            items(tabs.size, key = { "tab:${tabs[it].key}" }) { index ->
                                val tab = tabs[index]
                                val selected = selectedDestination.id == tab.destination.id
                                SidebarPrimaryItem(
                                    expanded = !collapsed,
                                    railWidth = sidebarWidth,
                                    tab = tab,
                                    selected = selected,
                                    onClick = { onSelect(tab.key) },
                                )
                            }

                            content()
                        }
                    }
                    // 平板没有桌面标题栏。固定在轨道下方，长歌单也不会把设置推到屏外。
                    if (onSettings != null) {
                        SidebarSectionDivider()
                        SidebarNavItemRow(
                            RAIL_SETTINGS,
                            selected = selectedDestination is MainDestination.Settings,
                            onClick = onSettings,
                        )
                    }
                }
            }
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
            SidebarCorner(Modifier.align(Alignment.TopEnd), sidebarContainerColor, sidebarBorderColor)
        }
        if (bottomShellCornerActive) {
            SidebarCorner(Modifier.align(Alignment.BottomEnd), sidebarContainerColor, sidebarBorderColor, bottom = true)
        }
    }
}

/** 标题栏与贴边播放器共享同一内角，底端沿水平中线翻转。 */
@Composable
private fun SidebarCorner(modifier: Modifier, fill: Color, border: Color, bottom: Boolean = false) {
    Canvas(modifier.offset(x = CpShellCornerRadius).size(CpShellCornerRadius)) {
        val radius = size.width
        val edge = if (bottom) radius else 0f
        val bounds = Rect(0f, -edge, radius * 2f, radius * 2f - edge)
        val start = if (bottom) 90f else 270f
        val sweep = if (bottom) 90f else -90f
        val quarter = Path().apply {
            moveTo(0f, edge)
            lineTo(radius, edge)
            arcTo(bounds, start, sweep, forceMoveTo = false)
            close()
        }
        drawPath(quarter, fill)
        drawArc(
            color = border,
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = bounds.topLeft,
            size = bounds.size,
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}
