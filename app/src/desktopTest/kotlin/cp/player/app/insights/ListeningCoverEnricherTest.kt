package cp.player.app.insights

import cp.player.core.insights.PlayRecord
import cp.player.core.media.LocalMediaItem
import cp.player.core.media.MediaType
import cp.player.core.model.DownloadStatus
import cp.player.core.model.DownloadTask
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ListeningCoverEnricherTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDateTime.of(year, month, day, hour, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun record(
        id: String,
        mediaId: String,
        startedAt: Long,
        playedMs: Long = 180_000L,
        provider: String = "ncm",
        name: String = "Song $id",
        artist: String = "Artist A",
        coverUrl: String? = null,
    ) = PlayRecord(
        id = id,
        mediaId = mediaId,
        name = name,
        artist = artist,
        provider = provider,
        startedAt = startedAt,
        playedMs = playedMs,
        durationMs = 200_000L,
        coverUrl = coverUrl,
    )

    @Test
    fun `collectLocalMeta 从最近播放、本地曲库和下载任务回填历史缺封面记录`() {
        val records = listOf(
            record("1", "ncm://song/101", at(2026, 10, 1)),
            record("2", "local://audio//storage/emulated/0/Music/SongB.flac", at(2026, 10, 2), provider = "local", name = "Song B", artist = "Artist B"),
            record("3", "ncm://song/303", at(2026, 10, 3)),
        )
        val recent = listOf(
            TrackSummary(
                id = "ncm://song/101",
                name = "Song 101",
                artist = "Artist A",
                album = "Album 101",
                coverUrl = "https://img/101.jpg",
                durationMs = 200_000L,
            ),
        )
        val localItems = listOf(
            LocalMediaItem(
                path = "D:/Music/SongB.flac",
                title = "Song B",
                artist = "Artist B",
                album = "Album B",
                mediaType = MediaType.AUDIO,
                coverUri = "file:///D:/covers/b.jpg",
            ),
        )
        // 伴生封面会经过平台文件系统查找，需要与音频同目录的真实条目。
        val audio = folder.newFile("303.flac")
        val cover = folder.newFile("303.jpg")
        val downloads = listOf(
            DownloadTask(
                id = "dl-303",
                mediaId = "303",
                providerId = "ncm",
                title = "Song 303",
                artist = "Artist C",
                coverUrl = "https://img/303-remote.jpg",
                status = DownloadStatus.COMPLETED,
                localPath = audio.invariantSeparatorsPath,
                createdAt = 1L,
                album = "Album 303",
            ),
        )

        val meta = ListeningCoverEnricher.collectLocalMeta(
            records = records,
            recentTracks = recent,
            localItems = localItems,
            downloads = downloads,
            localFileExists = { it == "D:/covers/b.jpg" || File(it) == audio || File(it) == cover },
        )

        assertEquals("https://img/101.jpg", meta["ncm://song/101"]?.coverUrl)
        assertEquals("Album 101", meta["ncm://song/101"]?.album)
        assertEquals("file:///D:/covers/b.jpg", meta["local://audio//storage/emulated/0/Music/SongB.flac"]?.coverUrl)
        assertEquals("file:///" + cover.invariantSeparatorsPath, meta["ncm://song/303"]?.coverUrl)
        assertEquals("Album 303", meta["ncm://song/303"]?.album)
    }

    @Test
    fun `planRemoteLookupTargets 优先年度首尾曲与高时长曲目并支持裸ID映射`() {
        val records = listOf(
            record("y25", "ncm://song/old", at(2025, 12, 1), playedMs = 999_000L),
            record("f", "ncm://song/first", at(2026, 1, 1), playedMs = 50_000L),
            record("top", "12345", at(2026, 6, 1), playedMs = 800_000L, provider = "ncm"),
            record("mid", "ncm://song/mid", at(2026, 7, 1), playedMs = 120_000L),
            record("other", "kugou://song/k1", at(2026, 8, 1), playedMs = 900_000L, provider = "kugou"),
            record("local", "local://audio/a.mp3", at(2026, 9, 1), playedMs = 900_000L, provider = "local"),
            record("done", "ncm://song/done", at(2026, 10, 1), coverUrl = "https://img/done.jpg"),
            record("l", "ncm://song/last", at(2026, 12, 15), playedMs = 40_000L),
        )

        val targets = ListeningCoverEnricher.planRemoteLookupTargets(
            records = records,
            activeProviderId = "ncm",
            priorityYear = 2026,
            alreadyAttemptedQueryIds = setOf("ncm://song/mid"),
        )

        assertEquals(
            listOf("ncm://song/first", "ncm://song/last", "ncm://song/12345", "ncm://song/old"),
            targets.map { it.queryMediaId },
        )
        assertEquals(listOf("12345"), targets[2].recordMediaIds)

        val fetched = listOf(
            TrackSummary(
                id = "ncm://song/12345",
                name = "Top",
                artist = "A",
                album = "Top Album",
                coverUrl = "https://img/12345.jpg",
                durationMs = 200_000L,
                albumResourceId = "alb-123",
                artists = listOf(ArtistSummary(1L, "A", null, "1")),
            ),
        )
        val mapped = ListeningCoverEnricher.mapFetchedTracksToRecordMeta(targets, fetched, "ncm")
        assertTrue("12345" in mapped)
        assertEquals("https://img/12345.jpg", mapped["12345"]?.coverUrl)
        assertEquals("Top Album", mapped["12345"]?.album)
        assertEquals("alb-123", mapped["12345"]?.albumId)
    }

    @Test
    fun `失效本地file路径与brokenCoverUrls会被清理并触发重新计划远端补齐`() {
        assertTrue(
            ListeningCoverEnricher.isLocalFileUriValid("file:///D:/My%20Music/cover.jpg") { path ->
                path == "D:/My Music/cover.jpg"
            },
        )
        assertEquals(
            "file:///D:/Downloads/303.jpg",
            ListeningCoverEnricher.toLocalFileUri("D:\\Downloads\\303.jpg"),
        )

        val cache = mutableMapOf(
            "ncm://song/1" to cp.player.core.insights.InsightsTrackMeta(
                coverUrl = "file:///D:/deleted/1.jpg",
                album = "Album 1",
            ),
            "ncm://song/2" to cp.player.core.insights.InsightsTrackMeta(
                coverUrl = "https://expired.cdn/2.jpg",
                album = "Album 2",
            ),
        )
        val dirty = ListeningCoverEnricher.sanitizeMetaCache(
            cache = cache,
            localFileExists = { false },
            brokenCoverUrls = setOf("https://expired.cdn/2.jpg"),
        )
        assertTrue(dirty)
        assertEquals(null, cache["ncm://song/1"]?.coverUrl)
        assertEquals("Album 1", cache["ncm://song/1"]?.album)
        assertEquals(null, cache["ncm://song/2"]?.coverUrl)

        val records = listOf(
            record("old", "ncm://song/10", at(2026, 2, 1), coverUrl = "https://expired.cdn/old.jpg"),
            record("new", "ncm://song/10", at(2026, 5, 1), coverUrl = "https://fresh.cdn/new.jpg"),
            record("deadLocal", "ncm://song/20", at(2026, 6, 1), coverUrl = "file:///D:/missing.jpg"),
        )
        val localMeta = ListeningCoverEnricher.collectLocalMeta(
            records = records,
            recentTracks = emptyList(),
            localItems = emptyList(),
            downloads = emptyList(),
            localFileExists = { false },
            brokenCoverUrls = setOf("https://expired.cdn/old.jpg"),
        )
        assertEquals("https://fresh.cdn/new.jpg", localMeta["ncm://song/10"]?.coverUrl)

        val targets = ListeningCoverEnricher.planRemoteLookupTargets(
            records = records,
            activeProviderId = "ncm",
            priorityYear = 2026,
            alreadyAttemptedQueryIds = emptySet(),
            localFileExists = { false },
            brokenCoverUrls = setOf("https://expired.cdn/old.jpg"),
            forceRefreshMediaIds = setOf("ncm://song/10"),
        )
        assertEquals(listOf("ncm://song/10", "ncm://song/20"), targets.map { it.queryMediaId })
    }
}
