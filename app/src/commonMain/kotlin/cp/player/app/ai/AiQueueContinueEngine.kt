package cp.player.app.ai

import cp.player.app.AppModel
import cp.player.core.BackendResult
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.media.MediaType
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 「接着听」候选曲目来源。 */
enum class ContinueCandidateSource {
    SIMILAR,
    DAILY,
    PLAYLIST,
    RECENT,
    LOCAL,
    CACHE,
}

/** 一条参与「接着听」排序的候选曲目。 */
data class ContinueCandidate(
    val track: TrackSummary,
    val mediaId: String,
    val source: ContinueCandidateSource,
    val detail: String? = null,
    val score: Double = 0.0,
    val profileCue: String? = null,
)

/** 种子曲目摘要（来自当前播放、队列尾段或最近播放）。 */
data class ContinueSeed(
    val mediaId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val profileCue: String? = null,
)

/** 一次「接着听」续播生成结果。 */
data class AiQueueContinueResult(
    val tracks: List<TrackSummary> = emptyList(),
    val mediaIds: List<String> = emptyList(),
    val usedLlm: Boolean = false,
    val reason: String? = null,
)

/**
 * AI 队列「接着听」智能续播引擎。
 *
 * 从当前播放队列与近期听歌记录提炼种子，并行收集真实可播候选曲目（相似歌曲、日推、我的歌单、
 * 最近播放、本地音乐与播放缓存），绝不编造曲目：
 * - 若已配置 AI 大模型：请求模型从真实候选中挑出最顺滑续接的曲目并附一句简短主题说明；
 * - 若未配置或模型超时/失败：自动降级为基于来源权重、歌手关联与多样性控制的本地排序。
 */
class AiQueueContinueEngine {

    companion object {
        val shared: AiQueueContinueEngine by lazy { AiQueueContinueEngine() }

        const val DEFAULT_BATCH_SIZE = 5
        private const val MAX_SEEDS_FOR_SIMILAR = 2
        private const val MAX_PLAYLISTS = 3
        private const val PLAYLIST_TRACK_LIMIT = 40
        private const val MAX_LLM_CANDIDATES = 40
        private const val LLM_TIMEOUT_MS = 14_000L

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private val QUEUE_CONTINUE_SCHEMA: JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("picks", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "integer") })
                })
                put("reason", buildJsonObject { put("type", "string") })
            })
            put("required", buildJsonArray {
                add(JsonPrimitive("picks"))
                add(JsonPrimitive("reason"))
            })
            put("additionalProperties", false)
        }

        /** 判断当前播放状态是否满足自动「接着听」触发条件。 */
        fun shouldAutoContinue(
            state: PlaybackUiState,
            config: AiConfig,
            isInListenTogetherRoom: Boolean = false,
        ): Boolean {
            if (!config.isFeatureEnabled(AiFeatureId.QUEUE_CONTINUE) || !config.queueContinueAuto) {
                return false
            }
            if (isInListenTogetherRoom) return false
            if (state.queue.isEmpty() || state.currentIndex !in state.queue.indices) return false
            if (!state.isPlaying) return false
            if (state.repeatMode != RepeatMode.OFF) return false
            val src = state.sourceId
            if (src == "personal_fm" || src?.startsWith("personal_fm:") == true) return false
            return if (state.shuffleEnabled) {
                state.queue.size <= 1
            } else {
                state.currentIndex >= state.queue.lastIndex
            }
        }

        /** 构造去重排除集（同时覆盖完整 mediaId 与裸资源 ID，防止同一首歌重复入队）。 */
        fun buildExcludedIds(
            queue: List<QueueItem>,
            currentTrack: TrackSummary? = null,
        ): Set<String> {
            val out = HashSet<String>(queue.size * 2 + 4)
            fun addKey(raw: String?) {
                val id = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return
                out += id
                val res = CPMediaId.toRawResourceId(id)
                if (res.isNotEmpty()) out += res
            }
            queue.forEach { addKey(it.mediaId) }
            addKey(currentTrack?.id)
            addKey(currentTrack?.originalMediaId)
            return out
        }

        /** 从当前曲目、队列尾段与最近播放中提炼续播种子。 */
        fun buildContinuationSeeds(
            queue: List<QueueItem>,
            currentIndex: Int,
            currentTrack: TrackSummary?,
            recentTracks: List<TrackSummary>,
        ): List<ContinueSeed> {
            val seeds = ArrayList<ContinueSeed>()
            val seen = HashSet<String>()

            fun push(mediaId: String, title: String, artist: String, album: String?) {
                val key = CPMediaId.toRawResourceId(mediaId).ifBlank { mediaId }
                if (key.isBlank() || !seen.add(key)) return
                seeds += ContinueSeed(
                    mediaId = mediaId,
                    title = title.ifBlank { mediaId },
                    artist = artist,
                    album = album,
                )
            }

            if (currentTrack != null) {
                push(currentTrack.id, currentTrack.name, currentTrack.artist, currentTrack.album)
            }
            if (queue.isNotEmpty()) {
                val anchor = if (currentIndex in queue.indices) currentIndex else queue.lastIndex
                for (i in anchor downTo maxOf(0, anchor - 3)) {
                    val item = queue[i]
                    push(item.mediaId, item.title, item.artist, item.album)
                }
                for (i in queue.lastIndex downTo maxOf(0, queue.lastIndex - 2)) {
                    val item = queue[i]
                    push(item.mediaId, item.title, item.artist, item.album)
                }
            }
            for (track in recentTracks.take(4)) {
                push(track.id, track.name, track.artist, track.album)
            }
            return seeds.take(6)
        }

        /** 本地启发式打分与多样性重排（可叠加向量库相似度，无模型配置或失败时的降级与预排策略）。 */
        fun scoreAndOrderFallback(
            candidates: List<ContinueCandidate>,
            seeds: List<ContinueSeed>,
            limit: Int,
            vectorSimilarities: Map<String, Double> = emptyMap(),
        ): List<ContinueCandidate> {
            if (candidates.isEmpty() || limit <= 0) return emptyList()
            val seedArtists = seeds
                .flatMap { splitArtists(it.artist) }
                .map { it.lowercase() }
                .toSet()
            val seedAlbums = seeds
                .mapNotNull { it.album?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }
                .toSet()
            val primaryArtist = seeds.firstOrNull()?.artist?.trim()?.lowercase().orEmpty()

            val scored = candidates.mapIndexed { idx, candidate ->
                val base = sourceWeight(candidate.source)
                val artistTokens = splitArtists(candidate.track.artist).map { it.lowercase() }
                val artistMatch = artistTokens.any { it in seedArtists }
                val albumMatch = candidate.track.album?.trim()?.lowercase()?.let { it in seedAlbums } == true
                val isExactPrimaryArtist = primaryArtist.isNotEmpty() &&
                    candidate.track.artist.trim().lowercase() == primaryArtist

                var bonus = 0.0
                if (artistMatch) bonus += 0.9
                if (albumMatch) bonus += 0.35
                // 避免连续全挑当前歌手：保留关联度的同时给同脉络其他艺人更高优先
                if (isExactPrimaryArtist && candidate.source != ContinueCandidateSource.SIMILAR) {
                    bonus -= 0.25
                }
                val vecSim = vectorSimilarities[AiIndexKeys.of(candidate.track)] ?: 0.0
                if (vecSim > 0.0) {
                    bonus += vecSim.coerceIn(0.0, 1.0) * 1.4
                }
                // 轻微保留原顺序稳定性
                val orderJitter = (candidates.size - idx).toDouble() / (candidates.size * 100.0)
                candidate.copy(score = base + bonus + orderJitter)
            }.sortedByDescending { it.score }

            // 贪心多样性选择：同一歌手单批最多占 2 首（不足时再补齐）
            val picked = ArrayList<ContinueCandidate>(limit)
            val deferred = ArrayList<ContinueCandidate>()
            val artistCounts = HashMap<String, Int>()
            for (item in scored) {
                if (picked.size >= limit) break
                val artistKey = item.track.artist.trim().lowercase()
                val count = if (artistKey.isEmpty()) 0 else (artistCounts[artistKey] ?: 0)
                if (count < 2) {
                    picked += item
                    if (artistKey.isNotEmpty()) artistCounts[artistKey] = count + 1
                } else {
                    deferred += item
                }
            }
            for (item in deferred) {
                if (picked.size >= limit) break
                picked += item
            }
            return picked
        }

        /** 解析大模型返回的 JSON 选曲下标与一句话续播主题（自动剥离 `<think>` 块与代码块）。 */
        fun parseLlmPickResponse(raw: String, candidateCount: Int): Pair<List<Int>, String?> {
            if (candidateCount <= 0) return emptyList<Int>() to null
            val cleaned = stripJsonFence(AiConfigManager.stripThinkingTags(raw))
            val parsed = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull()
                ?: return emptyList<Int>() to null

            val picksArray = parsed["picks"]?.let { el ->
                runCatching { el.jsonArray }.getOrNull()
            }
            val picks = LinkedHashSet<Int>()
            picksArray?.forEach { elem ->
                val idx = (elem as? JsonPrimitive)?.intOrNull
                if (idx != null && idx in 0 until candidateCount) {
                    picks += idx
                }
            }
            val reason = (parsed["reason"] as? JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.take(36)
            return picks.toList() to reason
        }

        internal fun buildPrompt(
            seeds: List<ContinueSeed>,
            candidates: List<ContinueCandidate>,
            targetCount: Int,
        ): String = buildString {
            appendLine("当前听歌脉络（按最近优先）：")
            seeds.forEachIndexed { idx, seed ->
                append(idx + 1).append(". ").append(seed.title)
                if (seed.artist.isNotBlank()) append(" - ").append(seed.artist)
                val meta = listOfNotNull(
                    seed.album?.takeIf { it.isNotBlank() }?.let { "专辑：$it" },
                    seed.profileCue?.takeIf { it.isNotBlank() },
                )
                if (meta.isNotEmpty()) append("（").append(meta.joinToString(" · ")).append("）")
                appendLine()
            }
            appendLine()
            appendLine("可续播候选曲目列表（只能从以下编号中选择，最多选 $targetCount 首）：")
            candidates.forEachIndexed { idx, c ->
                append("[").append(idx).append("] ").append(c.track.name)
                if (c.track.artist.isNotBlank()) append(" - ").append(c.track.artist)
                val tag = c.detail?.takeIf { it.isNotBlank() } ?: sourceLabel(c.source)
                val meta = listOfNotNull(tag, c.profileCue?.takeIf { it.isNotBlank() })
                append("（").append(meta.joinToString(" · ")).append("）")
                appendLine()
            }
            appendLine()
            append("请严格返回 JSON：{\"picks\":[编号数组],\"reason\":\"不超过18字的续播主题\"}")
        }

        private fun stripJsonFence(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val firstNewline = trimmed.indexOf('\n')
            if (firstNewline < 0) return trimmed
            val body = trimmed.substring(firstNewline + 1)
            val endFence = body.lastIndexOf("```")
            return (if (endFence >= 0) body.substring(0, endFence) else body).trim()
        }

        private fun sourceWeight(source: ContinueCandidateSource): Double = when (source) {
            ContinueCandidateSource.SIMILAR -> 3.0
            ContinueCandidateSource.DAILY -> 2.1
            ContinueCandidateSource.PLAYLIST -> 1.8
            ContinueCandidateSource.LOCAL -> 1.5
            ContinueCandidateSource.RECENT -> 1.3
            ContinueCandidateSource.CACHE -> 1.1
        }

        private fun sourcePriority(source: ContinueCandidateSource): Int = when (source) {
            ContinueCandidateSource.SIMILAR -> 0
            ContinueCandidateSource.DAILY -> 1
            ContinueCandidateSource.PLAYLIST -> 2
            ContinueCandidateSource.LOCAL -> 3
            ContinueCandidateSource.RECENT -> 4
            ContinueCandidateSource.CACHE -> 5
        }

        private fun sourceLabel(source: ContinueCandidateSource): String = when (source) {
            ContinueCandidateSource.SIMILAR -> "相似"
            ContinueCandidateSource.DAILY -> "推荐"
            ContinueCandidateSource.PLAYLIST -> "歌单"
            ContinueCandidateSource.RECENT -> "最近"
            ContinueCandidateSource.LOCAL -> "本地"
            ContinueCandidateSource.CACHE -> "缓存"
        }

        private fun splitArtists(raw: String): List<String> =
            raw.split('/', '、', ',', '&')
                .map { it.trim() }
                .filter { it.length >= 2 }
    }

    /**
     * 为当前播放上下文生成「接着听」续播曲目列表。
     */
    suspend fun generateContinuation(
        queue: List<QueueItem>,
        currentIndex: Int,
        currentTrack: TrackSummary?,
        config: AiConfig = AiConfigManager.instance.currentConfig,
        targetCount: Int = DEFAULT_BATCH_SIZE,
    ): AiQueueContinueResult = withContext(PlatformDispatchers.IO) {
        val recent = AppModel.recentTracksFlow.value
        val seeds = buildContinuationSeeds(queue, currentIndex, currentTrack, recent)
        val excluded = buildExcludedIds(queue, currentTrack)
        generateFromSeeds(
            rawSeeds = seeds,
            excludedIds = excluded,
            recentTracks = recent,
            systemPrompt = "你是音乐播放队列的智能续播 DJ。只能从给定编号中挑选最适合接着听的曲目，兼顾曲风衔接与听感流畅，禁止编造编号外歌曲。",
            debugFeature = "队列接着听",
            featureId = AiFeatureId.QUEUE_CONTINUE,
            config = config,
            targetCount = targetCount,
        )
    }

    /**
     * 复用同一套真实曲库候选采集、向量相似度与多样性排序链路，
     * 为「年度跨年续章歌单」等自定义种子场景生成可播曲目列表。
     */
    suspend fun generateFromSeeds(
        rawSeeds: List<ContinueSeed>,
        excludedIds: Set<String> = emptySet(),
        recentTracks: List<TrackSummary> = AppModel.recentTracksFlow.value,
        systemPrompt: String,
        debugFeature: String,
        featureId: AiFeatureId = AiFeatureId.QUEUE_CONTINUE,
        config: AiConfig = AiConfigManager.instance.currentConfig,
        targetCount: Int = DEFAULT_BATCH_SIZE,
        fallbackExcludedIfTooFew: Boolean = false,
    ): AiQueueContinueResult = withContext(PlatformDispatchers.IO) {
        if (rawSeeds.isEmpty()) return@withContext AiQueueContinueResult()
        val seeds = enrichSeeds(rawSeeds)
        var gathered = enrichCandidates(gatherCandidates(seeds, excludedIds, recentTracks))
        if (gathered.size < 5 && fallbackExcludedIfTooFew && excludedIds.isNotEmpty()) {
            gathered = enrichCandidates(gatherCandidates(seeds, emptySet(), recentTracks))
        }
        if (gathered.isEmpty()) {
            return@withContext AiQueueContinueResult()
        }

        val vectorSims = computeSeedVectorSimilarities(seeds, gathered)
        val fallbackOrdered = scoreAndOrderFallback(gathered, seeds, gathered.size, vectorSims)
        val llmPool = fallbackOrdered.take(MAX_LLM_CANDIDATES)
        val llmReady = config.isFeatureReady(featureId)

        if (llmReady && llmPool.size >= 2) {
            val prompt = buildPrompt(seeds, llmPool, targetCount)
            val rawResponse = withTimeoutOrNull(LLM_TIMEOUT_MS) {
                AiConfigManager.instance.requestTextChat(
                    prompt = prompt,
                    systemPrompt = systemPrompt,
                    modelOverride = config.effectiveModelFor(featureId),
                    temperatureOverride = 0.5f,
                    jsonMode = true,
                    jsonSchema = QUEUE_CONTINUE_SCHEMA,
                    schemaName = "queue_continue_picks",
                    timeoutMs = LLM_TIMEOUT_MS,
                    debugFeature = debugFeature,
                    config = config,
                ).getOrNull()
            }
            if (!rawResponse.isNullOrBlank()) {
                val (pickedIndices, reason) = parseLlmPickResponse(rawResponse, llmPool.size)
                if (pickedIndices.isNotEmpty()) {
                    val chosen = LinkedHashMap<String, ContinueCandidate>()
                    for (idx in pickedIndices) {
                        val candidate = llmPool[idx]
                        chosen[candidate.mediaId] = candidate
                        if (chosen.size >= targetCount) break
                    }
                    // 若模型选不足 targetCount，用本地排序补齐
                    for (candidate in fallbackOrdered) {
                        if (chosen.size >= targetCount) break
                        if (!chosen.containsKey(candidate.mediaId)) {
                            chosen[candidate.mediaId] = candidate
                        }
                    }
                    val finalList = chosen.values.toList()
                    return@withContext AiQueueContinueResult(
                        tracks = finalList.map { it.track },
                        mediaIds = finalList.map { it.mediaId },
                        usedLlm = true,
                        reason = reason,
                    )
                }
            }
        }

        val picked = fallbackOrdered.take(targetCount)
        AiQueueContinueResult(
            tracks = picked.map { it.track },
            mediaIds = picked.map { it.mediaId },
            usedLlm = false,
            reason = null,
        )
    }

    private suspend fun gatherCandidates(
        seeds: List<ContinueSeed>,
        excluded: Set<String>,
        recentTracks: List<TrackSummary>,
    ): List<ContinueCandidate> = coroutineScope {
        val repo = AppModel.musicRepository
        val activeProvider = AppModel.activeProviderId()

        val remoteSeeds = seeds
            .filter { !CPMediaId.isLocal(it.mediaId) }
            .take(MAX_SEEDS_FOR_SIMILAR)

        val similarDeferred = remoteSeeds.map { seed ->
            async {
                val tracks = runCatching {
                    (repo.getSimilarSongs(seed.mediaId) as? BackendResult.Success)?.data
                }.getOrNull().orEmpty()
                tracks.map { it to ContinueCandidateSource.SIMILAR to "相似 · ${seed.title}" }
            }
        }

        val dailyDeferred = async {
            val tracks = runCatching {
                (repo.getRecommendedSongs() as? BackendResult.Success)?.data
            }.getOrNull().orEmpty()
            tracks.map { it to ContinueCandidateSource.DAILY to "每日推荐" }
        }

        val playlistsDeferred = async {
            val playlists = runCatching {
                (repo.getCurrentUserPlaylists() as? BackendResult.Success)?.data
            }.getOrNull().orEmpty().filter { it.isRemote }.take(MAX_PLAYLISTS)
            if (playlists.isEmpty()) return@async emptyList()
            coroutineScope {
                playlists.map { pl ->
                    async {
                        val tracks = runCatching {
                            (repo.getPlaylistTracks(pl.resourceId, PLAYLIST_TRACK_LIMIT, 0) as? BackendResult.Success)
                                ?.data?.tracks
                        }.getOrNull().orEmpty()
                        tracks.map { it to ContinueCandidateSource.PLAYLIST to pl.name }
                    }
                }.flatMap { it.await() }
            }
        }

        val rawCandidates = ArrayList<Triple<TrackSummary, ContinueCandidateSource, String?>>()
        similarDeferred.forEach { d ->
            d.await().forEach { (pair, detail) ->
                rawCandidates += Triple(pair.first, pair.second, detail)
            }
        }
        dailyDeferred.await().forEach { (pair, detail) ->
            rawCandidates += Triple(pair.first, pair.second, detail)
        }
        playlistsDeferred.await().forEach { (trackSource, detail) ->
            rawCandidates += Triple(trackSource.first, trackSource.second, detail)
        }

        recentTracks.take(30).forEach { track ->
            rawCandidates += Triple(track, ContinueCandidateSource.RECENT, null)
        }
        localAudioTracks().take(60).forEach { track ->
            rawCandidates += Triple(track, ContinueCandidateSource.LOCAL, null)
        }
        cachedAudioTracks().take(40).forEach { track ->
            rawCandidates += Triple(track, ContinueCandidateSource.CACHE, null)
        }

        val deduped = LinkedHashMap<String, ContinueCandidate>()
        for ((track, source, detail) in rawCandidates) {
            if (track.id.isBlank()) continue
            val mediaId = AppModel.toMediaId(track.id, activeProvider)
            val rawId = CPMediaId.toRawResourceId(mediaId)
            val origId = track.originalMediaId?.takeIf { it.isNotBlank() }
            val origRawId = origId?.let(CPMediaId::toRawResourceId)
            if (mediaId in excluded || rawId in excluded ||
                (origId != null && origId in excluded) ||
                (origRawId != null && origRawId in excluded)
            ) {
                continue
            }
            val dedupeKey = origRawId?.ifBlank { null } ?: rawId.ifBlank { mediaId }
            val existing = deduped[dedupeKey]
            if (existing == null || sourcePriority(source) < sourcePriority(existing.source)) {
                deduped[dedupeKey] = ContinueCandidate(
                    track = track,
                    mediaId = mediaId,
                    source = source,
                    detail = detail,
                )
            }
        }
        deduped.values.toList()
    }

    private fun enrichSeeds(seeds: List<ContinueSeed>): List<ContinueSeed> {
        val store = SongProfileStore.shared
        return seeds.map { seed ->
            val rawKey = CPMediaId.toRawResourceId(seed.mediaId).ifBlank { seed.mediaId }
            val cue = store.formatCompactCue(seed.mediaId) ?: store.formatCompactCue(rawKey)
            if (cue != null) seed.copy(profileCue = cue) else seed
        }
    }

    private fun enrichCandidates(candidates: List<ContinueCandidate>): List<ContinueCandidate> {
        val store = SongProfileStore.shared
        return candidates.map { c ->
            val key = AiIndexKeys.of(c.track)
            val cue = store.formatCompactCue(key) ?: store.formatCompactCue(c.mediaId)
            if (cue != null) c.copy(profileCue = cue) else c
        }
    }

    private fun computeSeedVectorSimilarities(
        seeds: List<ContinueSeed>,
        candidates: List<ContinueCandidate>,
    ): Map<String, Double> {
        val index = LibraryVectorIndex.shared
        if (index.size() == 0) return emptyMap()
        val seedVectors = seeds.take(3).mapNotNull { seed ->
            val rawKey = CPMediaId.toRawResourceId(seed.mediaId).ifBlank { seed.mediaId }
            index.vectorOf(seed.mediaId) ?: index.vectorOf(rawKey)
        }
        if (seedVectors.isEmpty()) return emptyMap()
        val result = HashMap<String, Double>()
        for (c in candidates) {
            val key = AiIndexKeys.of(c.track)
            val candVec = index.vectorOf(key) ?: index.vectorOf(c.mediaId) ?: continue
            var maxSim = 0.0
            for (sv in seedVectors) {
                val s = AiVectorMath.dotProduct(sv, candVec)
                if (s > maxSim) maxSim = s
            }
            if (maxSim > 0.0) result[key] = maxSim
        }
        return result
    }

    private fun localAudioTracks(): List<TrackSummary> {
        val items = runCatching { AppModel.localMedia.items().value }.getOrNull().orEmpty()
        return items.filter { it.mediaType == MediaType.AUDIO }.mapNotNull { item ->
            val path = item.path.trim()
            if (path.isEmpty()) return@mapNotNull null
            TrackSummary(
                id = "local://audio/$path",
                name = item.title.ifBlank { path.substringAfterLast('/') },
                artist = item.artist.orEmpty(),
                album = item.album,
                coverUrl = item.coverUri,
                durationMs = item.durationMs,
                originalMediaId = item.originalMediaId,
            )
        }
    }

    private fun cachedAudioTracks(): List<TrackSummary> {
        val entries = runCatching { AppModel.backend.songCache.entries() }.getOrNull().orEmpty()
        return entries.mapNotNull { entry ->
            val mediaId = entry.mediaId?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            TrackSummary(
                id = mediaId,
                name = entry.title?.trim()?.takeIf { it.isNotEmpty() } ?: entry.id,
                artist = entry.artist?.trim().orEmpty(),
                album = null,
                coverUrl = null,
                durationMs = 0L,
                originalMediaId = mediaId,
            )
        }
    }
}
