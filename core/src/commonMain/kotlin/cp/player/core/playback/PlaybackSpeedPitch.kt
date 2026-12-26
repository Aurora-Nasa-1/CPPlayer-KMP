package cp.player.core.playback

import cp.player.core.util.SettingsStorage
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 播放倍速与变调的统一参数模型、换算与持久化键。
 *
 * - 倍速范围与引擎契约一致：`[MIN_SPEED, MAX_SPEED]`（UI 常用预设 `[0.5x, 2.0x]`）；
 * - 变调以半音为单位：`[MIN_SEMITONES, MAX_SEMITONES]`（`-12..+12`，对应频率比 `0.5..2.0`）；
 * - [preservePitch] = `true` 时独立变调，变速不改变音高；为 `false` 时开启「变速变调」，
 *   实际音高系数在手动半音基础上叠乘当前倍速并夹紧到 `[MIN_PITCH, MAX_PITCH]`。
 */
data class PlaybackTempoPitchConfig(
    val speed: Float = 1f,
    val pitchSemitones: Float = 0f,
    val preservePitch: Boolean = true,
) {
    val clampedSpeed: Float get() = speed.takeIf { it.isFinite() }?.coerceIn(MIN_SPEED, MAX_SPEED) ?: 1f
    val clampedSemitones: Float
        get() = pitchSemitones.takeIf { it.isFinite() }?.coerceIn(MIN_SEMITONES, MAX_SEMITONES) ?: 0f

    val effectivePitch: Float
        get() = PlaybackTempoPitch.effectivePitch(clampedSpeed, clampedSemitones, preservePitch)

    val isDefault: Boolean
        get() = kotlin.math.abs(clampedSpeed - 1f) < 0.005f &&
            kotlin.math.abs(clampedSemitones) < 0.05f &&
            preservePitch

    companion object {
        val DEFAULT = PlaybackTempoPitchConfig()

        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4.0f
        const val UI_MIN_SPEED = 0.5f
        const val UI_MAX_SPEED = 2.0f
        const val MIN_PITCH = 0.5f
        const val MAX_PITCH = 2.0f
        const val MIN_SEMITONES = -12f
        const val MAX_SEMITONES = 12f

        val SPEED_PRESETS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    }
}

object PlaybackTempoPitch {
    const val KEY_PLAYBACK_SPEED = "playback_speed"
    const val KEY_PITCH_SEMITONES = "playback_pitch_semitones"
    const val KEY_PRESERVE_PITCH = "playback_preserve_pitch"

    fun semitonesToPitch(semitones: Float): Float {
        val clamped = semitones.takeIf { it.isFinite() }
            ?.coerceIn(PlaybackTempoPitchConfig.MIN_SEMITONES, PlaybackTempoPitchConfig.MAX_SEMITONES)
            ?: 0f
        return 2.0.pow(clamped.toDouble() / 12.0).toFloat()
            .coerceIn(PlaybackTempoPitchConfig.MIN_PITCH, PlaybackTempoPitchConfig.MAX_PITCH)
    }

    fun pitchToSemitones(pitch: Float): Float {
        val clamped = pitch.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(PlaybackTempoPitchConfig.MIN_PITCH, PlaybackTempoPitchConfig.MAX_PITCH)
            ?: 1f
        return (12.0 * ln(clamped.toDouble()) / ln(2.0)).toFloat()
            .coerceIn(PlaybackTempoPitchConfig.MIN_SEMITONES, PlaybackTempoPitchConfig.MAX_SEMITONES)
    }

    fun effectivePitch(speed: Float, semitones: Float, preservePitch: Boolean): Float {
        val manual = semitonesToPitch(semitones)
        val combined = if (preservePitch) manual else manual * speed.coerceIn(
            PlaybackTempoPitchConfig.MIN_SPEED,
            PlaybackTempoPitchConfig.MAX_SPEED,
        )
        return combined.coerceIn(PlaybackTempoPitchConfig.MIN_PITCH, PlaybackTempoPitchConfig.MAX_PITCH)
    }

    /** 把倍速格式化为固定两位小数的 `1.25x`（跨平台无 Locale 漂移）。 */
    fun formatSpeed(speed: Float): String {
        val clamped = speed.takeIf { it.isFinite() }
            ?.coerceIn(PlaybackTempoPitchConfig.MIN_SPEED, PlaybackTempoPitchConfig.MAX_SPEED)
            ?: 1f
        val hundredths = (clamped * 100f).roundToInt()
        val whole = hundredths / 100
        val frac = (hundredths % 100).toString().padStart(2, '0')
        return "$whole.${frac}x"
    }

    /** 紧凑预设标签：整数倍或一位小数去掉多余 0（`0.5x`, `0.75x`, `1.0x`, `1.25x`）。 */
    fun formatSpeedPreset(speed: Float): String {
        val hundredths = (speed * 100f).roundToInt()
        val whole = hundredths / 100
        val rem = hundredths % 100
        return when {
            rem == 0 -> "$whole.0x"
            rem % 10 == 0 -> "$whole.${rem / 10}x"
            else -> "$whole.${rem.toString().padStart(2, '0')}x"
        }
    }

    /** 把半音值格式化为 `+2 st` / `0` / `-3 st`（避免浮点 `-0`）。 */
    fun formatSemitones(semitones: Float): String {
        val rounded = semitones.takeIf { it.isFinite() }?.roundToInt()
            ?.coerceIn(PlaybackTempoPitchConfig.MIN_SEMITONES.toInt(), PlaybackTempoPitchConfig.MAX_SEMITONES.toInt())
            ?: 0
        return when {
            rounded > 0 -> "+$rounded"
            rounded < 0 -> "$rounded"
            else -> "0"
        }
    }

    fun read(storage: SettingsStorage): PlaybackTempoPitchConfig {
        val speed = storage.getString(KEY_PLAYBACK_SPEED)?.toFloatOrNull() ?: 1f
        val semitones = storage.getString(KEY_PITCH_SEMITONES)?.toFloatOrNull() ?: 0f
        val preservePitch = storage.getString(KEY_PRESERVE_PITCH)?.toBooleanStrictOrNull() ?: true
        return PlaybackTempoPitchConfig(
            speed = speed.coerceIn(PlaybackTempoPitchConfig.MIN_SPEED, PlaybackTempoPitchConfig.MAX_SPEED),
            pitchSemitones = semitones.coerceIn(PlaybackTempoPitchConfig.MIN_SEMITONES, PlaybackTempoPitchConfig.MAX_SEMITONES),
            preservePitch = preservePitch,
        )
    }

    fun write(storage: SettingsStorage, config: PlaybackTempoPitchConfig) {
        storage.putString(KEY_PLAYBACK_SPEED, config.clampedSpeed.toString())
        storage.putString(KEY_PITCH_SEMITONES, config.clampedSemitones.toString())
        storage.putString(KEY_PRESERVE_PITCH, config.preservePitch.toString())
    }
}
