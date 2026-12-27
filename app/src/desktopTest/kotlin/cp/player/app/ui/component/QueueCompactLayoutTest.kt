package cp.player.app.ui.component

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QueueCompactLayoutTest {
    private val tracks = List(5) { i ->
        QueueItem(
            mediaId = "local://audio/track-$i",
            title = "Silence-$i",
            artist = "Studio $i",
            album = "Album",
            coverUrl = null,
            durationMs = 200_000L,
        )
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun landscapeKeepsTheFirstSongAndActionsReachable() = runComposeUiTest {
        val played = mutableListOf<Int>()
        var shuffled = 0
        val tall = mutableStateOf(false)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(318.dp, if (tall.value) 640.dp else 216.dp)) {
                    Preview(onPlay = { played.add(it) }, onShuffle = { shuffled++ })
                }
            }
        }
        val search = onNodeWithContentDescription("Search queue…")
        val menu = onNodeWithTag("queue-actions")
        val drag = onAllNodesWithContentDescription("Drag to reorder")[0]
        val first = onNodeWithText("Silence-0")
        val options = onAllNodesWithContentDescription("More")[1]
        val bounds = listOf(search, menu, drag, first, options).map {
            it.assertIsDisplayed().fetchSemanticsNode().touchBoundsInRoot
        }
        bounds.forEach {
            assertTrue(it.height >= 48f && it.width >= 48f, "Small touch target $it")
            assertTrue(it.left >= 0f && it.right <= 318f && it.top >= 0f && it.bottom <= 216f, "Clipped $it")
        }
        assertTrue(bounds[0].right <= bounds[1].left)
        assertTrue(bounds[1].bottom <= bounds[3].top)
        assertTrue(bounds[2].right <= bounds[3].left && bounds[3].right <= bounds[4].left)
        // 发送触摸事件，能捕捉到悬浮层挡住可见条目的回归。
        first.performTouchInput { click() }
        assertEquals(listOf(0), played)
        menu.performClick()
        onNodeWithText("Shuffle").performClick()
        assertEquals(1, shuffled)
        search.performClick()
        onNode(hasSetTextAction()).performTextInput("ce-2")
        onNodeWithText("Silence-2").performTouchInput { click() }
        assertEquals(listOf(0, 2), played)
        runOnIdle { tall.value = true }
        menu.assertDoesNotExist()
        onNodeWithText("Silence-2").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun largeTypeLeavesBothContinueActionsAtLeast48dpWide() = runComposeUiTest {
        var toggled = 0
        var continued = 0
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                Box(Modifier.size(320.dp, 600.dp)) {
                    Preview(chinese = true, onToggleAutoContinue = { toggled++ }, onContinue = { continued++ })
                }
            }
        }
        val toggle = onNodeWithContentDescription("自动续播")
        val more = onNodeWithContentDescription("接着听")
        val (first, second) = listOf(toggle, more).map {
            it.assertIsDisplayed().fetchSemanticsNode().touchBoundsInRoot
        }
        for (bounds in listOf(first, second)) {
            assertTrue(bounds.width >= 48f && bounds.height >= 48f, "Small target $bounds")
        }
        assertTrue(first.right <= second.left && second.right <= 320f)
        toggle.performClick()
        more.performClick()
        assertEquals(1, toggled)
        assertEquals(1, continued)
    }

    @Test
    fun shortQueuePreviews() {
        render("landscape", 318, 216, Density(2f), chinese = true)
        render("large-type", 264, 180, Density(1f, 1.5f))
        render("short-desktop", 420, 300, Density(1.25f), showClose = true)
        render("regular", 360, 640, Density(1f))
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        density: Density,
        chinese: Boolean = false,
        showClose: Boolean = false,
    ) {
        val scene = ImageComposeScene(
            width = (width * density.density).toInt(),
            height = (height * density.density).toInt(),
            density = density,
        ) {
            Preview(chinese, showClose)
        }
        try {
            scene.render(0L).close()
            val bytes = scene.render(100_000_000L).use { it.encodeToData()?.bytes ?: error(name) }
            File("build/visual/m3e/queue-$name.png").apply {
                parentFile.mkdirs()
                writeBytes(bytes)
            }
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Preview(
        chinese: Boolean = false,
        showClose: Boolean = false,
        onPlay: (Int) -> Unit = {},
        onShuffle: () -> Unit = {},
        onToggleAutoContinue: () -> Unit = {},
        onContinue: () -> Unit = {},
    ) {
        CompositionLocalProvider(LocalInspectionMode provides true) {
            CpTheme(themeMode = if (chinese) ThemeMode.DARK else ThemeMode.LIGHT) {
                ProvideCpStrings(if (chinese) AppLanguage.ZH_HANS else AppLanguage.ENGLISH) {
                    QueueContent(
                        queue = tracks,
                        currentIndex = 1,
                        onPlayAt = onPlay,
                        onRemove = {},
                        onMove = { _, _ -> },
                        onClear = {},
                        onClose = if (showClose) ({}) else null,
                        onShuffle = onShuffle,
                        repeatMode = RepeatMode.ONE,
                        onRepeat = {},
                        onToggleAutoContinue = onToggleAutoContinue,
                        onContinueListening = onContinue,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
