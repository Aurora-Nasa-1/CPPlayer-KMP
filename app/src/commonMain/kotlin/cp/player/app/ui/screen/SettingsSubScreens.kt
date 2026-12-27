package cp.player.app.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.cpStrings
import cp.player.app.i18n.displayName
import cp.player.app.i18n.displayNote
import cp.player.app.platform.deleteManagedCustomBackgroundFile
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.isPredictiveBackSupported
import cp.player.app.platform.rememberImagePicker
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CustomBackgroundImageCache
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsMultiToggleItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsOptionBlockItem
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSectionScope
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsToggleOption
import cp.player.app.ui.component.extractCustomBackgroundFileName
import cp.player.app.ui.component.isTabletLayout
import cp.player.app.ui.component.rememberCustomBackgroundBitmap
import cp.player.app.ui.component.settingsSearchTarget
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.BottomBarStyle
import cp.player.app.ui.theme.ColorSource
import cp.player.app.ui.theme.CustomBackgroundScope
import cp.player.app.ui.theme.FixedThemeColorPresets
import cp.player.app.ui.theme.FluidBackgroundStyle
import cp.player.app.ui.theme.MAX_BOTTOM_BAR_CORNER_RADIUS
import cp.player.app.ui.theme.MIN_BOTTOM_BAR_CORNER_RADIUS
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.colorExtractDescription
import cp.player.app.ui.theme.description
import cp.player.app.ui.theme.displayName
import cp.player.app.ui.theme.findFixedThemeColorPreset
import cp.player.app.ui.theme.isPlatformColorSourceAvailable
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.UiEvents
import cp.player.app.version.AppVersion
import cp.player.app.widget.WidgetPlatformControl
import cp.player.app.widget.WidgetSizePreset
import cp.player.core.flags.FeatureFlag
import cp.player.core.flags.FeatureFlags
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val FLUID_SUB_IDS = setOf(
    "appearance_fluid_background_style",
    "appearance_fluid_background_fps",
    "appearance_fluid_background_dark_overlay",
)

private val CUSTOM_BG_TUNING_IDS = setOf(
    "appearance_custom_background_color_extract",
    "appearance_custom_background_fluid_follow_player",
    "appearance_custom_background_split_tuning",
    "appearance_custom_background_dim",
    "appearance_custom_background_blur",
    "appearance_custom_background_glass",
)

private val CUSTOM_BG_CHILD_IDS = setOf(
    "appearance_custom_background_scope",
    "appearance_custom_background_player_image",
    "appearance_custom_background_interface_image",
) + CUSTOM_BG_TUNING_IDS

private class TargetedSectionScope(
    private val delegate: SettingsSectionScope,
    private val targetSettingId: String?,
) {
    @Composable
    fun targetModifier(searchId: String?): Modifier =
        if (searchId != null) Modifier.settingsSearchTarget(searchId, targetSettingId) else Modifier

    fun item(content: @Composable (index: Int, total: Int) -> Unit) = delegate.item(content)

    fun switchItem(
        title: String,
        subtitle: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        searchId: String? = null,
        enabled: Boolean = true,
    ) {
        delegate.item { index, total ->
            SettingsSwitchItem(
                title = title,
                subtitle = subtitle,
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = targetModifier(searchId),
                index = index,
                total = total,
            )
        }
    }

    fun segmentedItem(
        title: String,
        subtitle: String? = null,
        options: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
        searchId: String,
        enabled: Boolean = true,
    ) {
        delegate.item { index, total ->
            SettingsSegmentedItem(
                title = title,
                subtitle = subtitle,
                options = options,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                enabled = enabled,
                modifier = targetModifier(searchId),
                index = index,
                total = total,
            )
        }
    }

    fun multiToggleItem(
        title: String,
        subtitle: String,
        firstLabel: String,
        firstChecked: Boolean,
        onFirstChange: (Boolean) -> Unit,
        secondLabel: String,
        secondChecked: Boolean,
        onSecondChange: (Boolean) -> Unit,
        searchId: String,
        enabled: Boolean = true,
    ) {
        delegate.item { index, total ->
            SettingsMultiToggleItem(
                title = title,
                subtitle = subtitle,
                options = listOf(
                    SettingsToggleOption(firstLabel, firstChecked, onFirstChange),
                    SettingsToggleOption(secondLabel, secondChecked, onSecondChange),
                ),
                enabled = enabled,
                modifier = targetModifier(searchId),
                index = index,
                total = total,
            )
        }
    }

    fun bgSliderItem(
        title: String,
        subtitle: String,
        value: Float,
        onValueChange: (Float) -> Unit,
        onFinish: () -> Unit,
        enabled: Boolean,
        searchId: String? = null,
    ) {
        delegate.item { index, total ->
            val s = cpStrings()
            SettingsSliderItem(
                title = title,
                subtitle = subtitle,
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onFinish,
                valueRange = 0f..1f,
                valueLabel = s.appearance.customBackgroundPercent((value * 100f).roundToInt().coerceIn(0, 100)),
                enabled = enabled,
                modifier = targetModifier(searchId),
                index = index,
                total = total,
            )
        }
    }
}

@Composable
private fun TargetedSettingsSection(
    title: String,
    targetSettingId: String?,
    content: TargetedSectionScope.() -> Unit,
) {
    SettingsDynamicSection(title) {
        TargetedSectionScope(this, targetSettingId).content()
    }
}

/**
 * 界面设置页面。
 */
class AppearanceSettingsScreen(
    private val targetSettingId: String? = null,
) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val themeMode by AppModel.themeModeFlow.collectAsState()
        val colorSource by AppModel.colorSourceFlow.collectAsState()
        val fixedColorPresetId by AppModel.fixedColorPresetIdFlow.collectAsState()
        val playerCoverScope by AppModel.playerCoverScopeFlow.collectAsState()
        val pureBlack by AppModel.pureBlackFlow.collectAsState()
        val smoothCorners by AppModel.smoothCornersFlow.collectAsState()
        val bottomBarAutoHide by AppModel.bottomBarAutoHideFlow.collectAsState()
        val bottomBarStyle by AppModel.bottomBarStyleFlow.collectAsState()
        val bottomBarCompact by AppModel.bottomBarCompactFlow.collectAsState()
        var bottomBarCornerDraft by remember { mutableFloatStateOf(32f) }
        val bottomBarCornerRadius by AppModel.bottomBarCornerRadiusFlow.collectAsState()
        val miniPlayerFloating by AppModel.miniPlayerFloatingFlow.collectAsState()
        val predictiveBackEnabled by AppModel.predictiveBackEnabledFlow.collectAsState()
        val smartScrollFeatureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
        val rememberScrollPosition by AppModel.rememberPageScrollPositionFlow.collectAsState()
        val smartReturnPrediction by AppModel.smartReturnPredictionFlow.collectAsState()
        val coverFlightAnimation by AppModel.coverFlightAnimationFlow.collectAsState()
        val fluidBackground by AppModel.fluidBackgroundFlow.collectAsState()
        val fluidBackgroundStyle by AppModel.fluidBackgroundStyleFlow.collectAsState()
        val fluidBackgroundDarkOverlay by AppModel.fluidBackgroundDarkOverlayFlow.collectAsState()
        val fluidBackgroundFps by AppModel.fluidBackgroundFpsFlow.collectAsState()
        val fluidFpsOptions = listOf(15, 30, 60)
        val showSongAlbum by AppModel.showSongAlbumFlow.collectAsState()
        val customBgEnabled by AppModel.customBackgroundEnabledFlow.collectAsState()
        val customBgScope by AppModel.customBackgroundScopeFlow.collectAsState()
        val playerBgPath by AppModel.customBackgroundPlayerImagePathFlow.collectAsState()
        val customPlayerBgActive = customBgEnabled &&
            customBgScope.appliesToPlayer() &&
            !playerBgPath.isNullOrBlank()
        val platformAvailable = isPlatformColorSourceAvailable()

        val themeSummary = remember(themeMode, pureBlack, colorSource, s) {
            s.appearance.themeSummary(themeMode.displayName(s), colorSource.displayName(s), pureBlack)
        }

        val availableSources = remember(platformAvailable) {
            ColorSource.entries.filter { it != ColorSource.PLATFORM || platformAvailable }
        }

        CpRouteScaffold(
            title = s.appearance.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                SettingsHeroCard(
                    title = themeMode.displayName(s),
                    subtitle = themeSummary,
                    icon = Icons.Filled.Palette,
                    badgeText = colorSource.displayName(s),
                )

                // 1. 主题与色彩系统（浅色模式下折叠纯黑开关）
                val showPureBlack = themeMode != ThemeMode.LIGHT ||
                    targetSettingId == "appearance_pure_black"
                TargetedSettingsSection(s.appearance.sectionLook, targetSettingId) {
                    segmentedItem(
                        title = s.appearance.themeMode,
                        subtitle = themeMode.displayName(s),
                        options = ThemeMode.entries.map { it.displayName(s) },
                        selectedIndex = ThemeMode.entries.indexOf(themeMode).coerceAtLeast(0),
                        onSelect = { idx -> ThemeMode.entries.getOrNull(idx)?.let(AppModel::setThemeMode) },
                        searchId = "appearance_theme_mode",
                    )
                    if (showPureBlack) {
                        switchItem(
                            title = s.appearance.pureBlack,
                            subtitle = s.appearance.pureBlackNote,
                            checked = pureBlack,
                            onCheckedChange = AppModel::setPureBlack,
                            searchId = "appearance_pure_black",
                        )
                    }
                    switchItem(
                        title = s.appearance.smoothCorners,
                        subtitle = s.appearance.smoothCornersNote,
                        checked = smoothCorners,
                        onCheckedChange = AppModel::setSmoothCorners,
                        searchId = "appearance_smooth_corners",
                    )
                    segmentedItem(
                        title = s.appearance.colorSource,
                        subtitle = colorSource.description(s, platformAvailable),
                        options = availableSources.map { it.displayName(s) },
                        selectedIndex = availableSources.indexOf(colorSource).coerceAtLeast(0),
                        onSelect = { idx -> availableSources.getOrNull(idx)?.let(AppModel::setColorSource) },
                        searchId = "appearance_color_source",
                    )
                    if (colorSource == ColorSource.FIXED || targetSettingId == "appearance_fixed_color_preset") {
                        item { index, total ->
                            FixedColorPresetRow(
                                selectedPresetId = fixedColorPresetId,
                                onSelectPreset = AppModel::setFixedColorPresetId,
                                enabled = colorSource == ColorSource.FIXED,
                                modifier = targetModifier("appearance_fixed_color_preset"),
                                index = index,
                                total = total,
                            )
                        }
                    }
                    val scopeSummary = if (colorSource == ColorSource.COVER) {
                        "${playerCoverScope.description(s)} · ${s.appearance.playerCoverScopeGlobalHint}"
                    } else {
                        playerCoverScope.description(s)
                    }
                    multiToggleItem(
                        title = s.appearance.playerCoverScope,
                        subtitle = scopeSummary,
                        firstLabel = s.appearance.playerCoverScopeMiniTarget,
                        firstChecked = playerCoverScope.appliesToMini(),
                        onFirstChange = { AppModel.setPlayerCoverScope(playerCoverScope.withMini(it)) },
                        secondLabel = s.appearance.playerCoverScopeFullTarget,
                        secondChecked = playerCoverScope.appliesToFull(),
                        onSecondChange = { AppModel.setPlayerCoverScope(playerCoverScope.withFull(it)) },
                        searchId = "appearance_player_cover_scope",
                    )
                }
                SettingsNote(s.appearance.playerCoverScopeNote)

                // 1.5 自定义背景图片（未启用时折叠全部子项，启用后按应用范围收敛）
                CustomBackgroundSection(targetSettingId = targetSettingId)

                // 2. 界面语言
                val currentLanguage by AppModel.appLanguageFlow.collectAsState()
                val languageOptions = remember(s) { AppLanguage.entries }
                SettingsSection(s.language.screenTitle) {
                    SettingsSegmentedItem(
                        title = s.language.screenTitle,
                        subtitle = listOfNotNull(
                            currentLanguage.displayName(s),
                            currentLanguage.displayNote(s),
                        ).joinToString(" · "),
                        options = languageOptions.map { it.displayName(s) },
                        selectedIndex = languageOptions.indexOf(currentLanguage).coerceAtLeast(0),
                        onSelect = { index ->
                            languageOptions.getOrNull(index)?.let(AppModel::setAppLanguage)
                        },
                        modifier = Modifier.settingsSearchTarget("appearance_language", targetSettingId),
                        index = 0,
                        total = 1,
                    )
                }

                // 3. 界面与交互动效（未启用流体背景或已被自定义播放器背景接管时折叠子项）
                val isAndroid = isAndroidPlatform()
                val isMobileLike = isAndroid || DesktopShell.isMobileMode
                val showMiniPlayerFloating = !isTabletLayout()
                val showFluidDetails = (fluidBackground && !customPlayerBgActive) ||
                    targetSettingId in FLUID_SUB_IDS
                val showFluidDarkOverlay = (showFluidDetails && themeMode != ThemeMode.LIGHT) ||
                    targetSettingId == "appearance_fluid_background_dark_overlay"
                TargetedSettingsSection(s.appearance.sectionMotion, targetSettingId) {
                    switchItem(
                        title = s.appearance.coverFlight,
                        subtitle = s.appearance.coverFlightNote,
                        checked = coverFlightAnimation,
                        onCheckedChange = AppModel::setCoverFlightAnimation,
                        searchId = "appearance_cover_flight",
                    )
                    switchItem(
                        title = s.appearance.fluidBackground,
                        subtitle = if (customPlayerBgActive) {
                            s.appearance.fluidBackgroundCustomOverrideNote
                        } else {
                            s.appearance.fluidBackgroundNote
                        },
                        checked = fluidBackground,
                        onCheckedChange = AppModel::setFluidBackground,
                        searchId = "appearance_fluid_background",
                    )
                    if (showFluidDetails) {
                        segmentedItem(
                            title = s.appearance.fluidBackgroundStyle,
                            subtitle = s.appearance.fluidBackgroundStyleNote,
                            options = listOf(s.appearance.fluidBackgroundStyleClassic, s.appearance.fluidBackgroundStyleFrosted),
                            selectedIndex = FluidBackgroundStyle.entries.indexOf(fluidBackgroundStyle),
                            onSelect = { idx -> FluidBackgroundStyle.entries.getOrNull(idx)?.let(AppModel::setFluidBackgroundStyle) },
                            searchId = "appearance_fluid_background_style",
                            enabled = fluidBackground,
                        )
                        segmentedItem(
                            title = s.appearance.fluidBackgroundFps,
                            subtitle = s.appearance.fluidBackgroundFpsNote,
                            options = fluidFpsOptions.map { "$it FPS" },
                            selectedIndex = fluidFpsOptions.indexOf(fluidBackgroundFps).coerceAtLeast(0),
                            onSelect = { idx -> fluidFpsOptions.getOrNull(idx)?.let(AppModel::setFluidBackgroundFps) },
                            searchId = "appearance_fluid_background_fps",
                            enabled = fluidBackground,
                        )
                    }
                    if (showFluidDarkOverlay) {
                        switchItem(
                            title = s.appearance.fluidBackgroundDarkOverlay,
                            subtitle = s.appearance.fluidBackgroundDarkOverlayNote,
                            checked = fluidBackgroundDarkOverlay,
                            onCheckedChange = AppModel::setFluidBackgroundDarkOverlay,
                            searchId = "appearance_fluid_background_dark_overlay",
                            enabled = fluidBackground,
                        )
                    }
                    if (isMobileLike) {
                        switchItem(
                            title = s.appearance.autoHideBottomBar,
                            subtitle = s.appearance.autoHideBottomBarNote,
                            checked = bottomBarAutoHide,
                            onCheckedChange = AppModel::setBottomBarAutoHide,
                            searchId = "appearance_auto_hide_bottom_bar",
                        )
                        segmentedItem(
                            title = s.appearance.bottomBarStyle,
                            subtitle = s.appearance.bottomBarStyleNote,
                            options = listOf(
                                s.appearance.bottomBarStyleDefault,
                                s.appearance.bottomBarStyleFullWidth,
                            ),
                            selectedIndex = BottomBarStyle.entries.indexOf(bottomBarStyle),
                            onSelect = { idx -> BottomBarStyle.entries.getOrNull(idx)?.let(AppModel::setBottomBarStyle) },
                            searchId = "appearance_bottom_bar_style",
                        )
                        switchItem(
                            title = s.appearance.bottomBarCompact,
                            subtitle = s.appearance.bottomBarCompactNote,
                            checked = bottomBarCompact,
                            onCheckedChange = AppModel::setBottomBarCompact,
                            searchId = "appearance_bottom_bar_compact",
                        )
                        item { index, total ->
                            LaunchedEffect(bottomBarCornerRadius) {
                                bottomBarCornerDraft = bottomBarCornerRadius.toFloat()
                            }
                            SettingsSliderItem(
                                title = s.appearance.bottomBarCorner,
                                modifier = targetModifier("appearance_bottom_bar_corner"),
                                subtitle = s.appearance.bottomBarCornerNote,
                                value = bottomBarCornerDraft,
                                onValueChange = { bottomBarCornerDraft = it },
                                onValueChangeFinished = {
                                    AppModel.setBottomBarCornerRadius(bottomBarCornerDraft.roundToInt())
                                },
                                valueRange = MIN_BOTTOM_BAR_CORNER_RADIUS.toFloat()..MAX_BOTTOM_BAR_CORNER_RADIUS.toFloat(),
                                steps = (MAX_BOTTOM_BAR_CORNER_RADIUS - MIN_BOTTOM_BAR_CORNER_RADIUS - 1).coerceAtLeast(0),
                                valueLabel = s.appearance.bottomBarCornerValue(bottomBarCornerDraft.roundToInt()),
                                enabled = bottomBarStyle != BottomBarStyle.FULL_WIDTH,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (showMiniPlayerFloating) {
                        switchItem(
                            title = s.appearance.miniPlayerFloating,
                            subtitle = s.appearance.miniPlayerFloatingNote,
                            checked = miniPlayerFloating,
                            onCheckedChange = AppModel::setMiniPlayerFloating,
                            searchId = "appearance_mini_player_floating",
                        )
                    }
                    if (isAndroid) {
                        val predictiveBackSupported = isPredictiveBackSupported()
                        switchItem(
                            title = s.appearance.predictiveBack,
                            subtitle = if (predictiveBackSupported) {
                                s.appearance.predictiveBackNote
                            } else {
                                s.appearance.predictiveBackUnsupportedNote
                            },
                            checked = predictiveBackEnabled && predictiveBackSupported,
                            onCheckedChange = AppModel::setPredictiveBackEnabled,
                            searchId = "appearance_predictive_back",
                            enabled = predictiveBackSupported,
                        )
                    }
                    if (smartScrollFeatureEnabled) {
                        switchItem(
                            title = s.appearance.rememberScrollPosition,
                            subtitle = s.appearance.rememberScrollPositionNote,
                            checked = rememberScrollPosition,
                            onCheckedChange = AppModel::setRememberPageScrollPosition,
                            searchId = "appearance_remember_scroll_position",
                        )
                        if (rememberScrollPosition || targetSettingId == "appearance_smart_return_prediction") {
                            switchItem(
                                title = s.appearance.smartReturnPrediction,
                                subtitle = s.appearance.smartReturnPredictionNote,
                                checked = smartReturnPrediction,
                                onCheckedChange = AppModel::setSmartReturnPrediction,
                                searchId = "appearance_smart_return_prediction",
                                enabled = rememberScrollPosition,
                            )
                        }
                    }
                }

                // 3. 内容与列表呈现
                val songSwipeActions by AppModel.songItemSwipeActionsFlow.collectAsState()
                val playlistFastScrollbar by AppModel.playlistFastScrollbarFlow.collectAsState()
                val playlistDoubleClickToPlay by AppModel.desktopPlaylistDoubleClickFlow.collectAsState()
                val showDesktopDoubleClickSetting = !isMobileLike ||
                    targetSettingId == "appearance_playlist_double_click"
                val desktopContextMenuLarge by AppModel.desktopContextMenuLargeFlow.collectAsState()
                val showDesktopContextMenuLargeSetting = !isMobileLike ||
                    targetSettingId == "appearance_desktop_context_menu_large"
                TargetedSettingsSection(s.appearance.sectionContent, targetSettingId) {
                    switchItem(
                        title = s.appearance.showSongAlbum,
                        subtitle = s.appearance.showSongAlbumNote,
                        checked = showSongAlbum,
                        onCheckedChange = AppModel::setShowSongAlbum,
                        searchId = "appearance_show_song_album",
                    )
                    switchItem(
                        title = s.appearance.playlistFastScrollbar,
                        subtitle = s.appearance.playlistFastScrollbarNote,
                        checked = playlistFastScrollbar,
                        onCheckedChange = AppModel::setPlaylistFastScrollbar,
                        searchId = "appearance_playlist_fast_scrollbar",
                    )
                    if (isMobileLike) {
                        switchItem(
                            title = s.appearance.songSwipeActions,
                            subtitle = s.appearance.songSwipeActionsNote,
                            checked = songSwipeActions,
                            onCheckedChange = AppModel::setSongItemSwipeActions,
                            searchId = "appearance_song_swipe_actions",
                        )
                    }
                    if (showDesktopDoubleClickSetting) {
                        switchItem(
                            title = s.appearance.playlistDoubleClickToPlay,
                            subtitle = s.appearance.playlistDoubleClickToPlayNote,
                            checked = playlistDoubleClickToPlay,
                            onCheckedChange = AppModel::setDesktopPlaylistDoubleClick,
                            searchId = "appearance_playlist_double_click",
                        )
                    }
                    if (showDesktopContextMenuLargeSetting) {
                        switchItem(
                            title = s.appearance.desktopContextMenuLarge,
                            subtitle = s.appearance.desktopContextMenuLargeNote,
                            checked = desktopContextMenuLarge,
                            onCheckedChange = AppModel::setDesktopContextMenuLarge,
                            searchId = "appearance_desktop_context_menu_large",
                        )
                    }
                }

                // 3.5 跨平台 M3E 小组件
                if (WidgetPlatformControl.isDesktopWidgetSupported) {
                    val widgetVisible by WidgetPlatformControl.isDesktopWidgetVisible.collectAsState()
                    val widgetPreset by WidgetPlatformControl.desktopWidgetPreset.collectAsState()
                    val widgetOnTop by WidgetPlatformControl.desktopWidgetAlwaysOnTop.collectAsState()
                    TargetedSettingsSection(s.appearance.desktopWidgetSection, targetSettingId) {
                        switchItem(
                            title = s.appearance.desktopWidgetTitle,
                            subtitle = s.appearance.desktopWidgetNote,
                            checked = widgetVisible,
                            onCheckedChange = WidgetPlatformControl::setDesktopWidgetVisible,
                            searchId = "appearance_desktop_widget",
                        )
                        if (widgetVisible ||
                            targetSettingId == "appearance_desktop_widget_preset" ||
                            targetSettingId == "appearance_desktop_widget_pin"
                        ) {
                            segmentedItem(
                                title = s.appearance.desktopWidgetPreset,
                                options = listOf(
                                    s.appearance.desktopWidgetPresetCompactBar,
                                    s.appearance.desktopWidgetPresetControlCard,
                                    s.appearance.desktopWidgetPresetSquareTile,
                                ),
                                selectedIndex = widgetPreset.ordinal,
                                onSelect = { idx ->
                                    WidgetSizePreset.entries.getOrNull(idx)
                                        ?.let(WidgetPlatformControl::setDesktopWidgetPreset)
                                },
                                searchId = "appearance_desktop_widget_preset",
                            )
                            switchItem(
                                title = s.appearance.desktopWidgetAlwaysOnTop,
                                subtitle = s.appearance.desktopWidgetAlwaysOnTopNote,
                                checked = widgetOnTop,
                                onCheckedChange = WidgetPlatformControl::setDesktopWidgetAlwaysOnTop,
                                searchId = "appearance_desktop_widget_pin",
                            )
                        }
                    }
                } else if (isAndroid) {
                    val androidWidgetPins = listOf(
                        Triple(s.appearance.androidWidgetPinBar, s.appearance.androidWidgetPinBarNote, WidgetSizePreset.COMPACT_BAR),
                        Triple(s.appearance.androidWidgetPinCard, s.appearance.androidWidgetPinCardNote, WidgetSizePreset.CONTROL_CARD),
                        Triple(s.appearance.androidWidgetPinSquare, s.appearance.androidWidgetPinSquareNote, WidgetSizePreset.SQUARE_TILE),
                    )
                    TargetedSettingsSection(s.appearance.androidWidgetSection, targetSettingId) {
                        androidWidgetPins.forEachIndexed { idx, (title, note, preset) ->
                            item { index, total ->
                                SettingsClickItem(
                                    title = title,
                                    subtitle = note,
                                    modifier = targetModifier(if (idx == 0) "appearance_android_widget_pin" else null),
                                    onClick = {
                                        val ok = WidgetPlatformControl.requestPinAndroidWidget(preset)
                                        UiEvents.notify(
                                            if (ok) s.appearance.androidWidgetPinRequested else s.appearance.androidWidgetPinUnsupported,
                                        )
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                        }
                    }
                    SettingsNote(s.appearance.androidWidgetPinNote)
                }

                // 4. 播放界面与歌词选项（Android 端及桌面手机预览模式展示手机播放器样式与偏好）
                if (isMobileLike) {
                    val mobilePlayerConfig by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
                    val styleIndex = when (mobilePlayerConfig.style) {
                        MobilePlayerStyle.Minimal -> 0
                        MobilePlayerStyle.Expressive -> 1
                    }
                    SettingsSection(s.appearance.sectionMobile) {
                        SettingsSegmentedItem(
                            title = s.appearance.playerStyle,
                            modifier = Modifier.settingsSearchTarget("appearance_modern_mobile_player", targetSettingId),
                            subtitle = s.appearance.playerStyleNote,
                            options = listOf(
                                s.appearance.playerStyleStandard,
                                s.appearance.playerStyleExpressive,
                            ),
                            selectedIndex = styleIndex,
                            onSelect = { index ->
                                AppModel.setMobilePlayerStyle(
                                    if (index == 0) MobilePlayerStyle.Minimal else MobilePlayerStyle.Expressive,
                                )
                            },
                            index = 0,
                            total = 2,
                        )
                        SettingsClickItem(
                            title = s.appearance.mobilePreferences,
                            subtitle = s.appearance.mobilePreferencesNote,
                            icon = Icons.Filled.Tune,
                            showChevron = true,
                            index = 1,
                            total = 2,
                            modifier = Modifier.settingsSearchTarget("appearance_mobile_player_layout", targetSettingId),
                            onClick = { navigator.push(AppRoute.MobilePlayerSettings()) },
                        )
                    }
                } else {
                    val desktopPlayerVolumeVisible by AppModel.desktopPlayerVolumeVisibleFlow.collectAsState()
                    SettingsSection(s.appearance.desktopPlayerControls) {
                        SettingsSwitchItem(
                            title = s.appearance.desktopPlayerVolume,
                            subtitle = s.appearance.desktopPlayerVolumeNote,
                            checked = desktopPlayerVolumeVisible,
                            onCheckedChange = AppModel::setDesktopPlayerVolumeVisible,
                            modifier = Modifier.settingsSearchTarget("appearance_desktop_player_volume", targetSettingId),
                            index = 0,
                            total = 1,
                        )
                    }
                    PlayerLyricsPresentationSection(
                        targetSettingId = targetSettingId,
                        onNavigateLyricsPlugin = { navigator.push(AppRoute.LyricsPluginSettings) },
                    )
                }

                // 5. 字库与字体圆滑度（已收敛至 FontPacksSection）
                FontPacksSection(targetSettingId = targetSettingId)

                if (!isAndroid && AppVersion.isDesktopRunOrDebug) {
                    SettingsSection(s.appearance.sectionPreview) {
                        SettingsSwitchItem(
                            title = s.appearance.mobilePreview,
                            modifier = Modifier.settingsSearchTarget("appearance_mobile_preview", targetSettingId),
                            subtitle = if (DesktopShell.isMobileMode) {
                                s.appearance.mobilePreviewOn
                            } else {
                                s.appearance.mobilePreviewOff
                            },
                            icon = Icons.Filled.PhoneAndroid,
                            checked = DesktopShell.isMobileMode,
                            onCheckedChange = { DesktopShell.isMobileMode = it },
                            index = 0,
                            total = 1,
                        )
                    }
                }

                if (!isTabletLayout()) {
                    NavigationSettingsSections(targetSettingId)
                }
            }
        }
    }
}

@Composable
private fun rememberCustomBackgroundPicker(
    customBgEnabled: Boolean,
    appliesToTarget: Boolean,
    onEnableTargetScope: () -> Unit,
    onSavePath: (String) -> Unit,
): () -> Unit {
    val s = cpStrings()
    val scope = rememberCoroutineScope()
    return rememberImagePicker { picked ->
        if (picked.isNullOrBlank()) return@rememberImagePicker
        scope.launch {
            val loaded = CustomBackgroundImageCache.load(picked)
            if (loaded != null) {
                onSavePath(picked)
                if (!appliesToTarget) onEnableTargetScope()
                if (!customBgEnabled) AppModel.setCustomBackgroundEnabled(true)
            } else {
                deleteManagedCustomBackgroundFile(picked)
                UiEvents.notify(s.appearance.customBackgroundImageLoadFailed)
            }
        }
    }
}

@Composable
private fun CustomBackgroundSection(targetSettingId: String?) {
    val s = cpStrings()
    val customBgEnabled by AppModel.customBackgroundEnabledFlow.collectAsState()
    val customBgScope by AppModel.customBackgroundScopeFlow.collectAsState()
    val playerBgPath by AppModel.customBackgroundPlayerImagePathFlow.collectAsState()
    val interfaceBgPath by AppModel.customBackgroundInterfaceImagePathFlow.collectAsState()
    val colorExtractScope by AppModel.customBackgroundColorExtractScopeFlow.collectAsState()
    val fluidBgFollowPlayer by AppModel.fluidBackgroundFollowPlayerFlow.collectAsState()
    val splitTuning by AppModel.customBackgroundSplitTuningFlow.collectAsState()
    val customBgDim by AppModel.customBackgroundDimFlow.collectAsState()
    val customBgBlur by AppModel.customBackgroundBlurFlow.collectAsState()
    val customBgPlayerDim by AppModel.customBackgroundPlayerDimFlow.collectAsState()
    val customBgPlayerBlur by AppModel.customBackgroundPlayerBlurFlow.collectAsState()
    val customBgGlass by AppModel.customBackgroundGlassFlow.collectAsState()

    val pickPlayerImage = rememberCustomBackgroundPicker(
        customBgEnabled = customBgEnabled,
        appliesToTarget = customBgScope.appliesToPlayer(),
        onEnableTargetScope = { AppModel.setCustomBackgroundScope(customBgScope.withPlayer(true)) },
        onSavePath = AppModel::setCustomBackgroundPlayerImagePath,
    )
    val pickInterfaceImage = rememberCustomBackgroundPicker(
        customBgEnabled = customBgEnabled,
        appliesToTarget = customBgScope.appliesToInterface(),
        onEnableTargetScope = { AppModel.setCustomBackgroundScope(customBgScope.withInterface(true)) },
        onSavePath = AppModel::setCustomBackgroundInterfaceImagePath,
    )

    val showCustomBgDetails = customBgEnabled || targetSettingId in CUSTOM_BG_CHILD_IDS
    val hasAnyScope = customBgScope.appliesToPlayer() || customBgScope.appliesToInterface()
    val showPlayerPicker = (showCustomBgDetails && customBgScope.appliesToPlayer()) ||
        targetSettingId == "appearance_custom_background_player_image"
    val showInterfacePicker = (showCustomBgDetails && customBgScope.appliesToInterface()) ||
        targetSettingId == "appearance_custom_background_interface_image"
    val showSplitTuningToggle = (showCustomBgDetails && customBgScope == CustomBackgroundScope.BOTH) ||
        targetSettingId == "appearance_custom_background_split_tuning"
    val showSplitSliders = splitTuning && customBgScope == CustomBackgroundScope.BOTH
    val showTuningItems = (showCustomBgDetails && hasAnyScope) || targetSettingId in CUSTOM_BG_TUNING_IDS

    TargetedSettingsSection(s.appearance.sectionCustomBackground, targetSettingId) {
        switchItem(
            title = s.appearance.customBackground,
            subtitle = s.appearance.customBackgroundNote,
            checked = customBgEnabled,
            onCheckedChange = AppModel::setCustomBackgroundEnabled,
            searchId = "appearance_custom_background",
        )
        if (showCustomBgDetails) {
            multiToggleItem(
                title = s.appearance.customBackgroundScope,
                subtitle = customBgScope.description(s),
                firstLabel = s.appearance.customBackgroundScopePlayer,
                firstChecked = customBgScope.appliesToPlayer(),
                onFirstChange = { AppModel.setCustomBackgroundScope(customBgScope.withPlayer(it)) },
                secondLabel = s.appearance.customBackgroundScopeInterface,
                secondChecked = customBgScope.appliesToInterface(),
                onSecondChange = { AppModel.setCustomBackgroundScope(customBgScope.withInterface(it)) },
                searchId = "appearance_custom_background_scope",
                enabled = customBgEnabled,
            )
        }
        if (showPlayerPicker) {
            item { index, total ->
                CustomBackgroundImageRow(
                    title = s.appearance.customBackgroundPlayerImage,
                    imagePath = playerBgPath,
                    otherImagePath = interfaceBgPath,
                    enabled = customBgEnabled && customBgScope.appliesToPlayer(),
                    onPick = pickPlayerImage,
                    onClear = { AppModel.setCustomBackgroundPlayerImagePath(null) },
                    syncFromOtherLabel = s.appearance.customBackgroundSyncFromInterface,
                    onSyncFromOther = { AppModel.setCustomBackgroundPlayerImagePath(it) },
                    modifier = targetModifier("appearance_custom_background_player_image"),
                    index = index,
                    total = total,
                )
            }
        }
        if (showInterfacePicker) {
            item { index, total ->
                CustomBackgroundImageRow(
                    title = s.appearance.customBackgroundInterfaceImage,
                    imagePath = interfaceBgPath,
                    otherImagePath = playerBgPath,
                    enabled = customBgEnabled && customBgScope.appliesToInterface(),
                    onPick = pickInterfaceImage,
                    onClear = { AppModel.setCustomBackgroundInterfaceImagePath(null) },
                    syncFromOtherLabel = s.appearance.customBackgroundSyncFromPlayer,
                    onSyncFromOther = { AppModel.setCustomBackgroundInterfaceImagePath(it) },
                    modifier = targetModifier("appearance_custom_background_interface_image"),
                    index = index,
                    total = total,
                )
            }
        }
        if (showTuningItems) {
            multiToggleItem(
                title = s.appearance.customBackgroundColorExtract,
                subtitle = colorExtractScope.colorExtractDescription(s),
                firstLabel = s.appearance.customBackgroundColorExtractPlayer,
                firstChecked = colorExtractScope.appliesToPlayer(),
                onFirstChange = { AppModel.setCustomBackgroundColorExtractScope(colorExtractScope.withPlayer(it)) },
                secondLabel = s.appearance.customBackgroundColorExtractInterface,
                secondChecked = colorExtractScope.appliesToInterface(),
                onSecondChange = { AppModel.setCustomBackgroundColorExtractScope(colorExtractScope.withInterface(it)) },
                searchId = "appearance_custom_background_color_extract",
                enabled = customBgEnabled,
            )
            switchItem(
                title = s.appearance.fluidBackgroundFollowPlayer,
                subtitle = s.appearance.fluidBackgroundFollowPlayerNote,
                checked = fluidBgFollowPlayer,
                onCheckedChange = AppModel::setFluidBackgroundFollowPlayer,
                searchId = "appearance_custom_background_fluid_follow_player",
                enabled = customBgEnabled,
            )
            if (showSplitTuningToggle) {
                switchItem(
                    title = s.appearance.customBackgroundSplitTuning,
                    subtitle = s.appearance.customBackgroundSplitTuningNote,
                    checked = splitTuning,
                    onCheckedChange = AppModel::setCustomBackgroundSplitTuning,
                    searchId = "appearance_custom_background_split_tuning",
                    enabled = customBgEnabled,
                )
            }
            if (showSplitSliders) {
                bgSliderItem(
                    title = s.appearance.customBackgroundPlayerDim,
                    subtitle = s.appearance.customBackgroundDimNote,
                    value = customBgPlayerDim,
                    onValueChange = AppModel::previewCustomBackgroundPlayerDim,
                    onFinish = { AppModel.setCustomBackgroundPlayerDim(AppModel.customBackgroundPlayerDimFlow.value) },
                    enabled = customBgEnabled,
                    searchId = "appearance_custom_background_dim",
                )
                bgSliderItem(
                    title = s.appearance.customBackgroundPlayerBlur,
                    subtitle = s.appearance.customBackgroundBlurNote,
                    value = customBgPlayerBlur,
                    onValueChange = AppModel::previewCustomBackgroundPlayerBlur,
                    onFinish = { AppModel.setCustomBackgroundPlayerBlur(AppModel.customBackgroundPlayerBlurFlow.value) },
                    enabled = customBgEnabled,
                    searchId = "appearance_custom_background_blur",
                )
                bgSliderItem(
                    title = s.appearance.customBackgroundInterfaceDim,
                    subtitle = s.appearance.customBackgroundDimNote,
                    value = customBgDim,
                    onValueChange = AppModel::previewCustomBackgroundDim,
                    onFinish = { AppModel.setCustomBackgroundDim(AppModel.customBackgroundDimFlow.value) },
                    enabled = customBgEnabled,
                )
                bgSliderItem(
                    title = s.appearance.customBackgroundInterfaceBlur,
                    subtitle = s.appearance.customBackgroundBlurNote,
                    value = customBgBlur,
                    onValueChange = AppModel::previewCustomBackgroundBlur,
                    onFinish = { AppModel.setCustomBackgroundBlur(AppModel.customBackgroundBlurFlow.value) },
                    enabled = customBgEnabled,
                )
            } else {
                bgSliderItem(
                    title = s.appearance.customBackgroundDim,
                    subtitle = s.appearance.customBackgroundDimNote,
                    value = customBgDim,
                    onValueChange = AppModel::previewCustomBackgroundDim,
                    onFinish = { AppModel.setCustomBackgroundDim(AppModel.customBackgroundDimFlow.value) },
                    enabled = customBgEnabled,
                    searchId = "appearance_custom_background_dim",
                )
                bgSliderItem(
                    title = s.appearance.customBackgroundBlur,
                    subtitle = s.appearance.customBackgroundBlurNote,
                    value = customBgBlur,
                    onValueChange = AppModel::previewCustomBackgroundBlur,
                    onFinish = { AppModel.setCustomBackgroundBlur(AppModel.customBackgroundBlurFlow.value) },
                    enabled = customBgEnabled,
                    searchId = "appearance_custom_background_blur",
                )
            }
            if ((showCustomBgDetails && customBgScope.appliesToInterface()) ||
                targetSettingId == "appearance_custom_background_glass"
            ) {
                switchItem(
                    title = s.appearance.customBackgroundGlass,
                    subtitle = s.appearance.customBackgroundGlassNote,
                    checked = customBgGlass,
                    onCheckedChange = AppModel::setCustomBackgroundGlass,
                    searchId = "appearance_custom_background_glass",
                    enabled = customBgEnabled && customBgScope.appliesToInterface(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FixedColorPresetRow(
    selectedPresetId: String,
    onSelectPreset: (String) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    index: Int,
    total: Int,
) {
    val s = cpStrings()
    val currentPreset = remember(selectedPresetId) {
        findFixedThemeColorPreset(selectedPresetId)
    }
    SettingsOptionBlockItem(
        title = s.appearance.fixedColorPreset,
        subtitle = "${currentPreset.label(s)} · ${s.appearance.fixedColorPresetNote}",
        index = index,
        total = total,
        modifier = modifier,
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FixedThemeColorPresets.forEach { preset ->
                val selected = preset.id == currentPreset.id
                val swatchColor = if (enabled) preset.color else preset.color.copy(alpha = 0.4f)
                val checkTint = if (preset.color.luminance() > 0.45f) {
                    MaterialTheme.colorScheme.scrim
                } else {
                    Color.White
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                            shape = CircleShape,
                        )
                        .clickable(
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelectPreset(preset.id) },
                        ),
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = preset.label(s),
                            tint = checkTint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomBackgroundImageRow(
    title: String,
    imagePath: String?,
    otherImagePath: String?,
    enabled: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
    syncFromOtherLabel: String,
    onSyncFromOther: (String) -> Unit,
    modifier: Modifier = Modifier,
    index: Int,
    total: Int,
) {
    val s = cpStrings()
    val hasImage = !imagePath.isNullOrBlank()
    val canSync = !otherImagePath.isNullOrBlank() && otherImagePath != imagePath
    val previewBitmap = rememberCustomBackgroundBitmap(
        enabled = hasImage,
        imagePath = imagePath,
    )
    SettingsClickItem(
        title = title,
        subtitle = if (hasImage) {
            s.appearance.customBackgroundImageSelected(
                extractCustomBackgroundFileName(imagePath.orEmpty()),
            )
        } else {
            s.appearance.customBackgroundImageEmpty
        },
        icon = if (previewBitmap == null) Icons.Filled.PhotoLibrary else null,
        leadingContent = previewBitmap?.let { bmp ->
            {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(36.dp).clip(MaterialTheme.shapes.small),
                )
            }
        },
        trailingContent = if (hasImage || canSync) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (canSync) {
                        IconButton(
                            enabled = enabled,
                            onClick = { onSyncFromOther(otherImagePath.orEmpty()) },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = syncFromOtherLabel,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (hasImage) {
                        IconButton(
                            enabled = enabled,
                            onClick = onClear,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = s.appearance.customBackgroundImageClear,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        } else null,
        showChevron = !hasImage && !canSync,
        enabled = enabled,
        mergeSemantics = !hasImage && !canSync,
        onClick = onPick,
        modifier = modifier,
        index = index,
        total = total,
    )
}
