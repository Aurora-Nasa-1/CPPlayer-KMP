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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.zIndex
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.repository.SearchType
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAnimatedSuggestionDropdown
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpNativeSearchBar
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpSearchFieldHeight
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabScaffold
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.model.HomeScreenModel
import cp.player.app.ui.model.SearchScreenModel
import cp.player.app.ui.model.SearchUiState
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.LocalHardwareKeyboardConnected
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.PageSearchFocusRegistry
import cp.player.core.BackendResult
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.withContext

/**
 * 搜索框与它上方那条边的距离。
 *
 * 12dp 而不是区块间距（[CpSpacing.section] 28dp）：搜索框、类型切换行、结果列表是**同一组
 * 控件**，内部的节奏要紧；区块间距留给「最近搜索」↔「热门搜索」那种真正的分组。
 */
private val SearchFieldTopPadding = 12.dp

class SearchScreen(
    private val initialQuery: String = "",
    private val embedded: Boolean = false,
) : RoutePage {
    @Composable
    override fun Content() {
        val model = pageModel { SearchScreenModel(initialQuery) }
        val state by model.state.collectAsState()
        val scope = rememberCoroutineScope()
        val activeProvider by AppModel.activeProviderFlow.collectAsState()
        val provider = activeProvider?.id ?: AppModel.activeProviderId()
        val navigator = LocalAppNavigator.current

        // 歌单搜索结果右侧「更多」借用 HomeScreenModel 现成的歌单动作，与侧栏、歌单详情页共用同一套取数实现。
        val playlistActions = pageModel { HomeScreenModel(loadDiscovery = false) }
        val s = cpStrings()
        val sheets = remember { SearchSheetState() }
        var favoriteAlbumIds by remember { mutableStateOf<Set<String>>(emptySet()) }
        val userProfile by AppModel.userProfileFlow.collectAsState()
        val albumFavoriteGeneration by AppModel.albumFavoriteGeneration.collectAsState()
        val playlistGeneration by AppModel.playlistGeneration.collectAsState()
        val sourceGeneration by AppModel.sourceGeneration.collectAsState()
        val accountGeneration by AppModel.accountGeneration.collectAsState()
        var userPlaylistIds by remember(sourceGeneration, accountGeneration, userProfile?.resourceId) {
            mutableStateOf<Set<String>>(emptySet())
        }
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
        LaunchedEffect(state.searchType, userProfile, playlistGeneration, sourceGeneration, accountGeneration) {
            if (userProfile == null) {
                userPlaylistIds = emptySet()
            } else if (state.searchType == SearchType.PLAYLIST) {
                val res = withContext(PlatformDispatchers.IO) {
                    runCatching { AppModel.musicRepository.getCurrentUserPlaylists() }.getOrNull()
                }
                if (res is BackendResult.Success) {
                    userPlaylistIds = res.data.map { it.resourceId }.toSet()
                }
            }
        }

        // 本页有两种角色：(a)「搜索」tab 根内容，由外层画顶栏；(b) 被首页 push 出来的路由页，需自绘标题与返回键。
        val isRoutePage = !embedded

        // 窄屏触控采用 M3E 原生可展开搜索栏，桌面与平板宽屏保持原地直输与轻浮层。
        val hasHardwareKeyboard = LocalHardwareKeyboardConnected.current
        val useNativeFullScreenSearch = (isAndroidPlatform() && !hasHardwareKeyboard) || (DesktopShell.isMobileMode && !LocalIsExpanded.current)
        var collapseSignal by remember { mutableIntStateOf(0) }

        // 桌面标题栏全局搜索框投递来的关键词：喂给 ScreenModel 后立刻置回 null。
        val pendingSearchQuery = DesktopShell.pendingSearchQuery
        LaunchedEffect(pendingSearchQuery) {
            if (!pendingSearchQuery.isNullOrBlank()) {
                collapseSignal++
                model.search(pendingSearchQuery)
                DesktopShell.pendingSearchQuery = null
            }
        }
        val submitSearch: (String) -> Unit = { target ->
            if (state.aiMode) model.searchAi(target) else model.search(target)
        }
        val likedIds by AppModel.playback.likedIds.collectAsState()
        val confirm = rememberConfirmState()
        val actions = SearchActions(
            scope = scope,
            provider = provider,
            isRemoteSource = activeProvider != null,
            hasUserProfile = userProfile != null,
            toMediaId = { id -> AppModel.toMediaId(id, provider) },
            likedIds = likedIds,
            favoriteAlbumIds = favoriteAlbumIds,
            onAlbumFavoriteChanged = { resourceId, favored ->
                favoriteAlbumIds = if (favored) favoriteAlbumIds + resourceId else favoriteAlbumIds - resourceId
            },
            userPlaylistIds = userPlaylistIds,
            navigator = navigator,
            strings = s,
            confirm = confirm,
            playlistActions = playlistActions,
            sheets = sheets,
        )

        // 最近搜索默认只铺 9 条；`+N` 卡片展开后显示全部（模型最多保留 30 条）。
        var historyExpanded by remember { mutableStateOf(false) }

        // 搜索框焦点：既是建议下拉的显示判据（失焦即收起），也是本页「点别处关闭下拉」的唯一手段。
        val searchFocusRequester = remember { FocusRequester() }
        val focusManager = LocalFocusManager.current
        var fieldFocused by remember { mutableStateOf(false) }
        var highlightedSuggestionIndex by remember(state.suggestions) { mutableIntStateOf(-1) }
        val searchSurfaceActive = LocalKeyboardSurfaceActive.current
        var searchLaidOut by remember { mutableStateOf(false) }
        val searchFocusEntry = remember(searchFocusRequester) {
            PageSearchFocusRegistry.Entry(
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
            PageSearchFocusRegistry.register(searchFocusEntry)
            onDispose { PageSearchFocusRegistry.unregister(searchFocusEntry) }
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

        // 桌面 / 宽屏平板 / 接入硬件键盘的手机与平板进页直接聚焦；纯触屏全屏模式或 POP 返回时不抢焦点。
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

        // 底栏 / Rail 搜索图标双击：把焦点拉回原地输入框（全屏层无外部 FocusRequester，不处理）。
        val searchDoubleTapNonce = DesktopShell.searchDoubleTapNonce
        var handledSearchDoubleTapNonce by remember { mutableStateOf(searchDoubleTapNonce) }
        LaunchedEffect(searchDoubleTapNonce) {
            if (searchDoubleTapNonce == handledSearchDoubleTapNonce) return@LaunchedEffect
            handledSearchDoubleTapNonce = searchDoubleTapNonce
            if (!useNativeFullScreenSearch) runCatching { searchFocusRequester.requestFocus() }
        }

        val compactGenre = !LocalIsExpanded.current
        // 正文整体收进一个 lambda，便于按上面两种角色决定是否套 CpRouteScaffold。
        val routeBody: @Composable (Modifier) -> Unit = { contentModifier ->
            Column(
                contentModifier.fillMaxSize().onGloballyPositioned { coords ->
                    searchLaidOut = coords.isAttached && coords.size.width > 0 && coords.size.height > 0
                },
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().let { if (useNativeFullScreenSearch) it else it.zIndex(1f) },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    SearchTopInput(
                        useNativeFullScreenSearch = useNativeFullScreenSearch,
                        isRoutePage = isRoutePage,
                        searchSurfaceActive = searchSurfaceActive,
                        suppressFocusOnReturn = resultSmartScroll.suppressAutoFocus || historySmartScroll.suppressAutoFocus,
                        collapseSignal = collapseSignal,
                        state = state,
                        model = model,
                        strings = s,
                        compactGenre = compactGenre,
                        historyExpanded = historyExpanded,
                        onHistoryExpandedChange = { historyExpanded = it },
                        onRequestClearHistory = { actions.requestClearHistory(state.searchHistory.size, model::clearHistory) },
                        searchFocusRequester = searchFocusRequester,
                        suggestionsVisible = suggestionsVisible,
                        highlightedSuggestionIndex = highlightedSuggestionIndex,
                        onHighlightedIndexChange = { highlightedSuggestionIndex = it },
                        onFocusChange = { focused ->
                            fieldFocused = focused
                            if (!focused) highlightedSuggestionIndex = -1
                        },
                        onClearFocus = { focusManager.clearFocus() },
                        onSubmitSearch = submitSearch,
                        onOpenSongRecognition = {
                            focusManager.clearFocus()
                            navigator.push(AppRoute.SongRecognition)
                        },
                    )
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
                    } else {
                        Spacer(Modifier.height(8.dp))
                        CpConnectedChoice(
                            selectedIndex = if (state.aiDeepMode) 1 else 0,
                            labels = listOf("快搜", "深度 Agent"),
                            onSelect = { idx -> model.setAiDeepMode(idx == 1) },
                            modifier = choiceModifier,
                        )
                    }
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    if (state.aiMode) {
                        SearchAiContent(
                            state = state,
                            model = model,
                            actions = actions,
                            onClearFocus = { focusManager.clearFocus() },
                        )
                    } else {
                        SearchKeywordContent(
                            state = state,
                            model = model,
                            isRemoteSource = activeProvider != null,
                            compactGenre = compactGenre,
                            historyExpanded = historyExpanded,
                            onHistoryExpandedChange = { historyExpanded = it },
                            historySmartScroll = historySmartScroll,
                            resultSmartScroll = resultSmartScroll,
                            actions = actions,
                        )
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
            // 路由页形态：标题与返回交给唯一外壳（桌面窗口 chrome / 窄屏自绘顶栏，双栏右栏则由容器接管）。
            CpRouteScaffold(
                title = "搜索",
                onBack = if (navigator.depth > 1) ({ navigator.pop() }) else null,
            ) { routeBody(it) }
        } else if (
            LocalMobileTabChrome.current != null &&
            LocalShellTopBarHost.current == null &&
            !LocalWindowChromeActive.current
        ) {
            MobileTabScaffold(title = s.navigation.tabSearch) { routeBody(Modifier.fillMaxSize()) }
        } else {
            // 平板 / 桌面内嵌 tab 形态：正文原样输出。
            routeBody(Modifier)
        }

        SearchModalSheets(sheets = sheets, confirm = confirm, actions = actions)
    }
}

/**
 * 顶部搜索输入栏：窄屏触控走 [CpNativeSearchBar] 全屏浮层，桌面与宽屏走 [CpSearchField] + [CpAnimatedSuggestionDropdown]。
 */
@Composable
private fun SearchTopInput(
    useNativeFullScreenSearch: Boolean,
    isRoutePage: Boolean,
    searchSurfaceActive: Boolean,
    suppressFocusOnReturn: Boolean,
    collapseSignal: Int,
    state: SearchUiState,
    model: SearchScreenModel,
    strings: CpStrings,
    compactGenre: Boolean,
    historyExpanded: Boolean,
    onHistoryExpandedChange: (Boolean) -> Unit,
    onRequestClearHistory: () -> Unit,
    searchFocusRequester: FocusRequester,
    suggestionsVisible: Boolean,
    highlightedSuggestionIndex: Int,
    onHighlightedIndexChange: (Int) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onClearFocus: () -> Unit,
    onSubmitSearch: (String) -> Unit,
    onOpenSongRecognition: () -> Unit,
) {
    if (useNativeFullScreenSearch) {
        Box(
            Modifier
                .widthIn(max = CpSpacing.pageMaxWidth)
                .fillMaxWidth()
                .padding(start = CpSpacing.pageHorizontal, end = CpSpacing.pageHorizontal, top = 6.dp),
        ) {
            CpNativeSearchBar(
                query = state.query,
                onQueryChange = model::setQuery,
                onSubmit = onSubmitSearch,
                placeholder = if (state.aiMode) strings.ai.aiSearchHint else null,
                collapseSignal = collapseSignal,
                active = if (isRoutePage) true else searchSurfaceActive,
                suppressFocusOnReturn = suppressFocusOnReturn,
                showSubmitButton = state.aiMode,
                submitContentDescription = strings.ai.aiSearchAction,
                extraTrailingAction = {
                    IconButton(
                        onClick = onOpenSongRecognition,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "听歌识曲",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { collapse ->
                val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                LazyScrollColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = CpSpacing.pageHorizontal, vertical = 12.dp),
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
                                            onSubmitSearch(suggestion)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(14.dp))
                                    CpText(suggestion, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        state.query.isBlank() -> searchDiscoveryItems(
                            history = state.searchHistory,
                            hotSearches = state.hotSearches,
                            historyExpanded = historyExpanded,
                            compactGenre = compactGenre,
                            onSelectKeyword = { keyword ->
                                collapse()
                                onSubmitSearch(keyword)
                            },
                            onHistoryExpandedChange = onHistoryExpandedChange,
                            onRequestClearHistory = onRequestClearHistory,
                            showEmptyHotHeader = false,
                            showDiscoveryHint = false,
                            hotRowHorizontalPadding = 8.dp,
                            hotRowVerticalPadding = 10.dp,
                            hotRowClipped = true,
                            hotDescriptionColor = secondaryTextColor,
                        )
                        else -> item {
                            if (state.aiMode) {
                                ContentState(
                                    title = strings.ai.aiSearchModeAi,
                                    message = strings.ai.aiSearchReadyNote(state.query.trim()),
                                    actionLabel = strings.ai.aiSearchAction,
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
    } else {
        // 搜索框与建议下拉共用一层容器；`widthIn` 必须写在 `fillMaxWidth` 之前，`zIndex(1f)` 保证下拉浮层盖住下方兄弟。
        Box(
            Modifier
                .zIndex(1f)
                .widthIn(max = CpSpacing.pageMaxWidth)
                .fillMaxWidth()
                .padding(start = CpSpacing.pageHorizontal, end = CpSpacing.pageHorizontal, top = SearchFieldTopPadding)
                .height(CpSearchFieldHeight),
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
                    onClearFocus()
                    onSubmitSearch(target)
                },
                onFocusChange = onFocusChange,
                placeholder = if (state.aiMode) strings.ai.aiSearchHint else null,
                focusRequester = searchFocusRequester,
                showSubmitButton = state.aiMode,
                submitContentDescription = strings.ai.aiSearchAction,
                extraTrailingAction = {
                    IconButton(
                        onClick = onOpenSongRecognition,
                        modifier = Modifier.size(36.dp),
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "听歌识曲",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                onNavigateSuggestion = { delta ->
                    if (!suggestionsVisible) return@CpSearchField false
                    val size = state.suggestions.size
                    val next = when {
                        highlightedSuggestionIndex == -1 && delta > 0 -> 0
                        highlightedSuggestionIndex == -1 && delta < 0 -> size - 1
                        else -> (highlightedSuggestionIndex + delta + size) % size
                    }
                    onHighlightedIndexChange(next)
                    true
                },
                onEscape = {
                    when {
                        suggestionsVisible -> {
                            onHighlightedIndexChange(-1)
                            onClearFocus()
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
                    // 先收焦点再搜索：下拉的显示判据就是「输入框有焦点」，不收的话它会一直浮在结果列表上面。
                    onClearFocus()
                    model.search(picked)
                },
                // 从搜索框下沿往下浮 4dp —— 贴合 M3E DockedSearchBarWithGap 的微距层次感。
                modifier = Modifier.fillMaxWidth().offset(y = CpSearchFieldHeight + 4.dp),
            )
        }
    }
}
