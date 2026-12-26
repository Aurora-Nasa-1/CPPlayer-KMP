package cp.player.core.playback.flick

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import cp.player.core.playback.AndroidAudioFocusController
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
 *    `UsbDeviceConnection`，在暂停/停止/切回 AAudio/退出/拔线瞬间立刻释放内核与 libusb 接口，
 *    避免「退出软件后其它应用无声」或「播不了也占着声卡」。
 */
class AndroidAudioLifecycleManager(
    private val context: Context,
    storage: SettingsStorage = defaultSettingsStorage(),
    isActivelyPlaying: () -> Boolean = { false },
    private val onAudioFocusLossPause: (permanent: Boolean) -> Unit,
    private val onResumeRequested: () -> Unit,
    private val onDuckGainChanged: (Float) -> Unit = {},
    private val onUsbPermissionGranted: () -> Unit = {},
) {

    companion object {
        private const val TAG = "AndroidAudioLifecycle"
        internal const val ACTION_USB_PERMISSION = "cp.player.core.USB_PERMISSION"
        private const val USB_PERMISSION_TIMEOUT_MS = 20_000L

        fun isUsbAudioDevice(device: UsbDevice): Boolean =
            device.deviceClass == UsbConstants.USB_CLASS_AUDIO ||
                (0 until device.interfaceCount).any {
                    device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_AUDIO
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
            val device = extractUsbDevice(intent)
            val shouldNotifyGranted: Boolean
            synchronized(this@AndroidAudioLifecycleManager) {
                if (!isReceiverRegistered) return
                if (device == null) {
                    pendingUsbDevice = null
                    pendingUsbRequestAtMs = 0L
                    return
                }
                if (pendingUsbDevice == device.deviceName) {
                    pendingUsbDevice = null
                    pendingUsbRequestAtMs = 0L
                }
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) &&
                    (usbManager?.hasPermission(device) == true)
                if (granted) {
                    permissionRequestedDevices.remove(device.deviceName)
                }
                shouldNotifyGranted = granted && isUsbAudioDevice(device)
            }
            if (shouldNotifyGranted) {
                onUsbPermissionGranted()
            } else {
                Log.w(TAG, "USB audio permission denied by user for ${device?.productName}; falling back to AAudio.")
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
    }

    /** 停止监听并彻底释放音频焦点、系统 Bit-Perfect 偏好与 USB 独占句柄。 */
    @Synchronized
    fun stopListening() {
        focusController.release()
        bitPerfectMixer.clear()
        releaseUsbDevice()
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
        }
    }

    fun hasUsbExclusiveActive(): Boolean = usbConnection != null

    fun hasConnectedUsbAudioDevice(): Boolean {
        val um = usbManager ?: return false
        return um.deviceList.values.any(::isUsbAudioDevice)
    }

    fun hasPermissionForConnectedUsbAudioDevice(): Boolean {
        val um = usbManager ?: return false
        return um.deviceList.values.any { isUsbAudioDevice(it) && um.hasPermission(it) }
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
     * ⚠️ 内部可能同步等待 native 会话停止（最长 1.5s），**不要在主线程调用**；
     * 宿主应在 `RustEngine.engineDispatcher` 上调度。
     */
    @Synchronized
    fun onUsbAudioDetached(deviceName: String?) {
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
            releaseUsbDevice()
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
        sampleRate: Int = 48_000,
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
            releaseUsbDevice()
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
                    return true
                }
                Log.w(TAG, "Existing USB connection lost Rust registration ($currentName); re-registering")
            }
            // 已记录设备掉线、切换首选 DAC 或底层注册态丢失，清理旧句柄后再重新注册。
            releaseUsbDevice()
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
            pendingUsbDevice = null
            pendingUsbRequestAtMs = 0L
            permissionRequestedDevices.remove(pending)
        }
    }

    /** 彻底释放 USB DAC：先请求停止与清理、等会话真正退出，再关闭 UsbDeviceConnection 让内核收回声卡。 */
    @Synchronized
    fun releaseUsbDevice() {
        val hadConnection = usbConnection != null
        try {
            RustEngine.setDirectUsbLockEnabled(false)
            RustEngine.clearDirectUsbPlayback()
            RustEngine.setDirectUsbEnabled(false)
            if (hadConnection || RustEngine.isRustDirectUsbSessionActive()) {
                val stopped = RustEngine.waitDirectUsbSessionStopped(1500)
                if (!stopped) {
                    Log.w(TAG, "Timed out waiting for Rust direct USB session to stop before closing fd")
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error during USB release", e)
        } finally {
            runCatching { usbConnection?.close() }
            usbConnection = null
            registeredDeviceName = null
        }
    }

    /**
     * 底层 Rust 已回退到 AAudio 时，仅释放 Java 侧 UsbDeviceConnection 与直通注册态，
     * **不**停止或重启正在运行的 AAudio 引擎，避免「假独占真静音」。
     */
    @Synchronized
    fun releaseUsbRegistrationIfFallback() {
        if (RustEngine.isRustDirectUsbSessionActive()) return
        if (usbConnection == null && registeredDeviceName == null) return
        Log.w(TAG, "Rust fell back from direct USB to AAudio; releasing UsbDeviceConnection ($registeredDeviceName)")
        releaseUsbDevice()
    }

    private fun requestUsbPermission(device: UsbDevice, forcePrompt: Boolean = false) {
        if (!isUsbAudioDevice(device)) return
        if (!forcePrompt && pendingUsbDevice != null) return
        val permissionIntent = createUsbPermissionIntent(context, device)
        pendingUsbDevice = device.deviceName
        pendingUsbRequestAtMs = SystemClock.elapsedRealtime()
        permissionRequestedDevices.add(device.deviceName)
        runCatching { usbManager?.requestPermission(device, permissionIntent) }.onFailure {
            pendingUsbDevice = null
            pendingUsbRequestAtMs = 0L
            permissionRequestedDevices.remove(device.deviceName)
            Log.w(TAG, "Unable to request USB audio permission", it)
        }
    }

    /** 尝试将已授权的 USB DAC 注册到底层 Rust 驱动 */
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

        val conn = um.openDevice(device) ?: run {
            Log.w(TAG, "Failed to open USB device connection: ${device.deviceName}")
            return false
        }

        try {
            RustEngine.setDirectUsbLockEnabled(false)
            RustEngine.setDirectUsbEnabled(true)
            // 先踢掉内核音频驱动再释放 Java claim；libusb 才能独占音频接口。
            for (index in 0 until device.interfaceCount) {
                val usbInterface = device.getInterface(index)
                if (usbInterface.interfaceClass == UsbConstants.USB_CLASS_AUDIO &&
                    conn.claimInterface(usbInterface, true)
                ) {
                    conn.releaseInterface(usbInterface)
                }
            }
            val fd = conn.fileDescriptor
            // ⚠️ 必须先 registerDirectUsbDevice 再 setDirectUsbPlaybackFormat：
            // Rust 侧 DIRECT_USB_STATE 为 None 时 set_android_usb_playback_format 会直接报错丢弃，
            // 曾导致每次首次插入设备都因无格式回退到 AAudio。
            val ok = fd >= 0 && RustEngine.registerDirectUsbDevice(
                fd = fd,
                vendorId = device.vendorId,
                productId = device.productId,
                productName = device.productName,
                manufacturer = device.manufacturerName,
                serial = device.serialNumber,
                deviceName = device.deviceName,
            )
            if (ok) {
                RustEngine.setDirectUsbPlaybackFormat(sampleRate, bitDepth, channels, isDop, isNativeDsd)
                usbConnection = conn
                registeredDeviceName = device.deviceName
            } else {
                RustEngine.clearDirectUsbPlayback()
                RustEngine.setDirectUsbEnabled(false)
                conn.close()
            }
            Log.i(TAG, "RustEngine.registerDirectUsbDevice result: $ok (fd=$fd, name=${device.productName})")
            return ok
        } catch (error: Throwable) {
            runCatching {
                RustEngine.clearDirectUsbPlayback()
                RustEngine.setDirectUsbEnabled(false)
            }
            conn.close()
            Log.e(TAG, "Failed to register USB DAC", error)
            return false
        }
    }

}
