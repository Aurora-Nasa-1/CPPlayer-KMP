package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.recent.isRecentTrackPlayable
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpContainedLoadingIndicator
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LazyScrollRow
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.PlaylistCoverCard
import cp.player.app.ui.component.ProvideCpTextFullDisplay
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.component.desktopScrollbarGutter
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.rememberSmartScrollState
import cp.player.app.ui.component.rememberTrackMenuActions
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.model.HomeUiState
import cp.player.core.insights.AnnualReportData
import cp.player.core.music.TrackSummary

// ============================================================ 桌面

/**
 * 桌面首页「继续收听」横条展示条数。
 *
 * ⚠️ 改版说明（2026-10-02）：这个值**曾经**与左侧「每日推荐」的 5 行曲目卡绑定
 * （12 条按两列 = 6 行，两卡等高）。L2 之后「最近播放」已从并排巨卡变成一条
 * **横向滚动条**，高度由卡片自身决定、不再参与任何底部对齐，
 * 因此**这层绑定已解除** —— 但仍然只展示 [DESKTOP_RECENT_COUNT] 条，
 * 完整列表走「更多」进 `RecentPlaysScreen`。
 */
private const val DESKTOP_RECENT_COUNT = 12

@Composable
internal fun DesktopHomeLayout(
    state: HomeUiState,
    local: Boolean,
    recentTracks: List<TrackSummary>,
    currentTrackId: String?,
    isPlaying: Boolean,
    nowPlayingState: State<NowPlayingSnapshot>,
    actions: HomeActions,
    annualBannerReport: AnnualReportData? = null,
) {
    val s = cpStrings()
    val home = s.home
    val sectionOffsets = remember { mutableMapOf<String, Int>() }
    val smartScroll = rememberSmartScrollState(
        routeKey = "tab:home",
        isContentReady = state.hasAnyContent,
        isFeedLikePage = true,
        respondToActiveTabTap = true,
        resolveSectionAtScroll = { scrollPx ->
            sectionOffsets.entries
                .filter { it.value <= scrollPx + 120 }
                .maxByOrNull { it.value }
                ?.key
        },
        resolveScrollForSection = { secId -> sectionOffsets[secId] },
    )
    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val layout = contentLayout(maxWidth, maxHeight, LocalDensity.current.fontScale)
        val horizontalPadding = layout.sidePadding
        val contentWidth = (minOf(maxWidth, CpSpacing.pageMaxWidth) - horizontalPadding * 2 - desktopScrollbarGutter).value
        val compact = contentWidth < 840f || layout.largeText
        val recentItems = recentTracks.take(DESKTOP_RECENT_COUNT)

        ScrollColumn(
            modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
            state = smartScroll.scrollState,
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = layout.topPadding,
                bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + CpSpacing.formBottomInset,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                // ⚠️ 顺序不能反：`fillMaxWidth()` 会把 min/max 都钉死成可用宽度，
                // 之后 `widthIn(max = …)` 拿到的入参约束已是固定值，clamp 后等于没写。
                modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(layout.sectionGap),
            ) {
                DesktopHomeMasthead(
                    subtitle = home.subtitle,
                    posterWallLabel = if (local) "" else home.posterWall,
                    onOpenAlbumWall = actions.onOpenAlbumWall,
                    onOpenSearch = actions.onOpenSearch,
                )

                annualBannerReport?.let { report ->
                    HomeAnnualRecapBanner(
                        report = report,
                        onOpen = { actions.onOpenAnnualReport(report.year) },
                        onDismiss = { actions.onDismissAnnualBanner(report.year) },
                        compact = contentWidth < 540f,
                    )
                }

                if (state.dailySongs.isNotEmpty() || local) {
                    HomeFocus(state.dailySongs, actions, nowPlayingState, local)
                } else if (state.banners.isNotEmpty()) {
                    BannerCarousel(
                        banners = state.banners,
                        onClick = actions.onBannerClick,
                        modifier = Modifier.fillMaxWidth(),
                        height = CpSpacing.desktopFocusHeight,
                    )
                }

                HomeQuickEntries(actions, dailyAvailable = state.dailySongs.isNotEmpty(), local = local)

                DesktopRecentRail(
                    tracks = recentItems,
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    onPlay = actions.onRecentTrackClick,
                    onOptions = actions.onTrackOptions,
                    onOpenAll = actions.onOpenRecentPlays,
                )

                if (state.visiblePlaylists.isNotEmpty() || state.playlistSourceLoading) {
                    DesktopPlaylistStage(
                        playlists = state.visiblePlaylists,
                        loading = state.playlistSourceLoading,
                        onOpen = actions.onOpenPlaylist,
                        onPlay = actions.onPlayPlaylist,
                        trailing = {
                            PlaylistSourceChips(
                                selected = state.playlistSource,
                                onChange = actions.onPlaylistSourceChange,
                            )
                        },
                        modifier = Modifier.onGloballyPositioned { coords ->
                            sectionOffsets["discovery"] = coords.positionInParent().y.toInt()
                        },
                    )
                }

                // ── 排行榜板 + 新碟轨道：一横一纵两种版式族，不再是两块同构栅格 ──
                if (state.rankings.isNotEmpty()) {
                    DesktopChartBoard(
                        rankings = state.rankings,
                        onOpenRanking = actions.onOpenRanking,
                        modifier = Modifier.onGloballyPositioned { coords ->
                            sectionOffsets["ranking"] = coords.positionInParent().y.toInt()
                        },
                    )
                }

                if (state.newAlbums.isNotEmpty()) {
                    DesktopNewAlbumRail(
                        albums = state.newAlbums,
                        onOpen = actions.onOpenAlbum,
                        modifier = Modifier.onGloballyPositioned { coords ->
                            sectionOffsets["new_albums"] = coords.positionInParent().y.toInt()
                        },
                    )
                }

                if (state.hotArtists.isNotEmpty()) {
                    DesktopArtistRail(
                        artists = state.hotArtists,
                        onOpen = actions.onOpenArtist,
                        modifier = Modifier.onGloballyPositioned { coords ->
                            sectionOffsets["hot_artists"] = coords.positionInParent().y.toInt()
                        },
                    )
                }

                if (state.newSongs.isNotEmpty() || state.newSongsLoading) {
                    // ⚠️ 必须是**开放式**区块（contained = false）：`SongItem` 自己已经是一张
                    // 带底色的行卡，再套一层 Bento 容器就是「卡里套卡」，行与行之间那层容器色
                    // 会被读成背景错位。排行榜板 / 轨道 / 轮播全都直接落在页面底色上，这里同理。
                    HomeSectionCard(
                        title = home.newSongsTitle,
                        subtitle = home.newSongsSubtitle,
                        contained = false,
                        modifier = Modifier.onGloballyPositioned { coords ->
                            sectionOffsets["new_songs"] = coords.positionInParent().y.toInt()
                        },
                        trailing = {
                            NewSongRegionChips(
                                selected = state.newSongRegion,
                                onChange = actions.onNewSongRegionChange,
                            )
                        },
                    ) {
                        if (state.newSongsLoading && state.newSongs.isEmpty()) {
                            HomeLoadingBox()
                        } else {
                            NewSongGrid(
                                songs = state.newSongs.take(if (compact) 8 else 9),
                                columns = if (compact) 2 else 3,
                                onPlay = actions.onNewSongPlay,
                                onOptions = actions.onTrackOptions,
                            )
                        }
                    }
                }

                val homeError = state.error
                if (homeError != null && !local) {
                    HomeErrorStateCard(
                        errorMessage = homeError,
                        onRetry = actions.onRefresh,
                    )
                }

                if (state.isEmptyHome && !local) HomeEmptyStateCard()
            }
        }
    }
}

// ============================================================ 移动

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileHomeLayout(
    state: HomeUiState,
    local: Boolean,
    recentTracks: List<TrackSummary>,
    actions: HomeActions,
    annualBannerReport: AnnualReportData? = null,
) {
    val s = cpStrings()
    val home = s.home
    val layout = LocalContentLayout.current ?: LocalWindowInfo.current.containerDpSize.let {
        contentLayout(it.width, it.height, LocalDensity.current.fontScale)
    }
    val needsHeader = LocalMobileTabChrome.current == null
    val hasFocus = state.dailySongs.isNotEmpty() || local
    val mobileSectionKeys = remember(
        needsHeader, hasFocus, local, state.error, state.isEmptyHome,
        state.dailySongs.isNotEmpty(),
        annualBannerReport != null,
        recentTracks.isNotEmpty(),
        state.banners.isNotEmpty(),
        state.visiblePlaylists.isNotEmpty() || state.playlistSourceLoading,
        state.rankings.isNotEmpty(),
        state.newAlbums.isNotEmpty(),
        state.hotArtists.isNotEmpty(),
        state.newSongs.isNotEmpty() || state.newSongsLoading,
    ) {
        buildList {
            if (needsHeader) add("header")
            if (hasFocus) add("hero")
            add("quick_explore")
            if (state.dailySongs.isNotEmpty()) add("daily")
            if (annualBannerReport != null) add("annual_recap")
            if (state.visiblePlaylists.isNotEmpty() || state.playlistSourceLoading) {
                add("discovery")
                add("discovery_row")
            }
            if (recentTracks.isNotEmpty()) add("recent")
            if (state.banners.isNotEmpty()) add("banner")
            if (state.rankings.isNotEmpty()) {
                add("ranking")
                add("ranking_row")
            }
            if (state.newAlbums.isNotEmpty()) {
                add("new_albums")
                add("new_albums_row")
            }
            if (state.hotArtists.isNotEmpty()) {
                add("hot_artists")
                add("hot_artists_row")
            }
            if (state.newSongs.isNotEmpty() || state.newSongsLoading) {
                add("new_songs")
                add("new_songs_list")
            }
            if (state.error != null && !local) add("error")
            if (state.isEmptyHome && !local) add("empty")
        }
    }
    val smartScroll = rememberSmartLazyListState(
        routeKey = "tab:home",
        itemKeys = mobileSectionKeys,
        isContentReady = state.hasAnyContent,
        isFeedLikePage = true,
        respondToActiveTabTap = true,
        sectionIdOfIndex = { idx -> mobileSectionKeys.getOrNull(idx)?.removeSuffix("_row")?.removeSuffix("_list") },
    )
    LazyScrollColumn(
        modifier = Modifier.fillMaxSize(),
        autoHideScrollbar = true,
        state = smartScroll.listState,
        contentPadding = PaddingValues(
            top = layout.topPadding,
            bottom = CpSpacing.formBottomInset,
            start = layout.sidePadding,
            end = layout.sidePadding,
        ),
        verticalArrangement = Arrangement.spacedBy(layout.sectionGap),
    ) {
        if (needsHeader) {
            item(key = "header") {
                DesktopHomeMasthead(
                    subtitle = home.subtitle,
                    posterWallLabel = if (local) "" else home.posterWall,
                    onOpenAlbumWall = actions.onOpenAlbumWall,
                    onOpenSearch = actions.onOpenSearch,
                )
            }
        }
        if (hasFocus) {
            item(key = "hero") { HomeFocus(state.dailySongs, actions, local = local) }
        }
        item(key = "quick_explore") {
            HomeQuickEntries(actions, dailyAvailable = state.dailySongs.isNotEmpty(), local = local)
        }
        if (state.dailySongs.isNotEmpty()) {
            item(key = "daily") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        title = home.dailyTitle,
                        compact = true,
                        action = {
                            TextButton(onClick = actions.onOpenDaily) { CpText(s.library.seeAll) }
                        },
                    )
                    MobileDailyCompactList(
                        songs = state.dailySongs,
                        onPlayIndex = actions.onPlayDailyAt,
                    )
                }
            }
        }
        annualBannerReport?.let { report ->
            item(key = "annual_recap") {
                HomeAnnualRecapBanner(
                    report = report,
                    onOpen = { actions.onOpenAnnualReport(report.year) },
                    onDismiss = { actions.onDismissAnnualBanner(report.year) },
                    compact = true,
                )
            }
        }
        if (state.visiblePlaylists.isNotEmpty() || state.playlistSourceLoading) {
            item(key = "discovery") {
                // 分段放在标题**下方**而不是标题右侧：窄屏上两者同行必然横向溢出。
                Column {
                    SectionHeader(
                        title = home.discoveryTitle,
                        compact = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    PlaylistSourceChips(
                        selected = state.playlistSource,
                        onChange = actions.onPlaylistSourceChange,
                    )
                }
            }
            item(key = "discovery_row") {
                if (state.playlistSourceLoading && state.visiblePlaylists.isEmpty()) {
                    HomeLoadingBox()
                } else if (state.visiblePlaylists.isNotEmpty()) {
                    // ⚠️ 别换回 HorizontalMultiBrowseCarousel：它自己只吃 Initial 之后的滚轮，
                    // 而首页这一层 LazyScrollColumn 几乎永远还能纵向滚，滚轮永远轮不到轮播，
                    // 表现就是「没有横向滚动机制」；窄屏上它还会把 preferredItemWidth 压进单屏，
                    // 右边缘那张卡被挤成一条竖边。LazyScrollRow 有原生拖拽 + 滚轮接力（到页尾才接管）
                    // + 底部滚动条，卡宽写死成正方形，多窄都不会变形。
                    val mobilePlaylists = remember(state.visiblePlaylists) {
                        state.visiblePlaylists.take(20)
                    }
                    val mobilePlaylistKeys = uniqueLazyKeys(mobilePlaylists) { "playlist:${it.resourceId}:${it.id}" }
                    LazyScrollRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(
                            mobilePlaylists.size,
                            // 与 LibraryScreen 一致：resourceId 可能为空/重复，拼上 id 才唯一。
                            key = { mobilePlaylistKeys[it] },
                        ) { index ->
                            val playlist = mobilePlaylists[index]
                            PlaylistCoverCard(
                                playlist = playlist,
                                onClick = { actions.onOpenPlaylist(playlist) },
                                onPlayClick = { actions.onPlayPlaylist(playlist) },
                                fillWidth = true,
                                fillHeight = true,
                                modifier = Modifier
                                    .width(156.dp)
                                    .aspectRatio(1f),
                            )
                        }
                    }
                }
            }
        }
        if (recentTracks.isNotEmpty()) {
            item(key = "recent") {
                val activeProvider by AppModel.activeProviderFlow.collectAsState()
                val provider = activeProvider?.id ?: AppModel.activeProviderId()
                val visibleRecent = recentTracks.take(3)
                SectionHeader(
                    title = home.recentTitle,
                    compact = true,
                    action = { TextButton(actions.onOpenRecentPlays) { CpText(s.library.seeAll) } },
                )
                Spacer(Modifier.height(CpSpacing.musicGap))
                Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                    visibleRecent.forEachIndexed { index, track ->
                        val playable = isRecentTrackPlayable(track, provider)
                        SongItem(
                            track = track,
                            index = index,
                            total = visibleRecent.size,
                            onClick = { actions.onRecentTrackClick(track, index) },
                            onOptionsClick = { actions.onTrackOptions(track) },
                            actions = rememberTrackMenuActions(
                                track = track,
                                onPlay = { actions.onRecentTrackClick(track, index) },
                            ),
                            supportingBadge = if (playable) null else s.insights.recentOtherSourceBadge,
                            supportingBadgeAlert = !playable,
                            modifier = Modifier.alpha(if (playable) 1f else 0.62f),
                            swipeEnabled = playable,
                        )
                    }
                }
            }
        }
        if (state.banners.isNotEmpty()) {
            item(key = "banner") {
                BannerCarousel(state.banners, actions.onBannerClick, Modifier.fillMaxWidth())
            }
        }

        if (state.rankings.isNotEmpty()) {
            item(key = "ranking") { SectionHeader(title = home.rankingTitle, compact = true) }
            item(key = "ranking_row") {
                val rankingKeys = uniqueLazyKeys(state.rankings) { it.resourceId }
                LazyScrollRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.rankings.size, key = { rankingKeys[it] }) { index ->
                        val ranking = state.rankings[index]
                        RankingTile(
                            ranking = ranking,
                            onClick = { actions.onOpenRanking(ranking) },
                            modifier = Modifier.width(148.dp),
                        )
                    }
                }
            }
        }

        if (state.newAlbums.isNotEmpty()) {
            item(key = "new_albums") { SectionHeader(title = home.newAlbumsTitle, compact = true) }
            item(key = "new_albums_row") {
                val albumList = state.newAlbums.take(12)
                val albumKeys = uniqueLazyKeys(albumList) { it.resourceId }
                LazyScrollRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(albumList.size, key = { albumKeys[it] }) { index ->
                        val album = albumList[index]
                        CoverTile(
                            coverUrl = album.coverUrl,
                            title = album.name,
                            subtitle = album.artistName ?: home.unknownArtist,
                            onClick = { actions.onOpenAlbum(album) },
                            modifier = Modifier.width(140.dp),
                            showSearchHint = true,
                        )
                    }
                }
            }
        }

        if (state.hotArtists.isNotEmpty()) {
            item(key = "hot_artists") { SectionHeader(title = home.hotArtistsTitle, compact = true) }
            item(key = "hot_artists_row") {
                val artistList = state.hotArtists.take(12)
                val artistKeys = uniqueLazyKeys(artistList) { it.resourceId }
                LazyScrollRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(artistList.size, key = { artistKeys[it] }) { index ->
                        val artist = artistList[index]
                        ArtistTile(
                            artist = artist,
                            onClick = { actions.onOpenArtist(artist) },
                            modifier = Modifier.width(112.dp),
                        )
                    }
                }
            }
        }

        if (state.newSongs.isNotEmpty() || state.newSongsLoading) {
            item(key = "new_songs") {
                Column {
                    SectionHeader(title = home.newSongsTitle, compact = true)
                    Spacer(Modifier.height(10.dp))
                    NewSongRegionChips(
                        selected = state.newSongRegion,
                        onChange = actions.onNewSongRegionChange,
                    )
                }
            }
            item(key = "new_songs_list") {
                if (state.newSongsLoading && state.newSongs.isEmpty()) {
                    HomeLoadingBox()
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                        val songs = state.newSongs.take(8)
                        songs.forEachIndexed { index, track ->
                            SongItem(
                                track = track,
                                index = index,
                                total = songs.size,
                                onClick = { actions.onNewSongPlay(songs, index) },
                                onOptionsClick = { actions.onTrackOptions(track) },
                                actions = rememberTrackMenuActions(
                                    track = track,
                                    onPlay = { actions.onNewSongPlay(songs, index) },
                                ),
                            )
                        }
                    }
                }
            }
        }

        val homeError = state.error
        if (homeError != null && !local) {
            item(key = "error") {
                HomeErrorStateCard(
                    errorMessage = homeError,
                    onRetry = actions.onRefresh,
                )
            }
        }
        if (state.isEmptyHome && !local) {
            item(key = "empty") { HomeEmptyStateCard() }
        }
    }
}

@Composable
private fun HomeLoadingBox() {
    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        CpContainedLoadingIndicator()
    }
}

@Composable
private fun HomeErrorStateCard(
    errorMessage: String,
    onRetry: () -> Unit,
) {
    val s = cpStrings()
    val home = s.home
    StateSurface {
        ContentState(
            title = home.loadIncompleteTitle,
            message = errorMessage.ifBlank { home.loadFailed },
            error = true,
            actionLabel = s.library.retry,
            onAction = onRetry,
        )
    }
}

@Composable
private fun HomeEmptyStateCard() {
    val home = cpStrings().home
    StateSurface {
        ProvideCpTextFullDisplay(true) {
            ContentState(title = home.noPersonalizedTitle, message = home.noPersonalizedNote)
        }
    }
}
