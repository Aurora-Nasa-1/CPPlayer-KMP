package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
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
import androidx.compose.foundation.layout.requiredWidth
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
import androidx.compose.material3.ripple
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import cp.player.app.ui.component.CpShellCornerRadius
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
import cp.player.app.ui.theme.cpChromeSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardScrollPriority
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

    /**
     * 展开态总宽 240dp（M3E 展开导航栏 220–260dp 档）。
     *
     * 悬浮卡片时代这里写 256，外面再扣掉 12+4 的 gutter，条目实际宽 216；
     * 贴边后不再有 gutter，写 240 才能让条目宽度与改造前**完全一致** ——
     * 换外壳不该顺带改变内容密度。
     */
    val expandedWidth = 240.dp

    /**
     * 折叠态总宽 80dp：M3 导航轨标准宽度。
     *
     * 悬浮卡片时代是 88（80 + 两侧各 4dp 呼吸），贴边后那 4dp 没有意义 ——
     * 左边就是窗口边缘，右侧由 1dp 分隔线收边。80dp 内条目撑满可用宽，
     * 56dp 指示器居中 ⇒ 两侧各 12dp，与 `NavigationRail` 一致。
     */
    val collapsedWidth = 80.dp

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

    /**
     * 内容区水平内边距。
     *
     * ⚠️ 折叠态刻意与展开态**取同一个值**：折叠内容宽 = 80 − 24 = 56，正好等于 56dp 指示器，
     * 图标中心落在 12 + 28 = 40dp —— 与展开态的 12 + 16 + 12 = 40dp **完全重合**。
     * 两档要是差 4dp，切换时整列会横向跳一下，「边距不同、过渡不干净」说的就是这一下。
     */
    val contentHorizontalExpanded = 12.dp
    val contentHorizontalCollapsed = 12.dp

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
    val sidebarContainerColor = cpChromeSurface()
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

    // 展开 / 折叠共用转场：**同步交叉淡化**，不留空档。
    //
    // 上一版为了躲「两套文字叠成重影」把进出错开了 80ms，代价是中间整块闪一下空 ——
    // 那本身就是「东西消失又出现」。现在前提变了：折叠态不挂第二套文字
    // （`showLabel = false`），而且两档的内边距统一、图标 / 头像 / 封面的中心完全重合
    // （见 `contentHorizontalCollapsed` 的说明），所以两套内容可以同时淡化 ——
    // 叠在一起的部分位置一致，看得见的变化只有「文字在长出来 / 收回去」。
    val collapseTransition: AnimatedContentTransitionScope<Boolean>.() -> ContentTransform = {
        fadeIn(tween(durationMillis = 180))
            .togetherWith(fadeOut(tween(durationMillis = 180)))
            // 尺寸动画交给外层那条宽度动画；这里再动一次只会两头拉扯、每帧多一次布局。
            .using(SizeTransform(clip = false) { _, _ -> tween(durationMillis = 0) })
    }

    // 两档下的「内容实际宽度」。外层宽度在做动画，但**内容必须保持固定尺寸** ——
    // 否则切换那一帧，旧版式会被瞬间从 240 挤到 80，文字先被压扁再淡出，
    // 就是「发现 / 我的音乐 生硬消失」的根源。固定尺寸 + 外层裁剪，看到的只是「露出多少」。
    val collapsedContentWidth = SidebarMetrics.collapsedWidth -
        SidebarMetrics.contentHorizontalCollapsed * 2
    val expandedContentWidth = SidebarMetrics.expandedWidth -
        SidebarMetrics.contentHorizontalExpanded * 2

    Box(
        modifier = Modifier
            .width(sidebarWidth)
            .fillMaxHeight()
            // 贴窗口左边缘：不留 gutter。桌面端左边缘是一条「无限宽」的命中区，
            // 留白会把它变成点不中的死区（Fitts），也避免侧栏比窗口矮一截、
            // 与标题栏和底栏错位成三个色块。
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
            color = sidebarContainerColor,
        ) {
            Column(
                modifier = Modifier
                    // 容器宽度跟随外层的宽度动画，只负责「裁剪露出多少」；
                    // 两套内容各自的**固定宽度**由下面 AnimatedContent 里的 requiredWidth 给出，
                    // 这样切换时内容不会被父约束压扁、文字也不会重新折行。
                    .fillMaxSize()
                    .clipToBounds()
                    .padding(
                        horizontal = horizontalPadding,
                        vertical = 12.dp,
                    ),
            ) {
                AnimatedContent(
                    targetState = collapsed,
                    transitionSpec = collapseTransition,
                    label = "desktopSidebarHeaderCollapse",
                ) { isCollapsed ->
                    // ⚠️ 只锁宽度，**不要** `fillMaxHeight()`：这里在 Column 里，
                    // 一填满高度就会吃掉整列，下面 `weight(1f)` 的滚动区被挤成 0 —— 内容全没。
                    Box(
                        Modifier.requiredWidth(
                            if (isCollapsed) collapsedContentWidth else expandedContentWidth,
                        ),
                    ) {
                        SidebarHeader(
                            profileName = profile?.nickname,
                            avatarUrl = profile?.avatarUrl,
                            collapsed = isCollapsed,
                            onToggleCollapse = onToggleCollapse,
                            onOpenAccount = onOpenAccount,
                            onOpenUserProfile = profile?.let { user -> { onOpenUserProfile(user) } },
                        )
                    }
                }
                Spacer(Modifier.height(if (collapsed) 8.dp else SidebarMetrics.headerGap))

                CompositionLocalProvider(LocalKeyboardScrollPriority provides KeyboardScrollPriority.SIDEBAR) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(
                        targetState = collapsed,
                        transitionSpec = collapseTransition,
                        modifier = Modifier.fillMaxSize(),
                        label = "desktopSidebarBodyCollapse",
                    ) { isCollapsed ->
                        LazyScrollColumn(
                            modifier = Modifier
                                .requiredWidth(
                                    if (isCollapsed) collapsedContentWidth else expandedContentWidth,
                                )
                                .fillMaxHeight(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            autoHideScrollbar = true,
                            // 账号下方的投影改由**滚动位置**驱动：只有内容确实滚到账号卡片
                            // 底下（被截断）时才浮现，滚回顶部就淡掉。静止时是一条干净的边 ——
                            // 「那个东西被压住了」这一下才是「账号浮在内容之上」的线索，
                            // 常驻一条黑边只会让人觉得那里本来就有个色块。
                            topScrimColor = Color.Black.copy(alpha = if (isDark) 0.34f else 0.08f),
                            topScrimHeight = if (isCollapsed) 6.dp else 12.dp,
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
                                        // ⚠️ 折叠态**不挂下方小标签**：展开态的文字在图标右侧，
                                        // 这行小字会与它形成「一上一下两套东西」，交叉淡化时交替出现 ——
                                        // 那正是用户说的「东西在消失 / 出现」。只留图标，展开时文字
                                        // 从右侧淡入，图标位置全程不动，看上去才是连续变化。
                                        // 名称仍然可达：Tooltip（鼠标悬停）+ contentDescription（读屏）。
                                        showLabel = false,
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
                                // ⚠️ 刻意不挂分组标题（「发现」「我的音乐」）：折叠态本来就没有它们，
                                // 展开 / 折叠时凭空出现、凭空消失，是转场里最跳的一下。
                                // 两组之间继续用那条 inset 分隔线交代关系。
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
        // 侧栏与内容区之间唯一的边界。画在 Surface 之后（同级、后绘制在上层），
        // 所以不会被内容 Column 的内边距吃掉，也不随折叠宽度动画抖动。
        // 顶部让出内角半径：竖线上端要接在圆弧的终点上 —— 直插进圆角里会留一小段硬边，
        // 那条 1dp 的直线就会从优雅的弧里「穿」出来。
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(top = if (shellCornerActive) CpShellCornerRadius else 0.dp)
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
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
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
                        // hover / press 统一交给 M3 ripple；涟漪按可见胶囊裁剪，
                        // 不会盖到 48dp 命中区外圈。
                        .indication(interaction, ripple())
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
                    // 56dp 命中区（而不是 48）：折叠态整块头部高度 = 按钮 48 + 间隔 8 + 本区 56
                    // = 112dp，与展开态「按钮行 48 + 间隔 8 + 名片 56」**完全等高** ——
                    // 差 8dp 的话，切换时下面的滚动内容会整体上跳一下。
                    Box(
                        modifier = Modifier
                            .size(56.dp)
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
        // 卡片底色恒定：hover 的视觉反馈只交给 clickable 的 M3 ripple。
        // 之前这里在 hover 时把底色 anim 成 secondaryContainer（≈选中色），
        // 与 ripple 叠成两层悬停色，还让名片看起来像第三个「被选中」的条目。
        // 副标题文案 / 颜色与箭头位移仍随 cardHovered 变化，属于行为型反馈。
        val cardColor = cpNestedSurface()
        val arrowShiftPx = with(LocalDensity.current) { 2.dp.roundToPx() }
        val arrowOffsetX by animateIntAsState(
            targetValue = if (cardHovered) arrowShiftPx else 0,
            animationSpec = CpMotion.spatialFast(),
            label = "sidebarAccountArrowOffset",
        )
        // 副标题不再写「切换账号」：那一行留给身份标识 ——
        // 音频授权已激活就挂 VIP 徽标，未激活（或该能力不可用）则挂产品名 CPPlayer。
        // 切号入口本身还在：点卡片、右键菜单都能到，删掉的只是这行字。
        val vipLicense by cp.player.core.license.VipLicenseManager.licenseState.collectAsState()
        val vipActivated = vipLicense.isActivated

        val cardContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .cpPressScale(cardInteraction, 0.98f)
                    .clip(cardShape)
                    .background(cardColor)
                    .clickable(
                        interactionSource = cardInteraction,
                        indication = androidx.compose.material3.ripple(),
                        onClick = onOpenAccount,
                    )
                    // 水平内边距取 8：折叠态头像中心在 12 + 28 = 40dp，
                    // 这里 12 + 8 + 20(头像半径) = 40dp —— 两档头像同心，切换时不会横移。
                    .padding(horizontal = 8.dp, vertical = 8.dp),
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
                    if (vipActivated) {
                        SidebarVipBadge()
                    } else {
                        CpText(
                            "CPPlayer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
 * 账号卡片副标题位的身份徽标。
 *
 * 只有两档：音频授权已激活 → VIP 胶囊；否则 → 产品名（见调用点）。
 *
 * 底色刻意用 `tertiaryContainer` 而不是 `primaryContainer`：后者在导航里已经是
 * 「选中条目」的语义，挂到账号上会和左侧高亮的条目撞车，让人以为账号也是一个被选中项。
 */
@Composable
private fun SidebarVipBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Box(Modifier.padding(horizontal = 6.dp, vertical = 1.dp)) {
            CpText(
                "VIP",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * 统一的导航条目（展开态），对齐 M3 导航栏条目规格：
 * - 高 56dp、图标 24dp、图标与文字间距 12dp、水平内边距 16dp；
 * - 选中：`secondaryContainer` 胶囊（28dp = 条目高度一半，即全圆）+ `onSecondaryContainer`，
 *   图标从 Outlined 换成 Filled；
 * - 未选中：透明底 + `onSurfaceVariant`；hover / press 只叠 M3 ripple（裁剪在胶囊内），
 *   不再另画一层自定义状态层底色 —— 侧栏其它入口用的也是 ripple，避免同栏两种悬停样式；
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
    val interactionSource = remember { MutableInteractionSource() }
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
        targetValue = if (selected) activeContainer else Color.Transparent,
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
            .cpPressScale(interactionSource, 0.98f)
            // containerColor 只承载选中底色；hover / press 的视觉反馈统一交给 M3 ripple，
            // 涟漪由前面的 clip(itemShape) 裁在胶囊内，与选中胶囊完全同形。
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = ripple(),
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
    val interactionSource = remember { MutableInteractionSource() }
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
            .cpPressScale(interactionSource, 0.98f)
            // containerColor 只表达「选中 / 正在播放」，hover / press 统一走 M3 ripple。
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = ripple(),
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
    val interactionSource = remember { MutableInteractionSource() }

    val containerColor by animateColorAsState(
        targetValue = if (selected) activeContainer else Color.Transparent,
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
                .cpPressScale(interactionSource, 0.95f)
                // 整列都是命中区，但 hover / press 的涟漪只画在内层 56×32 指示胶囊上：
                // 与 M3 NavigationRailItem 一致，也不会盖出一块比胶囊更大的高亮底色。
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
                    .background(containerColor)
                    .indication(interactionSource, ripple()),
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
    val interactionSource = remember { MutableInteractionSource() }
    val pillColor by animateColorAsState(
        targetValue = when {
            selected -> activeContainer
            isPlayingSource -> MaterialTheme.colorScheme.primaryContainer.copy(
                alpha = if (isDark) 0.28f else 0.34f,
            )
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
                .cpPressScale(interactionSource, 0.95f)
                // 外层只负责命中区，hover / press 的涟漪与可见胶囊同形（见内层 indication）。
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
                    .background(pillColor)
                    .indication(interactionSource, ripple()),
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
