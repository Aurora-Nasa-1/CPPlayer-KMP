package cp.player.app.widget

import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

actual object WidgetPlatformControl {

    fun interface AndroidPinHandler {
        fun requestPin(preset: WidgetSizePreset): Boolean
    }

    @Volatile
    private var pinHandler: AndroidPinHandler? = null

    fun registerAndroidPinHandler(handler: AndroidPinHandler) {
        pinHandler = handler
    }

    actual val isDesktopWidgetSupported: Boolean = false
    actual val isDesktopWidgetVisible: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    actual val desktopWidgetPreset: StateFlow<WidgetSizePreset> =
        MutableStateFlow(WidgetSizePreset.CONTROL_CARD).asStateFlow()
    actual val desktopWidgetAlwaysOnTop: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

    actual fun setDesktopWidgetVisible(visible: Boolean) = Unit
    actual fun setDesktopWidgetPreset(preset: WidgetSizePreset) = Unit
    actual fun setDesktopWidgetAlwaysOnTop(alwaysOnTop: Boolean) = Unit

    actual val isAndroidPinWidgetSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && pinHandler != null

    actual fun requestPinAndroidWidget(preset: WidgetSizePreset): Boolean =
        pinHandler?.requestPin(preset) == true
}
