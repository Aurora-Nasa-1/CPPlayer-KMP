package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollRow
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistCoverCard
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.isTabletLayout
import cp.player.app.ui.component.rememberPressLatch
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.rememberCpCornerShape
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.RankingSummary
import cp.player.core.music.TrackSummary

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopHomeMasthead(
    subtitle: String,
    posterWallLabel: String,
    onOpenAlbumWall: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val greeting = homeTimeGreeting()
    val layout = LocalContentLayout.current
    val compact = layout?.short == true || layout?.largeText == true || layout?.useWideFeed == false
    val chromeActive = LocalWindowChromeActive.current
    // 平板宽轨已有 rail 搜索 FAB + 壳层顶栏搜索，页头再放一颗就是第三个搜索入口；
    // 桌面端没有系统标题栏时的窗口 chrome 仍靠这颗（!chromeActive 分支不变）。
    val isTablet = isTabletLayout()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CpText(
                text = greeting,
                style = if (compact) Type.headlineSmallEmphasized else Type.headlineLargeEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (!compact && subtitle.isNotBlank()) {
                CpText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (posterWallLabel.isNotBlank()) {
                if (compact) {
                    FilledTonalIconButton(onClick = onOpenAlbumWall, shapes = IconButtonDefaults.shapes()) {
                        Icon(cp.player.app.ui.wall.PosterWallIcon, posterWallLabel)
                    }
                } else {
                    FilledTonalButton(onClick = onOpenAlbumWall, shapes = ButtonDefaults.shapes()) {
                        Icon(cp.player.app.ui.wall.PosterWallIcon, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText(posterWallLabel)
                    }
                }
            }
            if (!chromeActive && !isTablet) {
                FilledTonalIconButton(
                    onClick = onOpenSearch,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = cpStrings().navigation.tabSearch)
                }
            }
        }
    }
}

// ============================================================ 最近播放轨道

/**
 * 「最近播放」从 2×4 等分网格改成**横向轨道**：每张卡更宽（320dp），曲名不再被截成两三个字，
 * 并且只占一行高度 —— 首屏因此能往上提一整段。
 */
@Composable
internal fun DesktopRecentRail(
    tracks: List<TrackSummary>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: (TrackSummary, Int) -> Unit,
    onOptions: (TrackSummary) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tracks.isEmpty()) return
    val s = cpStrings()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 不足一屏时优先显示完整曲目，否则露出下一张卡片，提示横滑。
        val available = (maxWidth - 4.dp).coerceAtLeast(0.dp)
        val visible = minOf(tracks.size, ((available + 12.dp) / 264.dp).toInt().coerceIn(1, 5))
        val peek = if (visible < tracks.size) 48.dp else 0.dp
        val cardWidth = ((available - 12.dp * (visible - 1) - peek) / visible)
            .coerceIn(212.dp, 360.dp).coerceAtMost(available)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader(
                title = s.home.recentTitle,
                compact = true,
                action = {
                    TextButton(onClick = onOpenAll) { CpText(s.library.seeAll) }
                },
            )
            LazyScrollRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                itemsIndexed(tracks, key = { index, track -> "${track.id}-$index" }) { index, track ->
                    RecentRailCard(
                        track = track,
                        isCurrent = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlay(track, index) },
                        onOptions = { onOptions(track) },
                        modifier = Modifier.width(cardWidth),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecentRailCard(
    track: TrackSummary,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val s = cpStrings()
    val interactionSource = remember { MutableInteractionSource() }
    val rawPressed by interactionSource.collectIsPressedAsState()
    val latchedPressed = rememberPressLatch(rawPressed, holdMillis = 110L)
    val cardCorner by animateDpAsState(
        targetValue = when {
            latchedPressed -> 14.dp
            isCurrent -> 34.dp
            else -> 20.dp
        },
        animationSpec = CpMotion.spatialFast(),
        label = "recentRailCardCorner",
    )
    val coverCorner by animateDpAsState(
        targetValue = if (isCurrent) 24.dp else 14.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "recentRailCoverCorner",
    )
    val subtitleColor = if (isCurrent) scheme.onSecondaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 72.dp)
            .cpPressScale(interactionSource, pressedScale = 0.98f),
        shape = rememberCpCornerShape(cardCorner),
        color = if (isCurrent) scheme.secondaryContainer else cpCardSurface(),
        contentColor = if (isCurrent) scheme.onSecondaryContainer else scheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(48.dp).clip(rememberCpCornerShape(coverCorner))) {
                CpCoverPlaceholder(Modifier.fillMaxSize(), corner = coverCorner, animated = false)
                if (!track.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = rememberCoverImageRequest(track.coverUrl, targetPx = 192),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (isCurrent) {
                    CpPlayingEqualizer(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp),
                        isPlaying = isPlaying,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                CpText(
                    text = track.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                CpText(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1,
                )
            }
            IconButton(
                onClick = onOptions,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = subtitleColor,
                ),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = s.contextMenu.moreActions,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

// ============================================================ 发现歌单轮播

/**
 * 「发现歌单」：横向大卡轨道（卡宽随可用宽度走，600dp 约 176dp、宽屏 212dp，都是正方形）。
 *
 * ⚠️ 这里**不能**用 `HorizontalMultiBrowseCarousel`：它的滚轮只做 Final 兜底，
 * 而首页这层 ScrollColumn 几乎永远还能继续纵向滚，滚轮永远轮不到轮播上，
 * 用户看到的就是「没有横向滚动机制」；页面不够宽时它还会把 preferredItemWidth
 * 挤进单屏，右边缘那张卡被压成一条竖边。`LazyScrollRow` 有原生横向拖拽、
 * 滚轮到页尾才接管的接力语义，以及底部桌面滚动条，桌面/窄窗口共用同一条路。
 */
@Composable
internal fun DesktopPlaylistStage(
    playlists: List<PlaylistSummary>,
    loading: Boolean,
    onOpen: (PlaylistSummary) -> Unit,
    onPlay: (PlaylistSummary) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = s.home.discoveryTitle,
            compact = true,
            action = if (trailing != null) {
                { trailing() }
            } else {
                null
            },
        )
        if (loading && playlists.isEmpty()) {
            // 占位走等分 weight，不写死宽度：窄窗口下四张 196dp 的空卡会横向溢出页面。
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(3) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(260.dp)
                            .clip(cp.player.app.ui.theme.rememberCpCornerShape(28.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    )
                }
            }
            return@Column
        }
        if (playlists.isEmpty()) return@Column
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 卡宽随可用宽度走（600dp 约 176dp、宽屏 212dp），高度与卡片正方形保持 1:1，无底部空带。
            val itemWidth = (maxWidth / 3.4f).coerceIn(172.dp, 212.dp)
            LazyScrollRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                val playlistKeys = uniqueLazyKeys(playlists) { "playlist:${it.resourceId}:${it.id}" }
                itemsIndexed(
                    playlists,
                    // 与 LibraryScreen 一致：resourceId 可能为空/重复，拼上 id 才唯一。
                    key = { index, _ -> playlistKeys[index] },
                ) { _, playlist ->
                    PlaylistCoverCard(
                        playlist = playlist,
                        onClick = { onOpen(playlist) },
                        onPlayClick = { onPlay(playlist) },
                        fillWidth = true,
                        fillHeight = true,
                        modifier = Modifier
                            .width(itemWidth)
                            .aspectRatio(1f),
                    )
                }
            }
        }
    }
}

// ============================================================ 排行榜板

/**
 * 「排行榜」从 3×2 封面卡栅格改成**一块榜单板**：一行四列，每列是「大号名次 + 封面 + 榜名」，
 * 首列加宽（1.35 : 1 : 1 : 1）做出主次；整块只占一行高度，比六张封面卡省一半竖向空间。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopChartBoard(
    rankings: List<RankingSummary>,
    onOpenRanking: (RankingSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (rankings.isEmpty()) return
    val s = cpStrings()
    // 按实际宽度分列：桌面一行四列，600dp 平板一行两列（每列至少约 280dp 才放得下名次+封面+榜名）。
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 840.dp) 2 else 4
        val items = rankings.take(columns * 2)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader(title = s.home.rankingTitle, compact = true)
            items.chunked(columns).forEach { rowItems ->
                Row(
                    Modifier.fillMaxWidth().height(112.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    rowItems.forEach { ranking ->
                        val index = rankings.indexOf(ranking)
                        ChartBoardTile(
                            ranking = ranking,
                            index = index,
                            featured = index == 0,
                            onClick = { onOpenRanking(ranking) },
                            modifier = Modifier
                                .weight(if (index == 0) 1.25f else 1f)
                                .fillMaxHeight(),
                        )
                    }
                    repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ChartBoardTile(
    ranking: RankingSummary,
    index: Int,
    featured: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val s = cpStrings()
    val interactionSource = remember { MutableInteractionSource() }
    val rawPressed by interactionSource.collectIsPressedAsState()
    val latchedPressed = rememberPressLatch(rawPressed, holdMillis = 110L)
    val tileCorner by animateDpAsState(
        targetValue = if (latchedPressed) 18.dp else 28.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "chartBoardTileCorner",
    )
    Surface(
        onClick = {
            CoverFlight.openPlaylist(ranking.resourceId, ranking.coverUrl)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier.cpPressScale(interactionSource, pressedScale = 0.98f),
        shape = rememberCpCornerShape(tileCorner),
        color = if (featured) scheme.surfaceContainerHigh else cpCardSurface(),
        contentColor = scheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = if (featured) 18.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (featured) 16.dp else 12.dp),
        ) {
            CpText(
                text = "${index + 1}",
                style = CpTypography.timecode(
                    if (featured) {
                        MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Black)
                    } else {
                        MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black)
                    },
                ),
                color = scheme.primary.copy(alpha = if (featured) 0.9f else 0.55f),
                maxLines = 1,
            )
            Box(Modifier.size(if (featured) 56.dp else 48.dp).clip(RoundedCornerShape(16.dp))) {
                CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 16.dp, animated = false)
                if (!ranking.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = rememberCoverImageRequest(ranking.coverUrl, targetPx = 192),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = ranking.name,
                    style = if (featured) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                val meta = listOfNotNull(
                    ranking.updateFrequency,
                    s.contextMenu.trackCount(ranking.trackCount),
                ).joinToString(" · ")
                CpText(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (featured) {
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ============================================================ 新碟 / 歌手轨道

/** 新碟上架：横向轨道（150dp 小封面），与排行榜板一起构成「编辑推荐」的两条视线。 */
@Composable
internal fun DesktopNewAlbumRail(
    albums: List<AlbumSummary>,
    onOpen: (AlbumSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (albums.isEmpty()) return
    val s = cpStrings()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = s.home.newAlbumsTitle, compact = true)
        LazyScrollRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            val albumKeys = uniqueLazyKeys(albums) { it.resourceId }
            itemsIndexed(albums, key = { index, _ -> albumKeys[index] }) { _, album ->
                Column(
                    Modifier
                        .width(150.dp)
                        .cpBounceClickable(onClick = { onOpen(album) }),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(cp.player.app.ui.theme.rememberCpCornerShape(20.dp)),
                    ) {
                        CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 20.dp, animated = false)
                        if (!album.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = rememberCoverImageRequest(album.coverUrl, targetPx = 384),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    CpText(
                        text = album.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    CpText(
                        text = album.artistName ?: s.home.unknownArtist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 热门歌手：横向轨道 + 圆形头像，比等分圆形栅格更松，也更容易一眼扫过。 */
@Composable
internal fun DesktopArtistRail(
    artists: List<ArtistSummary>,
    onOpen: (ArtistSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (artists.isEmpty()) return
    val s = cpStrings()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = s.home.hotArtistsTitle, compact = true)
        LazyScrollRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            val artistKeys = uniqueLazyKeys(artists) { it.resourceId }
            itemsIndexed(artists, key = { index, _ -> artistKeys[index] }) { _, artist ->
                Column(
                    Modifier
                        .width(104.dp)
                        .cpBounceClickable(onClick = { onOpen(artist) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(92.dp)) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), CircleShape),
                        ) {
                            CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 92.dp, animated = false)
                        }
                        if (!artist.avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = rememberCoverImageRequest(artist.avatarUrl, targetPx = 256),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        }
                    }
                    CpText(
                        text = artist.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
