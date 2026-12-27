package cp.player.app.ui.component

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.ThreePaneScaffoldNavigator
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/**
 * 创建 [ThreePaneScaffoldNavigator]，允许关闭 `adaptive 1.4` 默认开启的
 * `shouldAutoFocusCurrentDestination` 自动聚焦。
 *
 * `calculatePaneScaffoldDirective` 默认将该开关设为 `true`，导致 `ThreePaneScaffold`
 * 在挂载后通过内部 `LaunchedEffect` 调用 `focusRequesters[currentDestination]?.requestFocus()`
 * （即 `FocusDirection.Enter`），直接穿透外层锚点并聚焦列表窗格内第一个可聚焦节点
 * （如设置页顶部的搜索框），在 Android 触控模式下触发输入会话并弹出软键盘。
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun <T> rememberCpListDetailPaneScaffoldNavigator(
    shouldAutoFocusCurrentDestination: Boolean = true,
    horizontalPartitionSpacerSize: Dp? = null,
): ThreePaneScaffoldNavigator<T> {
    val baseDirective = calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())
    val targetSpacerSize = horizontalPartitionSpacerSize ?: baseDirective.horizontalPartitionSpacerSize
    // 整窗够宽时，展开的导航轨仍可能挤掉详情栏的实际空间。保留折叠屏的物理分区。
    val partitions = if (LocalContentLayout.current?.allowDetailPane == false && baseDirective.excludedBounds.isEmpty()) {
        1
    } else {
        baseDirective.maxHorizontalPartitions
    }
    val directive = remember(baseDirective, shouldAutoFocusCurrentDestination, targetSpacerSize, partitions) {
        if (
            baseDirective.maxHorizontalPartitions == partitions &&
            baseDirective.shouldAutoFocusCurrentDestination == shouldAutoFocusCurrentDestination &&
            baseDirective.horizontalPartitionSpacerSize == targetSpacerSize
        ) {
            baseDirective
        } else {
            PaneScaffoldDirective(
                maxHorizontalPartitions = partitions,
                horizontalPartitionSpacerSize = targetSpacerSize,
                maxVerticalPartitions = baseDirective.maxVerticalPartitions,
                verticalPartitionSpacerSize = baseDirective.verticalPartitionSpacerSize,
                defaultPanePreferredWidth = baseDirective.defaultPanePreferredWidth,
                defaultPanePreferredHeight = baseDirective.defaultPanePreferredHeight,
                excludedBounds = baseDirective.excludedBounds,
                shouldAutoFocusCurrentDestination = shouldAutoFocusCurrentDestination,
            )
        }
    }
    return rememberListDetailPaneScaffoldNavigator<T>(scaffoldDirective = directive)
}

/**
 * 基于 Material 3 Adaptive 的自适应列表-详情多栏容器。
 *
 * 借助 [ListDetailPaneScaffold] 与 [AnimatedPane]，在紧凑屏（Compact）下根据导航栈状态在
 * List 与 Detail 单栏之间自动带转场切换；在展开屏（Expanded）下则智能并排为双栏，支持多端折叠屏、
 * 悬浮铰链姿态与桌面任意窗口尺寸。
 *
 * @param navigator 管理当前选中项、返回栈与窗格展开状态的自适应导航器。
 * @param listPane 列表窗格内容，参数 [isDetailVisible] 声明当前屏幕尺寸下右侧详情栏是否同时可见。
 * @param detailPane 详情窗格内容，参数 [item] 为当前导航器所选中的数据载荷（若无则为空）。
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun <T> CpAdaptiveListDetailScaffold(
    navigator: ThreePaneScaffoldNavigator<T>,
    listPane: @Composable (isDetailVisible: Boolean) -> Unit,
    detailPane: @Composable (item: T?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDetailVisible = navigator.scaffoldValue[ListDetailPaneScaffoldRole.Detail] == PaneAdaptedValue.Expanded

    ListDetailPaneScaffold(
        modifier = modifier.fillMaxSize(),
        directive = navigator.scaffoldDirective,
        value = navigator.scaffoldValue,
        listPane = {
            AnimatedPane(modifier = Modifier.fillMaxSize()) {
                listPane(isDetailVisible)
            }
        },
        detailPane = {
            AnimatedPane(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalEmbeddedInPane provides isDetailVisible) {
                    detailPane(navigator.currentDestination?.contentKey)
                }
            }
        },
    )
}
