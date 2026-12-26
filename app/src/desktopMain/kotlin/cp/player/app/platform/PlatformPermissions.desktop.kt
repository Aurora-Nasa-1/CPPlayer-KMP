package cp.player.app.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val desktopPermissionRevision = MutableStateFlow(0)

actual val permissionRevision: StateFlow<Int> = desktopPermissionRevision.asStateFlow()

actual fun hasAudioRecordPermission(): Boolean = true

actual fun requestAudioRecordPermission(
    openSettingsIfBlocked: Boolean,
    onResult: (granted: Boolean) -> Unit,
) {
    onResult(true)
}

actual fun hasMediaScanPermission(): Boolean = true

actual fun requestMediaScanPermissionWithResult(
    openSettingsIfBlocked: Boolean,
    onResult: (granted: Boolean) -> Unit,
) {
    onResult(true)
}

actual fun hasLegacyStorageWritePermission(): Boolean = true

actual fun requestLegacyStorageWritePermission(onResult: (granted: Boolean) -> Unit) {
    onResult(true)
}

actual fun requestNotificationPermissionWithResult(
    openSettingsIfBlocked: Boolean,
    onResult: (granted: Boolean) -> Unit,
) {
    onResult(canPostMessageNotifications())
}

actual fun canInstallUnknownPackages(): Boolean = true

actual fun openUnknownAppSourcesSettings() = Unit

actual fun openNotificationSettings() = Unit

actual fun openAppPermissionSettings() = Unit
