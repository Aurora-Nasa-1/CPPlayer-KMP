package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.presentation.home.HomePresenter
import cp.player.app.presentation.userprofile.ProfileUiState
import cp.player.app.ui.component.AlbumCoverCard
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpConfirmState
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpExpandableText
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.LazyScrollRow
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.ProfileBundle
import cp.player.core.music.TrackSummary

/**
 * 个人/艺人主页的专辑横向分区（含标题栏与加载更多卡片）。
 */
internal fun LazyListScope.userProfileAlbumsSection(
    bundle: ProfileBundle,
    state: ProfileUiState,
    totalAlbums: Int,
    s: CpStrings,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onPlayAlbum: (AlbumSummary) -> Unit,
    onLoadMoreAlbums: () -> Unit,
    onLoadAllAlbums: () -> Unit,
    onClearAlbumsLoadMoreError: () -> Unit,
) {
    // 有专辑数据就展示专辑横向轮播，紧承人物英雄图；超过 50 张时支持滑到底继续加载或一键加载全部
    if (bundle.albums.isEmpty()) return

    item(key = "albums-header") {
        SectionHeader(
            title = s.account.albumsSection,
            supportingText = if (state.albumsHasMore) {
                s.account.loadedOfTotalAlbums(bundle.albums.size, totalAlbums)
            } else {
                s.account.albumCount(bundle.albums.size)
            },
            modifier = Modifier.padding(
                start = CpSpacing.pageHorizontal,
                end = CpSpacing.pageHorizontal,
                top = 8.dp,
            ),
            action = if (state.albumsHasMore || state.fetchingAllAlbums) {
                {
                    if (state.fetchingAllAlbums || state.fetchingMoreAlbums) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CpLoadingIndicator(Modifier.size(18.dp))
                            CpText(
                                s.account.loadingMore,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        TextButton(onClick = onLoadAllAlbums) {
                            CpText(s.account.loadAllAlbums)
                        }
                    }
                }
            } else null,
        )
    }
    item(key = "albums-row") {
        LazyScrollRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = CpSpacing.pageHorizontal),
        ) {
            items(
                bundle.albums.size,
                key = { "album-${bundle.albums[it].resourceId.ifBlank { bundle.albums[it].id }}" },
            ) { index ->
                if (index >= bundle.albums.size - 5 &&
                    state.albumsHasMore &&
                    !state.fetchingMoreAlbums &&
                    state.albumsLoadMoreError == null
                ) {
                    LaunchedEffect(index, bundle.albums.size) {
                        onLoadMoreAlbums()
                    }
                }
                val album = bundle.albums[index]
                AlbumCoverCard(
                    album = album,
                    onClick = { onOpenAlbum(album) },
                    onPlayClick = { onPlayAlbum(album) },
                )
            }
            if (state.fetchingMoreAlbums || state.albumsLoadMoreError != null || state.albumsHasMore) {
                item(key = "albums-load-more") {
                    Surface(
                        onClick = {
                            when {
                                state.albumsLoadMoreError != null -> {
                                    onClearAlbumsLoadMoreError()
                                    onLoadMoreAlbums()
                                }
                                !state.fetchingMoreAlbums && state.albumsHasMore -> {
                                    onLoadMoreAlbums()
                                }
                            }
                        },
                        enabled = !state.fetchingMoreAlbums,
                        shape = MaterialTheme.shapes.extraLarge,
                        color = cpCardSurface(),
                        modifier = Modifier.size(160.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            when {
                                state.fetchingMoreAlbums -> {
                                    CpLoadingIndicator(Modifier.size(28.dp))
                                    Spacer(Modifier.height(10.dp))
                                    CpText(
                                        s.account.loadingMore,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                state.albumsLoadMoreError != null -> {
                                    CpText(
                                        s.library.loadFailedRetry,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    CpText(
                                        state.albumsLoadMoreError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                else -> {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = s.account.loadMoreAlbums,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    CpText(
                                        s.account.loadMoreAlbums,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 个人/艺人主页的热门及全部歌曲分区（含标签页切换、页内搜索、分页与折叠控制）。
 */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.userProfileSongsSection(
    songs: List<TrackSummary>,
    tabSongs: List<TrackSummary>,
    visibleSongs: List<TrackSummary>,
    filteredSongs: List<TrackSummary>,
    hasExtraSongs: Boolean,
    effectiveSongTab: ArtistSongTab,
    songsExpanded: Boolean,
    isArtistSearchActive: Boolean,
    isArtistSearching: Boolean,
    artistSearchQuery: String,
    artistSearchActiveQuery: String,
    artistSearchFocusRequester: FocusRequester,
    showSongsFooter: Boolean,
    totalSongs: Int,
    state: ProfileUiState,
    currentTrackId: String?,
    highlightedItemKey: String?,
    s: CpStrings,
    onSelectSongTab: (ArtistSongTab) -> Unit,
    onToggleSongsExpanded: () -> Unit,
    onExpandAndLoadAllSongs: () -> Unit,
    onToggleArtistSearch: () -> Unit,
    onArtistSearchQueryChange: (String) -> Unit,
    onArtistSearchEscape: () -> Boolean,
    onShufflePlay: () -> Unit,
    onLoadMoreSongs: () -> Unit,
    onLoadAllSongs: () -> Unit,
    onClearSongsLoadMoreError: () -> Unit,
    onSongClick: (TrackSummary, Int) -> Unit,
    onSongOptionsClick: (TrackSummary) -> Unit,
    songMenuActions: (TrackSummary, Int) -> SongMenuActions,
) {
    if (songs.isEmpty()) return

    item(key = "songs-header") {
        val songsTitle = when {
            !hasExtraSongs || effectiveSongTab == ArtistSongTab.HOT -> s.account.topSongs
            effectiveSongTab == ArtistSongTab.OTHER -> s.account.otherSongsSection
            else -> s.account.allSongsSection
        }
        val songsSupporting = when {
            isArtistSearching -> "${filteredSongs.size} / ${tabSongs.size}"
            effectiveSongTab == ArtistSongTab.HOT -> s.account.songCount(tabSongs.size)
            state.songsHasMore -> if (effectiveSongTab == ArtistSongTab.OTHER) {
                s.account.loadedOfTotalSongs(
                    tabSongs.size,
                    (totalSongs - HOT_SONG_COUNT).coerceAtLeast(tabSongs.size),
                )
            } else {
                s.account.loadedOfTotalSongs(songs.size, totalSongs)
            }
            else -> s.account.songCount(tabSongs.size)
        }
        SectionHeader(
            title = songsTitle,
            supportingText = songsSupporting,
            modifier = Modifier.padding(
                start = CpSpacing.pageHorizontal,
                end = CpSpacing.pageHorizontal,
                top = 12.dp,
            ),
            action = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasExtraSongs && effectiveSongTab != ArtistSongTab.HOT && state.songsHasMore) {
                        if (state.fetchingAllSongs) {
                            CpLoadingIndicator(Modifier.size(20.dp))
                        } else {
                            TextButton(onClick = onExpandAndLoadAllSongs) {
                                CpText(s.account.loadAllSongs)
                            }
                        }
                    }
                    ProfileHeaderIconButton(
                        icon = if (isArtistSearchActive) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (isArtistSearchActive) s.common.close else s.common.search,
                        contentColor = if (isArtistSearchActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        onClick = onToggleArtistSearch,
                    )
                    ProfileHeaderIconButton(
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = s.player.shuffle,
                        onClick = onShufflePlay,
                    )
                }
            },
        )
    }
    if (hasExtraSongs) {
        item(key = "songs-tabs") {
            val otherBadge = when {
                totalSongs > HOT_SONG_COUNT -> (totalSongs - HOT_SONG_COUNT).toString()
                songs.size > HOT_SONG_COUNT -> (songs.size - HOT_SONG_COUNT).toString()
                else -> null
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CpSpacing.pageHorizontal),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CpToggleChip(
                    checked = effectiveSongTab == ArtistSongTab.ALL,
                    onCheckedChange = { if (it) onSelectSongTab(ArtistSongTab.ALL) },
                    label = s.account.songTabAll,
                    badge = totalSongs.takeIf { it > 0 }?.toString(),
                )
                CpToggleChip(
                    checked = effectiveSongTab == ArtistSongTab.HOT,
                    onCheckedChange = { if (it) onSelectSongTab(ArtistSongTab.HOT) },
                    label = s.account.songTabHot,
                    badge = minOf(HOT_SONG_COUNT, songs.size).toString(),
                )
                CpToggleChip(
                    checked = effectiveSongTab == ArtistSongTab.OTHER,
                    onCheckedChange = { if (it) onSelectSongTab(ArtistSongTab.OTHER) },
                    label = s.account.songTabOther,
                    badge = otherBadge,
                )
            }
        }
    }
    if (isArtistSearchActive) {
        item(key = "artist-songs-search-bar") {
            CpSearchField(
                query = artistSearchQuery,
                onQueryChange = onArtistSearchQueryChange,
                onSubmit = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = CpSpacing.pageHorizontal,
                        end = CpSpacing.pageHorizontal,
                        top = 4.dp,
                        bottom = 4.dp,
                    ),
                placeholder = s.account.artistSongSearchHint,
                focusRequester = artistSearchFocusRequester,
                onEscape = onArtistSearchEscape,
            )
        }
    }
    if (isArtistSearching && filteredSongs.isEmpty()) {
        item(key = "artist-songs-search-empty") {
            ContentState(
                title = s.album.emptyTracks,
                message = if (state.fetchingMoreSongs || state.fetchingAllSongs) {
                    s.account.loadingMore
                } else {
                    s.album.noSearchMatch(artistSearchActiveQuery)
                },
                loading = state.fetchingMoreSongs || state.fetchingAllSongs,
            )
        }
    }
    if (!isArtistSearching && effectiveSongTab == ArtistSongTab.OTHER && tabSongs.isEmpty()) {
        item(key = "songs-other-state") {
            when {
                state.fetchingMoreSongs || state.fetchingAllSongs -> {
                    ContentState(
                        title = s.account.loadingOtherSongs,
                        loading = true,
                    )
                }
                state.songsLoadMoreError != null -> {
                    ContentState(
                        title = s.library.loadFailedRetry,
                        message = state.songsLoadMoreError,
                        error = true,
                        actionLabel = s.library.retry,
                        onAction = {
                            onClearSongsLoadMoreError()
                            onLoadMoreSongs()
                        },
                    )
                }
                else -> {
                    ContentState(title = s.account.noOtherSongs)
                }
            }
        }
    }
    items(visibleSongs.size, key = { "song-${visibleSongs[it].id}" }) { index ->
        val shouldAutoLoadMoreSongs = effectiveSongTab != ArtistSongTab.HOT &&
            (songsExpanded || isArtistSearching || effectiveSongTab == ArtistSongTab.OTHER)
        if (shouldAutoLoadMoreSongs &&
            index >= visibleSongs.size - 5 &&
            state.songsHasMore &&
            !state.fetchingMoreSongs &&
            state.songsLoadMoreError == null
        ) {
            LaunchedEffect(index, visibleSongs.size, effectiveSongTab) {
                onLoadMoreSongs()
            }
        }
        val track = visibleSongs[index]
        val songKey = "song-${track.id}"
        SongItem(
            track = track,
            index = index,
            total = visibleSongs.size,
            isCurrentlyPlaying = track.id == currentTrackId,
            modifier = Modifier
                .padding(horizontal = CpSpacing.pageHorizontal)
                .animateItem()
                .smartScrollHighlight(highlightedItemKey == songKey),
            onClick = { onSongClick(track, index) },
            onOptionsClick = { onSongOptionsClick(track) },
            actions = songMenuActions(track, index),
        )
    }
    if (showSongsFooter) {
        item(key = "songs-footer") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = CpSpacing.pageHorizontal),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val showPagingControls = effectiveSongTab != ArtistSongTab.HOT &&
                    (songsExpanded || isArtistSearching || effectiveSongTab == ArtistSongTab.OTHER)
                if (showPagingControls) {
                    when {
                        state.fetchingMoreSongs || state.fetchingAllSongs -> {
                            Row(
                                modifier = Modifier.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CpLoadingIndicator(Modifier.size(22.dp))
                                CpText(
                                    s.account.loadingMore,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        state.songsLoadMoreError != null -> {
                            Surface(
                                onClick = {
                                    onClearSongsLoadMoreError()
                                    onLoadMoreSongs()
                                },
                                shape = MaterialTheme.shapes.large,
                                color = cpCardSurface(),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    CpText(
                                        s.library.loadFailedRetry,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    CpText(
                                        state.songsLoadMoreError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        state.songsHasMore && !isArtistSearching -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = onLoadMoreSongs) {
                                    CpText(s.account.loadMoreSongs)
                                }
                                TextButton(onClick = onLoadAllSongs) {
                                    CpText(s.account.loadAllSongs)
                                }
                            }
                        }
                    }
                }
                if (!isArtistSearching && effectiveSongTab != ArtistSongTab.OTHER && tabSongs.size > SONG_PREVIEW) {
                    TextButton(
                        onClick = onToggleSongsExpanded,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val toggleText = when {
                            songsExpanded -> s.player.collapse
                            effectiveSongTab == ArtistSongTab.ALL && state.songsHasMore ->
                                s.account.expandAllSongsWithMore(songs.size, totalSongs)
                            else -> s.account.expandAllSongs(tabSongs.size)
                        }
                        CpText(toggleText)
                    }
                }
            }
        }
    }
}

/**
 * 个人/艺人主页的歌单分区。
 */
internal fun LazyListScope.userProfilePlaylistsSection(
    playlists: List<PlaylistSummary>,
    isMe: Boolean,
    s: CpStrings,
    playlistActions: HomePresenter,
    confirm: CpConfirmState,
    highlightedItemKey: String?,
    onPlaylistClick: (PlaylistSummary) -> Unit,
    onPlaylistOptionsClick: (PlaylistSummary) -> Unit,
) {
    if (playlists.isEmpty()) return

    item(key = "playlists-header") {
        SectionHeader(
            title = s.account.playlistsSection,
            supportingText = s.account.playlistCount(playlists.size),
            modifier = Modifier.padding(
                start = CpSpacing.pageHorizontal,
                end = CpSpacing.pageHorizontal,
                top = 12.dp,
            ),
        )
    }
    items(playlists.size, key = { "pl-${playlists[it].resourceId}" }) { index ->
        val playlist = playlists[index]
        val owner = playlistActions.isPlaylistOwner(playlist)
        val askDelete: () -> Unit = {
            requestPlaylistDeleteConfirm(confirm, playlistActions, playlist, owner, s)
        }
        val menuActions = if (playlistActions.isServerPlaylist(playlist)) {
            PlaylistMenuActions(
                isOwner = owner,
                isFavorite = true,
                onPlay = { playlistActions.playPlaylist(playlist, s) },
                onAddToQueue = { playlistActions.queuePlaylist(playlist, s) },
                onDownload = {
                    confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                        playlistActions.downloadPlaylist(playlist, s)
                    }
                },
                onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
                onToggleFavorite = if (!owner) askDelete else null,
                onDelete = if (owner) askDelete else null,
            )
        } else {
            null
        }
        Box(
            Modifier
                .animateItem()
                .padding(horizontal = CpSpacing.pageHorizontal),
        ) {
            PlaylistItem(
                playlist = playlist,
                isOwner = isMe,
                modifier = Modifier
                    .padding(vertical = 1.dp)
                    .smartScrollHighlight(highlightedItemKey == "pl-${playlist.resourceId}"),
                onClick = { onPlaylistClick(playlist) },
                onOptionsClick = { onPlaylistOptionsClick(playlist) },
                menuActions = menuActions,
            )
        }
    }
}

/**
 * 锚定菜单与底部弹层共用的「删除歌单 / 取消收藏」二次确认请求。
 */
internal fun requestPlaylistDeleteConfirm(
    confirm: CpConfirmState,
    playlistActions: HomePresenter,
    playlist: PlaylistSummary,
    owner: Boolean,
    s: CpStrings,
) {
    confirm.request(
        title = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
        message = if (owner) {
            s.library.deletePlaylistMessage(playlist.name)
        } else {
            s.library.unfavoritePlaylistMessage(playlist.name)
        },
        // 与侧栏 / 歌单详情页同一条规则：删除用通用「确定」，取消收藏直接点出动作。
        confirmLabel = if (owner) s.common.confirm else s.library.unfavoritePlaylist,
        destructive = owner,
        onConfirm = { playlistActions.deleteOrUnsubscribePlaylist(playlist, s) },
    )
}

@Composable
private fun ProfileHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(44.dp).cpPressScale(pressedScale = 0.90f),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = contentColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * M3E 音乐人沉浸式英雄区（移动端）：通栏大图渐隐融入页面底色，左下角锚定大字艺名与精炼统计胶囊。
 *
 * 桌面端（`fullBleed = false`）走方形头像布局：头像是方图，塞进通栏横幅只能靠
 * `ContentScale.Crop` 把左右裁掉一大半（宽度常是高度的数倍），人脸基本被切完。
 * 故桌面端改为左边方图、右边艺名与统计胶囊，通栏只留底色，不再吃头像图本身。
 * 无头像时回落色调渐变容器 + onSurface 文本，避免图上白字失效。
 *
 * 双重身份（同时是用户）时在统计旁显示「用户 · 音乐人」标签，
 * 且身份计数都出现：艺人侧专辑数、用户侧歌单数与关注数。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArtistEditorialHero(
    bundle: ProfileBundle,
    fullBleed: Boolean,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val pageBg = cpPageSurface()
    val hasCover = !bundle.avatarUrl.isNullOrBlank()
    val heroHeight = 324.dp
    val heroShape = MaterialTheme.shapes.extraLarge
    val fallbackBrush = remember(colors.primaryContainer, colors.tertiaryContainer, pageBg) {
        Brush.verticalGradient(
            0.0f to colors.primaryContainer,
            0.55f to colors.tertiaryContainer.copy(alpha = 0.65f),
            1.0f to pageBg,
        )
    }
    val scrimBrush = remember(pageBg) {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.40f to Color.Transparent,
            0.76f to pageBg.copy(alpha = 0.72f),
            1.0f to pageBg,
        )
    }
    val avatarSize = 196.dp
    val heroStats: @Composable () -> Unit = {
        // 桌面面板是 primaryContainer 渐变底，胶囊用卡片面色（cpCardSurface）+ 内容色文字；
        // 移动端压在头像大图上，仍走半透明 surfaceContainerHigh，二者不能混用（见参数说明）。
        val pillColor = if (fullBleed) colors.surfaceContainerHigh.copy(alpha = 0.78f) else cpCardSurface()
        val pillTextColor = if (fullBleed) colors.onSurfaceVariant else colors.onPrimaryContainer.copy(alpha = 0.82f)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (bundle.isArtist) {
                ProfileStatPill(
                    text = "${bundle.albumCount} ${s.account.statAlbums}",
                    containerColor = pillColor,
                    contentColor = pillTextColor,
                )
            }
            if (bundle.isUser) {
                ProfileStatPill(
                    text = "${bundle.playlistCount} ${s.account.statPlaylists}",
                    containerColor = pillColor,
                    contentColor = pillTextColor,
                )
                ProfileStatPill(
                    text = "${bundle.follows} ${s.account.statFollowing}",
                    containerColor = pillColor,
                    contentColor = pillTextColor,
                )
            }
            if (bundle.followeds > 0) {
                ProfileStatPill(
                    text = "${bundle.followeds} ${s.account.statFollowers}",
                    containerColor = pillColor,
                    contentColor = pillTextColor,
                )
            }
            ProfileRoleLabel(
                bundle,
                s.account.roleUserAndArtist,
                s.account.roleUser,
                s.account.roleArtist,
                containerColorOverride = pillColor,
                textColorOverride = pillTextColor,
            )
        }
    }

    Column(Modifier.fillMaxWidth()) {
        if (fullBleed) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
                    .background(fallbackBrush),
            ) {
                if (hasCover) {
                    AsyncImage(
                        model = rememberCoverImageRequest(bundle.avatarUrl, targetPx = 1024),
                        contentDescription = bundle.nickname,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(Modifier.fillMaxSize().background(scrimBrush))
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = CpSpacing.pageHorizontal, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpText(
                        text = bundle.nickname.ifBlank { s.account.unknownUser },
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.onSurface,
                        maxLines = 2,
                    )
                    heroStats()
                }
            }
        } else {
            // 桌面（fullBleed = false）：方形头像 + 右侧身份区。
            // 早先头像 Box 直接贴面板左缘、占满整高，读起来像一张被拉伸的海报边条；
            // 现在头像缩进面板 20dp、28dp 圆角 + 头像取色辉光 + 顶部一道高光边，
            // 与专辑 / 歌单详情页的封面处理（PlaylistHeaderParts / AlbumHeaderParts）同款语言。
            val isDark = LocalIsDarkTheme.current
            val ambientTint = remember(bundle.avatarUrl, isDark, colors.primary) {
                bundle.avatarUrl?.takeIf { it.isNotBlank() }?.let {
                    CoverFluidPaletteCache.get(it, isDark)?.firstOrNull()
                } ?: colors.primary
            }
            val highlightBorder = remember(isDark) {
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (isDark) 0.18f else 0.50f),
                        Color.White.copy(alpha = if (isDark) 0.03f else 0.12f),
                    ),
                )
            }
            val onContainer = colors.onPrimaryContainer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CpSpacing.pageHorizontal, vertical = 4.dp)
                    .clip(heroShape)
                    .background(fallbackBrush),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 20.dp, top = 20.dp, bottom = 20.dp)
                        .drawBehind {
                            val center = Offset(size.width / 2f, size.height * 0.52f)
                            val radius = size.maxDimension * 0.92f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to ambientTint.copy(alpha = if (isDark) 0.22f else 0.12f),
                                    0.6f to ambientTint.copy(alpha = if (isDark) 0.07f else 0.04f),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = radius,
                                ),
                                radius = radius,
                                center = center,
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier
                            .size(avatarSize)
                            .border(1.dp, highlightBorder, heroShape),
                        shape = heroShape,
                        color = colors.surfaceContainerHigh,
                        shadowElevation = 6.dp,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            CpCoverPlaceholder(
                                modifier = Modifier.fillMaxSize(),
                                corner = 28.dp,
                                animated = false,
                            )
                            if (hasCover) {
                                AsyncImage(
                                    model = rememberCoverImageRequest(bundle.avatarUrl, targetPx = 1024),
                                    contentDescription = bundle.nickname,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 24.dp, end = 20.dp, top = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 艺名：桌面用 CpExpTitle.hero（36/38sp 的编辑式大标题）+ 自动缩字兜底，
                    // 长名字在窄栏里自动缩到 16sp 而不是被省略号切掉；颜色取面板内容色，
                    // 不用 onSurface —— 面板是 primaryContainer 渐变（见 AlbumTitle 同款注释）。
                    val artistName = bundle.nickname.ifBlank { s.account.unknownUser }
                    CpAutoSizeText(
                        text = artistName,
                        style = CpExpTitle.hero(artistName),
                        color = onContainer,
                        maxLines = 2,
                        minFontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(onContainer.copy(alpha = 0.14f)),
                    )
                    heroStats()
                }
            }
        }
        bundle.signature?.takeIf { it.isNotBlank() }?.let { signature ->
            CpExpandableText(
                text = signature.trim(),
                collapsedMaxLines = 3,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = CpSpacing.pageHorizontal, vertical = 6.dp),
            )
        }
    }
}
