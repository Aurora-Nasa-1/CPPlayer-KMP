package cp.player.app.repository

import cp.player.app.AppModel
import cp.player.core.BackendResult
import cp.player.core.insights.RecommendationHookRegistry
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.BannerItem
import cp.player.core.music.CPMediaId
import cp.player.core.music.MusicResult
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.RankingSummary
import cp.player.core.music.TrackSummary

/**
 * 首页发现区、每日推荐、相似歌曲与私人 FM 拉取逻辑（从 [MusicRepository] 拆出）。
 */
internal suspend fun MusicRepository.fetchIntelligenceSongs(
    songId: String,
    playlistId: Long,
): MusicResult<List<TrackSummary>> {
    val providerId = AppModel.activeProviderId()
    val song = CPMediaId.toCanonicalMediaId(songId, providerId, "song")
    val playlist = CPMediaId.toCanonicalMediaId(playlistId.toString(), providerId, "playlist")
    return unifiedSource?.getIntelligenceSongs(song, playlist)
        ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchSimilarSongs(
    seedId: String,
    onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
): MusicResult<List<TrackSummary>> {
    val providerId = AppModel.activeProviderId()
    val song = CPMediaId.toCanonicalMediaId(seedId, providerId, "song")
    return cacheRead(
        MusicReadCaches.similarSongs,
        "similar:$song",
        shouldCache = { it.isNotEmpty() },
        onRefresh = onRefresh,
    ) {
        val activeProvider = AppModel.activeProviderId()
        val recCtx = RecommendationHookRegistry.shared.prepareContext(
            providerId = activeProvider,
            scene = "similar_songs",
            requestedLimit = 20,
            seedTrackId = song,
        )
        when (val res = unifiedSource?.getSimilarSongs(song)) {
            is BackendResult.Success -> BackendResult.Success(
                RecommendationHookRegistry.shared.processResults(activeProvider, recCtx, res.data),
            )
            is BackendResult.Error -> res
            is BackendResult.Unsupported -> res
            null -> BackendResult.Unsupported("Unified music source is not configured")
        }
    }
}

internal suspend fun MusicRepository.fetchPersonalFm(): MusicResult<List<TrackSummary>> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    val providerId = AppModel.activeProviderId()
    val recCtx = RecommendationHookRegistry.shared.prepareContext(
        providerId = providerId,
        scene = "personal_fm",
        requestedLimit = 6,
        mode = "DEFAULT",
    )
    return when (val res = source.getPersonalFm()) {
        is BackendResult.Success -> BackendResult.Success(
            RecommendationHookRegistry.shared.processResults(providerId, recCtx, res.data),
        )
        else -> res
    }
}

internal suspend fun MusicRepository.fetchPersonalFmMode(
    mode: String = "DEFAULT",
    subMode: String = "",
    limit: Int = 3,
): MusicResult<List<TrackSummary>> {
    val source = unifiedSource
        ?: return BackendResult.Unsupported("Unified music source is not configured")
    val providerId = AppModel.activeProviderId()
    val recCtx = RecommendationHookRegistry.shared.prepareContext(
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
            RecommendationHookRegistry.shared.processResults(providerId, recCtx, resolved.data),
        )
        else -> resolved
    }
}

internal suspend fun MusicRepository.fetchPersonalFmBatch(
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

internal suspend fun MusicRepository.fetchRecommendedSongs(
    onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
): MusicResult<List<TrackSummary>> = cacheRead(
    MusicReadCaches.tracks, "home:daily", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    val source = unifiedSource ?: return@cacheRead BackendResult.Unsupported("Unified music source is not configured")
    val providerId = AppModel.activeProviderId()
    val recCtx = RecommendationHookRegistry.shared.prepareContext(
        providerId = providerId,
        scene = "home_daily",
        requestedLimit = 30,
    )
    when (val res = source.getRecommendedSongs()) {
        is BackendResult.Success -> BackendResult.Success(
            RecommendationHookRegistry.shared.processResults(providerId, recCtx, res.data),
        )
        else -> res
    }
}

internal suspend fun MusicRepository.performRefreshDailyRecommendations(byStyle: Boolean): MusicResult<List<TrackSummary>> {
    val source = unifiedSource
        ?: return BackendResult.Unsupported("Unified music source is not configured")
    val providerId = AppModel.activeProviderId()
    val scene = if (byStyle) "home_daily_style" else "home_daily"
    val recCtx = RecommendationHookRegistry.shared.prepareContext(
        providerId = providerId,
        scene = scene,
        requestedLimit = 30,
    )
    val raw = if (byStyle) source.getDailyStyleRecommendations() else source.getRecommendedSongs()
    return when (raw) {
        is BackendResult.Success -> BackendResult.Success(
            RecommendationHookRegistry.shared.processResults(providerId, recCtx, raw.data),
        )
        else -> raw
    }
}

internal suspend fun MusicRepository.fetchRecommendedPlaylists(
    onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
): MusicResult<List<PlaylistSummary>> = cacheRead(
    MusicReadCaches.playlists, "home:recommended-playlists", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    unifiedSource?.getRecommendedPlaylists() ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchPersonalizedPlaylists(
    limit: Int,
    onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
): MusicResult<List<PlaylistSummary>> = cacheRead(
    MusicReadCaches.playlists, "home:personalized-playlists:$limit", shouldCache = { it.isNotEmpty() },
    onRefresh = onRefresh,
) {
    unifiedSource?.getPersonalizedPlaylists(limit)
        ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchTopPlaylists(
    limit: Int,
    onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
): MusicResult<List<PlaylistSummary>> = cacheRead(
    MusicReadCaches.playlists, "home:top-playlists:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    unifiedSource?.getTopPlaylists(limit = limit)
        ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchHighqualityPlaylists(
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

internal suspend fun MusicRepository.fetchBanners(
    onRefresh: ((MusicResult<List<BannerItem>>) -> Unit)? = null,
): MusicResult<List<BannerItem>> = cacheRead(
    MusicReadCaches.banners, "home:banners", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    unifiedSource?.getBanners() ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchRankings(
    onRefresh: ((MusicResult<List<RankingSummary>>) -> Unit)? = null,
): MusicResult<List<RankingSummary>> = cacheRead(
    MusicReadCaches.rankings, "home:rankings", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    unifiedSource?.getRankings() ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchNewAlbums(
    limit: Int = 30,
    onRefresh: ((MusicResult<List<AlbumSummary>>) -> Unit)? = null,
): MusicResult<List<AlbumSummary>> = cacheRead(
    MusicReadCaches.albums, "home:new-albums:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    unifiedSource?.getNewAlbums(limit = limit)
        ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchNewSongsByRegion(
    type: Int,
    limit: Int = 20,
    onRefresh: ((MusicResult<List<TrackSummary>>) -> Unit)? = null,
): MusicResult<List<TrackSummary>> = cacheRead(
    MusicReadCaches.tracks, "home:new-songs:$type:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    unifiedSource?.getTopSongs(type, limit)
        ?: BackendResult.Unsupported("Unified music source is not configured")
}

internal suspend fun MusicRepository.fetchHotArtists(
    limit: Int = 30,
    onRefresh: ((MusicResult<List<ArtistSummary>>) -> Unit)? = null,
): MusicResult<List<ArtistSummary>> = cacheRead(
    MusicReadCaches.artists, "home:hot-artists:$limit", shouldCache = { it.isNotEmpty() }, onRefresh = onRefresh,
) {
    unifiedSource?.getHotArtists(limit)
        ?: BackendResult.Unsupported("Unified music source is not configured")
}
