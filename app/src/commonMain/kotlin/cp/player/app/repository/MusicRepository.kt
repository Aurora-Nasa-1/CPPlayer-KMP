package cp.player.app.repository

import cp.player.app.AppModel
import cp.player.app.auth.AccountStore
import cp.player.core.BackendResult
import cp.player.core.insights.TasteHookHub
import cp.player.core.music.AlbumDetail
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistAlbumsPage
import cp.player.core.music.ArtistProfile
import cp.player.core.music.ArtistSummary
import cp.player.core.music.ArtistTracksPage
import cp.player.core.music.BannerItem
import cp.player.core.music.CPMediaId
import cp.player.core.music.Comment
import cp.player.core.music.CommentFloorPage
import cp.player.core.music.CommentPage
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
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.currentTimeMillis
import cp.player.sdk.DiagnoseRequest
import cp.player.sdk.FailureCategory
import cp.player.sdk.IdRequest
import cp.player.sdk.ListeningStats
import cp.player.sdk.ListeningStatsRequest
import cp.player.sdk.ListeningTasteEvent
import cp.player.sdk.PageRequest
import cp.player.sdk.ProviderDiagnostics
import cp.player.sdk.TasteEventKind
import cp.player.sdk.TrackPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/** Application-facing music facade. UI models do not depend on raw Provider/API wiring. */
class MusicRepository(
    internal val unifiedSource: UnifiedMusicSource? = null,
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
    suspend fun providerDiagnostics(probeUpstream: Boolean): BackendResult<ProviderDiagnostics> =
        unifiedSource?.diagnose(DiagnoseRequest(probeUpstream))
            ?: BackendResult.Error(
                "No active SDK provider",
                category = FailureCategory.RUNTIME,
            )

    internal fun currentProviderId(): String = sessionContext?.activeProviderId() ?: AppModel.activeProviderId()
    private fun currentUid(providerId: String): String? = sessionContext?.activeUid(providerId)
        ?: runCatching { AccountStore.activeUid(providerId) }.getOrNull()
        ?: sessionContext?.currentUserId()
        ?: AppModel.userProfileFlow.value?.resourceId
    private fun currentSourceGen(): Int = sessionContext?.sourceGeneration() ?: runCatching { AppModel.sourceGeneration.value }.getOrDefault(0)
    private fun currentAccountGen(): Int = sessionContext?.accountGeneration() ?: runCatching { AppModel.accountGeneration.value }.getOrDefault(0)
    private fun currentCookieRev(providerId: String): Long = sessionContext?.cookieRevision(providerId) ?: runCatching { AppModel.cookieStorage.revision(providerId, "default") }.getOrDefault(0L)

    internal data class PlaylistCacheContext(
        val providerId: String,
        val accountId: String,
        val sessionId: String,
    )

    // Repository 是应用级单例；缓存换新不依赖某个页面的生命周期。
    internal val playlistCacheScope = CoroutineScope(SupervisorJob() + PlatformDispatchers.IO)
    internal val playlistDetailCache = SwrCache<PlaylistDetail>(
        PLAYLIST_CACHE_FRESH_TTL_MS,
        PLAYLIST_CACHE_STALE_TTL_MS,
        maxEntries = 32,
    )
    internal val playlistTracksCache = SwrCache<PlaylistTracksPage>(
        PLAYLIST_CACHE_FRESH_TTL_MS,
        PLAYLIST_CACHE_STALE_TTL_MS,
        maxEntries = 32,
    )
    internal val albumDetailCache = SwrCache<AlbumDetail>(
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
    internal val cloudTracksCache = SwrCache<PlaylistTracksPage>(
        PLAYLIST_CACHE_FRESH_TTL_MS,
        PLAYLIST_CACHE_STALE_TTL_MS,
        maxEntries = 8,
    )

    internal fun playlistCacheContext(providerId: String): PlaylistCacheContext {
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

    internal fun playlistDetailKey(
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

    internal fun playlistTracksKey(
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
        val canonicalId = CPMediaId.toCanonicalMediaId(id, providerId, "playlist")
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
        val canonicalId = CPMediaId.toCanonicalMediaId(id, providerId, "playlist")
        return playlistTracksCache.peek(playlistTracksKey(providerId, canonicalId, limit, offset, sortKey))
    }

    internal fun peekAlbumDetail(id: String): SwrCache.CachePeek<AlbumDetail>? {
        if (unifiedSource == null) return null
        val providerId = currentProviderId()
        val canonicalId = CPMediaId.toCanonicalMediaId(id, providerId, "album")
        return albumDetailCache.peek(readCacheKey("album:$canonicalId"))
    }

    internal fun peekCurrentUserPlaylists(): SwrCache.CachePeek<List<PlaylistSummary>>? {
        val providerId = currentProviderId()
        val uid = AppModel.userProfileFlow.value?.resourceId
            ?: runCatching { AccountStore.activeUid(providerId) }.getOrNull()
            ?: return null
        return MusicReadCaches.playlists.peek(readCacheKey("account:playlists:$uid"))
    }

    internal fun peekCurrentUserAlbums(
        limit: Int = 100,
        offset: Int = 0,
    ): SwrCache.CachePeek<List<AlbumSummary>>? {
        val providerId = currentProviderId()
        val uid = AppModel.userProfileFlow.value?.resourceId
            ?: runCatching { AccountStore.activeUid(providerId) }.getOrNull()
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

    // ======================== 搜索 ========================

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
            TasteHookHub.shared.emit(
                providerId = AppModel.activeProviderId(),
                event = ListeningTasteEvent(
                    kind = TasteEventKind.SEARCH_PERFORMED,
                    timestampMs = currentTimeMillis(),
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
        unifiedSource?.searchPage(keyword, type, limit, offset)
            ?: BackendResult.Unsupported("Unified music source is not configured")

    // ======================== 歌单与云盘（见 MusicPlaylistRepository.kt） ========================

    suspend fun getPlaylistDetail(id: String): MusicResult<PlaylistDetail> =
        getPlaylistDetail(id, "DEFAULT")

    internal suspend fun getPlaylistDetail(
        id: String,
        sortKey: String,
        onRefresh: ((MusicResult<PlaylistDetail>) -> Unit)? = null,
    ): MusicResult<PlaylistDetail> = fetchPlaylistDetail(id, sortKey, onRefresh)

    suspend fun getPlaylistDetail(id: Long): MusicResult<PlaylistDetail> = getPlaylistDetail(id.toString())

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
    ): MusicResult<PlaylistTracksPage> = fetchPlaylistTracks(id, limit, offset, sortKey, onRefresh)

    suspend fun getPlaylistTracks(
        id: Long,
        limit: Int = FIRST_PLAYLIST_PAGE_SIZE,
        offset: Int = 0,
    ): MusicResult<PlaylistTracksPage> = getPlaylistTracks(id.toString(), limit, offset)

    suspend fun getUserPlaylistsOf(uid: String): MusicResult<List<PlaylistSummary>> =
        fetchUserPlaylistsOf(uid)

    /** 他人歌单列表（不含「我喜欢的音乐」这类只属于本人的条目）。 */
    suspend fun getUserPlaylistsOf(uid: Long): MusicResult<List<PlaylistSummary>> = getUserPlaylistsOf(uid.toString())

    suspend fun getCurrentUserPlaylists(
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = fetchCurrentUserPlaylists(onRefresh)

    suspend fun deletePlaylist(id: String): Boolean = performDeletePlaylist(id)
    suspend fun deletePlaylist(id: Long): Boolean = deletePlaylist(id.toString())
    suspend fun unsubscribePlaylist(id: String): Boolean = subscribePlaylist(id, false)
    suspend fun unsubscribePlaylist(id: Long): Boolean = unsubscribePlaylist(id.toString())

    /** 收藏 / 取消收藏歌单。 */
    suspend fun subscribePlaylist(id: String, subscribe: Boolean): Boolean =
        performSubscribePlaylist(id, subscribe)
    suspend fun subscribePlaylist(id: Long, subscribe: Boolean): Boolean =
        subscribePlaylist(id.toString(), subscribe)

    suspend fun addTracksToPlaylist(playlistId: String, ids: List<String>): Boolean =
        performAddTracksToPlaylist(playlistId, ids)
    suspend fun addTracksToPlaylist(playlistId: Long, ids: List<String>): Boolean =
        addTracksToPlaylist(playlistId.toString(), ids)

    suspend fun removeTracksFromPlaylist(playlistId: String, ids: List<String>): Boolean =
        performRemoveTracksFromPlaylist(playlistId, ids)
    suspend fun removeTracksFromPlaylist(playlistId: Long, ids: List<String>): Boolean =
        removeTracksFromPlaylist(playlistId.toString(), ids)

    /**
     * 重命名自己创建的歌单。
     *
     * ⚠️ 走 `playlist/name/update`（只改名），不要用 `playlist/update` ——
     * 后者要求同时带上 `desc` / `tags`，漏传会把歌单简介与标签清空。
     */
    suspend fun renamePlaylist(playlistId: String, name: String): Boolean =
        performRenamePlaylist(playlistId, name)
    suspend fun renamePlaylist(playlistId: Long, name: String): Boolean =
        renamePlaylist(playlistId.toString(), name)

    suspend fun createPlaylistResource(name: String): MusicResult<String> =
        performCreatePlaylistResource(name)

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

    /** 上报歌单播放量。 */
    suspend fun updatePlaylistPlaycount(playlistId: String): MusicResult<Boolean> {
        return when (val res = unifiedSource?.updatePlaylistPlaycount(IdRequest(playlistId))) {
            is BackendResult.Success -> BackendResult.Success(res.data.success)
            is BackendResult.Error -> res
            is BackendResult.Unsupported -> res
            null -> BackendResult.Unsupported("Unified music source is not configured")
        }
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
    ): MusicResult<PlaylistTracksPage> = fetchCloudDriveTracks(limit, offset, refresh)

    suspend fun getUserCloud(limit: Int = 200, offset: Int = 0): MusicResult<List<TrackSummary>> =
        when (val result = getCloudDriveTracks(limit, offset)) {
            is BackendResult.Success -> BackendResult.Success(result.data.tracks)
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }

    /** 从云盘删除歌曲（上游 `user/cloud/del`）。成功后清空云盘分页缓存。 */
    suspend fun deleteUserCloud(songId: String): Boolean = deleteUserCloudBatch(listOf(songId))

    /** 批量删除云盘歌曲；按 100 首分块，避免一次请求超过上游批量上限。 */
    suspend fun deleteUserCloudBatch(songIds: List<String>): Boolean = performDeleteUserCloudBatch(songIds)

    // ======================== 发现区 / 推荐 / 私人 FM（见 MusicDiscoveryRepository.kt） ========================

    /**
     * 心动模式/智能播放列表。
     *
     * ⚠️ `playlistId` 是**必填**：上游 `playmode/intelligence/list` 要求 `pid` 指向一个
     * 真实歌单（约定用「我喜欢的音乐」收藏夹），传 `0` 会直接报错或返回空 ——
     * 与旧项目 `PlaybackRepository.getHeartbeatSongs(songId, playlistId)` 的行为一致。
     */
    suspend fun getIntelligenceSongs(songId: String, playlistId: Long): MusicResult<List<TrackSummary>> =
        fetchIntelligenceSongs(songId, playlistId)

    suspend fun getSimilarSongs(
        seedId: String,
        onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
    ): MusicResult<List<TrackSummary>> = fetchSimilarSongs(seedId, onRefresh)

    suspend fun getPersonalFm(): MusicResult<List<TrackSummary>> = fetchPersonalFm()

    suspend fun getPersonalFmMode(
        mode: String = "DEFAULT",
        subMode: String = "",
        limit: Int = 3,
    ): MusicResult<List<TrackSummary>> = fetchPersonalFmMode(mode, subMode, limit)

    suspend fun getPersonalFmBatch(
        targetSize: Int = 18,
        maxRequests: Int = 8,
        mode: String = "DEFAULT",
        subMode: String = "",
        excludedIds: Set<String> = emptySet(),
    ): MusicResult<List<TrackSummary>> = fetchPersonalFmBatch(targetSize, maxRequests, mode, subMode, excludedIds)

    suspend fun getRecommendedSongs(
        onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
    ): MusicResult<List<TrackSummary>> = fetchRecommendedSongs(onRefresh)

    suspend fun refreshDailyRecommendations(byStyle: Boolean): MusicResult<List<TrackSummary>> =
        performRefreshDailyRecommendations(byStyle)

    suspend fun getRecommendedPlaylists(
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = fetchRecommendedPlaylists(onRefresh)

    suspend fun getPersonalizedPlaylists(
        limit: Int,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = fetchPersonalizedPlaylists(limit, onRefresh)

    suspend fun getTopPlaylists(
        limit: Int,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = fetchTopPlaylists(limit, onRefresh)

    suspend fun getHighqualityPlaylists(
        category: String = "全部",
        limit: Int = 30,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = fetchHighqualityPlaylists(category, limit, onRefresh)

    /** 精品歌单。 */
    suspend fun getHighQualityPlaylists(
        limit: Int = 30,
        onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
    ): MusicResult<List<PlaylistSummary>> = getHighqualityPlaylists(
        category = "全部", limit = limit, onRefresh = onRefresh,
    )

    suspend fun getPersonalizedNewSongs(limit: Int): MusicResult<List<TrackSummary>> =
        unifiedSource?.getPersonalizedNewSongs(limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")

    /** 首页焦点图（已过滤掉应用内无法跳转的类型）。 */
    suspend fun getBanners(
        onRefresh: ((MusicResult<List<BannerItem>>) -> Unit)? = null,
    ): MusicResult<List<BannerItem>> = fetchBanners(onRefresh)

    /** 榜单列表（飙升榜 / 新歌榜 / 原创榜 …）。 */
    suspend fun getRankings(
        onRefresh: ((MusicResult<List<RankingSummary>>) -> Unit)? = null,
    ): MusicResult<List<RankingSummary>> = fetchRankings(onRefresh)

    /** 新碟上架。 */
    suspend fun getNewAlbums(
        limit: Int = 30,
        onRefresh: ((MusicResult<List<AlbumSummary>>) -> Unit)? = null,
    ): MusicResult<List<AlbumSummary>> = fetchNewAlbums(limit, onRefresh)

    /**
     * 新歌速递。
     * @param type 地区：0=全部, 7=华语, 96=欧美, 8=日本, 16=韩国
     */
    suspend fun getNewSongsByRegion(
        type: Int,
        limit: Int = 20,
        onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
    ): MusicResult<List<TrackSummary>> = fetchNewSongsByRegion(type, limit, onRefresh)

    /** 热门歌手。 */
    suspend fun getHotArtists(
        limit: Int = 30,
        onRefresh: ((MusicResult<List<ArtistSummary>>) -> Unit)? = null,
    ): MusicResult<List<ArtistSummary>> = fetchHotArtists(limit, onRefresh)

    // ======================== 专辑 / 歌手 / 主页 / 标签 / 评论（见 MusicCatalogRepository.kt） ========================

    /** 专辑详情（含曲目）。 */
    suspend fun getAlbumDetail(
        id: String,
        onRefresh: ((MusicResult<AlbumDetail>) -> Unit)? = null,
    ): MusicResult<AlbumDetail> = fetchAlbumDetail(id, onRefresh)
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
    suspend fun subscribeAlbum(id: String, subscribe: Boolean): Boolean = performSubscribeAlbum(id, subscribe)
    suspend fun subscribeAlbum(id: Long, subscribe: Boolean): Boolean = subscribeAlbum(id.toString(), subscribe)

    /**
     * 用户收藏的专辑 —— 专辑墙的主数据源。
     *
     * 统一走 [UnifiedMusicSource]；音源声明了
     * `accounts.albums` 能力才有数据，否则返回 Unsupported。
     */
    suspend fun getUserAlbums(
        limit: Int = 100,
        offset: Int = 0,
        onRefresh: ((MusicResult<List<AlbumSummary>>) -> Unit)? = null,
    ): MusicResult<List<AlbumSummary>> = fetchUserAlbums(limit, offset, onRefresh)

    /** 歌手介绍/资料；返回 null 表示这个 id 不是歌手。取消（如快速离开页面）会正常上抛。 */
    suspend fun getArtistProfile(id: String): ArtistProfile? = fetchArtistProfile(id)
    suspend fun getArtistProfile(id: Long): ArtistProfile? = getArtistProfile(id.toString())

    /** 歌手热门歌曲（最多 50 首）。 */
    suspend fun getArtistTopSongs(id: String): MusicResult<List<TrackSummary>> =
        when (val result = getArtistTracksPage(id, limit = ARTIST_PAGE_SIZE, offset = 0)) {
            is BackendResult.Success -> BackendResult.Success(result.data.tracks)
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }
    suspend fun getArtistTopSongs(id: Long): MusicResult<List<TrackSummary>> = getArtistTopSongs(id.toString())

    /** 分页获取歌手曲目（首屏热门 50 首 + 后续全部歌曲）。 */
    suspend fun getArtistTracksPage(
        id: String,
        limit: Int = ARTIST_PAGE_SIZE,
        offset: Int = 0,
    ): MusicResult<ArtistTracksPage> = fetchArtistTracksPage(id, limit, offset)

    /** 歌手专辑。 */
    suspend fun getArtistAlbums(id: String, limit: Int = ARTIST_PAGE_SIZE): MusicResult<List<AlbumSummary>> =
        when (val result = getArtistAlbumsPage(id, limit = limit, offset = 0)) {
            is BackendResult.Success -> BackendResult.Success(result.data.albums)
            is BackendResult.Error -> result
            is BackendResult.Unsupported -> result
        }
    suspend fun getArtistAlbums(id: Long, limit: Int = 50): MusicResult<List<AlbumSummary>> =
        getArtistAlbums(id.toString(), limit)

    /** 分页获取歌手专辑（支持超过 50 张专辑的歌手继续翻页）。 */
    suspend fun getArtistAlbumsPage(
        id: String,
        limit: Int = ARTIST_PAGE_SIZE,
        offset: Int = 0,
    ): MusicResult<ArtistAlbumsPage> = fetchArtistAlbumsPage(id, limit, offset)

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

    /** 用户听歌排行；`type` 0=所有时间, 1=最近一周。 */
    suspend fun getUserRecords(uid: Long, type: Int = 0): MusicResult<List<TrackSummary>> =
        unifiedSource?.getUserRecords(uid.toString(), type)
            ?: BackendResult.Unsupported("Unified music source is not configured")

    /** 拉取云端听歌统计与排行（`range`: week / month / year）。 */
    suspend fun getListeningStats(range: String = "month"): MusicResult<ListeningStats> =
        unifiedSource?.getListeningStats(ListeningStatsRequest(range))
            ?: BackendResult.Unsupported("Unified music source is not configured")

    /** 获取当前账号的「不感兴趣」歌曲列表（分页）。 */
    suspend fun getDislikeList(limit: Int = 200, offset: Int = 0): MusicResult<TrackPage> =
        unifiedSource?.getDislikeList(PageRequest(limit, offset))
            ?: BackendResult.Unsupported("Unified music source is not configured")

    /** 关注 / 粉丝列表。 */
    suspend fun getFollows(uid: Long, limit: Int = 50): MusicResult<List<ArtistSummary>> =
        unifiedSource?.getUserFollows(uid.toString(), limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")

    suspend fun getFolloweds(uid: Long, limit: Int = 50): MusicResult<List<ArtistSummary>> =
        unifiedSource?.getUserFolloweds(uid.toString(), limit)
            ?: BackendResult.Unsupported("Unified music source is not configured")

    suspend fun getLikeList(): MusicResult<Set<String>> {
        val cachedUid = AppModel.userProfileFlow.value?.resourceId
            ?: AppModel.activeProviderId().let { AccountStore.activeUid(it) }
        val uid = cachedUid
            ?: return BackendResult.Error("未登录或登录已过期")
        return unifiedSource?.getLikeList(uid)
            ?: BackendResult.Unsupported("Unified music source is not configured")
    }

    suspend fun likeSong(songId: String, like: Boolean): Boolean = performLikeSong(songId, like)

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
    ): MusicResult<List<TrackSummary>> = performDislikeRecommendation(songId, scene, playedSeconds, artist)

    /** 歌曲详情信息（信息弹窗用）；[fallback] 提供列表里已知的回退字段。 */
    suspend fun getSongDetailInfo(songId: String, fallback: SongDetailInfo? = null): MusicResult<SongDetailInfo> =
        fetchSongDetailInfo(songId, fallback)

    suspend fun getStyleTags(forceRefresh: Boolean = false): MusicResult<List<StyleTag>> =
        fetchStyleTags(forceRefresh)

    suspend fun getStyleTracks(
        tagId: String,
        limit: Int = 30,
        cursor: String? = null,
    ): MusicResult<StyleTracksPage> = fetchStyleTracks(tagId, limit, cursor)

    /** 按媒体 ID（可为裸 ID 或 canonical CPMediaId）读取曲目标签。 */
    suspend fun getTrackTags(songId: String): MusicResult<List<TrackTag>> = fetchTrackTags(songId)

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
    ): MusicResult<CommentPage> =
        unifiedSource?.getCommentsPage(canonicalCommentId(rawId, type), type, limit, offset, sortType, cursor)
            ?: BackendResult.Unsupported("Unified music source is not configured")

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
    ): MusicResult<CommentFloorPage> =
        unifiedSource?.getFloorComments(
            canonicalCommentId(rawId, type), parentCommentId, type, limit, time,
        ) ?: BackendResult.Unsupported("Unified music source is not configured")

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
    ): MusicResult<Comment?> = performPostComment(rawId, type, content, replyToCommentId, parentCommentId)

    /** 点赞 / 取消点赞评论。 */
    suspend fun likeComment(rawId: String, commentId: Long, type: String, like: Boolean): Boolean =
        performLikeComment(rawId, commentId, type, like)
}
