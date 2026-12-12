package cp.player.app.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface

/**
 * 当前顶栏是否处于滚动收缩 / 吸顶态。
 */
internal val LocalTopBarCollapsed = compositionLocalOf { false }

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

@OptIn(ExperimentalMaterial3Api::class)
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
    bottomBar: @Composable () -> Unit = {},
    containerColor: Color = Color.Transparent,
    topBarContainerColor: Color = Color.Unspecified,
    content: @Composable (PaddingValues) -> Unit
) {
    val actualScrollBehavior = scrollBehavior ?: TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val isTopBarCollapsed by remember(actualScrollBehavior) {
        derivedStateOf {
            actualScrollBehavior.state.collapsedFraction >= 0.65f ||
                actualScrollBehavior.state.overlappedFraction > 0.01f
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

    Scaffold(
        modifier = Modifier.nestedScroll(actualScrollBehavior.nestedScrollConnection),
        containerColor = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        topBar = {
            CompositionLocalProvider(LocalTopBarCollapsed provides isTopBarCollapsed) {
                // 普通页转场由 NavDisplay 的 sharedAxisX 承担，不再对顶栏挂全局 sharedBounds，
                // 避免每次 push/pop 都触发全树 SharedTransitionLayout Lookahead 两遍测量导致首帧卡顿。
                val liquidGlass = LocalLiquidGlassEnabled.current
                LargeTopAppBar(
                    title = title,
                    modifier = Modifier.cpLiquidGlass(
                        preset = LiquidGlassPreset.Chrome,
                        enabled = liquidGlass && isTopBarCollapsed,
                    ),
                    navigationIcon = navigationIcon ?: {
                        // 桌面端（窗口 chrome 接管时）**不自绘返回键**：返回入口统一由自绘标题栏
                        // 承担（见 `DesktopTitleBar` 与 `DesktopShell`），否则同一屏会出现两个返回键
                        // —— 一个在 44dp 标题栏里、一个在页面顶栏里，位置和外观都不一样。
                        // 判据是 `LocalWindowChromeActive`（槽位是否被注入）而不是平台，理由见它的 KDoc。
                        if (onBackPressed != null && !LocalWindowChromeActive.current) {
                            CpBackButton(
                                onClick = onBackPressed,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    },
                    actions = actions ?: {
                        topBarActions.forEachIndexed { index, action ->
                            if (index > 0) Spacer(Modifier.width(4.dp))
                            CpTopBarActionButton(action, selected = topBarActionSelected.getOrElse(index) { false })
                        }
                        if (topBarActions.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                        }
                    },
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
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            content(PaddingValues(0.dp))
            if (isLoading) {
                // 变形加载指示器（MaterialShapes），不是转圈的 CircularProgressIndicator。
                CpLoadingIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
