package cp.player.core.playback.flick

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import cp.player.core.monitor.AppLog

/**
 * Android 14+ (API 34–37.1) 系统级 USB DAC Bit-Perfect Mixer 控制器。
 *
 * 在以下场景作为标准系统混音兼容路径工作：
 * 1. UAC2 raw libusb 独占不可用（例如未授予 USB 权限、设备不支持内核驱动剥离或打开失败）时；
 * 2. 用户在 FlickEngine 下关闭硬件独占，但仍连接支持 `MIXER_BEHAVIOR_BIT_PERFECT` 的 USB DAC 时。
 *
 * ⚠️ 进入 raw UAC2 独占前、暂停/停止/切回 Media3/拔出 USB 时必须调用 [clear]，
 * 避免系统 HAL 混音偏好残留影响其它应用或与 libusb 抢占声卡。
 */
internal class AndroidBitPerfectMixer(
    private val audioManager: AudioManager?,
) {
    companion object {
        private const val TAG = "AndroidBitPerfectMixer"
    }

    private var appliedDeviceId: Int? = null
    private var appliedDevice: AudioDeviceInfo? = null

    private val mediaAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    @Synchronized
    fun isApplied(): Boolean = appliedDeviceId != null

    @Synchronized
    fun applyIfSupported(
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
        preferredDeviceId: String? = null,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val am = audioManager ?: return false
        return applyApi34(am, sampleRate, bitDepth, channels, preferredDeviceId)
    }

    @Synchronized
    fun clear() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            appliedDeviceId = null
            appliedDevice = null
            return
        }
        val am = audioManager
        val prevDevice = appliedDevice
        appliedDeviceId = null
        appliedDevice = null
        if (am != null && prevDevice != null) {
            clearApi34(am, prevDevice)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun applyApi34(
        am: AudioManager,
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
        preferredDeviceId: String? = null,
    ): Boolean {
        val targetDevice = findUsbAudioOutputDevice(am, preferredDeviceId)
        if (targetDevice == null) {
            clear()
            return false
        }

        if (appliedDeviceId != null && appliedDeviceId != targetDevice.id) {
            appliedDevice?.let { clearApi34(am, it) }
            appliedDeviceId = null
            appliedDevice = null
        }

        val supported = runCatching { am.getSupportedMixerAttributes(targetDevice) }
            .onFailure { Log.d(TAG, "getSupportedMixerAttributes failed: ${it.message}") }
            .getOrNull()
            .orEmpty()

        val chosen = selectBestBitPerfectAttributes(
            candidates = supported,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels,
        ) ?: run {
            AppLog.usb(
                AppLog.Level.DEBUG,
                TAG,
                "Bit-Perfect mixer skipped: no matching attributes for ${sampleRate}Hz/${bitDepth}bit/${channels}ch on '${targetDevice.productName}'",
                "candidates=${supported.size}",
            )
            return false
        }

        val currentPreferred = runCatching {
            am.getPreferredMixerAttributes(mediaAttributes, targetDevice)
        }.getOrNull()
        if (currentPreferred == chosen) {
            appliedDeviceId = targetDevice.id
            appliedDevice = targetDevice
            AppLog.usb(
                AppLog.Level.DEBUG,
                TAG,
                "Bit-Perfect mixer already active on '${targetDevice.productName}' (${chosen.format.sampleRate}Hz)",
            )
            return true
        }

        val ok = runCatching {
            am.setPreferredMixerAttributes(mediaAttributes, targetDevice, chosen)
        }.onFailure {
            Log.w(TAG, "setPreferredMixerAttributes failed on ${targetDevice.productName}: ${it.message}")
            AppLog.usb(AppLog.Level.WARN, TAG, "setPreferredMixerAttributes failed on '${targetDevice.productName}'", throwable = it)
        }.getOrDefault(false)

        if (ok) {
            appliedDeviceId = targetDevice.id
            appliedDevice = targetDevice
            Log.i(
                TAG,
                "Applied Bit-Perfect mixer on '${targetDevice.productName}' " +
                    "(rate=${chosen.format.sampleRate}, encoding=${chosen.format.encoding}, ch=${chosen.format.channelCount})",
            )
            AppLog.usb(
                AppLog.Level.INFO,
                TAG,
                "Applied Bit-Perfect mixer on '${targetDevice.productName}' (${chosen.format.sampleRate}Hz, enc=${chosen.format.encoding}, ch=${chosen.format.channelCount})",
            )
        }
        return ok
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun clearApi34(am: AudioManager, device: AudioDeviceInfo) {
        runCatching {
            am.clearPreferredMixerAttributes(mediaAttributes, device)
            AppLog.usb(AppLog.Level.DEBUG, TAG, "Cleared Bit-Perfect mixer on '${device.productName}'")
        }.onFailure {
            Log.d(TAG, "clearPreferredMixerAttributes failed: ${it.message}")
            AppLog.usb(AppLog.Level.DEBUG, TAG, "clearPreferredMixerAttributes failed on '${device.productName}'", throwable = it)
        }
    }

    private fun findUsbAudioOutputDevice(am: AudioManager, preferredDeviceId: String? = null): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val devices = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return null
        val usbDevices = devices.filter { info ->
            info.isSink && when (info.type) {
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_ACCESSORY -> true
                else -> false
            }
        }
        if (usbDevices.isEmpty()) return null
        val pref = preferredDeviceId?.trim().orEmpty()
        if (pref.isNotEmpty()) {
            usbDevices.firstOrNull { it.id.toString() == pref }?.let { return it }
            usbDevices.firstOrNull {
                val pName = it.productName?.toString().orEmpty()
                pName.isNotBlank() && pref.contains(pName.trim().lowercase())
            }?.let { return it }
        }
        return usbDevices.firstOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun selectBestBitPerfectAttributes(
        candidates: List<AudioMixerAttributes>,
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
    ): AudioMixerAttributes? {
        val bitPerfect = candidates.filter {
            it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        }
        if (bitPerfect.isEmpty()) return null

        val targetRate = sampleRate.takeIf { it > 0 } ?: 48_000
        val rateMatches = bitPerfect.filter { it.format.sampleRate == targetRate }
        if (rateMatches.isEmpty()) return null

        val targetChannels = channels.coerceAtLeast(1)
        return rateMatches.minWithOrNull(
            compareBy<AudioMixerAttributes>(
                { if (it.format.channelCount == targetChannels) 0 else if (it.format.channelCount >= 2) 1 else 2 },
                { encodingRank(it.format.encoding, bitDepth) },
            ),
        )
    }

    private fun encodingRank(encoding: Int, requestedBitDepth: Int): Int = when {
        requestedBitDepth >= 32 -> when (encoding) {
            AudioFormat.ENCODING_PCM_32BIT -> 0
            AudioFormat.ENCODING_PCM_FLOAT -> 1
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 2
            AudioFormat.ENCODING_PCM_16BIT -> 3
            else -> 4
        }
        requestedBitDepth == 24 -> when (encoding) {
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 0
            AudioFormat.ENCODING_PCM_32BIT -> 1
            AudioFormat.ENCODING_PCM_FLOAT -> 2
            AudioFormat.ENCODING_PCM_16BIT -> 3
            else -> 4
        }
        else -> when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 0
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 1
            AudioFormat.ENCODING_PCM_32BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT -> 3
            else -> 4
        }
    }
}
