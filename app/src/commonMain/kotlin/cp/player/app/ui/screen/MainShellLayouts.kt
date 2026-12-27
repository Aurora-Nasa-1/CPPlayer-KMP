package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.navigation3.runtime.NavEntry
import cp.player.app.AppModel
import cp.player.app.platform.isPredictiveBackSupported
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.BottomBarHideState
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalShellTopBarScrollState
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabChrome
import cp.player.app.ui.component.ShellTopBarClaim
import cp.player.app.ui.component.ShellTopBarHost
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.component.observeBottomBarDrag
import cp.player.app.ui.navigation.AppNavKey
import cp.player.app.ui.navigation.LocalActiveTabTapNonce
import cp.player.app.ui.navigation.MainDestination
import cp.player.app.ui.navigation.MainNavDisplay
import cp.player.app.ui.navigation.MainNavState
import cp.player.app.ui.navigation.MainSwitch
import cp.player.app.ui.navigation.PageMotion
import cp.player.app.ui.navigation.ProvideMainAppNavigator
import cp.player.app.ui.navigation.cpPredictivePopTransition
import cp.player.app.ui.theme.BottomBarStyle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.rememberCpPageTransitions
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.LocalRootNavigator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopMainShell(
    tabs: List<TabItem>,
    mainNav: MainNavState,
    contentEntryProvider: (AppNavKey) -> NavEntry<AppNavKey>,
    activeTabTapNonce: Int,
    isMainScreenTop: Boolean,
    isPlayerOverlayExpanded: Boolean,
    isVerticalNav: Boolean,
    showMessages: Boolean,
    sidebarCollapsed: Boolean,
    onToggleSidebarCollapse: () -> Unit,
    onSelectTab: (MainDestination) -> Unit,
    onSelectTabByKey: (String) -> Unit,
    onSelectDestination: (MainDestination, Boolean) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMessages: () -> Unit,
    searchTabAvailable: Boolean,
    onOpenSearch: () -> Unit,
    dynamicAvailable: Boolean,
    dynamicTabAvailable: Boolean,
    onOpenDynamic: () -> Unit,
    pageTitle: String,
    shellTopBarHost: ShellTopBarHost,
    shellClaim: ShellTopBarClaim?,
    shellTopBarDrawn: Boolean,
    barScroll: TopAppBarScrollBehavior,
) {
    Row(Modifier.fillMaxSize()) {
        DesktopSidebar(
            tabs = tabs,
            selectedDestination = mainNav.currentDestination,
            showMessages = showMessages,
            collapsed = sidebarCollapsed,
            onToggleCollapse = onToggleSidebarCollapse,
            onOpenAccount = onOpenAccount,
            onOpenUserProfile = { user ->
                mainNav.push(
                    AppRoute.UserProfile(user.uid, user.nickname, user.resourceId),
                )
            },
            onSelect = onSelectTabByKey,
            onOpenSettings = onOpenSettings,
            onOpenPlaylist = { onSelectDestination(MainDestination.Playlist(it), false) },
            onOpenDownloads = { onSelectDestination(MainDestination.Downloads, false) },
            onOpenLocalLibrary = { onSelectDestination(MainDestination.LocalLibrary(0), false) },
            onOpenLocalFavorites = { onSelectDestination(MainDestination.LocalLibrary(3), false) },
            onOpenRecentPlays = { onSelectDestination(MainDestination.RecentPlays, false) },
            onOpenMessages = onOpenMessages,
            onOpenAllPlaylists = { onSelectTab(MainDestination.Library) },
            onOpenInsights = { onSelectDestination(MainDestination.Insights, false) },
            // 侧栏那份歌单列表换了内容（换账号 / 切音源 / 删除）之后，
            // 已经消失的歌单目的地连同它的栈一起收掉。
            onSidebarPlaylistsChanged = { ids -> mainNav.pruneMissingPlaylists(ids) },
        )
        CompositionLocalProvider(
            LocalShellTopBarHost provides shellTopBarHost,
        ) {
            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                    .then(
                        if (shellTopBarDrawn && shellClaim?.searchTopBar == null) {
                            Modifier.nestedScroll(barScroll.nestedScrollConnection)
                        } else {
                            Modifier
                        },
                    ),
                topBar = {
                    if (shellTopBarDrawn) AppTopBar(
                        // 与发布给桌面标题栏的是同一个值（见上面的 pageTitle），桌面端
                        // 整条顶栏会提前 return，这里只在没有窗口 chrome 时才用得上。
                        title = pageTitle,
                        claim = shellClaim,
                        scrollBehavior = null,
                        showBack = mainNav.canGoBack,
                        onBack = { mainNav.pop() },
                        onOpenSettings = onOpenSettings,
                        // 宽屏平板的「消息」与侧栏同一落点：**切目的地**（保留侧栏）。
                        onOpenMessages = onOpenMessages,
                        // 宽屏平板的账号入口与桌面标题栏语义一致：走内容区路由，侧栏保留。
                        onOpenAccount = onOpenAccount,
                        showSettingsAction = false,
                        showMessagesAction = false,
                        showSearchAction = !searchTabAvailable,
                        onOpenSearch = onOpenSearch,
                        showDynamicAction = dynamicAvailable && !dynamicTabAvailable,
                        onOpenDynamic = onOpenDynamic,
                    )
                },
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) { padding ->
                MainNavHost(
                    mainNav = mainNav,
                    entryProvider = contentEntryProvider,
                    activeTabTapNonce = activeTabTapNonce,
                    backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                    isVerticalNav = isVerticalNav,
                    isDesktopRoute = true,
                    modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RailMainShell(
    isTablet: Boolean,
    routeOnTop: Boolean,
    tabs: List<TabItem>,
    selectedTabKey: String?,
    mainNav: MainNavState,
    contentEntryProvider: (AppNavKey) -> NavEntry<AppNavKey>,
    activeTabTapNonce: Int,
    isMainScreenTop: Boolean,
    isPlayerOverlayExpanded: Boolean,
    isVerticalNav: Boolean,
    tabletRailShortcuts: List<RailShortcut>,
    onSelectTabByKey: (String) -> Unit,
    onSelectDestination: (MainDestination, Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDynamic: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenMessages: () -> Unit,
    pageTitle: String,
    shellTopBarHost: ShellTopBarHost,
    shellClaim: ShellTopBarClaim?,
    shellTopBarDrawn: Boolean,
    scrollBehavior: TopAppBarScrollBehavior,
    barScroll: TopAppBarScrollBehavior,
) {
    // 「设置」在这一档宽度下的落点就是左侧 rail（见 AppNavigationRail）。
    // 把这件事发布给窗口标题栏，让它把自己的那颗让出来 —— 否则桌面标题栏
    // （常驻、跨路由）与 rail 会同时挂一个设置入口，正是 N5 的「同名两落点」。
    DisposableEffect(Unit) {
        DesktopShell.settingsInRail = true
        onDispose {
            DesktopShell.settingsInRail = false
            DesktopShell.tabletRailWidthPx = 0
        }
    }
    // 平板宽轨的展开态来自设置；快捷入口复用上面那份 navShortcuts。
    val navRailExpanded by AppModel.navRailExpandedFlow.collectAsState()
    // 平板主 Tab 根页不画壳层顶栏：根页已有自己的页头与左侧导航轨，顶栏里的
    // 搜索 / 消息 / 账号会与 rail 的搜索 FAB、消息快捷项、账号入口重复。
    // 进入二级页后顶栏恢复，继续承担标题、返回键与页面动作登记（见 ShellTopBarClaim）；
    // 非主 Tab 目的地根页（如设置 / 下载）不走这条：它们没有自带页头，仍靠顶栏。
    val hideTabletShellTopBar = isTablet && !routeOnTop &&
        mainNav.currentDestination.isPrimaryTab
    Row(Modifier.fillMaxSize()) {
        AppNavigationRail(
            tabs = tabs,
            selectedTabKey = selectedTabKey,
            onSelect = onSelectTabByKey,
            showTopActions = !LocalWindowChromeActive.current,
            onOpenSearch = onOpenSearch,
            onOpenSettings = onOpenSettings,
            onOpenAccount = onOpenAccount,
            settingsSelected = mainNav.currentDestination is MainDestination.Settings,
            expanded = navRailExpanded,
            onWidthChanged = { DesktopShell.tabletRailWidthPx = it },
            onToggleExpanded = { AppModel.setNavRailExpanded(!navRailExpanded) },
            shortcuts = tabletRailShortcuts,
            selectedShortcut = tabletRailShortcuts.firstOrNull { mainNav.currentDestination.matches(it) },
            onSelectShortcut = { shortcut ->
                onSelectDestination(shortcut.destination, true)
            },
        )
        CompositionLocalProvider(
            LocalShellTopBarHost provides shellTopBarHost,
        ) {
            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    // 起始侧的刘海、圆角已由导航轨的安全区吸收，正文仅再避让另外三边。
                    .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                    .then(
                        if (shellTopBarDrawn && !hideTabletShellTopBar && shellClaim?.searchTopBar == null) {
                            Modifier.nestedScroll(barScroll.nestedScrollConnection)
                        } else {
                            Modifier
                        },
                    ),
                topBar = {
                    if (!hideTabletShellTopBar) {
                        AppTopBar(
                            title = pageTitle,
                            claim = shellClaim,
                            scrollBehavior = scrollBehavior,
                            // 设置入口只在左侧 rail 里（本分支），顶栏不再画 ——
                            // 不判就是两颗齿轮。
                            showSettingsAction = false,
                            // 账号入口同样只在 rail 里（本分支），避免根页/二级页各一颗。
                            showAccountAction = false,
                            onOpenAccount = onOpenAccount,
                            onOpenMessages = onOpenMessages,
                            // 平板宽轨的搜索 / 消息已收敛到 rail，右上角不再放（见平板分支说明）。
                            showMessagesAction = false,
                            showSearchAction = false,
                            onOpenSearch = onOpenSearch,
                            showDynamicAction = false,
                            onOpenDynamic = onOpenDynamic,
                            showBack = mainNav.canGoBack,
                            onBack = { mainNav.pop() },
                        )
                    }
                },
                // 平板首级页没有顶栏时，仍须避开状态栏和横屏挖孔。
                contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    MainNavHost(
                        mainNav = mainNav,
                        entryProvider = contentEntryProvider,
                        activeTabTapNonce = activeTabTapNonce,
                        backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                        isVerticalNav = isVerticalNav,
                        isDesktopRoute = !isTablet,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileMainShell(
    tabs: List<TabItem>,
    selectedTabKey: String?,
    mainNav: MainNavState,
    contentEntryProvider: (AppNavKey) -> NavEntry<AppNavKey>,
    activeTabTapNonce: Int,
    isMainScreenTop: Boolean,
    isPlayerOverlayExpanded: Boolean,
    bottomBarExitRequested: Boolean,
    bottomBarHide: BottomBarHideState,
    searchTabAvailable: Boolean,
    dynamicAvailable: Boolean,
    dynamicTabAvailable: Boolean,
    showMessages: Boolean,
    railShortcuts: List<RailShortcut>,
    mobileSideSheetOpen: Boolean,
    onMobileSideSheetOpenChange: (Boolean) -> Unit,
    onSelectTab: (MainDestination) -> Unit,
    onSelectTabByKey: (String) -> Unit,
    onSelectDestination: (MainDestination, Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDynamic: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    // 底栏只在**这一布局**存在，且被推入的整页路由盖住时就该算「不在屏上」。
    // 根层 MiniPlayer 的落点与让位全读这一个量（见 `DesktopShell.isBottomBarShown`）。
    SideEffect {
        DesktopShell.isBottomBarShown = !bottomBarExitRequested
    }
    DisposableEffect(Unit) {
        onDispose { DesktopShell.isBottomBarShown = false }
    }
    val bottomBarStyle by AppModel.bottomBarStyleFlow.collectAsState()
    val isFullWidthBottomBar = bottomBarStyle == BottomBarStyle.FULL_WIDTH
    val currentOpenSearch = rememberUpdatedState(onOpenSearch)
    val currentOpenDynamic = rememberUpdatedState(onOpenDynamic)
    val currentOpenMessages = rememberUpdatedState(onOpenMessages)
    val currentOpenSettings = rememberUpdatedState(onOpenSettings)
    val mobileTabChrome = remember {
        MobileTabChrome(
            onOpenSideSheet = { onMobileSideSheetOpenChange(true) },
            onOpenSearch = { currentOpenSearch.value() },
            onOpenDynamic = { currentOpenDynamic.value() },
            onOpenMessages = { currentOpenMessages.value() },
            onOpenSettings = { currentOpenSettings.value() },
        )
    }
    SideEffect {
        mobileTabChrome.showSearchAction = !searchTabAvailable
        mobileTabChrome.showDynamicAction = dynamicAvailable && !dynamicTabAvailable
        mobileTabChrome.showMessagesAction = showMessages
    }
    CompositionLocalProvider(
        LocalShellTopBarHost provides null,
        LocalShellTopBarScrollState provides null,
        LocalMobileTabChrome provides mobileTabChrome,
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                // 推入的路由页是整页体验：底栏退出 = 槽位收缩 + 淡出
                // （同一个 exitFraction 驱动，见 `AppNavigationBar`）——
                // 槽位必须跟着收，否则二级页屏底会一直留着一条底栏的空白。
                val navBarExitFraction by animateFloatAsState(
                    targetValue = if (bottomBarExitRequested) 1f else 0f,
                    animationSpec = CpMotion.spatial(),
                    label = "navBarExitFraction",
                )
                AppNavigationBar(
                    tabs,
                    selectedTabKey,
                    onSelectTabByKey,
                    hideFraction = bottomBarHide.fraction.coerceIn(0f, 1f),
                    exitFraction = navBarExitFraction.coerceIn(0f, 1f),
                    onHeightChanged = { height ->
                        bottomBarHide.barHeightPx = height.toFloat()
                        DesktopShell.bottomBarBodyHeightPx = height
                        DesktopShell.miniPlayerBottomBarVisiblePx = bottomBarHide.visibleHeightPx
                        DesktopShell.miniPlayerBottomBarCollapseFraction = bottomBarHide.fraction
                    },
                )
            },
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) { padding ->
            val layoutDirection = LocalLayoutDirection.current
            val navHostPaddingModifier = if (isFullWidthBottomBar) {
                Modifier.padding(padding).consumeWindowInsets(padding)
            } else {
                // 悬浮胶囊模式：内容区只让出顶栏与左右安全区，底部铺满到屏底，
                // 让列表 / 卡片真正从悬浮导航栏背后滚过（尾留白交由 `LocalMiniPlayerTailSpace`）。
                Modifier.padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(layoutDirection),
                )
            }
            MainNavHost(
                mainNav = mainNav,
                entryProvider = contentEntryProvider,
                activeTabTapNonce = activeTabTapNonce,
                backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                isVerticalNav = false,
                isDesktopRoute = false,
                modifier = Modifier
                    .fillMaxSize()
                    .then(navHostPaddingModifier)
                    // 底栏自动隐藏的手势来源：只读观察内容区上的纵向位移，
                    // 不消费事件（内容照常滚动）—— 理由见 BottomBarHideState。
                    .observeBottomBarDrag(bottomBarHide),
            )
        }
    }
    // 手机侧边导航：窄屏盖在内容之上，返回键先关它（见 MobileSideSheet）。
    //
    // ⚠️ 必须放进 [Popup]：抽屉原本只是**页面内部**的模态层，而根层
    // MiniPlayer 是 App 层的覆盖层、画在整条页面栈之上 —— 于是抽屉一展开，
    // 底部那条「设置」入口就被小播放器压住。要的是「抽屉盖住小播放器」，
    // 只能把抽屉抬到窗口级覆盖层（Popup，与右键菜单同一层），
    // 而不是反过来把小播放器藏掉。
    if (mobileSideSheetOpen) {
        Popup(
            alignment = Alignment.TopStart,
            properties = PopupProperties(focusable = true),
        ) {
            MobileSideSheet(
                visible = true,
                onDismiss = { onMobileSideSheetOpenChange(false) },
                tabs = tabs,
                selectedTabKey = selectedTabKey,
                onSelectTab = onSelectTabByKey,
                shortcuts = railShortcuts,
                messagesAvailable = showMessages,
                onOpenSettings = onOpenSettings,
                onOpenAccount = onOpenAccount,
                onSelectShortcut = { shortcut -> onSelectDestination(shortcut.destination, false) },
                onOpenPlaylist = { playlist -> onSelectDestination(MainDestination.Playlist(playlist), false) },
                onOpenAllPlaylists = { onSelectTab(MainDestination.Library) },
                onSidebarPlaylistsChanged = { ids -> mainNav.pruneMissingPlaylists(ids) },
            )
        }
    }
}

/**
 * 主壳层的内容宿主：把当前激活目的地的 Nav3 栈交给 [MainNavDisplay] 渲染，
 * 并把 `AppNavigator` 契约换成「作用于当前目的地栈」的那一份。
 */
@Composable
private fun MainNavHost(
    mainNav: MainNavState,
    entryProvider: (AppNavKey) -> NavEntry<AppNavKey>,
    activeTabTapNonce: Int,
    backEnabled: Boolean,
    isVerticalNav: Boolean,
    isDesktopRoute: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        // 只向页面传递离散档位，侧栏动画或连续拖动窗口时无需逐像素刷新整棵导航树。
        val layout = contentLayout(maxWidth, maxHeight, LocalDensity.current.fontScale)
        CompositionLocalProvider(
            LocalActiveTabTapNonce provides activeTabTapNonce,
            LocalContentLayout provides layout,
        ) {
            ProvideMainAppNavigator(mainNav, LocalRootNavigator.current) {
                // 转场规格只在组合期取一次：`transition` 是普通 lambda，
                // 里面不能调用 @Composable 的 CpMotion 取值函数。
                val pageTransitions = rememberCpPageTransitions()
                val predictiveBackSetting by AppModel.predictiveBackEnabledFlow.collectAsState()
                val predictiveBackEnabled =
                    isPredictiveBackSupported() && predictiveBackSetting
                MainNavDisplay(
                    state = mainNav,
                    entryProvider = entryProvider,
                    backEnabled = backEnabled,
                    predictiveBackEnabled = predictiveBackEnabled,
                    transition = { _, to, isPop, switch, tabDirection ->
                        when {
                            // 主 tab 之间：按方向做共享轴位移（竖向导航轨用 Y 轴，手机底栏用 X 轴）。
                            switch == MainSwitch.PrimaryTab && isVerticalNav ->
                                pageTransitions.sharedAxisY(isPop = tabDirection < 0)
                            switch == MainSwitch.PrimaryTab ->
                                pageTransitions.sharedAxisX(isPop = tabDirection < 0)
                            // 侧栏 / 导航轨切到另一个目的地：同级淡入淡出，不再是「压在三个主界面上」。
                            switch == MainSwitch.Destination -> pageTransitions.desktopPane(toTabs = false)
                            isDesktopRoute ->
                                if (!isPop && to == PageMotion.Playlist) {
                                    // 仅桌面端进入歌单详情/每日推荐时配合 CoverFlight 落位。
                                    pageTransitions.playlistEnter()
                                } else {
                                    pageTransitions.desktopRoute(isPop = isPop)
                                }
                            else -> pageTransitions.mobilePage(isPop = isPop)
                        }
                    },
                    predictiveTransition = { _, _, swipeEdge ->
                        cpPredictivePopTransition(swipeEdge)
                    },
                )
            }
        }
    }
}
