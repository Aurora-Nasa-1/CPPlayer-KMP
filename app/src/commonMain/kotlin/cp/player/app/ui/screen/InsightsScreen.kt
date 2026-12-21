package cp.player.app.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.CloudListeningSnapshot
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.recent.isRecentTrackPlayable
import cp.player.app.recent.recentPlaybackPlan
import cp.player.app.recent.recentPlayableTracks
import cp.player.app.recent.recentTrackProviderId
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.AddToLocalPlaylistDialog
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.SonicRingCard
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.cpScrollViewport
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.revealInFileManager
import cp.player.core.insights.AnnualReportData
import cp.player.core.insights.AnnualReportEngine
import cp.player.core.insights.DailyAgg
import cp.player.core.insights.HeatScale
import cp.player.core.insights.Insights
import cp.player.core.insights.InsightsSummary
import cp.player.core.insights.PlayRecord
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.scrobble.ScrobbleHubState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 听歌习惯页（「听歌报告」）。
 *
 * ### 为什么它把「我的」与「最近播放」并进来
 * 三块内容本来分散在三个入口：「我的」的聆听统计只是一行死数字、「最近播放」是独立整页。
 * 而它们回答的其实是同一类问题（我听多久 / 我怎么听 / 我听了什么），
 * 拆成三处会让用户为了「看一眼总时长」先进设置、再回退、再进另一个列表。
 * 现在收敛成一页三 tab：**概览 / 习惯 / 最近**。
 *
 * ### 为什么不用新 tab 代替「我的」
 * `MAIN_TABS` 的三个 RoutePage 是会话级单例，动 tab 列表要同步牵动 `MainScreen` 标题栏、
 * `App.kt` Esc 兜底、`MainScreen` 消费这三处返回链判据。习惯页是「低频深看」，
 * 走 push 进内容层栈更合适，也让入口保持两个（仪表盘的「聆听统计」与「最近播放」两张卡）。
 */
class InsightsScreen(private val initialTab: Int = TAB_OVERVIEW) : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        InsightsContent(
            initialTab = initialTab,
            onBack = { navigator.pop() },
        )
    }

    companion object {
        const val TAB_OVERVIEW = 0
        const val TAB_HABITS = 1
        const val TAB_RECENT = 2
    }
}

/**
 * tab 标签做成函数而不是顶层 `val`：顶层属性在**类加载时**求值，那一刻还没有语言状态
 * ⇒ 标签会永远停在一种语言上（编译不报错、出图也看不出，见 I18N.md §5.9）。
 */
private fun tabLabels(s: CpStrings) = listOf(
    s.insights.tabOverview,
    s.insights.tabHabits,
    s.insights.tabRecent,
)

@Composable
private fun InsightsContent(initialTab: Int, onBack: () -> Unit) {
    val navigator = LocalAppNavigator.current
    val s = cpStrings()
    val summary by AppModel.insightsSummaryFlow.collectAsState()
    val daily by AppModel.dailyInsightsFlow.collectAsState()
    val records by AppModel.listeningRecordsFlow.collectAsState()
    val writeError by AppModel.insightsWriteErrorFlow.collectAsState()
    val green by AppModel.heatmapGreenFlow.collectAsState()
    val scrobbleState by AppModel.scrobbleHub.state.collectAsState()
    val cloudListening by AppModel.cloudListeningFlow.collectAsState()
    // 「最近」tab 的状态在这里收集，而不是在 `recentTab` 内部 —— 后者是
    // `LazyListScope` 扩展（非 @Composable），在里面读 collectAsState 编译不过。
    val recentTracks by AppModel.recentTracksFlow.collectAsState()
    val recentScope = rememberCoroutineScope()
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val recentProvider = activeProvider?.id ?: AppModel.activeProviderId()
    val providerNames = remember(activeProvider) {
        runCatching { AppModel.availableProviders().associate { it.id to it.name } }
            .getOrDefault(emptyMap())
    }
    val recentPlayable = remember(recentTracks, recentProvider) {
        recentPlayableTracks(recentTracks, recentProvider)
    }
    val recentHasForeign = remember(recentTracks, recentProvider) {
        recentTracks.any { !isRecentTrackPlayable(it, recentProvider) }
    }
    val recentSourceLabelOf: (TrackSummary) -> String = { track ->
        val sourceId = recentTrackProviderId(track, recentProvider)
        if (sourceId == "local") {
            s.insights.recentLocalSource
        } else {
            providerNames[sourceId]?.takeIf { it.isNotBlank() } ?: sourceId
        }
    }
    // 与独立整页同一套口径（HomeScreen 里是 maxWidth >= 900.dp）。
    // 列数在 `recentTab` 里没法自己算（LazyListScope 扩展不是 @Composable），从外面传。
    val showYearCalendar = LocalIsExpanded.current
    val recentColumns = if (showYearCalendar) 2 else 1
    val recentToMediaId: (String) -> String = { id ->
        CPMediaId.toCanonicalMediaId(id, providerId = recentProvider)
    }

    // 「今天」只取一次：日历墙与聚合必须用同一个判据，否则跨零点时
    // 会出现「墙上有今天这一格、但今日时长显示为 0」这种自相矛盾的画面。
    val todayKey = remember { AppModel.todayKey() }
    val scale = remember(daily, todayKey) { Insights.heatScaleOf(daily, todayKey) }

    val labels = tabLabels(s)
    var tab by remember { mutableIntStateOf(initialTab.coerceIn(0, labels.lastIndex)) }
    var selectedDay by remember { mutableStateOf<String?>(null) }
    var recentSelection by remember { mutableStateOf<TrackSummary?>(null) }
    // 「更多」弹层里的二级弹层目标必须由**本层**持有：弹层先回调动作、再自行关闭，
    // 宿主随之卸载，状态放宿主里会被一起丢掉（详见 RecentPlaysOptionsHost 的 KDoc）。
    var recentAddToPlaylist by remember { mutableStateOf<TrackSummary?>(null) }
    var recentAddToLocalPlaylist by remember { mutableStateOf<String?>(null) }
    var recentShowInfo by remember { mutableStateOf<TrackSummary?>(null) }
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val localFavoritePaths by AppModel.localMedia.favorites.paths.collectAsState()
    val availableYears by AppModel.availableReportYearsFlow.collectAsState()
    val sdkSessionRev by AppModel.sdkSessionChanges.collectAsState()
    val targetAnnualYear = remember(availableYears) { AppModel.defaultAnnualReportYear() }
    LaunchedEffect(targetAnnualYear, recentProvider, sdkSessionRev) {
        if (records.isNotEmpty()) {
            AppModel.ensureListeningCoversEnriched(targetAnnualYear)
        }
    }
    val annualReport = remember(records, targetAnnualYear) {
        AnnualReportEngine.generate(records, targetAnnualYear)
    }
    val confirm = rememberConfirmState()

    val topBarSubtitle = if (tab == InsightsScreen.TAB_RECENT) {
        s.insights.recentCount(recentTracks.size)
    } else {
        listOfNotNull(
            s.insights.tracksLabel(summary.uniqueTrackCount).takeIf { summary.uniqueTrackCount > 0 },
            formatTimeMs(summary.totalMs).takeIf { summary.totalMs > 0L },
        ).joinToString(" · ").takeIf { it.isNotBlank() }
    }

    CpRouteScaffold(
        title = s.insights.screenTitle,
        subtitle = topBarSubtitle,
        appBarStyle = CpAppBarStyle.MediumFlexible,
        onBack = onBack,
        topBarActions = listOf(
            TopBarAction(
                icon = { Icon(Icons.Filled.Tune, contentDescription = s.insights.insightsSettingsTitle) },
                onClick = { navigator.push(AppRoute.InsightsSettings) },
            ),
        ),
    ) { pageModifier ->
        val smartScroll = rememberSmartLazyListState(
            routeKey = "insights",
            subKey = "tab:$tab",
            headerCount = 2,
            isContentReady = true,
        )
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyScrollColumn(
                state = smartScroll.listState,
                modifier = pageModifier
                    .widthIn(max = CpSpacing.pageMaxWidth)
                    .fillMaxSize()
                    .cpScrollViewport(horizontalInset = CpSpacing.pageHorizontal),
                contentPadding = PaddingValues(
                    start = CpSpacing.pageHorizontal,
                    end = CpSpacing.pageHorizontal,
                    top = CpSpacing.pageTop,
                    // 宽屏的小播放器浮在底部，末尾留一条安全带。
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                item { CpConnectedChoice(selectedIndex = tab, labels = labels, onSelect = { tab = it }) }
                item { Spacer(Modifier.height(12.dp)) }

                if (writeError != null) {
                    item {
                        StateSurface {
                            ContentState(
                                title = s.insights.writeErrorTitle,
                                // 写入失败的原因原样透出（与诊断页的约定一致，不冒充本地化文案）。
                                message = writeError,
                                error = true,
                            )
                        }
                    }
                }

                when (tab) {
                    InsightsScreen.TAB_OVERVIEW -> overviewTab(
                        strings = s,
                        summary = summary,
                        daily = daily,
                        showYearCalendar = showYearCalendar,
                        scale = scale,
                        todayKey = todayKey,
                        green = green,
                        records = records,
                        selectedDay = selectedDay,
                        scrobbleState = scrobbleState,
                        cloudListening = cloudListening,
                        activeProviderId = recentProvider,
                        scope = recentScope,
                        onRefreshCloud = { range -> AppModel.refreshCloudListeningStats(range) },
                        onOpenDislikeList = { navigator.push(AppRoute.DislikeList) },
                        annualReport = annualReport,
                        availableYears = availableYears,
                        onOpenAnnual = { year -> navigator.pushRoot(AppRoute.AnnualReport(year)) },
                        onOpenScrobble = { navigator.push(AppRoute.ScrobbleSettings) },
                        onSelectDay = { selectedDay = if (selectedDay == it) null else it },
                        onToggleGreen = { AppModel.setHeatmapGreen(!green) },
                        onClear = {
                            confirm.request(
                                title = s.insights.clearTitle,
                                message = s.insights.clearMessage,
                                confirmLabel = s.insights.clearConfirmLabel,
                                destructive = true,
                                onConfirm = { AppModel.clearListeningRecords() },
                            )
                        },
                    )

                    InsightsScreen.TAB_HABITS -> habitsTab(strings = s, summary = summary)
                    else -> recentTab(
                        strings = s,
                        recentTracks = recentTracks,
                        playableTracks = recentPlayable,
                        hasForeignTracks = recentHasForeign,
                        columns = recentColumns,
                        scope = recentScope,
                        toMediaId = recentToMediaId,
                        sourceLabelOf = recentSourceLabelOf,
                        playableOf = { isRecentTrackPlayable(it, recentProvider) },
                        activeProviderId = recentProvider,
                        onSelectionChange = { recentSelection = it },
                        likedIds = likedIds,
                        localFavoritePaths = localFavoritePaths,
                        onAddToPlaylist = { recentAddToPlaylist = it },
                        onAddToLocalPlaylist = { recentAddToLocalPlaylist = it },
                        onShowInfo = { recentShowInfo = it },
                    )
                }
            }
        }
    }
    CpConfirmHost(confirm)
    RecentPlaysOptionsHost(
        track = recentSelection,
        onDismiss = { recentSelection = null },
        onAddToPlaylist = { recentAddToPlaylist = it },
        onShowInfo = { recentShowInfo = it },
        onAddToLocalPlaylist = { recentAddToLocalPlaylist = it },
    )
    recentAddToPlaylist?.let { track ->
        AddToPlaylistSheet(
            trackIds = listOf(track.originalMediaId ?: track.id),
            onDismiss = { recentAddToPlaylist = null },
        )
    }
    recentAddToLocalPlaylist?.let { path ->
        AddToLocalPlaylistDialog(trackPaths = listOf(path), onDismiss = { recentAddToLocalPlaylist = null })
    }
    recentShowInfo?.let { track ->
        SongDetailInfoDialog(track = track, onDismiss = { recentShowInfo = null })
    }
}

/**
 * 「最近」tab。
 *
 * ⚠️ 这里**只铺行、列表由本页的 `LazyScrollColumn` 承载**，绝不能
 * `item { RecentPlaysScreen(embedded = true).Content() }` 那样嵌一整页 ——
 * `LazyColumn` 的 item 高度无界，内层滚动容器拿到 `maxHeight = Infinity` 会直接抛
 * `IllegalStateException`（离屏探针实测）。行本身复用 [recentPlaysRows]，
 * 与独立整页共用同一份渲染逻辑。
 *
 * 状态（列表 / scope / provider）由 [InsightsContent] 这个 `@Composable` 收集后当参数传进来：
 * `LazyListScope` 的扩展函数不是 `@Composable`，在里面读 `collectAsState` 编译不过。
 */
private fun LazyListScope.recentTab(
    strings: CpStrings,
    recentTracks: List<TrackSummary>,
    playableTracks: List<TrackSummary>,
    hasForeignTracks: Boolean,
    columns: Int,
    scope: CoroutineScope,
    toMediaId: (String) -> String,
    sourceLabelOf: (TrackSummary) -> String,
    playableOf: (TrackSummary) -> Boolean,
    activeProviderId: String,
    onSelectionChange: (TrackSummary?) -> Unit,
    likedIds: Set<String>,
    localFavoritePaths: Set<String>,
    onAddToPlaylist: (TrackSummary) -> Unit,
    onAddToLocalPlaylist: (String) -> Unit,
    onShowInfo: (TrackSummary) -> Unit,
) {
    if (recentTracks.isEmpty()) {
        item {
            StateSurface {
                ContentState(
                    title = strings.insights.recentEmptyTitle,
                    message = strings.insights.recentEmptyNote,
                )
            }
        }
        return
    }

    item {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionHeader(
                title = strings.library.recentPlays,
                supportingText = strings.insights.recentCount(recentTracks.size),
                modifier = Modifier.weight(1f),
            )
            if (playableTracks.isNotEmpty()) {
                TextButton(
                    onClick = {
                        playableTracks.firstOrNull()?.let { CoverFlight.play(it.id, it.coverUrl) }
                        scope.launch {
                            AppModel.playback.playQueue(
                                playableTracks.map { toMediaId(it.id) },
                                startIndex = 0,
                            )
                        }
                    },
                ) {
                    CpText(strings.library.playAll)
                }
            }
        }
    }

    if (hasForeignTracks) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                shape = MaterialTheme.shapes.medium,
                color = cpCardSurface(),
            ) {
                CpText(
                    strings.insights.recentOtherSourceNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }

    recentPlaysRows(
        tracks = recentTracks,
        columns = columns,
        onPlay = { index ->
            val track = recentTracks[index]
            val plan = recentPlaybackPlan(recentTracks, activeProviderId, track.id)
            if (plan == null) {
                UiEvents.notify(strings.insights.recentOtherSourceBlocked)
            } else {
                CoverFlight.play(track.id, track.coverUrl)
                AppModel.playTrackClicked(toMediaId(track.id)) {
                    AppModel.playback.playQueue(
                        plan.tracks.map { toMediaId(it.id) },
                        startIndex = plan.startIndex,
                    )
                }
            }
        },
        onOptions = onSelectionChange,
        sourceLabelOf = sourceLabelOf,
        playableOf = playableOf,
        songActions = { track ->
            val playable = playableOf(track)
            val isLocal = track.id.startsWith("local://")
            val cloudId = track.originalMediaId ?: (if (!isLocal) track.id else null)
            val cloudFavId = cloudId?.let { runCatching { CPMediaId.parse(it).resourceId }.getOrDefault(it) }
            val isCloudFav = cloudFavId != null && cloudFavId in likedIds
            val localPath = if (isLocal) track.id.removePrefix("local://audio/").removePrefix("local://video/") else null
            val isLocalFav = localPath != null && localPath in localFavoritePaths
            val isFav = if (cloudId != null) isCloudFav else isLocalFav

            SongMenuActions(
                onPlay = if (playable) {
                    {
                        CoverFlight.play(track.id, track.coverUrl)
                        scope.launch {
                            val plan = recentPlaybackPlan(recentTracks, activeProviderId, track.id)
                                ?: return@launch
                            AppModel.playback.playQueue(
                                plan.tracks.map { toMediaId(it.id) },
                                startIndex = plan.startIndex,
                            )
                        }
                    }
                } else null,
                isFavorite = isFav,
                onToggleFavorite = if (playable && cloudId != null) {
                    {
                        scope.launch {
                            val target = cloudFavId !in likedIds
                            AppModel.playback.toggleFavoriteFor(cloudId)
                            UiEvents.notify(strings.downloads.favoriteCloudDone(target))
                        }
                    }
                } else if (playable && localPath != null) {
                    {
                        val now = AppModel.localMedia.favorites.toggle(localPath)
                        UiEvents.notify(
                            if (now) strings.downloads.addedToFavorites else strings.downloads.removedFromFavorites
                        )
                    }
                } else null,
                favoriteLabel = if (cloudId != null) {
                    if (isCloudFav) strings.downloads.unfavoriteCloud else strings.downloads.favoriteCloud
                } else {
                    if (isLocalFav) strings.downloads.removedFromFavorites else strings.downloads.favorite
                },
                onAddToQueue = if (playable) {
                    {
                        scope.launch { AppModel.playback.addToQueue(toMediaId(track.id)) }
                        UiEvents.notify(strings.library.queuedToPlay)
                    }
                } else null,
                onPlayNext = if (playable) {
                    {
                        scope.launch { AppModel.playback.addNextToQueue(toMediaId(track.id)) }
                        UiEvents.notify(strings.library.playNext)
                    }
                } else null,
                isDownloaded = cloudId != null && (isLocal || AppModel.isDownloaded(cloudId)),
                onDownload = if (playable && cloudId != null && !isLocal) {
                    { AppModel.downloadTrack(track) }
                } else null,
                onAddToPlaylist = if (playable && cloudId != null) {
                    { onAddToPlaylist(track) }
                } else null,
                onAddToLocalPlaylist = if (playable && localPath != null) {
                    { onAddToLocalPlaylist(localPath) }
                } else null,
                onOpenInFileManager = if (localPath != null) {
                    { revealInFileManager(localPath, strings.downloads) }
                } else null,
                onShare = if (cloudId != null) {
                    { shareText(songShareText(track)) }
                } else null,
                onShowInfo = { onShowInfo(track) },
            )
        },
    )
}

// ============================================================
// 概览
// ============================================================

private fun LazyListScope.overviewTab(
    strings: CpStrings,
    summary: InsightsSummary,
    daily: List<DailyAgg>,
    showYearCalendar: Boolean,
    scale: HeatScale,
    todayKey: String,
    green: Boolean,
    records: List<PlayRecord>,
    selectedDay: String?,
    scrobbleState: ScrobbleHubState,
    cloudListening: CloudListeningSnapshot,
    activeProviderId: String,
    scope: CoroutineScope,
    onRefreshCloud: (String) -> Unit,
    onOpenDislikeList: () -> Unit,
    annualReport: AnnualReportData,
    availableYears: List<Int>,
    onOpenAnnual: (Int) -> Unit,
    onOpenScrobble: () -> Unit,
    onSelectDay: (String) -> Unit,
    onToggleGreen: () -> Unit,
    onClear: () -> Unit,
) {
    // M3E 年度总结高光入口卡（全年常驻可进，支持切换可用年份）
    if (records.isNotEmpty()) {
        item {
            AnnualEntryHeroCard(
                report = annualReport,
                availableYears = availableYears,
                strings = strings,
                onOpenAnnual = onOpenAnnual,
            )
        }
        item { Spacer(Modifier.height(12.dp)) }
    }

    // 外部服务打卡同步状态卡片（Last.fm 等）
    item {
        ScrobbleSyncCard(
            scrobbleState = scrobbleState,
            strings = strings,
            onOpenScrobble = onOpenScrobble,
        )
    }

    item { Spacer(Modifier.height(12.dp)) }

    // 云端听歌数据互通卡片（统计 + 排行）
    item {
        CloudListeningSyncCard(
            snapshot = cloudListening,
            activeProviderId = activeProviderId,
            strings = strings,
            onRefresh = onRefreshCloud,
            onOpenDislikeList = onOpenDislikeList,
            onPlayTrack = { rawId ->
                scope.launch {
                    val mediaId = CPMediaId.toCanonicalMediaId(rawId, providerId = activeProviderId)
                    AppModel.playback.playQueue(listOf(mediaId), startIndex = 0)
                }
            },
        )
    }

    item { Spacer(Modifier.height(12.dp)) }

    item {
        // —— 大数字 Hero：总时长一句大号数字收口，下方一行等分小指标 ——
        // 与 SonicRingCard / 日图 / 日历保持原样，这是概览页的门面层大改。
        InsightsHeroMetrics(summary, strings)
    }
    item { Spacer(Modifier.height(20.dp)) }
    item { SonicRingCard(summary = summary, strings = strings) }

    if (daily.isNotEmpty()) {
        item { Spacer(Modifier.height(20.dp)) }
        item { CpListeningDayChart(daily = daily, strings = strings) }
    }

    item { Spacer(Modifier.height(20.dp)) }
    item { SectionHeader(title = strings.insights.calendarTitle, supportingText = strings.insights.calendarNote) }
    item { Spacer(Modifier.height(8.dp)) }

    if (daily.isEmpty()) {
        item {
            StateSurface {
                ContentState(
                    title = strings.insights.calendarEmptyTitle,
                    message = strings.insights.calendarEmptyNote,
                )
            }
        }
    } else {
        item {
            ListeningCalendarCard(
                daily = daily,
                scale = scale,
                todayKey = todayKey,
                green = green,
                showYearCalendar = showYearCalendar,
                strings = strings,
                onSelectDay = onSelectDay,
                onToggleGreen = onToggleGreen,
            )
        }
    }

    selectedDay?.let { day ->
        item { Spacer(Modifier.height(12.dp)) }
        item { SelectedDayCard(dayKey = day, records = records, strings = strings) }
    }

    if (summary.topArtists.isNotEmpty()) {
        item { Spacer(Modifier.height(20.dp)) }
        item { SectionHeader(title = strings.insights.topArtistsTitle, supportingText = strings.insights.rankedByPlayTime) }
        item { Spacer(Modifier.height(8.dp)) }
        item {
            InsightCard(spacing = 8.dp) {
                summary.topArtists.forEachIndexed { index, artist ->
                    RankRowExpressive(index + 1, artist, summary.topArtists.first().playedMs, strings)
                }
            }
        }
    }

    if (daily.isNotEmpty()) {
        item { Spacer(Modifier.height(12.dp)) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onClear) { CpText(strings.insights.clearTitle) }
            }
        }
    }
}

// ============================================================
// 习惯
// ============================================================

private fun LazyListScope.habitsTab(
    summary: InsightsSummary,
    strings: CpStrings,
) {
    item {
        MetricGrid(
            listOf(
                percent(summary.completedCount, summary.playCount) to strings.insights.metricCompletionRate,
                percent(summary.skippedCount, summary.playCount) to strings.insights.metricSkipRate,
                strings.insights.tracksLabel(summary.newTrackCount) to strings.insights.metricNewTracks,
            ),
        )
    }
    item { Spacer(Modifier.height(20.dp)) }
    item {
        SectionHeader(title = strings.insights.hourlyTitle, supportingText = strings.insights.hourlyNote)
    }
    item { Spacer(Modifier.height(8.dp)) }
    item {
        InsightCard {
            BarChart(
                values = summary.hourBuckets,
                labels = (0..23).map { if (it % 6 == 0) it.toString() else "" },
            )
        }
    }
    item { Spacer(Modifier.height(20.dp)) }
    item {
        SectionHeader(title = strings.insights.weekdayTitle, supportingText = strings.insights.weekdayNote)
    }
    item { Spacer(Modifier.height(8.dp)) }
    item {
        InsightCard {
            BarChart(
                values = summary.weekdayBuckets,
                labels = strings.insights.calendar.weekdayLabels,
            )
        }
    }
    if (summary.topTracks.isNotEmpty()) {
        item { Spacer(Modifier.height(20.dp)) }
        item {
            SectionHeader(title = strings.insights.topTracksTitle, supportingText = strings.insights.rankedByPlayTime)
        }
        item { Spacer(Modifier.height(8.dp)) }
        item {
            InsightCard(spacing = 8.dp) {
                summary.topTracks.forEach { track ->
                    RankRow(track, summary.topTracks.first().playedMs, strings)
                }
            }
        }
    }
}

private fun percent(part: Int, total: Int): String =
    if (total <= 0) "—" else "${(part * 100f / total).toInt()}%"

@Composable
private fun CloudListeningSyncCard(
    snapshot: CloudListeningSnapshot,
    activeProviderId: String,
    strings: CpStrings,
    onRefresh: (String) -> Unit,
    onPlayTrack: (String) -> Unit,
    onOpenDislikeList: () -> Unit,
) {
    val rangeKeys = listOf("week", "month", "year")
    val rangeLabels = listOf(
        strings.insights.cloudSyncWeek,
        strings.insights.cloudSyncMonth,
        strings.insights.cloudSyncAllTime,
    )
    val selectedIdx = rangeKeys.indexOf(snapshot.range).coerceAtLeast(0)

    InsightCard(spacing = 10.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                CpText(
                    text = strings.insights.cloudSyncTitle,
                    style = MaterialTheme.typography.titleMedium,
                )
                CpText(
                    text = strings.insights.cloudSyncNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                enabled = !snapshot.isLoading,
                onClick = { onRefresh(snapshot.range) },
            ) {
                CpText(
                    if (snapshot.isLoading) strings.insights.cloudSyncSyncing
                    else strings.insights.cloudSyncRefresh,
                )
            }
        }

        CpConnectedChoice(
            selectedIndex = selectedIdx,
            labels = rangeLabels,
            onSelect = { idx -> onRefresh(rangeKeys[idx]) },
        )

        val stats = snapshot.stats
        val summaryItems = buildList {
            stats?.totalDurationMs?.takeIf { it > 0L }?.let {
                add(formatTimeMs(it) to strings.insights.cloudSyncTotalDuration)
            }
            stats?.totalPlayCount?.takeIf { it > 0L }?.let {
                add(it.toString() to strings.insights.cloudSyncTotalPlays)
            }
            stats?.todayPlayCount?.takeIf { it > 0 }?.let {
                add(it.toString() to strings.insights.cloudSyncTodayPlays)
            }
        }
        if (summaryItems.isNotEmpty()) {
            MetricGrid(summaryItems)
        }

        val ranked = stats?.rankTracks.orEmpty()
        when {
            ranked.isNotEmpty() -> {
                ranked.take(5).forEachIndexed { idx, item ->
                    val artistText = item.track.artists.joinToString(" / ") { it.name }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayTrack(item.track.id) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CpText(
                            text = "${idx + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            CpText(
                                text = item.track.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (artistText.isNotBlank()) {
                                CpText(
                                    text = artistText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (item.playCount > 0L) {
                            CpText(
                                text = strings.insights.cloudSyncPlayCount(item.playCount.toInt()),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            snapshot.fallbackTracks.isNotEmpty() -> {
                snapshot.fallbackTracks.take(5).forEachIndexed { idx, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayTrack(track.id) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CpText(
                            text = "${idx + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            CpText(
                                text = track.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (track.artist.isNotBlank()) {
                                CpText(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            snapshot.unsupported -> {
                CpText(
                    text = strings.insights.cloudSyncUnsupported,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            snapshot.error != null -> {
                CpText(
                    text = "${strings.insights.cloudSyncFailed}: ${snapshot.error}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            !snapshot.isLoading && activeProviderId.isNotBlank() -> {
                CpText(
                    text = strings.insights.cloudSyncEmpty,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onOpenDislikeList) {
                CpText(strings.insights.dislikeListTitle)
            }
        }
    }
}
