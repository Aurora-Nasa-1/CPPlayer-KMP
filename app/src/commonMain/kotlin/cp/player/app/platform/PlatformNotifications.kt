package cp.player.app.platform

import cp.player.app.notify.MessageNotification

/** 本平台是否支持系统级私信通知（与播放通知渠道隔离）。 */
expect fun messageNotificationsSupported(): Boolean

/** 系统层面当前是否允许发通知（权限缺失时应用需明确提示用户授权）。 */
expect fun canPostMessageNotifications(): Boolean

/** 主动申请通知权限（Android 13+ 弹系统框；其余平台空操作）。 */
expect fun requestMessageNotificationPermission()

/** 发送一条私信通知，同一 [MessageNotification.key] 覆盖前一条；无权限或不支持时静默返回。 */
expect fun postMessageNotification(notification: MessageNotification)

/** 按 [MessageNotification.key] 撤销指定会话的通知。 */
expect fun cancelMessageNotification(key: String)

/**
 * 注册「通知被点击」回调；`null` 表示注销。
 * ⚠️ Android 进程冷启时点击可能早于注册，各平台实现需缓存先到的点击并在注册时补投。
 */
expect fun setOnMessageNotificationClick(handler: ((providerId: String, peerUid: Long, title: String) -> Unit)?)
