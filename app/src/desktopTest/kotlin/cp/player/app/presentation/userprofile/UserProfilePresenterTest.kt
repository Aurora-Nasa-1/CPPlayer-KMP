package cp.player.app.presentation.userprofile

import cp.player.app.i18n.CpStrings
import cp.player.app.repository.MusicRepository
import cp.player.app.repository.MusicRepositoryContext
import cp.player.core.BackendResult
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistProfile
import cp.player.core.music.CatalogPage
import cp.player.core.music.MusicResult
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UserProfilePresenterTest {

    private fun testContext(providerId: String = "test", uid: String = "tester") = object : MusicRepositoryContext {
        override fun activeProviderId(): String = providerId
        override fun activeUid(providerId: String): String = uid
        override fun currentUserId(): String = uid
    }

    private fun fakeArtistSource(
        totalAlbums: Int,
        totalTracks: Int,
        omitHasMore: Boolean = false,
        ignoreOffsetForSongs: Boolean = false,
        failOnOffset50: Boolean = false,
    ): UnifiedMusicSource {
        val allAlbums = (1..totalAlbums).map { i ->
            AlbumSummary(
                id = i.toLong(),
                name = "Album $i",
                coverUrl = null,
                artistName = "Artist",
                trackCount = 10,
                publishTimeMs = null,
                artistId = 9001L,
                resourceId = "album-$i",
                artistResourceId = "9001",
            )
        }
        val allTracks = (1..totalTracks).map { i ->
            TrackSummary(
                id = "song-$i",
                name = "Song $i",
                artist = "Artist",
                album = "Album ${(i - 1) / 10 + 1}",
                coverUrl = null,
                durationMs = 180_000L,
            )
        }
        val profile = ArtistProfile(
            id = 9001L,
            name = "Test Artist",
            avatarUrl = null,
            briefDesc = "Bio",
            alias = emptyList(),
            albumSize = totalAlbums,
            musicSize = totalTracks,
            followeds = 1000,
            resourceId = "9001",
        )
        return object : UnifiedMusicSource {
            override suspend fun getTrackDetail(mediaId: String) = BackendResult.Unsupported("unused")
            override suspend fun getTrackDetails(mediaIds: List<String>) = BackendResult.Unsupported("unused")
            override suspend fun getSongUrl(mediaId: String, level: String) = BackendResult.Unsupported("unused")
            override suspend fun search(keywords: String, type: Int, providers: List<String>?) =
                BackendResult.Unsupported("unused")
            override suspend fun getUserPlaylists(providerId: String, uid: Long) =
                BackendResult.Unsupported("unused")

            override suspend fun getArtistProfile(mediaId: String): MusicResult<ArtistProfile> =
                BackendResult.Success(profile)

            override suspend fun getArtistAlbums(mediaId: String, limit: Int, offset: Int): MusicResult<CatalogPage<AlbumSummary>> {
                val slice = allAlbums.drop(offset).take(limit)
                val hasMore = if (omitHasMore) null else (offset + slice.size) < allAlbums.size
                return BackendResult.Success(CatalogPage(slice, allAlbums.size.toLong(), hasMore))
            }

            override suspend fun getArtistTracks(mediaId: String, limit: Int, offset: Int): MusicResult<CatalogPage<TrackSummary>> {
                if (failOnOffset50 && offset == 50) {
                    return BackendResult.Error("Temporary network error")
                }
                val effectiveOffset = if (ignoreOffsetForSongs) 0 else offset
                val slice = allTracks.drop(effectiveOffset).take(limit)
                val hasMore = if (omitHasMore) null else (effectiveOffset + slice.size) < allTracks.size
                return BackendResult.Success(CatalogPage(slice, allTracks.size.toLong(), hasMore))
            }
        }
    }

    @Test
    fun `loads 50 plus albums and all tracks beyond top 50`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = MusicRepository(
            unifiedSource = fakeArtistSource(totalAlbums = 75, totalTracks = 130),
            sessionContext = testContext("p1"),
        )
        val presenter = UserProfilePresenter(
            scope = this,
            repository = { repo },
            ioDispatcher = dispatcher,
        )

        presenter.load("9001", "Test Artist", CpStrings.zh)
        advanceUntilIdle()

        val initial = presenter.state.value
        assertFalse(initial.loading)
        assertEquals(50, initial.bundle?.albums?.size)
        assertEquals(75, initial.bundle?.albumCount)
        assertTrue(initial.albumsHasMore)
        assertEquals(50, initial.bundle?.songs?.size)
        assertEquals(130, initial.bundle?.songCount)
        assertTrue(initial.songsHasMore)

        // 加载下一页专辑（51..75）
        presenter.loadMoreAlbums(CpStrings.zh)
        advanceUntilIdle()
        val afterAlbums = presenter.state.value
        assertEquals(75, afterAlbums.bundle?.albums?.size)
        assertFalse(afterAlbums.albumsHasMore)
        assertNull(afterAlbums.albumsLoadMoreError)

        // 加载下一页歌曲（51..100）
        presenter.loadMoreSongs(CpStrings.zh)
        advanceUntilIdle()
        val afterOneSongPage = presenter.state.value
        assertEquals(100, afterOneSongPage.bundle?.songs?.size)
        assertTrue(afterOneSongPage.songsHasMore)

        // 加载全部剩余歌曲（101..130）
        presenter.loadAllSongs(CpStrings.zh)
        advanceUntilIdle()
        val afterAllSongs = presenter.state.value
        assertEquals(130, afterAllSongs.bundle?.songs?.size)
        assertFalse(afterAllSongs.songsHasMore)
        assertFalse(afterAllSongs.fetchingAllSongs)
        assertEquals("song-51", afterAllSongs.bundle?.songs?.get(50)?.id)
        assertEquals("song-130", afterAllSongs.bundle?.songs?.last()?.id)
    }

    @Test
    fun `missing hasMore falls back to full page check and loadAllAlbums fetches everything`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = MusicRepository(
            unifiedSource = fakeArtistSource(totalAlbums = 120, totalTracks = 50, omitHasMore = true),
            sessionContext = testContext("p2"),
        )
        val presenter = UserProfilePresenter(
            scope = this,
            repository = { repo },
            ioDispatcher = dispatcher,
        )

        presenter.load("9001", "Test Artist", CpStrings.zh)
        advanceUntilIdle()
        assertTrue(presenter.state.value.albumsHasMore)

        presenter.loadAllAlbums(CpStrings.zh)
        advanceUntilIdle()
        assertEquals(120, presenter.state.value.bundle?.albums?.size)
        assertFalse(presenter.state.value.albumsHasMore)
    }

    @Test
    fun `broken provider ignoring offset stops pagination instead of looping`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = MusicRepository(
            unifiedSource = fakeArtistSource(totalAlbums = 20, totalTracks = 120, ignoreOffsetForSongs = true),
            sessionContext = testContext("p3"),
        )
        val presenter = UserProfilePresenter(
            scope = this,
            repository = { repo },
            ioDispatcher = dispatcher,
        )

        presenter.load("9001", "Test Artist", CpStrings.zh)
        advanceUntilIdle()
        assertTrue(presenter.state.value.songsHasMore)

        presenter.loadMoreSongs(CpStrings.zh)
        advanceUntilIdle()
        assertEquals(50, presenter.state.value.bundle?.songs?.size)
        assertFalse(presenter.state.value.songsHasMore)
    }

    @Test
    fun `song pagination error is exposed and cleared before retry`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var shouldFail = true
        val baseSource = fakeArtistSource(totalAlbums = 10, totalTracks = 80)
        val flakySource = object : UnifiedMusicSource by baseSource {
            override suspend fun getArtistTracks(mediaId: String, limit: Int, offset: Int): MusicResult<CatalogPage<TrackSummary>> {
                if (shouldFail && offset == 50) return BackendResult.Error("Network timeout")
                return baseSource.getArtistTracks(mediaId, limit, offset)
            }
        }
        val repo = MusicRepository(flakySource, sessionContext = testContext("p4"))
        val presenter = UserProfilePresenter(
            scope = this,
            repository = { repo },
            ioDispatcher = dispatcher,
        )

        presenter.load("9001", "Test Artist", CpStrings.zh)
        advanceUntilIdle()

        presenter.loadMoreSongs(CpStrings.zh)
        advanceUntilIdle()
        assertEquals("Network timeout", presenter.state.value.songsLoadMoreError)
        assertTrue(presenter.state.value.songsHasMore)

        shouldFail = false
        presenter.clearSongsLoadMoreError()
        presenter.loadMoreSongs(CpStrings.zh)
        advanceUntilIdle()
        assertNull(presenter.state.value.songsLoadMoreError)
        assertEquals(80, presenter.state.value.bundle?.songs?.size)
        assertFalse(presenter.state.value.songsHasMore)
    }
}
