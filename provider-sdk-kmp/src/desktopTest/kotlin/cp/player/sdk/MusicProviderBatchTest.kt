package cp.player.sdk

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals

class MusicProviderBatchTest {
    @Test
    fun parallelGetManyWaitsForSlowResultsAndPreservesInputOrder() = runBlocking {
        val releaseFirst = CompletableDeferred<Unit>()
        var running = 0
        var peak = 0
        val provider = object : MusicProvider {
            override suspend fun get(request: IdRequest): Track {
                peak = maxOf(peak, ++running)
                when (request.id) {
                    "slow" -> releaseFirst.await()
                    "last" -> releaseFirst.complete(Unit)
                    else -> yield()
                }
                running--
                return Track(request.id, request.id, durationMs = 1000L)
            }
        }
        val ids = listOf("slow", "fast", "fast", "last")
        val batch = withTimeout(5_000) { provider.parallelGetMany(BatchRequest(ids), concurrency = 2) }
        assertEquals(2, peak)
        assertEquals(ids, batch.items.map { it.track?.id })
    }
}
