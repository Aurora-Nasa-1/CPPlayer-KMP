package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.cpCardSurface

/** 当前窗口是否处于 Expanded 宽度（≥840dp），由 [ProvideIsExpanded] 在根 Navigator 之上提供。 */
val LocalIsExpanded = staticCompositionLocalOf { false }

/**
 * 页面顶部 action 需要为右上角悬浮操作区让出的水平宽度；默认 0（绝大多数页面不需要避让）。
 *
 * 平板主壳层保留悬浮账号/消息胶囊，但胶囊只压住**第一级** tab 页右上角的按钮（首页唱片墙、
 * 动态刷新），所以只由那一层 provide 非零值。[PageHeader] 据此把 action 向左推，
 * 避免用整行顶部 padding 换来一大条顶部空白。
 *
 * 二级路由页是内嵌 navigator 里与根页**平级**的兄弟节点，不在 provider 的子树内，
 * 拿不到这个值，因此不会被无谓地缩进。
 */
val LocalTopActionTrailingInset = compositionLocalOf { 0.dp }

/** 基于 Compose Material 3 Adaptive 的窗口自适应信息，包含 WindowSizeClass 与设备铰链姿态。 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
val LocalWindowAdaptiveInfo = staticCompositionLocalOf<WindowAdaptiveInfo?> { null }

/**
 * 当前组合是否正被渲染成**双栏布局的详情栏**（右栏）。
 *
 * 由 `SettingsScreen` 的宽屏双栏在详情槽位里 provide：右栏渲染的是**另一个路由页**
 * （`SettingsEntry.screen()`），那一页自己不知道"我此刻是别人的右栏" —— 它既可能被
 * 直接 push（`LibraryDashboard` 的「外观 / 存储 / 音源 / 关于」入口），也可能被塞进右栏。
 *
 * 声明当前内容是否作为双栏容器的子栏嵌入呈现。
 */
val LocalEmbeddedInPane = staticCompositionLocalOf { false }

/**
 * 按 Material 3 Adaptive 提供的窗口尺寸类发布 [LocalIsExpanded]。
 *
 * 必须挂在**根 Navigator 之上**（见 `App.kt`）：`MainScreen` 内部也 provide 了这个 local，
 * 但 push 出去的路由页与 `MainScreen` 在 Navigator 里是**兄弟节点**，拿不到它 ——
 * 于是设置 / 账号 / 引导 / 首页生成歌单这些路由页在宽窗口上读到的都是默认 `false`，
 * 也就是一律走手机布局。两处 provide 的值同源（都是窗口宽度），内层覆盖无害。
 *
 * 局部容器仍可基于实际可用宽度调整内部密度；窗口级布局统一以 Adaptive 尺寸类为准。
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ProvideIsExpanded(content: @Composable () -> Unit) {
    @Suppress("DEPRECATION")
    val adaptiveInfo = currentWindowAdaptiveInfo()
    CompositionLocalProvider(
        LocalIsExpanded provides CpBreakpoints.isExpanded(adaptiveInfo),
        LocalWindowAdaptiveInfo provides adaptiveInfo,
    ) {
        content()
    }
}

object CpSpacing {
    // ======================================================== 页面级：栅格 / 卡片页
    //
    // 首页 / 曲库 / 搜索 / 下载 这类页面的内容是一张张卡片，用这一组。
    // 页面根容器一律 `widthIn(max = pageMaxWidth).fillMaxWidth()` + 水平 [pageHorizontal]。

    /** 栅格类页面的水平内边距。 */
    val pageHorizontal = 20.dp

    /** Shared alignment for artwork, lyrics and transport in the mobile player. */
    val playerHorizontal = 28.dp
    val playerMaxWidth = 480.dp

    /** 栅格类页面的顶部内边距。 */
    val pageTop = 20.dp

    /** 栅格类页面的区块间距（一个大区块与下一个之间）。 */
    val section = 28.dp

    /** Shared music landing composition measurements, independent of window chrome. */
    val desktopFocusHeight = 280.dp
    val wideMusicCardHeight = 216.dp
    val musicGap = 12.dp
    val musicShortcutHeight = 88.dp

    // ======================================================== 页面级：表单页
    //
    // 设置 / 账号 / 集成 / 诊断 这类页面的内容是「标签—控件」两列，用这一组。
    // **唯一消费方是 `SettingsPage` / `SettingsLazyPage`** —— 页面不要再自己拼容器，
    // 也不要再写裸 `16.dp`：这四个值是「同一张表单在 11 个页面里长得一样」的全部依据。
    //
    // 表单页比栅格页窄一档（16 vs 20）是**有意**的：表单行内边距就是 16dp，
    // 页面也用 16dp 时，分组标题、行内标题、行内控件的左边缘才会落在同一条竖线上；
    // 栅格页的 20dp 则让卡片与窗口边缘留出呼吸。两套各自成立，混用才是错的。

    /** 表单页水平内边距。 */
    val formHorizontal = 16.dp

    /** 表单页上下内边距。 */
    val formVertical = 8.dp

    /** 表单页区块间距（分组 ↔ 分组、分组 ↔ 说明）。 */
    val formSectionGap = 12.dp

    /** 表单页页尾留白（滚动到底时最后一项与视口底部的距离）。 */
    val formBottomInset = 32.dp

    // ======================================================== 组件级：表单行

    /**
     * 表单行的最小高度。
     *
     * 68dp 而不是 M3 的 56dp：设置行普遍带一行副标题（16sp 标题 + bodyMedium 副标题
     * + 上下各 10dp），56dp 会把副标题挤到贴边。下限而非定值 —— 大字号下允许撑高。
     */
    val formRowMinHeight = 68.dp

    /** 表单行水平内边距。 */
    val formRowHorizontal = 16.dp

    /** 表单行垂直内边距。 */
    val formRowVertical = 10.dp

    /** 表单行内「前导 / 文字 / 尾部」之间的横向间隔。 */
    val formRowGap = 14.dp

    // ======================================================== 组件级：可访问性

    /**
     * M3 规定的最小可点区域（48dp）。
     *
     * 只在**自绘的可点元素**上显式使用（例如贴在行尾的裸图标按钮）。
     * 走 M3 组件（`IconButton` / `Switch` / `Checkbox`）时它已经由
     * `minimumInteractiveComponentSize()` 保证，**不要再叠一层** —— 会白白撑高行。
     */
    val touchTarget = 48.dp
    val playerFavoriteIcon = 28.dp

    // ======================================================== 组件级：列表

    /**
     * 分组列表的**行间距**。
     *
     * 2dp 是全应用 segmented list 的统一缝宽：行间保留轻微分隔，同时让分组保持紧凑。
     * 行的圆角形变仍能提供交互反馈（见 `LegacyListItem`）。
     *
     * ⚠️ 缝宽与形状变形是**一对**参数：改这个值要回头看 `SegmentInnerRadius`。
     */
    val listRowGap = 2.dp

    /**
     * 歌单列表的**行间距**。
     *
     * 歌单行是独立圆角卡片，比歌曲裸行多一层视觉边界，2dp 的缝宽会让相邻卡片
     * 几乎粘在一起。4dp 只用于歌单，歌曲列表继续沿用 [listRowGap]。
     */
    val playlistRowGap = 4.dp

    /**
     * 桌面端页面的**统一最大内容宽度**。
     *
     * 所有桌面页面（首页 / 曲库 / 设置 …）都必须用它收口：不同 Tab 用不同的上限
     * 会让切换时正文宽度整体跳一下，是「大屏显得乱」最直接的来源。
     *
     * 1400dp 是刻意选的：超过这个宽度后，一行能塞下的卡片多到失去视觉分组，
     * 长文本的阅读测度也会变差；再宽的显示器就把留白放在两侧。
     */
    val pageMaxWidth = 1400.dp

    /**
     * **表单类页面**（设置 / 账号 / 集成配置）的统一最大内容宽度。
     *
     * 为什么不复用 [pageMaxWidth]：那个值是给「卡片栅格」用的，卡片并排时宽一点没关系；
     * 设置页是**标签—控件**两列结构，行宽拉到 1400dp 之后视线要在左右两端来回跳，
     * 是最典型的「大屏反而更难用」。720dp 是表单类内容的舒适上限。
     *
     * ⚠️ 用法必须写成 `Modifier.widthIn(max = formMaxWidth).fillMaxWidth()` ——
     * 顺序反了 `widthIn` 是空操作（约束已被 `fillMaxWidth` 钉死）。
     */
    val formMaxWidth = 720.dp

    /**
     * 桌面端栅格列数：按**可用内容宽度**换算，保证每列落在 180–210dp 的舒适区。
     *
     * 不要用窗口宽度去算 —— 窗口宽度里含两侧留白与滚动条槽，宽屏下会多算 1–2 列。
     */
    fun gridColumns(contentWidth: Dp, target: Dp = 196.dp, min: Int = 3, max: Int = 7): Int =
        (contentWidth.value / target.value).toInt().coerceIn(min, max)
}

/**
 * 全应用统一图标尺寸阶梯。
 */
object CpIconSize {
    val inline = 18.dp
    val list = 20.dp
    val action = 24.dp
}

/**
 * 内容区栅格密度阈值。
 *
 * 页面级窗口分栏已交给 Material 3 Adaptive；这里只保留按实际内容宽度计算卡片列数的阈值。
 */
object CpBreakpoints {
    /** Local grid density threshold; window-level pane decisions use WindowAdaptiveInfo below. */
    val medium = 840.dp

    /** Window-level expanded width check from Material 3 Adaptive. */
    @OptIn(ExperimentalMaterial3AdaptiveApi::class)
    fun isExpanded(info: WindowAdaptiveInfo?): Boolean =
        info?.windowSizeClass?.isWidthAtLeastBreakpoint(androidx.window.core.layout.WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) == true

    /** Window-level medium or wider check from Material 3 Adaptive (>=600dp). */
    @OptIn(ExperimentalMaterial3AdaptiveApi::class)
    fun isAtLeastMedium(info: WindowAdaptiveInfo?): Boolean =
        info?.windowSizeClass?.isWidthAtLeastBreakpoint(
            androidx.window.core.layout.WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND,
        ) == true
}

/**
 * 判定当前是否处于平板界面：
 * 在 Android 平台或桌面移动预览模式下，且窗口宽度达到 Medium 及以上（>=600dp）。
 */
@Composable
fun isTabletLayout(): Boolean {
    val info = LocalWindowAdaptiveInfo.current
    return (cp.player.app.platform.isAndroidPlatform() || cp.player.app.ui.util.DesktopShell.isMobileMode) &&
        CpBreakpoints.isAtLeastMedium(info)
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun isWindowAdaptiveExpanded(): Boolean {
    @Suppress("DEPRECATION")
    val adaptiveInfo = currentWindowAdaptiveInfo()
    return CpBreakpoints.isExpanded(adaptiveInfo)
}

@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            CpText(
                title,
                style = CpTextStyles.headlineMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                CpText(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
        if (action != null) {
            action.invoke(this)
            val inset = LocalTopActionTrailingInset.current
            if (inset > 0.dp) Spacer(Modifier.width(inset))
        }
    }
}

/**
 * 区块标题行。
 *
 * @param compact 首页专用的小标题档位：字号与字重都降一档（17sp / Medium，不做横向拉伸），
 *   并且**不再显示 [supportingText]**。首页每个区块都紧跟一张大图或一条轨道，旧版 24sp
 *   ExtraBold + 一行说明的组合会把「区块名」抬到和内容同等的视觉重量，整页读起来像目录；
 *   首页的大标题现在由首屏「为你推荐」承担，区块名只需要定位、不需要喊。
 *   其它页面（曲库 / 洞察 / 搜索）维持原档位，改的是首页的信息层级，不是全局排版。
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
    compact: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            CpText(
                title,
                style = if (compact) {
                    cp.player.app.ui.theme.CpExpTitle.sectionCompact(title)
                } else {
                    cp.player.app.ui.theme.CpExpTitle.section(title)
                },
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!compact && !supportingText.isNullOrBlank()) {
                CpText(
                    supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        action?.invoke(this)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContentState(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    loading: Boolean = false,
    error: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            // 统一走 Expressive 的变形加载器：这里是全应用**最常出现**的加载态
            // （列表空态/加载中都由 ContentState 承担），留着转圈的话，
            // 一眼就能看出「这块是老 UI，那块是新 UI」。
            CpLoadingIndicator(Modifier.size(36.dp))
        } else {
            CpShapeBadge(
                icon = if (error) Icons.Filled.ErrorOutline else Icons.Filled.Inbox,
                polygon = MaterialShapes.Cookie9Sided,
                size = 88.dp,
                containerColor = if (error) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (error) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        }
        Spacer(Modifier.height(16.dp))
        // 空态 / 错误态是用户**唯一**能读到原因的路径（列表里没有别的地方可看），
        // 默认单行会把「为什么失败、下一步做什么」截掉。
        CpText(title, style = CpTextStyles.titleMediumEmphasized, maxLines = Int.MAX_VALUE)
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            CpText(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = Int.MAX_VALUE,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shapes = ButtonDefaults.shapes()) { CpText(actionLabel) }
        }
    }
}

/** Adds the subtle pressed compression used by high-emphasis Expressive surfaces. */
@Composable
fun rememberPressedScale(
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    pressedScale: Float = 0.97f,
): Pair<MutableInteractionSource, Modifier> {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = cp.player.app.ui.theme.CpMotion.spatialFast(),
        label = "pressedScale",
    )
    val pressModifier = Modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
    return interactionSource to pressModifier
}

@Composable
fun StateSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}
