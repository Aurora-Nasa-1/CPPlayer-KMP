package cp.player.core.playback

import cp.player.core.util.PlatformContext
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Line
import javax.sound.sampled.SourceDataLine

/**
 * 桌面端音频输出设备监听器（Windows / macOS / Linux）。
 *
 * 通过 JVM 标准 `AudioSystem.getMixerInfo()` 枚举支持 `SourceDataLine` 的输出设备，
 * 自动识别蓝牙耳机 / 蓝牙音箱 / USB DAC / 外放 / HDMI，并定时检测热插拔切换。
 *
 * 说明：将选中设备 ID 下发给 Rust `cpal` 独占流开流需配套引擎仓（`CPPlayer-KMP-engine`）
 * 导出 `nativeSetOutputDevice`；本类已负责设备列表、偏好持久化、蓝牙防独占/断连静音保护与档案联动。
 */
internal class DesktopAudioOutputMonitor(
    private val storage: SettingsStorage = defaultSettingsStorage(),
) : AudioOutputMonitor {

    companion object {
        private const val POLL_INTERVAL_MS = 3_000L

        @Volatile
        private var sharedInstance: DesktopAudioOutputMonitor? = null

        fun getOrCreate(storage: SettingsStorage = defaultSettingsStorage()): DesktopAudioOutputMonitor {
            sharedInstance?.let { return it }
            return synchronized(this) {
                sharedInstance ?: DesktopAudioOutputMonitor(storage).also { sharedInstance = it }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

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

    @Synchronized
    override fun start() {
        if (pollJob?.isActive == true) {
            refresh()
            return
        }
        refresh()
        pollJob = scope.launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                runCatching { refresh() }
            }
        }
    }

    @Synchronized
    override fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    override fun setPreferredDevice(deviceId: String) {
        val trimmed = deviceId.trim()
        AudioOutputSettings.setPreferredOutputDeviceId(storage, trimmed)
        _preferredDeviceId.value = trimmed
        refresh()
    }

    override fun refresh() {
        val prevDevices = _devices.value
        val prevActive = _activeDevice.value
        val preferredId = _preferredDeviceId.value
        val sourceLineInfo = Line.Info(SourceDataLine::class.java)

        val mixerInfos = runCatching { AudioSystem.getMixerInfo().toList() }.getOrElse { emptyList() }
        val outputMixers = mixerInfos.filter { info ->
            val name = info.name.orEmpty()
            // 排除仅作输入或端口控制的混音器
            val lower = name.lowercase()
            if (lower.startsWith("port ") || lower.contains("capture") || lower.contains("microphone")) {
                return@filter false
            }
            runCatching {
                AudioSystem.getMixer(info).isLineSupported(sourceLineInfo)
            }.getOrDefault(false)
        }

        val mapped = outputMixers.mapIndexed { idx, info ->
            val rawName = info.name.orEmpty().trim().ifBlank { "Output ${idx + 1}" }
            val desc = info.description.orEmpty()
            val combined = "$rawName $desc"
            val id = "mixer:${normalizeDeviceProfileKey(rawName)}"
            val type = classifyDesktopDevice(combined)
            val isPrimary = rawName.contains("Primary Sound Driver", ignoreCase = true) ||
                rawName.contains("Default Audio Device", ignoreCase = true) ||
                rawName.equals("default", ignoreCase = true) ||
                rawName.equals("pulse", ignoreCase = true) ||
                rawName.equals("pipewire", ignoreCase = true)
            AudioOutputDevice(
                id = id,
                profileKey = "${type.name.lowercase()}:${normalizeDeviceProfileKey(rawName)}",
                name = rawName,
                type = type,
                isDefault = isPrimary,
            )
        }.distinctBy { it.id }

        val activeId = mapped.firstOrNull { it.id == preferredId }?.id
            ?: mapped.firstOrNull { it.isDefault }?.id
            ?: mapped.firstOrNull()?.id

        val finalDevices = mapped.map { it.copy(isActive = it.id == activeId) }
        val nextActive = finalDevices.firstOrNull { it.isActive }

        _devices.value = finalDevices
        _activeDevice.value = nextActive
        _bluetoothCodec.value = null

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
    }

    internal fun classifyDesktopDevice(nameAndDesc: String): AudioOutputDeviceType {
        val lower = nameAndDesc.lowercase()
        return when {
            lower.contains("bluetooth") || lower.contains("bt ") || lower.contains("airpods") ||
                lower.contains("wf-") || lower.contains("wh-") || lower.contains("buds") ||
                lower.contains("bose") || lower.contains("beats") || lower.contains("sennheiser") -> {
                if (lower.contains("speaker") || lower.contains("soundbar") || lower.contains("soundlink") ||
                    lower.contains("jbl") || lower.contains("marshall") || lower.contains("echo") ||
                    lower.contains("homepod") || lower.contains("音箱")
                ) {
                    AudioOutputDeviceType.BLUETOOTH_SPEAKER
                } else {
                    AudioOutputDeviceType.BLUETOOTH_HEADPHONES
                }
            }
            lower.contains("usb") || lower.contains("dac") || lower.contains("fiio") ||
                lower.contains("moondrop") || lower.contains("topping") || lower.contains("smsl") ||
                lower.contains("focusrite") || lower.contains("audioquest") ->
                AudioOutputDeviceType.USB_DAC
            lower.contains("headphone") || lower.contains("headset") || lower.contains("earphone") ||
                lower.contains("耳机") ->
                AudioOutputDeviceType.WIRED_HEADSET
            lower.contains("hdmi") || lower.contains("displayport") || lower.contains("nvidia high") ||
                lower.contains("amd high") ->
                AudioOutputDeviceType.HDMI_OR_DP
            lower.contains("speaker") || lower.contains("realtek") || lower.contains("macbook") ||
                lower.contains("扬声器") || lower.contains("外放") ->
                AudioOutputDeviceType.BUILTIN_SPEAKER
            lower.contains("line out") || lower.contains("spdif") || lower.contains("optical") ->
                AudioOutputDeviceType.LINE_OUT
            else -> AudioOutputDeviceType.UNKNOWN
        }
    }
}

actual fun createAudioOutputMonitor(context: PlatformContext): AudioOutputMonitor =
    DesktopAudioOutputMonitor.getOrCreate()
