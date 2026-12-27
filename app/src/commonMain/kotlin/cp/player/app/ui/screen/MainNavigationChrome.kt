package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MenuOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberLiquidGlassBorder
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.theme.BOTTOM_BAR_COMPACT_HEIGHT_DP
import cp.player.app.ui.theme.BOTTOM_BAR_HEIGHT_DP
import cp.player.app.ui.theme.BottomBarStyle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.FLOATING_BOTTOM_BAR_GAP_DP
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.MAX_BOTTOM_BAR_SYSTEM_INSET_DP
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 搜索图标双击判定窗（ms）：窗内第二次点击视为双击（PixelPlayerOSS 同值 350）。 */
private const val SEARCH_DOUBLE_TAP_WINDOW_MS = 350L

@Composable
private fun rememberTabClickHandler(
    onSelect: (String) -> Unit,
): (TabItem, Boolean) -> Unit {
    val haptics = LocalCpHaptics.current
    val scope = rememberCoroutineScope()
    val currentOnSelect by rememberUpdatedState(onSelect)
    var lastSearchTapMs by remember { mutableStateOf(0L) }
    return { tab, selected ->
        val now = currentTimeMillis()
        if (tab.key == MAIN_TAB_SEARCH) {
            val isDoubleTap = now - lastSearchTapMs <= SEARCH_DOUBLE_TAP_WINDOW_MS
            lastSearchTapMs = now
            if (!selected) {
                currentOnSelect(tab.key)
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
            currentOnSelect(tab.key)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior? = null,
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
    /** 顶栏是否画账号入口；平板宽轨把它交给左侧 rail 后传 false（见平板分支）。 */
    showAccountAction: Boolean = true,
    onOpenAccount: () -> Unit = {},
    showBack: Boolean = false,
    onBack: () -> Unit = {},
    /**
     * 是否画壳层入口簇（搜索 / 动态 / 消息 / 设置）。
     *
     * 这一簇是**主 Tab 的**入口：消息、搜索、设置都是「从首页去别处」的落点。
     * 一旦进到设置这类非 Tab 目的地、或页面自己登记了声明，它们就该消失 ——
     * 同一个齿轮在设置页里点下去仍然回设置首页，是纯粹的噪音。
     */
    shellActionsEnabled: Boolean = true,
    /**
     * 当前页登记的整条顶栏内容（见 `ShellTopBarClaim`）。
     *
     * 非空时顶栏**完全由本页定义**：标题、最左按钮、右侧动作、收缩行为都取它的；
     * 壳层那句默认标题与入口簇一律不参与。为空时才是壳层默认那条（主 Tab / 目的地根页）。
     */
    claim: ShellTopBarClaim? = null,
) {
    // 桌面自绘标题栏已经承担了「页面标题 + 返回 + 账号 / 设置」四件事（见 DesktopTitleBar），
    // 这里整条让位 —— 否则窗口顶部会叠两条 chrome（44dp 标题栏 + 64dp 顶栏），而顶栏里其实
    // 什么都不剩。判据见 LocalWindowChromeActive：按「标题栏是否接管」而不是按平台，
    // 因为展开态分支的条件是宽度 ≥840dp，宽屏 Android 平板走的也是这套。
    //
    // ⚠️ 这里**没有**「有详情页就把顶栏藏起来」的分支，以后也别加：顶栏的存亡必须是
    // 布局级的常量。任何「按栈深 / 按声明有无」决定藏不藏的做法，都会在 push 的第一帧
    // 与声明登记之间留下一段空档，用户看到的就是「进入界面动画时顶栏消失」。
    if (LocalWindowChromeActive.current) return

    val s = cpStrings()
    val isDesktopExpanded = LocalIsExpanded.current
    val topBarInsets = if (isDesktopExpanded) WindowInsets.statusBars else TopAppBarDefaults.windowInsets
    val profile by AppModel.userProfileFlow.collectAsState()
    val barScrollBehavior = claim?.scrollBehavior ?: scrollBehavior
    val pageVisibility = claim?.pageVisibility ?: 1f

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
    val navigationIcon: (@Composable () -> Unit)? = claim?.navigationIcon ?: if (showBack) {
        {
            CpBackButton(onClick = onBack)
        }
    } else if (onOpenSideSheet != null) {
        {
            CpHoverReveal(fullText = s.navigation.musicSpace) {
                IconButton(
                    onClick = onOpenSideSheet,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        CpAppBarIcons.Menu,
                        contentDescription = s.navigation.musicSpace,
                        modifier = Modifier.size(CpIconSize.list),
                    )
                }
            }
        }
    } else if (showAccountAction) {
        {
            CpHoverReveal(fullText = s.navigation.account) {
                IconButton(
                    onClick = onOpenAccount,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    AccountEntryContent(profile?.avatarUrl, s.navigation.account)
                }
            }
        }
    } else {
        null
    }

    val shellActions = remember(
        showSearchAction,
        showDynamicAction,
        showMessagesAction,
        showSettingsAction,
        s,
    ) {
        buildList {
            if (showSearchAction) {
                add(
                    TopBarAction(
                        icon = {
                            Icon(
                                CpAppBarIcons.Search,
                                contentDescription = s.navigation.tabSearch,
                                modifier = Modifier.size(CpIconSize.list),
                            )
                        },
                        onClick = onOpenSearch,
                        label = s.navigation.tabSearch,
                    ),
                )
            }
            if (showSettingsAction) {
                add(
                    TopBarAction(
                        icon = {
                            Icon(
                                CpAppBarIcons.Settings,
                                contentDescription = s.navigation.settings,
                                modifier = Modifier.size(CpIconSize.list),
                            )
                        },
                        onClick = onOpenSettings,
                        label = s.navigation.settings,
                    ),
                )
            }
            if (showMessagesAction) {
                add(
                    TopBarAction(
                        icon = {
                            Icon(
                                CpAppBarIcons.Message,
                                contentDescription = s.navigation.messages,
                                modifier = Modifier.size(CpIconSize.list),
                            )
                        },
                        onClick = onOpenMessages,
                        label = s.navigation.messages,
                    ),
                )
            }
            if (showDynamicAction) {
                add(
                    TopBarAction(
                        icon = {
                            Icon(
                                CpAppBarIcons.DynamicFeed,
                                contentDescription = s.navigation.tabDynamic,
                                modifier = Modifier.size(CpIconSize.list),
                            )
                        },
                        onClick = onOpenDynamic,
                        label = s.navigation.tabDynamic,
                    ),
                )
            }
        }
    }
    val actions: @Composable RowScope.() -> Unit =
        if (claim != null) {
            claim.actions ?: {}
        } else if (!shellActionsEnabled) {
            {}
        } else {
            {
                CpAppBarActionRow(actions = shellActions, maxItemCount = 2)
            }
        }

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

    val appBarStyle = claim?.appBarStyle ?: if (isDesktopExpanded) {
        CpAppBarStyle.Small
    } else {
        CpAppBarStyle.MediumFlexible
    }

    CpTopAppBar(
        title = titleBar,
        subtitle = claim?.subtitle,
        navigationIcon = navigationIcon ?: {},
        actions = actions,
        style = appBarStyle,
        modifier = pageFollowModifier,
        windowInsets = topBarInsets,
        scrollBehavior = barScrollBehavior,
        isContextual = claim?.isContextual == true,
        twoRowsTitle = claim?.twoRowsTitle,
        twoRowsSubtitle = claim?.twoRowsSubtitle,
    )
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
            modifier = Modifier.size(32.dp).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Icon(
            CpAppBarIcons.Person,
            contentDescription = contentDescription,
            modifier = Modifier.size(CpIconSize.list),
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
internal fun AppNavigationBar(
    tabs: List<TabItem>,
    selectedTabKey: String?,
    onSelect: (String) -> Unit,
    hideFraction: Float = 0f,
    exitFraction: Float = 0f,
    onHeightChanged: (Int) -> Unit = {},
) {
    val s = cpStrings()
    val style by AppModel.bottomBarStyleFlow.collectAsState()
    val compact by AppModel.bottomBarCompactFlow.collectAsState()
    val cornerRadiusDp by AppModel.bottomBarCornerRadiusFlow.collectAsState()
    val isFullWidth = style == BottomBarStyle.FULL_WIDTH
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
    val visualBottomGap = if (isFullWidth) 0.dp else sanitizedInset + animatedBottomBarPadding
    val horizontalPadding = if (isFullWidth) {
        0.dp
    } else {
        maxOf(sanitizedInset, 16.dp)
    }
    val handleTabClick = rememberTabClickHandler(onSelect)
    val bodyDensity = LocalDensity.current
    val bodyHeightPx = with(bodyDensity) { contentHeight.toPx() }
    val collapse = maxOf(
        hideFraction.coerceIn(0f, 1f),
        exitFraction.coerceIn(0f, 1f),
    )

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
    val barShape = if (isFullWidth) {
        cp.player.app.ui.theme.rememberCpCornerShape(topStart = animatedCorner, topEnd = animatedCorner)
    } else {
        val clampedCornerDp = animatedCorner.coerceAtMost((contentHeight.value / 2f).dp)
        cp.player.app.ui.theme.rememberCpCornerShape(clampedCornerDp)
    }
    // 悬浮胶囊顶部额外留出阴影呼吸余量：在常规/收缩裁切时都不会切掉顶边或顶部阴影。
    val topShadowRoom = if (isFullWidth) 0.dp else 12.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (collapse > 0.001f) Modifier.clipToBounds() else Modifier)
            .graphicsLayer {
                val exit = exitFraction.coerceIn(0f, 1f)
                if (exit > 0f) alpha = 1f - exit
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val visibleHeight = (placeable.height * (1f - collapse))
                    .roundToInt()
                    .coerceAtLeast(0)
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
                    .height(contentHeight)
                    .onSizeChanged { onHeightChanged(bodyHeightPx.roundToInt()) }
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
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = if (isFullWidth) 12.dp else 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val selected = selectedTabKey == tab.key
                        val label = tab.labelOf(s.navigation)
                        val indicatorProgress by animateFloatAsState(
                            targetValue = if (selected) 1f else 0f,
                            animationSpec = CpMotion.spatialFast(),
                            label = "navIndicatorScaleX$index",
                        )
                        val indicatorAlpha by animateFloatAsState(
                            targetValue = if (selected) 1f else 0f,
                            animationSpec = CpMotion.effectsFast(),
                            label = "navIndicatorAlpha$index",
                        )
                        val iconTint by androidx.compose.animation.animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = CpMotion.effectsFast(),
                            label = "navIconTint$index",
                        )
                        val labelColor by androidx.compose.animation.animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = CpMotion.effectsFast(),
                            label = "navLabelColor$index",
                        )
                        val itemInteractionSource = remember { MutableInteractionSource() }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .cpPressScale(itemInteractionSource, pressedScale = 0.96f)
                                .clip(cp.player.app.ui.theme.rememberCpCornerShape(20.dp))
                                .clickable(
                                    enabled = collapse < 0.95f,
                                    onClick = { handleTabClick(tab, selected) },
                                    role = Role.Tab,
                                    indication = null,
                                    interactionSource = itemInteractionSource,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            // M3E ShortNavigationBar 规范：64×32dp 全圆胶囊仅沿 X 轴舒展，体现同一平面切换。
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(width = 64.dp, height = 32.dp),
                            ) {
                                if (indicatorAlpha > 0.01f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                scaleX = (0.35f + 0.65f * indicatorProgress).coerceAtLeast(0.01f)
                                                alpha = indicatorAlpha
                                            }
                                            .background(
                                                MaterialTheme.colorScheme.secondaryContainer,
                                                CircleShape,
                                            ),
                                    )
                                }
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = label,
                                    modifier = Modifier.size(24.dp),
                                    tint = iconTint,
                                )
                            }
                            if (!compact) {
                                Spacer(Modifier.height(4.dp))
                                CpText(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = labelColor,
                                )
                            }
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
    selectedTabKey: String?,
    onSelect: (String) -> Unit,
    showTopActions: Boolean = !LocalWindowChromeActive.current,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /**
     * 账号入口是否画在 rail 顶部。
     *
     * 平板主 Tab 根页不画壳层顶栏，账号入口随之收敛到 rail（与搜索 FAB 同列）；
     * 为 null 时不画——桌面标题栏 / 侧栏各自承担账号入口（见平板分支调用点）。
     * 窗口 chrome 已接管时同样不画，避免与标题栏重复。
     */
    onOpenAccount: (() -> Unit)? = null,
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
    val profile by AppModel.userProfileFlow.collectAsState()
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = LocalLiquidGlassEnabled.current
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
    val handleRailTabClick = rememberTabClickHandler(onSelect)
    WideNavigationRail(
        modifier = Modifier
            .fillMaxHeight()
            .cpLiquidGlass(
                preset = LiquidGlassPreset.Chrome,
            ),
        state = railState,
        colors = WideNavigationRailDefaults.colors(
            containerColor = railContainerColor,
        ),
        arrangement = railArrangement(),
        contentPadding = railContentPadding(railExpanded),
    ) {
        // ⚠️ 必须 fillMaxWidth：WideNavigationRail 的内容列按最宽子项量宽（收起时
        // 只有 50dp 左右），不撑满时 CenterHorizontally 只在自身宽度内居中 —
        // 搜索/设置那列就贴在栏左边，看着是「没居中」。撑满后才真居中于整栏。
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onOpenAccount != null && !LocalWindowChromeActive.current) {
                // 账号入口与搜索 FAB 同列置顶：平板根页没有顶栏时这是唯一的账号落点，
                // 形态复用顶栏那颗头像钮（AccountEntryContent），不另造一套。
                CpTopBarActionButton(
                    TopBarAction(
                        icon = { AccountEntryContent(profile?.avatarUrl, s.navigation.account) },
                        onClick = onOpenAccount,
                    ),
                )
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
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = onToggleExpanded,
                ),
            )
            if (showTopActions) {
                // M3E 宽轨 56dp 自适应搜索 FAB（收起 56×56 方圆 FAB，展开平滑舒展为带文案的 Extended FAB）
                val fabInteraction = remember { MutableInteractionSource() }
                val fabPressed by fabInteraction.collectIsPressedAsState()
                val fabCorner by animateDpAsState(
                    targetValue = if (fabPressed) 12.dp else 16.dp,
                    animationSpec = CpMotion.spatialFast(),
                    label = "railSearchFabCorner",
                )
                val fabShape = cp.player.app.ui.theme.rememberCpCornerShape(fabCorner.coerceAtLeast(0.dp))
                Surface(
                    onClick = onOpenSearch,
                    interactionSource = fabInteraction,
                    modifier = Modifier
                        .height(56.dp)
                        .then(
                            if (railExpanded) {
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                            } else {
                                Modifier.widthIn(min = 56.dp)
                            },
                        )
                        .cpPressScale(fabInteraction, pressedScale = 0.96f),
                    shape = fabShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shadowElevation = 2.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = if (railExpanded) null else s.navigation.tabSearch,
                            modifier = Modifier.size(24.dp),
                        )
                        AnimatedVisibility(
                            visible = railExpanded,
                            enter = fadeIn(CpMotion.effectsFast()) + expandHorizontally(CpMotion.spatialFast()),
                            exit = fadeOut(CpMotion.effectsFast()) + shrinkHorizontally(CpMotion.spatialFast()),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.size(12.dp))
                                CpText(
                                    text = s.navigation.tabSearch,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
            if (showSettingsAction) {
                CpTopBarActionButton(
                    TopBarAction(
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
        // ⚠️ 不能 fillMaxHeight + 纵向居中：内容列超过可用高度时，居中排布会把上半截
        // 挤进顶部账号/搜索/设置那列的领地，第一个主 Tab（首页）就压在设置钮上。
        // 改为自然高度、顶部对齐，内容组在顶部列下方顺序排布，不回侵。
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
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
