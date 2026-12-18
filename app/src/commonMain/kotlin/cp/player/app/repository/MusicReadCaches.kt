package cp.player.app.repository

import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.BannerItem
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.ProfileBundle
import cp.player.core.music.RankingSummary
import cp.player.core.music.SearchResult
import cp.player.core.music.StyleTag
import cp.player.core.music.StyleTracksPage
import cp.player.core.music.TrackSummary
import cp.player.core.music.TrackTag
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

data class HotSearch(
    val keyword: String,
    val description: String = "",
)

/**
 * Application-lifetime caches for read-only screens. Kept outside [MusicRepository] because
 * AppModel exposes a lightweight repository wrapper on each access; screen data must survive
 * those wrapper instances. Account/session identity is part of every key.
 */
internal object MusicReadCaches {
    val scope = CoroutineScope(SupervisorJob() + PlatformDispatchers.IO)
    private const val FRESH = 60_000L
    private const val STALE = 10 * 60_000L

    // 收紧应用级 SWR 缓存条目上限，配合 Native Image -Xmx100m 压低老年代存活集。
    val tracks = SwrCache<List<TrackSummary>>(FRESH, STALE, maxEntries = 24)
    val playlists = SwrCache<List<PlaylistSummary>>(FRESH, STALE, maxEntries = 24)
    val banners = SwrCache<List<BannerItem>>(FRESH, STALE, maxEntries = 8)
    val rankings = SwrCache<List<RankingSummary>>(FRESH, STALE, maxEntries = 8)
    val albums = SwrCache<List<AlbumSummary>>(FRESH, STALE, maxEntries = 16)
    val artists = SwrCache<List<ArtistSummary>>(FRESH, STALE, maxEntries = 16)
    val searches = SwrCache<SearchResult>(15_000L, 5 * 60_000L, maxEntries = 32)
    val similarSongs = SwrCache<List<TrackSummary>>(60_000L, 15 * 60_000L, maxEntries = 16)
    val profiles = SwrCache<ProfileBundle>(30_000L, 5 * 60_000L, maxEntries = 24)
    // 曲风目录几乎不变：fresh 10 分钟、stale 24 小时，靠用户显式刷新才重拉。
    val styleTags = SwrCache<List<StyleTag>>(10 * 60_000L, 24 * 60 * 60_000L, maxEntries = 4)
    val styleTracks = SwrCache<StyleTracksPage>(60_000L, 15 * 60_000L, maxEntries = 24)
    // 空列表也是有效结论（「这首歌没有标签」），同样缓存，避免每次打开信息弹窗都打上游。
    val trackTags = SwrCache<List<TrackTag>>(5 * 60_000L, 60 * 60_000L, maxEntries = 96)

    suspend fun trimForLowMemory() {
        tracks.trimTo(4)
        playlists.trimTo(4)
        banners.trimTo(2)
        rankings.trimTo(2)
        albums.trimTo(4)
        artists.trimTo(4)
        searches.trimTo(4)
        similarSongs.trimTo(2)
        profiles.trimTo(4)
        styleTags.trimTo(1)
        styleTracks.trimTo(6)
        trackTags.trimTo(16)
    }
}

/**
 * 音乐仓储环境上下文。
 *
 * 将对前端全局单例（如 [cp.player.app.AppModel]）的硬依赖解耦为抽象接口，
 * 使 [MusicRepository] 可以独立实例化、独立单测，并可以在非 Compose / 纯后端环境下运行。
 */
interface MusicRepositoryContext {
    fun activeProviderId(): String
    fun activeUid(providerId: String): String? = null
    fun currentUserId(): String? = null
    fun sourceGeneration(): Int = 0
    fun accountGeneration(): Int = 0
    fun cookieRevision(providerId: String): Long = 0L
    fun notifyPlaylistChanged(playlistId: String) {}
    fun notifyAlbumFavoriteResourceChanged(albumId: String) {}
}

/** Reuses the cache-owning repository while the application music source remains the same instance. */
internal class MusicRepositoryProvider(
    private val source: () -> cp.player.core.music.UnifiedMusicSource,
) {
    private val lock = Any()
    private var currentSource: cp.player.core.music.UnifiedMusicSource? = null
    private var currentRepository: MusicRepository? = null

    fun get(): MusicRepository = platformSynchronized(lock) {
        val activeSource = source()
        if (currentRepository == null || currentSource !== activeSource) {
            currentSource = activeSource
            currentRepository = MusicRepository(activeSource)
        }
        currentRepository!!
    }
}

/**
 * 搜索类型（UI 侧语义化常量）。
 *
 * 与上游 `cloudsearch` 的 `type` 取值一致，但 UI 只认这里（边界规则见 docs/dev/ARCHITECTURE.md §3.2）。
 */
object SearchType {
    const val SONG = 1
    const val ALBUM = 10
    const val ARTIST = 100
    const val PLAYLIST = 1000
}
