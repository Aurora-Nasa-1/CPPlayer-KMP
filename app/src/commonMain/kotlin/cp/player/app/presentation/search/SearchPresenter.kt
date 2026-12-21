package cp.player.app.presentation.search

import cp.player.app.ai.AiSearchAgent
import cp.player.app.ai.AiSearchAgentProgress
import cp.player.app.ai.AiSearchEngine
import cp.player.app.ai.AiSearchResult
import cp.player.app.ai.AiSearchTurn
import cp.player.app.ai.toSearchTurn
import cp.player.app.AppModel
import cp.player.app.presentation.UiPresenter
import cp.player.app.repository.HotSearch
import cp.player.app.repository.MusicRepository
import cp.player.app.repository.SearchType
import cp.player.core.BackendResult
import cp.player.core.local.LocalGridSort
import cp.player.core.local.LocalLibraryAggregator
import cp.player.core.media.MediaType
import cp.player.core.media.LocalMediaItem
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.SearchResult
import cp.player.core.music.TrackSummary
import cp.player.core.provider.BackendProvider
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.coroutines.coroutineContext

private const val SEARCH_HISTORY_KEY = "search_history"
private const val MAX_SEARCH_HISTORY = 30

data class SearchUiState(
    val query: String = "",
    val searchType: Int = SearchType.SONG,
    val result: SearchResult? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val hotSearches: List<HotSearch> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val aiMode: Boolean = false,
    val aiDeepMode: Boolean = false,
    val aiProgress: AiSearchAgentProgress? = null,
    val aiResult: AiSearchResult? = null,
    val aiSearching: Boolean = false,
    val aiError: String? = null,
    val aiTurns: List<AiSearchTurn> = emptyList(),
)

/**
 * 框架无关的搜索业务状态呈现器。
 *
 * 任何 UI（无论是 Compose、Voyager ScreenModel、其他桌面前端还是 CLI）都可以直接实例化使用，
 * 状态全部通过强类型 [SearchUiState] 暴露，不需要手写解析任何 JSON。
 */
class SearchPresenter(
    private val initialQuery: String = "",
    override val scope: CoroutineScope,
    private val settingsProvider: () -> SettingsStorage = { AppModel.settings },
    private val repositoryProvider: () -> MusicRepository = { AppModel.musicRepository },
    private val activeProviderProvider: () -> BackendProvider? = { AppModel.activeProvider() },
    private val localItemsProvider: () -> List<LocalMediaItem> = { AppModel.localMedia.items().value },
    private val suggestionsLoader: suspend (String) -> List<String>? = ::loadSearchSuggestions,
    private val hotSearchesLoader: suspend () -> List<HotSearch> = {
        repositoryProvider().getHotSearches()
    },
    private val aiSearcher: suspend (String, List<PlaylistSummary>, Boolean, List<AiSearchTurn>) -> AiSearchResult = { q, playlists, includeOnline, history ->
        AiSearchEngine.shared.search(q, playlists, includeOnline = includeOnline, history = history)
    },
) : UiPresenter<SearchUiState> {

    private val _state = MutableStateFlow(SearchUiState(query = initialQuery))
    override val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var suggestionJob: Job? = null
    private var hotSearchJob: Job? = null
    private var searchJob: Job? = null
    private var aiJob: Job? = null

    @Volatile
    private var searchGeneration = 0
    @Volatile
    private var hotSearchGeneration = 0
    @Volatile
    private var aiGeneration = 0
    private var lastAiAttemptQuery: String = ""
    private var lastAiAttemptHistory: List<AiSearchTurn> = emptyList()

    init {
        _state.value = _state.value.copy(searchHistory = readHistory())
        loadHotSearches()
        if (initialQuery.isNotBlank()) search(initialQuery)
    }

    /** 音源切换后作废旧音源搜索结果、联想与在途请求，并按新音源刷新热搜。 */
    fun onProviderChanged() {
        suggestionJob?.cancel()
        searchJob?.cancel()
        aiJob?.cancel()
        searchGeneration++
        aiGeneration++
        _state.value = _state.value.copy(
            result = null,
            loading = false,
            error = null,
            suggestions = emptyList(),
            aiResult = null,
            aiSearching = false,
            aiError = null,
            aiTurns = emptyList(),
        )
        lastAiAttemptQuery = ""
        lastAiAttemptHistory = emptyList()
        loadHotSearches()
    }

    private fun readHistory(): List<String> = settingsProvider()
        .getString(SEARCH_HISTORY_KEY)
        ?.split("\n")
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.distinct()
        ?.take(MAX_SEARCH_HISTORY)
        ?: emptyList()

    private fun saveHistory(history: List<String>) {
        settingsProvider().putString(SEARCH_HISTORY_KEY, history.joinToString("\n"))
    }

    fun loadHotSearches() {
        hotSearchJob?.cancel()
        val generation = ++hotSearchGeneration
        val expectedProviderId = activeProviderProvider()?.id
        hotSearchJob = scope.launch {
            val hot = try {
                hotSearchesLoader()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                emptyList()
            }
            coroutineContext.ensureActive()
            if (generation != hotSearchGeneration || activeProviderProvider()?.id != expectedProviderId) {
                return@launch
            }
            _state.value = _state.value.copy(
                hotSearches = hot.ifEmpty {
                    listOf(HotSearch("热门歌曲"), HotSearch("流行音乐"), HotSearch("古典乐"))
                },
            )
        }
    }

    fun setQuery(query: String) {
        val current = _state.value
        searchJob?.cancel()
        searchGeneration++
        suggestionJob?.cancel()
        if (current.aiMode) {
            val queryChanged = query.trim() != current.query.trim()
            if (query.isBlank() || queryChanged) {
                aiJob?.cancel()
                aiGeneration++
                _state.value = current.copy(
                    query = query,
                    error = null,
                    result = null,
                    loading = false,
                    suggestions = emptyList(),
                    aiResult = null,
                    aiSearching = false,
                    aiError = null,
                    aiTurns = emptyList(),
                )
                lastAiAttemptQuery = ""
                lastAiAttemptHistory = emptyList()
            } else {
                _state.value = current.copy(
                    query = query,
                    error = null,
                    result = null,
                    loading = false,
                    suggestions = emptyList(),
                )
            }
            return
        }
        _state.value = current.copy(query = query, error = null, result = null, loading = false)
        if (query.isBlank()) {
            _state.value = _state.value.copy(suggestions = emptyList())
            return
        }
        val expectedProviderId = activeProviderProvider()?.id
        suggestionJob = scope.launch {
            val requestedQuery = query.trim()
            val suggestions = if (expectedProviderId == null) {
                val localItems = localItemsProvider()
                    .filter { it.mediaType == MediaType.AUDIO }
                LocalLibraryAggregator.search(localItems, requestedQuery).map { it.title }.distinct().take(10)
            } else {
                suggestionsLoader(requestedQuery).orEmpty()
            }
            if (_state.value.query.trim() != requestedQuery ||
                activeProviderProvider()?.id != expectedProviderId
            ) return@launch
            _state.value = _state.value.copy(suggestions = suggestions)
        }
    }

    fun clear() {
        suggestionJob?.cancel()
        searchJob?.cancel()
        aiJob?.cancel()
        searchGeneration++
        aiGeneration++
        _state.value = _state.value.copy(
            query = "",
            result = null,
            error = null,
            suggestions = emptyList(),
            loading = false,
            aiResult = null,
            aiSearching = false,
            aiError = null,
            aiTurns = emptyList(),
        )
        lastAiAttemptQuery = ""
        lastAiAttemptHistory = emptyList()
    }

    fun clearHistory() {
        saveHistory(emptyList())
        _state.value = _state.value.copy(searchHistory = emptyList())
    }

    // ======================== AI 语义搜索 ========================

    /** 切换关键词 / AI 语义模式；关闭 AI 时取消在途请求并清空 AI 结果。 */
    fun setAiMode(enabled: Boolean) {
        if (enabled == _state.value.aiMode) return
        if (!enabled) {
            aiJob?.cancel()
            aiGeneration++
            _state.value = _state.value.copy(
                aiMode = false,
                aiResult = null,
                aiSearching = false,
                aiError = null,
                aiTurns = emptyList(),
            )
            lastAiAttemptQuery = ""
            lastAiAttemptHistory = emptyList()
        } else {
            suggestionJob?.cancel()
            val current = _state.value
            val hadSubmittedResult = current.result != null && current.query.isNotBlank()
            _state.value = current.copy(
                aiMode = true,
                aiError = null,
                suggestions = emptyList(),
            )
            if (hadSubmittedResult) {
                searchAi(current.query)
            }
        }
    }

    fun setAiDeepMode(enabled: Boolean) {
        val current = _state.value
        if (current.aiDeepMode == enabled) return
        _state.value = current.copy(aiDeepMode = enabled)
        if (current.aiMode && current.aiResult != null && current.query.isNotBlank()) {
            searchAi(current.query)
        }
    }

    fun clearAiSearch() {
        aiJob?.cancel()
        aiGeneration++
        lastAiAttemptQuery = ""
        lastAiAttemptHistory = emptyList()
        _state.value = _state.value.copy(
            aiResult = null,
            aiSearching = false,
            aiProgress = null,
            aiError = null,
            aiTurns = emptyList(),
        )
    }

    /**
     * 在线搜索页的 AI 语义搜索：复用 [AiSearchEngine] 的多来源混合检索 + 全局向量索引。
     *
     * 仅在用户显式提交（按回车 / 点击搜索按钮 / 对已出结果的查询切换至 AI 模式）时触发，
     * 避免输入过程中每打一个字就调用一次 AI。
     * 与关键词搜索一致的 job / generation / 音源切换保护：新查询取消旧请求，
     * 旧结果不得覆盖新查询；空查询直接清空。歌单优先读 SWR 缓存（无网络也能立即拿到），
     * 持久化全局索引本身已覆盖歌单 / 本地 / 云盘 / 日推，这里传入歌单仅用于实时候选补全。
     */
    fun searchAi(query: String = _state.value.query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            clearAiSearch()
            return
        }
        runAiSearch(keyword = keyword, history = emptyList(), preserveQueryText = false)
    }

    /** 基于当前多轮上下文继续追问，不覆盖顶部主搜索框中的原始需求。 */
    fun followUpAi(followUpQuery: String) {
        val followUp = followUpQuery.trim()
        if (followUp.isEmpty()) return
        val history = _state.value.aiTurns
        if (history.isEmpty()) {
            searchAi(followUp)
            return
        }
        runAiSearch(keyword = followUp, history = history, preserveQueryText = true)
    }

    /** 放弃后续追问，回到最初第一轮描述重新检索。 */
    fun resetAiFollowUps() {
        val first = _state.value.aiTurns.firstOrNull()?.query?.trim().orEmpty()
        if (first.isNotEmpty()) {
            searchAi(first)
        } else {
            clearAiSearch()
        }
    }

    /** 重试最近一次失败的初始搜索或追问。 */
    fun retryAiSearch() {
        val target = lastAiAttemptQuery.ifBlank { _state.value.query.trim() }
        if (target.isEmpty()) return
        val history = lastAiAttemptHistory
        runAiSearch(keyword = target, history = history, preserveQueryText = history.isNotEmpty())
    }

    private fun runAiSearch(
        keyword: String,
        history: List<AiSearchTurn>,
        preserveQueryText: Boolean,
    ) {
        aiJob?.cancel()
        val generation = ++aiGeneration
        lastAiAttemptQuery = keyword
        lastAiAttemptHistory = history
        val playlists = runCatching {
            repositoryProvider().peekCurrentUserPlaylists()?.value
        }.getOrNull().orEmpty()
        _state.value = _state.value.copy(
            aiMode = true,
            query = if (preserveQueryText) _state.value.query else keyword,
            aiResult = null,
            aiSearching = true,
            aiProgress = null,
            aiError = null,
            aiTurns = history,
            suggestions = emptyList(),
        )
        val useDeepAgent = _state.value.aiDeepMode
        val expectedProviderId = activeProviderProvider()?.id
        aiJob = scope.launch {
            val outcome = try {
                if (useDeepAgent) {
                    AiSearchAgent.shared.search(
                        query = keyword,
                        playlists = playlists,
                        includeOnline = true,
                        history = history,
                        onProgress = { progress ->
                            if (generation == aiGeneration && activeProviderProvider()?.id == expectedProviderId) {
                                _state.value = _state.value.copy(aiProgress = progress)
                            }
                        },
                    )
                } else {
                    aiSearcher(keyword, playlists, true, history)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            if (generation != aiGeneration || activeProviderProvider()?.id != expectedProviderId) {
                return@launch
            }
            if (outcome == null) {
                _state.value = _state.value.copy(
                    aiSearching = false,
                    aiProgress = null,
                    aiError = "AI 搜索失败，请检查 AI 设置或稍后重试",
                )
            } else {
                _state.value = _state.value.copy(
                    aiSearching = false,
                    aiProgress = null,
                    aiResult = outcome,
                    aiError = null,
                    aiTurns = history + outcome.toSearchTurn(keyword),
                )
            }
        }
    }

    fun selectSearchType(type: Int) {
        if (type == _state.value.searchType) return
        _state.value = _state.value.copy(searchType = type)
        if (_state.value.query.isNotBlank()) search(type = type)
    }

    fun search(keyword: String = _state.value.query, type: Int = _state.value.searchType) {
        val finalKeyword = keyword.trim()
        if (finalKeyword.isEmpty()) {
            searchJob?.cancel()
            searchGeneration++
            _state.value = _state.value.copy(result = null, error = null, loading = false)
            return
        }
        searchJob?.cancel()
        val generation = ++searchGeneration
        suggestionJob?.cancel()
        val history = listOf(finalKeyword) + _state.value.searchHistory.filterNot { it.equals(finalKeyword, true) }
        val trimmedHistory = history.take(MAX_SEARCH_HISTORY)
        saveHistory(trimmedHistory)
        _state.value = _state.value.copy(
            query = finalKeyword,
            searchType = type,
            searchHistory = trimmedHistory,
            suggestions = emptyList(),
            result = null,
        )
        val expectedProviderId = activeProviderProvider()?.id
        searchJob = scope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            if (expectedProviderId == null) {
                val localItems = localItemsProvider()
                    .filter { it.mediaType == MediaType.AUDIO }
                val matchedSongs = LocalLibraryAggregator.search(localItems, finalKeyword).map { item ->
                    TrackSummary(
                        id = "local://audio/${item.path}",
                        name = item.title,
                        artist = item.artist ?: "未知歌手",
                        album = item.album,
                        coverUrl = item.coverUri,
                        durationMs = item.durationMs,
                    )
                }
                val matchedAlbums = LocalLibraryAggregator.albums(localItems, LocalGridSort.NAME, finalKeyword)
                    .map { album ->
                        AlbumSummary(
                            id = album.name.hashCode().toLong(),
                            name = album.name,
                            artistName = album.artist,
                            coverUrl = album.coverUri,
                            trackCount = album.songCount,
                        )
                    }
                val matchedArtists = LocalLibraryAggregator.artists(localItems, LocalGridSort.NAME, finalKeyword)
                    .map { artist ->
                        ArtistSummary(
                            id = artist.name.hashCode().toLong(),
                            name = artist.name,
                            avatarUrl = artist.coverUri,
                        )
                    }
                if (generation != searchGeneration || activeProviderProvider()?.id != expectedProviderId) return@launch
                _state.value = _state.value.copy(
                    result = SearchResult(
                        songs = matchedSongs,
                        playlists = emptyList(),
                        artists = matchedArtists,
                        albums = matchedAlbums,
                    ),
                    loading = false,
                )
                return@launch
            }
            val response = try {
                repositoryProvider().search(finalKeyword, type, onRefresh = { refreshed ->
                    val updated = (refreshed as? BackendResult.Success)?.data
                    if (updated != null && generation == searchGeneration &&
                        activeProviderProvider()?.id == expectedProviderId &&
                        _state.value.query == finalKeyword && _state.value.searchType == type
                    ) {
                        _state.value = _state.value.copy(result = updated)
                    }
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                BackendResult.Error(error.message ?: "搜索失败")
            }
            if (generation != searchGeneration || activeProviderProvider()?.id != expectedProviderId) return@launch
            _state.value = when (response) {
                is BackendResult.Success -> _state.value.copy(result = response.data, loading = false)
                is BackendResult.Error -> _state.value.copy(error = response.message, loading = false)
                is BackendResult.Unsupported -> _state.value.copy(error = response.message, loading = false)
            }
        }
    }
}
