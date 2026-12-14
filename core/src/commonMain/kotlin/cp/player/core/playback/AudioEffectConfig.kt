package cp.player.core.playback

import kotlin.math.abs

/**
 * 音效参数模型（平台无关）。
 *
 * ### 为什么是一个整体对象而不是三个独立 setter
 *
 * 各块效果（前级 / PEQ / 混音 / 响度均衡）最终都要落到**同一条音频效果链**上
 * （Android 是 `DynamicsProcessing` 的一个实例：各段 EQ + 各声道增益 + 动态处理
 * 在同一个 effect 里）。三个独立 setter 会让每次调节都"重建链"或"局部改一段"，
 * 前者导致听感断续，后者容易漏掉必须一起改的耦合参数
 * （例如：响度均衡的压限阈值与 PEQ 的增益会互相影响）。
 *
 * 传一个不可变快照进去、由平台层一次性 diff 应用，是唯一不会漏的做法。
 *
 * ### 各字段的单位与范围（UI 与平台层共用，不要在别处再写一遍）
 * - 前级增益：[PREAMP_MIN_DB] ~ [PREAMP_MAX_DB]，单位 dB，`0` = 直通。
 * - 增益：[EqBand.EQ_GAIN_MIN_DB] ~ [EqBand.EQ_GAIN_MAX_DB]，单位 dB。
 * - 频率：[EqBand.EQ_FREQ_MIN_HZ] ~ [EqBand.EQ_FREQ_MAX_HZ]，单位 Hz。
 * - 声道平衡：[MixerConfig.BALANCE_MIN] ~ [MixerConfig.BALANCE_MAX]，
 *   `0` = 居中，负 = 偏左，正 = 偏右。
 */
data class AudioEffectConfig(
    /** 整体开关。关掉时平台层应销毁效果链、回到直通（bit-perfect 观感）。 */
    val enabled: Boolean = false,
    /**
     * 前级增益（dB），整条效果链的**输入级**。
     *
     * ### 为什么需要它（AutoEQ 的正增益必须有地方扣）
     *
     * PEQ 各段的可调范围是 ±12 dB，而 AutoEQ 导出的曲线经常带 +6…+9 dB 的低频抬升。
     * 数字域里抬升不受 0 dBFS 限制地叠上去，最终靠输出端硬削波 —— 听着就是"糊"。
     * AutoEQ 文件自己就带一行 `Preamp: -x dB`，正是给这些正增益留余量的负前级。
     * 没有这个字段时那份建议值只能当提示文字（见 [AutoEqParser.Result.preampDb]），
     * 用户得自己去拉系统音量，而那会连带改掉所有其它声音。
     *
     * ### 位置：EQ 之前、动态处理之前
     *
     * 引擎侧把前级乘在**读入缓冲之后、PEQ 之前**，于是它同时满足两件事：
     * 1. 给 PEQ 的正增益留出余量（负前级是真减电平，不是"少抬一点"）；
     * 2. 限幅器 / 压缩器看到的就是已经扣过的电平，防爆音判断不会被前级骗过去。
     * 反过来放在链尾（跟音量一起乘）会让正前级绕过限幅器，那是错的。
     *
     * ### 与用户音量的关系
     *
     * 前级**不**替代音量滑杆：它作用在 DSP 内部，音量仍由平台音量 / 系统音量控制。
     * 这也是它与 [LevelingConfig.targetLevelDb] 的区别 —— 后者是压限器的目标电平，
     * 前级是一次静态增益。
     *
     * `0` = 直通。[PREAMP_MIN_DB] ~ [PREAMP_MAX_DB]。
     * 平台不支持时（能力位 `supportsPreamp` 为 false）UI 不出现该控件。
     */
    val preampDb: Float = 0f,
    /** PEQ 各段（固定 [EqualizerConfig.EQ_BAND_COUNT] 段）。 */
    val equalizer: EqualizerConfig = EqualizerConfig(),
    /** 混音：声道平衡 / 声像 + 空间感强度。 */
    val mixer: MixerConfig = MixerConfig(),
    /** 音量均衡：实时响度均衡 / 防爆音。 */
    val leveling: LevelingConfig = LevelingConfig(),
) {
    /**
     * 任一子功能是否处于开启状态。
     *
     * [enabled] **应当**等于本值 —— 设置页在提交时会用 `copy(enabled = …)` 补齐
     * （见 `AudioEffectSettingsScreen.commit`）。把它做成计算属性而不是让调用方
     * 各自去 `||` 一遍：漏写一处就会挂一条什么都不做的效果链。
     *
     * ### ⚠️ 出厂状态必须为 `false`（全默认时**不**挂链）
     *
     * 音效改变信号，即便"全默认"理论上等价于直通，本仓也不默认挂一条效果链 ——
     * 多一条 Android 系统 effect 就多一次音频重采样/回环机会，白白牺牲 bit-perfect
     * 观感，还会让「第一次打开播放页偶发卡顿」这类问题多一个嫌疑。
     * 因此本值**各子项全部按默认参数衡量**：子开关一律看它自己的默认值
     * （`LevelingConfig.preventClipping` 默认为 `true`，但它只在
     * [LevelingConfig.enabled] 为 `true` 时才参与判断）；前级按 `0 dB` 衡量
     * （[PREAMP_AUDIBLE_DB] 以内视为直通，不因为浮点残差挂链）。
     * 这条约束由 `AudioEffectSettingsTest.anyFeatureEnabled tracks the sub switches` 钉死。
     */
    val anyFeatureEnabled: Boolean
        get() = abs(preampDb) > PREAMP_AUDIBLE_DB ||
            equalizer.enabled ||
            leveling.enabled ||
            mixer.balance != 0f ||
            mixer.virtualizerStrength != 0f

    companion object {
        /**
         * 前级增益下限（dB）。
         *
         * 比 EQ 单段的 ±12 更宽：AutoEQ 里"低频 +9 dB + 高架 +6 dB"叠加后需要 −15 甚至
         * −20 才不削波，而下限只影响"能扣多少"，不会引入任何风险（负增益永远是安全的）。
         */
        const val PREAMP_MIN_DB = -24f

        /**
         * 前级增益上限（dB）。
         *
         * 只给到 +12：再高在没有余量的母带上必然削波，属于"能调但一定难听"的档位，
         * 与 EQ 单段上限同一个理由（见 [EqBand.EQ_GAIN_MAX_DB]）。
         */
        const val PREAMP_MAX_DB = 12f

        /** 前级滑杆的量化步长（dB）。0.5 够细，又不至于让指纹每次都变。 */
        const val PREAMP_STEP_DB = 0.5f

        /**
         * 视为"前级等于直通"的阈值（dB）。
         *
         * 与 [FlickPeqMapper.MIN_AUDIBLE_GAIN_DB] 同量级：小于它的增益听不出来，
         * 却会让 [anyFeatureEnabled] 为 true、白白挂一条效果链，所以按 0 处理。
         */
        const val PREAMP_AUDIBLE_DB = 0.05f

        /** `enabled` 关闭时的直通配置。 */
        val OFF = AudioEffectConfig()
    }
}

/**
 * 参数均衡器（PEQ）。
 *
 * ### 默认 5 段，高级模式可变
 *
 * 出厂布局是 5 段（低频 / 中低频 / 中频 / 中高频 / 高频），对齐常见的 5 段均衡器，
 * 也是内置预设与简单推子视图的基准。简单视图下段数保持 5，理由：
 * 1. 大多数用户看得懂、拖得动的段数有限；
 * 2. 定长 5 段让旧版持久化编码是定长数组，键拼错 / 少一段会在解析时整体回落；
 * 3. Android 系统效果链 `DynamicsProcessing` 的 EQ 段数在**构造时**就固定为 5，
 *    运行时增删段需要重建整条效果链（会有一声咔哒）。
 *
 * 但桌面 / Android 原生 FlickEngine 链路（JNI `nativeSetEqualizer`）本身支持最多
 * [MAX_BAND_COUNT] 段、每段自定义频点 / 增益 / Q，因此「高级参数编辑」与 AutoEQ 导入
 * 允许段数在 1..[MAX_BAND_COUNT] 之间变化。持久化已演进为「默认定长 5 段、扩展段变长
 * 且可选带 Q / 类型」的向后兼容编码（见 `AudioEffectSettings.decodeBands`）。
 *
 * ### Q 值
 *
 * FlickEngine 原生链路支持运行时 Q（JNI `qs` 数组）：默认由频点间距自动推导，
 * 用户也可在高级模式里逐段覆盖（[EqBand.q]）。只有 Android `DynamicsProcessing`
 * 系统效果链不支持运行时改 Q / 滤波器类型，该回退链会忽略这两个字段（见 [EqBand]）。
 */
data class EqualizerConfig(
    val enabled: Boolean = false,
    val bands: List<EqBand> = DEFAULT_BANDS,
) {
    companion object {
        /** 默认 / 简单视图 / 内置预设 / Android 系统效果链的固定段数。 */
        const val EQ_BAND_COUNT = 5

        /**
         * 高级模式与 AutoEQ 导入允许的最大段数，与 FlickEngine
         * `equalizer.rs::MAX_BANDS`（30）一致。超出部分引擎也会截断，UI 直接禁止添加。
         */
        const val MAX_BAND_COUNT = 30

        /**
         * 默认 5 段的转折频率（Hz）。
         *
         * 选点对齐常见的 5 段均衡器：60 / 230 / 910 / 3600 / 14000。
         * 用户可在设置页调整这些频点（Android 的 `setCutoffFrequency` 支持）。
         */
        val DEFAULT_FREQUENCIES_HZ = listOf(60f, 230f, 910f, 3600f, 14000f)

        /** 默认各段：增益 0 dB（平直）。 */
        val DEFAULT_BANDS: List<EqBand> =
            DEFAULT_FREQUENCIES_HZ.map { freq -> EqBand(frequencyHz = freq) }
    }
}

/**
 * PEQ 单段。
 *
 * ### Q 值与滤波器类型的平台支持
 *
 * FlickEngine 原生链路（桌面 `DesktopHiResEngine` 与 Android `RustEngine`，
 * 同一份 Rust 引擎）支持每段自定义频点、增益、Q，以及高架 / 低架 / 低通 / 高通 /
 * 陷波等滤波器类型（V3 JNI，apiLevel ≥ 3）。Q 默认按相邻段频点间距自动推导，
 * 用户可在高级模式用 [q] 覆盖；类型由 [type] 指定。
 *
 * 唯一的例外是 Android 系统效果链 `DynamicsProcessing`（`AndroidAudioEffectChain`）：
 * 它的 `EqBand` 只有 `setGain` / `setCutoffFrequency`，**没有** `setQ`，段数也在
 * 构造时固定为 5。该回退链会忽略 [q] / [type]（只按峰值 + 频点 + 增益工作）；
 * 真正的 FlickEngine 播放链路不受此限制。能力位 `AudioEffectCapabilities.supportsFilterTypes`
 * 为 false 时，UI 会明示禁用高架 / 低架等类型，而不是给出看着能用、实际被引擎按峰值
 * 处理的控件 —— 延续本仓「宁可没有，也不要无效控件」的取舍。
 *
 * 各段频点始终可调（FlickEngine 与 Android `setCutoffFrequency` 都支持），
 * 这是与「10 段图形均衡器」的关键区别，因此仍称 PEQ 而非 GEQ。
 *
 * @param gainDb 增益（dB）。`0` = 不改变该频段（对低通 / 高通 / 陷波这类拓扑滤波器
 *   增益无意义，它们即使增益为 0 也在改变信号，见 [EqFilterType.gainBased]）。
 *   [EQ_GAIN_MIN_DB] ~ [EQ_GAIN_MAX_DB]。
 * @param frequencyHz 该段的转折 / 中心频率（Hz）。[EQ_FREQ_MIN_HZ] ~ [EQ_FREQ_MAX_HZ]。
 * @param type 滤波器类型，默认峰值 [EqFilterType.PEAKING]（与旧版 5 段行为一致）。
 * @param q 用户指定的 Q（峰宽）；`null` 表示由映射器按频点间距自动推导。
 *   仅 FlickEngine 原生链路生效；Android `DynamicsProcessing` 回退链忽略。
 */
data class EqBand(
    val gainDb: Float = 0f,
    val frequencyHz: Float = 1000f,
    val type: EqFilterType = EqFilterType.PEAKING,
    val q: Float? = null,
) {
    companion object {
        /** 增益范围（dB）。±12 是「够用且不容易听出失真」的常见上限。 */
        const val EQ_GAIN_MIN_DB = -12f
        const val EQ_GAIN_MAX_DB = 12f

        /** 频率范围（Hz）。下限低于 20Hz 无意义（人耳听不到且会吃掉功放余量）。 */
        const val EQ_FREQ_MIN_HZ = 20f
        const val EQ_FREQ_MAX_HZ = 20000f

        /**
         * 用户可手动指定的 Q 范围。0.1 极宽、18 极窄；覆盖 AutoEQ 常见值（多在 0.4~6）。
         * 自动推导的 Q 也落在这个量级，滑杆用同一区间。
         */
        const val EQ_Q_MIN = 0.1f
        const val EQ_Q_MAX = 18f
    }
}

/**
 * PEQ 单段的滤波器类型。
 *
 * [engineCode] 与 Rust `equalizer.rs` 的类型码一一对应，经 JNI
 * `nativeSetEqualizerV3` 的 `types` 数组下发，**禁止复用或改值**（旧引擎按码识别）。
 *
 * @property token AutoEQ / Equalizer APO 文本里的类型缩写（大小写不敏感），用于导入与持久化。
 * @property engineCode 下发给原生引擎的类型码。
 * @property gainBased 该类型是否由增益（dB）决定曲线形状。`false` 表示拓扑滤波器
 *   （低通 / 高通 / 陷波）：增益对它们无意义，0 dB 也不是旁路，不能被「0 dB 段剔除」规则丢掉。
 */
enum class EqFilterType(
    val token: String,
    val engineCode: Int,
    val gainBased: Boolean,
) {
    PEAKING("PK", 0, true),
    LOW_SHELF("LS", 1, true),
    HIGH_SHELF("HS", 2, true),
    LOW_PASS("LP", 3, false),
    HIGH_PASS("HP", 4, false),
    NOTCH("N", 5, false),
    ;

    companion object {
        /** 按 AutoEQ / Equalizer APO 缩写解析类型；无法识别返回 null（调用方按坏行处理）。 */
        fun fromToken(raw: String?): EqFilterType? {
            val token = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
            return when (token) {
                "PK", "PEAK", "PEAKING", "PEQ" -> PEAKING
                "LS", "LSC", "LOWSHELF", "LOW_SHELF" -> LOW_SHELF
                "HS", "HSC", "HIGHSHELF", "HIGH_SHELF" -> HIGH_SHELF
                "LP", "LPF", "LOWPASS", "LOW_PASS" -> LOW_PASS
                "HP", "HPF", "HIGHPASS", "HIGH_PASS" -> HIGH_PASS
                "N", "NO", "NOTCH", "NF" -> NOTCH
                else -> null
            }
        }

        /** 按引擎类型码反查（持久化主要用 token，这里供调试 / 测试与潜在的码表校验使用）。 */
        fun fromEngineCode(code: Int): EqFilterType? = entries.firstOrNull { it.engineCode == code }
    }
}

/**
 * 混音：声道平衡 / 声像 + 空间感。
 *
 * 用户侧是**两件事**，但共用同一条效果链，故合成一个配置对象。
 *
 * @param balance 声道平衡 / 声像。
 *   `0` = 居中；负 = 偏左；正 = 偏右。[BALANCE_MIN] ~ [BALANCE_MAX]。
 *   Android 侧落到 `DynamicsProcessing` 每声道的输入增益（`Channel.setInputGain`）。
 * @param virtualizerStrength 空间感（环绕）强度，`0` = 关闭。
 *   ⚠️ **当前没有任何平台实现它**（详见 [AudioEffectCapabilities] 的说明），
 *   字段先留着是为了让配置与持久化的形状稳定，避免将来成型时又要改一遍编码。
 *   能力位 `supportsVirtualizer` 恒为 false，UI 不出现对应控件。
 */
data class MixerConfig(
    val balance: Float = 0f,
    val virtualizerStrength: Float = 0f,
) {
    companion object {
        /** 平衡范围：-1 全左 / 0 居中 / +1 全右。 */
        const val BALANCE_MIN = -1f
        const val BALANCE_MAX = 1f

        /** 空间感强度范围（0 = 关，1 = 最强）。 */
        const val VIRTUALIZER_MIN = 0f
        const val VIRTUALIZER_MAX = 1f
    }
}

/**
 * 音量均衡（实时响度均衡 / 防爆音）。
 *
 * ### 为什么是「实时」而不是 ReplayGain 式逐曲扫描
 *
 * 逐曲扫描要对每一首歌做整体响度分析（额外一次全曲解码），首次播放拿不到增益、
 * 后台任务与缓存是一整套新工程。实时动态处理不需要任何预扫描，
 * 且对**流媒体**（本仓的主要场景）是唯一可行的方案 —— 你没法扫描一个还在下载的流。
 *
 * ### 与用户音量的关系
 *
 * 这一层作用在**用户音量之前**（平台层保证），因此它调的是"相对响度"，
 * 不会与音量滑杆打架。UI 上要说明这一点，否则用户会以为两个滑杆重复。
 *
 * @param enabled 总开关。
 * @param targetLevelDb 目标响度（dB）。越大整体越响。
 *   它不是"绝对音量"，而是压限器的目标电平 —— 只会把过响的部分压下来、
 *   把过轻的部分抬上去，最终靠向这个值。
 * @param preventClipping 是否启用防爆音（硬限幅）。
 *   独立于 [targetLevelDb]：即使用户只想防爆音、不要整体响度归一，也该能单独开。
 *   ⚠️ 它**只在 [enabled] 为 `true` 时才起作用**。这样"防爆音默认开"与
 *   "全默认时不挂效果链"（见 [AudioEffectConfig.anyFeatureEnabled]）两个诉求
 *   才能同时成立 —— 否则默认配置一上来就挂链，等于替用户做了"要音效"的决定。
 */
data class LevelingConfig(
    val enabled: Boolean = false,
    val targetLevelDb: Float = DEFAULT_TARGET_LEVEL_DB,
    val preventClipping: Boolean = true,
) {
    companion object {
        /** 目标响度默认值：-6 dB，接近常见的「响度均衡」档位。 */
        const val DEFAULT_TARGET_LEVEL_DB = -6f

        /** 目标响度范围（dB）：-24（很轻） ~ 0（不减）。 */
        const val TARGET_LEVEL_MIN_DB = -24f
        const val TARGET_LEVEL_MAX_DB = 0f
    }
}

/**
 * 平台对音效各能力的支持情况。
 *
 * ### 为什么需要它
 *
 * 桌面端音频栈暂不声明音效能力，避免设置项可操作但没有实际效果。
 * 若不做能力声明，桌面端就只能「设置项能点、能存盘、但什么都不发生」，
 * 那是比没有功能更糟的状态（用户以为自己调生效了）。
 *
 * 有了它，设置页可以**明示禁用**并给出原因文案，而不是静默失效。
 *
 * ### 粒度
 *
 * 按三块能力分别声明，而不是一个总开关：将来某个平台补齐了其中一块
 * （例如桌面换了播放后端、只有 PEQ 没有空间感），UI 能精确地只禁用那一块。
 */
data class AudioEffectCapabilities(
    /** 是否支持 PEQ。 */
    val supportsEqualizer: Boolean = false,
    /**
     * 是否支持**前级增益**（[AudioEffectConfig.preampDb]）。
     *
     * 需要原生库导出 `nativeSetPreampGain`（FlickEngine apiLevel ≥ 4）。旧 DLL 没有该符号，
     * Android 早期 `.so` 也没有：能力位如实为 false，UI 不出现控件，而不是给一个
     * 「能拖、能存盘、声音不变」的假滑杆。
     *
     * ⚠️ 它与 [supportsEqualizer] **不联动**：前级是独立的输入级，理论上可以只支持它
     * （例如将来某个后端只做了增益级），不要在 UI 里用 EQ 的能力位代替。
     */
    val supportsPreamp: Boolean = false,
    /** 是否支持声道平衡 / 声像。 */
    val supportsBalance: Boolean = false,
    /** 是否支持空间感（环绕）效果。 */
    val supportsVirtualizer: Boolean = false,
    /** 是否支持实时响度均衡 / 防爆音。 */
    val supportsLeveling: Boolean = false,
    /**
     * 是否支持每段滤波器类型（高架 / 低架 / 低通 / 高通 / 陷波）与显式 Q 下发。
     *
     * 只有 FlickEngine apiLevel ≥ 3 的原生库导出了 `nativeSetEqualizerV3`（带 types 数组）。
     * 旧 DLL / Android `DynamicsProcessing` 回退链为 false：UI 据此**明示禁用**这些类型，
     * 而不是给出能点但引擎按峰值处理的无效控件。Q 与可变段数走旧的 V1 `qs` / 变长数组，
     * 不受此位限制。
     */
    val supportsFilterTypes: Boolean = false,
) {
    /** 任意块可用即视为"支持音效"。 */
    val supportsAny: Boolean
        get() = supportsEqualizer || supportsPreamp || supportsBalance ||
            supportsVirtualizer || supportsLeveling

    companion object {
        /** 全不支持（桌面端的现状）。 */
        val NONE = AudioEffectCapabilities()

        /**
         * Android 侧的实际能力：`DynamicsProcessing`（API 28+）能做的三项。
         *
         * ⚠️ **不含 `supportsVirtualizer`**：`android.media.audiofx.Virtualizer`
         * 理论上可用，但我们**没有实现** —— 它引入的相位处理在耳机上表现很不稳定
         * （不同设备差异极大），且与「音质优先」的产品定位冲突。
         * 能力位如实为 false，UI 就不会出现一个我们没做过的开关。
         */
        val ANDROID_DYNAMICS = AudioEffectCapabilities(
            supportsEqualizer = true,
            supportsBalance = true,
            supportsVirtualizer = false,
            supportsLeveling = true,
        )
    }
}
