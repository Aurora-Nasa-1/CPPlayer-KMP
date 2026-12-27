package cp.player.app

import androidx.compose.ui.graphics.Color
import cp.player.app.i18n.AppLanguage
import cp.player.app.platform.deleteManagedCustomBackgroundFile
import cp.player.app.ui.component.CustomBackgroundSeedCache
import cp.player.app.ui.theme.ColorSource
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.CoverSampleSizePx
import cp.player.app.ui.theme.CoverSeedCache
import cp.player.app.ui.theme.CpPaletteStyle
import cp.player.app.ui.theme.CustomBackgroundScope
import cp.player.app.ui.theme.FluidBackgroundStyle
import cp.player.app.ui.theme.PlayerCoverScope
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.extractCoverFluidPalette
import cp.player.app.ui.theme.extractSeedColor
import cp.player.app.ui.theme.findFixedThemeColorPreset
import cp.player.app.ui.theme.loadCoverBitmap
import cp.player.app.ui.theme.platformWallpaperSeed
import cp.player.core.playback.PlaybackController
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 主题、语言、流体背景、自定义背景图与封面取色状态管理（从 [AppModel] 拆出）。
 */
internal class AppAppearanceStore(
    private val settingsProvider: () -> SettingsStorage,
    private val scope: CoroutineScope,
    private val playbackProvider: () -> PlaybackController,
) {
    private val settings: SettingsStorage get() = settingsProvider()

    private companion object {
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_APP_LANGUAGE = "app_language"
        // 旧键：只存「动态取色 开 / 关」。已被 KEY_COLOR_SOURCE 取代，仍保留一次性迁移。
        const val KEY_DYNAMIC_COLOR_LEGACY = "dynamic_color"
        const val KEY_COLOR_SOURCE = "color_source"
        const val KEY_FIXED_COLOR_PRESET = "fixed_color_preset"
        const val KEY_PALETTE_STYLE = "palette_style"
        const val KEY_PLAYER_COVER_SCOPE = "player_cover_scope"
        const val KEY_PURE_BLACK = "pure_black"
        const val KEY_SMOOTH_CORNERS = "smooth_corners"
        const val KEY_DESKTOP_CONTEXT_MENU_LARGE = "desktop_context_menu_large"
        const val KEY_FLUID_BACKGROUND = "fluid_background"
        const val KEY_FLUID_BACKGROUND_STYLE = "fluid_background_style"
        const val KEY_FLUID_BACKGROUND_FPS = "fluid_background_fps"
        const val KEY_FLUID_BACKGROUND_DARK_OVERLAY = "fluid_background_dark_overlay"
        const val KEY_FLUID_BACKGROUND_FOLLOW_PLAYER = "fluid_background_follow_player"
        const val KEY_CUSTOM_BACKGROUND_ENABLED = "custom_background_enabled"
        const val KEY_CUSTOM_BACKGROUND_SCOPE = "custom_background_scope"
        const val KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY = "custom_background_image"
        const val KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE = "custom_background_player_image"
        const val KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE = "custom_background_interface_image"
        const val KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT = "custom_background_color_extract"
        const val KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT_SCOPE = "custom_background_color_extract_scope"
        const val KEY_CUSTOM_BACKGROUND_SPLIT_TUNING = "custom_background_split_tuning"
        const val KEY_CUSTOM_BACKGROUND_DIM = "custom_background_dim"
        const val KEY_CUSTOM_BACKGROUND_BLUR = "custom_background_blur"
        const val KEY_CUSTOM_BACKGROUND_PLAYER_DIM = "custom_background_player_dim"
        const val KEY_CUSTOM_BACKGROUND_PLAYER_BLUR = "custom_background_player_blur"
        const val KEY_CUSTOM_BACKGROUND_GLASS = "custom_background_glass"
        const val KEY_DESKTOP_PLAYER_VOLUME_VISIBLE = "desktop_player_volume_visible"
        const val KEY_DESKTOP_PLAYER_SPECTRUM_VISIBLE = "desktop_player_spectrum_visible"
        const val KEY_DESKTOP_PLAYER_EXPRESSIVE_STYLE = "desktop_player_expressive_style"
    }

    val themeModePref = StoredPref(
        storage = settingsProvider,
        key = KEY_THEME_MODE,
        decode = { raw -> runCatching { ThemeMode.valueOf(raw ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM) },
        encode = { it.name },
    )

    val appLanguagePref = StoredPref(
        storage = settingsProvider,
        key = KEY_APP_LANGUAGE,
        decode = { AppLanguage.ofStorageKey(it) },
        encode = { it.storageKey },
    )

    /**
     * 取色来源：默认 FIXED 而不是 PLATFORM，升级迁移 legacy `dynamic_color == true` → PLATFORM。
     */
    val colorSourcePref = StoredPref(
        storage = settingsProvider,
        key = KEY_COLOR_SOURCE,
        decode = { raw ->
            raw?.let { runCatching { ColorSource.valueOf(it) }.getOrNull() }
                ?: if (settings.getString(KEY_DYNAMIC_COLOR_LEGACY)?.toBooleanStrictOrNull() == true) {
                    ColorSource.PLATFORM
                } else {
                    ColorSource.FIXED
                }
        },
        encode = { it.name },
    )

    val fixedColorPresetPref = StoredPref(
        storage = settingsProvider,
        key = KEY_FIXED_COLOR_PRESET,
        decode = { findFixedThemeColorPreset(it).id },
        encode = { it },
        normalize = { findFixedThemeColorPreset(it).id },
    )

    val paletteStylePref = StoredPref(
        storage = settingsProvider,
        key = KEY_PALETTE_STYLE,
        decode = { raw -> runCatching { CpPaletteStyle.valueOf(raw ?: "") }.getOrDefault(CpPaletteStyle.TONAL_SPOT) },
        encode = { it.name },
    )

    val playerCoverScopePref = StoredPref(
        storage = settingsProvider,
        key = KEY_PLAYER_COVER_SCOPE,
        decode = { PlayerCoverScope.fromPreference(it) },
        encode = { it.name },
    )

    val pureBlackPref = boolPref(settingsProvider, KEY_PURE_BLACK, default = false)
    val smoothCornersPref = boolPref(settingsProvider, KEY_SMOOTH_CORNERS, default = false)
    val desktopContextMenuLargePref = boolPref(settingsProvider, KEY_DESKTOP_CONTEXT_MENU_LARGE, default = false)

    private val _coverSeed = MutableStateFlow<Color?>(null)
    val coverSeedFlow: StateFlow<Color?> = _coverSeed.asStateFlow()

    private val _currentCoverFluidPalette = MutableStateFlow<List<Color>?>(null)
    val currentCoverFluidPalette: StateFlow<List<Color>?> = _currentCoverFluidPalette.asStateFlow()

    private val _wallpaperSeed = MutableStateFlow<Color?>(null)
    val wallpaperSeedFlow: StateFlow<Color?> = _wallpaperSeed.asStateFlow()

    // ---- 播放页流体背景 ----

    val fluidBackgroundPref = boolPref(settingsProvider, KEY_FLUID_BACKGROUND, default = true)
    val fluidBackgroundStylePref = StoredPref(
        storage = settingsProvider,
        key = KEY_FLUID_BACKGROUND_STYLE,
        decode = { FluidBackgroundStyle.fromPreference(it) },
        encode = { it.preference },
    )
    val fluidBackgroundDarkOverlayPref = boolPref(settingsProvider, KEY_FLUID_BACKGROUND_DARK_OVERLAY, default = true)
    val fluidBackgroundFollowPlayerPref = boolPref(settingsProvider, KEY_FLUID_BACKGROUND_FOLLOW_PLAYER, default = true)
    val desktopPlayerVolumeVisiblePref = boolPref(settingsProvider, KEY_DESKTOP_PLAYER_VOLUME_VISIBLE, default = true)
    val desktopPlayerSpectrumVisiblePref = boolPref(settingsProvider, KEY_DESKTOP_PLAYER_SPECTRUM_VISIBLE, default = true)
    val desktopPlayerExpressiveStylePref = boolPref(settingsProvider, KEY_DESKTOP_PLAYER_EXPRESSIVE_STYLE, default = true)

    val fluidBackgroundFpsPref = StoredPref(
        storage = settingsProvider,
        key = KEY_FLUID_BACKGROUND_FPS,
        decode = { normalizeFluidBackgroundFps(it?.toIntOrNull() ?: 30) },
        encode = { it.toString() },
        normalize = ::normalizeFluidBackgroundFps,
    )

    private fun normalizeFluidBackgroundFps(fps: Int): Int = if (fps in setOf(15, 30, 60)) fps else 30

    // ---- 自定义播放器 / 界面背景图片 ----

    val customBackgroundScopePref = StoredPref(
        storage = settingsProvider,
        key = KEY_CUSTOM_BACKGROUND_SCOPE,
        decode = { CustomBackgroundScope.fromPreference(it) },
        encode = { it.name },
    )

    val customBackgroundEnabledPref = boolPref(settingsProvider, KEY_CUSTOM_BACKGROUND_ENABLED, default = false) { enabled ->
        if (enabled && customBackgroundScopePref.value == CustomBackgroundScope.OFF) {
            customBackgroundScopePref.set(CustomBackgroundScope.DEFAULT)
        }
    }

    private val _customBackgroundPlayerImagePath = MutableStateFlow(customBackgroundPlayerImagePath())
    val customBackgroundPlayerImagePathFlow: StateFlow<String?> = _customBackgroundPlayerImagePath.asStateFlow()

    private val _customBackgroundInterfaceImagePath = MutableStateFlow(customBackgroundInterfaceImagePath())
    val customBackgroundInterfaceImagePathFlow: StateFlow<String?> = _customBackgroundInterfaceImagePath.asStateFlow()

    private fun migrateLegacyCustomBackgroundImageIfNeeded() {
        val legacy = settings.getString(KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY)?.takeIf { it.isNotBlank() }
        if (legacy != null) {
            if (!settings.contains(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE)) {
                settings.putString(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE, legacy)
            }
            if (!settings.contains(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE)) {
                settings.putString(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE, legacy)
            }
        }
        if (settings.contains(KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY)) {
            settings.remove(KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY)
        }
    }

    fun customBackgroundPlayerImagePath(): String? {
        migrateLegacyCustomBackgroundImageIfNeeded()
        return settings.getString(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE)?.takeIf { it.isNotBlank() }
    }

    fun customBackgroundInterfaceImagePath(): String? {
        migrateLegacyCustomBackgroundImageIfNeeded()
        return settings.getString(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE)?.takeIf { it.isNotBlank() }
    }

    private fun updateCustomBackgroundImagePath(
        key: String,
        targetFlow: MutableStateFlow<String?>,
        otherFlow: MutableStateFlow<String?>,
        path: String?,
    ) {
        val normalized = path?.trim()?.takeIf { it.isNotBlank() }
        val previous = targetFlow.value
        if (normalized == null) settings.remove(key) else settings.putString(key, normalized)
        targetFlow.value = normalized
        if (previous != null && previous != normalized && previous != otherFlow.value) {
            deleteManagedCustomBackgroundFile(previous)
        }
    }

    fun setCustomBackgroundPlayerImagePath(path: String?) = updateCustomBackgroundImagePath(
        KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE,
        _customBackgroundPlayerImagePath,
        _customBackgroundInterfaceImagePath,
        path,
    )

    fun setCustomBackgroundInterfaceImagePath(path: String?) = updateCustomBackgroundImagePath(
        KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE,
        _customBackgroundInterfaceImagePath,
        _customBackgroundPlayerImagePath,
        path,
    )

    private val _customBackgroundColorExtractScope = MutableStateFlow(customBackgroundColorExtractScope())
    val customBackgroundColorExtractScopeFlow: StateFlow<CustomBackgroundScope> =
        _customBackgroundColorExtractScope.asStateFlow()

    private val _customBackgroundColorExtract = MutableStateFlow(
        _customBackgroundColorExtractScope.value != CustomBackgroundScope.OFF,
    )
    val customBackgroundColorExtractFlow: StateFlow<Boolean> = _customBackgroundColorExtract.asStateFlow()

    fun customBackgroundColorExtractScope(): CustomBackgroundScope {
        settings.getString(KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT_SCOPE)?.let { raw ->
            return CustomBackgroundScope.fromPreference(raw)
        }
        val legacyEnabled = settings.getString(KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT)?.toBooleanStrictOrNull() ?: false
        return if (legacyEnabled) CustomBackgroundScope.BOTH else CustomBackgroundScope.OFF
    }

    fun setCustomBackgroundColorExtractScope(scope: CustomBackgroundScope) {
        settings.putString(KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT_SCOPE, scope.name)
        settings.putString(KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT, (scope != CustomBackgroundScope.OFF).toString())
        _customBackgroundColorExtractScope.value = scope
        _customBackgroundColorExtract.value = scope != CustomBackgroundScope.OFF
    }

    fun customBackgroundColorExtract(): Boolean =
        _customBackgroundColorExtractScope.value != CustomBackgroundScope.OFF

    fun setCustomBackgroundColorExtract(enabled: Boolean) {
        setCustomBackgroundColorExtractScope(
            if (enabled) CustomBackgroundScope.BOTH else CustomBackgroundScope.OFF,
        )
    }

    val customBackgroundDimPref = clampedFloatPref(
        storage = settingsProvider,
        key = KEY_CUSTOM_BACKGROUND_DIM,
        defaultProvider = { CustomBackgroundScope.DEFAULT_DIM },
    )
    val customBackgroundBlurPref = clampedFloatPref(
        storage = settingsProvider,
        key = KEY_CUSTOM_BACKGROUND_BLUR,
        defaultProvider = { CustomBackgroundScope.DEFAULT_BLUR },
    )
    val customBackgroundPlayerDimPref = clampedFloatPref(
        storage = settingsProvider,
        key = KEY_CUSTOM_BACKGROUND_PLAYER_DIM,
        defaultProvider = { customBackgroundDimPref.read() },
    )
    val customBackgroundPlayerBlurPref = clampedFloatPref(
        storage = settingsProvider,
        key = KEY_CUSTOM_BACKGROUND_PLAYER_BLUR,
        defaultProvider = { customBackgroundBlurPref.read() },
    )

    val customBackgroundSplitTuningPref = boolPref(settingsProvider, KEY_CUSTOM_BACKGROUND_SPLIT_TUNING, default = false) { enabled ->
        if (enabled && !settings.contains(KEY_CUSTOM_BACKGROUND_PLAYER_DIM)) {
            customBackgroundPlayerDimPref.set(customBackgroundDimPref.value)
        }
        if (enabled && !settings.contains(KEY_CUSTOM_BACKGROUND_PLAYER_BLUR)) {
            customBackgroundPlayerBlurPref.set(customBackgroundBlurPref.value)
        }
    }

    val customBackgroundGlassPref = boolPref(settingsProvider, KEY_CUSTOM_BACKGROUND_GLASS, default = true)

    private val _customBackgroundInterfaceSeed = MutableStateFlow<Color?>(null)
    val customBackgroundInterfaceSeedFlow: StateFlow<Color?> = _customBackgroundInterfaceSeed.asStateFlow()

    private val _customBackgroundPlayerSeed = MutableStateFlow<Color?>(null)
    val customBackgroundPlayerSeedFlow: StateFlow<Color?> = _customBackgroundPlayerSeed.asStateFlow()

    private val _customBackgroundPlayerColorSourcePath = MutableStateFlow<String?>(null)
    val customBackgroundPlayerColorSourcePathFlow: StateFlow<String?> =
        _customBackgroundPlayerColorSourcePath.asStateFlow()

    private var coverColorTrackingStarted = false

    fun startCoverColorTracking() {
        if (coverColorTrackingStarted) return
        coverColorTrackingStarted = true
        val playback = playbackProvider()
        scope.launch {
            combine(playback.state, colorSourcePref.flow, playerCoverScopePref.flow) { st, source, coverScope ->
                if (source == ColorSource.COVER || coverScope.appliesToMini() || coverScope.appliesToFull()) {
                    st.currentTrack?.coverUrl
                } else {
                    null
                }
            }
                .distinctUntilChanged()
                .collectLatest { url ->
                    _coverSeed.value = if (url.isNullOrBlank()) null else resolveCoverSeed(url)
                }
        }
        scope.launch {
            combine(playback.state, playerCoverScopePref.flow) { st, coverScope ->
                if (coverScope.appliesToFull()) st.currentTrack?.coverUrl else null
            }
                .distinctUntilChanged()
                .collectLatest { url ->
                    _currentCoverFluidPalette.value =
                        if (url.isNullOrBlank()) null else resolveCoverFluidPalette(url)
                }
        }
        scope.launch {
            var attempted = false
            colorSourcePref.flow.collect { source ->
                if (source != ColorSource.COVER || attempted) return@collect
                attempted = true
                _wallpaperSeed.value = runCatching { platformWallpaperSeed() }.getOrNull()
            }
        }
        scope.launch {
            combine(
                customBackgroundEnabledPref.flow,
                customBackgroundScopePref.flow,
                customBackgroundInterfaceImagePathFlow,
                customBackgroundPlayerImagePathFlow,
                customBackgroundColorExtractScopeFlow,
            ) { enabled, bgScope, interfacePath, playerPath, extractScope ->
                if (!enabled || !extractScope.appliesToInterface()) {
                    null
                } else {
                    val activeInterface = interfacePath?.takeIf { bgScope.appliesToInterface() && it.isNotBlank() }
                    val activePlayer = playerPath?.takeIf { bgScope.appliesToPlayer() && it.isNotBlank() }
                    activeInterface ?: activePlayer
                }
            }
                .distinctUntilChanged()
                .collectLatest { path ->
                    _customBackgroundInterfaceSeed.value = path?.let { CustomBackgroundSeedCache.getOrExtract(it) }
                }
        }
        scope.launch {
            combine(
                customBackgroundEnabledPref.flow,
                customBackgroundScopePref.flow,
                customBackgroundPlayerImagePathFlow,
                customBackgroundInterfaceImagePathFlow,
                customBackgroundColorExtractScopeFlow,
            ) { enabled, bgScope, playerPath, interfacePath, extractScope ->
                if (!enabled || !extractScope.appliesToPlayer()) {
                    null
                } else {
                    val activePlayer = playerPath?.takeIf { bgScope.appliesToPlayer() && it.isNotBlank() }
                    val activeInterface = interfacePath?.takeIf { bgScope.appliesToInterface() && it.isNotBlank() }
                    activePlayer ?: activeInterface
                }
            }
                .distinctUntilChanged()
                .collectLatest { path ->
                    _customBackgroundPlayerColorSourcePath.value = path
                    _customBackgroundPlayerSeed.value = path?.let { CustomBackgroundSeedCache.getOrExtract(it) }
                }
        }
    }

    private suspend fun resolveCoverFluidPalette(url: String): List<Color>? {
        CoverFluidPaletteCache.get(url, dark = true)?.let { return it }
        val bitmap = runCatching { loadCoverBitmap(url, CoverSampleSizePx) }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (bitmap == null) return null
        val darkPalette = runCatching { extractCoverFluidPalette(bitmap, dark = true) }.getOrNull()
        val lightPalette = runCatching { extractCoverFluidPalette(bitmap, dark = false) }.getOrNull()
        if (darkPalette != null) CoverFluidPaletteCache.put(url, dark = true, darkPalette)
        if (lightPalette != null) CoverFluidPaletteCache.put(url, dark = false, lightPalette)
        return darkPalette
    }

    private suspend fun resolveCoverSeed(url: String): Color? {
        CoverSeedCache.get(url)?.let { return it }
        val bitmap = runCatching { loadCoverBitmap(url, CoverSampleSizePx) }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (bitmap == null) return null
        val seed = runCatching { extractSeedColor(bitmap) }.getOrNull() ?: return null
        CoverSeedCache.put(url, seed)
        return seed
    }
}
