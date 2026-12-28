package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.ProvideIsExpanded
import cp.player.app.ui.component.SettingsMultiToggleItem
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsToggleOption
import cp.player.app.ui.component.ShellTopBarHost
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.util.PageSearchFocusRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SettingsSearchFocusRegressionTest {

    private class FakeNavigator : AppNavigator {
        override val depth: Int = 2
        override val currentKey: String? = "Settings"
        var pushed: AppRoute? = null
        override fun push(route: AppRoute) { pushed = route }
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
        navigator: AppNavigator = FakeNavigator(),
        content: @Composable () -> Unit,
    ) {
        CpTheme(themeMode = ThemeMode.DARK) {
            ProvideCpStrings(AppLanguage.ZH_HANS) {
                val base = LocalInputModeManager.current
                val inputModeManager = if (touchMode) TouchInputModeManager() else base
                CompositionLocalProvider(
                    LocalWindowChromeActive provides false,
                    LocalInspectionMode provides true,
                    LocalAppNavigator provides navigator,
                    LocalInputModeManager provides inputModeManager,
                ) {
                    Surface(
                        modifier = Modifier.size(widthDp.dp, heightDp.dp),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            ProvideIsExpanded { content() }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun embeddedSettingsKeepOneSearchFieldAndQueryAcrossRotation() = runComposeUiTest {
        val host = ShellTopBarHost()
        var short by mutableStateOf(true)
        setContent {
            val window = LocalWindowInfo.current
            val height = if (short) 320 else 720
            val owner = remember {
                object : ViewModelStoreOwner {
                    override val viewModelStore = ViewModelStore()
                }
            }
            val info = remember(window, height) {
                object : WindowInfo by window {
                    override val containerSize = IntSize(630, height)
                    override val containerDpSize = DpSize(630.dp, height.dp)
                }
            }
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalWindowInfo provides info,
                LocalViewModelStoreOwner provides owner,
                LocalShellTopBarHost provides host,
            ) {
                TestHost(widthDp = 390, heightDp = height, touchMode = true) {
                    Column {
                        host.current?.searchTopBar?.invoke()
                        // 更换壳层会重建页面组合，但仍属于同一个导航条目。
                        key(short) { SettingsScreen(embedded = true).Content() }
                    }
                }
            }
        }
        waitForIdle()
        assertNull(host.current?.searchTopBar)
        val field = onNode(hasSetTextAction())
        field.assertIsNotFocused()
        val bounds = field.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.height >= 48f && bounds.bottom <= 64f, "Search and back must share one row $bounds")
        runOnIdle { assertTrue(PageSearchFocusRegistry.dispatch()) }
        field.assertIsFocused()
        field.performTextInput("audio")
        waitForIdle()
        field.assertTextContains("audio")
        short = false
        waitForIdle()
        assertNull(host.current?.searchTopBar)
        field.assertTextContains("audio")
    }

    @Test
    fun `narrow phone layout in touch mode does not focus settings search bar on entry`() = runComposeUiTest {
        setContent {
            TestHost(widthDp = 400, heightDp = 800, touchMode = true) {
                SettingsScreen(embedded = false).Content()
            }
        }
        waitForIdle()
        onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun `wide tablet layout in touch mode does not focus settings search bar on entry`() = runComposeUiTest {
        setContent {
            TestHost(widthDp = 1000, heightDp = 800, touchMode = true) {
                SettingsScreen(embedded = false).Content()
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

    @Test
    fun `submitting a matching setting navigates to the actual item on a phone`() = runComposeUiTest {
        val navigator = FakeNavigator()
        setContent {
            TestHost(widthDp = 320, heightDp = 640, touchMode = true, navigator = navigator) {
                SettingsScreen(embedded = false).Content()
            }
        }
        val field = onNode(hasSetTextAction())
        field.performClick()
        field.performTextInput("主题模式")
        waitForIdle()
        field.performImeAction()
        waitForIdle()
        assertEquals(AppRoute.SettingsEntry("appearance", "appearance_theme_mode"), navigator.pushed)
    }

    @Test
    fun `a tablet result updates the selected detail without pushing a page`() = runComposeUiTest {
        val navigator = FakeNavigator()
        setContent {
            TestHost(widthDp = 1000, heightDp = 800, touchMode = true, navigator = navigator) {
                SettingsScreen(embedded = false).Content()
            }
        }
        val field = onNode(hasSetTextAction())
        field.performClick()
        field.performTextInput("主题")
        waitForIdle()
        val result = onNode(hasText("主题模式") and hasClickAction())
        result.performClick()
        waitForIdle()
        result.assertIsSelected()
        assertNull(navigator.pushed)
    }

    @Test
    fun `large type choices retain selection and callbacks`() = runComposeUiTest {
        var choice by mutableIntStateOf(0)
        var enabled by mutableStateOf(false)
        setContent {
            TestHost(widthDp = 320, heightDp = 800, touchMode = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Column {
                        SettingsSegmentedItem(
                            title = "主题模式", options = listOf("跟随系统", "浅色", "深色"),
                            selectedIndex = choice, onSelect = { choice = it }, index = 0, total = 2,
                        )
                        SettingsMultiToggleItem(
                            title = "取色范围",
                            options = listOf(
                                SettingsToggleOption("迷你播放器", enabled) { enabled = it },
                                SettingsToggleOption("全屏播放器", false) {},
                            ),
                            index = 1, total = 2,
                        )
                    }
                }
            }
        }
        onNodeWithText("深色").performClick().assertIsSelected()
        assertEquals(2, choice)
        onNode(hasText("迷你播放器") and hasClickAction()).performClick().assertIsOn()
        assertEquals(true, enabled)
    }
}
