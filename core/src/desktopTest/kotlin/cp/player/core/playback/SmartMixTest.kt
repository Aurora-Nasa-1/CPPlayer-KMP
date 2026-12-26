package cp.player.core.playback

import cp.player.core.music.TrackSummary
import cp.player.core.playback.smartmix.AnalysisSource
import cp.player.core.playback.smartmix.MixStrategy
import cp.player.core.playback.smartmix.PcmSmartMixAccumulator
import cp.player.core.playback.smartmix.SmartMixMetadataEstimator
import cp.player.core.playback.smartmix.SmartMixPlanner
import cp.player.core.playback.smartmix.SmartMixService
import cp.player.core.playback.smartmix.SmartMixSignalAnalyzer
import cp.player.core.playback.smartmix.SongMoodHint
import cp.player.core.playback.smartmix.TrackAudioProfile
import cp.player.core.playback.smartmix.TrackMood
import cp.player.core.util.SettingsStorage
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

class SmartMixTest {

    private class MemorySettings : SettingsStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() = map.clear()
    }

    private class FakePlatformPlayer : PlatformPlayer {
        override val state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Playing)
        override val positionMs = MutableStateFlow(0L)
        override val durationMs = MutableStateFlow(180_000L)
        override val formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
        override val supportsNativeCrossfade: Boolean = false
        override val nativeCrossfadeReady: Boolean = false

        @Volatile var vol = 1f
        val nativeCrossfadeCalls = mutableListOf<Pair<Boolean, Long>>()
        val nativeCurveCalls = mutableListOf<Int>()

        override fun setNativeCrossfade(enabled: Boolean, durationMs: Long) {
            nativeCrossfadeCalls += enabled to durationMs
        }

        override fun setNativeCrossfadeCurve(curveCode: Int) {
            nativeCurveCalls += curveCode
        }

        override suspend fun load(
            url: String,
            startPositionMs: Long,
            headers: Map<String, String>,
            metadata: PlaybackMetadata?,
        ) {}

        override fun play() {}
        override fun pause() {}
        override fun seekTo(positionMs: Long) {}
        override fun stop() {}
        override fun release() {}
        override fun setVolume(volume: Float) { vol = volume }
        override fun getVolume(): Float = vol
    }

    private fun synthesizeBeatTrack(
        mediaId: String,
        bpm: Float,
        durationSec: Float,
        headSilenceSec: Float = 0f,
        tailSilenceSec: Float = 0f,
        amplitude: Float = 0.7f,
        freqHz: Double = 90.0,
    ): TrackAudioProfile {
        val sr = PcmSmartMixAccumulator.DEFAULT_SAMPLE_RATE
        val acc = PcmSmartMixAccumulator(sr)
        val totalSamples = (sr * durationSec).toInt()
        val headSamples = (sr * headSilenceSec).toInt()
        val tailStart = totalSamples - (sr * tailSilenceSec).toInt()
        val beatIntervalSamples = (sr * 60f / bpm).toInt().coerceAtLeast(1)

        for (i in 0 until totalSamples) {
            val sample = if (i < headSamples || i >= tailStart) {
                0f
            } else {
                val posInBeat = (i - headSamples) % beatIntervalSamples
                val tBeat = posInBeat.toDouble() / sr
                val env = exp(-tBeat * 14.0)
                (sin(2.0 * PI * freqHz * tBeat) * env * amplitude).toFloat()
            }
            acc.acceptNormalized(sample)
        }
        return assertNotNull(acc.finish(mediaId = mediaId, reportedDurationMs = (durationSec * 1000).toLong()))
    }

    @Test
    fun `pcm analyzer detects bpm and head tail silence`() {
        val profile = synthesizeBeatTrack(
            mediaId = "t-120",
            bpm = 120f,
            durationSec = 28f,
            headSilenceSec = 2.0f,
            tailSilenceSec = 4.0f,
            amplitude = 0.8f,
        )
        assertEquals(AnalysisSource.AUDIO_PCM, profile.source)
        val bpm = assertNotNull(profile.bpm)
        assertTrue(bpm in 115f..125f, "期望检测到接近 120 BPM，实际=$bpm")
        assertTrue(profile.headSilenceMs in 1_700L..2_300L, "期望头静音约 2s，实际=${profile.headSilenceMs}")
        assertTrue(profile.tailSilenceMs in 3_500L..4_500L, "期望尾静音约 4s，实际=${profile.tailSilenceMs}")
        assertTrue(profile.outroCueMs < profile.durationMs - 3_500L, "尾奏切出点应避开尾部静音：${profile.outroCueMs}")
    }

    @Test
    fun `pcm analyzer distinguishes energetic bright track from calm soft track`() {
        val energetic = synthesizeBeatTrack(
            mediaId = "energetic",
            bpm = 128f,
            durationSec = 24f,
            amplitude = 0.9f,
            freqHz = 220.0,
        )
        val calm = synthesizeBeatTrack(
            mediaId = "calm",
            bpm = 72f,
            durationSec = 24f,
            amplitude = 0.16f,
            freqHz = 110.0,
        )
        assertTrue(energetic.energy > calm.energy + 0.25f, "高能曲能量应显著高于舒缓曲：${energetic.energy} vs ${calm.energy}")
    }

    @Test
    fun `planner picks beat matched equal power blend for similar tempo and mood`() {
        val a = TrackAudioProfile(
            mediaId = "a",
            durationMs = 200_000L,
            bpm = 124f,
            bpmConfidence = 0.85f,
            energy = 0.72f,
            valence = 0.68f,
            mood = TrackMood.EUPHORIC,
            source = AnalysisSource.AUDIO_PCM,
        )
        val b = TrackAudioProfile(
            mediaId = "b",
            durationMs = 210_000L,
            bpm = 126f,
            bpmConfidence = 0.85f,
            energy = 0.75f,
            valence = 0.64f,
            mood = TrackMood.EUPHORIC,
            source = AnalysisSource.AUDIO_PCM,
        )
        val plan = SmartMixPlanner.plan(a, b, FadeConfig(enabled = true, smartMixEnabled = true))
        assertEquals(MixStrategy.BEAT_MATCHED_BLEND, plan.strategy)
        assertEquals(MixCurve.EQUAL_POWER, plan.curve)
        assertTrue(plan.beatAligned, "同速情绪匹配曲对应该做拍点对齐")
        assertTrue((plan.bpmAffinity ?: 0f) > 0.9f)
        assertTrue(plan.durationMs >= 2_800)
    }

    @Test
    fun `planner recognizes half-time double-time bpm compatibility`() {
        val slow = TrackAudioProfile(
            mediaId = "slow",
            durationMs = 180_000L,
            bpm = 70f,
            bpmConfidence = 0.8f,
            energy = 0.60f,
            valence = 0.55f,
            mood = TrackMood.ENERGETIC,
            source = AnalysisSource.AUDIO_PCM,
        )
        val fast = TrackAudioProfile(
            mediaId = "fast",
            durationMs = 180_000L,
            bpm = 140f,
            bpmConfidence = 0.8f,
            energy = 0.65f,
            valence = 0.58f,
            mood = TrackMood.ENERGETIC,
            source = AnalysisSource.AUDIO_PCM,
        )
        val plan = SmartMixPlanner.plan(slow, fast, FadeConfig(enabled = true, smartMixEnabled = true))
        assertTrue((plan.bpmAffinity ?: 0f) > 0.95f, "70 BPM 与 140 BPM 应被视为倍频兼容")
        assertEquals(MixStrategy.BEAT_MATCHED_BLEND, plan.strategy)
    }

    @Test
    fun `planner uses compact cut when confident bpms clash`() {
        val a = TrackAudioProfile(
            mediaId = "a",
            durationMs = 200_000L,
            bpm = 84f,
            bpmConfidence = 0.8f,
            energy = 0.65f,
            valence = 0.5f,
            mood = TrackMood.ENERGETIC,
            source = AnalysisSource.AUDIO_PCM,
        )
        val b = TrackAudioProfile(
            mediaId = "b",
            durationMs = 200_000L,
            bpm = 132f,
            bpmConfidence = 0.8f,
            energy = 0.65f,
            valence = 0.5f,
            mood = TrackMood.ENERGETIC,
            source = AnalysisSource.AUDIO_PCM,
        )
        val plan = SmartMixPlanner.plan(a, b, FadeConfig(enabled = true, smartMixEnabled = true))
        assertEquals(MixStrategy.TEMPO_SHIFT_CUT, plan.strategy)
        assertTrue(plan.durationMs <= 2_800, "BPM 冲突时应缩短重叠时长，实际=${plan.durationMs}")
    }

    @Test
    fun `planner picks harmonic s-curve glide for calm pair`() {
        val a = TrackAudioProfile(
            mediaId = "a",
            durationMs = 240_000L,
            bpm = 72f,
            bpmConfidence = 0.25f,
            energy = 0.25f,
            valence = 0.35f,
            dynamicRange = 0.7f,
            mood = TrackMood.MELANCHOLIC,
        )
        val b = TrackAudioProfile(
            mediaId = "b",
            durationMs = 220_000L,
            bpm = 76f,
            bpmConfidence = 0.25f,
            energy = 0.30f,
            valence = 0.42f,
            dynamicRange = 0.65f,
            mood = TrackMood.CALM,
        )
        val plan = SmartMixPlanner.plan(a, b, FadeConfig(enabled = true, smartMixEnabled = true))
        assertEquals(MixStrategy.HARMONIC_GLIDE, plan.strategy)
        assertEquals(MixCurve.S_CURVE, plan.curve)
        assertTrue(plan.durationMs >= 4_500, "舒缓曲对应使用较长柔和过渡，实际=${plan.durationMs}")
    }

    @Test
    fun `planner compensates native duration for trailing silence and respects curve override`() {
        val a = TrackAudioProfile(
            mediaId = "a",
            durationMs = 180_000L,
            bpm = 110f,
            bpmConfidence = 0.3f,
            energy = 0.5f,
            valence = 0.5f,
            outroCueMs = 171_000L,
            tailSilenceMs = 4_000L,
            outroEnergySlope = -0.5f,
            source = AnalysisSource.AUDIO_PCM,
        )
        val b = TrackAudioProfile(
            mediaId = "b",
            durationMs = 180_000L,
            bpm = 110f,
            bpmConfidence = 0.3f,
            energy = 0.5f,
            valence = 0.5f,
            headSilenceMs = 1_600L,
            introCueMs = 1_600L,
            source = AnalysisSource.AUDIO_PCM,
        )
        val plan = SmartMixPlanner.plan(
            a,
            b,
            FadeConfig(enabled = true, smartMixEnabled = true, curve = MixCurve.LINEAR),
        )
        assertEquals(MixCurve.LINEAR, plan.curve, "用户手动指定曲线时应尊重选择")
        assertTrue(plan.nativeDurationMs > plan.durationMs, "存在尾静音时原生交叉窗口应提前补偿")
        assertEquals(1_600L, plan.fadeInStartOffsetMs, "下一曲应跳过开头静音")
        assertTrue(plan.fadeOutStartMs <= 171_500L, "切出点应落在尾静音之前：${plan.fadeOutStartMs}")
    }

    @Test
    fun `planner caps duration on very short tracks`() {
        val a = TrackAudioProfile(mediaId = "short", durationMs = 12_000L, energy = 0.3f, valence = 0.4f, mood = TrackMood.CALM)
        val b = TrackAudioProfile(mediaId = "next", durationMs = 180_000L, energy = 0.3f, valence = 0.4f, mood = TrackMood.CALM)
        val plan = SmartMixPlanner.plan(a, b, FadeConfig(enabled = true, smartMixEnabled = true, durationMs = 9_000))
        assertTrue(plan.durationMs <= 2_200, "短曲过渡时长应被按比例限制，实际=${plan.durationMs}")
    }

    @Test
    fun `metadata estimator distinguishes edm from piano ballad and applies mood hints`() {
        val edm = SmartMixMetadataEstimator.estimate(
            mediaId = "edm",
            summary = TrackSummary("1", "Night Club (DJ Remix)", "Artist", "Dance Hits", null, 200_000L),
        )
        val ballad = SmartMixMetadataEstimator.estimate(
            mediaId = "ballad",
            summary = TrackSummary("2", "晚安钢琴曲 (Sleep Piano)", "Artist", "Calm", null, 220_000L),
        )
        assertTrue(edm.energy > ballad.energy + 0.3f)
        assertTrue((edm.bpm ?: 0f) > (ballad.bpm ?: 0f) + 30f)

        val hinted = SmartMixSignalAnalyzer.applyMoodHint(
            profile = TrackAudioProfile(mediaId = "h", durationMs = 180_000L, energy = 0.5f, valence = 0.5f),
            hint = SongMoodHint(moods = listOf("伤感", "深夜"), styles = listOf("抒情")),
        )
        assertTrue(hinted.valence < 0.4f, "外部伤感情绪提示应拉低效价")
    }

    @Test
    fun `fade settings round-trip smart mix flag and curve with safe fallback`() {
        val storage = MemorySettings()
        val cfg = FadeConfig(
            enabled = true,
            durationMs = 4_500,
            fadeIn = true,
            fadeOut = true,
            smartMixEnabled = true,
            curve = MixCurve.S_CURVE,
        )
        FadeSettings.write(storage, cfg)
        assertEquals(cfg, FadeSettings.read(storage))

        storage.putString(FadeSettings.KEY_CURVE, "unknown-curve")
        assertEquals(MixCurve.AUTO, FadeSettings.read(storage).curve)
    }

    @Test
    fun `fade controller forwards smart mix plan and triggers outro trim callback`() = runBlocking {
        val platform = FakePlatformPlayer()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val fade = PlaybackFadeController(platform = platform, scope = scope)
        fade.setUserVolume(0.9f)
        fade.setFade(FadeConfig(enabled = true, smartMixEnabled = true, durationMs = 3_000))

        val service = SmartMixService(enableDiskCache = false)
        service.putProfileForTest(
            TrackAudioProfile(
                mediaId = "song-1",
                durationMs = 180_000L,
                bpm = 120f,
                bpmConfidence = 0.9f,
                energy = 0.3f,
                valence = 0.4f,
                mood = TrackMood.CALM,
                outroCueMs = 171_000L,
                tailSilenceMs = 5_000L,
                outroEnergySlope = -0.6f,
                source = AnalysisSource.AUDIO_PCM,
            ),
        )
        service.putProfileForTest(
            TrackAudioProfile(
                mediaId = "song-2",
                durationMs = 180_000L,
                bpm = 120f,
                bpmConfidence = 0.9f,
                energy = 0.32f,
                valence = 0.42f,
                mood = TrackMood.CALM,
                headSilenceMs = 1_500L,
                introCueMs = 1_500L,
                source = AnalysisSource.AUDIO_PCM,
            ),
        )
        val plan = service.planTransition("song-1", null, 180_000L, "song-2", null, 180_000L, fade.fadeConfig)
        fade.setSmartMixPlan(plan)

        assertEquals(plan.nativeDurationMs.toLong(), platform.nativeCrossfadeCalls.last().second)
        assertEquals(plan.curve.nativeCode, platform.nativeCurveCalls.last())

        var trimmed = false
        fade.maybeStartFadeOut(
            pos = plan.fadeOutStartMs + 50L,
            durationMs = 180_000L,
            currentMediaId = "song-1",
            engineReady = true,
            onOutroTrimFinished = { trimmed = true },
        )
        assertEquals(1_500L, fade.consumePendingIntroOffsetMs("song-2"))
        assertNull(fade.consumePendingIntroOffsetMs("other-song"))
        // 等待淡出协程启动并校验不会抛错
        delay(80)
        assertTrue(platform.getVolume() < 0.9f, "应在智能切出点开始压低音量")
        assertTrue(!trimmed || platform.getVolume() == 0f)
        scope.cancel()
    }
}
