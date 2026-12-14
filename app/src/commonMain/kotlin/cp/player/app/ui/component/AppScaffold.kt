package cp.player.app.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpPageSurface

/**
 * 当前顶栏是否处于滚动收缩 / 吸顶态。
 */
internal val LocalTopBarCollapsed = compositionLocalOf { false }

@OptIn(ExperimentalMaterial3Api::class)
internal fun TopAppBarState.readCollapsedFraction(): Float {
    // Unconditionally subscribe to MutableFloatState properties; Material3 short-circuits
    // collapsedFraction to 0f when heightOffsetLimit == 0f before reading heightOffset.
    heightOffset
    return collapsedFraction
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun TopAppBarState.readOverlappedFraction(): Float {
    // Unconditionally subscribe to MutableFloatState properties before overlappedFraction
    // can short-circuit on a non-snapshot heightOffsetLimit == 0f check.
    heightOffset
    contentOffset
    return overlappedFraction
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun TopAppBarState.isTopBarCollapsed(): Boolean =
    readCollapsedFraction() >= 0.65f || readOverlappedFraction() > 0.01f

/**
 * 壳层顶栏共享的滚动状态：由 MainScreen 在壳层根部注入，页面登记 behavior 时复用同一个
 * [TopAppBarState]，使顶栏收缩 / 展开位置跨界面切换保持不变。预览 / 测试未注入时为 null，
 * 页面回退到各自的初始展开态。
 */
internal val LocalShellTopBarScrollState = compositionLocalOf<TopAppBarState?> { null }

/**
 * 标记当前路由条目在手机端是否位于带有主壳层底部导航栏的布局内。
 *
 * 按 NavEntry 静态下发（而非全局动态布尔），保证主 Tab 与二级页转场期间
 * 各自保持自己的底部 WindowInsets 语义，不因退场页重算产生高度跳变。
 */
internal val LocalMainBottomBarActive = compositionLocalOf { false }

/**
 * 手机端主 Tab（首页 / 搜索 / 动态 / 我的）自绘顶栏所需的壳层入口配置。
 * 仅在窄屏手机布局下由 `MainScreen` 注入；平板与桌面为 null。
 */
@Stable
internal class MobileTabChrome(
    val onOpenSideSheet: () -> Unit,
    val onOpenSearch: () -> Unit,
    val onOpenDynamic: () -> Unit,
    val onOpenMessages: () -> Unit,
    val onOpenSettings: () -> Unit,
) {
    var showSearchAction by mutableStateOf(false)
    var showDynamicAction by mutableStateOf(false)
    var showMessagesAction by mutableStateOf(true)
}

internal val LocalMobileTabChrome = staticCompositionLocalOf<MobileTabChrome?> { null }

/**
 * 手机端主 Tab 页面的独立顶栏外壳：为每个主 Tab 提供绑定到自身组合子树与独立滚动状态的 [AppScaffold]，
 * 使页面切换、push/pop 与预测性返回时顶栏与内容完全同拍同步动画。
 */
@Composable
internal fun MobileTabScaffold(
    title: String,
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val chrome = LocalMobileTabChrome.current
    if (chrome == null) {
        Box(Modifier.fillMaxSize()) {
            content()
            RouteFabSlot(floatingActionButton, Modifier.align(Alignment.BottomEnd))
        }
        return
    }
    val s = cpStrings()
    val actions = buildList {
        if (chrome.showSearchAction) {
            add(
                TopBarAction(
                    icon = {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = s.navigation.tabSearch,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = chrome.onOpenSearch,
                ),
            )
        }
        if (chrome.showDynamicAction) {
            add(
                TopBarAction(
                    icon = {
                        Icon(
                            Icons.Filled.DynamicFeed,
                            contentDescription = s.navigation.tabDynamic,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = chrome.onOpenDynamic,
                ),
            )
        }
        if (chrome.showMessagesAction) {
            add(
                TopBarAction(
                    icon = {
                        Icon(
                            Icons.AutoMirrored.Outlined.Message,
                            contentDescription = s.navigation.messages,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = chrome.onOpenMessages,
                ),
            )
        }
        add(
            TopBarAction(
                icon = {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = s.navigation.settings,
                        modifier = Modifier.size(20.dp),
                    )
                },
                onClick = chrome.onOpenSettings,
            ),
        )
    }
    AppScaffold(
        title = { CpText(title, maxLines = 1) },
        navigationIcon = {
            CpTopBarActionButton(
                TopBarAction(
                    icon = {
                        Icon(
                            Icons.Filled.Menu,
                            contentDescription = s.navigation.musicSpace,
                        )
                    },
                    onClick = chrome.onOpenSideSheet,
                ),
                modifier = Modifier.padding(start = 8.dp),
            )
        },
        topBarActions = actions,
        floatingActionButton = floatingActionButton,
        containerColor = if (LocalCustomInterfaceBackgroundActive.current) {
            Color.Transparent
        } else {
            cpPageSurface()
        },
    ) { _ ->
        content()
    }
}

/**
 * 顶栏圆形按钮及搜索胶囊的背景色：
 * 统一走 [cpCardSurface] —— 浅色下吸顶顶栏已切为 `surfaceContainerLow`（T96），
 * 纯白圆形按钮（T100）在展开与吸顶态下都能稳稳浮出，不再来回翻转颜色。
 */
@Composable
internal fun cpTopBarButtonSurface(): Color = cpCardSurface()

data class TopBarAction(
    val icon: @Composable () -> Unit,
    val onClick: () -> Unit,
    /**
     * 选中态配色。默认 `primaryContainer`；音效页电源钮这类「整页主开关」
     * 传 `tertiary` / `onTertiary`，开启时一眼可辨，不必先读图标。
     */
    val selectedContainerColor: Color = Color.Unspecified,
    val selectedContentColor: Color = Color.Unspecified,
)

/**
 * 顶栏右侧动作按钮的**统一样式**。
 *
 * 抽出来的原因：桌面端页面不自绘顶栏（标题与返回归窗口 chrome），但 `topBarActions`
 * 得有地方放 —— `CpRouteScaffold` 会在正文顶部渲染同一批按钮。样式若各写一遍，
 * 「同一个动作在窄屏是填充圆钮、在宽屏变成裸图标」这种漂移迟早出现。
 */
@Composable
fun CpTopBarActionButton(
    action: TopBarAction,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            action.selectedContainerColor.takeIf { it != Color.Unspecified }
                ?: MaterialTheme.colorScheme.primaryContainer
        } else {
            cpTopBarButtonSurface()
        },
        animationSpec = CpMotion.effects(),
        label = "topBarActionContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            action.selectedContentColor.takeIf { it != Color.Unspecified }
                ?: MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = CpMotion.effects(),
        label = "topBarActionContent",
    )
    FilledIconButton(
        onClick = action.onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier.size(40.dp).cpPressScale(interactionSource),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        action.icon()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppScaffold(
    title: @Composable () -> Unit,
    onBackPressed: (() -> Unit)? = null,
    navigationIcon: @Composable (() -> Unit)? = null,
    topBarActions: List<TopBarAction> = emptyList(),
    /** 与 [topBarActions] 一一对应的选中态（下标同序，缺位按未选中）。见 `CpRouteScaffold`。 */
    topBarActionSelected: List<Boolean> = emptyList(),
    actions: (@Composable RowScope.() -> Unit)? = null,
    floatingActionButton: @Composable () -> Unit = {},
    isLoading: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    /**
     * 本页页面转场可见度（1 = 静止在屏上，0 = 已退场）。为 null =
     * 本页顶栏不跟随任何页面动画（默认，壳层顶栏原地不动）。只有歌单详情
     * 这种「正文在页面转场里、顶栏却登记在壳层」的页面才传入，好让壳层
     * 顶栏在退出时跟正文一起横移淡出。进度由页面侧的
     * `AnimatedContent` transition 驱动（见 `ShellTopBarClaim`）。
     */
    pageVisibility: Float? = null,
    bottomBar: @Composable () -> Unit = {},
    containerColor: Color = Color.Transparent,
    topBarContainerColor: Color = Color.Unspecified,
    content: @Composable (PaddingValues) -> Unit
) {
    val shellHost = LocalShellTopBarHost.current
    val windowChromeActive = LocalWindowChromeActive.current
    val shellTopBarState = LocalShellTopBarScrollState.current?.takeIf { !windowChromeActive }
    // 壳层模式下默认 behavior 复用宿主的共享滚动状态，避免每个页面各自 remember 一份
    // 初始展开态，切界面时被新 claim 的 behavior 拉回展开。显式传入的 behavior 仍优先，
    // 歌单详情是例外：它自带独立的 TopAppBarState，不跟随壳层共享的收缩状态。
    val actualScrollBehavior = when {
        scrollBehavior != null -> scrollBehavior
        shellTopBarState != null ->
            TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state = shellTopBarState)
        else -> TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }

    // 最左槽位与右侧槽位**只在这里构造一次**：自绘顶栏和「登记给壳层顶栏」两条路径
    // 用的是同一批 lambda，样式不会再各自漂移。
    val navIconSlot: (@Composable () -> Unit)? = navigationIcon ?: if (
        onBackPressed != null && !windowChromeActive
    ) {
        {
            CpBackButton(
                onClick = onBackPressed,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    } else {
        null
    }
    val actionsSlot: @Composable RowScope.() -> Unit = actions ?: {
        topBarActions.forEachIndexed { index, action ->
            if (index > 0) Spacer(Modifier.width(4.dp))
            CpTopBarActionButton(action, selected = topBarActionSelected.getOrElse(index) { false })
        }
        if (topBarActions.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
        }
    }

    // 壳层顶栏存在时：**本页不出顶栏**，只把内容登记过去（见 `ShellTopBarClaim`）。
    // 这是「顶栏永不消失」的唯一保证 —— 顶栏住在壳层、不进页面转场，push/pop 时
    // 它既不会跟着旧页滑走，也不会等新页滑进来才出现。
    if (shellHost != null && !windowChromeActive) {
        ShellTopBarClaimEffect(
            host = shellHost,
            title = title,
            navigationIcon = navIconSlot,
            actions = actionsSlot,
            scrollBehavior = actualScrollBehavior,
            pageVisibility = pageVisibility,
        )
        // 顶栏的 nestedScroll 由壳层 Scaffold 挂（见 `MainScreen`），这里不能再挂一次：
        // 同一个 connection 挂两层会吃到两份位移。
        // FAB 也**不**交给 Scaffold 摆：它的落点要额外让出浮在页面之上的小播放器
        // （`LocalMiniPlayerTailSpace`），而 Scaffold 只按系统 inset 摆，会被播放条压住。
        // 走与 `CpRouteScaffold` 同一个槽位，两条路径的 FAB 位置才不会漂移。
        Scaffold(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            bottomBar = bottomBar,
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                content(PaddingValues(0.dp))
                if (isLoading) CpLoadingIndicator(modifier = Modifier.align(Alignment.Center))
                RouteFabSlot(floatingActionButton, Modifier.align(Alignment.BottomEnd))
            }
        }
        return
    }

    val isTopBarCollapsed by remember(actualScrollBehavior) {
        derivedStateOf {
            actualScrollBehavior.state.isTopBarCollapsed()
        }
    }

    // If topBarContainerColor is Unspecified or Transparent, make it match the unscrolled background
    // with 0 alpha. We intentionally avoid Color.Transparent (which is transparent black Color(0x00000000)),
    // because lerping from transparent black to scrolledContainerColor produces a muddy dark-gray
    // midpoint that makes the top bar look darker during transition than after collapse.
    val actualTopBarContainerColor = when {
        topBarContainerColor != Color.Unspecified && topBarContainerColor != Color.Transparent -> topBarContainerColor
        containerColor != Color.Transparent && containerColor != Color.Unspecified -> containerColor
        else -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f)
    }

    val mainBottomBarActive = LocalMainBottomBarActive.current

    Scaffold(
        modifier = Modifier.nestedScroll(actualScrollBehavior.nestedScrollConnection),
        containerColor = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        bottomBar = bottomBar,
        contentWindowInsets = if (mainBottomBarActive) {
            WindowInsets(0, 0, 0, 0)
        } else {
            ScaffoldDefaults.contentWindowInsets
        },
        topBar = {
            CompositionLocalProvider(LocalTopBarCollapsed provides isTopBarCollapsed) {
                val liquidGlass = LocalLiquidGlassEnabled.current
                LargeFlexibleTopAppBar(
                    title = {
                        val incomingTitleStyle = LocalTextStyle.current
                        val expandedTitleStyle = MaterialTheme.typography.headlineLarge
                        val adjustedTitleStyle = if (
                            incomingTitleStyle.fontSize == MaterialTheme.typography.displaySmall.fontSize
                        ) {
                            incomingTitleStyle.copy(
                                fontSize = expandedTitleStyle.fontSize,
                                lineHeight = expandedTitleStyle.lineHeight,
                            )
                        } else {
                            incomingTitleStyle
                        }
                        CompositionLocalProvider(LocalTextStyle provides adjustedTitleStyle) {
                            title()
                        }
                    },
                    modifier = Modifier.cpLiquidGlass(
                        preset = LiquidGlassPreset.Chrome,
                        enabled = liquidGlass && isTopBarCollapsed,
                    ),
                    navigationIcon = navIconSlot ?: {},
                    actions = actionsSlot,
                    scrollBehavior = actualScrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = actualTopBarContainerColor,
                        scrolledContainerColor = if (liquidGlass) {
                            Color.Transparent
                        } else {
                            if (LocalIsDarkTheme.current) {
                                MaterialTheme.colorScheme.surfaceContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }.let {
                                if (LocalCustomInterfaceBackgroundActive.current) it.copy(alpha = 0.82f) else it
                            }
                        },
                    )
                )
            }
        }
    ) { innerPadding ->
        CompositionLocalProvider(
            LocalShellTopBarScrollState provides actualScrollBehavior.state,
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                content(PaddingValues(0.dp))
                if (isLoading) {
                    // 变形加载指示器（MaterialShapes），不是转圈的 CircularProgressIndicator。
                    CpLoadingIndicator(modifier = Modifier.align(Alignment.Center))
                }
                RouteFabSlot(floatingActionButton, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppScaffold(
    title: String,
    onBackPressed: (() -> Unit)? = null,
    navigationIcon: @Composable (() -> Unit)? = null,
    topBarActions: List<TopBarAction> = emptyList(),
    actions: (@Composable RowScope.() -> Unit)? = null,
    floatingActionButton: @Composable () -> Unit = {},
    isLoading: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    bottomBar: @Composable () -> Unit = {},
    containerColor: Color = Color.Transparent,
    topBarContainerColor: Color = Color.Unspecified,
    content: @Composable (PaddingValues) -> Unit
) {
    AppScaffold(
        title = {
            CpText(
                text = title,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                maxLines = 1,
            )
        },
        onBackPressed = onBackPressed,
        navigationIcon = navigationIcon,
        topBarActions = topBarActions,
        actions = actions,
        floatingActionButton = floatingActionButton,
        isLoading = isLoading,
        scrollBehavior = scrollBehavior,
        bottomBar = bottomBar,
        containerColor = containerColor,
        topBarContainerColor = topBarContainerColor,
        content = content
    )
}
