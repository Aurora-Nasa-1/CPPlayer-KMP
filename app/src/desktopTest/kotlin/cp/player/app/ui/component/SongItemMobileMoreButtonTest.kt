package cp.player.app.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.TrackSummary
import java.io.File
import cp.player.app.readPng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 验证手机端本地歌曲条目能正常渲染「更多」按钮。
 *
 * 在手机端（`LocalWindowChromeActive provides false`）且未传 `onOptionsClick` 时，
 * 只要传入了 `contextMenu`，`SongItem` 必须展示 MoreVert 更多按钮，
 * 点击时回退到具备移动端底部弹层能力的 [CpAnchoredMenu]。
 */
class SongItemMobileMoreButtonTest {

    private val sampleTrack = TrackSummary(
        id = "local://audio/sample.mp3",
        name = "本地测试歌曲",
        artist = "本地艺术家",
        album = "本地专辑",
        coverUrl = null,
        durationMs = 210_000,
    )

    private val sampleMenu = listOf(
        CpContextMenuItem(label = "播放", icon = Icons.Filled.PlayArrow, onClick = {}),
    )

    private fun renderSongItem(
        isDesktop: Boolean,
        hasMenu: Boolean,
        onOptionsClick: (() -> Unit)? = null,
    ): IntArray {
        val scene = ImageComposeScene(
            width = 360,
            height = 72,
            density = Density(1f),
        ) {
            CompositionLocalProvider(LocalWindowChromeActive provides isDesktop) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    Box(Modifier.width(360.dp)) {
                        SongItem(
                            track = sampleTrack,
                            onClick = {},
                            onOptionsClick = onOptionsClick,
                            contextMenuOverride = if (hasMenu) sampleMenu else null,
                        )
                    }
                }
            }
        }
        return try {
            val image = scene.render()
            val bytes = image.encodeToData()?.bytes ?: error("PNG encoding failed")
            val bitmap = readPng(bytes)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
            pixels
        } finally {
            scene.close()
        }
    }

    @Test
    fun `mobile song item with contextMenu renders more button`() {
        val pixelsWithoutMenu = renderSongItem(isDesktop = false, hasMenu = false)
        val pixelsWithMenu = renderSongItem(isDesktop = false, hasMenu = true)

        // 检查末尾 48dp 宽度范围内的像素：有菜单时必须出现更多按钮的图标像素
        var diffCountInTrailingArea = 0
        for (y in 0 until 72) {
            for (x in (360 - 48) until 360) {
                val idx = y * 360 + x
                if (pixelsWithoutMenu[idx] != pixelsWithMenu[idx]) {
                    diffCountInTrailingArea++
                }
            }
        }
        assertTrue(
            diffCountInTrailingArea > 20,
            "手机端未传 onOptionsClick 但有 contextMenu 时，尾部必须渲染更多按钮，实际差异像素数: $diffCountInTrailingArea",
        )
    }

    @Test
    fun `desktop song item with contextMenu also renders more button`() {
        val pixelsWithoutMenu = renderSongItem(isDesktop = true, hasMenu = false)
        val pixelsWithMenu = renderSongItem(isDesktop = true, hasMenu = true)

        var diffCountInTrailingArea = 0
        for (y in 0 until 72) {
            for (x in (360 - 48) until 360) {
                val idx = y * 360 + x
                if (pixelsWithoutMenu[idx] != pixelsWithMenu[idx]) {
                    diffCountInTrailingArea++
                }
            }
        }
        assertTrue(
            diffCountInTrailingArea > 20,
            "桌面端有 contextMenu 时，尾部必须渲染更多按钮，实际差异像素数: $diffCountInTrailingArea",
        )
    }

    @Test
    fun `library search screen uses LocalSongRow instead of LegacyListItem`() {
        val searchScreenFile = File("src/commonMain/kotlin/cp/player/app/ui/screen/LibrarySearchScreen.kt").let {
            if (it.exists()) it else File("app/src/commonMain/kotlin/cp/player/app/ui/screen/LibrarySearchScreen.kt")
        }
        val text = searchScreenFile.readText()
        assertTrue(text.contains("LocalSongRow("), "LibrarySearchScreen 应统一使用 LocalSongRow 展示本地曲目")
        assertFalse(text.contains("private fun LocalTrackRow"), "LibrarySearchScreen 不应保留手写的 LocalTrackRow")
        assertFalse(text.contains("LegacyListItem("), "LibrarySearchScreen 不应直接调用 LegacyListItem")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `more stays tappable next to a large two-line title on a small phone`() = runComposeUiTest {
        val track = sampleTrack.copy(name = "适合夜间散步的长标题曲目")
        var opens = 0
        var plays = 0
        setContent {
            CompositionLocalProvider(
                LocalWindowChromeActive provides false,
                LocalDensity provides Density(1f, fontScale = 1.6f),
            ) {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        SongItem(
                            track = track,
                            onClick = { plays++ },
                            onOptionsClick = { opens++ },
                            modifier = Modifier.width(280.dp),
                        )
                    }
                }
            }
        }
        val more = onNodeWithContentDescription(CpStrings.zh.contextMenu.moreActions)
        val bounds = more.fetchSemanticsNode().touchBoundsInRoot
        val title = onNodeWithText(track.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width >= 48 && bounds.height >= 48 && bounds.right <= 280, "$bounds")
        assertTrue(title.right <= bounds.left && title.width > 80, "Title $title, menu $bounds")
        more.performClick()
        assertEquals(1, opens)
        assertEquals(0, plays)
    }
}
