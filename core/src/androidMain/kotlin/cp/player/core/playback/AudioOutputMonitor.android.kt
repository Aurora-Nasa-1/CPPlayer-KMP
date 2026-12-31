package cp.player.core.playback

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import cp.player.core.util.PlatformContext
import cp.player.core.util.SettingsStorage
import cp.player.core.util.androidContext
import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Snapshot of a USB DAC currently claimed by our UAC2 exclusive session.
 * Used to keep the DAC visible in [AndroidAudioOutputMonitor] while `snd-usb-audio` is unbound.
 */
internal data class ClaimedUsbDeviceSnapshot(
    val deviceName: String,
    val productName: String,
    val vendorId: Int,
    val productId: Int,
    val serial: String?,
)

/**
 * Android 输出设备监听器：枚举真实输出设备（USB DAC / 有线 / 蓝牙 A2DP / LE Audio / 外放 / HDMI），
 * 监控热插拔与蓝牙连接状态，并在系统允许时安全读取当前蓝牙编解码器信息（LDAC / LHDC / aptX / AAC / SBC / LC3）。
 */
internal class AndroidAudioOutputMonitor(
    context: Context,
    private val storage: SettingsStorage = defaultSettingsStorage(),
) : AudioOutputMonitor {

    companion object {
        private const val TAG = "AndroidAudioOutput"

        @Volatile
        private var sharedInstance: AndroidAudioOutputMonitor? = null

        fun getOrCreate(context: Context, storage: SettingsStorage = defaultSettingsStorage()): AndroidAudioOutputMonitor {
            sharedInstance?.let { return it }
            return synchronized(this) {
                sharedInstance ?: AndroidAudioOutputMonitor(
                    context.applicationContext ?: context,
                    storage,
                ).also { sharedInstance = it }
            }
        }

        fun current(): AndroidAudioOutputMonitor? = sharedInstance
    }

    private val appContext = context.applicationContext ?: context
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _devices = MutableStateFlow<List<AudioOutputDevice>>(emptyList())
    override val devices: StateFlow<List<AudioOutputDevice>> = _devices.asStateFlow()

    private val _activeDevice = MutableStateFlow<AudioOutputDevice?>(null)
    override val activeDevice: StateFlow<AudioOutputDevice?> = _activeDevice.asStateFlow()

    private val _bluetoothCodec = MutableStateFlow<BluetoothCodecInfo?>(null)
    override val bluetoothCodec: StateFlow<BluetoothCodecInfo?> = _bluetoothCodec.asStateFlow()

    private val _events = MutableSharedFlow<AudioOutputEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<AudioOutputEvent> = _events.asSharedFlow()

    private val _preferredDeviceId = MutableStateFlow(AudioOutputSettings.preferredOutputDeviceId(storage))
    override val preferredDeviceId: StateFlow<String> = _preferredDeviceId.asStateFlow()

    @Volatile
    private var started = false
    @Volatile
    private var a2dpProxy: BluetoothA2dp? = null
    @Volatile
    private var activeExclusiveUsb: ClaimedUsbDeviceSnapshot? = null
    private var rawDeviceInfos: Map<String, AudioDeviceInfo> = emptyMap()
    private val lastKnownUsbDevices = LinkedHashMap<String, AudioOutputDevice>()

    /**
     * 更新当前由 UAC2 独占会话接管的 USB DAC 快照。
     * 独占接管期间内核 `snd-usb-audio` 会被剥离，系统 `AudioManager.getDevices()` 暂时看不到该设备；
     * 保留该快照可避免误触发「设备断开 / 自动切回外放档案 / 信号路径误报扬声器」。
     */
    fun setActiveExclusiveUsbDevice(snapshot: ClaimedUsbDeviceSnapshot?) {
        if (activeExclusiveUsb == snapshot) return
        activeExclusiveUsb = snapshot
        mainHandler.post { refresh() }
    }

    private val deviceCallback: AudioDeviceCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    refresh()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    refresh()
                }
            }
        } else {
            null
        }

    private val delayedRefreshRunnable = Runnable { refresh() }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED ||
                action == BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED ||
                action == BluetoothDevice.ACTION_ACL_CONNECTED ||
                action == BluetoothDevice.ACTION_ACL_DISCONNECTED ||
                action == AudioManager.ACTION_AUDIO_BECOMING_NOISY
            ) {
                mainHandler.removeCallbacks(delayedRefreshRunnable)
                mainHandler.postDelayed(delayedRefreshRunnable, 180L)
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.A2DP && proxy is BluetoothA2dp) {
                a2dpProxy = proxy
                refresh()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null
                refresh()
            }
        }
    }

    /** 检查是否已获得读取蓝牙连接与编解码器信息的权限（API 31+ 需 `BLUETOOTH_CONNECT`）。 */
    fun hasBluetoothConnectPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    /** 解析已保存设备 ID 对应的真实 [AudioDeviceInfo]（供 Media3 `setPreferredAudioDevice` 使用）。 */
    fun findAudioDeviceInfo(deviceId: String): AudioDeviceInfo? {
        if (deviceId.isBlank()) return null
        return rawDeviceInfos[deviceId]
    }

    @Synchronized
    override fun start() {
        if (started) {
            refresh()
            return
        }
        started = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && deviceCallback != null) {
            runCatching { audioManager?.registerAudioDeviceCallback(deviceCallback, mainHandler) }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                ContextCompat.registerReceiver(
                    appContext,
                    btReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
            }
        }
        bindA2dpProxyIfPermitted()
        refresh()
    }

    @Synchronized
    override fun stop() {
        if (!started) return
        started = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && deviceCallback != null) {
            runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
        }
        mainHandler.removeCallbacks(delayedRefreshRunnable)
        runCatching { appContext.unregisterReceiver(btReceiver) }
        a2dpProxy?.let { proxy ->
            runCatching { bluetoothManager?.adapter?.closeProfileProxy(BluetoothProfile.A2DP, proxy) }
        }
        a2dpProxy = null
    }

    private fun bindA2dpProxyIfPermitted() {
        if (a2dpProxy != null || !hasBluetoothConnectPermission()) return
        val adapter: BluetoothAdapter = bluetoothManager?.adapter ?: return
        runCatching {
            adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.A2DP)
        }.onFailure {
            Log.d(TAG, "Unable to bind Bluetooth A2DP proxy: ${it.message}")
        }
    }

    override fun setPreferredDevice(deviceId: String) {
        val trimmed = deviceId.trim()
        AudioOutputSettings.setPreferredOutputDeviceId(storage, trimmed)
        _preferredDeviceId.value = trimmed
        // 若选中 USB 设备，同时同步首选 USB DAC 键
        if (trimmed.isNotEmpty()) {
            _devices.value.firstOrNull { it.id == trimmed && it.isUsb }?.let { usb ->
                AudioOutputSettings.setPreferredUsbDacKey(storage, usb.profileKey)
            }
        }
        refresh()
    }

    @SuppressLint("MissingPermission")
    override fun refresh() {
        bindA2dpProxyIfPermitted()
        val prevDevices = _devices.value
        val prevActive = _activeDevice.value
        val prevCodec = _bluetoothCodec.value

        val btCodec = readActiveBluetoothCodec()
        val btConnectedDevices = readConnectedBtDevices()
        val preferredId = _preferredDeviceId.value
        val am = audioManager

        val rawInfos: List<AudioDeviceInfo> = if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }
                .getOrElse { emptyList() }
                .filter { it.isSink && isRelevantMusicOutput(it.type) }
        } else {
            emptyList()
        }

        val infoMap = LinkedHashMap<String, AudioDeviceInfo>(rawInfos.size)
        val mapped = rawInfos.map { info ->
            val id = info.id.toString()
            infoMap[id] = info
            val productName = info.productName?.toString()?.trim().orEmpty().ifBlank { fallbackDeviceName(info.type) }
            val matchedBt = btConnectedDevices.firstOrNull { bt ->
                val btName = runCatching { bt.name }.getOrNull()?.trim().orEmpty()
                btName.isNotEmpty() && btName.equals(productName, ignoreCase = true)
            }
            val type = classifyAndroidDevice(info.type, productName, matchedBt)
            val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { info.address }.getOrNull()?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
            } else {
                null
            } ?: matchedBt?.let { runCatching { it.address }.getOrNull()?.takeIf { a -> a.isNotBlank() } }

            val profileKey = when {
                type == AudioOutputDeviceType.USB_DAC -> "usb:${normalizeDeviceProfileKey(address ?: productName)}"
                type.isBluetooth && !address.isNullOrBlank() -> "bt:${address.uppercase()}"
                type.isBluetooth -> "bt:${normalizeDeviceProfileKey(productName)}"
                else -> "${type.name.lowercase()}:${normalizeDeviceProfileKey(productName)}"
            }
            val rates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching { info.sampleRates?.toList().orEmpty() }.getOrElse { emptyList() }
            } else {
                emptyList()
            }
            val chCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching { info.channelCounts?.maxOrNull() }.getOrNull()
            } else {
                null
            }
            val battery = matchedBt?.let(::readBluetoothBatteryPercent)
            AudioOutputDevice(
                id = id,
                profileKey = profileKey,
                name = productName,
                type = type,
                address = address,
                supportedSampleRates = rates.sorted(),
                channelCount = chCount,
                bluetoothCodec = if (type.isBluetooth) btCodec else null,
                batteryPercent = battery,
            )
        }
        rawDeviceInfos = infoMap

        for (dev in mapped) {
            if (dev.isUsb) {
                lastKnownUsbDevices[normalizeDeviceProfileKey(dev.name)] = dev
            }
        }

        val exclusiveUsb = activeExclusiveUsb
        val effectiveMapped = if (exclusiveUsb != null) {
            val physicallyPresent = runCatching {
                usbManager?.deviceList?.containsKey(exclusiveUsb.deviceName) == true
            }.getOrDefault(false)
            val normName = normalizeDeviceProfileKey(exclusiveUsb.productName)
            val alreadyListed = mapped.any { dev ->
                dev.isUsb && (
                    normalizeDeviceProfileKey(dev.name) == normName ||
                        dev.address.equals(exclusiveUsb.deviceName, ignoreCase = true)
                    )
            }
            if (physicallyPresent && !alreadyListed) {
                val preserved = prevDevices.firstOrNull {
                    it.isUsb && normalizeDeviceProfileKey(it.name) == normName
                } ?: lastKnownUsbDevices[normName]
                val synthesized = preserved ?: AudioOutputDevice(
                    id = "usb-exclusive:${exclusiveUsb.deviceName}",
                    profileKey = "usb:$normName",
                    name = exclusiveUsb.productName.ifBlank { "USB Audio DAC" },
                    type = AudioOutputDeviceType.USB_DAC,
                    address = exclusiveUsb.deviceName,
                )
                mapped + synthesized
            } else {
                mapped
            }
        } else {
            mapped
        }

        // 推断系统当前活跃默认设备优先级：USB > LE Audio > BT A2DP > 车载 > 有线耳机 > HDMI > 外放
        val inferredActiveId = effectiveMapped.firstOrNull { it.id == preferredId }?.id
            ?: effectiveMapped.maxByOrNull { defaultRoutePriority(it.type) }?.id

        val finalDevices = effectiveMapped.map { dev ->
            dev.copy(
                isDefault = dev.id == inferredActiveId && preferredId.isBlank(),
                isActive = dev.id == inferredActiveId,
            )
        }
        val nextActive = finalDevices.firstOrNull { it.isActive }
        val activeCodec = if (nextActive?.isBluetooth == true) btCodec else null

        _devices.value = finalDevices
        _activeDevice.value = nextActive
        _bluetoothCodec.value = activeCodec

        // 发出差异事件（供控制器自动应用档案与蓝牙断连保护）
        val prevIds = prevDevices.associateBy { it.id }
        val nextIds = finalDevices.associateBy { it.id }
        for ((id, dev) in nextIds) {
            if (id !in prevIds) _events.tryEmit(AudioOutputEvent.DeviceConnected(dev))
        }
        for ((id, dev) in prevIds) {
            if (id !in nextIds) _events.tryEmit(AudioOutputEvent.DeviceDisconnected(dev))
        }
        if (prevActive?.id != nextActive?.id || prevActive?.profileKey != nextActive?.profileKey) {
            _events.tryEmit(AudioOutputEvent.ActiveDeviceChanged(prevActive, nextActive))
        }
        if (prevCodec != activeCodec) {
            _events.tryEmit(AudioOutputEvent.BluetoothCodecChanged(activeCodec))
        }
    }

    private fun isRelevantMusicOutput(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        -> true
        else -> {
            // API 31+ LE Audio & HDMI eARC 常量值（兼容低 compileSdk/运行时）
            type == 26 || // TYPE_BLE_HEADSET
                type == 27 || // TYPE_BLE_SPEAKER
                type == 29 || // TYPE_HDMI_EARC
                type == 30 // TYPE_BLE_BROADCAST
        }
    }

    private fun defaultRoutePriority(type: AudioOutputDeviceType): Int = when (type) {
        AudioOutputDeviceType.USB_DAC -> 100
        AudioOutputDeviceType.BLUETOOTH_LE_AUDIO -> 90
        AudioOutputDeviceType.BLUETOOTH_HEADPHONES -> 85
        AudioOutputDeviceType.BLUETOOTH_SPEAKER -> 84
        AudioOutputDeviceType.CAR_AUDIO -> 83
        AudioOutputDeviceType.WIRED_HEADSET -> 80
        AudioOutputDeviceType.LINE_OUT -> 75
        AudioOutputDeviceType.HDMI_OR_DP -> 60
        AudioOutputDeviceType.BLUETOOTH_SCO -> 40
        AudioOutputDeviceType.BUILTIN_SPEAKER -> 10
        AudioOutputDeviceType.UNKNOWN -> 0
    }

    @SuppressLint("MissingPermission")
    private fun classifyAndroidDevice(
        androidType: Int,
        name: String,
        btDevice: BluetoothDevice?,
    ): AudioOutputDeviceType {
        val lower = name.lowercase()
        val btMajorMinor = btDevice?.takeIf { hasBluetoothConnectPermission() }?.let {
            runCatching { it.bluetoothClass?.deviceClass }.getOrNull()
        }
        return when (androidType) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            -> AudioOutputDeviceType.USB_DAC

            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            -> AudioOutputDeviceType.WIRED_HEADSET

            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            -> AudioOutputDeviceType.LINE_OUT

            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            29, // TYPE_HDMI_EARC
            -> AudioOutputDeviceType.HDMI_OR_DP

            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioOutputDeviceType.BLUETOOTH_SCO

            26 -> AudioOutputDeviceType.BLUETOOTH_LE_AUDIO // TYPE_BLE_HEADSET
            27, 30 -> AudioOutputDeviceType.BLUETOOTH_SPEAKER // TYPE_BLE_SPEAKER / BROADCAST

            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> when {
                btMajorMinor == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                    lower.contains("car") || lower.contains("auto") || lower.contains("车机") ->
                    AudioOutputDeviceType.CAR_AUDIO
                btMajorMinor == BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER ||
                    btMajorMinor == BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO ||
                    btMajorMinor == BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO ||
                    lower.contains("speaker") || lower.contains("soundbar") || lower.contains("jbl") ||
                    lower.contains("bose soundlink") || lower.contains("homepod") || lower.contains("音箱") ||
                    lower.contains("音响") || lower.contains("marshall") || lower.contains("echo") ->
                    AudioOutputDeviceType.BLUETOOTH_SPEAKER
                else -> AudioOutputDeviceType.BLUETOOTH_HEADPHONES
            }

            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioOutputDeviceType.BUILTIN_SPEAKER
            else -> AudioOutputDeviceType.UNKNOWN
        }
    }

    private fun fallbackDeviceName(androidType: Int): String = when (androidType) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        -> "Wired Headphones"
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        -> "USB Audio DAC"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth Audio"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        26 -> "LE Audio Headset"
        27 -> "LE Audio Speaker"
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        29,
        -> "HDMI Audio"
        else -> "Audio Output"
    }

    @SuppressLint("MissingPermission")
    private fun readConnectedBtDevices(): List<BluetoothDevice> {
        if (!hasBluetoothConnectPermission()) return emptyList()
        return runCatching { a2dpProxy?.connectedDevices.orEmpty() }.getOrElse { emptyList() }
    }

    private fun readBluetoothBatteryPercent(device: BluetoothDevice): Int? {
        if (!hasBluetoothConnectPermission()) return null
        return runCatching {
            val method = device.javaClass.getMethod("getBatteryLevel")
            (method.invoke(device) as? Int)?.takeIf { it in 0..100 }
        }.getOrNull()
    }

    /**
     * 安全反射读取 A2DP 当前协商的 `BluetoothCodecStatus.codecConfig`（避免 @hide API 依赖）。
     */
    private fun readActiveBluetoothCodec(): BluetoothCodecInfo? {
        val proxy = a2dpProxy ?: return null
        if (!hasBluetoothConnectPermission()) return null
        return runCatching {
            val getStatusMethod = proxy.javaClass.getMethod("getCodecStatus", BluetoothDevice::class.java)
            val activeDevice = runCatching {
                proxy.javaClass.getMethod("getActiveDevice").invoke(proxy) as? BluetoothDevice
            }.getOrNull() ?: readConnectedBtDevices().firstOrNull() ?: return null

            val status = getStatusMethod.invoke(proxy, activeDevice) ?: return null
            val config = status.javaClass.getMethod("getCodecConfig").invoke(status) ?: return null
            val codecType = config.javaClass.getMethod("getCodecType").invoke(config) as? Int ?: return null
            val sampleRateFlag = config.javaClass.getMethod("getSampleRate").invoke(config) as? Int ?: 0
            val bitsFlag = config.javaClass.getMethod("getBitsPerSample").invoke(config) as? Int ?: 0
            val chFlag = config.javaClass.getMethod("getChannelMode").invoke(config) as? Int ?: 0
            val specific1 = runCatching {
                config.javaClass.getMethod("getCodecSpecific1").invoke(config) as? Long
            }.getOrNull()

            val codecName = decodeCodecType(codecType)
            val sampleRateHz = decodeSampleRate(sampleRateFlag)
            val bitDepth = decodeBitsPerSample(bitsFlag)
            val chMode = decodeChannelMode(chFlag)
            val (bitrateKbps, qualityMode) = decodeBitrateHint(codecName, specific1)

            BluetoothCodecInfo(
                codecName = codecName,
                sampleRateHz = sampleRateHz,
                bitDepth = bitDepth,
                bitrateKbps = bitrateKbps,
                channelMode = chMode,
                qualityMode = qualityMode,
            )
        }.onFailure {
            Log.d(TAG, "Unable to read Bluetooth A2DP codec status: ${it.message}")
        }.getOrNull()
    }

    private fun decodeCodecType(type: Int): String = when (type) {
        0 -> "SBC"
        1 -> "AAC"
        2 -> "aptX"
        3 -> "aptX HD"
        4 -> "LDAC"
        5 -> "LC3"
        6 -> "Opus"
        7 -> "LHDC"
        8 -> "aptX Adaptive"
        9 -> "aptX TWS+"
        10 -> "LHDC v3/v5"
        else -> "Codec #$type"
    }

    private fun decodeSampleRate(flag: Int): Int? = when {
        (flag and 0x01) != 0 -> 44_100
        (flag and 0x02) != 0 -> 48_000
        (flag and 0x04) != 0 -> 88_200
        (flag and 0x08) != 0 -> 96_000
        (flag and 0x10) != 0 -> 176_400
        (flag and 0x20) != 0 -> 192_000
        else -> null
    }

    private fun decodeBitsPerSample(flag: Int): Int? = when {
        (flag and 0x01) != 0 -> 16
        (flag and 0x02) != 0 -> 24
        (flag and 0x04) != 0 -> 32
        else -> null
    }

    private fun decodeChannelMode(flag: Int): String? = when {
        (flag and 0x01) != 0 -> "Mono"
        (flag and 0x02) != 0 -> "Stereo"
        else -> null
    }

    private fun decodeBitrateHint(codecName: String, specific1: Long?): Pair<Int?, String?> = when (codecName) {
        "LDAC" -> when (specific1) {
            1000L -> 990 to "Best Quality"
            1001L -> 660 to "Balanced"
            1002L -> 330 to "Connection"
            1003L -> null to "Adaptive"
            else -> null to null
        }
        "aptX HD" -> 576 to null
        "aptX" -> 352 to null
        "AAC" -> 256 to null
        "SBC" -> 328 to null
        else -> null to null
    }
}

actual fun createAudioOutputMonitor(context: PlatformContext): AudioOutputMonitor =
    AndroidAudioOutputMonitor.getOrCreate(
        context.androidContext() ?: error("PlatformContext needs Android Context"),
    )
