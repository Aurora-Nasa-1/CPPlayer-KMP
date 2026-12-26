package cp.player.core.playback

import cp.player.core.util.PlatformContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 跨平台本地音频输出设备监听器（Preferred Device、蓝牙状态与编解码器信息源）。
 */
interface AudioOutputMonitor {
    /** 当前可用的本地音频输出设备列表。 */
    val devices: StateFlow<List<AudioOutputDevice>>

    /** 当前活跃的输出设备（优先首选设备，其次系统当前路由/默认设备）。 */
    val activeDevice: StateFlow<AudioOutputDevice?>

    /** 当前蓝牙设备协商的编解码器信息（无蓝牙或未授权读取时为 null）。 */
    val bluetoothCodec: StateFlow<BluetoothCodecInfo?>

    /** 热插拔、活跃设备切换与蓝牙编解码器变更事件流。 */
    val events: SharedFlow<AudioOutputEvent>

    /** 用户当前配置的首选输出设备 ID（空串表示跟随系统）。 */
    val preferredDeviceId: StateFlow<String>

    /** 主动刷新输出设备列表与蓝牙状态。 */
    fun refresh()

    /** 设置首选输出设备 ID（空串清除首选并跟随系统默认）。 */
    fun setPreferredDevice(deviceId: String)

    /** 启动系统监听（幂等）。 */
    fun start()

    /** 停止监听并释放系统回调（幂等）。 */
    fun stop()
}

/** 无设备监听能力的默认空实现（用于测试或 Web/WASM 平台）。 */
object NoOpAudioOutputMonitor : AudioOutputMonitor {
    override val devices: StateFlow<List<AudioOutputDevice>> = MutableStateFlow(emptyList())
    override val activeDevice: StateFlow<AudioOutputDevice?> = MutableStateFlow(null)
    override val bluetoothCodec: StateFlow<BluetoothCodecInfo?> = MutableStateFlow(null)
    override val events: SharedFlow<AudioOutputEvent> = MutableSharedFlow()
    override val preferredDeviceId: StateFlow<String> = MutableStateFlow("")
    override fun refresh() {}
    override fun setPreferredDevice(deviceId: String) {}
    override fun start() {}
    override fun stop() {}
}

expect fun createAudioOutputMonitor(context: PlatformContext): AudioOutputMonitor
