package cp.player.app.ai

import cp.player.app.AppModel
import cp.player.core.BackendResult
import cp.player.core.ai.AiConfig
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
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

/**
 * 全局个人库向量索引：空闲时在后台把「本地音频 / 我的歌单 / 账号云盘 / 每日推荐」
 * 预向量化并持久化到紧凑二进制文件（`library-vectors.bin`）。搜索时只嵌入 query，
 * 再用全库已 L2 归一化的 `FloatArray` 向量做点积召回。
 *
 * 设计要点：
 * - 紧凑二进制存储 + 脏标记：写盘采用小端 float32 二进制并校验 `dirty`，未变动时不重写磁盘。
 * - 零装箱点积：入库与查询向量统一 L2 归一化，检索时使用 `FloatArray` 点积替代每次重算范数。
 * - 可选歌曲画像增强：开启 `songProfilingEnabled` 后，后台分批请 LLM 补充风格/情绪/场景/语种/年代，
 *   与本地年份/歌词摘要一并拼入文档文本并按 `textHash` 增量重建向量。
 * - 模型前缀感知：切到 `e5` 等需要 `passage: ` 前缀的模型时文档文本与哈希自动变化并触发重建。
 */
class LibraryVectorIndex(
    private val dirProvider: () -> String = {
        "${PlatformSupport.dataDir(AppModel.backend.platformContext)}/$INDEX_DIR"
    },
    private val profileStore: SongProfileStore = SongProfileStore.shared,
    private val configProvider: () -> AiConfig = { AiConfigManager.instance.currentConfig },
    private val embedder: suspend (List<String>, AiConfig) -> Result<List<List<Float>>> = { texts, config ->
        AiConfigManager.instance.embedTexts(texts, config)
    },
    private val docsCollector: (suspend () -> CollectResult)? = null,
) {

    companion object {
        val shared: LibraryVectorIndex by lazy { LibraryVectorIndex() }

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
        private const val FLUSH_INTERVAL_MS = 6_000L
        private const val INDEX_DIR = "ai-search"
        private const val BINARY_INDEX_FILE = "library-vectors.bin"
        private const val LEGACY_JSON_INDEX_FILE = "library-vectors.json"
        private const val DAILY_DETAIL = "每日推荐"
    }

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
        val year: Int? = null,
        val language: String? = null,
        val era: String? = null,
        val profileStyles: List<String> = emptyList(),
        val profileMoods: List<String> = emptyList(),
        val profileScenes: List<String> = emptyList(),
        val lyricsSnippet: String? = null,
        val textHash: String,
        val model: String,
        val endpointNs: String,
        val dim: Int,
        val vector: FloatArray = FloatArray(0),
        val updatedAtMs: Long = 0L,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Entry) return false
            return key == other.key &&
                trackId == other.trackId &&
                name == other.name &&
                artist == other.artist &&
                album == other.album &&
                coverUrl == other.coverUrl &&
                durationMs == other.durationMs &&
                originalMediaId == other.originalMediaId &&
                source == other.source &&
                detail == other.detail &&
                tags == other.tags &&
                year == other.year &&
                language == other.language &&
                era == other.era &&
                profileStyles == other.profileStyles &&
                profileMoods == other.profileMoods &&
                profileScenes == other.profileScenes &&
                lyricsSnippet == other.lyricsSnippet &&
                textHash == other.textHash &&
                model == other.model &&
                endpointNs == other.endpointNs &&
                dim == other.dim &&
                vector.contentEquals(other.vector) &&
                updatedAtMs == other.updatedAtMs
        }

        override fun hashCode(): Int {
            var result = key.hashCode()
            result = 31 * result + textHash.hashCode()
            result = 31 * result + model.hashCode()
            result = 31 * result + dim
            result = 31 * result + vector.contentHashCode()
            return result
        }
    }

    @Serializable
    internal data class LegacyEntry(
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
    internal data class LegacyIndexFile(
        val version: Int = 1,
        val entries: List<LegacyEntry> = emptyList(),
    )

    data class Doc(
        val track: TrackSummary,
        val source: AiSearchSource,
        val detail: String?,
        val tags: Set<String>,
        val year: Int? = null,
        val lyricsSnippet: String? = null,
    )

    private data class MergedDoc(
        var track: TrackSummary,
        var source: AiSearchSource,
        var detail: String?,
        val tags: MutableSet<String>,
        val contexts: MutableSet<String>,
        var year: Int? = null,
        var lyricsSnippet: String? = null,
    )

    data class CollectResult(
        val docs: List<Doc>,
        val localKeys: Set<String>,
        val remoteKeys: Set<String>,
        val localScanOk: Boolean,
    )

    private data class Pending(
        val key: String,
        val doc: MergedDoc,
        val profile: SongProfile?,
        val text: String,
        val textHash: String,
    )

    private val legacyJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val lock = Any()
    private val mutex = Mutex()
    private val scope get() = AppModel.modelScope

    private var entries: LinkedHashMap<String, Entry> = LinkedHashMap()
    private var loaded = false
    private var dirty = false
    private var started = false
    private var nudgeJob: Job? = null
    private var lastFlushAtMs = 0L

    @Volatile
    private var syncing = false

    @Volatile
    private var lastSyncAtMs = 0L

    private fun binaryIndexPath(): String = "${dirProvider()}/$BINARY_INDEX_FILE"

    private fun legacyJsonIndexPath(): String = "${dirProvider()}/$LEGACY_JSON_INDEX_FILE"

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
            clearBlocking()
        }
    }

    internal suspend fun clearBlocking() {
        mutex.withLock {
            platformSynchronized(lock) {
                entries.clear()
                loaded = false
                dirty = false
            }
            try { PlatformSupport.deleteRecursively(binaryIndexPath()) } catch (_: Exception) {}
            try { PlatformSupport.deleteRecursively(legacyJsonIndexPath()) } catch (_: Exception) {}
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

    /** 按规范键读取已持久化的归一化向量副本（用于以歌搜歌 Song-to-Song）。 */
    internal fun vectorOf(key: String): FloatArray? = platformSynchronized(lock) {
        entries[key]?.vector?.takeIf { it.isNotEmpty() }?.copyOf()
    }

    /** 全库 L2 归一化点积最近邻（等价余弦相似度，零装箱且无需重复计算库向量范数）。 */
    fun nearest(
        queryVector: FloatArray,
        topK: Int = NEAREST_TOP_K,
        minSim: Double = DEFAULT_MIN_SIM,
    ): List<IndexHit> {
        if (queryVector.isEmpty()) return emptyList()
        val normQuery = AiVectorMath.normalizeL2(queryVector)
        val snapshot = platformSynchronized(lock) { entries.values.toList() }
        val hits = ArrayList<IndexHit>()
        for (entry in snapshot) {
            if (entry.dim != normQuery.size || entry.vector.isEmpty()) continue
            val sim = AiVectorMath.dotProduct(normQuery, entry.vector)
            if (sim >= minSim) {
                hits += IndexHit(
                    key = entry.key,
                    track = entry.toTrackSummary(),
                    source = runCatching { AiSearchSource.valueOf(entry.source) }
                        .getOrDefault(AiSearchSource.ONLINE),
                    detail = entry.detail,
                    tags = entry.tags,
                    year = entry.year,
                    language = entry.language,
                    era = entry.era,
                    profileStyles = entry.profileStyles,
                    profileMoods = entry.profileMoods,
                    profileScenes = entry.profileScenes,
                    lyricsSnippet = entry.lyricsSnippet,
                    similarity = sim,
                )
            }
        }
        hits.sortByDescending { it.similarity }
        return hits.take(topK)
    }

    fun nearest(
        queryVector: List<Float>,
        topK: Int = NEAREST_TOP_K,
        minSim: Double = DEFAULT_MIN_SIM,
    ): List<IndexHit> {
        if (queryVector.isEmpty()) return emptyList()
        return nearest(AiVectorMath.normalizeL2(queryVector), topK, minSim)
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
                syncOnceInternal()
            } catch (_: Throwable) {
                // 后台索引失败静默降级；下个周期或下次搜索轻推时重试。
            } finally {
                syncing = false
                lastSyncAtMs = currentTimeMillis()
            }
        }
    }

    /** 执行一轮增量同步（测试可直接调用）。 */
    internal suspend fun syncOnce() {
        mutex.withLock {
            syncOnceInternal()
        }
    }

    private suspend fun syncOnceInternal() = withContext(PlatformDispatchers.IO) {
        val config = configProvider()
        if (!config.isFeatureEnabled(AiFeatureId.AI_SEARCH) || !config.hasEmbeddingConfig()) {
            return@withContext
        }

        loadIfNeeded()
        val collected = docsCollector?.invoke() ?: collectDocs()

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
                    year = doc.year,
                    lyricsSnippet = doc.lyricsSnippet,
                )
            } else {
                existing.tags.addAll(doc.tags)
                doc.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    existing.contexts += detail
                    if (existing.detail.isNullOrBlank()) existing.detail = detail
                }
                if (existing.year == null && doc.year != null) existing.year = doc.year
                if (existing.lyricsSnippet.isNullOrBlank() && !doc.lyricsSnippet.isNullOrBlank()) {
                    existing.lyricsSnippet = doc.lyricsSnippet
                }
                if (sourcePriority(doc.source) < sourcePriority(existing.source)) {
                    existing.source = doc.source
                    existing.track = doc.track
                }
            }
        }

        // 若开启了可选「歌曲画像」，先在后台分批补全画像，再拼入文档文本生成/更新向量。
        if (config.songProfilingEnabled && config.isFeatureReady(AiFeatureId.AI_SEARCH)) {
            val profileInputs = merged.entries.map { (key, doc) ->
                SongProfileStore.ProfileInput(
                    key = key,
                    name = doc.track.name,
                    artist = doc.track.artist,
                    album = doc.track.album,
                    tags = doc.tags,
                    context = AiDocText.filterMeaningfulContexts(doc.contexts).joinToString(" ").takeIf { it.isNotBlank() },
                    year = doc.year,
                    lyricsSnippet = doc.lyricsSnippet,
                    priority = sourcePriority(doc.source),
                )
            }
            try { profileStore.profilePendingTracks(profileInputs, config) } catch (_: Exception) {}
        }

        val profileMap = profileStore.snapshot()
        val model = config.effectiveEmbeddingModel()
        val endpointNs = stableHash64(
            "${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}|dim=${config.effectiveEmbeddingDimensions()}",
        )

        val pending = ArrayList<Pending>()
        platformSynchronized(lock) {
            for ((key, doc) in merged) {
                val profile = profileMap[key]
                val meaningfulContext = AiDocText.filterMeaningfulContexts(doc.contexts).joinToString(" ")
                val text = AiDocText.build(
                    name = doc.track.name,
                    artist = doc.track.artist,
                    album = doc.track.album,
                    tags = doc.tags,
                    context = meaningfulContext,
                    styles = profile?.styles.orEmpty(),
                    moods = profile?.moods.orEmpty(),
                    scenes = profile?.scenes.orEmpty(),
                    language = profile?.language,
                    year = doc.year,
                    era = profile?.era,
                    lyricsSnippet = doc.lyricsSnippet,
                    summary = profile?.summary,
                    model = model,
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
                    pending += Pending(key, doc, profile, text, textHash)
                }
            }
        }

        for (batch in pending.chunked(EMBED_BATCH)) {
            val vectors = embedder(batch.map { it.text }, config).getOrThrow()
            require(vectors.size == batch.size) { "向量化响应数量不匹配" }
            val now = currentTimeMillis()
            platformSynchronized(lock) {
                batch.forEachIndexed { index, item ->
                    val rawVector = vectors[index]
                    if (rawVector.isEmpty()) return@forEachIndexed
                    val normalizedVector = AiVectorMath.normalizeL2(rawVector)
                    val doc = item.doc
                    val profile = item.profile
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
                        year = doc.year,
                        language = profile?.language,
                        era = profile?.era,
                        profileStyles = profile?.styles.orEmpty(),
                        profileMoods = profile?.moods.orEmpty(),
                        profileScenes = profile?.scenes.orEmpty(),
                        lyricsSnippet = doc.lyricsSnippet,
                        textHash = item.textHash,
                        model = model,
                        endpointNs = endpointNs,
                        dim = normalizedVector.size,
                        vector = normalizedVector,
                        updatedAtMs = now,
                    )
                    dirty = true
                }
                if (pruneStaleLocalLocked(collected)) {
                    dirty = true
                }
            }
            maybeFlush(force = false)
            // 批间让出并限速，避免突发请求与占用 IO。
            delay(BATCH_IDLE_DELAY_MS)
        }

        platformSynchronized(lock) {
            if (pruneStaleLocalLocked(collected)) {
                dirty = true
            }
        }
        maybeFlush(force = true)
    }

    /**
     * 删除已消失的本地-only 条目。仅当本地扫描成功且非空时执行，避免媒体库尚未加载时误清空；
     * 同时排除本次在歌单 / 云盘 / 日推中仍出现的键，防止把「本地文件删除但仍在歌单」的曲目误删。
     * 调用方必须持有 [lock]。
     */
    private fun pruneStaleLocalLocked(collected: CollectResult): Boolean {
        if (!collected.localScanOk || collected.localKeys.isEmpty()) return false
        val toRemove = entries.entries.filter { (_, entry) ->
            entry.source == AiSearchSource.LOCAL.name &&
                entry.key !in collected.localKeys &&
                entry.key !in collected.remoteKeys
        }.map { it.key }
        if (toRemove.isEmpty()) return false
        toRemove.forEach { entries.remove(it) }
        return true
    }

    private suspend fun collectDocs(): CollectResult = coroutineScope {
        val repo = AppModel.musicRepository
        val docs = ArrayList<Doc>()
        val localKeys = HashSet<String>()
        var localScanOk = false

        // 1) 本地音频（全量、权威，携带流派 / 年份 / 内嵌歌词摘要）
        val localItems = runCatching { AppModel.localMedia.items().value }.getOrNull()
        if (localItems != null) {
            localScanOk = true
            for (item in localItems) {
                if (item.mediaType != MediaType.AUDIO) continue
                val path = item.path.trim()
                if (path.isEmpty()) continue
                val genre = item.metadata?.genre?.trim()?.takeIf { it.isNotEmpty() }
                val year = item.metadata?.year?.takeIf { it in 1900..2100 }
                val lyricsSnippet = AiDocText.cleanLyricsSnippet(item.metadata?.lyrics)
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
                    year = year,
                    lyricsSnippet = lyricsSnippet,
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

    internal fun loadIfNeeded() {
        if (loaded) return
        var migratedFromLegacy = false
        platformSynchronized(lock) {
            if (loaded) return
            val binBytes = runCatching { PlatformSupport.readBinaryFile(binaryIndexPath()) }.getOrNull()
            val binEntries = binBytes?.let { LibraryVectorBinaryCodec.decode(it) }
            if (binEntries != null) {
                entries = LinkedHashMap(binEntries.size)
                for (entry in binEntries) {
                    if (entry.key.isNotBlank() && entry.vector.isNotEmpty()) {
                        entries[entry.key] = entry
                    }
                }
                dirty = false
            } else {
                // 兼容迁移旧版 JSON 索引：读取一次并归一化转存为二进制后清理旧文件。
                val legacyText = runCatching { PlatformSupport.readTextFile(legacyJsonIndexPath()) }.getOrNull()
                if (!legacyText.isNullOrBlank()) {
                    val file = runCatching { legacyJson.decodeFromString<LegacyIndexFile>(legacyText) }.getOrNull()
                    if (file != null) {
                        entries = LinkedHashMap(file.entries.size)
                        for (old in file.entries) {
                            if (old.key.isBlank() || old.vector.isEmpty()) continue
                            val norm = AiVectorMath.normalizeL2(old.vector)
                            entries[old.key] = Entry(
                                key = old.key,
                                trackId = old.trackId,
                                name = old.name,
                                artist = old.artist,
                                album = old.album,
                                coverUrl = old.coverUrl,
                                durationMs = old.durationMs,
                                originalMediaId = old.originalMediaId,
                                source = old.source,
                                detail = old.detail,
                                tags = old.tags,
                                textHash = old.textHash,
                                model = old.model,
                                endpointNs = old.endpointNs,
                                dim = norm.size,
                                vector = norm,
                                updatedAtMs = old.updatedAtMs,
                            )
                        }
                        dirty = entries.isNotEmpty()
                        migratedFromLegacy = entries.isNotEmpty()
                    }
                }
            }
            loaded = true
        }
        if (migratedFromLegacy) {
            flushToDisk()
            try { PlatformSupport.deleteRecursively(legacyJsonIndexPath()) } catch (_: Exception) {}
        }
    }

    private fun maybeFlush(force: Boolean) {
        val hasDirty = platformSynchronized(lock) { dirty }
        if (!hasDirty) return
        val now = currentTimeMillis()
        if (!force && now - lastFlushAtMs < FLUSH_INTERVAL_MS) return
        lastFlushAtMs = now
        flushToDisk()
    }

    private fun flushToDisk() {
        try {
            val snapshot = platformSynchronized(lock) {
                if (!dirty) return
                dirty = false
                entries.values.toList()
            }
            val bytes = LibraryVectorBinaryCodec.encode(snapshot)
            val path = binaryIndexPath()
            val tmp = "$path.tmp"
            val atomic = PlatformSupport.writeBinaryFile(tmp, bytes) && PlatformSupport.moveFile(tmp, path)
            if (!atomic) {
                PlatformSupport.writeBinaryFile(path, bytes)
            }
        } catch (_: Exception) {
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
}

/** 全局索引返回的一条语义最近邻命中（已还原为可播放的 [TrackSummary]）。 */
data class IndexHit(
    val key: String,
    val track: TrackSummary,
    val source: AiSearchSource,
    val detail: String?,
    val tags: List<String>,
    val year: Int? = null,
    val language: String? = null,
    val era: String? = null,
    val profileStyles: List<String> = emptyList(),
    val profileMoods: List<String> = emptyList(),
    val profileScenes: List<String> = emptyList(),
    val lyricsSnippet: String? = null,
    val similarity: Double,
)

/** 候选 / 索引条目的稳定去重键：优先用跨源 canonical mediaId。 */
object AiIndexKeys {
    fun of(track: TrackSummary): String = of(track.originalMediaId, track.id)

    fun of(originalMediaId: String?, id: String): String =
        originalMediaId?.takeIf { it.isNotBlank() } ?: id
}

/** 统一的向量化文档文本构造：曲名、歌手、专辑、标签、画像（风格/情绪/场景/语种/年代）与歌词摘要。 */
object AiDocText {
    private val TIMESTAMP_REGEX = Regex("\\[[0-9]{1,3}:[0-9]{2}(?:\\.[0-9]{1,3})?]|<[0-9]{1,3}:[0-9]{2}(?:\\.[0-9]{1,3})?>")
    private val META_TAG_REGEX = Regex("^\\[(?:ti|ar|al|by|offset|re|ve):.*]$", RegexOption.IGNORE_CASE)
    private val WHITESPACE_REGEX = Regex("\\s+")

    /**
     * 非对称检索模型需要给查询 / 文档加不同前缀（否则召回质量明显下降）：
     * e5 系列用 `query: ` / `passage: `；bge 英文 / 中文 v1.x 查询端加检索指令（文档端不加）。
     * 其他模型（OpenAI text-embedding-3、bge-m3 等）不需要。
     */
    fun queryPrefix(model: String): String {
        val m = model.lowercase()
        return when {
            "e5" in m -> "query: "
            "bge" in m && "m3" !in m && "zh" in m -> "为这个句子生成表示以用于检索相关文章："
            "bge" in m && "m3" !in m && "en" in m -> "Represent this sentence for searching relevant passages: "
            else -> ""
        }
    }

    fun passagePrefix(model: String): String =
        if ("e5" in model.lowercase()) "passage: " else ""

    /** 去除已消失歌单名黑名单后的有效歌单/上下文主题，保留向后兼容同时添加按词频优先抽取副歌的歌词摘要。 */
    private val GENERIC_CONTEXT_NAMES = setOf(
        "我喜欢的音乐", "我最喜爱的音乐", "我喜欢的歌", "默认歌单", "本地音乐",
        "最近播放", "每日推荐", "喜欢", "收藏", "favorites", "favorite", "liked songs",
        "my favorite", "default", "local",
    )

    fun isGenericContextName(name: String): Boolean {
        val norm = name.trim().lowercase()
        if (norm.isEmpty()) return true
        if (norm in GENERIC_CONTEXT_NAMES) return true
        return Regex("^(?:新建歌单|歌单|playlist)\\s*\\d*$").matches(norm)
    }

    fun filterMeaningfulContexts(contexts: Collection<String>): List<String> =
        contexts.map { it.trim() }.filter { it.isNotEmpty() && !isGenericContextName(it) }.distinct()

    /**
     * 去除 LRC / 逐字时间轴与元信息标签，并优先提取高频重复行（通常是副歌高潮核心意象），
     * 避免前奏铺垫或作词署名占满篇幅。
     */
    fun cleanLyricsSnippet(rawLyrics: String?, maxChars: Int = 140): String? {
        if (rawLyrics.isNullOrBlank()) return null
        val cleaned = rawLyrics.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !META_TAG_REGEX.matches(it) }
            .map { TIMESTAMP_REGEX.replace(it, " ").replace(WHITESPACE_REGEX, " ").trim() }
            .filter { line ->
                line.length >= 2 &&
                    !line.startsWith("作词") &&
                    !line.startsWith("作曲") &&
                    !line.startsWith("编曲") &&
                    !line.startsWith("制作人")
            }
            .toList()
        if (cleaned.isEmpty()) return null
        val counts = LinkedHashMap<String, Int>()
        for (line in cleaned) {
            counts[line] = (counts[line] ?: 0) + 1
        }
        // 先排重复出现 >=2 次的副歌句，再补前段非重复歌词，去重保序。
        val prioritized = (
            counts.entries.filter { it.value >= 2 }.map { it.key } +
                counts.keys
            ).distinct().take(6)
        return prioritized.joinToString(" / ").take(maxChars).trim().takeIf { it.isNotEmpty() }
    }

    fun build(
        name: String,
        artist: String,
        album: String?,
        tags: Collection<String>,
        context: String?,
        styles: Collection<String> = emptyList(),
        moods: Collection<String> = emptyList(),
        scenes: Collection<String> = emptyList(),
        language: String? = null,
        year: Int? = null,
        era: String? = null,
        lyricsSnippet: String? = null,
        summary: String? = null,
        model: String = "",
    ): String = buildString {
        append(passagePrefix(model))
        append(name.trim())
        if (artist.isNotBlank()) append(" - ").append(artist.trim())
        album?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" · 专辑:").append(it) }
        val allStyles = (tags + styles).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (allStyles.isNotEmpty()) append(" · 风格:").append(allStyles.joinToString(" "))
        val moodText = moods.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" ")
        if (moodText.isNotEmpty()) append(" · 情绪:").append(moodText)
        val sceneText = scenes.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" ")
        if (sceneText.isNotEmpty()) append(" · 场景:").append(sceneText)
        language?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" · 语种:").append(it) }
        val eraText = listOfNotNull(year?.toString(), era?.trim()?.takeIf { it.isNotEmpty() })
            .distinct().joinToString(" ")
        if (eraText.isNotEmpty()) append(" · 年代:").append(eraText)
        val ctx = context?.trim()?.takeIf { it.isNotEmpty() && !isGenericContextName(it) }
        // 曲风候选的 detail 与标签可能是同一个词，避免重复拼接。
        if (ctx != null && allStyles.none { it.equals(ctx, ignoreCase = true) }) {
            append(" · 歌单主题:").append(ctx)
        }
        summary?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" · 听感:").append(it) }
        lyricsSnippet?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" · 歌词:").append(it) }
    }.take(650)
}
