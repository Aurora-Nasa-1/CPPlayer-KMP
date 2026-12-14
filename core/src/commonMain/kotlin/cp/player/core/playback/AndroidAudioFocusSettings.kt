package cp.player.core.playback

import cp.player.core.util.SettingsStorage

/**
 * 永久失焦（[android.media.AudioManager.AUDIOFOCUS_LOSS]，如其他音乐或视频应用开始播放）时的处理动作。
 */
enum class AudioFocusPermanentAction(val storageKey: String) {
    /** 暂停当前播放（默认）。 */
    PAUSE("pause"),

    /** 忽略抢占，继续播放（与其他媒体混音共存）。 */
    IGNORE("ignore");

    companion object {
        fun of(key: String?): AudioFocusPermanentAction =
            entries.firstOrNull { it.storageKey == key } ?: PAUSE
    }
}

/**
 * 短暂失焦（`AUDIOFOCUS_LOSS_TRANSIENT` / `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK`）时的处理动作。
 */
enum class AudioFocusTransientAction(val storageKey: String) {
    /** 暂停播放，待焦点恢复后自动续播。 */
    PAUSE_AND_RESUME("pause_resume"),

    /** 仅暂停播放，焦点恢复后保持暂停（需手动续播）。 */
    PAUSE_ONLY("pause_only"),

    /** 临时降低音量播放，待焦点恢复后还原音量。 */
    DUCK("duck"),

    /** 忽略该焦点变化，保持当前播放与音量。 */
    IGNORE("ignore");

    companion object {
        fun of(key: String?, default: AudioFocusTransientAction): AudioFocusTransientAction =
            entries.firstOrNull { it.storageKey == key } ?: default
    }
}

/**
 * 覆盖常见用户习惯的 Android 音频焦点预设模式。
 *
 * 与 [AudioEffectPreset] 同一套思路：存储层只保留独立规则字段，UI 侧按当前规则反推所属预设；
 * 调整任一细项后若不再匹配内置预设，则自动展示为 [CUSTOM]。
 */
enum class AudioFocusPreset(val storageKey: String) {
    /** 标准协同：被媒体抢占时暂停，通话等短暂打断暂停并续播，导航/提示音降音。 */
    STANDARD("standard"),

    /** 严格暂停（发烧推荐）：任何打断（含提示音/导航）一律暂停并释放独占声卡，避免系统混音。 */
    STRICT_PAUSE("strict_pause"),

    /** 安静防打扰：打断暂停后不自动续播（提示音仍降音），防止通话结束突然外放。 */
    QUIET_NO_RESUME("quiet_no_resume"),

    /** 伴音降音：其他媒体抢占不中断，通话与导航提示音时压低背景音量。 */
    MIX_DUCK("mix_duck"),

    /** 忽略焦点 / 混音共存：不向系统申请焦点，也不响应系统打断，适合边打游戏/刷视频边听歌。 */
    IGNORE_ALL("ignore_all"),

    /** 自定义：用户手动组合各场景规则。 */
    CUSTOM("custom");

    companion object {
        fun of(key: String?): AudioFocusPreset =
            entries.firstOrNull { it.storageKey == key } ?: STANDARD
    }
}

/**
 * Android 音频焦点策略配置（同时作用于 Media3 与 FlickEngine）。
 */
data class AndroidAudioFocusConfig(
    val enabled: Boolean = AndroidAudioFocusSettings.DEFAULT_ENABLED,
    val permanentLossAction: AudioFocusPermanentAction = AndroidAudioFocusSettings.DEFAULT_PERMANENT_LOSS_ACTION,
    val transientLossAction: AudioFocusTransientAction = AndroidAudioFocusSettings.DEFAULT_TRANSIENT_LOSS_ACTION,
    val duckLossAction: AudioFocusTransientAction = AndroidAudioFocusSettings.DEFAULT_DUCK_LOSS_ACTION,
    val duckVolumePercent: Int = AndroidAudioFocusSettings.DEFAULT_DUCK_VOLUME_PERCENT,
) {
    val clampedDuckVolumePercent: Int
        get() = duckVolumePercent.coerceIn(
            AndroidAudioFocusSettings.MIN_DUCK_VOLUME_PERCENT,
            AndroidAudioFocusSettings.MAX_DUCK_VOLUME_PERCENT,
        )

    /** 降音倍率（0.05..0.80），乘在用户音量之上而不篡改用户音量本身。 */
    val duckGain: Float
        get() = clampedDuckVolumePercent / 100f

    /** 当前配置是否会在任一打断场景下触发降音。 */
    val usesDucking: Boolean
        get() = enabled && (
            transientLossAction == AudioFocusTransientAction.DUCK ||
                duckLossAction == AudioFocusTransientAction.DUCK
            )

    /** 按当前行为字段反推匹配的预设（调整降音百分比不破坏当前习惯预设的识别）。 */
    val preset: AudioFocusPreset
        get() {
            if (!enabled) return AudioFocusPreset.IGNORE_ALL
            return when {
                permanentLossAction == AudioFocusPermanentAction.PAUSE &&
                    transientLossAction == AudioFocusTransientAction.PAUSE_AND_RESUME &&
                    duckLossAction == AudioFocusTransientAction.DUCK -> AudioFocusPreset.STANDARD

                permanentLossAction == AudioFocusPermanentAction.PAUSE &&
                    transientLossAction == AudioFocusTransientAction.PAUSE_AND_RESUME &&
                    duckLossAction == AudioFocusTransientAction.PAUSE_AND_RESUME -> AudioFocusPreset.STRICT_PAUSE

                permanentLossAction == AudioFocusPermanentAction.PAUSE &&
                    transientLossAction == AudioFocusTransientAction.PAUSE_ONLY &&
                    duckLossAction == AudioFocusTransientAction.DUCK -> AudioFocusPreset.QUIET_NO_RESUME

                permanentLossAction == AudioFocusPermanentAction.IGNORE &&
                    transientLossAction == AudioFocusTransientAction.DUCK &&
                    duckLossAction == AudioFocusTransientAction.DUCK -> AudioFocusPreset.MIX_DUCK

                else -> AudioFocusPreset.CUSTOM
            }
        }

    /** 切换到指定预设对应的配置。选 [AudioFocusPreset.CUSTOM] 时仅保证焦点总开关打开并保留现有细分规则。 */
    fun withPreset(target: AudioFocusPreset): AndroidAudioFocusConfig = when (target) {
        AudioFocusPreset.STANDARD -> AndroidAudioFocusConfig(
            enabled = true,
            permanentLossAction = AudioFocusPermanentAction.PAUSE,
            transientLossAction = AudioFocusTransientAction.PAUSE_AND_RESUME,
            duckLossAction = AudioFocusTransientAction.DUCK,
            duckVolumePercent = AndroidAudioFocusSettings.DEFAULT_DUCK_VOLUME_PERCENT,
        )

        AudioFocusPreset.STRICT_PAUSE -> AndroidAudioFocusConfig(
            enabled = true,
            permanentLossAction = AudioFocusPermanentAction.PAUSE,
            transientLossAction = AudioFocusTransientAction.PAUSE_AND_RESUME,
            duckLossAction = AudioFocusTransientAction.PAUSE_AND_RESUME,
            duckVolumePercent = clampedDuckVolumePercent,
        )

        AudioFocusPreset.QUIET_NO_RESUME -> AndroidAudioFocusConfig(
            enabled = true,
            permanentLossAction = AudioFocusPermanentAction.PAUSE,
            transientLossAction = AudioFocusTransientAction.PAUSE_ONLY,
            duckLossAction = AudioFocusTransientAction.DUCK,
            duckVolumePercent = AndroidAudioFocusSettings.DEFAULT_DUCK_VOLUME_PERCENT,
        )

        AudioFocusPreset.MIX_DUCK -> AndroidAudioFocusConfig(
            enabled = true,
            permanentLossAction = AudioFocusPermanentAction.IGNORE,
            transientLossAction = AudioFocusTransientAction.DUCK,
            duckLossAction = AudioFocusTransientAction.DUCK,
            duckVolumePercent = 25,
        )

        AudioFocusPreset.IGNORE_ALL -> copy(enabled = false)

        AudioFocusPreset.CUSTOM -> copy(enabled = true)
    }
}

/**
 * Android 音频焦点设置的持久化契约。
 */
object AndroidAudioFocusSettings {
    const val KEY_ENABLED = "playback_android_audio_focus_enabled"
    const val KEY_PERMANENT_LOSS_ACTION = "playback_android_audio_focus_permanent_loss"
    const val KEY_TRANSIENT_LOSS_ACTION = "playback_android_audio_focus_transient_loss"
    const val KEY_DUCK_LOSS_ACTION = "playback_android_audio_focus_duck_loss"
    const val KEY_DUCK_VOLUME_PERCENT = "playback_android_audio_focus_duck_percent"

    const val DEFAULT_ENABLED = true
    val DEFAULT_PERMANENT_LOSS_ACTION = AudioFocusPermanentAction.PAUSE
    val DEFAULT_TRANSIENT_LOSS_ACTION = AudioFocusTransientAction.PAUSE_AND_RESUME
    val DEFAULT_DUCK_LOSS_ACTION = AudioFocusTransientAction.DUCK
    const val DEFAULT_DUCK_VOLUME_PERCENT = 20

    const val MIN_DUCK_VOLUME_PERCENT = 5
    const val MAX_DUCK_VOLUME_PERCENT = 80
    const val DUCK_VOLUME_STEP_PERCENT = 5

    fun read(storage: SettingsStorage): AndroidAudioFocusConfig = AndroidAudioFocusConfig(
        enabled = storage.getString(KEY_ENABLED)?.toBooleanStrictOrNull() ?: DEFAULT_ENABLED,
        permanentLossAction = AudioFocusPermanentAction.of(storage.getString(KEY_PERMANENT_LOSS_ACTION)),
        transientLossAction = AudioFocusTransientAction.of(
            storage.getString(KEY_TRANSIENT_LOSS_ACTION),
            DEFAULT_TRANSIENT_LOSS_ACTION,
        ),
        duckLossAction = AudioFocusTransientAction.of(
            storage.getString(KEY_DUCK_LOSS_ACTION),
            DEFAULT_DUCK_LOSS_ACTION,
        ),
        duckVolumePercent = (
            storage.getString(KEY_DUCK_VOLUME_PERCENT)?.toIntOrNull() ?: DEFAULT_DUCK_VOLUME_PERCENT
            ).coerceIn(MIN_DUCK_VOLUME_PERCENT, MAX_DUCK_VOLUME_PERCENT),
    )

    fun write(storage: SettingsStorage, config: AndroidAudioFocusConfig) {
        storage.putString(KEY_ENABLED, config.enabled.toString())
        storage.putString(KEY_PERMANENT_LOSS_ACTION, config.permanentLossAction.storageKey)
        storage.putString(KEY_TRANSIENT_LOSS_ACTION, config.transientLossAction.storageKey)
        storage.putString(KEY_DUCK_LOSS_ACTION, config.duckLossAction.storageKey)
        storage.putString(KEY_DUCK_VOLUME_PERCENT, config.clampedDuckVolumePercent.toString())
    }
}
