package cp.player.app.ui.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cp.player.app.presentation.librarysearch.LibrarySearchContract
import cp.player.app.presentation.librarysearch.LibrarySearchPresenter
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.StyleTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

// 兼容现有 UI 引用的类型别名
typealias LibraryTrackHit = cp.player.app.presentation.librarysearch.LibraryTrackHit
typealias LibrarySearchUiState = cp.player.app.presentation.librarysearch.LibrarySearchUiState

/** 歌单歌曲搜索的 Voyager 适配层（Thin Adapter）。 */
class LibrarySearchScreenModel : ViewModel(), LibrarySearchContract {

    private val presenter = LibrarySearchPresenter(scope = viewModelScope)

    override val state: StateFlow<LibrarySearchUiState> get() = presenter.state
    override val scope: CoroutineScope get() = presenter.scope

    override fun search(query: String, playlists: List<PlaylistSummary>) =
        presenter.search(query, playlists)

    override fun loadStyleTags(forceRefresh: Boolean) =
        presenter.loadStyleTags(forceRefresh)

    override fun selectTag(tag: StyleTag?) =
        presenter.selectTag(tag)

    override fun loadMoreTagTracks() =
        presenter.loadMoreTagTracks()

    override fun searchAi(query: String, playlists: List<PlaylistSummary>, includeOnline: Boolean) =
        presenter.searchAi(query, playlists, includeOnline)

    override fun followUpAi(query: String, playlists: List<PlaylistSummary>, includeOnline: Boolean) =
        presenter.followUpAi(query, playlists, includeOnline)

    override fun resetAiFollowUps(playlists: List<PlaylistSummary>, includeOnline: Boolean) =
        presenter.resetAiFollowUps(playlists, includeOnline)

    override fun retryAiSearch(playlists: List<PlaylistSummary>, includeOnline: Boolean) =
        presenter.retryAiSearch(playlists, includeOnline)

    override fun updateAiIncludeOnline(includeOnline: Boolean, playlists: List<PlaylistSummary>) =
        presenter.updateAiIncludeOnline(includeOnline, playlists)

    override fun setAiIncludeOnline(includeOnline: Boolean) =
        presenter.setAiIncludeOnline(includeOnline)

    override fun clearAiSearch() =
        presenter.clearAiSearch()
}
