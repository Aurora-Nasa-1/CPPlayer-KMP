package cp.player.app.ui.screen

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloat
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpLiquidGlass
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpNestedSurface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import cp.player.app.ui.theme.CpMotion
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import coil3.compose.AsyncImage
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.compositionModel
import cp.player.app.ui.navigation.PageMotion
import cp.player.app.ui.util.LocalRootNavigator
import cp.player.app.ui.navigation.PageStack
import cp.player.app.ui.navigation.RouteDisplay
import cp.player.app.ui.navigation.rememberPageStack
import cp.player.app.AppModel
import cp.player.app.auth.QrLoginStore
import cp.player.app.i18n.NavigationStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.StackAppNavigator
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpBackButton
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.observeBottomBarDrag
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.navigation.socialNavigationState
import cp.player.core.music.PlaylistSummary


/**
 * 「上次的扫码登录还没扫完」的启动提示**每个进程只给一次**。
 *
 * ⚠️ 必须是进程级、不能放 composable 的 `remember`：MainScreen 在手机端会被账号 /
 * 设置 / 专辑等路由页盖住而**离开组合**，返回时它的 `LaunchedEffect(Unit)` 会重跑，
 * remember 版就成了「每次从子页面返回都再弹一遍」。
 */
private val qrResumePromptShownProviders = mutableSetOf<String>()

/**
 * 三个主 tab 的 RoutePage 实例：**会话级稳定，整个 app 生命周期只建一次**。
 *
 * ⚠️ 绝不能放回 `MainScreen.Content()` 的 `remember { }`：MainScreen 被根栈 push 覆盖
 * （手机端进专辑 / 设置 / 账号 …）时整棵组合被丢弃、remember 槽位全丢，返回时会**新建**
 * RoutePage 实例。而 `rememberScreenModel` 按**实例**键控模型（ScreenLifecycleStore）——
 * 实例一换，首页 / 曲库的模型连同数据全部重建：返回瞬间先闪 loading、整页重新发请求，
 * 等数据回来结构才稳定；这段窗口里 saveable 快照（含各 tab 滚动位置）的恢复时机被打乱，
 * 数据量一变还会让恢复值落空 —— 「从详情页返回后界面回到顶部」的主因之一。
 * 实例稳定后，模型与数据跨 push/pop 存活，返回即出内容、结构零翻转，快照精确恢复。
 */
private const val TAB_HOME = "home"
private const val TAB_SEARCH = "search"
private const val TAB_DYNAMIC = "dynamic"
private const val TAB_LIBRARY = "library"

private val HOME_TAB = TabItem(TAB_HOME, HomeScreen(), { it.tabHome }, Icons.Filled.Home, Icons.Outlined.Home)
private val SEARCH_TAB = TabItem(TAB_SEARCH, SearchScreen(), { it.tabSearch }, Icons.Filled.Search, Icons.Outlined.Search)
private val DYNAMIC_TAB =
    TabItem(TAB_DYNAMIC, DynamicScreen(), { it.tabDynamic }, Icons.Filled.DynamicFeed, Icons.Outlined.DynamicFeed)
private val LIBRARY_TAB =
    TabItem(TAB_LIBRARY, LibraryScreen(), { it.tabLibrary }, Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic)

/** 稳定 tab 身份：搜索与动态共用第 2 个位置，但它们是两份独立的状态与模型。 */
private val LocalDesktopTabs = compositionLocalOf<List<TabItem>> { emptyList() }
private val LocalDesktopTabKey = compositionLocalOf { TAB_HOME }
private val LocalDesktopVisitedTabs = compositionLocalOf<List<String>> { listOf(TAB_HOME) }
private val LocalTabletFloatingOverlay = compositionLocalOf<TabletFloatingOverlayState?> { null }

private data class TabletFloatingOverlayState(
    val avatarUrl: String?,
    val showMessagesAction: Boolean,
    val onOpenAccount: () -> Unit,
    val onOpenMessages: () -> Unit,
)

/** Responsive application shell for the four primary destinations. */
class MainScreen : RoutePage {
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        // 文案层（本页其余字面量属 I18N.md 批次 6，尚未迁移）。
        val s = cpStrings()
        // 导航策略与音源能力。搜索 / 动态共用第 2 个位置，但选中态存的是**稳定 key**
        // 而不是索引：设置一切换，索引 1 的含义就从搜索变成动态，用索引会把选中页、
        // 滚动快照和 ScreenModel 全部错配到另一页上。
        val activeProvider by AppModel.activeProviderFlow.collectAsState()
        val socialNavigation = socialNavigationState(activeProvider)
        val isTablet = cp.player.app.ui.component.isTabletLayout()
        val tabletDynamicAvailable = socialNavigation.feed == cp.player.app.presentation.SocialAvailability.Available
        val tabletMessagesAvailable = socialNavigation.inbox == cp.player.app.presentation.SocialAvailability.Available
        val dynamicAvailable = socialNavigation.dynamicAvailable
        val dynamicAsTab = socialNavigation.dynamicAsTab
        val searchAsTab = !dynamicAsTab
        val showMessages = socialNavigation.showMessages
        val tabs = remember(isTablet, tabletDynamicAvailable, dynamicAsTab) {
            when {
                isTablet && tabletDynamicAvailable -> listOf(HOME_TAB, DYNAMIC_TAB, LIBRARY_TAB)
                isTablet -> listOf(HOME_TAB, LIBRARY_TAB)
                dynamicAsTab -> listOf(HOME_TAB, DYNAMIC_TAB, LIBRARY_TAB)
                else -> listOf(HOME_TAB, SEARCH_TAB, LIBRARY_TAB)
            }
        }
        val selectedTabKeyState = rememberSaveable { mutableStateOf(TAB_HOME) }
        var selectedTabKey by selectedTabKeyState
        // ⚠️ 必须是 saveable：MainScreen 被根栈 push 覆盖（手机端进专辑 / 设置 / 账号 …）
        // 时整棵组合被丢弃，非 saveable 的 remember 会把「访问过哪些 tab」清回只剩当前页 ——
        // 返回时其他 tab 不再参与组合，它们的滚动状态只能靠 saveable 快照**懒恢复**
        // （等下次切过去才消费），而 tab 页的模型随实例重建会重载数据，结构一旦翻转
        // 懒恢复就落空 —— 「从详情页返回、切个 tab 就回到顶部」即由此而来。
        // 改为 saveable 后，访问过的 tab 在返回的同一帧全部恢复组合，
        // 与离开时的结构完全一致，快照精确命中。
        val visitedTabs = rememberSaveable(
            saver = listSaver(
                save = { it.toList() },
                restore = { mutableStateListOf<String>().apply { addAll(it) } },
            ),
        ) { mutableStateListOf(TAB_HOME) }
        val navigator = LocalRootNavigator.current
        val rootAppNavigator = LocalAppNavigator.current
        // tab 集合切换（搜索 ↔ 动态）时，把选中 key 与访问历史收敛到当前真实存在的 tab。
        // 搜索被替换成动态时，原本停在搜索上的用户自然落到动态；反向同理。
        androidx.compose.runtime.LaunchedEffect(tabs.map { it.key }, selectedTabKey) {
            val activeKeys = tabs.mapTo(mutableSetOf()) { it.key }
            val effectiveKey = if (selectedTabKey in activeKeys) {
                selectedTabKey
            } else {
                when (selectedTabKey) {
                    TAB_SEARCH -> if (TAB_DYNAMIC in activeKeys) TAB_DYNAMIC else TAB_HOME
                    TAB_DYNAMIC -> if (TAB_SEARCH in activeKeys) TAB_SEARCH else TAB_HOME
                    else -> TAB_HOME
                }
            }
            if (effectiveKey != selectedTabKey) selectedTabKey = effectiveKey
            val pruned = visitedTabs.filter { it in activeKeys }.toMutableList()
            if (effectiveKey !in pruned) pruned.add(effectiveKey)
            if (pruned != visitedTabs) {
                visitedTabs.clear()
                visitedTabs.addAll(pruned)
            }
        }
        // CompositionLocal 的 value 必须在内容不变时保持同一个引用，否则
        // startProviders 每帧都把 compositionLocalMap 当新 Map 做全量 equals
        // （JFR 实测：这里每帧 toList() 贡献了 82% 的 TrieNode 分配 + 20% 的
        // areEqual CPU，把整棵子树拖进重组）。derivedStateOf 只在 visitedTabs
        // 真正变化时才产生新 List，其余帧复用同一引用让 equals 短路。
        val visitedTabsSnapshot = remember { derivedStateOf { visitedTabs.toList() } }
        val selectedIndex = tabs.indexOfFirst { it.key == selectedTabKey }
            .takeIf { it >= 0 } ?: 0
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
        val paneStack = rememberPageStack(DesktopContentRootScreen, "content-routes")
        val contentNavigator = paneStack.takeIf { expanded || medium }
        LaunchedEffect(contentNavigator) {
            if (contentNavigator == null) paneStack.discardHiddenDetails()
        }
        val playerOverlay = cp.player.app.ui.navigation.LocalPlayerOverlayController.current
        val contentAppNavigator = remember(contentNavigator, navigator, playerOverlay) {
            contentNavigator?.let { StackAppNavigator(it, navigator ?: it, playerOverlay) }
        }
        val isPlayerOverlayExpanded = playerOverlay?.isExpanded == true
        val isPlayerOverlayVisible = playerOverlay?.isVisibleOnScreen == true
        val controller = AppModel.playback
        val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
        // 宽屏右侧面板的当前形态。原本是「desktopPlaylist + desktopSettingsOpen」两个
        // 独立状态，再加「下载管理 / 最近播放」两个面板就会变成四份状态彼此清理 ——
        // 漏清一份，两个面板就会同时留在屏上。收敛成一个互斥量。
        //
        // 注意「面板」与「内容区路由」是两层：desktopPane 只管盖在内容层上的**面板**；
        // 详情页路由走内嵌 Navigator，不经过这里。
        //
        // ⚠️ 必须是 saveable：当从深层设置子页面返回时保留所开面板，避免状态意外重置；切 tab 时自动收起。
        var desktopPane by rememberSaveable(stateSaver = DesktopPaneSaver) { mutableStateOf<DesktopPane>(DesktopPane.Tabs) }
        // 默认收缩为 rail：宽屏首屏优先给内容区，展开态由用户主动切换。
        // 不用 rememberSaveable：旧会话保存的展开态会盖掉新默认值，而首屏就该是收缩的。
        var sidebarCollapsed by remember { mutableStateOf(true) }
        // 消息面板右栏是否已经打开了某个会话（= 屏幕底部多了一条固定输入栏）。
        // 由 `MessagesPane` 上报：小播放器与输入栏抢同一块底部空间时让位给输入栏 ——
        // 与窄屏 `ChatScreen` 同一条规则（那条在 `App.kt` 的全局宿主里判
        // `navigator.lastItem`，桌面宽屏的对话在面板右栏里，只有这里知道）。
        var messagesChatOpen by remember { mutableStateOf(false) }
        val contentHasChat = contentNavigator?.lastItem is ChatScreen
        // 面板一旦切走就**立刻**复位「对话已打开」信号（小播放器让位）——
        // MessagesPane 自己的 DisposableEffect 要等 AnimatedContent 淡出（160ms）才 onDispose，
        // 那期间小播放器缺席、表现为收起消息面板后的一次闪动。这里在 desktopPane 变化的同一帧复位。
        androidx.compose.runtime.LaunchedEffect(desktopPane, contentHasChat) {
            if (desktopPane != DesktopPane.Messages) {
                messagesChatOpen = false
                cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = contentHasChat
            }
        }
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose {
                cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = false
                // ⚠️ 离开 MainScreen 跳转到子页面时，不在此将 miniPlayerBottomBarVisiblePx 置 0：
                // 子页面已由 App.kt 根据 mainScreenVisible=false 分支处理（bottomGap 为 navigationBarInset）。
                // 若在此处重置为 0，返回 MainScreen 时在重组与首帧测量完成前会短暂读到 0px，
                // 导致 MiniPlayer 沉到底部挡住导航栏。
            }
        }
        val returnSignals = remember { cp.player.app.ui.navigation.NavigationReturnSignalState() }
        val visitedPanes = rememberSaveable(
            saver = listSaver(
                save = { it.toList() },
                restore = { mutableStateListOf<String>().apply { addAll(it) } },
            ),
        ) { mutableStateListOf<String>() }
        val selectTab: (String) -> Unit = { key ->
            val alreadyActive = desktopPane == DesktopPane.Tabs &&
                selectedTabKey == key &&
                (contentNavigator?.size ?: 1) <= 1
            desktopPane = DesktopPane.Tabs
            // 内容区若有内嵌详情页（专辑 / 搜索结果 …），切 tab 前先弹回栈根 ——
            // 否则目标 tab 被压在栈下，看起来「点了没反应」。
            contentNavigator?.popUntilRoot()
            if (alreadyActive) {
                returnSignals.notifyActiveTabTapped()
            } else {
                if (key !in visitedTabs) visitedTabs.add(key)
                selectedTabKey = key
            }
        }
        // 搜索 / 动态不一定占 tab：设置里让动态替代搜索时，搜索移到顶栏动作位；
        // 没启用替代时，动态也可以从顶栏 / 窗口标题栏直接打开。两者都走同一套落点。
        val openSearch: () -> Unit = {
            if (!isTablet && searchAsTab) {
                selectTab(TAB_SEARCH)
            } else {
                desktopPane = DesktopPane.Tabs
                val nav = contentNavigator
                if (nav?.lastItem !is SearchScreen) {
                    nav?.popUntilRoot()
                    (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Search())
                }
            }
        }
        val openDynamic: () -> Unit = {
            if (isTablet || dynamicAsTab) {
                if (TAB_DYNAMIC in tabs.map { it.key }) selectTab(TAB_DYNAMIC)
            } else {
                desktopPane = DesktopPane.Tabs
                val nav = contentNavigator
                nav?.popUntilRoot()
                (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Dynamic())
            }
        }
        val openTabletSettings: () -> Unit = {
            desktopPane = DesktopPane.Tabs
            val nav = contentNavigator
            if (nav?.lastItem !is SettingsScreen) {
                nav?.popUntilRoot()
                (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Settings)
            }
        }
        val openTabletAccount: () -> Unit = {
            desktopPane = DesktopPane.Tabs
            val nav = contentNavigator
            if (nav?.lastItem !is AccountScreen) {
                nav?.popUntilRoot()
                (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Account)
            }
        }
        val openTabletMessages: () -> Unit = {
            if (tabletMessagesAvailable) {
                desktopPane = DesktopPane.Tabs
                val nav = contentNavigator
                if (nav?.lastItem !is MessagesScreen) {
                    nav?.popUntilRoot()
                    (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Messages)
                }
                AppModel.refreshUnreadMessages()
            }
        }
        val closeDesktopOverlay = { desktopPane = DesktopPane.Tabs }

        // 桌面自绘标题栏渲染在 Navigator **之上**，够不到这里的局部状态，所以标题栏上的
        // 「设置」走 DesktopShell 这条单向指令。消费后**立刻**置回 false —— 否则从设置面板
        // 切回其它面板时，会被残留的 true 再弹回设置页。协议说明见 DesktopShell 的 KDoc。
        val settingsRequested = cp.player.app.ui.util.DesktopShell.settingsRequested
        androidx.compose.runtime.LaunchedEffect(settingsRequested) {
            if (settingsRequested) {
                desktopPane = DesktopPane.Settings
                cp.player.app.ui.util.DesktopShell.settingsRequested = false
            }
        }

        // 标题栏上的「消息」：与 settingsRequested 逐字同一套协议（入口在窗口 chrome 上，
        // 面板开关在这里）。消费时顺手刷一次未读数 —— 用户点它就是要看有没有新消息。
        // 入口被设置隐藏、或当前音源不支持私信时，指令直接丢弃，且**不请求未读数**。
        val messagesRequested = cp.player.app.ui.util.DesktopShell.messagesRequested
        androidx.compose.runtime.LaunchedEffect(messagesRequested, showMessages) {
            if (messagesRequested) {
                if (showMessages) {
                    desktopPane = DesktopPane.Messages
                    AppModel.refreshUnreadMessages()
                }
                cp.player.app.ui.util.DesktopShell.messagesRequested = false
            }
        }
        androidx.compose.runtime.LaunchedEffect(showMessages) {
            if (!showMessages && desktopPane == DesktopPane.Messages) {
                desktopPane = DesktopPane.Tabs
            }
        }

        // 标题栏上的「动态」：动态没占 tab 时，从窗口 chrome 打开内容区路由页。
        val dynamicRequested = cp.player.app.ui.util.DesktopShell.dynamicRequested
        androidx.compose.runtime.LaunchedEffect(dynamicRequested, dynamicAsTab) {
            if (dynamicRequested) {
                cp.player.app.ui.util.DesktopShell.dynamicRequested = false
                if (dynamicAvailable) openDynamic()
            }
        }

        // 标题栏上的「账号」：同一来路，但消费动作是**内容区路由** —— push 进内嵌
        // Navigator（侧栏保留、返回回到原处），不是切面板。账号页内部的二级跳转
        // （我的主页 / 消息 / 切换音源）由 `LocalNavigator` 自动落进同一条栈。
        // 窄屏没有内嵌 Navigator，回落到根 Navigator（手机顶栏入口本来也是这么走的）。
        val accountRequested = cp.player.app.ui.util.DesktopShell.accountRequested
        androidx.compose.runtime.LaunchedEffect(accountRequested) {
            if (accountRequested) {
                cp.player.app.ui.util.DesktopShell.accountRequested = false
                desktopPane = DesktopPane.Tabs
                (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Account)
            }
        }

        val downloadsRequested = cp.player.app.ui.util.DesktopShell.downloadsRequested
        androidx.compose.runtime.LaunchedEffect(downloadsRequested, expanded, tabletExpanded) {
            if (downloadsRequested) {
                cp.player.app.ui.util.DesktopShell.downloadsRequested = false
                if (expanded && !tabletExpanded) {
                    desktopPane = DesktopPane.Downloads
                } else {
                    (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Downloads())
                }
            }
        }

        val openSearchRequested = cp.player.app.ui.util.DesktopShell.openSearchRequested
        androidx.compose.runtime.LaunchedEffect(openSearchRequested, isTablet, searchAsTab) {
            if (openSearchRequested) {
                cp.player.app.ui.util.DesktopShell.openSearchRequested = false
                openSearch()
            }
        }

        val requestedTabIndex = cp.player.app.ui.util.DesktopShell.requestedTabIndex
        androidx.compose.runtime.LaunchedEffect(requestedTabIndex, tabs) {
            val idx = requestedTabIndex
            if (idx != null) {
                cp.player.app.ui.util.DesktopShell.requestedTabIndex = null
                if (idx in tabs.indices) {
                    selectTab(tabs[idx].key)
                }
            }
        }

        // 标题栏全局搜索框投递的关键词：搜索占 tab 时这里**只切 tab、不消费** —— 关键词
        // 要留给 SearchScreen 喂给它自己的 ScreenModel；搜索被动态替代时，则把 SearchScreen
        // 作为内容区路由页推出去，同样由它消费关键词。两个消费者会互相抢，见 DesktopShell 的说明。
        val pendingSearchQuery = cp.player.app.ui.util.DesktopShell.pendingSearchQuery
        androidx.compose.runtime.LaunchedEffect(pendingSearchQuery, searchAsTab, isTablet) {
            if (!pendingSearchQuery.isNullOrBlank()) {
                desktopPane = DesktopPane.Tabs
                if (!isTablet && searchAsTab) {
                    // 与 selectTab 同理：先把内嵌详情页弹回栈根，否则搜索 tab 被压在栈下。
                    contentNavigator?.popUntilRoot()
                    if (TAB_SEARCH !in visitedTabs) visitedTabs.add(TAB_SEARCH)
                    selectedTabKey = TAB_SEARCH
                } else {
                    contentNavigator?.popUntilRoot()
                    (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Search())
                }
            }
        }

        // 内嵌内容栈的深度：**读在组合里**（Navigator 的 items 是快照列表），push / pop
        // 都会驱动本层重组并重新发布下面的 pageCanGoBack —— 标题栏的返回键因此能跟着
        // 「内容区是否有详情页」走，而不只是跟着面板开关走。
        val contentNavSize = contentNavigator?.size ?: 1

        // 当前页面的标题：桌面标题栏要显示它，而标题栏在 Navigator 之上、拿不到这里的局部状态，
        // 所以用 SideEffect 发布到 DesktopShell。同值写入不触发重组，每次重组都写一遍没有开销。
        val pageTitle = when (val pane = desktopPane) {
            DesktopPane.Tabs -> tabs.firstOrNull { it.key == selectedTabKey }?.labelOf(s.navigation).orEmpty()
            DesktopPane.Settings -> s.navigation.settings
            DesktopPane.Downloads -> s.navigation.downloads
            is DesktopPane.LocalLibrary -> when (pane.initialTab) {
                3 -> s.navigation.localLiked
                4 -> s.navigation.localPlaylists
                else -> s.navigation.localMusic
            }
            DesktopPane.RecentPlays -> s.navigation.recentPlays
            DesktopPane.Messages -> s.navigation.messages
            is DesktopPane.Playlist -> pane.playlist.name
        }
        androidx.compose.runtime.SideEffect {
            cp.player.app.ui.util.DesktopShell.pageTitle = pageTitle
            // 可返回 = 面板开着（可收起）**或**内容区内嵌栈有详情页（可出栈）。
            // 内嵌栈里的路由页自己会经 `CpRouteScaffold` 声明 DesktopRouteTitle 盖住标题，
            // 但「有没有返回键」必须由这里给出 —— 标题栏只读 pageCanGoBack。
            cp.player.app.ui.util.DesktopShell.pageCanGoBack =
                desktopPane != DesktopPane.Tabs || contentNavSize > 1
            cp.player.app.ui.util.DesktopShell.pageCanGoForward =
                desktopPane == DesktopPane.Tabs && (contentNavigator?.canForward == true)
        }

        val mainSurfaceActive = cp.player.app.ui.util.LocalKeyboardSurfaceActive.current
        val currentTabs by androidx.compose.runtime.rememberUpdatedState(tabs)
        val currentSelectedIndex by androidx.compose.runtime.rememberUpdatedState(selectedIndex)
        val currentSelectTab by androidx.compose.runtime.rememberUpdatedState(selectTab)
        val mainPagerEntry = remember {
            cp.player.app.ui.util.PagePagerRegistry.Entry(
                surfaceActive = mainSurfaceActive && desktopPane == DesktopPane.Tabs && contentNavSize == 1,
                isVisibleAndLaidOut = true,
                isFallback = true,
                step = { direction ->
                    val list = currentTabs
                    if (list.size <= 1) false
                    else {
                        val delta = if (direction == cp.player.app.ui.util.PagerStepDirection.PREV) -1 else 1
                        val targetIdx = (currentSelectedIndex + delta).coerceIn(0, list.lastIndex)
                        if (targetIdx == currentSelectedIndex) false
                        else {
                            currentSelectTab(list[targetIdx].key)
                            true
                        }
                    }
                },
            )
        }
        androidx.compose.runtime.SideEffect {
            mainPagerEntry.surfaceActive = mainSurfaceActive && desktopPane == DesktopPane.Tabs && contentNavSize == 1
        }
        androidx.compose.runtime.DisposableEffect(mainPagerEntry) {
            cp.player.app.ui.util.PagePagerRegistry.register(mainPagerEntry)
            onDispose { cp.player.app.ui.util.PagePagerRegistry.unregister(mainPagerEntry) }
        }
        if (cp.player.app.platform.isAndroidPlatform()) {
            cp.player.app.platform.BackHandler(
                enabled = expanded && !tabletExpanded && desktopPane != DesktopPane.Tabs && !isPlayerOverlayExpanded && navigator?.lastItem === this@MainScreen,
            ) {
                closeDesktopOverlay()
            }
        }

        // 标题栏上的返回键 → 先弹内嵌内容栈，弹不掉了再收内嵌面板。
        // 消费后立刻置回 false，协议见 DesktopShell。
        val backRequested = cp.player.app.ui.util.DesktopShell.backRequested
        androidx.compose.runtime.LaunchedEffect(backRequested) {
            if (backRequested) {
                val nav = contentNavigator
                if (desktopPane == DesktopPane.Tabs && nav != null && nav.size > 1) {
                    nav.pop()
                } else {
                    closeDesktopOverlay()
                }
                cp.player.app.ui.util.DesktopShell.backRequested = false
            }
        }

        val forwardRequested = cp.player.app.ui.util.DesktopShell.forwardRequested
        androidx.compose.runtime.LaunchedEffect(forwardRequested) {
            if (forwardRequested) {
                val nav = contentNavigator
                if (desktopPane == DesktopPane.Tabs && nav != null && nav.canForward) {
                    nav.forward()
                }
                cp.player.app.ui.util.DesktopShell.forwardRequested = false
            }
        }

        // 全局 Snackbar：收集各 RoutePage/ScreenModel 发出的操作反馈
        androidx.compose.runtime.LaunchedEffect(Unit) {
            cp.player.app.ui.util.UiEvents.messages.collect { message ->
                snackbarHostState.showSnackbar(
                    message,
                    withDismissAction = true,
                    duration = androidx.compose.material3.SnackbarDuration.Short,
                )
            }
        }

        // 「上次的扫码登录还没扫完」的启动提示。
        //
        // 场景：用户在登录页看到二维码后切到手机 App 去扫，本进程被系统回收 ——
        // 二维码现场由 `QrLoginStore` 落盘（见它的 KDoc）。这里只负责让用户知道
        // 「那张二维码还在、不用从头来」，现场本身由登录页自己恢复。
        //
        // ⚠️ 必须排在上面那条 `LaunchedEffect` **之后**：UiEvents 是 replay = 0 的
        // SharedFlow，先发后订阅就丢了；两条都是 `LaunchedEffect(Unit)`，按声明顺序启动。
        val activeProviderForQr by AppModel.activeProviderFlow.collectAsState()
        androidx.compose.runtime.LaunchedEffect(activeProviderForQr?.id) {
            val providerId = activeProviderForQr?.id ?: return@LaunchedEffect
            if (providerId.isNotBlank() &&
                providerId !in qrResumePromptShownProviders &&
                QrLoginStore.hasPending(providerId)
            ) {
                qrResumePromptShownProviders.add(providerId)
                cp.player.app.ui.util.UiEvents.notify(s.account.qrResumePrompt)
            }
        }

        // seek 没能生效时给出明确反馈。
        //
        // 没有这条通道时，失败只能表现为「进度条自己弹回原位」——用户无法区分
        // 「我拖错了」和「这个音源根本不能定位」，也就是最初的「拖了没反应」。
        androidx.compose.runtime.LaunchedEffect(controller) {
            controller.seekFailures.collect { failure ->
                cp.player.app.ui.util.UiEvents.notify(
                    "无法定位到 ${cp.player.app.ui.util.formatTimeMs(failure.targetMs)}，" +
                        "该音源可能不支持拖动进度",
                )
            }
        }

        val scope = rememberCoroutineScope()

        // 切走搜索页或打开内嵌面板时清除焦点，避免常驻 Tab 组合导致安卓光标/手柄与软键盘悬空残留。
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        LaunchedEffect(selectedTabKey, desktopPane) {
            focusManager.clearFocus()
        }

        // 窄屏底栏「上滑自动隐藏」：状态 + 设置项接线。手势由内容区上的
        // `observeBottomBarDrag` 直接喂进来 —— **不走嵌套滚动**（理由见
        // `BottomBarHideState` 的 KDoc：安卓端那条链会被下拉刷新 / 顶栏 scrollBehavior 截断）。
        // 宽屏走侧栏没有底栏，观察器不挂也不会有任何行为。
        val bottomBarAutoHide by AppModel.bottomBarAutoHideFlow.collectAsState()
        // 兜底高度：NavigationBar 实测高度回传前先用它。「测不到高度就不动」会让整个
        // 特性退化成「怎么滑都不收」。密度在这里先读出来 —— `remember` 的 lambda 不是
        // @Composable，不能在它里面读 CompositionLocal。
        val bottomBarFallbackHeightPx = with(LocalDensity.current) { 80.dp.toPx() }
        val bottomBarHide = remember {
            cp.player.app.ui.component.BottomBarHideState(
                scope = scope,
                fallbackHeightPx = bottomBarFallbackHeightPx,
            )
        }
        androidx.compose.runtime.LaunchedEffect(bottomBarAutoHide) {
            bottomBarHide.enabled = bottomBarAutoHide
            if (!bottomBarAutoHide) bottomBarHide.reset()
        }
        // 观察底栏可见高度变动（手势拖拽、吸附回弹、测量更新），实时同步给 DesktopShell。
        // **高度与收起进度一起发**：根层 MiniPlayer 的位移、圆角、内容让位都吃这一个数，
        // 分两路发会在同一帧里先后生效，卡片的变形就永远比底栏慢半拍。
        androidx.compose.runtime.LaunchedEffect(bottomBarHide) {
            androidx.compose.runtime.snapshotFlow {
                bottomBarHide.visibleHeightPx to bottomBarHide.fraction
            }.collect { (visiblePx, collapse) ->
                cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarVisiblePx = visiblePx
                cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarCollapseFraction = collapse
            }
        }
        androidx.compose.runtime.SideEffect {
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
                
                if (expanded && !tabletExpanded) {
                    Row(Modifier.fillMaxSize()) {
                        DesktopSidebar(
                            tabs = tabs,
                            selectedIndex = selectedIndex,
                            selectedPane = desktopPane,
                            contentNavSize = contentNavSize,
                            showMessages = showMessages,
                            collapsed = sidebarCollapsed,
                            onToggleCollapse = { sidebarCollapsed = !sidebarCollapsed },
                            onOpenAccount = {
                                desktopPane = DesktopPane.Tabs
                                contentNavigator?.popUntilRoot()
                                (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Account)
                            },
                            onOpenUserProfile = { user ->
                                desktopPane = DesktopPane.Tabs
                                contentNavigator?.popUntilRoot()
                                (contentAppNavigator ?: rootAppNavigator).push(
                                    AppRoute.UserProfile(user.uid, user.nickname, user.resourceId),
                                )
                            },
                            onSelect = selectTab,
                            onOpenSettings = { desktopPane = DesktopPane.Settings },
                            onOpenPlaylist = {
                                selectTab(TAB_LIBRARY)
                                desktopPane = DesktopPane.Playlist(it)
                            },
                            onOpenDownloads = { desktopPane = DesktopPane.Downloads },
                            onOpenLocalLibrary = { desktopPane = DesktopPane.LocalLibrary(0) },
                            onOpenLocalFavorites = { desktopPane = DesktopPane.LocalLibrary(3) },
                            onOpenRecentPlays = { desktopPane = DesktopPane.RecentPlays },
                            onOpenMessages = {
                                if (showMessages) {
                                    desktopPane = DesktopPane.Messages
                                    AppModel.refreshUnreadMessages()
                                }
                            },
                            onOpenAllPlaylists = { selectTab(TAB_LIBRARY) },
                            onOpenInsights = {
                                desktopPane = DesktopPane.Tabs
                                contentNavigator?.popUntilRoot()
                                (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Insights())
                            },
                            // 侧栏那份歌单列表换了内容（换账号 / 切音源 / 删除）之后，
                            // 右侧面板若还挂着其中一个已经消失的歌单就收掉它 ——
                            // 否则会出现「左边列表里已经没有这个歌单了，右边还开着」。
                            onSidebarPlaylistsChanged = { ids ->
                                val pane = desktopPane
                                if (pane is DesktopPane.Playlist && pane.playlist.resourceId !in ids) {
                                    desktopPane = DesktopPane.Tabs
                                }
                            },
                        )
                        androidx.compose.material3.Scaffold(
                            modifier = Modifier.weight(1f).nestedScroll(scrollBehavior.nestedScrollConnection),
                            topBar = { AppTopBar(
                                 // 与发布给桌面标题栏的是同一个值（见上面的 pageTitle），
                                 // 桌面端整条顶栏会提前 return，这里只在没有窗口 chrome 时才用得上。
                                 title = pageTitle,
                                 navigator = navigator,
                                 scrollBehavior = null,
                                 showBack = desktopPane != DesktopPane.Tabs,
                                  onBack = closeDesktopOverlay,
                                  onOpenSettings = { desktopPane = DesktopPane.Settings },
                                  // 宽屏平板的「消息」与侧栏同一落点：**开面板**（保留侧栏）。
                                  // 旧行为整页 push 会把 MainScreen 整个覆盖、侧栏消失，与宽屏
                                  // 「保留左侧导航」的设计相反，也正是 N5 的「同名两落点」。
                                  onOpenMessages = {
                                      if (showMessages) {
                                          desktopPane = DesktopPane.Messages
                                          AppModel.refreshUnreadMessages()
                                      }
                                  },
                                  // 宽屏平板（无窗口 chrome）的账号入口与桌面标题栏语义一致：
                                  // 走内容区路由，侧栏保留。桌面 chrome 接管时整条顶栏不可见，
                                  // 这条分支只有平板用得上。
                                  onOpenAccount = {
                                      desktopPane = DesktopPane.Tabs
                                      (contentAppNavigator ?: rootAppNavigator).push(AppRoute.Account)
                                  },
                                  tabIndex = selectedIndex,
                                  showMessagesAction = showMessages,
                                  showSearchAction = tabs.none { it.key == TAB_SEARCH },
                                  onOpenSearch = openSearch,
                                  showDynamicAction = dynamicAvailable && tabs.none { it.key == TAB_DYNAMIC },
                                  onOpenDynamic = openDynamic,
                                  // 内容区有详情页时收起壳层顶栏：路由页自带 AppScaffold（平板
                                  // 无 chrome），不收就是双顶栏。桌面端 chrome 接管，无此问题。
                                  hide = contentNavSize > 1, ) },
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) { padding ->
                            // 内容层（内嵌 Navigator）与面板层（设置/消息等覆盖层）双层常驻，收起面板时自动还原栈状态。
                            Box(Modifier.fillMaxSize().padding(padding)) {
                                val customInterfaceBg = cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current
                                // 面板层与内容层互斥显示，避免自定义背景下内容层滞留淡出造成双层穿透。
                                val contentLayerAlpha = if (customInterfaceBg && desktopPane != DesktopPane.Tabs) 0f else 1f
                                CompositionLocalProvider(
                                    LocalDesktopTabs provides tabs,
                                    LocalDesktopTabKey provides selectedTabKey,
                                    LocalDesktopVisitedTabs provides visitedTabsSnapshot.value,
                                    LocalTabletFloatingOverlay provides null,
                                    cp.player.app.ui.navigation.LocalActiveTabTapNonce provides returnSignals.activeTabTapNonce,
                                    cp.player.app.ui.util.LocalKeyboardSurfaceActive provides (mainSurfaceActive && desktopPane == DesktopPane.Tabs),
                                ) {
                                    EmbeddedContentNavigator(
                                        nav = paneStack,
                                        backEnabled = navigator?.lastItem === this@MainScreen &&
                                            desktopPane == DesktopPane.Tabs &&
                                            !isPlayerOverlayExpanded,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { alpha = contentLayerAlpha },
                                    )
                                }
                                val paneSaveableHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                                val desktopPaneTransitions = cp.player.app.ui.theme.rememberCpPageTransitions()
                                AnimatedContent(
                                    targetState = desktopPane,
                                    transitionSpec = {
                                        (if (targetState is DesktopPane.Playlist) {
                                            desktopPaneTransitions.playlistEnter()
                                        } else {
                                            desktopPaneTransitions.desktopPane(toTabs = targetState == DesktopPane.Tabs)
                                        }) using null
                                    },
                                    label = "DesktopPane",
                                    modifier = Modifier.fillMaxSize(),
                                ) { current ->
                                    // 面板层两种形态，两种都必须「完整」：
                                    // Tabs —— 透明占位，没有指针处理器，点击穿透到内容层（有意）。
                                    // 其余 —— ① 必须自画**不透明背景**：面板内容（设置表单 /
                                    // 消息列表 …）从来不画自己的底色，改造前靠「when 分支替换、
                                    // 屏上只有我」成立；现在面板与内容层是叠放关系，不画就把
                                    // 底下的 tab 页透出来了。② 必须**吞掉指针事件**：Compose 的
                                    // hit-test 只命中带指针处理器的节点，纯背景挡不住点击 ——
                                    // 不拦的话面板空白处一点，底下首页的卡片被点开。
                                    if (current == DesktopPane.Tabs) {
                                        Box(Modifier.fillMaxSize())
                                    } else {
                                        CompositionLocalProvider(
                                            cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope provides this,
                                            cp.player.app.ui.util.LocalKeyboardSurfaceActive provides (mainSurfaceActive && current == desktopPane),
                                        ) {
                                        Box(
                                            Modifier.fillMaxSize()
                                                // 面板与内容区是叠放关系，常规模式下用页面层遮住底下 tab，
                                                // 启用界面自定义背景时由内容层淡出让位、此处改透明以透出根壁纸。
                                                .background(
                                                    if (customInterfaceBg) Color.Transparent
                                                    else cp.player.app.ui.theme.cpPageSurface(),
                                                )
                                        ) {
                                            // 输入黑洞垫底：盖住内容层，挡住穿透点击。
                                            // ⚠️ 必须是面板正文的**兄弟**（垫在同一 Box 最底下），
                                            // 不能挂在正文祖先上 —— 后者的消费次序会连自己的
                                            // 交互一起吞掉（第一次实现翻的车，见 blockClicksThrough）。
                                            Box(Modifier.matchParentSize().blockClicksThrough())
                                            val paneSaveKey = remember(current) { desktopPaneSaveKey(current) }
                                            val paneReturnMode = remember(paneSaveKey) {
                                                if (paneSaveKey in visitedPanes) {
                                                    cp.player.app.presentation.navigation.ReturnMode.POP
                                                } else {
                                                    cp.player.app.presentation.navigation.ReturnMode.REENTER
                                                }
                                            }
                                            androidx.compose.runtime.DisposableEffect(paneSaveKey) {
                                                if (paneSaveKey !in visitedPanes) visitedPanes.add(paneSaveKey)
                                                onDispose { }
                                            }
                                            CompositionLocalProvider(
                                                cp.player.app.ui.navigation.LocalPageReturnMode provides paneReturnMode,
                                            ) {
                                                paneSaveableHolder.SaveableStateProvider(paneSaveKey) {
                                                    when (current) {
                                                        DesktopPane.Settings ->
                                                            SettingsScreen(embedded = true).Content()
                                                        is DesktopPane.Playlist ->
                                                            PlaylistDetailScreen(
                                                                playlist = current.playlist,
                                                                embedded = true,
                                                                onEmbeddedBack = closeDesktopOverlay,
                                                            ).Content()
                                                        DesktopPane.Downloads ->
                                                            // embedded：标题与返回由外壳提供（窗口 chrome，
                                                            // 或宽屏平板自己那条顶栏）—— 页内不再自绘，
                                                            // 否则同一屏会出现两条顶栏。
                                                            DownloadsScreen(embedded = true).Content()
                                                        is DesktopPane.LocalLibrary ->
                                                            LocalLibraryScreen(embedded = true, initialTab = current.initialTab).Content()
                                                        DesktopPane.RecentPlays ->
                                                            RecentPlaysScreen(embedded = true).Content()
                                                        DesktopPane.Messages ->
                                                            MessagesPane(
                                                                onChatOpenChanged = { open ->
                                                                    messagesChatOpen = open
                                                                    cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = open
                                                                },
                                                            )
                                                        DesktopPane.Tabs -> Unit
                                                    }
                                                }
                                            }
                                        }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (medium || tabletExpanded) {
                    // 「设置」在这一档宽度下的落点就是左侧 rail（见 AppNavigationRail）。
                    // 把这件事发布给窗口标题栏，让它把自己的那颗让出来 —— 否则桌面标题栏
                    // （常驻、跨路由）与 rail 会同时挂一个设置入口，正是 N5 的「同名两落点」。
                    // 离开本分支（窗口变窄回底栏 / 变宽回桌面侧栏 / 离开主壳层）就地让回。
                    androidx.compose.runtime.DisposableEffect(Unit) {
                        cp.player.app.ui.util.DesktopShell.settingsInRail = true
                        onDispose { cp.player.app.ui.util.DesktopShell.settingsInRail = false }
                    }
                    val railProfile by AppModel.userProfileFlow.collectAsState()
                    val tabletOverlay = if (isTablet) {
                        TabletFloatingOverlayState(
                            avatarUrl = railProfile?.avatarUrl,
                            showMessagesAction = tabletMessagesAvailable,
                            onOpenAccount = openTabletAccount,
                            onOpenMessages = openTabletMessages,
                        )
                    } else {
                        null
                    }
                    Row(Modifier.fillMaxSize()) {
                        AppNavigationRail(
                            tabs = tabs,
                            selectedTabKey = selectedTabKey,
                            onSelect = selectTab,
                            showTopActions = !cp.player.app.ui.component.LocalWindowChromeActive.current,
                            onOpenSearch = openSearch,
                            onOpenSettings = openTabletSettings,
                        )
                        androidx.compose.material3.Scaffold(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (!isTablet) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                                    else Modifier,
                                ),
                            topBar = {
                                if (!isTablet) {
                                    AppTopBar(
                                        title = tabs.firstOrNull { it.key == selectedTabKey }
                                            ?.labelOf(s.navigation).orEmpty(),
                                        navigator = navigator,
                                        scrollBehavior = scrollBehavior,
                                        // 设置入口只在左侧 rail 里（本分支），顶栏不再画 ——
                                        // 这一分支的顶栏只在 !isTablet 时出现，不判就是两颗齿轮。
                                        showSettingsAction = false,
                                        onOpenAccount = { rootAppNavigator.push(AppRoute.Account) },
                                        onOpenMessages = {
                                            if (showMessages) {
                                                rootAppNavigator.push(AppRoute.Messages)
                                                AppModel.refreshUnreadMessages()
                                            }
                                        },
                                        showMessagesAction = showMessages,
                                        showSearchAction = !searchAsTab,
                                        onOpenSearch = openSearch,
                                        showDynamicAction = dynamicAvailable && !dynamicAsTab,
                                        onOpenDynamic = openDynamic,
                                        hide = contentNavSize > 1,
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
                            CompositionLocalProvider(
                                LocalDesktopTabs provides tabs,
                                LocalDesktopTabKey provides selectedTabKey,
                                LocalDesktopVisitedTabs provides visitedTabsSnapshot.value,
                                LocalTabletFloatingOverlay provides tabletOverlay,
                                cp.player.app.ui.navigation.LocalActiveTabTapNonce provides returnSignals.activeTabTapNonce,
                            ) {
                                EmbeddedContentNavigator(
                                    nav = paneStack,
                                    backEnabled = navigator?.lastItem === this@MainScreen && !isPlayerOverlayExpanded,
                                    modifier = Modifier.fillMaxSize().padding(padding),
                                )
                            }
                        }
                    }
                } else {
                    androidx.compose.material3.Scaffold(
                        modifier = Modifier.fillMaxSize()
                            // 只挂顶栏的 scrollBehavior（大标题 → 64dp 靠它）。
                            // 底栏自动隐藏**不**走嵌套滚动 —— 它读内容区上的手指位移，
                            // 理由见 `BottomBarHideState` 的 KDoc。
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        topBar = {
                            // 三个 tab 的顶栏完全一致：标题 = tab 名，动作一律在右侧。
                            // 「我的」页不再特殊化（昵称由页内问候区承担，见 LibraryScreen）。
                            AppTopBar(
                                title = if (selectedTabKey == TAB_HOME) {
                                    homeTimeGreeting()
                                } else {
                                    tabs.firstOrNull { it.key == selectedTabKey }?.labelOf(s.navigation).orEmpty()
                                },
                                navigator = navigator,
                                scrollBehavior = scrollBehavior,
                                onOpenSettings = { rootAppNavigator.push(AppRoute.Settings) },
                                onOpenAccount = { rootAppNavigator.push(AppRoute.Account) },
                                // 窄屏没有内嵌 Navigator、也没有面板，消息走整页 push（原行为）。
                                onOpenMessages = {
                                    if (showMessages) {
                                        rootAppNavigator.push(AppRoute.Messages)
                                        AppModel.refreshUnreadMessages()
                                    }
                                },
                                tabIndex = selectedIndex,
                                showMessagesAction = showMessages,
                                showSearchAction = !searchAsTab,
                                onOpenSearch = openSearch,
                                showDynamicAction = dynamicAvailable && !dynamicAsTab,
                                onOpenDynamic = openDynamic,
                            )
                        },
                        bottomBar = {
                            val isTopScreen = navigator?.lastItem is MainScreen
                            val navBarExitFraction by animateFloatAsState(
                                targetValue = if (isTopScreen) 0f else 1f,
                                animationSpec = cp.player.app.ui.theme.CpMotion.spatial(),
                                label = "navBarExitFraction",
                            )
                            // 页面 push/pop 时仅做纯图形层下沉淡出，不动 Scaffold 底栏布局高度，
                            // 避免转场期间每一帧都迫使 TabContent 整棵列表重新测量布局。
                            AppNavigationBar(
                                tabs,
                                selectedTabKey,
                                selectTab,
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
                        CompositionLocalProvider(
                            cp.player.app.ui.navigation.LocalActiveTabTapNonce provides returnSignals.activeTabTapNonce,
                        ) {
                            TabContent(
                                tabs, visitedTabsSnapshot.value, selectedTabKey,
                                Modifier.fillMaxSize()
                                    .padding(padding)
                                    // 底栏自动隐藏的手势来源：只读观察内容区上的纵向位移，
                                    // 不消费事件（内容照常滚动）—— 理由见 BottomBarHideState。
                                    .observeBottomBarDrag(bottomBarHide),
                            )
                        }
                    }
                }
            }

            // 全局反馈浮岛（M3 Expressive Floating Capsule）
            androidx.compose.material3.SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.BottomCenter)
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
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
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
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                CpText(
                                    text = actionLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.inversePrimary,
                                )
                            }
                        }
                    }
                }
            }
        } // End of CompositionLocalProvider
        } // End of Box
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun AppTopBar(
    title: String,
    navigator: PageStack?,
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior? = null,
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
 * 「输入黑洞」：挡住穿透到**下方兄弟子树**的点击与滚动。
 *
 * ⚠️ 两个使用铁律（都来自真实翻车，见 2026-10-02 工作日志）：
 *
 * 1. **只能挂在「没有任何可交互后代」的节点上**（自己、或包一层全屏空 Box 当兄弟）。
 *    直接挂在带可交互内容的祖先上，事件消费次序会把后代的手势一起吞掉 ——
 *    第一次实现就因此把整个设置面板点死了。
 * 2. 实现用 [detectTapGestures] 而不是手写 `awaitPointerEvent + consume` 循环：
 *    它对 down **立即 consume** —— 下方所有要求「事件未被消费」的手势检测
 *    （clickable / scrollable / 拖拽 …）在第一条事件就判死，move/up 根本轮不到；
 *    而位于它**上方**的兄弟子树（面板正文、播放页）不受影响 ——
 *    这正是 Material3 弹层 scrim 挡住后面内容的同款机制。
 */
private fun Modifier.blockClicksThrough(): Modifier = pointerInput(Unit) {
    detectTapGestures { }
}

/**
 * tab 宿主：所有访问过的 tab **常驻组合**（滚动状态赖以保留），只测量并放置选中的那个。
 *
 * 切页只对选中页做 **graphicsLayer 方向微移**，旧页在切换瞬间即不再放置，
 * 完全不触碰组合与快照，也不会出现两页叠加透底或点击穿透。
 */
@Composable
private fun TabContent(
    tabs: List<TabItem>,
    visitedTabs: List<String>,
    selectedTabKey: String,
    modifier: Modifier = Modifier,
) {
    // 防御性合并：无论状态同步是否存在瞬间时差，选中的 tab 绝对常驻保留集合中，避免布局放置落空致页面全白。
    // tab 集合本身会随「动态替代搜索」切换，因此这里按稳定 key 而不是索引工作。
    val effectiveSelectedKey = selectedTabKey
        .takeIf { key -> tabs.any { it.key == key } }
        ?: tabs.firstOrNull()?.key
        ?: TAB_HOME
    val outerTabSurfaceActive = cp.player.app.ui.util.LocalKeyboardSurfaceActive.current
    val retainedTabs = remember(tabs, visitedTabs, effectiveSelectedKey) {
        buildList {
            for (key in visitedTabs) tabs.firstOrNull { it.key == key }?.let(::add)
            if (effectiveSelectedKey !in visitedTabs) {
                tabs.firstOrNull { it.key == effectiveSelectedKey }?.let(::add)
            }
        }
    }
    val isVerticalTabs = cp.player.app.ui.component.LocalIsExpanded.current ||
        cp.player.app.ui.component.isTabletLayout()
    val slideDistance = with(LocalDensity.current) { (if (isVerticalTabs) 12.dp else 16.dp).toPx() }
    var lastSelectedKey by remember { mutableStateOf(effectiveSelectedKey) }
    var slideDirection by remember { mutableStateOf(1f) }
    if (effectiveSelectedKey != lastSelectedKey) {
        val oldIndex = tabs.indexOfFirst { it.key == lastSelectedKey }
        val newIndex = tabs.indexOfFirst { it.key == effectiveSelectedKey }
        slideDirection = if (oldIndex < 0 || newIndex < 0 || newIndex >= oldIndex) 1f else -1f
        lastSelectedKey = effectiveSelectedKey
    }
    val tabTransition = androidx.compose.animation.core.updateTransition(
        targetState = effectiveSelectedKey,
        label = "TabContentSwitch",
    )

    Layout(
        modifier = modifier.fillMaxSize(),
        content = {
            retainedTabs.forEach { tab ->
                androidx.compose.runtime.key(tab.key) {
                    val slideFraction by tabTransition.animateFloat(
                        transitionSpec = {
                            tween(durationMillis = 200, easing = CpMotion.EmphasizedDecelerateEasing)
                        },
                        label = "tabSlide_${tab.key}",
                    ) { key ->
                        if (key == tab.key) 0f else slideDirection
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .focusProperties { canFocus = tab.key == effectiveSelectedKey }
                            .graphicsLayer {
                                if (isVerticalTabs) {
                                    translationY = slideFraction * slideDistance
                                    translationX = 0f
                                } else {
                                    translationX = slideFraction * slideDistance
                                    translationY = 0f
                                }
                            },
                    ) {
                        CompositionLocalProvider(
                            cp.player.app.ui.util.LocalKeyboardSurfaceActive provides (outerTabSurfaceActive && tab.key == effectiveSelectedKey),
                        ) {
                            tab.screen.Content()
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        // 仅测量并放置当前选中的 tab，其余保留组合（滚动状态在）但用零尺寸约束且不放置，
        // 彻底避免多页同时绘制叠层或点击穿透。
        val zeroConstraints = androidx.compose.ui.unit.Constraints.fixed(0, 0)
        var selectedIndex = -1
        val placeables = measurables.mapIndexed { i, m ->
            if (retainedTabs[i].key == effectiveSelectedKey) {
                selectedIndex = i
                m.measure(constraints)
            } else {
                m.measure(zeroConstraints)
            }
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (selectedIndex >= 0) placeables[selectedIndex].placeRelative(0, 0)
        }
    }
}

/**
 * 手机端底部导航栏。
 *
 * @param hideFraction 自动隐藏比例（0 = 全显，1 = 全收），由 [cp.player.app.ui.component.BottomBarHideState]
 *   驱动。实现是**收缩布局高度 + 内容上移 + 裁边**三合一的 layout 修饰符：
 *   高度跟着比例走，Scaffold 给内容区的 bottom padding 因此同步变化（滚动收起时列表
 *   能一直滚到底），而 NavigationBar 本体保持完整尺寸继续上移出界、由 clip 裁掉。
 * @param onHeightChanged 回传 NavigationBar 的完整高度（px），给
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
                val visible = (placeable.height * (1f - hideFraction.coerceIn(0f, 1f)))
                    .roundToInt()
                    .coerceAtLeast(0)
                // 槽位高度 = 可视高度；NavigationBar 顶对齐，多出来的部分往下越界被裁掉
                // ⇒ 收起时整条底栏向下「沉」出屏幕，而不是被压扁。
                layout(placeable.width, visible) {
                    placeable.placeRelative(0, 0)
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
        ShortNavigationBar(
            modifier = Modifier
                .cpLiquidGlass(
                    preset = cp.player.app.ui.component.LiquidGlassPreset.Chrome,
                )
                .onSizeChanged { onHeightChanged(it.height) },
            containerColor = navBarContainer,
        ) {
        val haptics = cp.player.app.ui.feedback.LocalCpHaptics.current
        tabs.forEachIndexed { index, tab ->
            val selected = selectedTabKey == tab.key
            val label = tab.labelOf(s.navigation)
            // 选中图标「弹」一下 —— M3 Expressive 的导航反馈。
            // 指示器胶囊本身由 material3 内部驱动，这里只补图标这一层，
            // 两层叠起来才有「弹」的手感（只靠指示器会显得发闷）。
            val iconScale by animateFloatAsState(
                targetValue = if (selected) 1.14f else 1f,
                animationSpec = cp.player.app.ui.theme.CpMotion.spatialFast(),
                label = "navIconScale$index",
            )
            ShortNavigationBarItem(
                selected = selected,
                onClick = {
                    // 只在真的换了 tab 时给轻点：重复点当前 tab 没有状态变化，
                    // 给反馈反而是撒谎。
                    if (!selected) haptics.perform(cp.player.app.ui.feedback.CpHaptic.Tick)
                    onSelect(tab.key)
                },
                icon = {
                    Icon(
                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                        label,
                        modifier = Modifier.graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                    )
                },
                label = {
                    CpText(
                        label,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                },
                colors = ShortNavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColorTopIconPosition = MaterialTheme.colorScheme.onSurface,
                    selectedTextColorStartIconPosition = MaterialTheme.colorScheme.onSurface,
                    selectedIndicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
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
) {
    val s = cpStrings()
    val density = LocalDensity.current
    val customInterfaceBg = cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = cp.player.app.ui.component.LocalLiquidGlassEnabled.current
    val railState = rememberWideNavigationRailState()
    val railContainerColor = if (liquidGlass) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow.let {
                if (customInterfaceBg) it.copy(alpha = 0.78f) else it
            }
    }
    WideNavigationRail(
        state = railState,
        modifier = Modifier.cpLiquidGlass(
            preset = cp.player.app.ui.component.LiquidGlassPreset.Chrome,
        ),
        colors = WideNavigationRailDefaults.colors(containerColor = railContainerColor),
        arrangement = Arrangement.Center,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
    ) {
        val haptics = cp.player.app.ui.feedback.LocalCpHaptics.current
        // ⚠️ rail 内**不能**用 fillMaxWidth：NavigationRail 只把 minWidth 钉在 80dp，
        // maxWidth 仍是整窗宽。一旦 fillMaxWidth，下面自定义 Layout 读到的
        // constraints.minWidth 就是整窗宽，再被 maxOf(constraints.minWidth, …) 取成最终
        // 宽度 —— 左侧导航栏直接撑满全屏（平板界面「导航栏全屏」的根因）。
        // 宽度交给 M3 的 rail item token，高度才由 weight(1f) 吃满。
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val viewportHeight = maxHeight
            Layout(
                modifier = Modifier
                    // M3 NavigationRail collapsed item token = 80dp（1.13 中该常量是 internal，
                    // 这里写死同值；改 M3 大版本时留意同步）。
                    .width(80.dp)
                    .verticalScroll(rememberScrollState()),
                content = {
                    if (showTopActions || showSettingsAction) {
                        Column(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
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
                    } else {
                        Box(Modifier.size(0.dp))
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tabs.forEach { tab ->
                            val selected = selectedTabKey == tab.key
                            val label = tab.labelOf(s.navigation)
                            WideNavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) haptics.perform(cp.player.app.ui.feedback.CpHaptic.Tick)
                                    onSelect(tab.key)
                                },
                                icon = {
                                    Icon(
                                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label,
                                    )
                                },
                                label = {
                                    CpText(
                                        label,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                railExpanded = railState.currentValue == WideNavigationRailValue.Expanded,
                                colors = WideNavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColorTopIconPosition = MaterialTheme.colorScheme.onSurface,
                                    selectedTextColorStartIconPosition = MaterialTheme.colorScheme.onSurface,
                                    selectedIndicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                },
            ) { measurables, constraints ->
                val itemConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val topPlaceable = measurables[0].measure(itemConstraints)
                val navPlaceable = measurables[1].measure(itemConstraints)
                val viewportPx = with(density) { viewportHeight.roundToPx() }
                val minGapPx = with(density) { 12.dp.roundToPx() }
                val minNavY = if (topPlaceable.height > 0) topPlaceable.height + minGapPx else 0
                val idealNavY = (viewportPx - navPlaceable.height) / 2
                val navY = maxOf(idealNavY, minNavY)
                val layoutHeight = maxOf(viewportPx, navY + navPlaceable.height)
                val width = maxOf(constraints.minWidth, topPlaceable.width, navPlaceable.width)
                layout(width, layoutHeight) {
                    if (topPlaceable.height > 0) {
                        topPlaceable.placeRelative((width - topPlaceable.width) / 2, 0)
                    }
                    navPlaceable.placeRelative((width - navPlaceable.width) / 2, navY)
                }
            }
        }
    }
}

internal data class TabItem(
    /** 稳定身份：搜索与动态会互换位置，不能用列表索引代替。 */
    val key: String,
    val screen: RoutePage,
    /** 取值函数而不是字符串：tab 实例是会话级常量，语言切换后要能重新求值。 */
    val labelOf: (NavigationStrings) -> String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

/**
 * 桌面宽屏下右侧面板的形态（tabs / 设置 / 歌单 / 下载管理 / 最近播放）。
 *
 * 互斥：同一时刻只有一个面板，切换即整体替换 —— 否则「点开下载管理再点歌单」会
 * 留下两个面板叠在一起。
 *
 * 注意与**内容区路由**是两层：详情页（专辑 / 歌手 / 搜索结果 / 账号 …）不走这里，
 * 它们 push 进内容区的内嵌 Navigator（见 [DesktopContentRootScreen]），侧栏不消失、
 * 返回回到原处。这里只管「侧栏有对应入口的」目的地。
 */
internal sealed interface DesktopPane {
    data object Tabs : DesktopPane
    data object Settings : DesktopPane
    data object Downloads : DesktopPane
    data class LocalLibrary(val initialTab: Int = 0) : DesktopPane
    data object RecentPlays : DesktopPane
    data object Messages : DesktopPane
    data class Playlist(val playlist: PlaylistSummary) : DesktopPane
}

private fun desktopPaneSaveKey(pane: DesktopPane): String = when (pane) {
    DesktopPane.Tabs -> "pane:tabs"
    DesktopPane.Settings -> "pane:settings"
    DesktopPane.Downloads -> "pane:downloads"
    is DesktopPane.LocalLibrary -> "pane:localLibrary:${pane.initialTab}"
    DesktopPane.RecentPlays -> "pane:recentPlays"
    DesktopPane.Messages -> "pane:messages"
    is DesktopPane.Playlist -> "pane:playlist:${pane.playlist.resourceId}"
}

private val DesktopPaneSaver: Saver<DesktopPane, Any> = run {
    mapSaver(
        save = { pane ->
            when (pane) {
                DesktopPane.Tabs -> mapOf("type" to "tabs")
                DesktopPane.Settings -> mapOf("type" to "settings")
                DesktopPane.Downloads -> mapOf("type" to "downloads")
                is DesktopPane.LocalLibrary -> mapOf("type" to "localLibrary", "tab" to pane.initialTab)
                DesktopPane.RecentPlays -> mapOf("type" to "recentPlays")
                DesktopPane.Messages -> mapOf("type" to "messages")
                is DesktopPane.Playlist -> mapOf(
                    "type" to "playlist",
                    "id" to pane.playlist.id,
                    "resourceId" to pane.playlist.resourceId,
                    "name" to pane.playlist.name,
                    "coverUrl" to pane.playlist.coverUrl,
                    "trackCount" to pane.playlist.trackCount,
                    "creatorName" to pane.playlist.creatorName,
                )
            }
        },
        restore = { map ->
            when (map["type"] as? String) {
                "settings" -> DesktopPane.Settings
                "downloads" -> DesktopPane.Downloads
                "localLibrary" -> DesktopPane.LocalLibrary((map["tab"] as? Int) ?: 0)
                "recentPlays" -> DesktopPane.RecentPlays
                "messages" -> DesktopPane.Messages
                "playlist" -> {
                    val id = (map["id"] as? Number)?.toLong() ?: 0L
                    val name = map["name"] as? String ?: ""
                    val coverUrl = map["coverUrl"] as? String
                    val trackCount = (map["trackCount"] as? Number)?.toInt() ?: 0
                    val creatorName = map["creatorName"] as? String
                    val resourceId = map["resourceId"] as? String ?: id.toString()
                    DesktopPane.Playlist(PlaylistSummary(id, name, coverUrl, trackCount, creatorName, resourceId))
                }
                else -> DesktopPane.Tabs
            }
        }
    )
}

@Composable
private fun EmbeddedContentNavigator(
    nav: PageStack,
    backEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        cp.player.app.ui.navigation.ProvideAppNavigator(
            navigator = nav,
            rootNavigator = LocalRootNavigator.current ?: nav,
        ) {
            val pageTransitions = cp.player.app.ui.theme.rememberCpPageTransitions()
            val isDesktopRoute = cp.player.app.ui.component.LocalWindowChromeActive.current ||
                (cp.player.app.ui.component.LocalIsExpanded.current && !cp.player.app.ui.component.isTabletLayout())
            val predictiveBackSetting by AppModel.predictiveBackEnabledFlow.collectAsState()
            val predictiveBackEnabled =
                cp.player.app.platform.isPredictiveBackSupported() && predictiveBackSetting
            RouteDisplay(
                stack = nav,
                backEnabled = backEnabled,
                predictiveBackEnabled = predictiveBackEnabled,
                transition = { _, to, isPop ->
                    if (isDesktopRoute) {
                        if (!isPop && to == PageMotion.Playlist) {
                            pageTransitions.playlistEnter()
                        } else {
                            pageTransitions.desktopRoute(isPop = isPop)
                        }
                    } else {
                        pageTransitions.mobilePage(isPop = isPop)
                    }
                },
                predictiveTransition = { _, _, swipeEdge ->
                    cp.player.app.ui.navigation.cpPredictivePopTransition(swipeEdge)
                },
            )
        }
    }
}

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

/**
 * 内容区内嵌 Navigator 的**根页**：三个 tab 的宿主（[TabContent]）。
 *
 * 通过 [LocalDesktopTabs] / [LocalDesktopTabKey] / [LocalDesktopVisitedTabs] 从外层 `MainScreen`
 * 响应式消费最新的选中项和访问历史，自己不持有任何易失字段或陈旧状态引用。
 * 即使 `MainScreen` 被根栈 push 覆盖并弹出恢复后，内嵌 Navigator 复用此根页实例，
 * 其 `Content()` 也能立即根据最新的 CompositionLocal 渲染出正确的 tab 内容，
 * 绝不会因为闭包中保留了旧引用而导致搜索和我的页面变空白。
 */
private data object DesktopContentRootScreen : RoutePage {
    @Composable
    override fun Content() {
        val tabs = LocalDesktopTabs.current
        val selectedTabKey = LocalDesktopTabKey.current
        val visitedTabs = LocalDesktopVisitedTabs.current
        val tabletOverlay = LocalTabletFloatingOverlay.current
        if (tabletOverlay != null) {
            Box(Modifier.fillMaxSize()) {
                // 悬浮胶囊只压住第一级 tab 页右上角（首页唱片墙 / 动态刷新）。
                // 用 local 让 PageHeader 的 action 局部左移 96dp 避让，而不是给整块内容
                // 加 52dp 顶部 padding —— 后者会留下一条与状态栏无关的顶部空白带。
                //
                // 96dp 的来由：胶囊宽 ≈ 90dp（两颗 38dp 按钮 + 2dp 间距 + 12dp 内边距）
                // + end 20dp = 距右 110dp；页面 action 右缘距内容右边 ≈ pageHorizontal 20dp，
                // 故需让出 90dp，留 6dp 余量。二级路由页是内嵌 navigator 里与根页平级的
                // 兄弟节点，不在这层 provider 的子树内，拿不到非零值、不会被无谓缩进。
                CompositionLocalProvider(
                    cp.player.app.ui.component.LocalTopActionTrailingInset provides 96.dp,
                ) {
                    TabContent(
                        tabs = tabs,
                        visitedTabs = visitedTabs,
                        selectedTabKey = selectedTabKey,
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End),
                            ),
                    )
                }
                TabletFloatingCornerCluster(
                    state = tabletOverlay,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End),
                        )
                        .padding(top = 8.dp, end = 20.dp),
                )
            }
        } else {
            TabContent(tabs, visitedTabs, selectedTabKey, Modifier.fillMaxSize())
        }
    }
}
