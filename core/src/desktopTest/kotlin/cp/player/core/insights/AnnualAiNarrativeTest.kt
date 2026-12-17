package cp.player.core.insights

import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.PlatformSupport
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnnualAiNarrativeTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun sampleReport(hoursCount: Int = 20): AnnualReportData {
        val records = ArrayList<PlayRecord>()
        val playsPerMonth = maxOf(1, hoursCount / 2)
        for (i in 0 until playsPerMonth) {
            records += PlayRecord(
                id = "r-$i",
                mediaId = if (i % 3 == 0) "ncm://song/top" else "ncm://song/$i",
                name = if (i % 3 == 0) "夜空中最亮的星" else "Track $i",
                artist = if (i % 3 == 0) "逃跑计划" else "Artist ${i % 4}",
                provider = "ncm",
                startedAt = at(2026, (i % 11) + 1, (i % 25) + 1, 23, 15),
                playedMs = 3_600_000L * 2,
                durationMs = 240_000L,
                completed = true,
                skipped = false,
                sourceType = "playlist",
                qualityLabel = if (i % 2 == 0) "FLAC" else "Standard",
            )
        }
        return AnnualReportEngine.generate(records, 2026)
    }

    @Test
    fun `轻度与深度体量分级准确且 Prompt 正确注入分级约束`() {
        val lightRecords = List(10) { idx ->
            PlayRecord(
                id = "l-$idx",
                mediaId = "ncm://song/light-$idx",
                name = "Light $idx",
                artist = "Indie",
                provider = "ncm",
                startedAt = at(2026, 5, (idx % 3) + 1, 14, idx),
                playedMs = 200_000L,
                durationMs = 220_000L,
                completed = true,
            )
        }
        val lightReport = AnnualReportEngine.generate(lightRecords, 2026)
        assertEquals(AnnualDataTier.LIGHT, AnnualAiNarrativeEngine.classifyDataTier(lightReport))

        val lightDigest = AnnualAiNarrativeEngine.buildDigest(lightReport, language = "zh")
        val (sysPrompt, _) = AnnualAiNarrativeEngine.buildPrompts(lightDigest)
        assertTrue(sysPrompt.contains("轻度"), "Light tier system prompt should calibrate tone")

        val deepReport = sampleReport(hoursCount = 60)
        assertEquals(AnnualDataTier.DEEP, AnnualAiNarrativeEngine.classifyDataTier(deepReport))
    }

    @Test
    fun `干净歌词过滤制作人员噪声并仅保留有效句子`() {
        val raw = listOf(
            SyncedLyricLine(0L, "作词：逃跑计划"),
            SyncedLyricLine(1000L, "作曲 : 逃跑计划"),
            SyncedLyricLine(2000L, "每当我找不到存在的意义"),
            SyncedLyricLine(3000L, "每当我迷失在黑夜里"),
            SyncedLyricLine(4000L, "每当我迷失在黑夜里"),
            SyncedLyricLine(5000L, "和声", isBackground = true),
            SyncedLyricLine(6000L, "夜空中最亮的星 请照亮我前行"),
        )
        val clean = AnnualAiNarrativeEngine.extractCleanLyricLines(raw)
        assertEquals(
            listOf(
                "每当我找不到存在的意义",
                "每当我迷失在黑夜里",
                "夜空中最亮的星 请照亮我前行",
            ),
            clean,
        )
    }

    @Test
    fun `防幻觉校验器拒绝编造的歌词题记并接受原文子串`() {
        val report = sampleReport(hoursCount = 24)
        val candidate = AnnualLyricCandidate(
            mediaId = "ncm://song/top",
            trackName = "夜空中最亮的星",
            artist = "逃跑计划",
            contextLabel = "2026 年度循环之最",
            lines = listOf(
                "每当我找不到存在的意义",
                "每当我迷失在黑夜里",
                "夜空中最亮的星 请照亮我前行",
            ),
        )
        val digest = AnnualAiNarrativeEngine.buildDigest(
            report = report,
            language = "zh",
            lyricCandidates = listOf(candidate),
        )
        val fallback = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, digest, generatedAtMs = 100L)

        // 1. 合法 JSON + 真实歌词子串（轻微标点差异应能归一化匹配并还原为原文）
        val validJson = """
            ```json
            {
              "prologueNote": "2026 年你从深夜的旋律里出发，把 24 小时交给了最熟悉的几首歌。",
              "rhythmNote": "你的听歌重心集中在夜里 23 点前后。",
              "habitsNote": "完播率很高，遇到了喜欢的歌就会安静听完。",
              "personaNote": "夜行与执念构成了今年最显眼的底色。",
              "finaleLetter": "这一年里《夜空中最亮的星》陪你度过了最多夜晚，把这份温度留给下一年吧。",
              "lyricEcho": {
                "mediaId": "ncm://song/top",
                "quote": "夜空中最亮的星，请照亮我前行",
                "reflection": "深夜 23 点仍被你反复点亮的那一句。"
              }
            }
            ```
        """.trimIndent()
        val parsed = AnnualAiNarrativeEngine.parseAndValidate(validJson, digest, fallback, model = "deepseek-chat", generatedAtMs = 200L)
        assertNotNull(parsed)
        assertEquals(AnnualNarrativeSource.AI, parsed.source)
        assertEquals("夜空中最亮的星 请照亮我前行", parsed.lyricEcho?.quote)
        assertEquals("深夜 23 点仍被你反复点亮的那一句。", parsed.lyricEcho?.reflection)

        // 2. 模型编造不存在的歌词 -> 剥除虚假 lyricEcho，回退使用真实歌词兜底
        val hallucinatedLyricJson = """
            {
              "prologueNote": "2026 年第一声在深夜被点亮。",
              "rhythmNote": "夜深人静的时候听得最多。",
              "habitsNote": "偏好完整聆听每一首单曲。",
              "personaNote": "忠诚与夜行交织的一年。",
              "finaleLetter": "感谢今年每一段认真听完的旋律。",
              "lyricEcho": {
                "mediaId": "ncm://song/unknown",
                "quote": "这句根本不在歌里的虚假歌词",
                "reflection": "瞎编的感悟"
              }
            }
        """.trimIndent()
        val guarded = AnnualAiNarrativeEngine.parseAndValidate(hallucinatedLyricJson, digest, fallback, model = "gpt-4o-mini", generatedAtMs = 300L)
        assertNotNull(guarded)
        assertEquals("ncm://song/top", guarded.lyricEcho?.mediaId)
        assertFalse(guarded.lyricEcho?.quote?.contains("虚假歌词") == true)

        // 3. 完全损坏的文本 -> 返回 null，由上层无缝降级
        assertNull(AnnualAiNarrativeEngine.parseAndValidate("not json at all", digest, fallback, model = "x", generatedAtMs = 400L))
    }

    @Test
    fun `本地确定性叙事在中英文下均能稳定生成完整结果且支持磁盘缓存读写清理`() {
        val report = sampleReport(hoursCount = 16)
        val zhDigest = AnnualAiNarrativeEngine.buildDigest(report, language = "zh")
        val zhNarrative = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, zhDigest, generatedAtMs = 500L)
        assertEquals(AnnualNarrativeSource.LOCAL_DETERMINISTIC, zhNarrative.source)
        assertTrue(zhNarrative.prologueNote.isNotBlank())
        assertTrue(zhNarrative.rhythmNote.isNotBlank())
        assertTrue(zhNarrative.habitsNote.isNotBlank())
        assertTrue(zhNarrative.personaNote.isNotBlank())
        assertTrue(zhNarrative.finaleLetter.isNotBlank())

        val enDigest = AnnualAiNarrativeEngine.buildDigest(report, language = "en")
        val enNarrative = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, enDigest, generatedAtMs = 500L)
        assertTrue(enNarrative.prologueNote.isNotBlank())
        assertTrue(enNarrative.finaleLetter.isNotBlank())

        val dir = Files.createTempDirectory("annual-ai-cache-test").toFile().absolutePath
        try {
            val cache = AnnualAiCache { dir }
            assertEquals(0, cache.countCachedEntries())
            cache.put(zhNarrative)
            cache.put(enNarrative)
            assertEquals(2, cache.countCachedEntries())
            val loadedZh = cache.get(2026, "zh")
            assertNotNull(loadedZh)
            assertEquals(zhNarrative.finaleLetter, loadedZh.finaleLetter)
            val removed = cache.clear()
            assertEquals(2, removed)
            assertEquals(0, cache.countCachedEntries())
        } finally {
            PlatformSupport.deleteRecursively(dir)
        }
    }

    @Test
    fun `多视角重读切换产生不同提示词、指纹与本地叙事且按视角独立缓存`() {
        val report = sampleReport(hoursCount = 24)
        val djDigest = AnnualAiNarrativeEngine.buildDigest(report, "zh", AnnualNarrativeLens.RADIO_DJ)
        val criticDigest = AnnualAiNarrativeEngine.buildDigest(report, "zh", AnnualNarrativeLens.SHARP_CRITIC)
        val archDigest = AnnualAiNarrativeEngine.buildDigest(report, "zh", AnnualNarrativeLens.ARCHIVIST)

        assertTrue(djDigest.digestHash != criticDigest.digestHash)
        assertTrue(criticDigest.digestHash != archDigest.digestHash)

        val (djPrompt, _) = AnnualAiNarrativeEngine.buildPrompts(djDigest)
        val (criticPrompt, _) = AnnualAiNarrativeEngine.buildPrompts(criticDigest)
        val (archPrompt, _) = AnnualAiNarrativeEngine.buildPrompts(archDigest)
        assertTrue(djPrompt.contains("电台 DJ"))
        assertTrue(criticPrompt.contains("毒舌乐评"))
        assertTrue(archPrompt.contains("档案员"))

        val djLocal = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, djDigest, 1L)
        val criticLocal = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, criticDigest, 1L)
        val archLocal = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, archDigest, 1L)

        assertTrue(djLocal.finaleLetter != criticLocal.finaleLetter)
        assertTrue(criticLocal.finaleLetter != archLocal.finaleLetter)
        assertFalse(archLocal.finaleLetter.contains("!"))
        assertFalse(archLocal.finaleLetter.contains("！"))

        val dir = Files.createTempDirectory("annual-ai-lens-cache").toFile().absolutePath
        try {
            val cache = AnnualAiCache { dir }
            cache.put(djLocal)
            cache.put(criticLocal)
            assertEquals(2, cache.countCachedEntries())
            assertEquals(djLocal.finaleLetter, cache.get(2026, "zh", AnnualNarrativeLens.RADIO_DJ)?.finaleLetter)
            assertEquals(criticLocal.finaleLetter, cache.get(2026, "zh", AnnualNarrativeLens.SHARP_CRITIC)?.finaleLetter)
            assertNull(cache.get(2026, "zh", AnnualNarrativeLens.ARCHIVIST))
        } finally {
            PlatformSupport.deleteRecursively(dir)
        }
    }
}
