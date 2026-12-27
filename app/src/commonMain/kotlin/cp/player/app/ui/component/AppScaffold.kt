package cp.player.app.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AppBarOverflowIndicator
import androidx.compose.material3.AppBarRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.TwoRowsTopAppBar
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.CpStrings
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
                            CpAppBarIcons.Search,
                            contentDescription = s.navigation.tabSearch,
                            modifier = Modifier.size(CpIconSize.action),
                        )
                    },
                    onClick = chrome.onOpenSearch,
                    label = s.navigation.tabSearch,
                ),
            )
        }
        add(
            TopBarAction(
                icon = {
                    Icon(
                        CpAppBarIcons.Settings,
                        contentDescription = s.navigation.settings,
                        modifier = Modifier.size(CpIconSize.action),
                    )
                },
                onClick = chrome.onOpenSettings,
                label = s.navigation.settings,
            ),
        )
        if (chrome.showMessagesAction) {
            add(
                TopBarAction(
                    icon = {
                        Icon(
                            CpAppBarIcons.Message,
                            contentDescription = s.navigation.messages,
                            modifier = Modifier.size(CpIconSize.action),
                        )
                    },
                    onClick = chrome.onOpenMessages,
                    label = s.navigation.messages,
                ),
            )
        }
        if (chrome.showDynamicAction) {
            add(
                TopBarAction(
                    icon = {
                        Icon(
                            CpAppBarIcons.DynamicFeed,
                            contentDescription = s.navigation.tabDynamic,
                            modifier = Modifier.size(CpIconSize.action),
                        )
                    },
                    onClick = chrome.onOpenDynamic,
                    label = s.navigation.tabDynamic,
                ),
            )
        }
    }
    AppScaffold(
        title = {
            CpAutoSizeText(
                text = title,
                minFontSize = 18.sp,
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
        },
        navigationIcon = {
            CpHoverReveal(fullText = s.navigation.musicSpace) {
                IconButton(
                    onClick = chrome.onOpenSideSheet,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        CpAppBarIcons.Menu,
                        contentDescription = s.navigation.musicSpace,
                        modifier = Modifier.size(CpIconSize.action),
                    )
                }
            }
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
    /** M3E `AppBarRow` 溢出菜单文案；非空且空间不足时自动折叠进溢出菜单。 */
    val label: String? = null,
)

/**
 * 顶栏或内联动作栏中的单颗 M3E 无底色标准图标按钮（供独立动作行、侧栏与双栏正文顶部共用）。
 *
 * 与 `CpAppBarIconButton` 保持一致的无容器视觉：常态为 `IconButton`（无底色、20dp 图标、48dp 触控区）；
 * 选中态无自定义配色时使用 `IconToggleButton`（图标切为 `primary`），仅当调用方显式指定
 * `selectedContainerColor` / `selectedContentColor`（如音效页电源开关）时才使用 `FilledIconToggleButton`。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CpTopBarActionButton(
    action: TopBarAction,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val hasCustomSelectedColor = action.selectedContainerColor != Color.Unspecified ||
        action.selectedContentColor != Color.Unspecified
    if (selected && hasCustomSelectedColor) {
        val containerColor by animateColorAsState(
            targetValue = action.selectedContainerColor.takeIf { it != Color.Unspecified }
                ?: MaterialTheme.colorScheme.primaryContainer,
            animationSpec = CpMotion.effects(),
            label = "topBarActionContainer",
        )
        val contentColor by animateColorAsState(
            targetValue = action.selectedContentColor.takeIf { it != Color.Unspecified }
                ?: MaterialTheme.colorScheme.onPrimaryContainer,
            animationSpec = CpMotion.effects(),
            label = "topBarActionContent",
        )
        FilledIconToggleButton(
            checked = true,
            onCheckedChange = { action.onClick() },
            enabled = enabled,
            shapes = IconButtonDefaults.toggleableShapes(),
            modifier = modifier,
            colors = IconButtonDefaults.filledIconToggleButtonColors(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                checkedContainerColor = containerColor,
                checkedContentColor = contentColor,
            ),
        ) {
            action.icon()
        }
    } else if (selected) {
        IconToggleButton(
            checked = true,
            onCheckedChange = { action.onClick() },
            enabled = enabled,
            shapes = IconButtonDefaults.toggleableShapes(),
            modifier = modifier,
        ) {
            action.icon()
        }
    } else {
        IconButton(
            onClick = action.onClick,
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier,
        ) {
            action.icon()
        }
    }
}

/**
 * M3E AppBar 内的标准动作按钮（不堆叠多颗实心底，保持顶栏层级轻盈）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CpAppBarIconButton(
    action: TopBarAction,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val hasCustomSelectedColor = action.selectedContainerColor != Color.Unspecified ||
        action.selectedContentColor != Color.Unspecified
    if (selected && hasCustomSelectedColor) {
        FilledIconToggleButton(
            checked = true,
            onCheckedChange = { action.onClick() },
            enabled = enabled,
            shapes = IconButtonDefaults.toggleableShapes(),
            modifier = modifier,
            colors = IconButtonDefaults.filledIconToggleButtonColors(
                checkedContainerColor = action.selectedContainerColor.takeIf { it != Color.Unspecified }
                    ?: MaterialTheme.colorScheme.primaryContainer,
                checkedContentColor = action.selectedContentColor.takeIf { it != Color.Unspecified }
                    ?: MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            action.icon()
        }
    } else if (selected) {
        IconToggleButton(
            checked = true,
            onCheckedChange = { action.onClick() },
            enabled = enabled,
            shapes = IconButtonDefaults.toggleableShapes(),
            modifier = modifier,
        ) {
            action.icon()
        }
    } else {
        IconButton(
            onClick = action.onClick,
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier,
        ) {
            action.icon()
        }
    }
}

/**
 * 基于 M3E `AppBarRow` 的标准 AppBar 动作集合：空间充足时横向排列标准图标按钮，
 * 超出容量或约束不足时自动收拢到 `AppBarOverflowIndicator` 溢出菜单。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CpAppBarActionRow(
    actions: List<TopBarAction>,
    selected: List<Boolean> = emptyList(),
    maxItemCount: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
) {
    if (actions.isEmpty()) return
    val canOverflow = actions.all { !it.label.isNullOrBlank() }
    AppBarRow(
        modifier = modifier,
        overflowIndicator = { menuState ->
            AppBarOverflowIndicator(menuState = menuState)
        },
        maxItemCount = if (canOverflow) maxItemCount else Int.MAX_VALUE,
    ) {
        actions.forEachIndexed { index, action ->
            val isSelected = selected.getOrElse(index) { false }
            val hasCustomColor = action.selectedContainerColor != Color.Unspecified ||
                action.selectedContentColor != Color.Unspecified
            val label = action.label.orEmpty()
            if (!canOverflow || hasCustomColor) {
                customItem(
                    appbarContent = {
                        CpAppBarIconButton(action = action, selected = isSelected)
                    },
                    menuContent = { menuState ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { CpText(label.ifBlank { "" }) },
                            leadingIcon = action.icon,
                            onClick = {
                                menuState.dismiss()
                                action.onClick()
                            },
                        )
                    },
                )
            } else if (isSelected) {
                toggleableItem(
                    checked = true,
                    onCheckedChange = { action.onClick() },
                    icon = action.icon,
                    label = label,
                )
            } else {
                clickableItem(
                    onClick = action.onClick,
                    icon = action.icon,
                    label = label,
                )
            }
        }
    }
}

/**
 * 全应用统一的 M3E AppBar 渲染入口。
 *
 * 按 [style] 分派到官方 M3E 1.5.0 组件（`TopAppBar` / `MediumFlexibleTopAppBar` /
 * `LargeFlexibleTopAppBar` / `TwoRowsTopAppBar`），严格沿用各自 token 字阶与高度，
 * 并通过 `TopAppBarDefaults.topAppBarColors` 与 `scrollBehavior` 实现滚动变色与折叠。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CpTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: (@Composable () -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    style: CpAppBarStyle = CpAppBarStyle.MediumFlexible,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    containerColor: Color = Color.Unspecified,
    isContextual: Boolean = false,
    twoRowsTitle: (@Composable (expanded: Boolean) -> Unit)? = null,
    twoRowsSubtitle: (@Composable (expanded: Boolean) -> Unit)? = null,
) {
    val isTopBarCollapsed by remember(scrollBehavior) {
        derivedStateOf {
            scrollBehavior?.state?.isTopBarCollapsed() ?: false
        }
    }
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val scrolledContainerColor = when {
        liquidGlass -> Color.Transparent
        isContextual -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> if (LocalIsDarkTheme.current) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }.let { if (customInterfaceBg) it.copy(alpha = 0.82f) else it }
    }
    val restContainerColor = when {
        isContextual -> MaterialTheme.colorScheme.surfaceContainerHigh
        containerColor != Color.Unspecified && containerColor != Color.Transparent -> containerColor
        liquidGlass -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f)
        else -> scrolledContainerColor.copy(alpha = 0f)
    }
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = restContainerColor,
        scrolledContainerColor = scrolledContainerColor,
    )
    val glassModifier = modifier.cpLiquidGlass(
        preset = LiquidGlassPreset.Chrome,
        enabled = liquidGlass && isTopBarCollapsed,
    )

    val isNonEnglish = cpStrings() !== CpStrings.en
    val alignedTitle: @Composable () -> Unit = if (subtitle == null && isNonEnglish) {
        {
            Box(modifier = Modifier.offset(y = 1.dp)) {
                title()
            }
        }
    } else {
        title
    }

    CompositionLocalProvider(LocalTopBarCollapsed provides isTopBarCollapsed) {
        when (style) {
            CpAppBarStyle.Small -> {
                if (subtitle != null) {
                    TopAppBar(
                        title = title,
                        subtitle = subtitle,
                        modifier = glassModifier,
                        navigationIcon = navigationIcon,
                        actions = actions,
                        windowInsets = windowInsets,
                        colors = colors,
                        scrollBehavior = scrollBehavior,
                    )
                } else {
                    TopAppBar(
                        title = alignedTitle,
                        modifier = glassModifier,
                        navigationIcon = navigationIcon,
                        actions = actions,
                        windowInsets = windowInsets,
                        colors = colors,
                        scrollBehavior = scrollBehavior,
                    )
                }
            }
            CpAppBarStyle.MediumFlexible -> {
                MediumFlexibleTopAppBar(
                    title = alignedTitle,
                    modifier = glassModifier,
                    subtitle = subtitle,
                    navigationIcon = navigationIcon,
                    actions = actions,
                    windowInsets = windowInsets,
                    colors = colors,
                    scrollBehavior = scrollBehavior,
                )
            }
            CpAppBarStyle.LargeFlexible -> {
                LargeFlexibleTopAppBar(
                    title = alignedTitle,
                    modifier = glassModifier,
                    subtitle = subtitle,
                    navigationIcon = navigationIcon,
                    actions = actions,
                    windowInsets = windowInsets,
                    colors = colors,
                    scrollBehavior = scrollBehavior,
                )
            }
            CpAppBarStyle.TwoRows -> {
                TwoRowsTopAppBar(
                    title = twoRowsTitle ?: { _ -> title() },
                    modifier = glassModifier,
                    subtitle = twoRowsSubtitle ?: subtitle?.let { sub -> { _ -> sub() } },
                    navigationIcon = navigationIcon,
                    actions = actions,
                    expandedHeight = TopAppBarDefaults.MediumFlexibleAppBarWithSubtitleExpandedHeight,
                    windowInsets = windowInsets,
                    colors = colors,
                    scrollBehavior = scrollBehavior,
                )
            }
        }
    }
}

/**
 * M3E 上下文多选顶栏（Contextual App Bar）。
 *
 * 用于曲目列表、歌单、专辑多选态：使用 `surfaceContainerHigh` 对比容器色、
 * 左侧关闭按钮与「已选 N 项」标题，替代各处自绘 `Row`。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CpSelectionTopAppBar(
    selectedCount: Int,
    onExitSelection: () -> Unit,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val s = cpStrings()
    CpTopAppBar(
        title = {
            CpText(
                text = s.library.selectedCount(selectedCount),
                maxLines = 1,
            )
        },
        modifier = modifier,
        navigationIcon = {
            CpHoverReveal(fullText = s.library.exitSelection) {
                IconButton(
                    onClick = onExitSelection,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = CpAppBarIcons.Close,
                        contentDescription = s.library.exitSelection,
                        modifier = Modifier.size(CpIconSize.list),
                    )
                }
            }
        },
        actions = actions,
        style = CpAppBarStyle.Small,
        windowInsets = windowInsets,
        scrollBehavior = scrollBehavior,
        isContextual = true,
    )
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
    subtitle: (@Composable () -> Unit)? = null,
    appBarStyle: CpAppBarStyle = CpAppBarStyle.MediumFlexible,
    isContextual: Boolean = false,
    searchTopBar: (@Composable () -> Unit)? = null,
    twoRowsTitle: (@Composable (expanded: Boolean) -> Unit)? = null,
    twoRowsSubtitle: (@Composable (expanded: Boolean) -> Unit)? = null,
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
    val resolvedStyle = if (isCompactHeight() && subtitle == null && appBarStyle != CpAppBarStyle.TwoRows) {
        CpAppBarStyle.Small
    } else {
        appBarStyle
    }
    val actualScrollBehavior = when {
        scrollBehavior != null -> scrollBehavior
        resolvedStyle == CpAppBarStyle.Small && shellTopBarState != null ->
            TopAppBarDefaults.pinnedScrollBehavior(state = shellTopBarState)
        resolvedStyle == CpAppBarStyle.Small ->
            TopAppBarDefaults.pinnedScrollBehavior()
        shellTopBarState != null ->
            TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state = shellTopBarState)
        else -> TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }

    val navIconSlot: (@Composable () -> Unit)? = navigationIcon ?: if (
        onBackPressed != null && !windowChromeActive
    ) {
        {
            CpBackButton(onClick = onBackPressed)
        }
    } else {
        null
    }
    val actionsSlot: @Composable RowScope.() -> Unit = actions ?: {
        CpAppBarActionRow(
            actions = topBarActions,
            selected = topBarActionSelected,
            maxItemCount = 2,
        )
    }

    if (shellHost != null && !windowChromeActive) {
        ShellTopBarClaimEffect(
            host = shellHost,
            title = title,
            navigationIcon = navIconSlot,
            actions = actionsSlot,
            scrollBehavior = actualScrollBehavior,
            subtitle = subtitle,
            appBarStyle = resolvedStyle,
            isContextual = isContextual,
            searchTopBar = searchTopBar,
            twoRowsTitle = twoRowsTitle,
            twoRowsSubtitle = twoRowsSubtitle,
            pageVisibility = pageVisibility,
        )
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

    val actualTopBarContainerColor = when {
        topBarContainerColor != Color.Unspecified && topBarContainerColor != Color.Transparent -> topBarContainerColor
        containerColor != Color.Transparent && containerColor != Color.Unspecified -> containerColor
        else -> Color.Unspecified
    }

    val mainBottomBarActive = LocalMainBottomBarActive.current

    Scaffold(
        modifier = if (searchTopBar == null) {
            Modifier.nestedScroll(actualScrollBehavior.nestedScrollConnection)
        } else {
            Modifier
        },
        containerColor = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        bottomBar = bottomBar,
        contentWindowInsets = if (mainBottomBarActive) {
            WindowInsets(0, 0, 0, 0)
        } else {
            ScaffoldDefaults.contentWindowInsets
        },
        topBar = {
            if (searchTopBar != null) {
                searchTopBar()
            } else {
                CpTopAppBar(
                    title = title,
                    subtitle = subtitle,
                    navigationIcon = navIconSlot ?: {},
                    actions = actionsSlot,
                    style = resolvedStyle,
                    scrollBehavior = actualScrollBehavior,
                    containerColor = actualTopBarContainerColor,
                    isContextual = isContextual,
                    twoRowsTitle = twoRowsTitle,
                    twoRowsSubtitle = twoRowsSubtitle,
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
