package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.PngImage
import cp.player.app.i18n.cpStrings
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

        // 两种封面都可以居中，比较整个舞台，避免依赖某个占位图像素的颜色。
        val changedSamples = (100 until 500 step 8).sumOf { y ->
            (32 until 358 step 8).count { x -> singlePoster.getRGB(x, y) != threePanePlayer.getRGB(x, y) }
        }
        assertTrue(changedSamples > 50, "海报和经典模式应有不同的封面布局")
        // 歌词页中心区域应渲染歌词槽位色
        assertEquals(0xFF1B3A2F.toInt(), threePaneLyrics.getRGB(180, 360))
        // 评论页中心区域应渲染评论槽位色
        assertEquals(0xFF222A3A.toInt(), threePaneComments.getRGB(195, 420))
    }

    @Test
    fun `poster retains cover title and artist at narrow widths and large font scales`() {
        renderExpressive(
            width = 360,
            height = 720,
            fileName = "build/m3e-player-classic.png",
            config = MobilePlayerCustomConfig(posterMode = false),
        )
        renderExpressive(
            width = 320,
            height = 480,
            fileName = "build/m3e-player-compact.png",
            config = MobilePlayerCustomConfig(threePaneEnabled = true, controlsScale = 1.15f),
            fontScale = 1.5f,
        )
        renderExpressive(
            width = 360,
            height = 640,
            fileName = "build/m3e-player-large-type.png",
            config = MobilePlayerCustomConfig(useWavySeekBar = false),
            fontScale = 2f,
        )
        renderExpressive(
            width = 1080,
            height = 2340,
            fileName = "build/m3e-player-dense.png",
            config = MobilePlayerCustomConfig(),
            density = 3f,
        )
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `minimal controls remain visible after large text measures the header`() = runComposeUiTest {
        val state = PlaybackUiState(
            currentTrack = TrackSummary(
                id = "local://compact",
                name = "小窗测试 · 带有长标题的本地音频",
                artist = "本地艺术家",
                album = "本地专辑",
                coverUrl = null,
                durationMs = 180_000L,
            ),
            durationMs = 180_000L,
        )
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    MobileNowPlayingLayout(
                        state = state,
                        config = MobilePlayerCustomConfig(style = MobilePlayerStyle.Minimal),
                        lyricsExpanded = false,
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
                        onComments = {},
                        onMore = {},
                        onCast = {},
                        onShuffle = {},
                        onRepeat = {},
                        modifier = Modifier.size(320.dp, 480.dp),
                        lyricsContent = {},
                    )
                }
            }
        }
        fun bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val art = bounds("player-artwork")
        val title = bounds("player-track-title")
        val controls = bounds("player-transport")
        val play = bounds("player-play-pause")
        val queue = bounds("player-queue")
        assertTrue(art.height >= 48f && art.bottom <= title.top)
        assertTrue(title.height > 0f && title.bottom <= controls.top)
        assertTrue(play.height >= 48f && play.bottom <= queue.top)
        assertTrue(queue.height >= 48f && queue.bottom <= 480f)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `pager and transport expose distinct accessible actions including buffering`() = runComposeUiTest {
        val clicks = mutableListOf<Int>()
        lateinit var labels: List<String>
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    val s = cpStrings().player
                    SideEffect {
                        labels = listOf(s.tabLyrics, s.tabSong, s.tabComments, s.previousTrack, s.playOrPause(true), s.nextTrack)
                    }
                    Column(Modifier.width(288.dp)) {
                        ExpressiveThreePaneDots(currentPage = 1, supportsComments = true, onSelect = { clicks.add(it) })
                        CpExpressiveTransportCluster(
                            isPlaying = true,
                            isBuffering = true,
                            onPrevious = { clicks.add(3) },
                            onTogglePlay = { clicks.add(4) },
                            onNext = { clicks.add(5) },
                        )
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithContentDescription(labels[1]).assertIsSelected()
        labels.forEach { label ->
            val node = onNodeWithContentDescription(label)
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.width >= 48f && bounds.height >= 48f, "$label $bounds")
            node.performClick()
        }
        assertEquals((0..5).toList(), clicks)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `seek range follows a late duration and subsequent track changes`() = runComposeUiTest {
        val duration = mutableStateOf(0L)
        val song = mutableStateOf("first")
        val seeks = mutableListOf<Long>()
        setContent {
            CpTheme(themeMode = ThemeMode.DARK) {
                Column(Modifier.width(280.dp)) {
                    CpExpressiveSlider(
                        positionMs = 0L,
                        durationMs = duration.value,
                        enabled = duration.value > 0L,
                        trackKey = song.value,
                        onSeek = { seeks.add(it) },
                    )
                    CpSeekBar(
                        positionMs = 0L,
                        durationMs = duration.value,
                        enabled = duration.value > 0L,
                        trackKey = song.value,
                        onSeek = { seeks.add(it) },
                    )
                }
            }
        }
        val controls = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        assertEquals(2, controls.fetchSemanticsNodes().size)
        val sliders = listOf(controls[0], controls[1])
        sliders.forEach { it.assertIsNotEnabled() }
        listOf("first" to 240_000L, "second" to 90_000L).forEach { (id, length) ->
            runOnIdle {
                song.value = id
                duration.value = length
            }
            sliders.forEach { slider ->
                val range = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
                assertEquals(length.toFloat(), range.range.endInclusive)
                slider.performSemanticsAction(SemanticsActions.SetProgress) { setProgress ->
                    setProgress(length * 0.5f)
                }
            }
        }
        assertEquals(listOf(120_000L, 120_000L, 45_000L, 45_000L), seeks)
    }

    private fun renderExpressive(
        width: Int,
        height: Int,
        fileName: String,
        config: MobilePlayerCustomConfig,
        threePanePage: Int = 1,
        fontScale: Float = 1f,
        density: Float = 1f,
    ): PngImage {
        val bounds = mutableMapOf<String, Rect>()
        fun capture(name: String) = Modifier.onGloballyPositioned { bounds[name] = it.boundsInRoot() }
        val track = TrackSummary(
            id = "local://audio/midnight-express",
            name = "Midnight Express (Live)",
            artist = "Nils Frahm",
            album = "Spaces",
            coverUrl = null,
            durationMs = 240_000L,
        )
        val scene = ImageComposeScene(width = width, height = height, density = Density(density, fontScale)) {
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
                        artworkModifier = capture("cover"),
                        titleModifier = capture("title"),
                        artistModifier = capture("artist"),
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
            if (threePanePage == 1) {
                val cover = bounds.getValue("cover")
                val title = bounds.getValue("title")
                val artist = bounds.getValue("artist")
                assertTrue(cover.width >= 48 * density && cover.height >= 48 * density, "$fileName $bounds")
                assertTrue(title.height >= 14 * density && artist.height >= 12 * density, "$fileName $bounds")
                assertTrue(title.bottom <= artist.top + 1f, "$fileName $bounds")
                assertFalse(cover.overlaps(title) || cover.overlaps(artist), "$fileName $bounds")
            }
            return image
        } finally {
            scene.close()
        }
    }
}
