package cp.player.app.repository

import cp.player.app.AppModel
import cp.player.core.BackendResult
import cp.player.core.music.AlbumDetail
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistAlbumsPage
import cp.player.core.music.ArtistProfile
import cp.player.core.music.ArtistSummary
import cp.player.core.music.ArtistTracksPage
import cp.player.core.music.BannerItem
import cp.player.core.music.Comment
import cp.player.core.music.CommentFloorPage
import cp.player.core.music.CommentPage
import cp.player.core.music.CPMediaId
import cp.player.core.music.MusicResult
import cp.player.core.music.PlaylistDetail
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.PlaylistTracksPage
import cp.player.core.music.ProfileBundle
import cp.player.core.music.RankingSummary
import cp.player.core.music.SearchResult
import cp.player.core.music.SongDetailInfo
import cp.player.core.music.StyleTag
import cp.player.core.music.StyleTracksPage
import cp.player.core.music.TrackSummary
import cp.player.core.music.TrackTag
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/** Application-facing music facade. UI models do not depend on raw Provider/API wiring. */
class MusicRepository(
    internal val unifiedSource: cp.player.core.music.UnifiedMusicSource? = null,
    private val sessionContext: MusicRepositoryContext? = null,
) {

    internal companion object {
        const val PLAYLIST_CACHE_FRESH_TTL_MS = 60_000L
        const val PLAYLIST_CACHE_STALE_TTL_MS = 30 * 60_000L
        const val FIRST_PLAYLIST_PAGE_SIZE = 300
        const val ARTIST_PAGE_SIZE = 50
    }

    /** Release idle entries from global SWR caches while keeping hot playlist/album detail. */
    internal suspend fun trimReadCachesForLowMemory() {
        MusicReadCaches.trimForLowMemory()
        playlistDetailCache.trimTo(12)
        playlistTracksCache.trimTo(12)
        albumDetailCache.trimTo(8)
        cloudTracksCache.trimTo(4)
    }

    /**
     * Provider self-check surfaced on the health screen.
     *
     * @param probeUpstream true only for an explicit user action; the background
     *   page load must never trigger upstream probes.
     */
    suspend fun providerDiagnostics(probeUpstream: Boolean): BackendResult<cp.player.sdk.ProviderDiagnostics> =
        unifiedSource?.diagnose(cp.player.sdk.DiagnoseRequest(probeUpstream))
            ?: BackendResult.Error(
                "No active SDK provider",
                category = cp.player.sdk.FailureCategory.RUNTIME,
            )

    internal fun currentProviderId(): String = sessionContext?.activeProviderId() ?: AppModel.activeProviderId()
    private fun currentUid(providerId: String): String? = sessionContext?.activeUid(providerId)
        ?: runCatching { cp.player.app.auth.AccountStore.activeUid(providerId) }.getOrNull()
        ?: sessionContext?.currentUserId()
        ?: AppModel.userProfileFlow.value?.resourceId
    private fun currentSourceGen(): Int = sessionContext?.sourceGeneration() ?: runCatching { AppModel.sourceGeneration.value }.getOrDefault(0)
    private fun currentAccountGen(): Int = sessionContext?.accountGeneration() ?: runCatching { AppModel.accountGeneration.value }.getOrDefault(0)
    private fun currentCookieRev(providerId: String): Long = sessionContext?.cookieRevision(providerId) ?: runCatching { AppModel.cookieStorage.revision(providerId, "default") }.getOrDefault(0L)

    private data class PlaylistCacheContext(
        val providerId: String,
        val accountId: String,
        val sessionId: String,
    )

    // Repository 是应用级单例；缓存换新不依赖某个页面的生命周期。
    private val playlistCacheScope = CoroutineScope(SupervisorJob() + cp.player.core.util.PlatformDispatchers.IO)
    private val playlistDetailCache = SwrCache<PlaylistDetail>(
        PLAYLIST_CACHE_FRESH_TTL_MS,
        PLAYLIST_CACHE_STALE_TTL_MS,
        maxEntries = 32,
    )
    private val playlistTracksCache = SwrCache<PlaylistTracksPage>(
        PLAYLIST_CACHE_FRESH_TTL_MS,
        PLAYLIST_CACHE_STALE_TTL_MS,
        maxEntries = 32,
    )
    private val albumDetailCache = SwrCache<AlbumDetail>(
        PLAYLIST_CACHE_FRESH_TTL_MS,
        PLAYLIST_CACHE_STALE_TTL_MS,
        maxEntries = 24,
    )
    /**
     * 云盘曲目分页缓存。
     *
     * 云盘没有真实歌单 id，不能混进 [playlistTracksCache]：那张表的 key 带 canonical
     * playlist id，云盘若借用某个负数 id，切账号 / 切音源后非常容易读到上一份内容。
     * 这里单独分桶，key 仍复用 [PlaylistCacheKey]，保证 provider / account / session
     * 三段身份完整参与。
     */
    private val cloudTracksCache = SwrCache<PlaylistTracksPage>(
        PLAYLIST_CACHE_FRESH_TTL_MS,
        PLAYLIST_CACHE_STALE_TTL_MS,
        maxEntries = 8,
    )

    private fun playlistCacheContext(providerId: String): PlaylistCacheContext {
        val accountId = currentUid(providerId) ?: "anonymous"
        // revision 只增量标识 cookie 会话，不把 cookie/token 放入内存 key。
        val sessionId = listOf(
            currentSourceGen(),
            currentAccountGen(),
            currentCookieRev(providerId),
        ).joinToString(":")
        return PlaylistCacheContext(providerId, accountId, sessionId)
    }

    internal fun readCacheKey(resource: String): String {
        val context = playlistCacheContext(currentProviderId())
        return listOf(context.providerId, context.accountId, context.sessionId, resource).joinToString("|")
    }

    internal suspend fun <T : Any> cacheRead(
        cache: SwrCache<T>,
        resource: String,
        shouldCache: (T) -> Boolean = { true },
        onRefresh: ((MusicResult<T>) -> Unit)? = null,
        fetch: suspend () -> MusicResult<T>,
    ): MusicResult<T> {
        val key = readCacheKey(resource)
        val guardedRefresh: ((MusicResult<T>) -> Unit)? = onRefresh?.let { callback ->
            { refreshed ->
                if (readCacheKey(resource) == key) {
                    // 后台换新返回空结果 / 失败时不要把已经上屏的有效列表冲掉：
                    // 空列表按 shouldCache 判定为「不入缓存」，同样不应作为刷新结果下发。
                    val data = refreshed.getOrNull()
                    if (data == null || shouldCache(data)) callback(refreshed)
                }
            }
        }
        return cache.get(
            key = key,
            scope = MusicReadCaches.scope,
            shouldCache = shouldCache,
            onRefresh = guardedRefresh,
            fetch = fetch,
        )
    }

    suspend fun getHotSearches(): List<HotSearch> {
        return when (val result = unifiedSource?.getHotSearches()) {
            is BackendResult.Success -> result.data.map { HotSearch(it.keyword, it.description) }
            else -> emptyList()
        }
    }

    suspend fun getSearchSuggestions(keyword: String, exclude: String = ""): List<String> {
        return when (val result = unifiedSource?.getSearchSuggestions(keyword)) {
            is BackendResult.Success -> result.data
                .map(String::trim)
                .filter(String::isNotEmpty)
                .filterNot { exclude.isNotBlank() && it.equals(exclude, ignoreCase = true) }
                .distinct()
                .take(8)
            else -> emptyList()
        }
    }

    suspend fun search(
        keyword: String,
        type: Int,
        onRefresh: ((MusicResult<SearchResult>) -> Unit)? = null,
    ): MusicResult<SearchResult> {
        val normalized = keyword.trim()
        if (normalized.isNotEmpty()) {
            cp.player.core.insights.TasteHookHub.shared.emit(
                providerId = AppModel.activeProviderId(),
                event = cp.player.sdk.ListeningTasteEvent(
                    kind = cp.player.sdk.TasteEventKind.SEARCH_PERFORMED,
                    timestampMs = cp.player.core.util.currentTimeMillis(),
                    query = normalized.take(128),
                ),
            )
        }
        return cacheRead(
            MusicReadCaches.searches,
            "search:$type:$normalized",
            onRefresh = onRefresh,
        ) {
            unifiedSource?.search(normalized, type)
                ?: BackendResult.Unsupported("Unified music source is not configured")
        }
    }

    suspend fun search(keyword: String, type: Int, limit: Int, offset: Int): MusicResult<SearchResult> =
        unifiedSource?.searchPage(keyword, type, limit, offset) ?: BackendResult.Unsupported("Unified music source is not configured")

    private fun playlistDetailKey(
        providerId: String,
        canonicalId: String,
        sortKey: String,
    ): String {
        val context = playlistCacheContext(providerId)
        return PlaylistCacheKey(
            kind = "detail",
            providerId = context.providerId,
            accountId = context.accountId,
            sessionId = context.sessionId,
            playlistId = canonicalId,
            sortKey = sortKey,
        ).encode()
    }

    private fun playlistTracksKey(
        providerId: String,
        canonicalId: String,
        limit: Int,
        offset: Int,
        sortKey: String,
    ): String {
        val context = playlistCacheContext(providerId)
        return PlaylistCacheKey(
            kind = "tracks",
            providerId = context.providerId,
            accountId = context.accountId,
            sessionId = context.sessionId,
            playlistId = canonicalId,
            limit = limit,
            offset = offset,
            sortKey = sortKey,
        ).encode()
    }

    internal fun peekPlaylistDetail(
        id: String,
        sortKey: String = "DEFAULT",
    ): SwrCache.CachePeek<PlaylistDetail>? {
        if (unifiedSource == null) return null
        val providerId = currentProviderId()
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(id, providerId, "playlist")
        return playlistDetailCache.peek(playlistDetailKey(providerId, canonicalId, sortKey))
    }

    internal fun peekPlaylistTracks(
        id: String,
        limit: Int = FIRST_PLAYLIST_PAGE_SIZE,
        offset: Int = 0,
        sortKey: String = "DEFAULT",
    ): SwrCache.CachePeek<PlaylistTracksPage>? {
        if (unifiedSource == null) return null
        val providerId = currentProviderId()
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(id, providerId, "playlist")
        return playlistTracksCache.peek(playlistTracksKey(providerId, canonicalId, limit, offset, sortKey))
    }

    internal fun peekAlbumDetail(id: String): SwrCache.CachePeek<AlbumDetail>? {
        if (unifiedSource == null) return null
        val providerId = currentProviderId()
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(id, providerId, "album")
        return albumDetailCache.peek(readCacheKey("album:$canonicalId"))
    }

    internal fun peekCurrentUserPlaylists(): SwrCache.CachePeek<List<PlaylistSummary>>? {
        val providerId = currentProviderId()
        val uid = AppModel.userProfileFlow.value?.resourceId
            ?: runCatching { cp.player.app.auth.AccountStore.activeUid(providerId) }.getOrNull()
            ?: return null
        return MusicReadCaches.playlists.peek(readCacheKey("account:playlists:$uid"))
    }

    internal fun peekCurrentUserAlbums(
        limit: Int = 100,
        offset: Int = 0,
    ): SwrCache.CachePeek<List<AlbumSummary>>? {
        val providerId = currentProviderId()
        val uid = AppModel.userProfileFlow.value?.resourceId
            ?: runCatching { cp.player.app.auth.AccountStore.activeUid(providerId) }.getOrNull()
            ?: return null
        return MusicReadCaches.albums.peek(readCacheKey("account:albums:$uid:$limit:$offset"))
    }

    internal fun peekTopPlaylists(limit: Int = 30): SwrCache.CachePeek<List<PlaylistSummary>>? =
        MusicReadCaches.playlists.peek(readCacheKey("home:top-playlists:$limit"))

    internal fun peekHighQualityPlaylists(
        category: String = "全部",
        limit: Int = 30,
    ): SwrCache.CachePeek<List<PlaylistSummary>>? =
        MusicReadCaches.playlists.peek(readCacheKey("home:high-quality-playlists:$category:$limit"))

    suspend fun getPlaylistDetail(id: String): MusicResult<PlaylistDetail> =
        getPlaylistDetail(id, "DEFAULT")

    internal suspend fun getPlaylistDetail(
        id: String,
        sortKey: String,
        onRefresh: ((MusicResult<PlaylistDetail>) -> Unit)? = null,
    ): MusicResult<PlaylistDetail> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val providerId = currentProviderId()
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            id, providerId, "playlist"
        )
        val context = playlistCacheContext(providerId)
        val key = playlistDetailKey(providerId, canonicalId, sortKey)
        val guardedRefresh: ((MusicResult<PlaylistDetail>) -> Unit)? = onRefresh?.let { cb ->
            { refreshed -> if (playlistDetailKey(currentProviderId(), canonicalId, sortKey) == key) cb(refreshed) }
        }
        return playlistDetailCache.get(
            key,
            playlistCacheScope,
            shouldCache = { it.tracks.isNotEmpty() || it.summary.trackCount <= 0 },
            onRefresh = guardedRefresh,
        ) {
            when (val result = source.getPlaylistDetail(canonicalId)) {
                is BackendResult.Success -> {
                    val detail = result.data
                    if (detail.tracks.isEmpty()) {
                        when (val tracksResult = getPlaylistTracksCached(
                            source, canonicalId, context,
                            limit = FIRST_PLAYLIST_PAGE_SIZE, offset = 0, sortKey = sortKey,
                        )) {
                            is BackendResult.Success -> BackendResult.Success(detail.copy(tracks = tracksResult.data.tracks))
                            else -> result
                        }
                    } else result
                    }
                is BackendResult.Error -> result
                is BackendResult.Unsupported -> result
            }
        }
    }

    suspend fun getPlaylistTracks(
        id: String,
        limit: Int = FIRST_PLAYLIST_PAGE_SIZE,
        offset: Int = 0,
    ): MusicResult<PlaylistTracksPage> = getPlaylistTracks(id, limit, offset, "DEFAULT")

    internal suspend fun getPlaylistTracks(
        id: String,
        limit: Int,
        offset: Int,
        sortKey: String,
        onRefresh: ((MusicResult<PlaylistTracksPage>) -> Unit)? = null,
    ): MusicResult<PlaylistTracksPage> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val providerId = currentProviderId()
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            id, providerId, "playlist"
        )
        return getPlaylistTracksCached(
            source, canonicalId, playlistCacheContext(providerId), limit, offset, sortKey, onRefresh,
        )
    }

    private suspend fun getPlaylistTracksCached(
        source: cp.player.core.music.UnifiedMusicSource,
        canonicalId: String,
        context: PlaylistCacheContext,
        limit: Int,
        offset: Int,
        sortKey: String,
        onRefresh: ((MusicResult<PlaylistTracksPage>) -> Unit)? = null,
    ): MusicResult<PlaylistTracksPage> {
        val key = PlaylistCacheKey(
            kind = "tracks",
            providerId = context.providerId,
            accountId = context.accountId,
            sessionId = context.sessionId,
            playlistId = canonicalId,
            limit = limit,
            offset = offset,
            sortKey = sortKey,
        ).encode()
        val guardedRefresh: ((MusicResult<PlaylistTracksPage>) -> Unit)? = onRefresh?.let { cb ->
            { refreshed -> if (playlistTracksKey(currentProviderId(), canonicalId, limit, offset, sortKey) == key) cb(refreshed) }
        }
        return playlistTracksCache.get(key, playlistCacheScope, onRefresh = guardedRefresh) {
            when (val result = source.getPlaylistTracks(canonicalId, limit, offset)) {
                is BackendResult.Success -> BackendResult.Success(
                    PlaylistTracksPage(
                        tracks = result.data.items,
                        // 上游没给 hasMore 时不要谎称「没有下一页」：按满页兜底，
                        // 让调用方继续翻页，最终以空页结束（见 PlaylistTracksPage.paginationSpecified）。
                        hasMore = result.data.hasMore ?: (result.data.items.size >= limit),
                        paginationSpecified = result.data.hasMore != null,
                    )
                )
                is BackendResult.Error -> result
                is BackendResult.Unsupported -> result
            }
        }
    }

    suspend fun getAlbumDetail(
        id: String,
        onRefresh: ((MusicResult<AlbumDetail>) -> Unit)? = null,
    ): MusicResult<AlbumDetail> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            id, currentProviderId(), "album"
        )
        return cacheRead(
            albumDetailCache,
            "album:$canonicalId",
            shouldCache = { it.tracks.isNotEmpty() },
            onRefresh = onRefresh,
        ) {
            source.getAlbumDetail(canonicalId)
        }
    }

    suspend fun subscribeAlbum(id: String, subscribe: Boolean): Boolean {
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            id, AppModel.activeProviderId(), "album",
        )
        val ok = (unifiedSource?.subscribeAlbum(canonicalId, subscribe) as? BackendResult.Success)?.data == true
        if (ok) {
            MusicReadCaches.albums.invalidateMatching { it.contains("|account:albums:") }
            AppModel.notifyAlbumFavoriteResourceChanged(id)
            cp.player.core.insights.TasteHookHub.shared.emit(
                providerId = AppModel.activeProviderId(),
                event = cp.player.sdk.ListeningTasteEvent(
                    kind = if (subscribe) cp.player.sdk.TasteEventKind.ALBUM_SUBSCRIBED else cp.player.sdk.TasteEventKind.ALBUM_UNSUBSCRIBED,
                    timestampMs = cp.player.core.util.currentTimeMillis(),
                    albumId = CPMediaId.toRawResourceId(canonicalId),
                    tasteScore = if (subscribe) 0.7f else -0.4f,
                ),
            )
        }
        return ok
    }

    suspend fun getArtistProfile(id: String): ArtistProfile? {
        val source = unifiedSource ?: return null
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            id, currentProviderId(), "artist"
        )
        return (source.getArtistProfile(canonicalId) as? BackendResult.Success)?.data
    }

    suspend fun getArtistTopSongs(id: String): MusicResult<List<TrackSummary>> =
        when (val result = getArtistTracksPage(id, limit = ARTIST_PAGE_SIZE, offset = 0)) {
            is BackendResult.Success -> BackendResult.Success(result.data.tracks)
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }

    /** 分页获取歌手曲目（首屏热门 50 首 + 后续全部歌曲）。 */
    suspend fun getArtistTracksPage(
        id: String,
        limit: Int = ARTIST_PAGE_SIZE,
        offset: Int = 0,
    ): MusicResult<ArtistTracksPage> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            id, currentProviderId(), "artist"
        )
        return when (val result = source.getArtistTracks(canonicalId, limit = limit, offset = offset)) {
            is BackendResult.Success -> BackendResult.Success(
                ArtistTracksPage(
                    tracks = result.data.items,
                    total = result.data.total,
                    hasMore = result.data.items.isNotEmpty() &&
                        (result.data.hasMore ?: (result.data.items.size >= limit)),
                    paginationSpecified = result.data.hasMore != null,
                )
            )
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }
    }

    suspend fun getArtistAlbums(id: String, limit: Int = ARTIST_PAGE_SIZE): MusicResult<List<AlbumSummary>> =
        when (val result = getArtistAlbumsPage(id, limit = limit, offset = 0)) {
            is BackendResult.Success -> BackendResult.Success(result.data.albums)
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }

    /** 分页获取歌手专辑（支持超过 50 张专辑的歌手继续翻页）。 */
    suspend fun getArtistAlbumsPage(
        id: String,
        limit: Int = ARTIST_PAGE_SIZE,
        offset: Int = 0,
    ): MusicResult<ArtistAlbumsPage> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            id, currentProviderId(), "artist"
        )
        return when (val result = source.getArtistAlbums(canonicalId, limit = limit, offset = offset)) {
            is BackendResult.Success -> BackendResult.Success(
                ArtistAlbumsPage(
                    albums = result.data.items,
                    total = result.data.total,
                    hasMore = result.data.items.isNotEmpty() &&
                        (result.data.hasMore ?: (result.data.items.size >= limit)),
                    paginationSpecified = result.data.hasMore != null,
                )
            )
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }
    }

    suspend fun getUserPlaylistsOf(uid: String): MusicResult<List<PlaylistSummary>> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val canonicalId = cp.player.core.music.CPMediaId.toCanonicalMediaId(
            uid, currentProviderId(), "user"
        )
        return when (val result = source.getUserPlaylistPage(canonicalId, limit = 100, offset = 0)) {
            is BackendResult.Success -> BackendResult.Success(result.data.items)
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }
    }

    suspend fun deletePlaylist(id: String): Boolean {
        val canonicalId = canonicalPlaylistId(id)
        return playlistMutation(canonicalId, unifiedSource?.deletePlaylist(canonicalId))
    }
    suspend fun unsubscribePlaylist(id: String): Boolean = subscribePlaylist(id, false)
    suspend fun subscribePlaylist(id: String, subscribe: Boolean): Boolean {
        val canonicalId = canonicalPlaylistId(id)
        val ok = playlistMutation(canonicalId, unifiedSource?.subscribePlaylist(canonicalId, subscribe))
        if (ok) {
            cp.player.core.insights.TasteHookHub.shared.emit(
                providerId = AppModel.activeProviderId(),
                event = cp.player.sdk.ListeningTasteEvent(
                    kind = if (subscribe) cp.player.sdk.TasteEventKind.PLAYLIST_SUBSCRIBED else cp.player.sdk.TasteEventKind.PLAYLIST_UNSUBSCRIBED,
                    timestampMs = cp.player.core.util.currentTimeMillis(),
                    playlistId = CPMediaId.toRawResourceId(canonicalId),
                    tasteScore = if (subscribe) 0.7f else -0.4f,
                ),
            )
        }
        return ok
    }
    suspend fun addTracksToPlaylist(playlistId: String, ids: List<String>): Boolean {
        val canonicalId = canonicalPlaylistId(playlistId)
        val providerId = AppModel.activeProviderId()
        val tracks = ids.map { cp.player.core.music.CPMediaId.toCanonicalMediaId(it, providerId, "song") }
        val ok = playlistMutation(canonicalId, unifiedSource?.addTracksToPlaylist(canonicalId, tracks))
        if (ok) {
            val now = cp.player.core.util.currentTimeMillis()
            val rawPlaylistId = CPMediaId.toRawResourceId(canonicalId)
            tracks.forEach { mediaId ->
                cp.player.core.insights.TasteHookHub.shared.emit(
                    providerId = providerId,
                    event = cp.player.sdk.ListeningTasteEvent(
                        kind = cp.player.sdk.TasteEventKind.ADDED_TO_PLAYLIST,
                        timestampMs = now,
                        trackId = CPMediaId.toRawResourceId(mediaId),
                        playlistId = rawPlaylistId,
                        tasteScore = 0.75f,
                    ),
                    rawMediaId = mediaId,
                )
            }
        }
        return ok
    }
    suspend fun removeTracksFromPlaylist(playlistId: String, ids: List<String>): Boolean {
        val canonicalId = canonicalPlaylistId(playlistId)
        val providerId = AppModel.activeProviderId()
        val tracks = ids.map { cp.player.core.music.CPMediaId.toCanonicalMediaId(it, providerId, "song") }
        val ok = playlistMutation(canonicalId, unifiedSource?.removeTracksFromPlaylist(canonicalId, tracks))
        if (ok) {
            val now = cp.player.core.util.currentTimeMillis()
            val rawPlaylistId = CPMediaId.toRawResourceId(canonicalId)
            tracks.forEach { mediaId ->
                cp.player.core.insights.TasteHookHub.shared.emit(
                    providerId = providerId,
                    event = cp.player.sdk.ListeningTasteEvent(
                        kind = cp.player.sdk.TasteEventKind.REMOVED_FROM_PLAYLIST,
                        timestampMs = now,
                        trackId = CPMediaId.toRawResourceId(mediaId),
                        playlistId = rawPlaylistId,
                        tasteScore = -0.35f,
                    ),
                    rawMediaId = mediaId,
                )
            }
        }
        return ok
    }
    suspend fun renamePlaylist(playlistId: String, name: String): Boolean {
        val canonicalId = canonicalPlaylistId(playlistId)
        return playlistMutation(canonicalId, unifiedSource?.renamePlaylist(canonicalId, name))
    }

    private fun canonicalPlaylistId(id: String): String =
        cp.player.core.music.CPMediaId.toCanonicalMediaId(id, AppModel.activeProviderId(), "playlist")

    private suspend fun invalidatePlaylistReadLists() {
        MusicReadCaches.playlists.invalidateMatching {
            it.contains("|account:playlists:") || it.contains("|home:")
        }
        val providerId = AppModel.activeProviderId()
        val uid = AppModel.userProfileFlow.value?.resourceId
            ?: runCatching { cp.player.app.auth.AccountStore.activeUid(providerId) }.getOrNull()
        if (!uid.isNullOrBlank()) {
            val canonicalUid = cp.player.core.music.CPMediaId.toCanonicalMediaId(uid, providerId, "user")
            MusicReadCaches.profiles.invalidate(readCacheKey("profile:$canonicalUid"))
        }
    }

    private suspend fun playlistMutation(
        canonicalId: String,
        result: MusicResult<Boolean>?,
    ): Boolean {
        val ok = (result as? BackendResult.Success)?.data == true
        if (ok) {
            val prefix = PlaylistCacheKey.playlistPrefix(canonicalId)
            playlistDetailCache.invalidateMatching { it.startsWith(prefix) }
            playlistTracksCache.invalidateMatching { it.startsWith(prefix) }
            invalidatePlaylistReadLists()
            AppModel.notifyPlaylistChanged(cp.player.core.music.CPMediaId.toRawResourceId(canonicalId))
        }
        return ok
    }

    suspend fun createPlaylistResource(name: String): MusicResult<String> {
        val result = unifiedSource?.createPlaylist(name)
            ?: BackendResult.Unsupported("Unified music source is not configured")
        if (result is BackendResult.Success) {
            invalidatePlaylistReadLists()
            AppModel.notifyPlaylistChanged(result.data)
        }
        return result
    }

    /**
     * 心动模式/智能播放列表。
     *
     * ⚠️ `playlistId` 是**必填**：上游 `playmode/intelligence/list` 要求 `pid` 指向一个
     * 真实歌单（约定用「我喜欢的音乐」收藏夹），传 `0` 会直接报错或返回空 ——
     * 与旧项目 `PlaybackRepository.getHeartbeatSongs(songId, playlistId)` 的行为一致。
     */
    suspend fun getIntelligenceSongs(songId: String, playlistId: Long): MusicResult<List<TrackSummary>> {
        val providerId = AppModel.activeProviderId()
        val song = cp.player.core.music.CPMediaId.toCanonicalMediaId(songId, providerId, "song")
        val playlist = cp.player.core.music.CPMediaId.toCanonicalMediaId(playlistId.toString(), providerId, "playlist")
        return unifiedSource?.getIntelligenceSongs(song, playlist)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun getSimilarSongs(
        seedId: String,
        onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
    ): MusicResult<List<TrackSummary>> {
        val providerId = AppModel.activeProviderId()
        val song = cp.player.core.music.CPMediaId.toCanonicalMediaId(seedId, providerId, "song")
        return cacheRead(
            MusicReadCaches.similarSongs,
            "similar:$song",
            shouldCache = { it.isNotEmpty() },
            onRefresh = onRefresh,
        ) {
            val providerId = AppModel.activeProviderId()
            val recCtx = cp.player.core.insights.RecommendationHookRegistry.shared.prepareContext(
                providerId = providerId,
                scene = "similar_songs",
                requestedLimit = 20,
                seedTrackId = song,
            )
            when (val res = unifiedSource?.getSimilarSongs(song)) {
                is BackendResult.Success -> BackendResult.Success(
                    cp.player.core.insights.RecommendationHookRegistry.shared.processResults(providerId, recCtx, res.data),
                )
                is BackendResult.Error -> res
                is BackendResult.Unsupported -> res
                null -> BackendResult.Unsupported("Unified music source is not configured")
            }
        }
    }

    suspend fun getPersonalFm(): MusicResult<List<TrackSummary>> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val providerId = AppModel.activeProviderId()
        val recCtx = cp.player.core.insights.RecommendationHookRegistry.shared.prepareContext(
            providerId = providerId,
            scene = "personal_fm",
            requestedLimit = 6,
            mode = "DEFAULT",
        )
        return when (val res = source.getPersonalFm()) {
            is BackendResult.Success -> BackendResult.Success(
                cp.player.core.insights.RecommendationHookRegistry.shared.processResults(providerId, recCtx, res.data),
            )
            else -> res
        }
    }

    suspend fun getPersonalFmMode(
        mode: String = "DEFAULT",
        subMode: String = "",
        limit: Int = 3,
    ): MusicResult<List<TrackSummary>> {
        val source = unifiedSource
            ?: return BackendResult.Unsupported("Unified music source is not configured")
        val providerId = AppModel.activeProviderId()
        val recCtx = cp.player.core.insights.RecommendationHookRegistry.shared.prepareContext(
            providerId = providerId,
            scene = "personal_fm",
            requestedLimit = limit,
            mode = mode,
            subMode = subMode,
        )
        val result = source.getPersonalFmMode(mode, subMode, limit)
        val resolved = if (result is BackendResult.Unsupported && mode == "DEFAULT" && subMode.isEmpty()) {
            when (val fallback = source.getPersonalFm()) {
                is BackendResult.Success -> BackendResult.Success(fallback.data.take(limit))
                is BackendResult.Error -> fallback
                is BackendResult.Unsupported -> fallback
            }
        } else {
            result
        }
        return when (resolved) {
            is BackendResult.Success -> BackendResult.Success(
                cp.player.core.insights.RecommendationHookRegistry.shared.processResults(providerId, recCtx, resolved.data),
            )
            else -> resolved
        }
    }

    suspend fun getPersonalFmBatch(
        targetSize: Int = 18,
        maxRequests: Int = 8,
        mode: String = "DEFAULT",
        subMode: String = "",
        excludedIds: Set<String> = emptySet(),
    ): MusicResult<List<TrackSummary>> {
        require(targetSize > 0)
        val seen = excludedIds.mapTo(mutableSetOf(), CPMediaId::toRawResourceId)
        val session = readCacheKey("personal-fm")
        val merged = mutableListOf<TrackSummary>()
        repeat(maxRequests.coerceAtLeast(1)) {
            val page = getPersonalFmMode(mode, subMode, limit = minOf(3, targetSize - merged.size))
            if (readCacheKey("personal-fm") != session) return BackendResult.Error("Personal FM session changed")
            when (page) {
                is BackendResult.Success -> {
                    val newItems = page.data.filter { seen.add(CPMediaId.toRawResourceId(it.id)) }
                    merged += newItems
                    if (merged.size >= targetSize) return BackendResult.Success(merged.take(targetSize))
                    if (page.data.isEmpty()) return BackendResult.Success(merged)
                }
                is BackendResult.Error -> return if (merged.isNotEmpty()) BackendResult.Success(merged) else page
                is BackendResult.Unsupported -> return if (merged.isNotEmpty()) BackendResult.Success(merged) else page
            }
        }
        return BackendResult.Success(merged)
    }

    suspend fun getRecommendedSongs(
        onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
    ): MusicResult<List<TrackSummary>> = cacheRead(
        MusicReadCaches.tracks, "home:daily", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        val source = unifiedSource ?: return@cacheRead BackendResult.Unsupported("Unified music source is not configured")
        val providerId = AppModel.activeProviderId()
        val recCtx = cp.player.core.insights.RecommendationHookRegistry.shared.prepareContext(
            providerId = providerId,
            scene = "home_daily",
            requestedLimit = 30,
        )
        when (val res = source.getRecommendedSongs()) {
            is BackendResult.Success -> BackendResult.Success(
                cp.player.core.insights.RecommendationHookRegistry.shared.processResults(providerId, recCtx, res.data),
            )
            else -> res
        }
    }

    suspend fun refreshDailyRecommendations(byStyle: Boolean): MusicResult<List<TrackSummary>> {
        val source = unifiedSource
            ?: return BackendResult.Unsupported("Unified music source is not configured")
        val providerId = AppModel.activeProviderId()
        val scene = if (byStyle) "home_daily_style" else "home_daily"
        val recCtx = cp.player.core.insights.RecommendationHookRegistry.shared.prepareContext(
            providerId = providerId,
            scene = scene,
            requestedLimit = 30,
        )
        val raw = if (byStyle) source.getDailyStyleRecommendations() else source.getRecommendedSongs()
        return when (raw) {
            is BackendResult.Success -> BackendResult.Success(
                cp.player.core.insights.RecommendationHookRegistry.shared.processResults(providerId, recCtx, raw.data),
            )
            else -> raw
        }
    }

    suspend fun getRecommendedPlaylists(
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = cacheRead(
        MusicReadCaches.playlists, "home:recommended-playlists", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        unifiedSource?.getRecommendedPlaylists() ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun getPersonalizedPlaylists(
        limit: Int,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = cacheRead(
        MusicReadCaches.playlists, "home:personalized-playlists:$limit", shouldCache = { it.isNotEmpty() },
        onRefresh = onRefresh,
    ) {
        unifiedSource?.getPersonalizedPlaylists(limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun getTopPlaylists(
        limit: Int,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = cacheRead(
        MusicReadCaches.playlists, "home:top-playlists:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        unifiedSource?.getTopPlaylists(limit = limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun getHighqualityPlaylists(
        category: String = "全部",
        limit: Int = 30,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = cacheRead(
        MusicReadCaches.playlists, "home:high-quality-playlists:$category:$limit", shouldCache = { it.isNotEmpty() },
        onRefresh = onRefresh,
    ) {
        unifiedSource?.getHighqualityPlaylists(category, limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun getPersonalizedNewSongs(limit: Int): MusicResult<List<TrackSummary>> {
        return unifiedSource?.getPersonalizedNewSongs(limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    // ======================== 首页发现区 ========================
    //
    // 首页需要的粒度：焦点图 / 榜单 / 新碟 / 区域新歌 / 热门歌手。
    // 全部经 UnifiedMusicSource，音源没声明能力时返回 Unsupported。

    /** 首页焦点图（已过滤掉应用内无法跳转的类型）。 */
    suspend fun getBanners(
        onRefresh: ((MusicResult<List<BannerItem>>) -> Unit)? = null,
    ): MusicResult<List<BannerItem>> = cacheRead(
        MusicReadCaches.banners, "home:banners", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        unifiedSource?.getBanners() ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /** 榜单列表（飙升榜 / 新歌榜 / 原创榜 …）。 */
    suspend fun getRankings(
        onRefresh: ((MusicResult<List<RankingSummary>>) -> Unit)? = null,
    ): MusicResult<List<RankingSummary>> = cacheRead(
        MusicReadCaches.rankings, "home:rankings", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        unifiedSource?.getRankings() ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /** 新碟上架。 */
    suspend fun getNewAlbums(
        limit: Int = 30,
        onRefresh: ((MusicResult<List<AlbumSummary>>) -> Unit)? = null,
    ): MusicResult<List<AlbumSummary>> = cacheRead(
        MusicReadCaches.albums, "home:new-albums:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        unifiedSource?.getNewAlbums(limit = limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /**
     * 用户收藏的专辑 —— 专辑墙的主数据源。
     *
     * 统一走 [cp.player.core.music.UnifiedMusicSource]；音源声明了
     * `accounts.albums` 能力才有数据，否则返回 Unsupported。
     */
    suspend fun getUserAlbums(
        limit: Int = 100,
        offset: Int = 0,
        onRefresh: ((MusicResult<List<AlbumSummary>>) -> Unit)? = null,
    ): MusicResult<List<AlbumSummary>> {
        val uid = AppModel.userProfileFlow.value?.resourceId
            ?: AppModel.activeProviderId().let { cp.player.app.auth.AccountStore.activeUid(it) }
            ?: return BackendResult.Error("未登录或登录已过期")
        return cacheRead(
            MusicReadCaches.albums,
            "account:albums:$uid:$limit:$offset",
            shouldCache = { it.isNotEmpty() },
            onRefresh = onRefresh,
        ) {
            unifiedSource?.getUserAlbums(uid, limit, offset)
                ?: BackendResult.Unsupported("Unified music source is not configured")
        }
    }

    /**
     * 新歌速递。
     * @param type 地区：0=全部, 7=华语, 96=欧美, 8=日本, 16=韩国
     */
    suspend fun getNewSongsByRegion(
        type: Int,
        limit: Int = 20,
        onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
    ): MusicResult<List<TrackSummary>> = cacheRead(
        MusicReadCaches.tracks, "home:new-songs:$type:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        unifiedSource?.getTopSongs(type, limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /** 热门歌手。 */
    suspend fun getHotArtists(
        limit: Int = 30,
        onRefresh: ((MusicResult<List<ArtistSummary>>) -> Unit)? = null,
    ): MusicResult<List<ArtistSummary>> = cacheRead(
        MusicReadCaches.artists, "home:hot-artists:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
    ) {
        unifiedSource?.getHotArtists(limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /** 精品歌单。 */
    suspend fun getHighQualityPlaylists(
        limit: Int = 30,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = getHighqualityPlaylists(
        category = "全部", limit = limit, onRefresh = onRefresh,
    )

    suspend fun getPlaylistDetail(id: Long): MusicResult<PlaylistDetail> = getPlaylistDetail(id.toString())

    // ======================== 专辑 / 歌手 / 用户主页 ========================
    //
    // 专辑 / 歌手 / 他人主页：按页面真正需要的粒度暴露模型，
    // 避免 UI 再退化成「按名字重新搜一次」。

    /** 专辑详情（含曲目）。 */
    suspend fun getAlbumDetail(id: Long): MusicResult<AlbumDetail> = getAlbumDetail(id.toString())

    /**
     * 收藏 / 取消收藏专辑（上游 `album/sub`，`t` = 1 收藏 / 2 取消收藏）。
     *
     * 没有返回值以外的「当前是否已收藏」查询接口 —— 判定只能靠
     * [getUserAlbums] 拉全集本地比对，见 `AlbumDetailModel`。
     *
     * ⚠️ 成功后**必须**让读取方知道收藏列表变了：专辑墙（`PosterWallScreen`）
     * 与详情页都拿 `album/sublist` 当收藏真值，不发信号的话用户收藏完回到墙上
     * 找不到刚收的专辑。
     */
    suspend fun subscribeAlbum(id: Long, subscribe: Boolean): Boolean = subscribeAlbum(id.toString(), subscribe)

    /** 歌手介绍/资料；返回 null 表示这个 id 不是歌手。取消（如快速离开页面）会正常上抛。 */
    suspend fun getArtistProfile(id: Long): ArtistProfile? = getArtistProfile(id.toString())

    /** 歌手热门歌曲（最多 50 首）。 */
    suspend fun getArtistTopSongs(id: Long): MusicResult<List<TrackSummary>> = getArtistTopSongs(id.toString())

    /** 歌手专辑。 */
    suspend fun getArtistAlbums(id: Long, limit: Int = 50): MusicResult<List<AlbumSummary>> =
        getArtistAlbums(id.toString(), limit)

    /**
     * 拉取「他人主页」的完整数据包。身份可叠加：同一个人可以既是用户、又是音乐人。
     *
     * 入口 id 只带一侧身份：消息页点对方头像带的是 userId，搜索/播放器点歌手带的是
     * artistId，而这两侧 id 并不相等。只用入口 id 双路探测时，从消息进「初音未来
     * 中国官方」这类官方音乐人号永远拿不到歌曲/专辑。因此这里在同 id 探测后补
     * 一层跨 id 解析（同 id 先校验确为同一人，再按名搜索对侧并做可信匹配），
     * 把缺失的另一侧真实 id 解析出来再拉内容。两路都无数据才算失败；跨 id 解析
     * 失败只降级为单身份展示，不影响已确认的一侧。
     */
    suspend fun getProfileBundle(
        uid: Long,
        onRefresh: ((MusicResult<ProfileBundle>) -> Unit)? = null,
        onPartial: ((MusicResult<ProfileBundle>) -> Unit)? = null,
    ): MusicResult<ProfileBundle> = getProfileBundle(uid.toString(), onRefresh, onPartial)

    suspend fun getProfileBundle(
        uid: String,
        onRefresh: ((MusicResult<ProfileBundle>) -> Unit)? = null,
        onPartial: ((MusicResult<ProfileBundle>) -> Unit)? = null,
    ): MusicResult<ProfileBundle> = resolveProfileBundle(uid, onRefresh, onPartial)

    /** 他人歌单列表（不含「我喜欢的音乐」这类只属于本人的条目）。 */
    suspend fun getUserPlaylistsOf(uid: Long): MusicResult<List<PlaylistSummary>> = getUserPlaylistsOf(uid.toString())

    /** 用户听歌排行；`type` 0=所有时间, 1=最近一周。 */
    suspend fun getUserRecords(uid: Long, type: Int = 0): MusicResult<List<TrackSummary>> {
        return unifiedSource?.getUserRecords(uid.toString(), type)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /** 拉取云端听歌统计与排行（`range`: week / month / year）。 */
    suspend fun getListeningStats(range: String = "month"): MusicResult<cp.player.sdk.ListeningStats> {
        return unifiedSource?.getListeningStats(cp.player.sdk.ListeningStatsRequest(range))
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /** 上报歌单播放量。 */
    suspend fun updatePlaylistPlaycount(playlistId: String): MusicResult<Boolean> {
        return when (val res = unifiedSource?.updatePlaylistPlaycount(cp.player.sdk.IdRequest(playlistId))) {
            is BackendResult.Success -> BackendResult.Success(res.data.success)
            is BackendResult.Error -> res
            is BackendResult.Unsupported -> res
            null -> BackendResult.Unsupported("Unified music source is not configured")
        }
    }

    /** 获取当前账号的「不感兴趣」歌曲列表（分页）。 */
    suspend fun getDislikeList(limit: Int = 200, offset: Int = 0): MusicResult<cp.player.sdk.TrackPage> {
        return unifiedSource?.getDislikeList(cp.player.sdk.PageRequest(limit, offset))
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /** 关注 / 粉丝列表。 */
    suspend fun getFollows(uid: Long, limit: Int = 50): MusicResult<List<ArtistSummary>> {
        return unifiedSource?.getUserFollows(uid.toString(), limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun getFolloweds(uid: Long, limit: Int = 50): MusicResult<List<ArtistSummary>> {
        return unifiedSource?.getUserFolloweds(uid.toString(), limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun getPlaylistTracks(
        id: Long,
        limit: Int = FIRST_PLAYLIST_PAGE_SIZE,
        offset: Int = 0,
    ): MusicResult<PlaylistTracksPage> = getPlaylistTracks(id.toString(), limit, offset)

    suspend fun getCurrentUserPlaylists(
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> {
        val cachedUid = AppModel.userProfileFlow.value?.resourceId
            ?: AppModel.activeProviderId().let { cp.player.app.auth.AccountStore.activeUid(it) }
        val uid = cachedUid
            ?: return BackendResult.Error("未登录或登录已过期")
        return cacheRead(
            MusicReadCaches.playlists,
            "account:playlists:$uid",
            shouldCache = { it.isNotEmpty() },
            onRefresh = onRefresh,
        ) { getUserPlaylistsOf(uid) }
    }

    /**
     * 云盘分页（歌单详情 UI 的数据源）。
     *
     * [refresh] 为 true 时先清掉当前云盘全部分页缓存，避免下拉刷新 / 重试在 30s fresh
     * 窗口内又拿回同一份旧数据。正常翻页不传，交给 SWR 命中。
     */
    suspend fun getCloudDriveTracks(
        limit: Int = 200,
        offset: Int = 0,
        refresh: Boolean = false,
    ): MusicResult<PlaylistTracksPage> {
        val source = unifiedSource
            ?: return BackendResult.Unsupported("Unified music source is not configured")
        val context = playlistCacheContext(AppModel.activeProviderId())
        if (refresh) invalidateCloudDriveTracks()
        val key = PlaylistCacheKey(
            kind = "cloud",
            providerId = context.providerId,
            accountId = context.accountId,
            sessionId = context.sessionId,
            playlistId = cp.player.core.music.PlaylistSummary.CLOUD_DRIVE_RESOURCE_ID,
            limit = limit,
            offset = offset,
        ).encode()
        return cloudTracksCache.get(key, playlistCacheScope) {
            when (val result = source.getUserCloud(limit, offset)) {
                is BackendResult.Success -> BackendResult.Success(
                    PlaylistTracksPage(
                        tracks = result.data,
                        // `user/cloud` 不返回 hasMore；满页即认为可能还有下一页，
                        // 最终以空页 / 去重后为空结束（与歌单详情同一套约定）。
                        hasMore = result.data.size >= limit,
                        paginationSpecified = false,
                    )
                )
                is BackendResult.Error -> result
                is BackendResult.Unsupported -> result
            }
        }
    }

    suspend fun getUserCloud(limit: Int = 200, offset: Int = 0): MusicResult<List<TrackSummary>> =
        when (val result = getCloudDriveTracks(limit, offset)) {
            is BackendResult.Success -> BackendResult.Success(result.data.tracks)
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }

    /** 删除后让所有云盘分页缓存失效；下一次进入会重新拉第一页。 */
    private suspend fun invalidateCloudDriveTracks() {
        val prefix = PlaylistCacheKey.playlistPrefix(
            cp.player.core.music.PlaylistSummary.CLOUD_DRIVE_RESOURCE_ID
        )
        cloudTracksCache.invalidateMatching { it.startsWith(prefix) }
    }

    suspend fun getLikeList(): MusicResult<Set<String>> {
        val cachedUid = AppModel.userProfileFlow.value?.resourceId
            ?: AppModel.activeProviderId().let { cp.player.app.auth.AccountStore.activeUid(it) }
        val uid = cachedUid
            ?: return BackendResult.Error("未登录或登录已过期")
        return unifiedSource?.getLikeList(uid)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun deletePlaylist(id: Long): Boolean {
        return deletePlaylist(id.toString())
    }

    suspend fun unsubscribePlaylist(id: Long): Boolean {
        return unsubscribePlaylist(id.toString())
    }

    /** 收藏 / 取消收藏歌单。 */
    suspend fun subscribePlaylist(id: Long, subscribe: Boolean): Boolean {
        return subscribePlaylist(id.toString(), subscribe)
    }

    suspend fun addTracksToPlaylist(playlistId: Long, ids: List<String>): Boolean {
        return addTracksToPlaylist(playlistId.toString(), ids)
    }

    /**
     * 重命名自己创建的歌单。
     *
     * ⚠️ 走 `playlist/name/update`（只改名），不要用 `playlist/update` ——
     * 后者要求同时带上 `desc` / `tags`，漏传会把歌单简介与标签清空。
     */
    suspend fun renamePlaylist(playlistId: Long, name: String): Boolean {
        return renamePlaylist(playlistId.toString(), name)
    }

    suspend fun removeTracksFromPlaylist(playlistId: Long, ids: List<String>): Boolean {
        return removeTracksFromPlaylist(playlistId.toString(), ids)
    }

    suspend fun likeSong(songId: String, like: Boolean): Boolean {
        val providerId = AppModel.activeProviderId()
        val mediaId = cp.player.core.music.CPMediaId.toCanonicalMediaId(songId, providerId, "song")
        val ok = (unifiedSource?.likeSong(mediaId, like) as? BackendResult.Success)?.data == true
        if (ok) {
            cp.player.core.insights.TasteHookHub.shared.emit(
                providerId = providerId,
                event = cp.player.sdk.ListeningTasteEvent(
                    kind = if (like) cp.player.sdk.TasteEventKind.FAVORITED else cp.player.sdk.TasteEventKind.UNFAVORITED,
                    timestampMs = cp.player.core.util.currentTimeMillis(),
                    trackId = CPMediaId.toRawResourceId(mediaId),
                    tasteScore = if (like) 0.9f else -0.6f,
                ),
                rawMediaId = mediaId,
            )
        }
        return ok
    }

    /** 标记「不感兴趣」（推荐流去重）。 */
    suspend fun dislikeSong(songId: String): Boolean =
        dislikeRecommendation(songId, scene = "general") is BackendResult.Success

    /**
     * 按场景标记「不感兴趣」：
     * - `daily`（日推）与 `personal_fm`（私人 FM）且为在线曲目时，调用云端负反馈 API 并返回可选替代推荐曲目；
     * - 其余普通在线曲目及本地曲目仅在本地 `TasteHookHub` 记录屏蔽/降权，不再误调云端 FM 垃圾桶。
     */
    suspend fun dislikeRecommendation(
        songId: String,
        scene: String = "general",
        playedSeconds: Int? = null,
        artist: String? = null,
    ): MusicResult<List<TrackSummary>> {
        val providerId = AppModel.activeProviderId()
        val mediaId = cp.player.core.music.CPMediaId.toCanonicalMediaId(songId, providerId, "song")
        val parsed = runCatching { CPMediaId.parse(mediaId) }.getOrNull()
        val resolvedProvider = parsed?.providerId ?: providerId
        val normalizedScene = scene.trim().lowercase().ifBlank { "general" }
        val isCloudFeedbackScene = normalizedScene == "daily" || normalizedScene == "personal_fm"
        val isLocalTrack = resolvedProvider == "local"

        val result: MusicResult<List<TrackSummary>> = if (isCloudFeedbackScene && !isLocalTrack) {
            unifiedSource?.dislikeRecommendation(
                mediaId = mediaId,
                scene = normalizedScene,
                playedSeconds = playedSeconds?.coerceAtLeast(0),
            ) ?: return BackendResult.Unsupported("Unified music source is not configured")
        } else {
            BackendResult.Success(emptyList())
        }

        if (result is BackendResult.Success) {
            cp.player.core.insights.TasteHookHub.shared.emit(
                providerId = resolvedProvider,
                event = cp.player.sdk.ListeningTasteEvent(
                    kind = cp.player.sdk.TasteEventKind.DISLIKED,
                    timestampMs = cp.player.core.util.currentTimeMillis(),
                    trackId = CPMediaId.toRawResourceId(mediaId),
                    artist = artist?.takeIf { it.isNotBlank() },
                    sourceType = normalizedScene,
                    recommendationSource = normalizedScene,
                    tasteScore = -1f,
                ),
                rawMediaId = mediaId,
            )
        }
        return result
    }

    /**
     * 新建歌单，返回新歌单 id。
     *
     * ⚠️ 这是**写操作**，不在缓存名单内——每次都直连网络，不存在「建完马上查不到」的缓存窗口。
     */
    suspend fun createPlaylist(name: String): MusicResult<Long> {
        return when (val result = createPlaylistResource(name)) {
            is BackendResult.Success -> result.data.toLongOrNull()?.let { BackendResult.Success(it) }
                ?: BackendResult.Error("Provider returned an invalid playlist ID")
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }
    }

    /** 歌曲详情信息（信息弹窗用）；[fallback] 提供列表里已知的回退字段。 */
    suspend fun getSongDetailInfo(songId: String, fallback: SongDetailInfo? = null): MusicResult<SongDetailInfo> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        return when (val result = source.getTrackDetail(songId)) {
            is BackendResult.Success -> {
                val track = result.data
                val known = fallback?.takeIf { it.songId == songId || it.songId == track.id }
                // 标签是增强信息：上游不支持或暂时失败时降级为空列表，不影响详情本体。
                val tags = (getTrackTags(track.id) as? BackendResult.Success)?.data.orEmpty()
                BackendResult.Success(SongDetailInfo(
                    songId = track.id, name = track.name, artist = track.artist,
                    album = track.album ?: known?.album.orEmpty(), durationMs = track.durationMs,
                    publishTimeMs = known?.publishTimeMs, commentCount = known?.commentCount,
                    mvId = track.mvId ?: known?.mvId, maxBitrate = known?.maxBitrate, fee = known?.fee,
                    tags = tags,
                ))
            }
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }
    }

    // ======================== 曲风标签 / 曲目标签 ========================
    //
    // 三个读接口统一走 SWR 缓存（key 含 provider / 账号 / 会话身份）：
    // - 风格目录变化极慢，fresh 10 分钟、stale 24 小时，用户下拉可 forceRefresh；
    // - 风格曲目按 (tagId, limit, cursor) 分页缓存；
    // - 曲目标签空列表同样缓存（「没有标签」也是结论），避免反复打开弹窗打上游。

    suspend fun getStyleTags(forceRefresh: Boolean = false): MusicResult<List<StyleTag>> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        if (forceRefresh) MusicReadCaches.styleTags.invalidate(readCacheKey("style:tags"))
        return cacheRead(
            MusicReadCaches.styleTags,
            "style:tags",
            shouldCache = { it.isNotEmpty() },
        ) { source.getStyleTags() }
    }

    suspend fun getStyleTracks(
        tagId: String,
        limit: Int = 30,
        cursor: String? = null,
    ): MusicResult<StyleTracksPage> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val normalizedTagId = tagId.trim()
        if (normalizedTagId.isEmpty()) return BackendResult.Error("Style tag ID is required")
        val safeLimit = limit.coerceIn(1, 100)
        val normalizedCursor = cursor?.trim()?.takeIf(String::isNotEmpty)
        return cacheRead(
            MusicReadCaches.styleTracks,
            "style:tracks:$normalizedTagId:$safeLimit:${normalizedCursor ?: "first"}",
            shouldCache = { it.tracks.isNotEmpty() || it.hasMore },
        ) { source.getStyleTracks(normalizedTagId, safeLimit, normalizedCursor) }
    }

    /** 按媒体 ID（可为裸 ID 或 canonical CPMediaId）读取曲目标签。 */
    suspend fun getTrackTags(songId: String): MusicResult<List<TrackTag>> {
        val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
        val trimmed = songId.trim()
        if (trimmed.isEmpty()) return BackendResult.Error("Song ID is required")
        val mediaId = CPMediaId.toCanonicalMediaId(trimmed, currentProviderId(), "song")
        if (mediaId.startsWith("local://")) {
            return BackendResult.Unsupported("Local tracks have no provider tags")
        }
        return cacheRead(
            MusicReadCaches.trackTags,
            "track:tags:$mediaId",
            shouldCache = { true },
        ) { source.getTrackTags(mediaId) }
    }

    /**
     * 评论列表（顶层评论，分页）。
     *
     * ⚠️ 端点固定是 `comment/new` —— 老端点（`comment/music` 等）的请求体里没有 `sortType`，
     * 用它就永远切不了排序。列表走**读透缓存**（键里含 `type` / `offset` / `sortType`），
     * 所以同一排序下短时间内重复进入不会重新打网络；点赞 / 发表评论会失效这份缓存。
     *
     * ⚠️ **分页按页大小前进**：`offset` 每次 +`limit`（不要按「本页实际回来几条」加），
     * 端点那边是 `pageNo = offset / limit + 1`，算错就会把同一页反复拉回来。
     *
     * @param sortType 1=推荐 / 2=热度 / 3=最新。返回体的 [CommentPage.sortType] 是服务端
     *   **实际**使用的排序，翻页时必须回传它（未登录时「推荐」会被服务端按「热度」服务，
     *   再用「推荐」请求下一页会 400）。
     */
    suspend fun getComments(
        rawId: String,
        type: String,
        limit: Int = 20,
        offset: Int = 0,
        sortType: Int = 1,
        cursor: String? = null,
    ): MusicResult<CommentPage> {
        return unifiedSource?.getCommentsPage(canonicalCommentId(rawId, type), type, limit, offset, sortType, cursor)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /**
     * 楼层（某条顶层评论下的回复），分页。
     *
     * @param time 翻页游标；首页传 0。返回体的 [CommentFloorPage.nextTime] 原样带回请求下一页。
     */
    suspend fun getFloorComments(
        rawId: String,
        parentCommentId: Long,
        type: String,
        limit: Int = 20,
        time: Long = 0L,
    ): MusicResult<CommentFloorPage> {
        return unifiedSource?.getFloorComments(
            canonicalCommentId(rawId, type), parentCommentId, type, limit, time,
        ) ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    /**
     * 发表评论 / 回复。
     *
     * @param replyToCommentId 被回复的评论 id；null = 发表新的顶层评论
     * @param parentCommentId 本次回复所属的楼层（顶层评论传 0）；用于把返回体归位到正确楼层
     */
    suspend fun postComment(
        rawId: String,
        type: String,
        content: String,
        replyToCommentId: Long? = null,
        parentCommentId: Long = 0L,
    ): MusicResult<Comment?> {
        val res = unifiedSource?.postComment(
            canonicalCommentId(rawId, type), type, content, replyToCommentId, parentCommentId,
        ) ?: BackendResult.Unsupported("Unified music source is not configured")
        if (res is BackendResult.Success) {
            val canonical = canonicalCommentId(rawId, type)
            cp.player.core.insights.TasteHookHub.shared.emit(
                providerId = AppModel.activeProviderId(),
                event = cp.player.sdk.ListeningTasteEvent(
                    kind = cp.player.sdk.TasteEventKind.COMMENT_POSTED,
                    timestampMs = cp.player.core.util.currentTimeMillis(),
                    trackId = if (type == "music" || type == "song") CPMediaId.toRawResourceId(canonical) else null,
                    tasteScore = 0.6f,
                ),
                rawMediaId = if (type == "music" || type == "song") canonical else null,
            )
        }
        return res
    }

    /** 点赞 / 取消点赞评论。 */
    suspend fun likeComment(rawId: String, commentId: Long, type: String, like: Boolean): Boolean {
        val canonical = canonicalCommentId(rawId, type)
        val ok = (unifiedSource?.likeComment(
            canonical, commentId, type, like,
        ) as? BackendResult.Success)?.data == true
        if (ok && like) {
            cp.player.core.insights.TasteHookHub.shared.emit(
                providerId = AppModel.activeProviderId(),
                event = cp.player.sdk.ListeningTasteEvent(
                    kind = cp.player.sdk.TasteEventKind.COMMENT_LIKED,
                    timestampMs = cp.player.core.util.currentTimeMillis(),
                    trackId = if (type == "music" || type == "song") CPMediaId.toRawResourceId(canonical) else null,
                    tasteScore = 0.35f,
                ),
                rawMediaId = if (type == "music" || type == "song") canonical else null,
            )
        }
        return ok
    }

    private fun canonicalCommentId(rawId: String, type: String): String {
        val resourceType = when (type) {
            "music" -> "song"
            else -> type
        }
        return cp.player.core.music.CPMediaId.toCanonicalMediaId(
            rawId, AppModel.activeProviderId(), resourceType,
        )
    }

    /** 从云盘删除歌曲（上游 `user/cloud/del`）。成功后清空云盘分页缓存。 */
    suspend fun deleteUserCloud(songId: String): Boolean = deleteUserCloudBatch(listOf(songId))

    /** 批量删除云盘歌曲；按 100 首分块，避免一次请求超过上游批量上限。 */
    suspend fun deleteUserCloudBatch(songIds: List<String>): Boolean {
        val ids = songIds.map(String::trim).filter(String::isNotEmpty).distinct()
        if (ids.isEmpty()) return false
        val source = unifiedSource ?: return false
        val providerId = AppModel.activeProviderId()
        val ok = runCatching {
            ids.chunked(100).all { chunk ->
                val mediaIds = chunk.map {
                    cp.player.core.music.CPMediaId.toCanonicalMediaId(it, providerId, "song")
                }
                (source.deleteUserCloudBatch(mediaIds) as? BackendResult.Success)?.data == true
            }
        }.getOrDefault(false)
        if (ok) invalidateCloudDriveTracks()
        return ok
    }
}
