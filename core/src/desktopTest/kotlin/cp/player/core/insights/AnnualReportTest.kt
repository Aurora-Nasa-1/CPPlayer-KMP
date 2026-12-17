package cp.player.core.insights

import cp.player.core.util.PlatformSupport
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AnnualReportTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun richRecord(
        id: String,
        mediaId: String,
        startedAt: Long,
        playedMs: Long = 200_000L,
        durationMs: Long = 240_000L,
        name: String = "Track $mediaId",
        artist: String = "Artist A",
        artists: List<String> = emptyList(),
        album: String? = "Album X",
        coverUrl: String? = "https://img.example/$mediaId.jpg",
        sourceType: String? = "playlist",
        qualityLabel: String? = null,
        completed: Boolean = true,
    ) = PlayRecord(
        id = id,
        mediaId = mediaId,
        name = name,
        artist = artist,
        provider = "test",
        startedAt = startedAt,
        playedMs = playedMs,
        durationMs = durationMs,
        completed = completed,
        skipped = !completed,
        album = album,
        coverUrl = coverUrl,
        artists = artists,
        sourceType = sourceType,
        qualityLabel = qualityLabel,
    )

    @Test
    fun `旧格式 JSONL 无新增字段时可完整反序列化`() {
        val dir = Files.createTempDirectory("annual-compat").toFile().absolutePath
        try {
            val store = InsightsStore(dir)
            val legacyJson = """{"id":"1","mediaId":"ncm://song/10","name":"Legacy","artist":"Old","provider":"ncm","startedAt":${at(2026, 6, 1)},"playedMs":180000,"durationMs":200000,"completed":true,"skipped":false,"deviceId":"d1"}"""
            val parsed = store.parseJsonLines(legacyJson)
            assertEquals(0, parsed.skippedLines)
            assertEquals(1, parsed.records.size)
            val r = parsed.records.single()
            assertEquals("Legacy", r.name)
            assertEquals(null, r.album)
            assertEquals(emptyList(), r.artists)
            assertEquals(1f, r.playbackSpeed)
        } finally {
            PlatformSupport.deleteRecursively(dir)
        }
    }

    @Test
    fun `单曲循环回绕检测只在尾部跳回开头时触发`() {
        assertTrue(Insights.detectLoopRestart(lastPositionMs = 225_000L, currentPositionMs = 800L, durationMs = 240_000L))
        assertFalse(Insights.detectLoopRestart(lastPositionMs = 100_000L, currentPositionMs = 500L, durationMs = 240_000L))
        assertFalse(Insights.detectLoopRestart(lastPositionMs = 230_000L, currentPositionMs = 180_000L, durationMs = 240_000L))
        assertFalse(Insights.detectLoopRestart(lastPositionMs = 9_500L, currentPositionMs = 200L, durationMs = 10_000L))
    }

    @Test
    fun `InsightsStore 支持按年加载、导出导入与按年清理`() {
        val dir = Files.createTempDirectory("annual-store").toFile().absolutePath
        try {
            val store = InsightsStore(dir)
            store.appendAll(
                listOf(
                    richRecord("r2025", "m1", at(2025, 11, 20)),
                    richRecord("r2026a", "m2", at(2026, 3, 10)),
                    richRecord("r2026b", "m3", at(2026, 12, 1)),
                ),
            )
            assertEquals(listOf("r2026a", "r2026b"), store.loadYear(2026).records.map { it.id })
            val exported = store.exportJsonLines(store.loadAll().records)
            assertEquals(3, store.parseJsonLines(exported).records.size)

            assertTrue(store.clearYear(2025))
            assertEquals(0, store.loadYear(2025).records.size)
            assertEquals(2, store.loadAll().records.size)
        } finally {
            PlatformSupport.deleteRecursively(dir)
        }
    }

    @Test
    fun `年度报告正确聚合新歌发现、多歌手拆分、连续循环与跨年历史封面兜底`() {
        val records = buildList {
            // 2025 年老歌（带封面）
            add(richRecord("old-1", "s-old", at(2025, 12, 1), coverUrl = "https://img/old.jpg", artist = "OldSinger"))
            // 2026 年第一首（再次听 s-old，缺封面应从 2025 回填）
            add(richRecord("y1", "s-old", at(2026, 1, 2, 8, 15), playedMs = 200_000L, coverUrl = null, artist = "OldSinger"))
            // 2026 年 3 月连续单曲循环 s-loop 5 次 + 同一天听够凑足门槛
            repeat(5) { idx ->
                add(
                    richRecord(
                        id = "loop-$idx",
                        mediaId = "s-loop",
                        startedAt = at(2026, 3, 14, 23, 10 + idx),
                        playedMs = 300_000L,
                        name = "Loop Song",
                        artist = "Alpha / Beta",
                        artists = listOf("Alpha", "Beta"),
                        album = "Midnight EP",
                        qualityLabel = "Hi-Res",
                    ),
                )
            }
            // 2026 年 3 月 15/16 日连续打卡 + 凌晨 02:30 深夜记录
            add(richRecord("d2", "s-3", at(2026, 3, 15, 2, 30), playedMs = 400_000L, artist = "Alpha", artists = listOf("Alpha")))
            add(richRecord("d3", "s-4", at(2026, 3, 16, 14, 0), playedMs = 350_000L, artist = "Gamma"))
            add(richRecord("d4", "s-5", at(2026, 4, 1, 10, 0), playedMs = 150_000L, artist = "Gamma"))
            add(richRecord("d5", "s-6", at(2026, 5, 2, 11, 0), playedMs = 150_000L, artist = "Gamma"))
            add(richRecord("d6", "s-7", at(2026, 6, 3, 15, 0), playedMs = 150_000L, artist = "Gamma"))
        }

        val report = AnnualReportEngine.generate(records, year = 2026)
        assertTrue(report.hasEnoughData)
        assertEquals(2026, report.year)
        assertEquals(11, report.playCount)
        // s-old 在 2025 年听过，2026 年新发现为 6 首（s-loop, s-3..s-7）
        assertEquals(6, report.newDiscoveryCount)
        assertEquals("s-old", report.firstPlay?.mediaId)
        assertEquals("https://img/old.jpg", report.firstPlay?.coverUrl)
        assertEquals("s-3", report.latestNightPlay?.mediaId)

        val topTrack = report.topTracks.first()
        assertEquals("s-loop", topTrack.mediaId)
        assertEquals(5, topTrack.maxConsecutivePlays)
        assertEquals("2026-03-14", topTrack.peakDayKey)
        assertEquals(5, topTrack.peakDayCount)

        // Alpha 参与了 s-loop (1_500_000) 和 s-3 (400_000)
        assertEquals("Alpha", report.topArtists.first().name)
        assertEquals(1_900_000L, report.topArtists.first().playedMs)
        assertTrue(report.topArtists.any { it.name == "Beta" })
        assertEquals("Midnight EP", report.topAlbums.first().name)
        assertEquals(3, report.longestStreak.days)
        assertEquals("2026-03-14", report.longestStreak.startDateKey)
        assertEquals("2026-03-16", report.longestStreak.endDateKey)
        assertEquals("2026-03-14", report.peakDay?.dateKey)
        assertEquals(5, report.losslessPlayCount)
        assertNotNull(report.peakHour)
        assertEquals(3, report.peakMonth)
    }

    @Test
    fun `年度时机窗口与弹窗策略判定准确`() {
        assertTrue(AnnualReportEngine.isInYearEndWindow(12, 15))
        assertTrue(AnnualReportEngine.isInYearEndWindow(12, 31))
        assertTrue(AnnualReportEngine.isInYearEndWindow(1, 1))
        assertTrue(AnnualReportEngine.isInYearEndWindow(1, 15))
        assertFalse(AnnualReportEngine.isInYearEndWindow(12, 14))
        assertFalse(AnnualReportEngine.isInYearEndWindow(1, 16))
        assertFalse(AnnualReportEngine.isInYearEndWindow(7, 1))

        assertEquals(2026, AnnualReportEngine.targetReportYear(2026, 12, 17))
        assertEquals(2026, AnnualReportEngine.targetReportYear(2027, 1, 5))

        val readyReport = AnnualReportData(year = 2026, hasEnoughData = true)
        val emptyReport = AnnualReportData(year = 2026, hasEnoughData = false)
        val dec17 = at(2026, 12, 17)
        val jul1 = at(2026, 7, 1)

        // 年末窗口 + 未读：横幅与弹窗均开启
        assertEquals(
            true to true,
            AnnualReportEngine.evaluateTrigger(AnnualPromptMode.YEAR_END_WINDOW, dec17, readyReport, null, null),
        )
        // 年末窗口 + 已弹窗当年：只保留横幅不再弹窗
        assertEquals(
            true to false,
            AnnualReportEngine.evaluateTrigger(AnnualPromptMode.YEAR_END_WINDOW, dec17, readyReport, 2026, null),
        )
        // 非窗口期：YEAR_END_WINDOW 不显示，ALWAYS_BANNER 显示横幅但不弹窗
        assertEquals(
            false to false,
            AnnualReportEngine.evaluateTrigger(AnnualPromptMode.YEAR_END_WINDOW, jul1, readyReport, null, null),
        )
        assertEquals(
            true to false,
            AnnualReportEngine.evaluateTrigger(AnnualPromptMode.ALWAYS_BANNER, jul1, readyReport, null, null),
        )
        // MANUAL_ONLY 全部关闭
        assertEquals(
            false to false,
            AnnualReportEngine.evaluateTrigger(AnnualPromptMode.MANUAL_ONLY, dec17, readyReport, null, null),
        )
        // 数据未达门槛永不触发
        assertEquals(
            false to false,
            AnnualReportEngine.evaluateTrigger(AnnualPromptMode.ALWAYS_BANNER, dec17, emptyReport, null, null),
        )
    }

    @Test
    fun `TrackMetaCache 持久化与回填缺失封面并优先采用歌手代表作封面`() {
        val dir = Files.createTempDirectory("annual-meta-cache").toFile().absolutePath
        try {
            val store = InsightsStore(dir)
            val cache = mapOf(
                "ncm://song/1" to InsightsTrackMeta(
                    coverUrl = "https://img/top1.jpg",
                    album = "Best Album",
                    albumId = "alb-1",
                    artists = listOf("Singer A"),
                ),
            )
            assertTrue(store.saveTrackMetaCache(cache))
            assertEquals(cache, store.loadTrackMetaCache())

            val legacyNoCover = richRecord(
                id = "r1",
                mediaId = "ncm://song/1",
                startedAt = at(2026, 4, 1, 20, 0),
                playedMs = 600_000L,
                artist = "Singer A",
                album = null,
                coverUrl = null,
            )
            val minorSongWithCover = richRecord(
                id = "r2",
                mediaId = "ncm://song/2",
                startedAt = at(2026, 4, 2, 20, 0),
                playedMs = 60_000L,
                artist = "Singer A",
                album = "Minor Album",
                coverUrl = "https://img/minor.jpg",
            )
            val patched = Insights.applyTrackMeta(listOf(legacyNoCover, minorSongWithCover), store.loadTrackMetaCache())
            assertEquals("https://img/top1.jpg", patched.first().coverUrl)
            assertEquals("Best Album", patched.first().album)
            assertEquals("https://img/minor.jpg", patched.last().coverUrl)

            val report = AnnualReportEngine.generate(patched, year = 2026)
            assertEquals("https://img/top1.jpg", report.topArtists.first().coverUrl)
            assertEquals("https://img/top1.jpg", report.coverMosaic.firstOrNull())

            assertTrue(store.clear())
            assertEquals(emptyMap(), store.loadTrackMetaCache())
        } finally {
            PlatformSupport.deleteRecursively(dir)
        }
    }

    @Test
    fun `年度报告与preferMetaCover优先采用最新有效封面覆盖早期记录旧链`() {
        val records = listOf(
            richRecord(
                id = "early",
                mediaId = "ncm://song/99",
                startedAt = at(2026, 1, 5, 9, 0),
                playedMs = 300_000L,
                album = "Same Album",
                coverUrl = "https://img/old-expired.jpg",
            ),
            richRecord(
                id = "later",
                mediaId = "ncm://song/99",
                startedAt = at(2026, 11, 5, 9, 0),
                playedMs = 300_000L,
                album = "Same Album",
                coverUrl = "https://img/fresh-new.jpg",
            ),
        )
        val report = AnnualReportEngine.generate(records, year = 2026)
        assertEquals("https://img/fresh-new.jpg", report.firstPlay?.coverUrl)
        assertEquals("https://img/fresh-new.jpg", report.topTracks.first().coverUrl)
        assertEquals("https://img/fresh-new.jpg", report.topAlbums.first().coverUrl)

        val refreshed = Insights.applyTrackMeta(
            records.first(),
            InsightsTrackMeta(coverUrl = "https://img/cache-refreshed.jpg"),
            preferMetaCover = true,
        )
        assertEquals("https://img/cache-refreshed.jpg", refreshed.coverUrl)
    }
}
