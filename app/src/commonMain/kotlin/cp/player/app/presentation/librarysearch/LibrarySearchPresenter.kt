package cp.player.app.presentation.librarysearch

import cp.player.app.AppModel
import cp.player.app.ai.AiSearchEngine
import cp.player.app.ai.AiSearchResult
import cp.player.app.ai.AiSearchTurn
import cp.player.app.ai.toSearchTurn
import cp.player.app.presentation.UiPresenter
import cp.player.core.BackendResult
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.StyleTag
import cp.player.core.music.TrackSummary
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LibraryTrackHit(
    val playlist: PlaylistSummary,
    val track: TrackSummary,
)

data class LibrarySearchUiState(
    val trackHits: List<LibraryTrackHit> = emptyList(),
    val loadingPlaylistTracks: Boolean = false,
    val styleTags: List<StyleTag> = emptyList(),
    val styleTagsLoading: Boolean = false,
    val styleTagsError: String? = null,
    val selectedTag: StyleTag? = null,
    val tagTracks: List<TrackSummary> = emptyList(),
    val tagTracksLoading: Boolean = false,
    val tagTracksLoadingMore: Boolean = false,
    val tagTracksHasMore: Boolean = false,
    val tagTracksError: String? = null,
    val aiResult: AiSearchResult? = null,
    val aiSearching: Boolean = false,
    val aiError: String? = null,
    val aiIncludeOnline: Boolean = true,
    val aiSubmittedQuery: String = "",
    val aiTurns: List<AiSearchTurn> = emptyList(),
)

/**
 * 歌单歌曲搜索的框架无关呈现契约。
 */
interface LibrarySearchContract : UiPresenter<LibrarySearchUiState> {
    fun search(query: String, playlists: List<PlaylistSummary>)

    /** 加载曲风标签目录（provider 级，仓库层有 SWR 缓存）。 */
    fun loadStyleTags(forceRefresh: Boolean = false)

    /** 选中 / 取消选中一个曲风标签；选中后分页拉取该标签下的曲目。 */
    fun selectTag(tag: StyleTag?)

    /** 加载当前标签的下一页曲目。 */
    fun loadMoreTagTracks()

    /** 执行 AI 语义搜索（歌单 / 缓存 / 本地 / 云盘 / 在线曲风）。 */
    fun searchAi(query: String, playlists: List<PlaylistSummary>, includeOnline: Boolean)

    /** 基于当前多轮上下文继续追问。 */
    fun followUpAi(query: String, playlists: List<PlaylistSummary>, includeOnline: Boolean)

    /** 重置追问，回到最初第一轮描述重新检索。 */
    fun resetAiFollowUps(playlists: List<PlaylistSummary>, includeOnline: Boolean)

    /** 重试最近一次失败的 AI 搜索或追问。 */
    fun retryAiSearch(playlists: List<PlaylistSummary>, includeOnline: Boolean)

    /** 切换是否包含在线曲库；若已有活跃搜索，自动按原多轮上下文重算。 */
    fun updateAiIncludeOnline(includeOnline: Boolean, playlists: List<PlaylistSummary>)

    fun setAiIncludeOnline(includeOnline: Boolean)

    /** 清空 AI 搜索结果与加载态。 */
    fun clearAiSearch()
}

/**
 * 歌单歌曲搜索状态机（框架无关）。
 *
 * 关键词搜索仅通过仓库分页读取，按歌单顺序合并命中项；查询变化取消上一轮加载。
 * 曲风标签走 provider 的风格目录与分页接口，AI 搜索委托 [AiSearchEngine] 并做多来源降级。
 */
class LibrarySearchPresenter(
    override val scope: CoroutineScope,
    private val aiSearcher: suspend (String, List<PlaylistSummary>, Boolean, List<AiSearchTurn>) -> AiSearchResult = { query, playlists, includeOnline, history ->
        AiSearchEngine.shared.search(query, playlists, includeOnline = includeOnline, history = history)
    },
) : LibrarySearchContract {
    companion object {
        private const val PAGE_SIZE = 300
        private const val MAX_TRACKS_PER_PLAYLIST = 2000
        private const val TAG_PAGE_SIZE = 30
    }

    private val _state = MutableStateFlow(LibrarySearchUiState())
    override val state: StateFlow<LibrarySearchUiState> = _state.asStateFlow()
    private var searchJob: Job? = null
    private var tagJob: Job? = null
    private var aiJob: Job? = null
    private var generation = 0
    private var tagGeneration = 0
    private var aiGeneration = 0
    private var tagNextCursor: String? = null
    private var lastAiQuery: String = ""
    private var lastAiHistory: List<AiSearchTurn> = emptyList()

    override fun search(query: String, playlists: List<PlaylistSummary>) {
        searchJob?.cancel()
        val gen = ++generation
        val keyword = query.trim()
        _state.update {
            it.copy(
                trackHits = emptyList(),
                loadingPlaylistTracks = keyword.isNotEmpty() && playlists.isNotEmpty(),
            )
        }
        if (keyword.isEmpty() || playlists.isEmpty()) return

        searchJob = scope.launch {
            val loaded = LinkedHashMap<String, LinkedHashMap<String, TrackSummary>>()
            val loadedMutex = Mutex()
            withContext(PlatformDispatchers.IO) {
                playlists.map { playlist ->
                    launch {
                        loadPlaylist(
                            playlist = playlist,
                            generation = gen,
                            onPage = { tracks ->
                                loadedMutex.withLock {
                                    if (gen != generation) return@withLock
                                    val tracksById = loaded.getOrPut(playlist.resourceId) { LinkedHashMap() }
                                    tracks.forEach { tracksById[it.id] = it }
                                    val hits = playlists.flatMap { orderedPlaylist ->
                                        loaded[orderedPlaylist.resourceId].orEmpty().values
                                            .filter { it.matches(keyword) }
                                            .map { LibraryTrackHit(orderedPlaylist, it) }
                                    }.take(MAX_TRACKS_PER_PLAYLIST)
                                    _state.update {
                                        it.copy(trackHits = hits, loadingPlaylistTracks = true)
                                    }
                                }
                            },
                        )
                    }
                }.forEach { it.join() }
            }
            if (gen == generation) {
                _state.update { it.copy(loadingPlaylistTracks = false) }
            }
        }
    }

    private suspend fun loadPlaylist(
        playlist: PlaylistSummary,
        generation: Int,
        onPage: suspend (List<TrackSummary>) -> Unit,
    ) {
        var offset = 0
        var loadedCount = 0
        while (generation == this.generation && loadedCount < MAX_TRACKS_PER_PLAYLIST) {
            val page = (AppModel.musicRepository.getPlaylistTracks(playlist.resourceId, PAGE_SIZE, offset)
                as? BackendResult.Success)?.data ?: break
            if (generation != this.generation) break
            loadedCount = (loadedCount + page.tracks.size).coerceAtMost(MAX_TRACKS_PER_PLAYLIST)
            onPage(page.tracks)
            val hasMore = page.hasMore || (!page.paginationSpecified && page.tracks.size >= PAGE_SIZE)
            if (!hasMore || page.tracks.isEmpty() || offset + page.tracks.size >= MAX_TRACKS_PER_PLAYLIST) break
            offset += page.tracks.size
        }
    }

    override fun loadStyleTags(forceRefresh: Boolean) {
        if (_state.value.styleTagsLoading) return
        if (!forceRefresh && _state.value.styleTags.isNotEmpty()) return
        _state.update { it.copy(styleTagsLoading = true, styleTagsError = null) }
        scope.launch {
            val result = withContext(PlatformDispatchers.IO) {
                runCatching { AppModel.musicRepository.getStyleTags(forceRefresh) }.getOrNull()
            }
            when (result) {
                is BackendResult.Success -> _state.update {
                    it.copy(styleTags = result.data, styleTagsLoading = false, styleTagsError = null)
                }
                is BackendResult.Error -> _state.update {
                    it.copy(styleTagsLoading = false, styleTagsError = result.message)
                }
                is BackendResult.Unsupported -> _state.update {
                    it.copy(styleTagsLoading = false, styleTagsError = result.message)
                }
                null -> _state.update { it.copy(styleTagsLoading = false, styleTagsError = "Style tags failed") }
            }
        }
    }

    override fun selectTag(tag: StyleTag?) {
        tagJob?.cancel()
        val gen = ++tagGeneration
        tagNextCursor = null
        _state.update {
            it.copy(
                selectedTag = tag,
                tagTracks = emptyList(),
                tagTracksLoading = tag != null,
                tagTracksLoadingMore = false,
                tagTracksHasMore = false,
                tagTracksError = null,
            )
        }
        if (tag == null) return
        tagJob = scope.launch {
            val result = withContext(PlatformDispatchers.IO) {
                runCatching { AppModel.musicRepository.getStyleTracks(tag.id, TAG_PAGE_SIZE, null) }.getOrNull()
            }
            if (gen != tagGeneration) return@launch
            when (result) {
                is BackendResult.Success -> {
                    tagNextCursor = result.data.nextCursor
                    _state.update {
                        it.copy(
                            tagTracks = result.data.tracks,
                            tagTracksLoading = false,
                            tagTracksHasMore = result.data.hasMore && result.data.nextCursor != null,
                            tagTracksError = null,
                        )
                    }
                }
                is BackendResult.Error -> _state.update {
                    it.copy(tagTracksLoading = false, tagTracksError = result.message)
                }
                is BackendResult.Unsupported -> _state.update {
                    it.copy(tagTracksLoading = false, tagTracksError = result.message)
                }
                null -> _state.update { it.copy(tagTracksLoading = false, tagTracksError = "Style tracks failed") }
            }
        }
    }

    override fun loadMoreTagTracks() {
        val state = _state.value
        val tag = state.selectedTag ?: return
        val cursor = tagNextCursor ?: return
        if (state.tagTracksLoading || state.tagTracksLoadingMore) return
        val gen = tagGeneration
        _state.update { it.copy(tagTracksLoadingMore = true, tagTracksError = null) }
        scope.launch {
            val result = withContext(PlatformDispatchers.IO) {
                runCatching { AppModel.musicRepository.getStyleTracks(tag.id, TAG_PAGE_SIZE, cursor) }.getOrNull()
            }
            if (gen != tagGeneration) return@launch
            when (result) {
                is BackendResult.Success -> {
                    tagNextCursor = result.data.nextCursor
                    _state.update { current ->
                        current.copy(
                            tagTracks = (current.tagTracks + result.data.tracks).distinctBy { it.id },
                            tagTracksLoadingMore = false,
                            tagTracksHasMore = result.data.hasMore && result.data.nextCursor != null,
                            tagTracksError = null,
                        )
                    }
                }
                is BackendResult.Error -> _state.update {
                    it.copy(tagTracksLoadingMore = false, tagTracksError = result.message)
                }
                is BackendResult.Unsupported -> _state.update {
                    it.copy(tagTracksLoadingMore = false, tagTracksError = result.message)
                }
                null -> _state.update { it.copy(tagTracksLoadingMore = false, tagTracksError = "Style tracks failed") }
            }
        }
    }

    override fun searchAi(query: String, playlists: List<PlaylistSummary>, includeOnline: Boolean) {
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            aiJob?.cancel()
            aiJob = null
            aiGeneration++
            lastAiQuery = ""
            lastAiHistory = emptyList()
            _state.update {
                it.copy(
                    aiResult = null,
                    aiSearching = false,
                    aiError = null,
                    aiIncludeOnline = includeOnline,
                    aiSubmittedQuery = "",
                    aiTurns = emptyList(),
                )
            }
            return
        }
        runAiSearch(
            queryText = keyword,
            playlists = playlists,
            includeOnline = includeOnline,
            history = emptyList(),
            submittedQuery = keyword,
        )
    }

    override fun followUpAi(query: String, playlists: List<PlaylistSummary>, includeOnline: Boolean) {
        val followUp = query.trim()
        if (followUp.isEmpty()) return
        val history = _state.value.aiTurns
        if (history.isEmpty()) {
            searchAi(followUp, playlists, includeOnline)
            return
        }
        val submitted = _state.value.aiSubmittedQuery.ifBlank { history.first().query }
        runAiSearch(
            queryText = followUp,
            playlists = playlists,
            includeOnline = includeOnline,
            history = history,
            submittedQuery = submitted,
        )
    }

    override fun resetAiFollowUps(playlists: List<PlaylistSummary>, includeOnline: Boolean) {
        val initial = _state.value.aiTurns.firstOrNull()?.query?.trim().orEmpty()
        if (initial.isNotEmpty()) {
            searchAi(initial, playlists, includeOnline)
        } else {
            clearAiSearch()
        }
    }

    override fun retryAiSearch(playlists: List<PlaylistSummary>, includeOnline: Boolean) {
        val target = lastAiQuery.ifBlank { _state.value.aiSubmittedQuery }
        if (target.isEmpty()) return
        val history = lastAiHistory
        val submitted = _state.value.aiSubmittedQuery.ifBlank { history.firstOrNull()?.query ?: target }
        runAiSearch(
            queryText = target,
            playlists = playlists,
            includeOnline = includeOnline,
            history = history,
            submittedQuery = submitted,
        )
    }

    override fun updateAiIncludeOnline(includeOnline: Boolean, playlists: List<PlaylistSummary>) {
        _state.update { it.copy(aiIncludeOnline = includeOnline) }
        val current = _state.value
        val turns = current.aiTurns
        if (turns.size > 1) {
            runAiSearch(
                queryText = turns.last().query,
                playlists = playlists,
                includeOnline = includeOnline,
                history = turns.dropLast(1),
                submittedQuery = current.aiSubmittedQuery.ifBlank { turns.first().query },
            )
        } else if (current.aiSubmittedQuery.isNotEmpty()) {
            searchAi(current.aiSubmittedQuery, playlists, includeOnline)
        }
    }

    private fun runAiSearch(
        queryText: String,
        playlists: List<PlaylistSummary>,
        includeOnline: Boolean,
        history: List<AiSearchTurn>,
        submittedQuery: String,
    ) {
        aiJob?.cancel()
        val gen = ++aiGeneration
        lastAiQuery = queryText
        lastAiHistory = history
        _state.update {
            it.copy(
                aiResult = null,
                aiSearching = true,
                aiError = null,
                aiIncludeOnline = includeOnline,
                aiSubmittedQuery = submittedQuery,
                aiTurns = history,
            )
        }
        aiJob = scope.launch {
            val result = withContext(PlatformDispatchers.IO) {
                try {
                    aiSearcher(queryText, playlists, includeOnline, history)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    null
                }
            }
            if (gen != aiGeneration) return@launch
            if (result == null) {
                _state.update { it.copy(aiSearching = false, aiError = "AI search failed") }
            } else {
                _state.update {
                    it.copy(
                        aiSearching = false,
                        aiResult = result,
                        aiError = null,
                        aiTurns = history + result.toSearchTurn(queryText),
                    )
                }
            }
        }
    }

    override fun setAiIncludeOnline(includeOnline: Boolean) {
        _state.update { it.copy(aiIncludeOnline = includeOnline) }
    }

    override fun clearAiSearch() {
        aiJob?.cancel()
        aiJob = null
        aiGeneration++
        lastAiQuery = ""
        lastAiHistory = emptyList()
        _state.update { current ->
            if (current.aiResult == null &&
                !current.aiSearching &&
                current.aiError == null &&
                current.aiSubmittedQuery.isEmpty() &&
                current.aiTurns.isEmpty()
            ) {
                current
            } else {
                current.copy(
                    aiResult = null,
                    aiSearching = false,
                    aiError = null,
                    aiSubmittedQuery = "",
                    aiTurns = emptyList(),
                )
            }
        }
    }

    private fun TrackSummary.matches(keyword: String): Boolean =
        name.contains(keyword, ignoreCase = true) ||
            artist.contains(keyword, ignoreCase = true) ||
            album?.contains(keyword, ignoreCase = true) == true
}
