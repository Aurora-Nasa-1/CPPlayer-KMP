package cp.player.app.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LandscapePlaybackToolbarTest {
    @Test
    fun actionsRemainReachableAsKeyboardAndSystemBarsReduceHeight() = runComposeUiTest {
        val height = mutableStateOf(256.dp)
        val clicks = mutableListOf<Int>()
        lateinit var labels: List<String>
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    val s = cpStrings().player
                    SideEffect {
                        labels = listOf(s.nowPlaying + " · Example", s.playOrPause(false), s.nextTrack, s.like, s.previousTrack)
                    }
                    LandscapePlaybackToolbar(
                        title = "Example",
                        isPlaying = false,
                        isBuffering = false,
                        isFavorite = false,
                        progress = 0.3f,
                        onOpen = { clicks.add(0) },
                        onTogglePlay = { clicks.add(1) },
                        onPrevious = { clicks.add(4) },
                        onNext = { clicks.add(2) },
                        onFavorite = { clicks.add(3) },
                        modifier = Modifier.size(width = 64.dp, height = height.value),
                    ) {}
                }
            }
        }
        for (slots in 5 downTo 0) {
            height.value = (16 + 48 * slots).dp
            waitForIdle()
            clicks.clear()
            labels.forEachIndexed { index, label ->
                val node = onNodeWithContentDescription(label)
                if (index < slots) {
                    val bounds = node.fetchSemanticsNode().boundsInRoot
                    assertTrue(bounds.width >= 48f && bounds.height >= 48f, "$label $bounds")
                    assertTrue(bounds.right <= 64f && bounds.bottom <= height.value.value, "$label $bounds")
                    node.performClick()
                } else {
                    node.assertDoesNotExist()
                }
            }
            assertEquals((0 until slots).toList(), clicks)
        }
    }
}
