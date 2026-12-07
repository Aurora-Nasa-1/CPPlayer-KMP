package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 桌面自绘标题栏高度（与 `DesktopTitleBar` 共享，沉浸态时动画收缩到 0）。 */
val CpTitleBarHeight: Dp = 44.dp

/** 桌面外壳（标题栏与常驻侧栏交界）的内角半径。 */
val CpShellCornerRadius: Dp = 6.dp

/**
 * 桌面窗口顶栏是否处于「播放页沉浸态」。
 * 为真时仅保留窗口控制钮，其余标题栏内容淡出；由 `App` 依据「有自绘标题栏 + 宽屏 + 栈顶为播放页」判定。
 */
val LocalWindowImmersive = staticCompositionLocalOf { false }

/** 播放页为避开窗口控制钮所需补回的顶部内边距（与 `App` 标题栏让位量互补，恒等于 [CpTitleBarHeight]）。 */
val LocalPlayerTopInset = compositionLocalOf { 0.dp }

// 使用身份对象列表而非单个布尔值，避免进出转场期间旧页 dispose 覆盖新页状态。
private val playerStageClaims = mutableStateListOf<Any>()

/** 当前是否有桌面播放页在显示。 */
val isPlayerStageActive: Boolean
    get() = playerStageClaims.isNotEmpty()

/**
 * 声明「桌面播放页正在显示」，进入窗口顶栏沉浸态。
 * ⚠️ 须挂在决定显示播放页的宿主开关/路由上，不可挂在播放页内部（否则退场转场结束才注销会导致主界面跳动）。
 */
@Composable
fun DesktopPlayerStage() {
    val claim = remember { Any() }
    DisposableEffect(claim) {
        playerStageClaims.add(claim)
        onDispose { playerStageClaims.remove(claim) }
    }
}

/** 窗口级顶栏是否已接管「账号 / 设置」入口（由 `App` 根据 `titleBar` 槽位是否注入提供）。 */
val LocalWindowChromeActive = staticCompositionLocalOf { false }
