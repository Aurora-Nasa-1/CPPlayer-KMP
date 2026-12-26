package cp.player.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AudioSignalPathTest {

    @Test
    fun `classifies bit-perfect vs resampled vs dsp vs bluetooth paths`() {
        val flac96 = AudioFormatInfo(codecName = "FLAC", sampleRate = 96_000, bitDepth = 24, channels = 2)
        val dac = AudioOutputDevice(
            id = "dac",
            profileKey = "usb:dac",
            name = "USB DAC",
            type = AudioOutputDeviceType.USB_DAC,
        )

        val bitPerfect = buildAudioSignalPath(
            formatInfo = flac96,
            engineName = "FlickEngine",
            isExclusive = true,
            isUsbDirect = true,
            isBitPerfectMixer = false,
            activeDevice = dac,
            effectConfig = AudioEffectConfig.OFF,
            resamplerTargetRateHz = 0,
            resamplerAlgorithm = FlickEngineSettings.RESAMPLER_ALGO_AUTO,
            dsdMode = FlickEngineSettings.DSD_MODE_NATIVE,
            usbClockVerified = true,
        )
        assertEquals(SignalPathQuality.BIT_PERFECT, bitPerfect.quality)
        assertFalse(bitPerfect.isResampled)
        assertEquals(true, bitPerfect.usbClockVerified)

        val resampled = buildAudioSignalPath(
            formatInfo = flac96,
            engineName = "FlickEngine",
            isExclusive = true,
            isUsbDirect = true,
            isBitPerfectMixer = false,
            activeDevice = dac,
            effectConfig = AudioEffectConfig.OFF,
            resamplerTargetRateHz = 48_000,
            resamplerAlgorithm = FlickEngineSettings.RESAMPLER_ALGO_R8BRAIN,
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
        )
        assertEquals(SignalPathQuality.RESAMPLED, resampled.quality)
        assertTrue(resampled.isResampled)

        val withDsp = buildAudioSignalPath(
            formatInfo = flac96,
            engineName = "FlickEngine",
            isExclusive = false,
            isUsbDirect = false,
            isBitPerfectMixer = false,
            activeDevice = dac,
            effectConfig = AudioEffectConfig(
                enabled = true,
                equalizer = EqualizerConfig(enabled = true),
            ),
            resamplerTargetRateHz = 0,
            resamplerAlgorithm = FlickEngineSettings.RESAMPLER_ALGO_AUTO,
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
        )
        assertEquals(SignalPathQuality.ENHANCED_DSP, withDsp.quality)
        assertTrue(withDsp.activeDspNodes.any { it.startsWith("PEQ") })

        val btLdac = AudioOutputDevice(
            id = "bt1",
            profileKey = "bt:1",
            name = "XM5",
            type = AudioOutputDeviceType.BLUETOOTH_HEADPHONES,
            bluetoothCodec = BluetoothCodecInfo("LDAC", 96_000, 24, 990),
        )
        val btHiResPath = buildAudioSignalPath(
            formatInfo = flac96,
            engineName = "Media3 ExoPlayer",
            isExclusive = false,
            isUsbDirect = false,
            isBitPerfectMixer = false,
            activeDevice = btLdac,
            effectConfig = AudioEffectConfig.OFF,
            resamplerTargetRateHz = 0,
            resamplerAlgorithm = FlickEngineSettings.RESAMPLER_ALGO_AUTO,
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
        )
        assertEquals(SignalPathQuality.BLUETOOTH_HIRES, btHiResPath.quality)

        val btAac = btLdac.copy(bluetoothCodec = BluetoothCodecInfo("AAC", 44_100, 16, 256))
        val btLossyPath = buildAudioSignalPath(
            formatInfo = flac96,
            engineName = "Media3 ExoPlayer",
            isExclusive = false,
            isUsbDirect = false,
            isBitPerfectMixer = false,
            activeDevice = btAac,
            effectConfig = AudioEffectConfig.OFF,
            resamplerTargetRateHz = 0,
            resamplerAlgorithm = FlickEngineSettings.RESAMPLER_ALGO_AUTO,
            dsdMode = FlickEngineSettings.DSD_MODE_AUTO,
        )
        assertEquals(SignalPathQuality.BLUETOOTH_LOSSY, btLossyPath.quality)
        assertTrue(btLossyPath.isResampled)
    }

    @Test
    fun `headroom estimator detects clipping risk and recommends safe negative preamp`() {
        val boosted = AudioEffectConfig(
            enabled = true,
            preampDb = 0f,
            equalizer = EqualizerConfig(
                enabled = true,
                bands = listOf(EqBand(gainDb = 6f, frequencyHz = 100f, q = 1.0f)),
            ),
        )
        val risk = AudioHeadroomEstimator.estimate(boosted)
        assertTrue(risk.clippingRisk)
        assertTrue(risk.maxEqBoostDb >= 5.5f)
        assertTrue(risk.recommendedPreampDb <= -6.0f)

        val compensated = boosted.copy(preampDb = risk.recommendedPreampDb)
        val safe = AudioHeadroomEstimator.estimate(compensated)
        assertFalse(safe.clippingRisk)
    }
}
