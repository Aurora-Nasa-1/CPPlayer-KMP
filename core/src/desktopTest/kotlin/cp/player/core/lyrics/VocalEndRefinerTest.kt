package cp.player.core.lyrics

import cp.player.core.playback.SyncedLyricLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VocalEndRefinerTest {

    @Test
    fun `explicit end stretched over interlude is marked and capped conservatively`() {
        val lines = listOf(
            SyncedLyricLine(time = 1_000L, text = "海风吹过脸庞"),
            SyncedLyricLine(time = 4_600L, text = "我们说好的永远", endTime = 18_000L),
            SyncedLyricLine(time = 20_000L, text = "怎么就散了"),
            SyncedLyricLine(time = 23_600L, text = "只剩下雨声"),
            SyncedLyricLine(time = 27_200L, text = "落在耳边"),
        )
        val report = SmartKaraokeLrcSynthesizer.synthesizeWithReport(lines)
        val anomaly = report.anomalies.singleOrNull { it.lineIndex == 1 }
        assertNotNull(anomaly, "明确 endTime 覆盖长间奏应被标为异常：${report.anomalies}")
        assertEquals(LongLineReason.EXPLICIT_END_STRETCH, anomaly.reason)

        val sung = report.lines[1].words.last().endTime - lines[1].time
        assertTrue(sung < 8_000L, "异常行不应被拖满 13.4 秒留白（实际 ${sung}ms）")
        assertTrue(sung > 2_000L, "保守截断也不能把整行裁没（实际 ${sung}ms）")
    }

    @Test
    fun `trailing silence in envelope trims anomalous line end`() {
        // 5 秒窗口：前 2 秒有能量，后 3 秒静音留白
        val frameMs = 50
        val rms = FloatArray(100) { i -> if (i < 40) 0.4f else 0.0005f }
        val envelope = AudioEnergyEnvelope(frameMs = frameMs, rms = rms, durationMs = 5_000L)
        val lines = listOf(
            SyncedLyricLine(
                time = 0L,
                text = "海风吹过脸庞",
                words = listOf(
                    SyncedLyricLine.SyncedWord("海", 0L, 500L),
                    SyncedLyricLine.SyncedWord("风", 500L, 1_000L),
                    SyncedLyricLine.SyncedWord("吹", 1_000L, 1_500L),
                    SyncedLyricLine.SyncedWord("过", 1_500L, 2_000L),
                    SyncedLyricLine.SyncedWord("脸庞", 2_000L, 5_000L),
                ),
            ),
        )
        val anomalies = listOf(
            LongLineAnomaly(
                lineIndex = 0,
                startMs = 0L,
                spanMs = 5_000L,
                expectedSingMs = 2_000L,
                reason = LongLineReason.EXPLICIT_END_STRETCH,
            ),
        )
        val hints = VocalEndRefiner.refineLineEnds(lines, anomalies, envelope)
        val refined = hints[0]
        assertNotNull(refined, "应检测到行尾静音并给出收口点")
        assertTrue(refined in 1_900L..2_300L, "收口点应落在能量消失处附近（实际 ${refined}ms）")
    }

    @Test
    fun `continuous energy keeps line end unchanged`() {
        val rms = FloatArray(100) { 0.3f }
        val envelope = AudioEnergyEnvelope(frameMs = 50, rms = rms, durationMs = 5_000L)
        val lines = listOf(
            SyncedLyricLine(
                time = 0L,
                text = "海风吹过脸庞",
                words = listOf(SyncedLyricLine.SyncedWord("海风吹过脸庞", 0L, 5_000L)),
            ),
        )
        val anomalies = listOf(
            LongLineAnomaly(
                lineIndex = 0,
                startMs = 0L,
                spanMs = 5_000L,
                expectedSingMs = 2_000L,
                reason = LongLineReason.EXPLICIT_END_STRETCH,
            ),
        )
        assertTrue(VocalEndRefiner.refineLineEnds(lines, anomalies, envelope).isEmpty())
    }
}
