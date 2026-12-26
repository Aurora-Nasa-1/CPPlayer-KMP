package cp.player.core.playback

import cp.player.core.util.SettingsStorage
import kotlinx.serialization.Serializable
import kotlin.math.log10
import kotlin.math.pow

/**
 * ReplayGain 2.0 静态响度归一化模式。
 *
 * 与 [LevelingConfig]（实时动态压限）不同，ReplayGain 只施加恒定静态增益，
 * 不破坏音乐的微动态与峰值对比度。
 */
@Serializable
enum class ReplayGainMode(val storageKey: String) {
    /** 关闭（直通，默认）。 */
    OFF("off"),

    /** 按单曲增益（适合随机播放 / 杂烩歌单）。 */
    TRACK("track"),

    /** 按专辑增益（保留整张专辑内曲目之间的相对强弱关系）。 */
    ALBUM("album"),

    /** 自动：随机播放时用单曲增益，顺序播放时优先专辑增益。 */
    AUTO("auto"),
    ;

    companion object {
        fun fromStorageKey(key: String?): ReplayGainMode =
            entries.firstOrNull { it.storageKey.equals(key?.trim(), ignoreCase = true) } ?: OFF
    }
}

/**
 * 单曲携带的 ReplayGain / EBU R128 响度元数据标签。
 */
@Serializable
data class ReplayGainTags(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null,
) {
    val isEmpty: Boolean
        get() = trackGainDb == null && trackPeak == null && albumGainDb == null && albumPeak == null
}

/**
 * ReplayGain 增益计算结果。
 *
 * @param effectiveMode 实际生效的增益来源（[ReplayGainMode.OFF] 表示未施加）。
 * @param appliedGainDb 实际施加的增益（dB）。
 * @param linearMultiplier 对应的线性乘子（`10^(dB/20)`）。
 * @param clampedByPeak 是否因防削顶限制而压低了原本的目标增益。
 * @param usedFallback 是否因曲目缺少标签而使用了兜底增益。
 */
data class ReplayGainResult(
    val effectiveMode: ReplayGainMode,
    val appliedGainDb: Float,
    val linearMultiplier: Float,
    val clampedByPeak: Boolean,
    val usedFallback: Boolean,
) {
    companion object {
        val UNITY = ReplayGainResult(
            effectiveMode = ReplayGainMode.OFF,
            appliedGainDb = 0f,
            linearMultiplier = 1f,
            clampedByPeak = false,
            usedFallback = false,
        )
    }
}

/**
 * ReplayGain 配置快照（供持久化与 UI 绑定）。
 */
data class ReplayGainConfig(
    val mode: ReplayGainMode = ReplayGainMode.OFF,
    val preampDb: Float = AudioOutputSettings.DEFAULT_REPLAYGAIN_PREAMP_DB,
    val fallbackDb: Float = AudioOutputSettings.DEFAULT_REPLAYGAIN_FALLBACK_DB,
    val preventClipping: Boolean = AudioOutputSettings.DEFAULT_REPLAYGAIN_PREVENT_CLIP,
) {
    companion object {
        fun read(storage: SettingsStorage): ReplayGainConfig = ReplayGainConfig(
            mode = AudioOutputSettings.replayGainMode(storage),
            preampDb = AudioOutputSettings.replayGainPreampDb(storage),
            fallbackDb = AudioOutputSettings.replayGainFallbackDb(storage),
            preventClipping = AudioOutputSettings.replayGainPreventClip(storage),
        )

        fun write(storage: SettingsStorage, config: ReplayGainConfig) {
            storage.putString(AudioOutputSettings.KEY_REPLAYGAIN_MODE, config.mode.storageKey)
            storage.putString(
                AudioOutputSettings.KEY_REPLAYGAIN_PREAMP_DB,
                config.preampDb.coerceIn(
                    AudioOutputSettings.REPLAYGAIN_GAIN_MIN_DB,
                    AudioOutputSettings.REPLAYGAIN_GAIN_MAX_DB,
                ).toString(),
            )
            storage.putString(
                AudioOutputSettings.KEY_REPLAYGAIN_FALLBACK_DB,
                config.fallbackDb.coerceIn(
                    AudioOutputSettings.REPLAYGAIN_GAIN_MIN_DB,
                    AudioOutputSettings.REPLAYGAIN_GAIN_MAX_DB,
                ).toString(),
            )
            storage.putString(AudioOutputSettings.KEY_REPLAYGAIN_PREVENT_CLIP, config.preventClipping.toString())
        }
    }
}

/**
 * 纯函数 ReplayGain 标签解析与静态增益计算器。
 */
object ReplayGainCalculator {

    /** 解析 `"-7.23 dB"` / `"+1.5"` 等增益字符串。 */
    fun parseGainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace(Regex("""\s*dB$""", RegexOption.IGNORE_CASE), "")
            .replace(',', '.')
            .trim()
        return cleaned.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(-30f, 30f)
    }

    /** 解析 ReplayGain peak 线性值（一般为 0.0..2.0）。 */
    fun parsePeak(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().replace(',', '.')
        return cleaned.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f && it <= 16f }
    }

    /**
     * 解析 Opus R128 标签（RFC 7845：Q7.8 定点，基准 -23 LUFS，相对 RG -18 LUFS 需 +5 dB 偏移）。
     */
    fun parseR128GainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val q78 = raw.trim().toIntOrNull() ?: return null
        return (q78 / 256f + 5f).coerceIn(-30f, 30f)
    }

    /** 从 Vorbis Comment / ID3v2 TXXX 等键值表中提取 ReplayGain 标签（键名大小写不敏感）。 */
    fun parseTagMap(tags: Map<String, String>): ReplayGainTags? {
        if (tags.isEmpty()) return null
        val normalized = HashMap<String, String>(tags.size)
        for ((k, v) in tags) {
            val key = k.trim().uppercase()
            if (key.isNotEmpty() && v.isNotBlank() && key !in normalized) {
                normalized[key] = v
            }
        }
        val trackGain = parseGainDb(normalized["REPLAYGAIN_TRACK_GAIN"])
            ?: parseR128GainDb(normalized["R128_TRACK_GAIN"])
        val albumGain = parseGainDb(normalized["REPLAYGAIN_ALBUM_GAIN"])
            ?: parseR128GainDb(normalized["R128_ALBUM_GAIN"])
        val trackPeak = parsePeak(normalized["REPLAYGAIN_TRACK_PEAK"])
        val albumPeak = parsePeak(normalized["REPLAYGAIN_ALBUM_PEAK"])
        val result = ReplayGainTags(
            trackGainDb = trackGain,
            trackPeak = trackPeak,
            albumGainDb = albumGain,
            albumPeak = albumPeak,
        )
        return result.takeUnless { it.isEmpty }
    }

    /** 计算实际应施加的静态增益与线性乘子。 */
    fun compute(
        mode: ReplayGainMode,
        tags: ReplayGainTags?,
        preampDb: Float = 0f,
        fallbackDb: Float = 0f,
        preventClipping: Boolean = true,
        isShuffle: Boolean = false,
    ): ReplayGainResult {
        if (mode == ReplayGainMode.OFF) return ReplayGainResult.UNITY

        val resolvedMode = when (mode) {
            ReplayGainMode.AUTO -> if (isShuffle) ReplayGainMode.TRACK else ReplayGainMode.ALBUM
            else -> mode
        }

        val (rawGain, rawPeak) = when (resolvedMode) {
            ReplayGainMode.ALBUM -> {
                val g = tags?.albumGainDb ?: tags?.trackGainDb
                val p = tags?.albumPeak ?: tags?.trackPeak
                g to p
            }
            ReplayGainMode.TRACK -> {
                val g = tags?.trackGainDb ?: tags?.albumGainDb
                val p = tags?.trackPeak ?: tags?.albumPeak
                g to p
            }
            else -> null to null
        }

        val usedFallback = rawGain == null
        var targetDb = if (rawGain != null) rawGain + preampDb else fallbackDb
        var clamped = false

        if (preventClipping && rawPeak != null && rawPeak > 0f) {
            val maxSafeDb = -linearToDb(rawPeak)
            if (targetDb > maxSafeDb) {
                targetDb = maxSafeDb
                clamped = true
            }
        }

        val safeDb = targetDb.takeIf { it.isFinite() }?.coerceIn(-36f, 24f) ?: 0f
        return ReplayGainResult(
            effectiveMode = resolvedMode,
            appliedGainDb = safeDb,
            linearMultiplier = dbToLinear(safeDb),
            clampedByPeak = clamped,
            usedFallback = usedFallback,
        )
    }

    fun dbToLinear(db: Float): Float = 10f.pow(db / 20f)

    fun linearToDb(linear: Float): Float = if (linear <= 1e-6f) -120f else 20f * log10(linear)
}
