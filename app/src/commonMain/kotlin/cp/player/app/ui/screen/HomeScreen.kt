package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.recent.RecentPlaybackPlan
import cp.player.app.recent.isRecentTrackPlayable
import cp.player.app.recent.recentMediaId
import cp.player.app.recent.recentPlaybackPlan
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpBreakpoints
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpRefreshablePage
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowAdaptiveInfo
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabScaffold
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.model.HomeScreenModel
import cp.player.app.ui.model.NewSongRegion
import cp.player.app.ui.model.PlaylistSource
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.util.UiEvents
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.BannerItem
import cp.player.core.music.CPMediaId
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.RankingSummary
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class HomeScreen : RoutePage {
    @Composable
    override fun Content() {
        HomeScreenContent(pageModel { HomeScreenModel() })
    }
}

/**
 * 首页。
 *
 * ### 数据来源
 * 页面上的每一块都对应一条真实的后端读路径，没有纯装饰的入口卡片：
 * 焦点图 `banner`、每日推荐 `recommend/songs`、发现歌单 `personalized` / `top_playlist` /
 * `top_playlist_highquality`、排行榜 `toplist`、新碟上架 `top_album`、热门歌手 `top_artists`、
 * 新歌速递 `top_song`、最近播放（本地历史）。
 *
 * 桌面首屏优先展示每日歌曲与播放状态，最近播放直接铺成栅格；
 * 焦点图置于发现歌单之后。移动端保留原有纵向布局。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeScreenContent(model: HomeScreenModel) {
    val strings = cpStrings()
    val home = strings.home
    val state by model.state.collectAsState()
    val loading = state.loading && !state.hasAnyContent
    var selectedTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<TrackSummary?>(null) }
    // 「歌曲信息」的目标曲目。与其余页面同款：弹层里点「歌曲信息」→ 打开共享的
    // SongDetailInfoDialog（`song/detail` 元数据）。
    var showInfoTarget by remember { mutableStateOf<TrackSummary?>(null) }
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val recentTracks by AppModel.recentTracksFlow.collectAsState()
    // ⚠️ 位置**先除到秒**再进快照：引擎每 200ms 推一次位置，照原样收会让首页
    // 每秒重组 5 次。首页只用它画一条进度条，秒级精度足够。
    // `distinctUntilChanged` 去掉同一秒内的重复推送 —— 这是省掉绝大部分重组的关键。
    val nowPlayingState = remember {
        AppModel.playback.state
            .map { st ->
                NowPlayingSnapshot(
                    track = st.currentTrack,
                    isPlaying = st.isPlaying,
                    positionMs = st.positionMs / 1000L * 1000L,
                    durationMs = st.durationMs,
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = NowPlayingSnapshot(track = null, isPlaying = false))
    val currentTrackId by remember {
        AppModel.playback.state
            .map { it.currentTrack?.id }
            .distinctUntilChanged()
    }.collectAsState(initial = AppModel.playback.state.value.currentTrack?.id)
    val isPlaying by remember {
        AppModel.playback.state
            .map { it.isPlaying }
            .distinctUntilChanged()
    }.collectAsState(initial = AppModel.playback.state.value.isPlaying)
    val scope = rememberCoroutineScope()
    val navigator = LocalAppNavigator.current
    // 响应式读当前音源：切源后这里先重组，保证随后的播放请求打上新源的 mediaId 前缀
    // （数据刷新由 HomeScreenModel 订阅 sourceGeneration 负责，这里只管「接下来播谁」）。
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val provider = activeProvider?.id ?: AppModel.activeProviderId()
    val toMediaId = { id: String -> AppModel.toMediaId(id, provider) }

    val dailySongs = state.dailySongs
    val dailyPlaylist = remember(dailySongs) {
        PlaylistSummary(
            id = -101L,
            name = home.dailyTitle,
            coverUrl = dailySongs.firstOrNull()?.coverUrl,
            trackCount = dailySongs.size,
            creatorName = "CPPlayer",
        )
    }
    val intelligencePlaylist = remember(dailySongs) {
        PlaylistSummary(
            id = -104L,
            name = home.intelligenceTitle,
            coverUrl = dailySongs.firstOrNull()?.coverUrl,
            trackCount = dailySongs.size,
            creatorName = "CPPlayer",
        )
    }

    // 点歌统一走 [AppModel.playTrackClicked]：一起听进行中 = 「下一首播放」，
    // 否则原样立即播放（下同，不再逐处注释）。
    val playRecentTrack: (TrackSummary) -> Unit = { track ->
        if (!isRecentTrackPlayable(track, provider)) {
            UiEvents.notify(strings.insights.recentOtherSourceBlocked)
        } else {
            val plan = recentPlaybackPlan(recentTracks, provider, track.id)
                ?: RecentPlaybackPlan(tracks = listOf(track), startIndex = 0)
            CoverFlight.play(track.id, track.coverUrl)
            val ids = plan.tracks.map { recentMediaId(it, provider) }
            AppModel.playTrackClicked(recentMediaId(track, provider)) {
                AppModel.playback.playQueue(ids, startIndex = plan.startIndex)
            }
        }
    }
    val playRecentAll: () -> Unit = {
        val firstPlayable = recentTracks.firstOrNull { isRecentTrackPlayable(it, provider) }
        if (firstPlayable != null) {
            playRecentTrack(firstPlayable)
        } else if (recentTracks.isNotEmpty()) {
            UiEvents.notify(strings.insights.recentOtherSourceBlocked)
        }
    }
    val playTracks: (List<TrackSummary>, Int) -> Unit = { tracks, index ->
        tracks.getOrNull(index)?.let { CoverFlight.play(it.id, it.coverUrl) }
        val ids = tracks.map { toMediaId(it.id) }
        val clicked = ids.getOrNull(index)
        if (clicked != null) {
            AppModel.playTrackClicked(clicked) {
                AppModel.playback.playQueue(ids, startIndex = index)
            }
        }
    }

    val actions = HomeActions(
        onRefresh = { model.refresh() },
        onPlaylistSourceChange = model::selectPlaylistSource,
        onNewSongRegionChange = model::selectNewSongRegion,
        onBannerClick = { banner ->
            if (banner.targetType == BANNER_TARGET_SONG) {
                playTracks(
                    listOf(TrackSummary(banner.targetId, banner.title, "", null, banner.imageUrl, 0L)),
                    0,
                )
            } else {
                val playlistId = banner.targetId.takeIf { it.isNotBlank() }
                if (playlistId == null) {
                    navigator.push(AppRoute.Search(banner.title))
                } else {
                    navigator.push(
                        AppRoute.PlaylistDetail(
                            PlaylistSummary(
                                id = playlistId.toLongOrNull() ?: 0L,
                                resourceId = playlistId,
                                name = banner.title.ifBlank { home.recommendedPlaylistFallback },
                                coverUrl = banner.imageUrl,
                                trackCount = 0,
                                creatorName = null,
                            )
                        )
                    )
                }
            }
        },
        onOpenPlaylist = {
            CoverFlight.openPlaylist(it.resourceId, it.coverUrl)
            navigator.push(AppRoute.PlaylistDetail(it))
        },
        onPlayPlaylist = { model.playPlaylist(it, strings) },
        onOpenRanking = { ranking ->
            CoverFlight.openPlaylist(ranking.resourceId, ranking.coverUrl)
            navigator.push(
                AppRoute.PlaylistDetail(
                    PlaylistSummary(
                        id = ranking.id,
                        resourceId = ranking.resourceId,
                        name = ranking.name,
                        coverUrl = ranking.coverUrl,
                        trackCount = ranking.trackCount,
                        creatorName = home.rankingCreator,
                    )
                )
            )
        },
        onOpenAlbumWall = {
            navigator.push(AppRoute.AlbumWall(initialSource = "recent"))
        },
        // 专辑 / 歌手目前没有独立详情页，落到搜索结果是**真实可用的**落点
        // （上游按专辑名或歌手名搜单曲，命中的就是这张专辑 / 这位歌手的曲目）。
        // 卡片上带搜索图标，点了会发生什么对用户是可见的。
        onOpenAlbum = { navigator.push(AppRoute.Search(it.name)) },
        onOpenArtist = { navigator.push(AppRoute.Search(it.name)) },
        onOpenDaily = { navigator.push(AppRoute.HomeGeneratedPlaylist(dailyPlaylist, dailySongs)) },
        // 首页紧凑列表：只播、不跳转 —— 首屏点一行不该把整页换成歌单详情。
        onPlayDailyAt = { index -> playTracks(dailySongs, index) },
        // 「随机」= 从日推里随机挑一首直接播；队列仍是整组日推，随机只是起点不同。
        onShuffleDaily = {
            if (dailySongs.isNotEmpty()) {
                playTracks(dailySongs, (0 until dailySongs.size).random())
            }
        },
        onPlayPersonalFm = { navigator.push(AppRoute.PersonalFm) },
        onOpenIntelligence = {
            if (AppModel.activeProvider() == null) {
                navigator.push(AppRoute.LocalLibrary())
                return@HomeActions
            }
            // 网易云的心动模式语义是「跟随当前播放列表」：`pid` = 队列的来源歌单，
            // 种子 = 正在播放的那首（eapi `type=fromPlayOne`）。队列没有歌单来源时
            // 按 收藏夹 → 第一个用户歌单 回退（旧项目同款回退链）。
            // ⚠️ 日推是**生成队列不是歌单**，它自己给不出合法 pid —— 这正是
            // 「心动模式恒空」的根因之一，所以 pid 绝不能只依赖入口处的静态数据。
            val queueSource = AppModel.playback.state.value.sourceId
                ?.toLongOrNull()?.takeIf { it > 0 }
            val pid = queueSource
                ?: state.likedPlaylist?.id
                ?: state.userPlaylists.firstOrNull()?.id ?: 0L
            // 种子按 在播曲目 → 红心歌曲 → 日推第一首 回退；在播曲目可能是
            // 带命名空间的 mediaId，还原成裸资源 id 再交给上游。
            val playingSeed = AppModel.playback.state.value.currentTrack?.id?.let { id ->
                runCatching { CPMediaId.parse(id).resourceId }.getOrDefault(id)
            }
            val seedId = playingSeed
                ?: likedIds.shuffled().firstOrNull()
                ?: dailySongs.shuffled().firstOrNull()?.id
            navigator.push(
                AppRoute.HomeGeneratedPlaylist(
                    intelligencePlaylist,
                    emptyList(),
                    // 不传 startIndex：打开心动模式只浏览，点了具体曲目才播。
                    kind = AppRoute.HomeGeneratedKind.IntelligenceFromDaily,
                    seedTrackId = seedId,
                    seedPlaylistId = pid,
                )
            )
        },
        // 相似歌曲入口已从首页废弃（2026-10-02）：它现在以**当前在播曲目**为种子，
        // 归属播放页（桌面「相似」页签 / 窄屏第 4 页，见 SimilarSongsPanel）。
        // 首页这个位置换成「最近播放」入口 —— 不依赖登录与日推数据，且与
        // 桌面焦点区有在播时的「继续收听」卡同一语义族。
        onRecentTrackClick = { track, _ -> playRecentTrack(track) },
        onRecentPlayAll = playRecentAll,
        onOpenRecentPlays = { navigator.push(AppRoute.RecentPlays()) },
        onNewSongPlay = playTracks,
        onTrackOptions = { selectedTrack = it },
        // 播放页是**全屏体验**：必须压过整个窗口（含桌面左侧导航栏），所以走 pushRoot，
        // 而不是内容栈 —— 桌面宽屏上后者会把播放页塞进侧栏旁边渲染。
        onOpenPlayer = { navigator.pushRoot(AppRoute.Player) },
        onTogglePlayPause = { AppModel.playback.togglePlayPause() },
        onOpenSearch = { navigator.push(AppRoute.Search()) },
        onOpenLocalLibrary = { navigator.push(AppRoute.LocalLibrary()) },
        onOpenLiked = { navigator.push(AppRoute.LocalLibrary(initialTab = 3)) },
        onOpenProviders = { navigator.push(AppRoute.PluginHub()) },
        onOpenAnnualReport = { year -> navigator.pushRoot(AppRoute.AnnualReport(year)) },
        onDismissAnnualBanner = { year -> AppModel.dismissAnnualBanner(year) },
    )
    val annualHomeBannerYear by AppModel.annualHomeBannerYearFlow.collectAsState()
    val annualPendingPopupYear by AppModel.annualPendingPopupYearFlow.collectAsState()
    val listeningRecords by AppModel.listeningRecordsFlow.collectAsState()
    val annualBannerReport = remember(annualHomeBannerYear, listeningRecords) {
        annualHomeBannerYear?.let { AppModel.annualReportFor(it) }
    }
    LaunchedEffect(annualHomeBannerYear, provider) {
        annualHomeBannerYear?.let { AppModel.ensureListeningCoversEnriched(it) }
    }

    // 先扣除导航和系统安全边距，再根据内容宽度与字号选择首页排版。
    val useWideHome = LocalContentLayout.current?.useWideFeed
        ?: CpBreakpoints.isAtLeastMedium(LocalWindowAdaptiveInfo.current)
    val useMobileTabScaffold = !useWideHome &&
        LocalMobileTabChrome.current != null &&
        LocalShellTopBarHost.current == null &&
        !LocalWindowChromeActive.current

    val homeBody: @Composable () -> Unit = {
        if (loading) {
            // 首屏占位沿用主操作和快捷入口的网格与间距。
            if (useWideHome) {
                DesktopHomeSkeleton(
                    hasNowPlaying = currentTrackId != null,
                    local = activeProvider == null,
                )
            } else {
                MobileHomeSkeleton(local = activeProvider == null)
            }
        } else {
            // 页面级刷新入口：桌面 = 空白处右键「刷新」；Android = 下拉刷新。
            // isRefreshing 用模型单独的 refreshing 标记 —— 静默刷新时 loading 保持 false，
            // 旧内容不会被全屏加载态顶掉。
            val refreshing by model.refreshing.collectAsState()
            CpRefreshablePage(
                isRefreshing = refreshing,
                onRefresh = { model.refresh(force = true) },
            ) {
                if (useWideHome) {
                    DesktopHomeLayout(
                        state = state,
                        local = activeProvider == null,
                        recentTracks = recentTracks,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        nowPlayingState = nowPlayingState,
                        annualBannerReport = annualBannerReport,
                        actions = actions,
                    )
                } else {
                    MobileHomeLayout(
                        state = state,
                        local = activeProvider == null,
                        recentTracks = recentTracks,
                        annualBannerReport = annualBannerReport,
                        actions = actions,
                    )
                }
            }
        }
    }

    if (useMobileTabScaffold) {
        MobileTabScaffold(title = homeTimeGreeting()) {
            homeBody()
        }
    } else {
        homeBody()
    }

    if (loading) return

    annualPendingPopupYear?.let { popupYear ->
        val popupReport = remember(popupYear, listeningRecords) { AppModel.annualReportFor(popupYear) }
        if (popupReport.hasEnoughData) {
            CpAlertDialog(
                onDismissRequest = { AppModel.markAnnualPrompted(popupYear) },
                icon = {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CpMorphShape(MaterialShapes.Sunny))
                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                },
                title = { CpText(strings.insights.annualDialogTitle(popupYear)) },
                text = {
                    CpText(
                        strings.insights.annualDialogBody(
                            formatDurationShort(popupReport.totalMs, strings),
                            popupReport.topArtists.firstOrNull()?.name,
                        ),
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            AppModel.markAnnualPrompted(popupYear)
                            navigator.pushRoot(AppRoute.AnnualReport(popupYear))
                        },
                        shape = CircleShape,
                    ) {
                        CpText(strings.insights.annualDialogOpen)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { AppModel.markAnnualPrompted(popupYear) }) {
                        CpText(strings.insights.annualDialogLater)
                    }
                },
            )
        }
    }

    selectedTrack?.let { track ->
        // 最近播放记录里保存的是完整 mediaId（如 netease://song/123），收藏集合是裸 id，需解析后再比较
        val favId = runCatching { CPMediaId.parse(track.id).resourceId }.getOrDefault(track.id)
        SongOptionsSheet(
            songName = track.name,
            artistName = track.artist,
            coverUrl = track.coverUrl,
            trackInfo = track,
            isFavorite = favId in likedIds,
            isDownloaded = AppModel.isDownloaded(track.id),
            onDismiss = { selectedTrack = null },
            onPlay = {
                if (!isRecentTrackPlayable(track, provider)) {
                    UiEvents.notify(strings.insights.recentOtherSourceBlocked)
                } else {
                    CoverFlight.play(track.id, track.coverUrl)
                    scope.launch {
                        AppModel.playback.playQueue(listOf(recentMediaId(track, provider)), startIndex = 0)
                    }
                }
            },
            onToggleFavorite = {
                scope.launch {
                    val target = favId !in likedIds
                    AppModel.playback.toggleFavoriteFor(toMediaId(track.id))
                    UiEvents.notify(
                        if (target) strings.library.favorited else strings.library.unfavorited,
                    )
                }
            },
            onAddToQueue = {
                scope.launch { AppModel.playback.addToQueue(toMediaId(track.id)) }
                UiEvents.notify(strings.library.queuedToPlay)
            },
            onPlayNext = {
                scope.launch { AppModel.playback.addNextToQueue(toMediaId(track.id)) }
                UiEvents.notify(strings.library.playNext)
            },
            onAddToPlaylist = { addToPlaylistTrack = track },
            onDownload = { AppModel.downloadTrack(track) },
            onShowInfo = { showInfoTarget = track },
            onShare = { shareText(songShareText(track)) },
        )
    }

    addToPlaylistTrack?.let { track ->
        AddToPlaylistSheet(
            trackId = track.id,
            onDismiss = { addToPlaylistTrack = null },
        )
    }

    showInfoTarget?.let { track ->
        SongDetailInfoDialog(
            track = track,
            onDismiss = { showInfoTarget = null },
        )
    }
}

/** 焦点图里 `targetType = 1` 表示单曲。 */
private const val BANNER_TARGET_SONG = 1

/**
 * 首页各模块的回调集合。
 *
 * 桌面与移动两套布局需要几乎同一组回调，逐个当参数传会到二十个上下、且极易传错顺序。
 * ⚠️ 刻意**不用 `remember` 包**：它捕获了 `dailySongs` / `recentTracks` 这些会变的值，
 * 一旦被记住就会拿着旧快照去播错队列。每次重组重建这个对象是最省心的做法。
 */
internal class HomeActions(
    val onRefresh: () -> Unit,
    val onPlaylistSourceChange: (PlaylistSource) -> Unit,
    val onNewSongRegionChange: (NewSongRegion) -> Unit,
    val onBannerClick: (BannerItem) -> Unit,
    val onOpenPlaylist: (PlaylistSummary) -> Unit,
    val onPlayPlaylist: (PlaylistSummary) -> Unit = {},
    val onOpenRanking: (RankingSummary) -> Unit,
    val onOpenAlbum: (AlbumSummary) -> Unit,
    val onOpenArtist: (ArtistSummary) -> Unit,
    val onOpenDaily: () -> Unit,
    /** 按索引播放日推（不跳转歌单页）：首页紧凑列表点行即播。 */
    val onPlayDailyAt: (Int) -> Unit = {},
    /** 首屏右下角「随机」：从日推里随机挑一首直接播放。 */
    val onShuffleDaily: () -> Unit = {},
    val onPlayPersonalFm: () -> Unit,
    val onOpenIntelligence: () -> Unit,
    val onRecentTrackClick: (TrackSummary, Int) -> Unit,
    val onRecentPlayAll: () -> Unit,
    val onOpenRecentPlays: () -> Unit,
    val onNewSongPlay: (List<TrackSummary>, Int) -> Unit,
    val onTrackOptions: (TrackSummary) -> Unit,
    /** 点「继续收听」卡回到播放页（L1）。 */
    val onOpenPlayer: () -> Unit,
    /** 打开专辑墙（可携带当前源）。 */
    val onOpenAlbumWall: () -> Unit = {},
    /** 快捷播放 / 暂停切换（M3E）。 */
    val onTogglePlayPause: () -> Unit = {},
    /** 打开搜索页。 */
    val onOpenSearch: () -> Unit = {},
    /** 打开本地音乐曲库。 */
    val onOpenLocalLibrary: () -> Unit = {},
    val onOpenLiked: () -> Unit = {},
    val onOpenProviders: () -> Unit = {},
    /** 打开年度听歌总结。 */
    val onOpenAnnualReport: (Int) -> Unit = {},
    /** 忽略当年首页年度总结横幅。 */
    val onDismissAnnualBanner: (Int) -> Unit = {},
)

/**
 * 首页要展示的「正在播放」快照（L1）。
 *
 * ⚠️ [positionMs] / [durationMs] 在**外面**就被节流到「秒」粒度了：
 * 引擎的位置轮询是每 200ms 一次，照原样传进来会让首页每秒重组 5 次。
 * 首页只用来画一条进度条，秒级精度完全够 —— 见 `HomeScreenContent` 里的
 * `map { … / 1000 }`。`distinctUntilChanged` 再去掉同秒内的重复。
 */
internal data class NowPlayingSnapshot(
    val track: TrackSummary?,
    val isPlaying: Boolean,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)
