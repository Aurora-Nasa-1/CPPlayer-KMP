package cp.player.app.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.wall.PosterWallIcon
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
                        content()
                    }
                }
            }
        }
        return try {
            scene.render().encodeToData()?.bytes ?: error("PNG encoding failed")
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Probe(compact: Boolean) {
        val s = cpStrings()
        val profile = LibraryProfileUi(
            greeting = "晚上好",
            name = "林深",
            subtitle = "已登录",
            avatarUrl = null,
            onOpenAccount = {},
        )
        val overview = LibraryOverview(playlists = 12, liked = 348, localSongs = 86, downloads = 74)
        val entries = listOf(
            LibraryQuickEntry(
                s.library.recentPlays, s.library.recentPlaysNote,
                Icons.Filled.History, {}, featured = true,
            ),
            LibraryQuickEntry(
                s.downloads.tabLocalLibrary, s.downloads.localSongCount(86),
                Icons.Filled.FolderOpen, {}, featured = true,
            ),
            LibraryQuickEntry(
                s.library.tabDownloads, s.downloads.downloadedCount(74),
                Icons.Filled.Download, {},
            ),
            LibraryQuickEntry(
                s.library.cloudDrive, s.library.cloudDriveNote,
                Icons.Filled.CloudQueue, {},
            ),
            LibraryQuickEntry(s.wall.screenTitle, null, PosterWallIcon, {}),
            LibraryQuickEntry(s.library.insights, null, Icons.Filled.Insights, {}),
        )
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            LibraryProfileHero(
                profile = profile,
                overview = overview,
                compact = compact,
                modifier = Modifier.padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = if (compact) 12.dp else 20.dp,
                ),
            )
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = CpShapes.sheet,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)),
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CpText(
                        s.library.quickAccess,
                        style = CpExpTitle.sectionCompact(s.library.quickAccess),
                    )
                    LibraryQuickEntries(entries = entries, compact = compact)
                }
            }
        }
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

    private fun write(path: String, bytes: ByteArray) {
        File(path).apply {
            parentFile?.mkdirs()
            writeBytes(bytes)
        }
    }
}
