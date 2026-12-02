package cp.player.app.platform

import cp.player.app.notify.MessageNotification

actual fun messageNotificationsSupported(): Boolean = false

actual fun canPostMessageNotifications(): Boolean = false

actual fun requestMessageNotificationPermission() {}

actual fun postMessageNotification(notification: MessageNotification) {}

actual fun cancelMessageNotification(key: String) {}

actual fun setOnMessageNotificationClick(handler: ((providerId: String, peerUid: Long, title: String) -> Unit)?) {}
