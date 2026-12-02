package cp.player.app.repository

import cp.player.core.BackendResult
import cp.player.core.music.MusicResult
import cp.player.core.provider.HostTrafficPolicy
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 通用「读缓存」：fresh 窗口内直接命中；过期但仍在 stale 窗口内时先回旧数据、
 * 后台换新；未命中或太老则同步拉取。
 *
 * 同一 key 的并发拉取合并为一次网络请求。失效会清除对应缓存与在途请求，并推进
 * generation；在失效前开始的响应不能回写，避免旧结果把刚清掉的缓存重新弄脏。
 */
internal class SwrCache<T : Any>(
    private val freshTtlMs: Long,
    private val staleTtlMs: Long,
    private val maxEntries: Int = 64,
    private val nowMs: () -> Long = { currentTimeMillis() },
) {

    data class CachePeek<T>(
        val value: T,
        val isFresh: Boolean,
    )

    private class Entry<T>(val value: T, val fetchedAt: Long)

    private val lock = Any()
    // Reinsert on reads/writes to keep the eldest entry as the least recently used.
    private val entries = LinkedHashMap<String, Entry<T>>()
    private val inflight = HashMap<String, CompletableDeferred<MusicResult<T>>>()
    private var generation = 0

    init {
        require(freshTtlMs >= 0) { "freshTtlMs must be non-negative" }
        require(staleTtlMs >= freshTtlMs) { "staleTtlMs must be >= freshTtlMs" }
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    /**
     * 同步窥视缓存，不触发网络与协程调度；供 UI / Presenter 在首帧渲染前零延迟秒开。
     */
    fun peek(key: String, allowStale: Boolean = true): CachePeek<T>? {
        val now = nowMs()
        return cp.player.core.util.platformSynchronized(lock) {
            val entry = entries[key] ?: return@platformSynchronized null
            val age = now - entry.fetchedAt
            val fresh = age < freshTtlMs
            if (!fresh && (!allowStale || age >= staleTtlMs)) {
                return@platformSynchronized null
            }
            entries.remove(key)
            entries[key] = entry
            CachePeek(entry.value, isFresh = fresh)
        }
    }

    /**
     * 读 [key]：fresh 命中直接返回；stale 命中先返回旧值并用 [scope] 后台换新；
     * 否则同步 [fetch]（同 key 并发合并为一次）。
     */
    suspend fun get(
        key: String,
        scope: CoroutineScope,
        shouldCache: (T) -> Boolean = { true },
        onRefresh: ((MusicResult<T>) -> Unit)? = null,
        fetch: suspend () -> MusicResult<T>,
    ): MusicResult<T> {
        val snapshot = cp.player.core.util.platformSynchronized(lock) {
            val entry = entries.remove(key)
            if (entry != null) entries[key] = entry
            entry to generation
        }
        val cached = snapshot.first
        if (cached != null) {
            val age = nowMs() - cached.fetchedAt
            if (age < freshTtlMs) return BackendResult.Success(cached.value)
            if (age < staleTtlMs) {
                // 托盘后台 / 省流 / 离线时直接沿用 stale 缓存，不发后台静默换新请求。
                if (HostTrafficPolicy.isBackgroundRefreshAllowed()) {
                    // 旧数据先上屏；若失效恰好发生在 launch 前，expectedGeneration 会阻止旧刷新启动。
                    scope.launch {
                        val result = try {
                            fetchAndStore(key, fetch, shouldCache, expectedGeneration = snapshot.second)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            null
                        }
                        if (result != null) {
                            val stillValid = cp.player.core.util.platformSynchronized(lock) { generation == snapshot.second }
                            if (stillValid) {
                                runCatching { onRefresh?.invoke(result) }
                            }
                        }
                    }
                }
                return BackendResult.Success(cached.value)
            }
        }
        return fetchAndStore(key, fetch, shouldCache)
    }

    /** 失效 [key]（null 表示全部）。 */
    suspend fun invalidate(key: String? = null) {
        invalidateMatching { key == null || it == key }
    }

    /** 失效所有满足 [predicate] 的 key，例如某个歌单的所有分页和排序。 */
    suspend fun invalidateMatching(predicate: (String) -> Boolean) {
        cp.player.core.util.platformSynchronized(lock) {
            generation++
            entries.keys.filter(predicate).forEach(entries::remove)
            inflight.keys.filter(predicate).forEach(inflight::remove)
        }
    }

    /** 清理已超过 stale 窗口的条目，并在超过 [maxKeep] 时按 LRU 裁剪，压缩常驻存活集。 */
    suspend fun trimTo(maxKeep: Int) {
        val now = nowMs()
        cp.player.core.util.platformSynchronized(lock) {
            val iter = entries.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next().value
                if (now - entry.fetchedAt >= staleTtlMs) {
                    iter.remove()
                }
            }
            val limit = maxKeep.coerceAtLeast(0)
            while (entries.size > limit) {
                entries.remove(entries.keys.first())
            }
        }
    }

    private suspend fun fetchAndStore(
        key: String,
        fetch: suspend () -> MusicResult<T>,
        shouldCache: (T) -> Boolean,
        expectedGeneration: Int? = null,
    ): MusicResult<T> {
        class Plan(val deferred: CompletableDeferred<MusicResult<T>>, val isLeader: Boolean, val gen: Int)

        val plan = cp.player.core.util.platformSynchronized(lock) {
            if (expectedGeneration != null && generation != expectedGeneration) return@platformSynchronized null
            val running = inflight[key]
            if (running != null) {
                Plan(running, isLeader = false, gen = generation)
            } else {
                val created = CompletableDeferred<MusicResult<T>>()
                inflight[key] = created
                Plan(created, isLeader = true, gen = generation)
            }
        } ?: return BackendResult.Error("缓存已失效")

        // 跟随者：直接等先行者的同一个请求。
        if (!plan.isLeader) return plan.deferred.await()

        val result = try {
            fetch()
        } catch (cancelled: CancellationException) {
            val error = BackendResult.Error(cancelled.message ?: "请求已取消", cause = cancelled)
            plan.deferred.complete(error)
            cp.player.core.util.platformSynchronized(lock) { if (inflight[key] === plan.deferred) inflight.remove(key) }
            throw cancelled
        } catch (t: Throwable) {
            BackendResult.Error(t.message ?: "请求失败", cause = t)
        }

        // 只有发起时的代际未变才入库；失败响应不会覆盖旧的有效值。
        if (result is BackendResult.Success && shouldCache(result.data)) {
            cp.player.core.util.platformSynchronized(lock) {
                if (generation == plan.gen) {
                    entries.remove(key)
                    entries[key] = Entry(result.data, nowMs())
                    while (entries.size > maxEntries) entries.remove(entries.keys.first())
                }
            }
        }
        plan.deferred.complete(result)
        cp.player.core.util.platformSynchronized(lock) { if (inflight[key] === plan.deferred) inflight.remove(key) }
        return result
    }
}
