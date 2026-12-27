package cp.player.core.playback.flick

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import cp.player.core.monitor.AppLog

/**
 * 动态管理 Android Manifest 中的 `USB_DEVICE_ATTACHED` 入口（`UsbDeviceAttachedActivity`）。
 *
 * ### 为什么不能静态挂在 `MainActivity` 上
 * 系统在检测到 USB DAC 插入时，会扫描所有带 `USB_DEVICE_ATTACHED` intent-filter 的启用组件，
 * 并弹出「使用该应用打开 USB 设备 / 选择应用」的系统独占弹窗。
 * 当用户选用标准 Media3 内核或关闭 USB 独占时，必须保持该入口禁用，否则插耳机/小尾巴会被系统弹窗打断。
 */
internal object AndroidUsbComponentManager {
    private const val TAG = "AndroidUsbComponent"
    private const val USB_ATTACH_ALIAS_CLASS = "cp.player.app.UsbDeviceAttachedActivity"

    /**
     * 同步 `USB_DEVICE_ATTACHED` 组件启用状态。
     *
     * 先读取当前状态，未变化时不调用 `setComponentEnabledSetting`，避免无谓触发系统 `PACKAGE_CHANGED` 广播。
     */
    fun syncUsbAttachEntryPoint(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext ?: context
        val pm = appContext.packageManager ?: return
        val component = ComponentName(appContext.packageName, USB_ATTACH_ALIAS_CLASS)
        val desiredState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        runCatching {
            val currentState = pm.getComponentEnabledSetting(component)
            if (currentState != desiredState) {
                pm.setComponentEnabledSetting(
                    component,
                    desiredState,
                    PackageManager.DONT_KILL_APP,
                )
                Log.i(TAG, "Updated USB_DEVICE_ATTACHED entry enabled=$enabled (sdk=${Build.VERSION.SDK_INT})")
                AppLog.usb(AppLog.Level.INFO, TAG, "USB_DEVICE_ATTACHED alias enabled=$enabled (sdk=${Build.VERSION.SDK_INT})")
            }
        }.onFailure { err ->
            // 测试宿主或非 app-android 宿主中可能不存在该 alias，记录日志但不影响播放初始化。
            Log.d(TAG, "Skip updating USB attach entry ($USB_ATTACH_ALIAS_CLASS): ${err.message}")
            AppLog.usb(AppLog.Level.DEBUG, TAG, "Skip updating USB attach entry: ${err.message}")
        }
    }
}
