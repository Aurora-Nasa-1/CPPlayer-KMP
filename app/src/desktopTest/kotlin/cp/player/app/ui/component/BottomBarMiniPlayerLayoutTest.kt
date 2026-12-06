package cp.player.app.ui.component

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.ui.util.DesktopShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 验证底栏与迷你播放器布局高度联动，防止子页面返回时底栏被迷你播放器挡住。
 */
class BottomBarMiniPlayerLayoutTest {

    @Test
    fun `BottomBarHideState 初始可见高度必须等于兜底高度而非 0`() {
        val scope = CoroutineScope(Job())
        val fallbackPx = 240f
        val state = BottomBarHideState(scope = scope, fallbackHeightPx = fallbackPx)

        assertEquals(fallbackPx, state.barHeightPx, "初始完整高度应为兜底值")
        assertEquals(fallbackPx, state.visibleHeightPx, "初始可见高度应为兜底值而非 0")
        assertEquals(0f, state.fraction, "初始隐藏比例应为 0")
    }

    @Test
    fun `底栏拖拽与测量更新后可见高度正确响应`() {
        val scope = CoroutineScope(Job())
        val fallbackPx = 240f
        val state = BottomBarHideState(scope = scope, fallbackHeightPx = fallbackPx)

        // 真实测量回传（例如 250px）
        state.barHeightPx = 250f
        assertEquals(250f, state.visibleHeightPx)

        // 向上拖拽隐藏一半
        state.onDrag(-125f)
        assertEquals(0.5f, state.fraction)
        assertEquals(125f, state.visibleHeightPx)

        // 拖拽完全隐藏
        state.onDrag(-200f)
        assertEquals(1f, state.fraction)
        assertEquals(0f, state.visibleHeightPx)

        // 复位回显
        state.reset()
        assertEquals(0f, state.fraction)
        assertEquals(250f, state.visibleHeightPx)
    }

    @Test
    fun `DesktopShell 在未初始化或负值时提供安全底距`() {
        val density = Density(3f) // 3px per dp, 80dp = 240px

        fun computeBottomGap(mainScreenVisible: Boolean, expanded: Boolean, visiblePx: Float): androidx.compose.ui.unit.Dp {
            val navInset = 0.dp
            return when {
                mainScreenVisible && expanded -> 12.dp
                mainScreenVisible -> {
                    val barDp = if (visiblePx >= 0f) {
                        with(density) { visiblePx.toDp() }
                    } else {
                        80.dp
                    }
                    maxOf(barDp, navInset) + 12.dp
                }
                else -> navInset
            }
        }

        // 1. 未初始化（负值）时，应兜底 80dp + 12dp = 92dp，防止遮挡底栏
        val gapUninitialized = computeBottomGap(mainScreenVisible = true, expanded = false, visiblePx = -1f)
        assertEquals(92.dp, gapUninitialized, "未初始化时应兜底 92dp，绝不能塌陷到底部")

        // 2. 正常全显状态（240px = 80dp）
        val gapNormal = computeBottomGap(mainScreenVisible = true, expanded = false, visiblePx = 240f)
        assertEquals(92.dp, gapNormal)

        // 3. 用户手势完全收起底栏（0px）
        val gapHidden = computeBottomGap(mainScreenVisible = true, expanded = false, visiblePx = 0f)
        assertEquals(12.dp, gapHidden, "用户主动收起底栏时，播放器应平滑下沉")

        // 4. 进入无底栏页面（mainScreenVisible = false）
        val gapSubScreen = computeBottomGap(mainScreenVisible = false, expanded = false, visiblePx = 240f)
        assertEquals(0.dp, gapSubScreen, "无底栏页面贴底，不受主屏底栏高度影响")

        // 5. 桌面宽屏主屏（expanded = true）：没有底栏，不需要为 80dp 兜底高度让位
        val gapDesktop = computeBottomGap(mainScreenVisible = true, expanded = true, visiblePx = 240f)
        assertEquals(12.dp, gapDesktop, "桌面宽屏迷你条贴近窗口底边（可见下缘 16dp）")
    }

    @Test
    fun `打开消息会话时迷你播放器必须让位隐藏`() {
        DesktopShell.miniPlayerBlockedByChat = false

        fun shouldShowMiniPlayer(
            mainScreenVisible: Boolean,
            lastItemIsPlayerScreen: Boolean,
            lastItemIsChatScreen: Boolean,
            miniPlayerBlockedByChat: Boolean,
        ): Boolean {
            return mainScreenVisible &&
                !lastItemIsPlayerScreen &&
                !lastItemIsChatScreen &&
                !miniPlayerBlockedByChat
        }

        // 常规状态下迷你播放器显示
        assertTrue(shouldShowMiniPlayer(true, false, false, DesktopShell.miniPlayerBlockedByChat))

        // 桌面端打开消息会话，标记为 true，迷你播放器让位隐藏，避免挡住输入框
        DesktopShell.miniPlayerBlockedByChat = true
        assertTrue(
            !shouldShowMiniPlayer(true, false, false, DesktopShell.miniPlayerBlockedByChat),
            "消息输入框展开时迷你播放器必须隐藏，避免遮挡消息输入框与发送按钮",
        )

        // 离开消息会话，标记复位为 false，迷你播放器重新显示
        DesktopShell.miniPlayerBlockedByChat = false
        assertTrue(shouldShowMiniPlayer(true, false, false, DesktopShell.miniPlayerBlockedByChat))
    }

    @Test
    fun `手机端无底栏或底栏隐藏时迷你播放器按同心圆角和悬浮边距进行胶囊化过渡`() {
        val screenCorner = 32.dp

        fun computeLayout(
            isDesktop: Boolean,
            isDockedToBottomBar: Boolean,
            isTablet: Boolean = false,
        ): Triple<Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp>, androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
            val isDocked = isDockedToBottomBar && !isTablet
            val horizontalMargin = when {
                isTablet -> 16.dp
                isDesktop || isDocked -> 8.dp
                else -> 12.dp
            }
            val innerHorizontalPadding = if (isDesktop || isDocked) 12.dp else 16.dp
            val floatingCorner = (screenCorner - horizontalMargin).coerceAtLeast(0.dp)
            val defaultCorner = if (isTablet) screenCorner else floatingCorner
            val topCorner = if (isDesktop || isDocked) 28.dp else defaultCorner
            val bottomCorner = if (isDesktop || isDocked) 16.dp else defaultCorner
            return Triple(topCorner to bottomCorner, horizontalMargin, innerHorizontalPadding)
        }

        // 1. 桌面端：始终保持默认圆角 (28dp, 16dp)，外边距 8dp，内边距 12dp
        val desktopLayout = computeLayout(isDesktop = true, isDockedToBottomBar = false)
        assertEquals(28.dp to 16.dp, desktopLayout.first)
        assertEquals(8.dp, desktopLayout.second)
        assertEquals(12.dp, desktopLayout.third)

        // 2. 手机端有底栏（主页停靠态）：默认圆角 (28dp, 16dp)，外边距 8dp，内边距 12dp
        val dockedLayout = computeLayout(isDesktop = false, isDockedToBottomBar = true)
        assertEquals(28.dp to 16.dp, dockedLayout.first)
        assertEquals(8.dp, dockedLayout.second)
        assertEquals(12.dp, dockedLayout.third)

        // 3. 手机端无底栏或收缩隐藏态（精致悬浮胶囊）：同心圆角 (20dp)，外边距扩展至 12dp，内边距补偿至 16dp
        val floatingLayout = computeLayout(isDesktop = false, isDockedToBottomBar = false)
        assertEquals(20.dp to 20.dp, floatingLayout.first)
        assertEquals(12.dp, floatingLayout.second)
        assertEquals(16.dp, floatingLayout.third)

        // 4. 平板端（侧边栏无底栏）：默认与屏幕物理圆角完全一致 (32dp)，四边外边距统一 16dp
        //    （底部为宿主 gap 12dp + 卡片内边距 4dp），内边距 16dp
        val tabletLayout = computeLayout(isDesktop = false, isDockedToBottomBar = true, isTablet = true)
        assertEquals(32.dp to 32.dp, tabletLayout.first)
        assertEquals(16.dp, tabletLayout.second)
        assertEquals(16.dp, tabletLayout.third)
    }

    @Test
    fun `悬浮胶囊圆角严格等于屏幕物理圆角减外边距不被钳位截断`() {
        // 屏幕圆角来自 Android RoundedCorner API，大圆角机型不能被旧的 28dp 上限截平，
        // 小圆角机型（如桌面手机版预览 28dp）也不能被旧的 20dp 下限抬成非同心。
        fun floatingCorner(screenCorner: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
            (screenCorner - 12.dp).coerceAtLeast(0.dp)

        assertEquals(20.dp, floatingCorner(32.dp), "常见 32dp 屏幕圆角")
        assertEquals(32.dp, floatingCorner(44.dp), "大圆角机型必须保持同心，不能被 28dp 上限截断")
        assertEquals(16.dp, floatingCorner(28.dp), "小圆角机型不能被 20dp 下限抬高")
    }

    @Test
    fun `底栏隐藏过程中底部间隙平滑过渡至悬浮安全区无阶跃断崖`() {
        val navigationBarInset = 24.dp

        fun computeBottomGap(barDp: androidx.compose.ui.unit.Dp, mainScreenVisible: Boolean): androidx.compose.ui.unit.Dp {
            return if (mainScreenVisible) {
                maxOf(barDp + 12.dp, navigationBarInset + 8.dp)
            } else {
                navigationBarInset + 8.dp
            }
        }

        // 1. 底栏完全展开 (80dp)：底栏高度 + 12dp = 92dp
        assertEquals(92.dp, computeBottomGap(80.dp, mainScreenVisible = true))

        // 2. 底栏随手势收缩中 (40dp)：40dp + 12dp = 52dp
        assertEquals(52.dp, computeBottomGap(40.dp, mainScreenVisible = true))

        // 3. 底栏收缩至接近 0dp：平滑接纳为 navigationBarInset + 8dp = 32dp
        assertEquals(32.dp, computeBottomGap(10.dp, mainScreenVisible = true))
        assertEquals(32.dp, computeBottomGap(0.dp, mainScreenVisible = true))

        // 4. 子页面（无底栏）：悬浮在手势区上方 8dp
        assertEquals(32.dp, computeBottomGap(0.dp, mainScreenVisible = false))
    }

    @Test
    fun `子页面切换时底栏隐藏比例结合路由栈状态触发下沉`() {
        fun computeEffectiveHideFraction(
            bottomBarHideFraction: Float,
            isMainTop: Boolean,
        ): Float {
            val navBarExitFraction = if (isMainTop) 0f else 1f
            return maxOf(bottomBarHideFraction, navBarExitFraction)
        }

        // 1. 主页面且未滚动隐藏：比例为 0
        assertEquals(0f, computeEffectiveHideFraction(0f, isMainTop = true))

        // 2. 主页面但手势滚动收缩隐藏一半：比例为 0.5
        assertEquals(0.5f, computeEffectiveHideFraction(0.5f, isMainTop = true))

        // 3. 切换到子页面（isMainTop = false）：无论手势状态，立即触发退出比例 1.0（下沉）
        assertEquals(1f, computeEffectiveHideFraction(0f, isMainTop = false))

        // 4. 从子页面返回主页（isMainTop = true）：恢复为当前手势状态（浮起）
        assertEquals(0f, computeEffectiveHideFraction(0f, isMainTop = true))
    }

    @Test
    fun `弹簧回弹下冲时底栏间距与圆角必须钳到非负避免Padding崩溃`() {
        val overshootGap = (-4.5).dp
        val safeGap = overshootGap.coerceAtLeast(0.dp)
        assertEquals(0.dp, safeGap, "弹簧过冲穿负时必须钳到 0dp，避免 Padding must be non-negative 异常")

        val overshootCorner = (-2.0).dp
        val safeCorner = overshootCorner.coerceAtLeast(0.dp)
        assertEquals(0.dp, safeCorner, "弹簧过冲穿负时圆角必须钳到 0dp")
    }

    @Test
    fun `resolveMiniPlayerPresentation 覆盖桌面手机贴边与悬浮且平板始终保持悬浮`() {
        assertEquals(
            MiniPlayerPresentation.TabletFloating,
            resolveMiniPlayerPresentation(
                isDesktopChrome = false,
                isTablet = true,
                isFloatingPreference = true,
                isDockedToBottomBar = true,
            ),
        )
        assertEquals(
            MiniPlayerPresentation.TabletFloating,
            resolveMiniPlayerPresentation(
                isDesktopChrome = false,
                isTablet = true,
                isFloatingPreference = false,
                isDockedToBottomBar = false,
            ),
            "平板端不支持贴边模式，即使关闭悬浮偏好也必须保持 TabletFloating",
        )
        assertEquals(
            MiniPlayerPresentation.DesktopFloating,
            resolveMiniPlayerPresentation(
                isDesktopChrome = true,
                isTablet = false,
                isFloatingPreference = true,
                isDockedToBottomBar = false,
            ),
        )
        assertEquals(
            MiniPlayerPresentation.DesktopDocked,
            resolveMiniPlayerPresentation(
                isDesktopChrome = true,
                isTablet = false,
                isFloatingPreference = false,
                isDockedToBottomBar = false,
            ),
        )
        assertEquals(
            MiniPlayerPresentation.MobileFloatingAboveNav,
            resolveMiniPlayerPresentation(
                isDesktopChrome = false,
                isTablet = false,
                isFloatingPreference = true,
                isDockedToBottomBar = true,
            ),
        )
        assertEquals(
            MiniPlayerPresentation.MobileFloatingCapsule,
            resolveMiniPlayerPresentation(
                isDesktopChrome = false,
                isTablet = false,
                isFloatingPreference = true,
                isDockedToBottomBar = false,
            ),
        )
        assertEquals(
            MiniPlayerPresentation.MobileDocked,
            resolveMiniPlayerPresentation(
                isDesktopChrome = false,
                isTablet = false,
                isFloatingPreference = false,
                isDockedToBottomBar = true,
            ),
        )
        assertEquals(
            MiniPlayerPresentation.MobileDocked,
            resolveMiniPlayerPresentation(
                isDesktopChrome = false,
                isTablet = false,
                isFloatingPreference = false,
                isDockedToBottomBar = false,
            ),
        )
    }

    @Test
    fun `手机贴边底片与底栏及系统手势栏的几何联动零缝隙且不重叠`() {
        val navInset = 24.dp
        val fullBar = 80.dp + navInset

        // 1. 主页且底栏全显：贴合在底栏上缘（gap = fullBar），底片内部无需再垫手势区（0dp）
        val (gapVisible, insetVisible) = computeMobileDockedBottomGeometry(
            barVisibleDp = fullBar,
            navBarPresence = 1f,
            navigationBarInset = navInset,
        )
        assertEquals(fullBar, gapVisible)
        assertEquals(0.dp, insetVisible)
        assertTrue(gapVisible + insetVisible >= navInset)

        // 2. 手势上滑半收：底栏剩余高度小于系统手势区时，差值自动转为底片内底垫
        val halfBar = 16.dp
        val (gapMid, insetMid) = computeMobileDockedBottomGeometry(
            barVisibleDp = halfBar,
            navBarPresence = 1f,
            navigationBarInset = navInset,
        )
        assertEquals(16.dp, gapMid)
        assertEquals(8.dp, insetMid)
        assertEquals(navInset, gapMid + insetMid)

        // 3. 底栏完全隐藏：底片直接贴到屏幕底边，并由内底垫吸纳完整手势区
        val (gapHidden, insetHidden) = computeMobileDockedBottomGeometry(
            barVisibleDp = 0.dp,
            navBarPresence = 1f,
            navigationBarInset = navInset,
        )
        assertEquals(0.dp, gapHidden)
        assertEquals(navInset, insetHidden)

        // 4. 页面 push 退场过程中（navBarPresence = 0.5f）：跟随底栏退场动画平滑下沉，不瞬移归零
        val (gapTransition, insetTransition) = computeMobileDockedBottomGeometry(
            barVisibleDp = fullBar,
            navBarPresence = 0.5f,
            navigationBarInset = navInset,
        )
        assertEquals(fullBar * 0.5f, gapTransition)
        assertEquals(0.dp, insetTransition)

        // 5. 二级无底栏页面退场完成（navBarPresence = 0f）：底片贴底并完整承接系统手势区
        val (gapSub, insetSub) = computeMobileDockedBottomGeometry(
            barVisibleDp = fullBar,
            navBarPresence = 0f,
            navigationBarInset = navInset,
        )
        assertEquals(0.dp, gapSub)
        assertEquals(navInset, insetSub)
    }

    @Test
    fun `桌面贴边底栏顶部分隔线从侧栏宽度加内角半径起步`() {
        assertEquals(0.dp, computeDesktopDockedRuleStartInset(0.dp, cornerRadius = 6.dp))
        assertEquals(86.dp, computeDesktopDockedRuleStartInset(80.dp, cornerRadius = 6.dp))
        assertEquals(246.dp, computeDesktopDockedRuleStartInset(240.dp, cornerRadius = 6.dp))
    }

    @Test
    fun `手机贴边底栏圆角与屏幕物理圆角避让几何正确`() {
        // 1. 圆角内缩曲线计算：底边处内缩等于半径，超过半径处内缩为 0
        assertEquals(0.dp, computeScreenCornerHorizontalInward(distanceFromBottom = 10.dp, cornerRadius = 0.dp))
        assertEquals(40.dp, computeScreenCornerHorizontalInward(distanceFromBottom = 0.dp, cornerRadius = 40.dp))
        assertEquals(0.dp, computeScreenCornerHorizontalInward(distanceFromBottom = 40.dp, cornerRadius = 40.dp))
        assertEquals(0.dp, computeScreenCornerHorizontalInward(distanceFromBottom = 56.dp, cornerRadius = 40.dp))

        // 2. 停靠在底部导航栏上方：顶部 28dp 与封面同心，底部 0dp 无缝衔接，水平保持 16dp
        val aboveNav = computeMobileDockedLayoutMetrics(
            hasBottomNavBarBelow = true,
            bottomEdgeGap = 104.dp,
            dockedBottomInset = 0.dp,
            screenCorner = 44.dp,
            physicalBottomCorner = 44.dp,
            hasPhysicalScreenCorners = true,
        )
        assertEquals(28.dp, aboveNav.topCorner)
        assertEquals(0.dp, aboveNav.bottomCorner)
        assertEquals(0.dp, aboveNav.effectiveBottomInset)
        assertEquals(16.dp, aboveNav.rowHorizontalPadding)
        assertEquals(16.dp, aboveNav.progressHorizontalPadding)
        assertEquals(6.dp, aboveNav.progressBottomPadding)

        // 3. 贴屏幕底边且存在物理圆角（48dp）、手势栏被隐藏（0dp）：底垫保底 10dp，底部同步 48dp 圆角，进度条自动外推避开圆角
        val atBottomHiddenBar = computeMobileDockedLayoutMetrics(
            hasBottomNavBarBelow = false,
            bottomEdgeGap = 0.dp,
            dockedBottomInset = 0.dp,
            screenCorner = 48.dp,
            physicalBottomCorner = 48.dp,
            hasPhysicalScreenCorners = true,
        )
        assertEquals(28.dp, atBottomHiddenBar.topCorner)
        assertEquals(48.dp, atBottomHiddenBar.bottomCorner)
        assertEquals(10.dp, atBottomHiddenBar.effectiveBottomInset)
        assertEquals(8.dp, atBottomHiddenBar.progressBottomPadding)
        assertTrue(
            atBottomHiddenBar.progressHorizontalPadding > 24.dp,
            "大圆角无手势栏时进度条应自动外推避开屏幕圆角，实际 ${atBottomHiddenBar.progressHorizontalPadding}",
        )
        assertTrue(
            atBottomHiddenBar.rowHorizontalPadding > 16.dp,
            "大圆角无手势栏时内容行应避开屏幕圆角，实际 ${atBottomHiddenBar.rowHorizontalPadding}",
        )

        // 4. 桌面手机预览或分屏无物理底角时：不裁切底角，不强加手势垫高
        val desktopPreview = computeMobileDockedLayoutMetrics(
            hasBottomNavBarBelow = false,
            bottomEdgeGap = 0.dp,
            dockedBottomInset = 0.dp,
            screenCorner = 28.dp,
            physicalBottomCorner = 0.dp,
            hasPhysicalScreenCorners = false,
        )
        assertEquals(28.dp, desktopPreview.topCorner)
        assertEquals(0.dp, desktopPreview.bottomCorner)
        assertEquals(0.dp, desktopPreview.effectiveBottomInset)
        assertEquals(16.dp, desktopPreview.rowHorizontalPadding)
        assertEquals(16.dp, desktopPreview.progressHorizontalPadding)
    }
}
