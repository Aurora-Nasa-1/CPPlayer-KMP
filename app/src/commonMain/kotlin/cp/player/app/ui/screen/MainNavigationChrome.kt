package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MenuOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpAppBarActionRow
import cp.player.app.ui.component.CpAppBarIcons
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpBackButton
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpIconSize
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTopAppBar
import cp.player.app.ui.component.CpTopBarActionButton
import cp.player.app.ui.component.LiquidGlassPreset
import cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalLiquidGlassEnabled
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.ShellTopBarClaim
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.cpLiquidGlass
import cp.player.app.ui.component.rememberLiquidGlassBorder
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.theme.BOTTOM_BAR_COMPACT_HEIGHT_DP
import cp.player.app.ui.theme.BOTTOM_BAR_HEIGHT_DP
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.FLOATING_BOTTOM_BAR_GAP_DP
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.MAX_BOTTOM_BAR_SYSTEM_INSET_DP
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.util.currentTimeMillis
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 搜索图标双击判定窗（ms）：窗内第二次点击视为双击（PixelPlayerOSS 同值 350）。 */
private const val SEARCH_DOUBLE_TAP_WINDOW_MS = 350L

@Composable
private fun rememberTabClickHandler(
    onSelect: (String) -> Unit,
): (TabItem, Boolean) -> Unit {
    val haptics = LocalCpHaptics.current
    val scope = rememberCoroutineScope()
    var lastSearchTapMs by remember { mutableStateOf(0L) }
    return { tab, selected ->
        if (tab.key == SEARCH_TAB.key) {
            val now = currentTimeMillis()
            val isDoubleTap = now - lastSearchTapMs <= SEARCH_DOUBLE_TAP_WINDOW_MS
            lastSearchTapMs = now
            if (!selected) {
                onSelect(tab.key)
            }
            if (isDoubleTap) {
                lastSearchTapMs = 0L
                if (selected) {
                    DesktopShell.searchDoubleTapNonce++
                } else {
                    scope.launch {
                        delay(160L)
                        DesktopShell.searchDoubleTapNonce++
                    }
                }
            }
        } else {
            lastSearchTapMs = 0L
            if (!selected) {
                haptics.perform(CpHaptic.Tick)
            }
            onSelect(tab.key)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppTopBar(
    title: String,
    claim: ShellTopBarClaim?,
    showBack: Boolean,
    onBack: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    onOpenAccount: (() -> Unit)? = null,
    onOpenSearch: (() -> Unit)? = null,
    onOpenDynamic: (() -> Unit)? = null,
    onOpenAiAssistant: (() -> Unit)? = null,
) {
    val pageVisibility = claim?.pageVisibility ?: 1f
    val pageFollowModifier = Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val shiftPx = placeable.width * 0.30f
        layout(placeable.width, placeable.height) {
            placeable.placeRelative(
                x = (shiftPx * (1f - pageVisibility)).roundToInt(),
                y = 0,
            )
        }
    }.graphicsLayer {
        alpha = pageVisibility
    }.then(
        if (pageVisibility < 1f) Modifier.clipToBounds() else Modifier,
    )

    val activeSearchBar = claim?.searchTopBar
    if (activeSearchBar != null) {
        Box(modifier = pageFollowModifier) {
            activeSearchBar()
        }
        return
    }

    val s = cpStrings()
    val isDesktopExpanded = LocalIsExpanded.current
    val topBarInsets = if (isDesktopExpanded) WindowInsets.statusBars else TopAppBarDefaults.windowInsets
    val titleBar: @Composable () -> Unit = if (claim == null) {
        {
            AnimatedContent(
                targetState = title,
                transitionSpec = {
                    ContentTransform(
                        targetContentEnter = fadeIn(tween(160)),
                        initialContentExit = fadeOut(tween(90)),
                        sizeTransform = null,
                    )
                },
                label = "appTopBarTitle",
            ) { text ->
                CpText(text, maxLines = 1)
            }
        }
    } else {
        {
            Crossfade(
                targetState = claim,
                animationSpec = tween(160),
                label = "shellTopBarClaimedTitle",
            ) { declared ->
                declared.title()
            }
        }
    }
    val appBarStyle = claim?.appBarStyle ?: if (isDesktopExpanded) {
        CpAppBarStyle.Small
    } else {
        CpAppBarStyle.MediumFlexible
    }

    CpTopAppBar(
        title = titleBar,
        subtitle = claim?.subtitle,
        navigationIcon = claim?.navigationIcon ?: {
            if (showBack) {
                CpBackButton(
                    onClick = onBack,
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp),
                )
            } else if (onOpenAccount != null) {
                CpHoverReveal(fullText = s.navigation.account) {
                    IconButton(onClick = onOpenAccount, shapes = IconButtonDefaults.shapes()) {
                        AccountEntryContent()
                    }
                }
            }
        },
        actions = {
            // 页面声明接管整组动作，未声明动作时也不回退到主页面入口。
            if (claim != null) {
                claim.actions?.invoke(this)
            } else {
                val actions = remember(s, onOpenSearch, onOpenDynamic, onOpenAiAssistant) {
                    buildList {
                        onOpenSearch?.let { add(shellAction(CpAppBarIcons.Search, s.navigation.tabSearch, it)) }
                        onOpenAiAssistant?.let { add(shellAction(Icons.Filled.AutoAwesome, s.navigation.aiAssistant, it)) }
                        onOpenDynamic?.let { add(shellAction(CpAppBarIcons.DynamicFeed, s.navigation.tabDynamic, it)) }
                    }
                }
                CpAppBarActionRow(actions, maxItemCount = 3)
            }
        },
        style = appBarStyle,
        modifier = pageFollowModifier,
        windowInsets = topBarInsets,
        scrollBehavior = claim?.scrollBehavior ?: scrollBehavior,
        isContextual = claim?.isContextual == true,
        twoRowsTitle = claim?.twoRowsTitle,
        twoRowsSubtitle = claim?.twoRowsSubtitle,
    )
}

private fun shellAction(icon: ImageVector, label: String, onClick: () -> Unit) = TopBarAction(
    icon = { Icon(icon, label, modifier = Modifier.size(CpIconSize.action)) },
    label = label,
    onClick = onClick,
)

@Composable
private fun AccountEntryContent() {
    val profile by AppModel.userProfileFlow.collectAsState()
    val avatarUrl = profile?.avatarUrl
    val contentDescription = cpStrings().navigation.account
    if (!avatarUrl.isNullOrBlank()) {
        AsyncImage(
            model = rememberCoverImageRequest(avatarUrl, targetPx = 128),
            contentDescription = contentDescription,
            modifier = Modifier.size(32.dp).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Icon(
            CpAppBarIcons.Person,
            contentDescription = contentDescription,
            modifier = Modifier.size(CpIconSize.action),
        )
    }
}

/**
 * 手机端底部导航栏（M3E 悬浮胶囊 / 全宽贴边两种样式）。
 *
 * @param hideFraction 自动隐藏比例（0 = 全显，1 = 全收），由 [cp.player.app.ui.component.BottomBarHideState]
 *   驱动。收缩时槽位高度按 `(1 - collapse)` 递减并将内容贴顶放置 (`y = 0`)，让底栏本体
 *   平滑下沉出屏底、绝不向负 `y` 偏移，彻底避免顶部圆角被裁平截断；悬浮态在上方额外留出
 *   阴影呼吸区且静止时不启用 `clipToBounds`，阴影与圆角完整保留。
 *   `onHeightChanged` 只回传本体高（px），供 [cp.player.app.ui.component.BottomBarHideState]
 *   与迷你播放器按同一基准同步跟随。
 */
@Composable
internal fun DestinationBar(
    tabs: List<TabItem>,
    selectedTabKey: String?,
    onSelect: (String) -> Unit,
    isFullWidth: Boolean,
    compact: Boolean,
    cornerRadiusDp: Int,
    hideFraction: Float,
    exitFraction: Float,
    onHeightChanged: (Int) -> Unit,
) {
    val s = cpStrings()
    val animatedBottomBarPadding by animateDpAsState(
        targetValue = if (isFullWidth) 0.dp else FLOATING_BOTTOM_BAR_GAP_DP.dp,
        animationSpec = CpMotion.spatial(),
        label = "bottomBarPadding",
    )
    val targetBarCornerDp = if (isFullWidth) 0.dp else cornerRadiusDp.dp
    val animatedCorner by animateDpAsState(
        targetValue = targetBarCornerDp,
        animationSpec = CpMotion.spatial(),
        label = "bottomBarCorner",
    )
    val contentHeight = if (compact) BOTTOM_BAR_COMPACT_HEIGHT_DP.dp else BOTTOM_BAR_HEIGHT_DP.dp
    val systemInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val sanitizedInset = systemInset.coerceIn(0.dp, MAX_BOTTOM_BAR_SYSTEM_INSET_DP.dp)
    val visualBottomGap = if (isFullWidth) 0.dp else sanitizedInset + animatedBottomBarPadding.coerceAtLeast(0.dp)
    val horizontalPadding = if (isFullWidth) {
        0.dp
    } else {
        maxOf(sanitizedInset, 16.dp)
    }
    val handleTabClick = rememberTabClickHandler(onSelect)
    val exit = exitFraction.coerceIn(0f, 1f)
    val collapse = maxOf(hideFraction.coerceIn(0f, 1f), exit)

    val isDark = LocalIsDarkTheme.current
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val navBarContainer = when {
        liquidGlass -> Color.Transparent
        !isFullWidth -> cpElevatedSurface().let {
            if (customInterfaceBg) it.copy(alpha = 0.88f) else it
        }
        else -> {
            MaterialTheme.colorScheme.surfaceContainer.let {
                if (customInterfaceBg) it.copy(alpha = 0.85f) else it
            }
        }
    }
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    // 原生 M3E 非液态玻璃模式不画仿玻璃白色高光描边，只保留极轻的中性 tonal 轮廓线。
    val navBarBorder = when {
        isFullWidth -> null
        liquidGlass -> rememberLiquidGlassBorder(LiquidGlassPreset.Floating)
        else -> BorderStroke(
            width = 1.dp,
            color = outlineColor.copy(alpha = if (isDark) 0.24f else 0.30f),
        )
    }
    // 表现力弹簧回到直角时会短暂越过 0，几何参数必须始终有效。
    val corner = animatedCorner.coerceIn(0.dp, contentHeight / 2)
    val barShape = if (isFullWidth) {
        cp.player.app.ui.theme.rememberCpCornerShape(topStart = corner, topEnd = corner)
    } else {
        cp.player.app.ui.theme.rememberCpCornerShape(corner)
    }
    // 悬浮胶囊顶部额外留出阴影呼吸余量：在常规/收缩裁切时都不会切掉顶边或顶部阴影。
    val topShadowRoom = if (isFullWidth) 0.dp else 12.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (collapse > 0.001f) Modifier.clipToBounds() else Modifier)
            .graphicsLayer { alpha = 1f - exit }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                // 自动收起时保留手势区，进入二级路由后由对应页面接管系统栏。
                val retained = if (isFullWidth) sanitizedInset.roundToPx().coerceAtMost(placeable.height) else 0
                val visibleHeight = ((placeable.height - retained) * (1f - collapse) +
                    retained * (1f - exit)).roundToInt()
                layout(placeable.width, visibleHeight) {
                    placeable.placeRelative(0, 0)
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = topShadowRoom,
                    bottom = visualBottomGap,
                    start = horizontalPadding,
                    end = horizontalPadding,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = (if (isFullWidth) {
                    Modifier.fillMaxWidth()
                } else {
                    Modifier.widthIn(max = 420.dp).fillMaxWidth()
                })
                    .cpLiquidGlass(
                        preset = if (isFullWidth) {
                            LiquidGlassPreset.Chrome
                        } else {
                            LiquidGlassPreset.Floating
                        },
                        shape = barShape,
                        includeScene = !isFullWidth,
                        sheenEnabled = false,
                    ),
                shape = barShape,
                color = navBarContainer,
                tonalElevation = 0.dp,
                shadowElevation = if (isFullWidth) 0.dp else if (isDark) 6.dp else 4.dp,
                border = navBarBorder,
            ) {
                // 系统手势区在栏体外，实测高度仅包括目的地。放大字体时允许原生栏增高。
                // Surface 将最小宽度传给子布局。放松最小宽度才能让 ShortNavigationBar 等分各项。
                ShortNavigationBar(
                    modifier = Modifier
                        .wrapContentWidth()
                        .padding(bottom = if (isFullWidth) sanitizedInset else 0.dp)
                        .then(if (compact) Modifier.height(contentHeight) else Modifier.heightIn(min = contentHeight))
                        .onSizeChanged { onHeightChanged(it.height) }
                        .semantics { if (collapse >= 0.95f) hideFromAccessibility() },
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                    containerColor = Color.Transparent,
                ) {
                    tabs.forEach { tab ->
                        val selected = selectedTabKey == tab.key
                        val label = tab.labelOf(s.navigation)
                        ShortNavigationBarItem(
                            selected = selected,
                            enabled = collapse < 0.95f,
                            onClick = { handleTabClick(tab, selected) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = if (compact) label else null,
                                )
                            },
                            label = if (compact) null else {
                                { CpText(label, maxLines = 1) }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppNavigationRail(
    tabs: List<TabItem>,
    selectedTabKey: String?,
    onSelect: (String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenAccount: (() -> Unit)? = null,
    settingsSelected: Boolean = false,
    /** 展开态：用户主动切换，持久化在 `AppModel.navRailExpandedFlow`。 */
    expanded: Boolean = false,
    onToggleExpanded: () -> Unit = {},
    /** 侧边快捷项的展示顺序（已按设置裁剪）；为空时不画分组。 */
    shortcuts: List<RailShortcut> = emptyList(),
    selectedShortcut: RailShortcut? = null,
    onSelectShortcut: (RailShortcut) -> Unit = {},
    onWidthChanged: (Int) -> Unit = {},
) {
    val s = cpStrings()
    val windowChrome = LocalWindowChromeActive.current
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val railContainerColor = if (liquidGlass) {
        Color.Transparent
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow.let {
            if (customInterfaceBg) it.copy(alpha = 0.78f) else it
        }
    }
    val target = if (expanded) WideNavigationRailValue.Expanded else WideNavigationRailValue.Collapsed
    val railState = rememberWideNavigationRailState(initialValue = target)
    LaunchedEffect(target) {
        if (target != railState.targetValue) {
            if (expanded) railState.expand() else railState.collapse()
        }
    }
    // 动画开始时就按目标形态排版，避免文字等到动画结束才出现。
    val railExpanded = railState.targetValue == WideNavigationRailValue.Expanded
    val handleRailTabClick = rememberTabClickHandler(onSelect)
    val showLabels = railExpanded || LocalDensity.current.fontScale < 1.6f
    WideNavigationRail(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = SidebarMetrics.expandedWidth)
            .onSizeChanged { onWidthChanged(it.width) }
            .cpLiquidGlass(
                preset = LiquidGlassPreset.Chrome,
            ),
        state = railState,
        colors = WideNavigationRailDefaults.colors(
            containerColor = railContainerColor,
        ),
        arrangement = Arrangement.spacedBy(4.dp, Alignment.Top),
        contentPadding = if (railExpanded) PaddingValues(12.dp) else WideNavigationRailDefaults.ContentPadding,
    ) {
        // 所有操作都在同一个可滚动视口里。大字号下不裁掉最后几项。
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (onOpenAccount != null && !windowChrome) {
                CpTopBarActionButton(TopBarAction(icon = { AccountEntryContent() }, onClick = onOpenAccount))
            }
            // 宽轨自己的展开 / 收起开关：与设置同列，任何档位都在。
            CpTopBarActionButton(
                TopBarAction(
                    icon = {
                        Icon(
                            if (railExpanded) Icons.Filled.MenuOpen else Icons.Filled.Menu,
                            contentDescription = if (railExpanded) {
                                s.navigation.collapseSidebar
                            } else {
                                s.navigation.expandSidebar
                            },
                            modifier = Modifier.size(CpIconSize.action),
                        )
                    },
                    onClick = onToggleExpanded,
                ),
            )
            if (!windowChrome && tabs.none { it.key == SEARCH_TAB.key }) {
                ExtendedFloatingActionButton(
                    onClick = onOpenSearch,
                    expanded = railExpanded,
                    icon = {
                        Icon(Icons.Filled.Search, if (railExpanded) null else s.navigation.tabSearch)
                    },
                    text = { CpText(s.navigation.tabSearch, maxLines = 1) },
                )
            }
            Spacer(Modifier.height(8.dp))
            tabs.forEach { tab ->
                val selected = selectedTabKey == tab.key
                RailDestinationItem(
                    selected = selected,
                    railExpanded = railExpanded,
                    icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                    label = tab.labelOf(s.navigation),
                    showLabel = showLabels,
                    onClick = { handleRailTabClick(tab, selected) },
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            shortcuts.forEach { shortcut ->
                val selected = shortcut == selectedShortcut
                RailDestinationItem(
                    selected = selected,
                    railExpanded = railExpanded,
                    icon = if (selected) shortcut.selectedIcon else shortcut.unselectedIcon,
                    label = shortcut.labelOf(s.navigation),
                    showLabel = railExpanded,
                    shortcut = true,
                    onClick = { onSelectShortcut(shortcut) },
                )
            }
            RailDestinationItem(
                selected = settingsSelected,
                railExpanded = railExpanded,
                icon = if (settingsSelected) RAIL_SETTINGS.selectedIcon else RAIL_SETTINGS.unselectedIcon,
                label = RAIL_SETTINGS.labelOf(s.navigation),
                showLabel = showLabels,
                onClick = onOpenSettings,
            )
        }
    }
}
