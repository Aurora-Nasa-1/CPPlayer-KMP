package cp.player.app.repository

import cp.player.core.BackendResult
import cp.player.core.music.ArtistProfile
import cp.player.core.music.ArtistSummary
import cp.player.core.music.CPMediaId
import cp.player.core.music.MusicResult
import cp.player.core.music.ProfileBundle
import cp.player.core.music.ProfileRole
import cp.player.core.music.SocialUserSummary
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private data class LinkedArtist(val profile: ArtistProfile, val resourceId: String)
private data class LinkedUser(
    val profile: cp.player.core.model.UserProfile,
    val resourceId: String,
)

private enum class IdentityMatchTier { NAME_EXACT, AVATAR, NAME_CONTAINS }

private data class ArtistMatch(
    val artist: ArtistSummary,
    val tier: IdentityMatchTier,
    val resourceId: String,
)

/**
 * 他人主页聚合数据包解析与用户/音乐人跨 ID 关联逻辑（从 [MusicRepository] 拆出）。
 */
internal suspend fun MusicRepository.resolveProfileBundle(
    uid: String,
    onRefresh: ((MusicResult<ProfileBundle>) -> Unit)? = null,
    onPartial: ((MusicResult<ProfileBundle>) -> Unit)? = null,
): MusicResult<ProfileBundle> {
    val providerId = currentProviderId()
    val canonicalUid = CPMediaId.toCanonicalMediaId(uid, providerId, "user")
    val resourceKey = "profile:$canonicalUid"
    val requestKey = readCacheKey(resourceKey)

    fun publishPartial(bundle: ProfileBundle) {
        if (onPartial != null && readCacheKey(resourceKey) == requestKey) {
            runCatching { onPartial(BackendResult.Success(bundle)) }
        }
    }

    return cacheRead(
        MusicReadCaches.profiles,
        resourceKey,
        onRefresh = onRefresh,
    ) {
        // 双路探测并行：艺人资料（null = 无此艺人）与账号资料互不短路。
        val (artist, userResult) = coroutineScope {
            val artistDeferred = async { getArtistProfile(uid) }
            val userDeferred = async {
                unifiedSource?.getUserProfile(uid) ?: BackendResult.Unsupported("No SDK source")
            }
            artistDeferred.await() to userDeferred.await()
        }
        val userProfile = (userResult as? BackendResult.Success)?.data
        // 同数值在两边都有数据，未必是同一个人——名字与头像对不上时，
        // 把同 id 艺人视作无关实体丢弃，改走下面的按名搜索解析。
        var sameIdArtist = artist
        if (artist != null && userProfile != null &&
            !profileSidesMatch(artist.name, artist.avatarUrl, userProfile.nickname, userProfile.avatarUrl)
        ) {
            sameIdArtist = null
        }
        if (artist == null && userProfile == null) {
            // 两路皆空：把用户路的失败原样上抛（Error / Unsupported），页面据此显示错误态。
            return@cacheRead userResult.let {
                when (it) {
                    is BackendResult.Success -> BackendResult.Error("Profile not found")
                    is BackendResult.Error -> it
                    is BackendResult.Unsupported -> it
                }
            }
        }
        // 跨 id 解析：已确认一侧但另一侧缺失（或同 id 对不上）时，按已确认侧的名字
        // 搜索对侧目录并做名字/头像可信匹配，解析真实 id 后再补齐另一侧资料。
        // 搜索失败或无可信候选只降级为单身份，不影响已有数据。
        var resolvedArtist = sameIdArtist
        var resolvedUser = userProfile
        var resolvedUserId: String? = null
        var resolvedArtistId: String? = null
        if (resolvedUser != null && resolvedArtist == null) {
            val found = resolveLinkedArtist(resolvedUser.nickname, resolvedUser.avatarUrl)
            if (found != null) {
                resolvedArtist = found.profile
                if (found.resourceId != uid) resolvedArtistId = found.resourceId
            }
        } else if (resolvedArtist != null && resolvedUser == null) {
            val found = resolveLinkedUser(resolvedArtist.name, resolvedArtist.avatarUrl)
            if (found != null) {
                resolvedUser = found.profile
                if (found.resourceId != uid) resolvedUserId = found.resourceId
            }
        }
        // 头图/名称以打开入口那一侧为准：从消息进来先看账号昵称头像，
        // 从歌手搜索进来先看艺名；另一侧只补签名缺口与计数。
        // 粉丝数两路口径一致，取大者避免任一路为 0 时误显示。
        val roles = buildSet {
            if (resolvedArtist != null) add(ProfileRole.ARTIST)
            if (resolvedUser != null) add(ProfileRole.USER)
        }
        val baseBundle = ProfileBundle(
            uid = uid.toLongOrNull() ?: 0L,
            resourceId = uid,
            roles = roles,
            nickname = if (userProfile != null) {
                userProfile.nickname.takeIf { it.isNotBlank() } ?: resolvedArtist?.name.orEmpty()
            } else {
                resolvedArtist?.name?.takeIf { it.isNotBlank() } ?: resolvedUser?.nickname.orEmpty()
            },
            avatarUrl = if (userProfile != null) {
                userProfile.avatarUrl?.takeIf { it.isNotBlank() } ?: resolvedArtist?.avatarUrl
            } else {
                resolvedArtist?.avatarUrl?.takeIf { it.isNotBlank() } ?: resolvedUser?.avatarUrl?.takeIf { it.isNotBlank() }
            },
            signature = resolvedUser?.signature?.takeIf { it.isNotBlank() }
                ?: resolvedArtist?.briefDesc?.takeIf { it.isNotBlank() }
                ?: resolvedArtist?.alias?.joinToString(" / ")?.takeIf { it.isNotBlank() },
            albumCount = resolvedArtist?.albumSize ?: 0,
            playlistCount = resolvedUser?.playlistCount ?: 0,
            follows = resolvedUser?.follows ?: 0,
            followeds = maxOf(resolvedArtist?.followeds ?: 0, resolvedUser?.followeds ?: 0),
            songCount = resolvedArtist?.musicSize ?: 0,
            userResourceId = resolvedUserId,
            artistResourceId = resolvedArtistId,
        )
        publishPartial(baseBundle)
        // 子内容按已确认身份用**真实 id** 并行拉取，失败为空列表（页面按数据收敛分区）。
        val (songsPage, albumsPage, playlists) = coroutineScope {
            val songsDeferred = async {
                if (resolvedArtist != null) {
                    getArtistTracksPage(
                        baseBundle.resolvedArtistResourceId,
                        limit = MusicRepository.ARTIST_PAGE_SIZE,
                        offset = 0,
                    )
                } else {
                    null
                }
            }
            val albumsDeferred = async {
                if (resolvedArtist != null) {
                    getArtistAlbumsPage(
                        baseBundle.resolvedArtistResourceId,
                        limit = MusicRepository.ARTIST_PAGE_SIZE,
                        offset = 0,
                    )
                } else {
                    null
                }
            }
            val playlistsDeferred = async {
                if (resolvedUser != null) getUserPlaylistsOf(baseBundle.resolvedUserResourceId) else null
            }
            Triple(
                (songsDeferred.await() as? BackendResult.Success)?.data,
                (albumsDeferred.await() as? BackendResult.Success)?.data,
                (playlistsDeferred.await() as? BackendResult.Success)?.data.orEmpty(),
            )
        }
        val rawSongs = songsPage?.tracks.orEmpty()
        val songs = rawSongs.distinctBy { it.id }
        val rawAlbums = albumsPage?.albums.orEmpty()
        val albums = rawAlbums.distinctBy { it.resourceId.ifBlank { it.id.toString() } }
        val resolvedAlbumTotal = maxOf(baseBundle.albumCount, albumsPage?.total?.toInt() ?: 0)
        val resolvedSongTotal = maxOf(baseBundle.songCount, songsPage?.total?.toInt() ?: 0)
        BackendResult.Success(
            baseBundle.copy(
                albumCount = if (resolvedArtist != null && resolvedAlbumTotal == 0) albums.size else maxOf(resolvedAlbumTotal, albums.size),
                songCount = if (resolvedArtist != null && resolvedSongTotal == 0) songs.size else maxOf(resolvedSongTotal, songs.size),
                albums = albums,
                songs = songs,
                playlists = playlists,
                albumsHasMore = albumsPage?.hasMore == true,
                albumsPaginationSpecified = albumsPage?.paginationSpecified == true,
                albumsNextOffset = rawAlbums.size,
                songsHasMore = songsPage?.hasMore == true,
                songsPaginationSpecified = songsPage?.paginationSpecified == true,
                songsNextOffset = rawSongs.size,
            ),
        )
    }
}

/**
 * 按用户昵称/头像反查其对应的音乐人目录（userId → artistId）。
 *
 * 官方「用户 · 音乐人」号正是这一形态：消息里点进来只有 userId，艺人名与账号名
 * 还可能不完全一致，所以匹配信号用三层：归一化名字全等 > 头像一致 > 名字包含关系
 * （后者要求候选有曲目/专辑，防止把同名路人当成官方号）。都没有则返回 null，不冒认。
 */
private suspend fun MusicRepository.resolveLinkedArtist(
    nickname: String,
    avatarUrl: String?,
): LinkedArtist? {
    val query = nickname.trim()
    if (query.isBlank()) return null
    val strippedQuery = stripIdentitySuffix(query)
    val results = (searchArtists(query) + searchArtists(strippedQuery))
        .distinctBy { it.resourceId.takeIf { rid -> rid.isNotBlank() } ?: it.id.toString() }
        .takeIf { it.isNotEmpty() }
        ?: return null
    val normalizedQuery = normalizeIdentityName(query)
    val normalizedStripped = normalizeIdentityName(strippedQuery)
    val avatarKey = normalizeAvatarKey(avatarUrl)
    val candidates = results.rankedByIdentityMatch(
        queryNormalized = normalizedQuery,
        strippedQueryNormalized = normalizedStripped,
        avatarKey = avatarKey,
    )
    for (candidate in candidates) {
        val profile = getArtistProfile(candidate.resourceId) ?: continue
        // 别名命中同样要经完整资料复核：别名或名字仍须与账号名有包含关系。
        if (!artistProfileMatchesUser(profile, normalizedQuery, normalizedStripped, avatarKey)) continue
        // 名字包含只是弱信号，必须再用真实目录复核：上游计数可能为空，
        // 所以同时看专辑列表与热门歌曲；都没有才继续尝试下一候选。
        if (candidate.tier == IdentityMatchTier.NAME_CONTAINS &&
            profile.albumSize <= 0 && profile.musicSize <= 0
        ) {
            val albums = (getArtistAlbums(candidate.resourceId) as? BackendResult.Success)?.data.orEmpty()
            if (albums.isEmpty()) {
                val songs = (getArtistTopSongs(candidate.resourceId) as? BackendResult.Success)?.data.orEmpty()
                if (songs.isEmpty()) continue
            }
        }
        return LinkedArtist(profile, candidate.resourceId)
    }
    return null
}

/**
 * 按艺人名/头像反查其对应的账号（artistId → userId），
 * 这样从搜索/播放器点歌手进来的人也能看到其公开歌单并能发私信。
 */
private suspend fun MusicRepository.resolveLinkedUser(
    name: String,
    avatarUrl: String?,
): LinkedUser? {
    val query = name.trim()
    if (query.isBlank()) return null
    val results = searchUsers(query).takeIf { it.isNotEmpty() } ?: return null
    val normalizedQuery = normalizeIdentityName(query)
    val avatarKey = normalizeAvatarKey(avatarUrl)
    val best = results
        .mapNotNull { user ->
            val tier = identityMatchTier(
                queryNormalized = normalizedQuery,
                candidateNormalized = normalizeIdentityName(user.nickname),
                avatarMatches = avatarKey != null && avatarKey == normalizeAvatarKey(user.avatarUrl),
            ) ?: return@mapNotNull null
            Triple(user, tier, user.id)
        }
        .minWithOrNull(compareBy({ it.second.ordinal }, { it.first.nickname.length }))
        ?: return null
    val result = unifiedSource?.getUserProfile(best.first.id) ?: return null
    val profile = (result as? BackendResult.Success)?.data ?: return null
    return LinkedUser(profile, best.third)
}

private suspend fun MusicRepository.searchArtists(keyword: String): List<ArtistSummary> {
    val result = unifiedSource?.searchPage(keyword, 100, limit = 20, offset = 0) ?: return emptyList()
    return (result as? BackendResult.Success)?.data?.artists.orEmpty()
}

private suspend fun MusicRepository.searchUsers(keyword: String): List<SocialUserSummary> {
    val result = unifiedSource?.searchPage(keyword, 1002, limit = 20, offset = 0) ?: return emptyList()
    return (result as? BackendResult.Success)?.data?.users.orEmpty()
}

private fun identityMatchTier(
    queryNormalized: String,
    candidateNormalized: String,
    avatarMatches: Boolean,
): IdentityMatchTier? {
    if (queryNormalized.isNotEmpty() && queryNormalized == candidateNormalized) {
        return IdentityMatchTier.NAME_EXACT
    }
    if (avatarMatches) return IdentityMatchTier.AVATAR
    if (queryNormalized.isNotEmpty() && candidateNormalized.isNotEmpty() &&
        (candidateNormalized in queryNormalized || queryNormalized in candidateNormalized) &&
        minOf(queryNormalized.length, candidateNormalized.length) >= 2
    ) {
        return IdentityMatchTier.NAME_CONTAINS
    }
    return null
}

private fun List<ArtistSummary>.rankedByIdentityMatch(
    queryNormalized: String,
    strippedQueryNormalized: String,
    avatarKey: String?,
): List<ArtistMatch> = mapNotNull { artist ->
    val candidateNormalized = normalizeIdentityName(artist.name)
    val tier = identityMatchTier(
        queryNormalized = queryNormalized,
        candidateNormalized = candidateNormalized,
        avatarMatches = avatarKey != null && avatarKey == normalizeAvatarKey(artist.avatarUrl),
    ) ?: strippedQueryNormalized.takeIf { it.isNotEmpty() }?.let { stripped ->
        identityMatchTier(
            queryNormalized = stripped,
            candidateNormalized = candidateNormalized,
            avatarMatches = avatarKey != null && avatarKey == normalizeAvatarKey(artist.avatarUrl),
        )
    } ?: return@mapNotNull null
    ArtistMatch(artist, tier, artist.resourceId.takeIf { it.isNotBlank() } ?: artist.id.toString())
}.sortedWith(compareBy<ArtistMatch> { it.tier.ordinal }.thenBy { it.artist.name.length })

private fun artistProfileMatchesUser(
    profile: ArtistProfile,
    queryNormalized: String,
    strippedQueryNormalized: String,
    avatarKey: String?,
): Boolean {
    if (avatarKey != null && avatarKey == normalizeAvatarKey(profile.avatarUrl)) return true
    val names = listOf(profile.name) + profile.alias
    return names.any { raw ->
        val normalized = normalizeIdentityName(raw)
        identityMatchTier(queryNormalized, normalized, avatarMatches = false) != null ||
            (strippedQueryNormalized.isNotEmpty() &&
                identityMatchTier(strippedQueryNormalized, normalized, avatarMatches = false) != null)
    }
}

private fun profileSidesMatch(
    artistName: String?,
    artistAvatar: String?,
    userName: String?,
    userAvatar: String?,
): Boolean {
    val artistNorm = normalizeIdentityName(artistName.orEmpty())
    val userNorm = normalizeIdentityName(userName.orEmpty())
    if (artistNorm.isNotEmpty() && userNorm.isNotEmpty() &&
        (artistNorm == userNorm || artistNorm in userNorm || userNorm in artistNorm)
    ) {
        return true
    }
    val artistAvatarKey = normalizeAvatarKey(artistAvatar)
    val userAvatarKey = normalizeAvatarKey(userAvatar)
    return artistAvatarKey != null && artistAvatarKey == userAvatarKey
}

/** 去掉账号名尾部常见官方后缀（「中国官方」「官方」等），得到更干净的艺人名再搜一轮。 */
private fun stripIdentitySuffix(query: String): String {
    val suffixes = listOf("中国官方", "官方账号", "官方", "official")
    val normalizedQuery = normalizeIdentityName(query)
    fun suffixFor(rawSuffix: String): String {
        val normalizedSuffix = normalizeIdentityName(rawSuffix)
        if (normalizedSuffix.isEmpty() || normalizedQuery.length <= normalizedSuffix.length) return ""
        if (!normalizedQuery.endsWith(normalizedSuffix)) return ""
        val keep = normalizedQuery.length - normalizedSuffix.length
        var kept = 0
        var cut = query.length
        for ((index, ch) in query.withIndex()) {
            if (!ch.isLetterOrDigit()) continue
            kept++
            if (kept > keep) {
                cut = index
                break
            }
        }
        return query.substring(0, cut).trim().trim('.', '·', '-', '_', '/', ' ', '　')
    }
    var best = query
    for (suffix in suffixes) {
        val stripped = suffixFor(suffix)
        if (stripped.isNotBlank() && stripped.length < best.length) best = stripped
    }
    return best
}

private fun normalizeIdentityName(raw: String): String {
    val lowered = raw.trim().lowercase()
    val builder = StringBuilder(lowered.length)
    for (ch in lowered) {
        if (ch.isLetterOrDigit()) builder.append(ch)
    }
    return builder.toString()
}

/**
 * 头像比对键：去掉查询参数与常见尺寸后缀，上游同图在两边常只是尺寸参数不同
 * （如网易云头像的 `?param=…`）。空白/无图返回 null 表示「无信号」，不参与相等判定。
 */
private fun normalizeAvatarKey(url: String?): String? {
    val trimmed = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    var key = trimmed.substringBefore('?').substringBefore('#')
    val sizeMarker = key.lastIndexOf("param")
    if (sizeMarker > 0) key = key.substring(0, sizeMarker)
    return key.trimEnd('/', '_', '-', '.').ifBlank { null }
}
