package cp.player.app.ui.screen.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import cp.player.app.ui.component.CpSpacing
import kotlin.math.roundToInt

/** 背景由应用壳层绘制。工具栏、内容、步骤导航共用同一个可用区域，含横屏挖孔和软键盘。 */
@Composable
internal fun OnboardingFrame(
    insets: WindowInsets,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(insets),
        contentAlignment = Alignment.Center,
    ) {
        val portraitTablet = maxWidth >= 600.dp && maxHeight > maxWidth
        val gutter = when {
            maxWidth >= 840.dp -> 32.dp
            maxWidth < 360.dp -> CpSpacing.formHorizontal
            else -> CpSpacing.pageHorizontal
        }
        val vertical = when {
            maxHeight < 480.dp -> 4.dp
            maxHeight < 720.dp -> 8.dp
            else -> 16.dp
        }
        Column(
            modifier = Modifier
                .widthIn(max = 1120.dp)
                .heightIn(max = if (portraitTablet) 1080.dp else 880.dp)
                .fillMaxSize()
                .padding(horizontal = gutter, vertical = vertical),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** 由安全区、工具栏和操作区扣除后的尺寸决定。竖屏平板优先利用高度。 */
internal fun onboardingUsesColumns(width: Dp, height: Dp): Boolean =
    (width >= 760.dp && width > height) || (width >= 500.dp && height < 380.dp)

/**
 * 紧凑屏按阅读顺序整页滚动。双栏分别滚动，让长音源列表或登录表单不会把步骤说明带出视口。
 * 使用同一棵组件树切换栏数，窗口缩放时保留表单焦点、滚动位置与选择状态。
 */
@Composable
internal fun OnboardingStepLayout(
    modifier: Modifier = Modifier,
    intro: @Composable ColumnScope.(availableHeight: Dp) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val height = maxHeight
        val fontScale = LocalDensity.current.fontScale
        val split = onboardingUsesColumns(maxWidth, height)
        val gap = if (maxWidth >= 840.dp) 48.dp else 20.dp
        val pageScroll = rememberScrollState()
        val introScroll = rememberScrollState()
        val detailScroll = rememberScrollState()
        val inset = if (maxHeight < 340.dp) 4.dp else 12.dp
        // FlowRow 的权重分配会请求子树的固有尺寸，登录面板和 BoxWithConstraints 不支持它。
        // 在此直接分配两列的像素宽度，跨断点时两棵子树都保持原有位置和状态。
        Layout(
            modifier = Modifier
                .widthIn(max = if (split) 1056.dp else 560.dp)
                .fillMaxSize()
                .then(if (split) Modifier else Modifier.verticalScroll(pageScroll))
                .padding(vertical = inset),
            content = {
                Column(
                    modifier = if (split) Modifier.fillMaxHeight().verticalScroll(introScroll) else Modifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    intro(height)
                }
                Column(
                    modifier = if (split) Modifier.fillMaxHeight().verticalScroll(detailScroll) else Modifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    content()
                }
            },
        ) { children, constraints ->
            val width = constraints.maxWidth
            val spacing = if (split) gap.roundToPx() else 16.dp.roundToPx()
            val fraction = if (fontScale < 1.4f) 0.47f else 0.5f
            val introWidth = if (split) ((width - spacing) * fraction).roundToInt() else width
            val detailWidth = if (split) width - spacing - introWidth else width
            val heading = children[0].measure(
                constraints.copy(minWidth = introWidth, maxWidth = introWidth, minHeight = 0),
            )
            val details = children[1].measure(
                constraints.copy(minWidth = detailWidth, maxWidth = detailWidth, minHeight = 0),
            )
            val naturalHeight = if (split) {
                maxOf(heading.height, details.height)
            } else {
                heading.height + spacing + details.height
            }
            val viewport = constraints.constrainHeight(naturalHeight)
            layout(width, viewport) {
                val top = (viewport - naturalHeight) / 2
                heading.placeRelative(0, top)
                if (split) {
                    details.placeRelative(introWidth + spacing, top)
                } else {
                    details.placeRelative(0, top + heading.height + spacing)
                }
            }
        }
    }
}
