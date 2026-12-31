package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import cp.player.app.presentation.account.QrScanCoordinator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.BottomBarHideState
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalShellTopBarScrollState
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
import cp.player.app.ui.util.UiEvents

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
    onOpenAiAssistant: (() -> Unit)? = null,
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
            onSelectDestination = { onSelectDestination(it, false) },
            onOpenMessages = onOpenMessages,
            onOpenAllPlaylists = { onSelectTabByKey(LIBRARY_TAB.key) },
            // 侧栏那份歌单列表换了内容（换账号 / 切音源 / 删除）之后，
            // 已经消失的歌单目的地连同它的栈一起收掉。
            onSidebarPlaylistsChanged = { ids -> mainNav.pruneMissingPlaylists(ids) },
        )
        SidePaneScaffold(
            host = shellTopBarHost,
            showTopBar = shellTopBarDrawn,
            scroll = barScroll.takeIf { shellClaim?.searchTopBar == null },
            topBar = {
                AppTopBar(
                    title = pageTitle,
                    claim = shellClaim,
                    showBack = mainNav.canGoBack,
                    onBack = { mainNav.pop() },
                    onOpenAccount = onOpenAccount,
                    onOpenSearch = onOpenSearch.takeUnless { searchTabAvailable },
                    onOpenDynamic = onOpenDynamic.takeIf { dynamicAvailable && !dynamicTabAvailable },
                    onOpenAiAssistant = onOpenAiAssistant,
                )
            },
        ) { contentModifier ->
            MainNavHost(
                mainNav = mainNav,
                entryProvider = contentEntryProvider,
                activeTabTapNonce = activeTabTapNonce,
                backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                isVerticalNav = isVerticalNav,
                isDesktopRoute = true,
                modifier = contentModifier,
            )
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
    tabletRailShortcuts: List<RailShortcut>,
    onSelectTabByKey: (String) -> Unit,
    onSelectDestination: (MainDestination, Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
    pageTitle: String,
    shellTopBarHost: ShellTopBarHost,
    shellClaim: ShellTopBarClaim?,
    shellTopBarDrawn: Boolean,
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
            onOpenSearch = onOpenSearch,
            onOpenSettings = onOpenSettings,
            onOpenAccount = onOpenAccount,
            settingsSelected = mainNav.currentDestination is MainDestination.Settings,
            expanded = navRailExpanded,
            onWidthChanged = { DesktopShell.tabletRailWidthPx = it },
            onToggleExpanded = { AppModel.setNavRailExpanded(!navRailExpanded) },
            shortcuts = tabletRailShortcuts,
            selectedShortcut = tabletRailShortcuts.firstOrNull { mainNav.currentDestination.id == it.destination.id },
            onSelectShortcut = { shortcut ->
                onSelectDestination(shortcut.destination, true)
            },
        )
        SidePaneScaffold(
            host = shellTopBarHost,
            showTopBar = shellTopBarDrawn && !hideTabletShellTopBar,
            scroll = barScroll.takeIf { shellClaim?.searchTopBar == null },
            topBar = {
                AppTopBar(
                    title = pageTitle,
                    claim = shellClaim,
                    scrollBehavior = barScroll,
                    showBack = mainNav.canGoBack,
                    onBack = { mainNav.pop() },
                )
            },
        ) { contentModifier ->
            MainNavHost(
                mainNav = mainNav,
                entryProvider = contentEntryProvider,
                activeTabTapNonce = activeTabTapNonce,
                backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                isVerticalNav = true,
                isDesktopRoute = !isTablet,
                modifier = contentModifier,
            )
        }
    }
}

/** 导航轨与桌面侧栏已吸收起始侧安全区。仅在顶栏实际显示时接入它的滚动行为。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowScope.SidePaneScaffold(
    host: ShellTopBarHost,
    showTopBar: Boolean,
    scroll: TopAppBarScrollBehavior?,
    topBar: @Composable () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    CompositionLocalProvider(LocalShellTopBarHost provides host) {
        Scaffold(
            modifier = Modifier.weight(1f)
                .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                .then(if (showTopBar && scroll != null) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier),
            topBar = { if (showTopBar) topBar() },
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) { padding ->
            content(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding))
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
    val scanScope = rememberCoroutineScope()
    val qrScan = remember(scanScope) {
        QrScanCoordinator(
            scope = scanScope,
            activeProvider = { AppModel.activeProvider() },
            isLogged = { AppModel.userProfileFlow.value != null },
            onMessage = { UiEvents.notify(it) },
        )
    }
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
                // （同一个 exitFraction 驱动，见 `DestinationBar`）——
                // 槽位必须跟着收，否则二级页屏底会一直留着一条底栏的空白。
                val navBarExitFraction by animateFloatAsState(
                    targetValue = if (bottomBarExitRequested) 1f else 0f,
                    animationSpec = CpMotion.spatial(),
                    label = "navBarExitFraction",
                )
                val compact by AppModel.bottomBarCompactFlow.collectAsState()
                val cornerRadiusDp by AppModel.bottomBarCornerRadiusFlow.collectAsState()
                DestinationBar(
                    tabs,
                    selectedTabKey,
                    onSelectTabByKey,
                    isFullWidth = isFullWidthBottomBar,
                    compact = compact,
                    cornerRadiusDp = cornerRadiusDp,
                    hideFraction = bottomBarHide.fraction,
                    exitFraction = navBarExitFraction,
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
                onOpenScan = {
                    if (qrScan.canCameraScan) {
                        qrScan.startCameraQrScan()
                    } else {
                        qrScan.openScanSheet()
                    }
                },
                onOpenSettings = onOpenSettings,
                onOpenAccount = onOpenAccount,
                onSelectShortcut = { shortcut -> onSelectDestination(shortcut.destination, false) },
                onOpenPlaylist = { playlist -> onSelectDestination(MainDestination.Playlist(playlist), false) },
                onOpenAllPlaylists = { onSelectTabByKey(LIBRARY_TAB.key) },
                onSidebarPlaylistsChanged = { ids -> mainNav.pruneMissingPlaylists(ids) },
            )
        }
    }
    val profile by AppModel.userProfileFlow.collectAsState()
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    QrScanOverlays(
        coordinator = qrScan,
        currentAccountName = profile?.nickname?.takeIf { it.isNotBlank() } ?: activeProvider?.name.orEmpty(),
        onMessage = { UiEvents.notify(it) },
    )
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
        val layout = contentLayout(maxWidth, LocalDensity.current.fontScale)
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
                            switch == MainSwitch.Destination -> pageTransitions.desktopPane()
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
