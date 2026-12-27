package cp.player.core.playback

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsbExclusivePolicyTest {

    // ---- UsbFormatNegotiator ----

    @Test
    fun `format negotiator prefers actual over cached over hint and defaults to 44100`() {
        val fromDefault = UsbFormatNegotiator.negotiate(
            url = "https://cdn.example.com/track.flac",
            actualFormat = null,
            cachedFormat = null,
            hintFormat = null,
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
            resamplerTargetRateHz = 0,
            usbBitDepthOverride = 0,
        )
        assertEquals(UsbNegotiatedFormat(44_100, 24, 2, isDop = false, isNativeDsd = false), fromDefault)

        val fromHint = UsbFormatNegotiator.negotiate(
            url = "https://cdn.example.com/hires.flac",
            actualFormat = null,
            cachedFormat = null,
            hintFormat = AudioFormatInfo(codecName = "FLAC", sampleRate = 96_000, bitDepth = 24, channels = 2),
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
            resamplerTargetRateHz = 0,
            usbBitDepthOverride = 0,
        )
        assertEquals(96_000, fromHint.sampleRate)
        assertEquals(24, fromHint.bitDepth)

        val fromActual = UsbFormatNegotiator.negotiate(
            url = "https://cdn.example.com/hires.flac",
            actualFormat = AudioFormatInfo(codecName = "FLAC", sampleRate = 192_000, bitDepth = 24, channels = 2),
            cachedFormat = AudioFormatInfo(codecName = "FLAC", sampleRate = 48_000, bitDepth = 16, channels = 2),
            hintFormat = AudioFormatInfo(codecName = "FLAC", sampleRate = 96_000, bitDepth = 24, channels = 2),
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
            resamplerTargetRateHz = 0,
            usbBitDepthOverride = 0,
        )
        assertEquals(192_000, fromActual.sampleRate)
    }

    @Test
    fun `format negotiator honors resampler target rate and usb bit depth override for PCM but preserves DSD passthrough`() {
        val pcmOverridden = UsbFormatNegotiator.negotiate(
            url = "/music/song.flac",
            actualFormat = AudioFormatInfo(codecName = "FLAC", sampleRate = 44_100, bitDepth = 16, channels = 2),
            cachedFormat = null,
            hintFormat = null,
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
            resamplerTargetRateHz = 192_000,
            usbBitDepthOverride = 32,
        )
        assertEquals(192_000, pcmOverridden.sampleRate)
        assertEquals(32, pcmOverridden.bitDepth)
        assertFalse(pcmOverridden.isDop)
        assertFalse(pcmOverridden.isNativeDsd)

        val dop = UsbFormatNegotiator.negotiate(
            url = "/music/album.dsf?token=123",
            actualFormat = AudioFormatInfo(codecName = "DSD64", sampleRate = 176_400, bitDepth = 1, channels = 2),
            cachedFormat = null,
            hintFormat = null,
            dsdMode = FlickEngineSettings.DSD_MODE_DOP,
            resamplerTargetRateHz = 96_000,
            usbBitDepthOverride = 16,
        )
        assertEquals(176_400, dop.sampleRate)
        assertEquals(24, dop.bitDepth)
        assertTrue(dop.isDop)
        assertFalse(dop.isNativeDsd)

        val nativeDsd = UsbFormatNegotiator.negotiate(
            url = "/music/album.dff",
            actualFormat = null,
            cachedFormat = null,
            hintFormat = AudioFormatInfo(codecName = "DSD", sampleRate = 352_800, bitDepth = 1, channels = 2),
            dsdMode = FlickEngineSettings.DSD_MODE_NATIVE,
            resamplerTargetRateHz = 48_000,
            usbBitDepthOverride = 16,
        )
        assertEquals(352_800, nativeDsd.sampleRate)
        assertEquals(32, nativeDsd.bitDepth)
        assertFalse(nativeDsd.isDop)
        assertTrue(nativeDsd.isNativeDsd)
    }

    // ---- resolveUsbVolumePlan ----

    @Test
    fun `volume plan uses hardware volume with bit-perfect software 1_0 when supported and falls back safely`() {
        val hwSupported = resolveUsbVolumePlan(
            usbDirectActive = true,
            userVolume = 0.35f,
            duckGain = 1.0f,
            volumeMode = FlickEngineSettings.USB_VOLUME_MODE_AUTO_HARDWARE,
            hardwareVolumeSupported = true,
            hardwareMuteEnabled = false,
        )
        assertEquals(1.0f, hwSupported.softwareVolume, 1e-5f)
        assertEquals(0.35, hwSupported.hardwareVolume!!, 1e-4)
        assertEquals(false, hwSupported.hardwareMute)

        val hwUnsupported = resolveUsbVolumePlan(
            usbDirectActive = true,
            userVolume = 0.35f,
            duckGain = 0.5f,
            volumeMode = FlickEngineSettings.USB_VOLUME_MODE_AUTO_HARDWARE,
            hardwareVolumeSupported = false,
            hardwareMuteEnabled = true,
        )
        assertEquals(0.175f, hwUnsupported.softwareVolume, 1e-5f)
        assertNull(hwUnsupported.hardwareVolume)
        assertEquals(true, hwUnsupported.hardwareMute)

        val fixedMax = resolveUsbVolumePlan(
            usbDirectActive = true,
            userVolume = 0.2f,
            duckGain = 1.0f,
            volumeMode = FlickEngineSettings.USB_VOLUME_MODE_FIXED_MAX,
            hardwareVolumeSupported = true,
            hardwareMuteEnabled = false,
        )
        assertEquals(1.0f, fixedMax.softwareVolume, 1e-5f)
        assertEquals(1.0, fixedMax.hardwareVolume!!, 1e-5)

        val softwareMode = resolveUsbVolumePlan(
            usbDirectActive = true,
            userVolume = 0.4f,
            duckGain = 1.0f,
            volumeMode = FlickEngineSettings.USB_VOLUME_MODE_SOFTWARE,
            hardwareVolumeSupported = true,
            hardwareMuteEnabled = false,
        )
        assertEquals(0.4f, softwareMode.softwareVolume, 1e-5f)
        assertEquals(1.0, softwareMode.hardwareVolume!!, 1e-5)

        // When leaving USB direct (fallback to AAudio / speaker), software volume MUST immediately restore user volume.
        val afterFallback = resolveUsbVolumePlan(
            usbDirectActive = false,
            userVolume = 0.25f,
            duckGain = 1.0f,
            volumeMode = FlickEngineSettings.USB_VOLUME_MODE_AUTO_HARDWARE,
            hardwareVolumeSupported = true,
            hardwareMuteEnabled = false,
        )
        assertEquals(0.25f, afterFallback.softwareVolume, 1e-5f)
        assertNull(afterFallback.hardwareVolume)
        assertNull(afterFallback.hardwareMute)
    }

    // ---- UsbEventGuard ----

    @Test
    fun `event guard suppresses self-induced ALSA removal and becoming noisy while physical device stays present`() {
        var now = 10_000L
        val guard = UsbEventGuard(clockMs = { now })
        val dev = "/dev/bus/usb/001/002"
        var physicallyAttached = true

        guard.onClaimStarted(dev)
        assertTrue(guard.shouldIgnoreAudioDeviceRemoved { it == dev && physicallyAttached })
        assertTrue(guard.shouldIgnoreBecomingNoisy(usbDirectActive = false) { it == dev && physicallyAttached })

        now = 10_300L
        guard.onClaimFinished(dev, succeeded = true)
        assertTrue(guard.shouldIgnoreAudioDeviceRemoved { it == dev && physicallyAttached })
        assertTrue(guard.shouldIgnoreBecomingNoisy(usbDirectActive = true) { it == dev && physicallyAttached })

        // Genuine physical unplug: device disappears from UsbManager.deviceList -> MUST NOT ignore!
        now = 15_000L
        physicallyAttached = false
        assertFalse(guard.shouldIgnoreAudioDeviceRemoved { it == dev && physicallyAttached })
        assertFalse(guard.shouldIgnoreBecomingNoisy(usbDirectActive = true) { it == dev && physicallyAttached })
    }

    @Test
    fun `event guard suppresses kernel reattach right after release but allows later physical plug`() {
        var now = 20_000L
        val guard = UsbEventGuard(clockMs = { now })
        val dev = "/dev/bus/usb/001/003"

        guard.onClaimStarted(dev)
        guard.onClaimFinished(dev, succeeded = true)
        now = 21_000L
        guard.onReleased(dev)

        now = 21_400L
        assertTrue(guard.isRecentSelfRelease())

        now = 23_500L
        assertFalse(guard.isRecentSelfRelease())
    }

    @Test
    fun `transport error classifier matches libusb and uac2 failures without matching generic http errors`() {
        assertTrue(isUsbTransportErrorMessage("libusb_submit_transfer failed: LIBUSB_ERROR_NO_DEVICE"))
        assertTrue(isUsbTransportErrorMessage("UAC2 isochronous stream stalled on endpoint 0x01"))
        assertTrue(isUsbTransportErrorMessage("Direct USB open failed: claim interface busy"))
        assertFalse(isUsbTransportErrorMessage("HTTP 403 Forbidden"))
        assertFalse(isUsbTransportErrorMessage("Failed to decode MP3 frame"))
    }

    // ---- Source-level contract checks for Android USB exclusive stability ----

    @Test
    fun `android usb exclusive source contracts remain intact`() {
        val lifecycleSrc = readSource("src/androidMain/kotlin/cp/player/core/playback/flick/AndroidAudioLifecycleManager.kt")
        val releaseBlock = lifecycleSrc
            .substringAfter("fun releaseUsbDevice(shutdownEngine: Boolean = false)")
            .substringBefore("fun releaseUsbRegistrationIfFallback()")
        val stopIdx = releaseBlock.indexOf("RustEngine.stop()")
        val waitIdx = releaseBlock.indexOf("RustEngine.waitDirectUsbSessionStopped(")
        val shutdownIdx = releaseBlock.indexOf("RustEngine.shutdownEngine()")
        val closeIdx = releaseBlock.indexOf("usbConnection?.close()")
        assertTrue(stopIdx in 0 until waitIdx, "releaseUsbDevice 必须先 RustEngine.stop() 再 waitDirectUsbSessionStopped")
        assertTrue(waitIdx in 0 until shutdownIdx, "releaseUsbDevice 必须在 wait 后执行 shutdownEngine")
        assertTrue(shutdownIdx in 0 until closeIdx, "releaseUsbDevice 必须在停止/关闭原生引擎后再 close USB fd")

        val registerBlock = lifecycleSrc.substringAfter("private fun tryRegisterUsbDevice(")
        assertTrue(
            registerBlock.indexOf("eventGuard.onClaimStarted(") in 0 until registerBlock.indexOf("conn.claimInterface("),
            "必须在 claimInterface 剥离内核驱动前先置位 eventGuard.onClaimStarted",
        )
        assertTrue(
            registerBlock.contains("detachedInterfaceIds.add(usbInterface.id)"),
            "必须按 interface.id 去重剥离内核驱动，避免多 altSetting 重复 claim/release",
        )

        val playerSrc = readSource("src/androidMain/kotlin/cp/player/core/playback/flick/FlickPlatformPlayer.kt")
        val finalizeBlock = playerSrc
            .substringAfter("private fun finalizeOpenedTrackLocked(")
            .substringBefore("private fun scheduleUsbActivationVerification(")
        assertFalse(
            finalizeBlock.contains("releaseUsbRegistrationIfFallback()"),
            "finalizeOpenedTrackLocked 不得在 nativePlay 刚返回时就同步误杀 USB fd，必须走异步核验",
        )
        assertTrue(
            finalizeBlock.contains("scheduleUsbActivationVerification("),
            "finalizeOpenedTrackLocked 必须调度异步 USB 激活核验",
        )

        val managerSrc = readSource("src/androidMain/kotlin/cp/player/core/playback/flick/FlickEngineManager.kt")
        assertTrue(managerSrc.contains("isSelfInducedBecomingNoisy()"))
        assertTrue(managerSrc.contains("isSelfInducedUsbRemoval()"))
        assertTrue(managerSrc.contains("isRecentSelfRelease()"))

        val filterXml = File(projectRoot(), "app-android/src/main/res/xml/usb_device_filter.xml").readText()
        assertTrue(filterXml.contains("""class="1""""))
        assertFalse(filterXml.contains("""class="0""""), "usb_device_filter.xml 不得包含 class=\"0\"，否则会误拦截键鼠/U盘")
    }

    private fun readSource(relativeInCore: String): String =
        File(coreDir(), relativeInCore).readText()

    private fun coreDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "src/androidMain").exists()) cwd else File(cwd, "core")
    }

    private fun projectRoot(): File {
        val core = coreDir()
        return if (File(core, "app-android").exists()) core else core.parentFile
    }
}
