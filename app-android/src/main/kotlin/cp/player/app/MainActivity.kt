package cp.player.app

import android.app.Activity
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.media3.session.MediaSessionService
import cp.player.app.platform.canPostMessageNotifications
import cp.player.app.platform.dispatchAndroidShortcutKeyEvent
import cp.player.app.platform.handleMessageNotificationIntent
import cp.player.app.platform.notifyHardwareKeyboardChanged
import cp.player.app.platform.notifyLyricoEditResult
import cp.player.app.platform.notifyMediaReadPermissionGranted
import cp.player.app.platform.notifyPermissionStateChanged
import cp.player.app.platform.openAppPermissionSettings
import cp.player.app.platform.openNotificationSettings
import cp.player.app.platform.provideAppContext
import cp.player.app.platform.sendPlatformToast
import cp.player.app.platform.setAudioRecordPermissionRequester
import cp.player.app.platform.setLyricoActivityLauncher
import cp.player.app.platform.setMediaPermissionRequester
import cp.player.app.platform.setMediaScanPermissionWithResultRequester
import cp.player.app.platform.setNotificationPermissionRequester
import cp.player.app.platform.setNotificationPermissionWithResultRequester
import cp.player.app.platform.setPlatformBackDispatcher
import cp.player.app.platform.setStorageWritePermissionRequester
import cp.player.app.ui.util.PageScrollRegistry
import cp.player.core.playback.flick.FlickEngineManager

class MainActivity : ComponentActivity() {
    private var pendingAudioRecordCallback: ((Boolean) -> Unit)? = null
    private var pendingMediaReadCallback: ((Boolean) -> Unit)? = null
    private var pendingStorageWriteCallback: ((Boolean) -> Unit)? = null
    private var pendingNotificationCallback: ((Boolean) -> Unit)? = null
    private var pendingNotificationOpenSettingsIfBlocked: Boolean = false
    private var pendingLyricoTargetPath: String? = null
    private var pendingLyricoOriginalUri: String? = null

    private val lyricoEditLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val targetPath = pendingLyricoTargetPath
        val originalUri = pendingLyricoOriginalUri
        pendingLyricoTargetPath = null
        pendingLyricoOriginalUri = null
        val success = result.resultCode == Activity.RESULT_OK
        val returnedUri = result.data?.data?.toString() ?: originalUri
        notifyLyricoEditResult(
            success = success,
            targetPath = targetPath,
            returnedUri = returnedUri,
        )
    }
    private var rootComposeView: ComposeView? = null

    private val permissionPrefs by lazy {
        getSharedPreferences(PERMISSION_PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        instance = this

        provideAppContext(this)
        setPlatformBackDispatcher {
            if (isDestroyed || isFinishing) {
                false
            } else {
                try {
                    if (onBackPressedDispatcher.hasEnabledCallbacks()) {
                        onBackPressedDispatcher.onBackPressed()
                        true
                    } else {
                        false
                    }
                } catch (e: IllegalStateException) {
                    if (e.message?.contains("already been disposed", ignoreCase = true) == true) {
                        false
                    } else {
                        throw e
                    }
                }
            }
        }
        // 把媒体权限申请入口注册给 app 层（本地扫描前 / permissionDenied 时经此触发系统授权弹窗）
        setMediaPermissionRequester {
            runOnUiThread { requestMediaReadPermission() }
        }
        setMediaScanPermissionWithResultRequester { openSettingsIfBlocked, onResult ->
            runOnUiThread { requestMediaReadPermissionInternal(openSettingsIfBlocked, onResult) }
        }
        // 通知权限入口（私信、歌词投放、设置页等）
        setNotificationPermissionRequester {
            runOnUiThread { requestNotificationPermissionIfNeeded(openSettingsIfBlocked = false) }
        }
        setNotificationPermissionWithResultRequester { openSettingsIfBlocked, onResult ->
            runOnUiThread { requestNotificationPermissionIfNeeded(openSettingsIfBlocked = openSettingsIfBlocked, onResult = onResult) }
        }
        // 听歌识曲麦克风录音权限入口
        setAudioRecordPermissionRequester { openSettingsIfBlocked, onResult ->
            runOnUiThread { requestAudioRecordPermissionInternal(openSettingsIfBlocked, onResult) }
        }
        // Android 7–9 相册写入权限入口
        setStorageWritePermissionRequester { onResult ->
            runOnUiThread { requestStorageWritePermissionInternal(onResult) }
        }
        // Lyrico 外部编辑 Intent 启动器（接收 RESULT_OK 回调以刷新标签、歌词、封面）
        setLyricoActivityLauncher { intent, targetPath, originalUri ->
            try {
                pendingLyricoTargetPath = targetPath
                pendingLyricoOriginalUri = originalUri
                lyricoEditLauncher.launch(intent)
                true
            } catch (_: Exception) {
                pendingLyricoTargetPath = null
                pendingLyricoOriginalUri = null
                false
            }
        }
        val app = application as CPPlayerApplication
        app.ensureAppVersionInitialized()
        app.backend
        AppModel.markInitialized()
        // 让媒体会话服务随应用启动而创建，通知栏/锁屏/耳机控制才有宿主。
        // ⚠️ 这里必须用 startService 而不是 startForegroundService：
        // media3（1.4.1）的 MediaSessionService 只在「有播放任务」时才调 startForeground()
        // —— MediaNotificationManager.shouldShowNotification 对 idle / 空队列直接返回 false，
        // 空闲时既不 startForeground 也不 stopSelf。用 startForegroundService 在空闲时
        // 拉起它，5 秒契约超时必崩：ForegroundServiceDidNotStartInTimeException。
        // 真正的前台提升由 media3 在播放开始时自己完成（其内部 startForeground 会先
        // startForegroundService 再 startForeground，契约自洽），无需应用代劳。
        startService(Intent(this, PlaybackMediaSessionService::class.java))
        // ⚠️⚠️ 只 startService **不够** —— 这是「改了多次仍然没有 MediaSession」的最后一块。
        //
        // startService(无 action) 进 MediaSessionService.onStartCommand 后两个分支
        // （`isMediaAction` / `isCustomAction`）全不命中，直接 `return START_STICKY`、
        // **零副作用**（1.11.1 复核：分支里多了 super 调用与 isCustomAction 判断，
        // 但「无 action 的 intent」仍然全不命中）。会话虽然在 onCreate 里 addSession 了，
        // 但系统侧（MediaSessionManager 的活跃会话表、锁屏卡片、耳机按键路由）
        // 与服务的**连接**始终没有建立。
        //
        // bindService 是**唯一不引入控制通路**的补齐方式：走 onBind 拿到
        // MediaSessionServiceStub binder，系统据此看到会话；而我们**不创建 MediaController**
        // 去连那条 binder，所以播放仍由应用自己的 PlaybackController 单点驱动，
        // 不会出现「两个播放器抢同一个 ExoPlayer」。
        bindService(
            Intent(MediaSessionService.SERVICE_INTERFACE)
                .setComponent(ComponentName(this, PlaybackMediaSessionService::class.java)),
            mediaSessionConnection,
            Context.BIND_AUTO_CREATE,
        )
        // Android 13+ 媒体通知（含播放控制按钮）受 POST_NOTIFICATIONS 运行时权限约束：
        // 未授权时通知被系统静默拦截 —— 播放器明明在放，通知栏/锁屏却什么都没有。
        // 首次启动即申请；用户拒绝也只是收不到通知，不影响会话本身的锁屏/蓝牙控制。
        requestNotificationPermissionIfNeeded(openSettingsIfBlocked = false, showDeniedToast = false)

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { App() }
        }
        rootComposeView = composeView
        val rootView = ScrollAwareRootView(this).apply {
            addView(
                composeView,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        setContentView(
            rootView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        // 从私信通知点进来：把会话信息交给 app 层。
        // 此刻 `App()` 的处理器**还没注册**（组合尚未跑完），平台层会把这次点击缓存下来，
        // 等处理器注册时补投 —— 所以这里同步调用是安全的。
        handleMessageNotificationIntent(intent)
        FlickEngineManager.handleUsbDeviceAttachedIntent(this, intent)
    }

    /**
     * 应用已在后台时点击通知：Intent 会走这里（配合 `FLAG_ACTIVITY_CLEAR_TOP or SINGLE_TOP`，
     * 复用同一个 Activity 实例而不是再叠一个）。
     *
     * ⚠️ 必须 `setIntent(intent)`：不换掉的话，后续 `getIntent()` 拿到的还是旧的，
     * 旋转屏幕重建时会重新处理一遍已经处理过的 extras。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleMessageNotificationIntent(intent)
        FlickEngineManager.handleUsbDeviceAttachedIntent(this, intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        notifyHardwareKeyboardChanged()
    }

    override fun dispatchKeyEvent(event: AndroidKeyEvent): Boolean {
        if (super.dispatchKeyEvent(event)) return true
        if (event.action != AndroidKeyEvent.ACTION_DOWN) return false
        when (event.keyCode) {
            AndroidKeyEvent.KEYCODE_BACK,
            AndroidKeyEvent.KEYCODE_HOME,
            AndroidKeyEvent.KEYCODE_MENU,
            AndroidKeyEvent.KEYCODE_POWER,
            AndroidKeyEvent.KEYCODE_VOLUME_UP,
            AndroidKeyEvent.KEYCODE_VOLUME_DOWN,
            AndroidKeyEvent.KEYCODE_VOLUME_MUTE,
            AndroidKeyEvent.KEYCODE_HEADSETHOOK,
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY,
            AndroidKeyEvent.KEYCODE_MEDIA_PAUSE,
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
            AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS,
            AndroidKeyEvent.KEYCODE_MEDIA_STOP,
            -> return false
        }
        val hasModifier = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
        if (!hasModifier && event.keyCode != AndroidKeyEvent.KEYCODE_ESCAPE) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            if (imm?.isAcceptingText == true) return false
        }
        return dispatchAndroidShortcutKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (super.dispatchGenericMotionEvent(event)) return true
        if (event.actionMasked == MotionEvent.ACTION_SCROLL &&
            !event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
        ) {
            val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (vScroll != 0f) {
                val deltaPx = -vScroll * verticalScrollFactorPx()
                if (PageScrollRegistry.dispatchScrollDelta(deltaPx, event.x, event.y)) {
                    return true
                }
            }
        }
        return false
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (super.dispatchTouchEvent(event)) return true
        if (Build.VERSION.SDK_INT >= 34 &&
            event.classification == MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE &&
            event.actionMasked == MotionEvent.ACTION_MOVE
        ) {
            val gestureScrollY = event.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE)
            if (gestureScrollY != 0f &&
                PageScrollRegistry.dispatchScrollDelta(gestureScrollY, event.x, event.y)
            ) {
                return true
            }
        }
        return false
    }

    private fun verticalScrollFactorPx(): Float {
        val vc = ViewConfiguration.get(this)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vc.scaledVerticalScrollFactor
        } else {
            64f * resources.displayMetrics.density
        }
    }

    /**
     * 包裹根 [ComposeView] 的容器，解决平板全屏模式下系统无法感知可滚动区域及初始失焦问题：
     * 1. Compose 默认的 `AndroidComposeView.canScrollVertically` 依赖最后一次触控坐标，
     *    在首次点击前或指针位于非滚动区域（如侧边栏/顶栏）时始终返回 `false`；
     *    这里结合 [PageScrollRegistry.canScrollVertically] 向系统报告真实的页面可滚动性。
     * 2. 启动或切回全屏焦点时，仅在当前视图树没有任何焦点时请求根容器聚焦，
     *    保证外接键盘/滚轮/触控板事件能稳定路由到窗口（且不抢夺输入框焦点）。
     */
    private class ScrollAwareRootView(context: Context) : FrameLayout(context) {
        init {
            isFocusable = true
            isFocusableInTouchMode = true
            // 必须先让根容器自己接焦点（BEFORE_DESCENDANTS）：AFTER_DESCENDANTS 会在调用
            // requestFocus() 时先把焦点下发给 ComposeView 的首个可聚焦节点（如搜索栏），
            // 从而在恢复窗口焦点时意外触发 M3 SearchBar 全屏展开与软键盘弹出；
            // 用户主动点击输入框时子视图仍可正常请求并持有焦点。
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            requestRootFocusIfNeeded()
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) {
                requestRootFocusIfNeeded()
            }
        }

        override fun canScrollVertically(direction: Int): Boolean =
            super.canScrollVertically(direction) || PageScrollRegistry.canScrollVertically(direction)

        private fun requestRootFocusIfNeeded() {
            if (!hasFocus()) {
                requestFocus()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        notifyPermissionStateChanged()
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            setPlatformBackDispatcher(null)
            setMediaPermissionRequester(null)
            setMediaScanPermissionWithResultRequester(null)
            setNotificationPermissionRequester(null)
            setNotificationPermissionWithResultRequester(null)
            setAudioRecordPermissionRequester(null)
            setStorageWritePermissionRequester(null)
            setLyricoActivityLauncher(null)
        }
        pendingAudioRecordCallback = null
        pendingMediaReadCallback = null
        pendingStorageWriteCallback = null
        pendingNotificationCallback = null
        pendingLyricoTargetPath = null
        pendingLyricoOriginalUri = null
        // 解绑媒体会话服务。服务本身由 startService 的 START_STICKY 语义与
        // 「正在播放」的前台资格保活，会话不随 Activity 销毁而消失。
        runCatching { unbindService(mediaSessionConnection) }
        // 在 ComponentActivity.onDestroy() 释放根 NavigationEventDispatcher 之前先行销毁 Compose 组合，
        // 避免子组合中的 BackHandler / NavDisplay / NavigationEventDispatcher 在父级已 dispose 后再触发异常
        // （Sentry CPPLAYER-KMP-H / CPPLAYER-KMP-P）。
        rootComposeView?.disposeComposition()
        rootComposeView = null
        // The foreground media service owns the background session and is not stopped
        // here, so rotating or backgrounding the Activity does not interrupt playback.
        super.onDestroy()
    }

    /**
     * 只为「让服务被系统绑定」而存在，**不**持有任何控制器。
     *
     * 刻意不在这里建 `MediaController` 去连服务的 binder：本应用的播放由
     * `AppModel.playback`（单例 PlaybackController）驱动，再引入一条控制器
     * 就会出现两个播放器抢同一个 ExoPlayer。见 onCreate 里的长注释。
     */
    private val mediaSessionConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            // 无需持有 binder：会话已在 PlaybackMediaSessionService.onCreate 里
            // addSession，绑定本身即完成「系统可见」。
        }

        override fun onServiceDisconnected(name: ComponentName?) = Unit
    }

    private fun markPermissionAsked(permission: String) {
        permissionPrefs.edit().putBoolean(permission, true).apply()
    }

    private fun isPermanentlyDenied(permission: String): Boolean =
        checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED &&
            permissionPrefs.getBoolean(permission, false) &&
            !shouldShowRequestPermissionRationale(permission)

    /** 申请通知权限（媒体通知、私信通知、歌词投放通知共用）。 */
    private fun requestNotificationPermissionIfNeeded(
        openSettingsIfBlocked: Boolean = false,
        showDeniedToast: Boolean = true,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (canPostMessageNotifications()) {
            onResult?.invoke(true)
            return
        }
        if (Build.VERSION.SDK_INT < 33) {
            if (openSettingsIfBlocked) {
                sendPlatformToast("请在系统设置中开启通知权限")
                openNotificationSettings()
            }
            onResult?.invoke(false)
            return
        }
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            // 运行时权限已授予，但系统总开关被用户手动关闭
            if (openSettingsIfBlocked) {
                sendPlatformToast("请在系统设置中开启通知权限")
                openNotificationSettings()
            }
            onResult?.invoke(false)
            return
        }
        if (isPermanentlyDenied(permission)) {
            if (openSettingsIfBlocked) {
                sendPlatformToast("通知权限已被关闭，请在系统设置中开启")
                openNotificationSettings()
            } else if (showDeniedToast) {
                sendPlatformToast("通知权限未开启，请前往系统设置授权")
            }
            onResult?.invoke(false)
            return
        }
        pendingNotificationCallback = onResult
        pendingNotificationOpenSettingsIfBlocked = openSettingsIfBlocked
        markPermissionAsked(permission)
        requestPermissions(arrayOf(permission), REQ_NOTIFICATIONS)
    }

    /** 申请听歌识曲麦克风录音权限。 */
    private fun requestAudioRecordPermissionInternal(
        openSettingsIfBlocked: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        val permission = Manifest.permission.RECORD_AUDIO
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            onResult(true)
            return
        }
        if (isPermanentlyDenied(permission)) {
            if (openSettingsIfBlocked) {
                sendPlatformToast("麦克风权限已被拒绝，请在系统设置中开启")
                openAppPermissionSettings()
            }
            onResult(false)
            return
        }
        pendingAudioRecordCallback = onResult
        markPermissionAsked(permission)
        requestPermissions(arrayOf(permission), REQ_RECORD_AUDIO)
    }

    /** 申请本地媒体读取权限。 */
    private fun requestMediaReadPermissionInternal(
        openSettingsIfBlocked: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (hasMediaReadPermission()) {
            onResult?.invoke(true)
            return
        }
        val primary = primaryMediaReadPermission()
        if (isPermanentlyDenied(primary)) {
            if (openSettingsIfBlocked) {
                sendPlatformToast("媒体读取权限已被拒绝，请在系统设置中授权")
                openAppPermissionSettings()
            } else {
                sendPlatformToast("媒体读取权限未开启，请前往系统设置授权")
            }
            onResult?.invoke(false)
            return
        }
        val missing = requiredMediaReadPermissions()
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            .toTypedArray()
        if (missing.isEmpty()) {
            onResult?.invoke(true)
            return
        }
        pendingMediaReadCallback = onResult
        missing.forEach(::markPermissionAsked)
        requestPermissions(missing, REQ_MEDIA_READ)
    }

    /** 申请 Android 7–9 公共相册写入权限。 */
    private fun requestStorageWritePermissionInternal(onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            onResult(true)
            return
        }
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            onResult(true)
            return
        }
        if (isPermanentlyDenied(permission)) {
            sendPlatformToast("存储权限已被拒绝，请在系统设置中授权")
            openAppPermissionSettings()
            onResult(false)
            return
        }
        pendingStorageWriteCallback = onResult
        markPermissionAsked(permission)
        requestPermissions(arrayOf(permission), REQ_STORAGE_WRITE)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        notifyPermissionStateChanged()
        when (requestCode) {
            REQ_MEDIA_READ -> {
                val granted = hasMediaReadPermission()
                val cb = pendingMediaReadCallback
                pendingMediaReadCallback = null
                if (granted) {
                    // 授权完成 → 通知 app 层（可据此自动重试扫描）
                    notifyMediaReadPermissionGranted()
                }
                cb?.invoke(granted)
            }
            REQ_NOTIFICATIONS -> {
                val granted = canPostMessageNotifications()
                val cb = pendingNotificationCallback
                val openSettings = pendingNotificationOpenSettingsIfBlocked
                pendingNotificationCallback = null
                pendingNotificationOpenSettingsIfBlocked = false
                if (!granted && openSettings && Build.VERSION.SDK_INT >= 33 &&
                    isPermanentlyDenied(Manifest.permission.POST_NOTIFICATIONS)
                ) {
                    sendPlatformToast("请在系统设置中开启通知权限")
                    openNotificationSettings()
                }
                cb?.invoke(granted)
            }
            REQ_RECORD_AUDIO -> {
                val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                val cb = pendingAudioRecordCallback
                pendingAudioRecordCallback = null
                cb?.invoke(granted)
            }
            REQ_STORAGE_WRITE -> {
                val granted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                    checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
                val cb = pendingStorageWriteCallback
                pendingStorageWriteCallback = null
                cb?.invoke(granted)
            }
        }
    }

    companion object {
        private const val PERMISSION_PREFS_NAME = "cp_permissions"
        private const val REQ_MEDIA_READ = 1001
        private const val REQ_NOTIFICATIONS = 1002
        private const val REQ_RECORD_AUDIO = 1003
        private const val REQ_STORAGE_WRITE = 1004

        @Volatile
        private var instance: MainActivity? = null

        /** 本地音频扫描所必需的核心权限（API 33+ 为 READ_MEDIA_AUDIO，低版本为 READ_EXTERNAL_STORAGE）。 */
        fun primaryMediaReadPermission(): String =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE

        /** 当前平台申请媒体读取时请求的权限列表（API 33+ 同时请求 AUDIO+VIDEO）。 */
        fun requiredMediaReadPermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= 33) arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
            ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

        /**
         * 是否已持有本地音频扫描所需的权限。
         * 与 `AndroidLocalMediaSource.hasMediaReadPermission()` 保持一致：
         * API 33+ 只要求 `READ_MEDIA_AUDIO`，避免用户仅授权音频、拒绝视频时无法触发自动重试。
         */
        fun hasMediaReadPermission(): Boolean {
            val activity = instance ?: return false
            return activity.checkSelfPermission(primaryMediaReadPermission()) ==
                PackageManager.PERMISSION_GRANTED
        }

        /**
         * 供 UI 调用的最小权限请求入口：
         * 本地媒体扫描前或报 permissionDenied 时调用此方法引导授权。
         */
        fun requestMediaReadPermission() {
            instance?.requestMediaReadPermissionInternal(openSettingsIfBlocked = false)
        }
    }
}
