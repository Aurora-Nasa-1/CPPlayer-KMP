package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.model.LibraryUiState
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.cpPageSurface
import cp.player.core.music.PlaylistSummary
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 「我的」页页头与快捷入口的 Expressive 版式探针。
 *
 * 编译与纯测量看不到「窄屏四条次级入口被压成省略号」「身份卡的统计横排把昵称挤到换行」
 * 「提级卡的标题在 150dp 宽里被裁掉」这类问题，必须离屏出图核对 ——
 * 与 [LocalLibraryVisualTest] 同一套手法。
 */
class LibraryProfileProbeTest {

    private fun render(
        width: Int,
        height: Int,
        themeMode: ThemeMode,
        content: @Composable () -> Unit,
    ): ByteArray {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CpTheme(themeMode = themeMode) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    Box(Modifier.fillMaxSize().background(cpPageSurface())) {
                        CompositionLocalProvider(
                            LocalInspectionMode provides true,
                            LocalContentLayout provides contentLayout(width.dp, height.dp, 1f),
                        ) { content() }
                    }
                }
            }
        }
        return try {
            repeat(2) { scene.render() }
            scene.render().encodeToData()?.bytes ?: error("PNG encoding failed")
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Probe(compact: Boolean, playlists: List<PlaylistSummary> = emptyList()) {
        DesktopLibraryLayout(
            state = LibraryUiState(loading = false, playlists = playlists),
            profile = LibraryProfileUi("晚上好", "林深", "已登录", null) {},
            overview = LibraryOverview(playlists = playlists.size, liked = 348, localSongs = 86, downloads = 74),
            supportsCloud = true,
            isLocalMode = false,
            actions = DesktopLibraryActions(
                onSelectTab = {},
                onCreatePlaylist = {},
                onSearch = {},
                onImport = {},
                onRecentPlays = {},
                onInsights = {},
                onDownloads = {},
                onLocal = {},
                onPersonalFm = {},
                onIntelligence = {},
                onCloud = {},
                onAlbumWall = {},
                onRetry = {},
                onOpenPlaylist = {},
                onPlaylistOptions = {},
                isOwner = { false },
                menuActionsOf = { null },
            ),
            gridView = !compact,
            onGridViewChange = {},
            compact = compact,
            localContent = {},
        )
    }

    @Test
    fun `profile hero phone dark`() {
        val bytes = render(390, 844, ThemeMode.DARK) { Probe(compact = true) }
        write("build/profile-probe-phone-dark.png", bytes)
        assertTrue(bytes.size > 8_000)
    }

    @Test
    fun `profile hero phone light`() {
        val bytes = render(390, 844, ThemeMode.LIGHT) { Probe(compact = true) }
        write("build/profile-probe-phone-light.png", bytes)
        assertTrue(bytes.size > 8_000)
    }

    @Test
    fun `profile hero desktop dark`() {
        val bytes = render(1200, 620, ThemeMode.DARK) { Probe(compact = false) }
        write("build/profile-probe-desktop-dark.png", bytes)
        assertTrue(bytes.size > 8_000)
    }

    @Test
    fun `profile hero desktop light`() {
        val bytes = render(1200, 620, ThemeMode.LIGHT) { Probe(compact = false) }
        write("build/profile-probe-desktop-light.png", bytes)
        assertTrue(bytes.size > 8_000)
    }

    @Test
    fun duplicateProviderIdsRenderInBothLibraryViews() {
        val examples = listOf("雨日钢琴", "午后散步", "海边的风", "夜色", "轻音乐", "在路上", "晨光", "晚安")
        val playlists = examples.mapIndexed { index, title ->
            PlaylistSummary(
                id = 0L,
                name = title,
                coverUrl = null,
                trackCount = 10 + index,
                creatorName = "林深",
                resourceId = "source:0",
            )
        }
        listOf(390, 960).forEach { width ->
            val bytes = render(width, 1060, ThemeMode.LIGHT) {
                Probe(compact = width < 600, playlists = playlists)
            }
            write("build/adaptive/library-playlists-$width.png", bytes)
            assertTrue(bytes.size > 8_000)
        }
    }

    private fun write(path: String, bytes: ByteArray) {
        File(path).apply {
            parentFile?.mkdirs()
            writeBytes(bytes)
        }
    }
}
