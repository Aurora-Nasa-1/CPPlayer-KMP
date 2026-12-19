package cp.player.core.insights

import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import cp.player.sdk.ListeningTasteEvent
import cp.player.sdk.RecommendationContext
import cp.player.sdk.TasteEventKind

/**
 * Extensible recommendation pipeline hook.
 *
 * Implementations can enrich the [RecommendationContext] before calling a provider,
 * re-rank/filter returned candidates, and observe closed-loop listener feedback.
 */
interface RecommendationHook {
    val id: String
    fun beforeRecommend(context: RecommendationContext): RecommendationContext = context
    fun afterRecommend(context: RecommendationContext, candidates: List<TrackSummary>): List<TrackSummary> = candidates
    fun onFeedback(providerId: String?, context: RecommendationContext, event: ListeningTasteEvent) {}
}

/**
 * Default built-in hook that injects live taste signals (preferred artists,
 * recently disliked track IDs) and softly demotes disliked items in results.
 */
private object TasteSignalRecommendationHook : RecommendationHook {
    override val id: String = "builtin.taste_signal"

    override fun beforeRecommend(context: RecommendationContext): RecommendationContext {
        val summary = context.tasteSummary ?: return context
        val disliked = summary.recentDislikedTrackIds.toSet()
        val mergedExcluded = if (disliked.isEmpty()) context.excludedTrackIds else context.excludedTrackIds + disliked
        val mergedArtists = if (context.preferredArtists.isEmpty()) summary.topArtists else context.preferredArtists
        return context.copy(
            excludedTrackIds = mergedExcluded,
            preferredArtists = mergedArtists,
        )
    }

    override fun afterRecommend(context: RecommendationContext, candidates: List<TrackSummary>): List<TrackSummary> {
        if (candidates.size <= 1 || context.excludedTrackIds.isEmpty()) return candidates
        val excludedRaw = context.excludedTrackIds.mapTo(HashSet()) { CPMediaId.toRawResourceId(it) }
        val kept = ArrayList<TrackSummary>(candidates.size)
        val demoted = ArrayList<TrackSummary>()
        for (track in candidates) {
            if (CPMediaId.toRawResourceId(track.id) in excludedRaw || track.id in context.excludedTrackIds) {
                demoted.add(track)
            } else {
                kept.add(track)
            }
        }
        return if (demoted.isEmpty()) candidates else kept + demoted
    }
}

/**
 * Registry coordinating recommendation hooks across Home Daily, Personal FM,
 * Similar Songs, AI Queue Continue, and provider feedback callbacks.
 */
class RecommendationHookRegistry(
    private val tasteHub: () -> TasteHookHub = { TasteHookHub.shared },
) {
    private val lock = Any()
    private val hooks = LinkedHashMap<String, RecommendationHook>().apply {
        put(TasteSignalRecommendationHook.id, TasteSignalRecommendationHook)
    }
    private val feedbackListeners = ArrayList<(String?, RecommendationContext, ListeningTasteEvent) -> Unit>()

    /** Register or replace a recommendation hook; returns an unsubscribe lambda. */
    fun register(hook: RecommendationHook): () -> Unit {
        platformSynchronized(lock) { hooks[hook.id] = hook }
        return { platformSynchronized(lock) { if (hooks[hook.id] === hook) hooks.remove(hook.id) } }
    }

    /** Register a feedback forwarder (used by active `ProviderHost` sessions). */
    fun registerFeedbackListener(
        listener: (providerId: String?, context: RecommendationContext, event: ListeningTasteEvent) -> Unit,
    ): () -> Unit {
        platformSynchronized(lock) { feedbackListeners.add(listener) }
        return { platformSynchronized(lock) { feedbackListeners.remove(listener) } }
    }

    /** Build and pass a [RecommendationContext] through all `beforeRecommend` hooks. */
    fun prepareContext(
        providerId: String?,
        scene: String,
        requestedLimit: Int = 20,
        mode: String? = null,
        subMode: String? = null,
        seedTrackId: String? = null,
        excludedTrackIds: Set<String> = emptySet(),
    ): RecommendationContext {
        val hub = tasteHub()
        val base = RecommendationContext(
            scene = scene,
            requestedLimit = requestedLimit,
            mode = mode,
            subMode = subMode,
            seedTrackId = seedTrackId?.let { CPMediaId.toRawResourceId(it) },
            currentProgress = if (!providerId.isNullOrBlank()) hub.currentProgressFor(providerId) else null,
            tasteSummary = if (!providerId.isNullOrBlank()) hub.tasteSummaryFor(providerId) else null,
            excludedTrackIds = excludedTrackIds,
            preferredArtists = if (!providerId.isNullOrBlank()) hub.tasteSummaryFor(providerId).topArtists else emptyList(),
            recentEvents = if (!providerId.isNullOrBlank()) hub.recentEventsFor(providerId, limit = 25) else emptyList(),
            timestampMs = currentTimeMillis(),
        )
        val snapshot = platformSynchronized(lock) { hooks.values.toList() }
        var ctx = base
        for (hook in snapshot) {
            ctx = runCatching { hook.beforeRecommend(ctx) }.getOrDefault(ctx)
        }
        return ctx
    }

    /** Run `afterRecommend` hooks and record recommendation impressions for feedback attribution. */
    fun processResults(
        providerId: String?,
        context: RecommendationContext,
        candidates: List<TrackSummary>,
    ): List<TrackSummary> {
        val snapshot = platformSynchronized(lock) { hooks.values.toList() }
        var list = candidates
        for (hook in snapshot) {
            list = runCatching { hook.afterRecommend(context, list) }.getOrDefault(list)
        }
        val hub = tasteHub()
        val now = currentTimeMillis()
        list.forEach { track ->
            hub.recordRecommendationImpression(track.id, context.scene)
        }
        if (list.isNotEmpty() && !providerId.isNullOrBlank()) {
            hub.emit(
                providerId = providerId,
                event = ListeningTasteEvent(
                    kind = TasteEventKind.RECOMMENDATION_IMPRESSION,
                    timestampMs = now,
                    sourceType = context.scene,
                    recommendationSource = context.scene,
                ),
            )
        }
        return list
    }

    /** Broadcast a recommendation feedback event to all hooks and feedback listeners. */
    fun notifyFeedback(
        providerId: String?,
        context: RecommendationContext,
        event: ListeningTasteEvent,
    ) {
        val (hookList, listenerList) = platformSynchronized(lock) {
            hooks.values.toList() to feedbackListeners.toList()
        }
        for (hook in hookList) {
            runCatching { hook.onFeedback(providerId, context, event) }
        }
        for (listener in listenerList) {
            runCatching { listener(providerId, context, event) }
        }
    }

    companion object {
        val shared: RecommendationHookRegistry = RecommendationHookRegistry()
    }
}
