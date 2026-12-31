package cp.player.core.lyrics

import cp.player.core.playback.LyricAlignment
import cp.player.core.playback.LyricsParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricSyncEngineTest {

    @Test
    fun `parses plain text with duet and background prefixes`() {
        val draft = LyricSyncEngine.fromRawText(
            """
            [v1] 第一句主唱
            [duet] 第二句对唱
            [bg] 和声伴唱
            """.trimIndent(),
        )
        assertEquals(3, draft.size)
        assertEquals(LyricAlignment.START, draft[0].alignment)
        assertEquals("第一句主唱", draft[0].text)
        assertEquals(LyricAlignment.END, draft[1].alignment)
        assertEquals("第二句对唱", draft[1].text)
        assertTrue(draft[2].isBackground)
        assertEquals("和声伴唱", draft[2].text)
    }

    @Test
    fun `line sync stamps advance and undo cleanly`() {
        var lines = LyricSyncEngine.fromRawText("Line A\nLine B\nLine C")
        var cursor = LyricSyncCursor()

        val s1 = LyricSyncEngine.stampAt(lines, cursor, 1_000L, LyricSyncGranularity.LINE)
        lines = s1.lines
        cursor = s1.cursor
        assertEquals(1_000L, lines[0].startMs)
        assertEquals(1, cursor.lineIndex)

        val s2 = LyricSyncEngine.stampAt(lines, cursor, 4_500L, LyricSyncGranularity.LINE)
        lines = s2.lines
        cursor = s2.cursor
        assertEquals(4_500L, lines[0].endMs)
        assertEquals(4_500L, lines[1].startMs)
        assertEquals(2, cursor.lineIndex)

        val back = LyricSyncEngine.stepBackAndUndo(lines, cursor, LyricSyncGranularity.LINE)
        assertNull(back.lines[1].startMs)
        assertEquals(1, back.cursor.lineIndex)
        assertEquals(0L, back.suggestedSeekMs)
    }

    @Test
    fun `word sync closes previous word and wraps across lines`() {
        var lines = LyricSyncEngine.fromRawText("你好\n世界", granularity = LyricSyncGranularity.WORD)
        var cursor = LyricSyncCursor()

        val r1 = LyricSyncEngine.stampAt(lines, cursor, 1_000L, LyricSyncGranularity.WORD)
        val r2 = LyricSyncEngine.stampAt(r1.lines, r1.cursor, 1_400L, LyricSyncGranularity.WORD)
        val r3 = LyricSyncEngine.stampAt(r2.lines, r2.cursor, 2_000L, LyricSyncGranularity.WORD)

        assertEquals(1_000L, r3.lines[0].words[0].beginMs)
        assertEquals(1_400L, r3.lines[0].words[0].endMs)
        assertEquals(1_400L, r3.lines[0].words[1].beginMs)
        assertEquals(2_000L, r3.lines[0].words[1].endMs)
        assertEquals(2_000L, r3.lines[0].endMs)
        assertEquals(2_000L, r3.lines[1].startMs)
        assertEquals(LyricSyncWordSource.MANUAL, r3.lines[0].wordSource)
        assertEquals(LyricSyncCursor(1, 1), r3.cursor)
    }

    @Test
    fun `smart synthesize fills untimed words while preserving manual lines`() {
        var lines = LyricSyncEngine.fromRawText("你我他\n天地人", granularity = LyricSyncGranularity.WORD)
        // 手动给第一行打逐字
        val m1 = LyricSyncEngine.stampAt(lines, LyricSyncCursor(0, 0), 1_000L, LyricSyncGranularity.WORD)
        val m2 = LyricSyncEngine.stampAt(m1.lines, m1.cursor, 1_300L, LyricSyncGranularity.WORD)
        val m3 = LyricSyncEngine.stampAt(m2.lines, m2.cursor, 1_600L, LyricSyncGranularity.WORD)
        lines = m3.lines.toMutableList().apply {
            this[1] = this[1].copy(startMs = 3_000L, endMs = 5_000L, words = emptyList(), wordSource = LyricSyncWordSource.NONE)
        }

        val smart = LyricSyncEngine.smartSynthesizeAll(lines, overwriteManual = false)
        assertEquals(1, smart.updatedLineCount)
        assertEquals(LyricSyncWordSource.MANUAL, smart.lines[0].wordSource)
        assertEquals(1_000L, smart.lines[0].words[0].beginMs)
        assertEquals(LyricSyncWordSource.SMART, smart.lines[1].wordSource)
        assertTrue(smart.lines[1].words.all { it.beginMs != null && it.endMs != null })
    }

    @Test
    fun `exports ELRC TTML SRT JSON cleanly`() {
        var lines = LyricSyncEngine.fromRawText("[v1] Hello world\n[v2] Good night", granularity = LyricSyncGranularity.WORD)
        val r1 = LyricSyncEngine.stampAt(lines, LyricSyncCursor(0, 0), 1_000L, LyricSyncGranularity.WORD)
        val r2 = LyricSyncEngine.stampAt(r1.lines, r1.cursor, 1_500L, LyricSyncGranularity.WORD)
        val r3 = LyricSyncEngine.stampAt(r2.lines, r2.cursor, 2_500L, LyricSyncGranularity.WORD)
        lines = LyricSyncEngine.stampLineEnd(r3.lines, r3.cursor, 3_600L, advanceToNextLine = false).lines

        val elrc = LyricSyncEngine.export(lines, LyricSyncExportFormat.ELRC, title = "Demo", artist = "Tester")
        assertTrue(elrc.contains("[00:01.00]<00:01.00>Hello"))
        val reparsedElrc = LyricsParser.parseText(elrc)
        assertTrue(reparsedElrc.isNotEmpty())

        val ttml = LyricSyncEngine.export(lines, LyricSyncExportFormat.TTML, title = "Demo", artist = "Tester")
        assertTrue(ttml.contains("ttm:agent=\"v1\""))
        assertTrue(ttml.contains("ttm:agent=\"v2\""))
        assertTrue(ttml.contains("<span begin="))

        val srt = LyricSyncEngine.export(lines, LyricSyncExportFormat.SRT)
        assertTrue(srt.contains("00:00:01,000 -->"))

        val json = LyricSyncEngine.export(lines, LyricSyncExportFormat.JSON)
        assertTrue(json.contains("Hello"))
        val reparsedJson = LyricSyncEngine.fromRawText(json)
        assertEquals(2, reparsedJson.size)
        assertNotNull(reparsedJson[0].startMs)
    }

    @Test
    fun `splits english words into syllables`() {
        val parts = LyricSyncEngine.splitEnglishIntoSyllables("beautiful ")
        assertTrue(parts.size >= 2)
        assertEquals("beautiful ", parts.joinToString(""))
    }
}
