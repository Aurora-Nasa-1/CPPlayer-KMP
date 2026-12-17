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
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import cp.player.app.ui.component.CpAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.displayName
import cp.player.app.i18n.displayNote
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CustomBackgroundImageCache
import cp.player.app.ui.component.CustomCapacityDialog
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsConfirmItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsToggleOption
import cp.player.app.ui.component.SettingsMultiToggleItem
import cp.player.app.ui.component.SettingsOptionBlockItem
import cp.player.app.ui.component.extractCustomBackgroundFileName
import cp.player.app.ui.component.isTabletLayout
import cp.player.app.ui.component.rememberCustomBackgroundBitmap
import cp.player.app.ui.component.settingsSearchTarget
import cp.player.app.ui.model.SONG_CACHE_CAPACITY_OPTIONS
import cp.player.app.ui.model.StorageSettingsModel
import cp.player.app.ui.model.isCustomSongCacheCapacity
import cp.player.app.ui.model.songCacheCapacityIndex
import cp.player.app.ui.util.formatBytes
import cp.player.app.ui.theme.ColorSource
import cp.player.app.ui.theme.CustomBackgroundScope
import cp.player.app.ui.theme.FixedThemeColorPresets
import cp.player.app.ui.theme.FluidBackgroundStyle
import cp.player.app.ui.theme.PlayerCoverScope
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.colorExtractDescription
import cp.player.app.ui.theme.description
import cp.player.app.ui.theme.displayName
import cp.player.app.ui.theme.isPlatformColorSourceAvailable
import cp.player.app.ui.util.UiEvents
import cp.player.app.widget.WidgetPlatformControl
import cp.player.app.widget.WidgetSizePreset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
        val bottomBarAutoHide by AppModel.bottomBarAutoHideFlow.collectAsState()
        val bottomBarStyle by AppModel.bottomBarStyleFlow.collectAsState()
        val bottomBarCompact by AppModel.bottomBarCompactFlow.collectAsState()
        var bottomBarCornerDraft by remember { mutableFloatStateOf(32f) }
        val bottomBarCornerRadius by AppModel.bottomBarCornerRadiusFlow.collectAsState()
        val miniPlayerFloating by AppModel.miniPlayerFloatingFlow.collectAsState()
        val predictiveBackEnabled by AppModel.predictiveBackEnabledFlow.collectAsState()
        val smartScrollFeatureEnabled by cp.player.core.flags.FeatureFlags.observe(
            cp.player.core.flags.FeatureFlag.SMART_SCROLL_RETURN,
        ).collectAsState()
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
            val modeStr = themeMode.displayName(s)
            s.appearance.themeSummary(modeStr, colorSource.displayName(s), pureBlack)
        }

        val availableSources = remember(platformAvailable) {
            ColorSource.entries.filter { it != ColorSource.PLATFORM || platformAvailable }
        }

        val body: @Composable (Modifier) -> Unit = { pageModifier ->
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
                SettingsDynamicSection(s.appearance.sectionLook) {
                    item { index, total ->
                        SettingsSegmentedItem(
                            title = s.appearance.themeMode,
                            subtitle = themeMode.displayName(s),
                            options = ThemeMode.entries.map { it.displayName(s) },
                            selectedIndex = ThemeMode.entries.indexOf(themeMode).coerceAtLeast(0),
                            onSelect = { indexSelected ->
                                ThemeMode.entries.getOrNull(indexSelected)?.let(AppModel::setThemeMode)
                            },
                            modifier = Modifier.settingsSearchTarget("appearance_theme_mode", targetSettingId),
                            index = index,
                            total = total,
                        )
                    }
                    if (showPureBlack) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.pureBlack,
                                subtitle = s.appearance.pureBlackNote,
                                checked = pureBlack,
                                onCheckedChange = AppModel::setPureBlack,
                                modifier = Modifier.settingsSearchTarget("appearance_pure_black", targetSettingId),
                                index = index,
                                total = total,
                            )
                        }
                    }
                    item { index, total ->
                        SettingsSegmentedItem(
                            title = s.appearance.colorSource,
                            subtitle = colorSource.description(s, platformAvailable),
                            options = availableSources.map { it.displayName(s) },
                            selectedIndex = availableSources.indexOf(colorSource).coerceAtLeast(0),
                            onSelect = { indexSelected ->
                                availableSources.getOrNull(indexSelected)?.let(AppModel::setColorSource)
                            },
                            modifier = Modifier.settingsSearchTarget("appearance_color_source", targetSettingId),
                            index = index,
                            total = total,
                        )
                    }
                    if (colorSource == ColorSource.FIXED || targetSettingId == "appearance_fixed_color_preset") {
                        item { index, total ->
                            FixedColorPresetRow(
                                selectedPresetId = fixedColorPresetId,
                                onSelectPreset = AppModel::setFixedColorPresetId,
                                enabled = colorSource == ColorSource.FIXED,
                                modifier = Modifier.settingsSearchTarget("appearance_fixed_color_preset", targetSettingId),
                                index = index,
                                total = total,
                            )
                        }
                    }
                    item { index, total ->
                        val scopeSummary = remember(playerCoverScope, colorSource, s) {
                            if (colorSource == ColorSource.COVER) {
                                "${playerCoverScope.description(s)} · ${s.appearance.playerCoverScopeGlobalHint}"
                            } else {
                                playerCoverScope.description(s)
                            }
                        }
                        SettingsMultiToggleItem(
                            title = s.appearance.playerCoverScope,
                            subtitle = scopeSummary,
                            options = listOf(
                                SettingsToggleOption(
                                    label = s.appearance.playerCoverScopeMiniTarget,
                                    checked = playerCoverScope.appliesToMini(),
                                    onCheckedChange = { enabled ->
                                        AppModel.setPlayerCoverScope(playerCoverScope.withMini(enabled))
                                    },
                                ),
                                SettingsToggleOption(
                                    label = s.appearance.playerCoverScopeFullTarget,
                                    checked = playerCoverScope.appliesToFull(),
                                    onCheckedChange = { enabled ->
                                        AppModel.setPlayerCoverScope(playerCoverScope.withFull(enabled))
                                    },
                                ),
                            ),
                            modifier = Modifier.settingsSearchTarget("appearance_player_cover_scope", targetSettingId),
                            index = index,
                            total = total,
                        )
                    }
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
                val isAndroid = cp.player.app.platform.isAndroidPlatform()
                val showAutoHideBottomBar = isAndroid || cp.player.app.ui.util.DesktopShell.isMobileMode
                val showMiniPlayerFloating = !isTabletLayout()
                val fluidSubIds = setOf(
                    "appearance_fluid_background_style",
                    "appearance_fluid_background_fps",
                    "appearance_fluid_background_dark_overlay",
                )
                val showFluidDetails = (fluidBackground && !customPlayerBgActive) ||
                    targetSettingId in fluidSubIds
                val showFluidDarkOverlay = (showFluidDetails && themeMode != ThemeMode.LIGHT) ||
                    targetSettingId == "appearance_fluid_background_dark_overlay"
                SettingsDynamicSection(s.appearance.sectionMotion) {
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.appearance.coverFlight,
                            modifier = Modifier.settingsSearchTarget("appearance_cover_flight", targetSettingId),
                            subtitle = s.appearance.coverFlightNote,
                            checked = coverFlightAnimation,
                            onCheckedChange = AppModel::setCoverFlightAnimation,
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.appearance.fluidBackground,
                            modifier = Modifier.settingsSearchTarget("appearance_fluid_background", targetSettingId),
                            subtitle = if (customPlayerBgActive) {
                                s.appearance.fluidBackgroundCustomOverrideNote
                            } else {
                                s.appearance.fluidBackgroundNote
                            },
                            checked = fluidBackground,
                            onCheckedChange = AppModel::setFluidBackground,
                            index = index,
                            total = total,
                        )
                    }
                    if (showFluidDetails) {
                        item { index, total ->
                            SettingsSegmentedItem(
                                title = s.appearance.fluidBackgroundStyle,
                                modifier = Modifier.settingsSearchTarget("appearance_fluid_background_style", targetSettingId),
                                subtitle = s.appearance.fluidBackgroundStyleNote,
                                options = listOf(s.appearance.fluidBackgroundStyleClassic, s.appearance.fluidBackgroundStyleFrosted),
                                selectedIndex = FluidBackgroundStyle.entries.indexOf(fluidBackgroundStyle),
                                onSelect = { indexSelected ->
                                    FluidBackgroundStyle.entries.getOrNull(indexSelected)?.let(AppModel::setFluidBackgroundStyle)
                                },
                                enabled = fluidBackground,
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSegmentedItem(
                                title = s.appearance.fluidBackgroundFps,
                                modifier = Modifier.settingsSearchTarget("appearance_fluid_background_fps", targetSettingId),
                                subtitle = s.appearance.fluidBackgroundFpsNote,
                                options = fluidFpsOptions.map { "$it FPS" },
                                selectedIndex = fluidFpsOptions.indexOf(fluidBackgroundFps).coerceAtLeast(0),
                                onSelect = { indexSelected ->
                                    fluidFpsOptions.getOrNull(indexSelected)?.let(AppModel::setFluidBackgroundFps)
                                },
                                enabled = fluidBackground,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (showFluidDarkOverlay) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.fluidBackgroundDarkOverlay,
                                modifier = Modifier.settingsSearchTarget("appearance_fluid_background_dark_overlay", targetSettingId),
                                subtitle = s.appearance.fluidBackgroundDarkOverlayNote,
                                checked = fluidBackgroundDarkOverlay,
                                onCheckedChange = AppModel::setFluidBackgroundDarkOverlay,
                                enabled = fluidBackground,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (showAutoHideBottomBar) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.autoHideBottomBar,
                                modifier = Modifier.settingsSearchTarget("appearance_auto_hide_bottom_bar", targetSettingId),
                                subtitle = s.appearance.autoHideBottomBarNote,
                                checked = bottomBarAutoHide,
                                onCheckedChange = AppModel::setBottomBarAutoHide,
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSegmentedItem(
                                title = s.appearance.bottomBarStyle,
                                modifier = Modifier.settingsSearchTarget("appearance_bottom_bar_style", targetSettingId),
                                subtitle = s.appearance.bottomBarStyleNote,
                                options = listOf(
                                    s.appearance.bottomBarStyleDefault,
                                    s.appearance.bottomBarStyleFullWidth,
                                ),
                                selectedIndex = cp.player.app.ui.theme.BottomBarStyle.entries.indexOf(bottomBarStyle),
                                onSelect = { indexSelected ->
                                    cp.player.app.ui.theme.BottomBarStyle.entries.getOrNull(indexSelected)?.let(AppModel::setBottomBarStyle)
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.bottomBarCompact,
                                modifier = Modifier.settingsSearchTarget("appearance_bottom_bar_compact", targetSettingId),
                                subtitle = s.appearance.bottomBarCompactNote,
                                checked = bottomBarCompact,
                                onCheckedChange = AppModel::setBottomBarCompact,
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            LaunchedEffect(bottomBarCornerRadius) {
                                bottomBarCornerDraft = bottomBarCornerRadius.toFloat()
                            }
                            SettingsSliderItem(
                                title = s.appearance.bottomBarCorner,
                                modifier = Modifier.settingsSearchTarget("appearance_bottom_bar_corner", targetSettingId),
                                subtitle = s.appearance.bottomBarCornerNote,
                                value = bottomBarCornerDraft,
                                onValueChange = { bottomBarCornerDraft = it },
                                onValueChangeFinished = {
                                    AppModel.setBottomBarCornerRadius(bottomBarCornerDraft.roundToInt())
                                },
                                valueRange = cp.player.app.ui.theme.MIN_BOTTOM_BAR_CORNER_RADIUS.toFloat()..cp.player.app.ui.theme.MAX_BOTTOM_BAR_CORNER_RADIUS.toFloat(),
                                steps = (cp.player.app.ui.theme.MAX_BOTTOM_BAR_CORNER_RADIUS - cp.player.app.ui.theme.MIN_BOTTOM_BAR_CORNER_RADIUS - 1).coerceAtLeast(0),
                                valueLabel = s.appearance.bottomBarCornerValue(bottomBarCornerDraft.roundToInt()),
                                enabled = bottomBarStyle != cp.player.app.ui.theme.BottomBarStyle.FULL_WIDTH,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (showMiniPlayerFloating) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.miniPlayerFloating,
                                modifier = Modifier.settingsSearchTarget("appearance_mini_player_floating", targetSettingId),
                                subtitle = s.appearance.miniPlayerFloatingNote,
                                checked = miniPlayerFloating,
                                onCheckedChange = AppModel::setMiniPlayerFloating,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (isAndroid) {
                        val predictiveBackSupported = cp.player.app.platform.isPredictiveBackSupported()
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.predictiveBack,
                                modifier = Modifier.settingsSearchTarget("appearance_predictive_back", targetSettingId),
                                subtitle = if (predictiveBackSupported) {
                                    s.appearance.predictiveBackNote
                                } else {
                                    s.appearance.predictiveBackUnsupportedNote
                                },
                                checked = predictiveBackEnabled && predictiveBackSupported,
                                enabled = predictiveBackSupported,
                                onCheckedChange = AppModel::setPredictiveBackEnabled,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (smartScrollFeatureEnabled) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.rememberScrollPosition,
                                modifier = Modifier.settingsSearchTarget("appearance_remember_scroll_position", targetSettingId),
                                subtitle = s.appearance.rememberScrollPositionNote,
                                checked = rememberScrollPosition,
                                onCheckedChange = AppModel::setRememberPageScrollPosition,
                                index = index,
                                total = total,
                            )
                        }
                        if (rememberScrollPosition || targetSettingId == "appearance_smart_return_prediction") {
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.appearance.smartReturnPrediction,
                                    modifier = Modifier.settingsSearchTarget("appearance_smart_return_prediction", targetSettingId),
                                    subtitle = s.appearance.smartReturnPredictionNote,
                                    checked = smartReturnPrediction,
                                    enabled = rememberScrollPosition,
                                    onCheckedChange = AppModel::setSmartReturnPrediction,
                                    index = index,
                                    total = total,
                                )
                            }
                        }
                    }
                }

                // 3. 内容与列表呈现
                val songSwipeActions by AppModel.songItemSwipeActionsFlow.collectAsState()
                val playlistFastScrollbar by AppModel.playlistFastScrollbarFlow.collectAsState()
                val playlistDoubleClickToPlay by AppModel.desktopPlaylistDoubleClickFlow.collectAsState()
                val showSwipeSetting = isAndroid || cp.player.app.ui.util.DesktopShell.isMobileMode
                val showDesktopDoubleClickSetting = (!isAndroid && !cp.player.app.ui.util.DesktopShell.isMobileMode) ||
                    targetSettingId == "appearance_playlist_double_click"
                SettingsDynamicSection(s.appearance.sectionContent) {
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.appearance.showSongAlbum,
                            modifier = Modifier.settingsSearchTarget("appearance_show_song_album", targetSettingId),
                            subtitle = s.appearance.showSongAlbumNote,
                            checked = showSongAlbum,
                            onCheckedChange = AppModel::setShowSongAlbum,
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.appearance.playlistFastScrollbar,
                            modifier = Modifier.settingsSearchTarget("appearance_playlist_fast_scrollbar", targetSettingId),
                            subtitle = s.appearance.playlistFastScrollbarNote,
                            checked = playlistFastScrollbar,
                            onCheckedChange = AppModel::setPlaylistFastScrollbar,
                            index = index,
                            total = total,
                        )
                    }
                    if (showSwipeSetting) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.songSwipeActions,
                                modifier = Modifier.settingsSearchTarget("appearance_song_swipe_actions", targetSettingId),
                                subtitle = s.appearance.songSwipeActionsNote,
                                checked = songSwipeActions,
                                onCheckedChange = AppModel::setSongItemSwipeActions,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (showDesktopDoubleClickSetting) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.playlistDoubleClickToPlay,
                                modifier = Modifier.settingsSearchTarget("appearance_playlist_double_click", targetSettingId),
                                subtitle = s.appearance.playlistDoubleClickToPlayNote,
                                checked = playlistDoubleClickToPlay,
                                onCheckedChange = AppModel::setDesktopPlaylistDoubleClick,
                                index = index,
                                total = total,
                            )
                        }
                    }
                }

                // 3.5 跨平台 M3E 小组件
                if (WidgetPlatformControl.isDesktopWidgetSupported) {
                    val widgetVisible by WidgetPlatformControl.isDesktopWidgetVisible.collectAsState()
                    val widgetPreset by WidgetPlatformControl.desktopWidgetPreset.collectAsState()
                    val widgetOnTop by WidgetPlatformControl.desktopWidgetAlwaysOnTop.collectAsState()
                    SettingsDynamicSection(s.appearance.desktopWidgetSection) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.desktopWidgetTitle,
                                modifier = Modifier.settingsSearchTarget("appearance_desktop_widget", targetSettingId),
                                subtitle = s.appearance.desktopWidgetNote,
                                checked = widgetVisible,
                                onCheckedChange = WidgetPlatformControl::setDesktopWidgetVisible,
                                index = index,
                                total = total,
                            )
                        }
                        if (widgetVisible ||
                            targetSettingId == "appearance_desktop_widget_preset" ||
                            targetSettingId == "appearance_desktop_widget_pin"
                        ) {
                            item { index, total ->
                                SettingsSegmentedItem(
                                    title = s.appearance.desktopWidgetPreset,
                                    modifier = Modifier.settingsSearchTarget("appearance_desktop_widget_preset", targetSettingId),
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
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsSwitchItem(
                                    title = s.appearance.desktopWidgetAlwaysOnTop,
                                    modifier = Modifier.settingsSearchTarget("appearance_desktop_widget_pin", targetSettingId),
                                    subtitle = s.appearance.desktopWidgetAlwaysOnTopNote,
                                    checked = widgetOnTop,
                                    onCheckedChange = WidgetPlatformControl::setDesktopWidgetAlwaysOnTop,
                                    index = index,
                                    total = total,
                                )
                            }
                        }
                    }
                } else if (isAndroid) {
                    SettingsDynamicSection(s.appearance.androidWidgetSection) {
                        item { index, total ->
                            SettingsClickItem(
                                title = s.appearance.androidWidgetPinBar,
                                modifier = Modifier.settingsSearchTarget("appearance_android_widget_pin", targetSettingId),
                                subtitle = s.appearance.androidWidgetPinBarNote,
                                onClick = {
                                    val ok = WidgetPlatformControl.requestPinAndroidWidget(WidgetSizePreset.COMPACT_BAR)
                                    UiEvents.notify(
                                        if (ok) s.appearance.androidWidgetPinRequested else s.appearance.androidWidgetPinUnsupported,
                                    )
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsClickItem(
                                title = s.appearance.androidWidgetPinCard,
                                subtitle = s.appearance.androidWidgetPinCardNote,
                                onClick = {
                                    val ok = WidgetPlatformControl.requestPinAndroidWidget(WidgetSizePreset.CONTROL_CARD)
                                    UiEvents.notify(
                                        if (ok) s.appearance.androidWidgetPinRequested else s.appearance.androidWidgetPinUnsupported,
                                    )
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsClickItem(
                                title = s.appearance.androidWidgetPinSquare,
                                subtitle = s.appearance.androidWidgetPinSquareNote,
                                onClick = {
                                    val ok = WidgetPlatformControl.requestPinAndroidWidget(WidgetSizePreset.SQUARE_TILE)
                                    UiEvents.notify(
                                        if (ok) s.appearance.androidWidgetPinRequested else s.appearance.androidWidgetPinUnsupported,
                                    )
                                },
                                index = index,
                                total = total,
                            )
                        }
                    }
                    SettingsNote(s.appearance.androidWidgetPinNote)
                }

                // 4. 播放界面与歌词选项（Android 端及桌面手机预览模式展示手机播放器样式与偏好）
                if (isAndroid || cp.player.app.ui.util.DesktopShell.isMobileMode) {
                    val mobilePlayerConfig by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
                    val styleIndex = when (mobilePlayerConfig.style) {
                        cp.player.app.ui.model.MobilePlayerStyle.Minimal -> 0
                        cp.player.app.ui.model.MobilePlayerStyle.Expressive -> 1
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
                                    when (index) {
                                        0 -> cp.player.app.ui.model.MobilePlayerStyle.Minimal
                                        else -> cp.player.app.ui.model.MobilePlayerStyle.Expressive
                                    },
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

                if (!cp.player.app.platform.isAndroidPlatform() && cp.player.app.version.AppVersion.isDesktopRunOrDebug) {
                    SettingsSection(s.appearance.sectionPreview) {
                        SettingsSwitchItem(
                            title = s.appearance.mobilePreview,
                            modifier = Modifier.settingsSearchTarget("appearance_mobile_preview", targetSettingId),
                            subtitle = if (cp.player.app.ui.util.DesktopShell.isMobileMode) {
                                s.appearance.mobilePreviewOn
                            } else {
                                s.appearance.mobilePreviewOff
                            },
                            icon = Icons.Filled.PhoneAndroid,
                            checked = cp.player.app.ui.util.DesktopShell.isMobileMode,
                            onCheckedChange = { cp.player.app.ui.util.DesktopShell.isMobileMode = it },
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

        CpRouteScaffold(
            title = s.appearance.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier -> body(pageModifier) }
    }
}

@Composable
private fun CustomBackgroundSection(targetSettingId: String?) {
    val s = cpStrings()
    val scope = rememberCoroutineScope()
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

    val pickPlayerImage = cp.player.app.platform.rememberImagePicker { picked ->
        if (picked.isNullOrBlank()) return@rememberImagePicker
        scope.launch {
            val loaded = CustomBackgroundImageCache.load(picked)
            if (loaded != null) {
                AppModel.setCustomBackgroundPlayerImagePath(picked)
                if (!customBgScope.appliesToPlayer()) {
                    AppModel.setCustomBackgroundScope(customBgScope.withPlayer(true))
                }
                if (!customBgEnabled) AppModel.setCustomBackgroundEnabled(true)
            } else {
                cp.player.app.platform.deleteManagedCustomBackgroundFile(picked)
                UiEvents.notify(s.appearance.customBackgroundImageLoadFailed)
            }
        }
    }
    val pickInterfaceImage = cp.player.app.platform.rememberImagePicker { picked ->
        if (picked.isNullOrBlank()) return@rememberImagePicker
        scope.launch {
            val loaded = CustomBackgroundImageCache.load(picked)
            if (loaded != null) {
                AppModel.setCustomBackgroundInterfaceImagePath(picked)
                if (!customBgScope.appliesToInterface()) {
                    AppModel.setCustomBackgroundScope(customBgScope.withInterface(true))
                }
                if (!customBgEnabled) AppModel.setCustomBackgroundEnabled(true)
            } else {
                cp.player.app.platform.deleteManagedCustomBackgroundFile(picked)
                UiEvents.notify(s.appearance.customBackgroundImageLoadFailed)
            }
        }
    }

    val customBgChildIds = setOf(
        "appearance_custom_background_scope",
        "appearance_custom_background_player_image",
        "appearance_custom_background_interface_image",
        "appearance_custom_background_color_extract",
        "appearance_custom_background_fluid_follow_player",
        "appearance_custom_background_split_tuning",
        "appearance_custom_background_dim",
        "appearance_custom_background_blur",
        "appearance_custom_background_glass",
    )
    val showCustomBgDetails = customBgEnabled || targetSettingId in customBgChildIds
    val hasAnyScope = customBgScope.appliesToPlayer() || customBgScope.appliesToInterface()
    val showPlayerPicker = (showCustomBgDetails && customBgScope.appliesToPlayer()) ||
        targetSettingId == "appearance_custom_background_player_image"
    val showInterfacePicker = (showCustomBgDetails && customBgScope.appliesToInterface()) ||
        targetSettingId == "appearance_custom_background_interface_image"
    val showSplitTuningToggle = (showCustomBgDetails && customBgScope == CustomBackgroundScope.BOTH) ||
        targetSettingId == "appearance_custom_background_split_tuning"
    val showSplitSliders = splitTuning && customBgScope == CustomBackgroundScope.BOTH
    val showTuningItems = (showCustomBgDetails && hasAnyScope) ||
        targetSettingId in setOf(
            "appearance_custom_background_color_extract",
            "appearance_custom_background_fluid_follow_player",
            "appearance_custom_background_split_tuning",
            "appearance_custom_background_dim",
            "appearance_custom_background_blur",
            "appearance_custom_background_glass",
        )

    SettingsDynamicSection(s.appearance.sectionCustomBackground) {
        item { index, total ->
            SettingsSwitchItem(
                title = s.appearance.customBackground,
                subtitle = s.appearance.customBackgroundNote,
                checked = customBgEnabled,
                onCheckedChange = AppModel::setCustomBackgroundEnabled,
                modifier = Modifier.settingsSearchTarget("appearance_custom_background", targetSettingId),
                index = index,
                total = total,
            )
        }
        if (showCustomBgDetails) {
            item { index, total ->
                SettingsMultiToggleItem(
                    title = s.appearance.customBackgroundScope,
                    subtitle = customBgScope.description(s),
                    options = listOf(
                        SettingsToggleOption(
                            label = s.appearance.customBackgroundScopePlayer,
                            checked = customBgScope.appliesToPlayer(),
                            onCheckedChange = { enabled ->
                                AppModel.setCustomBackgroundScope(customBgScope.withPlayer(enabled))
                            },
                        ),
                        SettingsToggleOption(
                            label = s.appearance.customBackgroundScopeInterface,
                            checked = customBgScope.appliesToInterface(),
                            onCheckedChange = { enabled ->
                                AppModel.setCustomBackgroundScope(customBgScope.withInterface(enabled))
                            },
                        ),
                    ),
                    enabled = customBgEnabled,
                    modifier = Modifier.settingsSearchTarget("appearance_custom_background_scope", targetSettingId),
                    index = index,
                    total = total,
                )
            }
        }
        if (showPlayerPicker) {
            item { index, total ->
                val canSyncFromInterface = !interfaceBgPath.isNullOrBlank() && interfaceBgPath != playerBgPath
                CustomBackgroundImageRow(
                    title = s.appearance.customBackgroundPlayerImage,
                    imagePath = playerBgPath,
                    enabled = customBgEnabled && customBgScope.appliesToPlayer(),
                    onPick = pickPlayerImage,
                    onClear = { AppModel.setCustomBackgroundPlayerImagePath(null) },
                    syncFromOtherLabel = if (canSyncFromInterface) s.appearance.customBackgroundSyncFromInterface else null,
                    onSyncFromOther = if (canSyncFromInterface) {
                        { AppModel.setCustomBackgroundPlayerImagePath(interfaceBgPath) }
                    } else null,
                    modifier = Modifier.settingsSearchTarget("appearance_custom_background_player_image", targetSettingId),
                    index = index,
                    total = total,
                )
            }
        }
        if (showInterfacePicker) {
            item { index, total ->
                val canSyncFromPlayer = !playerBgPath.isNullOrBlank() && playerBgPath != interfaceBgPath
                CustomBackgroundImageRow(
                    title = s.appearance.customBackgroundInterfaceImage,
                    imagePath = interfaceBgPath,
                    enabled = customBgEnabled && customBgScope.appliesToInterface(),
                    onPick = pickInterfaceImage,
                    onClear = { AppModel.setCustomBackgroundInterfaceImagePath(null) },
                    syncFromOtherLabel = if (canSyncFromPlayer) s.appearance.customBackgroundSyncFromPlayer else null,
                    onSyncFromOther = if (canSyncFromPlayer) {
                        { AppModel.setCustomBackgroundInterfaceImagePath(playerBgPath) }
                    } else null,
                    modifier = Modifier.settingsSearchTarget("appearance_custom_background_interface_image", targetSettingId),
                    index = index,
                    total = total,
                )
            }
        }
        if (showTuningItems) {
            item { index, total ->
                val extractOptions = listOf(
                    SettingsToggleOption(
                        label = s.appearance.customBackgroundColorExtractPlayer,
                        checked = colorExtractScope.appliesToPlayer(),
                        onCheckedChange = { enabled ->
                            AppModel.setCustomBackgroundColorExtractScope(colorExtractScope.withPlayer(enabled))
                        },
                    ),
                    SettingsToggleOption(
                        label = s.appearance.customBackgroundColorExtractInterface,
                        checked = colorExtractScope.appliesToInterface(),
                        onCheckedChange = { enabled ->
                            AppModel.setCustomBackgroundColorExtractScope(colorExtractScope.withInterface(enabled))
                        },
                    ),
                )
                SettingsMultiToggleItem(
                    title = s.appearance.customBackgroundColorExtract,
                    subtitle = colorExtractScope.colorExtractDescription(s),
                    options = extractOptions,
                    enabled = customBgEnabled,
                    modifier = Modifier.settingsSearchTarget("appearance_custom_background_color_extract", targetSettingId),
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSwitchItem(
                    title = s.appearance.fluidBackgroundFollowPlayer,
                    subtitle = s.appearance.fluidBackgroundFollowPlayerNote,
                    checked = fluidBgFollowPlayer,
                    onCheckedChange = AppModel::setFluidBackgroundFollowPlayer,
                    enabled = customBgEnabled,
                    modifier = Modifier.settingsSearchTarget(
                        "appearance_custom_background_fluid_follow_player",
                        targetSettingId,
                    ),
                    index = index,
                    total = total,
                )
            }
            if (showSplitTuningToggle) {
                item { index, total ->
                    SettingsSwitchItem(
                        title = s.appearance.customBackgroundSplitTuning,
                        subtitle = s.appearance.customBackgroundSplitTuningNote,
                        checked = splitTuning,
                        onCheckedChange = AppModel::setCustomBackgroundSplitTuning,
                        enabled = customBgEnabled,
                        modifier = Modifier.settingsSearchTarget("appearance_custom_background_split_tuning", targetSettingId),
                        index = index,
                        total = total,
                    )
                }
            }
            if (showSplitSliders) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.appearance.customBackgroundPlayerDim,
                        subtitle = s.appearance.customBackgroundDimNote,
                        value = customBgPlayerDim,
                        onValueChange = AppModel::previewCustomBackgroundPlayerDim,
                        onValueChangeFinished = {
                            AppModel.setCustomBackgroundPlayerDim(AppModel.customBackgroundPlayerDimFlow.value)
                        },
                        valueRange = 0f..1f,
                        valueLabel = s.appearance.customBackgroundPercent((customBgPlayerDim * 100f).roundToInt().coerceIn(0, 100)),
                        enabled = customBgEnabled,
                        modifier = Modifier.settingsSearchTarget("appearance_custom_background_dim", targetSettingId),
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.appearance.customBackgroundPlayerBlur,
                        subtitle = s.appearance.customBackgroundBlurNote,
                        value = customBgPlayerBlur,
                        onValueChange = AppModel::previewCustomBackgroundPlayerBlur,
                        onValueChangeFinished = {
                            AppModel.setCustomBackgroundPlayerBlur(AppModel.customBackgroundPlayerBlurFlow.value)
                        },
                        valueRange = 0f..1f,
                        valueLabel = s.appearance.customBackgroundPercent((customBgPlayerBlur * 100f).roundToInt().coerceIn(0, 100)),
                        enabled = customBgEnabled,
                        modifier = Modifier.settingsSearchTarget("appearance_custom_background_blur", targetSettingId),
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.appearance.customBackgroundInterfaceDim,
                        subtitle = s.appearance.customBackgroundDimNote,
                        value = customBgDim,
                        onValueChange = AppModel::previewCustomBackgroundDim,
                        onValueChangeFinished = {
                            AppModel.setCustomBackgroundDim(AppModel.customBackgroundDimFlow.value)
                        },
                        valueRange = 0f..1f,
                        valueLabel = s.appearance.customBackgroundPercent((customBgDim * 100f).roundToInt().coerceIn(0, 100)),
                        enabled = customBgEnabled,
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.appearance.customBackgroundInterfaceBlur,
                        subtitle = s.appearance.customBackgroundBlurNote,
                        value = customBgBlur,
                        onValueChange = AppModel::previewCustomBackgroundBlur,
                        onValueChangeFinished = {
                            AppModel.setCustomBackgroundBlur(AppModel.customBackgroundBlurFlow.value)
                        },
                        valueRange = 0f..1f,
                        valueLabel = s.appearance.customBackgroundPercent((customBgBlur * 100f).roundToInt().coerceIn(0, 100)),
                        enabled = customBgEnabled,
                        index = index,
                        total = total,
                    )
                }
            } else {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.appearance.customBackgroundDim,
                        subtitle = s.appearance.customBackgroundDimNote,
                        value = customBgDim,
                        onValueChange = AppModel::previewCustomBackgroundDim,
                        onValueChangeFinished = {
                            AppModel.setCustomBackgroundDim(AppModel.customBackgroundDimFlow.value)
                        },
                        valueRange = 0f..1f,
                        valueLabel = s.appearance.customBackgroundPercent((customBgDim * 100f).roundToInt().coerceIn(0, 100)),
                        enabled = customBgEnabled,
                        modifier = Modifier.settingsSearchTarget("appearance_custom_background_dim", targetSettingId),
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.appearance.customBackgroundBlur,
                        subtitle = s.appearance.customBackgroundBlurNote,
                        value = customBgBlur,
                        onValueChange = AppModel::previewCustomBackgroundBlur,
                        onValueChangeFinished = {
                            AppModel.setCustomBackgroundBlur(AppModel.customBackgroundBlurFlow.value)
                        },
                        valueRange = 0f..1f,
                        valueLabel = s.appearance.customBackgroundPercent((customBgBlur * 100f).roundToInt().coerceIn(0, 100)),
                        enabled = customBgEnabled,
                        modifier = Modifier.settingsSearchTarget("appearance_custom_background_blur", targetSettingId),
                        index = index,
                        total = total,
                    )
                }
            }
            if ((showCustomBgDetails && customBgScope.appliesToInterface()) ||
                targetSettingId == "appearance_custom_background_glass"
            ) {
                item { index, total ->
                    SettingsSwitchItem(
                        title = s.appearance.customBackgroundGlass,
                        subtitle = s.appearance.customBackgroundGlassNote,
                        checked = customBgGlass,
                        onCheckedChange = AppModel::setCustomBackgroundGlass,
                        enabled = customBgEnabled && customBgScope.appliesToInterface(),
                        modifier = Modifier.settingsSearchTarget("appearance_custom_background_glass", targetSettingId),
                        index = index,
                        total = total,
                    )
                }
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
        cp.player.app.ui.theme.findFixedThemeColorPreset(selectedPresetId)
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
                    androidx.compose.ui.graphics.Color.White
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .then(
                            if (selected) {
                                Modifier.border(
                                    width = 2.5.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape,
                                )
                            } else {
                                Modifier.border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape,
                                )
                            },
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
    enabled: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
    syncFromOtherLabel: String? = null,
    onSyncFromOther: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    index: Int,
    total: Int,
) {
    val s = cpStrings()
    val hasImage = !imagePath.isNullOrBlank()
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
        trailingContent = if (hasImage || (syncFromOtherLabel != null && onSyncFromOther != null)) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (syncFromOtherLabel != null && onSyncFromOther != null) {
                        IconButton(
                            enabled = enabled,
                            onClick = onSyncFromOther,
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
        showChevron = !hasImage && syncFromOtherLabel == null,
        enabled = enabled,
        mergeSemantics = !hasImage && syncFromOtherLabel == null,
        onClick = onPick,
        modifier = modifier,
        index = index,
        total = total,
    )
}

/**
 * 下载与存储（存储管理页）。
 *
 * ### 与初版的差异
 *
 * 初版只有「改下载目录 + 清缓存」两个动作，用户看不到任何数字 —— 「存储管理」名不副实。
 * 现在补上：
 *
 * 1. **下载区给出体量与条数**：已下载音乐一行显示「N 首 · 共 X」，点进去是下载管理页
 *    （那里能删文件）；占用数字取媒体库登记值，不做全盘扫描。
 * 2. **歌曲缓存区（桌面）**：无损流落盘是**磁盘占用最大的一块**（上限 2 GiB），
 *    此前既看不到也删不掉。现在给出「N 首 · 共 X / 上限 Y」，并区分三档清理力度 ——
 *    进明细页逐首删、清 30 天未播放、清空全部。后两者都要二次确认。
 * 3. **接口缓存区**：元数据的读透缓存，此前只有登出会清。补上条数与本次会话命中率，
 *    以及清理入口。命中率是这一层唯一能被用户看见的健康指标（它要么白占内存、
 *    要么令人「数据不更新」，两种毛病都只能靠计数发现）。
 * 4. **图片缓存区先给数字再给动作**：清理按钮的反馈带「释放了多少」（清理前后各读一次）。
 * 5. **桌面端可直达目录**：下载目录与缓存目录都能一键在文件管理器中打开。
 * 6. **失败不再谎报成功**：打开目录失败、删除失败、缓存清理失败都有对应提示。
 *
 * ### 一条贯穿全页的原则
 *
 * **「清理缓存」绝不删「已下载的音乐」**：前者是播放的副作用、可被 LRU 淘汰，
 * 后者是用户显式下载的资产。两者都是磁盘上的音频文件，用户极易混淆，
 * 因此每个清理动作的副标题与确认文案里都写死了这一句。
 */
class StorageSettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        // pageModel 是 RoutePage 的扩展函数，只能在 Content() 里调用（见 AGENTS.md）。
        val model = pageModel { StorageSettingsModel() }
        StorageSettingsContent(
            model = model,
            onBack = { navigator.pop() },
            onOpenDownloads = { navigator.push(AppRoute.Downloads()) },
            onOpenSongCache = { navigator.push(AppRoute.SongCache) },
        )
    }
}

@Composable
private fun StorageSettingsContent(
    model: StorageSettingsModel,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSongCache: () -> Unit,
) {
    val state by model.state.collectAsState()
    val s = cpStrings()
    val downloadDir by AppModel.downloadDirFlow.collectAsState()
    val isAndroid = cp.player.app.platform.isAndroidPlatform()
    val pickDownloadDir = cp.player.app.platform.rememberDirectoryPicker { path ->
        if (!path.isNullOrBlank()) {
            AppModel.setDownloadDir(path)
            UiEvents.notify(s.storage.dirUpdated)
        }
    }
    var showCustomCapacityDialog by remember { mutableStateOf(false) }
    var pendingMigratePath by remember { mutableStateOf<String?>(null) }
    val pickCacheDir = cp.player.app.platform.rememberDirectoryPicker { path ->
        if (!path.isNullOrBlank()) {
            pendingMigratePath = path
        }
    }
    // 从歌曲缓存明细页删完条目回来时，本页的数字必须是新的 ——
    // 回到这一页会重新进入组合，这个 effect 因此会重跑。
    LaunchedEffect(Unit) { model.refreshSongCache() }

    val body: @Composable (Modifier) -> Unit = { pageModifier ->
        SettingsPage(pageModifier) {
            // ---- 下载区：桌面 3 行（下载音乐 / 目录 / 打开目录），Android 2 行 ----
            val downloadRows = if (isAndroid) 2 else 3
            SettingsSection(s.storage.sectionDownload) {
                SettingsClickItem(
                    title = s.storage.downloadedMusic,
                    subtitle = when {
                        state.downloadedCount == 0 -> s.storage.downloadedMusicEmpty
                        else -> s.storage.downloadedMusicSummary(
                            state.downloadedCount,
                            formatBytes(state.downloadedBytes),
                        )
                    },
                    index = 0,
                    total = downloadRows,
                    icon = Icons.Filled.MusicNote,
                    onClick = onOpenDownloads,
                )
                SettingsClickItem(
                    title = s.storage.downloadDir,
                    subtitle = if (isAndroid) {
                        s.storage.downloadDirAndroid
                    } else {
                        downloadDir.ifBlank { s.storage.downloadDirDefault }
                    },
                    index = 1,
                    total = downloadRows,
                    icon = Icons.Filled.FolderOpen,
                    onClick = if (isAndroid) null else ({ pickDownloadDir() }),
                )
                if (!isAndroid) {
                    SettingsClickItem(
                        title = s.storage.openDir,
                        subtitle = s.storage.openDirNote,
                        index = 2,
                        total = downloadRows,
                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                        onClick = {
                            val target = downloadDir
                            val ok = target.isNotBlank() &&
                                cp.player.app.platform.openInFileManager(target)
                            if (!ok) {
                                UiEvents.notify(
                                    s.storage.openDirFailed(
                                        target.ifBlank { s.storage.dirUnset },
                                    ),
                                )
                            }
                        },
                    )
                }
            }

            // ---- 歌曲缓存区：无损流落盘（桌面）与 ExoPlayer 磁盘流缓存（安卓） ----
            if (state.songCacheSupported) {
                // 行数是**算出来的**而不是写死的：清空之后两个清理动作会消失，
                // 写死会让分段卡片的末段圆角落到一个不存在的行上（首/末段判据按
                // index/total 算，见 LegacyListItem.segmentCorners）。
                val hasSongCache = state.songCacheEntries > 0
                val songCacheRows = 3 + (if (hasSongCache) 2 else 0) + (if (state.isRelocationSupported) 1 else 0) + (if (isAndroid) 0 else 1)
                var rowIndex = 0
                SettingsSection(s.storage.sectionSongCache) {
                    SettingsClickItem(
                        title = s.storage.cachedSongs,
                        subtitle = when {
                            !hasSongCache -> s.storage.cachedSongsEmpty
                            else -> s.storage.cachedSongsSummary(
                                state.songCacheEntries,
                                formatBytes(state.songCacheBytes),
                                formatBytes(state.songCacheCapacityBytes),
                            )
                        },
                        index = rowIndex++,
                        total = songCacheRows,
                        icon = Icons.Filled.MusicNote,
                        onClick = onOpenSongCache,
                    )
                    // 离散预设档位（1G/2G/4G/8G）
                    SettingsSegmentedItem(
                        title = s.storage.cacheCapacity,
                        subtitle = if (isCustomSongCacheCapacity(state.songCacheCapacityBytes)) {
                            s.storage.customCapacitySubtitle(formatBytes(state.songCacheCapacityBytes))
                        } else {
                            s.storage.cacheCapacityNote
                        },
                        options = SONG_CACHE_CAPACITY_OPTIONS.map { it.second },
                        selectedIndex = songCacheCapacityIndex(state.songCacheCapacityBytes),
                        onSelect = { i ->
                            SONG_CACHE_CAPACITY_OPTIONS.getOrNull(i)?.let { model.setSongCacheCapacity(it.first) }
                        },
                        index = rowIndex++,
                        total = songCacheRows,
                        icon = Icons.Filled.Storage,
                    )
                    // 自定义上限输入
                    SettingsClickItem(
                        title = s.storage.customCapacity,
                        subtitle = if (isCustomSongCacheCapacity(state.songCacheCapacityBytes)) {
                            s.storage.customCapacitySubtitle(formatBytes(state.songCacheCapacityBytes))
                        } else {
                            s.storage.customCapacityCurrent(formatBytes(state.songCacheCapacityBytes))
                        },
                        index = rowIndex++,
                        total = songCacheRows,
                        icon = Icons.Filled.Edit,
                        onClick = { showCustomCapacityDialog = true },
                    )
                    // 没有缓存时**不渲染**这两个动作：`SettingsConfirmItem` 即使在
                    // enabled=false 时也仍然铺着 errorContainer，一行「看起来能点、
                    // 点了没反应」的红色按钮比没有这一行更糟。
                    if (hasSongCache) {
                        SettingsButtonItem(
                            text = s.storage.clearStaleCache,
                            subtitle = s.storage.clearStaleCacheNote,
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.Filled.CleaningServices,
                            onClick = { model.clearSongCacheOlderThan(30) },
                        )
                        SettingsConfirmItem(
                            title = s.storage.clearSongCache,
                            subtitle = s.storage.clearSongCacheNote,
                            confirmTitle = s.storage.clearSongCacheConfirmTitle,
                            confirmMessage = s.storage.clearSongCacheConfirmMessage(
                                state.songCacheEntries,
                                formatBytes(state.songCacheBytes),
                            ),
                            onConfirm = { model.clearSongCache() },
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.Filled.DeleteSweep,
                        )
                    }
                    if (state.isRelocationSupported) {
                        SettingsClickItem(
                            title = s.storage.migrateCacheDir,
                            subtitle = state.songCacheDirPath ?: s.storage.migrateCacheDirNote,
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.AutoMirrored.Filled.DriveFileMove,
                            onClick = { pickCacheDir() },
                        )
                    }
                    if (!isAndroid) {
                        SettingsClickItem(
                            title = s.storage.openCacheDir,
                            subtitle = s.storage.openCacheDirNote,
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            onClick = {
                                val target = AppModel.backend.songCache.cacheDirPath()
                                val ok = !target.isNullOrBlank() &&
                                    cp.player.app.platform.openInFileManager(target)
                                if (!ok) UiEvents.notify(s.storage.openCacheDirFailed)
                            },
                        )
                    }
                }
            }

            // ---- 图片缓存区 ----
            SettingsSection(s.storage.sectionImageCache) {
                SettingsClickItem(
                    title = s.storage.imageCache,
                    subtitle = when {
                        state.imageCacheBytes < 0 -> s.storage.imageCacheMeasuring
                        else -> s.storage.imageCacheUsage(formatBytes(state.imageCacheBytes))
                    },
                    index = 0,
                    total = 2,
                    icon = Icons.Filled.PhotoLibrary,
                    onClick = null,
                )
                SettingsButtonItem(
                    text = s.storage.clearImageCache,
                    subtitle = s.storage.clearImageCacheNote,
                    index = 1,
                    total = 2,
                    icon = Icons.Filled.CleaningServices,
                    onClick = { model.clearImageCache() },
                )
            }

            SettingsNote(if (isAndroid) s.storage.noteAndroid else s.storage.noteDesktop)
        }
    }

    CpRouteScaffold(
        title = s.storage.screenTitle,
        onBack = onBack,
    ) { pageModifier -> body(pageModifier) }

    if (showCustomCapacityDialog) {
        CustomCapacityDialog(
            currentCapacityBytes = state.songCacheCapacityBytes,
            onConfirm = { bytes -> model.setSongCacheCapacity(bytes) },
            onDismiss = { showCustomCapacityDialog = false },
        )
    }

    pendingMigratePath?.let { targetPath ->
        CpAlertDialog(
            onDismissRequest = { pendingMigratePath = null },
            title = {
                CpText(
                    s.storage.migrateCacheDirConfirmTitle,
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                CpText(
                    s.storage.migrateCacheDirConfirmMessage(targetPath),
                    style = MaterialTheme.typography.bodyMedium,
                    // 文案第二行才是**目标路径**：默认 maxLines = 1 时用户根本看不到
                    // 自己要迁去哪儿，只能盲点确认。
                    maxLines = Int.MAX_VALUE,
                )
            },
            confirmButton = {
                Button(
                    shape = MaterialTheme.shapes.large,
                    onClick = {
                        model.migrateCacheDir(targetPath)
                        pendingMigratePath = null
                    },
                ) {
                    CpText(s.storage.confirmMigrate)
                }
            },
            dismissButton = {
                TextButton(
                    shape = MaterialTheme.shapes.large,
                    onClick = { pendingMigratePath = null },
                ) {
                    CpText(s.common.dismiss)
                }
            },
        )
    }
}
