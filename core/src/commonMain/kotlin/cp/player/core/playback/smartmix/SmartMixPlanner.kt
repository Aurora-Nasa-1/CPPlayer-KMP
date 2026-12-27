package cp.player.core.playback.smartmix

import cp.player.core.playback.FadeConfig
import cp.player.core.playback.MixCurve
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 智能混音规划算法：综合当前曲与下一曲的情绪、能量、BPM（含倍频/半频匹配）、
 * 动态范围以及前/尾奏切入点，动态决定：
 * - 交叉淡入淡出时长（支持拍点/小节对齐）
 * - 当前曲切出时机（避开结尾长静音或自然衰减留白）
 * - 下一曲切入偏移（跳过开头死寂或过长空前奏）
 * - 混音曲线（等功率 / S 曲线 / 平方根 / 线性）
 */
object SmartMixPlanner {

    private const val MIN_SHORT_TRACK_DURATION_MS = 10_000L
    private const val MAX_TRACK_FRACTION = 0.18f
    private const val MAX_INTRO_SKIP_MS = 14_000L
    private const val MAX_INTRO_SKIP_FRACTION = 0.12f
    private const val MIN_MEANINGFUL_INTRO_SKIP_MS = 350L
    private const val MAX_NATIVE_TAIL_COMPENSATION_MS = 4_500L

    fun plan(
        current: TrackAudioProfile,
        next: TrackAudioProfile,
        userConfig: FadeConfig,
    ): SmartMixPlan {
        // 1. 情绪与能量契合度
        val energyDiff = next.energy - current.energy
        val absEnergyDiff = abs(energyDiff)
        val valenceDiff = abs(next.valence - current.valence)
        val moodBonus = complementaryMoodBonus(current.mood, next.mood)
        val moodAffinity = (1f - 0.50f * absEnergyDiff - 0.35f * valenceDiff + moodBonus).coerceIn(0f, 1f)

        // 2. BPM 匹配度（支持倍频 / 半频关系，如 72 BPM ↔ 144 BPM）
        val bpmMatch = computeBpmMatch(current, next)
        val bothConfidentBpm = current.hasConfidentBpm && next.hasConfidentBpm
        val effectiveBpmAffinity = bpmMatch?.affinity

        // 3. 确定策略与默认曲线/时长基准
        val hasLongOutro = current.tailSilenceMs >= 1_500L || current.outroEnergySlope <= -0.28f
        val calmPair = current.energy <= 0.46f && next.energy <= 0.46f
        val strategy: MixStrategy
        val autoCurve: MixCurve
        var rawDurationMs: Float

        when {
            bothConfidentBpm && effectiveBpmAffinity != null && effectiveBpmAffinity < 0.38f -> {
                // 节拍差异过大且非倍频关系：紧凑收尾避免打架
                strategy = MixStrategy.TEMPO_SHIFT_CUT
                autoCurve = if (energyDiff >= 0.15f) MixCurve.SQRT else MixCurve.LINEAR
                rawDurationMs = 1_500f + effectiveBpmAffinity * 2_200f
            }

            bothConfidentBpm && effectiveBpmAffinity != null && effectiveBpmAffinity >= 0.72f && moodAffinity >= 0.62f -> {
                // BPM 与情绪高度契合：小节对齐的等功率长混音
                strategy = MixStrategy.BEAT_MATCHED_BLEND
                autoCurve = if (calmPair) MixCurve.S_CURVE else MixCurve.EQUAL_POWER
                val refBpm = (current.bpm!! + bpmMatch.matchedNextBpm) * 0.5f
                val beatMs = 60_000f / refBpm
                val targetBeats = if (refBpm >= 110f) 8 else 4
                rawDurationMs = (beatMs * targetBeats).coerceIn(2_800f, 8_800f)
            }

            calmPair && moodAffinity >= 0.52f -> {
                // 抒情/纯音乐/舒缓双曲：长 S 曲线柔和滑入
                strategy = MixStrategy.HARMONIC_GLIDE
                autoCurve = MixCurve.S_CURVE
                rawDurationMs = 4_800f + moodAffinity * 2_800f + max(current.dynamicRange, next.dynamicRange) * 900f
            }

            absEnergyDiff >= 0.28f -> {
                // 能量大幅爬升或回落：按方向选用干脆或柔和曲线
                strategy = MixStrategy.ENERGY_HANDOFF
                if (energyDiff > 0f) {
                    autoCurve = MixCurve.SQRT
                    rawDurationMs = 2_000f + (1f - absEnergyDiff).coerceIn(0f, 1f) * 1_600f
                } else {
                    autoCurve = MixCurve.S_CURVE
                    rawDurationMs = 3_400f + absEnergyDiff * 2_200f
                }
            }

            hasLongOutro -> {
                // 当前曲结尾自然淡出或有长尾白：精准卡住收尾点衔接
                strategy = MixStrategy.OUTRO_TAIL_TRIM
                autoCurve = MixCurve.S_CURVE
                rawDurationMs = 3_200f + moodAffinity * 2_000f
            }

            else -> {
                strategy = MixStrategy.FALLBACK_STANDARD
                autoCurve = MixCurve.EQUAL_POWER
                rawDurationMs = 2_600f + moodAffinity * 1_800f
            }
        }

        // 4. 轻量参考用户设置的时长旋钮偏好（0.68x ~ 1.40x）
        val userScale = (userConfig.durationMsClamped.toFloat() / FadeConfig.DEFAULT_DURATION_MS)
            .coerceIn(0.68f, 1.40f)
        val scaledDurationMs = rawDurationMs * (0.55f + 0.45f * userScale)

        // 5. 拍点 / 小节对齐（仅在主曲 BPM 可信且不是紧凑强切策略时）
        var alignedDurationMs = scaledDurationMs.roundToInt()
        var beatAligned = false
        var barsAligned = 0
        if (current.hasConfidentBpm && strategy != MixStrategy.TEMPO_SHIFT_CUT) {
            val beatMs = 60_000f / current.bpm!!
            val candidates = intArrayOf(2, 4, 6, 8, 12, 16)
            val bestBeats = candidates.minByOrNull { abs(it * beatMs - scaledDurationMs) } ?: 4
            val snapped = (bestBeats * beatMs).roundToInt()
            if (snapped in FadeConfig.MIN_DURATION_MS..FadeConfig.MAX_DURATION_MS &&
                abs(snapped - scaledDurationMs) <= max(beatMs * 1.15f, 650f)
            ) {
                alignedDurationMs = snapped
                beatAligned = true
                barsAligned = bestBeats
            }
        }

        // 6. 按曲长上限与合法范围钳制时长
        val maxByTrackLength = minOf(
            trackCapMs(current.durationMs),
            trackCapMs(next.durationMs),
        )
        val finalDurationMs = alignedDurationMs
            .coerceIn(FadeConfig.MIN_DURATION_MS, min(FadeConfig.MAX_DURATION_MS, maxByTrackLength))

        // 7. 计算当前曲切出时间点（fadeOutStartMs）
        val fadeOutStartMs = computeFadeOutStartMs(
            current = current,
            durationMs = finalDurationMs,
            strategy = strategy,
        )

        // 8. 原生双源引擎时长补偿：若曲末有较长尾白且切出点更早，适当扩大窗口以在尾白之前起手
        val nativeDurationMs = if (current.durationMs > 0L) {
            val leadBeforeEnd = (current.durationMs - fadeOutStartMs).coerceAtLeast(finalDurationMs.toLong())
            val silenceBonus = min(current.tailSilenceMs, MAX_NATIVE_TAIL_COMPENSATION_MS)
            val compensated = if (current.tailSilenceMs >= 800L) {
                max(finalDurationMs.toLong(), min(leadBeforeEnd, finalDurationMs.toLong() + silenceBonus))
            } else {
                finalDurationMs.toLong()
            }
            compensated.coerceIn(FadeConfig.MIN_DURATION_MS.toLong(), FadeConfig.MAX_DURATION_MS.toLong()).toInt()
        } else {
            finalDurationMs
        }

        // 9. 计算下一曲切入偏移（跳过开头静音/过长空前奏）
        val fadeInStartOffsetMs = computeIntroOffsetMs(next)

        // 10. 曲线选择：用户手动指定了具体曲线则尊重用户，AUTO 时由算法选择
        val resolvedCurve = if (userConfig.curve != MixCurve.AUTO) userConfig.curve else autoCurve

        // 11. 混合 DSP 增强画像（等功率 + 分频段 + 滤镜扫频 + 混响拖尾 + 动态频段让位）
        val blendProfile = if (userConfig.crossfadeEnhanced) {
            buildBlendProfile(strategy, moodAffinity, energyDiff)
        } else {
            CrossfadeBlendProfile.OFF
        }

        val reason = buildReason(
            strategy = strategy,
            curve = resolvedCurve,
            durationMs = finalDurationMs,
            current = current,
            next = next,
            bpmAffinity = effectiveBpmAffinity,
            beatAligned = beatAligned,
            barsAligned = barsAligned,
            fadeInStartOffsetMs = fadeInStartOffsetMs,
            enhanced = userConfig.crossfadeEnhanced,
        )

        return SmartMixPlan(
            currentMediaId = current.mediaId,
            nextMediaId = next.mediaId,
            durationMs = finalDurationMs,
            nativeDurationMs = nativeDurationMs,
            fadeOutStartMs = fadeOutStartMs,
            fadeInStartOffsetMs = fadeInStartOffsetMs,
            curve = resolvedCurve,
            strategy = strategy,
            effectiveBpmCurrent = current.bpm,
            effectiveBpmNext = next.bpm,
            bpmAffinity = effectiveBpmAffinity,
            moodAffinity = moodAffinity,
            beatAligned = beatAligned,
            barsAligned = barsAligned,
            currentProfile = current,
            nextProfile = next,
            reason = reason,
            blendProfile = blendProfile,
        )
    }

    private fun buildBlendProfile(
        strategy: MixStrategy,
        moodAffinity: Float,
        energyDiff: Float,
    ): CrossfadeBlendProfile = when (strategy) {
        MixStrategy.BEAT_MATCHED_BLEND -> CrossfadeBlendProfile(
            equalPowerBlend = 1.0f,
            multibandAmount = 0.90f,
            filterSweepAmount = 0.48f,
            reverbTailAmount = 0.36f,
            dynamicDuckingAmount = 0.72f,
        )
        MixStrategy.HARMONIC_GLIDE -> CrossfadeBlendProfile(
            equalPowerBlend = 0.92f,
            multibandAmount = 0.62f,
            filterSweepAmount = 0.56f,
            reverbTailAmount = 0.78f,
            dynamicDuckingAmount = 0.54f,
        )
        MixStrategy.ENERGY_HANDOFF -> CrossfadeBlendProfile(
            equalPowerBlend = 0.96f,
            multibandAmount = if (energyDiff > 0f) 0.84f else 0.72f,
            filterSweepAmount = if (energyDiff > 0f) 0.86f else 0.68f,
            reverbTailAmount = if (energyDiff > 0f) 0.48f else 0.70f,
            dynamicDuckingAmount = 0.76f,
        )
        MixStrategy.TEMPO_SHIFT_CUT -> CrossfadeBlendProfile(
            equalPowerBlend = 0.90f,
            multibandAmount = 0.75f,
            filterSweepAmount = 0.72f,
            reverbTailAmount = 0.58f,
            dynamicDuckingAmount = 0.82f,
        )
        MixStrategy.OUTRO_TAIL_TRIM -> CrossfadeBlendProfile(
            equalPowerBlend = 0.90f,
            multibandAmount = 0.58f,
            filterSweepAmount = 0.42f,
            reverbTailAmount = 0.66f,
            dynamicDuckingAmount = 0.52f,
        )
        MixStrategy.FALLBACK_STANDARD -> CrossfadeBlendProfile(
            equalPowerBlend = 0.88f,
            multibandAmount = 0.68f,
            filterSweepAmount = (0.45f + moodAffinity * 0.15f).coerceIn(0f, 1f),
            reverbTailAmount = 0.44f,
            dynamicDuckingAmount = 0.58f,
        )
    }

    private data class BpmMatch(val affinity: Float, val matchedNextBpm: Float)

    private fun computeBpmMatch(current: TrackAudioProfile, next: TrackAudioProfile): BpmMatch? {
        val a = current.bpm ?: return null
        val b = next.bpm ?: return null
        if (a <= 0f || b <= 0f) return null
        val multipliers = doubleArrayOf(0.5, 1.0, 2.0)
        var bestDiff = Float.MAX_VALUE
        var bestNext = b
        for (m in multipliers) {
            val scaled = (b * m).toFloat()
            val diff = abs(a - scaled) / max(a, scaled)
            if (diff < bestDiff) {
                bestDiff = diff
                bestNext = scaled
            }
        }
        // 差值 0% -> 1.0；差值 ≥ 24% -> 0.0
        val affinity = (1f - bestDiff / 0.24f).coerceIn(0f, 1f)
        return BpmMatch(affinity = affinity, matchedNextBpm = bestNext)
    }

    private fun complementaryMoodBonus(a: TrackMood, b: TrackMood): Float {
        if (a == b) return 0.14f
        val pair = setOf(a, b)
        return when {
            pair == setOf(TrackMood.CALM, TrackMood.WARM) -> 0.10f
            pair == setOf(TrackMood.CALM, TrackMood.MELANCHOLIC) -> 0.08f
            pair == setOf(TrackMood.ENERGETIC, TrackMood.EUPHORIC) -> 0.10f
            pair == setOf(TrackMood.ENERGETIC, TrackMood.INTENSE) -> 0.07f
            pair == setOf(TrackMood.WARM, TrackMood.NEUTRAL) -> 0.05f
            pair == setOf(TrackMood.EUPHORIC, TrackMood.MELANCHOLIC) -> -0.10f
            pair == setOf(TrackMood.INTENSE, TrackMood.CALM) -> -0.12f
            else -> 0f
        }
    }

    private fun trackCapMs(durationMs: Long): Int {
        if (durationMs <= 0L) return FadeConfig.MAX_DURATION_MS
        if (durationMs < MIN_SHORT_TRACK_DURATION_MS) return FadeConfig.MIN_DURATION_MS
        return (durationMs * MAX_TRACK_FRACTION).toInt().coerceAtLeast(FadeConfig.MIN_DURATION_MS)
    }

    private fun computeFadeOutStartMs(
        current: TrackAudioProfile,
        durationMs: Int,
        strategy: MixStrategy,
    ): Long {
        val total = current.durationMs
        if (total <= 0L) return 0L
        val defaultStart = (total - durationMs).coerceAtLeast(0L)
        val tailTrimStart = (total - current.tailSilenceMs - durationMs).coerceAtLeast(0L)
        val candidate = when {
            strategy == MixStrategy.OUTRO_TAIL_TRIM && current.outroCueMs > 0L ->
                min(current.outroCueMs, tailTrimStart)
            current.tailSilenceMs >= 900L ->
                min(defaultStart, tailTrimStart)
            current.outroCueMs in 1L..defaultStart && (defaultStart - current.outroCueMs) <= 6_000L ->
                current.outroCueMs
            else -> defaultStart
        }

        // 若有可信 BPM 和拍点相位，在 ±0.5 拍内轻轻吸附到最近节拍网格
        val snapped = if (current.hasConfidentBpm && strategy == MixStrategy.BEAT_MATCHED_BLEND) {
            val beatMs = current.beatIntervalMs ?: 0f
            if (beatMs >= 250f) {
                val k = ((candidate - current.beatPhaseMs) / beatMs).roundToLong()
                val gridPoint = current.beatPhaseMs + (k * beatMs).roundToLong()
                if (abs(gridPoint - candidate) <= beatMs * 0.55f) gridPoint else candidate
            } else {
                candidate
            }
        } else {
            candidate
        }

        return snapped.coerceIn(0L, (total - 300L).coerceAtLeast(0L))
    }

    private fun computeIntroOffsetMs(next: TrackAudioProfile): Long {
        if (next.durationMs in 1L..19_999L) return 0L
        val maxSkip = if (next.durationMs > 0L) {
            min(MAX_INTRO_SKIP_MS, (next.durationMs * MAX_INTRO_SKIP_FRACTION).toLong())
        } else {
            MAX_INTRO_SKIP_MS
        }
        val raw = when {
            // 开头有明显静音时优先跳过静音
            next.headSilenceMs >= MIN_MEANINGFUL_INTRO_SKIP_MS ->
                max(next.headSilenceMs, if (next.introEnergySlope > 0.15f && next.introEnergySlope < 0.85f) next.introCueMs else next.headSilenceMs)
            // 若前奏是缓慢铺底渐变，可温和切入到能量建立处
            next.introCueMs >= 1_200L && next.introEnergySlope in 0.15f..0.75f ->
                min(next.introCueMs, 4_500L)
            else -> 0L
        }
        return if (raw >= MIN_MEANINGFUL_INTRO_SKIP_MS) raw.coerceAtMost(maxSkip) else 0L
    }

    private fun buildReason(
        strategy: MixStrategy,
        curve: MixCurve,
        durationMs: Int,
        current: TrackAudioProfile,
        next: TrackAudioProfile,
        bpmAffinity: Float?,
        beatAligned: Boolean,
        barsAligned: Int,
        fadeInStartOffsetMs: Long,
        enhanced: Boolean,
    ): String {
        val sec = ((durationMs / 100f).roundToInt() / 10f).toString()
        val strategyLabel = when (strategy) {
            MixStrategy.BEAT_MATCHED_BLEND -> "节拍对齐混音"
            MixStrategy.HARMONIC_GLIDE -> "舒缓滑入"
            MixStrategy.ENERGY_HANDOFF -> if (next.energy > current.energy) "能量推进切换" else "能量回落缓冲"
            MixStrategy.TEMPO_SHIFT_CUT -> "变速紧凑衔接"
            MixStrategy.OUTRO_TAIL_TRIM -> "尾奏留白裁剪"
            MixStrategy.FALLBACK_STANDARD -> "均衡平滑过渡"
        }
        val curveLabel = when (curve) {
            MixCurve.AUTO, MixCurve.EQUAL_POWER -> "等功率"
            MixCurve.LINEAR -> "线性"
            MixCurve.SQRT -> "平方根"
            MixCurve.S_CURVE -> "S 曲线"
        }
        return buildString {
            append(strategyLabel)
            append(" · ")
            append(sec)
            append("s (")
            append(curveLabel)
            append(")")
            if (beatAligned && barsAligned > 0) {
                append(" · ")
                append(barsAligned)
                append("拍对齐")
            } else if (bpmAffinity != null && current.hasConfidentBpm && next.hasConfidentBpm) {
                append(" · BPM契合 ")
                append((bpmAffinity * 100f).roundToInt())
                append('%')
            }
            if (fadeInStartOffsetMs >= MIN_MEANINGFUL_INTRO_SKIP_MS) {
                val skipSec = ((fadeInStartOffsetMs / 100f).roundToInt() / 10f)
                append(" · 跳过前奏 ")
                append(skipSec)
                append("s")
            }
            if (enhanced) {
                val tag = when (strategy) {
                    MixStrategy.BEAT_MATCHED_BLEND -> "分频换低音/动态让位"
                    MixStrategy.HARMONIC_GLIDE -> "柔扫频/混响拖尾"
                    MixStrategy.ENERGY_HANDOFF -> "扫频过渡/动态让位"
                    MixStrategy.TEMPO_SHIFT_CUT -> "紧凑扫频/混响衔接"
                    MixStrategy.OUTRO_TAIL_TRIM -> "混响拖尾/柔化交接"
                    MixStrategy.FALLBACK_STANDARD -> "等功率/分频让位"
                }
                append(" · ")
                append(tag)
            }
        }
    }
}
