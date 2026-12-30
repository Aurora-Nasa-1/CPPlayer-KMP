package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpBackButton
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTopAppBar
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.isCompactHeight
import cp.player.app.ui.component.rememberSmartLazyGridState
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.settingsRowContainer
import cp.player.app.ui.model.DownloadsScreenModel
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.local.LocalAlbum
import cp.player.core.local.LocalArtist
import cp.player.core.local.LocalFolderNode
import cp.player.core.local.LocalFolderTree
import cp.player.core.local.LocalGridSort
import cp.player.core.local.LocalLibrarySort
import cp.player.core.media.LocalMediaItem
import cp.player.core.music.TrackSummary

// ============ 专辑 / 艺术家网格 ============

/**
 * 本地库统一的区块标题：`titleLarge` 粗体 + 计数胶囊 + 行尾动作。
 *
 * 此前歌曲 / 专辑 / 艺术家 / 歌单四处各写一套 `titleSmall` 行，计数还拼在标题里；
 * 同一页的区块标题字号、计数位置、动作间距都不一致。收成一个槽后，改一处全页生效。
 */
@Composable
internal fun LocalSectionHeader(
    title: String,
    count: Int,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
            .padding(
                horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                vertical = if (isCompactHeight()) 2.dp else 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CpText(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                modifier = Modifier.weight(1f, fill = false),
            )
            Surface(
                shape = CircleShape,
                color = cpCardSurface(),
            ) {
                CpText(
                    count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        actions()
    }
}

@Composable
private fun GridHeader(
    title: String,
    count: Int,
    current: LocalGridSort,
    strings: CpStrings,
    onSelect: (LocalGridSort) -> Unit,
) {
    LocalSectionHeader(title = title, count = count) {
        GridSortMenu(current = current, strings = strings, onSelect = onSelect)
    }
}

@Composable
private fun GridSortMenu(
    current: LocalGridSort,
    strings: CpStrings,
    onSelect: (LocalGridSort) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val sortItems = LocalGridSort.entries.map { option ->
        val label = when (option) {
            LocalGridSort.NAME -> strings.downloads.sortName
            LocalGridSort.COUNT -> strings.downloads.sortCount
            LocalGridSort.RECENT -> strings.downloads.sortRecent
        }
        CpContextMenuItem(
            label = label,
            isSelected = option == current,
            onClick = { onSelect(option) },
        )
    }
    CpAnchoredMenu(
        expanded = expanded,
        onDismiss = { expanded = false },
        items = sortItems,
    ) {
        IconButton(onClick = { expanded = true }) {
            Icon(
                Icons.AutoMirrored.Filled.Sort,
                contentDescription = strings.downloads.sortOrder,
                tint = if (current == LocalGridSort.NAME) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * 专辑栅格。
 *
 * 列数按本容器可用宽度和字体缩放走 [libraryCoverColumns]，
 * 不再是 `GridCells.Adaptive(minSize = 132.dp)`：那只保证「每格不低于 132dp」，
 * 于是宽窗口上会铺出一堆贴着下限的窄封面 —— 正文早已被 `pageMaxWidth`（1400dp）钳住，
 * 列数本身不会涨，问题只是每格被压到最窄。换算后每列落在 180–210dp 的舒适区。
 */
@Composable
internal fun ColumnScope.AlbumGrid(
    albums: List<LocalAlbum>,
    gridSort: LocalGridSort,
    onSort: (LocalGridSort) -> Unit,
    strings: CpStrings,
    onClick: (LocalAlbum) -> Unit,
) {
    val albumKeys = remember(albums) { albums.map { it.id.toString() } }
    val gridSmartScroll = rememberSmartLazyGridState(
        routeKey = "local-library:albums",
        subKey = gridSort.name,
        itemKeys = albumKeys,
        isContentReady = albums.isNotEmpty(),
    )
    val gridState = gridSmartScroll.gridState
    GridHeader(
        title = strings.downloads.tabAlbums,
        count = albums.size,
        current = gridSort,
        strings = strings,
        onSelect = onSort,
    )
    BoxWithConstraints(
        Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize().weight(1f),
    ) {
        val side = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal
        val columns = libraryCoverColumns(maxWidth - side * 2, LocalDensity.current.fontScale)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                end = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                bottom = 96.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(albums, key = { it.id }) { album ->
                AlbumCell(album = album, strings = strings, onClick = { onClick(album) })
            }
        }
    }
}

/**
 * 专辑格子：方形封面 + 标题 + 「艺人 · N 项」。
 *
 * 封面圆角取 28dp（= `shapes.extraLarge`）而不是列表缩略图的 12dp：
 * 大块封面用列表圆角会显得过方，28dp 与 PixelPlayer 的专辑卡同一档。
 * 点击给 `cpBounceClickable`（按下轻微收缩）—— 与首页 / 曲库的封面卡同一手感。
 */
@Composable
private fun AlbumCell(album: LocalAlbum, strings: CpStrings, onClick: () -> Unit) {
    Column(
        Modifier.cpBounceClickable(onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.extraLarge),
            contentAlignment = Alignment.Center,
        ) {
            LocalCover(
                coverUri = album.coverUri,
                fallbackIcon = Icons.Filled.Album,
                modifier = Modifier.fillMaxSize(),
                corner = 28.dp,
            )
        }
        Spacer(Modifier.height(8.dp))
        CpText(
            album.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
        )
        CpText(
            buildString {
                append(album.artist ?: strings.downloads.unknownArtist)
                append(" · ")
                append(strings.downloads.itemCount(album.songCount))
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

// ============ 艺术家网格 ============

/** 艺术家栅格。列数换算与 [AlbumGrid] 同一套（见那里的 KDoc）。 */
@Composable
internal fun ColumnScope.ArtistGrid(
    artists: List<LocalArtist>,
    gridSort: LocalGridSort,
    onSort: (LocalGridSort) -> Unit,
    strings: CpStrings,
    onClick: (LocalArtist) -> Unit,
) {
    GridHeader(
        title = strings.downloads.tabArtists,
        count = artists.size,
        current = gridSort,
        strings = strings,
        onSelect = onSort,
    )
    BoxWithConstraints(
        Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize().weight(1f),
    ) {
        val side = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal
        val columns = libraryCoverColumns(maxWidth - side * 2, LocalDensity.current.fontScale)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                end = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                bottom = 96.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(artists, key = { it.name }) { artist ->
                ArtistCell(artist = artist, strings = strings, onClick = { onClick(artist) })
            }
        }
    }
}

@Composable
private fun ArtistCell(artist: LocalArtist, strings: CpStrings, onClick: () -> Unit) {
    Column(
        Modifier.clip(MaterialTheme.shapes.largeIncreased).cpBounceClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            LocalCover(
                coverUri = artist.coverUri,
                fallbackIcon = Icons.Filled.Person,
                modifier = Modifier.fillMaxSize(),
                circular = true,
            )
        }
        Spacer(Modifier.height(8.dp))
        CpText(
            artist.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
        CpText(
            buildString {
                append(strings.downloads.itemCount(artist.songCount))
                if (artist.albumCount > 1) {
                    append(" · ")
                    append(strings.downloads.albumCount(artist.albumCount))
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

// ============ 文件夹树 ============

@Composable
internal fun ColumnScope.FolderTreeView(
    nodes: List<LocalFolderNode>,
    items: List<LocalMediaItem>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    onOpenFolder: (LocalFolderNode) -> Unit,
) {
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val visible = remember(nodes, expanded) { LocalFolderTree.visibleNodes(nodes, expanded) }

    Column(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth().weight(1f)) {
        LocalSectionHeader(title = strings.downloads.tabFolders, count = nodes.size)
        val visibleKeys = remember(visible) { visible.map { it.path } }
        val folderSmartScroll = rememberSmartLazyListState(
            routeKey = "local-library:folders",
            itemKeys = visibleKeys,
            isContentReady = visible.isNotEmpty(),
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            state = folderSmartScroll.listState,
            contentPadding = PaddingValues(
                start = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                end = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                bottom = 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
        ) {
            items(visible, key = { it.path }) { node ->
                FolderRow(
                    node = node,
                    isExpanded = node.path in expanded,
                    strings = strings,
                    onToggleExpand = {
                        expanded = if (node.path in expanded) expanded - node.path else expanded + node.path
                    },
                    onOpen = { model.playAll(LocalFolderTree.allSongs(items, node)) },
                    onShowDetail = { onOpenFolder(node) },
                )
            }
        }
    }
}

/**
 * 文件夹行（树的一行）。
 *
 * 底色取 [settingsRowContainer]（深色 `surfaceContainerHighest` / 浅色 `surfaceContainerLow`），
 * 与本地库其它卡片（专辑 / 艺术家 / 歌单格子）同一档。此前是
 * `surfaceContainerHigh.copy(alpha = 0.6f)`：半透明叠在页面底色上，实际颜色随背景漂移，
 * 与相邻的歌曲行（`SongItem`）差一档 —— 同一页里两种卡片深度。
 *
 * 缩进 `12dp + (depth-1) * 16dp` 是**允许的裸值**：它表达的是「树的层级」这一结构，
 * 服务的是任意深度的树，而非页面栅格（那组令牌在 `CpSpacing` 里）。
 */
@Composable
private fun FolderRow(
    node: LocalFolderNode,
    isExpanded: Boolean,
    strings: CpStrings,
    onToggleExpand: () -> Unit,
    onOpen: () -> Unit,
    onShowDetail: () -> Unit,
) {
    val s = strings.downloads
    Surface(
        onClick = onShowDetail,
        shape = MaterialTheme.shapes.large,
        color = settingsRowContainer(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = (12 + (node.depth - 1) * 16).dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (node.hasChildren) {
                IconButton(onClick = onToggleExpand, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (isExpanded) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Spacer(Modifier.width(28.dp))
            }
            LocalCover(
                coverUri = node.coverUri,
                fallbackIcon = Icons.Filled.FolderOpen,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                CpText(
                    node.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                )
                CpText(
                    buildString {
                        append(s.itemCount(node.totalSongCount))
                        if (node.hasChildren && node.directSongCount > 0) {
                            append(" · 本级 ").append(node.directSongCount)
                        }
                        if (node.totalDurationMs > 0) {
                            append(" · ").append(formatDuration(node.totalDurationMs))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            IconButton(onClick = onOpen) {
                Icon(Icons.Filled.PlayArrow, contentDescription = s.playAll)
            }
        }
    }
}

@Composable
internal fun ColumnScope.LocalFolderDetail(
    node: LocalFolderNode,
    items: List<LocalMediaItem>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    onBack: () -> Unit,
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
    val tracks = remember(items, node.path) { LocalFolderTree.allSongs(items, node) }
    Column(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth().weight(1f)) {
        DetailHeader(
            title = node.name,
            subtitle = buildString {
                append(s.itemCount(tracks.size))
                if (node.totalDurationMs > 0) append(" · ").append(formatDuration(node.totalDurationMs))
            },
            coverUri = node.coverUri,
            fallbackIcon = Icons.Filled.FolderOpen,
            onBack = onBack,
        )
        LocalPlayAllRow(
            playAllLabel = s.playAll,
            enabled = tracks.isNotEmpty(),
            onPlayAll = { model.playAll(tracks) },
            onShuffle = { model.shuffleAll(tracks) },
        )
        val trackKeys = remember(tracks) { tracks.map { it.path } }
        val folderDetailScroll = rememberSmartLazyListState(
            routeKey = "local-library:folder:${node.path}",
            itemKeys = trackKeys,
            isContentReady = tracks.isNotEmpty(),
        )
        LocalSongLazyList(
            tracks = tracks,
            listState = folderDetailScroll.listState,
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

// ============ 页内二级视图：专辑 / 艺术家详情 ============

@Composable
internal fun ColumnScope.LocalAlbumDetail(
    album: LocalAlbum,
    items: List<LocalMediaItem>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    onBack: () -> Unit,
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
    val pathSet = album.paths.toSet()
    val tracks = remember(items, album.id) {
        items.filter { it.path in pathSet }
            .sortedWith(
                compareBy<LocalMediaItem> { it.metadata?.discNumber ?: Int.MAX_VALUE }
                    .thenBy { it.metadata?.trackNumber ?: Int.MAX_VALUE }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
            )
    }
    Column(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth().weight(1f)) {
        DetailHeader(
            title = album.name,
            subtitle = buildString {
                append(album.artist ?: s.unknownArtist)
                album.year?.let { append(" · ").append(it) }
                append(" · ").append(s.itemCount(tracks.size))
            },
            coverUri = album.coverUri,
            fallbackIcon = Icons.Filled.Album,
            onBack = onBack,
        )
        LocalPlayAllRow(
            playAllLabel = s.playAll,
            enabled = tracks.isNotEmpty(),
            onPlayAll = { model.playAll(tracks) },
            onShuffle = { model.shuffleAll(tracks) },
        )
        val trackKeys = remember(tracks) { tracks.map { it.path } }
        val albumDetailScroll = rememberSmartLazyListState(
            routeKey = "local-library:album:${album.id}",
            itemKeys = trackKeys,
            isContentReady = tracks.isNotEmpty(),
        )
        LocalSongLazyList(
            tracks = tracks,
            listState = albumDetailScroll.listState,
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

@Composable
internal fun ColumnScope.LocalArtistDetail(
    artist: LocalArtist,
    items: List<LocalMediaItem>,
    model: DownloadsScreenModel,
    strings: CpStrings,
    onBack: () -> Unit,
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
    val tracks = remember(items, artist.name) {
        items.filter { (it.artist?.takeIf { v -> v.isNotBlank() } ?: s.unknownArtist) == artist.name }
            .sortedWith(
                compareBy<LocalMediaItem, String>(String.CASE_INSENSITIVE_ORDER) {
                    it.album ?: s.unknownAlbum
                }
                    .thenBy { it.metadata?.discNumber ?: Int.MAX_VALUE }
                    .thenBy { it.metadata?.trackNumber ?: Int.MAX_VALUE }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
            )
    }
    Column(Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth().weight(1f)) {
        DetailHeader(
            title = artist.name,
            subtitle = buildString {
                append(s.itemCount(tracks.size))
                if (artist.albumCount > 1) append(" · ").append(s.albumCount(artist.albumCount))
            },
            coverUri = artist.coverUri,
            fallbackIcon = Icons.Filled.Person,
            circular = true,
            onBack = onBack,
        )
        LocalPlayAllRow(
            playAllLabel = s.playAll,
            enabled = tracks.isNotEmpty(),
            onPlayAll = { model.playAll(tracks) },
            onShuffle = { model.shuffleAll(tracks) },
        )
        val trackKeys = remember(tracks) { tracks.map { it.path } }
        val artistDetailScroll = rememberSmartLazyListState(
            routeKey = "local-library:artist:${artist.name}",
            itemKeys = trackKeys,
            isContentReady = tracks.isNotEmpty(),
        )
        LocalSongLazyList(
            tracks = tracks,
            listState = artistDetailScroll.listState,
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

/**
 * 页内二级视图的头部（专辑 / 艺术家 / 文件夹 / 本地歌单详情）。
 *
 * 基于 M3E `TopAppBar`（[CpAppBarStyle.Small]）原生 `navigationIcon` / `title` /
 * `subtitle` / `actions` 槽位，替代原先手搓 `Row`。
 */
@Composable
internal fun DetailHeader(
    title: String,
    subtitle: String,
    coverUri: String?,
    fallbackIcon: ImageVector,
    circular: Boolean = false,
    onBack: () -> Unit,
    trailingActions: (@Composable () -> Unit)? = null,
) {
    CpTopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LocalCover(
                    coverUri = coverUri,
                    fallbackIcon = fallbackIcon,
                    modifier = Modifier.size(40.dp),
                    circular = circular,
                    corner = 10.dp,
                )
                CpText(
                    title,
                    maxLines = 1,
                    emphasized = true,
                )
            }
        },
        subtitle = if (subtitle.isNotBlank()) {
            {
                CpText(
                    subtitle,
                    maxLines = 1,
                )
            }
        } else {
            null
        },
        navigationIcon = {
            CpBackButton(
                onClick = onBack,
                modifier = Modifier.padding(start = 12.dp, end = 8.dp),
            )
        },
        actions = {
            trailingActions?.invoke()
        },
        style = CpAppBarStyle.Small,
        windowInsets = WindowInsets(0, 0, 0, 0),
    )
}

// ============ 通用零件 ============

/**
 * 本地库**唯一**的空态容器。
 *
 * 与列表同宽（[CpSpacing.pageMaxWidth]）+ 水平 [CpSpacing.pageHorizontal]：不收这两样的话，
 * 宽屏下空态卡片会贴着窗口最左，和上方的工具行 / 子页签明显错开。
 *
 * 收成一个槽而不是每个分支各写一遍 [StateSurface]：五个空态共用同一份度量。
 */
@Composable
internal fun LibraryEmptyState(content: @Composable () -> Unit) {
    StateSurface(
        Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = 8.dp),
    ) {
        content()
    }
}

/**
 * 「播放全部 + 随机播放」的 M3 Expressive split button。
 *
 * 抽出来的理由：这一对按钮在四个二级视图（本地歌单 / 文件夹 / 专辑 / 艺术家详情）
 * 里逐字写了四遍。改成 split button 后左侧主按钮承担「播放全部」，右侧固定宽度的
 * 胶囊承担「随机播放」—— 文案长度随语言变，但随机键的落点不会跟着漂。
 */
@Composable
internal fun LocalPlayAllRow(
    playAllLabel: String,
    enabled: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
) {
    val s = cpStrings()
    CpSplitButton(
        onLeadingClick = onPlayAll,
        leadingContent = {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            CpText(
                playAllLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        },
        onTrailingClick = onShuffle,
        trailingContent = {
            Icon(
                Icons.Filled.Shuffle,
                contentDescription = s.downloads.shuffleAll,
                modifier = Modifier.size(20.dp),
            )
        },
        enabled = enabled,
        trailingWidth = 68.dp,
        modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
            .padding(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = 8.dp)
            .height(56.dp),
    )
}

/**
 * 本地曲库的封面块（列表缩略图 / 栅格封面 / 文件夹图标共用的唯一实现）。
 *
 * @param corner 方角圆角（`Dp`）。**栅格封面传 28dp**（= `shapes.extraLarge`）：
 *   大块封面用 8dp 显得过方，而列表行 40–60dp 的缩略图用 20dp 又显得过圆 ——
 *   同一个组件两种尺寸，圆角必须由调用方按尺寸给。
 * @param circular 圆形头像（艺术家）。与 [corner] 互斥。
 *
 * ⚠️ 占位块**常驻最底层**（而不是「没有封面才画」）：封面 URI 有值但图还没到 / 已经挂了时，
 * 只画 AsyncImage 会留下一块空白，看起来像渲染坏了。
 */
@Composable
internal fun LocalCover(
    coverUri: String?,
    fallbackIcon: ImageVector,
    modifier: Modifier = Modifier,
    circular: Boolean = false,
    corner: Dp = 8.dp,
) {
    val shape = if (circular) CircleShape else RoundedCornerShape(corner)
    Box(
        modifier.clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        if (fallbackIcon == Icons.Filled.Album || fallbackIcon == Icons.AutoMirrored.Filled.QueueMusic) {
            CpCoverPlaceholder(
                modifier = Modifier.fillMaxSize(),
                corner = corner,
                animated = corner >= 16.dp,
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(cpNestedSurface()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    fallbackIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        if (!coverUri.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(coverUri, targetPx = 256),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/**
 * 歌曲排序菜单。
 *
 * 当前项带**方向箭头**（↑ / ↓）而不是另开一个「升序 / 降序」开关：重复点同一项即可
 * 翻转方向（见 `DownloadsScreenModel.toggleSongSort`）。箭头只在当前项上出现。
 *
 * 图标用 `Sort` 而不是 `MoreVert`：行尾的「更多」已经占用了 MoreVert 的语义，
 * 同一个页面里两个不同的按钮长得一样，用户读不出哪个是排序。
 * 非默认排序生效时图标点亮为主题色 —— 否则「默认顺序」与「已按大小降序」
 * 在界面上完全一样，看不出自己动过排序。
 */
@Composable
internal fun SortMenu(
    current: LocalLibrarySort,
    descending: Boolean,
    onSelect: (LocalLibrarySort) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val isDefault = current == LocalLibrarySort.TITLE && !descending
    val sortItems = LocalLibrarySort.entries.map { option ->
        val active = option == current
        CpContextMenuItem(
            label = if (active) {
                "${option.label} ${if (descending) "↓" else "↑"}"
            } else {
                option.label
            },
            isSelected = active,
            onClick = { onSelect(option) },
        )
    }
    CpAnchoredMenu(
        expanded = expanded,
        onDismiss = { expanded = false },
        items = sortItems,
    ) {
        IconButton(onClick = { expanded = true }) {
            Icon(
                Icons.AutoMirrored.Filled.Sort,
                contentDescription = cpStrings().library.sort,
                tint = if (isDefault) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 时长格式化：`3:45` / `1:02:03`。 */
internal fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    val mm = if (hours > 0 && minutes < 10) "0$minutes" else "$minutes"
    val ss = if (seconds < 10) "0$seconds" else "$seconds"
    return if (hours > 0) "$hours:$mm:$ss" else "$minutes:$ss"
}
