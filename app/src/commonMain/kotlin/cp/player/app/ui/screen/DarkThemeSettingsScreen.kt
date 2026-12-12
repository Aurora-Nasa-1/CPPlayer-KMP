package cp.player.app.ui.screen

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsMultiToggleItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsToggleOption
import cp.player.app.ui.component.settingsRowHighlightContent
import cp.player.app.ui.theme.ColorSource
import cp.player.app.ui.theme.CpPaletteStyle
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.description
import cp.player.app.ui.theme.displayName
import cp.player.app.ui.theme.isPlatformColorSourceAvailable
import cp.player.app.ui.navigation.LocalAppNavigator

/**
 * 贴合原生 Android 16「深色主题与色彩」的二级设置页面。
 *
 * 具有：
 * - 外观模式（跟随系统 / 浅色 / 深色）单选层级
 * - AMOLED 纯黑极致省电与对比度增强开关
 * - Android Material You (Monet) 动态壁纸与封面取色配置
 */
class DarkThemeSettingsScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val themeMode by AppModel.themeModeFlow.collectAsState()
        val pureBlack by AppModel.pureBlackFlow.collectAsState()
        val colorSource by AppModel.colorSourceFlow.collectAsState()
        val paletteStyle by AppModel.paletteStyleFlow.collectAsState()
        val fixedColorPresetId by AppModel.fixedColorPresetIdFlow.collectAsState()
        val playerCoverScope by AppModel.playerCoverScopeFlow.collectAsState()
        val isDark = LocalIsDarkTheme.current
        val platformAvailable = isPlatformColorSourceAvailable()

        val availableSources = remember(platformAvailable) {
            ColorSource.entries.filter { it != ColorSource.PLATFORM || platformAvailable }
        }

        CpRouteScaffold(
            title = s.appearance.themeMode,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                // 1. 外观主题模式
                SettingsSection(s.appearance.themeMode) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        val selected = mode == themeMode
                        val (modeIcon, modeDesc) = when (mode) {
                            ThemeMode.SYSTEM -> Icons.Filled.Brightness4 to s.appearance.themeModeSystemNote
                            ThemeMode.LIGHT -> Icons.Filled.LightMode to s.appearance.themeModeLightNote
                            ThemeMode.DARK -> Icons.Filled.DarkMode to s.appearance.themeModeDarkNote
                        }

                        SettingsClickItem(
                            title = mode.displayName(s),
                            subtitle = modeDesc,
                            icon = modeIcon,
                            selected = selected,
                            trailingContent = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = settingsRowHighlightContent(),
                                        modifier = Modifier.padding(end = 4.dp),
                                    )
                                }
                            } else null,
                            index = index,
                            total = ThemeMode.entries.size,
                            onClick = { AppModel.setThemeMode(mode) },
                        )
                    }
                }

                // 3. 深色优化项
                SettingsSection(s.appearance.sectionDarkEnhancements) {
                    SettingsSwitchItem(
                        title = s.appearance.pureBlack,
                        subtitle = s.appearance.pureBlackNote,
                        checked = pureBlack,
                        onCheckedChange = AppModel::setPureBlack,
                        index = 0,
                        total = 1,
                    )
                }
                SettingsNote(s.appearance.pureBlackDetail)

                // 4. 色彩系统与取色来源
                val showFixedPreset = colorSource == ColorSource.FIXED
                // 调色风格行与取色来源恒定跟随（平台 Monet 时置灰 —— 那条路径带不了风格参数）
                val colorSectionTotal = if (showFixedPreset) 4 else 3
                var colorRowIndex = 0
                SettingsSection(s.appearance.colorSource) {
                    SettingsSegmentedItem(
                        title = s.appearance.colorSource,
                        subtitle = colorSource.displayName(s),
                        icon = Icons.Filled.Palette,
                        options = availableSources.map { it.displayName(s) },
                        selectedIndex = availableSources.indexOf(colorSource).coerceAtLeast(0),
                        onSelect = { index ->
                            availableSources.getOrNull(index)?.let(AppModel::setColorSource)
                        },
                        index = colorRowIndex++,
                        total = colorSectionTotal,
                    )
                    SettingsSegmentedItem(
                        title = s.appearance.paletteStyle,
                        subtitle = paletteStyle.displayName(s),
                        icon = Icons.Filled.Palette,
                        options = CpPaletteStyle.entries.map { it.displayName(s) },
                        selectedIndex = CpPaletteStyle.entries.indexOf(paletteStyle).coerceAtLeast(0),
                        onSelect = { index ->
                            CpPaletteStyle.entries.getOrNull(index)?.let(AppModel::setPaletteStyle)
                        },
                        enabled = colorSource != ColorSource.PLATFORM,
                        index = colorRowIndex++,
                        total = colorSectionTotal,
                    )
                    if (showFixedPreset) {
                        FixedColorPresetRow(
                            selectedPresetId = fixedColorPresetId,
                            onSelectPreset = AppModel::setFixedColorPresetId,
                            index = colorRowIndex++,
                            total = colorSectionTotal,
                        )
                    }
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
                        index = colorRowIndex,
                        total = colorSectionTotal,
                    )
                }
                SettingsNote(
                    colorSource.description(s, platformAvailable) +
                        "\n" + s.appearance.paletteStyleNote,
                )

            }
        }
    }
}
