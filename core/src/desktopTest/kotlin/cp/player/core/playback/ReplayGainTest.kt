package cp.player.core.playback

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReplayGainTest {

    @Test
    fun `parses standard replaygain and opus r128 q78 tags`() {
        val stdTags = ReplayGainCalculator.parseTagMap(
            mapOf(
                "replaygain_track_gain" to "-6.50 dB",
                "REPLAYGAIN_TRACK_PEAK" to "0.985",
                "REPLAYGAIN_ALBUM_GAIN" to "-5.25 dB",
                "REPLAYGAIN_ALBUM_PEAK" to "1.02",
            ),
        )
        assertNotNull(stdTags)
        assertEquals(-6.5f, stdTags.trackGainDb)
        assertEquals(0.985f, stdTags.trackPeak)
        assertEquals(-5.25f, stdTags.albumGainDb)
        assertEquals(1.02f, stdTags.albumPeak)

        // Opus R128: Q7.8 -1280 => -5.0 dB relative to -23 LUFS, +5 dB offset => 0.0 dB relative to RG -18 LUFS
        val opusTags = ReplayGainCalculator.parseTagMap(mapOf("R128_TRACK_GAIN" to "-1280"))
        assertNotNull(opusTags)
        assertTrue(abs((opusTags.trackGainDb ?: 99f) - 0f) < 0.01f)
    }

    @Test
    fun `computes off track album auto modes and peak clipping protection`() {
        val tags = ReplayGainTags(
            trackGainDb = -6f,
            trackPeak = 1.0f,
            albumGainDb = -3f,
            albumPeak = 1.0f,
        )

        val off = ReplayGainCalculator.compute(ReplayGainMode.OFF, tags)
        assertEquals(1f, off.linearMultiplier)
        assertEquals(0f, off.appliedGainDb)

        val autoSeq = ReplayGainCalculator.compute(ReplayGainMode.AUTO, tags, isShuffle = false)
        assertEquals(ReplayGainMode.ALBUM, autoSeq.effectiveMode)
        assertTrue(abs(autoSeq.appliedGainDb - (-3f)) < 0.01f)

        val autoShuffle = ReplayGainCalculator.compute(ReplayGainMode.AUTO, tags, isShuffle = true)
        assertEquals(ReplayGainMode.TRACK, autoShuffle.effectiveMode)
        assertTrue(abs(autoShuffle.appliedGainDb - (-6f)) < 0.01f)

        // Peak clamp prevents clipping when positive gain exceeds peak headroom
        val hotTags = ReplayGainTags(trackGainDb = 4f, trackPeak = 0.89125f) // ~ -1 dB headroom
        val clamped = ReplayGainCalculator.compute(ReplayGainMode.TRACK, hotTags, preampDb = 2f, preventClipping = true)
        assertTrue(clamped.clampedByPeak)
        assertTrue(clamped.appliedGainDb < 1.5f)

        val fallback = ReplayGainCalculator.compute(ReplayGainMode.TRACK, null, fallbackDb = -4f)
        assertTrue(fallback.usedFallback)
        assertFalse(fallback.clampedByPeak)
        assertEquals(-4f, fallback.appliedGainDb)
    }
}
