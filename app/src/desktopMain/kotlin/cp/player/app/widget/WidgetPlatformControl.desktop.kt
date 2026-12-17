package cp.player.app.widget

import kotlinx.coroutines.flow.StateFlow

actual object WidgetPlatformControl {
    actual val isDesktopWidgetSupported: Boolean = true
    actual val isDesktopWidgetVisible: StateFlow<Boolean> get() = DesktopWidgetState.isVisibleFlow
    actual val desktopWidgetPreset: StateFlow<WidgetSizePreset> get() = DesktopWidgetState.presetFlow
    actual val desktopWidgetAlwaysOnTop: StateFlow<Boolean> get() = DesktopWidgetState.alwaysOnTopFlow

    actual fun setDesktopWidgetVisible(visible: Boolean) {
        DesktopWidgetState.setVisible(visible)
    }

    actual fun setDesktopWidgetPreset(preset: WidgetSizePreset) {
        DesktopWidgetState.setPreset(preset)
    }

    actual fun setDesktopWidgetAlwaysOnTop(alwaysOnTop: Boolean) {
        DesktopWidgetState.setAlwaysOnTop(alwaysOnTop)
    }

    actual val isAndroidPinWidgetSupported: Boolean = false
    actual fun requestPinAndroidWidget(preset: WidgetSizePreset): Boolean = false
}
