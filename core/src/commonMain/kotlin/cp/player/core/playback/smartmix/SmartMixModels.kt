package cp.player.core.playback.smartmix

import cp.player.core.playback.MixCurve
import kotlinx.serialization.Serializable

/**
 * 曲目情绪分类（由能量、明亮度/效价、动态范围及可选元数据标签共同决定）。
 */
@Serializable
enum class TrackMood {
    CALM,
    MELANCHOLIC,
    WARM,
    ENERGETIC,
    EUPHORIC,
    INTENSE,
    NEUTRAL,
}

/**
 * 音频画像来源：优先真实 PCM 信号分析，未缓存流式曲目则使用元数据启发式估算。
 */
@Serializable
enum class AnalysisSource {
    AUDIO_PCM,
    METADATA_HEURISTIC,
}

/**
 * 智能混音策略。
 */
@Serializable
enum class MixStrategy {
    /** BPM 相近（含倍频/半频）且情绪契合：小节对齐的长等功率混音。 */
    BEAT_MATCHED_BLEND,

    /** 低能量柔和/抒情曲目：长 S 曲线舒缓滑入。 */
    HARMONIC_GLIDE,

    /** 能量明显跃迁（爬升或回落）：按方向调整曲线与重叠时长。 */
    ENERGY_HANDOFF,

    /** BPM 差异较大且非倍频关系：紧凑收尾，避免节拍打架。 */
    TEMPO_SHIFT_CUT,

    /** 当前曲结尾存在明显自然淡出或静音留白：从真实收尾点起手衔接。 */
    OUTRO_TAIL_TRIM,

    /** 信息不足或特征中性：常规等功率平滑过渡。 */
    FALLBACK_STANDARD,
}

/**
 * 外部可选的歌曲情绪/风格提示（例如来自 AI 歌曲画像缓存）。
 * `core` 不依赖 `app`，因此通过轻量数据类经由回调注入。
 */
@Serializable
data class SongMoodHint(
    val styles: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val scenes: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = styles.isEmpty() && moods.isEmpty() && scenes.isEmpty()
}

/**
 * 单首曲目的智能混音特征画像。
 *
 * 所有毫秒字段均基于原曲时间轴；能量/效价/动态范围均归一化至 `0..1`。
 */
@Serializable
data class TrackAudioProfile(
    val mediaId: String,
    val durationMs: Long,
    val bpm: Float? = null,
    val bpmConfidence: Float = 0f,
    val energy: Float = 0.5f,
    val valence: Float = 0.5f,
    val dynamicRange: Float = 0.5f,
    val mood: TrackMood = TrackMood.NEUTRAL,
    val introCueMs: Long = 0L,
    val outroCueMs: Long = 0L,
    val headSilenceMs: Long = 0L,
    val tailSilenceMs: Long = 0L,
    val beatPhaseMs: Long = 0L,
    val introEnergySlope: Float = 0f,
    val outroEnergySlope: Float = 0f,
    val source: AnalysisSource = AnalysisSource.METADATA_HEURISTIC,
    val updatedAtMs: Long = 0L,
) {
    val hasConfidentBpm: Boolean
        get() = bpm != null && bpm in 55f..200f && bpmConfidence >= 0.42f

    val beatIntervalMs: Float?
        get() = bpm?.takeIf { it > 0f }?.let { 60_000f / it }
}

/**
 * 针对「当前曲 -> 下一曲」生成的一次性智能混音方案。
 *
 * @param durationMs 实际推荐的交叉淡入淡出时长（毫秒，已按曲长及合法区间钳制）
 * @param nativeDurationMs 下发给原生双源引擎的时长（在曲末存在静音尾白时做补偿以提前起手）
 * @param fadeOutStartMs 建议当前曲开始淡出/切出的时间点（毫秒）
 * @param fadeInStartOffsetMs 建议下一曲切入偏移（毫秒，用于跳过开头死寂）
 * @param curve 实际采用的混音曲线（不含 [MixCurve.AUTO]）
 * @param strategy 混音策略类型
 * @param bpmAffinity 考虑倍频/半频关系后的 BPM 接近度（`0..1`，未知为 `null`）
 * @param moodAffinity 情绪与能量契合度（`0..1`）
 * @param beatAligned 是否已将重叠时长对齐至整数拍/小节
 * @param barsAligned 对齐的拍数（如 2 / 4 / 8 拍）
 * @param reason 简短可读的策略摘要
 */
/**
 * 交叉淡入淡出的混合 DSP 增强参数（等功率稳压 + 分频段让位 + 滤镜扫频 + 混响拖尾 + 动态频段让位）。
 */
data class CrossfadeBlendProfile(
    val equalPowerBlend: Float,
    val multibandAmount: Float,
    val filterSweepAmount: Float,
    val reverbTailAmount: Float,
    val dynamicDuckingAmount: Float,
) {
    companion object {
        /** 关闭全部增强，退回纯曲线交叉。 */
        val OFF = CrossfadeBlendProfile(
            equalPowerBlend = 0f,
            multibandAmount = 0f,
            filterSweepAmount = 0f,
            reverbTailAmount = 0f,
            dynamicDuckingAmount = 0f,
        )

        /** 普通交叉淡入淡出：克制自然地缝合等功率、分频段低频交接、轻扫频、微混响拖尾与温和让位。 */
        val STANDARD = CrossfadeBlendProfile(
            equalPowerBlend = 0.72f,
            multibandAmount = 0.52f,
            filterSweepAmount = 0.34f,
            reverbTailAmount = 0.28f,
            dynamicDuckingAmount = 0.36f,
        )
    }
}

data class SmartMixPlan(
    val currentMediaId: String,
    val nextMediaId: String,
    val durationMs: Int,
    val nativeDurationMs: Int,
    val fadeOutStartMs: Long,
    val fadeInStartOffsetMs: Long,
    val curve: MixCurve,
    val strategy: MixStrategy,
    val effectiveBpmCurrent: Float?,
    val effectiveBpmNext: Float?,
    val bpmAffinity: Float?,
    val moodAffinity: Float,
    val beatAligned: Boolean,
    val barsAligned: Int,
    val currentProfile: TrackAudioProfile,
    val nextProfile: TrackAudioProfile,
    val reason: String,
    val blendProfile: CrossfadeBlendProfile = CrossfadeBlendProfile.STANDARD,
)
