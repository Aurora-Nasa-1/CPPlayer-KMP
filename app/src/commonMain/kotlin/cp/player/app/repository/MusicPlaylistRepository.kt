package cp.player.app.repository

import cp.player.app.AppModel
import cp.player.app.auth.AccountStore
import cp.player.core.BackendResult
import cp.player.core.insights.TasteHookHub
import cp.player.core.music.CPMediaId
import cp.player.core.music.MusicResult
import cp.player.core.music.PlaylistDetail
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.PlaylistTracksPage
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.util.currentTimeMillis
import cp.player.sdk.ListeningTasteEvent
import cp.player.sdk.TasteEventKind

/**
 * 歌单读写、云盘分页与歌单缓存失效逻辑（从 [MusicRepository] 拆出）。
 */
internal suspend fun MusicRepository.fetchPlaylistDetail(
    id: String,
    sortKey: String,
    onRefresh: ((MusicResult<PlaylistDetail>) -> Unit)? = null,
): MusicResult<PlaylistDetail> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    val providerId = currentProviderId()
    val canonicalId = CPMediaId.toCanonicalMediaId(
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
                        limit = MusicRepository.FIRST_PLAYLIST_PAGE_SIZE, offset = 0, sortKey = sortKey,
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

internal suspend fun MusicRepository.fetchPlaylistTracks(
    id: String,
    limit: Int,
    offset: Int,
    sortKey: String,
    onRefresh: ((MusicResult<PlaylistTracksPage>) -> Unit)? = null,
): MusicResult<PlaylistTracksPage> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    val providerId = currentProviderId()
    val canonicalId = CPMediaId.toCanonicalMediaId(
        id, providerId, "playlist"
    )
    return getPlaylistTracksCached(
        source, canonicalId, playlistCacheContext(providerId), limit, offset, sortKey, onRefresh,
    )
}

internal suspend fun MusicRepository.getPlaylistTracksCached(
    source: UnifiedMusicSource,
    canonicalId: String,
    context: MusicRepository.PlaylistCacheContext,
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

internal suspend fun MusicRepository.fetchUserPlaylistsOf(uid: String): MusicResult<List<PlaylistSummary>> {
    val source = unifiedSource ?: return BackendResult.Unsupported("Unified music source is not configured")
    val canonicalId = CPMediaId.toCanonicalMediaId(
        uid, currentProviderId(), "user"
    )
    return when (val result = source.getUserPlaylistPage(canonicalId, limit = 100, offset = 0)) {
        is BackendResult.Success -> BackendResult.Success(result.data.items)
        is BackendResult.Error -> result
        is BackendResult.Unsupported -> result
    }
}

internal suspend fun MusicRepository.fetchCurrentUserPlaylists(
    onRefresh: ((MusicResult<List<PlaylistSummary>>) -> Unit)? = null,
): MusicResult<List<PlaylistSummary>> {
    val cachedUid = AppModel.userProfileFlow.value?.resourceId
        ?: AppModel.activeProviderId().let { AccountStore.activeUid(it) }
    val uid = cachedUid
        ?: return BackendResult.Error("未登录或登录已过期")
    return cacheRead(
        MusicReadCaches.playlists,
        "account:playlists:$uid",
        shouldCache = { it.isNotEmpty() },
        onRefresh = onRefresh,
    ) { getUserPlaylistsOf(uid) }
}

internal suspend fun MusicRepository.performDeletePlaylist(id: String): Boolean {
    val canonicalId = canonicalPlaylistId(id)
    return playlistMutation(canonicalId, unifiedSource?.deletePlaylist(canonicalId))
}

internal suspend fun MusicRepository.performSubscribePlaylist(id: String, subscribe: Boolean): Boolean {
    val canonicalId = canonicalPlaylistId(id)
    val ok = playlistMutation(canonicalId, unifiedSource?.subscribePlaylist(canonicalId, subscribe))
    if (ok) {
        TasteHookHub.shared.emit(
            providerId = AppModel.activeProviderId(),
            event = ListeningTasteEvent(
                kind = if (subscribe) TasteEventKind.PLAYLIST_SUBSCRIBED else TasteEventKind.PLAYLIST_UNSUBSCRIBED,
                timestampMs = currentTimeMillis(),
                playlistId = CPMediaId.toRawResourceId(canonicalId),
                tasteScore = if (subscribe) 0.7f else -0.4f,
            ),
        )
    }
    return ok
}

internal suspend fun MusicRepository.performAddTracksToPlaylist(playlistId: String, ids: List<String>): Boolean {
    val canonicalId = canonicalPlaylistId(playlistId)
    val providerId = AppModel.activeProviderId()
    val tracks = ids.map { CPMediaId.toCanonicalMediaId(it, providerId, "song") }
    val ok = playlistMutation(canonicalId, unifiedSource?.addTracksToPlaylist(canonicalId, tracks))
    if (ok) {
        val now = currentTimeMillis()
        val rawPlaylistId = CPMediaId.toRawResourceId(canonicalId)
        tracks.forEach { mediaId ->
            TasteHookHub.shared.emit(
                providerId = providerId,
                event = ListeningTasteEvent(
                    kind = TasteEventKind.ADDED_TO_PLAYLIST,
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

internal suspend fun MusicRepository.performRemoveTracksFromPlaylist(playlistId: String, ids: List<String>): Boolean {
    val canonicalId = canonicalPlaylistId(playlistId)
    val providerId = AppModel.activeProviderId()
    val tracks = ids.map { CPMediaId.toCanonicalMediaId(it, providerId, "song") }
    val ok = playlistMutation(canonicalId, unifiedSource?.removeTracksFromPlaylist(canonicalId, tracks))
    if (ok) {
        val now = currentTimeMillis()
        val rawPlaylistId = CPMediaId.toRawResourceId(canonicalId)
        tracks.forEach { mediaId ->
            TasteHookHub.shared.emit(
                providerId = providerId,
                event = ListeningTasteEvent(
                    kind = TasteEventKind.REMOVED_FROM_PLAYLIST,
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

internal suspend fun MusicRepository.performRenamePlaylist(playlistId: String, name: String): Boolean {
    val canonicalId = canonicalPlaylistId(playlistId)
    return playlistMutation(canonicalId, unifiedSource?.renamePlaylist(canonicalId, name))
}

internal suspend fun MusicRepository.performCreatePlaylistResource(name: String): MusicResult<String> {
    val result = unifiedSource?.createPlaylist(name)
        ?: BackendResult.Unsupported("Unified music source is not configured")
    if (result is BackendResult.Success) {
        invalidatePlaylistReadLists()
        AppModel.notifyPlaylistChanged(result.data)
    }
    return result
}

private fun canonicalPlaylistId(id: String): String =
    CPMediaId.toCanonicalMediaId(id, AppModel.activeProviderId(), "playlist")

private suspend fun MusicRepository.invalidatePlaylistReadLists() {
    MusicReadCaches.playlists.invalidateMatching {
        it.contains("|account:playlists:") || it.contains("|home:")
    }
    val providerId = AppModel.activeProviderId()
    val uid = AppModel.userProfileFlow.value?.resourceId
        ?: runCatching { AccountStore.activeUid(providerId) }.getOrNull()
    if (!uid.isNullOrBlank()) {
        val canonicalUid = CPMediaId.toCanonicalMediaId(uid, providerId, "user")
        MusicReadCaches.profiles.invalidate(readCacheKey("profile:$canonicalUid"))
    }
}

private suspend fun MusicRepository.playlistMutation(
    canonicalId: String,
    result: MusicResult<Boolean>?,
): Boolean {
    val ok = (result as? BackendResult.Success)?.data == true
    if (ok) {
        val prefix = PlaylistCacheKey.playlistPrefix(canonicalId)
        playlistDetailCache.invalidateMatching { it.startsWith(prefix) }
        playlistTracksCache.invalidateMatching { it.startsWith(prefix) }
        invalidatePlaylistReadLists()
        AppModel.notifyPlaylistChanged(CPMediaId.toRawResourceId(canonicalId))
    }
    return ok
}

internal suspend fun MusicRepository.fetchCloudDriveTracks(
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
        playlistId = PlaylistSummary.CLOUD_DRIVE_RESOURCE_ID,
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

/** 删除后让所有云盘分页缓存失效；下一次进入会重新拉第一页。 */
private suspend fun MusicRepository.invalidateCloudDriveTracks() {
    val prefix = PlaylistCacheKey.playlistPrefix(PlaylistSummary.CLOUD_DRIVE_RESOURCE_ID)
    cloudTracksCache.invalidateMatching { it.startsWith(prefix) }
}

internal suspend fun MusicRepository.performDeleteUserCloudBatch(songIds: List<String>): Boolean {
    val ids = songIds.map(String::trim).filter(String::isNotEmpty).distinct()
    if (ids.isEmpty()) return false
    val source = unifiedSource ?: return false
    val providerId = AppModel.activeProviderId()
    val ok = runCatching {
        ids.chunked(100).all { chunk ->
            val mediaIds = chunk.map {
                CPMediaId.toCanonicalMediaId(it, providerId, "song")
            }
            (source.deleteUserCloudBatch(mediaIds) as? BackendResult.Success)?.data == true
        }
    }.getOrDefault(false)
    if (ok) invalidateCloudDriveTracks()
    return ok
}
