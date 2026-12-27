package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.UiEvents
import cp.player.core.media.LocalMediaItem
import cp.player.core.media.MediaType
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.QueueItem
import kotlinx.coroutines.launch

/**
 * 标准化的「歌曲」右键菜单 / 动作契约：把各页面共同的动作集合
 * （播放 / 收藏 / 加入队列 / 下载 / 添加到歌单 / 分享 / 歌曲信息）收成一份，
 * 页面只声明自己**有**的动作，缺省为 null 的动作不出现在菜单 / 动作弹层里。
 * 顺序与 [SongOptionsSheet] 的动作瓦片保持一致，用户在两处之间切换
 * 不需要重新找位置。
 */
data class SongMenuActions(
    val onPlay: (() -> Unit)? = null,
    val onPlayMv: (() -> Unit)? = null,
    val isFavorite: Boolean = false,
    val onToggleFavorite: (() -> Unit)? = null,
    val favoriteLabel: String? = null,
    val onAddToQueue: (() -> Unit)? = null,
    /** 「下一首播放」：插到当前曲目之后（电台/长队列里追加到末尾基本听不到）。 */
    val onPlayNext: (() -> Unit)? = null,
    val isDownloaded: Boolean = false,
    val onDownload: (() -> Unit)? = null,
    /** 添加到云端歌单（或通用歌单） */
    val onAddToPlaylist: (() -> Unit)? = null,
    /** 添加到本地自定义歌单（纯本地或本地曲库场景） */
    val onAddToLocalPlaylist: (() -> Unit)? = null,
    /** 在文件管理器中定位并打开 */
    val onOpenInFileManager: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onShowInfo: (() -> Unit)? = null,
    /** 编辑歌曲信息 / 搜索网络一键替换 / 外部编辑器 Lyrico。 */
    val onEditMetadata: (() -> Unit)? = null,
    /** 从队列移除（仅队列场景）。 */
    val onRemoveFromQueue: (() -> Unit)? = null,
    /** 从歌单移除（歌单场景）。 */
    val onRemoveFromPlaylist: (() -> Unit)? = null,
    /** 从本地曲库移除（不删磁盘文件）。 */
    val onRemoveFromLibrary: (() -> Unit)? = null,
    /** 删除操作（云盘删除 / 彻底删除本地文件 / 删除下载记录等）。 */
    val onDelete: (() -> Unit)? = null,
    val deleteLabel: String? = null,
    val onDislike: (() -> Unit)? = null,
)

/**
 * 把播放队列项 [QueueItem] 统一映射为 [TrackSummary]。
 *
 * 队列项、私人 FM 与「从播放队列添加到歌单」共用这一份映射，避免各地各自手写后在
 * `originalMediaId` / 裸 id 归一化上出现分歧。
 */
fun QueueItem.toTrackSummary(preserveMediaId: Boolean = false): TrackSummary {
    val rawId = CPMediaId.toRawResourceId(mediaId).ifBlank { mediaId }
    val cloudOriginal = mediaId.takeIf { !preserveMediaId && it.contains("://") && !CPMediaId.isLocal(it) }
    return TrackSummary(
        id = if (preserveMediaId) mediaId else rawId,
        name = title,
        artist = artist,
        album = album,
        coverUrl = coverUrl,
        durationMs = durationMs,
        originalMediaId = cloudOriginal,
    )
}

/** 过滤占位的无效队列项后映射为 [TrackSummary]；有效曲目返回非空。 */
fun QueueItem.toTrackSummaryOrNull(preserveMediaId: Boolean = true): TrackSummary? {
    if (title.isBlank() || (title == "加载中…" && artist.isBlank() && durationMs <= 0L)) {
        return null
    }
    return toTrackSummary(preserveMediaId = preserveMediaId)
}

/** 构造本地媒体条目的标准 `local://{audio|video}/{path}` 媒体标识。 */
fun LocalMediaItem.mediaUri(): String =
    if (mediaType == MediaType.VIDEO) "local://video/$path" else "local://audio/$path"

/** 把本地媒体条目 [LocalMediaItem] 统一映射为 [TrackSummary]，确保 `id` 与 `originalMediaId` 完整保留。 */
fun LocalMediaItem.toTrackSummary(unknownArtist: String = ""): TrackSummary = TrackSummary(
    id = mediaUri(),
    name = title,
    artist = artist?.takeIf { it.isNotBlank() } ?: unknownArtist,
    album = album,
    coverUrl = coverUri,
    durationMs = durationMs,
    originalMediaId = originalMediaId,
)

/**
 * 为标准在线 / 混合歌曲构造统一的 [SongMenuActions]。
 *
 * 收口收藏态、下载态、入队/下一首、
 * MV 跳转、分享文案与详情回调，供 [SongItem] 右键菜单、左右滑动与 [SongOptionsSheet] 共用。
 */
@Composable
fun rememberTrackMenuActions(
    track: TrackSummary,
    onPlay: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    onEditMetadata: (() -> Unit)? = null,
    providerId: String? = null,
    onToggleFavorite: (() -> Unit)? = null,
    favoriteLabel: String? = null,
    onAddToQueue: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    deleteLabel: String? = null,
    onDislike: (() -> Unit)? = null,
): SongMenuActions {
    // 预览没有播放后端，仅接上预览调用方显式传入的动作。
    if (LocalInspectionMode.current) {
        return SongMenuActions(
            onPlay = onPlay, onAddToPlaylist = onAddToPlaylist, onShowInfo = onShowInfo,
            onEditMetadata = onEditMetadata, onToggleFavorite = onToggleFavorite,
            favoriteLabel = favoriteLabel, onAddToQueue = onAddToQueue, onPlayNext = onPlayNext,
            onDownload = onDownload, onShare = onShare, onRemoveFromPlaylist = onRemoveFromPlaylist,
            onRemoveFromLibrary = onRemoveFromLibrary, onDelete = onDelete, deleteLabel = deleteLabel,
            onDislike = onDislike,
        )
    }
    val s = cpStrings()
    val scope = rememberCoroutineScope()
    val navigator = LocalAppNavigator.current
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val mediaId = AppModel.toMediaId(track.id, providerId)
    val isLocal = CPMediaId.isLocal(mediaId)
    val cloudMediaId = track.originalMediaId ?: mediaId.takeUnless { isLocal }
    val rawFavId = cloudMediaId?.let { CPMediaId.toRawResourceId(it) }
    val isFavorite = rawFavId != null && rawFavId in likedIds
    val resolvedDownloadId = cloudMediaId ?: track.id
    val downloaded = isLocal || AppModel.isDownloaded(resolvedDownloadId)

    val queue: () -> Unit = {
        scope.launch {
            AppModel.playback.addToQueue(mediaId)
            UiEvents.notify(s.library.queuedToPlay)
        }
    }
    val playNext: () -> Unit = {
        scope.launch {
            AppModel.playback.addNextToQueue(mediaId)
            UiEvents.notify(s.library.playNext)
        }
    }
    return SongMenuActions(
        onPlay = onPlay,
        onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
            { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, providerId, track.id), title = "${track.name} - MV")) }
        },
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite ?: cloudMediaId?.let { targetMediaId ->
            {
                val target = !isFavorite
                scope.launch {
                    AppModel.playback.toggleFavoriteFor(targetMediaId)
                    UiEvents.notify(s.downloads.favoriteCloudDone(target))
                }
            }
        },
        favoriteLabel = favoriteLabel,
        onAddToQueue = onAddToQueue ?: queue,
        onPlayNext = onPlayNext ?: playNext,
        isDownloaded = downloaded,
        onDownload = onDownload ?: if (!isLocal) {
            { AppModel.downloadTrack(track) }
        } else {
            null
        },
        onAddToPlaylist = onAddToPlaylist,
        onShare = onShare ?: { shareText(songShareText(track)) },
        onShowInfo = onShowInfo,
        onEditMetadata = onEditMetadata,
        onRemoveFromPlaylist = onRemoveFromPlaylist,
        onRemoveFromLibrary = onRemoveFromLibrary,
        onDelete = onDelete,
        deleteLabel = deleteLabel,
        onDislike = onDislike,
    )
}

/**
 * 按 [SongOptionsSheet] 的动线顺序构建右键菜单项；没有可用动作时返回空列表。
 *
 * **标了 `@Composable`**：菜单标签要随语言切换，而调用点全在组合上下文里
 * （右键菜单、更多弹层）。标 @Composable 就能直接读 `cpStrings()`，
 * 12 个调用点一个都不用改签名。
 *
 * ## 分组（与 [SongOptionsSheet] 的三段结构对齐）
 *
 * 菜单项之间插入 [CpContextMenuSeparator] 分隔，面板按分组渲染
 * （`CpContextMenu` 的 `splitContextMenuGroups`）：播放类 → 收藏 / 入队 / 下载 /
 * 加入歌单 → 分享 / 打开文件夹 / 信息 → 不喜欢 / 移除 / 删除（危险区）。
 * 分隔线只在「前后两组都非空」时才插入，避免菜单首尾出现空分组。
 */
@Composable
fun songContextMenuItems(actions: SongMenuActions): List<CpContextMenuItem> {
    val s = cpStrings()
    return buildList {
        // —— 播放组：立刻能听到的动作放最上面 ——
        actions.onPlay?.let {
            add(CpContextMenuItem(s.library.play, Icons.Filled.PlayArrow, it))
        }
        actions.onPlayMv?.let {
            add(CpContextMenuItem(s.contextMenu.playMv, Icons.Filled.SmartDisplay, it))
        }
        actions.onRemoveFromQueue?.let {
            add(CpContextMenuItem(s.player.removeFromQueue, Icons.Filled.Close, it, danger = true))
        }
        // —— 收藏 / 入队 / 下载 / 加入歌单组 ——
        if (size > 0 && (actions.onToggleFavorite != null || actions.onAddToQueue != null ||
                actions.onPlayNext != null || actions.onDownload != null ||
                actions.onAddToPlaylist != null || actions.onAddToLocalPlaylist != null)
        ) {
            add(CpContextMenuSeparator)
        }
        if (actions.onToggleFavorite != null) {
            val label = actions.favoriteLabel ?: if (actions.isFavorite) s.player.unfavoriteTrack else s.player.favoriteTrack
            add(
                CpContextMenuItem(
                    label,
                    if (actions.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    actions.onToggleFavorite,
                )
            )
        }
        actions.onAddToQueue?.let {
            add(CpContextMenuItem(s.library.addToQueue, Icons.AutoMirrored.Filled.QueueMusic, it))
        }
        actions.onPlayNext?.let {
            add(CpContextMenuItem(s.library.playNext, Icons.Filled.SkipNext, it))
        }
        if (actions.onDownload != null) {
            add(
                CpContextMenuItem(
                    if (actions.isDownloaded) s.player.downloaded else s.player.download,
                    if (actions.isDownloaded) Icons.Filled.DownloadDone else Icons.Filled.Download,
                    actions.onDownload,
                    enabled = !actions.isDownloaded,
                )
            )
        }
        actions.onAddToPlaylist?.let {
            add(CpContextMenuItem(s.player.addToPlaylist, Icons.AutoMirrored.Filled.PlaylistAdd, it))
        }
        actions.onAddToLocalPlaylist?.let {
            add(CpContextMenuItem(s.contextMenu.addToLocalPlaylist, Icons.AutoMirrored.Filled.PlaylistAdd, it))
        }
        // —— 分享 / 定位 / 信息组 ——
        if (size > 0 && (actions.onShare != null || actions.onOpenInFileManager != null ||
                actions.onShowInfo != null || actions.onEditMetadata != null)
        ) {
            add(CpContextMenuSeparator)
        }
        actions.onShare?.let {
            add(CpContextMenuItem(s.player.share, Icons.Filled.Share, it))
        }
        actions.onOpenInFileManager?.let {
            add(CpContextMenuItem(s.contextMenu.openInFileManager, Icons.Filled.FolderOpen, it))
        }
        actions.onShowInfo?.let {
            add(CpContextMenuItem(s.player.songInfo, Icons.Filled.Info, it))
        }
        actions.onEditMetadata?.let {
            add(CpContextMenuItem(s.contextMenu.editSongInfo, Icons.Filled.Edit, it))
        }
        // —— 尾组：不喜欢 / 移除 / 删除（与"立刻能听到"相反的收尾动作） ——
        if (size > 0 && (actions.onDislike != null || actions.onRemoveFromPlaylist != null ||
                actions.onRemoveFromLibrary != null || actions.onDelete != null)
        ) {
            add(CpContextMenuSeparator)
        }
        actions.onDislike?.let {
            add(CpContextMenuItem(s.player.dislike, Icons.Filled.ThumbDown, it))
        }
        actions.onRemoveFromPlaylist?.let {
            add(CpContextMenuItem(s.library.removeFromPlaylist, Icons.Filled.Delete, it, danger = true))
        }
        actions.onRemoveFromLibrary?.let {
            add(CpContextMenuItem(s.downloads.removeFromLibrary, Icons.Filled.Close, it, danger = true))
        }
        actions.onDelete?.let {
            add(CpContextMenuItem(actions.deleteLabel ?: s.library.removeFromCloud, Icons.Filled.Delete, it, danger = true))
        }
    }
}

/**
 * 歌曲分享文案（桌面端落入剪贴板）。链接形状与 [SongOptionsSheet] /
 * [PlayerMoreBottomSheet] 既有实现一致，均指向网易云页面。
 */
fun songShareText(track: TrackSummary): String {
    val rawId = CPMediaId.toRawResourceId(track.originalMediaId ?: track.id).ifBlank { track.id }
    return "「${track.name}」 https://music.163.com/#/song?id=$rawId"
}

/** 歌单分享文案（桌面端落入剪贴板）。 */
fun playlistShareText(playlistId: Any?, playlistName: String): String =
    "「$playlistName」 https://music.163.com/#/playlist?id=$playlistId"

/**
 * 标准化的「歌单」右键菜单构建器 —— [SongMenuActions] 的歌单版。
 *
 * ## 为什么需要它
 *
 * 「歌单的更多操作」原先在四个地方各写了一遍：侧栏（`MainScreen.playlistMenu`）、
 * 我喜欢的音乐入口、歌单详情页左栏、以及本轮修复前的**搜索页 / 用户主页**（那两处更彻底，
 * 直接是 `onOptionsClick = {}` —— 按钮画得出来、点下去什么都没有）。
 * 四份实现的动作集合与可见性规则已经漂了：侧栏把「删除歌单 / 取消收藏」做成一项、
 * 详情页拆成两项。提到这里之后各页只声明自己**有**的动作，缺省为 null 的不出现。
 *
 * ## 可见性规则（与 [PlaylistOptionsSheet] 的瓦片一致，别再各写一套）
 *
 * - 本地虚拟歌单（id ≤ 0）没有服务端实体：分享 / 收藏 / 删除的链接与接口都无效，
 *   调用方**不要**调本函数（详情页直接判 `isLocalPlaylist` 返回 null）。
 * - [isOwner] 才谈得上「删除歌单」；收藏来的只能「取消收藏」。
 * - 动作顺序与 [PlaylistOptionsSheet] 的瓦片顺序对齐（播放 → 分享 → 删除/收藏 → 队列），
 *   用户在两处之间切换不用重新找位置。
 */
data class PlaylistMenuActions(
    val isOwner: Boolean,
    val isFavorite: Boolean = false,
    val onRefresh: (() -> Unit)? = null,
    val onPlay: (() -> Unit)? = null,
    val onAddToQueue: (() -> Unit)? = null,
    val onDownload: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onToggleFavorite: (() -> Unit)? = null,
    val onRename: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
)

/** 按 [PlaylistOptionsSheet] 的瓦片顺序构建右键菜单项。同样标 `@Composable` 以读语言。 */
@Composable
fun playlistContextMenuItems(actions: PlaylistMenuActions): List<CpContextMenuItem> {
    val s = cpStrings()
    return buildList {
        actions.onRefresh?.let {
            add(CpContextMenuItem(s.contextMenu.refreshPlaylist, Icons.Filled.Refresh, it))
        }
        actions.onPlay?.let {
            add(CpContextMenuItem(s.library.playAll, Icons.Filled.PlayArrow, it))
        }
        actions.onAddToQueue?.let {
            add(CpContextMenuItem(s.library.addToQueue, Icons.AutoMirrored.Filled.QueueMusic, it))
        }
        actions.onDownload?.let {
            add(CpContextMenuItem(s.library.downloadAll, Icons.Filled.Download, it))
        }
        if (size > 0 && (actions.onShare != null || actions.onToggleFavorite != null ||
                actions.onRename != null || actions.onDelete != null)
        ) {
            add(CpContextMenuSeparator)
        }
        actions.onShare?.let {
            add(CpContextMenuItem(s.library.sharePlaylist, Icons.Filled.Share, it))
        }
        // 收藏与删除是互斥的一对：owner 才有「删除歌单」，其余只能「取消收藏」。
        if (!actions.isOwner && actions.onToggleFavorite != null) {
            add(
                CpContextMenuItem(
                    if (actions.isFavorite) s.library.unfavoritePlaylist else s.library.favoritePlaylist,
                    if (actions.isFavorite) Icons.Filled.BookmarkRemove else Icons.Filled.BookmarkAdd,
                    actions.onToggleFavorite,
                )
            )
        }
        if (actions.isOwner && actions.onRename != null) {
            add(CpContextMenuItem(s.library.renamePlaylist, Icons.Filled.Edit, actions.onRename))
        }
        if (actions.isOwner && actions.onDelete != null) {
            add(CpContextMenuItem(s.library.deletePlaylist, Icons.Filled.Delete, actions.onDelete, danger = true))
        }
    }
}

/** 专辑分享文案（桌面端落入剪贴板）。 */
fun albumShareText(albumId: Any?, albumName: String): String {
    val rawId = albumId?.toString()?.let { CPMediaId.toRawResourceId(it).ifBlank { it } } ?: ""
    return "「$albumName」 https://music.163.com/#/album?id=$rawId"
}

/** 歌手分享文案（桌面端落入剪贴板）。 */
fun artistShareText(artistId: Any?, artistName: String): String {
    val rawId = artistId?.toString()?.let { CPMediaId.toRawResourceId(it).ifBlank { it } } ?: ""
    return "「$artistName」 https://music.163.com/#/artist?id=$rawId"
}

/**
 * 标准化的「专辑」右键菜单 / 更多动作契约，供 [AlbumItem] 与 [AlbumOptionsSheet] 共用。
 */
data class AlbumMenuActions(
    val isFavorite: Boolean = false,
    val onPlay: (() -> Unit)? = null,
    val onPlayNext: (() -> Unit)? = null,
    val onAddToQueue: (() -> Unit)? = null,
    val onDownload: (() -> Unit)? = null,
    val onOpenArtist: (() -> Unit)? = null,
    val onToggleFavorite: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
)

/** 按 [AlbumOptionsSheet] 的动线顺序构建专辑右键 / 更多菜单项。 */
@Composable
fun albumContextMenuItems(actions: AlbumMenuActions): List<CpContextMenuItem> {
    val s = cpStrings()
    return buildList {
        actions.onPlay?.let {
            add(CpContextMenuItem(s.library.playAll, Icons.Filled.PlayArrow, it))
        }
        actions.onPlayNext?.let {
            add(CpContextMenuItem(s.contextMenu.playNext, Icons.Filled.SkipNext, it))
        }
        actions.onAddToQueue?.let {
            add(CpContextMenuItem(s.library.addToQueue, Icons.AutoMirrored.Filled.QueueMusic, it))
        }
        actions.onDownload?.let {
            add(CpContextMenuItem(s.library.downloadAll, Icons.Filled.Download, it))
        }
        if (size > 0 && (actions.onOpenArtist != null || actions.onToggleFavorite != null || actions.onShare != null)) {
            add(CpContextMenuSeparator)
        }
        actions.onOpenArtist?.let {
            add(CpContextMenuItem(s.contextMenu.viewArtist, Icons.Filled.Person, it))
        }
        actions.onToggleFavorite?.let {
            add(
                CpContextMenuItem(
                    if (actions.isFavorite) s.album.unfavoriteAlbumAction else s.album.favoriteAlbum,
                    if (actions.isFavorite) Icons.Filled.BookmarkRemove else Icons.Filled.BookmarkAdd,
                    it,
                )
            )
        }
        actions.onShare?.let {
            add(CpContextMenuItem(s.contextMenu.shareAlbum, Icons.Filled.Share, it))
        }
    }
}

/**
 * 标准化的「歌手」右键菜单 / 更多动作契约，供 [ArtistItem] 与 [ArtistOptionsSheet] 共用。
 */
data class ArtistMenuActions(
    val onPlay: (() -> Unit)? = null,
    val onPlayNext: (() -> Unit)? = null,
    val onAddToQueue: (() -> Unit)? = null,
    val onDownload: (() -> Unit)? = null,
    val onOpenProfile: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
)

/** 按 [ArtistOptionsSheet] 的动线顺序构建歌手右键 / 更多菜单项。 */
@Composable
fun artistContextMenuItems(actions: ArtistMenuActions): List<CpContextMenuItem> {
    val s = cpStrings()
    return buildList {
        actions.onPlay?.let {
            add(CpContextMenuItem(s.contextMenu.playTopSongs, Icons.Filled.PlayArrow, it))
        }
        actions.onPlayNext?.let {
            add(CpContextMenuItem(s.contextMenu.playNext, Icons.Filled.SkipNext, it))
        }
        actions.onAddToQueue?.let {
            add(CpContextMenuItem(s.library.addToQueue, Icons.AutoMirrored.Filled.QueueMusic, it))
        }
        actions.onDownload?.let {
            add(CpContextMenuItem(s.contextMenu.downloadTopSongs, Icons.Filled.Download, it))
        }
        if (size > 0 && (actions.onOpenProfile != null || actions.onShare != null)) {
            add(CpContextMenuSeparator)
        }
        actions.onOpenProfile?.let {
            add(CpContextMenuItem(s.contextMenu.viewArtistProfile, Icons.Filled.Person, it))
        }
        actions.onShare?.let {
            add(CpContextMenuItem(s.contextMenu.shareArtist, Icons.Filled.Share, it))
        }
    }
}

/** 列表行尾「更多」圆形按钮，桌面端走锚定下拉菜单，移动端可切到底部弹层。 */
@Composable
internal fun RowMoreOptionsButton(
    menuItems: List<CpContextMenuItem>?,
    useAnchoredMenu: Boolean,
    onOptionsClick: (() -> Unit)?,
    containerColor: Color = cpNestedSurface(),
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentDescription: String = cpStrings().contextMenu.moreActions,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    CpAnchoredMenu(
        expanded = menuExpanded,
        onDismiss = { menuExpanded = false },
        items = menuItems,
    ) {
        IconButton(
            onClick = {
                if (useAnchoredMenu) menuExpanded = true else onOptionsClick?.invoke()
            },
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = containerColor,
            ),
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.Rounded.MoreVert,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 桌面端列表行封面悬停播放遮罩。 */
@Composable
internal fun BoxScope.HoverPlayOverlay(
    visible: Boolean,
    onPlay: (() -> Unit)? = null,
    contentDescription: String? = null,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(CpMotion.effectsFast()),
        exit = fadeOut(CpMotion.effectsFast()),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.44f))
                .then(if (onPlay != null) Modifier.clickable(onClick = onPlay) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** 根据菜单项是否为空决定是否包一层桌面端右键菜单。 */
@Composable
internal fun ContextMenuRowContainer(
    menuItems: List<CpContextMenuItem>?,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    if (!menuItems.isNullOrEmpty()) {
        CpContextMenu(items = menuItems, modifier = modifier) {
            content(Modifier)
        }
    } else {
        content(modifier)
    }
}
