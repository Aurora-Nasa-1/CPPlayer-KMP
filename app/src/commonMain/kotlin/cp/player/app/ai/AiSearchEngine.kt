package cp.player.app.ai

import cp.player.app.AppModel
import cp.player.app.repository.MusicRepository
import cp.player.app.repository.SearchType
import cp.player.core.BackendResult
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.media.MediaType
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.StyleTag
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import cp.player.core.util.stableHash64
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * AI 曲库搜索：混合「意图解析 + 中文分词/词法与属性匹配 + 向量语义 / 以歌搜歌 + RRF 融合排序」的多来源检索。
 *
 * 优化要点：
 * - 并发流水线：本地候选、60s 个人库快照、向量索引预热与 LLM 意图解析（5s 超时快退）并行执行；
 * - 提示词缓存友好：系统提示词保持静态，仅向用户提示词动态注入最多 15 条高相关曲风；启用严格 JSON Schema 与 `<think>` 剥离；
 * - 以歌搜歌（Song-to-Song）：识别「类似《X》的歌」并直接用库内参考曲目向量做最近邻召回；
 * - 跨模型鲁棒融合：采用查询内相对归一化相似度 + RRF（倒数排名融合），兼容不同嵌入模型的余弦量纲差异。
 */
class AiSearchEngine(
    private val vectorIndex: LibraryVectorIndex = LibraryVectorIndex.shared,
    private val profileStore: SongProfileStore = SongProfileStore.shared,
    private val styleCatalogProvider: suspend () -> List<StyleTag> = {
        runCatching { AppModel.musicRepository.getStyleTags() }
            .getOrNull()
            .let { (it as? BackendResult.Success)?.data }
            .orEmpty()
    },
    private val candidatesCollector: (suspend (AiSearchIntent, List<StyleTag>, List<PlaylistSummary>, Boolean) -> List<Candidate>)? = null,
    private val llmRequester: suspend (String, String, AiConfig, Boolean) -> String? = { prompt, systemPrompt, config, isFollowUp ->
        AiConfigManager.instance.requestTextChat(
            prompt = prompt,
            systemPrompt = systemPrompt,
            modelOverride = config.effectiveModelFor(AiFeatureId.AI_SEARCH),
            temperatureOverride = AiSearchIntentParser.DEFAULT_INTENT_TEMPERATURE,
            jsonMode = true,
            jsonSchema = if (isFollowUp) AiSearchIntentParser.FOLLOW_UP_INTENT_SCHEMA else AiSearchIntentParser.INTENT_SCHEMA,
            schemaName = if (isFollowUp) "ai_search_followup_intent" else "ai_search_intent",
            timeoutMs = AiSearchIntentParser.DEFAULT_LLM_TIMEOUT_MS - 500L,
            debugFeature = if (isFollowUp) "AI 搜索追问解析" else "AI 搜索意图解析",
            config = config,
        ).getOrNull()
    },
    private val embedder: suspend (List<String>, AiConfig) -> Result<List<List<Float>>> = { texts, config ->
        AiConfigManager.instance.embedTexts(texts, config)
    },
    private val accountScopeProvider: () -> String = {
        "${AppModel.activeProviderId()}|${AppModel.userProfileFlow.value?.resourceId.orEmpty()}"
    },
) {

    companion object {
        val shared: AiSearchEngine by lazy { AiSearchEngine() }

        private const val MAX_PLAYLISTS = 20
        private const val PLAYLIST_TRACK_LIMIT = 150
        private const val MAX_CLOUD_TRACKS = 200
        private const val STYLE_TRACK_LIMIT = 20
        private const val ONLINE_SEARCH_LIMIT = 12
        private const val MAX_CANDIDATES = 4000
        private const val EMBED_POOL_MAX = 60
        private const val EMBED_POOL_MIN_FILL = 24
        private const val EMBED_CACHE_MAX = 1024
        private const val EMBED_REQUEST_BATCH = 32
        private const val RESULT_CACHE_MAX = 32
        private const val RESULT_CACHE_TTL_MS = 90_000L
        private const val SNAPSHOT_CACHE_TTL_MS = 60_000L
        private const val MAX_HISTORY_TURNS = 4
    }

    private data class TimedValue<T>(val value: T, val atMs: Long)

    data class TokenizedQuery(
        val phrases: List<String>,
        val bigrams: List<String>,
    )

    class Candidate(
        val track: TrackSummary,
        val source: AiSearchSource,
        var detail: String? = null,
        val extraTags: MutableSet<String> = LinkedHashSet(),
        var year: Int? = null,
        var language: String? = null,
        var era: String? = null,
        val profileStyles: MutableSet<String> = LinkedHashSet(),
        val profileMoods: MutableSet<String> = LinkedHashSet(),
        val profileScenes: MutableSet<String> = LinkedHashSet(),
        var lyricsSnippet: String? = null,
        var profileSummary: String? = null,
        var lexicalScore: Double = 0.0,
        var semanticSim: Double = 0.0,
        var excluded: Boolean = false,
        val matchedTags: LinkedHashSet<String> = LinkedHashSet(),
        val matchedArtists: LinkedHashSet<String> = LinkedHashSet(),
        val matchedStyles: LinkedHashSet<String> = LinkedHashSet(),
        val matchedMoods: LinkedHashSet<String> = LinkedHashSet(),
        val matchedKeywords: LinkedHashSet<String> = LinkedHashSet(),
    )

    private val lock = Any()
    private val embeddingCache = LinkedHashMap<String, FloatArray>()
    private val resultCache = LinkedHashMap<String, TimedValue<AiSearchResult>>()
    private val librarySnapshotCache = LinkedHashMap<String, TimedValue<List<Candidate>>>()

    /** 清空向量、画像、候选快照与结果缓存（设置页「清除 AI 搜索缓存」）。 */
    fun clearCaches() {
        platformSynchronized(lock) {
            embeddingCache.clear()
            resultCache.clear()
            librarySnapshotCache.clear()
        }
        vectorIndex.clear()
        profileStore.clear()
    }

    fun embeddingCacheSize(): Int = platformSynchronized(lock) { embeddingCache.size }

    internal fun parseIntentLocally(query: String, catalog: List<StyleTag> = emptyList()): AiSearchIntent =
        AiSearchIntentParser.parseIntentLocally(query, catalog)

    internal fun tokenizeQuery(raw: String): TokenizedQuery =
        AiSearchIntentParser.tokenizeQuery(raw)

    /** 执行一次 AI 曲库搜索。 */
    suspend fun search(
        query: String,
        playlists: List<PlaylistSummary>,
        config: AiConfig = AiConfigManager.instance.currentConfig,
        includeOnline: Boolean = true,
        history: List<AiSearchTurn> = emptyList(),
    ): AiSearchResult {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) return AiSearchResult(query = query)

        val llmReady = config.isFeatureReady(AiFeatureId.AI_SEARCH)
        val embeddingReady = config.isFeatureEnabled(AiFeatureId.AI_SEARCH) && config.hasEmbeddingConfig()
        val trimmedHistory = history.takeLast(MAX_HISTORY_TURNS)
        val cacheKey = buildResultKey(normalizedQuery, playlists, config, includeOnline, trimmedHistory)
        val cached = platformSynchronized(lock) {
            val entry = resultCache[cacheKey]
            if (entry != null && currentTimeMillis() - entry.atMs < RESULT_CACHE_TTL_MS) entry.value else null
        }
        if (cached != null) return cached.copy(fromCache = true)

        val result = withContext(PlatformDispatchers.IO) {
            performSearch(normalizedQuery, playlists, config, includeOnline, llmReady, embeddingReady, trimmedHistory)
        }
        platformSynchronized(lock) {
            resultCache.remove(cacheKey)
            resultCache[cacheKey] = TimedValue(result, currentTimeMillis())
            while (resultCache.size > RESULT_CACHE_MAX) {
                resultCache.remove(resultCache.keys.first())
            }
        }
        return result
    }

    private suspend fun performSearch(
        query: String,
        playlists: List<PlaylistSummary>,
        config: AiConfig,
        includeOnline: Boolean,
        llmReady: Boolean,
        embeddingReady: Boolean,
        history: List<AiSearchTurn>,
    ): AiSearchResult = coroutineScope {
        val catalog = styleCatalogProvider()
        val rawLocalIntent = AiSearchIntentParser.parseIntentLocally(query, catalog)
        val fallbackIntent = if (history.isEmpty()) {
            rawLocalIntent
        } else {
            AiSearchIntentParser.mergeFollowUpLocally(query, rawLocalIntent, history)
        }

        // 并发启动：1) LLM 意图解析（5s 快退）；2) 向量索引轻推与原始 query 预嵌入；3) 自定义或个人库候选收集。
        val llmDeferred = if (llmReady) {
            async {
                runCatching {
                    withTimeoutOrNull(AiSearchIntentParser.DEFAULT_LLM_TIMEOUT_MS) {
                        AiSearchIntentParser.parseIntentWithLlm(query, catalog, config, history, llmRequester)
                    }
                }.getOrNull()
            }
        } else {
            null
        }
        val rawQueryEmbedDeferred = if (embeddingReady) {
            vectorIndex.requestSync()
            async {
                val rawText = buildQueryEmbeddingText(
                    query = fallbackIntent.refinedQuery.ifBlank { query },
                    intent = fallbackIntent,
                    model = config.effectiveEmbeddingModel(),
                )
                runCatching { embedWithCache(listOf(rawText), config) }.getOrNull()?.firstOrNull()
            }
        } else {
            null
        }
        val baseSnapshotDeferred = if (candidatesCollector == null) {
            async { gatherPersonalLibrarySnapshot(AppModel.musicRepository, playlists) }
        } else {
            null
        }

        val llmIntent = llmDeferred?.await()
        var usedLlm = false
        val intent = if (llmIntent != null) {
            usedLlm = true
            if (history.isEmpty()) {
                AiSearchIntentParser.mergeIntent(llmIntent, rawLocalIntent)
            } else {
                AiSearchIntentParser.finalizeFollowUpLlmIntent(llmIntent, query, history)
            }
        } else {
            fallbackIntent
        }

        val effectiveQuery = intent.refinedQuery.ifBlank {
            if (history.isEmpty()) query else (history.map { it.query } + query).joinToString(" ").trim()
        }
        val matchedStyleTags = AiSearchIntentParser.resolveStyleTags(intent, catalog)
        val candidates = if (candidatesCollector != null) {
            candidatesCollector.invoke(intent, matchedStyleTags, playlists, includeOnline).toMutableList()
        } else {
            val baseSnapshot = baseSnapshotDeferred!!.await()
            val dynamic = gatherDynamicOnlineCandidates(AppModel.musicRepository, intent, matchedStyleTags, includeOnline)
            AiSearchScoring.dedupeCandidates(baseSnapshot + dynamic).take(MAX_CANDIDATES).toMutableList()
        }

        enrichCandidatesFromProfiles(candidates)
        AiSearchScoring.scoreLexically(candidates, intent, matchedStyleTags, effectiveQuery)

        val precomputedQueryVec = rawQueryEmbedDeferred?.await()
        val usedEmbedding = if (embeddingReady) {
            applySemanticScores(candidates, intent, effectiveQuery, config, precomputedQueryVec)
        } else {
            false
        }
        val excludedIds = if (intent.excludePrevious && history.isNotEmpty()) {
            history.flatMapTo(HashSet()) { it.hitTrackIds }
        } else {
            emptySet()
        }
        val hits = AiSearchScoring.rankHits(candidates, usedEmbedding, excludedIds)
        AiSearchResult(
            query = query,
            hits = hits,
            intent = intent,
            usedLlm = usedLlm,
            usedEmbedding = usedEmbedding,
            llmConfigured = llmReady,
            embeddingConfigured = embeddingReady,
            candidateCount = candidates.size,
            searchedAtMs = currentTimeMillis(),
        )
    }

    private fun buildResultKey(
        query: String,
        playlists: List<PlaylistSummary>,
        config: AiConfig,
        includeOnline: Boolean,
        history: List<AiSearchTurn>,
    ): String {
        val playlistKey = playlists.map { it.resourceId }.sorted().joinToString(",")
        val historyKey = history.joinToString("->") { turn ->
            "${turn.query.lowercase()}:${turn.hitTrackIds.size}:${turn.hitTrackIds.firstOrNull().orEmpty()}"
        }
        return listOf(
            accountScopeProvider(),
            query.lowercase(),
            stableHash64(historyKey),
            stableHash64(playlistKey),
            config.effectiveEmbeddingModel(),
            config.effectiveEmbeddingDimensions().toString(),
            stableHash64("${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}"),
            config.effectiveModelFor(AiFeatureId.AI_SEARCH),
            config.songProfilingEnabled.toString(),
            includeOnline.toString(),
        ).joinToString("|")
    }

    // ======================== 候选收集与个人库 60s 快照 ========================

    private fun cloneCandidates(source: List<Candidate>): List<Candidate> = source.map {
        Candidate(
            track = it.track,
            source = it.source,
            detail = it.detail,
            extraTags = it.extraTags.toMutableSet(),
            year = it.year,
            lyricsSnippet = it.lyricsSnippet,
        )
    }

    private suspend fun gatherPersonalLibrarySnapshot(
        repo: MusicRepository,
        playlists: List<PlaylistSummary>,
    ): List<Candidate> {
        val playlistKey = playlists.filter { it.isRemote }.take(MAX_PLAYLISTS)
            .map { it.resourceId }.sorted().joinToString(",")
        val snapKey = "${accountScopeProvider()}|${stableHash64(playlistKey)}"
        val now = currentTimeMillis()
        val cached = platformSynchronized(lock) {
            val entry = librarySnapshotCache[snapKey]
            if (entry != null && now - entry.atMs < SNAPSHOT_CACHE_TTL_MS) entry.value else null
        }
        // 返回全新 Candidate 实例（复用 TrackSummary 引用），保证多轮打分互不污染状态。
        if (cached != null) return cloneCandidates(cached)

        val fresh = coroutineScope {
            val remotePlaylists = playlists.filter { it.isRemote }.take(MAX_PLAYLISTS)
            val playlistDeferred = remotePlaylists.map { playlist ->
                async {
                    val tracks = runCatching {
                        (repo.getPlaylistTracks(playlist.resourceId, PLAYLIST_TRACK_LIMIT, 0) as? BackendResult.Success)
                            ?.data?.tracks
                    }.getOrNull().orEmpty()
                    tracks.map { Candidate(it, AiSearchSource.PLAYLIST, detail = playlist.name) }
                }
            }
            val cloudDeferred = async {
                val tracks = runCatching {
                    (repo.getUserCloud(MAX_CLOUD_TRACKS, 0) as? BackendResult.Success)?.data
                }.getOrNull().orEmpty()
                tracks.map { Candidate(it, AiSearchSource.CLOUD) }
            }
            val all = ArrayList<Candidate>()
            playlistDeferred.forEach { all += it.await() }
            all += cloudDeferred.await()
            all += localCandidates()
            all += cacheCandidates()
            AiSearchScoring.dedupeCandidates(all)
        }

        platformSynchronized(lock) {
            librarySnapshotCache[snapKey] = TimedValue(fresh, currentTimeMillis())
            while (librarySnapshotCache.size > 6) {
                librarySnapshotCache.remove(librarySnapshotCache.keys.first())
            }
        }
        return cloneCandidates(fresh)
    }

    private suspend fun gatherDynamicOnlineCandidates(
        repo: MusicRepository,
        intent: AiSearchIntent,
        matchedStyleTags: List<StyleTag>,
        includeOnline: Boolean,
    ): List<Candidate> = coroutineScope {
        val styleDeferred = matchedStyleTags.map { tag ->
            async {
                val page = runCatching {
                    (repo.getStyleTracks(tag.id, STYLE_TRACK_LIMIT, null) as? BackendResult.Success)?.data
                }.getOrNull()
                page?.tracks.orEmpty().map {
                    Candidate(it, AiSearchSource.STYLE, detail = tag.name, extraTags = linkedSetOf(tag.name))
                }
            }
        }
        val onlineKeyword = intent.searchKeyword.trim()
        val onlineDeferred = if (includeOnline && onlineKeyword.isNotEmpty()) {
            async {
                val tracks = runCatching {
                    (repo.search(onlineKeyword, SearchType.SONG, ONLINE_SEARCH_LIMIT, 0) as? BackendResult.Success)
                        ?.data?.songs
                }.getOrNull().orEmpty()
                tracks.map { Candidate(it, AiSearchSource.ONLINE) }
            }
        } else {
            null
        }
        val list = ArrayList<Candidate>()
        styleDeferred.forEach { list += it.await() }
        if (onlineDeferred != null) list += onlineDeferred.await()
        list
    }

    private fun localCandidates(): List<Candidate> {
        val items = runCatching { AppModel.localMedia.items().value }.getOrNull().orEmpty()
        return items.filter { it.mediaType == MediaType.AUDIO }.mapNotNull { item ->
            val path = item.path.trim()
            if (path.isEmpty()) return@mapNotNull null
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
            Candidate(
                track = track,
                source = AiSearchSource.LOCAL,
                extraTags = linkedSetOfNotNull(genre),
                year = year,
                lyricsSnippet = lyricsSnippet,
            )
        }
    }

    private fun cacheCandidates(): List<Candidate> {
        val entries = runCatching { AppModel.backend.songCache.entries() }.getOrNull().orEmpty()
        return entries.mapNotNull { entry ->
            val mediaId = entry.mediaId?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val track = TrackSummary(
                id = mediaId,
                name = entry.title?.trim()?.takeIf { it.isNotEmpty() } ?: entry.id,
                artist = entry.artist?.trim().orEmpty(),
                album = null,
                coverUrl = null,
                durationMs = 0L,
                originalMediaId = mediaId,
            )
            Candidate(track, AiSearchSource.CACHE)
        }
    }

    private fun enrichCandidatesFromProfiles(candidates: List<Candidate>) {
        val profiles = runCatching { profileStore.snapshot() }.getOrNull().orEmpty()
        if (profiles.isEmpty()) return
        for (candidate in candidates) {
            val profile = profiles[AiIndexKeys.of(candidate.track)] ?: continue
            candidate.profileStyles += profile.styles
            candidate.profileMoods += profile.moods
            candidate.profileScenes += profile.scenes
            if (candidate.language.isNullOrBlank()) candidate.language = profile.language
            if (candidate.era.isNullOrBlank()) candidate.era = profile.era
            if (candidate.profileSummary.isNullOrBlank()) candidate.profileSummary = profile.summary
        }
    }

    // ======================== 向量语义与以歌搜歌（Song-to-Song） ========================

    private suspend fun applySemanticScores(
        candidates: MutableList<Candidate>,
        intent: AiSearchIntent,
        query: String,
        config: AiConfig,
        precomputedQueryVector: FloatArray? = null,
    ): Boolean {
        vectorIndex.requestSync()

        val model = config.effectiveEmbeddingModel()
        val queryText = buildQueryEmbeddingText(query, intent, model)
        val queryVector = precomputedQueryVector?.takeIf { !intent.fromLlm }
            ?: runCatching { embedWithCache(listOf(queryText), config) }.getOrNull()?.firstOrNull()
            ?: precomputedQueryVector
        if (queryVector == null || queryVector.isEmpty()) return false

        // 1) 若存在参考曲目（「类似《夜曲》」），优先取库内参考曲向量做 Song-to-Song 相似召回
        val seedVectors = resolveReferenceTrackVectors(candidates, intent.referenceTracks, config, model)

        fun mergeIndexHits(hits: List<IndexHit>, referenceTrackName: String?) {
            if (hits.isEmpty()) return
            val existingByKey = LinkedHashMap<String, Candidate>()
            candidates.associateByTo(existingByKey) { AiIndexKeys.of(it.track) }
            for (hit in hits) {
                val target = existingByKey[hit.key] ?: Candidate(
                    track = hit.track,
                    source = hit.source,
                    detail = hit.detail,
                    extraTags = hit.tags.toMutableSet(),
                    year = hit.year,
                    language = hit.language,
                    era = hit.era,
                    profileStyles = hit.profileStyles.toMutableSet(),
                    profileMoods = hit.profileMoods.toMutableSet(),
                    profileScenes = hit.profileScenes.toMutableSet(),
                    lyricsSnippet = hit.lyricsSnippet,
                ).also {
                    candidates += it
                    existingByKey[hit.key] = it
                }
                if (hit.similarity > target.semanticSim) {
                    target.semanticSim = hit.similarity.coerceIn(0.0, 1.0)
                }
                if (referenceTrackName != null &&
                    !target.track.name.equals(referenceTrackName, ignoreCase = true)
                ) {
                    target.matchedKeywords += "相似曲目:$referenceTrackName"
                    target.matchedTags += "相似曲目:$referenceTrackName"
                }
                if (target.year == null) target.year = hit.year
                if (target.language == null) target.language = hit.language
                if (target.era == null) target.era = hit.era
                if (target.lyricsSnippet == null) target.lyricsSnippet = hit.lyricsSnippet
                target.profileStyles += hit.profileStyles
                target.profileMoods += hit.profileMoods
                target.profileScenes += hit.profileScenes
            }
        }

        val globalHits = runCatching {
            vectorIndex.nearest(queryVector, minSim = AiSearchScoring.MIN_SIM_THRESHOLD)
        }.getOrDefault(emptyList())
        mergeIndexHits(globalHits, referenceTrackName = null)

        for ((seedName, seedVec) in seedVectors) {
            val s2sHits = runCatching {
                vectorIndex.nearest(seedVec, topK = 50, minSim = AiSearchScoring.MIN_SIM_THRESHOLD)
            }.getOrDefault(emptyList())
            mergeIndexHits(s2sHits, referenceTrackName = seedName)
        }

        // 2) 实时小候选池重排
        val lexicalSorted = candidates.filter { !it.excluded }.sortedWith(
            compareByDescending<Candidate> { it.lexicalScore }
                .thenBy { AiSearchScoring.sourcePriority(it.source) },
        )
        val pool = ArrayList<Candidate>()
        pool += lexicalSorted.filter { it.lexicalScore > 0.0 }.take(EMBED_POOL_MAX)
        if (pool.size < EMBED_POOL_MIN_FILL) {
            val rest = lexicalSorted.filter { it.lexicalScore <= 0.0 }
            val grouped = rest.groupBy { it.source }
            var index = 0
            var added = true
            while (added && pool.size < EMBED_POOL_MIN_FILL) {
                added = false
                for (list in grouped.values) {
                    if (pool.size >= EMBED_POOL_MIN_FILL) break
                    val item = list.getOrNull(index) ?: continue
                    pool += item
                    added = true
                }
                index++
            }
        }

        val usableIndexKeys = runCatching { vectorIndex.usableKeys(queryVector.size) }
            .getOrDefault(emptySet())
        val missing = pool.filter { AiIndexKeys.of(it.track) !in usableIndexKeys }
        if (missing.isNotEmpty()) {
            val texts = missing.map { candidateEmbeddingText(it, model) }
            val vectors = runCatching { embedWithCache(texts, config) }.getOrNull()
            if (vectors != null && vectors.size == missing.size && vectors.none { it.isEmpty() }) {
                missing.forEachIndexed { index, candidate ->
                    val vec = vectors[index]
                    var bestSim = AiVectorMath.dotProduct(queryVector, vec).coerceIn(0.0, 1.0)
                    for ((seedName, seedVec) in seedVectors) {
                        val s2s = AiVectorMath.dotProduct(seedVec, vec).coerceIn(0.0, 1.0)
                        if (s2s > bestSim) {
                            bestSim = s2s
                            if (!candidate.track.name.equals(seedName, ignoreCase = true)) {
                                candidate.matchedKeywords += "相似曲目:$seedName"
                                candidate.matchedTags += "相似曲目:$seedName"
                            }
                        }
                    }
                    if (bestSim > candidate.semanticSim) candidate.semanticSim = bestSim
                }
            }
        }
        return true
    }

    private suspend fun resolveReferenceTrackVectors(
        candidates: List<Candidate>,
        referenceTracks: List<String>,
        config: AiConfig,
        model: String,
    ): List<Pair<String, FloatArray>> {
        if (referenceTracks.isEmpty()) return emptyList()
        val resolved = ArrayList<Pair<String, FloatArray>>()
        val toEmbed = ArrayList<Pair<String, String>>()
        for (ref in referenceTracks.take(2)) {
            val refClean = ref.trim()
            if (refClean.length < 2) continue
            val seedCandidate = candidates.firstOrNull { it.track.name.equals(refClean, ignoreCase = true) }
                ?: candidates.firstOrNull { it.track.name.contains(refClean, ignoreCase = true) }
                ?: continue
            val existingVec = vectorIndex.vectorOf(AiIndexKeys.of(seedCandidate.track))
            if (existingVec != null) {
                resolved += seedCandidate.track.name to existingVec
            } else {
                toEmbed += seedCandidate.track.name to candidateEmbeddingText(seedCandidate, model)
            }
        }
        if (toEmbed.isNotEmpty()) {
            val vecs = runCatching { embedWithCache(toEmbed.map { it.second }, config) }.getOrNull()
            if (vecs != null && vecs.size == toEmbed.size) {
                toEmbed.forEachIndexed { idx, (name, _) ->
                    if (vecs[idx].isNotEmpty()) resolved += name to vecs[idx]
                }
            }
        }
        return resolved
    }

    private suspend fun embedWithCache(texts: List<String>, config: AiConfig): List<FloatArray> {
        val model = config.effectiveEmbeddingModel()
        val dims = config.effectiveEmbeddingDimensions()
        val endpointNamespace = stableHash64("${config.effectiveEmbeddingBaseUri()}|${config.effectiveEmbeddingApiKey()}|dim=$dims")
        val keys = texts.map { "$model|$endpointNamespace|${stableHash64(it)}" }
        val resolved = arrayOfNulls<FloatArray>(texts.size)
        val keyToText = LinkedHashMap<String, String>()
        keys.forEachIndexed { index, key ->
            val cached = platformSynchronized(lock) { embeddingCache[key] }
            if (cached != null) resolved[index] = cached else keyToText[key] = texts[index]
        }
        val fetchedByKey: Map<String, FloatArray> = if (keyToText.isEmpty()) {
            emptyMap()
        } else {
            val resolvedFetched = LinkedHashMap<String, FloatArray>(keyToText.size)
            for (chunk in keyToText.entries.chunked(EMBED_REQUEST_BATCH)) {
                val fetched = embedder(chunk.map { it.value }, config).getOrThrow()
                require(fetched.size == chunk.size) { "向量化响应数量不匹配" }
                val paired = chunk.map { it.key }.zip(fetched.map { AiVectorMath.normalizeL2(it) })
                platformSynchronized(lock) {
                    for ((key, vector) in paired) {
                        embeddingCache.remove(key)
                        embeddingCache[key] = vector
                        while (embeddingCache.size > EMBED_CACHE_MAX) {
                            embeddingCache.remove(embeddingCache.keys.first())
                        }
                    }
                }
                paired.forEach { (key, vector) -> resolvedFetched[key] = vector }
            }
            resolvedFetched
        }
        return keys.mapIndexed { index, key ->
            resolved[index] ?: fetchedByKey[key] ?: throw IllegalStateException("向量化结果缺失")
        }
    }

    private fun buildQueryEmbeddingText(query: String, intent: AiSearchIntent, model: String): String = buildString {
        append(AiDocText.queryPrefix(model))
        append(query)
        if (intent.artists.isNotEmpty()) append(" 歌手: ").append(intent.artists.joinToString(" "))
        if (intent.styles.isNotEmpty()) append(" 风格: ").append(intent.styles.joinToString(" "))
        if (intent.moods.isNotEmpty()) append(" 情绪: ").append(intent.moods.joinToString(" "))
        if (intent.languages.isNotEmpty()) append(" 语种: ").append(intent.languages.joinToString(" "))
        if (intent.eras.isNotEmpty()) append(" 年代: ").append(intent.eras.joinToString(" "))
        if (intent.referenceTracks.isNotEmpty()) append(" 相似曲目: ").append(intent.referenceTracks.joinToString(" "))
        if (intent.keywords.isNotEmpty()) append(" 关键词: ").append(intent.keywords.joinToString(" "))
    }.take(600)

    private fun candidateEmbeddingText(candidate: Candidate, model: String): String = AiDocText.build(
        name = candidate.track.name,
        artist = candidate.track.artist,
        album = candidate.track.album,
        tags = candidate.extraTags,
        context = candidate.detail,
        styles = candidate.profileStyles,
        moods = candidate.profileMoods,
        scenes = candidate.profileScenes,
        language = candidate.language,
        year = candidate.year,
        era = candidate.era,
        lyricsSnippet = candidate.lyricsSnippet,
        summary = candidate.profileSummary,
        model = model,
    )

    private fun linkedSetOfNotNull(vararg values: String?): MutableSet<String> =
        values.filterNotNull().filter { it.isNotBlank() }.toMutableSet()
}
