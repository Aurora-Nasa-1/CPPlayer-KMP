package cp.player.core.playback

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackSpeedPitchTest {

    @Test
    fun `semitones and pitch ratio roundtrip accurately`() {
        assertEquals(1f, PlaybackTempoPitch.semitonesToPitch(0f), 1e-4f)
        assertEquals(2f, PlaybackTempoPitch.semitonesToPitch(12f), 1e-4f)
        assertEquals(0.5f, PlaybackTempoPitch.semitonesToPitch(-12f), 1e-4f)
        for (st in listOf(-12f, -7f, -3f, 0f, 4f, 7f, 12f)) {
            val back = PlaybackTempoPitch.pitchToSemitones(PlaybackTempoPitch.semitonesToPitch(st))
            assertTrue(abs(back - st) < 1e-3f, "Expected $st, got $back")
        }
    }

    @Test
    fun `effectivePitch respects preservePitch and clamps safely`() {
        // 保持原调时，倍速变化不改变音高
        assertEquals(1f, PlaybackTempoPitch.effectivePitch(speed = 1.5f, semitones = 0f, preservePitch = true), 1e-4f)
        // 关闭保持原调时，倍速叠加到音高
        assertEquals(1.5f, PlaybackTempoPitch.effectivePitch(speed = 1.5f, semitones = 0f, preservePitch = false), 1e-4f)
        // 极端值安全夹紧
        assertEquals(2f, PlaybackTempoPitch.effectivePitch(speed = 3.0f, semitones = 12f, preservePitch = false), 1e-4f)
        assertEquals(0.5f, PlaybackTempoPitch.effectivePitch(speed = 0.25f, semitones = -12f, preservePitch = false), 1e-4f)
    }

    @Test
    fun `config default detection and formatting helpers work`() {
        assertTrue(PlaybackTempoPitchConfig.DEFAULT.isDefault)
        assertFalse(PlaybackTempoPitchConfig(speed = 1.25f).isDefault)
        assertFalse(PlaybackTempoPitchConfig(pitchSemitones = 2f).isDefault)
        assertFalse(PlaybackTempoPitchConfig(preservePitch = false).isDefault)

        assertEquals("1.00x", PlaybackTempoPitch.formatSpeed(1f))
        assertEquals("1.25x", PlaybackTempoPitch.formatSpeed(1.25f))
        assertEquals("1.0x", PlaybackTempoPitch.formatSpeedPreset(1f))
        assertEquals("0.75x", PlaybackTempoPitch.formatSpeedPreset(0.75f))
        assertEquals("1.5x", PlaybackTempoPitch.formatSpeedPreset(1.5f))
        assertEquals("0", PlaybackTempoPitch.formatSemitones(-0.01f))
        assertEquals("+3", PlaybackTempoPitch.formatSemitones(3f))
        assertEquals("-4", PlaybackTempoPitch.formatSemitones(-4f))
    }
}
