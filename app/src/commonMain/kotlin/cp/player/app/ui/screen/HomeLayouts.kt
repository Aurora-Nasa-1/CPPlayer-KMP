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
import cp.player.app.ui.component.PlaylistCoverCard
import cp.player.app.ui.component.ProvideCpTextFullDisplay
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.StateSurface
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
        val widthValue = maxWidth.value
        val horizontalPadding = CpSpacing.pageHorizontal
        // 栅格按**实际内容宽度**换算 —— 窗口宽度里含两侧留白与滚动条槽，
        // 宽屏下直接拿它去除会多算出 1–2 列，卡片被压窄。
        val contentWidth = widthValue.coerceAtMost(CpSpacing.pageMaxWidth.value) -
            horizontalPadding.value * 2f - desktopScrollbarGutter.value
        // 宽屏首页两档（平板 ≥600dp 与桌面共用）：<840dp 走 compact
        //（舞台更矮、封面收窄、「接下来」只留一首、新歌两列），≥840dp 走常规档。
        val compact = contentWidth < 840f
        val recentItems = recentTracks.take(DESKTOP_RECENT_COUNT)

        ScrollColumn(
            modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
            state = smartScroll.scrollState,
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = CpSpacing.pageTop,
                bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + CpSpacing.formBottomInset,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                // ⚠️ 顺序不能反：`fillMaxWidth()` 会把 min/max 都钉死成可用宽度，
                // 之后 `widthIn(max = …)` 拿到的入参约束已是固定值，clamp 后等于没写。
                modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.section),
            ) {
                DesktopHomeMasthead(
                    subtitle = home.subtitle,
                    posterWallLabel = home.posterWall,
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

                if (state.dailySongs.isNotEmpty()) {
                    DesktopDailyHero(
                        songs = state.dailySongs,
                        nowPlaying = nowPlayingState,
                        actions = actions,
                        compact = compact,
                    )
                } else if (state.banners.isNotEmpty()) {
                    BannerCarousel(
                        banners = state.banners,
                        onClick = actions.onBannerClick,
                        modifier = Modifier.fillMaxWidth(),
                        height = CpSpacing.desktopFocusHeight,
                    )
                }

                DesktopQuickEntries(actions, dailyAvailable = state.dailySongs.isNotEmpty())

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
                if (homeError != null && AppModel.activeProvider() != null) {
                    HomeErrorStateCard(
                        errorMessage = homeError,
                        onRetry = actions.onRefresh,
                    )
                }

                if (state.isEmptyHome) {
                    HomeEmptyStateCard(
                        localModeNote = home.localModeNoteDesktop,
                        onOpenLocalLibrary = actions.onOpenIntelligence,
                    )
                }
            }
        }
    }
}

// ============================================================ 移动

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileHomeLayout(
    state: HomeUiState,
    recentTracks: List<TrackSummary>,
    actions: HomeActions,
    annualBannerReport: AnnualReportData? = null,
) {
    val s = cpStrings()
    val home = s.home
    val mobileSectionKeys = remember(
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
            add("hero")
            if (state.dailySongs.isNotEmpty()) add("daily")
            add("quick_explore")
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
        // 首页不再走 `cpScrollViewport` 的 28dp 顶部圆角：首屏是一张整屏编辑式封面，
        // 圆角裁剪会在页头下沿切出一道「内容被装进卡片」的边界，与「标题直接写在页面上」相反。
        modifier = Modifier.fillMaxSize(),
        state = smartScroll.listState,
        contentPadding = PaddingValues(
            top = CpSpacing.pageTop,
            bottom = 32.dp,
            start = CpSpacing.pageHorizontal,
            end = CpSpacing.pageHorizontal,
        ),
        verticalArrangement = Arrangement.spacedBy(CpSpacing.section),
    ) {
        // ── 首屏：整屏编辑式「为你推荐」（无卡片、无全局圆角）──
        // 高度交给 LazyItemScope 的 `fillParentMaxHeight`：一屏排满，滚动后自然露出下面的紧凑列表。
        item {
            MobileEditorialHero(
                songs = state.dailySongs,
                actions = actions,
                modifier = Modifier.fillMaxWidth().fillParentMaxHeight(0.92f),
                dailyLoaded = state.dailyLoaded,
            )
        }
        if (state.dailySongs.isNotEmpty()) {
            item {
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
        item {
            MobileQuickEntries(
                actions = actions,
                dailyAvailable = state.dailySongs.isNotEmpty(),
            )
        }
        annualBannerReport?.let { report ->
            item {
                HomeAnnualRecapBanner(
                    report = report,
                    onOpen = { actions.onOpenAnnualReport(report.year) },
                    onDismiss = { actions.onDismissAnnualBanner(report.year) },
                    compact = true,
                )
            }
        }
        if (state.visiblePlaylists.isNotEmpty() || state.playlistSourceLoading) {
            item {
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
            item {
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
            item {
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
            item {
                BannerCarousel(state.banners, actions.onBannerClick, Modifier.fillMaxWidth())
            }
        }

        if (state.rankings.isNotEmpty()) {
            item { SectionHeader(title = home.rankingTitle, compact = true) }
            item {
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
            item { SectionHeader(title = home.newAlbumsTitle, compact = true) }
            item {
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
            item { SectionHeader(title = home.hotArtistsTitle, compact = true) }
            item {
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
            item {
                Column {
                    SectionHeader(title = home.newSongsTitle, compact = true)
                    Spacer(Modifier.height(10.dp))
                    NewSongRegionChips(
                        selected = state.newSongRegion,
                        onChange = actions.onNewSongRegionChange,
                    )
                }
            }
            item {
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
        if (homeError != null && AppModel.activeProvider() != null) {
            item {
                HomeErrorStateCard(
                    errorMessage = homeError,
                    onRetry = actions.onRefresh,
                )
            }
        }
        if (state.isEmptyHome) {
            item {
                HomeEmptyStateCard(
                    localModeNote = home.localModeNoteMobile,
                    onOpenLocalLibrary = actions.onOpenIntelligence,
                )
            }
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
private fun HomeEmptyStateCard(
    localModeNote: String,
    onOpenLocalLibrary: () -> Unit,
) {
    val home = cpStrings().home
    StateSurface {
        ProvideCpTextFullDisplay(true) {
            if (AppModel.activeProvider() == null) {
                ContentState(
                    title = home.localModeTitle,
                    message = localModeNote,
                    actionLabel = home.openLocalLibrary,
                    onAction = onOpenLocalLibrary,
                )
            } else {
                ContentState(
                    title = home.noPersonalizedTitle,
                    message = home.noPersonalizedNote,
                )
            }
        }
    }
}
