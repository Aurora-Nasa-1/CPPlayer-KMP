package cp.player.core.music

/**
 * 领域模型（歌单 / 曲目 / 专辑 / 歌手 / 搜索 / 歌词等）。
 *
 * 这些类型是 UI 与 Provider 之间的共同语言：Provider 只产出 SDK 的 `Track`/`Playlist` 等
 * 原始对象，由 `UnifiedMusicSourceImpl` 一次性映射成这里的模型（见 `CatalogModels.kt`）。
 */
/**
 * 统一音乐结果（成功 / 错误 / 不支持）。
 * 复用 [cp.player.core.BackendResult] 但绑定音乐域语义。
 */
typealias MusicResult<T> = cp.player.core.BackendResult<T>

// ============ 音乐领域模型（最小子集，后续扩展） ============

/**
 * 歌单摘要（列表/网格用）。
 */
enum class PlaylistKind {
    /** 服务端真实歌单。 */
    REMOTE,

    /** 账号云盘：借用歌单详情 UI，但曲目来自 `user/cloud` 分页。 */
    CLOUD_DRIVE,
}

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val trackCount: Int,
    val creatorName: String?,
    /** Canonical upstream ID. [id] remains available for legacy numeric callers. */
    val resourceId: String = if (id == 0L) "" else id.toString(),
    /**
     * 数据来源。默认 [PlaylistKind.REMOTE]；云盘用 [PlaylistKind.CLOUD_DRIVE] 显式标记，
     * 不再靠负数 id / 特殊名称猜。
     */
    val kind: PlaylistKind = PlaylistKind.REMOTE,
) : cp.player.core.util.JavaSerializable {
    companion object {
        /** 云盘没有服务端歌单 id；这个值只用于本地路由与播放列表上下文。 */
        const val CLOUD_DRIVE_ID: Long = Long.MIN_VALUE
        const val CLOUD_DRIVE_RESOURCE_ID: String = "cloud:self"

        fun cloudDrive(name: String, creatorName: String? = null): PlaylistSummary = PlaylistSummary(
            id = CLOUD_DRIVE_ID,
            name = name,
            coverUrl = null,
            trackCount = 0,
            creatorName = creatorName,
            resourceId = CLOUD_DRIVE_RESOURCE_ID,
            kind = PlaylistKind.CLOUD_DRIVE,
        )
    }
}

val PlaylistSummary.isRemote: Boolean
    get() = kind == PlaylistKind.REMOTE && id >= 0L && resourceId.isNotBlank()

val PlaylistSummary.isCloudDrive: Boolean get() = kind == PlaylistKind.CLOUD_DRIVE

/**
 * 歌单详情（含完整曲目）。
 */
data class PlaylistDetail(
    val summary: PlaylistSummary,
    val tracks: List<TrackSummary>,
    val description: String?,
) : cp.player.core.util.JavaSerializable

/**
 * 歌单曲目分页结果。
 *
 * [hasMore] 取服务端布尔（`more` / `hasMore`），服务端未给出时默认 false；
 * 调用方可结合 `tracks.size >= limit` 兜底判断。
 */
data class PlaylistTracksPage(
    val tracks: List<TrackSummary>,
    val hasMore: Boolean,
    val paginationSpecified: Boolean = true,
)

/**
 * 歌手曲目分页结果（`getArtistTracks` 包装）。
 *
 * 与 [PlaylistTracksPage] 对称：保留 `hasMore` 与 [paginationSpecified]，
 * 上游未显式返回 `more` 时按满页兜底，避免停在第 50 首热门歌曲。
 */
data class ArtistTracksPage(
    val tracks: List<TrackSummary>,
    val total: Long? = null,
    val hasMore: Boolean = false,
    val paginationSpecified: Boolean = true,
) : cp.player.core.util.JavaSerializable

/**
 * 歌手专辑分页结果（`getArtistAlbums` 包装）。
 *
 * 保留 `hasMore` 与 [paginationSpecified]，支持分页加载 50 张以上的专辑。
 */
data class ArtistAlbumsPage(
    val albums: List<AlbumSummary>,
    val total: Long? = null,
    val hasMore: Boolean = false,
    val paginationSpecified: Boolean = true,
) : cp.player.core.util.JavaSerializable

/**
 * 歌曲摘要（列表/队列用）。
 *
 * [artists] 是**逐个拆开的**歌手，与 [artist]（拼好的一整串）并存：
 * 合唱曲目点歌手要能进到「对的那个人」的主页，只有一串 "A / B" 是做不到的 ——
 * 整串只能「点哪都进第一个人」，或者干脆整行不可点。
 *
 * 上游只在 `ar` / `artists` **数组**里给 id，所以：
 * - 数组存在 ⇒ [artists] 与 [artist] 同源同序，可逐个跳转；
 * - 数组不存在（上游只给了 `artist` 字符串）⇒ [artists] 为空，调用方退回 [artist] 纯文本；
 * - 数组里某一条**缺 id** ⇒ 该条 `id` 为 `0L`（名字照常参与 [artist] 拼接），
 *   调用方应当把它渲染成**不可点**，而不是塞一个错误的 id 进去。
 */
data class TrackSummary(
    val id: String,
    val name: String,
    val artist: String,
    val album: String?,
    val coverUrl: String?,
    val durationMs: Long,
    val artists: List<ArtistSummary> = emptyList(),
    val mvId: Long? = null,
    val originalMediaId: String? = null,
    /** Provider-local album ID, enabling "open album" from the now-playing view. */
    val albumResourceId: String? = null,
) : cp.player.core.util.JavaSerializable

/**
 * 歌曲播放地址。
 */
data class SongUrl(
    val url: String,
    val level: String,
    val sizeBytes: Long?,
    val expireAt: Long?,
    val cookie: String? = null,
    val headers: Map<String, String>? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val qualityKey: String? = null,
    val qualityLabel: String? = null,
    /** Non-null for encrypted streams; the platform must supply a CDM. */
    val drm: DrmPlaybackInfo? = null,
)

/**
 * 跨音源搜索结果。
 */
data class SearchResult(
    val songs: List<TrackSummary>,
    val playlists: List<PlaylistSummary>,
    val artists: List<ArtistSummary>,
    val albums: List<AlbumSummary> = emptyList(),
    val total: Long? = null,
    val hasMore: Boolean? = null,
    val videos: List<VideoSummary> = emptyList(),
    val users: List<SocialUserSummary> = emptyList(),
    val radios: List<DjRadioSummary> = emptyList(),
)

/**
 * 歌手摘要。
 */
data class ArtistSummary(
    val id: Long,
    val name: String,
    val avatarUrl: String?,
    val resourceId: String = if (id == 0L) "" else id.toString(),
) : cp.player.core.util.JavaSerializable

/**
 * 首页焦点图（`banner`）。
 *
 * [targetType] 是上游给出的跳转语义：`1` = 单曲、`10` = 专辑、`1000` = 歌单、`3000` = 外链。
 * 调用方**必须按它分支**，不能一律当歌单打开 —— 否则点「新歌首发」会拿到一个空歌单。
 * 目前可落地跳转的是 `1`（直接播放）与 `1000`（歌单详情），其余由调用方过滤掉，
 * 宁可少几张图也不要留下点了没反应的死区。
 */
data class BannerItem(
    val id: String,
    val imageUrl: String,
    val title: String,
    val targetType: Int,
    val targetId: String,
)

/**
 * 榜单摘要（`toplist`）。
 *
 * 上游榜单本身就是一种特殊歌单，[id] 可直接交给歌单详情接口读取曲目。
 */
data class RankingSummary(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val updateFrequency: String?,
    val trackCount: Int,
    val resourceId: String = if (id == 0L) "" else id.toString(),
)

/**
 * 专辑摘要（`album/new` 新碟上架 / 搜索专辑 / 歌手专辑）。
 */
data class AlbumSummary(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val artistName: String?,
    val trackCount: Int,
    /** 发行时间（毫秒）。上游字段名 `publishTime`，缺失时为 null。 */
    val publishTimeMs: Long? = null,
    /** 专辑艺术家 id，用于从专辑反跳歌手。上游可能在 `artist.id` / `artists[0].id`。 */
    val artistId: Long? = null,
    val resourceId: String = if (id == 0L) "" else id.toString(),
    val artistResourceId: String? = artistId?.toString(),
) : cp.player.core.util.JavaSerializable

/**
 * 专辑详情（`album`）。
 *
 * [tracks] 是专辑的完整曲目；`songs` 既可能挂在 `album.songs` 下，
 * 也可能与 `album` 平级，解析层两种都取。
 */
data class AlbumDetail(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val artistName: String?,
    val artistId: Long?,
    val publishTimeMs: Long?,
    val company: String?,
    val description: String?,
    val tracks: List<TrackSummary>,
    val resourceId: String = if (id == 0L) "" else id.toString(),
    val artistResourceId: String? = artistId?.toString(),
) : cp.player.core.util.JavaSerializable

/**
 * 歌手资料（`artist/detail` 的 `data.artist`）。
 *
 * [followeds] 取自 `data.user.followeds`（歌手的粉丝数），歌手对象本身没有这个字段。
 */
data class ArtistProfile(
    val id: Long,
    val name: String,
    val avatarUrl: String?,
    val briefDesc: String?,
    val alias: List<String>,
    val albumSize: Int,
    val musicSize: Int,
    val followeds: Int,
    val resourceId: String = if (id == 0L) "" else id.toString(),
) : cp.player.core.util.JavaSerializable

/**
 * 歌曲详情信息弹窗（`song/detail` 顶层 `songs[0]` + `privileges[0]`）。
 *
 * [publishTimeMs] / [commentCount] / [mvId] / [maxBitrate] / [fee] 是**可选**字段：
 * 上游缺失（或为 0/负值）时为 null，调用方不显示对应行，而不是显示 0。
 * [fee] 的取值语义：0=免费, 1=VIP, 4=购买专辑, 8=低音质免费。
 */
data class SongDetailInfo(
    val songId: String,
    val name: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val publishTimeMs: Long? = null,
    val commentCount: Long? = null,
    val mvId: Long? = null,
    val maxBitrate: Int? = null,
    val fee: Int? = null,
    /** Provider-reported style/mood tags; empty when the provider has none or does not support tags. */
    val tags: List<TrackTag> = emptyList(),
)

/**
 * 主页身份：一个人可以同时是平台用户与音乐人，两者不是互斥分类。
 *
 * - [USER]：有账号资料（昵称 / 关注 / 粉丝 / 公开歌单），可以发私信；
 * - [ARTIST]：有艺人目录（专辑 / 热门歌曲）。
 *
 * 同一个人在上游可能两边都返回数据（如网易云音乐人账号），也可能只有一边 ——
 * 调用方应双路探测后合并，而不是命中一边就短路。
 */
enum class ProfileRole {
    USER,
    ARTIST,
}

/**
 * 用户主页 / 音乐人主页的**统一**数据包。
 *
 * 身份用 [roles] 集合表达而非单布尔：同时是用户与音乐人的账号
 * （`roles = {USER, ARTIST}`）应同时展示艺人内容（专辑 / 热门歌曲）与用户内容（歌单）。
 * 上游 `user/detail` 与 `artist/detail` 用同一段数值范围、指向不同实体：
 * 同一个数值在两边可能各有数据，也可能互不对应；真实艺人 id 与账号 userId
 * 还经常不是同一个数（消息入口带来的就是 userId，搜索/播放器带来的才是 artistId）。
 * 仓库层先按打开的 id 双路探测，再做「同 id 校验 + 按名搜索」的跨 id 解析，
 * 把各侧真实 id 写进 [userResourceId] / [artistResourceId]，内容统一按真实 id 拉，
 * 不把「数值恰好撞上」当成同一个人。
 */
data class ProfileBundle(
    val uid: Long,
    /** 已确认存在的身份集合；可同时含 [ProfileRole.USER] 与 [ProfileRole.ARTIST]。 */
    val roles: Set<ProfileRole> = emptySet(),
    val nickname: String,
    val avatarUrl: String?,
    val signature: String?,
    /** 音乐人专辑数；无音乐人身份时为 0。 */
    val albumCount: Int = 0,
    /** 用户公开歌单数；无用户身份时为 0。 */
    val playlistCount: Int = 0,
    /** 关注数（无用户身份时为 0）。 */
    val follows: Int,
    /** 粉丝数。 */
    val followeds: Int,
    val playlists: List<PlaylistSummary> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val songs: List<TrackSummary> = emptyList(),
    val resourceId: String = if (uid == 0L) "" else uid.toString(),
    /**
     * 跨 id 解析后确认的用户侧 id（账号 userId 的 canonical resourceId）。
     * 路由被艺人 id 打开、但关联账号 id 不同时才非空且与 [resourceId] 不同；
     * 纯用户打开或同 id 双身份时为 null，调用方回落 [resourceId]。
     */
    val userResourceId: String? = null,
    /**
     * 跨 id 解析后确认的艺人侧 id。同理，路由被 userId 打开（如消息页点对方头像）、
     * 却解析出另一个 artistId 时才非空且与 [resourceId] 不同。
     */
    val artistResourceId: String? = null,
    /** 音乐人总曲目数（来自 `ArtistProfile.musicSize` 或曲目分页 `total`）；未知时为 0。 */
    val songCount: Int = 0,
    val albumsHasMore: Boolean = false,
    val albumsPaginationSpecified: Boolean = false,
    val albumsNextOffset: Int = albums.size,
    val songsHasMore: Boolean = false,
    val songsPaginationSpecified: Boolean = false,
    val songsNextOffset: Int = songs.size,
) : cp.player.core.util.JavaSerializable {
    val isArtist: Boolean get() = ProfileRole.ARTIST in roles
    val isUser: Boolean get() = ProfileRole.USER in roles

    /** 实际可收发私信/查歌单的 userId resourceId。 */
    val resolvedUserResourceId: String get() = userResourceId?.takeIf { it.isNotBlank() } ?: resourceId

    /** 实际可拉专辑/热门歌曲的 artistId resourceId。 */
    val resolvedArtistResourceId: String get() = artistResourceId?.takeIf { it.isNotBlank() } ?: resourceId
}

/**
 * 曲风 / 风格标签（provider 目录，带可选父子层级）。
 *
 * [id] 是 provider 本地的不透明标识，只用于 [getStyleTracks] 请求，**不是** CPMediaId；
 * [parentId] 非空表示这是某个顶层分组下的子标签（如「流行」→「K-Pop」）。
 */
data class StyleTag(
    val id: String,
    val name: String,
    val englishName: String? = null,
    val parentId: String? = null,
    val level: Int = 1,
) : cp.player.core.util.JavaSerializable

/** 某风格标签下的曲目分页；[nextCursor] 原样回传给下一次请求。 */
data class StyleTracksPage(
    val tracks: List<TrackSummary>,
    val total: Long? = null,
    val hasMore: Boolean = false,
    val nextCursor: String? = null,
)

/**
 * 曲目标签（风格 / 情绪等）。
 *
 * [category] 取 [CATEGORY_STYLE] / [CATEGORY_MOOD] 或 provider 自定义值；[tagId] 可回链到
 * [StyleTag]（不保证存在）。
 */
data class TrackTag(
    val name: String,
    val category: String,
    val tagId: String? = null,
) : cp.player.core.util.JavaSerializable {
    companion object {
        const val CATEGORY_STYLE = "style"
        const val CATEGORY_MOOD = "mood"
    }
}
