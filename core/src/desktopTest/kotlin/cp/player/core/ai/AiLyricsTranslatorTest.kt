package cp.player.core.ai

import cp.player.core.playback.LyricAlignment
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.PlatformSupport
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiLyricsTranslatorTest {

    @Test
    fun testCollectSlotsStripsRubyAndHandlesAccompaniments() {
        val lines = listOf(
            SyncedLyricLine(time = 1000L, text = "   "),
            SyncedLyricLine(time = 2000L, text = "~~~"),
            SyncedLyricLine(
                time = 3000L,
                text = "夜(よる)を駆(か)ける",
                words = listOf(
                    SyncedLyricLine.SyncedWord("夜", 3000L, 3500L),
                ),
                accompaniments = listOf(
                    SyncedLyricLine(time = 3400L, text = "(Yeah)", isBackground = true),
                    SyncedLyricLine(time = 3600L, text = "君(きみ)と", translation = "和你一起", isBackground = true),
                ),
            ),
            SyncedLyricLine(time = 5000L, text = "Hello world", translation = "你好世界"),
        )

        val slotsSkipExisting = AiLyricsTranslator.collectTranslatableSlots(lines, skipExisting = true)
        assertEquals(2, slotsSkipExisting.size)
        assertEquals("夜を駆ける", slotsSkipExisting[0].text)
        assertEquals(2, slotsSkipExisting[0].lineIndex)
        assertEquals(-1, slotsSkipExisting[0].accompanimentIndex)
        assertEquals("(Yeah)", slotsSkipExisting[1].text)
        assertEquals(2, slotsSkipExisting[1].lineIndex)
        assertEquals(0, slotsSkipExisting[1].accompanimentIndex)

        val slotsForce = AiLyricsTranslator.collectTranslatableSlots(lines, skipExisting = false)
        assertEquals(4, slotsForce.size)
        assertEquals("君と", slotsForce[2].text)
        assertEquals("Hello world", slotsForce[3].text)
    }

    @Test
    fun testLanguageDetectionHeuristic() {
        val chineseSlots = listOf(
            AiLyricsTranslator.TranslatableSlot(0, 0, -1, "晴天的时候我们一起走在海边"),
            AiLyricsTranslator.TranslatableSlot(1, 1, -1, "风吹过耳边"),
        )
        assertTrue(
            AiLyricsTranslator.isLikelyAlreadyInTargetLanguage(chineseSlots, AiLyricsTargetLanguage.ZH_HANS),
        )
        assertFalse(
            AiLyricsTranslator.isLikelyAlreadyInTargetLanguage(chineseSlots, AiLyricsTargetLanguage.EN),
        )

        val japaneseSlots = listOf(
            AiLyricsTranslator.TranslatableSlot(0, 0, -1, "夜に駆ける君と僕"),
            AiLyricsTranslator.TranslatableSlot(1, 1, -1, "沈むように溶けてゆく"),
        )
        assertFalse(
            AiLyricsTranslator.isLikelyAlreadyInTargetLanguage(japaneseSlots, AiLyricsTargetLanguage.ZH_HANS),
        )
        assertTrue(
            AiLyricsTranslator.isLikelyAlreadyInTargetLanguage(japaneseSlots, AiLyricsTargetLanguage.JA),
        )

        val englishSlots = listOf(
            AiLyricsTranslator.TranslatableSlot(0, 0, -1, "Running through the night"),
            AiLyricsTranslator.TranslatableSlot(1, 1, -1, "Underneath the neon light"),
        )
        assertTrue(
            AiLyricsTranslator.isLikelyAlreadyInTargetLanguage(englishSlots, AiLyricsTargetLanguage.EN),
        )
        assertFalse(
            AiLyricsTranslator.isLikelyAlreadyInTargetLanguage(englishSlots, AiLyricsTargetLanguage.ZH_HANS),
        )
    }

    @Test
    fun testParseResilientAndApplyPreservesWordsAndTimings() {
        val word = SyncedLyricLine.SyncedWord("Fly", 1000L, 1400L)
        val lines = listOf(
            SyncedLyricLine(
                time = 1000L,
                endTime = 2500L,
                text = "Fly me to the moon",
                romanization = null,
                words = listOf(word),
                alignment = LyricAlignment.START,
                accompaniments = listOf(
                    SyncedLyricLine(time = 2000L, text = "To the moon", isBackground = true),
                ),
            ),
            SyncedLyricLine(time = 3000L, text = "Let me play among the stars"),
        )
        val slots = AiLyricsTranslator.collectTranslatableSlots(lines, skipExisting = true)
        val rawResponse = """
            <think>translating lyrics carefully</think>
            ```json
            {
              "translations": [
                {"id": 0, "t": "带我飞向月球",},
                {"id": 1, "t": "飞向月球"},
                {"id": 2, "t": "让我嬉戏于繁星之间"},
              ]
            }
            ```
        """.trimIndent()

        val parsed = AiLyricsTranslator.parseBatchTranslations(rawResponse, slots).getOrThrow()
        val applied = AiLyricsTranslator.applyTranslations(lines, slots, parsed, skipExisting = true)

        assertEquals(3, applied.translatedCount)
        assertEquals("带我飞向月球", applied.lines[0].translation)
        assertEquals(listOf(word), applied.lines[0].words)
        assertEquals(LyricAlignment.START, applied.lines[0].alignment)
        assertEquals("飞向月球", applied.lines[0].accompaniments[0].translation)
        assertEquals("让我嬉戏于繁星之间", applied.lines[1].translation)
    }

    @Test
    fun testMergeTranslationsOntoAlignedLinesPreservesWords() {
        val alignedLines = listOf(
            SyncedLyricLine(
                time = 1000L,
                text = "Hello",
                words = listOf(SyncedLyricLine.SyncedWord("Hello", 1000L, 1500L)),
            ),
            SyncedLyricLine(time = 2000L, text = "World"),
        )
        val translatedLines = listOf(
            SyncedLyricLine(time = 1000L, text = "Hello", translation = "你好"),
            SyncedLyricLine(time = 2000L, text = "World", translation = "世界"),
        )

        val merged = AiLyricsTranslator.mergeTranslationsOnto(alignedLines, translatedLines)
        assertEquals("你好", merged[0].translation)
        assertEquals(1, merged[0].words.size)
        assertEquals("世界", merged[1].translation)
    }

    @Test
    fun testTranslationCacheRoundTripAndClear() {
        val dir = createTempDirectory("ai-lyrics-trans-cache-test").toFile()
        try {
            val cache = AiLyricsTranslationCache { dir.absolutePath }
            val lines = listOf(
                SyncedLyricLine(time = 1000L, text = "Hello"),
                SyncedLyricLine(time = 2000L, text = "World"),
            )
            val digest = AiLyricsTranslator.computeLyricsDigest(lines)
            val entries = listOf(
                AiLyricsTranslationCache.CachedTranslationEntry(lineIndex = 0, translation = "你好"),
                AiLyricsTranslationCache.CachedTranslationEntry(lineIndex = 1, translation = "世界"),
            )

            cache.put("ncm:123", digest, "zh-Hans", "deepseek-chat", entries)
            assertEquals(1, cache.countCachedEntries())

            val loaded = cache.get("ncm:123", digest, "zh-Hans", "deepseek-chat")
            assertEquals(entries, loaded)

            val (applied, count) = AiLyricsTranslationCache.applyCachedEntries(lines, loaded!!, skipExisting = true)
            assertEquals(2, count)
            assertEquals("你好", applied[0].translation)
            assertEquals("世界", applied[1].translation)

            val cleared = cache.clear()
            assertEquals(1, cleared)
            assertEquals(0, cache.countCachedEntries())
            assertNull(cache.get("ncm:123", digest, "zh-Hans", "deepseek-chat"))
        } finally {
            PlatformSupport.deleteRecursively(dir.absolutePath)
        }
    }
}
