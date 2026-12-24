package cp.player.app.ui.lyrics.special

import androidx.compose.runtime.Immutable
import cp.player.core.util.defaultSettingsStorage

/**
 * 特殊歌词剧场场景枚举。
 * 后续新增黑胶、列车夜行、壁炉等沉浸主题时只需在此注册并补渲染层。
 */
enum class SpecialLyricScene(
    val id: String,
    val labelZh: String,
    val labelEn: String,
) {
    RAINY_WINDOW("rainy_window", "雨夜窗景", "Rainy Window");

    fun label(isZh: Boolean): String = if (isZh) labelZh else labelEn

    companion object {
        fun fromId(id: String?): SpecialLyricScene =
            entries.firstOrNull { it.id == id } ?: RAINY_WINDOW
    }
}

/**
 * 雨势强度档位。
 */
enum class RainIntensity(
    val id: String,
    val factor: Float,
    val heroDropTarget: Int,
    val labelZh: String,
    val labelEn: String,
) {
    LIGHT("light", 0.58f, 16, "小雨", "Light"),
    MODERATE("moderate", 0.92f, 28, "中雨", "Medium"),
    HEAVY("heavy", 1.32f, 44, "大雨", "Heavy");

    fun label(isZh: Boolean): String = if (isZh) labelZh else labelEn

    companion object {
        fun fromId(id: String?): RainIntensity =
            entries.firstOrNull { it.id == id } ?: MODERATE
    }
}

/**
 * 窗玻璃水蒸气凝结浓度。
 */
enum class FogLevel(
    val id: String,
    val targetAlpha: Float,
    val regrowRate: Float,
    val labelZh: String,
    val labelEn: String,
) {
    CLEAR("clear", 0.34f, 0.0007f, "微雾", "Light Mist"),
    MISTY("misty", 0.68f, 0.0016f, "薄雾", "Misty"),
    HEAVY("heavy", 0.92f, 0.0028f, "浓雾", "Steamy");

    fun label(isZh: Boolean): String = if (isZh) labelZh else labelEn

    companion object {
        fun fromId(id: String?): FogLevel =
            entries.firstOrNull { it.id == id } ?: MISTY
    }
}

/**
 * 窗外夜景色调 preset。
 */
enum class WindowTone(
    val id: String,
    val shaderIndex: Float,
    val labelZh: String,
    val labelEn: String,
) {
    MIDNIGHT("midnight", 0f, "深夜冷蓝", "Midnight"),
    AMBER("amber", 1f, "暖灯旧街", "Warm Amber"),
    COVER("cover", 2f, "跟随封面", "Album Tint");

    fun label(isZh: Boolean): String = if (isZh) labelZh else labelEn

    companion object {
        fun fromId(id: String?): WindowTone =
            entries.firstOrNull { it.id == id } ?: MIDNIGHT
    }
}

/**
 * 雨夜窗景配置（不可变，供渲染层与调参浮层共享）。
 */
@Immutable
data class RainyWindowConfig(
    val rainIntensity: RainIntensity = RainIntensity.MODERATE,
    val fogLevel: FogLevel = FogLevel.MISTY,
    val tone: WindowTone = WindowTone.MIDNIGHT,
    val showFrame: Boolean = false,
    val wipeEnabled: Boolean = true,
    val keepRainingWhenPaused: Boolean = true,
    val showTranslation: Boolean = true,
)

/**
 * 特殊歌词剧场本地偏好存储（轻量键值，不污染 FeatureFlag）。
 */
object SpecialLyricPrefs {
    private const val NAMESPACE = "cp_special_lyrics"
    private const val KEY_RAIN_INTENSITY = "rain_intensity"
    private const val KEY_FOG_LEVEL = "fog_level"
    private const val KEY_WINDOW_TONE = "window_tone"
    private const val KEY_SHOW_FRAME = "show_frame"
    private const val KEY_WIPE_ENABLED = "wipe_enabled"
    private const val KEY_KEEP_RAINING_PAUSED = "keep_raining_paused"
    private const val KEY_SHOW_TRANSLATION = "show_translation"

    private val storage by lazy { defaultSettingsStorage(NAMESPACE) }

    fun loadRainyWindowConfig(): RainyWindowConfig = runCatching {
        RainyWindowConfig(
            rainIntensity = RainIntensity.fromId(storage.getString(KEY_RAIN_INTENSITY)),
            fogLevel = FogLevel.fromId(storage.getString(KEY_FOG_LEVEL)),
            tone = WindowTone.fromId(storage.getString(KEY_WINDOW_TONE)),
            showFrame = storage.getString(KEY_SHOW_FRAME) == "1",
            wipeEnabled = storage.getString(KEY_WIPE_ENABLED)?.let { it != "0" } ?: true,
            keepRainingWhenPaused = storage.getString(KEY_KEEP_RAINING_PAUSED)?.let { it != "0" } ?: true,
            showTranslation = storage.getString(KEY_SHOW_TRANSLATION)?.let { it != "0" } ?: true,
        )
    }.getOrDefault(RainyWindowConfig())

    fun saveRainyWindowConfig(config: RainyWindowConfig) {
        runCatching {
            storage.putString(KEY_RAIN_INTENSITY, config.rainIntensity.id)
            storage.putString(KEY_FOG_LEVEL, config.fogLevel.id)
            storage.putString(KEY_WINDOW_TONE, config.tone.id)
            storage.putString(KEY_SHOW_FRAME, if (config.showFrame) "1" else "0")
            storage.putString(KEY_WIPE_ENABLED, if (config.wipeEnabled) "1" else "0")
            storage.putString(KEY_KEEP_RAINING_PAUSED, if (config.keepRainingWhenPaused) "1" else "0")
            storage.putString(KEY_SHOW_TRANSLATION, if (config.showTranslation) "1" else "0")
        }
    }
}
