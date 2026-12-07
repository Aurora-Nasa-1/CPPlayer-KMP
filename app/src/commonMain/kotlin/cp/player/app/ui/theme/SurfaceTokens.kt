package cp.player.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import cp.player.app.ui.component.LocalLiquidGlassEnabled

/**
 * Material 3 Expressive 分组界面表面层级令牌：深浅两种模式下卡片均亮于页面背景。
 * 浅色下用 `Lowest`（白）、深色下用 `High`（亮灰）；[nested] 为卡片内凹槽，比所在卡片暗一档。
 */
object CpSurfaceTokens {

    /** 页面底色：浅色带染色的容器灰，深色为 surface。纯黑模式下为 `#000`。 */
    @Composable
    fun canvas(): Color = if (LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    /** 分组页底色。与 [canvas] 同值：分组页和页面只有卡片布局差别，底色只有一种。 */
    @Composable
    fun grouped(): Color = canvas()

    /**
     * 窗口 chrome（自绘标题栏 / 常驻导航面板）底色。
     *
     * 与 `DesktopTitleBar` 取同一个角色（`surfaceContainerLow`）：两者在窗口左上角相接，
     * **同色才连成一整块外壳**，否则就是两个色块拼在窗口里。
     *
     * 层级上低于 [standardCard]、高于 [canvas] —— 导航属于背景级，浮起层留给内容卡片。
     * 侧栏一旦取 [standardCard]，浅色下它会成为整窗最大最亮的一块白，把视线从内容上拽走，
     * 层级正好反了。这条只给「常驻」chrome 用，临时浮层仍走 [overlay]。
     */
    @Composable
    fun chrome(): Color {
        val base = MaterialTheme.colorScheme.surfaceContainerLow
        if (!LocalLiquidGlassEnabled.current) return base
        val alpha = when {
            LocalPureBlack.current -> 0.62f
            LocalIsDarkTheme.current -> 0.50f
            else -> 0.56f
        }
        return base.copy(alpha = alpha)
    }

    /** 模式 A 内容流卡片：浮于 [canvas] 之上。 */
    @Composable
    fun standardCard(): Color = cardSurface()

    /** 模式 B 分组卡片 (BentoCard)：与 [standardCard] 同阶。 */
    @Composable
    fun groupedCard(): Color = cardSurface()

    /** 卡片内部内陷槽（搜索框底色、Chip、嵌套小块）。比卡片暗一档。 */
    @Composable
    fun nested(): Color {
        val base = if (LocalIsDarkTheme.current) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
        if (!LocalLiquidGlassEnabled.current) return base
        val alpha = when {
            LocalPureBlack.current -> 0.48f
            LocalIsDarkTheme.current -> 0.38f
            else -> 0.46f
        }
        return base.copy(alpha = alpha)
    }

    /** 对话框、底部抽屉、悬浮条、右键菜单底色。深色下比卡片亮一档。 */
    @Composable
    fun overlay(): Color {
        val base = if (LocalIsDarkTheme.current) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
        if (!LocalLiquidGlassEnabled.current) return base
        val alpha = when {
            LocalPureBlack.current -> 0.72f
            LocalIsDarkTheme.current -> 0.64f
            else -> 0.72f
        }
        return base.copy(alpha = alpha)
    }

    /** 浮层内部的次级块（日志容器、选项行）。浅色退至 T94，深色退至 T13.5 以拉开明度差。 */
    @Composable
    fun overlayInner(): Color {
        val base = MaterialTheme.colorScheme.surfaceContainer
        if (!LocalLiquidGlassEnabled.current) return base
        val alpha = when {
            LocalPureBlack.current -> 0.56f
            LocalIsDarkTheme.current -> 0.46f
            else -> 0.54f
        }
        return base.copy(alpha = alpha)
    }

    /** 卡片表面：浅色白、深色亮灰 —— 分组模型的恒定浮起层。 */
    @Composable
    private fun cardSurface(): Color {
        val base = if (LocalIsDarkTheme.current) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
        if (!LocalLiquidGlassEnabled.current) return base
        val alpha = when {
            LocalPureBlack.current -> 0.56f
            LocalIsDarkTheme.current -> 0.46f
            else -> 0.56f
        }
        return base.copy(alpha = alpha)
    }
}

/** 页面底色别名：映射到 [CpSurfaceTokens.grouped]。 */
@Composable
fun cpPageSurface(): Color = CpSurfaceTokens.grouped()

/** 画布底色别名：[CpSurfaceTokens.canvas]。 */
@Composable
fun cpCanvasSurface(): Color = CpSurfaceTokens.canvas()

/** 分组底色别名：[CpSurfaceTokens.grouped]。 */
@Composable
fun cpGroupedSurface(): Color = CpSurfaceTokens.grouped()

/** 卡片 / 列表行 / 分组块的底色 */
@Composable
fun cpCardSurface(): Color = CpSurfaceTokens.groupedCard()

/** 窗口 chrome（自绘标题栏 / 常驻导航面板）底色 */
@Composable
fun cpChromeSurface(): Color = CpSurfaceTokens.chrome()

/** 卡片内部的次级容器 (嵌套卡、输入框底、chip) */
@Composable
fun cpNestedSurface(): Color = CpSurfaceTokens.nested()

/** 底部弹层 / 对话框的底色 */
@Composable
fun cpSheetSurface(): Color = CpSurfaceTokens.overlay()

/** 浮动工具条 / 悬浮控制胶囊 / 悬浮播放条的底色。与 [cpSheetSurface] 同层 */
@Composable
fun cpElevatedSurface(): Color = CpSurfaceTokens.overlay()

/** 浮层内部的次级块 (对话框里的说明块、可选行，底部弹层里的行) */
@Composable
fun cpSheetInnerSurface(): Color = CpSurfaceTokens.overlayInner()
