package cp.player.app.ui.screen

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.presentation.playlistdetail.PlaylistDetailPresenter
import cp.player.app.presentation.playlistdetail.PlaylistDetailUiState
import cp.player.app.readPng
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 直接覆盖应用的双栏分配、窄屏顶栏、歌曲行与操作区。只提供本地状态，不加载播放服务。 */
@OptIn(ExperimentalTestApi::class)
class PlaylistDetailAdaptiveVisualTest {
    private val summary = PlaylistSummary(
        id = -202L, name = "夜航与远方", coverUrl = null, trackCount = 24, creatorName = "CPPlayer",
    )
    private val tracks = List(summary.trackCount) { index ->
        TrackSummary(
            id = "preview-$index", name = "第 ${index + 1} 首夜行曲目", artist = "独立乐队",
            album = "夜航之后", coverUrl = null, durationMs = 210_000L,
        )
    }

    @Composable
    private fun PlaylistPage(
        width: Int,
        height: Int,
        mode: ThemeMode = ThemeMode.DARK,
        font: Float = 1f,
        language: AppLanguage = AppLanguage.ZH_HANS,
        searching: Boolean = false,
        action: (String) -> Unit = {},
    ) {
        val room = contentLayout(width.dp, font)
        val scope = rememberCoroutineScope()
        val presenter = remember(scope) { PlaylistDetailPresenter(scope) }
        val state = PlaylistDetailUiState(summary = summary, tracks = tracks, loading = false)
        CpTheme(themeMode = mode) {
            ProvideCpStrings(language) {
                CompositionLocalProvider(
                    LocalInspectionMode provides true,
                    LocalContentLayout provides room,
                    LocalWindowChromeActive provides room.allowDetailPane,
                ) {
                    Surface(Modifier.size(width.dp, height.dp), color = MaterialTheme.colorScheme.surface) {
                        PlaylistDetailLayout(
                            model = presenter, state = state, summary = summary,
                            displayTracks = tracks, filteredTracks = tracks, trackCount = tracks.size,
                            durationStr = "1:24:00", currentTrackId = null, isOwner = true, isCloudDrive = false,
                            onFavorite = null, searchQuery = "", onSearchQueryChange = {}, isSearchActive = searching,
                            onToggleSearch = {}, showBackButton = !room.allowDetailPane, onBack = {},
                            onSongOptions = {}, onOpenPlaylistSheet = { action("more") },
                            onAddSelectedToPlaylist = {}, onAddTracks = { action("add") },
                            onDownloadAll = { action("download") }, onRemoveSelected = {},
                            playlistMenu = null, buildSongActions = { _, _ -> SongMenuActions() },
                        )
                    }
                }
            }
        }
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        mode: ThemeMode = ThemeMode.DARK,
        font: Float = 1f,
        language: AppLanguage = AppLanguage.ZH_HANS,
        searching: Boolean = false,
    ): ByteArray {
        val scene = ImageComposeScene(width, height, density = Density(1f, font)) {
            PlaylistPage(width, height, mode, font, language, searching)
        }
        return try {
            scene.render().use { }
            val png = scene.render().use { it.encodeToData()?.bytes } ?: error("PNG encoding failed")
            assertTrue(png.size > 8_000, "$name 预览不应为空，实际 ${png.size} bytes")
            File("build/$name.png").apply { parentFile.mkdirs() }.writeBytes(png)
            png
        } finally {
            scene.close()
        }
    }

    @Test
    fun `playlist detail renders compact and expanded adaptive layouts`() {
        render("playlist-detail-compact", 390, 844)
        render("playlist-detail-expanded", 1180, 820)
        render("preview-tracklist/shell-wide-light", 1200, 800, ThemeMode.LIGHT)
        render("preview-tracklist/shell-wide-dark", 1200, 800)
        render("preview-tracklist/shell-compact-large", 320, 640, ThemeMode.LIGHT, font = 1.6f)
        render("preview-tracklist/shell-compact-en", 320, 640, font = 1.4f, language = AppLanguage.ENGLISH)
        render("preview-tracklist/shell-search", 400, 860, ThemeMode.LIGHT, searching = true)
    }

    @Test
    fun `playlist rows keep page insets and destructive actions stay off the page`() {
        val light = readPng(render("preview-tracklist/shell-narrow-light", 400, 860, ThemeMode.LIGHT))
        val dark = readPng(render("preview-tracklist/shell-narrow-dark", 400, 860))
        for (y in 64 until light.height) {
            for (x in 0 until light.width) {
                val rgb = light.getRGB(x, y)
                val danger = (rgb ushr 16 and 255) > 180 && (rgb ushr 8 and 255) < 120 && (rgb and 255) < 120
                if (danger) error("歌单内容区不应出现破坏性操作色块，位置 ($x, $y)")
            }
        }
        val y = dark.height * 2 / 3
        val background = dark.getRGB(4, y)
        val leftEdge = (0 until dark.width).first { dark.getRGB(it, y) != background }
        assertEquals(CpSpacing.pageHorizontal.value.toInt(), leftEdge)
    }

    @Test
    fun `playlist search takes focus after expanding and releases it when closed`() = runComposeUiTest {
        val searching = mutableStateOf(false)
        setContent { PlaylistPage(400, 720, searching = searching.value) }
        val field = onNode(hasSetTextAction())
        field.assertDoesNotExist()
        runOnIdle { searching.value = true }
        waitForIdle()
        field.assertIsFocused()
        runOnIdle { searching.value = false }
        waitForIdle()
        field.assertDoesNotExist()
    }

    @Test
    fun `compact playlist keeps actions together immediately above the first song`() = checkActions(400)

    @Test
    fun `wide playlist puts actions in the rail and songs under the title`() = checkActions(1000)

    private fun checkActions(width: Int) = runComposeUiTest {
        val clicks = mutableListOf<String>()
        setContent { PlaylistPage(width, 720) { clicks.add(it) } }
        val s = CpStrings.zh
        val labels = listOf(s.library.trackAdd, s.contextMenu.sortDefaultShort, s.library.downloadAll)
        val actions = labels.map { label -> onNode((hasText(label) or hasContentDescription(label)) and hasClickAction()) }
        // 窄屏胶囊比左栏按钮更矮，但两个布局均需完整的 48dp 触控区。
        val visualHeight = if (width == 400) 36f else 48f
        val bounds = actions.map {
            val node = it.fetchSemanticsNode()
            val target = node.touchBoundsInRoot
            assertTrue(target.height >= 48f && target.width >= 48f, "操作触控区过小 $target")
            assertEquals(visualHeight, node.boundsInRoot.height, 1f, "按钮视觉高度异常")
            node.boundsInRoot
        }
        val first = onNode(hasText(tracks.first().name) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        if (width == 400) {
            assertTrue(bounds.first().top in 64f..420f, "顶栏下方出现多余空白 $bounds")
            assertEquals(1, bounds.map { it.center.y }.distinct().size, "窄屏操作应在同一行")
            val gap = first.top - bounds.maxOf { it.bottom }
            assertTrue(gap in 24f..64f, "操作区与第一首曲目间距异常 $gap")
        } else {
            assertTrue(bounds.all { it.right < first.left }, "宽屏操作应留在左栏 $bounds, $first")
            assertEquals(24f, first.top - 64f, 1f, "宽屏首曲应位于抽屉顶边距、顶栏与列表上边距之后")
        }
        actions.first().performClick()
        actions.last().performClick()
        assertEquals(listOf("add", "download"), clicks)
    }
}
