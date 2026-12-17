package cp.player.app.widget

import kotlinx.coroutines.flow.StateFlow

/**
 * 跨平台小组件能力控制与状态接口（供设置页、托盘菜单与桌面浮窗共享）。
 */
expect object WidgetPlatformControl {
    val isDesktopWidgetSupported: Boolean
    val isDesktopWidgetVisible: StateFlow<Boolean>
    val desktopWidgetPreset: StateFlow<WidgetSizePreset>
    val desktopWidgetAlwaysOnTop: StateFlow<Boolean>

    fun setDesktopWidgetVisible(visible: Boolean)
    fun setDesktopWidgetPreset(preset: WidgetSizePreset)
    fun setDesktopWidgetAlwaysOnTop(alwaysOnTop: Boolean)

    val isAndroidPinWidgetSupported: Boolean
    fun requestPinAndroidWidget(preset: WidgetSizePreset): Boolean
}
