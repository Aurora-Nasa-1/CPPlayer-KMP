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
)

/**
 * 用户主页 / 歌手主页的**统一**数据包。
 *
 * 上游 `user/detail` 与 `artist/detail` 用的是同一段数字 id 空间，但指向不同实体，
 * 且**同一个 id 在两边都可能返回数据**。因此调用方只能「先试歌手、拿到 `data.artist`
 * 才认」，否则按普通用户处理 —— 这也是旧项目 `fetchOtherUserProfile` 的做法。
 */
data class ProfileBundle(
    val uid: Long,
    val isArtist: Boolean,
    val nickname: String,
    val avatarUrl: String?,
    val signature: String?,
    /** 歌手：专辑数；用户：歌单数。 */
    val primaryCount: Int,
    /** 关注数（歌手恒为 0）。 */
    val follows: Int,
    /** 粉丝数。 */
    val followeds: Int,
    val playlists: List<PlaylistSummary> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val songs: List<TrackSummary> = emptyList(),
    val resourceId: String = if (uid == 0L) "" else uid.toString(),
) : cp.player.core.util.JavaSerializable
