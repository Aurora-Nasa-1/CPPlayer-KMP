package cp.player.app.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android 运行时权限检查、申请与系统设置跳转桥接。
 *
 * `app` 模块不直接依赖 `app-android` 的 `MainActivity`，因此由 `MainActivity`
 * 在启动时注册各权限 requester 回调（与 `setMediaPermissionRequester` 同构）。
 */

private val _permissionRevision = MutableStateFlow(0)
actual val permissionRevision: StateFlow<Int> = _permissionRevision.asStateFlow()

fun notifyPermissionStateChanged() {
    _permissionRevision.value += 1
}

@Volatile
private var audioRecordPermissionRequester: ((openSettingsIfBlocked: Boolean, onResult: (Boolean) -> Unit) -> Unit)? = null

@Volatile
private var mediaScanPermissionRequester: ((openSettingsIfBlocked: Boolean, onResult: (Boolean) -> Unit) -> Unit)? = null

@Volatile
private var storageWritePermissionRequester: ((onResult: (Boolean) -> Unit) -> Unit)? = null

@Volatile
private var notificationPermissionWithResultRequester: ((openSettingsIfBlocked: Boolean, onResult: (Boolean) -> Unit) -> Unit)? = null

fun setAudioRecordPermissionRequester(
    requester: ((openSettingsIfBlocked: Boolean, onResult: (Boolean) -> Unit) -> Unit)?,
) {
    audioRecordPermissionRequester = requester
}

fun setMediaScanPermissionWithResultRequester(
    requester: ((openSettingsIfBlocked: Boolean, onResult: (Boolean) -> Unit) -> Unit)?,
) {
    mediaScanPermissionRequester = requester
}

fun setStorageWritePermissionRequester(
    requester: ((onResult: (Boolean) -> Unit) -> Unit)?,
) {
    storageWritePermissionRequester = requester
}

fun setNotificationPermissionWithResultRequester(
    requester: ((openSettingsIfBlocked: Boolean, onResult: (Boolean) -> Unit) -> Unit)?,
) {
    notificationPermissionWithResultRequester = requester
}

actual fun hasAudioRecordPermission(): Boolean {
    val ctx = ctxOrNull ?: return false
    return ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}

actual fun requestAudioRecordPermission(
    openSettingsIfBlocked: Boolean,
    onResult: (granted: Boolean) -> Unit,
) {
    if (hasAudioRecordPermission()) {
        onResult(true)
        return
    }
    val requester = audioRecordPermissionRequester
    if (requester == null) {
        onResult(false)
        return
    }
    requester(openSettingsIfBlocked, onResult)
}

actual fun hasMediaScanPermission(): Boolean {
    val ctx = ctxOrNull ?: return false
    val permission = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

actual fun requestMediaScanPermissionWithResult(
    openSettingsIfBlocked: Boolean,
    onResult: (granted: Boolean) -> Unit,
) {
    if (hasMediaScanPermission()) {
        onResult(true)
        return
    }
    val requester = mediaScanPermissionRequester
    if (requester == null) {
        onResult(false)
        return
    }
    requester(openSettingsIfBlocked, onResult)
}

actual fun hasLegacyStorageWritePermission(): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
    val ctx = ctxOrNull ?: return false
    return ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
}

actual fun requestLegacyStorageWritePermission(onResult: (granted: Boolean) -> Unit) {
    if (hasLegacyStorageWritePermission()) {
        onResult(true)
        return
    }
    val requester = storageWritePermissionRequester
    if (requester == null) {
        onResult(false)
        return
    }
    requester(onResult)
}

actual fun requestNotificationPermissionWithResult(
    openSettingsIfBlocked: Boolean,
    onResult: (granted: Boolean) -> Unit,
) {
    if (canPostMessageNotifications()) {
        onResult(true)
        return
    }
    val requester = notificationPermissionWithResultRequester
    if (requester == null) {
        if (openSettingsIfBlocked) openNotificationSettings()
        onResult(false)
        return
    }
    requester(openSettingsIfBlocked, onResult)
}

actual fun canInstallUnknownPackages(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
    val ctx = ctxOrNull ?: return false
    return runCatching { ctx.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
}

actual fun openUnknownAppSourcesSettings() {
    val ctx = ctxOrNull ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${ctx.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartSettingsIntent(ctx, intent)) return
    }
    openAppPermissionSettings()
}

actual fun openNotificationSettings() {
    val ctx = ctxOrNull ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStartSettingsIntent(ctx, intent)) return
    }
    openAppPermissionSettings()
}

actual fun openAppPermissionSettings() {
    val ctx = ctxOrNull ?: return
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:${ctx.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    tryStartSettingsIntent(ctx, intent)
}

private fun tryStartSettingsIntent(ctx: Context, intent: Intent): Boolean = try {
    ctx.startActivity(intent)
    true
} catch (_: Exception) {
    false
}
