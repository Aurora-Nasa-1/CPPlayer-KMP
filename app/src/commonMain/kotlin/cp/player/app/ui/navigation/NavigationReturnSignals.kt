package cp.player.app.ui.navigation

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import cp.player.app.presentation.navigation.ReturnMode

/**
 * 当前路由节点本次进入组合时的返回模式：
 * - [ReturnMode.POP]：从栈顶弹出返回、前进恢复、或切回保留状态的面板/Tab
 * - [ReturnMode.REENTER]：新压入的路由（若历史曾浏览过同类长页面，可触发轻胶囊续看提示）
 */
val LocalPageReturnMode = compositionLocalOf { ReturnMode.REENTER }

/**
 * 全屏播放页覆盖层从显示关闭回退时的递增序号。
 *
 * 覆盖层盖在主内容之上时，底下的歌单/专辑页并未离开组合；通过观察本序号变化，
 * 底层页面可在关闭播放页后立即触发「是否切了歌 → 智能追随或出提示」判断。
 */
val LocalPlayerReturnNonce = compositionLocalOf { 0 }

/**
 * 桌面侧栏/底部导航栏重复点击「当前已激活 Tab」时的递增序号。
 *
 * 与返回键区分：返回保留位置，再点当前 Tab 视为用户主动要求平滑回顶。
 */
val LocalActiveTabTapNonce = compositionLocalOf { 0 }

/**
 * 用于在根宿主中跟踪覆盖层关闭与当前 Tab 二次点击的轻量状态容器。
 */
class NavigationReturnSignalState {
    var playerReturnNonce by mutableIntStateOf(0)
        private set
    var activeTabTapNonce by mutableIntStateOf(0)
        private set

    fun notifyPlayerClosed() {
        playerReturnNonce++
    }

    fun notifyActiveTabTapped() {
        activeTabTapNonce++
    }
}
