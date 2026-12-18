package cp.player.core.playback.dsp

import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.CompressorConfig
import cp.player.core.playback.EnhancementConfig
import cp.player.core.playback.LimiterConfig
import cp.player.core.playback.MixerConfig
import cp.player.core.playback.MoogLadderMode
import cp.player.core.playback.ReverbPreset
import cp.player.core.playback.SpatialEffectsConfig
import cp.player.core.playback.SpeakerOutputMode
import cp.player.core.playback.StemEmphasisMode
import cp.player.core.playback.ToneConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CpDspChainTest {

    private fun stereoSineBuffer(frames: Int, sampleRate: Int = 48_000, leftHz: Float = 440f, rightHz: Float = 880f): FloatArray {
        val buf = FloatArray(frames * 2)
        for (i in 0 until frames) {
            buf[i * 2] = 0.5f * sin(2.0 * PI * leftHz * i / sampleRate).toFloat()
            buf[i * 2 + 1] = 0.3f * sin(2.0 * PI * rightHz * i / sampleRate).toFloat()
        }
        return buf
    }

    @Test
    fun `default off config bypasses DSP chain untouched`() {
        val chain = CpDspChain(48_000, 2)
        chain.setConfig(AudioEffectConfig.OFF)
        assertTrue(chain.isBypassed())

        val input = stereoSineBuffer(256)
        val expected = input.copyOf()
        chain.process(input, 256)
        assertTrue(input.contentEquals(expected))
    }

    @Test
    fun `mono output folds left and right channels equally`() {
        val chain = CpDspChain(48_000, 2)
        chain.setConfig(
            AudioEffectConfig(
                enabled = true,
                mixer = MixerConfig(monoOutput = true),
            ),
        )
        assertFalse(chain.isBypassed())

        val input = stereoSineBuffer(256)
        chain.process(input, 256)
        for (i in 0 until 256) {
            assertEquals(input[i * 2], input[i * 2 + 1], 1e-5f)
            assertTrue(input[i * 2].isFinite())
        }
    }

    @Test
    fun `full Halcyon-inspired effect chain produces finite bounded audio`() {
        val chain = CpDspChain(48_000, 2)
        chain.setConfig(
            AudioEffectConfig(
                enabled = true,
                preampDb = -3f,
                tone = ToneConfig(bassGainDb = 4f, trebleGainDb = 2f),
                mixer = MixerConfig(stereoWidth = 1.4f, reverbPreset = ReverbPreset.STUDIO),
                compressor = CompressorConfig(enabled = true, thresholdDb = -16f, ratio = 4f, makeupGainDb = 3f),
                limiter = LimiterConfig(enabled = true, ceilingDb = -1f, releaseMs = 80f),
                spatial = SpatialEffectsConfig(
                    panoramic360Enabled = true,
                    panoramic360Intensity = 40f,
                    panoramic360AzimuthDegrees = 25f,
                    panoramic360ElevationDegrees = 10f,
                    monoBassEnabled = true,
                ),
                enhancement = EnhancementConfig(
                    loudnessContourEnabled = true,
                    loudnessContourPercent = 40f,
                    dynamicEqEnabled = true,
                    moogLadderEnabled = true,
                    moogLadderMode = MoogLadderMode.LOW_PASS_24,
                    moogLadderCutoffHz = 8_000f,
                    speakerOutputEnabled = true,
                    speakerOutputMode = SpeakerOutputMode.ELASTICITY,
                    stemEmphasisEnabled = true,
                    stemEmphasisMode = StemEmphasisMode.VOCALS,
                ),
            ),
        )

        val buf = stereoSineBuffer(1024)
        chain.process(buf, 1024)
        assertTrue(buf.all { it.isFinite() && abs(it) <= 1.001f })
        assertTrue(buf.any { abs(it) > 0.01f })
    }
}
