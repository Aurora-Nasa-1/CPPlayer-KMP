package cp.player.app.ai

import cp.player.app.AppModel
import cp.player.core.BackendResult
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.media.MediaType
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import cp.player.core.util.stableHash64
import kotlin.concurrent.Volatile
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.sqrt

/**
 * 全局个人库向量索引：空闲时在后台把「本地音频 / 我的歌单 / 账号云盘 / 每日推荐」
 * 预向量化并持久化到磁盘。搜索时只嵌入 query，再用全库向量做最近邻召回，
 * 而不是每次临时只计算几十个候选。
 *
 * 设计要点：
 * - 增量：条目键为 `originalMediaId ?: id`；仅当文本 hash / 模型 / 端点命名空间 /
 *   向量维度变化时才重新向量化，切供应商或改元数据不会复用旧向量。
 * - 丝滑：单 worker + [Mutex] 串行，分批 32 条请求，批间让出并限速；失败下轮重试，
 *   已成功批次会落盘，不浪费额度。
 * - 可降级：未开启 AI 搜索或未配置向量化模型时不空转；任何后台异常都不影响搜索主流程。
 * - 清理：[clear] 同时清空内存与磁盘文件，供设置页「清除 AI 搜索缓存」调用。
 *
 * 日推 / 在线曲风等易变来源以 [AiSearchSource.ONLINE] + 详情标签（如「每日推荐」）入库，
 * 不新增枚举，避免扩大 exhaustive `when` 的改动面。
 */
class LibraryVectorIndex {

    companion object {
        val shared: LibraryVectorIndex by lazy { LibraryVectorIndex() }

        private const val INDEX_VERSION = 1
        private const val START_DELAY_MS = 15_000L
        private const val PERIODIC_SYNC_MS = 10 * 60_000L
        private const val NUDGE_DEBOUNCE_MS = 4_000L
        private const val EMBED_BATCH = 32
        private const val BATCH_IDLE_DELAY_MS = 100L
        private const val MAX_PLAYLISTS = 30
        private const val PLAYLIST_TRACK_LIMIT = 200
        private const val MAX_CLOUD_TRACKS = 200
        private const val MAX_DAILY_TRACKS = 30
        private const val NEAREST_TOP_K = 80
        private const val DEFAULT_MIN_SIM = 0.28
        private const val MIN_DIM = 16
        private const val FLUSH_INTERVAL_MS = 3_000L
        private const val INDEX_DIR = "ai-search"
        private const val INDEX_FILE = "library-vectors.json"
        private const val DAILY_DETAIL = "每日推荐"
    }

    @Serializable
    internal data class Entry(
        val key: String,
        val trackId: String,
        val name: String,
        val artist: String = "",
        val album: String? = null,
        val coverUrl: String? = null,
        val durationMs: Long = 0L,
        val originalMediaId: String? = null,
        val source: String,
        val detail: String? = null,
        val tags: List<String> = emptyList(),
        val textHash: String,
        val model: String,
        val endpointNs: String,
        val dim: Int,
        val vector: List<Float> = emptyList(),
        val updatedAtMs: Long = 0L,
    )

    @Serializable
    internal data class IndexFile(
        val version: Int = INDEX_VERSION,
        val entries: List<Entry> = emptyList(),
    )

    private data class Doc(
        val track: TrackSummary,
        val source: AiSearchSource,
        val detail: String?,
        val tags: Set<String>,
    )

    private data class MergedDoc(
        var track: TrackSummary,
        var source: AiSearchSource,
        var detail: String?,
        val tags: MutableSet<String>,
        val contexts: MutableSet<String>,
    )

    private data class CollectResult(
        val docs: List<Doc>,
        val localKeys: Set<String>,
        val remoteKeys: Set<String>,
        val localScanOk: Boolean,
    )

    private data class Pending(
        val key: String,
        val doc: MergedDoc,
        val text: String,
        val textHash: String,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val lock = Any()
    private val mutex = Mutex()
    private val scope get() = AppModel.modelScope

    private var entries: LinkedHashMap<String, Entry> = LinkedHashMap()
    private var loaded = false
    private var started = false
    private var nudgeJob: Job? = null
    private var lastFlushAtMs = 0L

    @Volatile
    private var syncing = false

    @Volatile
    private var lastSyncAtMs = 0L

    private fun indexPath(): String {
        val dir = PlatformSupport.dataDir(AppModel.backend.platformContext)
        return "$dir/$INDEX_DIR/$INDEX_FILE"
    }

    /** 启动后台周期同步（幂等）。首次 AI 搜索后由 [requestSync] 触发。 */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            delay(START_DELAY_MS)
            runSync()
            while (isActive) {
                delay(PERIODIC_SYNC_MS)
                runSync()
            }
        }
    }

    /** 搜索时轻推一次：去抖后在后台增量同步，不阻塞搜索主流程。 */
    fun requestSync() {
        start()
        nudgeJob?.cancel()
        nudgeJob = scope.launch {
            delay(NUDGE_DEBOUNCE_MS)
            runSync()
        }
    }

    /** 清空内存索引并删除磁盘文件（设置页「清除 AI 搜索缓存」）。 */
    fun clear() {
        nudgeJob?.cancel()
        scope.launch {
            mutex.withLock {
                platformSynchronized(lock) {
                    entries.clear()
                    loaded = false
                }
                runCatching { PlatformSupport.deleteRecursively(indexPath()) }
            }
        }
    }

    fun size(): Int = platformSynchronized(lock) { entries.size }

    fun lastSyncAtMs(): Long = lastSyncAtMs

    fun isSyncing(): Boolean = syncing

    /** 维度匹配、可参与最近邻计算的索引键集合（用于跳过已持久化候选的临时向量化）。 */
    fun usableKeys(dim: Int): Set<String> = platformSynchronized(lock) {
        entries.values.mapNotNullTo(HashSet()) { entry ->
            if (entry.dim == dim && entry.vector.isNotEmpty()) entry.key else null
        }
    }

    /** 全库暴力余弦最近邻。库规模数千、维度千级时在 IO 线程上仍是毫秒级。 */
    fun nearest(
        queryVector: List<Float>,
        topK: Int = NEAREST_TOP_K,
        minSim: Double = DEFAULT_MIN_SIM,
    ): List<IndexHit> {
        if (queryVector.isEmpty()) return emptyList()
        val snapshot = platformSynchronized(lock) { entries.values.toList() }
        val hits = ArrayList<IndexHit>()
        for (entry in snapshot) {
            if (entry.dim != queryVector.size || entry.vector.isEmpty()) continue
            val sim = cosine(queryVector, entry.vector)
            if (sim >= minSim) {
                hits += IndexHit(
                    key = entry.key,
                    track = entry.toTrackSummary(),
                    source = runCatching { AiSearchSource.valueOf(entry.source) }
                        .getOrDefault(AiSearchSource.ONLINE),
                    detail = entry.detail,
                    tags = entry.tags,
                    similarity = sim,
                )
            }
        }
        hits.sortByDescending { it.similarity }
        return hits.take(topK)
    }

    private fun Entry.toTrackSummary(): TrackSummary = TrackSummary(
        id = trackId,
        name = name,
        artist = artist,
        album = album,
        coverUrl = coverUrl,
        durationMs = durationMs,
        originalMediaId = originalMediaId,
    )

    private suspend fun runSync() {
        if (syncing) return
        mutex.withLock {
            if (syncing) return
            syncing = true
            try {
                syncOnce()
            } catch (_: Throwable) {
                // 后台索引失败静默降级；下个周期或下次搜索轻推时重试。
            } finally {
                syncing = false
                lastSyncAtMs = currentTimeMillis()
            }
        }
    }

    private suspend fun syncOnce() = withContext(PlatformDispatchers.IO) {
        val config = AiConfigManager.instance.currentConfig
        if (!config.isFeatureEnabled(AiFeatureId.AI_SEARCH) || !config.hasEmbeddingConfig()) {
            return@withContext
        }

        loadIfNeeded()
        val collected = collectDocs()

        // 同一首歌可能同时来自本地 / 歌单 / 日推：按键合并，标签与上下文取并集，
        // 来源按优先级选主（数字越小越优先）。
        val merged = LinkedHashMap<String, MergedDoc>()
        for (doc in collected.docs) {
            val key = AiIndexKeys.of(doc.track)
            val existing = merged[key]
            if (existing == null) {
                val contexts = LinkedHashSet<String>()
                doc.detail?.takeIf { it.isNotBlank() }?.let { contexts += it }
                merged[key] = MergedDoc(
                    track = doc.track,
                    source = doc.source,
                    detail = doc.detail,
                    tags = doc.tags.toMutableSet(),
                    contexts = contexts,
                )
            } else {
                existing.tags.addAll(doc.tags)
                doc.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    existing.contexts += detail
                    if (existing.detail.isNullOrBlank()) existing.detail = detail
                }
                if (sourcePriority(doc.source) < sourcePriority(existing.source)) {
                    existing.source = doc.source
                    existing.track = doc.track
                }
            }
        }

        val model = config.effectiveEmbeddingModel()
        val endpointNs = stableHash64(
            "${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}"
        )

        val pending = ArrayList<Pending>()
        platformSynchronized(lock) {
            for ((key, doc) in merged) {
                val text = AiDocText.build(
                    name = doc.track.name,
                    artist = doc.track.artist,
                    album = doc.track.album,
                    tags = doc.tags,
                    context = doc.contexts.joinToString(" "),
                )
                val textHash = stableHash64(text)
                val old = entries[key]
                val upToDate = old != null &&
                    old.textHash == textHash &&
                    old.model == model &&
                    old.endpointNs == endpointNs &&
                    old.dim >= MIN_DIM &&
                    old.vector.isNotEmpty()
                if (!upToDate) {
                    pending += Pending(key, doc, text, textHash)
                }
            }
        }

        for (batch in pending.chunked(EMBED_BATCH)) {
            val vectors = AiConfigManager.instance.embedTexts(batch.map { it.text }, config).getOrThrow()
            require(vectors.size == batch.size) { "向量化响应数量不匹配" }
            val now = currentTimeMillis()
            platformSynchronized(lock) {
                batch.forEachIndexed { index, item ->
                    val vector = vectors[index]
                    if (vector.isEmpty()) return@forEachIndexed
                    val doc = item.doc
                    entries[item.key] = Entry(
                        key = item.key,
                        trackId = doc.track.id,
                        name = doc.track.name,
                        artist = doc.track.artist,
                        album = doc.track.album,
                        coverUrl = doc.track.coverUrl,
                        durationMs = doc.track.durationMs,
                        originalMediaId = doc.track.originalMediaId,
                        source = doc.source.name,
                        detail = doc.detail,
                        tags = doc.tags.toList(),
                        textHash = item.textHash,
                        model = model,
                        endpointNs = endpointNs,
                        dim = vector.size,
                        vector = vector,
                        updatedAtMs = now,
                    )
                }
                pruneStaleLocalLocked(collected)
            }
            maybeFlush(force = false)
            // 批间让出并限速，避免突发请求与占用 IO。
            delay(BATCH_IDLE_DELAY_MS)
        }

        platformSynchronized(lock) { pruneStaleLocalLocked(collected) }
        maybeFlush(force = true)
    }

    /**
     * 删除已消失的本地-only 条目。仅当本地扫描成功且非空时执行，避免媒体库尚未加载时误清空；
     * 同时排除本次在歌单 / 云盘 / 日推中仍出现的键，防止把「本地文件删除但仍在歌单」的曲目误删。
     * 调用方必须持有 [lock]。
     */
    private fun pruneStaleLocalLocked(collected: CollectResult) {
        if (!collected.localScanOk || collected.localKeys.isEmpty()) return
        val toRemove = entries.entries.filter { (_, entry) ->
            entry.source == AiSearchSource.LOCAL.name &&
                entry.key !in collected.localKeys &&
                entry.key !in collected.remoteKeys
        }.map { it.key }
        toRemove.forEach { entries.remove(it) }
    }

    private suspend fun collectDocs(): CollectResult = coroutineScope {
        val repo = AppModel.musicRepository
        val docs = ArrayList<Doc>()
        val localKeys = HashSet<String>()
        var localScanOk = false

        // 1) 本地音频（全量、权威）
        val localItems = runCatching { AppModel.localMedia.items().value }.getOrNull()
        if (localItems != null) {
            localScanOk = true
            for (item in localItems) {
                if (item.mediaType != MediaType.AUDIO) continue
                val path = item.path.trim()
                if (path.isEmpty()) continue
                val genre = item.metadata?.genre?.trim()?.takeIf { it.isNotEmpty() }
                val track = TrackSummary(
                    id = "local://audio/$path",
                    name = item.title.ifBlank { path.substringAfterLast('/') },
                    artist = item.artist.orEmpty(),
                    album = item.album,
                    coverUrl = item.coverUri,
                    durationMs = item.durationMs,
                    originalMediaId = item.originalMediaId,
                )
                localKeys += AiIndexKeys.of(track)
                docs += Doc(
                    track = track,
                    source = AiSearchSource.LOCAL,
                    detail = null,
                    tags = listOfNotNull(genre).toSet(),
                )
            }
        }

        // 2) 我的歌单（远端歌单；本地歌单曲目本身就是本地音频，已由 LOCAL 覆盖）
        val playlists = runCatching {
            val cached = repo.peekCurrentUserPlaylists()?.value
            if (!cached.isNullOrEmpty()) {
                cached
            } else {
                (repo.getCurrentUserPlaylists() as? BackendResult.Success)?.data.orEmpty()
            }
        }.getOrNull().orEmpty().filter { it.isRemote }.take(MAX_PLAYLISTS)

        val playlistResults = playlists.map { playlist ->
            async {
                val tracks = runCatching {
                    (repo.getPlaylistTracks(playlist.resourceId, PLAYLIST_TRACK_LIMIT, 0) as? BackendResult.Success)
                        ?.data?.tracks
                }.getOrNull().orEmpty()
                val keys = HashSet<String>()
                val playlistDocs = tracks.map { track ->
                    keys += AiIndexKeys.of(track)
                    Doc(
                        track = track,
                        source = AiSearchSource.PLAYLIST,
                        detail = playlist.name,
                        tags = emptySet(),
                    )
                }
                playlistDocs to keys
            }
        }.awaitAll()

        val remoteKeys = HashSet<String>()
        for ((playlistDocs, keys) in playlistResults) {
            docs += playlistDocs
            remoteKeys += keys
        }

        // 3) 账号云盘
        val cloudTracks = runCatching {
            (repo.getUserCloud(MAX_CLOUD_TRACKS, 0) as? BackendResult.Success)?.data
        }.getOrNull().orEmpty()
        for (track in cloudTracks) {
            remoteKeys += AiIndexKeys.of(track)
            docs += Doc(track, AiSearchSource.CLOUD, detail = null, tags = emptySet())
        }

        // 4) 每日推荐（在线个性化，易变；以 ONLINE + 详情标签入库，每次同步增量更新）
        val dailyTracks = runCatching {
            (repo.getRecommendedSongs() as? BackendResult.Success)?.data
        }.getOrNull().orEmpty().take(MAX_DAILY_TRACKS)
        for (track in dailyTracks) {
            remoteKeys += AiIndexKeys.of(track)
            docs += Doc(track, AiSearchSource.ONLINE, detail = DAILY_DETAIL, tags = emptySet())
        }

        CollectResult(
            docs = docs,
            localKeys = localKeys,
            remoteKeys = remoteKeys,
            localScanOk = localScanOk,
        )
    }

    private fun loadIfNeeded() {
        if (loaded) return
        platformSynchronized(lock) {
            if (!loaded) {
                val text = runCatching { PlatformSupport.readTextFile(indexPath()) }.getOrNull()
                if (!text.isNullOrBlank()) {
                    val file = runCatching { json.decodeFromString<IndexFile>(text) }.getOrNull()
                    if (file != null) {
                        entries = LinkedHashMap()
                        file.entries.forEach { entry ->
                            if (entry.key.isNotBlank() && entry.vector.isNotEmpty()) {
                                entries[entry.key] = entry
                            }
                        }
                    }
                }
                loaded = true
            }
        }
    }

    private fun maybeFlush(force: Boolean) {
        val now = currentTimeMillis()
        if (!force && now - lastFlushAtMs < FLUSH_INTERVAL_MS) return
        lastFlushAtMs = now
        flushToDisk()
    }

    private fun flushToDisk() {
        runCatching {
            val snapshot = platformSynchronized(lock) {
                IndexFile(version = INDEX_VERSION, entries = entries.values.toList())
            }
            val text = json.encodeToString(snapshot)
            val path = indexPath()
            val tmp = "$path.tmp"
            val atomic = PlatformSupport.writeTextFile(tmp, text) && PlatformSupport.moveFile(tmp, path)
            if (!atomic) {
                PlatformSupport.writeTextFile(path, text)
            }
        }
    }

    private fun sourcePriority(source: AiSearchSource): Int = when (source) {
        AiSearchSource.LOCAL -> 0
        AiSearchSource.CACHE -> 1
        AiSearchSource.PLAYLIST -> 2
        AiSearchSource.CLOUD -> 3
        AiSearchSource.STYLE -> 4
        AiSearchSource.ONLINE -> 5
    }

    private fun cosine(a: List<Float>, b: List<Float>): Double {
        val size = minOf(a.size, b.size)
        if (size == 0) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until size) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            if (!x.isFinite() || !y.isFinite()) continue
            dot += x * y
            normA += x * x
            normB += y * y
        }
        if (normA <= 0.0 || normB <= 0.0) return 0.0
        return dot / (sqrt(normA) * sqrt(normB))
    }
}

/** 全局索引返回的一条语义最近邻命中（已还原为可播放的 [TrackSummary]）。 */
data class IndexHit(
    val key: String,
    val track: TrackSummary,
    val source: AiSearchSource,
    val detail: String?,
    val tags: List<String>,
    val similarity: Double,
)

/** 候选 / 索引条目的稳定去重键：优先用跨源 canonical mediaId。 */
object AiIndexKeys {
    fun of(track: TrackSummary): String = of(track.originalMediaId, track.id)

    fun of(originalMediaId: String?, id: String): String =
        originalMediaId?.takeIf { it.isNotBlank() } ?: id
}

/** 统一的向量化文档文本构造：曲名、拆分歌手、专辑、标签、歌单 / 来源上下文。 */
object AiDocText {
    fun build(
        name: String,
        artist: String,
        album: String?,
        tags: Collection<String>,
        context: String?,
    ): String = buildString {
        append(name.trim())
        if (artist.isNotBlank()) append(" - ").append(artist.trim())
        album?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" · 专辑:").append(it) }
        val tagText = tags.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
        if (tagText.isNotEmpty()) append(" · 标签:").append(tagText)
        val ctx = context?.trim()?.takeIf { it.isNotEmpty() }
        // 曲风候选的 detail 与标签可能是同一个词，避免重复拼接。
        if (ctx != null && !tagText.contains(ctx, ignoreCase = true)) {
            append(" · 上下文:").append(ctx)
        }
    }.take(500)
}
