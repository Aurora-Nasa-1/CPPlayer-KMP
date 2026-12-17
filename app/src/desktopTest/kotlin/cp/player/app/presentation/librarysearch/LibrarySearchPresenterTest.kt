package cp.player.app.presentation.librarysearch

import cp.player.app.ai.AiSearchHit
import cp.player.app.ai.AiSearchIntent
import cp.player.app.ai.AiSearchResult
import cp.player.app.ai.AiSearchSource
import cp.player.app.ai.AiSearchTurn
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LibrarySearchPresenterTest {

    @Test
    fun `followUpAi preserves turns and retries or updates online filter cleanly`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val calls = mutableListOf<Triple<String, Boolean, List<AiSearchTurn>>>()
        var shouldFailNext = false
        val presenter = LibrarySearchPresenter(
            scope = scope,
            aiSearcher = { query, _, includeOnline, history ->
                calls += Triple(query, includeOnline, history)
                if (shouldFailNext) {
                    shouldFailNext = false
                    error("simulated failure")
                }
                AiSearchResult(
                    query = query,
                    hits = listOf(
                        AiSearchHit(
                            track = TrackSummary("local://audio/$query", query, "Artist", null, null, 1000L),
                            source = AiSearchSource.LOCAL,
                        ),
                    ),
                    intent = AiSearchIntent(keywords = listOf(query), searchKeyword = query),
                )
            },
        )

        try {
            presenter.searchAi("适合深夜的歌", emptyList(), includeOnline = true)
            withTimeout(2_000) {
                while (presenter.state.value.aiResult == null) delay(1)
            }
            assertEquals("适合深夜的歌", presenter.state.value.aiSubmittedQuery)
            assertEquals(1, presenter.state.value.aiTurns.size)

            shouldFailNext = true
            presenter.followUpAi("只要纯音乐", emptyList(), includeOnline = true)
            withTimeout(2_000) {
                while (presenter.state.value.aiError == null) delay(1)
            }
            assertEquals(1, presenter.state.value.aiTurns.size)
            assertNull(presenter.state.value.aiResult)

            presenter.retryAiSearch(emptyList(), includeOnline = true)
            withTimeout(2_000) {
                while (presenter.state.value.aiResult == null) delay(1)
            }
            assertEquals(2, presenter.state.value.aiTurns.size)
            assertEquals("只要纯音乐", presenter.state.value.aiTurns[1].query)

            presenter.updateAiIncludeOnline(false, emptyList())
            withTimeout(2_000) {
                while (presenter.state.value.aiSearching || calls.size < 4) delay(1)
            }
            assertEquals(false, calls[3].second)
            assertEquals(1, calls[3].third.size)
            assertNotNull(presenter.state.value.aiResult)

            presenter.clearAiSearch()
            assertNull(presenter.state.value.aiResult)
            assertEquals("", presenter.state.value.aiSubmittedQuery)
            assertEquals(emptyList(), presenter.state.value.aiTurns)
        } finally {
            scope.cancel()
        }
    }
}
