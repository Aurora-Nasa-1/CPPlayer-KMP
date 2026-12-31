package cp.player.app.platform.floatinglyrics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.ServiceCompat
import cp.player.app.AppModel
import cp.player.app.i18n.floatingLyricsStringsOf
import cp.player.app.lyrics.floating.FloatingLyricsConfig
import cp.player.app.lyrics.floating.FloatingLyricsController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Android 悬浮歌词前台服务。
 *
 * - 使用 `TYPE_APPLICATION_OVERLAY`（API 26+）在其它应用上方承载 [AndroidFloatingLyricsView]；
 * - 锁定状态下自动切换到 `FLAG_NOT_TOUCHABLE` 实现触摸穿透，并在常驻通知里提供「解锁」与「关闭」操作；
 * - 屏幕旋转或配置变更后自动把浮窗位置钳制在可视范围内，避免跑出屏幕。
 */
class AndroidFloatingLyricsService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager

    private var overlayView: AndroidFloatingLyricsView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var foregroundStarted = false
    private var currentConfig = FloatingLyricsConfig()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AndroidFloatingLyricsBridge.attachContext(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        runCatching {
            promoteToForeground(buildNotification(locked = FloatingLyricsController.config.locked))
        }.onFailure {
            Log.w(TAG, "Unable to promote floating lyrics service to foreground", it)
            stopSelf()
            return
        }

        if (!AndroidFloatingLyricsBridge.hasOverlayPermission(this)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW permission missing; stopping overlay service")
            FloatingLyricsController.update { it.copy(enabled = false) }
            stopSelf()
            return
        }

        observeState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                FloatingLyricsController.setEnabled(false)
                stopSelf()
            }
            ACTION_UNLOCK -> {
                FloatingLyricsController.setLocked(false)
            }
            ACTION_RESET_POS -> {
                AndroidFloatingLyricsBridge.resetPosition()
            }
            else -> {
                if (!AndroidFloatingLyricsBridge.hasOverlayPermission(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureOverlayAttached()
            }
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        clampAndUpdatePosition(save = false)
    }

    override fun onDestroy() {
        scope.cancel()
        detachOverlay()
        if (foregroundStarted) {
            foregroundStarted = false
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        }
        runCatching { notificationManager.cancel(NOTIFICATION_ID) }
        super.onDestroy()
    }

    private fun observeState() {
        scope.launch {
            AndroidFloatingLyricsBridge.configFlow.collectLatest { config ->
                currentConfig = config
                if (!config.enabled) {
                    stopSelf()
                    return@collectLatest
                }
                ensureOverlayAttached()
                overlayView?.applyStyle(config)
                applyWindowFlags(config)
                updateOverlayVisibility(config, AndroidFloatingLyricsBridge.frameFlow.value?.isPlaying == true)
                updateNotification(locked = config.locked)
            }
        }
        scope.launch {
            AndroidFloatingLyricsBridge.frameFlow.collectLatest { frame ->
                if (frame == null) return@collectLatest
                overlayView?.updateFrame(frame)
                updateOverlayVisibility(currentConfig, frame.isPlaying)
            }
        }
        scope.launch {
            AndroidFloatingLyricsBridge.resetPositionToken.collectLatest { token ->
                if (token <= 0L) return@collectLatest
                val lp = layoutParams ?: return@collectLatest
                val (defX, defY) = defaultPosition()
                lp.x = defX
                lp.y = defY
                updateLayoutSafely()
            }
        }
    }

    private fun ensureOverlayAttached() {
        if (overlayView != null) return
        val strings = floatingLyricsStringsOf(AppModel.appLanguageFlow.value)
        val view = AndroidFloatingLyricsView(
            context = this,
            strings = strings,
            onDragMove = { dx, dy ->
                val lp = layoutParams ?: return@AndroidFloatingLyricsView
                lp.x += dx
                lp.y += dy
                clampAndUpdatePosition(save = false)
            },
            onDragEnd = {
                clampAndUpdatePosition(save = true)
            },
            onPrevious = { runCatching { AppModel.playback.skipPrevious() } },
            onPlayPause = { runCatching { AppModel.playback.togglePlayPause() } },
            onNext = { runCatching { AppModel.playback.skipNext() } },
            onLock = { FloatingLyricsController.setLocked(true) },
            onClose = { FloatingLyricsController.setEnabled(false) },
        )

        val (initX, initY) = AndroidFloatingLyricsBridge.loadPosition() ?: defaultPosition()
        val overlayWidth = computeOverlayWidth()
        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            overlayWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            buildFlags(currentConfig.locked),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initX
            y = initY
        }

        runCatching {
            windowManager.addView(view, params)
            overlayView = view
            layoutParams = params
            view.applyStyle(currentConfig)
            AndroidFloatingLyricsBridge.frameFlow.value?.let(view::updateFrame)
            clampAndUpdatePosition(save = false)
        }.onFailure {
            Log.w(TAG, "Unable to add floating lyrics overlay view", it)
            stopSelf()
        }
    }

    private fun detachOverlay() {
        val view = overlayView ?: return
        overlayView = null
        layoutParams = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun applyWindowFlags(config: FloatingLyricsConfig) {
        val lp = layoutParams ?: return
        val newFlags = buildFlags(config.locked)
        if (lp.flags == newFlags) return
        lp.flags = newFlags
        updateLayoutSafely()
    }

    private fun buildFlags(locked: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (locked) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun updateOverlayVisibility(config: FloatingLyricsConfig, isPlaying: Boolean) {
        val view = overlayView ?: return
        val shouldShow = !config.hideWhenPaused || isPlaying
        val target = if (shouldShow) View.VISIBLE else View.GONE
        if (view.visibility != target) {
            view.visibility = target
        }
    }

    private fun clampAndUpdatePosition(save: Boolean) {
        val lp = layoutParams ?: return
        val dm = resources.displayMetrics
        val margin = (8f * dm.density).toInt()
        val widthPx = computeOverlayWidth()
        val estHeightPx = (overlayView?.height?.takeIf { it > 0 } ?: (84f * dm.density).toInt())
        val maxX = (dm.widthPixels - widthPx - margin).coerceAtLeast(margin)
        val maxY = (dm.heightPixels - estHeightPx - margin).coerceAtLeast(margin)
        lp.width = widthPx
        lp.x = lp.x.coerceIn(margin, maxX)
        lp.y = lp.y.coerceIn(margin, maxY)
        updateLayoutSafely()
        if (save) {
            AndroidFloatingLyricsBridge.savePosition(lp.x, lp.y)
        }
    }

    private fun computeOverlayWidth(): Int {
        val dm = resources.displayMetrics
        val margin = (16f * dm.density).toInt()
        return (dm.widthPixels - margin * 2).coerceAtLeast((240f * dm.density).toInt())
    }

    private fun defaultPosition(): Pair<Int, Int> {
        val dm = resources.displayMetrics
        val width = computeOverlayWidth()
        val x = ((dm.widthPixels - width) / 2).coerceAtLeast(0)
        val y = (dm.heightPixels - (170f * dm.density).toInt()).coerceAtLeast((64f * dm.density).toInt())
        return x to y
    }

    private fun updateLayoutSafely() {
        val view = overlayView ?: return
        val lp = layoutParams ?: return
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    private fun promoteToForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        foregroundStarted = true
    }

    private fun updateNotification(locked: Boolean) {
        if (!foregroundStarted) return
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(locked))
        }
    }

    private fun buildNotification(locked: Boolean): Notification {
        val s = floatingLyricsStringsOf(AppModel.appLanguageFlow.value)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val closeIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AndroidFloatingLyricsService::class.java).apply { action = ACTION_STOP },
            flags,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(s.notifyTitle)
            .setContentText(if (locked) s.notifyTextLocked else s.notifyTextUnlocked)
            .setOngoing(true)
            .setOnlyAlertOnce(true)

        if (locked) {
            val unlockIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, AndroidFloatingLyricsService::class.java).apply { action = ACTION_UNLOCK },
                flags,
            )
            builder.addAction(
                Notification.Action.Builder(
                    null,
                    s.actionUnlock,
                    unlockIntent,
                ).build(),
            )
        }
        builder.addAction(
            Notification.Action.Builder(
                null,
                s.actionClose,
                closeIntent,
            ).build(),
        )
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val s = floatingLyricsStringsOf(AppModel.appLanguageFlow.value)
        val channel = NotificationChannel(
            CHANNEL_ID,
            s.notifyChannelName,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            enableLights(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "FloatingLyricsService"
        private const val CHANNEL_ID = "cp_floating_lyrics"
        private const val NOTIFICATION_ID = 41209

        const val ACTION_START = "cp.player.floatinglyrics.START"
        const val ACTION_STOP = "cp.player.floatinglyrics.STOP"
        const val ACTION_UNLOCK = "cp.player.floatinglyrics.UNLOCK"
        const val ACTION_RESET_POS = "cp.player.floatinglyrics.RESET_POS"
    }
}
