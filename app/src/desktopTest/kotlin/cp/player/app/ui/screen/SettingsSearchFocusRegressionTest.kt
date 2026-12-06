package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RouteDisplay
import cp.player.app.ui.navigation.rememberPageStack
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class SettingsSearchFocusRegressionTest {

    private class FakeNavigator : AppNavigator {
        override val depth: Int = 2
        override val currentKey: String? = "Settings"
        override fun push(route: AppRoute) {}
        override fun pushRoot(route: AppRoute) {}
        override fun replace(route: AppRoute) {}
        override fun replaceAll(route: AppRoute) {}
        override fun pop(): Boolean = true
        override fun popToRoot() {}
    }

    private class TouchInputModeManager : InputModeManager {
        override val inputMode: InputMode = InputMode.Touch
        override fun requestInputMode(inputMode: InputMode): Boolean = inputMode == InputMode.Touch
    }

    @Composable
    private fun TestHost(
        widthDp: Int,
        heightDp: Int,
        touchMode: Boolean,
        content: @Composable () -> Unit,
    ) {
        CpTheme(themeMode = ThemeMode.DARK) {
            ProvideCpStrings(AppLanguage.ZH_HANS) {
                val base = LocalInputModeManager.current
                val inputModeManager = if (touchMode) TouchInputModeManager() else base
                CompositionLocalProvider(
                    LocalWindowChromeActive provides false,
                    LocalAppNavigator provides FakeNavigator(),
                    LocalInputModeManager provides inputModeManager,
                ) {
                    Surface(
                        modifier = Modifier.size(widthDp.dp, heightDp.dp),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            content()
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `narrow phone layout in touch mode does not focus settings search bar on entry`() = runComposeUiTest {
        setContent {
            TestHost(widthDp = 400, heightDp = 800, touchMode = true) {
                RouteDisplay(rememberPageStack(SettingsScreen(embedded = false), "test-settings-narrow"))
            }
        }
        waitForIdle()
        onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun `wide tablet layout in touch mode does not focus settings search bar on entry`() = runComposeUiTest {
        setContent {
            TestHost(widthDp = 1000, heightDp = 800, touchMode = true) {
                RouteDisplay(rememberPageStack(SettingsScreen(embedded = false), "test-settings-wide"))
            }
        }
        waitForIdle()
        onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun `embedded settings pane does not focus settings search bar on entry`() = runComposeUiTest {
        setContent {
            TestHost(widthDp = 1000, heightDp = 800, touchMode = true) {
                SettingsScreen(embedded = true).Content()
            }
        }
        waitForIdle()
        onNode(hasSetTextAction()).assertIsNotFocused()
    }
}
