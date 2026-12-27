package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.ParabolicFlight
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary

/** Playlist sort order shared by the playlist options sheet and screen models. */
typealias PlaylistSortType = cp.player.app.presentation.playlistdetail.PlaylistSortType

/** 弹层统一水平外边距（16dp，与歌曲信息 / 播放器更多弹层严丝合缝对齐）。 */
private val SheetHorizontalPadding = 16.dp

/** 头部缩略图边长。与播放器更多弹层、歌曲信息抽屉保持统一精致的 52dp 比例。 */
private val SheetHeroSize = 52.dp

/** 「更多」弹层顶部快捷操作块高度（左 2/5 主动作 + 右 3/5 平分次动作）。 */
internal val SheetQuickActionHeight = 80.dp

/** 「更多」弹层顶部大圆角矩形圆角（对齐分段列表外圈 24dp）。 */
internal val SheetQuickActionRadius = 24.dp

/** 「更多」弹层顶部快捷操作块之间的间距。 */
internal val SheetQuickActionGap = 8.dp

/** 分段列表行高下限（稍大以匹配顶部快捷操作块，保持触控舒适与视觉协调）。 */
internal val SheetRowMinHeight = 58.dp

/** 分段列表行水平 / 垂直内边距与图标尺寸（供各「更多」弹层共用）。 */
internal val SheetRowHorizontalPadding = 18.dp
internal val SheetRowVerticalPadding = 12.dp
internal val SheetRowIconSize = 23.dp
internal val SheetRowIconGap = 16.dp
internal val SheetRowTrailingIconSize = 21.dp

/**
 * 「更多」弹层 / 抽屉的尺寸档位。
 *
 * - 移动端（[LocalWindowChromeActive] 为假）：始终使用放大触控规格（`58dp` 行高 / `80dp` 快捷块）。
 * - 桌面端（[LocalWindowChromeActive] 为真）：默认使用普通紧凑规格；
 *   在外观设置开启「桌面端更多菜单放大」（[LocalDesktopContextMenuLarge]）后切换为放大规格。
 */
internal data class MoreSheetMetrics(
    val quickActionHeight: Dp,
    val quickActionRadius: Dp,
    val quickActionPressedRadius: Dp,
    val quickActionGap: Dp,
    val quickActionIconScale: Float,
    val rowMinHeight: Dp,
    val rowHorizontalPadding: Dp,
    val rowVerticalPadding: Dp,
    val rowIconSize: Dp,
    val rowIconGap: Dp,
    val rowTrailingIconSize: Dp,
    val large: Boolean,
)

private val LargeMoreSheetMetrics = MoreSheetMetrics(
    quickActionHeight = SheetQuickActionHeight,
    quickActionRadius = SheetQuickActionRadius,
    quickActionPressedRadius = 18.dp,
    quickActionGap = SheetQuickActionGap,
    quickActionIconScale = 1f,
    rowMinHeight = SheetRowMinHeight,
    rowHorizontalPadding = SheetRowHorizontalPadding,
    rowVerticalPadding = SheetRowVerticalPadding,
    rowIconSize = SheetRowIconSize,
    rowIconGap = SheetRowIconGap,
    rowTrailingIconSize = SheetRowTrailingIconSize,
    large = true,
)

private val CompactMoreSheetMetrics = MoreSheetMetrics(
    quickActionHeight = 58.dp,
    quickActionRadius = 20.dp,
    quickActionPressedRadius = 14.dp,
    quickActionGap = 6.dp,
    quickActionIconScale = 0.78f,
    rowMinHeight = 46.dp,
    rowHorizontalPadding = 14.dp,
    rowVerticalPadding = 10.dp,
    rowIconSize = 20.dp,
    rowIconGap = 12.dp,
    rowTrailingIconSize = 18.dp,
    large = false,
)

@Composable
internal fun rememberMoreSheetMetrics(): MoreSheetMetrics {
    val isDesktop = LocalWindowChromeActive.current
    val desktopLarge = LocalDesktopContextMenuLarge.current
    return if (isDesktop && !desktopLarge) CompactMoreSheetMetrics else LargeMoreSheetMetrics
}

/**
 * 歌曲「更多」弹层 —— 手机端**唯一**一份。
 *
 * ## 版式（M3 Expressive，双页 + 底部胶囊切换坞）
 *
 * ```
 * 封面 + 歌名 / 歌手                              ← 抬头固定，不随内容滚走
 * ┌──────────── 第 1 页「更多」 ────────────┐
 * │ [   ▶ (2/5)   ] [ ♥ ] [ ⏭ ]            │  ← 80dp 大圆角矩形纯图标快捷操作区
 * │ ┌ 添加到队列 ┐                          │
 * │ │ 添加到歌单 │                          │  ← 同一组 segmented list，行高 58dp、缝宽 2dp
 * │ │ 下载       │                          │
 * │ │ MV / 本地歌单 / 文件位置 │             │
 * │ └────────────┘                          │
 * │ [ 不感兴趣 / 移除 / 删除 ]              │  ← 独立错误色组
 * └─────────────────────────────────────────┘
 * [ 更多 | 信息 ]                               ← 底部固定双胶囊切换坞
 * ```
 *
 * 第 2 页「信息」是**歌曲信息**（时长 / 专辑 / 音乐人 / 来源），与播放器的「歌曲信息」面板
 * 共用 `buildSongInfoRows` / `SheetInfoRowList`，末行再跳完整面板（音质 / 歌词）。
 * 它原先只是动作列表里的一行 —— 挪成独立一页后，动作组不再被这一行撑出「半截信息」的观感，
 * 与播放器「更多」的双页结构也对齐了。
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
    onEditMetadata: (() -> Unit)? = null,
    onShare: () -> Unit = {},
    onPlayMv: (() -> Unit)? = null,
    coverUrl: String? = null,
    onAddToLocalPlaylist: (() -> Unit)? = null,
    onOpenInFileManager: (() -> Unit)? = null,
    onRemoveFromQueue: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    deleteLabel: String? = null,
    onDislike: (() -> Unit)? = null,
    /** 「信息」页可用的曲目数据（时长 / 专辑 / 来源）；只给了歌名歌手的页面留空即可。 */
    trackInfo: TrackSummary? = null,
) {
    LegacyModalBottomSheet(
        onDismissRequest = onDismiss,
        bottomPadding = 12.dp,
        skipPartiallyExpanded = true,
    ) {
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
            onEditMetadata = onEditMetadata,
            onShare = onShare,
            onPlayMv = onPlayMv,
            coverUrl = coverUrl,
            onAddToLocalPlaylist = onAddToLocalPlaylist,
            onOpenInFileManager = onOpenInFileManager,
            onRemoveFromQueue = onRemoveFromQueue,
            onRemoveFromPlaylist = onRemoveFromPlaylist,
            onRemoveFromLibrary = onRemoveFromLibrary,
            onDelete = onDelete,
            deleteLabel = deleteLabel,
            onDislike = onDislike,
            trackInfo = trackInfo,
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
    LegacyModalBottomSheet(
        onDismissRequest = onDismiss,
        bottomPadding = 12.dp,
        skipPartiallyExpanded = true,
    ) {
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
            onEditMetadata = actions.onEditMetadata,
            onShare = actions.onShare,
            onPlayMv = actions.onPlayMv,
            coverUrl = track.coverUrl,
            onAddToLocalPlaylist = actions.onAddToLocalPlaylist,
            onOpenInFileManager = actions.onOpenInFileManager,
            onRemoveFromQueue = actions.onRemoveFromQueue,
            onRemoveFromPlaylist = actions.onRemoveFromPlaylist,
            onRemoveFromLibrary = actions.onRemoveFromLibrary,
            onDelete = actions.onDelete,
            deleteLabel = actions.deleteLabel,
            onDislike = actions.onDislike,
            trackInfo = track,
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
    onEditMetadata: (() -> Unit)? = null,
    onShare: (() -> Unit)? = {},
    onPlayMv: (() -> Unit)? = null,
    coverUrl: String? = null,
    onAddToLocalPlaylist: (() -> Unit)? = null,
    onOpenInFileManager: (() -> Unit)? = null,
    onRemoveFromQueue: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    deleteLabel: String? = null,
    onDislike: (() -> Unit)? = null,
    favoriteLabel: String? = null,
    /** 「信息」页可用的曲目数据（时长 / 专辑 / 来源）；只给了歌名歌手的页面留空即可。 */
    trackInfo: TrackSummary? = null,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val feedback = rememberSheetFeedback(onDismiss)
    // 弹层内部的队列/下一首动作以菜单行自身为起点抛抛物线；歌名不同就不会串到别的曲子。
    val actionSourceKey = remember(songName, artistName) {
        "source/song-sheet:$songName|$artistName"
    }
    var activeTab by remember(songName, artistName) { mutableStateOf(0) } // 0 = 操作, 1 = 信息
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth()
                .padding(horizontal = SheetHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部精致抬头：52dp 圆形封面 + 歌名/歌手 + 右侧分享圆钮（与播放器更多弹层同源）
            SheetHeader(
                title = songName,
                subtitle = artistName,
                coverUrl = coverUrl,
                circleCover = true,
                trailingAction = if (onShare != null) {
                    {
                        Surface(
                            onClick = { feedback.run(s.player.share, { onShare() }, true) },
                            shape = CircleShape,
                            color = cpSheetInnerSurface(),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp).cpPressScale(pressedScale = 0.90f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = s.player.share,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                } else null,
            )

            // 可滚动主体：操作 ↔ 信息，底部固定切换坞不随内容滚走（与播放器「更多」同构）
            val effectsFast = CpMotion.effectsFast<Float>()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { fadeIn(effectsFast) togetherWith fadeOut(effectsFast) },
                    label = "songOptionsTabContent",
                ) { tab ->
                    if (tab == 1) {
                        SongSheetInfoPage(
                            trackInfo = trackInfo,
                            artistName = artistName,
                            onShowInfo = onShowInfo,
                            onOpenFullInfo = {
                                onShowInfo?.let { feedback.run(s.player.songInfo, it, true) }
                            },
                            onEditMetadata = onEditMetadata?.let { edit ->
                                { feedback.run(s.contextMenu.editSongInfo, edit, true) }
                            },
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

                            // 顶部大圆角矩形纯图标快捷操作区：左侧 2/5 播放（主色）+ 右侧 3/5 平分收藏与下一首
                            val playQuickAction = onPlay?.let {
                                SheetQuickAction(
                                    contentDescription = s.player.play,
                                    icon = Icons.Filled.PlayArrow,
                                    iconSize = 40.dp,
                                    primary = true,
                                    onClick = { feedback.run(s.library.play, { it() }, true) },
                                )
                            }
                            val rightQuickActions = buildList {
                                if (onToggleFavorite != null) {
                                    val favLabel = favoriteLabel
                                        ?: if (isFavorite) (if (isZh) "已收藏" else "Liked") else s.contextMenu.favorite
                                    add(
                                        SheetQuickAction(
                                            contentDescription = favLabel,
                                            icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                            iconSize = 28.dp,
                                            highlighted = isFavorite,
                                            onClick = {
                                                feedback.run(
                                                    if (isFavorite) s.library.unfavorited else s.library.favorited,
                                                    { onToggleFavorite() },
                                                    true,
                                                )
                                            },
                                        ),
                                    )
                                }
                                if (onPlayNext != null) {
                                    add(
                                        SheetQuickAction(
                                            contentDescription = if (isZh) "下一首" else "Next",
                                            icon = Icons.Filled.SkipNext,
                                            iconSize = 32.dp,
                                            flightKind = ParabolicFlight.Kind.PLAY_NEXT,
                                            coverUrl = coverUrl,
                                            onClick = { feedback.run(s.library.playNext, { onPlayNext() }, true) },
                                        ),
                                    )
                                }
                            }
                            if (playQuickAction != null || rightQuickActions.isNotEmpty()) {
                                SheetQuickActionRow(
                                    primaryAction = playQuickAction,
                                    secondaryActions = rightQuickActions,
                                )
                            }

                            // 「歌曲信息」不再是本页的一行：它单独成第二页「信息」（见 SongSheetInfoPage）
                            val actionRows = buildList {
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
                                if (onAddToPlaylist != null) {
                                    add(
                                        SheetAction(
                                            label = s.contextMenu.playlist,
                                            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                                            showChevron = true,
                                            onClick = { feedback.run(s.player.addToPlaylist, { onAddToPlaylist() }, true) },
                                        )
                                    )
                                }
                                if (onDownload != null) {
                                    add(
                                        SheetAction(
                                            label = if (isDownloaded) s.player.downloaded else s.player.download,
                                            icon = if (isDownloaded) Icons.Filled.DownloadDone else Icons.Filled.Download,
                                            enabled = !isDownloaded,
                                            selected = isDownloaded,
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
                                if (onPlayMv != null) {
                                    add(
                                        SheetAction(
                                            label = s.contextMenu.playMv,
                                            icon = Icons.Filled.SmartDisplay,
                                            showChevron = true,
                                            onClick = { feedback.run(s.contextMenu.playMv, { onPlayMv() }, true) },
                                        )
                                    )
                                }
                                if (onAddToLocalPlaylist != null) {
                                    add(
                                        SheetAction(
                                            label = s.contextMenu.addToLocalPlaylist,
                                            icon = Icons.Filled.AddCircleOutline,
                                            showChevron = true,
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
                                            showChevron = true,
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
                                if (onEditMetadata != null) {
                                    add(
                                        SheetAction(
                                            label = s.contextMenu.editSongInfo,
                                            icon = Icons.Filled.Edit,
                                            showChevron = true,
                                            onClick = {
                                                feedback.run(
                                                    s.contextMenu.editSongInfo,
                                                    { onEditMetadata() },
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
                                if (onRemoveFromQueue != null) {
                                    add(
                                        SheetAction(
                                            label = s.player.removeFromQueue,
                                            icon = Icons.Filled.Close,
                                            danger = true,
                                            onClick = {
                                                feedback.run(s.player.removeFromQueue, { onRemoveFromQueue() }, true)
                                            },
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
            }

            // 底部固定 M3E 悬浮双胶囊切换坞（更多 | 信息）—— 信息页不再挤在动作列表里
            SheetBottomPillSwitcher(
                selectedIndex = activeTab,
                tabs = listOf(
                    (if (isZh) "更多" else "More") to Icons.Rounded.MoreHoriz,
                    (if (isZh) "信息" else "Info") to Icons.Filled.Info,
                ),
                onSelect = { activeTab = it },
            )
        }
    }
}

/**
 * 歌曲「更多」弹层的第二页「信息」。
 *
 * 与播放器的「歌曲信息」面板共用 [buildSongInfoRows] / [SheetInfoRowList]，行式样与字段顺序一致；
 * 这里只放**这个弹层拿得到**的数据：
 *
 * - 时长 / 专辑 / 来源 依赖调用方传入的 [trackInfo]（`SongMenuActions` 那条链路本就带着 [TrackSummary]），
 *   没传就老实不显示，不编造；
 * - 末行「歌曲信息」开完整面板（音质 / 歌词细节）—— 那部分数据只有播放侧才有，留在原来的对话框里。
 */
@Composable
private fun SongSheetInfoPage(
    trackInfo: TrackSummary?,
    artistName: String,
    onShowInfo: (() -> Unit)?,
    onOpenFullInfo: () -> Unit,
    onEditMetadata: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val sourceLine = trackInfo?.let { rememberSongSourceLine(it.id) }
    val tail = buildList {
        if (onShowInfo != null) {
            add(
                SheetInfoRow(
                    label = s.player.songInfo,
                    value = if (isZh) "音质与歌词详情" else "Quality & lyrics",
                    icon = Icons.Filled.Info,
                    onClick = onOpenFullInfo,
                ),
            )
        }
        if (onEditMetadata != null) {
            add(
                SheetInfoRow(
                    label = s.contextMenu.editSongInfo,
                    value = if (isZh) "编辑标签、搜索替换与 Lyrico" else "Edit tags, search & Lyrico",
                    icon = Icons.Filled.Edit,
                    onClick = onEditMetadata,
                ),
            )
        }
    }
    SheetInfoRowList(
        buildSongInfoRows(
            isZh = isZh,
            track = trackInfo,
            artistName = artistName,
            sourceLine = sourceLine,
            tail = tail,
        ),
    )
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
    LegacyModalBottomSheet(
        onDismissRequest = onDismiss,
        bottomPadding = 12.dp,
        skipPartiallyExpanded = true,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SheetHorizontalPadding)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetHeader(
                    title = playlistName,
                    subtitle = statusText,
                    coverUrl = coverUrl,
                    circleCover = false,
                    sourceKey = headerSourceKey,
                )

                val playlistRightActions = buildList {
                    add(
                        SheetQuickAction(
                            contentDescription = s.library.addToQueue,
                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                            iconSize = 28.dp,
                            flightKind = ParabolicFlight.Kind.ADD_TO_QUEUE,
                            coverUrl = coverUrl,
                            onClick = { feedback.run(s.library.queuedToPlay, { onAddToQueue() }, true) },
                        ),
                    )
                    if (onShare != null) {
                        add(
                            SheetQuickAction(
                                contentDescription = s.contextMenu.sharePlaylist,
                                icon = Icons.Filled.Share,
                                iconSize = 26.dp,
                                onClick = { feedback.run(s.contextMenu.sharePlaylist, { onShare() }, true) },
                            ),
                        )
                    }
                }
                SheetQuickActionRow(
                    primaryAction = SheetQuickAction(
                        contentDescription = s.library.playAll,
                        icon = Icons.Filled.PlayArrow,
                        iconSize = 40.dp,
                        primary = true,
                        onClick = { feedback.run(s.library.playAll, { onPlay() }, true) },
                    ),
                    secondaryActions = playlistRightActions,
                )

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
    LegacyModalBottomSheet(
        onDismissRequest = onDismiss,
        bottomPadding = 12.dp,
        skipPartiallyExpanded = true,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SheetHorizontalPadding)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetHeader(
                    title = album.name,
                    subtitle = subtitle,
                    coverUrl = album.coverUrl,
                    circleCover = false,
                    sourceKey = headerSourceKey,
                )

                val albumPlayAction = actions.onPlay?.let { onPlay ->
                    SheetQuickAction(
                        contentDescription = s.library.playAll,
                        icon = Icons.Filled.PlayArrow,
                        iconSize = 40.dp,
                        primary = true,
                        onClick = { feedback.run(s.library.playAll, { onPlay() }, true) },
                    )
                }
                val albumRightActions = buildList {
                    actions.onToggleFavorite?.let { onToggleFavorite ->
                        val favLabel = if (actions.isFavorite) {
                            s.album.unfavoriteAlbumAction
                        } else {
                            s.album.favoriteAlbum
                        }
                        add(
                            SheetQuickAction(
                                contentDescription = favLabel,
                                icon = if (actions.isFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkAdd,
                                iconSize = 28.dp,
                                highlighted = actions.isFavorite,
                                onClick = { feedback.run(favLabel, { onToggleFavorite() }, true) },
                            ),
                        )
                    }
                    actions.onShare?.let { onShare ->
                        add(
                            SheetQuickAction(
                                contentDescription = s.contextMenu.shareAlbum,
                                icon = Icons.Filled.Share,
                                iconSize = 26.dp,
                                onClick = { feedback.run(s.contextMenu.shareAlbum, { onShare() }, true) },
                            ),
                        )
                    }
                }
                if (albumPlayAction != null || albumRightActions.isNotEmpty()) {
                    SheetQuickActionRow(
                        primaryAction = albumPlayAction,
                        secondaryActions = albumRightActions,
                    )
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
    LegacyModalBottomSheet(
        onDismissRequest = onDismiss,
        bottomPadding = 12.dp,
        skipPartiallyExpanded = true,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SheetHorizontalPadding)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetHeader(
                    title = artist.name,
                    subtitle = subtitle ?: s.playlistSheet.artistFallback,
                    coverUrl = artist.avatarUrl,
                    circleCover = true,
                    sourceKey = headerSourceKey,
                )

                val artistPlayAction = actions.onPlay?.let { onPlay ->
                    SheetQuickAction(
                        contentDescription = s.contextMenu.playTopSongs,
                        icon = Icons.Filled.PlayArrow,
                        iconSize = 40.dp,
                        primary = true,
                        onClick = { feedback.run(s.contextMenu.playTopSongs, { onPlay() }, true) },
                    )
                }
                val artistRightActions = buildList {
                    actions.onAddToQueue?.let { onAddToQueue ->
                        add(
                            SheetQuickAction(
                                contentDescription = s.library.addToQueue,
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                iconSize = 28.dp,
                                flightKind = ParabolicFlight.Kind.ADD_TO_QUEUE,
                                coverUrl = artist.avatarUrl,
                                onClick = { feedback.run(s.library.queuedToPlay, { onAddToQueue() }, true) },
                            ),
                        )
                    }
                    actions.onShare?.let { onShare ->
                        add(
                            SheetQuickAction(
                                contentDescription = s.contextMenu.shareArtist,
                                icon = Icons.Filled.Share,
                                iconSize = 26.dp,
                                onClick = { feedback.run(s.contextMenu.shareArtist, { onShare() }, true) },
                            ),
                        )
                    }
                }
                if (artistPlayAction != null || artistRightActions.isNotEmpty()) {
                    SheetQuickActionRow(
                        primaryAction = artistPlayAction,
                        secondaryActions = artistRightActions,
                    )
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
    val showChevron: Boolean = false,
    val sourceKey: String? = null,
    val flightKind: ParabolicFlight.Kind? = null,
    val coverUrl: String? = null,
)

internal data class SheetQuickAction(
    val contentDescription: String,
    val icon: ImageVector,
    val iconSize: Dp,
    val onClick: () -> Unit,
    val primary: Boolean = false,
    val highlighted: Boolean = false,
    val flightKind: ParabolicFlight.Kind? = null,
    val coverUrl: String? = null,
)

/** 「更多」弹层顶部大圆角矩形纯图标快捷操作区（左 2/5 主动作 + 右 3/5 平分次动作）。 */
@Composable
internal fun SheetQuickActionRow(
    primaryAction: SheetQuickAction?,
    secondaryActions: List<SheetQuickAction>,
    modifier: Modifier = Modifier,
) {
    if (primaryAction == null && secondaryActions.isEmpty()) return
    val metrics = rememberMoreSheetMetrics()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(metrics.quickActionGap),
    ) {
        if (primaryAction != null) {
            SheetQuickActionTile(
                action = primaryAction,
                metrics = metrics,
                modifier = Modifier.weight(if (secondaryActions.isNotEmpty()) 2f else 1f),
                labelKey = "sheetQuickCornerPrimary",
            )
        }
        if (secondaryActions.isNotEmpty()) {
            Row(
                modifier = Modifier.weight(if (primaryAction != null) 3f else 1f),
                horizontalArrangement = Arrangement.spacedBy(metrics.quickActionGap),
            ) {
                secondaryActions.forEachIndexed { idx, action ->
                    SheetQuickActionTile(
                        action = action,
                        metrics = metrics,
                        modifier = Modifier.weight(1f),
                        labelKey = "sheetQuickCorner$idx",
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetQuickActionTile(
    action: SheetQuickAction,
    metrics: MoreSheetMetrics,
    modifier: Modifier = Modifier,
    labelKey: String = "songSheetQuickCorner",
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) metrics.quickActionPressedRadius else metrics.quickActionRadius,
        animationSpec = CpMotion.spatialFast(),
        label = labelKey,
    )
    val bg = when {
        action.primary -> colors.primary
        action.highlighted -> colors.primaryContainer
        else -> cpSheetInnerSurface()
    }
    val ink = when {
        action.primary -> colors.onPrimary
        action.highlighted -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    Surface(
        onClick = {
            if (action.flightKind != null) {
                ParabolicFlight.launchFromSheet(action.flightKind, action.coverUrl)
            }
            action.onClick()
        },
        modifier = modifier
            .height(metrics.quickActionHeight)
            .cpPressScale(interaction, pressedScale = 0.96f),
        shape = cp.player.app.ui.theme.rememberCpCornerShape(corner),
        color = bg,
        contentColor = ink,
        interactionSource = interaction,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = action.contentDescription,
                modifier = Modifier.size(action.iconSize * metrics.quickActionIconScale),
            )
        }
    }
}

@Composable
private fun SheetHeader(
    title: String,
    subtitle: String,
    coverUrl: String?,
    circleCover: Boolean,
    sourceKey: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
                    corner = if (circleCover) 26.dp else 16.dp,
                    animated = false,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CpText(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
            )
            CpText(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (trailingAction != null) {
            Spacer(Modifier.width(10.dp))
            trailingAction()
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
 * 一组 M3E segmented list：外圈 24dp 圆角、组内相邻角 4dp、缝宽 2dp，容器底取 [cpSheetInnerSurface]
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
    val metrics = rememberMoreSheetMetrics()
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
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val morphShape = rememberSegmentShape(
        index = index,
        total = total,
        pressed = pressed && action.enabled,
    )
    Surface(
        onClick = {
            if (action.flightKind != null) {
                ParabolicFlight.launchFromSheet(action.flightKind, action.coverUrl)
            }
            action.onClick()
        },
        enabled = action.enabled,
        interactionSource = interaction,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = metrics.rowMinHeight)
            .cpPressScale(interaction, pressedScale = 0.985f),
        shape = morphShape,
        color = cpSheetInnerSurface(),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = metrics.rowHorizontalPadding, vertical = metrics.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                action.icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(metrics.rowIconSize),
            )
            Spacer(Modifier.width(metrics.rowIconGap))
            CpText(
                action.label,
                style = if (metrics.large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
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
                    modifier = Modifier.size(metrics.rowTrailingIconSize),
                )
            } else if (action.showChevron) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(metrics.rowTrailingIconSize),
                )
            }
        }
    }
}
