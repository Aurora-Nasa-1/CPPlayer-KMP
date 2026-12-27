package cp.player.core.playback

import cp.player.core.util.SettingsStorage

/**
 * 音效设置的持久化契约。
 *
 * ### 为什么把键放这里而不是散在两边
 *
 * 写这些键的是前端（设置页 → [cp.player.app.AppModel]），读它们并作用到音频链的是
 * 后端（[PlaybackControllerImpl] / 平台播放器）。键名、默认值、编码格式只写一份、
 * 两边共用同一组常量 —— 否则「设置页写的键」和「播放内核读的键」一旦拼错就会
 * **静默失效**：开关看着能点、能持久化，音频链却永远读到 null 而按默认值走。
 *
 * 与 [PlaybackSessionSettings] / [LyricsSourceMode.SETTINGS_KEY] 是同一套做法。
 *
 * ### 编码格式
 *
 * 每个键存一个**人类可读的字符串**（不是 JSON 二进制）：
 * - 开关：`"true"` / `"false"`；
 * - 数值：`Float.toString()`（如 `"-6.0"`）；
 * - PEQ 各段：段与段之间用分号 `;` 分隔；每段基础是 `"增益:频率"` 两字段，
 *   如 `"0.0:60.0;3.0:230.0"`。高级段追加为 `"增益:频率:Q:类型"` 四字段，
 *   Q 留空表示自动推导、类型 token 为 `PK/LS/HS/LP/HP/N`（见 [EqFilterType]），
 *   如 `"3.0:105.0::LS;-2.5:910.0:1.41:PK"`；段数变长，1..30 段。
 *
 * 选字符串而不是 JSON：设置文件（`cp_player_prefs.properties`）本身是
 * properties 格式，用户排障时能直接读。旧的定长 5 段两字段数据照常解析；
 * 字段数 / 数值 / 类型 token 非法，或段数超出 1..30 时，[decodeBands] 整体
 * 返回 null 并回落到默认曲线 —— 不让一段坏数据造成频率与段位错位。
 */
object AudioEffectSettings {

    /** 音效总开关。值：`"true"` / `"false"`。 */
    const val KEY_ENABLED = "audio_effect_enabled"

    /** PEQ 开关。值：`"true"` / `"false"`。 */
    const val KEY_EQ_ENABLED = "audio_effect_eq_enabled"

    /**
     * 前级增益（dB）。值：`Float`（如 `"-6.0"`），`0` = 直通。
     *
     * 与 [KEY_LEVELING_TARGET_DB] 分开存：两者语义不同（一个静态输入增益、一个压限目标电平），
     * 混用一个键会让「关掉响度均衡后前级跟着回零」这种错位变得无法排查。
     */
    const val KEY_PREAMP_DB = "audio_effect_preamp_db"

    /**
     * PEQ 各段参数。值：`"g:f;g:f;..."`，段数变长（1..[EqualizerConfig.MAX_BAND_COUNT]）；
     * 高级段为 `"g:f:q:TYPE"` 四字段，默认峰值 + 自动 Q 仍只写两字段（见 [encodeBands]）。
     */
    const val KEY_EQ_BANDS = "audio_effect_eq_bands"

    // ⚠️ 刻意**没有**「预设 id」这个键。
    //
    // 预设（[AudioEffectPreset]）只是往 [KEY_EQ_BANDS] 里写一组曲线的**快捷方式**，
    // 选完预设之后用户还会继续手改各段。存一个「当前选中哪个预设」的键，就会出现
    // 两个事实源（预设 id vs 实际曲线），且必然漂移：用户改了第 3 段，预设 id
    // 还停在 "pop"，UI 该高亮哪个？答案只能是把 id 改成 custom —— 那这个键
    // 其实完全可由曲线反推。所以 UI 侧按「曲线是否等于某预设」现算高亮，
    // 存储里只留曲线本身。

    /** 声道平衡。值：`Float`，`0` = 居中。 */
    const val KEY_BALANCE = "audio_effect_balance"

    /** 空间感强度（历史字段，现由 [KEY_STEREO_WIDTH] 统一承载）。值：`Float`，`0` = 关闭。 */
    const val KEY_VIRTUALIZER = "audio_effect_virtualizer"

    /** 立体声宽度倍率。值：`Float`（0..2），`1.0` = 原始宽度。 */
    const val KEY_STEREO_WIDTH = "audio_effect_stereo_width"

    /** 单声道输出折叠开关。值：`"true"` / `"false"`。 */
    const val KEY_MONO_OUTPUT = "audio_effect_mono_output"

    /** 混响空间预设 id（见 [ReverbPreset]）。 */
    const val KEY_REVERB_PRESET = "audio_effect_reverb_preset"

    /** 音色：低频搁架增益（dB）。 */
    const val KEY_TONE_BASS_DB = "audio_effect_tone_bass_db"

    /** 音色：高频搁架增益（dB）。 */
    const val KEY_TONE_TREBLE_DB = "audio_effect_tone_treble_db"

    /** 响度均衡开关。值：`"true"` / `"false"`。 */
    const val KEY_LEVELING_ENABLED = "audio_effect_leveling_enabled"

    /** 响度均衡目标电平（dB）。值：`Float`。 */
    const val KEY_LEVELING_TARGET_DB = "audio_effect_leveling_target_db"

    /** 防爆音开关。值：`"true"` / `"false"`。 */
    const val KEY_PREVENT_CLIPPING = "audio_effect_prevent_clipping"

    // ---- 专业压缩器 / 独立限幅器 ----
    const val KEY_COMPRESSOR_ENABLED = "audio_effect_compressor_enabled"
    const val KEY_COMPRESSOR_THRESHOLD_DB = "audio_effect_compressor_threshold_db"
    const val KEY_COMPRESSOR_RATIO = "audio_effect_compressor_ratio"
    const val KEY_COMPRESSOR_ATTACK_MS = "audio_effect_compressor_attack_ms"
    const val KEY_COMPRESSOR_RELEASE_MS = "audio_effect_compressor_release_ms"
    const val KEY_COMPRESSOR_MAKEUP_DB = "audio_effect_compressor_makeup_db"

    const val KEY_LIMITER_ENABLED = "audio_effect_limiter_enabled"
    const val KEY_LIMITER_CEILING_DB = "audio_effect_limiter_ceiling_db"
    const val KEY_LIMITER_RELEASE_MS = "audio_effect_limiter_release_ms"

    // ---- 空间声场增强 ----
    const val KEY_SURROUND_360_ENABLED = "audio_effect_surround_360_enabled"
    const val KEY_SURROUND_360_INTENSITY = "audio_effect_surround_360_intensity"
    const val KEY_SURROUND_360_ROTATION_SPEED = "audio_effect_surround_360_rotation_speed"
    const val KEY_PANORAMIC_360_ENABLED = "audio_effect_panoramic_360_enabled"
    const val KEY_PANORAMIC_360_INTENSITY = "audio_effect_panoramic_360_intensity"
    const val KEY_PANORAMIC_360_AZIMUTH = "audio_effect_panoramic_360_azimuth"
    const val KEY_PANORAMIC_360_ELEVATION = "audio_effect_panoramic_360_elevation"
    const val KEY_CROSSFEED_ENABLED = "audio_effect_crossfeed_enabled"
    const val KEY_CROSSFEED_LOW_CUT_HZ = "audio_effect_crossfeed_low_cut_hz"
    const val KEY_CROSSFEED_HIGH_CUT_HZ = "audio_effect_crossfeed_high_cut_hz"
    const val KEY_CROSSFEED_ATTENUATION_DB = "audio_effect_crossfeed_attenuation_db"
    const val KEY_MONO_BASS_ENABLED = "audio_effect_mono_bass_enabled"
    const val KEY_MONO_BASS_CROSSOVER_HZ = "audio_effect_mono_bass_crossover_hz"
    const val KEY_MONO_BASS_AMOUNT = "audio_effect_mono_bass_amount"
    const val KEY_UPMIXER_ENABLED = "audio_effect_upmixer_enabled"
    const val KEY_UPMIXER_LAYOUT = "audio_effect_upmixer_layout"
    const val KEY_UPMIXER_STRETCH = "audio_effect_upmixer_stretch"
    const val KEY_UPMIXER_QUALITY = "audio_effect_upmixer_quality"
    const val KEY_UPMIXER_MIX = "audio_effect_upmixer_mix"

    // ---- 音色与动态增强 ----
    const val KEY_LOUDNESS_CONTOUR_ENABLED = "audio_effect_loudness_contour_enabled"
    const val KEY_LOUDNESS_CONTOUR_PERCENT = "audio_effect_loudness_contour_percent"
    const val KEY_LOUDNESS_CONTOUR_DYNAMIC = "audio_effect_loudness_contour_dynamic"
    const val KEY_LOUDNESS_CONTOUR_FADE_AWARE = "audio_effect_loudness_contour_fade_aware"
    const val KEY_DYNAMIC_EQ_ENABLED = "audio_effect_dynamic_eq_enabled"
    const val KEY_DYNAMIC_EQ_INTENSITY = "audio_effect_dynamic_eq_intensity"
    const val KEY_DE_ESSER_AMOUNT = "audio_effect_de_esser_amount"
    const val KEY_DE_ESSER_FREQUENCY_HZ = "audio_effect_de_esser_frequency_hz"
    const val KEY_MOOG_LADDER_ENABLED = "audio_effect_moog_ladder_enabled"
    const val KEY_MOOG_LADDER_MODE = "audio_effect_moog_ladder_mode"
    const val KEY_MOOG_LADDER_CUTOFF_HZ = "audio_effect_moog_ladder_cutoff_hz"
    const val KEY_MOOG_LADDER_RESONANCE = "audio_effect_moog_ladder_resonance"
    const val KEY_MOOG_LADDER_DRIVE_DB = "audio_effect_moog_ladder_drive_db"
    const val KEY_MOOG_LADDER_MIX = "audio_effect_moog_ladder_mix"
    const val KEY_SPEAKER_OUTPUT_ENABLED = "audio_effect_speaker_output_enabled"
    const val KEY_SPEAKER_OUTPUT_MODE = "audio_effect_speaker_output_mode"
    const val KEY_SPEAKER_OUTPUT_STRENGTH = "audio_effect_speaker_output_strength"
    const val KEY_STEM_EMPHASIS_ENABLED = "audio_effect_stem_emphasis_enabled"
    const val KEY_STEM_EMPHASIS_MODE = "audio_effect_stem_emphasis_mode"
    const val KEY_STEM_EMPHASIS_STRENGTH = "audio_effect_stem_emphasis_strength"

    // ---- FFT 卷积 / 脉冲响应 ----
    const val KEY_CONVOLVER_ENABLED = "audio_effect_convolver_enabled"
    const val KEY_CONVOLVER_IR_PATH = "audio_effect_convolver_ir_path"
    const val KEY_CONVOLVER_MIX = "audio_effect_convolver_mix"
    const val KEY_CONVOLVER_GAIN_DB = "audio_effect_convolver_gain_db"
    const val KEY_CONVOLVER_NORMALIZE = "audio_effect_convolver_normalize"

    /** 用户命名预设库。值：`"名称|g:f;g:f;...;;名称|..."`，无预设时为空。 */
    const val KEY_CUSTOM_PRESETS = "audio_effect_custom_presets_v1"

    /** 钉选在预设栏显示的预设顺序。值：逗号分隔的预设 id 或用户预设名。 */
    const val KEY_PINNED_PRESETS = "audio_effect_pinned_presets_v1"

    /** 均衡器视图模式。值：`SLIDERS` / `GRAPH` / `HYBRID`，非法值回落到推子视图。 */
    const val KEY_VIEW_MODE = "audio_effect_view_mode"

    /** 高级 PEQ 编辑模式（滤波器类型 / Q / 增减段 / AutoEQ 导入）是否展开。用户持久化偏好。 */
    const val KEY_ADVANCED_PEQ_MODE = "audio_effect_advanced_peq_mode"

    /** PEQ 带宽显示与调整单位（`BW` 倍频程 / `Q` 品质因数）。纯 UI 偏好，不进引擎。 */
    const val KEY_WIDTH_MODE = "audio_effect_width_mode"

    // -----------------------------------------------------------------------
    // 默认值
    // -----------------------------------------------------------------------

    /**
     * 音效总开关默认值：**关**。
     *
     * 与 [PlaybackSessionSettings.DEFAULT_KEEP_LAST_PLAYBACK]（默认开）不同 ——
     * 音效会改变音频信号本身，默认开启等于**替用户做了音质决策**。
     * 「不改动原始音频」应当是默认状态，用户主动打开才付出音质的代价。
     */
    const val DEFAULT_ENABLED = false

    const val DEFAULT_EQ_ENABLED = false
    const val DEFAULT_PREAMP_DB = 0f
    const val DEFAULT_BALANCE = 0f
    const val DEFAULT_VIRTUALIZER = 0f
    const val DEFAULT_MONO_OUTPUT = false
    const val DEFAULT_TONE_GAIN_DB = 0f
    const val DEFAULT_LEVELING_ENABLED = false
    const val DEFAULT_PREVENT_CLIPPING = true

    /** 高级 PEQ 编辑模式默认收起：缺省是简单推子视图（见 [KEY_ADVANCED_PEQ_MODE]）。 */
    const val DEFAULT_ADVANCED_PEQ_MODE = false

    // -----------------------------------------------------------------------
    // 读
    // -----------------------------------------------------------------------

    /**
     * 从存储读回完整音效配置。
     *
     * 任何一项缺失或非法都**单独回落到该项默认值**，而不是整体作废 ——
     * 用户手改过配置文件、或将来删掉某个键时，其余设置不该被一起清空。
     */
    fun read(storage: SettingsStorage): AudioEffectConfig = AudioEffectConfig(
        enabled = storage.boolean(KEY_ENABLED, DEFAULT_ENABLED),
        preampDb = storage.float(KEY_PREAMP_DB, DEFAULT_PREAMP_DB)
            .coerceIn(AudioEffectConfig.PREAMP_MIN_DB, AudioEffectConfig.PREAMP_MAX_DB),
        equalizer = EqualizerConfig(
            enabled = storage.boolean(KEY_EQ_ENABLED, DEFAULT_EQ_ENABLED),
            bands = storage.getString(KEY_EQ_BANDS)?.let(::decodeBands)
                ?: EqualizerConfig.DEFAULT_BANDS,
        ),
        mixer = MixerConfig(
            balance = storage.float(KEY_BALANCE, DEFAULT_BALANCE)
                .coerceIn(MixerConfig.BALANCE_MIN, MixerConfig.BALANCE_MAX),
            virtualizerStrength = storage.float(KEY_VIRTUALIZER, DEFAULT_VIRTUALIZER)
                .coerceIn(MixerConfig.VIRTUALIZER_MIN, MixerConfig.VIRTUALIZER_MAX),
            stereoWidth = storage.float(KEY_STEREO_WIDTH, MixerConfig.DEFAULT_STEREO_WIDTH)
                .coerceIn(MixerConfig.STEREO_WIDTH_MIN, MixerConfig.STEREO_WIDTH_MAX),
            monoOutput = storage.boolean(KEY_MONO_OUTPUT, DEFAULT_MONO_OUTPUT),
            reverbPreset = ReverbPreset.fromId(storage.getString(KEY_REVERB_PRESET)),
        ),
        leveling = LevelingConfig(
            enabled = storage.boolean(KEY_LEVELING_ENABLED, DEFAULT_LEVELING_ENABLED),
            targetLevelDb = storage.float(
                KEY_LEVELING_TARGET_DB,
                LevelingConfig.DEFAULT_TARGET_LEVEL_DB,
            ).coerceIn(LevelingConfig.TARGET_LEVEL_MIN_DB, LevelingConfig.TARGET_LEVEL_MAX_DB),
            preventClipping = storage.boolean(KEY_PREVENT_CLIPPING, DEFAULT_PREVENT_CLIPPING),
        ),
        tone = ToneConfig(
            bassGainDb = storage.float(KEY_TONE_BASS_DB, DEFAULT_TONE_GAIN_DB)
                .coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB),
            trebleGainDb = storage.float(KEY_TONE_TREBLE_DB, DEFAULT_TONE_GAIN_DB)
                .coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB),
        ),
        compressor = CompressorConfig(
            enabled = storage.boolean(KEY_COMPRESSOR_ENABLED, false),
            thresholdDb = storage.float(KEY_COMPRESSOR_THRESHOLD_DB, CompressorConfig.DEFAULT_THRESHOLD_DB)
                .coerceIn(CompressorConfig.THRESHOLD_MIN_DB, CompressorConfig.THRESHOLD_MAX_DB),
            ratio = storage.float(KEY_COMPRESSOR_RATIO, CompressorConfig.DEFAULT_RATIO)
                .coerceIn(CompressorConfig.RATIO_MIN, CompressorConfig.RATIO_MAX),
            attackMs = storage.float(KEY_COMPRESSOR_ATTACK_MS, CompressorConfig.DEFAULT_ATTACK_MS)
                .coerceIn(CompressorConfig.ATTACK_MIN_MS, CompressorConfig.ATTACK_MAX_MS),
            releaseMs = storage.float(KEY_COMPRESSOR_RELEASE_MS, CompressorConfig.DEFAULT_RELEASE_MS)
                .coerceIn(CompressorConfig.RELEASE_MIN_MS, CompressorConfig.RELEASE_MAX_MS),
            makeupGainDb = storage.float(KEY_COMPRESSOR_MAKEUP_DB, CompressorConfig.DEFAULT_MAKEUP_DB)
                .coerceIn(CompressorConfig.MAKEUP_MIN_DB, CompressorConfig.MAKEUP_MAX_DB),
        ),
        limiter = LimiterConfig(
            enabled = storage.boolean(KEY_LIMITER_ENABLED, false),
            ceilingDb = storage.float(KEY_LIMITER_CEILING_DB, LimiterConfig.DEFAULT_CEILING_DB)
                .coerceIn(LimiterConfig.CEILING_MIN_DB, LimiterConfig.CEILING_MAX_DB),
            releaseMs = storage.float(KEY_LIMITER_RELEASE_MS, LimiterConfig.DEFAULT_RELEASE_MS)
                .coerceIn(LimiterConfig.RELEASE_MIN_MS, LimiterConfig.RELEASE_MAX_MS),
        ),
        spatial = SpatialEffectsConfig(
            surround360Enabled = storage.boolean(KEY_SURROUND_360_ENABLED, false),
            surround360Intensity = storage.float(
                KEY_SURROUND_360_INTENSITY,
                SpatialEffectsConfig.DEFAULT_SURROUND_INTENSITY,
            ).coerceIn(SpatialEffectsConfig.INTENSITY_MIN, SpatialEffectsConfig.INTENSITY_MAX),
            surround360RotationSpeed = storage.float(
                KEY_SURROUND_360_ROTATION_SPEED,
                SpatialEffectsConfig.DEFAULT_SURROUND_ROTATION_SPEED,
            ).coerceIn(SpatialEffectsConfig.ROTATION_MIN_DEG_S, SpatialEffectsConfig.ROTATION_MAX_DEG_S),
            panoramic360Enabled = storage.boolean(KEY_PANORAMIC_360_ENABLED, false),
            panoramic360Intensity = storage.float(
                KEY_PANORAMIC_360_INTENSITY,
                SpatialEffectsConfig.DEFAULT_PANORAMIC_INTENSITY,
            ).coerceIn(SpatialEffectsConfig.INTENSITY_MIN, SpatialEffectsConfig.INTENSITY_MAX),
            panoramic360AzimuthDegrees = storage.float(KEY_PANORAMIC_360_AZIMUTH, 0f)
                .coerceIn(SpatialEffectsConfig.AZIMUTH_MIN_DEG, SpatialEffectsConfig.AZIMUTH_MAX_DEG),
            panoramic360ElevationDegrees = storage.float(KEY_PANORAMIC_360_ELEVATION, 0f)
                .coerceIn(SpatialEffectsConfig.ELEVATION_MIN_DEG, SpatialEffectsConfig.ELEVATION_MAX_DEG),
            crossfeedEnabled = storage.boolean(KEY_CROSSFEED_ENABLED, false),
            crossfeedLowCutHz = storage.float(
                KEY_CROSSFEED_LOW_CUT_HZ,
                SpatialEffectsConfig.DEFAULT_CROSSFEED_LOW_CUT_HZ,
            ).coerceIn(
                SpatialEffectsConfig.CROSSFEED_LOW_CUT_MIN_HZ,
                SpatialEffectsConfig.CROSSFEED_LOW_CUT_MAX_HZ,
            ),
            crossfeedHighCutHz = storage.float(
                KEY_CROSSFEED_HIGH_CUT_HZ,
                SpatialEffectsConfig.DEFAULT_CROSSFEED_HIGH_CUT_HZ,
            ).coerceIn(
                SpatialEffectsConfig.CROSSFEED_HIGH_CUT_MIN_HZ,
                SpatialEffectsConfig.CROSSFEED_HIGH_CUT_MAX_HZ,
            ),
            crossfeedAttenuationDb = storage.float(
                KEY_CROSSFEED_ATTENUATION_DB,
                SpatialEffectsConfig.DEFAULT_CROSSFEED_ATTENUATION_DB,
            ).coerceIn(
                SpatialEffectsConfig.CROSSFEED_ATTENUATION_MIN_DB,
                SpatialEffectsConfig.CROSSFEED_ATTENUATION_MAX_DB,
            ),
            monoBassEnabled = storage.boolean(KEY_MONO_BASS_ENABLED, false),
            monoBassCrossoverHz = storage.float(
                KEY_MONO_BASS_CROSSOVER_HZ,
                SpatialEffectsConfig.DEFAULT_MONO_BASS_CROSSOVER_HZ,
            ).coerceIn(
                SpatialEffectsConfig.MONO_BASS_CROSSOVER_MIN_HZ,
                SpatialEffectsConfig.MONO_BASS_CROSSOVER_MAX_HZ,
            ),
            monoBassAmount = storage.float(
                KEY_MONO_BASS_AMOUNT,
                SpatialEffectsConfig.DEFAULT_MONO_BASS_AMOUNT,
            ).coerceIn(
                SpatialEffectsConfig.MONO_BASS_AMOUNT_MIN,
                SpatialEffectsConfig.MONO_BASS_AMOUNT_MAX,
            ),
            upmixerEnabled = storage.boolean(KEY_UPMIXER_ENABLED, false),
            upmixerLayout = (storage.getString(KEY_UPMIXER_LAYOUT)?.toIntOrNull()
                ?: SpatialEffectsConfig.DEFAULT_UPMIXER_LAYOUT)
                .coerceIn(SpatialEffectsConfig.UPMIXER_LAYOUT_30, SpatialEffectsConfig.UPMIXER_LAYOUT_91),
            upmixerStretch = storage.float(
                KEY_UPMIXER_STRETCH,
                SpatialEffectsConfig.DEFAULT_UPMIXER_STRETCH,
            ).coerceIn(
                SpatialEffectsConfig.UPMIXER_STRETCH_MIN,
                SpatialEffectsConfig.UPMIXER_STRETCH_MAX,
            ),
            upmixerQuality = (storage.getString(KEY_UPMIXER_QUALITY)?.toIntOrNull()
                ?: SpatialEffectsConfig.DEFAULT_UPMIXER_QUALITY)
                .coerceIn(SpatialEffectsConfig.UPMIXER_QUALITY_LOW, SpatialEffectsConfig.UPMIXER_QUALITY_HIGH),
            upmixerMix = storage.float(
                KEY_UPMIXER_MIX,
                SpatialEffectsConfig.DEFAULT_UPMIXER_MIX,
            ).coerceIn(
                SpatialEffectsConfig.UPMIXER_MIX_MIN,
                SpatialEffectsConfig.UPMIXER_MIX_MAX,
            ),
        ),
        enhancement = EnhancementConfig(
            loudnessContourEnabled = storage.boolean(KEY_LOUDNESS_CONTOUR_ENABLED, false),
            loudnessContourPercent = storage.float(
                KEY_LOUDNESS_CONTOUR_PERCENT,
                EnhancementConfig.DEFAULT_LOUDNESS_CONTOUR_PERCENT,
            ).coerceIn(EnhancementConfig.PERCENT_MIN, EnhancementConfig.PERCENT_MAX),
            loudnessContourDynamic = storage.boolean(KEY_LOUDNESS_CONTOUR_DYNAMIC, true),
            loudnessContourFadeAware = storage.boolean(KEY_LOUDNESS_CONTOUR_FADE_AWARE, true),
            dynamicEqEnabled = storage.boolean(KEY_DYNAMIC_EQ_ENABLED, false),
            dynamicEqIntensity = storage.float(
                KEY_DYNAMIC_EQ_INTENSITY,
                EnhancementConfig.DEFAULT_DYNAMIC_EQ_INTENSITY,
            ).coerceIn(EnhancementConfig.PERCENT_MIN, EnhancementConfig.PERCENT_MAX),
            deEsserAmount = storage.float(
                KEY_DE_ESSER_AMOUNT,
                EnhancementConfig.DEFAULT_DE_ESSER_AMOUNT,
            ).coerceIn(EnhancementConfig.PERCENT_MIN, EnhancementConfig.PERCENT_MAX),
            deEsserFrequencyHz = storage.float(
                KEY_DE_ESSER_FREQUENCY_HZ,
                EnhancementConfig.DEFAULT_DE_ESSER_FREQUENCY_HZ,
            ).coerceIn(EnhancementConfig.DE_ESSER_FREQ_MIN_HZ, EnhancementConfig.DE_ESSER_FREQ_MAX_HZ),
            moogLadderEnabled = storage.boolean(KEY_MOOG_LADDER_ENABLED, false),
            moogLadderMode = MoogLadderMode.fromId(storage.getString(KEY_MOOG_LADDER_MODE)),
            moogLadderCutoffHz = storage.float(
                KEY_MOOG_LADDER_CUTOFF_HZ,
                EnhancementConfig.DEFAULT_MOOG_CUTOFF_HZ,
            ).coerceIn(EnhancementConfig.MOOG_CUTOFF_MIN_HZ, EnhancementConfig.MOOG_CUTOFF_MAX_HZ),
            moogLadderResonance = storage.float(
                KEY_MOOG_LADDER_RESONANCE,
                EnhancementConfig.DEFAULT_MOOG_RESONANCE,
            ).coerceIn(EnhancementConfig.PERCENT_MIN, EnhancementConfig.PERCENT_MAX),
            moogLadderDriveDb = storage.float(KEY_MOOG_LADDER_DRIVE_DB, 0f)
                .coerceIn(EnhancementConfig.MOOG_DRIVE_MIN_DB, EnhancementConfig.MOOG_DRIVE_MAX_DB),
            moogLadderMix = storage.float(KEY_MOOG_LADDER_MIX, EnhancementConfig.DEFAULT_MOOG_MIX)
                .coerceIn(EnhancementConfig.PERCENT_MIN, EnhancementConfig.PERCENT_MAX),
            speakerOutputEnabled = storage.boolean(KEY_SPEAKER_OUTPUT_ENABLED, false),
            speakerOutputMode = SpeakerOutputMode.fromId(storage.getString(KEY_SPEAKER_OUTPUT_MODE)),
            speakerOutputStrength = storage.float(
                KEY_SPEAKER_OUTPUT_STRENGTH,
                EnhancementConfig.DEFAULT_SPEAKER_STRENGTH,
            ).coerceIn(EnhancementConfig.PERCENT_MIN, EnhancementConfig.PERCENT_MAX),
            stemEmphasisEnabled = storage.boolean(KEY_STEM_EMPHASIS_ENABLED, false),
            stemEmphasisMode = StemEmphasisMode.fromId(storage.getString(KEY_STEM_EMPHASIS_MODE)),
            stemEmphasisStrength = storage.float(
                KEY_STEM_EMPHASIS_STRENGTH,
                EnhancementConfig.DEFAULT_STEM_STRENGTH,
            ).coerceIn(EnhancementConfig.PERCENT_MIN, EnhancementConfig.PERCENT_MAX),
        ),
        convolver = ConvolverConfig(
            enabled = storage.boolean(KEY_CONVOLVER_ENABLED, false),
            irPath = storage.getString(KEY_CONVOLVER_IR_PATH).orEmpty().trim(),
            mix = storage.float(KEY_CONVOLVER_MIX, ConvolverConfig.DEFAULT_MIX)
                .coerceIn(ConvolverConfig.MIX_MIN, ConvolverConfig.MIX_MAX),
            gainDb = storage.float(KEY_CONVOLVER_GAIN_DB, 0f)
                .coerceIn(ConvolverConfig.GAIN_MIN_DB, ConvolverConfig.GAIN_MAX_DB),
            normalize = storage.boolean(KEY_CONVOLVER_NORMALIZE, true),
        ),
    )

    // -----------------------------------------------------------------------
    // 写
    // -----------------------------------------------------------------------

    /**
     * 把完整配置写回存储（全量覆盖）。
     *
     * 全量写而不是增量：设置页每次改动本来就持有完整配置（不可变对象），
     * 增量写只会多一份"哪些字段变了"的判断逻辑，而这层判断错了就会漏写。
     */
    fun write(storage: SettingsStorage, config: AudioEffectConfig) {
        storage.putString(KEY_ENABLED, config.enabled.toString())
        storage.putString(
            KEY_PREAMP_DB,
            config.preampDb.coerceIn(AudioEffectConfig.PREAMP_MIN_DB, AudioEffectConfig.PREAMP_MAX_DB)
                .toString(),
        )
        storage.putString(KEY_EQ_ENABLED, config.equalizer.enabled.toString())
        storage.putString(KEY_EQ_BANDS, encodeBands(config.equalizer.bands))
        storage.putString(KEY_BALANCE, config.mixer.balance.toString())
        storage.putString(KEY_VIRTUALIZER, config.mixer.virtualizerStrength.toString())
        storage.putString(
            KEY_STEREO_WIDTH,
            config.mixer.stereoWidth.coerceIn(MixerConfig.STEREO_WIDTH_MIN, MixerConfig.STEREO_WIDTH_MAX)
                .toString(),
        )
        storage.putString(KEY_MONO_OUTPUT, config.mixer.monoOutput.toString())
        storage.putString(KEY_REVERB_PRESET, config.mixer.reverbPreset.id)
        storage.putString(KEY_LEVELING_ENABLED, config.leveling.enabled.toString())
        storage.putString(KEY_LEVELING_TARGET_DB, config.leveling.targetLevelDb.toString())
        storage.putString(KEY_PREVENT_CLIPPING, config.leveling.preventClipping.toString())

        storage.putString(
            KEY_TONE_BASS_DB,
            config.tone.bassGainDb.coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB).toString(),
        )
        storage.putString(
            KEY_TONE_TREBLE_DB,
            config.tone.trebleGainDb.coerceIn(ToneConfig.GAIN_MIN_DB, ToneConfig.GAIN_MAX_DB).toString(),
        )

        storage.putString(KEY_COMPRESSOR_ENABLED, config.compressor.enabled.toString())
        storage.putString(KEY_COMPRESSOR_THRESHOLD_DB, config.compressor.thresholdDb.toString())
        storage.putString(KEY_COMPRESSOR_RATIO, config.compressor.ratio.toString())
        storage.putString(KEY_COMPRESSOR_ATTACK_MS, config.compressor.attackMs.toString())
        storage.putString(KEY_COMPRESSOR_RELEASE_MS, config.compressor.releaseMs.toString())
        storage.putString(KEY_COMPRESSOR_MAKEUP_DB, config.compressor.makeupGainDb.toString())

        storage.putString(KEY_LIMITER_ENABLED, config.limiter.enabled.toString())
        storage.putString(KEY_LIMITER_CEILING_DB, config.limiter.ceilingDb.toString())
        storage.putString(KEY_LIMITER_RELEASE_MS, config.limiter.releaseMs.toString())

        storage.putString(KEY_SURROUND_360_ENABLED, config.spatial.surround360Enabled.toString())
        storage.putString(KEY_SURROUND_360_INTENSITY, config.spatial.surround360Intensity.toString())
        storage.putString(KEY_SURROUND_360_ROTATION_SPEED, config.spatial.surround360RotationSpeed.toString())
        storage.putString(KEY_PANORAMIC_360_ENABLED, config.spatial.panoramic360Enabled.toString())
        storage.putString(KEY_PANORAMIC_360_INTENSITY, config.spatial.panoramic360Intensity.toString())
        storage.putString(KEY_PANORAMIC_360_AZIMUTH, config.spatial.panoramic360AzimuthDegrees.toString())
        storage.putString(KEY_PANORAMIC_360_ELEVATION, config.spatial.panoramic360ElevationDegrees.toString())
        storage.putString(KEY_CROSSFEED_ENABLED, config.spatial.crossfeedEnabled.toString())
        storage.putString(KEY_CROSSFEED_LOW_CUT_HZ, config.spatial.crossfeedLowCutHz.toString())
        storage.putString(KEY_CROSSFEED_HIGH_CUT_HZ, config.spatial.crossfeedHighCutHz.toString())
        storage.putString(KEY_CROSSFEED_ATTENUATION_DB, config.spatial.crossfeedAttenuationDb.toString())
        storage.putString(KEY_MONO_BASS_ENABLED, config.spatial.monoBassEnabled.toString())
        storage.putString(KEY_MONO_BASS_CROSSOVER_HZ, config.spatial.monoBassCrossoverHz.toString())
        storage.putString(KEY_MONO_BASS_AMOUNT, config.spatial.monoBassAmount.toString())
        storage.putString(KEY_UPMIXER_ENABLED, config.spatial.upmixerEnabled.toString())
        storage.putString(KEY_UPMIXER_LAYOUT, config.spatial.upmixerLayout.toString())
        storage.putString(KEY_UPMIXER_STRETCH, config.spatial.upmixerStretch.toString())
        storage.putString(KEY_UPMIXER_QUALITY, config.spatial.upmixerQuality.toString())
        storage.putString(KEY_UPMIXER_MIX, config.spatial.upmixerMix.toString())

        storage.putString(KEY_LOUDNESS_CONTOUR_ENABLED, config.enhancement.loudnessContourEnabled.toString())
        storage.putString(KEY_LOUDNESS_CONTOUR_PERCENT, config.enhancement.loudnessContourPercent.toString())
        storage.putString(KEY_LOUDNESS_CONTOUR_DYNAMIC, config.enhancement.loudnessContourDynamic.toString())
        storage.putString(KEY_LOUDNESS_CONTOUR_FADE_AWARE, config.enhancement.loudnessContourFadeAware.toString())
        storage.putString(KEY_DYNAMIC_EQ_ENABLED, config.enhancement.dynamicEqEnabled.toString())
        storage.putString(KEY_DYNAMIC_EQ_INTENSITY, config.enhancement.dynamicEqIntensity.toString())
        storage.putString(KEY_DE_ESSER_AMOUNT, config.enhancement.deEsserAmount.toString())
        storage.putString(KEY_DE_ESSER_FREQUENCY_HZ, config.enhancement.deEsserFrequencyHz.toString())
        storage.putString(KEY_MOOG_LADDER_ENABLED, config.enhancement.moogLadderEnabled.toString())
        storage.putString(KEY_MOOG_LADDER_MODE, config.enhancement.moogLadderMode.id)
        storage.putString(KEY_MOOG_LADDER_CUTOFF_HZ, config.enhancement.moogLadderCutoffHz.toString())
        storage.putString(KEY_MOOG_LADDER_RESONANCE, config.enhancement.moogLadderResonance.toString())
        storage.putString(KEY_MOOG_LADDER_DRIVE_DB, config.enhancement.moogLadderDriveDb.toString())
        storage.putString(KEY_MOOG_LADDER_MIX, config.enhancement.moogLadderMix.toString())
        storage.putString(KEY_SPEAKER_OUTPUT_ENABLED, config.enhancement.speakerOutputEnabled.toString())
        storage.putString(KEY_SPEAKER_OUTPUT_MODE, config.enhancement.speakerOutputMode.id)
        storage.putString(KEY_SPEAKER_OUTPUT_STRENGTH, config.enhancement.speakerOutputStrength.toString())
        storage.putString(KEY_STEM_EMPHASIS_ENABLED, config.enhancement.stemEmphasisEnabled.toString())
        storage.putString(KEY_STEM_EMPHASIS_MODE, config.enhancement.stemEmphasisMode.id)
        storage.putString(KEY_STEM_EMPHASIS_STRENGTH, config.enhancement.stemEmphasisStrength.toString())

        storage.putString(KEY_CONVOLVER_ENABLED, config.convolver.enabled.toString())
        storage.putString(KEY_CONVOLVER_IR_PATH, config.convolver.irPath.trim())
        storage.putString(
            KEY_CONVOLVER_MIX,
            config.convolver.mix.coerceIn(ConvolverConfig.MIX_MIN, ConvolverConfig.MIX_MAX).toString(),
        )
        storage.putString(
            KEY_CONVOLVER_GAIN_DB,
            config.convolver.gainDb.coerceIn(ConvolverConfig.GAIN_MIN_DB, ConvolverConfig.GAIN_MAX_DB).toString(),
        )
        storage.putString(KEY_CONVOLVER_NORMALIZE, config.convolver.normalize.toString())
    }

    // -----------------------------------------------------------------------
    // 编解码（PEQ 各段）
    // -----------------------------------------------------------------------

    /**
     * 把各段编码成 `"g:f;g:f;..."`。
     *
     * 段数随输入（[EqualizerConfig.MAX_BAND_COUNT] 封顶），不再补齐 / 截断到 5：
     * 高级模式与 AutoEQ 会产生非 5 段曲线。默认 5 段峰值 + 自动 Q 仍只输出两字段，
     * 与旧版本字节一致；扩展段追加 `:q:类型`（见 [decodeBands]）。
     */
    fun encodeBands(bands: List<EqBand>): String =
        normalizeBands(bands).joinToString(SEGMENT_SEPARATOR) { band ->
            val base = "${band.gainDb}$FIELD_SEPARATOR${band.frequencyHz}"
            val extended = band.type != EqFilterType.PEAKING || band.q != null
            if (!extended) {
                base
            } else {
                val qToken = band.q?.toString() ?: ""
                "$base$FIELD_SEPARATOR$qToken$FIELD_SEPARATOR${band.type.token}"
            }
        }

    /**
     * 解析 `"g:f;g:f;..."`；**任何一处不合法就整体返回 null**，
     * 由调用方回落到 [EqualizerConfig.DEFAULT_BANDS]。
     *
     * 接受 1..[EqualizerConfig.MAX_BAND_COUNT] 段、每段 2 或 4 字段（可选 `:q:类型`）；
     * 旧的定长 5 段两字段格式照常解析，空串 / 超上限 / 字段或数值非法仍整体拒绝。
     *
     * 部分解析（前两段对了、第三段坏了就只取前两段）会让频率与段位错位 ——
     * 那比「整体回落」危险得多：用户看到的是一条看似合理、实际错位的均衡曲线。
     */
    fun decodeBands(raw: String): List<EqBand>? {
        if (raw.isBlank()) return null
        val segments = raw.split(SEGMENT_SEPARATOR)
        if (segments.size !in 1..EqualizerConfig.MAX_BAND_COUNT) return null
        return segments.map { segment ->
            val fields = segment.split(FIELD_SEPARATOR)
            if (fields.size != 2 && fields.size != 4) return null
            val gain = fields[0].toFloatOrNull() ?: return null
            val freq = fields[1].toFloatOrNull() ?: return null
            if (!gain.isFinite() || !freq.isFinite()) return null

            val q: Float?
            val type: EqFilterType
            if (fields.size == 2) {
                q = null
                type = EqFilterType.PEAKING
            } else {
                val qRaw = fields[2]
                q = if (qRaw.isEmpty()) {
                    null
                } else {
                    qRaw.toFloatOrNull()
                        ?.takeIf { it.isFinite() }
                        ?.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
                        ?: return null
                }
                val typeToken = fields[3]
                type = if (typeToken.isEmpty()) {
                    EqFilterType.PEAKING
                } else {
                    EqFilterType.fromToken(typeToken) ?: return null
                }
            }

            EqBand(
                gainDb = gain.coerceIn(EqBand.EQ_GAIN_MIN_DB, EqBand.EQ_GAIN_MAX_DB),
                frequencyHz = freq.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ),
                type = type,
                q = q,
            )
        }
    }

    private const val SEGMENT_SEPARATOR = ";"
    private const val FIELD_SEPARATOR = ":"
    private const val PRESET_SEPARATOR = ";;"
    private const val PRESET_NAME_SEPARATOR = "|"
    private const val PINNED_SEPARATOR = ","

    // -----------------------------------------------------------------------
    // 存储读取小工具（缺省值语义统一在这里，别在调用点各写一遍）
    // -----------------------------------------------------------------------

    private fun SettingsStorage.boolean(key: String, default: Boolean): Boolean =
        getString(key)?.toBooleanStrictOrNull() ?: default

    private fun SettingsStorage.float(key: String, default: Float): Float =
        getString(key)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: default

    /**
     * 预设名是否可安全保存：trim 后非空、长度有限，且不含编码分隔符与换行。
     * 命名预设用 `|`/`;;` 分隔编码，名称里出现这些字符会拆坏整库，所以在入口拒绝而非保存后丢弃。
     */
    fun isValidPresetName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isNotEmpty() && trimmed.length <= 32 &&
            !trimmed.contains(PRESET_NAME_SEPARATOR) &&
            !trimmed.contains(PRESET_SEPARATOR) &&
            !trimmed.contains('\n') && !trimmed.contains('\r')
    }

    /** 读用户命名预设库；坏条目逐条跳过，曲线坏掉的条目整体丢弃（同 [decodeBands] 的段数纪律）。 */
    fun readCustomPresets(storage: SettingsStorage): List<UserEqualizerPreset> {
        val raw = storage.getString(KEY_CUSTOM_PRESETS)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return raw.split(PRESET_SEPARATOR).mapNotNull { entry ->
            val parts = entry.split(PRESET_NAME_SEPARATOR)
            if (parts.size != 2) return@mapNotNull null
            val name = parts[0].trim()
            if (!isValidPresetName(name)) return@mapNotNull null
            val bands = decodeBands(parts[1]) ?: return@mapNotNull null
            UserEqualizerPreset(name = name, bands = bands)
        }.distinctBy { it.name }
    }

    /** 保存命名预设库；名称或曲线非法的条目被过滤而非整库拒绝，调用方无需自己再校验一遍。 */
    fun writeCustomPresets(storage: SettingsStorage, presets: List<UserEqualizerPreset>) {
        val encoded = presets
            .map { UserEqualizerPreset(name = it.name.trim(), bands = normalizeBands(it.bands)) }
            .filter { isValidPresetName(it.name) }
            .distinctBy { it.name }
            .joinToString(PRESET_SEPARATOR) { preset ->
                "${preset.name}$PRESET_NAME_SEPARATOR${encodeBands(preset.bands)}"
            }
        storage.putString(KEY_CUSTOM_PRESETS, encoded)
    }

    /** 钉选列表非法或为空时回落到全部内置预设（不含 CUSTOM，它是状态标记不是可点预设）。 */
    fun readPinnedPresets(storage: SettingsStorage): List<String> {
        val raw = storage.getString(KEY_PINNED_PRESETS)?.takeIf { it.isNotBlank() }
            ?: return defaultPinnedPresets()
        val parsed = raw.split(PINNED_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        return parsed.ifEmpty { defaultPinnedPresets() }
    }

    fun writePinnedPresets(storage: SettingsStorage, pinned: List<String>) {
        storage.putString(KEY_PINNED_PRESETS, pinned.joinToString(PINNED_SEPARATOR))
    }

    fun defaultPinnedPresets(): List<String> =
        AudioEffectPreset.entries.filter { it.isPreset }.map { it.id }

    /** 视图模式只接受三值，旧文件或手改文件里的未知字符串回落到推子视图。 */
    fun readViewMode(storage: SettingsStorage): EqualizerViewMode {
        return when (storage.getString(KEY_VIEW_MODE)?.trim()?.uppercase()) {
            EqualizerViewMode.GRAPH.name -> EqualizerViewMode.GRAPH
            EqualizerViewMode.HYBRID.name -> EqualizerViewMode.HYBRID
            else -> EqualizerViewMode.SLIDERS
        }
    }

    fun writeViewMode(storage: SettingsStorage, mode: EqualizerViewMode) {
        storage.putString(KEY_VIEW_MODE, mode.name)
    }

    /** 高级 PEQ 编辑模式是否展开；缺省关闭（简单推子视图）。 */
    fun readAdvancedPeqMode(storage: SettingsStorage): Boolean =
        storage.boolean(KEY_ADVANCED_PEQ_MODE, DEFAULT_ADVANCED_PEQ_MODE)

    fun writeAdvancedPeqMode(storage: SettingsStorage, enabled: Boolean) {
        storage.putString(KEY_ADVANCED_PEQ_MODE, enabled.toString())
    }

    /** PEQ 带宽单位偏好；缺省使用 BW（倍频程，更贴近人耳听感），非法值回落 BW。 */
    fun readWidthMode(storage: SettingsStorage): EqualizerWidthMode {
        return when (storage.getString(KEY_WIDTH_MODE)?.trim()?.uppercase()) {
            EqualizerWidthMode.Q.name -> EqualizerWidthMode.Q
            else -> EqualizerWidthMode.BW
        }
    }

    fun writeWidthMode(storage: SettingsStorage, mode: EqualizerWidthMode) {
        storage.putString(KEY_WIDTH_MODE, mode.name)
    }

    private fun normalizeBands(bands: List<EqBand>): List<EqBand> =
        bands.take(EqualizerConfig.MAX_BAND_COUNT).mapIndexed { index, band ->
            val fallbackFreq = EqualizerConfig.DEFAULT_FREQUENCIES_HZ.getOrElse(index) { 1000f }
            EqBand(
                gainDb = band.gainDb.takeIf { it.isFinite() }?.coerceIn(
                    EqBand.EQ_GAIN_MIN_DB, EqBand.EQ_GAIN_MAX_DB,
                ) ?: 0f,
                frequencyHz = band.frequencyHz.takeIf { it.isFinite() }?.coerceIn(
                    EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ,
                ) ?: fallbackFreq,
                type = band.type,
                q = band.q?.takeIf { it.isFinite() }?.coerceIn(
                    EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX,
                ),
            )
        }
}

/**
 * 用户命名的均衡器预设（曲线快照）。
 *
 * 频点与增益一并保存而不是只存增益：用户可能先微调过频点再另存为预设，
 * 只存增益会让恢复时频点悄悄变回默认，「同一个预设名、两种声音」比没有这个功能更糟。
 */
data class UserEqualizerPreset(
    val name: String,
    val bands: List<EqBand>,
) {
    /** 命名预设恒为自定义，只为与内置预设共用一套 Tabs/列表渲染而留的标记维度。 */
    val isCustom: Boolean get() = true
}

/** 均衡器视图模式（纯展示偏好，不进引擎；持久化键见 [AudioEffectSettings.KEY_VIEW_MODE]）。 */
enum class EqualizerViewMode {
    SLIDERS,
    GRAPH,
    HYBRID,
    ;

    /** 顶栏视图钮的循环顺序：推子 → 曲线 → 混合 → 推子。 */
    fun next(): EqualizerViewMode = when (this) {
        SLIDERS -> GRAPH
        GRAPH -> HYBRID
        HYBRID -> SLIDERS
    }
}

/** PEQ 带宽调参单位（纯 UI 偏好，底层统一存 `q`；持久化键见 [AudioEffectSettings.KEY_WIDTH_MODE]）。 */
enum class EqualizerWidthMode {
    BW,
    Q,
}

/**
 * PEQ 预设。
 *
 * ### 为什么预设的曲线放在这里（core）而不是 UI 层
 *
 * 「流行」「摇滚」这些曲线最终是**频率增益值**，属数据不属界面；
 * 而且将来若要做「导入第三方预设文件」，解析出的也是同一组 [EqBand]。
 * 放 UI 层会让这两种来路各存一份曲线。
 *
 * ### 名称不做本地化
 *
 * `"Pop"` / `"Rock"` 这类是**均衡器的行业通用标签**（中文界面上也普遍直接写
 * 「Pop」「Rock」或对应意译）——但它属于会被枚举携带的文案，按 `docs/dev/I18N.md`
 * §5.3 的铁律**不能**存成 `val label: String`（类加载时求值、读不到语言）。
 * 因此这里只存 [id]，显示名由文案层查 `AudioEffectStrings.presetName(id)`。
 */
enum class AudioEffectPreset(val id: String, val bands: List<EqBand>) {
    /** 平直：五段增益都为 0。等价于关闭 PEQ 的效果，但保留开关状态。 */
    FLAT(
        id = "flat",
        bands = listOf(0f, 0f, 0f, 0f, 0f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 流行：抬一点中低频与高频，削一点中频（人声会稍靠后，整体更"亮"）。 */
    POP(
        id = "pop",
        bands = listOf(2f, 1f, -1f, 2f, 2.5f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 摇滚：低频与中高频一起抬，中低频略削（鼓与吉他都跳出来）。 */
    ROCK(
        id = "rock",
        bands = listOf(4f, 1.5f, -2f, 2.5f, 3.5f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 人声：中频单独抬高，两端略降（把唱词从混音里"拎"出来）。 */
    VOCAL(
        id = "vocal",
        bands = listOf(-2f, -1f, 4f, 3f, 1f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 低音增强：只抬最低一段，且不削其它段（保持整体厚度）。 */
    BASS_BOOST(
        id = "bass_boost",
        bands = listOf(6f, 3f, 0f, 0f, 0f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 高音增强：抬最高一段（"空气感"）。 */
    TREBLE_BOOST(
        id = "treble_boost",
        bands = listOf(0f, 0f, 0f, 3f, 6f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    // 以下四个预设按参考均衡器的频段性格压缩到本仓 5 段：低频抬升程度与两端收尾
    // 沿用原版语义，中间段按 60/230/910/3600/14000 的语义重新取点，增益钳在 ±12 内。
    /** 嘻哈：低频厚重、高频略亮（原版 HIP_HOP 的 10 段性格压缩到 5 段）。 */
    HIP_HOP(
        id = "hip_hop",
        bands = listOf(6f, 4f, 0f, -1f, 2f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 爵士：两端微抬、中频平顺（原版 JAZZ 的 10 段性格压缩到 5 段）。 */
    JAZZ(
        id = "jazz",
        bands = listOf(3f, 2f, 0f, 1f, 3f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 古典：低频略厚、高频留白（原版 CLASSICAL 的 10 段性格压缩到 5 段）。 */
    CLASSICAL(
        id = "classical",
        bands = listOf(4f, 3f, 1f, -1f, 3f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 电子：两端都推满、中段不削（原版 ELECTRONIC 的 10 段性格压缩到 5 段）。 */
    ELECTRONIC(
        id = "electronic",
        bands = listOf(5f, 5f, 1f, 1f, 5f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 舞曲：低频弹性充沛、高频提亮（参考 Halcyon DANCE 10 段性格压缩到 5 段）。 */
    DANCE(
        id = "dance",
        bands = listOf(5.5f, 2f, -1f, -1f, 3.5f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 原声：木吉他与人声温润自然（参考 Halcyon ACOUSTIC 10 段性格压缩到 5 段）。 */
    ACOUSTIC(
        id = "acoustic",
        bands = listOf(4f, 1.5f, 2f, 3f, 1.5f).mapIndexed { index, gain ->
            EqBand(gainDb = gain, frequencyHz = EqualizerConfig.DEFAULT_FREQUENCIES_HZ[index])
        },
    ),

    /** 自定义：用户在预设基础上手改了任意一段后自动切到这里（不落盘为独立曲线）。 */
    CUSTOM(id = "custom", bands = EqualizerConfig.DEFAULT_BANDS),
    ;

    /** 这个预设是否有可对照的用户手改基准（[CUSTOM] 没有，它只是个标记）。 */
    val isPreset: Boolean get() = this != CUSTOM

    companion object {
        /** 默认预设：平直。 */
        val DEFAULT = FLAT

        /** 按存储里的 id 解析；无法识别时回落到 [DEFAULT]。 */
        fun fromId(id: String?): AudioEffectPreset =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
