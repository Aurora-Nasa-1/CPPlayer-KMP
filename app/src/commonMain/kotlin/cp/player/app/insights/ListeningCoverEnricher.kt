package cp.player.app.insights

import cp.player.core.insights.Insights
import cp.player.core.insights.InsightsTrackMeta
import cp.player.core.insights.PlayRecord
import cp.player.core.media.LocalMediaItem
import cp.player.core.media.MediaType
import cp.player.core.model.DownloadStatus
import cp.player.core.model.DownloadTask
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary

/**
 * 听歌历史封面与元数据补齐助手（纯聚合与匹配逻辑，便于单测）。
 *
 * 历史 `PlayRecord` 在早期版本落盘时没有 `coverUrl` / `album` 字段，
 * 导致年度总结只能展示默认音符占位块。这里从既有记录、最近播放、本地曲库、
 * 下载任务与当前活跃音源批量详情中安全回填缺失元数据。
 */
internal object ListeningCoverEnricher {

    const val FETCH_BATCH_SIZE = 50

    data class RemoteLookupTarget(
        val queryMediaId: String,
        val recordMediaIds: List<String>,
    )

    fun toTrackMeta(
        track: TrackSummary,
        brokenCoverUrls: Set<String> = emptySet(),
    ): InsightsTrackMeta? {
        val cover = track.coverUrl?.trim()?.takeIf { it.isNotEmpty() && it !in brokenCoverUrls }
        val meta = InsightsTrackMeta(
            coverUrl = cover,
            album = track.album?.trim()?.takeIf { it.isNotEmpty() },
            albumId = track.albumResourceId?.trim()?.takeIf { it.isNotEmpty() },
            artists = track.artists.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct(),
        )
        return meta.takeIf { it.hasAnyField() }
    }

    fun toLocalFileUri(path: String): String {
        val normalized = path.trim().replace('\\', '/')
        return if (normalized.startsWith("/")) "file://$normalized" else "file:///$normalized"
    }

    fun isLocalFileUriValid(
        uri: String?,
        localFileExists: (String) -> Boolean,
    ): Boolean {
        val trimmed = uri?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (!trimmed.startsWith("file:", ignoreCase = true)) return true
        val rawPath = when {
            trimmed.startsWith("file://", ignoreCase = true) -> trimmed.substring(7)
            else -> trimmed.substring(5)
        }
        val withoutHost = if (rawPath.startsWith("localhost/", ignoreCase = true)) {
            rawPath.substring("localhost".length)
        } else {
            rawPath
        }
        // Windows file:///D:/... → D:/...
        val osPath = if (
            withoutHost.length >= 3 &&
            withoutHost[0] == '/' &&
            withoutHost[2] == ':'
        ) {
            withoutHost.substring(1)
        } else {
            withoutHost
        }
        val decoded = decodePercent(osPath)
        return decoded.isNotBlank() && localFileExists(decoded)
    }

    fun sanitizeMetaCache(
        cache: MutableMap<String, InsightsTrackMeta>,
        localFileExists: (String) -> Boolean,
        brokenCoverUrls: Set<String> = emptySet(),
    ): Boolean {
        if (cache.isEmpty()) return false
        var dirty = false
        val iter = cache.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val meta = entry.value
            val cover = meta.coverUrl
            val coverInvalid = !cover.isNullOrBlank() && (
                cover in brokenCoverUrls || !isLocalFileUriValid(cover, localFileExists)
            )
            if (coverInvalid) {
                val cleaned = meta.copy(coverUrl = null)
                if (cleaned.hasAnyField()) {
                    entry.setValue(cleaned)
                } else {
                    iter.remove()
                }
                dirty = true
            }
        }
        return dirty
    }

    fun mergeMeta(
        target: MutableMap<String, InsightsTrackMeta>,
        incoming: Map<String, InsightsTrackMeta>,
        overwriteCover: Boolean = false,
    ): Boolean {
        if (incoming.isEmpty()) return false
        var changed = false
        for ((mediaId, meta) in incoming) {
            if (!meta.hasAnyField()) continue
            val existing = target[mediaId]
            val merged = existing?.mergeWith(meta, preferOtherCover = overwriteCover) ?: meta
            if (merged != existing) {
                target[mediaId] = merged
                changed = true
            }
        }
        return changed
    }

    fun collectLocalMeta(
        records: List<PlayRecord>,
        recentTracks: List<TrackSummary>,
        localItems: List<LocalMediaItem>,
        downloads: List<DownloadTask>,
        localFileExists: (String) -> Boolean,
        brokenCoverUrls: Set<String> = emptySet(),
    ): Map<String, InsightsTrackMeta> {
        val out = HashMap<String, InsightsTrackMeta>()
        fun usableCover(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (trimmed in brokenCoverUrls) return null
            if (!isLocalFileUriValid(trimmed, localFileExists)) return null
            return trimmed
        }

        // 1. 已有记录本身携带的合法封面/专辑先吸收进共享映射（按时间升序遍历，较新记录的有效封面优先）
        for (r in records) {
            val extracted = Insights.extractTrackMeta(r) ?: continue
            val meta = extracted.copy(coverUrl = usableCover(extracted.coverUrl))
            if (!meta.hasAnyField()) continue
            val existing = out[r.mediaId]
            out[r.mediaId] = existing?.mergeWith(meta, preferOtherCover = true) ?: meta
        }

        // 2. 建索引：最近播放
        val recentById = HashMap<String, InsightsTrackMeta>()
        val recentByProviderRaw = HashMap<Pair<String, String>, InsightsTrackMeta>()
        for (t in recentTracks) {
            val rawMeta = toTrackMeta(t, brokenCoverUrls) ?: continue
            val meta = rawMeta.copy(coverUrl = usableCover(rawMeta.coverUrl))
            if (!meta.hasAnyField()) continue
            recentById[t.id] = recentById[t.id]?.mergeWith(meta) ?: meta
            t.originalMediaId?.takeIf { it.isNotBlank() }?.let { orig ->
                recentById[orig] = recentById[orig]?.mergeWith(meta) ?: meta
            }
            val parsed = CPMediaId.parseOrNull(t.id)
            if (parsed != null && !CPMediaId.isLocal(t.id)) {
                val key = parsed.providerId to parsed.resourceId
                recentByProviderRaw[key] = recentByProviderRaw[key]?.mergeWith(meta) ?: meta
            }
        }

        // 3. 建索引：本地曲库（路径 + originalMediaId + 跨设备同步本地曲的 title/artist 兜底）
        val localByMediaId = HashMap<String, InsightsTrackMeta>()
        val localByTitleArtist = HashMap<Pair<String, String>, InsightsTrackMeta>()
        for (item in localItems) {
            if (item.mediaType != MediaType.AUDIO) continue
            val meta = InsightsTrackMeta(
                coverUrl = usableCover(item.coverUri),
                album = item.album?.trim()?.takeIf { it.isNotEmpty() },
            )
            if (!meta.hasAnyField()) continue
            val localMediaId = "local://audio/${item.path}"
            localByMediaId[localMediaId] = localByMediaId[localMediaId]?.mergeWith(meta) ?: meta
            item.originalMediaId?.takeIf { it.isNotBlank() }?.let { orig ->
                localByMediaId[orig] = localByMediaId[orig]?.mergeWith(meta) ?: meta
            }
            if (!meta.coverUrl.isNullOrBlank()) {
                val titleKey = normalizeKey(item.title)
                val artistKey = normalizeKey(item.artist)
                if (titleKey.isNotEmpty() && artistKey.isNotEmpty()) {
                    val key = titleKey to artistKey
                    if (key !in localByTitleArtist) {
                        localByTitleArtist[key] = meta
                    }
                }
            }
        }

        // 4. 建索引：下载任务（旁车封面优先于远端 URL）
        val downloadById = HashMap<String, InsightsTrackMeta>()
        val downloadByProviderRaw = HashMap<Pair<String, String>, InsightsTrackMeta>()
        for (task in downloads) {
            if (task.mediaType != MediaType.AUDIO) continue
            val sidecarCover = if (
                task.status == DownloadStatus.COMPLETED &&
                !task.localPath.isNullOrBlank() &&
                localFileExists(task.localPath!!)
            ) {
                val basePath = task.localPath!!.substringBeforeLast('.', "")
                if (basePath.isNotBlank()) {
                    when {
                        localFileExists("$basePath.jpg") -> toLocalFileUri("$basePath.jpg")
                        localFileExists("$basePath.png") -> toLocalFileUri("$basePath.png")
                        else -> null
                    }
                } else null
            } else null
            val meta = InsightsTrackMeta(
                coverUrl = usableCover(sidecarCover) ?: usableCover(task.coverUrl),
                album = task.album?.trim()?.takeIf { it.isNotEmpty() },
            )
            if (!meta.hasAnyField()) continue
            downloadById[task.mediaId] = downloadById[task.mediaId]?.mergeWith(meta) ?: meta
            val rawId = CPMediaId.toRawResourceId(task.mediaId)
            if (task.providerId.isNotBlank() && rawId.isNotBlank() && task.providerId != "local") {
                val canonical = CPMediaId(task.providerId, "song", rawId).toString()
                downloadById[canonical] = downloadById[canonical]?.mergeWith(meta) ?: meta
                downloadByProviderRaw[task.providerId to rawId] =
                    downloadByProviderRaw[task.providerId to rawId]?.mergeWith(meta) ?: meta
            }
        }

        // 5. 为缺字段或本地路径已失效的记录匹配可用元数据
        val seenIds = HashSet<String>(records.size)
        for (r in records) {
            if (!seenIds.add(r.mediaId)) continue
            val currentUsableCover = usableCover(r.coverUrl)
            if (currentUsableCover != null && !r.album.isNullOrBlank()) continue

            val parsed = CPMediaId.parseOrNull(r.mediaId)
            val effectiveProvider = parsed?.providerId?.takeIf { it.isNotBlank() } ?: r.provider
            val rawId = parsed?.resourceId ?: CPMediaId.toRawResourceId(r.mediaId)

            var acc = out[r.mediaId]
            fun absorb(candidate: InsightsTrackMeta?) {
                if (candidate == null || !candidate.hasAnyField()) return
                acc = acc?.mergeWith(candidate) ?: candidate
            }

            absorb(recentById[r.mediaId])
            absorb(downloadById[r.mediaId])
            absorb(localByMediaId[r.mediaId])
            if (effectiveProvider.isNotBlank() && effectiveProvider != "local" && rawId.isNotBlank()) {
                absorb(recentByProviderRaw[effectiveProvider to rawId])
                absorb(downloadByProviderRaw[effectiveProvider to rawId])
            }
            if ((acc?.coverUrl.isNullOrBlank()) && r.mediaId.startsWith("local://")) {
                val titleKey = normalizeKey(r.name)
                val artistKey = normalizeKey(r.artist)
                if (titleKey.isNotEmpty() && artistKey.isNotEmpty()) {
                    absorb(localByTitleArtist[titleKey to artistKey])
                }
            }

            acc?.takeIf { it.hasAnyField() }?.let { out[r.mediaId] = it }
        }
        return out
    }

    fun planRemoteLookupTargets(
        records: List<PlayRecord>,
        activeProviderId: String,
        priorityYear: Int?,
        alreadyAttemptedQueryIds: Set<String>,
        localFileExists: (String) -> Boolean = { true },
        brokenCoverUrls: Set<String> = emptySet(),
        forceRefreshMediaIds: Set<String> = emptySet(),
    ): List<RemoteLookupTarget> {
        if (activeProviderId.isBlank() || activeProviderId == "local" || records.isEmpty()) {
            return emptyList()
        }

        val queryToRecordIds = LinkedHashMap<String, LinkedHashSet<String>>()
        val priorityYearMs = HashMap<String, Long>()
        val totalMs = HashMap<String, Long>()
        val latestStartedAt = HashMap<String, Long>()
        var priorityFirstQuery: String? = null
        var priorityFirstAt = Long.MAX_VALUE
        var priorityLastQuery: String? = null
        var priorityLastAt = Long.MIN_VALUE

        for (r in records) {
            val isPriorityYear = priorityYear != null && Insights.yearOf(r.startedAt) == priorityYear
            if (r.mediaId.startsWith("local://")) continue
            val parsed = CPMediaId.parseOrNull(r.mediaId)
            val queryId = when {
                parsed != null -> {
                    if (parsed.providerId != activeProviderId || parsed.resourceId.isBlank()) continue
                    r.mediaId
                }
                r.provider == activeProviderId && r.mediaId.isNotBlank() ->
                    CPMediaId(activeProviderId, "song", r.mediaId).toString()
                else -> continue
            }

            if (isPriorityYear) {
                if (r.startedAt < priorityFirstAt) {
                    priorityFirstAt = r.startedAt
                    priorityFirstQuery = queryId
                }
                if (r.startedAt > priorityLastAt) {
                    priorityLastAt = r.startedAt
                    priorityLastQuery = queryId
                }
            }

            val hasUsableCover = !r.coverUrl.isNullOrBlank() &&
                r.coverUrl !in brokenCoverUrls &&
                isLocalFileUriValid(r.coverUrl, localFileExists)
            if (hasUsableCover && r.mediaId !in forceRefreshMediaIds) continue
            if (queryId in alreadyAttemptedQueryIds) continue

            queryToRecordIds.getOrPut(queryId) { LinkedHashSet() }.add(r.mediaId)
            totalMs[queryId] = (totalMs[queryId] ?: 0L) + r.playedMs
            if (isPriorityYear) {
                priorityYearMs[queryId] = (priorityYearMs[queryId] ?: 0L) + r.playedMs
            }
            val prevLatest = latestStartedAt[queryId] ?: Long.MIN_VALUE
            if (r.startedAt > prevLatest) {
                latestStartedAt[queryId] = r.startedAt
            }
        }

        if (queryToRecordIds.isEmpty()) return emptyList()

        val spotlightQueries = buildSet {
            priorityFirstQuery?.let(::add)
            priorityLastQuery?.let(::add)
        }

        return queryToRecordIds.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, LinkedHashSet<String>>> { it.key in spotlightQueries }
                    .thenByDescending { priorityYearMs[it.key] ?: 0L }
                    .thenByDescending { totalMs[it.key] ?: 0L }
                    .thenByDescending { latestStartedAt[it.key] ?: 0L },
            )
            .map { (queryId, recIds) ->
                RemoteLookupTarget(queryMediaId = queryId, recordMediaIds = recIds.toList())
            }
    }

    fun mapFetchedTracksToRecordMeta(
        targets: List<RemoteLookupTarget>,
        tracks: List<TrackSummary>,
        activeProviderId: String,
        brokenCoverUrls: Set<String> = emptySet(),
    ): Map<String, InsightsTrackMeta> {
        if (targets.isEmpty() || tracks.isEmpty()) return emptyMap()
        val byExactId = HashMap<String, InsightsTrackMeta>(tracks.size)
        val byProviderRaw = HashMap<Pair<String, String>, InsightsTrackMeta>(tracks.size)
        for (track in tracks) {
            val meta = toTrackMeta(track, brokenCoverUrls) ?: continue
            byExactId[track.id] = byExactId[track.id]?.mergeWith(meta) ?: meta
            val parsed = CPMediaId.parseOrNull(track.id)
            val provider = parsed?.providerId?.takeIf { it.isNotBlank() } ?: activeProviderId
            val rawId = parsed?.resourceId ?: CPMediaId.toRawResourceId(track.id)
            if (rawId.isNotBlank()) {
                byProviderRaw[provider to rawId] =
                    byProviderRaw[provider to rawId]?.mergeWith(meta) ?: meta
            }
        }

        val resolved = HashMap<String, InsightsTrackMeta>()
        for (target in targets) {
            val rawId = CPMediaId.toRawResourceId(target.queryMediaId)
            val meta = byExactId[target.queryMediaId]
                ?: byProviderRaw[activeProviderId to rawId]
                ?: continue
            for (recordId in target.recordMediaIds) {
                resolved[recordId] = resolved[recordId]?.mergeWith(meta) ?: meta
            }
        }
        return resolved
    }

    private fun normalizeKey(raw: String?): String =
        raw?.trim()?.lowercase()?.replace(Regex("\\s+"), " ").orEmpty()

    private fun decodePercent(raw: String): String {
        if ('%' !in raw) return raw
        val bytes = ByteArray(raw.length * 3)
        var outLen = 0
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '%' && i + 2 < raw.length) {
                val hi = raw[i + 1].digitToIntOrNull(16)
                val lo = raw[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    bytes[outLen++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            val code = ch.code
            if (code < 0x80) {
                bytes[outLen++] = code.toByte()
            } else {
                val utf8 = ch.toString().encodeToByteArray()
                for (b in utf8) {
                    bytes[outLen++] = b
                }
            }
            i++
        }
        return bytes.decodeToString(0, outLen)
    }
}
