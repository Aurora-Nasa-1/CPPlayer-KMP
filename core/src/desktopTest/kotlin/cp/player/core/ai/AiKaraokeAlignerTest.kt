package cp.player.core.ai

import cp.player.core.playback.LyricAlignment
import cp.player.core.playback.SyncedLyricLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AiKaraokeAlignerTest {

    @Test
    fun `parses markdown-fenced json and conserves exact cjk and english text`() {
        val original = listOf(
            SyncedLyricLine(
                time = 10_000L,
                text = "夜空に星が",
                translation = "夜空中有星辰",
                alignment = LyricAlignment.START,
            ),
            SyncedLyricLine(
                time = 15_000L,
                text = "hello world!",
                romanization = "hello world",
            ),
        )

        val response = """
            ```json
            {
              "lines": [
                {
                  "index": 0,
                  "words": [
                    {"t": "夜", "b": 10120, "e": 10450},
                    {"t": "空", "b": 10450, "e": 10890},
                    {"t": "に", "b": 10890, "e": 11100},
                    {"t": "星", "b": 11100, "e": 11620},
                    {"t": "が", "b": 11620, "e": 12200}
                  ]
                },
                {
                  "index": 1,
                  "words": [
                    {"t": "hello ", "b": 15200, "e": 15900},
                    {"t": "world!", "b": 15900, "e": 16800}
                  ]
                }
              ]
            }
            ```
        """.trimIndent()

        val result = AiKaraokeAligner.parseAndApply(response, original, durationMs = 25_000L).getOrThrow()
        assertEquals(2, result.stats.alignedLineCount)
        assertEquals(2, result.lines.size)

        val line0 = result.lines[0]
        assertEquals("夜空に星が", line0.words.joinToString("") { it.text })
        assertEquals("夜空中有星辰", line0.translation)
        assertEquals(LyricAlignment.START, line0.alignment)
        assertEquals(10_000L, line0.time)
        assertEquals(10_120L, line0.words[0].beginTime)
        assertEquals(12_200L, line0.endTime)

        val line1 = result.lines[1]
        assertEquals("hello world!", line1.words.joinToString("") { it.text })
        assertEquals("hello world", line1.romanization)
        assertEquals(15_200L, line1.words[0].beginTime)
        assertEquals(16_800L, line1.words[1].endTime)
    }

    @Test
    fun `reconciles split or merged tokens without losing text conservation or monotonicity`() {
        val original = listOf(
            SyncedLyricLine(time = 5_000L, text = "你好，世界"),
            SyncedLyricLine(time = 9_000L, text = "下一句"),
        )

        // 模型把「你好」合在一起，且省略了逗号，还出现轻微时间重叠与越界
        val response = """
            {
              "lines": [
                {
                  "index": 0,
                  "words": [
                    {"t": "你好", "b": 5100, "e": 6100},
                    {"t": "世界", "b": 6050, "e": 9500}
                  ]
                },
                {
                  "index": 1,
                  "words": [
                    {"t": "下", "b": 9050, "e": 9400},
                    {"t": "一", "b": 9400, "e": 9800},
                    {"t": "句", "b": 9800, "e": 10500}
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = AiKaraokeAligner.parseAndApply(response, original, durationMs = 15_000L).getOrThrow()
        val line0 = result.lines[0]
        assertEquals("你好，世界", line0.words.joinToString("") { it.text })
        for (i in line0.words.indices) {
            assertTrue(line0.words[i].endTime > line0.words[i].beginTime)
            if (i > 0) {
                assertTrue(line0.words[i].beginTime >= line0.words[i - 1].endTime)
            }
        }
        assertTrue(line0.words.last().endTime <= result.lines[1].time)
    }

    @Test
    fun `strips ruby markup for alignment tokens while keeping line text intact`() {
        val original = listOf(
            SyncedLyricLine(time = 1_000L, text = "今日(きょう)は"),
        )
        val prompt = AiKaraokeAligner.buildPrompt("Song", "Artist", 10_000L, original)
        assertTrue(prompt.contains("今"))
        assertTrue(!prompt.contains("きょう"))

        val response = """
            {"lines":[{"index":0,"words":[["今",1050,1400],["日",1400,1800],["は",1800,2200]]}]}
        """.trimIndent()
        val result = AiKaraokeAligner.parseAndApply(response, original, durationMs = 10_000L).getOrThrow()
        assertEquals("今日は", result.lines[0].words.joinToString("") { it.text })
        assertEquals("今日(きょう)は", result.lines[0].text)
    }

    @Test
    fun `lyrics digest changes when line text or timestamp changes`() {
        val a = listOf(SyncedLyricLine(time = 1000L, text = "abc"))
        val b = listOf(SyncedLyricLine(time = 1000L, text = "abd"))
        val c = listOf(SyncedLyricLine(time = 1200L, text = "abc"))
        assertNotEquals(AiKaraokeAligner.computeLyricsDigest(a), AiKaraokeAligner.computeLyricsDigest(b))
        assertNotEquals(AiKaraokeAligner.computeLyricsDigest(a), AiKaraokeAligner.computeLyricsDigest(c))
    }

    @Test
    fun `repairs think tags trailing commas comments and float timestamps`() {
        val original = listOf(
            SyncedLyricLine(time = 10_000L, text = "夜空に星が"),
        )
        val messyResponse = """
            <think>
            Let me inspect {"fake": 1} first...
            </think>
            Here is the alignment:
            ```json
            {
              // aligned lines
              "lines": [
                {
                  "index": 0,
                  "words": [
                    {"t": "夜", "b": 10120.4, "e": "10450ms",},
                    {"t": "空", "b": "00:10.450", "e": 10890.0},
                    {"t": "に", "b": 10890, "e": 11100},
                    {"t": "星", "b": 11100, "e": 11620},
                    {"t": "が", "b": 11620, "e": 12200},
                  ],
                },
              ],
            }
            ```
        """.trimIndent()

        val result = AiKaraokeAligner.parseAndApply(messyResponse, original, durationMs = 20_000L).getOrThrow()
        assertEquals(1, result.stats.alignedLineCount)
        assertEquals("夜空に星が", result.lines[0].words.joinToString("") { it.text })
        assertEquals(10_120L, result.lines[0].words[0].beginTime)
        assertEquals(10_450L, result.lines[0].words[1].beginTime)
    }

    @Test
    fun `parses top-level array and double-encoded json string`() {
        val original = listOf(
            SyncedLyricLine(time = 1_000L, text = "你好"),
        )
        val arrayResponse = """[{"index":0,"words":[["你",1050,1400],["好",1400,1900]]}]"""
        val arrayRes = AiKaraokeAligner.parseAndApply(arrayResponse, original, durationMs = 5_000L).getOrThrow()
        assertEquals(1, arrayRes.stats.alignedLineCount)
        assertEquals("你好", arrayRes.lines[0].words.joinToString("") { it.text })

        val doubleEncoded = "\"{\\\"lines\\\":[{\\\"index\\\":0,\\\"words\\\":[[\\\"你\\\",1050,1400],[\\\"好\\\",1400,1900]]}]}\""
        val doubleRes = AiKaraokeAligner.parseAndApply(doubleEncoded, original, durationMs = 5_000L).getOrThrow()
        assertEquals(1, doubleRes.stats.alignedLineCount)
        assertEquals("你好", doubleRes.lines[0].words.joinToString("") { it.text })
    }

    @Test
    fun `recovers completed lines when json response is truncated mid-output`() {
        val original = listOf(
            SyncedLyricLine(time = 1_000L, text = "第一句"),
            SyncedLyricLine(time = 5_000L, text = "第二句"),
        )
        val truncated = """
            {
              "lines": [
                {
                  "index": 0,
                  "words": [
                    {"t": "第", "b": 1050, "e": 1300},
                    {"t": "一", "b": 1300, "e": 1600},
                    {"t": "句", "b": 1600, "e": 2000}
                  ]
                },
                {
                  "index": 1,
                  "words": [
                    {"t": "第", "b": 5050,
        """.trimIndent()

        val result = AiKaraokeAligner.parseAndApply(truncated, original, durationMs = 10_000L).getOrThrow()
        assertEquals(1, result.stats.alignedLineCount)
        assertEquals("第一句", result.lines[0].words.joinToString("") { it.text })
        assertEquals(3, result.lines[0].words.size)
    }
}
