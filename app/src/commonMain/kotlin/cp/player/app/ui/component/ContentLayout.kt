package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

/** 窗口尺寸决定导航形态，导航之后的可用空间决定页面布局。所有阈值均按逻辑像素计算。 */
internal enum class ContentWidth { Compact, Medium, Expanded, Large, ExtraLarge }

@Immutable
internal data class ContentLayout(
    val width: ContentWidth,
    val short: Boolean,
    val largeText: Boolean,
) {
    val sidePadding: Dp
        get() = when (width) {
            ContentWidth.Compact -> 16.dp
            ContentWidth.Medium -> CpSpacing.pageHorizontal
            ContentWidth.Expanded -> 24.dp
            ContentWidth.Large, ContentWidth.ExtraLarge -> 32.dp
        }
    val sectionGap: Dp
        get() = when {
            short -> 16.dp
            width == ContentWidth.Compact -> 20.dp
            width == ContentWidth.Medium -> 24.dp
            else -> CpSpacing.section
        }
    val topPadding: Dp
        get() = if (short) 8.dp else if (width == ContentWidth.Compact) 12.dp else CpSpacing.pageTop
    val useWideFeed: Boolean get() = width >= ContentWidth.Medium && !(largeText && width == ContentWidth.Medium)
    val allowDetailPane: Boolean get() = width >= ContentWidth.Expanded && !(largeText && width == ContentWidth.Expanded)
}

internal fun contentLayout(width: Dp, height: Dp, fontScale: Float): ContentLayout = ContentLayout(
    width = when {
        width >= WindowSizeClass.WIDTH_DP_EXTRA_LARGE_LOWER_BOUND.dp -> ContentWidth.ExtraLarge
        width >= WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND.dp -> ContentWidth.Large
        width >= WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND.dp -> ContentWidth.Expanded
        width >= WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp -> ContentWidth.Medium
        else -> ContentWidth.Compact
    },
    short = height < WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND.dp,
    largeText = fontScale >= 1.4f,
)

/** 仅在主内容槽提供；根路由、独立窗口与预览仍可直接使用自身的约束。 */
internal val LocalContentLayout = compositionLocalOf<ContentLayout?> { null }

/** 使用整个窗口高度，避免顶栏自身伸缩让内容区反复跨过高度分界。 */
@Composable
internal fun isCompactHeight(): Boolean =
    LocalWindowInfo.current.containerDpSize.height < WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND.dp
