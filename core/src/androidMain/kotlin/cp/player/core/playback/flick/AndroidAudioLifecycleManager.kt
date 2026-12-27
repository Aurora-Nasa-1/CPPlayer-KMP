package cp.player.core.playback.flick

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import cp.player.core.monitor.AppLog
import cp.player.core.playback.AndroidAudioFocusController
import cp.player.core.playback.AndroidAudioOutputMonitor
import cp.player.core.playback.ClaimedUsbDeviceSnapshot
import cp.player.core.playback.UsbEventGuard
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import cp.player.engine.RustEngine

/**
 * Android 平台发烧音频生命周期与硬件外设管理器。
 *
 * 负责两大核心系统级交互（USB 断开/3 秒重连监听已上移至 [DynamicAndroidPlatformPlayer]，
 * 确保标准 Media3 与 FlickEngine 在任意输出模式下表现一致）：
 * 1. **音频焦点（Audio Focus）**：来电、语音、其它媒体抢占焦点时暂停并释放 USB 独占，焦点恢复后按需续播；
 * 2. **按需 USB DAC 独占接管与彻底释放**：仅在用户开启 USB 独占且处于实际播放期间打开并注册
 *    `UsbDeviceConnection`，在暂停/停止/切回 AAudio/退出/拔线瞬间先停底层会话再关闭 fd，
 *    避免「退出软件后其它应用无声」、「自触发 ALSA 卸载引发死循环」或「关闭正在使用的 fd 崩溃」。
 */
class AndroidAudioLifecycleManager(
    private val context: Context,
    storage: SettingsStorage = defaultSettingsStorage(),
    isActivelyPlaying: () -> Boolean = { false },
    private val onAudioFocusLossPause: (permanent: Boolean) -> Unit,
    private val onResumeRequested: () -> Unit,
    private val onDuckGainChanged: (Float) -> Unit = {},
    private val onUsbPermissionGranted: () -> Unit = {},
    private val onUsbPermissionDenied: () -> Unit = {},
) {

    companion object {
        private const val TAG = "AndroidAudioLifecycle"
        internal const val ACTION_USB_PERMISSION = "cp.player.core.USB_PERMISSION"
        private const val USB_PERMISSION_TIMEOUT_MS = 20_000L
        private const val USB_OPEN_RETRY_DELAY_MS = 120L
        private const val USB_SESSION_STOP_TIMEOUT_MS = 2_000
        private const val USB_SUBCLASS_AUDIO_STREAMING = 2

        /**
         * 判断 USB 设备是否为**可播放音频输出设备**（USB DAC / 小尾巴 / USB 耳机）。
         *
         * 过滤纯录音设备（如 USB 麦克风 / 摄像头内置麦）：当设备声明了 AudioStreaming 接口及端点时，
         * 至少包含一个 `USB_DIR_OUT` 端点才视为输出声卡；若部分固件未暴露流端点则回退到音频类判定。
         */
        fun isUsbAudioDevice(device: UsbDevice): Boolean {
            var hasAudioClass = device.deviceClass == UsbConstants.USB_CLASS_AUDIO
            var hasAnyAudioStreamingEndpoint = false
            var hasAudioOutEndpoint = false

            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass != UsbConstants.USB_CLASS_AUDIO) continue
                hasAudioClass = true
                val isStreaming = intf.interfaceSubclass == USB_SUBCLASS_AUDIO_STREAMING
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (isStreaming) {
                        hasAnyAudioStreamingEndpoint = true
                    }
                    if (ep.direction == UsbConstants.USB_DIR_OUT) {
                        hasAudioOutEndpoint = true
                    }
                }
            }
            if (!hasAudioClass) return false
            if (hasAudioOutEndpoint) return true
            return !hasAnyAudioStreamingEndpoint
        }

        internal fun extractUsbDevice(intent: Intent?): UsbDevice? {
            if (intent == null) return null
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
        }

        internal fun createUsbPermissionIntent(context: Context, device: UsbDevice): PendingIntent {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(
                context,
                device.deviceId,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                flags,
            )
        }
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val bitPerfectMixer = AndroidBitPerfectMixer(audioManager)
    private val eventGuard = UsbEventGuard()

    private val focusController = AndroidAudioFocusController(
        context = context,
        storage = storage,
        mainHandler = Handler(Looper.getMainLooper()),
        isActivelyPlaying = isActivelyPlaying,
        onPauseByFocus = onAudioFocusLossPause,
        onResumeByFocus = onResumeRequested,
        onDuckGainChanged = onDuckGainChanged,
    )

    val currentDuckGain: Float
        get() = focusController.currentDuckGain

    private var isReceiverRegistered = false
    @Volatile
    private var registeredDeviceName: String? = null
    @Volatile
    private var usbConnection: UsbDeviceConnection? = null
    private var pendingUsbDevice: String? = null
    private var pendingUsbRequestAtMs: Long = 0L
    private val permissionRequestedDevices = mutableSetOf<String>()

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != ACTION_USB_PERMISSION) return
            val extraDevice = extractUsbDevice(intent)
            val shouldNotifyGranted: Boolean
            val shouldNotifyDenied: Boolean
            var resolvedProductName: String? = null
            synchronized(this@AndroidAudioLifecycleManager) {
                if (!isReceiverRegistered) return
                val um = usbManager
                // 部分 OEM ROM 在 mutable PendingIntent 回传时可能丢失 EXTRA_DEVICE，按 pendingUsbDevice 或已连接音频设备兜底匹配。
                val device = extraDevice ?: pendingUsbDevice?.let { name ->
                    um?.deviceList?.get(name)
                } ?: um?.deviceList?.values?.firstOrNull { isUsbAudioDevice(it) && um.hasPermission(it) }

                if (device == null) {
                    val hadPending = pendingUsbDevice != null
                    pendingUsbDevice = null
                    pendingUsbRequestAtMs = 0L
                    shouldNotifyGranted = false
                    shouldNotifyDenied = hadPending
                } else {
                    resolvedProductName = device.productName
                    if (pendingUsbDevice == device.deviceName) {
                        pendingUsbDevice = null
                        pendingUsbRequestAtMs = 0L
                    }
                    val extraGranted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val realPerm = um?.hasPermission(device) == true
                    val granted = realPerm && (extraGranted || extraDevice == null)
                    if (granted) {
                        permissionRequestedDevices.remove(device.deviceName)
                    }
                    shouldNotifyGranted = granted && isUsbAudioDevice(device)
                    shouldNotifyDenied = !shouldNotifyGranted
                }
            }
            if (shouldNotifyGranted) {
                AppLog.usb(AppLog.Level.INFO, TAG, "USB permission GRANTED for '${resolvedProductName ?: "USB DAC"}'")
                onUsbPermissionGranted()
            } else if (shouldNotifyDenied) {
                Log.w(TAG, "USB audio permission denied by user for $resolvedProductName; falling back to AAudio.")
                AppLog.usb(AppLog.Level.WARN, TAG, "USB permission DENIED for '${resolvedProductName ?: "unknown"}'; fallback to AAudio")
                onUsbPermissionDenied()
            }
        }
    }

    /** 请求音频焦点（遵循用户自定义的焦点策略）。 */
    fun requestAudioFocus(): Boolean = focusController.requestAudioFocus()

    /** 放弃音频焦点（即使处于瞬时失焦态，也要清掉自动恢复标记并归还 AudioFocusRequest）。 */
    fun abandonAudioFocus() {
        focusController.onUserPauseOrStop()
    }

    /** 设置页修改音频焦点策略后实时生效。 */
    fun reloadAudioFocusConfig() {
        focusController.reloadConfig()
    }

    /** 注册 USB 权限回调（不在初始化时自动抢占 USB 声卡）。 */
    @Synchronized
    fun startListening() {
        if (isReceiverRegistered) return
        // 使用 RECEIVER_EXPORTED 确保系统 UsbUserPermissionManager（uid=1000）经 PendingIntent 回传的授权结果不被各 OEM ROM 拦截；
        // 回调内仍以 usbManager.hasPermission(device) 为真实判据。
        ContextCompat.registerReceiver(
            context, usbPermissionReceiver, IntentFilter(ACTION_USB_PERMISSION),
            ContextCompat.RECEIVER_EXPORTED,
        )
        isReceiverRegistered = true
        Log.i(TAG, "Audio lifecycle listener registered (USB idle until exclusive playback)")
        AppLog.usb(AppLog.Level.INFO, TAG, "USB permission receiver registered (idle until exclusive playback)")
    }

    /** 停止监听并彻底释放音频焦点、系统 Bit-Perfect 偏好与 USB 独占句柄。 */
    @Synchronized
    fun stopListening() {
        focusController.release()
        bitPerfectMixer.clear()
        releaseUsbDevice(shutdownEngine = false)
        eventGuard.reset()
        if (isReceiverRegistered) {
            try {
                context.unregisterReceiver(usbPermissionReceiver)
            } catch (_: Throwable) {
            }
            isReceiverRegistered = false
            pendingUsbDevice = null
            pendingUsbRequestAtMs = 0L
            permissionRequestedDevices.clear()
            Log.i(TAG, "Audio lifecycle listener unregistered")
            AppLog.usb(AppLog.Level.INFO, TAG, "USB permission receiver unregistered")
        }
    }

    fun hasUsbExclusiveActive(): Boolean = usbConnection != null

    fun currentRegisteredDeviceName(): String? = registeredDeviceName

    /** 检查指定（或当前已注册的）USB 设备是否仍在 USB 总线上物理连接。 */
    fun isUsbDevicePhysicallyPresent(deviceName: String? = registeredDeviceName): Boolean {
        val target = deviceName ?: return false
        val um = usbManager ?: return false
        return runCatching { um.deviceList.containsKey(target) }.getOrDefault(false)
    }

    /** 判断 `AudioDeviceCallback.onAudioDevicesRemoved(USB)` 是否由本应用剥离 `snd-usb-audio` 引起。 */
    fun isSelfInducedUsbRemoval(): Boolean =
        eventGuard.shouldIgnoreAudioDeviceRemoved(::isUsbDevicePhysicallyPresent)

    /** 判断 `ACTION_AUDIO_BECOMING_NOISY` 是否由本应用接管 USB 声卡剥离 ALSA 引起。 */
    fun isSelfInducedBecomingNoisy(usbDirectActive: Boolean): Boolean =
        eventGuard.shouldIgnoreBecomingNoisy(usbDirectActive, ::isUsbDevicePhysicallyPresent)

    /** 判断 `AudioDeviceCallback.onAudioDevicesAdded(USB)` 是否只是刚释放独占后内核重新绑定 `snd-usb-audio`。 */
    fun isRecentSelfRelease(): Boolean = eventGuard.isRecentSelfRelease()

    fun hasConnectedUsbAudioDevice(): Boolean {
        val um = usbManager ?: return false
        return runCatching { um.deviceList.values.any(::isUsbAudioDevice) }.getOrDefault(false)
    }

    fun hasPermissionForConnectedUsbAudioDevice(): Boolean {
        val um = usbManager ?: return false
        return runCatching { um.deviceList.values.any { isUsbAudioDevice(it) && um.hasPermission(it) } }.getOrDefault(false)
    }

    @Synchronized
    fun requestPermissionForConnectedUsbAudioDevice(forcePrompt: Boolean = false): Boolean {
        val um = usbManager ?: return false
        if (!isReceiverRegistered) return false
        val devices = um.deviceList.values.filter(::isUsbAudioDevice).sortedBy { it.deviceName }
        if (devices.isEmpty()) return false
        if (devices.any { um.hasPermission(it) }) return true
        expireStalePendingPermissionRequestLocked()
        val candidate = devices.firstOrNull {
            !um.hasPermission(it) && (forcePrompt || it.deviceName !in permissionRequestedDevices)
        } ?: return false
        requestUsbPermission(candidate, forcePrompt = forcePrompt)
        return false
    }

    /**
     * 处理从系统 `USB_DEVICE_ATTACHED` 选择器启动 MainActivity 传入的 USB 音频设备。
     * 部分 ROM 的 Chooser 只拉起 Activity 而不会向 `permissions_manager` 写入 USB Host 权限，
     * 这里立即主动核验并在未授权时强制弹一次系统授权框。
     *
     * @return 是否已持有该设备的 USB Host 权限。
     */
    @Synchronized
    fun onUsbDeviceAttachedFromIntent(device: UsbDevice): Boolean {
        val um = usbManager ?: return false
        if (!isUsbAudioDevice(device)) return false
        if (um.hasPermission(device)) {
            permissionRequestedDevices.remove(device.deviceName)
            if (pendingUsbDevice == device.deviceName) {
                pendingUsbDevice = null
                pendingUsbRequestAtMs = 0L
            }
            return true
        }
        if (!isReceiverRegistered) return false
        permissionRequestedDevices.remove(device.deviceName)
        requestUsbPermission(device, forcePrompt = true)
        return false
    }

    fun isBitPerfectMixerApplied(): Boolean = bitPerfectMixer.isApplied()

    fun applySystemBitPerfectFallback(
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
        preferredDeviceId: String? = null,
    ): Boolean = bitPerfectMixer.applyIfSupported(sampleRate, bitDepth, channels, preferredDeviceId)

    fun clearSystemBitPerfectFallback() {
        bitPerfectMixer.clear()
    }

    @Synchronized
    fun resetPermissionAttempts() {
        pendingUsbDevice = null
        pendingUsbRequestAtMs = 0L
        permissionRequestedDevices.clear()
    }

    /**
     * USB 音频设备拔出/释放时的清理。
     *
     * ⚠️ 内部可能同步等待 native 会话停止（最长 2s），**不要在主线程调用**；
     * 宿主应在 `RustEngine.engineDispatcher` 上调度。
     */
    @Synchronized
    fun onUsbAudioDetached(deviceName: String?, shutdownEngine: Boolean = false) {
        if (deviceName != null) {
            permissionRequestedDevices.remove(deviceName)
            if (pendingUsbDevice == deviceName) {
                pendingUsbDevice = null
                pendingUsbRequestAtMs = 0L
            }
        } else {
            permissionRequestedDevices.clear()
            pendingUsbDevice = null
            pendingUsbRequestAtMs = 0L
        }
        if (deviceName == null || deviceName == registeredDeviceName) {
            bitPerfectMixer.clear()
            releaseUsbDevice(shutdownEngine = shutdownEngine)
        } else if (!hasConnectedUsbAudioDevice()) {
            bitPerfectMixer.clear()
        }
    }

    /**
     * 仅在开启 USB 独占且即将播放时接管 USB DAC。
     * 无设备、未授权（异步弹窗授权）或打开失败时返回 false，由上层尝试 API 34+ Bit-Perfect Mixer 或回退 AAudio。
     */
    private fun matchesPreferredUsbKey(device: UsbDevice, preferredKey: String?): Boolean {
        val pref = preferredKey?.trim()?.lowercase().orEmpty()
        if (pref.isEmpty()) return false
        if (device.deviceName.lowercase() == pref) return true
        val product = device.productName?.trim()?.lowercase().orEmpty()
        if (product.isNotEmpty() && (pref == product || pref == "usb:$product")) return true
        val vidPid = "${device.vendorId}:${device.productId}".lowercase()
        return pref.contains(vidPid)
    }

    @Synchronized
    fun acquireUsbDeviceForPlayback(
        sampleRate: Int = 44_100,
        bitDepth: Int = 24,
        channels: Int = 2,
        isDop: Boolean = false,
        isNativeDsd: Boolean = false,
        allowPermissionPrompt: Boolean = true,
        forcePermissionPrompt: Boolean = false,
        preferredUsbKey: String? = null,
    ): Boolean {
        val um = usbManager ?: return false
        if (!isReceiverRegistered) return false
        val devices = um.deviceList.values.filter(::isUsbAudioDevice).sortedBy { it.deviceName }
        if (devices.isEmpty()) {
            AppLog.usb(AppLog.Level.DEBUG, TAG, "acquireUsbDevice: no USB audio output devices attached")
            releaseUsbDevice(shutdownEngine = false)
            return false
        }

        // 先清掉系统 HAL Bit-Perfect 偏好，避免 audioserver 与 libusb 同时抢占设备接口。
        bitPerfectMixer.clear()

        val orderedDevices = if (!preferredUsbKey.isNullOrBlank()) {
            devices.sortedByDescending { matchesPreferredUsbKey(it, preferredUsbKey) }
        } else {
            devices
        }

        val currentConn = usbConnection
        val currentName = registeredDeviceName
        if (currentConn != null && currentName != null) {
            val preferredStillPresent = orderedDevices.firstOrNull { matchesPreferredUsbKey(it, preferredUsbKey) }
            val currentStillPresent = devices.any { it.deviceName == currentName }
            val switchingToPreferred = preferredStillPresent != null && preferredStillPresent.deviceName != currentName
            if (currentStillPresent && !switchingToPreferred) {
                RustEngine.setDirectUsbEnabled(true)
                RustEngine.setDirectUsbLockEnabled(false)
                // 校验返回值：若底层 DIRECT_USB_STATE 曾被清空，不能假装复用成功返回 true。
                if (RustEngine.setDirectUsbPlaybackFormat(sampleRate, bitDepth, channels, isDop, isNativeDsd)) {
                    AppLog.usb(
                        AppLog.Level.INFO,
                        TAG,
                        "Reusing active USB connection '$currentName' (${sampleRate}Hz/${bitDepth}bit/${channels}ch)",
                    )
                    return true
                }
                Log.w(TAG, "Existing USB connection lost Rust registration ($currentName); re-registering")
                AppLog.usb(AppLog.Level.WARN, TAG, "Existing USB connection lost Rust registration ($currentName); re-registering")
            }
            // 已记录设备掉线、切换首选 DAC 或底层注册态丢失，先停掉旧会话再清理句柄后重新注册。
            releaseUsbDevice(shutdownEngine = false)
        }

        val grantedDevice = orderedDevices.firstOrNull { um.hasPermission(it) }
        if (grantedDevice != null) {
            return tryRegisterUsbDevice(
                device = grantedDevice,
                sampleRate = sampleRate,
                bitDepth = bitDepth,
                channels = channels,
                isDop = isDop,
                isNativeDsd = isNativeDsd,
            )
        }

        AppLog.usb(
            AppLog.Level.INFO,
            TAG,
            "acquireUsbDevice: ${orderedDevices.size} USB DAC(s) detected without permission",
            "allowPrompt=$allowPermissionPrompt, forcePrompt=$forcePermissionPrompt, devices=${orderedDevices.joinToString { "${it.productName}(${it.deviceName})" }}",
        )
        if (allowPermissionPrompt) {
            expireStalePendingPermissionRequestLocked()
            val canPromptExisting = forcePermissionPrompt && pendingUsbDevice == null
            orderedDevices.firstOrNull {
                !um.hasPermission(it) && (canPromptExisting || it.deviceName !in permissionRequestedDevices)
            }?.let { requestUsbPermission(it, forcePrompt = canPromptExisting) }
        }
        return false
    }

    /**
     * Android 14–17（含 SDK 37.1）在用户按返回键/点弹窗外取消 USB 权限框时，部分 ROM 不会回传广播。
     * 超时后清理 `pendingUsbDevice` 与该设备的防重标记，防止后续再也无法发起授权请求。
     */
    private fun expireStalePendingPermissionRequestLocked() {
        val pending = pendingUsbDevice ?: return
        val elapsed = SystemClock.elapsedRealtime() - pendingUsbRequestAtMs
        if (elapsed > USB_PERMISSION_TIMEOUT_MS) {
            Log.d(TAG, "Clearing stale pending USB permission request for $pending after ${elapsed}ms")
            AppLog.usb(AppLog.Level.WARN, TAG, "USB permission request timed out for $pending (${elapsed}ms); cleared pending state")
            pendingUsbDevice = null
            pendingUsbRequestAtMs = 0L
            permissionRequestedDevices.remove(pending)
        }
    }

    /**
     * 彻底释放 USB DAC：严格保证「先停 Rust 播放与 UAC2 会话（必要时 shutdownEngine）→ 再关闭 fd」。
     *
     * 严禁在 Rust 等时传输线程仍在访问 `fd` 时调用 `usbConnection.close()`，否则会触发 `EBADF`/原生崩溃。
     */
    @Synchronized
    fun releaseUsbDevice(shutdownEngine: Boolean = false) {
        val hadConnection = usbConnection != null
        val prevDeviceName = registeredDeviceName
        if (hadConnection || prevDeviceName != null || shutdownEngine) {
            AppLog.usb(
                AppLog.Level.INFO,
                TAG,
                "releaseUsbDevice(shutdownEngine=$shutdownEngine, hadConn=$hadConnection, dev=${prevDeviceName ?: "none"})",
            )
        }
        try {
            RustEngine.setDirectUsbLockEnabled(false)
            RustEngine.setDirectUsbEnabled(false)
            if (hadConnection || RustEngine.isRustDirectUsbSessionActive()) {
                // 先停止播放循环，使 UAC2 传输线程立刻退出，不必干等超时。
                RustEngine.stop()
            }
            RustEngine.clearDirectUsbPlayback()
            var stopped = true
            if (hadConnection || RustEngine.isRustDirectUsbSessionActive()) {
                stopped = RustEngine.waitDirectUsbSessionStopped(USB_SESSION_STOP_TIMEOUT_MS)
                if (!stopped) {
                    Log.w(TAG, "Timed out waiting for Rust direct USB session to stop; shutting down engine before closing fd")
                    AppLog.usb(AppLog.Level.WARN, TAG, "Timed out waiting for UAC2 session stop (${USB_SESSION_STOP_TIMEOUT_MS}ms); forcing shutdownEngine")
                }
            }
            if (shutdownEngine || !stopped) {
                RustEngine.shutdownEngine()
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error during USB release", e)
            AppLog.usb(AppLog.Level.ERROR, TAG, "Error during releaseUsbDevice", throwable = e)
            if (shutdownEngine) {
                runCatching { RustEngine.shutdownEngine() }
            }
        } finally {
            runCatching { usbConnection?.close() }
            usbConnection = null
            registeredDeviceName = null
            eventGuard.onReleased(prevDeviceName)
            AndroidAudioOutputMonitor.current()?.setActiveExclusiveUsbDevice(null)
        }
    }

    /**
     * 底层 Rust 已确认回退到 AAudio 时，仅释放 Java 侧 UsbDeviceConnection 与直通注册态，
     * **不**停止或重启正在运行的 AAudio 引擎，避免「假独占真静音」。
     */
    @Synchronized
    fun releaseUsbRegistrationIfFallback() {
        if (RustEngine.isRustDirectUsbSessionActive()) return
        if (usbConnection == null && registeredDeviceName == null) return
        val prevDeviceName = registeredDeviceName
        Log.w(TAG, "Rust fell back from direct USB to AAudio; releasing UsbDeviceConnection ($prevDeviceName)")
        AppLog.usb(AppLog.Level.WARN, TAG, "Rust fell back from direct USB to AAudio; releasing fd ($prevDeviceName)")
        try {
            RustEngine.setDirectUsbLockEnabled(false)
            RustEngine.clearDirectUsbPlayback()
            RustEngine.setDirectUsbEnabled(false)
            RustEngine.waitDirectUsbSessionStopped(600)
        } catch (e: Throwable) {
            Log.w(TAG, "Error clearing fallback USB registration", e)
        } finally {
            runCatching { usbConnection?.close() }
            usbConnection = null
            registeredDeviceName = null
            eventGuard.onReleased(prevDeviceName)
            AndroidAudioOutputMonitor.current()?.setActiveExclusiveUsbDevice(null)
        }
    }

    private fun requestUsbPermission(device: UsbDevice, forcePrompt: Boolean = false) {
        if (!isUsbAudioDevice(device)) return
        if (!forcePrompt && pendingUsbDevice != null) return
        val permissionIntent = createUsbPermissionIntent(context, device)
        pendingUsbDevice = device.deviceName
        pendingUsbRequestAtMs = SystemClock.elapsedRealtime()
        permissionRequestedDevices.add(device.deviceName)
        runCatching { usbManager?.requestPermission(device, permissionIntent) }
            .onSuccess {
                AppLog.usb(AppLog.Level.INFO, TAG, "Requested USB permission for '${device.productName ?: device.deviceName}' (force=$forcePrompt)")
            }
            .onFailure {
                pendingUsbDevice = null
                pendingUsbRequestAtMs = 0L
                permissionRequestedDevices.remove(device.deviceName)
                Log.w(TAG, "Unable to request USB audio permission", it)
                AppLog.usb(AppLog.Level.ERROR, TAG, "Failed to request USB permission for '${device.deviceName}'", throwable = it)
            }
    }

    /** 尝试将已授权的 USB DAC 注册到底层 Rust 驱动。 */
    @Synchronized
    private fun tryRegisterUsbDevice(
        device: UsbDevice,
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
        isDop: Boolean,
        isNativeDsd: Boolean,
    ): Boolean {
        val um = usbManager ?: return false
        if (!isReceiverRegistered || !isUsbAudioDevice(device) || !um.hasPermission(device)) return false
        if (usbConnection != null) return registeredDeviceName == device.deviceName

        var conn = um.openDevice(device)
        if (conn == null) {
            // 热插拔或刚释放内核驱动瞬间，USB 总线可能短暂返回 null；轻等一次再重试。
            runCatching { Thread.sleep(USB_OPEN_RETRY_DELAY_MS) }
            if (isUsbDevicePhysicallyPresent(device.deviceName) && um.hasPermission(device)) {
                conn = um.openDevice(device)
            }
        }
        if (conn == null) {
            Log.w(TAG, "Failed to open USB device connection: ${device.deviceName}")
            AppLog.usb(AppLog.Level.ERROR, TAG, "openDevice returned null for '${device.productName ?: device.deviceName}'")
            return false
        }

        // ⚠️ 必须在首次 claimInterface(..., true) 之前标记接管开始：
        // 剥离 snd-usb-audio 瞬间系统会同步/异步发出 onAudioDevicesRemoved 与 BECOMING_NOISY，
        // 提前置位守卫可彻底阻止将其误判为物理拔线而引发停播-重连死循环。
        eventGuard.onClaimStarted(device.deviceName)
        var ok = false
        try {
            RustEngine.setDirectUsbLockEnabled(false)
            RustEngine.setDirectUsbEnabled(true)
            // 按唯一 interface.id 去重剥离内核音频驱动（多 altSetting 共享同一 interface.id，避免重复 claim/release 刺激挑剔固件）。
            val detachedInterfaceIds = HashSet<Int>()
            for (index in 0 until device.interfaceCount) {
                val usbInterface = device.getInterface(index)
                if (usbInterface.interfaceClass == UsbConstants.USB_CLASS_AUDIO &&
                    detachedInterfaceIds.add(usbInterface.id) &&
                    conn.claimInterface(usbInterface, true)
                ) {
                    conn.releaseInterface(usbInterface)
                }
            }
            val fd = conn.fileDescriptor
            val serial = runCatching { device.serialNumber }.getOrNull()
            AppLog.usb(
                AppLog.Level.INFO,
                TAG,
                "Claimed/detached ${detachedInterfaceIds.size} audio interface(s) for '${device.productName ?: device.deviceName}' (fd=$fd)",
                "vid:pid=${device.vendorId.toString(16)}:${device.productId.toString(16)}, target=${sampleRate}Hz/${bitDepth}bit/${channels}ch, dop=$isDop, nativeDsd=$isNativeDsd",
            )
            // ⚠️ 必须先 registerDirectUsbDevice 再 setDirectUsbPlaybackFormat：
            // Rust 侧 DIRECT_USB_STATE 为 None 时 set_android_usb_playback_format 会直接报错丢弃。
            val registered = fd >= 0 && RustEngine.registerDirectUsbDevice(
                fd = fd,
                vendorId = device.vendorId,
                productId = device.productId,
                productName = device.productName,
                manufacturer = device.manufacturerName,
                serial = serial,
                deviceName = device.deviceName,
            )
            if (registered) {
                val fmtOk = RustEngine.setDirectUsbPlaybackFormat(
                    sampleRate,
                    bitDepth,
                    channels,
                    isDop,
                    isNativeDsd,
                )
                if (fmtOk) {
                    usbConnection = conn
                    registeredDeviceName = device.deviceName
                    ok = true
                    AndroidAudioOutputMonitor.current()?.setActiveExclusiveUsbDevice(
                        ClaimedUsbDeviceSnapshot(
                            deviceName = device.deviceName,
                            productName = device.productName?.trim().orEmpty().ifBlank { "USB Audio DAC" },
                            vendorId = device.vendorId,
                            productId = device.productId,
                            serial = serial,
                        ),
                    )
                } else {
                    Log.w(TAG, "setDirectUsbPlaybackFormat failed after registration (rate=$sampleRate, bits=$bitDepth, ch=$channels)")
                    RustEngine.clearDirectUsbPlayback()
                    RustEngine.setDirectUsbEnabled(false)
                    conn.close()
                }
            } else {
                RustEngine.clearDirectUsbPlayback()
                RustEngine.setDirectUsbEnabled(false)
                conn.close()
            }
            Log.i(TAG, "RustEngine.registerDirectUsbDevice result: $ok (fd=$fd, rate=$sampleRate, bits=$bitDepth, name=${device.productName})")
            AppLog.usb(
                if (ok) AppLog.Level.INFO else AppLog.Level.WARN,
                TAG,
                "USB DAC exclusive setup result=$ok ('${device.productName ?: device.deviceName}')",
                "fd=$fd, rate=${sampleRate}Hz, bits=$bitDepth, ch=$channels, dop=$isDop, nativeDsd=$isNativeDsd",
            )
            return ok
        } catch (error: Throwable) {
            runCatching {
                RustEngine.clearDirectUsbPlayback()
                RustEngine.setDirectUsbEnabled(false)
            }
            runCatching { conn.close() }
            Log.e(TAG, "Failed to register USB DAC", error)
            AppLog.usb(AppLog.Level.ERROR, TAG, "Failed to register USB DAC '${device.deviceName}'", throwable = error)
            return false
        } finally {
            eventGuard.onClaimFinished(device.deviceName, ok)
        }
    }
}
