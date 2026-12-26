package cp.player.app.platform

import kotlinx.coroutines.flow.StateFlow

/**
 * 跨平台运行时权限检查与申请入口。
 *
 * Desktop 端无需运行时权限，查询恒返回 `true`、申请直接回调 `true`；
 * Android 端经 `MainActivity` 注册的回调桥触发系统弹窗，并在永久拒绝时支持跳转系统设置。
 */

/** 权限状态变化版本号：Android 回到前台或权限回调返回后递增，供 Compose 刷新授权提示。 */
expect val permissionRevision: StateFlow<Int>

/** 是否已持有麦克风录音权限（听歌识曲 `RECORD_AUDIO`）。 */
expect fun hasAudioRecordPermission(): Boolean

/**
 * 申请麦克风录音权限。
 *
 * @param openSettingsIfBlocked 权限已被永久拒绝且系统不再弹窗时，是否跳转应用权限设置页。
 * @param onResult 结果回调（主线程）。
 */
expect fun requestAudioRecordPermission(
    openSettingsIfBlocked: Boolean = false,
    onResult: (granted: Boolean) -> Unit = {},
)

/** 是否已持有本地媒体读取权限（Android 13+ 为 `READ_MEDIA_AUDIO`，低版本为 `READ_EXTERNAL_STORAGE`）。 */
expect fun hasMediaScanPermission(): Boolean

/**
 * 申请本地媒体读取权限并在完成时回调结果。
 *
 * @param openSettingsIfBlocked 权限已被永久拒绝且系统不再弹窗时，是否跳转应用权限设置页。
 * @param onResult 结果回调（主线程）。
 */
expect fun requestMediaScanPermissionWithResult(
    openSettingsIfBlocked: Boolean = false,
    onResult: (granted: Boolean) -> Unit = {},
)

/**
 * 是否已持有写入相册/公共存储所需权限。
 * Android 10+（API 29+）走 MediaStore 无需权限恒 `true`；Android 7–9 检查 `WRITE_EXTERNAL_STORAGE`。
 */
expect fun hasLegacyStorageWritePermission(): Boolean

/** 申请写入公共存储权限（仅 Android 7–9 弹窗；其余平台直接回调 `true`）。 */
expect fun requestLegacyStorageWritePermission(onResult: (granted: Boolean) -> Unit = {})

/**
 * 申请通知权限并在完成时回调当前是否允许发通知。
 *
 * @param openSettingsIfBlocked Android 13 以下通知关闭、或 13+ 已被永久拒绝/系统总开关关闭时，
 *   是否跳转系统通知设置页。
 * @param onResult 结果回调（主线程）。
 */
expect fun requestNotificationPermissionWithResult(
    openSettingsIfBlocked: Boolean = false,
    onResult: (granted: Boolean) -> Unit = {},
)

/** 是否允许安装未知来源更新包（Android 8.0+ `canRequestPackageInstalls`；其余平台恒 `true`）。 */
expect fun canInstallUnknownPackages(): Boolean

/** 打开系统「允许安装未知应用」授权页（Android 8.0+；其余平台为空操作）。 */
expect fun openUnknownAppSourcesSettings()

/** 打开系统应用通知设置页（Android；其余平台为空操作）。 */
expect fun openNotificationSettings()

/** 打开系统应用详情权限设置页（Android；其余平台为空操作）。 */
expect fun openAppPermissionSettings()
