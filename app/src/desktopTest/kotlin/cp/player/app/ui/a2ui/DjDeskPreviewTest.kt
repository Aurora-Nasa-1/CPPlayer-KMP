package cp.player.app.ui.a2ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AiStringsZh
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import java.io.File
import kotlin.test.Test

class DjDeskPreviewTest {

    @Test
    fun `render dj desk`() {
        val track = A2uiTrackRef(
            mediaId = "netease://song/1",
            title = "雨夜缓慢行驶",
            artist = "示例歌手",
            album = "夜间驾驶",
            coverUrl = null,
            durationMs = 245_000,
        )
        val queue = listOf(
            A2uiTrackRef("netease://song/2", "霓虹之后", "另一位歌手", "夜航", null, 198_000),
            A2uiTrackRef("netease://song/3", "凌晨三点", "第三位歌手", null, null, 213_000),
        )
        val runtime = A2uiRuntime()
        runtime.registerVerifiedTracks(listOf(track) + queue)
        A2uiAgent.djMessages(track, queue, AiStringsZh).forEach(runtime::submit)

        val handler = A2uiActionHandler(
            navigator = NoopNavigator,
            runtime = runtime,
            onPrompt = { _, _ -> },
            performHaptic = {},
        )

        write("build/dj-phone.png", render(390, 844, runtime, handler, phone = true))
        write("build/dj-desktop.png", render(900, 1100, runtime, handler, phone = false))
    }

    private fun render(
        width: Int,
        height: Int,
        runtime: A2uiRuntime,
        handler: A2uiActionHandler,
        phone: Boolean,
    ): ByteArray {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    A2uiSurfaceHost(
                        runtime = runtime,
                        actionHandler = handler,
                        expressiveMotion = false,
                        modifier = Modifier
                            .then(
                                if (phone) {
                                    Modifier.width(390.dp)
                                } else {
                                    Modifier.widthIn(max = CpSpacing.pageMaxWidth)
                                },
                            )
                            .fillMaxWidth()
                            .padding(horizontal = CpSpacing.pageHorizontal),
                    )
                }
            }
        }
        return try {
            repeat(6) { scene.render(it * 16_666_667L) }
            scene.render(6 * 16_666_667L).encodeToData()?.bytes ?: error("encode failed")
        } finally {
            scene.close()
        }
    }

    private fun write(path: String, bytes: ByteArray) {
        val file = File(path)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private object NoopNavigator : AppNavigator {
        override val depth: Int = 1
        override val currentKey: String? = null
        override fun push(route: AppRoute) {}
        override fun pushRoot(route: AppRoute) {}
        override fun replace(route: AppRoute) {}
        override fun replaceAll(route: AppRoute) {}
        override fun pop(): Boolean = false
        override fun popToRoot() {}
    }
}
