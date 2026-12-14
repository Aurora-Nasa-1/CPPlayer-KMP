package cp.player.app.repository

import cp.player.core.BackendResult
import cp.player.core.music.*
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 仓库层只经强类型 [UnifiedMusicSource] 取数。
 *
 * 旧的 JSON 桥（`MusicApiService` + `callApi` 断言）随兼容层一起删除；
 * 这里保留的是「opaque id 端到端不被改写」与「不猜可选字段」两件事。
 */
class MusicRepositoryResourceIdTest {

    @Test
    fun `explore refill requests three at a time and excludes queued songs`() {
        runBlocking {
            val calls = mutableListOf<List<Any?>>()
            val batches = listOf(listOf("1", "2", "3"), listOf("3", "4", "5"))
            val source = java.lang.reflect.Proxy.newProxyInstance(
                UnifiedMusicSource::class.java.classLoader,
                arrayOf(UnifiedMusicSource::class.java),
            ) { _, method, args ->
                check(method.name == "getPersonalFmMode")
                val batch = batches[calls.size]
                calls += args.take(3)
                BackendResult.Success(batch.map { TrackSummary(it, "Track $it", "Artist", null, null, 180_000L) })
            } as UnifiedMusicSource
            val result = MusicRepository(source).getPersonalFmBatch(
                targetSize = 5,
                maxRequests = 2,
                mode = "EXPLORE",
                excludedIds = setOf("netease://song/1"),
            )
            assertEquals(listOf("2", "3", "4", "5"), result.getOrNull()?.map { it.id })
            assertEquals<List<List<Any?>>>(List(2) { listOf("EXPLORE", "", 3) }, calls)
        }
    }

    @Test
    fun `legacy personal FM fallback is bounded and only used for unsupported default mode`() {
        runBlocking {
            val tracks = (1..3).map { TrackSummary("test://song/$it", "Track", "Artist", null, null, 180_000L) }
            val offline = BackendResult.Error("Offline")
            var legacyCalls = 0
            val source = java.lang.reflect.Proxy.newProxyInstance(
                UnifiedMusicSource::class.java.classLoader,
                arrayOf(UnifiedMusicSource::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "getPersonalFmMode" -> if (args[2] == 3) offline else BackendResult.Unsupported("Mode unavailable")
                    "getPersonalFm" -> BackendResult.Success(tracks).also { legacyCalls++ }
                    else -> error("Unexpected source call: ${method.name}")
                }
            } as UnifiedMusicSource
            val repository = MusicRepository(source)
            assertEquals(tracks.take(2), repository.getPersonalFmMode(limit = 2).getOrNull())
            assertTrue(repository.getPersonalFmMode(mode = "EXPLORE", limit = 2) is BackendResult.Unsupported)
            assertEquals(offline, repository.getPersonalFmMode(limit = 3))
            assertEquals(1, legacyCalls)
        }
    }

    @Test
    fun `comment repository preserves opaque cursors and effective server sorting`() {
        runBlocking {
            val calls = mutableListOf<List<Any?>>()
            val page = CommentPage(emptyList(), 0, true, "", 2, nextCursor = "")
            @Suppress("UNCHECKED_CAST")
            val source = java.lang.reflect.Proxy.newProxyInstance(
                UnifiedMusicSource::class.java.classLoader,
                arrayOf(UnifiedMusicSource::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "getCommentsPage" -> {
                        calls += args.take(6)
                        BackendResult.Success(page)
                    }
                    else -> error("Unexpected source call: ${method.name}")
                }
            } as UnifiedMusicSource
            val repository = MusicRepository(source)
            for (cursor in listOf(null, "", "opaque+/==:%20")) {
                assertEquals(page, repository.getComments(
                    "test://playlist/Playlist-A", "playlist", 7, 21, 1, cursor,
                ).getOrNull())
                assertEquals(listOf("test://playlist/Playlist-A", "playlist", 7, 21, 1, cursor), calls.last())
            }
            assertEquals(3, calls.size)
        }
    }

    @Test
    fun `typed search and detail never round trip through JSON or guess optional metadata`() = runBlocking {
        val track = TrackSummary("test://song/001", "Short", "Artist", null, null, 9_500L)
        val requests = mutableListOf<Pair<Int, Int>>()
        val source = object : UnifiedMusicSource {
            override suspend fun getTrackDetail(mediaId: String) = BackendResult.Success(track)
            override suspend fun getTrackDetails(mediaIds: List<String>) = BackendResult.Success(listOf(track))
            override suspend fun getSongUrl(mediaId: String, level: String) = BackendResult.Unsupported("unused")
            override suspend fun search(keywords: String, type: Int, providers: List<String>?) =
                searchPage(keywords, type, 30, 0, providers)
            override suspend fun searchPage(keywords: String, type: Int, limit: Int, offset: Int, providers: List<String>?): MusicResult<SearchResult> {
                requests += limit to offset
                return BackendResult.Success(SearchResult(listOf(track), emptyList(), emptyList()))
            }
            override suspend fun getUserPlaylists(providerId: String, uid: Long) = BackendResult.Unsupported("unused")
        }
        val repository = MusicRepository(source)
        assertEquals(track, repository.search("short", 1, 10, 20).getOrNull()?.songs?.single())
        assertEquals(listOf(10 to 20), requests)
        val detail = repository.getSongDetailInfo(track.id).getOrNull()!!
        assertEquals(track.id, detail.songId)
        assertEquals(9_500L, detail.durationMs)
        assertEquals(null, detail.fee)
        assertEquals(null, detail.maxBitrate)
        assertTrue(MusicRepository().search("short", 1) is BackendResult.Unsupported)
    }

    @Test
    fun `strongly typed unifiedSource is preferred without JSON serialization round trip`() = runBlocking {
        val track = TrackSummary("netease://song/001", "Track", "Artist", null, null, 180_000L)
        val album = AlbumDetail(
            id = 101L, name = "Album", coverUrl = null, artistName = "Artist", artistId = 201L,
            publishTimeMs = null, company = null, description = null, tracks = listOf(track),
            resourceId = "album-001", artistResourceId = "artist-001",
        )
        val playlist = PlaylistDetail(
            summary = PlaylistSummary(1L, "List", null, 1, "Creator", "list-001"),
            tracks = listOf(track),
            description = "Desc",
        )
        val profile = ArtistProfile(
            id = 201L, name = "Artist", avatarUrl = null, briefDesc = "Bio", alias = emptyList(),
            albumSize = 5, musicSize = 10, followeds = 100, resourceId = "artist-001",
        )

        val source = object : UnifiedMusicSource {
            override suspend fun getTrackDetail(mediaId: String) = BackendResult.Success(track)
            override suspend fun getTrackDetails(mediaIds: List<String>) = BackendResult.Success(listOf(track))
            override suspend fun getSongUrl(mediaId: String, level: String) = BackendResult.Unsupported("unused")
            override suspend fun search(keywords: String, type: Int, providers: List<String>?) =
                BackendResult.Unsupported("unused")
            override suspend fun getUserPlaylists(providerId: String, uid: Long) =
                BackendResult.Unsupported("unused")
            override suspend fun getPlaylistDetail(mediaId: String): MusicResult<PlaylistDetail> =
                BackendResult.Success(playlist)
            override suspend fun getPlaylistTracks(mediaId: String, limit: Int, offset: Int): MusicResult<CatalogPage<TrackSummary>> =
                BackendResult.Success(CatalogPage(listOf(track), 1, false))
            override suspend fun getAlbumDetail(mediaId: String): MusicResult<AlbumDetail> =
                BackendResult.Success(album)
            override suspend fun getArtistProfile(mediaId: String): MusicResult<ArtistProfile> =
                BackendResult.Success(profile)
            override suspend fun getArtistTracks(mediaId: String, limit: Int, offset: Int): MusicResult<CatalogPage<TrackSummary>> =
                BackendResult.Success(CatalogPage(listOf(track), 1, false))
            override suspend fun getArtistAlbums(mediaId: String, limit: Int, offset: Int): MusicResult<CatalogPage<AlbumSummary>> =
                BackendResult.Success(CatalogPage(listOf(AlbumSummary(101L, "Album", null, "Artist", 1, null, 201L, "album-001", "artist-001")), 1, false))
            override suspend fun getUserPlaylistPage(mediaId: String, limit: Int, offset: Int): MusicResult<CatalogPage<PlaylistSummary>> =
                BackendResult.Success(CatalogPage(listOf(playlist.summary), 1, false))
        }

        val repository = MusicRepository(source)
        assertEquals(playlist.summary.resourceId, repository.getPlaylistDetail("list-001").getOrNull()?.summary?.resourceId)
        assertEquals(1, repository.getPlaylistTracks("list-001", 300, 0).getOrNull()?.tracks?.size)
        assertEquals(album.resourceId, repository.getAlbumDetail("album-001").getOrNull()?.resourceId)
        assertEquals(profile.resourceId, repository.getArtistProfile("artist-001")?.resourceId)
        assertEquals(track.id, repository.getArtistTopSongs("artist-001").getOrNull()?.single()?.id)
        assertEquals("album-001", repository.getArtistAlbums("artist-001", 10).getOrNull()?.single()?.resourceId)
        assertEquals(1L, repository.getArtistTracksPage("artist-001", 50, 0).getOrNull()?.total)
        assertEquals(false, repository.getArtistAlbumsPage("artist-001", 50, 0).getOrNull()?.hasMore)
        assertEquals(listOf(playlist.summary), repository.getUserPlaylistsOf("user-001").getOrNull())
    }

    @Test
    fun `repository operates without legacy api bridge when unifiedSource is supplied`() = runBlocking {
        val playlist = PlaylistDetail(
            summary = PlaylistSummary(1L, "List", null, 1, null, "list-001"),
            tracks = emptyList(),
            description = null,
        )
        @Suppress("UNCHECKED_CAST")
        val source = java.lang.reflect.Proxy.newProxyInstance(
            UnifiedMusicSource::class.java.classLoader,
            arrayOf(UnifiedMusicSource::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getPlaylistDetail" -> BackendResult.Success(playlist)
                else -> BackendResult.Unsupported("unused")
            }
        } as UnifiedMusicSource
        val repository = MusicRepository(source)
        assertEquals("list-001", repository.getPlaylistDetail("list-001").getOrNull()?.summary?.resourceId)
        assertTrue(repository.getIntelligenceSongs("song-1", 1L) is BackendResult.Unsupported)
    }

    @Test
    fun `missing hasMore keeps pagination open only while the page is full`() = runBlocking {
        val source = object : UnifiedMusicSource {
            override suspend fun getTrackDetail(mediaId: String) = BackendResult.Unsupported("unused")
            override suspend fun getTrackDetails(mediaIds: List<String>) = BackendResult.Unsupported("unused")
            override suspend fun getSongUrl(mediaId: String, level: String) = BackendResult.Unsupported("unused")
            override suspend fun search(keywords: String, type: Int, providers: List<String>?) =
                BackendResult.Unsupported("unused")
            override suspend fun getUserPlaylists(providerId: String, uid: Long) =
                BackendResult.Unsupported("unused")
            override suspend fun getPlaylistTracks(
                mediaId: String,
                limit: Int,
                offset: Int,
            ): MusicResult<CatalogPage<TrackSummary>> {
                val count = if (mediaId.endsWith("full-page")) limit else 110
                val tracks = (0 until count).map {
                    TrackSummary("test://song/$offset-$it", "Track", "Artist", null, null, 180_000L)
                }
                return BackendResult.Success(CatalogPage(tracks, 410, hasMore = null))
            }
        }
        val repository = MusicRepository(source)

        // 上游没给 hasMore 且返回满页：不能谎称到底，否则 300 首之后的歌单会被截断。
        val fullPage = repository.getPlaylistTracks("test://playlist/full-page", 300, 0).getOrNull()!!
        assertEquals(300, fullPage.tracks.size)
        assertEquals(true, fullPage.hasMore)
        assertEquals(false, fullPage.paginationSpecified)

        // 不足一页时即使上游没给 hasMore 也应停下，避免继续请求越界 offset。
        val tailPage = repository.getPlaylistTracks("test://playlist/tail-page", 300, 300).getOrNull()!!
        assertEquals(110, tailPage.tracks.size)
        assertEquals(false, tailPage.hasMore)
        assertEquals(false, tailPage.paginationSpecified)
    }
}
