package cp.player.app.ui.util

import androidx.compose.runtime.staticCompositionLocalOf
import cp.player.app.ui.navigation.AppNavKey
import cp.player.app.ui.navigation.CpNavStack

/**
 * 整窗根栈由 App 提供。宽屏内容宿主需要它来把全屏路由送到正确的栈。
 */
val LocalRootNavigator = staticCompositionLocalOf<CpNavStack<AppNavKey>?> { null }

/**
 * 把根 Navigator 弹回**主壳层**（`MainScreen`），返回是否真的需要回退。
 *
 * 任何走 `DesktopShell` 单向指令的入口，发指令前都必须先确保主壳层在栈顶，
 * 避免 `MainScreen` 离开组合后指令悬空或滞留。
 *
 * @return 是否执行了回退（`false` 表示本来就在主壳层，无需回退）。
 */
fun CpNavStack<AppNavKey>?.popToMainShell(): Boolean = this?.popUntilRoot() ?: false
