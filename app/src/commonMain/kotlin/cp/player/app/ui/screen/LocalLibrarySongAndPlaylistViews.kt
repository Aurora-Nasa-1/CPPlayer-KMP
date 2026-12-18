package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.model.DownloadsScreenModel
import cp.player.app.ui.model.DownloadsUiState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.revealInFileManager
import cp.player.core.local.LocalPlaylist
import cp.player.core.media.LocalMediaItem
import cp.player.core.media.LocalMediaOrigin
import cp.player.core.media.MediaType
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.launch

// ============ 歌曲列表 ============

@Composable
internal fun ColumnScope.SongList(
    title: String?,
    songs: List<LocalMediaItem>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    showSort: Boolean,
    state: DownloadsUiState,
    currentPlayingId: String?,
    likedIds: Set<String>,
    favoritePaths: Set<String>,
    onToggleCloudFav: (String) -> Unit,
    onToggleLocalFav: (String) -> Unit,
    onAddToCloudPlaylist: (TrackSummary) -> Unit,
    onAddToLocalPlaylist: (String) -> Unit,
    onRemoveSong: (LocalMediaItem) -> Unit,
    onDeleteSong: (LocalMediaItem) -> Unit,
    onShowInfo: (TrackSummary) -> Unit,
    onSongOptions: ((LocalMediaItem) -> Unit)? = null,
) {
    val s = strings.downloads
    Column(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth().weight(1f)) {
        if (title != null || showSort) {
            LocalSectionHeader(title = title ?: s.tabSongs, count = songs.size) {
                if (songs.isNotEmpty()) {
                    FilledTonalIconButton(
                        onClick = { model.shuffleAll(songs) },
                        modifier = Modifier.size(40.dp).cpPressScale(),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Icon(Icons.Filled.Shuffle, contentDescription = s.shuffleAll, modifier = Modifier.size(18.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { model.playAll(songs) },
                        modifier = Modifier.size(40.dp).cpPressScale(),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = s.playAll, modifier = Modifier.size(18.dp))
                    }
                }
                if (showSort) {
                    SortMenu(
                        current = state.songSort,
                        descending = state.songSortDescending,
                        onSelect = { model.toggleSongSort(it) },
                    )
                }
            }
        }
        val songKeys = remember(songs) { songs.map { it.path } }
        val songSmartScroll = rememberSmartLazyListState(
            routeKey = "local-library:songs",
            subKey = "${state.songSort.name}:${state.songSortDescending}",
            itemKeys = songKeys,
            isContentReady = songs.isNotEmpty(),
        )
        LocalSongLazyList(
            tracks = songs,
            listState = songSmartScroll.listState,
            model = model,
            strings = strings,
            currentPlayingId = currentPlayingId,
            likedIds = likedIds,
            favoritePaths = favoritePaths,
            onToggleCloudFav = onToggleCloudFav,
            onToggleLocalFav = onToggleLocalFav,
            onAddToCloudPlaylist = onAddToCloudPlaylist,
            onAddToLocalPlaylist = onAddToLocalPlaylist,
            onRemoveSong = onRemoveSong,
            onDeleteSong = onDeleteSong,
            onShowInfo = onShowInfo,
            onSongOptions = onSongOptions,
        )
    }
}

/** 本地曲库列表视图（歌曲列表 / 本地歌单 / 文件夹 / 专辑 / 艺术家详情共用）。 */
@Composable
internal fun LocalSongLazyList(
    tracks: List<LocalMediaItem>,
    listState: LazyListState,
    model: DownloadsScreenModel,
    strings: CpStrings,
    currentPlayingId: String?,
    likedIds: Set<String>,
    favoritePaths: Set<String>,
    onToggleCloudFav: (String) -> Unit,
    onToggleLocalFav: (String) -> Unit,
    onAddToCloudPlaylist: (TrackSummary) -> Unit,
    onAddToLocalPlaylist: (String) -> Unit,
    onRemoveSong: (LocalMediaItem) -> Unit,
    onDeleteSong: (LocalMediaItem) -> Unit,
    onShowInfo: (TrackSummary) -> Unit,
    onSongOptions: ((LocalMediaItem) -> Unit)? = null,
    onRemoveFromLocalPlaylist: ((LocalMediaItem) -> Unit)? = null,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(
            start = CpSpacing.pageHorizontal,
            end = CpSpacing.pageHorizontal,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
    ) {
        itemsIndexed(tracks, key = { _, song -> song.path }) { index, song ->
            val isVideo = song.mediaType == MediaType.VIDEO
            val mediaId = if (isVideo) "local://video/${song.path}" else "local://audio/${song.path}"
            LocalSongRow(
                song = song,
                isCurrentlyPlaying = currentPlayingId == mediaId,
                likedIds = likedIds,
                favoritePaths = favoritePaths,
                model = model,
                strings = strings,
                onPlay = { model.playAll(tracks, index) },
                onRemoveFromLocalPlaylist = onRemoveFromLocalPlaylist?.let { fn -> { fn(song) } },
                onToggleCloudFav = onToggleCloudFav,
                onToggleLocalFav = onToggleLocalFav,
                onAddToCloudPlaylist = onAddToCloudPlaylist,
                onAddToLocalPlaylist = onAddToLocalPlaylist,
                onRemoveSong = onRemoveSong,
                onDeleteSong = onDeleteSong,
                onShowInfo = onShowInfo,
                onOptionsClick = onSongOptions,
                index = index,
                total = tracks.size,
            )
        }
    }
}

/**
 * 统一标准样式的本地歌曲条目。
 *
 * 接入标准 [SongItem] 及右键菜单 [songContextMenuItems]，
 * 区分已下载云端曲目（联动云端收藏与云端歌单）与纯本地曲目（本地喜欢与本地歌单），
 * 同时完整支持本地能力（在文件管理器中打开、移出曲库、彻底删除）。
 */
@Composable
internal fun LocalSongRow(
    song: LocalMediaItem,
    isCurrentlyPlaying: Boolean,
    likedIds: Set<String>,
    favoritePaths: Set<String>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    onPlay: () -> Unit,
    onRemoveFromLocalPlaylist: (() -> Unit)? = null,
    onToggleCloudFav: ((String) -> Unit)? = null,
    onToggleLocalFav: ((String) -> Unit)? = null,
    onAddToCloudPlaylist: ((TrackSummary) -> Unit)? = null,
    onAddToLocalPlaylist: ((String) -> Unit)? = null,
    onRemoveSong: ((LocalMediaItem) -> Unit)? = null,
    onDeleteSong: ((LocalMediaItem) -> Unit)? = null,
    onShowInfo: ((TrackSummary) -> Unit)? = null,
    onOptionsClick: ((LocalMediaItem) -> Unit)? = null,
    index: Int = 0,
    total: Int = 1,
) {
    val navigator = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    val s = strings.downloads
    val isVideo = song.mediaType == MediaType.VIDEO
    val mediaId = if (isVideo) "local://video/${song.path}" else "local://audio/${song.path}"

    val isDownloaded = song.source == LocalMediaOrigin.DOWNLOADED || !song.originalMediaId.isNullOrBlank()
    val cloudMediaId = song.originalMediaId
    val cloudFavId = cloudMediaId?.let { runCatching { CPMediaId.parse(it).resourceId }.getOrDefault(it) }
    val isCloudFav = cloudFavId != null && cloudFavId in likedIds
    val isLocalFav = song.path in favoritePaths
    val isFav = if (isDownloaded && cloudMediaId != null) isCloudFav else isLocalFav

    val handlePlay: () -> Unit = {
        if (isVideo) {
            navigator.push(AppRoute.VideoPlayer(mediaId, title = song.title))
        } else {
            onPlay()
        }
    }

    val trackSummary = remember(song) {
        TrackSummary(
            id = mediaId,
            name = song.title,
            artist = song.artist ?: s.unknownArtist,
            album = song.album,
            coverUrl = song.coverUri,
            durationMs = song.durationMs,
            originalMediaId = song.originalMediaId,
        )
    }

    val subtitle = remember(song) {
        buildList {
            add(song.artist ?: s.unknownArtist)
            song.qualityLabel?.let { add(it) }
            if (song.durationMs > 0) add(formatDuration(song.durationMs))
        }.joinToString(" · ")
    }

    val menuActions = SongMenuActions(
        onPlay = handlePlay,
        isFavorite = isFav,
        onToggleFavorite = if (isDownloaded && cloudMediaId != null) {
            onToggleCloudFav?.let { fn -> { fn(cloudMediaId) } }
        } else {
            onToggleLocalFav?.let { fn -> { fn(song.path) } }
        },
        favoriteLabel = if (isDownloaded && cloudMediaId != null) {
            if (isCloudFav) s.unfavoriteCloud else s.favoriteCloud
        } else {
            if (isLocalFav) s.removedFromFavorites else s.favorite
        },
        onAddToQueue = if (!isVideo) {
            {
                scope.launch {
                    AppModel.playback.addToQueue(mediaId)
                    UiEvents.notify(strings.library.queuedToPlay)
                }
            }
        } else null,
        onPlayNext = if (!isVideo) {
            {
                scope.launch {
                    AppModel.playback.addNextToQueue(mediaId)
                    UiEvents.notify(strings.library.playNext)
                }
            }
        } else null,
        isDownloaded = true,
        onAddToPlaylist = if (isDownloaded && cloudMediaId != null) {
            onAddToCloudPlaylist?.let { fn -> { fn(trackSummary) } }
        } else null,
        onAddToLocalPlaylist = onAddToLocalPlaylist?.let { fn ->
            { fn(song.path) }
        },
        onRemoveFromPlaylist = onRemoveFromLocalPlaylist,
        onOpenInFileManager = {
            revealInFileManager(song.path, strings.downloads)
        },
        onRemoveFromLibrary = onRemoveSong?.let { fn ->
            { fn(song) }
        },
        onDelete = onDeleteSong?.let { fn ->
            { fn(song) }
        },
        deleteLabel = s.deleteLocalFile,
        onShowInfo = onShowInfo?.let { fn ->
            { fn(trackSummary) }
        },
    )

    SongItem(
        track = trackSummary,
        index = index,
        total = total,
        onClick = handlePlay,
        isCurrentlyPlaying = isCurrentlyPlaying,
        actions = menuActions,
        onOptionsClick = onOptionsClick?.let { fn -> { fn(song) } },
        supportingText = subtitle,
        swipeEnabled = !isVideo,
    )
}

// ============ 本地歌单网格与详情 ============

@Composable
internal fun ColumnScope.LocalPlaylistGrid(
    playlists: List<LocalPlaylist>,
    items: List<LocalMediaItem>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    onCreatePlaylist: () -> Unit,
    onClick: (LocalPlaylist) -> Unit,
    onOptionsClick: (LocalPlaylist) -> Unit,
) {
    Column(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth().weight(1f)) {
        LocalSectionHeader(title = strings.downloads.tabLocalPlaylists, count = playlists.size) {
            FilledTonalButton(onClick = onCreatePlaylist, shape = MaterialTheme.shapes.large) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                CpText(strings.downloads.newLocalPlaylist)
            }
        }
        val itemsByPath = remember(items) { items.associateBy { it.path } }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = CpSpacing.gridColumns(maxWidth - CpSpacing.pageHorizontal * 2)
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = CpSpacing.pageHorizontal,
                    end = CpSpacing.pageHorizontal,
                    bottom = 96.dp,
                    top = 8.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(playlists, key = { it.id }) { pl ->
                    val coverUri = remember(pl, itemsByPath) {
                        pl.trackPaths.firstNotNullOfOrNull { itemsByPath[it]?.coverUri }
                    }
                    val totalDurationMs = remember(pl, itemsByPath) {
                        pl.trackPaths.sumOf { itemsByPath[it]?.durationMs ?: 0L }
                    }
                    LocalPlaylistCell(
                        playlist = pl,
                        strings = strings,
                        coverUri = coverUri,
                        totalDurationMs = totalDurationMs,
                        onClick = { onClick(pl) },
                        onOptionsClick = { onOptionsClick(pl) },
                    )
                }
            }
        }
    }
}

/**
 * 本地歌单格子：方形封面 + 名称 + 「N 首歌曲 · 时长」+ 行尾「更多」。
 *
 * 封面走 [LocalCover] 且**圆角按格子尺寸给 28dp**（`shapes.extraLarge`，见那里的说明）；
 * 整格用 `cpBounceClickable`，与专辑 / 艺术家格子同一手感。
 *
 * ⚠️ 行尾的「更多」是**独立可点**控件：所以整格用 `clickable` 而不是
 * `Surface(onClick)` —— 后者会把子按钮的动作并进父节点，读屏用户就点不到它。
 */
@Composable
private fun LocalPlaylistCell(
    playlist: LocalPlaylist,
    strings: CpStrings,
    coverUri: String?,
    totalDurationMs: Long,
    onClick: () -> Unit,
    onOptionsClick: () -> Unit,
) {
    Column(
        Modifier.clip(MaterialTheme.shapes.extraLarge).cpBounceClickable(onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.extraLarge),
            contentAlignment = Alignment.Center,
        ) {
            LocalCover(
                coverUri = coverUri,
                fallbackIcon = Icons.AutoMirrored.Filled.QueueMusic,
                modifier = Modifier.fillMaxSize(),
                corner = 28.dp,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                CpText(
                    playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                )
                CpText(
                    buildString {
                        append(strings.downloads.playlistTrackCount(playlist.trackPaths.size))
                        if (totalDurationMs > 0) append(" · ").append(formatDuration(totalDurationMs))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            IconButton(onClick = onOptionsClick, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = strings.downloads.playlistOptions,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun ColumnScope.LocalPlaylistDetail(
    playlist: LocalPlaylist,
    items: List<LocalMediaItem>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onRemoveFromPlaylist: (String) -> Unit,
    currentPlayingId: String?,
    likedIds: Set<String>,
    favoritePaths: Set<String>,
    onToggleCloudFav: (String) -> Unit,
    onToggleLocalFav: (String) -> Unit,
    onAddToCloudPlaylist: (TrackSummary) -> Unit,
    onAddToLocalPlaylist: (String) -> Unit,
    onRemoveSong: (LocalMediaItem) -> Unit,
    onDeleteSong: (LocalMediaItem) -> Unit,
    onShowInfo: (TrackSummary) -> Unit,
    onSongOptions: ((LocalMediaItem) -> Unit)? = null,
) {
    val itemsByPath = remember(items) { items.associateBy { it.path } }
    val tracks = remember(playlist.trackPaths, itemsByPath) {
        playlist.trackPaths.mapNotNull { itemsByPath[it] }
    }
    val totalDurationMs = remember(tracks) { tracks.sumOf { it.durationMs } }
    val coverUri = remember(tracks) { tracks.firstNotNullOfOrNull { it.coverUri } }

    Column(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth().weight(1f)) {
        DetailHeader(
            title = playlist.name,
            subtitle = buildString {
                append(strings.downloads.playlistTrackCount(tracks.size))
                if (totalDurationMs > 0) append(" · ").append(formatDuration(totalDurationMs))
            },
            coverUri = coverUri,
            fallbackIcon = Icons.AutoMirrored.Filled.QueueMusic,
            onBack = onBack,
            trailingActions = {
                // 两个独立图标会把 390dp 下的标题挤成「Late Night …」；收进一个溢出菜单，
                // 标题多出 48dp，删除也仍然要经过 CpConfirmHost 的二次确认。
                var actionsExpanded by remember { mutableStateOf(false) }
                val actionItems = listOf(
                    CpContextMenuItem(
                        label = strings.library.renamePlaylist,
                        icon = Icons.Filled.Edit,
                        onClick = onRename,
                    ),
                    CpContextMenuItem(
                        label = strings.library.deletePlaylist,
                        icon = Icons.Filled.Delete,
                        danger = true,
                        onClick = onDelete,
                    ),
                )
                CpAnchoredMenu(
                    expanded = actionsExpanded,
                    onDismiss = { actionsExpanded = false },
                    items = actionItems,
                ) {
                    IconButton(onClick = { actionsExpanded = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = strings.downloads.playlistOptions,
                        )
                    }
                }
            },
        )
        if (tracks.isNotEmpty()) {
            LocalPlayAllRow(
                playAllLabel = strings.downloads.playAll,
                enabled = tracks.isNotEmpty(),
                onPlayAll = { model.playAll(tracks) },
                onShuffle = { model.shuffleAll(tracks) },
            )
            val trackKeys = remember(tracks) { tracks.map { it.path } }
            val playlistTrackScroll = rememberSmartLazyListState(
                routeKey = "local-library:playlist",
                itemKeys = trackKeys,
                isContentReady = tracks.isNotEmpty(),
            )
            LocalSongLazyList(
                tracks = tracks,
                listState = playlistTrackScroll.listState,
                model = model,
                strings = strings,
                currentPlayingId = currentPlayingId,
                likedIds = likedIds,
                favoritePaths = favoritePaths,
                onToggleCloudFav = onToggleCloudFav,
                onToggleLocalFav = onToggleLocalFav,
                onAddToCloudPlaylist = onAddToCloudPlaylist,
                onAddToLocalPlaylist = onAddToLocalPlaylist,
                onRemoveSong = onRemoveSong,
                onDeleteSong = onDeleteSong,
                onShowInfo = onShowInfo,
                onSongOptions = onSongOptions,
                onRemoveFromLocalPlaylist = { song -> onRemoveFromPlaylist(song.path) },
            )
        } else {
            LibraryEmptyState {
                ContentState(
                    title = strings.downloads.emptyPlaylistTitle,
                    message = strings.downloads.emptyPlaylistNote,
                )
            }
        }
    }
}

// ============ 对话框：新建与重命名本地歌单 ============

@Composable
internal fun CreateLocalPlaylistDialog(
    strings: CpStrings,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(strings.downloads.newLocalPlaylist) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { CpText(strings.downloads.playlistName) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                },
                enabled = name.isNotBlank(),
            ) { CpText(strings.playlistSheet.createShort) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { CpText(strings.common.dismiss) }
        },
    )
}

@Composable
internal fun RenameLocalPlaylistDialog(
    currentName: String,
    strings: CpStrings,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(currentName) }
    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(strings.library.renamePlaylist) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { CpText(strings.downloads.playlistName) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                },
                enabled = name.isNotBlank() && name != currentName,
            ) { CpText(strings.common.confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { CpText(strings.common.dismiss) }
        },
    )
}
