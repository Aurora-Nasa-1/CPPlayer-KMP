package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.playback.PlaybackUiState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MiniPlayerDesktopBarVisualTest {

    private fun render(width: Int, mode: ThemeMode, output: String, scale: Float = 1f) {
        val scene = ImageComposeScene(width = width, height = 158, density = Density(1f, scale)) {
            CpTheme(themeMode = mode) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        MiniPlayerDesktopBar(
                            state = PlaybackUiState(
                                positionMs = 91_000L,
                                durationMs = 218_000L,
                                isPlaying = true,
                                shuffleEnabled = true,
                            ),
                            isFavorite = true,
                            qualityLevel = "lossless",
                            cover = {
                                Box(
                                    Modifier.size(48.dp)
                                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                                )
                            },
                            info = {
                                androidx.compose.foundation.layout.Column {
                                    CpText("风穿过月台", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    CpText("白昼观测站", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            },
                            onTogglePlay = {},
                            onSkipPrev = {},
                            onSkipNext = {},
                            onShuffle = {},
                            onRepeat = {},
                            onLike = {},
                            onQueue = {},
                            onMore = {},
                            onVolumeChange = {},
                            onQualityChange = {},
                        )
                    }
                }
            }
        }
        try {
            val bytes = scene.render().encodeToData()?.bytes ?: error("PNG encoding failed")
            val file = File("build/mini-player/$output.png")
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
            assertTrue(bytes.size > 2_000, "桌面 MiniPlayer 出图不应为空")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `桌面迷你播放器窄宽与宽屏布局离屏出图`() {
        render(336, ThemeMode.DARK, "desktop-stacked")
        render(544, ThemeMode.LIGHT, "desktop-large-text", scale = 2f)
        render(640, ThemeMode.LIGHT, "desktop-inline")
        render(900, ThemeMode.LIGHT, "desktop-light")
        render(1440, ThemeMode.DARK, "desktop-dark")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun transportAndToolsSurviveWindowResizing() = runComposeUiTest {
        val size = mutableStateOf(320)
        val scale = mutableStateOf(1f)
        val taps = mutableListOf<Int>()
        val labels = mutableListOf<String>()
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale.value)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    val s = cpStrings().player
                    labels.clear()
                    labels.addAll(listOf(s.like, s.shuffle, s.previousTrack, s.playOrPause(true), s.nextTrack, s.repeat, s.queue, s.more))
                    Box(Modifier.width(size.value.dp)) {
                        MiniPlayerDesktopBar(
                            state = PlaybackUiState(isPlaying = true),
                            isFavorite = false,
                            qualityLevel = "standard",
                            cover = { Box(Modifier.size(48.dp)) },
                            info = { CpText("Sundown · Very Long Album Name", maxLines = 1) },
                            onLike = { taps.add(0) }, onShuffle = { taps.add(1) },
                            onSkipPrev = { taps.add(2) }, onTogglePlay = { taps.add(3) },
                            onSkipNext = { taps.add(4) }, onRepeat = { taps.add(5) },
                            onQueue = { taps.add(6) }, onMore = { taps.add(7) },
                            onVolumeChange = {}, onQualityChange = {},
                        )
                    }
                }
            }
        }
        for ((width, fontScale) in listOf(320 to 1f, 544 to 2f, 640 to 1f, 900 to 1f)) {
            runOnIdle { size.value = width; scale.value = fontScale }
            waitForIdle()
            val bounds = labels.toList().mapIndexed { index, label ->
                val node = onNodeWithContentDescription(label)
                val rect = node.fetchSemanticsNode().boundsInRoot
                assertTrue(rect.width >= 40 && rect.height >= 40, "$width $label $rect")
                node.performClick()
                assertEquals(index, taps.last())
                rect
            }
            for ((index, box) in bounds.withIndex()) {
                for (other in bounds.take(index)) assertTrue(!box.overlaps(other), "$width $box overlaps $other")
            }
            if (width == 900) assertTrue(kotlin.math.abs(bounds[3].center.x - width / 2f) < 2f)
        }
    }

    @Test
    fun `桌面底栏进度拖到四分之一时定位误差小于百分之一`() {
        val seeks = mutableStateListOf<Long>()
        val scene = ImageComposeScene(width = 900, height = 64, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    CpMinimalSeekBar(
                        positionMs = 0L,
                        durationMs = 240_000L,
                        onSeek = seeks::add,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                            .padding(horizontal = 12.dp),
                    )
                }
            }
        }
        try {
            scene.sendPointerEvent(
                PointerEventType.Press,
                Offset(30f, 10f),
                Offset.Zero,
                0L,
                PointerType.Mouse,
            )
            scene.sendPointerEvent(
                PointerEventType.Move,
                Offset(231f, 10f),
                Offset(201f, 0f),
                16_000_000L,
                PointerType.Mouse,
            )
            scene.sendPointerEvent(
                PointerEventType.Release,
                Offset(231f, 10f),
                Offset.Zero,
                32_000_000L,
                PointerType.Mouse,
            )
            val actual = seeks.lastOrNull() ?: error("拖拽没有发出 seek")
            val fraction = actual / 240_000f
            assertTrue(
                kotlin.math.abs(fraction - 0.25f) < 0.01f,
                "拖到轨道约 25% 应定位到约 60s，实际 ${actual}ms (${fraction * 100}%)",
            )
        } finally {
            scene.close()
        }
    }
}
