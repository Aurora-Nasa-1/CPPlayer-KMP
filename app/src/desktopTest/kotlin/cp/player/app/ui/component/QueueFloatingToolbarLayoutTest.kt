package cp.player.app.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.readPng
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 播放列表悬浮工具条与双色分层版式回归测试。
 */
class QueueFloatingToolbarLayoutTest {

    private fun readSource(relative: String): String {
        var dir: File? = File("").absoluteFile
        val found = buildList {
            while (dir != null) {
                File(dir, relative).takeIf { it.isFile }?.let { add(it) }
                val underApp = File(File(dir, "app"), relative)
                if (underApp.isFile) add(underApp)
                dir = dir.parentFile
            }
        }.firstOrNull()
        check(found != null) { "找不到 $relative" }
        return found.readText()
    }

    @Test
    fun `悬浮工具条离屏出图后覆盖在列表底部中央且深浅分层清晰`() {
        val queue = List(12) { i ->
            QueueItem(
                mediaId = "local://audio/track-$i",
                title = "曲目 $i",
                artist = "歌手 $i",
                album = "专辑",
                coverUrl = null,
                durationMs = 200_000L,
            )
        }
        for (mode in listOf(ThemeMode.DARK, ThemeMode.LIGHT)) {
            var capsuleArgb = 0
            var selectedArgb = 0
            var moreBgArgb = 0
            val scene = ImageComposeScene(width = 360, height = 640, density = Density(1f)) {
                CpTheme(themeMode = mode) {
                    capsuleArgb = if (mode == ThemeMode.DARK) {
                        MaterialTheme.colorScheme.surfaceContainerHighest.toArgb()
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest.toArgb()
                    }
                    selectedArgb = MaterialTheme.colorScheme.primaryContainer.toArgb()
                    moreBgArgb = MaterialTheme.colorScheme.secondaryContainer.toArgb()
                    Box(Modifier.fillMaxSize()) {
                        QueueContent(
                            queue = queue,
                            currentIndex = 0,
                            onPlayAt = {},
                            onRemove = {},
                            onMove = { _, _ -> },
                            onClear = {},
                            onClose = null,
                            shuffleEnabled = true,
                            repeatMode = RepeatMode.ONE,
                            onShuffle = {},
                            onRepeat = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            try {
                scene.render()
                val bytes = scene.render().encodeToData()?.bytes ?: error("ImageComposeScene PNG encode failed")
                val image = readPng(bytes)
                val suffix = if (mode == ThemeMode.DARK) "dark" else "light"
                val out = File("build/queue-floating-toolbar-preview-$suffix.png")
                out.parentFile?.mkdirs()
                out.writeBytes(bytes)

                // 工具条居中悬浮：640 - 14(bottom pad) - 34(half of 68dp bar) = 592。
                val y = 592
                assertNotEquals(
                    image.getRGB(8, y), image.getRGB(180, y),
                    "悬浮工具条必须绘制在列表之上，且位于底部中央 ($suffix)",
                )

                val bg = capsuleArgb
                val bgXs = (0 until image.width).filter { image.getRGB(it, y) == bg }
                assertTrue(bgXs.isNotEmpty(), "工具条中心行必须出现胶囊容器底色 ($suffix)")
                // M3E 连通组（随机/循环选中态）与右侧更多按钮都必须可见。
                val selectedXs = (0 until image.width).filter { image.getRGB(it, y) == selectedArgb }
                val moreXs = (0 until image.width).filter { image.getRGB(it, y) == moreBgArgb }
                assertTrue(selectedXs.size >= 40, "两个连通选中按钮应出现在工具条左侧 ($suffix)")
                assertTrue(moreXs.size >= 20, "更多按钮应出现在工具条右侧 ($suffix)")
                assertTrue(moreXs.min() > selectedXs.max(), "更多按钮必须位于 M3E 按钮组右侧 ($suffix)")

                // 浅色下列表行和工具条使用同一个 surfaceContainerLowest。
                // 从两端按钮向外测相邻的连续底色，遇到胶囊描边即停，不跨到下方列表。
                fun capsuleEdge(xs: IntProgression): Int = xs
                    .dropWhile { image.getRGB(it, y) != bg }
                    .takeWhile { image.getRGB(it, y) == bg }
                    .lastOrNull() ?: error("找不到工具条边缘 ($suffix)")
                val capsuleLeft = capsuleEdge(selectedXs.min() - 1 downTo 0)
                val capsuleRight = capsuleEdge(moreXs.max() + 1 until image.width)
                assertTrue(
                    abs((capsuleLeft + capsuleRight) - image.width) <= 4,
                    "胶囊必须水平居中，实测左右边界 $capsuleLeft / $capsuleRight ($suffix)",
                )
            } finally {
                scene.close()
            }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `mobile player queue preserves mode state and actions without a second close button`() = runComposeUiTest {
        mainClock.autoAdvance = false
        val events = mutableListOf<String>()
        val state = PlaybackUiState(
            queue = listOf(QueueItem("local:1", "Track", "Artist", "Album", null, 120_000L)),
            currentIndex = 0,
            shuffleEnabled = true,
            repeatMode = RepeatMode.ONE,
        )
        setContent {
            CpTheme(themeMode = ThemeMode.LIGHT) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    PlayerSecondarySheet(
                        sheet = PlayerSheet.Queue,
                        state = state,
                        supportsComments = false,
                        onPlayAt = {},
                        onMove = { _, _ -> },
                        onRemoveQueue = {},
                        onClearQueue = {},
                        onShuffle = { events += "shuffle" },
                        onRepeat = { events += "repeat" },
                        onClose = { events += "close" },
                    )
                }
            }
        }
        mainClock.advanceTimeBy(640L)
        val strings = CpStrings.zh
        onNodeWithContentDescription(strings.common.close).assertDoesNotExist()
        onNodeWithContentDescription(strings.player.shuffle).assertIsOn().performClick()
        onNodeWithContentDescription(strings.player.repeat).assertIsOn().performClick()
        assertEquals(listOf("shuffle", "repeat"), events)
    }

    @Test
    fun `接下来界面满足分层大圆角无阴影M3E按钮组与渐暗浮层接线`() {
        val sheet = readSource("src/commonMain/kotlin/cp/player/app/ui/component/QueueBottomSheet.kt")
        // 双色圆角分层 + 列表默认大圆角
        assertTrue("queueHeaderLayerColor()" in sheet, "顶部抬头区应使用独立层级底色")
        assertTrue("queueListLayerColor()" in sheet, "歌曲列表区应使用另一层级底色")
        assertTrue("if (isCurrent) 28.dp else 24.dp" in sheet, "歌曲列表行默认应使用大圆角")
        // 无阴影加大悬浮栏 + M3E 按钮组 + 更多渐暗浮层三矩形按钮
        assertTrue("shadowElevation = 0.dp" in sheet, "底部悬浮栏必须取消阴影")
        assertTrue(".height(68.dp)" in sheet, "底部悬浮栏应加大尺寸")
        assertTrue("ButtonGroupDefaults.ConnectedSpaceBetween" in sheet, "悬浮栏应使用 M3E 连通按钮组")
        assertTrue("Brush.verticalGradient(" in sheet, "更多浮层应使用从上而下的渐暗背景")
        assertTrue("QueueOverlayActionButton(" in sheet, "更多浮层应包含悬浮矩形操作按钮")
        assertTrue("QueueFloatingToolbar {" in sheet, "队列工具条必须使用自定义居中胶囊容器")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `classic player exposes independent shuffle repeat play and queue targets`() = runComposeUiTest {
        val clicks = mutableListOf<String>()
        val state = PlaybackUiState(
            currentTrack = TrackSummary(
                id = "local://audio/classic",
                name = "测试曲目",
                artist = "歌手",
                album = "专辑",
                coverUrl = null,
                durationMs = 180_000L,
            ),
            durationMs = 180_000L,
        )
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    MobileNowPlayingLayout(
                        state = state,
                        config = MobilePlayerCustomConfig(style = MobilePlayerStyle.Minimal),
                        lyricsExpanded = false,
                        supportsComments = true,
                        onBack = {},
                        onToggleLyrics = {},
                        onToggleTranslation = {},
                        onTogglePlay = { clicks += "play" },
                        onSeek = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onLike = {},
                        onArtistClick = null,
                        onQueue = { clicks += "queue" },
                        onComments = {},
                        onMore = {},
                        onCast = {},
                        onShuffle = { clicks += "shuffle" },
                        onRepeat = { clicks += "repeat" },
                        modifier = Modifier.size(320.dp, 480.dp),
                        lyricsContent = {},
                    )
                }
            }
        }
        val controls = listOf("shuffle", "play-pause", "repeat", "queue").map {
            onNodeWithTag("player-$it")
        }
        val bounds = controls.map { it.fetchSemanticsNode().touchBoundsInRoot }
        bounds.forEachIndexed { index, rect ->
            assertTrue(rect.width >= 48 && rect.height >= 48, "触控区过小 $rect")
            assertTrue(rect.left >= 0 && rect.right <= 320 && rect.top >= 0 && rect.bottom <= 480, "触控区越界 $rect")
            assertFalse(bounds.take(index).any { it.overlaps(rect) }, "触控区重叠 $rect")
        }
        controls.forEach { it.performClick() }
        assertEquals(listOf("shuffle", "play", "repeat", "queue"), clicks)
    }
}
