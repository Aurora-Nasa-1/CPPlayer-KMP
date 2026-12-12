package cp.player.app.ui.screen

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MenuOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavEntry
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.auth.QrLoginStore
import cp.player.app.i18n.NavigationStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpBackButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpLiquidGlass
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.observeBottomBarDrag
import cp.player.app.ui.navigation.AppNavKey
import cp.player.app.ui.navigation.LocalActiveTabTapNonce
import cp.player.app.ui.navigation.MainDestination
import cp.player.app.ui.navigation.MainNavDisplay
import cp.player.app.ui.navigation.MainSwitch
import cp.player.app.ui.navigation.PageMotion
import cp.player.app.ui.navigation.ProvideMainAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.cpPredictivePopTransition
import cp.player.app.ui.navigation.createAppEntryProvider
import cp.player.app.ui.navigation.rememberMainNavState
import cp.player.app.ui.navigation.socialNavigationState
import cp.player.app.ui.theme.BOTTOM_BAR_COMPACT_HEIGHT_DP
import cp.player.app.ui.theme.BOTTOM_BAR_HEIGHT_DP
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.MAX_BOTTOM_BAR_SYSTEM_INSET_DP
import cp.player.app.ui.util.LocalRootNavigator
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.PlaylistSummary
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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

/** 搜索图标双击判定窗（ms）：窗内第二次点击视为双击（PixelPlayerOSS 同值 350）。 */
private const val SEARCH_DOUBLE_TAP_WINDOW_MS = 350L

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

private data class TabletFloatingOverlayState(
    val avatarUrl: String?,
    val showMessagesAction: Boolean,
    val onOpenAccount: () -> Unit,
    val onOpenMessages: () -> Unit,
)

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
        val isTablet = cp.player.app.ui.component.isTabletLayout()
        val tabletDynamicAvailable = socialNavigation.feed == cp.player.app.presentation.SocialAvailability.Available
        val tabletMessagesAvailable = socialNavigation.inbox == cp.player.app.presentation.SocialAvailability.Available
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
        val playerOverlay = cp.player.app.ui.navigation.LocalPlayerOverlayController.current
        val isPlayerOverlayExpanded = playerOverlay?.isExpanded == true
        val isMainScreenTop = (rootNavigator?.lastOrNull as? AppNavKey.Route)?.route is AppRoute.Main
        val returnSignals = remember { cp.player.app.ui.navigation.NavigationReturnSignalState() }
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

        // 侧栏快捷入口：三端共用一份设置，能力不支持的条目在各自壳里再裁剪。
        val navShortcuts by AppModel.navShortcutsFlow.collectAsState()
        val railShortcuts = remember(navShortcuts, tabletMessagesAvailable) {
            navShortcuts.mapNotNull { key -> railShortcut(key, messagesAvailable = tabletMessagesAvailable) }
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
            cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat =
                messagesChatOpen || activeRoute is AppRoute.Chat
        }
        DisposableEffect(Unit) {
            onDispose { cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = false }
        }

        // 桌面自绘标题栏渲染在导航宿主**之上**，够不到这里的局部状态，所以标题栏上的入口
        // 走 DesktopShell 这条单向指令；消费后**立刻**置回 false（协议见 DesktopShell 的 KDoc）。
        val settingsRequested = cp.player.app.ui.util.DesktopShell.settingsRequested
        LaunchedEffect(settingsRequested) {
            if (settingsRequested) {
                mainNav.selectDestination(MainDestination.Settings)
                cp.player.app.ui.util.DesktopShell.settingsRequested = false
            }
        }
        val messagesRequested = cp.player.app.ui.util.DesktopShell.messagesRequested
        LaunchedEffect(messagesRequested, showMessages) {
            if (messagesRequested) {
                if (showMessages) {
                    mainNav.selectDestination(MainDestination.Messages)
                    AppModel.refreshUnreadMessages()
                }
                cp.player.app.ui.util.DesktopShell.messagesRequested = false
            }
        }
        LaunchedEffect(showMessages) {
            if (!showMessages && mainNav.currentDestination is MainDestination.Messages) {
                if (!mainNav.pop()) mainNav.selectTab(MainDestination.Home)
            }
        }
        val dynamicRequested = cp.player.app.ui.util.DesktopShell.dynamicRequested
        LaunchedEffect(dynamicRequested, dynamicTabAvailable) {
            if (dynamicRequested) {
                cp.player.app.ui.util.DesktopShell.dynamicRequested = false
                if (dynamicAvailable) openDynamic()
            }
        }
        val accountRequested = cp.player.app.ui.util.DesktopShell.accountRequested
        LaunchedEffect(accountRequested) {
            if (accountRequested) {
                cp.player.app.ui.util.DesktopShell.accountRequested = false
                mainNav.push(AppRoute.Account)
            }
        }
        val downloadsRequested = cp.player.app.ui.util.DesktopShell.downloadsRequested
        LaunchedEffect(downloadsRequested) {
            if (downloadsRequested) {
                cp.player.app.ui.util.DesktopShell.downloadsRequested = false
                mainNav.selectDestination(MainDestination.Downloads)
            }
        }
        val openSearchRequested = cp.player.app.ui.util.DesktopShell.openSearchRequested
        LaunchedEffect(openSearchRequested, searchTabAvailable) {
            if (openSearchRequested) {
                cp.player.app.ui.util.DesktopShell.openSearchRequested = false
                openSearch()
            }
        }
        val requestedTabIndex = cp.player.app.ui.util.DesktopShell.requestedTabIndex
        LaunchedEffect(requestedTabIndex, tabs) {
            val idx = requestedTabIndex
            if (idx != null) {
                cp.player.app.ui.util.DesktopShell.requestedTabIndex = null
                if (idx in tabs.indices) selectTabByKey(tabs[idx].key)
            }
        }
        // 标题栏全局搜索框投递的关键词：这里**只负责把搜索页亮出来**，关键词留给
        // SearchScreen 喂给它自己的 ScreenModel（两个消费者会互相抢，见 DesktopShell 的说明）。
        val pendingSearchQuery = cp.player.app.ui.util.DesktopShell.pendingSearchQuery
        LaunchedEffect(pendingSearchQuery, searchTabAvailable) {
            if (!pendingSearchQuery.isNullOrBlank()) openSearch()
        }
        val backRequested = cp.player.app.ui.util.DesktopShell.backRequested
        LaunchedEffect(backRequested) {
            if (backRequested) {
                mainNav.pop()
                cp.player.app.ui.util.DesktopShell.backRequested = false
            }
        }
        val forwardRequested = cp.player.app.ui.util.DesktopShell.forwardRequested
        LaunchedEffect(forwardRequested) {
            if (forwardRequested) {
                mainNav.forward()
                cp.player.app.ui.util.DesktopShell.forwardRequested = false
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
        val selectedIndex = tabs.indexOfFirst { it.key == selectedTabKey }.takeIf { it >= 0 } ?: 0
        // 顶栏归属的三条硬规则（三端共用，缺一条就是「双顶栏」或「返回键消失」）：
        // 1. 推入的路由页（非 embedded）**自带**顶栏与返回键 —— 壳层顶栏必须让位，否则两条顶栏叠加；
        // 2. 目的地根页是 embedded 的、**不自绘**顶栏 —— 壳层必须替它给标题与返回键；
        // 3. 平板的主 tab 页自己画头部，壳层不画顶栏（改造前也没有）；平板的二级目的地才需要壳层顶栏。
        // 「自带顶栏」= 推入的路由页，以及少数非 embedded 的目的地根（听歌报告自己画
        // `CpRouteScaffold`）。按条目自身的 embedded 判定，而不是只看栈深。
        val routeDrawsOwnChrome = (mainNav.activeEntry as? AppNavKey.Route)?.embedded == false
        val routeOnTop = mainNav.activeStackSize > 1 || routeDrawsOwnChrome
        val onPrimaryDestination = mainNav.currentDestination.isPrimaryTab
        val showTabletShellTopBar = isTablet && !routeOnTop && !onPrimaryDestination
        val showTabletCluster = isTablet && !routeOnTop && onPrimaryDestination
        SideEffect {
            cp.player.app.ui.util.DesktopShell.pageTitle = pageTitle
            cp.player.app.ui.util.DesktopShell.pageCanGoBack = mainNav.canGoBack
            cp.player.app.ui.util.DesktopShell.pageCanGoForward = mainNav.canGoForward
        }

        val expanded = cp.player.app.ui.component.isWindowAdaptiveExpanded()
        val medium = !expanded &&
            cp.player.app.ui.component.LocalWindowAdaptiveInfo.current
                ?.windowSizeClass
                ?.isWidthAtLeastBreakpoint(
                    androidx.window.core.layout.WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND,
                ) == true
        val hasHardwareKeyboard = cp.player.app.ui.util.LocalHardwareKeyboardConnected.current
        val tabletExpanded = expanded &&
            ((cp.player.app.platform.isAndroidPlatform() && !hasHardwareKeyboard) || cp.player.app.ui.util.DesktopShell.isMobileMode)

        val mainSurfaceActive = cp.player.app.ui.util.LocalKeyboardSurfaceActive.current
        val currentTabs by rememberUpdatedState(tabs)
        val currentDestinationId by rememberUpdatedState(mainNav.currentDestination.id)
        val currentSelectTabByKey by rememberUpdatedState(selectTabByKey)
        val mainPagerEntry = remember {
            cp.player.app.ui.util.PagePagerRegistry.Entry(
                surfaceActive = false,
                isVisibleAndLaidOut = true,
                isFallback = true,
                step = { direction ->
                    val list = currentTabs
                    val index = list.indexOfFirst { it.destination.id == currentDestinationId }
                    if (list.size <= 1 || index < 0) {
                        false
                    } else {
                        val delta = if (direction == cp.player.app.ui.util.PagerStepDirection.PREV) -1 else 1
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
            cp.player.app.ui.util.PagePagerRegistry.register(mainPagerEntry)
            onDispose { cp.player.app.ui.util.PagePagerRegistry.unregister(mainPagerEntry) }
        }

        // 全局 Snackbar：收集各页面 / ScreenModel 发出的操作反馈
        val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
        LaunchedEffect(Unit) {
            cp.player.app.ui.util.UiEvents.messages.collect { message ->
                snackbarHostState.showSnackbar(
                    message,
                    withDismissAction = true,
                    duration = androidx.compose.material3.SnackbarDuration.Short,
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
                cp.player.app.ui.util.UiEvents.notify(s.account.qrResumePrompt)
            }
        }

        // seek 没能生效时给出明确反馈（否则失败只表现为「进度条自己弹回原位」）。
        val controller = AppModel.playback
        LaunchedEffect(controller) {
            controller.seekFailures.collect { failure ->
                cp.player.app.ui.util.UiEvents.notify(
                    "无法定位到 ${cp.player.app.ui.util.formatTimeMs(failure.targetMs)}，" +
                        "该音源可能不支持拖动进度",
                )
            }
        }

        val scope = rememberCoroutineScope()
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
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
            cp.player.app.ui.component.BottomBarHideState(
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
            androidx.compose.runtime.snapshotFlow {
                bottomBarHide.visibleHeightPx to bottomBarHide.fraction
            }.collect { (visiblePx, collapse) ->
                cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarVisiblePx = visiblePx
                cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarCollapseFraction = collapse
            }
        }
        SideEffect {
            cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarVisiblePx = bottomBarHide.visibleHeightPx
            cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarCollapseFraction = bottomBarHide.fraction
        }

        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                cp.player.app.ui.component.LocalIsExpanded provides expanded,
                cp.player.app.ui.component.LocalActiveProvider provides activeProvider,
            ) {
                Box(Modifier.fillMaxSize()) {
                    val scrollBehavior = androidx.compose.material3.TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
                    val isVerticalNav = expanded || isTablet

                    if (expanded && !tabletExpanded) {
                        Row(Modifier.fillMaxSize()) {
                            DesktopSidebar(
                                tabs = tabs,
                                selectedDestination = mainNav.currentDestination,
                                contentNavSize = mainNav.activeStackSize,
                                showMessages = showMessages,
                                collapsed = sidebarCollapsed,
                                onToggleCollapse = { sidebarCollapsed = !sidebarCollapsed },
                                onOpenAccount = { mainNav.push(AppRoute.Account) },
                                onOpenUserProfile = { user ->
                                    mainNav.push(
                                        AppRoute.UserProfile(user.uid, user.nickname, user.resourceId),
                                    )
                                },
                                onSelect = selectTabByKey,
                                onOpenSettings = { selectDestination(MainDestination.Settings, false) },
                                onOpenPlaylist = { selectDestination(MainDestination.Playlist(it), false) },
                                onOpenDownloads = { selectDestination(MainDestination.Downloads, false) },
                                onOpenLocalLibrary = { selectDestination(MainDestination.LocalLibrary(0), false) },
                                onOpenLocalFavorites = { selectDestination(MainDestination.LocalLibrary(3), false) },
                                onOpenRecentPlays = { selectDestination(MainDestination.RecentPlays, false) },
                                onOpenMessages = {
                                    if (showMessages) {
                                        selectDestination(MainDestination.Messages, false)
                                        AppModel.refreshUnreadMessages()
                                    }
                                },
                                onOpenAllPlaylists = { selectTab(MainDestination.Library) },
                                onOpenInsights = { selectDestination(MainDestination.Insights, false) },
                                // 侧栏那份歌单列表换了内容（换账号 / 切音源 / 删除）之后，
                                // 已经消失的歌单目的地连同它的栈一起收掉。
                                onSidebarPlaylistsChanged = { ids -> mainNav.pruneMissingPlaylists(ids) },
                            )
                            androidx.compose.material3.Scaffold(
                                modifier = Modifier.weight(1f).nestedScroll(scrollBehavior.nestedScrollConnection),
                                topBar = {
                                    AppTopBar(
                                        // 与发布给桌面标题栏的是同一个值（见上面的 pageTitle），桌面端
                                        // 整条顶栏会提前 return，这里只在没有窗口 chrome 时才用得上。
                                        title = pageTitle,
                                        scrollBehavior = null,
                                        showBack = mainNav.canGoBack,
                                        onBack = { mainNav.pop() },
                                        onOpenSettings = { selectDestination(MainDestination.Settings, false) },
                                        // 宽屏平板的「消息」与侧栏同一落点：**切目的地**（保留侧栏）。
                                        onOpenMessages = {
                                            if (showMessages) {
                                                selectDestination(MainDestination.Messages, false)
                                                AppModel.refreshUnreadMessages()
                                            }
                                        },
                                        // 宽屏平板的账号入口与桌面标题栏语义一致：走内容区路由，侧栏保留。
                                        onOpenAccount = { mainNav.push(AppRoute.Account) },
                                        tabIndex = selectedIndex,
                                        showMessagesAction = showMessages,
                                        showSearchAction = !searchTabAvailable,
                                        onOpenSearch = openSearch,
                                        showDynamicAction = dynamicAvailable && !dynamicTabAvailable,
                                        onOpenDynamic = openDynamic,
                                        // 内容区有详情页时收起壳层顶栏：路由页自带 AppScaffold（平板
                                        // 无 chrome），不收就是双顶栏。桌面端 chrome 接管，无此问题。
                                        hide = routeOnTop,
                                    )
                                },
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ) { padding ->
                                MainNavHost(
                                    mainNav = mainNav,
                                    entryProvider = contentEntryProvider,
                                    activeTabTapNonce = returnSignals.activeTabTapNonce,
                                    backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                                    isVerticalNav = isVerticalNav,
                                    isDesktopRoute = true,
                                    modifier = Modifier.fillMaxSize().padding(padding),
                                )
                            }
                        }
                    } else if (medium || tabletExpanded) {
                        // 「设置」在这一档宽度下的落点就是左侧 rail（见 AppNavigationRail）。
                        // 把这件事发布给窗口标题栏，让它把自己的那颗让出来 —— 否则桌面标题栏
                        // （常驻、跨路由）与 rail 会同时挂一个设置入口，正是 N5 的「同名两落点」。
                        DisposableEffect(Unit) {
                            cp.player.app.ui.util.DesktopShell.settingsInRail = true
                            onDispose { cp.player.app.ui.util.DesktopShell.settingsInRail = false }
                        }
                        val railProfile by AppModel.userProfileFlow.collectAsState()
                        val tabletOverlay = if (isTablet) {
                            TabletFloatingOverlayState(
                                avatarUrl = railProfile?.avatarUrl,
                                showMessagesAction = tabletMessagesAvailable,
                                onOpenAccount = { mainNav.push(AppRoute.Account) },
                                onOpenMessages = {
                                    if (showMessages) {
                                        selectDestination(MainDestination.Messages, false)
                                        AppModel.refreshUnreadMessages()
                                    }
                                },
                            )
                        } else {
                            null
                        }
                        // 平板宽轨的展开态来自设置；快捷入口复用上面那份 navShortcuts。
                        val navRailExpanded by AppModel.navRailExpandedFlow.collectAsState()
                        Row(Modifier.fillMaxSize()) {
                            AppNavigationRail(
                                tabs = tabs,
                                selectedTabKey = selectedTabKey,
                                onSelect = selectTabByKey,
                                showTopActions = !cp.player.app.ui.component.LocalWindowChromeActive.current,
                                onOpenSearch = openSearch,
                                onOpenSettings = { selectDestination(MainDestination.Settings, false) },
                                expanded = navRailExpanded,
                                onToggleExpanded = { AppModel.setNavRailExpanded(!navRailExpanded) },
                                shortcuts = railShortcuts,
                                selectedShortcut = railShortcuts.firstOrNull { mainNav.currentDestination.matches(it) },
                                onSelectShortcut = { shortcut ->
                                    selectDestination(shortcut.destination, true)
                                },
                            )
                            androidx.compose.material3.Scaffold(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (!isTablet) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                                        else Modifier,
                                    ),
                                topBar = {
                                    if (!isTablet || showTabletShellTopBar) {
                                        AppTopBar(
                                            title = pageTitle,
                                            scrollBehavior = if (isTablet) null else scrollBehavior,
                                            // 设置入口只在左侧 rail 里（本分支），顶栏不再画 ——
                                            // 不判就是两颗齿轮。
                                            showSettingsAction = false,
                                            onOpenAccount = { mainNav.push(AppRoute.Account) },
                                            onOpenMessages = {
                                                if (showMessages) {
                                                    selectDestination(MainDestination.Messages, false)
                                                    AppModel.refreshUnreadMessages()
                                                }
                                            },
                                            showMessagesAction = showMessages,
                                            showSearchAction = !searchTabAvailable,
                                            onOpenSearch = openSearch,
                                            showDynamicAction = dynamicAvailable && !dynamicTabAvailable,
                                            onOpenDynamic = openDynamic,
                                            showBack = mainNav.canGoBack,
                                            onBack = { mainNav.pop() },
                                            hide = routeOnTop,
                                        )
                                    }
                                },
                                contentWindowInsets = if (isTablet) {
                                    WindowInsets(0, 0, 0, 0)
                                } else {
                                    androidx.compose.material3.ScaffoldDefaults.contentWindowInsets
                                },
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ) { padding ->
                                Box(Modifier.fillMaxSize().padding(padding)) {
                                    CompositionLocalProvider(
                                        // 悬浮胶囊只压住第一级页面的右上角动作：让页内 action 局部左移
                                        // 96dp 避让（胶囊宽 ≈ 90dp + end 20dp），二级路由页不缩进。
                                        cp.player.app.ui.component.LocalTopActionTrailingInset provides
                                            if (showTabletCluster) 96.dp else 0.dp,
                                    ) {
                                        MainNavHost(
                                            mainNav = mainNav,
                                            entryProvider = contentEntryProvider,
                                            activeTabTapNonce = returnSignals.activeTabTapNonce,
                                            backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                                            isVerticalNav = isVerticalNav,
                                            isDesktopRoute = !isTablet,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    if (tabletOverlay != null && showTabletCluster) {
                                        TabletFloatingCornerCluster(
                                            state = tabletOverlay,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .windowInsetsPadding(
                                                    WindowInsets.safeDrawing.only(
                                                        WindowInsetsSides.Top + WindowInsetsSides.End,
                                                    ),
                                                )
                                                .padding(top = 8.dp, end = 20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        androidx.compose.material3.Scaffold(
                            modifier = Modifier.fillMaxSize()
                                // 只挂顶栏的 scrollBehavior（大标题 → 64dp 靠它）。
                                // 底栏自动隐藏**不**走嵌套滚动 —— 它读内容区上的手指位移。
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            topBar = {
                                AppTopBar(
                                    title = if (mainNav.currentDestination == MainDestination.Home) {
                                        homeTimeGreeting()
                                    } else {
                                        pageTitle
                                    },
                                    scrollBehavior = scrollBehavior,
                                    onOpenSideSheet = { mobileSideSheetOpen = true },
                                    onOpenSettings = { selectDestination(MainDestination.Settings, false) },
                                    onOpenAccount = { mainNav.push(AppRoute.Account) },
                                    onOpenMessages = {
                                        if (showMessages) {
                                            selectDestination(MainDestination.Messages, false)
                                            AppModel.refreshUnreadMessages()
                                        }
                                    },
                                    tabIndex = selectedIndex,
                                    showMessagesAction = showMessages,
                                    showSearchAction = !searchTabAvailable,
                                    onOpenSearch = openSearch,
                                    showDynamicAction = dynamicAvailable && !dynamicTabAvailable,
                                    onOpenDynamic = openDynamic,
                                    // 二级目的地（设置 / 下载 / 最近播放 / 消息 …）是 embedded 页、
                                    // 不自绘顶栏：返回键与标题由壳层给；推入的路由页自带顶栏，这里让位。
                                    showBack = mainNav.canGoBack,
                                    onBack = { mainNav.pop() },
                                    hide = routeOnTop,
                                )
                            },
                            bottomBar = {
                                // 推入的路由页是整页体验：底栏按改造前的做法下沉淡出（只动图形层，
                                // 不改 Scaffold 底栏布局高度，避免转场期间内容区反复重排）。
                                val navBarExitFraction by animateFloatAsState(
                                    targetValue = if (routeOnTop) 1f else 0f,
                                    animationSpec = CpMotion.spatial(),
                                    label = "navBarExitFraction",
                                )
                                AppNavigationBar(
                                    tabs,
                                    selectedTabKey,
                                    selectTabByKey,
                                    hideFraction = bottomBarHide.fraction.coerceIn(0f, 1f),
                                    exitFraction = navBarExitFraction.coerceIn(0f, 1f),
                                    onHeightChanged = { height ->
                                        bottomBarHide.barHeightPx = height.toFloat()
                                        cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarVisiblePx =
                                            bottomBarHide.visibleHeightPx
                                        cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarCollapseFraction =
                                            bottomBarHide.fraction
                                    },
                                )
                            },
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) { padding ->
                            MainNavHost(
                                mainNav = mainNav,
                                entryProvider = contentEntryProvider,
                                activeTabTapNonce = returnSignals.activeTabTapNonce,
                                backEnabled = isMainScreenTop && !isPlayerOverlayExpanded,
                                isVerticalNav = false,
                                isDesktopRoute = false,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(padding)
                                    // 底栏自动隐藏的手势来源：只读观察内容区上的纵向位移，
                                    // 不消费事件（内容照常滚动）—— 理由见 BottomBarHideState。
                                    .observeBottomBarDrag(bottomBarHide),
                            )
                        }
                        // 手机侧边导航：窄屏盖在内容之上，返回键先关它（见 MobileSideSheet）。
                        MobileSideSheet(
                            visible = mobileSideSheetOpen,
                            onDismiss = { mobileSideSheetOpen = false },
                            tabs = tabs,
                            selectedTabKey = selectedTabKey,
                            onSelectTab = selectTabByKey,
                            shortcuts = railShortcuts,
                            messagesAvailable = tabletMessagesAvailable,
                            onOpenSettings = { selectDestination(MainDestination.Settings, false) },
                            onOpenAccount = { mainNav.push(AppRoute.Account) },
                            onSelectShortcut = { shortcut -> selectDestination(shortcut.destination, false) },
                        )
                    }
                }
            }

            // 全局反馈浮岛（M3 Expressive Floating Capsule）
            androidx.compose.material3.SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp, start = 20.dp, end = 20.dp),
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
                            androidx.compose.material3.TextButton(
                                onClick = { data.performAction() },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    horizontal = 8.dp,
                                    vertical = 0.dp,
                                ),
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
    }
}

/**
 * 主壳层的内容宿主：把当前激活目的地的 Nav3 栈交给 [MainNavDisplay] 渲染，
 * 并把 `AppNavigator` 契约换成「作用于当前目的地栈」的那一份。
 */
@Composable
private fun MainNavHost(
    mainNav: cp.player.app.ui.navigation.MainNavState,
    entryProvider: (AppNavKey) -> NavEntry<AppNavKey>,
    activeTabTapNonce: Int,
    backEnabled: Boolean,
    isVerticalNav: Boolean,
    isDesktopRoute: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        CompositionLocalProvider(LocalActiveTabTapNonce provides activeTabTapNonce) {
            ProvideMainAppNavigator(mainNav, LocalRootNavigator.current) {
                // 转场规格只在组合期取一次：`transition` 是普通 lambda，
                // 里面不能调用 @Composable 的 CpMotion 取值函数。
                val pageTransitions = cp.player.app.ui.theme.rememberCpPageTransitions()
                val predictiveBackSetting by AppModel.predictiveBackEnabledFlow.collectAsState()
                val predictiveBackEnabled =
                    cp.player.app.platform.isPredictiveBackSupported() && predictiveBackSetting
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


@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun AppTopBar(
    title: String,
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior? = null,
    /** 最左槽位改为「打开侧边导航」菜单按钮（手机窄屏）；为 null 时保持账号入口。 */
    onOpenSideSheet: (() -> Unit)? = null,
    onOpenMessages: () -> Unit = {},
    showMessagesAction: Boolean = true,
    showSearchAction: Boolean = false,
    onOpenSearch: () -> Unit = {},
    showDynamicAction: Boolean = false,
    onOpenDynamic: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** 顶栏是否画「设置」；rail 分支把它交给左侧栏后传 false（见 rail 分支的 DisposableEffect）。 */
    showSettingsAction: Boolean = true,
    onOpenAccount: () -> Unit = {},
    showBack: Boolean = false,
    onBack: () -> Unit = {},
    tabIndex: Int = -1,
    hide: Boolean = false,
) {    // 桌面自绘标题栏已经承担了「页面标题 + 返回 + 账号 / 设置」四件事（见 DesktopTitleBar），
    // 这里整条让位 —— 否则窗口顶部会叠两条 chrome（44dp 标题栏 + 64dp 顶栏），而顶栏里其实
    // 什么都不剩。判据见 LocalWindowChromeActive：按「标题栏是否接管」而不是按平台，
    // 因为展开态分支的条件是宽度 ≥840dp，宽屏 Android 平板走的也是这套。
    //
    // `hide`：内容区有内嵌详情页（平板，无 chrome）时也整条让位 —— 路由页自带 AppScaffold，
    // 不让位就是双顶栏。桌面端 chrome 判据已提前 return，此参数只对平板生效。
    if (cp.player.app.ui.component.LocalWindowChromeActive.current || hide) return

    val s = cpStrings()
    val isDesktopExpanded = cp.player.app.ui.component.LocalIsExpanded.current
    val topBarInsets = if (isDesktopExpanded) WindowInsets.statusBars else TopAppBarDefaults.windowInsets
    // 账号信息在这里读一次：最左的账号入口要用它（右侧动作不再需要）。
    val profile by AppModel.userProfileFlow.collectAsState()
    val titleBar: @Composable () -> Unit = {
        CpText(title, maxLines = 1)
    }
    // 最左槽位：路由页放返回键，三个 tab 放**账号入口** —— 任何页面这个位置都是同一颗
    // 填充圆钮（与 `CpBackButton` / `CpTopBarActionButton` 同族），位置与样式不再跟着
    // tab 变。账号入口原先在右侧、且只有「我的」页被挪到最左（还是无底色的裸
    // `IconButton`），现在统一到最左、统一形态。
    val navigationIcon: @Composable () -> Unit = if (showBack) {
        {
            CpBackButton(
                onClick = onBack,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    } else if (onOpenSideSheet != null) {
        {
            cp.player.app.ui.component.CpTopBarActionButton(
                cp.player.app.ui.component.TopBarAction(
                    icon = {
                        Icon(
                            Icons.Filled.Menu,
                            contentDescription = s.navigation.musicSpace,
                        )
                    },
                    onClick = onOpenSideSheet,
                ),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    } else {
        {
            cp.player.app.ui.component.CpTopBarActionButton(
                cp.player.app.ui.component.TopBarAction(
                    icon = { AccountEntryContent(profile?.avatarUrl, s.navigation.account) },
                    onClick = onOpenAccount,
                ),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
    // 右侧动作：搜索 / 动态 / 消息 / 设置，一律走 CpTopBarActionButton（与歌单详情页一致的
    // 40dp 填充圆钮、surfaceContainerHighest 底色、onSurface 内容色、4dp 间距、cpPressScale 弹性按压缩放）。
    val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        if (showSearchAction) {
            cp.player.app.ui.component.CpTopBarActionButton(
                cp.player.app.ui.component.TopBarAction(
                    icon = {
                        Icon(Icons.Filled.Search, contentDescription = s.navigation.tabSearch, modifier = Modifier.size(20.dp))
                    },
                    onClick = onOpenSearch,
                )
            )
            Spacer(Modifier.width(4.dp))
        }
        if (showDynamicAction) {
            cp.player.app.ui.component.CpTopBarActionButton(
                cp.player.app.ui.component.TopBarAction(
                    icon = {
                        Icon(
                            Icons.Filled.DynamicFeed,
                            contentDescription = s.navigation.tabDynamic,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = onOpenDynamic,
                )
            )
            Spacer(Modifier.width(4.dp))
        }
        if (showMessagesAction) {
            cp.player.app.ui.component.CpTopBarActionButton(
                cp.player.app.ui.component.TopBarAction(
                    icon = {
                        Icon(
                            Icons.AutoMirrored.Outlined.Message,
                            contentDescription = s.navigation.messages,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = onOpenMessages,
                )
            )
            Spacer(Modifier.width(4.dp))
        }
        if (showSettingsAction) {
            cp.player.app.ui.component.CpTopBarActionButton(
                cp.player.app.ui.component.TopBarAction(
                    icon = {
                        Icon(Icons.Filled.Settings, contentDescription = s.navigation.settings, modifier = Modifier.size(20.dp))
                    },
                    onClick = onOpenSettings,
                )
            )
        }
        Spacer(Modifier.width(8.dp))
    }
    val customInterfaceBg = cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = cp.player.app.ui.component.LocalLiquidGlassEnabled.current
    val scrolledChromeColor = if (liquidGlass) {
        Color.Transparent
    } else {
        if (LocalIsDarkTheme.current) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }.let { if (customInterfaceBg) it.copy(alpha = 0.82f) else it }
    }
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f),
        scrolledContainerColor = scrolledChromeColor,
    )
    val isTopBarCollapsed by remember(scrollBehavior) {
        derivedStateOf {
            val state = scrollBehavior?.state ?: return@derivedStateOf false
            state.collapsedFraction >= 0.65f || state.overlappedFraction > 0.01f
        }
    }
    val topBarGlassModifier = Modifier.cpLiquidGlass(
        preset = cp.player.app.ui.component.LiquidGlassPreset.Chrome,
        enabled = liquidGlass && isTopBarCollapsed,
    )
    CompositionLocalProvider(
        cp.player.app.ui.component.LocalTopBarCollapsed provides isTopBarCollapsed,
    ) {
        if (isDesktopExpanded) {
            TopAppBar(
                navigationIcon = navigationIcon,
                title = titleBar,
                actions = actions,
                modifier = topBarGlassModifier,
                windowInsets = topBarInsets,
                colors = colors,
            )
        } else {
            androidx.compose.material3.LargeTopAppBar(
                navigationIcon = navigationIcon,
                title = titleBar,
                actions = actions,
                modifier = topBarGlassModifier,
                scrollBehavior = scrollBehavior,
                windowInsets = topBarInsets,
                colors = colors,
            )
        }
    }
}

/**
 * 顶栏账号入口的内容：有头像显示头像（圆形裁切），未登录 / 无头像显示人形占位图标。
 * 只作为 `CpTopBarActionButton` 的图标用 —— 账号入口固定在三个 tab 顶栏的**最左**
 * （路由页那个位置是返回键），位置与形态全平台一致。
 */
@Composable
private fun AccountEntryContent(avatarUrl: String?, contentDescription: String) {
    if (!avatarUrl.isNullOrBlank()) {
        AsyncImage(
            model = rememberCoverImageRequest(avatarUrl, targetPx = 128),
            contentDescription = contentDescription,
            modifier = Modifier.size(28.dp).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Icon(Icons.Filled.Person, contentDescription = contentDescription)
    }
}

/**
 * 手机端底部导航栏（参考 PixelPlayerOSS 的悬浮胶囊形态）。
 *
 * @param hideFraction 自动隐藏比例（0 = 全显，1 = 全收），由 [cp.player.app.ui.component.BottomBarHideState]
 *   驱动。实现是**收缩布局高度 + 内容上移 + 裁边**三合一的 layout 修饰符：
 *   高度跟着比例走，Scaffold 给内容区的 bottom padding 因此同步变化（滚动收起时列表
 *   能一直滚到底），而底栏本体保持完整尺寸继续往下沉出界、由 clip 裁掉。
 *   ⚠️ 槽位只量本体高：悬浮间隙与系统 inset 只画在本体内边距里、不进槽位，
 *   否则 Scaffold 会把整条间隙当成内容占位，顶出一条与本体同宽的浅色空带。
 *   `onHeightChanged` 也只回传本体高，迷你播放器按本体高跟随即可、不再按样式补间隙。
 * @param onHeightChanged 回传本体高度（px），给
 *   [cp.player.app.ui.component.BottomBarHideState] 换算隐藏比例用。
 */
@Composable
private fun AppNavigationBar(
    tabs: List<TabItem>,
    selectedTabKey: String,
    onSelect: (String) -> Unit,
    hideFraction: Float = 0f,
    exitFraction: Float = 0f,
    onHeightChanged: (Int) -> Unit = {},
) {
    val s = cpStrings()
    // 底栏外观（PixelPlayerOSS 同款三件套）：样式 / 紧凑 / 圆角，设置页可改。
    val style by AppModel.bottomBarStyleFlow.collectAsState()
    val compact by AppModel.bottomBarCompactFlow.collectAsState()
    val cornerRadiusDp by AppModel.bottomBarCornerRadiusFlow.collectAsState()
    val isFullWidth = style == cp.player.app.ui.theme.BottomBarStyle.FULL_WIDTH
    val animatedBottomBarPadding by animateDpAsState(
        targetValue = if (isFullWidth) 0.dp else 8.dp,
        animationSpec = tween(400),
        label = "bottomBarPadding",
    )
    val targetBarCornerDp = if (isFullWidth) 0.dp else cornerRadiusDp.dp
    val animatedCorner by animateDpAsState(
        targetValue = targetBarCornerDp,
        animationSpec = tween(400),
        label = "bottomBarCorner",
    )
    val contentHeight = if (compact) BOTTOM_BAR_COMPACT_HEIGHT_DP.dp else BOTTOM_BAR_HEIGHT_DP.dp
    val systemInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val sanitizedInset = systemInset.coerceIn(0.dp, MAX_BOTTOM_BAR_SYSTEM_INSET_DP.dp)
    // 悬浮间隙只画在本体下方的 padding 里，不进槽位高度（否则 Scaffold 会把整条间隙当占位顶出浅色空带）。
    val visualBottomGap = if (isFullWidth) 0.dp else sanitizedInset + animatedBottomBarPadding
    val horizontalPadding = if (isFullWidth) {
        0.dp
    } else {
        // 悬浮样式左右至少留 14dp：桌面 inset=0 时不能退化成全宽（Pixel 只跑 Android 才没这坑）。
        if (sanitizedInset > 30.dp) 14.dp else maxOf(sanitizedInset, 14.dp)
    }
    val haptics = cp.player.app.ui.feedback.LocalCpHaptics.current
    val scope = rememberCoroutineScope()
    var lastSearchTapMs by remember { mutableStateOf(0L) }
    val bodyDensity = LocalDensity.current
    val bodyHeightPx = with(bodyDensity) { contentHeight.toPx() }
    fun handleTabClick(tab: TabItem, selected: Boolean) {
        val now = currentTimeMillis()
        if (tab.key == TAB_SEARCH) {
            val isDoubleTap = now - lastSearchTapMs <= SEARCH_DOUBLE_TAP_WINDOW_MS
            lastSearchTapMs = now
            if (!selected) {
                onSelect(tab.key)
            }
            if (isDoubleTap) {
                lastSearchTapMs = 0L
                if (selected) {
                    cp.player.app.ui.util.DesktopShell.searchDoubleTapNonce++
                } else {
                    scope.launch {
                        delay(160L)
                        cp.player.app.ui.util.DesktopShell.searchDoubleTapNonce++
                    }
                }
            }
        } else {
            lastSearchTapMs = 0L
            if (!selected) {
                haptics.perform(cp.player.app.ui.feedback.CpHaptic.Tick)
            }
            onSelect(tab.key)
        }
    }
    Box(
        // ⚠️ 顺序不能反：`clipToBounds()` 必须在 `layout{}` **外侧**。
        // `layout{}` 会把它的整个子树（含内侧的裁切节点）一起平移，裁切框跟着内容走
        // 就永远裁不到东西 —— 表现为「上报给 Scaffold 的高度已经是收缩后的 0，画面上
        // 却照画、点击也照命中」（端上症状：逻辑隐藏了，但还显示、还能触摸）。
        // 放外侧后裁切框固定在本节点左上角、尺寸取内侧量出的 `visible`，
        // 越过下界的部分才会真的被裁掉。
        Modifier
            .clipToBounds()
            .graphicsLayer {
                val exit = exitFraction.coerceIn(0f, 1f)
                if (exit > 0f) {
                    translationY = size.height * exit
                    alpha = 1f - exit
                }
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val bodyVisiblePx = (bodyHeightPx * (1f - hideFraction.coerceIn(0f, 1f)))
                    .roundToInt()
                    .coerceAtLeast(0)
                // 槽位只报本体可见高；本体靠下对齐放置，间隙留在本体下方（不占槽位）。
                // 收起时整块（含间隙）下移 placeable.height - bodyVisiblePx，间隙先沉出、本体再离屏。
                layout(placeable.width, bodyVisiblePx) {
                    placeable.placeRelative(0, bodyVisiblePx - placeable.height)
                }
            },
    ) {
        val customInterfaceBg = cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current
        val liquidGlass = cp.player.app.ui.component.LocalLiquidGlassEnabled.current
        val navBarContainer = if (liquidGlass) {
            Color.Transparent
        } else {
            if (LocalIsDarkTheme.current) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }.let { if (customInterfaceBg) it.copy(alpha = 0.80f) else it }
        }
        val barShape = if (isFullWidth) {
            RoundedCornerShape(topStart = animatedCorner, topEnd = animatedCorner)
        } else {
            // 圆角钳到半高以内：滑杆拉满 60dp 时 90dp 高的栏两端不是半圆胶囊（非紧凑时上限 45dp、紧凑时 32dp）。
            val clampedCornerDp = animatedCorner.coerceAtMost((contentHeight.value / 2f).dp)
            RoundedCornerShape(clampedCornerDp)
        }
        val barModifier = Modifier
            .fillMaxWidth()
            .padding(bottom = visualBottomGap)
            .padding(horizontal = horizontalPadding)
            .background(navBarContainer, barShape)
            .shadow(if (isFullWidth) 0.dp else 3.dp, barShape, clip = false)
            // 只回传**本体**高（`contentHeight`），不要回传含 `visualBottomGap` 的外层高 ——
            // 槽位已改成只量本体，高度口径必须与 `BottomBarHideState.visibleHeightPx` 一致，
            // 否则根层迷你播放器会按「本体 + 间隙」算落点，又顶出一条空带。
            .onSizeChanged { onHeightChanged(bodyHeightPx.roundToInt()) }
            .cpLiquidGlass(
                preset = cp.player.app.ui.component.LiquidGlassPreset.Chrome,
                shape = barShape,
                // 删掉液态玻璃左上→右下的白色 sheen 高光：它会在本体顶边留一层偏白过渡。
                sheenEnabled = false,
            )
            .graphicsLayer {
                val hide = hideFraction.coerceIn(0f, 1f)
                val shadowOverflowPx = 24.dp.toPx()
                rotationX = 0f
                // 旧实现本体只靠槽位收缩下沉（顶对齐 + 外侧 clip），没有任何图形平移；
                // 现在槽位又只量本体，再叠一层平移会双倍下沉。只有退出时才需要
                // `exitFraction` 那层平移（外层已做），本体层保持 0 —— 阴影溢出由
                // `shadow(..., clip = false)` + 外层 clip 处理，不再手补。
                translationY = 0f
            }
        Box(modifier = barModifier.height(contentHeight)) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (isFullWidth) 12.dp else 10.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = selectedTabKey == tab.key
                    val label = tab.labelOf(s.navigation)
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.1f else 1f,
                        animationSpec = cp.player.app.ui.theme.CpMotion.spatialFast(),
                        label = "navIconScale$index",
                    )
                    val itemInteractionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                onClick = { handleTabClick(tab, selected) },
                                role = Role.Tab,
                                indication = null,
                                interactionSource = itemInteractionSource,
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(64.dp, 32.dp),
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = selected,
                                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(100)) +
                                    androidx.compose.animation.scaleIn(
                                        animationSpec = cp.player.app.ui.theme.CpMotion.spatialFast(),
                                    ),
                                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(100)) +
                                    androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(100)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 4.dp)
                                        .background(
                                            MaterialTheme.colorScheme.secondaryContainer,
                                            RoundedCornerShape(16.dp),
                                        ),
                                )
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp, 24.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    },
                            ) {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = label,
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        if (!compact) {
                            Spacer(Modifier.height(4.dp))
                            CpText(
                                label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppNavigationRail(
    tabs: List<TabItem>,
    selectedTabKey: String,
    onSelect: (String) -> Unit,
    showTopActions: Boolean = !cp.player.app.ui.component.LocalWindowChromeActive.current,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /**
     * 设置入口是否画在 rail 里。
     *
     * 与 [showTopActions] **分开**：桌面窗口 chrome 接管时搜索框在标题栏（rail 不该再来一个），
     * 但设置必须留在 rail —— 它就是「平板 / 中等宽度下设置住在左侧栏」这条约定本身。
     * 此时标题栏那颗由 [cp.player.app.ui.util.DesktopShell.settingsInRail] 让位。
     */
    showSettingsAction: Boolean = true,
    /** 展开态：用户主动切换，持久化在 `AppModel.navRailExpandedFlow`。 */
    expanded: Boolean = false,
    onToggleExpanded: () -> Unit = {},
    /** 侧边快捷项的展示顺序（已按设置裁剪）；为空时不画分组。 */
    shortcuts: List<RailShortcut> = emptyList(),
    selectedShortcut: RailShortcut? = null,
    onSelectShortcut: (RailShortcut) -> Unit = {},
) {
    val s = cpStrings()
    val customInterfaceBg = cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = cp.player.app.ui.component.LocalLiquidGlassEnabled.current
    val railContainerColor = if (liquidGlass) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow.let {
                if (customInterfaceBg) it.copy(alpha = 0.78f) else it
            }
    }
    // 平板宽轨（M3E WideNavigationRail）：收起 80dp、展开 220–360dp 区间由组件自己管。
    // 绝不用 fillMaxWidth 的旧写法 —— 那正是「导航栏撑满全屏」的老坑。
    val railState = rememberWideNavigationRailState(
        initialValue = if (expanded) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed,
    )
    // 读 targetValue 而不是 currentValue：动画一开始就切换文字布局，由组件自己负责淡入淡出；
    // 读 currentValue 会让文字等到动画结束才「啪」地出现。
    val railExpanded = railState.targetValue.isExpandedValue()
    // 外部设置变化（设置页开关 / 恢复默认）时同步组件内部状态。
    LaunchedEffect(expanded) {
        if (expanded != railState.targetValue.isExpandedValue()) {
            if (expanded) railState.expand() else railState.collapse()
        }
    }
    val shellHaptics = cp.player.app.ui.feedback.LocalCpHaptics.current
    val railScope = rememberCoroutineScope()
    var lastSearchTapMs by remember { mutableStateOf(0L) }
    fun handleRailTabClick(tab: TabItem, selected: Boolean) {
        val now = currentTimeMillis()
        if (tab.key == TAB_SEARCH) {
            val isDoubleTap = now - lastSearchTapMs <= SEARCH_DOUBLE_TAP_WINDOW_MS
            lastSearchTapMs = now
            if (!selected) {
                onSelect(tab.key)
            }
            if (isDoubleTap) {
                lastSearchTapMs = 0L
                if (selected) {
                    cp.player.app.ui.util.DesktopShell.searchDoubleTapNonce++
                } else {
                    railScope.launch {
                        delay(160L)
                        cp.player.app.ui.util.DesktopShell.searchDoubleTapNonce++
                    }
                }
            }
        } else {
            lastSearchTapMs = 0L
            if (!selected) {
                shellHaptics.perform(cp.player.app.ui.feedback.CpHaptic.Tick)
            }
            onSelect(tab.key)
        }
    }
    WideNavigationRail(
        modifier = Modifier
            .fillMaxHeight()
            .cpLiquidGlass(
                preset = cp.player.app.ui.component.LiquidGlassPreset.Chrome,
            ),
        state = railState,
        colors = androidx.compose.material3.WideNavigationRailDefaults.colors(
            containerColor = railContainerColor,
        ),
        arrangement = railArrangement(),
        contentPadding = railContentPadding(railExpanded),
    ) {
        val haptics = cp.player.app.ui.feedback.LocalCpHaptics.current
        // ⚠️ 必须 fillMaxWidth：WideNavigationRail 的内容列按最宽子项量宽（收起时
        // 只有 50dp 左右），不撑满时 CenterHorizontally 只在自身宽度内居中 —
        // 搜索/设置那列就贴在栏左边，看着是「没居中」。撑满后才真居中于整栏。
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 宽轨自己的展开 / 收起开关：与设置同列，任何档位都在。
            cp.player.app.ui.component.CpTopBarActionButton(
                cp.player.app.ui.component.TopBarAction(
                    icon = {
                        Icon(
                            if (railExpanded) Icons.Filled.MenuOpen else Icons.Filled.Menu,
                            contentDescription = if (railExpanded) {
                                s.navigation.collapseSidebar
                            } else {
                                s.navigation.expandSidebar
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = onToggleExpanded,
                ),
            )
            if (showTopActions) {
                    // M3 Expressive 导航栏左上角方形圆角搜索按钮（Rail FAB 语义）
                    Surface(
                        onClick = onOpenSearch,
                        modifier = Modifier
                            .size(52.dp)
                            .cpPressScale(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shadowElevation = 2.dp,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = s.navigation.tabSearch,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
            }
            if (showSettingsAction) {
                cp.player.app.ui.component.CpTopBarActionButton(
                    cp.player.app.ui.component.TopBarAction(
                        icon = {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = s.navigation.settings,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = onOpenSettings,
                    ),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            tabs.forEach { tab ->
                val selected = selectedTabKey == tab.key
                val label = tab.labelOf(s.navigation)
                WideNavigationRailItem(
                    selected = selected,
                    onClick = { handleRailTabClick(tab, selected) },
                    icon = {
                        Icon(
                            if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = label,
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    label = if (railExpanded) {
                        {
                            CpText(
                                label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    } else {
                        null
                    },
                    railExpanded = railExpanded,
                    colors = WideNavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTextColorTopIconPosition = MaterialTheme.colorScheme.primary,
                        selectedTextColorStartIconPosition = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedIndicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                )
            }
            if (shortcuts.isNotEmpty()) {
                RailGroupSpacer(railExpanded)
                shortcuts.forEach { shortcut ->
                    RailShortcutItem(
                        shortcut = shortcut,
                        selected = shortcut == selectedShortcut,
                        railExpanded = railExpanded,
                        onClick = { onSelectShortcut(shortcut) },
                        labels = s.navigation,
                    )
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

@Composable
private fun TabletFloatingCornerCluster(
    state: TabletFloatingOverlayState,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val isDark = LocalIsDarkTheme.current
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = cp.player.app.ui.theme.cpElevatedSurface(),
        tonalElevation = 0.dp,
        shadowElevation = if (isDark) 6.dp else 4.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.18f else 0.24f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TabletFloatingClusterButton(onClick = state.onOpenAccount) {
                AccountEntryContent(state.avatarUrl, s.navigation.account)
            }
            if (state.showMessagesAction) {
                TabletFloatingClusterButton(onClick = state.onOpenMessages) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Message,
                        contentDescription = s.navigation.messages,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TabletFloatingClusterButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(38.dp)
            .cpPressScale(),
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}
