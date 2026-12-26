package cp.player.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VolumeSafetyControllerTest {

    @Test
    fun `clamps volume using strictest of global and device limits`() {
        assertEquals(0.6f, VolumeSafetyController.clampVolume(0.9f, globalMaxPercent = 60, deviceMaxLimit = 0.8f))
        assertEquals(0.5f, VolumeSafetyController.clampVolume(0.9f, globalMaxPercent = 80, deviceMaxLimit = 0.5f))
        assertEquals(0.3f, VolumeSafetyController.clampVolume(0.3f, globalMaxPercent = 80, deviceMaxLimit = 0.5f))
    }

    @Test
    fun `ramp gain factor progresses smoothly from zero to one`() {
        assertEquals(0f, VolumeSafetyController.rampGainFactor(0L, 200L))
        val mid = VolumeSafetyController.rampGainFactor(100L, 200L)
        assertTrue(mid > 0.6f && mid < 0.8f)
        assertEquals(1f, VolumeSafetyController.rampGainFactor(200L, 200L))
        assertEquals(1f, VolumeSafetyController.rampGainFactor(300L, 200L))
        assertEquals(1f, VolumeSafetyController.rampGainFactor(0L, 0L))
    }

    @Test
    fun `lyric latency offset delays lookup for positive bluetooth offset and clamps safely`() {
        assertEquals(800L, VolumeSafetyController.applyLyricLatencyOffset(1000L, 200))
        assertEquals(0L, VolumeSafetyController.applyLyricLatencyOffset(100L, 300))
        assertEquals(1200L, VolumeSafetyController.applyLyricLatencyOffset(1000L, -200))
        assertEquals(0L, VolumeSafetyController.applyLyricLatencyOffset(500L, 5000))
    }
}
