package cp.player.app.ui.screen

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.ProvideIsExpanded
import cp.player.app.ui.component.SettingsMultiToggleItem
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsToggleOption
import cp.player.app.ui.component.settingsChoicesFit
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabletSettingsScreenVisualTest {

    private class MockNavigator : AppNavigator {
        override val depth: Int = 2
        override val currentKey: String? = "Settings"
        override fun push(route: AppRoute) {}
        override fun pushRoot(route: AppRoute) {}
        override fun replace(route: AppRoute) {}
        override fun replaceAll(route: AppRoute) {}
        override fun pop(): Boolean = true
        override fun popToRoot() {}
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        fontScale: Float = 1f,
        density: Float = 1f,
        desktop: Boolean = false,
        mode: ThemeMode = ThemeMode.DARK,
        language: AppLanguage = AppLanguage.ZH_HANS,
        content: @Composable () -> Unit = { SettingsScreen(embedded = false).Content() },
    ) {
        val navigator = MockNavigator()
        val scene = ImageComposeScene(
            width = (width * density).toInt(),
            height = (height * density).toInt(),
            density = Density(density, fontScale),
        ) {
            CpTheme(themeMode = mode) {
                ProvideCpStrings(language) {
                    CompositionLocalProvider(
                        LocalWindowChromeActive provides desktop,
                        LocalInspectionMode provides true,
                        LocalAppNavigator provides navigator,
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            ProvideIsExpanded { content() }
                        }
                    }
                }
            }
        }
        val png = try {
            scene.render()
            scene.render().encodeToData()?.bytes ?: error("PNG encoding failed")
        } finally {
            scene.close()
        }
        File("build/visual/m3e/$name.png").apply {
            parentFile?.mkdirs()
            writeBytes(png)
        }
        assertTrue(png.size > 10_000, "$name 预览不应为空，实际 ${png.size} bytes")
    }

    @Test
    fun `tablet settings screen renders top bar with back button in wide layout`() {
        render("tablet-settings-screen", 900, 700)
    }

    @Test
    fun `settings index adapts to the available pane and text scale`() {
        render("settings-320-large", 320, 640, fontScale = 2f, density = 2f)
        render("settings-720-short", 720, 320, fontScale = 1.25f, mode = ThemeMode.LIGHT)
        render("settings-800-desktop", 800, 600, desktop = true, language = AppLanguage.ENGLISH)
        render("settings-900-large", 900, 720, fontScale = 1.6f, language = AppLanguage.ENGLISH)
        render("settings-1440-desktop", 1440, 840, desktop = true, mode = ThemeMode.LIGHT)
        render("settings-appearance-320-large", 320, 640, fontScale = 2f) {
            AppearanceSettingsScreen().Content()
        }
    }

    @Test
    fun `long labels and switches stay usable at double text scale`() {
        var singleHeight = 0
        var multiHeight = 0
        render(
            "settings-controls-320-large", 320, 1200, fontScale = 2f, mode = ThemeMode.LIGHT,
            language = AppLanguage.ENGLISH,
        ) {
            SettingsPage(Modifier.fillMaxSize()) {
                SettingsSection("Appearance") {
                    SettingsSegmentedItem(
                        title = "Theme mode", options = listOf("Follow system", "Light", "Dark"),
                        selectedIndex = 0, onSelect = {}, index = 0, total = 4,
                        modifier = Modifier.onSizeChanged { singleHeight = it.height },
                    )
                    SettingsSwitchItem(
                        title = "Pure black", checked = true, onCheckedChange = {},
                        subtitle = "Use a black background in dark mode", index = 1, total = 4,
                    )
                    SettingsMultiToggleItem(
                        title = "Use artwork colors",
                        options = listOf(
                            SettingsToggleOption("Mini player", true) {},
                            SettingsToggleOption("Full player", false) {},
                        ),
                        index = 2, total = 4,
                        modifier = Modifier.onSizeChanged { multiHeight = it.height },
                    )
                    SettingsSliderItem(
                        title = "Text size", value = 1.5f, onValueChange = {}, valueRange = 1f..2f,
                        valueLabel = "150%", index = 3, total = 4,
                    )
                }
            }
        }
        assertTrue(singleHeight >= 3 * 48 + 48, "每个单选项均应有独立触控区，实际高度 $singleHeight")
        assertTrue(multiHeight >= 2 * 48 + 48, "每个多选项均应有独立触控区，实际高度 $multiHeight")
    }

    @Test
    fun `choice layout includes spacing and minimum touch targets`() {
        assertTrue(settingsChoicesFit(244.dp, 3, 60.dp, multiple = false))
        assertFalse(settingsChoicesFit(243.dp, 3, 60.dp, multiple = false))
        assertTrue(settingsChoicesFit(216.dp, 2, 40.dp, multiple = true))
        assertFalse(settingsChoicesFit(215.dp, 2, 40.dp, multiple = true))
        assertTrue(settingsChoicesFit(98.dp, 2, 4.dp, multiple = false))
        assertFalse(settingsChoicesFit(97.dp, 2, 4.dp, multiple = false))
        assertFalse(settingsChoicesFit(480.dp, 0, 0.dp, multiple = false))
    }
}
