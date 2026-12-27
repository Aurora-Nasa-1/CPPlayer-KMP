package cp.player.core.playback

import cp.player.core.util.monotonicTimeNanos
import cp.player.core.util.platformSynchronized

/**
 * Negotiated UAC2 USB playback format sent to Rust before opening a track.
 */
internal data class UsbNegotiatedFormat(
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
    val isDop: Boolean,
    val isNativeDsd: Boolean,
)

/**
 * Pure format negotiation logic for Android UAC2 USB exclusive mode.
 *
 * Resolves the best initial sample rate, bit depth, channel count, and DSD transport flags
 * from actual engine format > cached format > provider metadata hint > URL hint, while
 * honoring user overrides ([FlickEngineToggles.resamplerTargetRate], [FlickEngineToggles.usbBitDepth],
 * and [FlickEngineToggles.dsdMode]).
 */
internal object UsbFormatNegotiator {

    private const val DEFAULT_SAMPLE_RATE_HZ = 44_100
    private const val DEFAULT_BIT_DEPTH = 24
    private const val DEFAULT_CHANNELS = 2

    fun negotiate(
        url: String,
        actualFormat: AudioFormatInfo?,
        cachedFormat: AudioFormatInfo?,
        hintFormat: AudioFormatInfo?,
        dsdMode: Int,
        resamplerTargetRateHz: Int,
        usbBitDepthOverride: Int,
    ): UsbNegotiatedFormat {
        val base = actualFormat ?: cachedFormat ?: hintFormat
        val codecLower = base?.codecName?.lowercase().orEmpty()
        val pathLower = url.substringBefore('?').lowercase()
        val isDsd = codecLower.contains("dsd") ||
            codecLower.contains("dsf") ||
            codecLower.contains("dff") ||
            pathLower.endsWith(".dsf") ||
            pathLower.endsWith(".dff")

        val isDop = isDsd && dsdMode == FlickEngineSettings.DSD_MODE_DOP
        val isNativeDsd = isDsd && dsdMode == FlickEngineSettings.DSD_MODE_NATIVE
        val isDsdPassthrough = isDop || isNativeDsd

        val sourceRate = (base?.sampleRate?.takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE_HZ)
            .coerceAtLeast(8_000)
        val effectiveRate = if (!isDsdPassthrough && resamplerTargetRateHz > 0) {
            resamplerTargetRateHz.coerceAtLeast(8_000)
        } else {
            sourceRate
        }

        val sourceBits = (base?.bitDepth?.takeIf { it > 0 } ?: DEFAULT_BIT_DEPTH)
            .coerceIn(16, 32)
        val effectiveBits = when {
            isDop -> 24
            isNativeDsd -> 32
            usbBitDepthOverride in listOf(16, 24, 32) -> usbBitDepthOverride
            else -> sourceBits
        }

        val channels = (base?.channels?.takeIf { it > 0 } ?: DEFAULT_CHANNELS).coerceIn(1, 8)
        return UsbNegotiatedFormat(
            sampleRate = effectiveRate,
            bitDepth = effectiveBits,
            channels = channels,
            isDop = isDop,
            isNativeDsd = isNativeDsd,
        )
    }
}

/**
 * Planned software + hardware volume actions for a given volume/duck/mode snapshot.
 */
internal data class UsbVolumePlan(
    val softwareVolume: Float,
    val hardwareVolume: Double?,
    val hardwareMute: Boolean?,
)

/**
 * Computes exact software vs UAC2 Feature Unit hardware volume routing.
 *
 * - When USB direct is NOT active: always route through software volume and never leave
 *   software stuck at `1.0f` after falling back from hardware volume control.
 * - When USB direct IS active:
 *   - [FlickEngineSettings.USB_VOLUME_MODE_FIXED_MAX]: keep software at `1.0f` (or duck gain if ducking)
 *     and push hardware volume to `1.0` for bit-perfect output.
 *   - [FlickEngineSettings.USB_VOLUME_MODE_AUTO_HARDWARE]: if DAC supports UAC2 hardware volume,
 *     keep software at `1.0f` (bit-perfect!) and drive hardware volume with `effectiveVolume`;
 *     otherwise fall back smoothly to software volume.
 *   - [FlickEngineSettings.USB_VOLUME_MODE_SOFTWARE]: keep hardware volume at `1.0` (if supported,
 *     so it doesn't stay attenuated from a prior mode) and drive software volume with `effectiveVolume`.
 */
internal fun resolveUsbVolumePlan(
    usbDirectActive: Boolean,
    userVolume: Float,
    duckGain: Float,
    volumeMode: Int,
    hardwareVolumeSupported: Boolean,
    hardwareMuteEnabled: Boolean,
): UsbVolumePlan {
    val clampedUser = userVolume.coerceIn(0f, 1f)
    val clampedDuck = duckGain.coerceIn(0f, 1f)
    val effective = (clampedUser * clampedDuck).coerceIn(0f, 1f)

    if (!usbDirectActive) {
        return UsbVolumePlan(
            softwareVolume = effective,
            hardwareVolume = null,
            hardwareMute = null,
        )
    }

    return when (volumeMode) {
        FlickEngineSettings.USB_VOLUME_MODE_FIXED_MAX -> UsbVolumePlan(
            softwareVolume = if (clampedDuck < 0.999f) clampedDuck else 1.0f,
            hardwareVolume = if (hardwareVolumeSupported) 1.0 else null,
            hardwareMute = hardwareMuteEnabled,
        )
        FlickEngineSettings.USB_VOLUME_MODE_AUTO_HARDWARE -> {
            if (hardwareVolumeSupported) {
                UsbVolumePlan(
                    softwareVolume = 1.0f,
                    hardwareVolume = effective.toDouble(),
                    hardwareMute = hardwareMuteEnabled,
                )
            } else {
                UsbVolumePlan(
                    softwareVolume = effective,
                    hardwareVolume = null,
                    hardwareMute = hardwareMuteEnabled,
                )
            }
        }
        else -> UsbVolumePlan(
            softwareVolume = effective,
            hardwareVolume = if (hardwareVolumeSupported) 1.0 else null,
            hardwareMute = hardwareMuteEnabled,
        )
    }
}

/**
 * Classifies Rust/libusb/UAC2 transport errors that happen on picky DACs or sudden unplugs,
 * distinguishing them from media URL/codec/network errors.
 */
internal fun isUsbTransportErrorMessage(message: String?): Boolean {
    val text = message?.lowercase().orEmpty()
    if (text.isEmpty()) return false
    return listOf(
        "libusb",
        "uac2",
        "uac ",
        "direct usb",
        "usb audio",
        "usb dac",
        "usb device",
        "usb transfer",
        "usb stream",
        "usb open",
        "isochronous",
        "no_device",
        "no such device",
        "claim interface",
        "detach kernel",
        "endpoint",
        "pipe error",
        "ebadf",
        "enodev",
    ).any(text::contains)
}

/**
 * Distinguishes self-induced Linux `snd-usb-audio` kernel driver unbind/rebind events from
 * genuine physical USB DAC unplug/replug events.
 *
 * ### Why this exists
 * When our own app claims a USB audio interface via `UsbDeviceConnection.claimInterface(iface, true)`
 * or `libusb_detach_kernel_driver`, the Linux kernel unbinds `snd-usb-audio`, causing Android's
 * `AudioService` to broadcast `AudioDeviceCallback.onAudioDevicesRemoved(TYPE_USB_*)` and often
 * `AudioManager.ACTION_AUDIO_BECOMING_NOISY` even though the DAC is still physically plugged in.
 * Treating those broadcasts as a physical unplug pauses playback and closes the USB fd, which
 * makes `snd-usb-audio` re-attach (`onAudioDevicesAdded`), triggering the 3-second auto-resume
 * and looping endlessly.
 */
internal class UsbEventGuard(
    private val claimGraceMs: Long = DEFAULT_CLAIM_GRACE_MS,
    private val releaseGraceMs: Long = DEFAULT_RELEASE_GRACE_MS,
    private val clockMs: () -> Long = { monotonicTimeNanos() / 1_000_000L },
) {
    companion object {
        const val DEFAULT_CLAIM_GRACE_MS = 2_500L
        const val DEFAULT_RELEASE_GRACE_MS = 1_800L
    }

    private val lock = Any()
    private var claimingDeviceName: String? = null
    private var claimedDeviceName: String? = null
    private var lastClaimAtMs: Long = Long.MIN_VALUE
    private var lastReleaseAtMs: Long = Long.MIN_VALUE
    private var lastReleasedDeviceName: String? = null

    fun onClaimStarted(deviceName: String) = platformSynchronized(lock) {
        claimingDeviceName = deviceName
        lastClaimAtMs = clockMs()
    }

    fun onClaimFinished(deviceName: String, succeeded: Boolean) = platformSynchronized(lock) {
        if (claimingDeviceName == deviceName) {
            claimingDeviceName = null
        }
        if (succeeded) {
            claimedDeviceName = deviceName
            lastClaimAtMs = clockMs()
        } else {
            if (claimedDeviceName == deviceName) {
                claimedDeviceName = null
            }
            lastReleaseAtMs = clockMs()
            lastReleasedDeviceName = deviceName
        }
    }

    fun onReleased(deviceName: String? = null) = platformSynchronized(lock) {
        val prev = deviceName ?: claimedDeviceName ?: claimingDeviceName
        claimingDeviceName = null
        claimedDeviceName = null
        if (prev != null) {
            lastReleasedDeviceName = prev
            lastReleaseAtMs = clockMs()
        }
    }

    fun activeTargetDeviceName(): String? = platformSynchronized(lock) {
        claimingDeviceName ?: claimedDeviceName
    }

    fun isClaimingOrClaimed(): Boolean = platformSynchronized(lock) {
        claimingDeviceName != null || claimedDeviceName != null
    }

    /**
     * Returns `true` if `AudioDeviceCallback.onAudioDevicesRemoved(USB)` should be ignored
     * because WE are claiming/holding that USB device and [isPhysicallyPresent] confirms it is
     * still attached on the USB bus (`UsbManager.deviceList`).
     */
    fun shouldIgnoreAudioDeviceRemoved(isPhysicallyPresent: (String) -> Boolean): Boolean {
        val target = platformSynchronized(lock) {
            val active = claimingDeviceName ?: claimedDeviceName
            if (active != null) {
                active
            } else {
                val now = clockMs()
                if (lastClaimAtMs != Long.MIN_VALUE && (now - lastClaimAtMs) in 0L..claimGraceMs) {
                    lastReleasedDeviceName
                } else {
                    null
                }
            }
        } ?: return false
        return isPhysicallyPresent(target)
    }

    /**
     * Returns `true` if `ACTION_AUDIO_BECOMING_NOISY` should be ignored because USB exclusive
     * mode is actively claiming or streaming to a physically connected USB DAC.
     */
    fun shouldIgnoreBecomingNoisy(
        usbDirectActive: Boolean,
        isPhysicallyPresent: (String) -> Boolean,
    ): Boolean {
        val (target, withinGrace) = platformSynchronized(lock) {
            val now = clockMs()
            val grace = lastClaimAtMs != Long.MIN_VALUE && (now - lastClaimAtMs) in 0L..claimGraceMs
            (claimingDeviceName ?: claimedDeviceName) to grace
        }
        if (target == null) return false
        if (!isPhysicallyPresent(target)) return false
        return usbDirectActive || withinGrace || isClaimingOrClaimed()
    }

    /**
     * Returns `true` if `AudioDeviceCallback.onAudioDevicesAdded(USB)` is merely the Linux kernel
     * re-binding `snd-usb-audio` right after our own [onReleased] call (not a physical replug).
     */
    fun isRecentSelfRelease(): Boolean = platformSynchronized(lock) {
        val now = clockMs()
        claimedDeviceName == null &&
            claimingDeviceName == null &&
            lastReleaseAtMs != Long.MIN_VALUE &&
            (now - lastReleaseAtMs) in 0L..releaseGraceMs
    }

    fun reset() = platformSynchronized(lock) {
        claimingDeviceName = null
        claimedDeviceName = null
        lastClaimAtMs = Long.MIN_VALUE
        lastReleaseAtMs = Long.MIN_VALUE
        lastReleasedDeviceName = null
    }
}
