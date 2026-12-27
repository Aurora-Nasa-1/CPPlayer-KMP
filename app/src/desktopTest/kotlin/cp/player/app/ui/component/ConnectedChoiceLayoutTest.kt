package cp.player.app.ui.component

import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ConnectedChoiceLayoutTest {
    @Test
    fun selectedItemStaysVisibleAfterResizingOrChangingTextDirection() = runComposeUiTest {
        val labels = listOf("歌曲", "本地音乐", "专辑", "我喜欢", "歌单")
        val selected = mutableStateOf(labels.lastIndex)
        val width = mutableStateOf(320.dp)
        val direction = mutableStateOf(LayoutDirection.Ltr)
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, 2f),
                LocalLayoutDirection provides direction.value,
            ) {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    CpConnectedChoice(selected.value, labels, { selected.value = it }, Modifier.width(width.value))
                }
            }
        }
        for (rtl in LayoutDirection.entries) {
            for (size in listOf(320.dp, 208.dp)) {
                runOnIdle { width.value = size; direction.value = rtl }
                for (index in listOf(labels.lastIndex, 1, 0, 3, 2)) {
                    runOnIdle { selected.value = index }
                    waitForIdle()
                    val item = onNodeWithText(labels[index]).assertIsSelected()
                    val node = item.fetchSemanticsNode()
                    val bounds = node.boundsInRoot
                    assertEquals(node.size.width.toFloat(), bounds.width, 1f, labels[index])
                    assertTrue(node.touchBoundsInRoot.height >= 48f && bounds.width >= 48f)
                }
            }
        }
    }

    @Test
    fun iconsKeepAccessibleLabelsAndFallBackToTextWhenMissing() = runComposeUiTest {
        val selected = mutableStateOf(0)
        setContent {
            CpTheme(themeMode = ThemeMode.DARK) {
                CpConnectedChoice(
                    selectedIndex = selected.value,
                    labels = listOf("专辑", "列表"),
                    icons = listOf(Icons.Filled.Album, null),
                    iconOnly = true,
                    onSelect = { selected.value = it },
                )
            }
        }
        onNodeWithContentDescription("专辑").assertIsSelected()
        onNodeWithText("列表").performClick().assertIsSelected()
        onNodeWithContentDescription("专辑").performClick().assertIsSelected()
    }
}
