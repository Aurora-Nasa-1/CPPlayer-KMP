package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.ui.component.PlayerPanelHost
import cp.player.app.ui.component.playerQualityLabel
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import cp.player.core.playback.SyncedLyricLine
import kotlinx.coroutines.flow.flowOf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TabletAndDesktopPlayerVisualTest {

    private fun sampleState(): PlaybackUiState {
        val track = TrackSummary(
            id = "netease:1001",
            name = "琥珀色の八月 (August in Amber)",
            artist = "星灯り楽団",
            album = "風の停車場",
            coverUrl = null,
            durationMs = 261_000L,
            artists = listOf(ArtistSummary(id = 1L, name = "星灯り楽団", avatarUrl = null)),
        )
        // 虚构曲目保留中日双语和长标题，所有截图都可在离线环境重现。
        val lines = listOf(
            SyncedLyricLine(time = 0L, text = "風が切符をめくるたび", translation = "每当风掀起车票的一角"),
            SyncedLyricLine(time = 4_000L, text = "窓に八月の海がひらく", translation = "八月的海在车窗里展开"),
            SyncedLyricLine(time = 8_000L, text = "波の数だけ光る駅", translation = "一座座车站随海浪闪烁"),
            SyncedLyricLine(time = 12_000L, text = "帰りの時刻はまだ書かない", translation = "先不写下归程的时刻"),
        )
        return PlaybackUiState(
            currentTrack = track,
            isPlaying = true,
            positionMs = 4_800L,
            durationMs = 261_000L,
            isFavorite = true,
            repeatMode = RepeatMode.ALL,
            shuffleEnabled = true,
            volume = 0.72f,
            sourceQualityLabel = "Hi-Res 96kHz/24bit",
            lyrics = LyricsState.Success(lines),
            queue = listOf(
                QueueItem(
                    mediaId = track.id,
                    title = track.name,
                    artist = track.artist,
                    album = track.album,
                    coverUrl = track.coverUrl,
                    durationMs = track.durationMs,
                ),
                QueueItem(
                    mediaId = "netease:1002",
                    title = "灯台の窓",
                    artist = "星灯り楽団",
                    album = "海に帰る",
                    coverUrl = null,
                    durationMs = 213_000L,
                ),
            ),
            currentIndex = 0,
        )
    }

    // 歌词列表会在布局后定位当前行，封面和歌词也有入场动效。固定帧时钟避免只截到空白首帧。
    private fun ImageComposeScene.settledPng(): ByteArray {
        for (millis in listOf(0L, 16L, 32L, 80L, 160L, 300L, 500L)) {
            render(millis * 1_000_000L)
        }
        return render(720_000_000L).encodeToData()?.bytes ?: error("PNG encoding failed")
    }

    @Test
    fun `short landscape handset and split tablet retain cover and controls`() {
        val state = sampleState()
        val position = flowOf(state.positionMs)
        renderWindow("phone-player-landscape", 640, 320, Density(1f, 1.3f)) { cover ->
            LandscapePlayerScreen(
                state = state,
                positionFlow = position,
                initialPositionMs = state.positionMs,
                artworkModifier = cover,
                onBack = {},
                onTogglePlay = {},
                onSeek = {},
                onSkipNext = {},
                onSkipPrev = {},
                onRepeat = {},
                onShuffle = {},
                onLike = {},
                onPlayAt = {},
                onMove = { _, _ -> },
                onRemoveQueue = {},
                onClearQueue = {},
            )
        }
        renderWindow("tablet-player-compact", 800, 500, Density(1f, 1.5f)) { cover ->
            TabletPlayerLayout(
                state = state,
                artworkModifier = cover,
                onBack = {},
                onTogglePlay = {},
                onSeek = {},
                onSkipNext = {},
                onSkipPrev = {},
                onRepeat = {},
                onShuffle = {},
                onLike = {},
                onPlayAt = {},
                onMove = { _, _ -> },
            )
        }
    }

    @Test
    fun `quality labels have no leading separator when the codec is blank`() {
        val state = sampleState().copy(
            sourceQualityLabel = " ",
            formatInfo = AudioFormatInfo(codecName = " ", bitDepth = 16, sampleRate = 44_100),
        )
        assertEquals("16bit · 44kHz", state.playerQualityLabel())
        assertEquals("Hi-Res · 16bit · 44kHz", state.copy(sourceQualityLabel = "Hi-Res").playerQualityLabel())
        assertEquals(null, state.copy(formatInfo = AudioFormatInfo(codecName = "")).playerQualityLabel())
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `630 by 320 landscape keeps transport inside system bars at 200 percent text`() = runComposeUiTest {
        val state = sampleState().copy(
            sourceQualityLabel = null,
            formatInfo = AudioFormatInfo(codecName = "RAW", bitDepth = 16, sampleRate = 44_100),
        )
        val position = flowOf(state.positionMs)
        val clicks = mutableListOf<String>()
        val seeks = mutableListOf<Long>()
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 2f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        Box(
                            Modifier.size(630.dp, 320.dp)
                                .windowInsetsPadding(WindowInsets(left = 32.dp, top = 24.dp, bottom = 24.dp)),
                        ) {
                            LandscapePlayerScreen(
                                state = state,
                                positionFlow = position,
                                initialPositionMs = state.positionMs,
                                onBack = {},
                                onTogglePlay = { clicks += "play" },
                                onSeek = { seeks += it },
                                onSkipNext = { clicks += "next" },
                                onSkipPrev = { clicks += "prev" },
                                onRepeat = {},
                                onShuffle = {},
                                onLike = {},
                                onPlayAt = {},
                                onMove = { _, _ -> },
                                onRemoveQueue = {},
                                onClearQueue = {},
                            )
                        }
                    }
                }
            }
        }
        val labels = CpStrings.zh.player
        val keys = listOf(labels.previousTrack, labels.playOrPause(true), labels.nextTrack)
            .map { onNodeWithContentDescription(it) }
        val slider = onNodeWithTag("player-seek", useUnmergedTree = true)
        val seek = slider.fetchSemanticsNode().boundsInRoot
        assertTrue(seek.height >= 48 && seek.left >= 32 && seek.right <= 630 && seek.top >= 24, "Seek $seek")
        val bounds = keys.map { it.fetchSemanticsNode().touchBoundsInRoot }
        bounds.forEachIndexed { index, box ->
            assertTrue(box.width >= 48 && box.height >= 48, "Small control $box")
            assertTrue(box.left >= 32 && box.right <= 630 && box.top >= seek.bottom && box.bottom <= 296, "Clipped control $box")
            assertFalse(bounds.take(index).any { it.overlaps(box) })
        }
        // 靠近触控区上下边缘点击，确保整块区域可以定位进度，而非只有中央的可见波形。
        slider.performTouchInput { click(Offset(width * 0.25f, center.y - 21f)) }
        slider.performTouchInput { click(Offset(width * 0.75f, center.y + 21f)) }
        assertEquals(2, seeks.size)
        assertTrue(seeks[0] in 1L until state.durationMs / 2 && seeks[1] in state.durationMs / 2 until state.durationMs)
        keys.forEach { it.performTouchInput { click() } }
        assertEquals(listOf("prev", "play", "next"), clicks)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `queue follows the player between phone landscape and tablet until dismissed`() = runComposeUiTest {
        // 播放页与队列浮层均有持续动效，只推进本次切换需要的帧。
        mainClock.autoAdvance = false
        val tablet = mutableStateOf(false)
        val state = sampleState().copy(isPlaying = false)
        val position = flowOf(state.positionMs)
        val strings = CpStrings.zh.player
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        PlayerPanelHost {
                            if (tablet.value) {
                                TabletPlayerLayout(
                                    state = state, onBack = {}, onTogglePlay = {}, onSeek = {},
                                    onSkipNext = {}, onSkipPrev = {}, onRepeat = {}, onShuffle = {},
                                    onLike = {}, onPlayAt = {}, onMove = { _, _ -> },
                                    modifier = Modifier.size(900.dp, 600.dp),
                                )
                            } else {
                                Box(Modifier.size(630.dp, 320.dp)) {
                                    LandscapePlayerScreen(
                                        state = state, positionFlow = position,
                                        initialPositionMs = state.positionMs, onBack = {},
                                        onTogglePlay = {}, onSeek = {}, onSkipNext = {}, onSkipPrev = {},
                                        onRepeat = {}, onShuffle = {}, onLike = {}, onPlayAt = {},
                                        onMove = { _, _ -> }, onRemoveQueue = {}, onClearQueue = {},
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        fun resize(toTablet: Boolean) {
            runOnUiThread { tablet.value = toTablet }
            mainClock.advanceTimeBy(640L)
        }

        mainClock.advanceTimeBy(320L)
        val toggle = onNodeWithContentDescription(strings.showQueue)
        toggle.assertIsNotSelected().performClick()
        mainClock.advanceTimeBy(320L)
        toggle.assertIsSelected()
        resize(toTablet = true)
        onNodeWithText(strings.queueUpNext).assertIsDisplayed()
        resize(toTablet = false)
        toggle.assertIsSelected().performClick()
        mainClock.advanceTimeBy(320L)
        toggle.assertIsNotSelected()
        resize(toTablet = true)
        onNodeWithText(strings.queueUpNext).assertDoesNotExist()
    }

    @Test
    fun `desktop player adapts to low height scaling and ultrawide monitors`() {
        val state = sampleState()
        val player: @Composable (Modifier) -> Unit = { cover ->
            DesktopPlayerLayout(
                state = state,
                artworkModifier = cover,
                volume = state.volume,
                onVolumeChange = {},
                onBack = {},
                onTogglePlay = {},
                onSeek = {},
                onSkipNext = {},
                onSkipPrev = {},
                onRepeat = {},
                onShuffle = {},
                onLike = {},
                onPlayAt = {},
                onMove = { _, _ -> },
            )
        }
        renderWindow("desktop-player-minimum", 640, 540, Density(1f), player)
        renderWindow("desktop-player-compact", 840, 520, Density(1f, 1.5f), player)
        renderWindow("desktop-player-scaled", 1920, 1080, Density(1.5f), player)
        renderWindow("desktop-player-ultrawide", 2560, 1080, Density(1f), player)
    }

    private fun renderWindow(
        name: String,
        width: Int,
        height: Int,
        density: Density,
        player: @Composable (Modifier) -> Unit,
    ) {
        var art = Rect.Zero
        val scene = ImageComposeScene(width = width, height = height, density = density) {
            CpTheme(themeMode = ThemeMode.LIGHT) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    player(Modifier.onGloballyPositioned { art = it.boundsInRoot() })
                }
            }
        }
        try {
            val bytes = scene.settledPng()
            File("build/$name.png").apply {
                parentFile?.mkdirs()
                writeBytes(bytes)
            }
            val minCover = 48f * density.density
            assertTrue(art.width >= minCover && art.height >= minCover, "$name $art")
            assertTrue(art.right <= width + 1f && art.bottom <= height + 1f, "$name $art")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `tablet portrait player renders cleanly`() {
        val state = sampleState()
        val scene = ImageComposeScene(width = 720, height = 1040, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    TabletPlayerLayout(
                        state = state,
                        onBack = {},
                        onTogglePlay = {},
                        onSeek = {},
                        onSkipNext = {},
                        onSkipPrev = {},
                        onRepeat = {},
                        onShuffle = {},
                        onLike = {},
                        onPlayAt = {},
                        onMove = { _, _ -> },
                    )
                }
            }
        }
        val png = try {
            scene.settledPng()
        } finally {
            scene.close()
        }
        File("build/tablet-player-portrait.png").apply {
            parentFile?.mkdirs()
            writeBytes(png)
        }
        assertTrue(png.size > 10_000, "平板竖屏播放页渲染体积过小: ${png.size} bytes")
    }

    @Test
    fun `tablet landscape player renders cleanly`() {
        val state = sampleState()
        val scene = ImageComposeScene(width = 1120, height = 760, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    TabletPlayerLayout(
                        state = state,
                        onBack = {},
                        onTogglePlay = {},
                        onSeek = {},
                        onSkipNext = {},
                        onSkipPrev = {},
                        onRepeat = {},
                        onShuffle = {},
                        onLike = {},
                        onPlayAt = {},
                        onMove = { _, _ -> },
                    )
                }
            }
        }
        val png = try {
            scene.settledPng()
        } finally {
            scene.close()
        }
        File("build/tablet-player-landscape.png").apply {
            parentFile?.mkdirs()
            writeBytes(png)
        }
        assertTrue(png.size > 10_000, "平板横屏播放页渲染体积过小: ${png.size} bytes")
    }

    @Test
    fun `desktop player renders cleanly in dark and light modes`() {
        val state = sampleState()
        listOf(ThemeMode.DARK to "desktop-player-dark.png", ThemeMode.LIGHT to "desktop-player-light.png").forEach { (mode, fileName) ->
            val scene = ImageComposeScene(width = 1440, height = 900, density = Density(1f)) {
                CpTheme(themeMode = mode) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        DesktopPlayerLayout(
                            state = state,
                            volume = state.volume,
                            onVolumeChange = {},
                            onBack = {},
                            onTogglePlay = {},
                            onSeek = {},
                            onSkipNext = {},
                            onSkipPrev = {},
                            onRepeat = {},
                            onShuffle = {},
                            onLike = {},
                            onPlayAt = {},
                            onMove = { _, _ -> },
                        )
                    }
                }
            }
            val png = try {
                scene.settledPng()
            } finally {
                scene.close()
            }
            File("build/$fileName").apply {
                parentFile?.mkdirs()
                writeBytes(png)
            }
            assertTrue(png.size > 10_000, "桌面播放页 ($fileName) 渲染体积过小: ${png.size} bytes")
        }
    }
}
