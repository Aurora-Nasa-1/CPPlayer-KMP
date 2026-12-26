package cp.player.core.playback

import cp.player.core.util.SettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class ProfileTestStorage : SettingsStorage {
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

class AudioDeviceProfileTest {

    @Test
    fun `suggested profiles match headphones speakers and usb dac defaults`() {
        val btSpeaker = AudioOutputDevice(
            id = "1",
            profileKey = "bt:AA:BB:CC:DD:EE:01",
            name = "JBL Flip 6",
            type = AudioOutputDeviceType.BLUETOOTH_SPEAKER,
        )
        val speakerProfile = AudioDeviceProfile.suggestedFor(btSpeaker)
        assertEquals(true, speakerProfile.speakerOutputEnabled)
        assertEquals(true, speakerProfile.monoBassEnabled)
        assertEquals(true, speakerProfile.loudnessContourEnabled)
        assertTrue(speakerProfile.avoidExclusiveMode)
        assertTrue(speakerProfile.lyricLatencyOffsetMs > 0)

        val btHeadphones = AudioOutputDevice(
            id = "2",
            profileKey = "bt:AA:BB:CC:DD:EE:02",
            name = "Sony WH-1000XM5",
            type = AudioOutputDeviceType.BLUETOOTH_HEADPHONES,
        )
        val hpProfile = AudioDeviceProfile.suggestedFor(btHeadphones)
        assertEquals(true, hpProfile.crossfeedEnabled)
        assertEquals(false, hpProfile.speakerOutputEnabled)
        assertTrue(hpProfile.avoidExclusiveMode)
        assertTrue(hpProfile.maxVolumeLimit < 1.0f)

        val dac = AudioOutputDevice(
            id = "3",
            profileKey = "usb:topping-d90",
            name = "Topping D90",
            type = AudioOutputDeviceType.USB_DAC,
        )
        val dacProfile = AudioDeviceProfile.suggestedFor(dac)
        assertTrue(dacProfile.bypassDsp)
        assertFalse(dacProfile.avoidExclusiveMode)
        assertEquals(0, dacProfile.lyricLatencyOffsetMs)
    }

    @Test
    fun `store upsert resolve and bypass dsp work cleanly`() {
        val storage = ProfileTestStorage()
        val device = AudioOutputDevice(
            id = "10",
            profileKey = "usb:fiio-ka17",
            name = "FiiO KA17",
            type = AudioOutputDeviceType.USB_DAC,
        )
        val profile = AudioDeviceProfile.suggestedFor(device).copy(
            maxVolumeLimit = 0.01f, // should clamp to 0.1f
            lyricLatencyOffsetMs = 2000, // should clamp to 1000
        )
        AudioDeviceProfileStore.upsert(storage, profile)

        val loaded = AudioDeviceProfileStore.readAll(storage)
        assertEquals(1, loaded.size)
        assertEquals(0.1f, loaded.first().maxVolumeLimit)
        assertEquals(AudioOutputSettings.MAX_LYRIC_LATENCY_OFFSET_MS, loaded.first().lyricLatencyOffsetMs)

        // Exact key match
        val resolved = AudioDeviceProfileStore.resolveForDevice(device, loaded)
        assertNotNull(resolved)
        assertEquals("usb:fiio-ka17", resolved.deviceKey)

        // Normalized name fallback
        val sameNameDiffId = device.copy(id = "99", profileKey = "other:key", name = "  fiio   ka17 ")
        assertNotNull(AudioDeviceProfileStore.resolveForDevice(sameNameDiffId, loaded))

        // Bypass clears active DSP
        val dirtyConfig = AudioEffectConfig(
            enabled = true,
            preampDb = -3f,
            equalizer = EqualizerConfig(enabled = true),
            spatial = SpatialEffectsConfig(crossfeedEnabled = true),
        )
        val bypassed = resolved.applyToEffectConfig(dirtyConfig)
        assertFalse(bypassed.enabled)
        assertFalse(bypassed.anyFeatureEnabled)
        assertEquals(0f, bypassed.preampDb)

        // Remove clears it
        AudioDeviceProfileStore.remove(storage, profile.deviceKey)
        assertNull(AudioDeviceProfileStore.resolveForDevice(device, AudioDeviceProfileStore.readAll(storage)))
    }
}
