package cp.player.app.repository

import cp.player.app.AppModel
import cp.player.app.auth.AccountStore
import cp.player.core.BackendResult
import cp.player.core.insights.TasteHookHub
import cp.player.core.music.AlbumDetail
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistAlbumsPage
import cp.player.core.music.ArtistProfile
import cp.player.core.music.ArtistTracksPage
import cp.player.core.music.CPMediaId
import cp.player.core.music.Comment
import cp.player.core.music.MusicResult
import cp.player.core.music.SongDetailInfo
import cp.player.core.music.StyleTag
import cp.player.core.music.StyleTracksPage
import cp.player.core.music.TrackSummary
import cp.player.core.music.TrackTag
import cp.player.core.util.currentTimeMillis
import cp.player.sdk.ListeningTasteEvent
import cp.player.sdk.TasteEventKind

/**
 * 专辑 / 歌手 / 喜欢与负反馈 / 曲风标签 / 评论读写逻辑（从 [MusicRepository] 拆出）。
 */
internal suspend fun MusicRepository.fetchAlbumDetail(
    id: String,
    onRefresh: ((MusicResult<AlbumDetail>) -> Unit)? = null,
): MusicResult<AlbumDetail> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    val canonicalId = CPMediaId.toCanonicalMediaId(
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

internal suspend fun MusicRepository.performSubscribeAlbum(id: String, subscribe: Boolean): Boolean {
    val canonicalId = CPMediaId.toCanonicalMediaId(
        id, AppModel.activeProviderId(), "album",
    )
    val ok = (unifiedSource?.subscribeAlbum(canonicalId, subscribe) as? BackendResult.Success)?.data == true
    if (ok) {
        MusicReadCaches.albums.invalidateMatching { it.contains("|account:albums:") }
        AppModel.notifyAlbumFavoriteResourceChanged(id)
        TasteHookHub.shared.emit(
            providerId = AppModel.activeProviderId(),
            event = ListeningTasteEvent(
                kind = if (subscribe) TasteEventKind.ALBUM_SUBSCRIBED else TasteEventKind.ALBUM_UNSUBSCRIBED,
                timestampMs = currentTimeMillis(),
                albumId = CPMediaId.toRawResourceId(canonicalId),
                tasteScore = if (subscribe) 0.7f else -0.4f,
            ),
        )
    }
    return ok
}

internal suspend fun MusicRepository.fetchUserAlbums(
    limit: Int = 100,
    offset: Int = 0,
    onRefresh: ((MusicResult<List<AlbumSummary>>) -> Unit)? = null,
): MusicResult<List<AlbumSummary>> {
    val uid = AppModel.userProfileFlow.value?.resourceId
        ?: AppModel.activeProviderId().let { AccountStore.activeUid(it) }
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

internal suspend fun MusicRepository.fetchArtistProfile(id: String): ArtistProfile? {
    val source = unifiedSource ?: return null
    val canonicalId = CPMediaId.toCanonicalMediaId(
        id, currentProviderId(), "artist"
    )
    return (source.getArtistProfile(canonicalId) as? BackendResult.Success)?.data
}

internal suspend fun MusicRepository.fetchArtistTracksPage(
    id: String,
    limit: Int = MusicRepository.ARTIST_PAGE_SIZE,
    offset: Int = 0,
): MusicResult<ArtistTracksPage> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    val canonicalId = CPMediaId.toCanonicalMediaId(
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

internal suspend fun MusicRepository.fetchArtistAlbumsPage(
    id: String,
    limit: Int = MusicRepository.ARTIST_PAGE_SIZE,
    offset: Int = 0,
): MusicResult<ArtistAlbumsPage> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    val canonicalId = CPMediaId.toCanonicalMediaId(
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

internal suspend fun MusicRepository.performLikeSong(songId: String, like: Boolean): Boolean {
    val providerId = AppModel.activeProviderId()
    val mediaId = CPMediaId.toCanonicalMediaId(songId, providerId, "song")
    val ok = (unifiedSource?.likeSong(mediaId, like) as? BackendResult.Success)?.data == true
    if (ok) {
        TasteHookHub.shared.emit(
            providerId = providerId,
            event = ListeningTasteEvent(
                kind = if (like) TasteEventKind.FAVORITED else TasteEventKind.UNFAVORITED,
                timestampMs = currentTimeMillis(),
                trackId = CPMediaId.toRawResourceId(mediaId),
                tasteScore = if (like) 0.9f else -0.6f,
            ),
            rawMediaId = mediaId,
        )
    }
    return ok
}

internal suspend fun MusicRepository.performDislikeRecommendation(
    songId: String,
    scene: String = "general",
    playedSeconds: Int? = null,
    artist: String? = null,
): MusicResult<List<TrackSummary>> {
    val providerId = AppModel.activeProviderId()
    val mediaId = CPMediaId.toCanonicalMediaId(songId, providerId, "song")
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
        TasteHookHub.shared.emit(
            providerId = resolvedProvider,
            event = ListeningTasteEvent(
                kind = TasteEventKind.DISLIKED,
                timestampMs = currentTimeMillis(),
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

internal suspend fun MusicRepository.fetchSongDetailInfo(
    songId: String,
    fallback: SongDetailInfo? = null,
): MusicResult<SongDetailInfo> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    return when (val result = source.getTrackDetail(songId)) {
        is BackendResult.Success -> {
            val track = result.data
            val known = fallback?.takeIf { it.songId == songId || it.songId == track.id }
            // 标签是增强信息：上游不支持或暂时失败时降级为空列表，不影响详情本体。
            val tags = (getTrackTags(track.id) as? BackendResult.Success)?.data.orEmpty()
            BackendResult.Success(
                SongDetailInfo(
                    songId = track.id, name = track.name, artist = track.artist,
                    album = track.album ?: known?.album.orEmpty(), durationMs = track.durationMs,
                    publishTimeMs = known?.publishTimeMs, commentCount = known?.commentCount,
                    mvId = track.mvId ?: known?.mvId, maxBitrate = known?.maxBitrate, fee = known?.fee,
                    tags = tags,
                ),
            )
        }
        is BackendResult.Error -> result
        is BackendResult.Unsupported -> result
    }
}

internal suspend fun MusicRepository.fetchStyleTags(forceRefresh: Boolean = false): MusicResult<List<StyleTag>> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    if (forceRefresh) MusicReadCaches.styleTags.invalidate(readCacheKey("style:tags"))
    return cacheRead(
        MusicReadCaches.styleTags,
        "style:tags",
        shouldCache = { it.isNotEmpty() },
    ) { source.getStyleTags() }
}

internal suspend fun MusicRepository.fetchStyleTracks(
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

internal suspend fun MusicRepository.fetchTrackTags(songId: String): MusicResult<List<TrackTag>> {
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

internal suspend fun MusicRepository.performPostComment(
    rawId: String,
    type: String,
    content: String,
    replyToCommentId: Long? = null,
    parentCommentId: Long = 0L,
): MusicResult<Comment?> {
    val canonical = canonicalCommentId(rawId, type)
    val res = unifiedSource?.postComment(
        canonical, type, content, replyToCommentId, parentCommentId,
    ) ?: BackendResult.Unsupported("Unified music source is not configured")
    if (res is BackendResult.Success) {
        TasteHookHub.shared.emit(
            providerId = AppModel.activeProviderId(),
            event = ListeningTasteEvent(
                kind = TasteEventKind.COMMENT_POSTED,
                timestampMs = currentTimeMillis(),
                trackId = if (type == "music" || type == "song") CPMediaId.toRawResourceId(canonical) else null,
                tasteScore = 0.6f,
            ),
            rawMediaId = if (type == "music" || type == "song") canonical else null,
        )
    }
    return res
}

internal suspend fun MusicRepository.performLikeComment(
    rawId: String,
    commentId: Long,
    type: String,
    like: Boolean,
): Boolean {
    val canonical = canonicalCommentId(rawId, type)
    val ok = (unifiedSource?.likeComment(
        canonical, commentId, type, like,
    ) as? BackendResult.Success)?.data == true
    if (ok && like) {
        TasteHookHub.shared.emit(
            providerId = AppModel.activeProviderId(),
            event = ListeningTasteEvent(
                kind = TasteEventKind.COMMENT_LIKED,
                timestampMs = currentTimeMillis(),
                trackId = if (type == "music" || type == "song") CPMediaId.toRawResourceId(canonical) else null,
                tasteScore = 0.35f,
            ),
            rawMediaId = if (type == "music" || type == "song") canonical else null,
        )
    }
    return ok
}

internal fun canonicalCommentId(rawId: String, type: String): String {
    val resourceType = when (type) {
        "music" -> "song"
        else -> type
    }
    return CPMediaId.toCanonicalMediaId(
        rawId, AppModel.activeProviderId(), resourceType,
    )
}
