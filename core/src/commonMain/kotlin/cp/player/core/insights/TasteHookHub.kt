package cp.player.core.insights

import cp.player.core.music.CPMediaId
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import cp.player.sdk.ListeningTasteEvent
import cp.player.sdk.ListeningTasteSummary
import cp.player.sdk.PlaybackProgressSnapshot
import cp.player.sdk.RecommendationContext
import cp.player.sdk.TasteEventKind
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Listener registered by provider hosts, AI engines, or analytics modules
 * to receive live playback progress and fine-grained taste events.
 */
interface TasteHookListener {
    fun onPlaybackProgress(providerId: String?, snapshot: PlaybackProgressSnapshot) {}
    fun onTasteEvent(providerId: String?, event: ListeningTasteEvent) {}
}

/**
 * Central in-memory hub for live playback progress, fine-grained listening taste
 * events, rolling taste summaries, and recommendation feedback attribution.
 *
 * Design rules:
 * - Zero disk IO on hot playback paths.
 * - Strict provider scoping: providers only see events and raw track IDs belonging
 *   to their own `providerId`.
 * - Best-effort dispatch: listener errors never disrupt playback.
 */
class TasteHookHub {

    private data class ScopedEvent(
        val providerId: String?,
        val event: ListeningTasteEvent,
    )

    private val lock = Any()
    private val listeners = ArrayList<TasteHookListener>()
    private val recentEvents = ArrayDeque<ScopedEvent>(MAX_RECENT_EVENTS)
    private val recommendationImpressions = LinkedHashMap<String, String>()

    private var latestProgressProvider: String? = null
    private var latestProgress: PlaybackProgressSnapshot? = null

    // Per-provider rolling taste accumulators (kept small and bounded).
    private class ProviderTasteBucket {
        var totalPlays = 0
        var completedPlays = 0
        var skippedPlays = 0
        var replayPlays = 0
        var coverageSum = 0.0
        val artistScores = HashMap<String, Double>()
        val hourCounts = IntArray(HOURS)
        val qualityCounts = HashMap<String, Int>()
        val recentLiked = ArrayDeque<String>()
        val recentDisliked = ArrayDeque<String>()
        val recentSkipped = ArrayDeque<String>()
        val recentCompleted = ArrayDeque<String>()
        var updatedAtMs = 0L

        fun pushUnique(target: ArrayDeque<String>, id: String?, max: Int = MAX_ID_LIST) {
            if (id.isNullOrBlank()) return
            target.remove(id)
            target.addFirst(id)
            while (target.size > max) target.removeLast()
        }

        fun toSummary(): ListeningTasteSummary {
            val count = totalPlays.coerceAtLeast(1)
            val topArtists = artistScores.entries
                .sortedByDescending { it.value }
                .take(10)
                .map { it.key }
            val preferredHours = hourCounts.indices
                .filter { hourCounts[it] > 0 }
                .sortedByDescending { hourCounts[it] }
                .take(4)
            val preferredQuality = qualityCounts.entries
                .maxByOrNull { it.value }
                ?.key
            return ListeningTasteSummary(
                updatedAtMs = updatedAtMs,
                totalPlaysSampled = totalPlays,
                avgCompletionRatio = (coverageSum / count).toFloat().coerceIn(0f, 1f),
                skipRate = (skippedPlays.toFloat() / count).coerceIn(0f, 1f),
                replayRate = (replayPlays.toFloat() / count).coerceIn(0f, 1f),
                topArtists = topArtists,
                recentLikedTrackIds = recentLiked.toList(),
                recentDislikedTrackIds = recentDisliked.toList(),
                recentSkippedTrackIds = recentSkipped.toList(),
                recentCompletedTrackIds = recentCompleted.toList(),
                preferredHours = preferredHours,
                preferredQuality = preferredQuality,
            )
        }
    }

    private val buckets = HashMap<String, ProviderTasteBucket>()

    private val _events = MutableSharedFlow<Pair<String?, ListeningTasteEvent>>(extraBufferCapacity = 64)
    val events: SharedFlow<Pair<String?, ListeningTasteEvent>> = _events.asSharedFlow()

    /** Register a listener; returns an unsubscribe lambda. */
    fun registerListener(listener: TasteHookListener): () -> Unit {
        platformSynchronized(lock) { listeners.add(listener) }
        return { platformSynchronized(lock) { listeners.remove(listener) } }
    }

    /** Publish a throttled live playback progress snapshot. */
    fun publishProgress(providerId: String?, snapshot: PlaybackProgressSnapshot) {
        val scopedListeners: List<TasteHookListener> = platformSynchronized(lock) {
            latestProgressProvider = providerId
            latestProgress = snapshot
            listeners.toList()
        }
        scopedListeners.forEach { listener ->
            runCatching { listener.onPlaybackProgress(providerId, snapshot) }
        }
    }

    /**
     * Record that [mediaId] was surfaced by recommendation [scene] so subsequent
     * playback/skip/like events automatically close the feedback loop.
     */
    fun recordRecommendationImpression(mediaId: String, scene: String) {
        if (mediaId.isBlank() || scene.isBlank()) return
        platformSynchronized(lock) {
            recommendationImpressions[mediaId] = scene
            while (recommendationImpressions.size > MAX_IMPRESSIONS) {
                val oldest = recommendationImpressions.entries.firstOrNull()?.key ?: break
                recommendationImpressions.remove(oldest)
            }
        }
    }

    /** Resolve the recommendation origin associated with [mediaId], if any. */
    fun recommendationOriginOf(mediaId: String?): String? {
        if (mediaId.isNullOrBlank()) return null
        return platformSynchronized(lock) { recommendationImpressions[mediaId] }
    }

    /** Emit a fine-grained listening or interaction taste event. */
    fun emit(
        providerId: String?,
        event: ListeningTasteEvent,
        rawMediaId: String? = null,
    ) {
        val resolvedRecSource = event.recommendationSource
            ?: rawMediaId?.let { recommendationOriginOf(it) }
        val normalizedEvent = if (resolvedRecSource != event.recommendationSource) {
            event.copy(recommendationSource = resolvedRecSource)
        } else {
            event
        }

        val scopedListeners: List<TasteHookListener> = platformSynchronized(lock) {
            recentEvents.addFirst(ScopedEvent(providerId, normalizedEvent))
            while (recentEvents.size > MAX_RECENT_EVENTS) recentEvents.removeLast()
            if (!providerId.isNullOrBlank()) {
                val bucket = buckets.getOrPut(providerId) { ProviderTasteBucket() }
                applyEventToBucket(bucket, normalizedEvent)
            }
            listeners.toList()
        }

        _events.tryEmit(providerId to normalizedEvent)

        scopedListeners.forEach { listener ->
            runCatching { listener.onTasteEvent(providerId, normalizedEvent) }
        }

        // Automatically trigger closed-loop recommendation feedback for attributed events.
        if (!resolvedRecSource.isNullOrBlank() && normalizedEvent.kind in FEEDBACK_EVENT_KINDS) {
            val feedbackCtx = RecommendationContext(
                scene = resolvedRecSource,
                seedTrackId = normalizedEvent.trackId,
                currentProgress = if (!providerId.isNullOrBlank()) currentProgressFor(providerId) else null,
                tasteSummary = if (!providerId.isNullOrBlank()) tasteSummaryFor(providerId) else null,
                timestampMs = normalizedEvent.timestampMs,
            )
            RecommendationHookRegistry.shared.notifyFeedback(providerId, feedbackCtx, normalizedEvent)
        }
    }

    /** Warm rolling per-provider taste summaries from persisted [PlayRecord] history. */
    fun seedFromRecords(records: List<PlayRecord>, maxPerProvider: Int = 300) {
        if (records.isEmpty()) return
        val recent = if (records.size > maxPerProvider * 4) records.takeLast(maxPerProvider * 4) else records
        platformSynchronized(lock) {
            recent.groupBy { it.provider }.forEach { (providerId, providerRecords) ->
                if (providerId.isBlank()) return@forEach
                val bucket = ProviderTasteBucket()
                val slice = if (providerRecords.size > maxPerProvider) {
                    providerRecords.takeLast(maxPerProvider)
                } else {
                    providerRecords
                }
                for (r in slice) {
                    val rawTrackId = CPMediaId.toRawResourceId(r.mediaId)
                    val score = Insights.tasteScoreOf(r).toDouble()
                    bucket.totalPlays += 1
                    if (r.completed || r.wasNaturalEnd) {
                        bucket.completedPlays += 1
                        bucket.pushUnique(bucket.recentCompleted, rawTrackId)
                    }
                    if (r.skipped) {
                        bucket.skippedPlays += 1
                        bucket.pushUnique(bucket.recentSkipped, rawTrackId)
                    }
                    if (r.loopRestartCount > 0 || r.seekBackwardCount > 0) {
                        bucket.replayPlays += 1
                    }
                    val cov = r.coverageRatio.takeIf { it > 0f }
                        ?: if (r.durationMs > 0L) (r.playedMs.toFloat() / r.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                    bucket.coverageSum += cov.toDouble()
                    Insights.effectiveArtists(r).forEach { artist ->
                        bucket.artistScores[artist] = (bucket.artistScores[artist] ?: 0.0) + (score + 0.35)
                    }
                    bucket.hourCounts[Insights.hourOf(r.startedAt).coerceIn(0, HOURS - 1)] += 1
                    r.qualityLabel?.takeIf { it.isNotBlank() }?.let { q ->
                        bucket.qualityCounts[q] = (bucket.qualityCounts[q] ?: 0) + 1
                    }
                    if (r.likedDuringPlay) bucket.pushUnique(bucket.recentLiked, rawTrackId)
                    if (r.dislikedDuringPlay) bucket.pushUnique(bucket.recentDisliked, rawTrackId)
                    if (r.startedAt > bucket.updatedAtMs) bucket.updatedAtMs = r.startedAt
                }
                buckets[providerId] = bucket
            }
        }
    }

    /** Current playback progress strictly scoped to [providerId]. */
    fun currentProgressFor(providerId: String): PlaybackProgressSnapshot? = platformSynchronized(lock) {
        if (latestProgressProvider == providerId) latestProgress else null
    }

    /** Rolling taste summary strictly scoped to [providerId]. */
    fun tasteSummaryFor(providerId: String): ListeningTasteSummary = platformSynchronized(lock) {
        buckets[providerId]?.toSummary() ?: ListeningTasteSummary(updatedAtMs = currentTimeMillis())
    }

    /** Recent taste events strictly scoped to [providerId]. */
    fun recentEventsFor(providerId: String, limit: Int = 50): List<ListeningTasteEvent> {
        val safeLimit = limit.coerceIn(1, MAX_RECENT_EVENTS)
        return platformSynchronized(lock) {
            recentEvents.asSequence()
                .filter { it.providerId == providerId }
                .take(safeLimit)
                .map { it.event }
                .toList()
        }
    }

    fun clear() {
        platformSynchronized(lock) {
            recentEvents.clear()
            recommendationImpressions.clear()
            buckets.clear()
            latestProgress = null
            latestProgressProvider = null
        }
    }

    private fun applyEventToBucket(bucket: ProviderTasteBucket, event: ListeningTasteEvent) {
        bucket.updatedAtMs = maxOf(bucket.updatedAtMs, event.timestampMs)
        when (event.kind) {
            TasteEventKind.FAVORITED -> {
                bucket.pushUnique(bucket.recentLiked, event.trackId)
                bucket.recentDisliked.remove(event.trackId)
                event.artist?.takeIf { it.isNotBlank() }?.let {
                    bucket.artistScores[it] = (bucket.artistScores[it] ?: 0.0) + 1.5
                }
            }
            TasteEventKind.UNFAVORITED -> {
                bucket.recentLiked.remove(event.trackId)
            }
            TasteEventKind.DISLIKED -> {
                bucket.pushUnique(bucket.recentDisliked, event.trackId)
                bucket.recentLiked.remove(event.trackId)
                event.artist?.takeIf { it.isNotBlank() }?.let {
                    bucket.artistScores[it] = (bucket.artistScores[it] ?: 0.0) - 1.5
                }
            }
            TasteEventKind.ADDED_TO_PLAYLIST -> {
                event.artist?.takeIf { it.isNotBlank() }?.let {
                    bucket.artistScores[it] = (bucket.artistScores[it] ?: 0.0) + 0.8
                }
            }
            TasteEventKind.LOOP_RESTARTED -> {
                bucket.replayPlays += 1
                event.artist?.takeIf { it.isNotBlank() }?.let {
                    bucket.artistScores[it] = (bucket.artistScores[it] ?: 0.0) + 0.5
                }
            }
            TasteEventKind.SEEK_BACKWARD -> {
                event.artist?.takeIf { it.isNotBlank() }?.let {
                    bucket.artistScores[it] = (bucket.artistScores[it] ?: 0.0) + 0.25
                }
            }
            TasteEventKind.TRACK_ENDED -> {
                bucket.totalPlays += 1
                bucket.coverageSum += event.coverageRatio.coerceIn(0f, 1f).toDouble()
                if (event.completionReason == "natural_end" || event.coverageRatio >= COMPLETE_RATIO.toFloat()) {
                    bucket.completedPlays += 1
                    bucket.pushUnique(bucket.recentCompleted, event.trackId)
                } else if (event.coverageRatio > 0f && event.coverageRatio < SKIP_RATIO.toFloat()) {
                    bucket.skippedPlays += 1
                    bucket.pushUnique(bucket.recentSkipped, event.trackId)
                }
                if (event.loopRestartCount > 0 || event.seekBackwardCount > 0) {
                    bucket.replayPlays += 1
                }
                val names = event.artists.ifEmpty {
                    event.artist?.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
                }
                names.forEach { name ->
                    bucket.artistScores[name] = (bucket.artistScores[name] ?: 0.0) + (event.tasteScore + 0.35)
                }
                bucket.hourCounts[Insights.hourOf(event.timestampMs).coerceIn(0, HOURS - 1)] += 1
                event.qualityLabel?.takeIf { it.isNotBlank() }?.let { q ->
                    bucket.qualityCounts[q] = (bucket.qualityCounts[q] ?: 0) + 1
                }
            }
            TasteEventKind.QUALITY_CHANGED -> {
                event.qualityLabel?.takeIf { it.isNotBlank() }?.let { q ->
                    bucket.qualityCounts[q] = (bucket.qualityCounts[q] ?: 0) + 1
                }
            }
            else -> Unit
        }
    }

    companion object {
        val shared: TasteHookHub = TasteHookHub()

        private const val MAX_RECENT_EVENTS = 250
        private const val MAX_IMPRESSIONS = 500
        private const val MAX_ID_LIST = 40

        private val FEEDBACK_EVENT_KINDS = setOf(
            TasteEventKind.TRACK_STARTED,
            TasteEventKind.TRACK_COMPLETED,
            TasteEventKind.TRACK_SKIPPED,
            TasteEventKind.TRACK_ENDED,
            TasteEventKind.FAVORITED,
            TasteEventKind.UNFAVORITED,
            TasteEventKind.DISLIKED,
            TasteEventKind.ADDED_TO_PLAYLIST,
            TasteEventKind.LOOP_RESTARTED,
            TasteEventKind.RECOMMENDATION_CLICKED,
            TasteEventKind.RECOMMENDATION_SKIPPED,
        )
    }
}
