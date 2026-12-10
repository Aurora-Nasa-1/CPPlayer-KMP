package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import cp.player.app.PngImage
import cp.player.app.readPng
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.util.MergedPlayMode
import cp.player.app.ui.util.next
import cp.player.app.ui.util.resolveMergedPlayMode
import cp.player.app.ui.util.toPlaybackModes
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 手机端 M3E 表现力播放页回归测试：
 * - 校验合并播放模式按钮的状态机流转；
 * - 校验旧版三段式配置向 M3E 表现力的平滑迁移与默认开关；
 * - 离屏渲染验证标准单页与三段横滑布局（经典 / 海报 / 歌词 / 评论页）均正常出图且不裁切。
 */
class MobileExpressivePlayerTest {

    @Test
    fun `merged play mode cycles cleanly across sequential, repeat all, repeat one and shuffle`() {
        var repeat = RepeatMode.OFF
        var shuffle = false
        val visited = mutableListOf<MergedPlayMode>()

        repeat(4) {
            val current = resolveMergedPlayMode(repeat, shuffle)
            visited += current
            val (nextRepeat, nextShuffle) = current.next().toPlaybackModes()
            repeat = nextRepeat
            shuffle = nextShuffle
        }

        assertEquals(
            listOf(
                MergedPlayMode.SEQUENTIAL,
                MergedPlayMode.REPEAT_ALL,
                MergedPlayMode.REPEAT_ONE,
                MergedPlayMode.SHUFFLE,
            ),
            visited,
        )
        assertEquals(RepeatMode.OFF, repeat)
        assertFalse(shuffle)
    }

    @Test
    fun `legacy three_pane storage key falls back to expressive and threePaneEnabled defaults false`() {
        assertEquals(MobilePlayerStyle.Expressive, MobilePlayerStyle.fromStorageKey("three_pane"))
        assertEquals(MobilePlayerStyle.Expressive, MobilePlayerStyle.fromStorageKey(null))
        assertEquals(MobilePlayerStyle.Minimal, MobilePlayerStyle.fromStorageKey("minimal"))

        val defaults = MobilePlayerCustomConfig()
        assertEquals(MobilePlayerStyle.Expressive, defaults.style)
        assertFalse(defaults.threePaneEnabled, "三段式默认必须关闭")
        assertTrue(defaults.useWavySeekBar, "M3E 波浪进度条默认开启")
    }

    @Test
    fun `renders single-pane and three-pane M3E layouts across phone viewports`() {
        val singlePoster = renderExpressive(
            width = 390,
            height = 844,
            fileName = "build/m3e-player-single-poster.png",
            config = MobilePlayerCustomConfig(
                style = MobilePlayerStyle.Expressive,
                threePaneEnabled = false,
                posterMode = true,
                useWavySeekBar = true,
            ),
        )
        val threePanePlayer = renderExpressive(
            width = 390,
            height = 844,
            fileName = "build/m3e-player-threepane-main.png",
            config = MobilePlayerCustomConfig(
                style = MobilePlayerStyle.Expressive,
                threePaneEnabled = true,
                posterMode = false,
                useWavySeekBar = true,
            ),
            threePanePage = 1,
        )
        val threePaneLyrics = renderExpressive(
            width = 360,
            height = 720,
            fileName = "build/m3e-player-threepane-lyrics.png",
            config = MobilePlayerCustomConfig(
                style = MobilePlayerStyle.Expressive,
                threePaneEnabled = true,
                posterMode = true,
                useWavySeekBar = false,
            ),
            threePanePage = 0,
        )
        val threePaneComments = renderExpressive(
            width = 390,
            height = 844,
            fileName = "build/m3e-player-threepane-comments.png",
            config = MobilePlayerCustomConfig(
                style = MobilePlayerStyle.Expressive,
                threePaneEnabled = true,
                posterMode = true,
                useWavySeekBar = true,
            ),
            threePanePage = 2,
        )

        assertNotEquals(singlePoster.getRGB(195, 400), threePanePlayer.getRGB(195, 400))
        // 歌词页中心区域应渲染歌词槽位色
        assertEquals(0xFF1B3A2F.toInt(), threePaneLyrics.getRGB(180, 360))
        // 评论页中心区域应渲染评论槽位色
        assertEquals(0xFF222A3A.toInt(), threePaneComments.getRGB(195, 420))
    }

    private fun renderExpressive(
        width: Int,
        height: Int,
        fileName: String,
        config: MobilePlayerCustomConfig,
        threePanePage: Int = 1,
    ): PngImage {
        val track = TrackSummary(
            id = "local://audio/midnight-express",
            name = "Midnight Express (Live)",
            artist = "Nils Frahm",
            album = "Spaces",
            coverUrl = null,
            durationMs = 240_000L,
        )
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF252A31), Color(0xFF14171B)),
                        ),
                    ),
                ) {
                    MobileExpressiveNowPlayingLayout(
                        state = PlaybackUiState(
                            currentTrack = track,
                            isPlaying = true,
                            positionMs = 80_000L,
                            durationMs = 240_000L,
                            isFavorite = true,
                            repeatMode = RepeatMode.ALL,
                            shuffleEnabled = false,
                            sourceQualityLabel = "FLAC · 24bit",
                        ),
                        config = config,
                        lyricsExpanded = false,
                        threePanePage = threePanePage,
                        supportsComments = true,
                        onBack = {},
                        onToggleLyrics = {},
                        onToggleTranslation = {},
                        onTogglePlay = {},
                        onSeek = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onLike = {},
                        onArtistClick = null,
                        onQueue = {},
                        onMore = {},
                        onTogglePosterMode = {},
                        onCyclePlayMode = {},
                        modifier = Modifier.fillMaxSize(),
                        lyricsContent = { modifier ->
                            Box(modifier.background(Color(0xFF1B3A2F)))
                        },
                        commentsContent = { modifier ->
                            Box(modifier.background(Color(0xFF222A3A)))
                        },
                    )
                }
            }
        }
        try {
            scene.render()
            val bytes = scene.render().encodeToData()?.bytes ?: error("ImageComposeScene PNG encode failed")
            val image = readPng(bytes)
            val out = File(fileName)
            out.parentFile?.mkdirs()
            out.writeBytes(bytes)
            return image
        } finally {
            scene.close()
        }
    }
}
