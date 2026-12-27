package cp.player.app.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.BackHandler
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.recent.isRecentTrackPlayable
import cp.player.app.recent.recentMediaId
import cp.player.app.recent.recentPlaybackPlan
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.recent.recentPlayableTracks
import cp.player.app.recent.recentTrackProviderId
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpSearchTopAppBar
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalEmbeddedInPane
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.theme.cpCardSurface
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.launch

/**
 * 最近播放的**行**，铺进调用方的 [LazyListScope]。
 *
 * ### 为什么不直接把 [RecentPlaysScreen] 整个塞进别的列表
 * 本页正文自带一个 `LazyColumn` + `fillMaxSize`（它要能当独立整页用）。把它当
 * `item { RecentPlaysScreen(embedded = true).Content() }` 塞进「听歌报告」的列表里会崩：
 * `LazyColumn` 的 item 高度约束是**无界的**，内层滚动容器拿到 `maxHeight = Infinity`
 * ⇒ Compose 直接抛
 * `IllegalStateException: Vertically scrollable component was measured with an
 * infinity maximum height constraints`（离屏探针实测，桌面与安卓同一份代码）。
 *
 * ### 为什么 [columns] 由调用方算好传进来
 * `LazyScrollColumn` 的 content lambda 是 `LazyListScope.() -> Unit`、**不是** `@Composable`，
 * 所以这个扩展里读不了任何 composable 状态（`LocalIsExpanded` 也不行）。
 * 列数判据来自 Material 3 Adaptive 的窗口尺寸类，必须留在 `@Composable` 那一层。
 */
fun LazyListScope.recentPlaysRows(
    tracks: List<TrackSummary>,
    columns: Int,
    onPlay: (Int) -> Unit,
    onOptions: (TrackSummary) -> Unit,
    sourceLabelOf: (TrackSummary) -> String,
    playableOf: (TrackSummary) -> Boolean,
    songActions: @Composable (TrackSummary) -> SongMenuActions,
) {
    require(columns >= 1) { "columns 必须 ≥ 1，实际 $columns" }
    // 宽屏两列：一整行只放一首歌时，「歌名」和右端的「更多」按钮相隔上千 dp，
    // 视线要来回跳；两列之后每列 ≈700dp，与歌单详情页的曲目宽度相近。
    val rows = if (columns == 1) tracks.map { listOf(it) } else tracks.chunked(columns)
    val rowKeys = uniqueLazyKeys(rows) { row -> row.firstOrNull()?.id.orEmpty() }
    itemsIndexed(rows, key = { rowIndex, _ -> rowKeys[rowIndex] }) { rowIndex, row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEachIndexed { columnIndex, track ->
                val index = rowIndex * columns + columnIndex
                val playable = playableOf(track)
                SongItem(
                    track = track,
                    index = index,
                    total = tracks.size,
                    onClick = { onPlay(index) },
                    onOptionsClick = { onOptions(track) },
                    actions = songActions(track),
                    supportingSource = sourceLabelOf(track),
                    supportingBadge = if (playable) null else cpStrings().insights.recentOtherSourceBadge,
                    supportingBadgeAlert = !playable,
                    modifier = Modifier.weight(1f).alpha(if (playable) 1f else 0.62f),
                    swipeEnabled = playable,
                )
            }
            // 末尾一行是奇数时补等宽空位，否则最后一条会被单独拉满整行。
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * 最近播放完整列表。
 *
 * @param embedded 是否内嵌在桌面右侧面板里，或作为 tab 段落被别的页面收纳。
 *   为真时不画页内返回键 —— 那种形态下标题与返回都由窗口标题栏 / 宿主提供，
 *   而且 `pop()` 会退出 [MainScreen] 本身。
 */
class RecentPlaysScreen(private val embedded: Boolean = false) : RoutePage {
    @Composable
    override fun Content() {
        val s = cpStrings()
        val recentTracks by AppModel.recentTracksFlow.collectAsState()
        val scope = rememberCoroutineScope()
        val activeProvider by AppModel.activeProviderFlow.collectAsState()
        val provider = activeProvider?.id ?: AppModel.activeProviderId()
        val providerNames = remember(activeProvider) {
            runCatching { AppModel.availableProviders().associate { it.id to it.name } }
                .getOrDefault(emptyMap())
        }
        val playableTracks = remember(recentTracks, provider) {
            recentPlayableTracks(recentTracks, provider)
        }
        val hasForeignTracks = remember(recentTracks, provider) {
            recentTracks.any { !isRecentTrackPlayable(it, provider) }
        }
        val sourceLabelOf: (TrackSummary) -> String = { track ->
            recentSourceLabel(track, provider, providerNames, s.insights.recentLocalSource)
        }
        var searchQuery by remember { mutableStateOf("") }
        var isSearchActive by remember { mutableStateOf(false) }
        val inlineSearchFocusRequester = remember { FocusRequester() }
        val useInlineSearch = embedded || LocalEmbeddedInPane.current || LocalWindowChromeActive.current
        BackHandler(enabled = isSearchActive) {
            isSearchActive = false
            searchQuery = ""
        }
        val filteredTracks = remember(recentTracks, searchQuery, provider, providerNames, s.insights.recentLocalSource) {
            val q = searchQuery.trim()
            if (q.isEmpty()) {
                recentTracks
            } else {
                recentTracks.filter { track ->
                    track.name.contains(q, ignoreCase = true) ||
                        track.artist.contains(q, ignoreCase = true) ||
                        track.album?.contains(q, ignoreCase = true) == true ||
                        sourceLabelOf(track).contains(q, ignoreCase = true)
                }
            }
        }
        LaunchedEffect(isSearchActive, useInlineSearch) {
            if (isSearchActive && useInlineSearch) {
                runCatching { inlineSearchFocusRequester.requestFocus() }
            }
        }
        var selectedTrack by remember { mutableStateOf<TrackSummary?>(null) }
        // ⚠️ 「更多」弹层里点「歌单 / 歌曲信息」会**先回调动作、再自行关闭**弹层
        // （见 SongOptionsSheet 的 onClick）。所以这两个二级弹层的目标必须由**本层**
        // 持有 —— 交给弹层宿主自己 remember 的话，弹层一关宿主就被卸载，目标状态
        // 跟着丢，二级弹层永远不出现。
        var addToPlaylistTrack by remember { mutableStateOf<TrackSummary?>(null) }
        var addToLocalPlaylistPath by remember { mutableStateOf<String?>(null) }
        var showInfoTarget by remember { mutableStateOf<TrackSummary?>(null) }
        val likedIds by AppModel.playback.likedIds.collectAsState()
        val localFavoritePaths by AppModel.localMedia.favorites.paths.collectAsState()
        val scrobbleState by AppModel.scrobbleHub.state.collectAsState()
        val navigator = LocalAppNavigator.current
        val expanded = LocalIsExpanded.current

        val topBarActions = remember(recentTracks.isNotEmpty(), playableTracks, provider, isSearchActive, s) {
            buildList {
                if (recentTracks.isNotEmpty()) {
                    add(
                        TopBarAction(
                            icon = { Icon(Icons.Default.Search, contentDescription = s.common.search) },
                            onClick = {
                                if (isSearchActive) {
                                    isSearchActive = false
                                    searchQuery = ""
                                } else {
                                    isSearchActive = true
                                }
                            },
                            label = s.common.search,
                        ),
                    )
                }
                if (playableTracks.isNotEmpty()) {
                    add(
                        TopBarAction(
                            icon = { Icon(Icons.Default.PlayArrow, contentDescription = s.library.playAll) },
                            onClick = {
                                playableTracks.firstOrNull()?.let { CoverFlight.play(it.id, it.coverUrl) }
                                scope.launch {
                                    AppModel.playback.playQueue(
                                        playableTracks.map { recentMediaId(it, provider) },
                                        startIndex = 0,
                                    )
                                }
                            },
                        ),
                    )
                }
            }
        }

        CpRouteScaffold(
            title = s.library.recentPlays,
            onBack = if (embedded) null else ({ navigator.pop() }),
            embedded = embedded,
            topBarActions = topBarActions,
            topBarActionSelected = listOf(isSearchActive, false),
            searchTopBar = if (isSearchActive && !useInlineSearch) {
                {
                    CpSearchTopAppBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onExitSearch = {
                            isSearchActive = false
                            searchQuery = ""
                        },
                        placeholder = s.library.trackSearchHint,
                        resultCountBadge = if (searchQuery.isNotEmpty()) {
                            s.library.trackSearchResultCount(filteredTracks.size)
                        } else {
                            null
                        },
                        backContentDescription = s.library.trackSearchClose,
                        clearContentDescription = s.library.trackSearchClear,
                        windowInsets = SearchBarDefaults.windowInsets,
                    )
                }
            } else {
                null
            },
        ) { pageModifier ->
            Column(
                pageModifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isSearchActive && useInlineSearch && recentTracks.isNotEmpty()) {
                    CpSearchField(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onSubmit = {},
                        placeholder = s.library.trackSearchHint,
                        focusRequester = inlineSearchFocusRequester,
                        height = 40.dp,
                        onEscape = {
                            isSearchActive = false
                            searchQuery = ""
                            true
                        },
                        modifier = Modifier
                            .widthIn(max = CpSpacing.pageMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = CpSpacing.pageHorizontal, vertical = 6.dp),
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                if (recentTracks.isEmpty()) {
                    StateSurface(
                        modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
                            .padding(horizontal = CpSpacing.pageHorizontal, vertical = 16.dp),
                    ) {
                        ContentState(
                            title = s.insights.recentEmptyTitle,
                            message = s.insights.recentEmptyNote,
                        )
                    }
                } else {
                    val columns = if (expanded) 2 else 1
                    val navInsetDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val headerItems = if (hasForeignTracks) 3 else 2
                    val rowKeys = remember(filteredTracks, columns) {
                        val rows = if (columns == 1) filteredTracks.map { listOf(it) } else filteredTracks.chunked(columns)
                        uniqueLazyKeys(rows) { it.first().id }
                    }
                    val smartScroll = rememberSmartLazyListState(
                        routeKey = "recent_plays",
                        subKey = "cols:$columns:${if (isSearchActive) "search" else "all"}",
                        itemKeys = rowKeys,
                        headerCount = headerItems,
                        isContentReady = filteredTracks.isNotEmpty(),
                    )
                    // 宽屏两列：一整行只放一首歌时，「歌名」和右端的「更多」按钮相隔上千 dp，
                    // 视线要来回跳；两列之后每列 ≈700dp，与歌单详情页的曲目宽度相近。
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        LazyScrollColumn(
                            state = smartScroll.listState,
                            modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = 8.dp,
                                // 宽屏的 MiniPlayer 浮在底部，末尾要给它留一条安全带；安卓窄屏下考虑导航栏与浮动 MiniPlayer。
                                bottom = if (expanded) 96.dp else (navInsetDp + 84.dp),
                            ),
                            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                        ) {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { navigator.push(AppRoute.ScrobbleSettings) },
                                    shape = MaterialTheme.shapes.small,
                                    color = cpCardSurface(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                Icons.Filled.CloudSync,
                                                contentDescription = null,
                                                tint = if (scrobbleState.lastFmConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            CpText(
                                                text = if (scrobbleState.lastFmConnected) {
                                                    s.scrobble.insightsSyncConnected(
                                                        scrobbleState.lastFmUsername.orEmpty(),
                                                        scrobbleState.todayScrobbledCount,
                                                    )
                                                } else {
                                                    s.scrobble.insightsSyncDisconnected
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (scrobbleState.lastFmConnected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (scrobbleState.pendingQueueSize > 0) {
                                            TextButton(
                                                onClick = {
                                                    AppModel.scrobbleHub.flushPendingQueue()
                                                    UiEvents.notify(s.scrobble.flushQueueStarted)
                                                },
                                            ) {
                                                Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                CpText(s.scrobble.pendingQueueCount(scrobbleState.pendingQueueSize), style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }

                            item { Spacer(Modifier.height(10.dp)) }

                            if (hasForeignTracks) {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.medium,
                                        color = cpCardSurface(),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                Icons.Filled.Info,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            CpText(
                                                s.insights.recentOtherSourceNote,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            if (filteredTracks.isEmpty() && searchQuery.isNotBlank()) {
                                item {
                                    StateSurface(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    ) {
                                        ContentState(
                                            title = s.album.noSearchMatch(searchQuery.trim()),
                                            message = s.library.trackSearchHint,
                                        )
                                    }
                                }
                            } else {
                                recentPlaysRows(
                                    tracks = filteredTracks,
                                    columns = columns,
                                    onPlay = { index ->
                                        val track = filteredTracks[index]
                                        val plan = recentPlaybackPlan(recentTracks, provider, track.id)
                                        if (plan == null) {
                                            UiEvents.notify(s.insights.recentOtherSourceBlocked)
                                        } else {
                                            smartScroll.markOpenedPlayer(track.id)
                                            CoverFlight.play(track.id, track.coverUrl)
                                            AppModel.playTrackClicked(recentMediaId(track, provider)) {
                                                AppModel.playback.playQueue(
                                                    plan.tracks.map { recentMediaId(it, provider) },
                                                    startIndex = plan.startIndex,
                                                )
                                            }
                                        }
                                    },
                                    onOptions = { selectedTrack = it },
                                    sourceLabelOf = sourceLabelOf,
                                    playableOf = { isRecentTrackPlayable(it, provider) },
                                    songActions = { track ->
                                    val playable = isRecentTrackPlayable(track, provider)
                                    val isLocal = track.id.startsWith("local://")
                                    val cloudId = track.originalMediaId ?: (if (!isLocal) track.id else null)
                                    val cloudFavId = cloudId?.let { runCatching { cp.player.core.music.CPMediaId.parse(it).resourceId }.getOrDefault(it) }
                                    val isCloudFav = cloudFavId != null && cloudFavId in likedIds
                                    val localPath = if (isLocal) track.id.removePrefix("local://audio/").removePrefix("local://video/") else null
                                    val isLocalFav = localPath != null && localPath in localFavoritePaths
                                    val isFav = if (cloudId != null) isCloudFav else isLocalFav

                                    SongMenuActions(
                                        onPlay = if (playable) {
                                            {
                                                CoverFlight.play(track.id, track.coverUrl)
                                                scope.launch {
                                                    val plan = recentPlaybackPlan(recentTracks, provider, track.id)
                                                        ?: return@launch
                                                    AppModel.playback.playQueue(
                                                        plan.tracks.map { recentMediaId(it, provider) },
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
                                                    cp.player.app.ui.util.UiEvents.notify(s.downloads.favoriteCloudDone(target))
                                                }
                                            }
                                        } else if (playable && localPath != null) {
                                            {
                                                val now = AppModel.localMedia.favorites.toggle(localPath)
                                                cp.player.app.ui.util.UiEvents.notify(
                                                    if (now) s.downloads.addedToFavorites else s.downloads.removedFromFavorites
                                                )
                                            }
                                        } else null,
                                        favoriteLabel = if (cloudId != null) {
                                            if (isCloudFav) s.downloads.unfavoriteCloud else s.downloads.favoriteCloud
                                        } else {
                                            if (isLocalFav) s.downloads.removedFromFavorites else s.downloads.favorite
                                        },
                                        onAddToQueue = if (playable) {
                                            {
                                                scope.launch { AppModel.playback.addToQueue(recentMediaId(track, provider)) }
                                                cp.player.app.ui.util.UiEvents.notify(s.library.queuedToPlay)
                                            }
                                        } else null,
                                        onPlayNext = if (playable) {
                                            {
                                                scope.launch { AppModel.playback.addNextToQueue(recentMediaId(track, provider)) }
                                                cp.player.app.ui.util.UiEvents.notify(s.library.playNext)
                                            }
                                        } else null,
                                        isDownloaded = cloudId != null && (isLocal || AppModel.isDownloaded(cloudId)),
                                        onDownload = if (playable && cloudId != null && !isLocal) {
                                            { AppModel.downloadTrack(track) }
                                        } else null,
                                        onAddToPlaylist = if (playable && cloudId != null) {
                                            { addToPlaylistTrack = track }
                                        } else null,
                                        onAddToLocalPlaylist = if (playable && localPath != null) {
                                            { addToLocalPlaylistPath = localPath }
                                        } else null,
                                        onOpenInFileManager = if (localPath != null) {
                                            { cp.player.app.ui.util.revealInFileManager(localPath, s.downloads) }
                                        } else null,
                                        onShare = if (cloudId != null) {
                                            { shareText(songShareText(track)) }
                                        } else null,
                                        onShowInfo = { showInfoTarget = track },
                                    )
                                },
                            )
                            }
                        }
                    }
                    SmartScrollActionPill(
                        pill = smartScroll.activePill,
                        onAction = smartScroll::triggerPill,
                        onDismiss = smartScroll::dismissPill,
                    )
                }
                }
            }
        }

        selectedTrack?.let { track ->
            RecentPlaysOptionsHost(
                track = track,
                onDismiss = { selectedTrack = null },
                onAddToPlaylist = { addToPlaylistTrack = it },
                onShowInfo = { showInfoTarget = it },
                onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
            )
        }

        addToPlaylistTrack?.let { track ->
            val targetId = track.originalMediaId ?: track.id
            cp.player.app.ui.component.AddToPlaylistSheet(
                trackIds = listOf(targetId),
                onDismiss = { addToPlaylistTrack = null },
            )
        }

        addToLocalPlaylistPath?.let { path ->
            cp.player.app.ui.component.AddToLocalPlaylistDialog(
                trackPaths = listOf(path),
                onDismiss = { addToLocalPlaylistPath = null },
            )
        }

        showInfoTarget?.let { track ->
            cp.player.app.ui.component.SongDetailInfoDialog(
                track = track,
                onDismiss = { showInfoTarget = null },
            )
        }
    }
}

private fun recentSourceLabel(
    track: TrackSummary,
    fallbackProviderId: String,
    providerNames: Map<String, String>,
    localLabel: String,
): String {
    val providerId = recentTrackProviderId(track, fallbackProviderId)
    if (providerId == "local") return localLabel
    return providerNames[providerId]?.takeIf { it.isNotBlank() } ?: providerId
}

/**
 * 「最近播放」行的选项弹层宿主。
 *
 * 独立整页与听歌报告的「最近」tab 共用同一份 —— 两处各写一遍的话，
 * 收藏判定与文案迟早会漂。
 *
 * ⚠️ 这里只负责**弹层本身**；弹层里的「歌单 / 歌曲信息」二级弹层的目标由调用方持有，
 * 经 [onAddToPlaylist] / [onShowInfo] 回调出去。原因见调用点的注释 —— 弹层会先回调
 * 动作、再自行 `onDismiss`，宿主随之卸载，状态放这里会被一起丢掉。
 */
@Composable
fun RecentPlaysOptionsHost(
    track: TrackSummary?,
    onDismiss: () -> Unit,
    onAddToPlaylist: (TrackSummary) -> Unit,
    onShowInfo: (TrackSummary) -> Unit,
    onAddToLocalPlaylist: ((String) -> Unit)? = null,
) {
    if (track == null) return
    val s = cpStrings()
    val scope = rememberCoroutineScope()
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val provider = activeProvider?.id ?: AppModel.activeProviderId()
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val localFavorites by AppModel.localMedia.favorites.paths.collectAsState()
    val playable = isRecentTrackPlayable(track, provider)

    val isLocal = cp.player.core.music.CPMediaId.isLocal(track.id)
    val cloudId = track.originalMediaId ?: (if (!isLocal) track.id else null)
    val cloudFavId = cloudId?.let { cp.player.core.music.CPMediaId.toRawResourceId(it) }
    val localPath = if (isLocal) track.id.removePrefix("local://audio/").removePrefix("local://video/") else null
    val isLocalFav = localPath != null && localPath in localFavorites
    val isCloudFav = cloudFavId != null && cloudFavId in likedIds
    val isFav = if (cloudId != null) isCloudFav else isLocalFav

    SongOptionsSheet(
        songName = track.name,
        artistName = track.artist,
        coverUrl = track.coverUrl,
        trackInfo = track,
        isFavorite = isFav,
        isDownloaded = cloudId != null && (isLocal || AppModel.isDownloaded(cloudId)),
        onDismiss = onDismiss,
        onPlay = {
            if (!playable) {
                UiEvents.notify(s.insights.recentOtherSourceBlocked)
            } else {
                CoverFlight.play(track.id, track.coverUrl)
                scope.launch {
                    AppModel.playback.playQueue(listOf(recentMediaId(track, provider)), startIndex = 0)
                }
            }
        },
        onToggleFavorite = {
            if (!playable) {
                UiEvents.notify(s.insights.recentOtherSourceBlocked)
            } else if (cloudId != null) {
                scope.launch {
                    val target = cloudFavId !in likedIds
                    AppModel.playback.toggleFavoriteFor(cloudId)
                    cp.player.app.ui.util.UiEvents.notify(s.downloads.favoriteCloudDone(target))
                }
            } else if (localPath != null) {
                val now = AppModel.localMedia.favorites.toggle(localPath)
                cp.player.app.ui.util.UiEvents.notify(
                    if (now) s.downloads.addedToFavorites else s.downloads.removedFromFavorites
                )
            }
        },
        onAddToQueue = {
            if (!playable) {
                UiEvents.notify(s.insights.recentOtherSourceBlocked)
            } else {
                scope.launch { AppModel.playback.addToQueue(recentMediaId(track, provider)) }
                cp.player.app.ui.util.UiEvents.notify(s.library.queuedToPlay)
            }
        },
        onPlayNext = {
            if (!playable) {
                UiEvents.notify(s.insights.recentOtherSourceBlocked)
            } else {
                scope.launch { AppModel.playback.addNextToQueue(recentMediaId(track, provider)) }
                cp.player.app.ui.util.UiEvents.notify(s.library.playNext)
            }
        },
        onAddToPlaylist = {
            if (!playable) {
                UiEvents.notify(s.insights.recentOtherSourceBlocked)
            } else if (cloudId != null) {
                onAddToPlaylist(track)
            } else if (localPath != null) {
                onAddToLocalPlaylist?.invoke(localPath)
            }
        },
        onDownload = {
            if (!playable) {
                UiEvents.notify(s.insights.recentOtherSourceBlocked)
            } else if (cloudId != null && !isLocal) {
                AppModel.downloadTrack(track)
            }
        },
        onShowInfo = { onShowInfo(track) },
        onShare = {
            if (cloudId != null) {
                shareText(songShareText(track))
            } else {
                cp.player.app.ui.util.UiEvents.notify(s.player.shareUnavailableLocal)
            }
        },
    )
}
