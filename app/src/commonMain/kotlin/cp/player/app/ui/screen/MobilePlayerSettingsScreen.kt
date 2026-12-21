package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.LyricsAlignmentMode
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpCoverShapeGrid
import cp.player.app.ui.component.CpPlayerStylePreviewPair
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsOptionBlockItem
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.settingsSearchTarget
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.CoverShapeMode
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.util.DesktopShell
import kotlin.math.roundToInt

/**
 * 播放器设置：简约（仿 AM）与表现力（M3E）共用同一份偏好。
 *
 * 歌词设置（翻译 / 注音 / 分词 / 逐字 / 来源）与 M3E 表现力开关（三段横滑 / 波浪进度条 /
 * 封面裁剪）集中于此。
 */
class MobilePlayerSettingsScreen(private val targetSettingId: String? = null) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val haptics = LocalCpHaptics.current
        val s = cpStrings()
        val config by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
        val showMiniPlayerLyrics by AppModel.showMiniPlayerLyricsFlow.collectAsState()
        val showRuby by AppModel.showRubyLyricsFlow.collectAsState()
        val wordSeg by AppModel.lyricsWordSegmentationFlow.collectAsState()
        val smartKaraoke by AppModel.smartKaraokeLrcFlow.collectAsState()
        var draggingTimeout by remember { mutableIntStateOf(-1) }
        val timeout = if (draggingTimeout >= 0) draggingTimeout else config.lyricsImmersiveTimeoutSeconds

        CpRouteScaffold(title = s.appearance.playerSettingsTitle, onBack = { navigator.pop() }) { modifier ->
            SettingsPage(modifier) {
                val isAndroid = isAndroidPlatform()
                val showMobileStyles = isAndroid || DesktopShell.isMobileMode
                if (showMobileStyles) {
                    val isExpressive = config.style == MobilePlayerStyle.Expressive
                    val styleTitle = when (config.style) {
                        MobilePlayerStyle.Minimal -> s.appearance.playerStyleStandard
                        MobilePlayerStyle.Expressive -> s.appearance.playerStyleExpressive
                    }
                    val styleNote = when (config.style) {
                        MobilePlayerStyle.Minimal -> s.appearance.playerStyleStandardNote
                        MobilePlayerStyle.Expressive -> s.appearance.playerStyleExpressiveNote
                    }
                    val styleIndex = when (config.style) {
                        MobilePlayerStyle.Minimal -> 0
                        MobilePlayerStyle.Expressive -> 1
                    }
                    SettingsHeroCard(
                        title = styleTitle,
                        subtitle = styleNote,
                        icon = Icons.Filled.Tune,
                        badgeText = s.appearance.playerSettingsHeroNote,
                    )

                    CpPlayerStylePreviewPair(
                        classicLabel = s.appearance.playerStyleStandard,
                        boldLabel = s.appearance.playerStyleExpressive,
                        isBoldSelected = isExpressive,
                        onSelectClassic = {
                            haptics.perform(CpHaptic.Tick)
                            AppModel.setMobilePlayerStyle(MobilePlayerStyle.Minimal)
                        },
                        onSelectBold = {
                            haptics.perform(CpHaptic.Tick)
                            AppModel.setMobilePlayerStyle(MobilePlayerStyle.Expressive)
                        },
                        shapeIndex = config.coverFixedShapeIndex,
                    )

                    SettingsSection(s.appearance.playerStyle) {
                        SettingsSegmentedItem(
                            title = s.appearance.playerStyle,
                            subtitle = styleNote,
                            options = listOf(
                                s.appearance.playerStyleStandard,
                                s.appearance.playerStyleExpressive,
                            ),
                            selectedIndex = styleIndex,
                            onSelect = { index ->
                                haptics.perform(CpHaptic.Tick)
                                AppModel.setMobilePlayerStyle(
                                    when (index) {
                                        0 -> MobilePlayerStyle.Minimal
                                        else -> MobilePlayerStyle.Expressive
                                    },
                                )
                            },
                            index = 0,
                            total = 1,
                            modifier = Modifier.settingsSearchTarget(
                                "appearance_modern_mobile_player",
                                targetSettingId,
                            ),
                        )
                    }
                }

                SettingsSection(
                    title = s.appearance.playerCoverAndSeekSection,
                    animateSize = true,
                ) {
                    val isExpressive = config.style == MobilePlayerStyle.Expressive
                    val sectionTotal = if (showMobileStyles) 3 else 2
                    var rowIndex = 0
                    if (showMobileStyles) {
                        SettingsSwitchItem(
                            title = s.appearance.playerThreePaneLayout,
                            subtitle = if (isExpressive) {
                                s.appearance.playerThreePaneLayoutNote
                            } else {
                                s.appearance.playerThreePaneLayoutDisabledNote
                            },
                            icon = Icons.Filled.Swipe,
                            checked = config.threePaneEnabled,
                            enabled = isExpressive,
                            onCheckedChange = { checked ->
                                haptics.perform(CpHaptic.Tick)
                                AppModel.updateMobilePlayerCustomConfig { it.copy(threePaneEnabled = checked) }
                            },
                            index = rowIndex++,
                            total = sectionTotal,
                            modifier = Modifier.settingsSearchTarget(
                                "mobile_player_three_pane",
                                targetSettingId,
                            ),
                        )
                    }
                    SettingsSwitchItem(
                        title = s.appearance.playerWavySeekBar,
                        subtitle = s.appearance.playerWavySeekBarNote,
                        icon = Icons.Filled.GraphicEq,
                        checked = config.useWavySeekBar,
                        onCheckedChange = { checked ->
                            haptics.perform(CpHaptic.Tick)
                            AppModel.updateMobilePlayerCustomConfig { it.copy(useWavySeekBar = checked) }
                        },
                        index = rowIndex++,
                        total = sectionTotal,
                        modifier = Modifier.settingsSearchTarget(
                            "mobile_player_wavy_seekbar",
                            targetSettingId,
                        ),
                    )
                    SettingsOptionBlockItem(
                        title = s.appearance.playerArtworkShapeMode,
                        subtitle = s.appearance.playerArtworkShapeModeNote,
                        index = rowIndex,
                        total = sectionTotal,
                    ) {
                        val modeLabels = listOf(
                            s.appearance.playerArtworkShapePerSong,
                            s.appearance.playerArtworkShapeFixed,
                            s.appearance.playerArtworkShapeCycle,
                        )
                        CpConnectedChoice(
                            selectedIndex = config.coverShapeMode.ordinal,
                            labels = modeLabels,
                            onSelect = { idx ->
                                haptics.perform(CpHaptic.Tick)
                                AppModel.updateMobilePlayerCustomConfig {
                                    it.copy(coverShapeMode = CoverShapeMode.entries[idx])
                                }
                            },
                        )
                        if (config.coverShapeMode == CoverShapeMode.Fixed) {
                            CpCoverShapeGrid(
                                selectedIndex = config.coverFixedShapeIndex,
                                onSelect = { shapeIdx ->
                                    haptics.perform(CpHaptic.Tick)
                                    AppModel.updateMobilePlayerCustomConfig {
                                        it.copy(coverFixedShapeIndex = shapeIdx)
                                    }
                                },
                            )
                        }
                    }
                }

                PlayerLyricsPresentationSection(
                    targetSettingId = targetSettingId,
                    onNavigateLyricsPlugin = { navigator.push(AppRoute.LyricsPluginSettings) },
                )

                if (isAndroid) {
                    val showImmersiveTimeout = config.lyricsImmersiveEnabled ||
                        targetSettingId == "mobile_player_lyrics_timeout"
                    SettingsDynamicSection(s.appearance.playerLyricsImmersive) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.appearance.playerLyricsImmersiveToggle,
                                subtitle = s.appearance.playerLyricsImmersiveNote,
                                icon = Icons.Filled.Fullscreen,
                                checked = config.lyricsImmersiveEnabled,
                                onCheckedChange = { checked ->
                                    haptics.perform(CpHaptic.Tick)
                                    AppModel.updateMobilePlayerCustomConfig {
                                        it.copy(lyricsImmersiveEnabled = checked)
                                    }
                                },
                                index = index,
                                total = total,
                                modifier = Modifier.settingsSearchTarget(
                                    "mobile_player_lyrics_immersive",
                                    targetSettingId,
                                ),
                            )
                        }
                        if (showImmersiveTimeout) {
                            item { index, total ->
                                SettingsSliderItem(
                                    title = s.appearance.playerLyricsImmersiveTimeout,
                                    subtitle = s.appearance.playerLyricsImmersiveTimeoutNote,
                                    value = timeout.toFloat(),
                                    onValueChange = { draggingTimeout = it.roundToInt() },
                                    onValueChangeFinished = {
                                        AppModel.updateMobilePlayerCustomConfig {
                                            it.copy(lyricsImmersiveTimeoutSeconds = timeout.coerceIn(2, 15))
                                        }
                                        draggingTimeout = -1
                                    },
                                    valueRange = 2f..15f,
                                    steps = 12,
                                    valueLabel = s.appearance.playerLyricsImmersiveSeconds(timeout),
                                    enabled = config.lyricsImmersiveEnabled,
                                    index = index,
                                    total = total,
                                    modifier = Modifier.settingsSearchTarget(
                                        "mobile_player_lyrics_timeout",
                                        targetSettingId,
                                    ),
                                )
                            }
                        }
                    }
                }

                SettingsSection(s.appearance.playerResetSection) {
                    SettingsButtonItem(
                        text = s.appearance.playerReset,
                        subtitle = s.appearance.playerResetNote,
                        icon = Icons.Filled.Refresh,
                        onClick = {
                            haptics.perform(CpHaptic.Confirm)
                            AppModel.resetMobilePlayerCustomConfig()
                        },
                        index = 0,
                        total = 1,
                        modifier = Modifier.settingsSearchTarget("mobile_player_reset", targetSettingId),
                    )
                }
            }
        }
    }
}

/**
 * 歌词呈现设置分区：全平台通用（桌面端与移动端共享）。
 */
@Composable
fun PlayerLyricsPresentationSection(
    targetSettingId: String? = null,
    onNavigateLyricsPlugin: () -> Unit,
) {
    val s = cpStrings()
    val config by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
    val showMiniPlayerLyrics by AppModel.showMiniPlayerLyricsFlow.collectAsState()
    val showRuby by AppModel.showRubyLyricsFlow.collectAsState()
    val showRomanization by AppModel.showRomanizationLyricsFlow.collectAsState()
    val alignmentMode by AppModel.lyricsAlignmentModeFlow.collectAsState()
    val wordSeg by AppModel.lyricsWordSegmentationFlow.collectAsState()
    val smartKaraoke by AppModel.smartKaraokeLrcFlow.collectAsState()

    SettingsSection(s.appearance.playerLyricsPresentation) {
        SettingsSwitchItem(
            title = s.appearance.playerLyricsTranslation,
            subtitle = s.appearance.playerLyricsTranslationNote,
            checked = config.showTranslation,
            onCheckedChange = { checked ->
                AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = checked) }
            },
            index = 0,
            total = 8,
            modifier = Modifier.settingsSearchTarget("mobile_player_translation", targetSettingId),
        )
        SettingsSwitchItem(
            title = s.playback.showMiniPlayerLyrics,
            subtitle = s.playback.showMiniPlayerLyricsSubtitle,
            checked = showMiniPlayerLyrics,
            onCheckedChange = { AppModel.setShowMiniPlayerLyrics(it) },
            index = 1,
            total = 8,
            modifier = Modifier.settingsSearchTarget(
                "mobile_player_lyrics_mini",
                targetSettingId,
            ),
        )
        SettingsSwitchItem(
            title = s.playback.showRubyLyrics,
            subtitle = s.playback.showRubyLyricsSubtitle,
            checked = showRuby,
            onCheckedChange = { AppModel.setShowRubyLyrics(it) },
            index = 2,
            total = 8,
            modifier = Modifier.settingsSearchTarget(
                "mobile_player_lyrics_ruby",
                targetSettingId,
            ),
        )
        SettingsSwitchItem(
            title = s.playback.showRomanizationLyrics,
            subtitle = s.playback.showRomanizationLyricsSubtitle,
            checked = showRomanization,
            onCheckedChange = { AppModel.setShowRomanizationLyrics(it) },
            index = 3,
            total = 8,
            modifier = Modifier.settingsSearchTarget(
                "mobile_player_lyrics_romanization",
                targetSettingId,
            ),
        )
        SettingsSegmentedItem(
            title = s.playback.lyricsAlignmentMode,
            subtitle = s.playback.lyricsAlignmentModeSubtitle,
            options = listOf(
                s.playback.lyricsAlignmentAuto,
                s.playback.lyricsAlignmentStart,
                s.playback.lyricsAlignmentEnd,
            ),
            selectedIndex = when (alignmentMode) {
                LyricsAlignmentMode.AUTO -> 0
                LyricsAlignmentMode.START -> 1
                LyricsAlignmentMode.END -> 2
            },
            onSelect = { index ->
                AppModel.setLyricsAlignmentMode(
                    when (index) {
                        1 -> LyricsAlignmentMode.START
                        2 -> LyricsAlignmentMode.END
                        else -> LyricsAlignmentMode.AUTO
                    },
                )
            },
            index = 4,
            total = 8,
            modifier = Modifier.settingsSearchTarget(
                "mobile_player_lyrics_alignment",
                targetSettingId,
            ),
        )
        SettingsSwitchItem(
            title = s.playback.lyricsWordSegmentation,
            subtitle = s.playback.lyricsWordSegmentationSubtitle,
            checked = wordSeg,
            onCheckedChange = { AppModel.setLyricsWordSegmentation(it) },
            index = 5,
            total = 8,
            modifier = Modifier.settingsSearchTarget(
                "mobile_player_lyrics_segmentation",
                targetSettingId,
            ),
        )
        SettingsSwitchItem(
            title = s.playback.smartKaraokeLrc,
            subtitle = s.playback.smartKaraokeLrcSubtitle,
            checked = smartKaraoke,
            onCheckedChange = { AppModel.setSmartKaraokeLrc(it) },
            index = 6,
            total = 8,
            modifier = Modifier.settingsSearchTarget(
                "mobile_player_lyrics_karaoke",
                targetSettingId,
            ),
        )
        SettingsClickItem(
            title = s.playback.lyricsSource,
            subtitle = s.playback.lyricsSourceNote,
            icon = Icons.Filled.Lyrics,
            index = 7,
            total = 8,
            onClick = onNavigateLyricsPlugin,
            showChevron = true,
            modifier = Modifier.settingsSearchTarget(
                "mobile_player_lyrics_source",
                targetSettingId,
            ),
        )
    }
}
