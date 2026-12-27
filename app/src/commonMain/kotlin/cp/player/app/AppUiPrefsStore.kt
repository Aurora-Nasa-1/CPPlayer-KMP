package cp.player.app

import cp.player.app.platform.applyAggressiveStandby
import cp.player.app.platform.defaultFontRoundness
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.presentation.navigation.NavigationAnchorStore
import cp.player.app.ui.model.CoverShapeMode
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.navigation.NavShortcuts
import cp.player.app.ui.theme.AppFontFace
import cp.player.app.ui.theme.BottomBarStyle
import cp.player.app.ui.theme.sanitizeBottomBarCornerRadius
import cp.player.app.version.AppVersion
import cp.player.core.playback.PlaybackController
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 字体、导航栏、列表行为、手机播放器自定义样式、引导、音源隔离与杂项界面偏好（从 [AppModel] 拆出）。
 */
internal class AppUiPrefsStore(
    private val settingsProvider: () -> SettingsStorage,
    private val playbackProvider: () -> PlaybackController,
    private val onHideMessagesChanged: (Boolean) -> Unit,
) {
    private val settings: SettingsStorage get() = settingsProvider()

    private companion object {
        const val KEY_FONT_ROUNDNESS = "font_roundness"
        const val KEY_FONT_GOOGLE_SANS_ENABLED = "font_google_sans_flex_enabled"
        const val KEY_FONT_NOTO_SANS_JP_ENABLED = "font_noto_sans_jp_enabled"
        const val KEY_FONT_MISANS_ENABLED = "font_misans_enabled"
        const val KEY_BOTTOM_BAR_AUTO_HIDE = "bottom_bar_auto_hide"
        const val KEY_BOTTOM_BAR_STYLE = "bottom_bar_style"
        const val KEY_BOTTOM_BAR_COMPACT = "bottom_bar_compact"
        const val KEY_BOTTOM_BAR_CORNER_RADIUS = "bottom_bar_corner_radius"
        const val KEY_NAV_RAIL_EXPANDED = "nav_rail_expanded"
        const val KEY_NAV_SHORTCUTS = "nav_shortcuts"
        const val KEY_PREDICTIVE_BACK_ENABLED = "predictive_back_enabled"
        const val KEY_REMEMBER_PAGE_SCROLL_POSITION = "nav_remember_scroll_position"
        const val KEY_SMART_RETURN_PREDICTION = "nav_smart_return_prediction"
        const val KEY_DESKTOP_PLAYLIST_DOUBLE_CLICK = "desktop_playlist_double_click"
        const val KEY_DYNAMIC_REPLACES_SEARCH = "nav_dynamic_replaces_search"
        const val KEY_HIDE_DYNAMIC_ENTRY = "nav_hide_dynamic_entry"
        const val KEY_HIDE_MESSAGES_ENTRY = "nav_hide_messages_entry"
        const val KEY_COVER_FLIGHT_ANIMATION = "cover_flight_animation"
        const val KEY_SHOW_SONG_ALBUM = "show_song_album"
        const val KEY_PLAYLIST_FAST_SCROLLBAR = "playlist_fast_scrollbar"
        const val KEY_SONG_ITEM_SWIPE_ACTIONS = "song_item_swipe_actions"
        const val KEY_SHOW_MINI_PLAYER_LYRICS = "show_mini_player_lyrics"
        const val KEY_MINI_PLAYER_FLOATING = "mini_player_floating"
        const val KEY_SHOW_RUBY_LYRICS = "show_ruby_lyrics"
        const val KEY_SHOW_ROMANIZATION_LYRICS = "show_romanization_lyrics"
        const val KEY_LYRICS_ALIGNMENT_MODE = "lyrics_alignment_mode"
        const val KEY_LYRICS_WORD_SEGMENTATION = "lyrics_word_segmentation"
        const val KEY_SMART_KARAOKE_LRC = "smart_karaoke_lrc_enabled"
        const val KEY_ISOLATION_SWITCH_ACCOUNT = "isolation_switch_account"
        const val KEY_AGGRESSIVE_STANDBY = "standby_aggressive"
        const val KEY_HEATMAP_GREEN = "insights_heatmap_green"

        const val KEY_MOBILE_PLAYER_COVER_SCALE = "mobile_player_cover_scale"
        const val KEY_MOBILE_PLAYER_COVER_CORNER = "mobile_player_cover_corner"
        const val KEY_MOBILE_PLAYER_COVER_ELEVATION = "mobile_player_cover_elevation"
        const val KEY_MOBILE_PLAYER_AMBIENT_GLOW = "mobile_player_ambient_glow"
        const val KEY_MOBILE_PLAYER_WAVY_SEEKBAR = "mobile_player_wavy_seekbar"
        const val KEY_MOBILE_PLAYER_LYRICS_LINES = "mobile_player_lyrics_lines"
        const val KEY_MOBILE_PLAYER_LYRICS_FONT_SIZE = "mobile_player_lyrics_font_size"
        const val KEY_MOBILE_PLAYER_LYRICS_ALIGN = "mobile_player_lyrics_align"
        const val KEY_MOBILE_PLAYER_KARAOKE = "mobile_player_karaoke"
        const val KEY_MOBILE_PLAYER_SHOW_TRANSLATION = "mobile_player_show_translation"
        const val KEY_MOBILE_PLAYER_CONTROLS_SIZE = "mobile_player_controls_size"
        const val KEY_MOBILE_PLAYER_LYRICS_IMMERSIVE = "mobile_player_lyrics_immersive"
        const val KEY_MOBILE_PLAYER_IMMERSIVE_TIMEOUT = "mobile_player_immersive_timeout"
        const val KEY_MOBILE_PLAYER_POSTER_MODE = "mobile_player_poster_mode"
        const val KEY_MOBILE_PLAYER_STYLE = "mobile_player_style"
        const val KEY_MOBILE_PLAYER_THREE_PANE = "mobile_player_three_pane"
        const val KEY_MOBILE_PLAYER_COVER_SHAPE_MODE = "mobile_player_cover_shape_mode"
        const val KEY_MOBILE_PLAYER_COVER_SHAPE_INDEX = "mobile_player_cover_shape_index"
    }

    // ---- 字体圆滑度与独立开关 ----

    val fontRoundnessPref = StoredPref<Int?>(
        storage = settingsProvider,
        key = KEY_FONT_ROUNDNESS,
        decode = { it?.toIntOrNull()?.coerceIn(0, 100) },
        encode = { it?.coerceIn(0, 100)?.toString() },
        normalize = { it?.coerceIn(0, 100) },
    )

    fun effectiveFontRoundness(): Int = fontRoundnessPref.read() ?: defaultFontRoundness()

    private fun loadFontFaceEnabled(): Map<AppFontFace, Boolean> = mapOf(
        AppFontFace.GOOGLE_SANS_FLEX to (settings.getString(KEY_FONT_GOOGLE_SANS_ENABLED)?.toBooleanStrictOrNull() ?: true),
        AppFontFace.NOTO_SANS_JP to (settings.getString(KEY_FONT_NOTO_SANS_JP_ENABLED)?.toBooleanStrictOrNull() ?: true),
        AppFontFace.MISANS to (settings.getString(KEY_FONT_MISANS_ENABLED)?.toBooleanStrictOrNull() ?: true),
    )

    private val _fontFaceEnabled = MutableStateFlow(loadFontFaceEnabled())
    val fontFaceEnabledFlow: StateFlow<Map<AppFontFace, Boolean>> = _fontFaceEnabled.asStateFlow()

    fun isFontFaceEnabled(face: AppFontFace): Boolean = _fontFaceEnabled.value[face] ?: true

    fun setFontFaceEnabled(face: AppFontFace, enabled: Boolean) {
        val key = when (face) {
            AppFontFace.GOOGLE_SANS_FLEX -> KEY_FONT_GOOGLE_SANS_ENABLED
            AppFontFace.NOTO_SANS_JP -> KEY_FONT_NOTO_SANS_JP_ENABLED
            AppFontFace.MISANS -> KEY_FONT_MISANS_ENABLED
        }
        settings.putString(key, enabled.toString())
        _fontFaceEnabled.value = _fontFaceEnabled.value + (face to enabled)
    }

    // ---- 导航与手势 ----

    val bottomBarAutoHidePref = boolPref(settingsProvider, KEY_BOTTOM_BAR_AUTO_HIDE, default = true)
    val bottomBarStylePref = StoredPref(
        storage = settingsProvider,
        key = KEY_BOTTOM_BAR_STYLE,
        decode = { BottomBarStyle.fromPreference(it) },
        encode = { it.preference },
    )
    val bottomBarCompactPref = boolPref(settingsProvider, KEY_BOTTOM_BAR_COMPACT, default = false)
    val bottomBarCornerRadiusPref = StoredPref(
        storage = settingsProvider,
        key = KEY_BOTTOM_BAR_CORNER_RADIUS,
        decode = { sanitizeBottomBarCornerRadius(it?.toIntOrNull() ?: 32) },
        encode = { it.toString() },
        normalize = ::sanitizeBottomBarCornerRadius,
    )
    val navRailExpandedPref = boolPref(settingsProvider, KEY_NAV_RAIL_EXPANDED, default = false)
    val navShortcutsPref = StoredPref(
        storage = settingsProvider,
        key = KEY_NAV_SHORTCUTS,
        decode = { NavShortcuts.decode(it) },
        encode = { NavShortcuts.encode(it) },
        normalize = { NavShortcuts.sanitize(it) },
    )
    val predictiveBackEnabledPref = boolPref(settingsProvider, KEY_PREDICTIVE_BACK_ENABLED, default = true)
    val rememberPageScrollPositionPref = boolPref(settingsProvider, KEY_REMEMBER_PAGE_SCROLL_POSITION, default = true) { enabled ->
        if (!enabled) NavigationAnchorStore.clearAll()
    }
    val smartReturnPredictionPref = boolPref(settingsProvider, KEY_SMART_RETURN_PREDICTION, default = true)
    val desktopPlaylistDoubleClickPref = boolPref(settingsProvider, KEY_DESKTOP_PLAYLIST_DOUBLE_CLICK, default = false)

    private var anchorStoreConfigured = false

    fun ensureAnchorStoreConfigured() {
        if (!anchorStoreConfigured) {
            anchorStoreConfigured = true
            NavigationAnchorStore.configureStorage(settings)
        }
    }

    val dynamicReplacesSearchPref = boolPref(settingsProvider, KEY_DYNAMIC_REPLACES_SEARCH, default = false)
    val hideDynamicEntryPref = boolPref(settingsProvider, KEY_HIDE_DYNAMIC_ENTRY, default = false)
    val hideMessagesEntryPref = boolPref(settingsProvider, KEY_HIDE_MESSAGES_ENTRY, default = false, onChanged = onHideMessagesChanged)

    // ---- 动画、列表与歌词展现 ----

    val coverFlightAnimationPref = boolPref(settingsProvider, KEY_COVER_FLIGHT_ANIMATION, default = true)
    val showSongAlbumPref = boolPref(settingsProvider, KEY_SHOW_SONG_ALBUM, default = false)
    val playlistFastScrollbarPref = boolPref(settingsProvider, KEY_PLAYLIST_FAST_SCROLLBAR, default = isAndroidPlatform())
    val songItemSwipeActionsPref = boolPref(settingsProvider, KEY_SONG_ITEM_SWIPE_ACTIONS, default = true)
    val showMiniPlayerLyricsPref = boolPref(settingsProvider, KEY_SHOW_MINI_PLAYER_LYRICS, default = true)
    val miniPlayerFloatingPref = boolPref(settingsProvider, KEY_MINI_PLAYER_FLOATING, default = false)
    val showRubyLyricsPref = boolPref(settingsProvider, KEY_SHOW_RUBY_LYRICS, default = true)
    val showRomanizationLyricsPref = boolPref(settingsProvider, KEY_SHOW_ROMANIZATION_LYRICS, default = true)
    val lyricsAlignmentModePref = StoredPref<LyricsAlignmentMode>(
        storage = settingsProvider,
        key = KEY_LYRICS_ALIGNMENT_MODE,
        decode = { LyricsAlignmentMode.fromStorageKey(it) },
        encode = { it.storageKey },
        normalize = { it },
    )
    val lyricsWordSegmentationPref = boolPref(settingsProvider, KEY_LYRICS_WORD_SEGMENTATION, default = true)
    val smartKaraokeLrcPref = boolPref(settingsProvider, KEY_SMART_KARAOKE_LRC, default = false) { enabled ->
        playbackProvider().setSmartKaraokeLrcEnabled(enabled)
    }

    fun syncSmartKaraokeLrc() {
        runCatching { playbackProvider().setSmartKaraokeLrcEnabled(smartKaraokeLrcPref.value) }
    }

    // ---- 手机端播放界面自定义配置 ----

    private fun loadMobilePlayerCustomConfig(): MobilePlayerCustomConfig = MobilePlayerCustomConfig(
        style = MobilePlayerStyle.fromStorageKey(settings.getString(KEY_MOBILE_PLAYER_STYLE)),
        threePaneEnabled = settings.getString(KEY_MOBILE_PLAYER_THREE_PANE)?.toBooleanStrictOrNull() ?: false,
        coverScale = settings.getString(KEY_MOBILE_PLAYER_COVER_SCALE)?.toFloatOrNull() ?: 0.72f,
        coverCornerDp = settings.getString(KEY_MOBILE_PLAYER_COVER_CORNER)?.toIntOrNull() ?: 24,
        coverElevationDp = settings.getString(KEY_MOBILE_PLAYER_COVER_ELEVATION)?.toIntOrNull() ?: 16,
        ambientGlow = settings.getString(KEY_MOBILE_PLAYER_AMBIENT_GLOW)?.toBooleanStrictOrNull() ?: true,
        useWavySeekBar = settings.getString(KEY_MOBILE_PLAYER_WAVY_SEEKBAR)?.toBooleanStrictOrNull() ?: true,
        lyricsLines = settings.getString(KEY_MOBILE_PLAYER_LYRICS_LINES)?.toIntOrNull() ?: 2,
        lyricsFontSizeSp = settings.getString(KEY_MOBILE_PLAYER_LYRICS_FONT_SIZE)?.toIntOrNull() ?: 17,
        lyricsAlignStart = settings.getString(KEY_MOBILE_PLAYER_LYRICS_ALIGN)?.toBooleanStrictOrNull() ?: false,
        karaokeEnabled = settings.getString(KEY_MOBILE_PLAYER_KARAOKE)?.toBooleanStrictOrNull() ?: true,
        showTranslation = settings.getString(KEY_MOBILE_PLAYER_SHOW_TRANSLATION)?.toBooleanStrictOrNull() ?: true,
        controlsScale = settings.getString(KEY_MOBILE_PLAYER_CONTROLS_SIZE)?.toFloatOrNull() ?: 1.0f,
        lyricsImmersiveEnabled = settings.getString(KEY_MOBILE_PLAYER_LYRICS_IMMERSIVE)?.toBooleanStrictOrNull() ?: true,
        lyricsImmersiveTimeoutSeconds = settings.getString(KEY_MOBILE_PLAYER_IMMERSIVE_TIMEOUT)?.toIntOrNull()?.coerceIn(2, 15) ?: 4,
        posterMode = settings.getString(KEY_MOBILE_PLAYER_POSTER_MODE)?.toBooleanStrictOrNull()
            ?: MobilePlayerCustomConfig().posterMode,
        coverShapeMode = CoverShapeMode.fromStorageKey(settings.getString(KEY_MOBILE_PLAYER_COVER_SHAPE_MODE)),
        coverFixedShapeIndex = settings.getString(KEY_MOBILE_PLAYER_COVER_SHAPE_INDEX)?.toIntOrNull()?.coerceIn(0, 6) ?: 1,
    )

    private val _mobilePlayerCustomConfig = MutableStateFlow(loadMobilePlayerCustomConfig())
    val mobilePlayerCustomConfigFlow: StateFlow<MobilePlayerCustomConfig> =
        _mobilePlayerCustomConfig.asStateFlow()

    fun updateMobilePlayerCustomConfig(transform: (MobilePlayerCustomConfig) -> MobilePlayerCustomConfig) {
        val updated = transform(_mobilePlayerCustomConfig.value)
        settings.putString(KEY_MOBILE_PLAYER_COVER_SCALE, updated.coverScale.toString())
        settings.putString(KEY_MOBILE_PLAYER_COVER_CORNER, updated.coverCornerDp.toString())
        settings.putString(KEY_MOBILE_PLAYER_COVER_ELEVATION, updated.coverElevationDp.toString())
        settings.putString(KEY_MOBILE_PLAYER_AMBIENT_GLOW, updated.ambientGlow.toString())
        settings.putString(KEY_MOBILE_PLAYER_WAVY_SEEKBAR, updated.useWavySeekBar.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_LINES, updated.lyricsLines.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_FONT_SIZE, updated.lyricsFontSizeSp.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_ALIGN, updated.lyricsAlignStart.toString())
        settings.putString(KEY_MOBILE_PLAYER_KARAOKE, updated.karaokeEnabled.toString())
        settings.putString(KEY_MOBILE_PLAYER_SHOW_TRANSLATION, updated.showTranslation.toString())
        settings.putString(KEY_MOBILE_PLAYER_CONTROLS_SIZE, updated.controlsScale.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_IMMERSIVE, updated.lyricsImmersiveEnabled.toString())
        settings.putString(KEY_MOBILE_PLAYER_IMMERSIVE_TIMEOUT, updated.lyricsImmersiveTimeoutSeconds.toString())
        settings.putString(KEY_MOBILE_PLAYER_POSTER_MODE, updated.posterMode.toString())
        settings.putString(KEY_MOBILE_PLAYER_STYLE, updated.style.storageKey)
        settings.putString(KEY_MOBILE_PLAYER_THREE_PANE, updated.threePaneEnabled.toString())
        settings.putString(KEY_MOBILE_PLAYER_COVER_SHAPE_MODE, updated.coverShapeMode.storageKey)
        settings.putString(KEY_MOBILE_PLAYER_COVER_SHAPE_INDEX, updated.coverFixedShapeIndex.toString())
        _mobilePlayerCustomConfig.value = updated
    }

    // ---- 引导、隔离、保活与热力图 ----

    val _onboardingDone = MutableStateFlow(OnboardingVersionPolicy.isOnboardingDone(settings))
    val onboardingDoneFlow: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    fun setOnboardingDone(done: Boolean = true) {
        OnboardingVersionPolicy.markOnboardingDone(
            storage = settings,
            done = done,
            currentVersionName = AppVersion.versionName,
        )
        _onboardingDone.value = done
    }

    val isolationSwitchAccountPref = boolPref(settingsProvider, KEY_ISOLATION_SWITCH_ACCOUNT, default = true)
    val aggressiveStandbyPref = boolPref(settingsProvider, KEY_AGGRESSIVE_STANDBY, default = false) { enabled ->
        applyAggressiveStandby(enabled)
    }

    fun restoreAggressiveStandby() = applyAggressiveStandby(aggressiveStandbyPref.value)

    val heatmapGreenPref = boolPref(settingsProvider, KEY_HEATMAP_GREEN, default = false)
}

/** 歌词对齐方式（全局偏好）：自动跟随 TTML 对唱声部，或强制靠左 / 靠右。 */
enum class LyricsAlignmentMode(val storageKey: String) {
    AUTO("auto"),
    START("start"),
    END("end"),
    ;

    companion object {
        fun fromStorageKey(raw: String?): LyricsAlignmentMode =
            entries.firstOrNull { it.storageKey == raw } ?: AUTO
    }
}
