package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.ParabolicFlight
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary

/** Playlist sort order shared by the playlist options sheet and screen models. */
typealias PlaylistSortType = cp.player.app.presentation.playlistdetail.PlaylistSortType

/**
 * 弹层统一边距。与设置页的 16dp、筛选区的 20dp 刻意分开：弹层内容自带圆角容器，
 * 左右 20dp 才能让封面、主胶囊、分段列表的**外缘**落在同一条竖线上。
 */
private val SheetHorizontalPadding = 20.dp

/** 头部缩略图边长。与设置列表的 60dp 接近，但弹层里要压住标题，取 72dp。 */
private val SheetHeroSize = 72.dp

/** 分段列表行高下限。图标块 36dp 加上下内边距后要留出稳定的触控高度。 */
private val SheetRowMinHeight = 58.dp

/**
 * 歌曲「更多」弹层 —— 手机端**唯一**一份。
 *
 * ## 版式（M3 Expressive）
 *
 * ```
 * 封面 + 歌名 / 歌手
 * [ 播放（主胶囊） ] [收藏] [分享]     ← 72dp 等高，主命令独占一半以上
 * ┌ 下一首播放 ┐
 * │ 添加到队列 │
 * │ 下载       │  ← 同一组 segmented list，行高 58dp、缝宽 2dp
 * │ 添加到歌单 │
 * │ 歌曲信息   │
 * └────────────┘
 * [ 移除 / 删除 ]                      ← 独立错误色组
 * ```
 *
 * 动作顺序与 [songContextMenuItems] 的桌面右键菜单逐项对齐；组内行是**同一张**
 * M3E 列表（`legacySegmentShape`），不再用每行一张独立胶囊 —— 那会让 8 个动作
 * 看起来像 5 张互不相干的卡片，滚动时边界不断打断视线。
 *
 * ## ⚠️ 八个动作全部**必填**，别再改回 `= null`
 *
 * 曾经它们都是可选的，调用方「有什么给什么」⇒ 首页只给了 6 项、歌单详情给了 8 项，
 * 于是**同一个「歌曲更多」在不同页面长得不一样**。改成必填后，任何页面想用它，
 * 就得先把分享与歌曲信息也接上 —— 漏了直接编译不过。
 */
@Composable
fun SongOptionsSheet(
    songName: String,
    artistName: String,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToQueue: () -> Unit,
    /** 「下一首播放」：插到当前曲目之后（电台 / 长队列里追加到末尾基本听不到）。 */
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onShowInfo: () -> Unit = {},
    onShare: () -> Unit = {},
    onPlayMv: (() -> Unit)? = null,
    coverUrl: String? = null,
    onAddToLocalPlaylist: (() -> Unit)? = null,
    onOpenInFileManager: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    deleteLabel: String? = null,
    onDislike: (() -> Unit)? = null,
) {
    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        SongOptionsSheetContent(
            songName = songName,
            artistName = artistName,
            isFavorite = isFavorite,
            isDownloaded = isDownloaded,
            onDismiss = onDismiss,
            onPlay = onPlay,
            onToggleFavorite = onToggleFavorite,
            onAddToQueue = onAddToQueue,
            onPlayNext = onPlayNext,
            onAddToPlaylist = onAddToPlaylist,
            onDownload = onDownload,
            onShowInfo = onShowInfo,
            onShare = onShare,
            onPlayMv = onPlayMv,
            coverUrl = coverUrl,
            onAddToLocalPlaylist = onAddToLocalPlaylist,
            onOpenInFileManager = onOpenInFileManager,
            onRemoveFromPlaylist = onRemoveFromPlaylist,
            onRemoveFromLibrary = onRemoveFromLibrary,
            onDelete = onDelete,
            deleteLabel = deleteLabel,
            onDislike = onDislike,
        )
    }
}

/**
 * 直接消费统一的 [SongMenuActions] 契约打开歌曲「更多」弹层，与桌面端右键菜单 / 列表滑动
 * 共用同一套动作能力定义，仅渲染 [actions] 中非 null 的可用动作。
 */
@Composable
fun SongOptionsSheet(
    track: TrackSummary,
    actions: SongMenuActions,
    onDismiss: () -> Unit,
) {
    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        SongOptionsSheetContent(
            songName = track.name,
            artistName = track.artist,
            isFavorite = actions.isFavorite,
            isDownloaded = actions.isDownloaded,
            onDismiss = onDismiss,
            onPlay = actions.onPlay,
            onToggleFavorite = actions.onToggleFavorite,
            favoriteLabel = actions.favoriteLabel,
            onAddToQueue = actions.onAddToQueue,
            onPlayNext = actions.onPlayNext,
            onAddToPlaylist = actions.onAddToPlaylist,
            onDownload = actions.onDownload,
            onShowInfo = actions.onShowInfo,
            onShare = actions.onShare,
            onPlayMv = actions.onPlayMv,
            coverUrl = track.coverUrl,
            onAddToLocalPlaylist = actions.onAddToLocalPlaylist,
            onOpenInFileManager = actions.onOpenInFileManager,
            onRemoveFromPlaylist = actions.onRemoveFromPlaylist,
            onRemoveFromLibrary = actions.onRemoveFromLibrary,
            onDelete = actions.onDelete,
            deleteLabel = actions.deleteLabel,
            onDislike = actions.onDislike,
        )
    }
}

@Composable
internal fun SongOptionsSheetContent(
    songName: String,
    artistName: String,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    onDismiss: () -> Unit,
    onPlay: (() -> Unit)?,
    onToggleFavorite: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    onPlayNext: (() -> Unit)?,
    onAddToPlaylist: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    onShowInfo: (() -> Unit)? = {},
    onShare: (() -> Unit)? = {},
    onPlayMv: (() -> Unit)? = null,
    coverUrl: String? = null,
    onAddToLocalPlaylist: (() -> Unit)? = null,
    onOpenInFileManager: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    deleteLabel: String? = null,
    onDislike: (() -> Unit)? = null,
    favoriteLabel: String? = null,
) {
    val s = cpStrings()
    val feedback = rememberSheetFeedback(onDismiss)
    // 弹层内部的队列/下一首动作以菜单行自身为起点抛抛物线；歌名不同就不会串到别的曲子。
    val actionSourceKey = remember(songName, artistName) {
        "source/song-sheet:$songName|$artistName"
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SheetHorizontalPadding)
                .padding(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
                SheetHeader(
                    title = songName,
                    subtitle = artistName,
                    coverUrl = coverUrl,
                    circleCover = true,
                )

                if (onPlay != null || onToggleFavorite != null || onShare != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onPlay != null) {
                            SheetHeroButton(
                                label = s.player.play,
                                icon = Icons.Filled.PlayArrow,
                                onClick = { feedback.run(s.library.play, { onPlay() }, true) },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (onToggleFavorite != null) {
                            val favLabel = favoriteLabel
                                ?: if (isFavorite) s.contextMenu.unfavorite else s.contextMenu.favorite
                            SheetIconButton(
                                icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                label = favLabel,
                                onClick = {
                                    feedback.run(
                                        if (isFavorite) s.library.unfavorited else s.library.favorited,
                                        { onToggleFavorite() },
                                        true,
                                    )
                                },
                                containerColor = if (isFavorite) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    cpSheetInnerSurface()
                                },
                                contentColor = if (isFavorite) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (onShare != null) {
                            SheetIconButton(
                                icon = Icons.Filled.Share,
                                label = s.player.share,
                                onClick = { feedback.run(s.player.share, { onShare() }, true) },
                                containerColor = cpSheetInnerSurface(),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = CircleShape,
                            )
                        }
                    }
                }

                val actionRows = buildList {
                    if (onPlayNext != null) {
                        add(
                            SheetAction(
                                label = s.contextMenu.playNext,
                                icon = Icons.Filled.SkipNext,
                                sourceKey = actionSourceKey,
                                flightKind = ParabolicFlight.Kind.PLAY_NEXT,
                                coverUrl = coverUrl,
                                onClick = { feedback.run(s.library.playNext, { onPlayNext() }, true) },
                            )
                        )
                    }
                    if (onAddToQueue != null) {
                        add(
                            SheetAction(
                                label = s.contextMenu.addToQueue,
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                sourceKey = actionSourceKey,
                                flightKind = ParabolicFlight.Kind.ADD_TO_QUEUE,
                                coverUrl = coverUrl,
                                onClick = { feedback.run(s.library.queuedToPlay, { onAddToQueue() }, true) },
                            )
                        )
                    }
                    if (onDownload != null) {
                        add(
                            SheetAction(
                                label = if (isDownloaded) s.player.downloaded else s.player.download,
                                icon = if (isDownloaded) Icons.Filled.DownloadDone else Icons.Filled.Download,
                                enabled = !isDownloaded,
                                onClick = {
                                    feedback.run(
                                        if (isDownloaded) s.player.downloaded else s.player.download,
                                        { if (!isDownloaded) onDownload() },
                                        true,
                                    )
                                },
                            )
                        )
                    }
                    if (onAddToPlaylist != null) {
                        add(
                            SheetAction(
                                label = s.contextMenu.playlist,
                                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                                onClick = { feedback.run(s.player.addToPlaylist, { onAddToPlaylist() }, true) },
                            )
                        )
                    }
                    if (onShowInfo != null) {
                        add(
                            SheetAction(
                                label = s.player.songInfo,
                                icon = Icons.Filled.Info,
                                onClick = { feedback.run(s.player.songInfo, { onShowInfo() }, true) },
                            )
                        )
                    }
                    if (onPlayMv != null) {
                        add(
                            SheetAction(
                                label = s.contextMenu.playMv,
                                icon = Icons.Filled.SmartDisplay,
                                onClick = { feedback.run(s.contextMenu.playMv, { onPlayMv() }, true) },
                            )
                        )
                    }
                    if (onAddToLocalPlaylist != null) {
                        add(
                            SheetAction(
                                label = s.contextMenu.addToLocalPlaylist,
                                icon = Icons.Filled.AddCircleOutline,
                                onClick = {
                                    feedback.run(
                                        s.contextMenu.addToLocalPlaylist,
                                        { onAddToLocalPlaylist() },
                                        true,
                                    )
                                },
                            )
                        )
                    }
                    if (onOpenInFileManager != null) {
                        add(
                            SheetAction(
                                label = s.contextMenu.openInFileManager,
                                icon = Icons.Filled.FolderOpen,
                                onClick = {
                                    feedback.run(
                                        s.contextMenu.openInFileManager,
                                        { onOpenInFileManager() },
                                        true,
                                    )
                                },
                            )
                        )
                    }
                }
                if (actionRows.isNotEmpty()) {
                    SheetActionGroup(actionRows)
                }

                val dangerRows = buildList {
                    if (onDislike != null) {
                        add(
                            SheetAction(
                                label = s.player.dislike,
                                icon = Icons.Filled.ThumbDown,
                                onClick = { feedback.run(s.player.dislike, { onDislike() }, true) },
                            )
                        )
                    }
                    val removeAction = onRemoveFromPlaylist ?: onRemoveFromLibrary
                    if (removeAction != null) {
                        val removeLabel = if (onRemoveFromPlaylist != null) {
                            s.library.removeFromPlaylist
                        } else {
                            s.contextMenu.removeFromLibrary
                        }
                        add(
                            SheetAction(
                                label = removeLabel,
                                icon = if (onRemoveFromPlaylist != null) Icons.Filled.Delete else Icons.Filled.Close,
                                danger = true,
                                onClick = { feedback.run(removeLabel, { removeAction() }, true) },
                            )
                        )
                    }
                    if (onDelete != null) {
                        val deleteText = deleteLabel ?: s.contextMenu.deleteLocalFile
                        add(
                            SheetAction(
                                label = deleteText,
                                icon = Icons.Filled.Delete,
                                danger = true,
                                onClick = { feedback.run(deleteText, { onDelete() }, true) },
                            )
                        )
                    }
                }
                if (dangerRows.isNotEmpty()) {
                    SheetActionGroup(dangerRows)
                }
            }
        }
    }
/**
 * 歌单「更多」弹层 —— 手机 / 触屏形态。
 *
 * 与 [SongOptionsSheet] 共用同一套构件：头部（封面 + 名称 + 状态徽章）、
 * 主命令行（播放 + 队列 / 分享圆钮）、分段动作组、排序组、危险动作组。
 * 桌面端的对应物是 `playlistContextMenuItems`，两边的动作集合与顺序一致。
 */
@Composable
fun PlaylistOptionsSheet(
    playlistName: String,
    isOwner: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onAddToQueue: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    /** 仅 owner 提供：打开重命名对话框。 */
    onRename: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    coverUrl: String? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    currentSort: PlaylistSortType? = null,
    onSortChange: ((PlaylistSortType) -> Unit)? = null,
    onConvertToPlaylist: (() -> Unit)? = null,
    /** 覆盖头部状态文案（云盘这类借用歌单弹层的场景）。 */
    statusOverride: String? = null,
    dailyFeedAction: CpContextMenuItem? = null,
) {
    val s = cpStrings()
    val feedback = rememberSheetFeedback(onDismiss)
    val headerSourceKey = remember(playlistName) { "source/playlist-sheet:$playlistName" }
    val statusText = statusOverride ?: when {
        isOwner -> s.contextMenu.ownedPlaylist
        onConvertToPlaylist != null ->
            if (isFavorite) s.contextMenu.convertedPlaylist else s.contextMenu.dailyRecommendation
        isFavorite -> s.contextMenu.favoritedPlaylist
        else -> s.contextMenu.publicPlaylist
    }
    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SheetHorizontalPadding)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SheetHeader(
                    title = playlistName,
                    subtitle = statusText,
                    coverUrl = coverUrl,
                    circleCover = false,
                    sourceKey = headerSourceKey,
                )

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SheetHeroButton(
                        label = s.library.playAll,
                        icon = Icons.Filled.PlayArrow,
                        onClick = { feedback.run(s.library.playAll, { onPlay() }, true) },
                        modifier = Modifier.weight(1f),
                    )
                    SheetIconButton(
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        label = s.library.addToQueue,
                        sourceKey = headerSourceKey,
                        flightKind = ParabolicFlight.Kind.ADD_TO_QUEUE,
                        coverUrl = coverUrl,
                        onClick = { feedback.run(s.library.queuedToPlay, { onAddToQueue() }, true) },
                        containerColor = cpSheetInnerSurface(),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onShare != null) {
                        SheetIconButton(
                            icon = Icons.Filled.Share,
                            label = s.contextMenu.sharePlaylist,
                            onClick = { feedback.run(s.contextMenu.sharePlaylist, { onShare() }, true) },
                            containerColor = cpSheetInnerSurface(),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = CircleShape,
                        )
                    }
                }

                val actionRows = buildList {
                    if (dailyFeedAction != null) {
                        add(
                            SheetAction(
                                label = dailyFeedAction.label,
                                icon = Icons.Filled.SwapHoriz,
                                onClick = { feedback.run(dailyFeedAction.label, { dailyFeedAction.onClick() }, true) },
                                enabled = dailyFeedAction.enabled,
                            )
                        )
                    }
                    if (onRefresh != null) {
                        add(
                            SheetAction(
                                label = s.contextMenu.refreshPlaylist,
                                icon = Icons.Filled.Refresh,
                                onClick = { feedback.run(s.contextMenu.refreshPlaylist, { onRefresh() }, true) },
                            )
                        )
                    }
                    if (onDownload != null) {
                        add(
                            SheetAction(
                                label = s.library.downloadAll,
                                icon = Icons.Filled.Download,
                                onClick = { feedback.run(s.library.downloadAll, { onDownload() }, true) },
                            )
                        )
                    }
                    if (onRename != null) {
                        add(
                            SheetAction(
                                label = s.library.renamePlaylist,
                                icon = Icons.Filled.Edit,
                                onClick = { feedback.run(s.library.renamePlaylist, { onRename() }, true) },
                            )
                        )
                    }
                }
                if (actionRows.isNotEmpty()) {
                    SheetActionGroup(actionRows)
                }

                if (currentSort != null) {
                    SheetSectionLabel(s.contextMenu.sortBy)
                    SheetActionGroup(
                        listOf(
                            SheetAction(
                                label = s.contextMenu.sortDefaultShort,
                                icon = Icons.AutoMirrored.Filled.List,
                                selected = currentSort == PlaylistSortType.DEFAULT,
                                onClick = {
                                    feedback.run(s.contextMenu.sortDefaultShort, {
                                        onSortChange?.invoke(PlaylistSortType.DEFAULT)
                                    }, false)
                                },
                            ),
                            SheetAction(
                                label = s.library.sortByName,
                                icon = Icons.Filled.SortByAlpha,
                                selected = currentSort == PlaylistSortType.NAME,
                                onClick = {
                                    feedback.run(s.library.sortByName, {
                                        onSortChange?.invoke(PlaylistSortType.NAME)
                                    }, false)
                                },
                            ),
                            SheetAction(
                                label = s.library.sortByArtist,
                                icon = Icons.Filled.Person,
                                selected = currentSort == PlaylistSortType.ARTIST,
                                onClick = {
                                    feedback.run(s.library.sortByArtist, {
                                        onSortChange?.invoke(PlaylistSortType.ARTIST)
                                    }, false)
                                },
                            ),
                        )
                    )
                }

                val dangerRows = buildList {
                    if (onConvertToPlaylist != null) {
                        val convertLabel = if (isFavorite) s.contextMenu.alreadyConverted else s.contextMenu.convertToPlaylist
                        add(
                            SheetAction(
                                label = convertLabel,
                                icon = if (isFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkAdd,
                                onClick = { feedback.run(convertLabel, { onConvertToPlaylist() }, true) },
                            )
                        )
                    } else if (onToggleFavorite != null) {
                        val favoriteLabel = if (isFavorite) s.library.unfavoritePlaylist else s.library.favoritePlaylist
                        add(
                            SheetAction(
                                label = favoriteLabel,
                                icon = if (isFavorite) Icons.Filled.BookmarkRemove else Icons.Filled.BookmarkAdd,
                                danger = isFavorite,
                                onClick = { feedback.run(favoriteLabel, { onToggleFavorite() }, true) },
                            )
                        )
                    }
                    if (isOwner && onDelete != null) {
                        add(
                            SheetAction(
                                label = s.library.deletePlaylist,
                                icon = Icons.Filled.Delete,
                                danger = true,
                                onClick = { feedback.run(s.library.deletePlaylist, { onDelete() }, true) },
                            )
                        )
                    }
                }
                if (dangerRows.isNotEmpty()) {
                    SheetActionGroup(dangerRows)
                }
            }
        }
    }
}

/**
 * 专辑「更多」弹层 —— 手机 / 触屏形态。
 *
 * 与 [SongOptionsSheet] / [PlaylistOptionsSheet] 共用同一套 M3E 弹层构件，
 * 桌面端对应 [albumContextMenuItems]。
 */
@Composable
fun AlbumOptionsSheet(
    album: AlbumSummary,
    actions: AlbumMenuActions,
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val feedback = rememberSheetFeedback(onDismiss)
    val headerSourceKey = remember(album.resourceId) { "source/album-sheet:${album.resourceId}" }
    val subtitle = albumSubtitle(album, s).ifEmpty { s.album.fallbackTitle }
    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SheetHorizontalPadding)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SheetHeader(
                    title = album.name,
                    subtitle = subtitle,
                    coverUrl = album.coverUrl,
                    circleCover = false,
                    sourceKey = headerSourceKey,
                )

                if (actions.onPlay != null || actions.onToggleFavorite != null || actions.onShare != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (actions.onPlay != null) {
                            SheetHeroButton(
                                label = s.library.playAll,
                                icon = Icons.Filled.PlayArrow,
                                onClick = { feedback.run(s.library.playAll, { actions.onPlay.invoke() }, true) },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (actions.onToggleFavorite != null) {
                            val favLabel = if (actions.isFavorite) {
                                s.album.unfavoriteAlbumAction
                            } else {
                                s.album.favoriteAlbum
                            }
                            SheetIconButton(
                                icon = if (actions.isFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkAdd,
                                label = favLabel,
                                onClick = { feedback.run(favLabel, { actions.onToggleFavorite.invoke() }, true) },
                                containerColor = if (actions.isFavorite) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    cpSheetInnerSurface()
                                },
                                contentColor = if (actions.isFavorite) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (actions.onShare != null) {
                            SheetIconButton(
                                icon = Icons.Filled.Share,
                                label = s.contextMenu.shareAlbum,
                                onClick = { feedback.run(s.contextMenu.shareAlbum, { actions.onShare.invoke() }, true) },
                                containerColor = cpSheetInnerSurface(),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = CircleShape,
                            )
                        }
                    }
                }

                val actionRows = buildList {
                    actions.onPlayNext?.let { onPlayNext ->
                        add(
                            SheetAction(
                                label = s.contextMenu.playNext,
                                icon = Icons.Filled.SkipNext,
                                sourceKey = headerSourceKey,
                                flightKind = ParabolicFlight.Kind.PLAY_NEXT,
                                coverUrl = album.coverUrl,
                                onClick = { feedback.run(s.library.playNext, onPlayNext, true) },
                            )
                        )
                    }
                    actions.onAddToQueue?.let { onAddToQueue ->
                        add(
                            SheetAction(
                                label = s.contextMenu.addToQueue,
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                sourceKey = headerSourceKey,
                                flightKind = ParabolicFlight.Kind.ADD_TO_QUEUE,
                                coverUrl = album.coverUrl,
                                onClick = { feedback.run(s.library.queuedToPlay, onAddToQueue, true) },
                            )
                        )
                    }
                    actions.onDownload?.let { onDownload ->
                        add(
                            SheetAction(
                                label = s.library.downloadAll,
                                icon = Icons.Filled.Download,
                                onClick = { feedback.run(s.library.downloadAll, onDownload, true) },
                            )
                        )
                    }
                    actions.onOpenArtist?.let { onOpenArtist ->
                        add(
                            SheetAction(
                                label = s.contextMenu.viewArtist,
                                icon = Icons.Filled.Person,
                                onClick = { feedback.run(s.contextMenu.viewArtist, onOpenArtist, true) },
                            )
                        )
                    }
                }
                if (actionRows.isNotEmpty()) {
                    SheetActionGroup(actionRows)
                }
            }
        }
    }
}

/**
 * 歌手「更多」弹层 —— 手机 / 触屏形态。
 *
 * 与 [SongOptionsSheet] / [PlaylistOptionsSheet] 共用同一套 M3E 弹层构件，
 * 桌面端对应 [artistContextMenuItems]。
 */
@Composable
fun ArtistOptionsSheet(
    artist: ArtistSummary,
    actions: ArtistMenuActions,
    onDismiss: () -> Unit,
    subtitle: String? = null,
) {
    val s = cpStrings()
    val feedback = rememberSheetFeedback(onDismiss)
    val headerSourceKey = remember(artist.resourceId) { "source/artist-sheet:${artist.resourceId}" }
    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SheetHorizontalPadding)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SheetHeader(
                    title = artist.name,
                    subtitle = subtitle ?: s.playlistSheet.artistFallback,
                    coverUrl = artist.avatarUrl,
                    circleCover = true,
                    sourceKey = headerSourceKey,
                )

                if (actions.onPlay != null || actions.onAddToQueue != null || actions.onShare != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (actions.onPlay != null) {
                            SheetHeroButton(
                                label = s.contextMenu.playTopSongs,
                                icon = Icons.Filled.PlayArrow,
                                onClick = { feedback.run(s.contextMenu.playTopSongs, { actions.onPlay.invoke() }, true) },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (actions.onAddToQueue != null) {
                            SheetIconButton(
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                label = s.library.addToQueue,
                                sourceKey = headerSourceKey,
                                flightKind = ParabolicFlight.Kind.ADD_TO_QUEUE,
                                coverUrl = artist.avatarUrl,
                                onClick = { feedback.run(s.library.queuedToPlay, { actions.onAddToQueue.invoke() }, true) },
                                containerColor = cpSheetInnerSurface(),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (actions.onShare != null) {
                            SheetIconButton(
                                icon = Icons.Filled.Share,
                                label = s.contextMenu.shareArtist,
                                onClick = { feedback.run(s.contextMenu.shareArtist, { actions.onShare.invoke() }, true) },
                                containerColor = cpSheetInnerSurface(),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = CircleShape,
                            )
                        }
                    }
                }

                val actionRows = buildList {
                    actions.onPlayNext?.let { onPlayNext ->
                        add(
                            SheetAction(
                                label = s.contextMenu.playNext,
                                icon = Icons.Filled.SkipNext,
                                sourceKey = headerSourceKey,
                                flightKind = ParabolicFlight.Kind.PLAY_NEXT,
                                coverUrl = artist.avatarUrl,
                                onClick = { feedback.run(s.library.playNext, onPlayNext, true) },
                            )
                        )
                    }
                    actions.onDownload?.let { onDownload ->
                        add(
                            SheetAction(
                                label = s.contextMenu.downloadTopSongs,
                                icon = Icons.Filled.Download,
                                onClick = { feedback.run(s.contextMenu.downloadTopSongs, onDownload, true) },
                            )
                        )
                    }
                    actions.onOpenProfile?.let { onOpenProfile ->
                        add(
                            SheetAction(
                                label = s.contextMenu.viewArtistProfile,
                                icon = Icons.Filled.Person,
                                onClick = { feedback.run(s.contextMenu.viewArtistProfile, onOpenProfile, true) },
                            )
                        )
                    }
                }
                if (actionRows.isNotEmpty()) {
                    SheetActionGroup(actionRows)
                }
            }
        }
    }
}

// ============================================================
// M3E 动作弹层构件
// ============================================================

/** 分段动作行的数据。只描述「长什么样 + 点了做什么」，不持有 Sheet 状态。 */
private data class SheetAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val danger: Boolean = false,
    val selected: Boolean = false,
    val sourceKey: String? = null,
    val flightKind: ParabolicFlight.Kind? = null,
    val coverUrl: String? = null,
)

@Composable
private fun SheetHeader(
    title: String,
    subtitle: String,
    coverUrl: String?,
    circleCover: Boolean,
    sourceKey: String? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(SheetHeroSize),
            shape = if (circleCover) CircleShape else MaterialTheme.shapes.large,
            color = cpSheetInnerSurface(),
        ) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(coverUrl, targetPx = 256, placeholderBucketPx = 128),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                CpCoverPlaceholder(
                    modifier = Modifier.fillMaxSize(),
                    corner = if (circleCover) 36.dp else 16.dp,
                    animated = false,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            CpText(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
            )
            CpText(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 主命令胶囊：与右侧两个方形 / 圆形图标钮同高（[SheetHeroSize]）。 */
@Composable
private fun SheetHeroButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(SheetHeroSize),
        shape = RoundedCornerShape(percent = 50),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            CpText(
                label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SheetIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    containerColor: Color = cpSheetInnerSurface(),
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    shape: Shape = CircleShape,
    sourceKey: String? = null,
    flightKind: ParabolicFlight.Kind? = null,
    coverUrl: String? = null,
) {
    Surface(
        onClick = {
            // 弹层是独立 Popup，不能用自身控件坐标当飞行起点（会从整窗左上角飞出）。
            if (flightKind != null) ParabolicFlight.launchFromSheet(flightKind, coverUrl)
            onClick()
        },
        modifier = Modifier.size(SheetHeroSize),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, label, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun SheetSectionLabel(text: String) {
    CpText(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp),
    )
}

/**
 * 一组 M3E segmented list：外圈 20dp 圆角、组内相邻角 4dp、缝宽 2dp，容器底取 [cpSheetInnerSurface]
 * 以与弹层底 [cp.player.app.ui.theme.cpSheetSurface] 拉开层级。
 */
@Composable
private fun SheetActionGroup(actions: List<SheetAction>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        actions.forEachIndexed { index, action ->
            SheetActionRow(action, index, actions.size)
        }
    }
}

@Composable
private fun SheetActionRow(action: SheetAction, index: Int, total: Int) {
    val contentColor = when {
        !action.enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        action.danger -> MaterialTheme.colorScheme.error
        action.selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val iconTint = when {
        !action.enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        action.danger -> MaterialTheme.colorScheme.error
        action.selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = {
            // 同上：弹层内动作统一用宿主底部起点，不复用 Popup 局部坐标。
            if (action.flightKind != null) {
                ParabolicFlight.launchFromSheet(action.flightKind, action.coverUrl)
            }
            action.onClick()
        },
        enabled = action.enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = SheetRowMinHeight),
        shape = legacySegmentShape(index, total),
        color = cpSheetInnerSurface(),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                action.icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
            CpText(
                action.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (action.selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (action.selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
