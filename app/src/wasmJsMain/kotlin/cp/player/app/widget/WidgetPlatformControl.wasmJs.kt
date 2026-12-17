package cp.player.app.widget

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

actual object WidgetPlatformControl {
    actual val isDesktopWidgetSupported: Boolean = false
    actual val isDesktopWidgetVisible: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    actual val desktopWidgetPreset: StateFlow<WidgetSizePreset> =
        MutableStateFlow(WidgetSizePreset.CONTROL_CARD).asStateFlow()
    actual val desktopWidgetAlwaysOnTop: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

    actual fun setDesktopWidgetVisible(visible: Boolean) = Unit
    actual fun setDesktopWidgetPreset(preset: WidgetSizePreset) = Unit
    actual fun setDesktopWidgetAlwaysOnTop(alwaysOnTop: Boolean) = Unit

    actual val isAndroidPinWidgetSupported: Boolean = false
    actual fun requestPinAndroidWidget(preset: WidgetSizePreset): Boolean = false
}
