package cp.player.app.lyrics.floating

import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 悬浮/桌面歌词副行显示模式。 */
enum class FloatingLyricsSecondaryMode {
    NONE,
    TRANSLATION,
    ROMANIZATION,
    NEXT_LINE,
}

/** 悬浮/桌面歌词文本对齐方式。 */
enum class FloatingLyricsAlignment {
    START,
    CENTER,
    END,
}

/** 悬浮/桌面歌词配色预设。 */
enum class FloatingLyricsColorPreset(
    val argb: Long?,
) {
    /** 跟随应用主题强调色。 */
    THEME(null),
    WHITE(0xFFFFFFFF),
    WARM(0xFFFFE4B5),
    MINT(0xFFA7F3D0),
    ROSE(0xFFFBCFE8),
    AMBER(0xFFFCD34D),
}

/**
 * 桌面端与 Android 端共用的悬浮/桌面歌词配置。
 *
 * 默认全部关闭，由用户显式开启。持久化在独立命名空间 `cp_player_floating_lyrics`，
 * 避免与主窗口或全局长生命周期 SettingsStorage 互相覆盖。
 */
data class FloatingLyricsConfig(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val alwaysOnTop: Boolean = true,
    val secondaryMode: FloatingLyricsSecondaryMode = FloatingLyricsSecondaryMode.TRANSLATION,
    val fontSizeSp: Float = DEFAULT_FONT_SIZE_SP,
    val backgroundOpacity: Float = DEFAULT_BACKGROUND_OPACITY,
    val textOpacity: Float = DEFAULT_TEXT_OPACITY,
    val alignment: FloatingLyricsAlignment = FloatingLyricsAlignment.CENTER,
    val colorPreset: FloatingLyricsColorPreset = FloatingLyricsColorPreset.THEME,
    val karaokeEnabled: Boolean = true,
    val hideWhenPaused: Boolean = false,
    val showShadow: Boolean = true,
) {
    fun sanitized(): FloatingLyricsConfig = copy(
        fontSizeSp = fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP),
        backgroundOpacity = backgroundOpacity.coerceIn(0f, 1f),
        textOpacity = textOpacity.coerceIn(MIN_TEXT_OPACITY, 1f),
    )

    companion object {
        const val MIN_FONT_SIZE_SP = 14f
        const val MAX_FONT_SIZE_SP = 44f
        const val DEFAULT_FONT_SIZE_SP = 24f
        const val DEFAULT_BACKGROUND_OPACITY = 0.56f
        const val MIN_TEXT_OPACITY = 0.35f
        const val DEFAULT_TEXT_OPACITY = 1.0f

        const val NAMESPACE = "cp_player_floating_lyrics"
        private const val LEGACY_DESKTOP_NAMESPACE = "cp_player_lyrics"
        private const val LEGACY_DESKTOP_KEY_ENABLED = "desktop.lyrics.enabled"

        private const val KEY_ENABLED = "floating.lyrics.enabled"
        private const val KEY_LOCKED = "floating.lyrics.locked"
        private const val KEY_ALWAYS_ON_TOP = "floating.lyrics.always_on_top"
        private const val KEY_SECONDARY_MODE = "floating.lyrics.secondary_mode"
        private const val KEY_FONT_SIZE_SP = "floating.lyrics.font_size_sp"
        private const val KEY_BG_OPACITY = "floating.lyrics.bg_opacity"
        private const val KEY_TEXT_OPACITY = "floating.lyrics.text_opacity"
        private const val KEY_ALIGNMENT = "floating.lyrics.alignment"
        private const val KEY_COLOR_PRESET = "floating.lyrics.color_preset"
        private const val KEY_KARAOKE = "floating.lyrics.karaoke"
        private const val KEY_HIDE_WHEN_PAUSED = "floating.lyrics.hide_when_paused"
        private const val KEY_SHOW_SHADOW = "floating.lyrics.show_shadow"

        fun load(): FloatingLyricsConfig = runCatching {
            val s = defaultSettingsStorage(namespace = NAMESPACE)
            val rawEnabled = s.getString(KEY_ENABLED)?.toBooleanStrictOrNull()
                ?: runCatching {
                    defaultSettingsStorage(namespace = LEGACY_DESKTOP_NAMESPACE)
                        .getString(LEGACY_DESKTOP_KEY_ENABLED)
                        ?.toBooleanStrictOrNull()
                }.getOrNull()
                ?: false
            FloatingLyricsConfig(
                enabled = rawEnabled,
                locked = s.getString(KEY_LOCKED)?.toBooleanStrictOrNull() ?: false,
                alwaysOnTop = s.getString(KEY_ALWAYS_ON_TOP)?.toBooleanStrictOrNull() ?: true,
                secondaryMode = s.enum(KEY_SECONDARY_MODE, FloatingLyricsSecondaryMode.TRANSLATION),
                fontSizeSp = s.getString(KEY_FONT_SIZE_SP)?.toFloatOrNull() ?: DEFAULT_FONT_SIZE_SP,
                backgroundOpacity = s.getString(KEY_BG_OPACITY)?.toFloatOrNull() ?: DEFAULT_BACKGROUND_OPACITY,
                textOpacity = s.getString(KEY_TEXT_OPACITY)?.toFloatOrNull() ?: DEFAULT_TEXT_OPACITY,
                alignment = s.enum(KEY_ALIGNMENT, FloatingLyricsAlignment.CENTER),
                colorPreset = s.enum(KEY_COLOR_PRESET, FloatingLyricsColorPreset.THEME),
                karaokeEnabled = s.getString(KEY_KARAOKE)?.toBooleanStrictOrNull() ?: true,
                hideWhenPaused = s.getString(KEY_HIDE_WHEN_PAUSED)?.toBooleanStrictOrNull() ?: false,
                showShadow = s.getString(KEY_SHOW_SHADOW)?.toBooleanStrictOrNull() ?: true,
            ).sanitized()
        }.getOrDefault(FloatingLyricsConfig())

        fun save(config: FloatingLyricsConfig) {
            val clean = config.sanitized()
            runCatching {
                val s = defaultSettingsStorage(namespace = NAMESPACE)
                s.putString(KEY_ENABLED, clean.enabled.toString())
                s.putString(KEY_LOCKED, clean.locked.toString())
                s.putString(KEY_ALWAYS_ON_TOP, clean.alwaysOnTop.toString())
                s.putString(KEY_SECONDARY_MODE, clean.secondaryMode.name)
                s.putString(KEY_FONT_SIZE_SP, clean.fontSizeSp.toString())
                s.putString(KEY_BG_OPACITY, clean.backgroundOpacity.toString())
                s.putString(KEY_TEXT_OPACITY, clean.textOpacity.toString())
                s.putString(KEY_ALIGNMENT, clean.alignment.name)
                s.putString(KEY_COLOR_PRESET, clean.colorPreset.name)
                s.putString(KEY_KARAOKE, clean.karaokeEnabled.toString())
                s.putString(KEY_HIDE_WHEN_PAUSED, clean.hideWhenPaused.toString())
                s.putString(KEY_SHOW_SHADOW, clean.showShadow.toString())
            }
        }
    }
}

private inline fun <reified T : Enum<T>> cp.player.core.util.SettingsStorage.enum(
    key: String,
    default: T,
): T = getString(key)?.let { raw -> runCatching { enumValueOf<T>(raw) }.getOrNull() } ?: default

/**
 * 悬浮/桌面歌词的全局响应式控制器。
 *
 * 设置页、托盘菜单、桌面浮窗宿主与 Android 悬浮服务统一通过本对象读写状态。
 */
object FloatingLyricsController {
    private val _config = MutableStateFlow(FloatingLyricsConfig())
    val configFlow: StateFlow<FloatingLyricsConfig> = _config.asStateFlow()

    val config: FloatingLyricsConfig
        get() = _config.value

    private val _hasPermission = MutableStateFlow(true)
    val hasPermissionFlow: StateFlow<Boolean> = _hasPermission.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded() {
        if (loaded) {
            refreshPermission()
            return
        }
        loaded = true
        val loadedConfig = FloatingLyricsConfig.load()
        _config.value = loadedConfig
        refreshPermission()
        runCatching { FloatingLyricsPlatformControl.applyConfig(loadedConfig) }
    }

    fun refreshPermission(): Boolean {
        val granted = runCatching { FloatingLyricsPlatformControl.hasOverlayPermission() }.getOrDefault(false)
        _hasPermission.value = granted
        return granted
    }

    fun update(transform: (FloatingLyricsConfig) -> FloatingLyricsConfig) {
        ensureLoaded()
        val next = transform(_config.value).sanitized()
        if (next == _config.value) return
        _config.value = next
        FloatingLyricsConfig.save(next)
        runCatching { FloatingLyricsPlatformControl.applyConfig(next) }
    }

    /**
     * 开关悬浮歌词。若当前平台需要悬浮窗权限且尚未授予，会拉起系统授权页而不强行开启。
     * @return 是否实际切换为目标状态。
     */
    fun setEnabled(enabled: Boolean): Boolean {
        ensureLoaded()
        if (enabled && FloatingLyricsPlatformControl.requiresOverlayPermission && !refreshPermission()) {
            FloatingLyricsPlatformControl.requestOverlayPermission()
            return false
        }
        update { it.copy(enabled = enabled) }
        return true
    }

    fun setLocked(locked: Boolean) = update { it.copy(locked = locked) }

    fun setAlwaysOnTop(alwaysOnTop: Boolean) = update { it.copy(alwaysOnTop = alwaysOnTop) }

    fun requestOverlayPermission() {
        runCatching { FloatingLyricsPlatformControl.requestOverlayPermission() }
    }

    fun resetPosition() {
        runCatching { FloatingLyricsPlatformControl.resetPosition() }
    }
}

/** 平台侧悬浮/桌面歌词实现桥接（Desktop / Android / Wasm）。 */
expect object FloatingLyricsPlatformControl {
    val isSupported: Boolean
    val isDesktopWindow: Boolean
    val requiresOverlayPermission: Boolean

    fun hasOverlayPermission(): Boolean
    fun requestOverlayPermission()
    fun applyConfig(config: FloatingLyricsConfig)
    fun resetPosition()
}
