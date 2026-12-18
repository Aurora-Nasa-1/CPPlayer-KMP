package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import cp.player.app.AppModel
import cp.player.app.auth.QrLoginStore
import cp.player.app.i18n.NavigationStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.BottomBarHideState
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalActiveProvider
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalShellTopBarScrollState
import cp.player.app.ui.component.LocalWindowAdaptiveInfo
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.ShellTopBarHost
import cp.player.app.ui.component.isTabletLayout
import cp.player.app.ui.component.isWindowAdaptiveExpanded
import cp.player.app.ui.navigation.AppNavKey
import cp.player.app.ui.navigation.LocalPlayerOverlayController
import cp.player.app.ui.navigation.MainDestination
import cp.player.app.ui.navigation.NavShortcuts
import cp.player.app.ui.navigation.NavigationReturnSignalState
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.createAppEntryProvider
import cp.player.app.ui.navigation.rememberMainNavState
import cp.player.app.ui.navigation.socialNavigationState
import cp.player.app.ui.theme.BOTTOM_BAR_COMPACT_HEIGHT_DP
import cp.player.app.ui.theme.BOTTOM_BAR_HEIGHT_DP
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.LocalHardwareKeyboardConnected
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.LocalRootNavigator
import cp.player.app.ui.util.PagePagerRegistry
import cp.player.app.ui.util.PagerStepDirection
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatTimeMs

/**
 * 「上次的扫码登录还没扫完」的启动提示**每个进程只给一次**。
 *
 * ⚠️ 必须是进程级、不能放 composable 的 `remember`：MainScreen 在手机端会被账号 /
 * 设置 / 专辑等路由页盖住而**离开组合**，返回时它的 `LaunchedEffect(Unit)` 会重跑，
 * remember 版就成了「每次从子页面返回都再弹一遍」。
 */
private val qrResumePromptShownProviders = mutableSetOf<String>()

private const val TAB_HOME = "home"
private const val TAB_SEARCH = "search"
private const val TAB_DYNAMIC = "dynamic"
private const val TAB_LIBRARY = "library"

/** 主 tab 稳定 key：平板宽轨 / 手机侧栏都以它作为选中态的身份。 */
internal val MAIN_TAB_HOME = TAB_HOME
internal val MAIN_TAB_SEARCH = TAB_SEARCH
internal val MAIN_TAB_DYNAMIC = TAB_DYNAMIC
internal val MAIN_TAB_LIBRARY = TAB_LIBRARY

// 底栏本体高 / inset 上限在 `ui.theme.BottomBarStyle.kt`（根层迷你播放器也要用同一组值）。

/**
 * 主 tab 的展示条目。**会话级稳定实例**：tab 实例本身不再持有页面（页面由 Nav3 的
 * `entryProvider` 按 [MainDestination] 懒惰构建），这里只剩「稳定 key ↔ 目的地 ↔ 文案 / 图标」。
 */
internal val HOME_TAB =
    TabItem(TAB_HOME, MainDestination.Home, { it.tabHome }, Icons.Filled.Home, Icons.Outlined.Home)
internal val SEARCH_TAB =
    TabItem(TAB_SEARCH, MainDestination.Search, { it.tabSearch }, Icons.Filled.Search, Icons.Outlined.Search)
internal val DYNAMIC_TAB =
    TabItem(TAB_DYNAMIC, MainDestination.Dynamic, { it.tabDynamic }, Icons.Filled.DynamicFeed, Icons.Outlined.DynamicFeed)
internal val LIBRARY_TAB =
    TabItem(TAB_LIBRARY, MainDestination.Library, { it.tabLibrary }, Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic)

/**
 * 主壳层：桌面侧栏 / 平板导航轨 / 手机底栏三套外观共用一条 Nav3 多栈（[rememberMainNavState]）。
 *
 * 每个顶层目的地（首页 / 搜索 / 动态 / 曲库 / 本地音乐 / 下载 / 最近播放 / 消息 / 设置 /
 * 歌单 …）拥有**自己的回退栈**，切换目的地时只渲染目标栈 —— 底下不再常驻那三个主界面，
 * 各目的地的滚动位置与 ScreenModel 由 Nav3 装饰器按 `contentKey` 保留。
 */
class MainScreen : RoutePage {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        // 文案层（本页其余字面量属 I18N.md 批次 6，尚未迁移）。
        val s = cpStrings()
        // 导航策略与音源能力。搜索 / 动态共用第 2 个位置，但选中态存的是**稳定 key**
        // 而不是索引：设置一切换，索引 1 的含义就从搜索变成动态。
        val activeProvider by AppModel.activeProviderFlow.collectAsState()
        val socialNavigation = socialNavigationState(activeProvider)
        val isTablet = isTabletLayout()
        val tabletDynamicAvailable = socialNavigation.feed == SocialAvailability.Available
        val tabletMessagesAvailable = socialNavigation.inbox == SocialAvailability.Available
        val dynamicAvailable = socialNavigation.dynamicAvailable
        val dynamicAsTab = socialNavigation.dynamicAsTab
        val showMessages = socialNavigation.showMessages
        val tabs = remember(isTablet, tabletDynamicAvailable, dynamicAsTab) {
            when {
                isTablet && tabletDynamicAvailable -> listOf(HOME_TAB, DYNAMIC_TAB, LIBRARY_TAB)
                isTablet -> listOf(HOME_TAB, LIBRARY_TAB)
                dynamicAsTab -> listOf(HOME_TAB, DYNAMIC_TAB, LIBRARY_TAB)
                else -> listOf(HOME_TAB, SEARCH_TAB, LIBRARY_TAB)
            }
        }
        val availableTabIds = remember(tabs) { tabs.map { it.destination.id } }
        val searchTabAvailable = tabs.any { it.key == TAB_SEARCH }
        val dynamicTabAvailable = tabs.any { it.key == TAB_DYNAMIC }

        val mainNav = rememberMainNavState()
        val rootNavigator = LocalRootNavigator.current
        val playerOverlay = LocalPlayerOverlayController.current
        val isPlayerOverlayExpanded = playerOverlay?.isExpanded == true
        val isMainScreenTop = (rootNavigator?.lastOrNull as? AppNavKey.Route)?.route is AppRoute.Main
        val returnSignals = remember { NavigationReturnSignalState() }
        val activeRoute = (mainNav.activeEntry as? AppNavKey.Route)?.route

        // tab 集合切换（搜索 ↔ 动态）时，把当前目的地收敛到真实存在的 tab。
        LaunchedEffect(availableTabIds) {
            mainNav.reconcileAvailableTabs(availableTabIds.toSet())
        }

        val selectTab: (MainDestination) -> Unit = { destination ->
            mainNav.selectTab(destination, availableTabIds) { returnSignals.notifyActiveTabTapped() }
        }
        val selectTabByKey: (String) -> Unit = { key ->
            tabs.firstOrNull { it.key == key }?.let { selectTab(it.destination) }
        }
        val selectDestination: (MainDestination, Boolean) -> Unit = { destination, toggle ->
            mainNav.selectDestination(destination, toggleIfSame = toggle, availableTabIds = availableTabIds)
        }

        // 搜索 / 动态不一定占 tab：设置里让动态替代搜索时，搜索与动态都作为内容区路由
        // 推入当前目的地的栈（页面自带顶栏），占 tab 时才切目的地。
        val openSearch: () -> Unit = {
            if (searchTabAvailable) {
                selectTabByKey(TAB_SEARCH)
            } else if (activeRoute !is AppRoute.Search) {
                mainNav.push(AppRoute.Search())
            }
        }
        val openDynamic: () -> Unit = {
            if (dynamicTabAvailable) {
                selectTabByKey(TAB_DYNAMIC)
            } else if (dynamicAvailable && activeRoute !is AppRoute.Dynamic) {
                mainNav.push(AppRoute.Dynamic())
            }
        }
        val openMessages: () -> Unit = {
            if (showMessages) {
                selectDestination(MainDestination.Messages, false)
                AppModel.refreshUnreadMessages()
            }
        }
        val openSettings: () -> Unit = { selectDestination(MainDestination.Settings, false) }
        val openAccount: () -> Unit = { mainNav.push(AppRoute.Account) }

        // 侧栏快捷入口：三端共用一份设置，能力不支持的条目在各自壳里再裁剪。
        val navShortcuts by AppModel.navShortcutsFlow.collectAsState()
        val railShortcuts = remember(navShortcuts, tabletMessagesAvailable) {
            navShortcuts.mapNotNull { key -> railShortcut(key, messagesAvailable = tabletMessagesAvailable) }
        }
        // 平板宽轨主 Tab 根页没有壳层顶栏（见平板分支的 hideTabletShellTopBar），消息的唯一入口
        // 收敛到 rail 快捷项：用户在快捷项设置里把它关掉时按默认顺序补齐，避免平板上无处可去。
        // 能力不可用时 tabletMessagesAvailable 为 false，railShortcut 本就返回 null，不补。
        val tabletRailShortcuts = remember(railShortcuts, tabletMessagesAvailable) {
            val messageShortcut = if (
                tabletMessagesAvailable && railShortcuts.none { it.key == NavShortcuts.MESSAGES }
            ) {
                railShortcut(NavShortcuts.MESSAGES, messagesAvailable = true)
            } else {
                null
            }
            if (messageShortcut == null) {
                railShortcuts
            } else {
                val order = NavShortcuts.DEFAULT
                val messageIndex = order.indexOf(NavShortcuts.MESSAGES)
                val insertAt = railShortcuts.count { shortcut ->
                    order.indexOf(shortcut.key).let { it in 0 until messageIndex }
                }
                railShortcuts.toMutableList().apply { add(insertAt, messageShortcut) }
            }
        }
        // 默认收缩为 rail：宽屏首屏优先给内容区，展开态由用户主动切换。
        var sidebarCollapsed by remember { mutableStateOf(true) }
        // 手机侧边导航抽屉（窄屏由顶栏菜单按钮打开）。
        var mobileSideSheetOpen by remember { mutableStateOf(false) }
        // 消息面板右栏是否已经打开了某个会话（= 屏幕底部多了一条固定输入栏）。
        var messagesChatOpen by remember { mutableStateOf(false) }
        val onMessagesChatOpenChanged = rememberUpdatedState<(Boolean) -> Unit> { open ->
            messagesChatOpen = open
        }
        val contentEntryProvider = remember {
            createAppEntryProvider(
                onEmbeddedPlaylistBack = { mainNav.pop() },
                onMessagesChatOpenChanged = { open -> onMessagesChatOpenChanged.value(open) },
            )
        }

        // 聊天 / 消息面板打开会话时，根层迷你播放器让位给底部输入栏。
        LaunchedEffect(messagesChatOpen, activeRoute) {
            DesktopShell.miniPlayerBlockedByChat =
                messagesChatOpen || activeRoute is AppRoute.Chat
        }
        // 把内容区栈顶路由发布给根层：MiniPlayer 的可见性判定在 `App.kt`，它只看得到根栈，
        // 而聊天 / 视频 / 重看引导这些页是推进内容区栈的（见 `contentTopRoute` 的 KDoc）。
        SideEffect { DesktopShell.contentTopRoute = activeRoute }
        DisposableEffect(Unit) {
            onDispose {
                DesktopShell.miniPlayerBlockedByChat = false
                DesktopShell.contentTopRoute = null
            }
        }

        // 桌面自绘标题栏渲染在导航宿主**之上**，够不到这里的局部状态，所以标题栏上的入口
        // 走 DesktopShell 这条单向指令；消费后**立刻**置回 false（协议见 DesktopShell 的 KDoc）。
        val settingsRequested = DesktopShell.settingsRequested
        LaunchedEffect(settingsRequested) {
            if (settingsRequested) {
                mainNav.selectDestination(MainDestination.Settings)
                DesktopShell.settingsRequested = false
            }
        }
        val messagesRequested = DesktopShell.messagesRequested
        LaunchedEffect(messagesRequested, showMessages) {
            if (messagesRequested) {
                if (showMessages) {
                    mainNav.selectDestination(MainDestination.Messages)
                    AppModel.refreshUnreadMessages()
                }
                DesktopShell.messagesRequested = false
            }
        }
        LaunchedEffect(showMessages) {
            if (!showMessages && mainNav.currentDestination is MainDestination.Messages) {
                if (!mainNav.pop()) mainNav.selectTab(MainDestination.Home)
            }
        }
        val dynamicRequested = DesktopShell.dynamicRequested
        LaunchedEffect(dynamicRequested, dynamicTabAvailable) {
            if (dynamicRequested) {
                DesktopShell.dynamicRequested = false
                if (dynamicAvailable) openDynamic()
            }
        }
        val accountRequested = DesktopShell.accountRequested
        LaunchedEffect(accountRequested) {
            if (accountRequested) {
                DesktopShell.accountRequested = false
                openAccount()
            }
        }
        val downloadsRequested = DesktopShell.downloadsRequested
        LaunchedEffect(downloadsRequested) {
            if (downloadsRequested) {
                DesktopShell.downloadsRequested = false
                mainNav.selectDestination(MainDestination.Downloads)
            }
        }
        val openSearchRequested = DesktopShell.openSearchRequested
        LaunchedEffect(openSearchRequested, searchTabAvailable) {
            if (openSearchRequested) {
                DesktopShell.openSearchRequested = false
                openSearch()
            }
        }
        val requestedTabIndex = DesktopShell.requestedTabIndex
        LaunchedEffect(requestedTabIndex, tabs) {
            val idx = requestedTabIndex
            if (idx != null) {
                DesktopShell.requestedTabIndex = null
                if (idx in tabs.indices) selectTabByKey(tabs[idx].key)
            }
        }
        // 标题栏全局搜索框投递的关键词：这里**只负责把搜索页亮出来**，关键词留给
        // SearchScreen 喂给它自己的 ScreenModel（两个消费者会互相抢，见 DesktopShell 的说明）。
        val pendingSearchQuery = DesktopShell.pendingSearchQuery
        LaunchedEffect(pendingSearchQuery, searchTabAvailable) {
            if (!pendingSearchQuery.isNullOrBlank()) openSearch()
        }
        val backRequested = DesktopShell.backRequested
        LaunchedEffect(backRequested) {
            if (backRequested) {
                mainNav.pop()
                DesktopShell.backRequested = false
            }
        }
        val forwardRequested = DesktopShell.forwardRequested
        LaunchedEffect(forwardRequested) {
            if (forwardRequested) {
                mainNav.forward()
                DesktopShell.forwardRequested = false
            }
        }

        // 当前页面的标题：桌面标题栏要显示它，而标题栏在导航宿主之上、拿不到这里的局部状态，
        // 所以用 SideEffect 发布到 DesktopShell。同值写入不触发重组。
        val pageTitle = when (val destination = mainNav.currentDestination) {
            MainDestination.Home -> s.navigation.tabHome
            MainDestination.Search -> s.navigation.tabSearch
            MainDestination.Dynamic -> s.navigation.tabDynamic
            MainDestination.Library -> s.navigation.tabLibrary
            MainDestination.Settings -> s.navigation.settings
            MainDestination.Downloads -> s.navigation.downloads
            is MainDestination.LocalLibrary -> when (destination.initialTab) {
                3 -> s.navigation.localLiked
                4 -> s.navigation.localPlaylists
                else -> s.navigation.localMusic
            }
            MainDestination.RecentPlays -> s.navigation.recentPlays
            MainDestination.Messages -> s.navigation.messages
            MainDestination.Insights -> s.navigation.insights
            is MainDestination.Playlist -> destination.playlist.name
        }
        val selectedTabKey = mainNav.selectedTabKey
        // 顶栏归属的**唯一**规则（三端共用）：顶栏由壳层画，页面不自绘、也不登记时由
        // `ShellTopBarClaim` 决定这条栏显示什么。见 `ShellTopBarClaim` 的 KDoc。
        // `routeOnTop` 主要影响「底栏是否退出」；平板宽轨是唯一例外——主 Tab 根页不画壳层顶栏
        //（见平板分支的 `hideTabletShellTopBar`），进入二级页后顶栏才出现并承担标题/返回/登记。
        val routeDrawsOwnChrome = (mainNav.activeEntry as? AppNavKey.Route)?.embedded == false
        val routeOnTop = mainNav.activeStackSize > 1 || routeDrawsOwnChrome
        // 设置是独立的全屏目的地（`MainDestination.Settings` 的 `isPrimaryTab = false`），整段
        // 设置（一级根页 + 钻入的二级页）都不显示主 Tab 底栏。根页为桌面 / 平板双栏以
        // `embedded = true` 注册、自身栈深为 1，单靠 `routeOnTop` 会判成 false —— 于是一级设置
        // 仍挂着底栏，点进二级（`push` 默认 `embedded = false`，`routeOnTop` 翻 true）底栏才退出，
        // 两级不一致。这里在设置目的地内显式请求底栏退出，让一级根页与二级页统一为「设置内无底栏」；
        // 离开设置（根页返回 / 系统返回经 destinationHistory 回上一个主 Tab）后底栏照常出现。
        val inSettingsDestination = mainNav.currentDestination is MainDestination.Settings
        val bottomBarExitRequested = routeOnTop || inSettingsDestination
        SideEffect {
            DesktopShell.pageTitle = pageTitle
            DesktopShell.pageCanGoBack = mainNav.canGoBack
            DesktopShell.pageCanGoForward = mainNav.canGoForward
        }

        val expanded = isWindowAdaptiveExpanded()
        val medium = !expanded &&
            LocalWindowAdaptiveInfo.current
                ?.windowSizeClass
                ?.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) == true
        val hasHardwareKeyboard = LocalHardwareKeyboardConnected.current
        val tabletExpanded = expanded &&
            ((isAndroidPlatform() && !hasHardwareKeyboard) || DesktopShell.isMobileMode)

        val mainSurfaceActive = LocalKeyboardSurfaceActive.current
        val currentTabs by rememberUpdatedState(tabs)
        val currentDestinationId by rememberUpdatedState(mainNav.currentDestination.id)
        val currentSelectTabByKey by rememberUpdatedState(selectTabByKey)
        val mainPagerEntry = remember {
            PagePagerRegistry.Entry(
                surfaceActive = false,
                isVisibleAndLaidOut = true,
                isFallback = true,
                step = { direction ->
                    val list = currentTabs
                    val index = list.indexOfFirst { it.destination.id == currentDestinationId }
                    if (list.size <= 1 || index < 0) {
                        false
                    } else {
                        val delta = if (direction == PagerStepDirection.PREV) -1 else 1
                        val targetIdx = (index + delta).coerceIn(0, list.lastIndex)
                        if (targetIdx == index) {
                            false
                        } else {
                            currentSelectTabByKey(list[targetIdx].key)
                            true
                        }
                    }
                },
            )
        }
        SideEffect {
            mainPagerEntry.surfaceActive = mainSurfaceActive &&
                mainNav.currentDestination.isPrimaryTab &&
                mainNav.activeStackSize == 1
        }
        DisposableEffect(mainPagerEntry) {
            PagePagerRegistry.register(mainPagerEntry)
            onDispose { PagePagerRegistry.unregister(mainPagerEntry) }
        }

        // 全局 Snackbar：收集各页面 / ScreenModel 发出的操作反馈
        val snackbarHostState = remember { SnackbarHostState() }
        LaunchedEffect(Unit) {
            UiEvents.messages.collect { message ->
                snackbarHostState.showSnackbar(
                    message,
                    withDismissAction = true,
                    duration = SnackbarDuration.Short,
                )
            }
        }

        // 「上次的扫码登录还没扫完」的启动提示。
        // ⚠️ 必须排在上面那条 `LaunchedEffect` **之后**：UiEvents 是 replay = 0 的
        // SharedFlow，先发后订阅就丢了；两条都是 `LaunchedEffect(Unit)`，按声明顺序启动。
        val activeProviderForQr by AppModel.activeProviderFlow.collectAsState()
        LaunchedEffect(activeProviderForQr?.id) {
            val providerId = activeProviderForQr?.id ?: return@LaunchedEffect
            if (providerId.isNotBlank() &&
                providerId !in qrResumePromptShownProviders &&
                QrLoginStore.hasPending(providerId)
            ) {
                qrResumePromptShownProviders.add(providerId)
                UiEvents.notify(s.account.qrResumePrompt)
            }
        }

        // seek 没能生效时给出明确反馈（否则失败只表现为「进度条自己弹回原位」）。
        val controller = AppModel.playback
        LaunchedEffect(controller) {
            controller.seekFailures.collect { failure ->
                UiEvents.notify(
                    "无法定位到 ${formatTimeMs(failure.targetMs)}，" +
                        "该音源可能不支持拖动进度",
                )
            }
        }

        val scope = rememberCoroutineScope()
        val focusManager = LocalFocusManager.current
        LaunchedEffect(mainNav.currentDestination) { focusManager.clearFocus() }

        // 窄屏底栏「上滑自动隐藏」：状态 + 设置项接线。手势由内容区上的
        // `observeBottomBarDrag` 直接喂进来 —— **不走嵌套滚动**（理由见 `BottomBarHideState` 的 KDoc）。
        val bottomBarAutoHide by AppModel.bottomBarAutoHideFlow.collectAsState()
        val bottomBarCompactFallback by AppModel.bottomBarCompactFlow.collectAsState()
        // 兜底高度：NavigationBar 实测高度回传前先用它。「测不到高度就不动」会让整个
        // 特性退化成「怎么滑都不收」。密度在这里先读出来 —— `remember` 的 lambda 不是
        // @Composable，不能在它里面读 CompositionLocal。
        val bottomBarFallbackHeightPx = with(LocalDensity.current) {
            (if (bottomBarCompactFallback) BOTTOM_BAR_COMPACT_HEIGHT_DP else BOTTOM_BAR_HEIGHT_DP).dp.toPx()
        }
        val bottomBarHide = remember {
            BottomBarHideState(
                scope = scope,
                fallbackHeightPx = bottomBarFallbackHeightPx,
            )
        }
        LaunchedEffect(bottomBarAutoHide) {
            bottomBarHide.enabled = bottomBarAutoHide
            if (!bottomBarAutoHide) bottomBarHide.reset()
        }
        // 观察底栏可见高度变动（手势拖拽、吸附回弹、测量更新），实时同步给 DesktopShell。
        // **高度与收起进度一起发**：根层 MiniPlayer 的位移、圆角、内容让位都吃这一个数。
        LaunchedEffect(bottomBarHide) {
            snapshotFlow {
                bottomBarHide.visibleHeightPx to bottomBarHide.fraction
            }.collect { (visiblePx, collapse) ->
                DesktopShell.miniPlayerBottomBarVisiblePx = visiblePx
                DesktopShell.miniPlayerBottomBarCollapseFraction = collapse
            }
        }
        SideEffect {
            DesktopShell.miniPlayerBottomBarVisiblePx = bottomBarHide.visibleHeightPx
            DesktopShell.miniPlayerBottomBarCollapseFraction = bottomBarHide.fraction
        }

        val shellTopBarState = rememberTopAppBarState()
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                LocalIsExpanded provides expanded,
                LocalActiveProvider provides activeProvider,
                LocalShellTopBarScrollState provides shellTopBarState,
            ) {
                Box(Modifier.fillMaxSize()) {
                    // 壳层只有一条顶栏，滚动收缩状态也全局共享：切换目的地、push/pop 进出二级页
                    // 都不按路由重建 behavior，也不把 heightOffset/contentOffset 清零。用户在当前
                    // 界面把顶栏滚到收缩或展开后，切换界面会保持同一状态；页面登记的 behavior 也
                    // 复用这个 TopAppBarState（见 AppScaffold 与 PlaylistDetailScreen）。
                    val scrollBehavior = TopAppBarDefaults
                        .exitUntilCollapsedScrollBehavior(state = shellTopBarState)
                    val isVerticalNav = expanded || isTablet
                    // 移动端两种布局（窄屏 / 平板宽轨）共用**一条**顶栏：路由页不自绘，而是把
                    // 标题 / 返回 / 动作登记到这里（见 `ShellTopBarClaim`）。桌面展开态由
                    // AppTopBar 内部让位给窗口 chrome，宿主仍可存在，但不会画第二条顶栏。
                    val shellTopBarHost = remember { ShellTopBarHost() }
                    SideEffect {
                        shellTopBarHost.topRouteKey = mainNav.activeEntry?.routeKeyName
                    }
                    val shellClaim = shellTopBarHost.current
                    // 生效的收缩行为：页面可以接管（歌单详情的大标题），否则用壳层这份。
                    // Scaffold 的 nestedScroll 必须用**同一个** connection —— 挂成另一个，
                    // 页面的滚动就驱动不了壳层这条栏。
                    val barScroll = shellClaim?.scrollBehavior ?: scrollBehavior
                    // 本布局到底有没有壳层顶栏：窗口 chrome 接管时不画（`AppTopBar` 会整条 return），
                    // 那就不该再挂它的 nestedScroll —— 没有顶栏却仍在消费滚动偏移，
                    // 只会让内容区顶部凭空少一块可滚量。
                    val shellTopBarDrawn = !LocalWindowChromeActive.current

                    if (expanded && !tabletExpanded) {
                        DesktopMainShell(
                            tabs = tabs,
                            mainNav = mainNav,
                            contentEntryProvider = contentEntryProvider,
                            activeTabTapNonce = returnSignals.activeTabTapNonce,
                            isMainScreenTop = isMainScreenTop,
                            isPlayerOverlayExpanded = isPlayerOverlayExpanded,
                            isVerticalNav = isVerticalNav,
                            showMessages = showMessages,
                            sidebarCollapsed = sidebarCollapsed,
                            onToggleSidebarCollapse = { sidebarCollapsed = !sidebarCollapsed },
                            onSelectTab = selectTab,
                            onSelectTabByKey = selectTabByKey,
                            onSelectDestination = selectDestination,
                            onOpenAccount = openAccount,
                            onOpenSettings = openSettings,
                            onOpenMessages = openMessages,
                            searchTabAvailable = searchTabAvailable,
                            onOpenSearch = openSearch,
                            dynamicAvailable = dynamicAvailable,
                            dynamicTabAvailable = dynamicTabAvailable,
                            onOpenDynamic = openDynamic,
                            pageTitle = pageTitle,
                            shellTopBarHost = shellTopBarHost,
                            shellClaim = shellClaim,
                            shellTopBarDrawn = shellTopBarDrawn,
                            barScroll = barScroll,
                        )
                    } else if (medium || tabletExpanded) {
                        RailMainShell(
                            isTablet = isTablet,
                            routeOnTop = routeOnTop,
                            tabs = tabs,
                            selectedTabKey = selectedTabKey,
                            mainNav = mainNav,
                            contentEntryProvider = contentEntryProvider,
                            activeTabTapNonce = returnSignals.activeTabTapNonce,
                            isMainScreenTop = isMainScreenTop,
                            isPlayerOverlayExpanded = isPlayerOverlayExpanded,
                            isVerticalNav = isVerticalNav,
                            tabletRailShortcuts = tabletRailShortcuts,
                            onSelectTabByKey = selectTabByKey,
                            onSelectDestination = selectDestination,
                            onOpenSearch = openSearch,
                            onOpenDynamic = openDynamic,
                            onOpenSettings = openSettings,
                            onOpenAccount = openAccount,
                            onOpenMessages = openMessages,
                            pageTitle = pageTitle,
                            shellTopBarHost = shellTopBarHost,
                            shellClaim = shellClaim,
                            shellTopBarDrawn = shellTopBarDrawn,
                            scrollBehavior = scrollBehavior,
                            barScroll = barScroll,
                        )
                    } else {
                        MobileMainShell(
                            tabs = tabs,
                            selectedTabKey = selectedTabKey,
                            mainNav = mainNav,
                            contentEntryProvider = contentEntryProvider,
                            activeTabTapNonce = returnSignals.activeTabTapNonce,
                            isMainScreenTop = isMainScreenTop,
                            isPlayerOverlayExpanded = isPlayerOverlayExpanded,
                            bottomBarExitRequested = bottomBarExitRequested,
                            bottomBarHide = bottomBarHide,
                            searchTabAvailable = searchTabAvailable,
                            dynamicAvailable = dynamicAvailable,
                            dynamicTabAvailable = dynamicTabAvailable,
                            showMessages = showMessages,
                            tabletMessagesAvailable = tabletMessagesAvailable,
                            railShortcuts = railShortcuts,
                            mobileSideSheetOpen = mobileSideSheetOpen,
                            onMobileSideSheetOpenChange = { mobileSideSheetOpen = it },
                            onSelectTab = selectTab,
                            onSelectTabByKey = selectTabByKey,
                            onSelectDestination = selectDestination,
                            onOpenSearch = openSearch,
                            onOpenDynamic = openDynamic,
                            onOpenMessages = openMessages,
                            onOpenSettings = openSettings,
                            onOpenAccount = openAccount,
                        )
                    }
                }
            }

            // 全局反馈浮岛（M3 Expressive Floating Capsule）
            MainSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp, start = 20.dp, end = 20.dp),
            )
        }
    }
}

@Composable
private fun MainSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 8.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.inversePrimary,
                    modifier = Modifier.size(18.dp),
                )
                CpText(
                    text = data.visuals.message,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
                val actionLabel = data.visuals.actionLabel
                if (actionLabel != null) {
                    TextButton(
                        onClick = { data.performAction() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        CpText(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.inversePrimary,
                        )
                    }
                }
            }
        }
    }
}

internal data class TabItem(
    /** 稳定身份：搜索与动态会互换位置，不能用列表索引代替。 */
    val key: String,
    /** 该 tab 对应的 Nav3 顶层目的地：每个目的地拥有自己的回退栈。 */
    val destination: MainDestination,
    /** 取值函数而不是字符串：tab 实例是会话级常量，语言切换后要能重新求值。 */
    val labelOf: (NavigationStrings) -> String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)
