package cp.player.app.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import cp.player.app.ui.component.CpText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.AppModel
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.AiSearchFollowUpBar
import cp.player.app.ui.component.formatAiHitSemanticBadge
import cp.player.app.ui.component.formatAiHitSupportingText
import cp.player.app.ui.component.formatAiIntentSummary
import cp.player.app.ui.component.AlbumItem
import cp.player.app.ui.component.AlbumMenuActions
import cp.player.app.ui.component.AlbumOptionsSheet
import cp.player.app.ui.component.ArtistItem
import cp.player.app.ui.component.ArtistMenuActions
import cp.player.app.ui.component.ArtistOptionsSheet
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAnimatedSuggestionDropdown
import cp.player.app.ui.component.CpCardRowSkeleton
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpNativeSearchBar
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpSearchFieldHeight
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabScaffold
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.CpSectionHeaderSkeleton
import cp.player.app.ui.component.CpSkeletonCaption
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.albumShareText
import cp.player.app.ui.component.artistShareText
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.toTrackSummary
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.shareText
import cp.player.app.ui.model.SearchScreenModel
import cp.player.app.repository.SearchType
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.media.MediaType
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 搜索框与它上方那条边的距离。
 *
 * 12dp 而不是区块间距（[CpSpacing.section] 28dp）：搜索框、类型切换行、结果列表是**同一组
 * 控件**，内部的节奏要紧；区块间距留给「最近搜索」↔「热门搜索」那种真正的分组。
 */
private val SearchFieldTopPadding = 12.dp

/** 最近搜索默认展示的条数；超出的部分折叠进 `+N` 卡片。 */
private const val HistoryPreviewCount = 9

private val HistoryCardHeight = 44.dp

/**
 * 最近搜索卡片的宽度按文字长度分级。
 *
 * 固定等宽会让「周杰伦」占一整行、「晴天」旁边空一大块；按长度分四档后，
 * 短词是胶囊、长词是宽卡，扫视时更接近 M3 Expressive 的「内容决定形状」。
 * 最大宽度仍受限，避免长关键词把一行挤成一张通栏卡。
 */
private fun historyCardWidth(keyword: String): Dp = when (keyword.length) {
    in 0..3 -> 92.dp
    in 4..6 -> 148.dp
    in 7..10 -> 190.dp
    else -> 228.dp
}

class SearchScreen(
    private val initialQuery: String = "",
    private val embedded: Boolean = false,
) : RoutePage {
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val model = pageModel { SearchScreenModel(initialQuery) }
        val state by model.state.collectAsState()
        val scope = rememberCoroutineScope()
        val activeProvider by AppModel.activeProviderFlow.collectAsState()
        val provider = activeProvider?.id ?: AppModel.activeProviderId()
        val toMediaId = { id: String -> AppModel.toMediaId(id, provider) }
        val navigator = LocalAppNavigator.current

        // 歌单搜索结果那一行右侧的「更多」需要一个动作来源：本页没有自己的
        // ScreenModel，就借 HomeScreenModel 现成的那几个歌单动作（播放 / 队列 /
        // 下载 / 分享 / 删除或取消收藏）—— 与侧栏、歌单详情页共用同一套实现，
        // 不必在这里再抄一遍「先取详情再拿曲目」的取数逻辑。
        val playlistActions = pageModel {
            cp.player.app.ui.model.HomeScreenModel(loadDiscovery = false)
        }
        val s = cpStrings()
        var playlistOptionsTarget by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<cp.player.core.music.PlaylistSummary?>(null)
        }
        var albumOptionsTarget by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<AlbumSummary?>(null)
        }
        var artistOptionsTarget by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<ArtistSummary?>(null)
        }
        var favoriteAlbumIds by remember { mutableStateOf<Set<String>>(emptySet()) }
        val userProfile by AppModel.userProfileFlow.collectAsState()
        val albumFavoriteGeneration by AppModel.albumFavoriteGeneration.collectAsState()
        val sourceGeneration by AppModel.sourceGeneration.collectAsState()
        val accountGeneration by AppModel.accountGeneration.collectAsState()
        LaunchedEffect(state.searchType, userProfile, albumFavoriteGeneration, sourceGeneration, accountGeneration) {
            if (userProfile == null) {
                favoriteAlbumIds = emptySet()
            } else if (state.searchType == SearchType.ALBUM) {
                val res = withContext(PlatformDispatchers.IO) {
                    runCatching { AppModel.musicRepository.getUserAlbums(limit = 300) }.getOrNull()
                }
                if (res is BackendResult.Success) {
                    favoriteAlbumIds = res.data.map { it.resourceId }.toSet()
                }
            }
        }

        // 本页有**两种角色**：
        //  (a) 「搜索」tab 的根内容 —— 由 TabContent 渲染，外壳已经画了顶栏（标题=tab 名），
        //      这里再套一层路由外壳就是**双顶栏**，所以必须原样输出正文；
        //  (b) 被首页 push 出来的路由页 —— 需要自己的标题与返回键（否则宽屏平板无顶栏、
        //      无返回，桌面窗口标题也会停在「首页」）。
        val isRoutePage = !embedded

        // 窄屏触控（Android 手机或桌面手机预览窄屏）：采用 M3E 原生可展开搜索栏，
        // 点击后全屏承接软键盘、实时建议与历史/热搜；桌面与平板宽屏保持原地直输与轻浮层，
        // 避免进页面自动聚焦时弹出模态遮罩打断热搜/历史浏览。
        val hasHardwareKeyboard = cp.player.app.ui.util.LocalHardwareKeyboardConnected.current
        val useNativeFullScreenSearch = (isAndroidPlatform() && !hasHardwareKeyboard) || (DesktopShell.isMobileMode && !LocalIsExpanded.current)
        var collapseSignal by remember { mutableIntStateOf(0) }

        // 桌面标题栏的全局搜索框把关键词投递到这里。它是唯一消费者（MainScreen 只负责切 tab，
        // 不消费），所以这里喂给 ScreenModel 后立刻置回 null。见 DesktopShell 的 KDoc。
        val pendingSearchQuery = cp.player.app.ui.util.DesktopShell.pendingSearchQuery
        androidx.compose.runtime.LaunchedEffect(pendingSearchQuery) {
            if (!pendingSearchQuery.isNullOrBlank()) {
                collapseSignal++
                model.search(pendingSearchQuery)
                cp.player.app.ui.util.DesktopShell.pendingSearchQuery = null
            }
        }
        val submitSearch: (String) -> Unit = { target ->
            if (state.aiMode) {
                model.searchAi(target)
            } else {
                model.search(target)
            }
        }
        val likedIds by AppModel.playback.likedIds.collectAsState()
        var selectedTrack by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<cp.player.core.music.TrackSummary?>(null)
        }
        var addToPlaylistTrack by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<cp.player.core.music.TrackSummary?>(null)
        }
        // 「歌曲信息」的目标：与其余页面同款，走共享的 SongDetailInfoDialog。
        var showInfoTarget by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<cp.player.core.music.TrackSummary?>(null)
        }
        // 「清空搜索历史」的二次确认：一键即生效会把积累的搜索痕迹一次抹掉。
        val confirm = cp.player.app.ui.component.rememberConfirmState()
        val buildAlbumMenuActions: (AlbumSummary) -> AlbumMenuActions = { album ->
            val isRemoteAlbum = activeProvider != null
            val isAlbumFavorite = album.resourceId in favoriteAlbumIds
            val resolveAlbumTracks: suspend () -> Pair<List<TrackSummary>, Boolean> = {
                if (isRemoteAlbum) {
                    val res = withContext(PlatformDispatchers.IO) {
                        runCatching { AppModel.musicRepository.getAlbumDetail(album.resourceId) }.getOrNull()
                    }
                    val tracks = (res as? BackendResult.Success)?.data?.tracks.orEmpty()
                    tracks to (res is BackendResult.Success)
                } else {
                    val tracks = AppModel.localMedia.items().value
                        .filter { it.mediaType == MediaType.AUDIO && it.album == album.name }
                        .map { it.toTrackSummary(s.downloads.unknownArtist) }
                    tracks to true
                }
            }
            val validArtistId = album.artistId?.takeIf { it > 0L }
            val validArtistResId = album.artistResourceId
                ?.takeIf { it.isNotBlank() && it != "0" }
                ?: validArtistId?.toString()
            val toggleAlbumFavorite: (Boolean) -> Unit = { target ->
                scope.launch {
                    val ok = withContext(PlatformDispatchers.IO) {
                        runCatching { AppModel.musicRepository.subscribeAlbum(album.resourceId, target) }
                            .getOrDefault(false)
                    }
                    if (ok) {
                        favoriteAlbumIds = if (target) {
                            favoriteAlbumIds + album.resourceId
                        } else {
                            favoriteAlbumIds - album.resourceId
                        }
                        UiEvents.notify(s.album.favoriteAlbumDone(target))
                    } else {
                        UiEvents.notify(s.album.favoriteAlbumFailed)
                    }
                }
            }
            AlbumMenuActions(
                isFavorite = isAlbumFavorite,
                onPlay = {
                    scope.launch {
                        val (tracks, loaded) = resolveAlbumTracks()
                        if (tracks.isEmpty()) {
                            UiEvents.notify(if (loaded) s.contextMenu.emptyAlbumTracks else s.contextMenu.albumLoadFailed)
                            return@launch
                        }
                        CoverFlight.play(tracks.first().id, album.coverUrl ?: tracks.first().coverUrl)
                        AppModel.playback.playQueue(
                            tracks.map { toMediaId(it.id) },
                            startIndex = 0,
                            sourceId = album.resourceId,
                        )
                    }
                },
                onPlayNext = {
                    scope.launch {
                        val (tracks, loaded) = resolveAlbumTracks()
                        if (tracks.isEmpty()) {
                            UiEvents.notify(if (loaded) s.contextMenu.emptyAlbumTracks else s.contextMenu.albumLoadFailed)
                            return@launch
                        }
                        tracks.asReversed().forEach { AppModel.playback.addNextToQueue(toMediaId(it.id)) }
                        UiEvents.notify(s.contextMenu.albumPlayNext(album.name))
                    }
                },
                onAddToQueue = {
                    scope.launch {
                        val (tracks, loaded) = resolveAlbumTracks()
                        if (tracks.isEmpty()) {
                            UiEvents.notify(if (loaded) s.contextMenu.emptyAlbumTracks else s.contextMenu.albumLoadFailed)
                            return@launch
                        }
                        tracks.forEach { AppModel.playback.addToQueue(toMediaId(it.id)) }
                        UiEvents.notify(s.contextMenu.albumQueued(album.name))
                    }
                },
                onDownload = if (isRemoteAlbum) {
                    {
                        confirm.requestDownloadAll(s, album.name, album.trackCount) {
                            scope.launch {
                                val (tracks, loaded) = resolveAlbumTracks()
                                if (tracks.isEmpty()) {
                                    UiEvents.notify(if (loaded) s.contextMenu.emptyAlbumTracks else s.contextMenu.albumLoadFailed)
                                } else {
                                    AppModel.downloadTracks(tracks)
                                }
                            }
                        }
                    }
                } else {
                    null
                },
                onOpenArtist = if (isRemoteAlbum && validArtistResId != null) {
                    {
                        navigator.push(
                            AppRoute.UserProfile(
                                uid = validArtistId ?: 0L,
                                displayName = album.artistName,
                                resourceId = validArtistResId,
                            )
                        )
                    }
                } else {
                    null
                },
                onToggleFavorite = if (isRemoteAlbum) {
                    {
                        if (userProfile == null) {
                            UiEvents.notify(s.album.favoriteAlbumNeedLogin)
                        } else if (isAlbumFavorite) {
                            confirm.request(
                                title = s.album.unfavoriteAlbumAction,
                                message = s.album.unfavoriteAlbumMessage(album.name),
                                confirmLabel = s.album.unfavoriteAlbumAction,
                                destructive = false,
                                onConfirm = { toggleAlbumFavorite(false) },
                            )
                        } else {
                            toggleAlbumFavorite(true)
                        }
                    }
                } else {
                    null
                },
                onShare = if (isRemoteAlbum) {
                    { shareText(albumShareText(album.resourceId, album.name)) }
                } else {
                    null
                },
            )
        }
        val buildArtistMenuActions: (ArtistSummary) -> ArtistMenuActions = { artist ->
            val isRemoteArtist = activeProvider != null
            val resolveArtistTracks: suspend () -> Pair<List<TrackSummary>, Boolean> = {
                if (isRemoteArtist) {
                    val res = withContext(PlatformDispatchers.IO) {
                        runCatching { AppModel.musicRepository.getArtistTopSongs(artist.resourceId) }.getOrNull()
                    }
                    val tracks = (res as? BackendResult.Success)?.data.orEmpty()
                    tracks to (res is BackendResult.Success)
                } else {
                    val tracks = AppModel.localMedia.items().value
                        .filter { it.mediaType == MediaType.AUDIO && it.artist == artist.name }
                        .map { it.toTrackSummary(s.downloads.unknownArtist) }
                    tracks to true
                }
            }
            ArtistMenuActions(
                onPlay = {
                    scope.launch {
                        val (tracks, loaded) = resolveArtistTracks()
                        if (tracks.isEmpty()) {
                            UiEvents.notify(if (loaded) s.contextMenu.emptyArtistTopSongs else s.contextMenu.artistLoadFailed)
                            return@launch
                        }
                        CoverFlight.play(tracks.first().id, artist.avatarUrl ?: tracks.first().coverUrl)
                        AppModel.playback.playQueue(
                            tracks.map { toMediaId(it.id) },
                            startIndex = 0,
                        )
                    }
                },
                onPlayNext = {
                    scope.launch {
                        val (tracks, loaded) = resolveArtistTracks()
                        if (tracks.isEmpty()) {
                            UiEvents.notify(if (loaded) s.contextMenu.emptyArtistTopSongs else s.contextMenu.artistLoadFailed)
                            return@launch
                        }
                        tracks.asReversed().forEach { AppModel.playback.addNextToQueue(toMediaId(it.id)) }
                        UiEvents.notify(s.contextMenu.artistPlayNext(artist.name))
                    }
                },
                onAddToQueue = {
                    scope.launch {
                        val (tracks, loaded) = resolveArtistTracks()
                        if (tracks.isEmpty()) {
                            UiEvents.notify(if (loaded) s.contextMenu.emptyArtistTopSongs else s.contextMenu.artistLoadFailed)
                            return@launch
                        }
                        tracks.forEach { AppModel.playback.addToQueue(toMediaId(it.id)) }
                        UiEvents.notify(s.contextMenu.artistQueued(artist.name))
                    }
                },
                onDownload = if (isRemoteArtist) {
                    {
                        scope.launch {
                            val (tracks, loaded) = resolveArtistTracks()
                            if (tracks.isEmpty()) {
                                UiEvents.notify(if (loaded) s.contextMenu.emptyArtistTopSongs else s.contextMenu.artistLoadFailed)
                            } else {
                                confirm.requestDownloadAll(s, artist.name, tracks.size) {
                                    AppModel.downloadTracks(tracks)
                                }
                            }
                        }
                    }
                } else {
                    null
                },
                onOpenProfile = if (isRemoteArtist) {
                    { navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId)) }
                } else {
                    null
                },
                onShare = if (isRemoteArtist) {
                    { shareText(artistShareText(artist.resourceId, artist.name)) }
                } else {
                    null
                },
            )
        }
        // 最近搜索默认只铺 9 条；`+N` 卡片展开后显示全部（模型最多保留 30 条）。
        var historyExpanded by remember { mutableStateOf(false) }

        // 搜索框焦点：既是建议下拉的显示判据（失焦即收起），也是本页「点别处关闭下拉」的
        // 唯一手段 —— 下拉是浮层，只能靠焦点语义判断「用户已经去干别的了」。
        val searchFocusRequester = remember { FocusRequester() }
        val focusManager = LocalFocusManager.current
        var fieldFocused by remember { mutableStateOf(false) }
        var highlightedSuggestionIndex by remember(state.suggestions) { mutableIntStateOf(-1) }
        val searchSurfaceActive = cp.player.app.ui.util.LocalKeyboardSurfaceActive.current
        var searchLaidOut by remember { mutableStateOf(false) }
        val searchFocusEntry = remember(searchFocusRequester) {
            cp.player.app.ui.util.PageSearchFocusRegistry.Entry(
                surfaceActive = searchSurfaceActive && !useNativeFullScreenSearch,
                isVisibleAndLaidOut = searchLaidOut,
                onFocusSearch = { runCatching { searchFocusRequester.requestFocus() }.isSuccess },
            )
        }
        SideEffect {
            searchFocusEntry.surfaceActive = searchSurfaceActive && !useNativeFullScreenSearch
            searchFocusEntry.isVisibleAndLaidOut = searchLaidOut
        }
        DisposableEffect(searchFocusEntry) {
            cp.player.app.ui.util.PageSearchFocusRegistry.register(searchFocusEntry)
            onDispose { cp.player.app.ui.util.PageSearchFocusRegistry.unregister(searchFocusEntry) }
        }
        val resultItemKeys = remember(state.result, state.searchType) {
            val res = state.result ?: return@remember emptyList()
            when (state.searchType) {
                SearchType.SONG -> res.songs.map { it.id }
                SearchType.ALBUM -> res.albums.map { "album-${it.resourceId}" }
                SearchType.PLAYLIST -> res.playlists.map { "playlist-${it.resourceId}" }
                else -> res.artists.map { "artist-${it.resourceId}" }
            }
        }
        val historyKeys = remember(state.hotSearches) { state.hotSearches.map { it.keyword } }
        val historyHeaderCount = (if (state.query.isBlank() && state.searchHistory.isNotEmpty()) 3 else 0) +
            (if (state.query.isBlank()) 1 else 0)
        val historySmartScroll = rememberSmartLazyListState(
            routeKey = "search:history",
            itemKeys = historyKeys,
            headerCount = historyHeaderCount,
            isContentReady = state.result == null && !state.loading,
            respondToActiveTabTap = !isRoutePage && state.result == null,
        )
        val resultSmartScroll = rememberSmartLazyListState(
            routeKey = "search:results",
            subKey = "${state.searchType}:${state.query}",
            itemKeys = resultItemKeys,
            headerCount = 1,
            isContentReady = state.result != null && !state.loading,
            respondToActiveTabTap = !isRoutePage && state.result != null,
        )
        val suggestionsVisible = !useNativeFullScreenSearch &&
            !state.aiMode &&
            fieldFocused &&
            state.query.isNotBlank() &&
            state.suggestions.isNotEmpty() &&
            state.result == null
        // 桌面 / 宽屏平板 / 接入硬件键盘的手机与平板进到搜索这一页就应当能直接打字（否则还得先点一下输入框）。
        // ⚠️ 纯触屏全屏搜索模式不自动聚焦；未激活 tab 或从详情页 POP 返回时同样不抢焦点，避免弹出软键盘盖住刚浏览的列表。
        LaunchedEffect(
            useNativeFullScreenSearch,
            searchSurfaceActive,
            resultSmartScroll.suppressAutoFocus,
            historySmartScroll.suppressAutoFocus,
        ) {
            if (!useNativeFullScreenSearch &&
                searchSurfaceActive &&
                !resultSmartScroll.suppressAutoFocus &&
                !historySmartScroll.suppressAutoFocus
            ) {
                runCatching { searchFocusRequester.requestFocus() }
            }
        }

        // 底栏 / Rail 搜索图标双击：参考 PixelPlayerOSS，把焦点拉回搜索框。
        // 消费方是本页自己（双击时必然已在搜索 tab 上）；令牌自增即触发，不回写。
        // 窄屏全屏搜索走 CpNativeSearchBar（无外部 FocusRequester 可抓），
        // 那条路双击时先收起全屏层再由用户点栏展开，这里只处理原地输入框。
        val searchDoubleTapNonce = cp.player.app.ui.util.DesktopShell.searchDoubleTapNonce
        var handledSearchDoubleTapNonce by remember { mutableStateOf(searchDoubleTapNonce) }
        LaunchedEffect(searchDoubleTapNonce) {
            if (searchDoubleTapNonce == handledSearchDoubleTapNonce) return@LaunchedEffect
            handledSearchDoubleTapNonce = searchDoubleTapNonce
            if (!useNativeFullScreenSearch) {
                runCatching { searchFocusRequester.requestFocus() }
            }
        }

        // 正文整体收进一个 lambda，便于按上面两种角色决定是否套 CpRouteScaffold。
        val routeBody: @Composable (Modifier) -> Unit = { contentModifier ->
        Column(
            contentModifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    searchLaidOut = coords.isAttached && coords.size.width > 0 && coords.size.height > 0
                },
        ) {
            if (useNativeFullScreenSearch) {
                Box(
                    Modifier
                        .widthIn(max = CpSpacing.pageMaxWidth)
                        .fillMaxWidth()
                        .align(Alignment.CenterHorizontally)
                        .padding(
                            start = CpSpacing.pageHorizontal,
                            end = CpSpacing.pageHorizontal,
                            top = 6.dp,
                        ),
                ) {
                    CpNativeSearchBar(
                        query = state.query,
                        onQueryChange = model::setQuery,
                        onSubmit = { submitted -> submitSearch(submitted) },
                        placeholder = if (state.aiMode) s.ai.aiSearchHint else null,
                        collapseSignal = collapseSignal,
                        active = if (isRoutePage) true else searchSurfaceActive,
                        suppressFocusOnReturn = resultSmartScroll.suppressAutoFocus || historySmartScroll.suppressAutoFocus,
                        showSubmitButton = state.aiMode,
                        submitContentDescription = s.ai.aiSearchAction,
                        modifier = Modifier.fillMaxWidth(),
                    ) { collapse ->
                        LazyScrollColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                horizontal = CpSpacing.pageHorizontal,
                                vertical = 12.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                        ) {
                            when {
                                !state.aiMode && state.query.isNotBlank() && state.suggestions.isNotEmpty() -> {
                                    items(state.suggestions.size) { index ->
                                        val suggestion = state.suggestions[index]
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(MaterialTheme.shapes.medium)
                                                .clickable {
                                                    collapse()
                                                    submitSearch(suggestion)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                Icons.Filled.Search,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Spacer(Modifier.width(14.dp))
                                            CpText(
                                                suggestion,
                                                style = MaterialTheme.typography.bodyLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                state.query.isBlank() -> {
                                    if (state.searchHistory.isNotEmpty()) {
                                        item {
                                            SectionHeader(
                                                title = "最近搜索",
                                                action = {
                                                    TextButton(onClick = {
                                                        confirm.request(
                                                            title = "清空搜索历史",
                                                            message = "确定清空全部 ${state.searchHistory.size} 条搜索记录吗？",
                                                            confirmLabel = "清空",
                                                            onConfirm = model::clearHistory,
                                                        )
                                                    }) { CpText("清空") }
                                                },
                                            )
                                        }
                                        item {
                                            SearchHistoryFlow(
                                                history = state.searchHistory,
                                                expanded = historyExpanded,
                                                onSearch = { keyword ->
                                                    collapse()
                                                    submitSearch(keyword)
                                                },
                                                onExpand = { historyExpanded = true },
                                                onCollapse = { historyExpanded = false },
                                            )
                                        }
                                        item { Spacer(Modifier.height(CpSpacing.section)) }
                                    }
                                    item { SectionHeader(title = "按风格浏览") }
                                    item {
                                        HomeGenreExploreCards(
                                            onSelectGenre = { query ->
                                                collapse()
                                                submitSearch(query)
                                            },
                                            compact = !LocalIsExpanded.current,
                                        )
                                    }
                                    item { Spacer(Modifier.height(CpSpacing.section)) }
                                    if (state.hotSearches.isNotEmpty()) {
                                        item { SectionHeader(title = "热门搜索") }
                                        items(state.hotSearches.size) { index ->
                                            val hot = state.hotSearches[index]
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clip(MaterialTheme.shapes.medium)
                                                    .clickable {
                                                        collapse()
                                                        submitSearch(hot.keyword)
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                CpText(
                                                    "${index + 1}",
                                                    modifier = Modifier.width(28.dp),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = if (index < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Column(Modifier.weight(1f)) {
                                                    CpText(hot.keyword, maxLines = 1)
                                                    if (hot.description.isNotBlank()) {
                                                        CpText(
                                                            hot.description,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 2,
                                                        )
                                                    }
                                                }
                                                Icon(
                                                    Icons.AutoMirrored.Filled.TrendingUp,
                                                    null,
                                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                                )
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    item {
                                        if (state.aiMode) {
                                            ContentState(
                                                title = s.ai.aiSearchModeAi,
                                                message = s.ai.aiSearchReadyNote(state.query.trim()),
                                                actionLabel = s.ai.aiSearchAction,
                                                onAction = {
                                                    val target = state.query.trim()
                                                    if (target.isNotEmpty()) {
                                                        collapse()
                                                        model.searchAi(target)
                                                    }
                                                },
                                            )
                                        } else {
                                            ContentState(
                                                title = "按搜索键查找结果",
                                                message = "将从当前音源搜索「${state.query.trim()}」",
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // 搜索框与建议下拉共用一层容器，宽度按 [CpSpacing.pageMaxWidth] 收口、居中 ——
                // ⚠️ `widthIn` 必须写在 `fillMaxWidth` **之前**，否则后者先把约束钉死、前者是空操作。
                // `padding` 放在 `height` 之前，使外层留足 12dp 顶距、内层精确保有 52dp 输入框高。
                Box(
                    Modifier
                        // 浮层要盖住下方所有兄弟（类型切换行、结果列表）—— 本 Box 是 Column 的
                        // 第一个孩子，**绘制顺序在后续兄弟之前**，不加 zIndex 的话「热门搜索 /
                        // 搜索结果」的文字会画在下拉上面（离屏渲染抓出来的）。zIndex 不影响布局。
                        .zIndex(1f)
                        .widthIn(max = CpSpacing.pageMaxWidth)
                        .fillMaxWidth()
                        .padding(
                            start = CpSpacing.pageHorizontal,
                            end = CpSpacing.pageHorizontal,
                            top = SearchFieldTopPadding,
                        )
                        .height(CpSearchFieldHeight)
                        .align(Alignment.CenterHorizontally),
                ) {
                    CpSearchField(
                        query = state.query,
                        onQueryChange = model::setQuery,
                        onSubmit = {
                            val target = if (!state.aiMode && suggestionsVisible && highlightedSuggestionIndex in state.suggestions.indices) {
                                state.suggestions[highlightedSuggestionIndex]
                            } else {
                                state.query
                            }
                            focusManager.clearFocus()
                            submitSearch(target)
                        },
                        onFocusChange = {
                            fieldFocused = it
                            if (!it) highlightedSuggestionIndex = -1
                        },
                        placeholder = if (state.aiMode) s.ai.aiSearchHint else null,
                        focusRequester = searchFocusRequester,
                        showSubmitButton = state.aiMode,
                        submitContentDescription = s.ai.aiSearchAction,
                        onNavigateSuggestion = { delta ->
                            if (!suggestionsVisible) return@CpSearchField false
                            val size = state.suggestions.size
                            highlightedSuggestionIndex = when {
                                highlightedSuggestionIndex == -1 && delta > 0 -> 0
                                highlightedSuggestionIndex == -1 && delta < 0 -> size - 1
                                else -> (highlightedSuggestionIndex + delta + size) % size
                            }
                            true
                        },
                        onEscape = {
                            when {
                                suggestionsVisible -> {
                                    highlightedSuggestionIndex = -1
                                    focusManager.clearFocus()
                                    true
                                }
                                state.query.isNotEmpty() -> {
                                    model.setQuery("")
                                    true
                                }
                                else -> false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CpAnimatedSuggestionDropdown(
                        visible = suggestionsVisible,
                        suggestions = state.suggestions,
                        highlightedIndex = highlightedSuggestionIndex,
                        onPick = { picked ->
                            // 先收焦点再搜索：下拉的显示判据就是「输入框有焦点」，
                            // 不收的话它会一直浮在结果列表上面。
                            focusManager.clearFocus()
                            model.search(picked)
                        },
                        // 从搜索框下沿往下浮 4dp —— 贴合 M3E DockedSearchBarWithGap 的微距层次感。
                        modifier = Modifier.fillMaxWidth().offset(y = CpSearchFieldHeight + 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (state.query.isNotBlank() || state.result != null || state.aiMode) {
                val choiceModifier = Modifier
                    .widthIn(max = CpSpacing.pageMaxWidth)
                    .padding(horizontal = CpSpacing.pageHorizontal)
                    .align(Alignment.CenterHorizontally)
                CpConnectedChoice(
                    selectedIndex = if (state.aiMode) 1 else 0,
                    labels = listOf("关键词", "AI 语义"),
                    onSelect = { idx -> model.setAiMode(idx == 1) },
                    modifier = choiceModifier,
                )
                if (!state.aiMode) {
                    Spacer(Modifier.height(8.dp))
                    val types = listOf(
                        SearchType.SONG to "歌曲",
                        SearchType.ALBUM to "专辑",
                        SearchType.ARTIST to "歌手",
                        SearchType.PLAYLIST to "歌单",
                    )
                    CpConnectedChoice(
                        selectedIndex = types.indexOfFirst { it.first == state.searchType }.coerceAtLeast(0),
                        labels = types.map { it.second },
                        onSelect = { idx -> model.selectSearchType(types[idx].first) },
                        modifier = choiceModifier,
                    )
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                when {
                    state.aiMode -> {
                        val aiResult = state.aiResult
                        when {
                            state.aiSearching && aiResult == null -> LazyScrollColumn(
                                Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = CpSpacing.pageHorizontal,
                                    end = CpSpacing.pageHorizontal,
                                    top = CpSpacing.listRowGap,
                                    bottom = CpSpacing.formBottomInset,
                                ),
                                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                            ) {
                                item { CpSkeletonCaption("AI 语义搜索中…") }
                                item { CpSongRowSkeleton(rows = 8) }
                            }
                            state.aiError != null && aiResult == null -> StateSurface(
                                Modifier.widthIn(max = CpSpacing.pageMaxWidth).padding(20.dp),
                            ) {
                                ContentState(
                                    title = "AI 搜索未完成",
                                    message = state.aiError,
                                    error = true,
                                    actionLabel = "重试",
                                    onAction = { model.retryAiSearch() },
                                )
                            }
                            aiResult == null -> StateSurface(
                                Modifier.widthIn(max = CpSpacing.pageMaxWidth).padding(20.dp),
                            ) {
                                val trimmedAiQuery = state.query.trim()
                                if (trimmedAiQuery.isNotEmpty()) {
                                    ContentState(
                                        title = "AI 语义搜索",
                                        message = s.ai.aiSearchReadyNote(trimmedAiQuery),
                                        actionLabel = s.ai.aiSearchAction,
                                        onAction = {
                                            focusManager.clearFocus()
                                            model.searchAi(trimmedAiQuery)
                                        },
                                    )
                                } else {
                                    ContentState(
                                        title = "AI 语义搜索",
                                        message = "用一句话描述想听的歌，比如「周杰伦的快歌」或「适合深夜的爵士」。输入后按回车或点击搜索，空闲时已为你的歌单、本地音乐、云盘与每日推荐建好语义索引，也会结合在线结果。",
                                    )
                                }
                            }
                            else -> {
                                val result = aiResult!!
                                val queueIds = result.hits.map { toMediaId(it.track.id) }
                                LazyScrollColumn(
                                    Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = CpSpacing.pageHorizontal,
                                        end = CpSpacing.pageHorizontal,
                                        top = CpSpacing.listRowGap,
                                        bottom = 32.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                                ) {
                                    item {
                                        AiSearchFollowUpBar(
                                            turns = state.aiTurns,
                                            isSearching = state.aiSearching,
                                            onSubmitFollowUp = { followUp -> model.followUpAi(followUp) },
                                            onResetFollowUp = { model.resetAiFollowUps() },
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                    if (result.hits.isEmpty()) {
                                        item {
                                            StateSurface(
                                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            ) {
                                                ContentState(
                                                    title = "没有找到语义匹配的歌曲",
                                                    message = "换个说法再试，或在上方继续追问调整条件。",
                                                )
                                            }
                                        }
                                    } else {
                                        item {
                                            val intentSummary = formatAiIntentSummary(result.intent, s.ai)
                                            Column {
                                                SectionHeader(
                                                    title = "AI 语义搜索",
                                                    supportingText = buildString {
                                                        append("${result.hits.size} 项")
                                                        if (result.usedEmbedding) append(" · 语义匹配")
                                                        if (result.usedLlm) append(" · 智能意图")
                                                        if (result.fromCache) append(" · 缓存")
                                                    },
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                                )
                                                if (intentSummary.isNotBlank()) {
                                                    CpText(
                                                        text = intentSummary,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        itemsIndexed(
                                            result.hits,
                                            key = { _, hit ->
                                                hit.track.originalMediaId?.takeIf { it.isNotBlank() } ?: hit.track.id
                                            },
                                        ) { index, hit ->
                                            val track = hit.track
                                            SongItem(
                                                track = track,
                                                index = index,
                                                total = result.hits.size,
                                                supportingText = formatAiHitSupportingText(hit, s.ai),
                                                supportingBadge = formatAiHitSemanticBadge(hit, s.ai),
                                                modifier = Modifier.animateItem(),
                                                onClick = {
                                                    CoverFlight.play(track.id, track.coverUrl)
                                                    val mediaId = toMediaId(track.id)
                                                    AppModel.playTrackClicked(mediaId) {
                                                        AppModel.playback.playQueue(queueIds, index)
                                                    }
                                                },
                                                onOptionsClick = { selectedTrack = track },
                                                actions = SongMenuActions(
                                                    onPlay = {
                                                        CoverFlight.play(track.id, track.coverUrl)
                                                        scope.launch {
                                                            AppModel.playback.playQueue(queueIds, index)
                                                        }
                                                    },
                                                    onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
                                                        {
                                                            navigator.push(
                                                                AppRoute.VideoPlayer(
                                                                    AppModel.toMvMediaId(mvId, provider, track.id),
                                                                    title = "${track.name} - MV",
                                                                ),
                                                            )
                                                        }
                                                    },
                                                    isFavorite = AppModel.isTrackLiked(track.id, likedIds),
                                                    onToggleFavorite = {
                                                        scope.launch {
                                                            val target = !AppModel.isTrackLiked(track.id, likedIds)
                                                            val mediaId = toMediaId(track.id)
                                                            if (mediaId.startsWith("local://")) {
                                                                AppModel.toggleFavoriteOf(mediaId)
                                                            } else {
                                                                AppModel.playback.toggleFavoriteFor(mediaId)
                                                            }
                                                            cp.player.app.ui.util.UiEvents.notify(
                                                                if (target) "已收藏" else "已取消收藏",
                                                            )
                                                        }
                                                    },
                                                    onAddToQueue = {
                                                        scope.launch {
                                                            AppModel.playback.addToQueue(toMediaId(track.id))
                                                        }
                                                        cp.player.app.ui.util.UiEvents.notify("已加入播放队列")
                                                    },
                                                    onPlayNext = {
                                                        scope.launch {
                                                            AppModel.playback.addNextToQueue(toMediaId(track.id))
                                                        }
                                                        cp.player.app.ui.util.UiEvents.notify("将在下一首播放")
                                                    },
                                                    isDownloaded = AppModel.isDownloaded(track.id),
                                                    onDownload = { AppModel.downloadTrack(track) },
                                                    onAddToPlaylist = { addToPlaylistTrack = track },
                                                    onShare = { shareText(songShareText(track)) },
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // 骨架按**当前搜索类型**摆：搜歌曲是行骨架、搜专辑 / 歌单是封面栅格、
                    // 搜歌手是圆头像行。三类结果长得完全不同，用同一套骨架等于给用户
                    // 一个假的预期 —— 结果一回来整片都变样。
                    state.loading -> LazyScrollColumn(
                        Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = CpSpacing.pageHorizontal,
                            end = CpSpacing.pageHorizontal,
                            top = CpSpacing.listRowGap,
                            bottom = CpSpacing.formBottomInset,
                        ),
                        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                    ) {
                        item { CpSkeletonCaption("正在从当前音源查找内容") }
                        item {
                            CpSectionHeaderSkeleton(
                                titleWidth = 96.dp,
                                subtitleWidth = 44.dp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                            )
                        }
                        item {
                            when (state.searchType) {
                                // 歌曲 / 专辑 / 歌手同属 `LegacyListItem` 分段行（52dp 封面/头像）；
                                // 歌单保持独立大卡片（60dp 封面）。
                                SearchType.SONG -> CpSongRowSkeleton(rows = 8)
                                SearchType.ALBUM -> CpCardRowSkeleton(
                                    rows = 6,
                                    thumbSize = 52.dp,
                                    segmented = true,
                                )
                                SearchType.ARTIST -> CpCardRowSkeleton(
                                    rows = 6,
                                    thumbSize = 52.dp,
                                    circular = true,
                                    segmented = true,
                                )
                                else -> CpCardRowSkeleton(rows = 6, thumbSize = 60.dp)
                            }
                        }
                    }
                    state.error != null -> StateSurface(
                        Modifier.widthIn(max = CpSpacing.pageMaxWidth).padding(20.dp),
                    ) {
                        ContentState(
                            title = "没有完成搜索",
                            message = state.error,
                            error = true,
                            actionLabel = "重试",
                            onAction = { model.search() },
                        )
                    }
                    state.result == null -> {
                        // 可滚动容器展示最近搜索与热门搜索推荐
                        // 不走 cpScrollViewport 的 28dp 顶部圆角：搜索框已在列表上方占位，
                        // 圆角裁剪会切出「内容装进卡片」的边界，与首页同款莫名覆盖。
                        LazyScrollColumn(
                            Modifier
                                .widthIn(max = CpSpacing.pageMaxWidth)
                                .fillMaxSize(),
                            state = historySmartScroll.listState,
                            contentPadding = PaddingValues(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = CpSpacing.listRowGap,
                                bottom = CpSpacing.formBottomInset,
                            ),
                            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                        ) {
                            if (state.query.isBlank() && state.searchHistory.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        title = "最近搜索",
                                        action = {
                                            TextButton(onClick = {
                                                confirm.request(
                                                    title = "清空搜索历史",
                                                    message = "确定清空全部 ${state.searchHistory.size} 条搜索记录吗？",
                                                    confirmLabel = "清空",
                                                    onConfirm = model::clearHistory,
                                                )
                                            }) { CpText("清空") }
                                        },
                                    )
                                }
                                item {
                                    SearchHistoryFlow(
                                        history = state.searchHistory,
                                        expanded = historyExpanded,
                                        onSearch = { model.search(it) },
                                        onExpand = { historyExpanded = true },
                                        onCollapse = { historyExpanded = false },
                                    )
                                }
                            }
                            if (state.query.isBlank()) {
                                if (state.searchHistory.isNotEmpty()) {
                                    item { Spacer(Modifier.height(CpSpacing.section)) }
                                }
                                item { SectionHeader(title = "按风格浏览") }
                                item {
                                    HomeGenreExploreCards(
                                        onSelectGenre = { query -> model.search(query) },
                                        compact = !LocalIsExpanded.current,
                                    )
                                }
                                item { Spacer(Modifier.height(CpSpacing.section)) }
                                item { SectionHeader(title = "热门搜索") }
                                items(state.hotSearches.size) { index ->
                                    val hot = state.hotSearches[index]
                                    Row(
                                        Modifier.fillMaxWidth().clickable { model.search(hot.keyword) }.padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CpText(
                                            "${index + 1}",
                                            modifier = Modifier.width(28.dp),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (index < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Column(Modifier.weight(1f)) {
                                            CpText(hot.keyword, maxLines = 1)
                                            if (hot.description.isNotBlank()) {
                                                // 热词说明是「这个词指什么」的唯一解释（常带
                                                // 歌手 / 专辑 / 事件），单行会把关键部分裁掉。
                                                CpText(
                                                    hot.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 2,
                                                )
                                            }
                                        }
                                        Icon(Icons.AutoMirrored.Filled.TrendingUp, null, tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                                    }
                                }
                                item {
                                    ContentState(
                                        title = "发现下一首喜欢的音乐",
                                        message = "输入关键词后按搜索键",
                                        modifier = Modifier.padding(top = 20.dp),
                                    )
                                }
                            }
                        }
                    }
                    state.result == null -> Unit
                    else -> {
                        val result = state.result!!
                        val count = when (state.searchType) {
                            SearchType.SONG -> result.songs.size
                            SearchType.ALBUM -> result.albums.size
                            SearchType.PLAYLIST -> result.playlists.size
                            else -> result.artists.size
                        }
                        if (count == 0) {
                            ContentState(
                                title = "没有找到结果",
                                message = "试试更短的关键词或切换搜索类型",
                                modifier = Modifier.padding(top = 32.dp),
                            )
                        } else {
                            LazyScrollColumn(
                                // ⚠️ `widthIn` 必须写在 `fillMaxSize` **之前**。宽屏上不收口的话，
                                // 结果列表会比上面的搜索框 / 类型切换行宽出一圈（两侧常留白不同）。
                                // 不走 cpScrollViewport 的 28dp 顶部圆角（同历史列表，见上方注释）。
                                Modifier
                                    .widthIn(max = CpSpacing.pageMaxWidth)
                                    .fillMaxSize(),
                                state = resultSmartScroll.listState,
                                // 与上方的搜索框、类型切换行取同一个页面内边距。原先这里是 12dp ——
                                // 结果列表比搜索框左右各缩进 8dp，同一屏里两套边距。
                                contentPadding = PaddingValues(
                                    start = CpSpacing.pageHorizontal,
                                    end = CpSpacing.pageHorizontal,
                                    bottom = 32.dp,
                                ),
                                // 歌单卡片比歌曲裸行多一层边界，行距用 4dp；
                                // 歌曲 / 专辑 / 歌手结果保持全应用统一的 2dp。
                                verticalArrangement = Arrangement.spacedBy(
                                    if (state.searchType == SearchType.PLAYLIST) {
                                        CpSpacing.playlistRowGap
                                    } else {
                                        CpSpacing.listRowGap
                                    },
                                ),
                            ) {
                                item {
                                    SectionHeader(
                                        title = if (activeProvider == null) "本地曲库搜索结果" else "搜索结果",
                                        supportingText = "$count 项",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                    )
                                }
                                when (state.searchType) {
                                    SearchType.SONG -> itemsIndexed(result.songs, key = { _, track -> track.id }) { index, track ->
                                        SongItem(
                                            track = track, index = index, total = result.songs.size,
                                            // 重新搜索时结果整体换一批：没有 animateItem 的话
                                            // 每一行都是原地闪现，看起来像「刷新了一下」而不是「换了一批」。
                                            modifier = Modifier
                                                .animateItem()
                                                .smartScrollHighlight(resultSmartScroll.highlightedItemKey == track.id),
                                            onClick = {
                                                resultSmartScroll.markOpenedPlayer(track.id)
                                                CoverFlight.play(track.id, track.coverUrl)
                                                val mediaId = toMediaId(track.id)
                                                AppModel.playTrackClicked(mediaId) {
                                                    AppModel.playback.playQueue(result.songs.map { toMediaId(it.id) }, index)
                                                }
                                            },
                                            onOptionsClick = { selectedTrack = track },
                                            // 桌面端右键菜单：动作集合与 SongOptionsSheet 对齐
                                            actions = SongMenuActions(
                                                onPlay = {
                                                    CoverFlight.play(track.id, track.coverUrl)
                                                    scope.launch { AppModel.playback.playQueue(result.songs.map { toMediaId(it.id) }, index) }
                                                },
                                                onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
                                                    { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, provider, track.id), title = "${track.name} - MV")) }
                                                },
                                                isFavorite = AppModel.isTrackLiked(track.id, likedIds),
                                                onToggleFavorite = {
                                                    scope.launch {
                                                        val target = !AppModel.isTrackLiked(track.id, likedIds)
                                                        val mediaId = toMediaId(track.id)
                                                        if (mediaId.startsWith("local://")) {
                                                            AppModel.toggleFavoriteOf(mediaId)
                                                        } else {
                                                            AppModel.playback.toggleFavoriteFor(mediaId)
                                                        }
                                                        cp.player.app.ui.util.UiEvents.notify(if (target) "已收藏" else "已取消收藏")
                                                    }
                                                },
                                                onAddToQueue = {
                                                    scope.launch { AppModel.playback.addToQueue(toMediaId(track.id)) }
                                                    cp.player.app.ui.util.UiEvents.notify("已加入播放队列")
                                                },
                                                onPlayNext = {
                                                    scope.launch { AppModel.playback.addNextToQueue(toMediaId(track.id)) }
                                                    cp.player.app.ui.util.UiEvents.notify("将在下一首播放")
                                                },
                                                isDownloaded = AppModel.isDownloaded(track.id),
                                                onDownload = { AppModel.downloadTrack(track) },
                                                onAddToPlaylist = { addToPlaylistTrack = track },
                                                onShare = { shareText(songShareText(track)) },
                                            ),
                                        )
                                    }
                                    SearchType.ALBUM -> itemsIndexed(result.albums, key = { _, album -> "album-${album.resourceId}" }) { index, album ->
                                        val albumKey = "album-${album.resourceId}"
                                        AlbumItem(
                                            album = album,
                                            index = index,
                                            total = result.albums.size,
                                            modifier = Modifier
                                                .animateItem()
                                                .smartScrollHighlight(resultSmartScroll.highlightedItemKey == albumKey),
                                            // 进得去真正的专辑详情页 —— 这一条以前是**打不开任何东西**的。
                                            onClick = {
                                                resultSmartScroll.markNavigateForward(albumKey)
                                                navigator.push(AppRoute.AlbumDetail(album.id, album))
                                            },
                                            onOptionsClick = { albumOptionsTarget = album },
                                            actions = buildAlbumMenuActions(album),
                                        )
                                    }
                                    SearchType.PLAYLIST -> itemsIndexed(result.playlists, key = { _, playlist -> "playlist-${playlist.resourceId}" }) { _, playlist ->
                                        val menuActions = if (playlist.isRemote) {
                                            PlaylistMenuActions(
                                                isOwner = false,
                                                onPlay = {
                                                    playlistActions.playPlaylist(playlist, s)
                                                    playlistOptionsTarget = null
                                                },
                                                onAddToQueue = {
                                                    playlistActions.queuePlaylist(playlist, s)
                                                    playlistOptionsTarget = null
                                                },
                                                onDownload = {
                                                    confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                                                        playlistActions.downloadPlaylist(playlist, s)
                                                    }
                                                    playlistOptionsTarget = null
                                                },
                                                onShare = {
                                                    shareText(playlistShareText(playlist.resourceId, playlist.name))
                                                },
                                            )
                                        } else {
                                            null
                                        }
                                        val playlistKey = "playlist-${playlist.resourceId}"
                                        PlaylistItem(
                                            playlist = playlist,
                                            isOwner = false,
                                            modifier = Modifier.smartScrollHighlight(resultSmartScroll.highlightedItemKey == playlistKey),
                                            onClick = {
                                                resultSmartScroll.markNavigateForward(playlistKey)
                                                navigator.push(AppRoute.PlaylistDetail(playlist))
                                            },
                                            // 点击弹歌单动作菜单（原先传的是空 lambda，
                                            // 按钮画得出来、点下去毫无反应）。
                                            // 搜索结果里的歌单都来自上游，isOwner 恒 false。
                                            onOptionsClick = { playlistOptionsTarget = playlist },
                                            // 桌面端「更多 / 右键」与曲库共用同一份动作集合。
                                            menuActions = menuActions,
                                        )
                                    }
                                    SearchType.ARTIST -> itemsIndexed(result.artists, key = { _, artist -> "artist-${artist.resourceId}" }) { index, artist ->
                                        val artistKey = "artist-${artist.resourceId}"
                                        ArtistItem(
                                            artist = artist,
                                            index = index,
                                            total = result.artists.size,
                                            subtitle = s.playlistSheet.artistFallback,
                                            modifier = Modifier
                                                .animateItem()
                                                .smartScrollHighlight(resultSmartScroll.highlightedItemKey == artistKey),
                                            onClick = {
                                                resultSmartScroll.markNavigateForward(artistKey)
                                                navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId))
                                            },
                                            onOptionsClick = { artistOptionsTarget = artist },
                                            actions = buildArtistMenuActions(artist),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                SmartScrollActionPill(
                    pill = if (state.result == null) historySmartScroll.activePill else resultSmartScroll.activePill,
                    onAction = {
                        if (state.result == null) historySmartScroll.triggerPill() else resultSmartScroll.triggerPill()
                    },
                    onDismiss = {
                        if (state.result == null) historySmartScroll.dismissPill() else resultSmartScroll.dismissPill()
                    },
                )
            }
        }
        }

        if (isRoutePage) {
            // 路由页形态：标题与返回交给唯一外壳（桌面窗口 chrome / 窄屏自绘顶栏，
            // 双栏右栏则由容器接管）。
            CpRouteScaffold(
                title = "搜索",
                onBack = if (navigator.depth > 1) ({ navigator.pop() }) else null,
            ) { routeBody(it) }
        } else if (
            LocalMobileTabChrome.current != null &&
            LocalShellTopBarHost.current == null &&
            !LocalWindowChromeActive.current
        ) {
            MobileTabScaffold(title = s.navigation.tabSearch) {
                routeBody(Modifier.fillMaxSize())
            }
        } else {
            // 平板 / 桌面内嵌 tab 形态：正文原样输出。
            routeBody(Modifier)
        }

        selectedTrack?.let { track ->
            val mediaId = toMediaId(track.id)
            cp.player.app.ui.component.SongOptionsSheet(
                songName = track.name,
                artistName = track.artist,
                coverUrl = track.coverUrl,
                trackInfo = track,
                isFavorite = AppModel.isTrackLiked(track.id, likedIds),
                isDownloaded = AppModel.isDownloaded(track.id),
                onDismiss = { selectedTrack = null },
                onPlay = {
                    CoverFlight.play(track.id, track.coverUrl)
                    scope.launch {
                        AppModel.playback.playQueue(listOf(mediaId), startIndex = 0)
                    }
                },
                onToggleFavorite = {
                    scope.launch {
                        val target = !AppModel.isTrackLiked(track.id, likedIds)
                        if (mediaId.startsWith("local://")) {
                            AppModel.toggleFavoriteOf(mediaId)
                        } else {
                            AppModel.playback.toggleFavoriteFor(mediaId)
                        }
                        cp.player.app.ui.util.UiEvents.notify(if (target) "已收藏" else "已取消收藏")
                    }
                },
                onAddToQueue = {
                    scope.launch { AppModel.playback.addToQueue(mediaId) }
                    cp.player.app.ui.util.UiEvents.notify("已加入播放队列")
                },
                onPlayNext = {
                    scope.launch { AppModel.playback.addNextToQueue(mediaId) }
                    cp.player.app.ui.util.UiEvents.notify("将在下一首播放")
                },
                onAddToPlaylist = { addToPlaylistTrack = track },
                onDownload = { AppModel.downloadTrack(track) },
                onShowInfo = { showInfoTarget = track },
                onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
                    { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, provider, track.id), title = "${track.name} - MV")) }
                },
            )
        }

        showInfoTarget?.let { track ->
            cp.player.app.ui.component.SongDetailInfoDialog(
                track = track,
                onDismiss = { showInfoTarget = null },
            )
        }

        addToPlaylistTrack?.let { track ->
            cp.player.app.ui.component.AddToPlaylistSheet(
                trackId = track.id,
                onDismiss = { addToPlaylistTrack = null },
            )
        }

        // 歌单「更多」：桌面端由 PlaylistItem 内部锚定菜单处理（与右键同一份 items），
        // 这里只负责非桌面（触屏 / 无窗口 chrome 的宽屏平板）的底部弹层。
        // PlaylistItem 的更多按钮位置不固定（列表很长时会滚到屏外），
        // 所以菜单/弹层挂在**页面级**状态上，而不是行内联一个 CpAnchoredMenu。
        playlistOptionsTarget?.let { playlist ->
            // 桌面端行的「更多」不会再走到这里；只有触屏形态会设置该目标。
            cp.player.app.ui.component.PlaylistOptionsSheet(
                playlistName = playlist.name,
                isOwner = false,
                onDismiss = { playlistOptionsTarget = null },
                onPlay = {
                    playlistActions.playPlaylist(playlist, s)
                    playlistOptionsTarget = null
                },
                onAddToQueue = {
                    playlistActions.queuePlaylist(playlist, s)
                    playlistOptionsTarget = null
                },
                onDownload = {
                    confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                        playlistActions.downloadPlaylist(playlist, s)
                    }
                    playlistOptionsTarget = null
                },
                onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
                coverUrl = playlist.coverUrl,
            )
        }

        albumOptionsTarget?.let { album ->
            AlbumOptionsSheet(
                album = album,
                onDismiss = { albumOptionsTarget = null },
                actions = buildAlbumMenuActions(album),
            )
        }

        artistOptionsTarget?.let { artist ->
            ArtistOptionsSheet(
                artist = artist,
                subtitle = s.playlistSheet.artistFallback,
                onDismiss = { artistOptionsTarget = null },
                actions = buildArtistMenuActions(artist),
            )
        }

        cp.player.app.ui.component.CpConfirmHost(confirm)
    }
}

/**
 * 最近搜索的流式卡片布局。
 *
 * 默认只铺 [HistoryPreviewCount] 条，剩余记录收进 `+N` 卡片；展开后显示全部并给出
 * 「收起」。独立成 internal composable 是为了让离屏版式探针能直接渲染真实布局，
 * 而不是在测试里复制一份宽度规则。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchHistoryFlow(
    history: List<String>,
    expanded: Boolean,
    onSearch: (String) -> Unit,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = if (expanded) history else history.take(HistoryPreviewCount)
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shown.forEach { keyword ->
            SearchHistoryCard(keyword = keyword, onClick = { onSearch(keyword) })
        }
        if (!expanded && history.size > HistoryPreviewCount) {
            SearchHistoryMoreCard(
                label = "+${history.size - HistoryPreviewCount}",
                onClick = onExpand,
            )
        }
        if (expanded && history.size > HistoryPreviewCount) {
            SearchHistoryMoreCard(label = "收起", onClick = onCollapse)
        }
    }
}

/**
 * 一条最近搜索。短词用胶囊、长词用更大的圆角卡 —— 形状本身携带「这条有多长」，
 * 比一排等宽行更容易扫读。宽度上限 208dp，长关键词只截断显示，不撑破 FlowRow。
 */
@Composable
private fun SearchHistoryCard(
    keyword: String,
    onClick: () -> Unit,
) {
    val shape = if (keyword.length <= 4) CpShapes.full else MaterialTheme.shapes.large
    Row(
        modifier = Modifier
            .width(historyCardWidth(keyword))
            .height(HistoryCardHeight)
            .clip(shape)
            .background(cpCardSurface())
            .cpBounceClickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        CpText(
            keyword,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

/** `+N` / 收起卡片：用次级容器色把「这不是一条历史记录」和真实关键词区分开。 */
@Composable
private fun SearchHistoryMoreCard(
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(HistoryCardHeight)
            .clip(CpShapes.full)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .cpBounceClickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpText(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}
