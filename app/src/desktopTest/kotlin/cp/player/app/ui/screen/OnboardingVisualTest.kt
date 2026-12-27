package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.readPng
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.cpPageSurface
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 真实引导组件与模拟的安全边距，不初始化播放器、联网、写入用户偏好或启动登录请求。 */
class OnboardingVisualTest {
    @Test
    fun checkSafeDrawingAcrossSizes() {
        render("pixel", 412, 915, top = 48, bottom = 24, density = 2f)
        render("small", 320, 568, top = 28, bottom = 48, english = false)
        render("large-type", 360, 720, top = 32, bottom = 28, scale = 2f, dark = true, replay = true)
        render("landscape", 800, 360, left = 44, top = 24, right = 20, bottom = 24)
        render("landscape-small", 630, 320, left = 32, top = 24, right = 16, bottom = 20, english = false)
        render("tablet", 840, 1194, top = 32, bottom = 24, english = false)
        render("desktop", 1440, 900, density = 1.25f, dark = true)
        render("provider", 360, 740, top = 40, bottom = 28, page = 1)
        render("appearance", 320, 640, top = 32, bottom = 48, page = 2, scale = 1.5f)
        render("account", 1280, 720, page = 3, english = false)
        render("done", 640, 420, page = 4, scale = 1.25f, dark = true)
        render("done-large", 320, 640, top = 32, bottom = 24, page = 4, scale = 2f)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun firstRunActionsStayReachableInsideSafeArea() = runComposeUiTest {
        var finished = 0
        val expanded = mutableStateOf(false)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalInspectionMode provides true) {
                Box(Modifier.size(if (expanded.value) 900.dp else 360.dp, 680.dp)) {
                    Preview(
                        page = 0,
                        english = true,
                        dark = false,
                        replay = false,
                        insets = WindowInsets(left = 0, top = 42, right = 0, bottom = 36),
                        onFinish = { finished++ },
                    )
                }
            }
        }
        val language = onNodeWithContentDescription("Change language")
        val languageBounds = language.fetchSemanticsNode().boundsInRoot
        assertTrue(languageBounds.top >= 42f && languageBounds.height >= 48f, languageBounds.toString())
        val start = onNodeWithText("Get started")
        val startBounds = start.fetchSemanticsNode().boundsInRoot
        assertTrue(startBounds.bottom <= 644f && startBounds.height >= 48f, startBounds.toString())
        start.performClick()
        onNodeWithText("Cloud catalog").assertIsDisplayed()
        onNodeWithText("Local import").performClick()
        onNodeWithText("Import a local module").assertIsDisplayed()
        runOnIdle { expanded.value = true }
        val heading = onNodeWithText("Choose a music source").fetchSemanticsNode().boundsInRoot
        val detail = onNodeWithText("Import a local module").fetchSemanticsNode().boundsInRoot
        assertTrue(heading.right < detail.left, "Expected two columns, got $heading and $detail")
        runOnIdle { expanded.value = false }
        onNodeWithText("Import a local module").assertIsDisplayed()
        onNodeWithText("Next").performClick()
        onNodeWithText("Pick a theme you like").assertIsDisplayed()
        onNodeWithText("Next").performClick()
        onNodeWithText("Next").performClick()
        onNodeWithText("Start listening").performClick()
        assertEquals(1, finished)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun replayLanguageAndConsentDoNotFinishTheGuide() = runComposeUiTest {
        var selectedLanguage: AppLanguage? = null
        var finished = 0
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalInspectionMode provides true) {
                Box(Modifier.size(360.dp, 680.dp)) {
                    Preview(
                        page = 0,
                        english = true,
                        dark = true,
                        replay = true,
                        insets = WindowInsets(0, 32, 0, 24),
                        onSelectLanguage = { selectedLanguage = it },
                        onFinish = { finished++ },
                    )
                }
            }
        }
        onNodeWithContentDescription("Change language").performClick()
        onNodeWithText("Simplified Chinese").performClick()
        assertEquals(AppLanguage.ZH_HANS, selectedLanguage)
        onNodeWithText("how data is used", substring = true).performClick()
        onNodeWithText("How data is used").assertIsDisplayed()
        onNodeWithText("Got it").performClick()
        assertEquals(0, finished)
        onNodeWithContentDescription("Back").performClick()
        assertEquals(1, finished)
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        left: Int = 0,
        top: Int = 0,
        right: Int = 0,
        bottom: Int = 0,
        page: Int = 0,
        scale: Float = 1f,
        density: Float = 1f,
        dark: Boolean = false,
        english: Boolean = true,
        replay: Boolean = false,
    ) {
        fun px(value: Int) = (value * density).toInt()
        val scene = ImageComposeScene(
            width = px(width),
            height = px(height),
            density = Density(density, scale),
        ) {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                Preview(
                    page = page,
                    english = english,
                    dark = dark,
                    replay = replay,
                    insets = WindowInsets(px(left), px(top), px(right), px(bottom)),
                )
            }
        }
        try {
            scene.render(0L)
            val bytes = scene.render(100_000_000L).encodeToData()?.bytes ?: error(name)
            File("build/visual/m3e/onboarding-$name.png").apply {
                parentFile.mkdirs()
                writeBytes(bytes)
            }
            val shot = readPng(bytes)
            val background = shot.getRGB(0, 0)
            var visible = 0
            for (y in 0 until shot.height step 2) {
                for (x in 0 until shot.width step 2) {
                    if (shot.getRGB(x, y) == background) continue
                    if (x !in px(left) until px(width - right) || y !in px(top) until px(height - bottom)) {
                        error("$name overlaps the system area at ($x, $y)")
                    }
                    visible++
                }
            }
            assertTrue(visible > 1_000, "$name did not render")
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Preview(
        page: Int,
        english: Boolean,
        dark: Boolean,
        replay: Boolean,
        insets: WindowInsets,
        onSelectLanguage: (AppLanguage) -> Unit = {},
        onFinish: () -> Unit = {},
    ) {
        CpTheme(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
            ProvideCpStrings(if (english) AppLanguage.ENGLISH else AppLanguage.ZH_HANS) {
                Box(Modifier.fillMaxSize().background(cpPageSurface())) {
                    OnboardingContent(
                        replay = replay,
                        hasProvider = false,
                        isImporting = false,
                        importMessage = null,
                        loadedProviders = emptyList(),
                        initialPage = page,
                        safeInsets = insets,
                        onSelectLanguage = onSelectLanguage,
                        accountPage = { modifier, onProvider, onContinue ->
                            OnboardingLoginPage(
                                modifier = modifier,
                                hasProvider = false,
                                providerName = null,
                                isLogged = false,
                                nickname = null,
                                message = null,
                                verifyUrl = null,
                                qrRestored = false,
                                onGoToProvider = onProvider,
                                onContinue = onContinue,
                                onOpenVerifyUrl = {},
                                onDismissVerify = {},
                                onCopyVerifyUrl = {},
                                loginPane = {},
                            )
                        },
                        onFinish = onFinish,
                    )
                }
            }
        }
    }
}
