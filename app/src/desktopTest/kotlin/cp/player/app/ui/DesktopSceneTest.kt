package cp.player.app.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Nav3 的 LifecycleRegistry 要求在主线程创建、注册和释放。
 * 逐帧的离屏测试也从桌面主线程驱动，保留真实的生命周期检查与失败传播。
 */
internal fun <T> onDesktopUiThread(block: () -> T): T =
    runBlocking(Dispatchers.Main.immediate) { block() }
