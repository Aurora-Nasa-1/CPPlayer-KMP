package cp.player.core.playback.dsp

import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.FlickPeqMapper
import cp.player.core.playback.MixerConfig
import cp.player.core.playback.ReverbPreset
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.pow

/**
 * 平台无关的完整软件音效处理链。
 *
 * 由 Android Media3 的 `Media3AudioEffectProcessor` 驱动，也可在 JVM/桌面测试中直接喂入
 * 交错浮点 PCM 做信号级校验。当 `config.enabled == false` 或没有任何子功能开启时，
 * [isBypassed] 返回 `true`，调用方可零拷贝直通（保持 bit-perfect 观感）。
 */
internal class CpDspChain(
    val sampleRate: Int,
    val channels: Int,
) {
    private val peq = PeqProcessor(sampleRate)
    private val shelf = ShelfEqualizer(sampleRate)
    private val loudnessContour = LoudnessContour(sampleRate, channels)
    private val monoBass = MonoBass(sampleRate)
    private val dynamicEq = DynamicEq(sampleRate)
    private val moogLadder = MoogLadderFilter(sampleRate)
    private val compressor = DynamicsCompressor(sampleRate)
    private val reverb = ReverbProcessor(sampleRate, channels)
    private val surround360 = Surround360(sampleRate)
    private val panoramic360 = Panoramic360(sampleRate)
    private val crossfeed = Crossfeed(sampleRate)
    private val stereoWidener = StereoWidener()
    private val speakerOutput = SpeakerOutput(sampleRate)
    private val channelBalance = ChannelBalanceProcessor(sampleRate)
    private val stemEmphasis = RealtimeStemEmphasis(sampleRate)
    private val monoOutput = MonoOutput()
    private val peakLimiter = PeakLimiter(sampleRate)

    @Volatile
    private var latestConfig: AudioEffectConfig = AudioEffectConfig.OFF
    private var appliedConfig: AudioEffectConfig? = null

    fun setConfig(config: AudioEffectConfig) {
        latestConfig = config
    }

    /** 更新实时听感音量与淡入淡出包络，驱动动态等响度补偿。 */
    fun setListeningVolume(volumeLinear: Float, fadeGain: Float = 1f) {
        loudnessContour.setListeningVolume(volumeLinear, fadeGain)
    }

    /** 当前配置下是否整条链等价于直通（无任何启用中的效果，且渐隐效果已归零）。 */
    fun isBypassed(): Boolean {
        val cfg = latestConfig
        return (!cfg.enabled || !cfg.anyFeatureEnabled) && !stemEmphasis.isActive()
    }

    fun reset() {
        peq.reset()
        shelf.reset()
        loudnessContour.reset()
        monoBass.reset()
        dynamicEq.reset()
        moogLadder.reset()
        compressor.reset()
        reverb.reset()
        surround360.reset()
        panoramic360.reset()
        crossfeed.reset()
        speakerOutput.reset()
        channelBalance.reset()
        stemEmphasis.reset()
        peakLimiter.reset()
        applyIfChanged(force = true)
    }

    /** 就地处理交错浮点 PCM（[-1.0, 1.0]）。 */
    fun process(samples: FloatArray, frames: Int) {
        if (frames <= 0 || channels <= 0) return
        val cfg = applyIfChanged(force = false)
        if (!cfg.enabled || (!cfg.anyFeatureEnabled && !stemEmphasis.isActive())) return

        val preamp = FlickPeqMapper.preampPlan(cfg)
        if (preamp.active) {
            val gain = 10f.pow(preamp.gainDb / 20f)
            val totalSamples = frames * channels
            for (i in 0 until totalSamples) {
                samples[i] *= gain
            }
        }

        peq.process(samples, frames, channels)
        shelf.process(samples, frames, channels)
        loudnessContour.process(samples, frames)
        monoBass.process(samples, frames, channels)
        dynamicEq.process(samples, frames, channels)
        moogLadder.process(samples, frames, channels)
        compressor.process(samples, frames, channels)
        reverb.process(samples, frames)

        // 360° 全景/环绕与耳机互馈、立体声宽度互斥：叠加会破坏双耳定位相位线索。
        if (cfg.spatial.panoramic360Enabled) {
            panoramic360.process(samples, frames, channels)
        } else if (cfg.spatial.surround360Enabled) {
            surround360.process(samples, frames, channels)
        } else {
            crossfeed.process(samples, frames, channels)
            stereoWidener.process(samples, frames, channels)
        }

        speakerOutput.process(samples, frames, channels)
        channelBalance.process(samples, frames, channels)
        stemEmphasis.process(samples, frames, channels)
        monoOutput.process(samples, frames, channels)
        peakLimiter.process(samples, frames, channels)
    }

    private fun applyIfChanged(force: Boolean): AudioEffectConfig {
        val cfg = latestConfig
        if (!force && cfg == appliedConfig) return cfg
        appliedConfig = cfg

        if (!cfg.enabled) {
            peq.setPlan(FlickPeqMapper.PeqPlan.EMPTY)
            shelf.setParams(0f, 0f)
            loudnessContour.setParams(false, 0f)
            monoBass.setParams(false, 120f, 0f)
            dynamicEq.setParams(false, 50f, 45f, 6_500f)
            moogLadder.setParams(false, cfg.enhancement.moogLadderMode, 12_000f, 20f, 0f, 100f)
            compressor.setParams(false, -18f, 2f, 12f, 140f, 0f)
            reverb.setPreset(ReverbPreset.OFF)
            surround360.setParams(false, 50f, 0f, 0f)
            panoramic360.setParams(false, 50f, 0f, 0f)
            crossfeed.setParams(false, 300f, 2_000f, 6f)
            stereoWidener.setWidth(1f)
            speakerOutput.setParams(false, cfg.enhancement.speakerOutputMode, 82f)
            channelBalance.setBalance(0f)
            stemEmphasis.setParams(false, cfg.enhancement.stemEmphasisMode, 100f)
            monoOutput.setEnabled(false)
            peakLimiter.setParams(false, -0.8f, 80f)
            return cfg
        }

        peq.setPlan(FlickPeqMapper.peqPlan(cfg.equalizer))
        shelf.setParams(cfg.tone.bassGainDb, cfg.tone.trebleGainDb)

        val enh = cfg.enhancement
        loudnessContour.setParams(
            enh.loudnessContourEnabled,
            enh.loudnessContourPercent,
            enh.loudnessContourDynamic,
            enh.loudnessContourFadeAware,
        )
        dynamicEq.setParams(
            enh.dynamicEqEnabled,
            enh.dynamicEqIntensity,
            enh.deEsserAmount,
            enh.deEsserFrequencyHz,
        )
        moogLadder.setParams(
            enh.moogLadderEnabled,
            enh.moogLadderMode,
            enh.moogLadderCutoffHz,
            enh.moogLadderResonance,
            enh.moogLadderDriveDb,
            enh.moogLadderMix,
        )
        speakerOutput.setParams(
            enh.speakerOutputEnabled,
            enh.speakerOutputMode,
            enh.speakerOutputStrength,
        )
        stemEmphasis.setParams(
            enh.stemEmphasisEnabled,
            enh.stemEmphasisMode,
            enh.stemEmphasisStrength,
        )

        val sp = cfg.spatial
        monoBass.setParams(sp.monoBassEnabled, sp.monoBassCrossoverHz, sp.monoBassAmount)
        surround360.setParams(
            sp.surround360Enabled,
            sp.surround360Intensity,
            0f,
            sp.surround360RotationSpeed,
        )
        panoramic360.setParams(
            sp.panoramic360Enabled,
            sp.panoramic360Intensity,
            sp.panoramic360AzimuthDegrees,
            sp.panoramic360ElevationDegrees,
        )
        crossfeed.setParams(
            sp.crossfeedEnabled,
            sp.crossfeedLowCutHz,
            sp.crossfeedHighCutHz,
            sp.crossfeedAttenuationDb,
        )

        val mx = cfg.mixer
        val effectiveWidth = if (abs(mx.stereoWidth - MixerConfig.DEFAULT_STEREO_WIDTH) > 1e-4f) {
            mx.stereoWidth
        } else {
            1f + mx.virtualizerStrength.coerceIn(0f, 1f) * 0.5f
        }
        stereoWidener.setWidth(effectiveWidth)
        reverb.setPreset(mx.reverbPreset)
        channelBalance.setBalance(mx.balance)
        monoOutput.setEnabled(mx.monoOutput)

        val dyn = FlickPeqMapper.dynamicsPlan(
            leveling = cfg.leveling,
            compressor = cfg.compressor,
            limiter = cfg.limiter,
            overallEnabled = true,
        )
        compressor.setParams(
            enabled = dyn.compressorEnabled,
            thresholdDb = dyn.thresholdDb,
            ratio = dyn.ratio,
            attackMs = dyn.attackMs,
            releaseMs = dyn.releaseMs,
            makeupGainDb = dyn.makeupGainDb,
        )
        peakLimiter.setParams(
            enabled = dyn.limiterEnabled,
            ceilingDb = dyn.ceilingDb,
            releaseMs = dyn.limiterReleaseMs,
        )

        return cfg
    }
}
