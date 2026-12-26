package cp.player.core.playback

import cp.player.core.util.SettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class InMemorySettingsStorage : SettingsStorage {
    private val map = LinkedHashMap<String, String>()
    override fun getString(key: String, default: String?): String? = map[key] ?: default
    override fun putString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
    override fun remove(key: String) {
        map.remove(key)
    }
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun clear() = map.clear()
}

class AudioOutputModelsTest {

    @Test
    fun `bluetooth codec summary and hi-res detection`() {
        val ldac = BluetoothCodecInfo(
            codecName = "LDAC",
            sampleRateHz = 96_000,
            bitDepth = 24,
            bitrateKbps = 990,
            qualityMode = "Best Quality",
        )
        assertTrue(ldac.isHiResBluetooth)
        assertEquals("LDAC · 96kHz · 24bit · 990kbps · Best Quality", ldac.summaryLabel)

        val sbc = BluetoothCodecInfo(
            codecName = "SBC",
            sampleRateHz = 44_100,
            bitDepth = 16,
            bitrateKbps = 328,
        )
        assertFalse(sbc.isHiResBluetooth)
        assertEquals("SBC · 44.1kHz · 16bit · 328kbps", sbc.summaryLabel)
    }

    @Test
    fun `device type helpers classify headphones speakers and bluetooth correctly`() {
        assertTrue(AudioOutputDeviceType.BLUETOOTH_HEADPHONES.isBluetooth)
        assertTrue(AudioOutputDeviceType.BLUETOOTH_HEADPHONES.isHeadphone)
        assertFalse(AudioOutputDeviceType.BLUETOOTH_HEADPHONES.isSpeaker)

        assertTrue(AudioOutputDeviceType.BLUETOOTH_SPEAKER.isBluetooth)
        assertTrue(AudioOutputDeviceType.BLUETOOTH_SPEAKER.isSpeaker)
        assertFalse(AudioOutputDeviceType.BLUETOOTH_SPEAKER.isHeadphone)

        assertFalse(AudioOutputDeviceType.USB_DAC.isBluetooth)
        assertTrue(AudioOutputDeviceType.WIRED_HEADSET.isHeadphone)
        assertTrue(AudioOutputDeviceType.BUILTIN_SPEAKER.isSpeaker)
    }

    @Test
    fun `output settings clamp out-of-range values and round-trip`() {
        val storage = InMemorySettingsStorage()
        assertEquals("", AudioOutputSettings.preferredOutputDeviceId(storage))
        assertTrue(AudioOutputSettings.btPauseOnDisconnect(storage))
        assertTrue(AudioOutputSettings.btAvoidExclusive(storage))
        assertFalse(AudioOutputSettings.btAutoResume(storage))
        assertEquals(100, AudioOutputSettings.maxSafeVolumePercent(storage))

        AudioOutputSettings.setPreferredOutputDeviceId(storage, "  dac-1  ")
        assertEquals("dac-1", AudioOutputSettings.preferredOutputDeviceId(storage))

        storage.putString(AudioOutputSettings.KEY_BT_KEEP_ALIVE_SILENCE_MS, "9999")
        assertEquals(
            AudioOutputSettings.MAX_KEEP_ALIVE_SILENCE_MS,
            AudioOutputSettings.btKeepAliveSilenceMs(storage),
        )

        storage.putString(AudioOutputSettings.KEY_LYRIC_LATENCY_OFFSET_MS, "-9999")
        assertEquals(
            AudioOutputSettings.MIN_LYRIC_LATENCY_OFFSET_MS,
            AudioOutputSettings.lyricLatencyOffsetMs(storage),
        )

        storage.putString(AudioOutputSettings.KEY_MAX_SAFE_VOLUME_PERCENT, "3")
        assertEquals(
            AudioOutputSettings.MIN_SAFE_VOLUME_PERCENT,
            AudioOutputSettings.maxSafeVolumePercent(storage),
        )
    }
}
