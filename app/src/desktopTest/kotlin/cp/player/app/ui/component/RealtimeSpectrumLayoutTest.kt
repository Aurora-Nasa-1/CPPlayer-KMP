package cp.player.app.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.TrackSummary
import cp.player.core.spectrum.RealtimeSpectrumSnapshot
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RealtimeSpectrumLayoutTest {

    private fun sampleTrack() = TrackSummary(
        id = "track-1",
        name = "夜航与远方 · 一首非常长的测试歌曲标题用于检查省略号与边界",
        artist = "独立乐队",
        album = null,
        coverUrl = null,
        durationMs = 240_000L,
    )

    private fun sampleSnapshot() = RealtimeSpectrumSnapshot(
        sourceSampleRateHz = 44_100,
        outputSampleRateHz = 48_000,
        bitDepth = 24,
        channels = 2,
        isResampling = true,
        displayMaxHz = 24_000f,
        sourceNyquistHz = 22_050f,
        outputNyquistHz = 24_000f,
        sourcePeakDb = -2.4f,
        sourceRmsDb = -14.8f,
        outputPeakDb = -2.6f,
        outputRmsDb = -15.0f,
        finalPeakDb = -3.1f,
        finalRmsDb = -15.5f,
        sourceCutoffHz = 20_100f,
        outputCutoffHz = 20_000f,
        finalCutoffHz = 19_900f,
        fftSize = 2048,
        active = true,
        resamplerAlgo = 1,
    )

    private fun sampleBins(offset: Float = 0f): FloatArray =
        FloatArray(RT_BIN_COUNT) { i -> -50f + offset + (i % 12) * 1.5f }

    private fun Rect.overlapsStrict(other: Rect): Boolean {
        val horizontalOverlap = left < other.right - 0.5f && right > other.left + 0.5f
        val verticalOverlap = top < other.bottom - 0.5f && bottom > other.top + 0.5f
        return horizontalOverlap && verticalOverlap
    }

    private fun assertNoPairOverlaps(bounds: List<Pair<String, Rect>>) {
        for (i in bounds.indices) {
            for (j in i + 1 until bounds.size) {
                val (aName, a) = bounds[i]
                val (bName, b) = bounds[j]
                assertFalse(
                    a.overlapsStrict(b),
                    "控件重叠: $aName($a) 与 $bName($b)",
                )
            }
        }
    }

    @Test
    fun `phone 360dp compact layout has no overlaps and fits cleanly`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        Box(Modifier.width(340.dp)) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                RealtimeSpectrumContent(
                                    isZh = true,
                                    closeLabel = "关闭",
                                    track = sampleTrack(),
                                    snapshot = sampleSnapshot(),
                                    engineUnsupported = false,
                                    compact = true,
                                    viewMode = RealtimeViewMode.CompareFinal,
                                    onSelectViewMode = {},
                                    renderStyle = RealtimeRenderStyle.Curve,
                                    onToggleRenderStyle = {},
                                    logScale = true,
                                    onToggleLogScale = {},
                                    smoothing = SmoothingSpeed.Medium,
                                    onCycleSmoothing = {},
                                    frozen = false,
                                    onToggleFrozen = {},
                                    onResetPeak = {},
                                    showDiffPanel = false,
                                    onToggleDiffPanel = {},
                                    diffScale = DiffScale.Standard,
                                    onCycleDiffScale = {},
                                    fullMinHz = 20f,
                                    fullMaxHz = 24_000f,
                                    effectiveMinHz = 20f,
                                    effectiveMaxHz = 24_000f,
                                    isZoomed = false,
                                    onApplyZoom = { _, _ -> },
                                    onResetZoom = {},
                                    onZoomAroundCursor = {},
                                    realBins = sampleBins(0f),
                                    outBins = sampleBins(-1.2f),
                                    peakReal = sampleBins(3f),
                                    peakOut = sampleBins(2f),
                                    cursorX = 0.52f,
                                    onCursorMove = {},
                                    onDismiss = {},
                                )
                            }
                        }
                    }
                }
            }
        }

        val headerBounds = listOf(
            "title" to onNodeWithText("实时频谱").fetchSemanticsNode().boundsInRoot,
            "badge" to onNodeWithText("LIVE").fetchSemanticsNode().boundsInRoot,
            "freeze" to onNodeWithContentDescription("冻结").fetchSemanticsNode().boundsInRoot,
            "reset" to onNodeWithContentDescription("重置峰值").fetchSemanticsNode().boundsInRoot,
            "close" to onNodeWithContentDescription("关闭").fetchSemanticsNode().boundsInRoot,
        )
        assertNoPairOverlaps(headerBounds)
        assertTrue(headerBounds.all { it.second.right <= 340.5f }, "标题栏元素超出 340dp 边界: $headerBounds")

        val modeBounds = listOf(
            "srcRes" to onNodeWithText("源/重采样").fetchSemanticsNode().boundsInRoot,
            "preFinal" to onNodeWithText("前/最终").fetchSemanticsNode().boundsInRoot,
            "srcOnly" to onNodeWithText("仅源").fetchSemanticsNode().boundsInRoot,
            "finalOnly" to onNodeWithText("仅最终").fetchSemanticsNode().boundsInRoot,
        )
        assertNoPairOverlaps(modeBounds)
        assertTrue(modeBounds.all { it.second.right <= 340.5f }, "模式切换超出 340dp 边界: $modeBounds")

        val presetBounds = listOf(
            "full" to onNodeWithText("全频").fetchSemanticsNode().boundsInRoot,
            "bass" to onNodeWithText("低频").fetchSemanticsNode().boundsInRoot,
            "high" to onNodeWithText("高频").fetchSemanticsNode().boundsInRoot,
            "edge" to onNodeWithText("过渡带").fetchSemanticsNode().boundsInRoot,
            "zoomOut" to onNodeWithContentDescription("缩小").fetchSemanticsNode().boundsInRoot,
            "zoomIn" to onNodeWithContentDescription("放大").fetchSemanticsNode().boundsInRoot,
        )
        assertNoPairOverlaps(presetBounds)
        assertTrue(presetBounds.all { it.second.right <= 340.5f }, "频段预设超出 340dp 边界: $presetBounds")

        val preCard = onNodeWithText("PRE").fetchSemanticsNode().boundsInRoot
        val finalCard = onNodeWithText("FINAL").fetchSemanticsNode().boundsInRoot
        assertFalse(preCard.overlapsStrict(finalCard), "遥测卡片重叠: $preCard 与 $finalCard")

        val footer = onNodeWithText("FFT 2048 · 192 bins · 30 Hz").fetchSemanticsNode().boundsInRoot
        assertTrue(footer.bottom <= 620f, "精简后手机端高度偏高: bottom=${footer.bottom}")
    }

    @Test
    fun `phone 360dp diff scope header does not overlap when expanded`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        Box(Modifier.width(340.dp)) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                RealtimeDiffScope(
                                    isZh = true,
                                    viewMode = RealtimeViewMode.CompareFinal,
                                    minHz = 20f,
                                    maxHz = 24_000f,
                                    logScale = true,
                                    realBins = sampleBins(0f),
                                    outBins = sampleBins(-1.5f),
                                    diffScale = DiffScale.Standard,
                                    onCycleScale = {},
                                    cursorX = 0.52f,
                                    onCursorMove = {},
                                    compact = true,
                                )
                            }
                        }
                    }
                }
            }
        }

        val leftTitle = onNodeWithText("Δ FIN−PRE").fetchSemanticsNode().boundsInRoot
        val maxText = onNodeWithText("MAX", substring = true).fetchSemanticsNode().boundsInRoot
        val scalePill = onNodeWithText("±12dB", substring = true).fetchSemanticsNode().boundsInRoot
        assertNoPairOverlaps(
            listOf(
                "leftTitle" to leftTitle,
                "maxText" to maxText,
                "scalePill" to scalePill,
            ),
        )
        assertTrue(scalePill.right <= 340.5f, "差异示波器右侧按钮超出边界: $scalePill")
    }

    @Test
    fun `desktop 780dp wide layout renders single-row toolbar and dual scope cleanly`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        Box(Modifier.width(780.dp)) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                RealtimeSpectrumContent(
                                    isZh = true,
                                    closeLabel = "关闭",
                                    track = sampleTrack(),
                                    snapshot = sampleSnapshot(),
                                    engineUnsupported = false,
                                    compact = false,
                                    viewMode = RealtimeViewMode.CompareFinal,
                                    onSelectViewMode = {},
                                    renderStyle = RealtimeRenderStyle.Curve,
                                    onToggleRenderStyle = {},
                                    logScale = true,
                                    onToggleLogScale = {},
                                    smoothing = SmoothingSpeed.Medium,
                                    onCycleSmoothing = {},
                                    frozen = false,
                                    onToggleFrozen = {},
                                    onResetPeak = {},
                                    showDiffPanel = true,
                                    onToggleDiffPanel = {},
                                    diffScale = DiffScale.Standard,
                                    onCycleDiffScale = {},
                                    fullMinHz = 20f,
                                    fullMaxHz = 24_000f,
                                    effectiveMinHz = 20f,
                                    effectiveMaxHz = 24_000f,
                                    isZoomed = false,
                                    onApplyZoom = { _, _ -> },
                                    onResetZoom = {},
                                    onZoomAroundCursor = {},
                                    realBins = sampleBins(0f),
                                    outBins = sampleBins(-1.2f),
                                    peakReal = sampleBins(3f),
                                    peakOut = sampleBins(2f),
                                    cursorX = 0.52f,
                                    onCursorMove = {},
                                    onDismiss = {},
                                )
                            }
                        }
                    }
                }
            }
        }

        val controls = listOf(
            "srcRes" to onNodeWithText("源/重采样").fetchSemanticsNode().boundsInRoot,
            "preFinal" to onNodeWithText("前/最终").fetchSemanticsNode().boundsInRoot,
            "diff" to onNodeWithText("差异 Δ").fetchSemanticsNode().boundsInRoot,
            "style" to onNodeWithText("曲线").fetchSemanticsNode().boundsInRoot,
            "scale" to onNodeWithText("LOG").fetchSemanticsNode().boundsInRoot,
            "smooth" to onNodeWithText("中").fetchSemanticsNode().boundsInRoot,
        )
        assertNoPairOverlaps(controls)
        assertTrue(controls.all { it.second.right <= 780.5f }, "宽屏工具栏超出 780dp 边界: $controls")

        val diffTitle = onNodeWithText("差异 Δ (FINAL − PRE)").fetchSemanticsNode().boundsInRoot
        val scalePill = onNodeWithText("[±12 dB]", substring = true).fetchSemanticsNode().boundsInRoot
        assertFalse(diffTitle.overlapsStrict(scalePill), "宽屏差异示波器标题重叠")
    }
}
