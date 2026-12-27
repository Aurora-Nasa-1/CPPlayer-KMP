package cp.player.app.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackSeekStateTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `seek holds until the engine arrives or times out and clears on track change`() = runComposeUiTest {
        mainClock.autoAdvance = false
        val track = mutableStateOf("a")
        val duration = mutableStateOf(0L)
        val position = mutableStateOf(0L)
        val seeks = mutableListOf<Long>()
        setContent {
            CpTheme(themeMode = ThemeMode.LIGHT) {
                Column {
                    CpMinimalSeekBar(position.value, duration.value, { seeks += it }, trackKey = track.value)
                    CpExpressiveSlider(position.value, duration.value, { seeks += it }, trackKey = track.value)
                    CpSeekBar(position.value, duration.value, { seeks += it }, trackKey = track.value, waveFlowing = false)
                    CpWaveSeekBar(
                        positionMs = position.value,
                        durationMs = duration.value,
                        isPlaying = false,
                        enabled = true,
                        onSeek = { seeks += it },
                        trackKey = track.value,
                        contentDescription = "Timeline",
                    )
                }
            }
        }

        val sliders = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        fun checkPosition(expectedMs: Long) {
            mainClock.advanceTimeBy(64L)
            val nodes = sliders.fetchSemanticsNodes()
            assertEquals(4, nodes.size)
            for (node in nodes) {
                val progress = node.config[SemanticsProperties.ProgressBarRangeInfo]
                // 波形滑块沿用原有的比例语义，其他三种时间轴以毫秒为单位。
                val wave = node.config.contains(SemanticsProperties.ContentDescription)
                val end = if (wave) 1f else duration.value.toFloat()
                val expected = if (wave) expectedMs.toFloat() / duration.value else expectedMs.toFloat()
                assertEquals(end, progress.range.endInclusive)
                assertEquals(expected, progress.current, 0.00001f)
            }
        }
        fun seek(targetMs: Long) {
            seeks.clear()
            repeat(4) { i ->
                val value = if (i == 3) targetMs.toFloat() / duration.value else targetMs.toFloat()
                sliders[i].performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
            }
            checkPosition(targetMs)
            assertEquals(List(4) { targetMs }, seeks)
        }

        // 引擎先提供曲目，再提供时长。
        mainClock.advanceTimeBy(64L)
        runOnUiThread { duration.value = 240_000L }
        checkPosition(0L)
        seek(120_000L)
        runOnUiThread { position.value = 118_000L }
        checkPosition(118_000L)

        // 引擎未追上时，普通进度更新不能重置 5 秒超时。
        seek(20_000L)
        mainClock.advanceTimeBy(4_000L)
        runOnUiThread { position.value = 119_000L }
        checkPosition(20_000L)
        mainClock.advanceTimeBy(1_100L)
        checkPosition(119_000L)

        seek(200_000L)
        runOnUiThread {
            track.value = "b"
            duration.value = 30_000L
            position.value = 4_000L
        }
        checkPosition(4_000L)
    }
}
