package cp.player.core.playback

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 将平台无关的 [AudioEffectConfig] 映射为 FlickEngine PEQ / FX 下发参数（含去抖指纹）。
 *
 * 关键规则：
 * 1. 0 dB 段不下发；
 * 2. ⚠️ Q 值按完整段布局的频点间距推导，不随 0 dB 剔除而改变；
 * 3. 仅启用声道平衡/立体声宽度时，FX 的 wet/mix/feedback 必须显式置 0，否则会带出默认混响。
 */
object FlickPeqMapper {

    /** 低于这个增益（dB）的段视作「平直」，不下发。配置量化步长是 0.1 dB，留一半余量。 */
    const val MIN_AUDIBLE_GAIN_DB = 0.05f

    /** 单段负责带宽的上下限（倍频程）。上限 4 对应 Q≈0.27（极宽），下限 0.3 对应 Q≈4.8。 */
    const val MIN_BANDWIDTH_OCT = 0.3f
    const val MAX_BANDWIDTH_OCT = 4.0f

    /** 用户手动调节 BW（倍频程）的可选区间：0.10 oct（极窄，Q≈14.42）~ 4.00 oct（极宽，Q≈0.27）。 */
    const val USER_MIN_BANDWIDTH_OCT = 0.1f
    const val USER_MAX_BANDWIDTH_OCT = 4.0f

    /** 合并同频点后允许的最大增益（dB）。两段 +12 dB 叠在同一频点不该直接爆掉。 */
    private const val MAX_MERGED_GAIN_DB = 24f

    /** 频点视为「同一点」的阈值（Hz）。用户手调两个段落到同一频点时合并，而不是串联两次。 */
    private const val SAME_FREQ_EPSILON_HZ = 1.0f

    /**
     * 一次 PEQ 下发的完整参数（与 JNI `nativeSetEqualizer(enabled, freqs, gains, qs)` 一一对应）。
     *
     * [active] 为 false 表示**应当关闭** EQ（所有段都在 0 dB 或没有段）——
     * 此时[ freqsHz] 等为空数组，调用方不应把它当成「下发 0 段但开启」。
     */
    data class PeqPlan(
        val freqsHz: FloatArray,
        val gainsDb: FloatArray,
        val qs: FloatArray,
        /** 每段的 [EqFilterType.engineCode]，与 [freqsHz] 等长；旧 V1 引擎忽略（恒为峰值码 0）。 */
        val types: IntArray,
    ) {
        val active: Boolean get() = freqsHz.isNotEmpty()

        /** 参数指纹。值没变就不该重复下发（见类 KDoc 的去抖说明）。 */
        fun signature(): String {
            if (!active) return "off"
            return buildString {
                for (i in freqsHz.indices) {
                    append(freqsHz[i].roundToInt())
                    append(':')
                    append((gainsDb[i] * 100f).roundToInt())
                    append(':')
                    append((qs[i] * 100f).roundToInt())
                    append(':')
                    append(types.getOrElse(i) { EqFilterType.PEAKING.engineCode })
                    append(';')
                }
            }
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is PeqPlan) return false
            return freqsHz.contentEquals(other.freqsHz) &&
                gainsDb.contentEquals(other.gainsDb) &&
                qs.contentEquals(other.qs) &&
                types.contentEquals(other.types)
        }

        override fun hashCode(): Int {
            var result = freqsHz.contentHashCode()
            result = result * 31 + gainsDb.contentHashCode()
            result = result * 31 + qs.contentHashCode()
            result = result * 31 + types.contentHashCode()
            return result
        }

        companion object {
            val EMPTY = PeqPlan(FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0))
        }
    }

    /** 一次 FX 下发的参数（映射 `SpatialFx` 全部参数；未启用混响时 wet 比例保持 0）。 */
    data class FxPlan(
        val enabled: Boolean,
        val balance: Float,
        val width: Float,
        val damp: Float = CLEAN_FX_DAMP,
        val filterHz: Float = DEFAULT_FX_FILTER_HZ,
        val delayMs: Float = DEFAULT_FX_DELAY_MS,
        val size: Float = DEFAULT_FX_SIZE,
        val mix: Float = CLEAN_FX_MIX,
        val feedback: Float = CLEAN_FX_FEEDBACK,
    ) {
        fun signature(): String = listOf(
            if (enabled) 1 else 0,
            (balance * 1000f).roundToInt(),
            (width * 1000f).roundToInt(),
            (damp * 1000f).roundToInt(),
            filterHz.roundToInt(),
            delayMs.roundToInt(),
            (size * 1000f).roundToInt(),
            (mix * 1000f).roundToInt(),
            (feedback * 1000f).roundToInt(),
        ).joinToString(":")

        companion object {
            val OFF = FxPlan(enabled = false, balance = 0f, width = 1f)
        }
    }

    // ============================ PEQ ============================

    fun peqPlan(config: EqualizerConfig): PeqPlan {
        if (!config.enabled || config.bands.isEmpty()) return PeqPlan.EMPTY
        return peqPlan(config.bands)
    }

    /**
     * 把 PEQ 与独立低/高音搁架音色合并成一次下发计划。
     *
     * 仅在引擎支持滤波器类型（[supportsFilterTypes] = true）时附加搁架段，避免在不支持
     * `LowShelf` / `HighShelf` 的旧库上把搁架误算成普通峰值滤波。
     */
    fun peqPlan(
        equalizer: EqualizerConfig,
        tone: ToneConfig,
        supportsFilterTypes: Boolean,
    ): PeqPlan {
        val baseBands = if (equalizer.enabled) equalizer.bands else emptyList()
        if (!supportsFilterTypes || !tone.anyActive) {
            return if (baseBands.isEmpty()) PeqPlan.EMPTY else peqPlan(baseBands)
        }
        val combined = ArrayList<EqBand>(baseBands.size + 2)
        combined.addAll(baseBands)
        if (abs(tone.bassGainDb) >= MIN_AUDIBLE_GAIN_DB && combined.size < EqualizerConfig.MAX_BAND_COUNT) {
            combined += EqBand(
                gainDb = tone.bassGainDb.coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB),
                frequencyHz = ToneConfig.BASS_FREQ_HZ,
                type = EqFilterType.LOW_SHELF,
                q = ToneConfig.SHELF_Q,
            )
        }
        if (abs(tone.trebleGainDb) >= MIN_AUDIBLE_GAIN_DB && combined.size < EqualizerConfig.MAX_BAND_COUNT) {
            combined += EqBand(
                gainDb = tone.trebleGainDb.coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB),
                frequencyHz = ToneConfig.TREBLE_FREQ_HZ,
                type = EqFilterType.HIGH_SHELF,
                q = ToneConfig.SHELF_Q,
            )
        }
        return if (combined.isEmpty()) PeqPlan.EMPTY else peqPlan(combined)
    }

    /**
     * 纯函数入口（[EqualizerConfig] 的开关判定在外面）。
     *
     * 步骤固定为：夹频点 → 稳定排序 → 同频点合并 → 按**原布局**算 Q → 剔除 0 dB 段。
     * 顺序不能换：先剔 0 dB 再算 Q 会让 Q 随增益改动跳变（见类 KDoc (b)）。
     */
    fun peqPlan(bands: List<EqBand>): PeqPlan {
        if (bands.isEmpty()) return PeqPlan.EMPTY

        // 1. 夹到模型声明的合法区间。引擎自己也会夹（对 f >= fs/2 的段），
        //    但它不知道用户的意图，越界值先在这里变成「用户可见的边界」。
        val clamped = bands.map { band ->
            band.copy(
                frequencyHz = band.frequencyHz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ),
                gainDb = band.gainDb.coerceIn(EqBand.EQ_GAIN_MIN_DB, EqBand.EQ_GAIN_MAX_DB),
                q = band.q?.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX),
            )
        }.sortedBy { it.frequencyHz }

        // 2. 同频点合并：两段落在同一频率上必须相加，串联两个相同 biquad 等于增益翻倍，
        //    但用户看到的是「两段各 +6」，此处语义应当是「这一频点 +12」。
        //    类型 / 显式 Q 保留先进入合并的那一段（同频不同类型是极罕见的手拖碰撞，
        //    增益相加已是最不差的语义；Q / 类型串联没有唯一正确答案）。
        val merged = ArrayList<EqBand>(clamped.size)
        for (band in clamped) {
            val last = merged.lastOrNull()
            if (last != null &&
                last.type == band.type &&
                abs(last.frequencyHz - band.frequencyHz) < SAME_FREQ_EPSILON_HZ
            ) {
                merged[merged.lastIndex] = last.copy(
                    gainDb = (last.gainDb + band.gainDb).coerceIn(-MAX_MERGED_GAIN_DB, MAX_MERGED_GAIN_DB),
                )
            } else {
                merged += band
            }
        }

        // 引擎最多 30 段；超出截断（UI 已禁止添加，这里只兜底坏数据 / 旧文件）。
        val capped = if (merged.size > EqualizerConfig.MAX_BAND_COUNT) {
            merged.take(EqualizerConfig.MAX_BAND_COUNT)
        } else {
            merged
        }

        // 3. 自动 Q 用合并后的完整布局算（布局是稳定的，与增益无关）；
        //    用户显式指定 Q 的段用用户值覆盖自动推导。
        val layout = capped.map { it.frequencyHz }
        val autoQs = FloatArray(capped.size) { i -> qForBand(layout, i) }

        // 4. 剔除「听感上等于旁路」的段。峰值 / 高架 / 低架是增益型滤波器，0 dB 即直通；
        //    但低通 / 高通 / 陷波是拓扑滤波器，增益对它们无意义、0 dB 也在改变信号，绝不能丢。
        val freqs = ArrayList<Float>(capped.size)
        val gains = ArrayList<Float>(capped.size)
        val keptQs = ArrayList<Float>(capped.size)
        val keptTypes = ArrayList<Int>(capped.size)
        for (i in capped.indices) {
            val band = capped[i]
            val bypassed = band.type.gainBased && abs(band.gainDb) < MIN_AUDIBLE_GAIN_DB
            if (bypassed) continue
            freqs += band.frequencyHz
            gains += band.gainDb
            keptQs += band.q ?: autoQs[i]
            keptTypes += band.type.engineCode
        }
        if (freqs.isEmpty()) return PeqPlan.EMPTY

        return PeqPlan(
            freqs.toFloatArray(),
            gains.toFloatArray(),
            keptQs.toFloatArray(),
            keptTypes.toIntArray(),
        )
    }

    /**
     * 第 [index] 段应采用的 Q：把它的通带铺到**相邻两段的几何中点之间**。
     *
     * - 中间段：`BW = ½·log2(f[i+1] / f[i−1])` ——
     *   左边界是 `√(f[i−1]·f[i])`、右边界是 `√(f[i]·f[i+1])`，两者之比正好是 `√(f[i+1]/f[i−1])`。
     *   ⚠️ 不能直接取 `log2(f[i+1]/f[i−1])`（那是**两个**间距，会把 Q 算小一半，
     *   5 段默认布局下会得到 Q≈0.27 的「一大坨」，拉任何一段都像整体提亮）；
     * - 端点段：只有一侧邻居，按该间距整体铺开（低频段顺势覆盖次低频，符合听感预期）；
     * - 只有一段时退回 1 倍频程（Q≈1.41），与最常见的单段 PEQ 直觉一致。
     */
    fun qForBand(freqs: List<Float>, index: Int): Float {
        require(index in freqs.indices) { "band index $index out of ${freqs.size}" }
        if (freqs.size <= 1) return qForBandwidth(1.0f)

        val bandwidth = when (index) {
            0 -> log2(freqs[1] / freqs[0])
            freqs.lastIndex -> log2(freqs[index] / freqs[index - 1])
            else -> 0.5f * log2(freqs[index + 1] / freqs[index - 1])
        }
        return qForBandwidth(bandwidth)
    }

    /**
     * 带宽（倍频程）→ Q。
     *
     * 峰值滤波器的 −3 dB 带宽 `BW`（倍频程）与 Q 的关系：
     * `Q = √(2^BW) / (2^BW − 1)`。BW = 1 时 Q = √2 ≈ 1.414；
     * BW → 0（极窄）时 Q 单调增大。这条式子与 RBJ Audio EQ Cookbook 的
     * `alpha = sin(w0)/(2Q)` 一致，只是把「用户可理解的倍频程」换成引擎要的 Q。
     */
    fun qForBandwidth(octaves: Float): Float {
        val bw = octaves.coerceIn(MIN_BANDWIDTH_OCT, MAX_BANDWIDTH_OCT)
        val ratio = 2.0.pow(bw.toDouble()).toFloat()
        val q = sqrt(ratio) / (ratio - 1f)
        // 落到 0.01 分辨率：引擎按 f32 存，多留几位没有意义，反而让指纹抖动。
        return (q * 100f).roundToInt() / 100f
    }

    /**
     * 用户 BW 选项（0.10 ~ 4.00 倍频程）→ Q（保留 0.001 精度以便 BW ↔ Q 往返一致）。
     *
     * 与 [qForBandwidth] 使用同一条 RBJ 恒等式 `Q = √(2^BW) / (2^BW − 1)`，
     * 仅放宽下限到 [USER_MIN_BANDWIDTH_OCT] 以覆盖窄带修整，并夹紧到 [EqBand.EQ_Q_MIN]..[EqBand.EQ_Q_MAX]。
     */
    fun qFromBandwidth(octaves: Float): Float {
        val bw = octaves.coerceIn(USER_MIN_BANDWIDTH_OCT, USER_MAX_BANDWIDTH_OCT)
        val ratio = 2.0.pow(bw.toDouble())
        val q = (sqrt(ratio) / (ratio - 1.0)).toFloat()
            .coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
        return (q * 1000f).roundToInt() / 1000f
    }

    /**
     * Q → 带宽 BW（倍频程，保留 0.01 oct）。
     *
     * 由 `Q = √(2^BW) / (2^BW − 1)` 反解 `√(2^BW) = (1 + √(1 + 4Q²)) / (2Q)`，
     * 得 `BW = 2 · log2((1 + √(1 + 4Q²)) / (2Q))`。
     */
    fun bandwidthForQ(q: Float): Float {
        val safeQ = q.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX).toDouble()
        val r = (1.0 + sqrt(1.0 + 4.0 * safeQ * safeQ)) / (2.0 * safeQ)
        val bw = (2.0 * log2(r)).toFloat()
        return (bw * 100f).roundToInt() / 100f
    }

    // ============================ FX ============================

    /**
     * 混音能力 → FX 参数。
     *
     * - [MixerConfig.monoOutput] 开启时强制 `width = 0f`（声道折叠为单声道）；
     * - 否则优先使用 [MixerConfig.stereoWidth]（0..2，1.0 为原样），偏离 1.0 时直接映射；
     *   若 [MixerConfig.stereoWidth] 仍为 1.0 而旧字段 [MixerConfig.virtualizerStrength] > 0，则兼容映射到 `1.0..1.5`；
     * - [MixerConfig.reverbPreset] 为 [ReverbPreset.OFF] 时 `mix/feedback/damp` 显式清零，避免带出默认混响尾巴；
     * - [normalizedFx] 为 `true` 时（FlickEngine apiLevel ≥ 5，已合入 `wet_norm` 湿声/反馈归一化），
     *   下发完整可听的房间混响参数；旧版未归一化二进制保持安全低反馈参数防自激。
     */
    fun fxPlan(config: MixerConfig, normalizedFx: Boolean = false): FxPlan {
        val balance = config.balance.coerceIn(MixerConfig.BALANCE_MIN, MixerConfig.BALANCE_MAX)
        val width = when {
            config.monoOutput -> 0f
            abs(config.stereoWidth - MixerConfig.DEFAULT_STEREO_WIDTH) > 1e-4f ->
                config.stereoWidth.coerceIn(MixerConfig.STEREO_WIDTH_MIN, MixerConfig.STEREO_WIDTH_MAX)
            else -> 1f + config.virtualizerStrength
                .coerceIn(MixerConfig.VIRTUALIZER_MIN, MixerConfig.VIRTUALIZER_MAX) * 0.5f
        }
        val reverb = reverbParamsFor(config.reverbPreset, normalizedFx)
        val enabled = abs(balance) > 1e-4f ||
            abs(width - 1f) > 1e-4f ||
            config.reverbPreset != ReverbPreset.OFF
        return if (enabled) {
            FxPlan(
                enabled = true,
                balance = balance,
                width = width,
                damp = reverb.damp,
                filterHz = reverb.filterHz,
                delayMs = reverb.delayMs,
                size = reverb.size,
                mix = reverb.mix,
                feedback = reverb.feedback,
            )
        } else {
            FxPlan.OFF
        }
    }

    private data class SpatialReverbTuning(
        val damp: Float,
        val filterHz: Float,
        val delayMs: Float,
        val size: Float,
        val mix: Float,
        val feedback: Float,
    )

    private fun reverbParamsFor(
        preset: ReverbPreset,
        normalizedFx: Boolean,
    ): SpatialReverbTuning = if (normalizedFx) {
        normalizedReverbParamsFor(preset)
    } else {
        legacyReverbParamsFor(preset)
    }

    private fun normalizedReverbParamsFor(preset: ReverbPreset): SpatialReverbTuning = when (preset) {
        ReverbPreset.OFF -> SpatialReverbTuning(
            damp = CLEAN_FX_DAMP,
            filterHz = DEFAULT_FX_FILTER_HZ,
            delayMs = DEFAULT_FX_DELAY_MS,
            size = DEFAULT_FX_SIZE,
            mix = CLEAN_FX_MIX,
            feedback = CLEAN_FX_FEEDBACK,
        )
        ReverbPreset.STUDIO -> SpatialReverbTuning(
            damp = 0.55f,
            filterHz = 5_500f,
            delayMs = 45f,
            size = 0.28f,
            mix = 0.18f,
            feedback = 0.32f,
        )
        ReverbPreset.SMALL_ROOM -> SpatialReverbTuning(
            damp = 0.50f,
            filterHz = 6_000f,
            delayMs = 75f,
            size = 0.42f,
            mix = 0.22f,
            feedback = 0.40f,
        )
        ReverbPreset.MEDIUM_ROOM -> SpatialReverbTuning(
            damp = 0.45f,
            filterHz = 6_500f,
            delayMs = 120f,
            size = 0.58f,
            mix = 0.26f,
            feedback = 0.48f,
        )
        ReverbPreset.LARGE_ROOM -> SpatialReverbTuning(
            damp = 0.38f,
            filterHz = 6_800f,
            delayMs = 180f,
            size = 0.72f,
            mix = 0.30f,
            feedback = 0.55f,
        )
        ReverbPreset.HALL -> SpatialReverbTuning(
            damp = 0.32f,
            filterHz = 7_200f,
            delayMs = 240f,
            size = 0.85f,
            mix = 0.34f,
            feedback = 0.62f,
        )
        ReverbPreset.CHURCH -> SpatialReverbTuning(
            damp = 0.26f,
            filterHz = 6_400f,
            delayMs = 340f,
            size = 0.94f,
            mix = 0.38f,
            feedback = 0.68f,
        )
        ReverbPreset.PLATE -> SpatialReverbTuning(
            damp = 0.15f,
            filterHz = 9_500f,
            delayMs = 140f,
            size = 0.68f,
            mix = 0.32f,
            feedback = 0.56f,
        )
    }

    private fun legacyReverbParamsFor(preset: ReverbPreset): SpatialReverbTuning = when (preset) {
        ReverbPreset.OFF -> SpatialReverbTuning(
            damp = CLEAN_FX_DAMP,
            filterHz = DEFAULT_FX_FILTER_HZ,
            delayMs = DEFAULT_FX_DELAY_MS,
            size = DEFAULT_FX_SIZE,
            mix = CLEAN_FX_MIX,
            feedback = CLEAN_FX_FEEDBACK,
        )
        ReverbPreset.STUDIO -> SpatialReverbTuning(
            damp = 0.55f,
            filterHz = 5_500f,
            delayMs = 32f,
            size = 0.25f,
            mix = 0.12f,
            feedback = 0.18f,
        )
        ReverbPreset.SMALL_ROOM -> SpatialReverbTuning(
            damp = 0.50f,
            filterHz = 5_800f,
            delayMs = 48f,
            size = 0.36f,
            mix = 0.15f,
            feedback = 0.22f,
        )
        ReverbPreset.MEDIUM_ROOM -> SpatialReverbTuning(
            damp = 0.46f,
            filterHz = 6_200f,
            delayMs = 72f,
            size = 0.48f,
            mix = 0.18f,
            feedback = 0.24f,
        )
        ReverbPreset.LARGE_ROOM -> SpatialReverbTuning(
            damp = 0.42f,
            filterHz = 6_400f,
            delayMs = 105f,
            size = 0.60f,
            mix = 0.20f,
            feedback = 0.25f,
        )
        ReverbPreset.HALL -> SpatialReverbTuning(
            damp = 0.36f,
            filterHz = 6_800f,
            delayMs = 145f,
            size = 0.74f,
            mix = 0.22f,
            feedback = 0.26f,
        )
        ReverbPreset.CHURCH -> SpatialReverbTuning(
            damp = 0.30f,
            filterHz = 6_000f,
            delayMs = 195f,
            size = 0.86f,
            mix = 0.25f,
            feedback = 0.27f,
        )
        ReverbPreset.PLATE -> SpatialReverbTuning(
            damp = 0.20f,
            filterHz = 8_500f,
            delayMs = 88f,
            size = 0.58f,
            mix = 0.20f,
            feedback = 0.25f,
        )
    }

    /**
     * FX 的三个「必须显式清零」的参数。
     *
     * 引擎 `SpatialFx` 的 `enabled=true` 会**同时**启用延迟线混响（固定 240 ms）与立体声加宽，
     * 两者共用 `enabled` 一个开关。只用平衡 / 立体声宽度而未选混响时，
     * `mix`（湿声比例）与 `feedback`（反馈量）必须写 0，否则会附带可听混响尾巴。
     */
    const val CLEAN_FX_MIX = 0f
    const val CLEAN_FX_FEEDBACK = 0f
    const val CLEAN_FX_DAMP = 0f
    const val DEFAULT_FX_FILTER_HZ = 6_800f
    const val DEFAULT_FX_DELAY_MS = 240f
    const val DEFAULT_FX_SIZE = 0.5f

    // ============================ 前级增益 ============================

    /**
     * 前级增益的一次下发参数（与 JNI `nativeSetPreampGain(gainDb)` 一一对应）。
     *
     * [active] 为 false 时表示**应当把前级归零**（整条链关着，或增益在听感阈值内）——
     * 引擎收到 0 dB 就是一次乘法都不做，调用方不必自己判断"要不要发"。
     */
    data class PreampPlan(val gainDb: Float) {
        /** 是否需要这一级；`false` 时下发 0 dB 让引擎旁路。 */
        val active: Boolean get() = abs(gainDb) > AudioEffectConfig.PREAMP_AUDIBLE_DB

        /** 参数指纹（0.01 dB 分辨率）：值没变就不该重复下发。 */
        fun signature(): String = (gainDb * 100f).roundToInt().toString()

        companion object {
            val OFF = PreampPlan(0f)
        }
    }

    /**
     * [AudioEffectConfig.preampDb] → 输入级增益。
     *
     * 跟随整条链的 [AudioEffectConfig.enabled]：链关着时前级也必须归零，
     * 否则「关掉音效」还会静默改变音量 —— 那是比没有开关更糟的行为。
     */
    fun preampPlan(config: AudioEffectConfig): PreampPlan {
        if (!config.enabled) return PreampPlan.OFF
        val db = config.preampDb
            .takeIf { it.isFinite() }
            ?.coerceIn(AudioEffectConfig.PREAMP_MIN_DB, AudioEffectConfig.PREAMP_MAX_DB)
            ?: return PreampPlan.OFF
        // 归一到 OFF：否则 0.03 dB 这类听不见的值会留下一个与 OFF 不同、但效果相同的指纹，
        // 每次开关音效都白下发一次。
        return PreampPlan(db).takeIf { it.active } ?: PreampPlan.OFF
    }

    // ============================ 动态处理（响度均衡 / 防爆音） ============================

    /**
     * [LevelingConfig] → 引擎 compressor + limiter 的参数。
     *
     * ### 映射为什么是这样的
     * 用户的两个旋钮是「目标响度」与「防爆音」，而引擎要的是压缩器五参数 +
     * 限幅器三参数。这里做一次**保守的启发式**映射，不追求广播级响度归一：
     * - `targetLevelDb` 直接当压缩阈值：目标越低，越早开始压；
     * - `ratio = 3` / `attack = 10ms` / `release = 200ms`：慢启动快释放之外的
     *   常见折中，快了会抽吸、慢了会漏过峰值；
     * - `makeupGainDb = −targetLevelDb / 2`：只补回一半被压掉的电平，
     *   避免「压完再全补回去」等于没压，同时不至于让轻的段落更轻；
     * - 限幅器固定 `ceiling = −1 dBFS / release = 100ms`，是防爆音（preventClipping）
     *   的硬底，与用户目标响度解耦。
     *
     * 全部是**纯数值**，不碰引擎、不查能力位，便于单测逐条钉住。
     */
    data class DynamicsPlan(
        val compressorEnabled: Boolean,
        val thresholdDb: Float,
        val ratio: Float,
        val attackMs: Float,
        val releaseMs: Float,
        val makeupGainDb: Float,
        val limiterEnabled: Boolean,
        val inputGainDb: Float,
        val ceilingDb: Float,
        val limiterReleaseMs: Float,
    ) {
        fun signature(): String = listOf(
            compressorEnabled, thresholdDb, ratio, attackMs, releaseMs, makeupGainDb,
            limiterEnabled, inputGainDb, ceilingDb, limiterReleaseMs,
        ).joinToString(":") { if (it is Float) (it * 100f).roundToInt().toString() else it.toString() }

        companion object {
            val OFF = DynamicsPlan(
                compressorEnabled = false,
                thresholdDb = LevelingConfig.DEFAULT_TARGET_LEVEL_DB,
                ratio = 3f,
                attackMs = 10f,
                releaseMs = 200f,
                makeupGainDb = 0f,
                limiterEnabled = false,
                inputGainDb = 0f,
                ceilingDb = -1f,
                limiterReleaseMs = 100f,
            )
        }
    }

    fun dynamicsPlan(config: LevelingConfig, overallEnabled: Boolean): DynamicsPlan =
        dynamicsPlan(
            leveling = config,
            compressor = CompressorConfig(),
            limiter = LimiterConfig(),
            overallEnabled = overallEnabled,
        )

    /**
     * 合并「响度均衡」「专业动态压缩器」与「独立峰值保护限幅器」为单份下发计划。
     *
     * 优先级：显式开启专业压缩器时使用其五项参数；否则由响度均衡的启发式参数接管。
     * 限幅器在独立开关开启或「响度均衡 + 防爆音」开启时激活；两者同开取更保守的削顶上限。
     */
    fun dynamicsPlan(
        leveling: LevelingConfig,
        compressor: CompressorConfig,
        limiter: LimiterConfig,
        overallEnabled: Boolean,
    ): DynamicsPlan {
        if (!overallEnabled) return DynamicsPlan.OFF

        val compEnabled = compressor.enabled || leveling.enabled
        val target = leveling.targetLevelDb.coerceIn(
            LevelingConfig.TARGET_LEVEL_MIN_DB,
            LevelingConfig.TARGET_LEVEL_MAX_DB,
        )
        val thresholdDb = if (compressor.enabled) {
            compressor.thresholdDb.coerceIn(CompressorConfig.THRESHOLD_MIN_DB, CompressorConfig.THRESHOLD_MAX_DB)
        } else {
            target
        }
        val ratio = if (compressor.enabled) {
            compressor.ratio.coerceIn(CompressorConfig.RATIO_MIN, CompressorConfig.RATIO_MAX)
        } else {
            3f
        }
        val attackMs = if (compressor.enabled) {
            compressor.attackMs.coerceIn(CompressorConfig.ATTACK_MIN_MS, CompressorConfig.ATTACK_MAX_MS)
        } else {
            10f
        }
        val releaseMs = if (compressor.enabled) {
            compressor.releaseMs.coerceIn(CompressorConfig.RELEASE_MIN_MS, CompressorConfig.RELEASE_MAX_MS)
        } else {
            200f
        }
        val makeupGainDb = if (compressor.enabled) {
            compressor.makeupGainDb.coerceIn(CompressorConfig.MAKEUP_MIN_DB, CompressorConfig.MAKEUP_MAX_DB)
        } else if (leveling.enabled) {
            (-target * 0.5f).coerceIn(0f, 6f)
        } else {
            0f
        }

        val levelingLimiter = leveling.enabled && leveling.preventClipping
        val limiterEnabled = limiter.enabled || levelingLimiter
        val ceilingDb = when {
            limiter.enabled && levelingLimiter -> minOf(
                limiter.ceilingDb.coerceIn(LimiterConfig.CEILING_MIN_DB, LimiterConfig.CEILING_MAX_DB),
                -1f,
            )
            limiter.enabled -> limiter.ceilingDb.coerceIn(LimiterConfig.CEILING_MIN_DB, LimiterConfig.CEILING_MAX_DB)
            else -> -1f
        }
        val limiterReleaseMs = if (limiter.enabled) {
            limiter.releaseMs.coerceIn(LimiterConfig.RELEASE_MIN_MS, LimiterConfig.RELEASE_MAX_MS)
        } else {
            100f
        }

        return DynamicsPlan(
            compressorEnabled = compEnabled,
            thresholdDb = thresholdDb,
            ratio = ratio,
            attackMs = attackMs,
            releaseMs = releaseMs,
            makeupGainDb = makeupGainDb,
            limiterEnabled = limiterEnabled,
            inputGainDb = 0f,
            ceilingDb = ceilingDb,
            limiterReleaseMs = limiterReleaseMs,
        )
    }

    // ============================ FFT 卷积 / 脉冲响应 ============================

    /** 一次 FFT 卷积下发参数（与 JNI `nativeSetConvolver` 一一对应）。 */
    data class ConvolverPlan(
        val enabled: Boolean,
        val irPath: String,
        /** 湿声比例（0..1，供引擎使用）。 */
        val mix: Float,
        val gainDb: Float,
        val normalize: Boolean,
    ) {
        val active: Boolean get() = enabled && irPath.isNotBlank()

        fun signature(): String = listOf(
            if (active) 1 else 0,
            irPath,
            (mix * 1000f).roundToInt(),
            (gainDb * 100f).roundToInt(),
            if (normalize) 1 else 0,
        ).joinToString(":")

        companion object {
            val OFF = ConvolverPlan(
                enabled = false,
                irPath = "",
                mix = 1f,
                gainDb = 0f,
                normalize = true,
            )
        }
    }

    fun convolverPlan(config: ConvolverConfig, overallEnabled: Boolean): ConvolverPlan {
        if (!overallEnabled) return ConvolverPlan.OFF
        val path = config.irPath.trim()
        val mix = config.mix
            .takeIf { it.isFinite() }
            ?.coerceIn(ConvolverConfig.MIX_MIN, ConvolverConfig.MIX_MAX)
            ?.div(100f)
            ?: 1f
        val gainDb = config.gainDb
            .takeIf { it.isFinite() }
            ?.coerceIn(ConvolverConfig.GAIN_MIN_DB, ConvolverConfig.GAIN_MAX_DB)
            ?: 0f
        return ConvolverPlan(
            enabled = config.enabled && path.isNotEmpty(),
            irPath = path,
            mix = mix,
            gainDb = gainDb,
            normalize = config.normalize,
        )
    }

    // ============================ 空间声场增强（360° 环绕 / 全景 / 互馈） ============================

    /** 一次空间声场下发参数（与 JNI `nativeSetSpatial` 一一对应）。 */
    data class SpatialPlan(
        val surroundEnabled: Boolean,
        val surroundIntensity: Float,
        val surroundRotationSpeed: Float,
        val panoramicEnabled: Boolean,
        val panoramicIntensity: Float,
        val panoramicAzimuth: Float,
        val panoramicElevation: Float,
        val crossfeedEnabled: Boolean,
        val crossfeedLowCutHz: Float,
        val crossfeedHighCutHz: Float,
        val crossfeedAttenuationDb: Float,
    ) {
        val active: Boolean get() = surroundEnabled || panoramicEnabled || crossfeedEnabled

        fun signature(): String = listOf(
            if (surroundEnabled) 1 else 0,
            (surroundIntensity * 10f).roundToInt(),
            (surroundRotationSpeed * 10f).roundToInt(),
            if (panoramicEnabled) 1 else 0,
            (panoramicIntensity * 10f).roundToInt(),
            (panoramicAzimuth * 10f).roundToInt(),
            (panoramicElevation * 10f).roundToInt(),
            if (crossfeedEnabled) 1 else 0,
            crossfeedLowCutHz.roundToInt(),
            crossfeedHighCutHz.roundToInt(),
            (crossfeedAttenuationDb * 100f).roundToInt(),
        ).joinToString(":")

        companion object {
            val OFF = SpatialPlan(
                surroundEnabled = false,
                surroundIntensity = SpatialEffectsConfig.DEFAULT_SURROUND_INTENSITY,
                surroundRotationSpeed = SpatialEffectsConfig.DEFAULT_SURROUND_ROTATION_SPEED,
                panoramicEnabled = false,
                panoramicIntensity = SpatialEffectsConfig.DEFAULT_PANORAMIC_INTENSITY,
                panoramicAzimuth = 0f,
                panoramicElevation = 0f,
                crossfeedEnabled = false,
                crossfeedLowCutHz = SpatialEffectsConfig.DEFAULT_CROSSFEED_LOW_CUT_HZ,
                crossfeedHighCutHz = SpatialEffectsConfig.DEFAULT_CROSSFEED_HIGH_CUT_HZ,
                crossfeedAttenuationDb = SpatialEffectsConfig.DEFAULT_CROSSFEED_ATTENUATION_DB,
            )
        }
    }

    fun spatialPlan(config: SpatialEffectsConfig, overallEnabled: Boolean): SpatialPlan {
        if (!overallEnabled) return SpatialPlan.OFF
        return SpatialPlan(
            surroundEnabled = config.surround360Enabled,
            surroundIntensity = config.surround360Intensity
                .coerceIn(SpatialEffectsConfig.INTENSITY_MIN, SpatialEffectsConfig.INTENSITY_MAX),
            surroundRotationSpeed = config.surround360RotationSpeed
                .coerceIn(SpatialEffectsConfig.ROTATION_MIN_DEG_S, SpatialEffectsConfig.ROTATION_MAX_DEG_S),
            panoramicEnabled = config.panoramic360Enabled,
            panoramicIntensity = config.panoramic360Intensity
                .coerceIn(SpatialEffectsConfig.INTENSITY_MIN, SpatialEffectsConfig.INTENSITY_MAX),
            panoramicAzimuth = config.panoramic360AzimuthDegrees
                .coerceIn(SpatialEffectsConfig.AZIMUTH_MIN_DEG, SpatialEffectsConfig.AZIMUTH_MAX_DEG),
            panoramicElevation = config.panoramic360ElevationDegrees
                .coerceIn(SpatialEffectsConfig.ELEVATION_MIN_DEG, SpatialEffectsConfig.ELEVATION_MAX_DEG),
            crossfeedEnabled = config.crossfeedEnabled,
            crossfeedLowCutHz = config.crossfeedLowCutHz
                .coerceIn(SpatialEffectsConfig.CROSSFEED_LOW_CUT_MIN_HZ, SpatialEffectsConfig.CROSSFEED_LOW_CUT_MAX_HZ),
            crossfeedHighCutHz = config.crossfeedHighCutHz
                .coerceIn(SpatialEffectsConfig.CROSSFEED_HIGH_CUT_MIN_HZ, SpatialEffectsConfig.CROSSFEED_HIGH_CUT_MAX_HZ),
            crossfeedAttenuationDb = config.crossfeedAttenuationDb
                .coerceIn(SpatialEffectsConfig.CROSSFEED_ATTENUATION_MIN_DB, SpatialEffectsConfig.CROSSFEED_ATTENUATION_MAX_DB),
        )
    }

    /** 一次 Eary's Spatial Expander 上混下发参数（与 JNI `nativeSetUpmixer` 一一对应）。 */
    data class UpmixerPlan(
        val enabled: Boolean,
        val layout: Int,
        val stretch: Float,
        val quality: Int,
        val mix: Float,
    ) {
        val active: Boolean get() = enabled && mix > 0.01f

        fun signature(): String = listOf(
            if (enabled) 1 else 0,
            layout,
            (stretch * 10f).roundToInt(),
            quality,
            (mix * 10f).roundToInt(),
        ).joinToString(":")

        companion object {
            val OFF = UpmixerPlan(
                enabled = false,
                layout = SpatialEffectsConfig.DEFAULT_UPMIXER_LAYOUT,
                stretch = SpatialEffectsConfig.DEFAULT_UPMIXER_STRETCH,
                quality = SpatialEffectsConfig.DEFAULT_UPMIXER_QUALITY,
                mix = SpatialEffectsConfig.DEFAULT_UPMIXER_MIX,
            )
        }
    }

    fun upmixerPlan(config: SpatialEffectsConfig, overallEnabled: Boolean): UpmixerPlan {
        if (!overallEnabled) return UpmixerPlan.OFF
        return UpmixerPlan(
            enabled = config.upmixerEnabled,
            layout = config.upmixerLayout.coerceIn(
                SpatialEffectsConfig.UPMIXER_LAYOUT_30,
                SpatialEffectsConfig.UPMIXER_LAYOUT_91,
            ),
            stretch = config.upmixerStretch.coerceIn(
                SpatialEffectsConfig.UPMIXER_STRETCH_MIN,
                SpatialEffectsConfig.UPMIXER_STRETCH_MAX,
            ),
            quality = config.upmixerQuality.coerceIn(
                SpatialEffectsConfig.UPMIXER_QUALITY_LOW,
                SpatialEffectsConfig.UPMIXER_QUALITY_HIGH,
            ),
            mix = config.upmixerMix.coerceIn(
                SpatialEffectsConfig.UPMIXER_MIX_MIN,
                SpatialEffectsConfig.UPMIXER_MIX_MAX,
            ),
        )
    }
}
