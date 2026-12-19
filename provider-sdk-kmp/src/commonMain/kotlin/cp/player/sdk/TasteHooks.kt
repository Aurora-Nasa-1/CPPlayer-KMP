package cp.player.sdk

/**
 * Event types emitted to providers and recommendation hooks so they can infer
 * listener taste without coupling to host UI or storage internals.
 */
enum class TasteEventKind {
    TRACK_STARTED,
    PROGRESS_TICK,
    PAUSED,
    RESUMED,
    SEEK_FORWARD,
    SEEK_BACKWARD,
    LOOP_RESTARTED,
    TRACK_COMPLETED,
    TRACK_SKIPPED,
    TRACK_ENDED,
    FAVORITED,
    UNFAVORITED,
    DISLIKED,
    ADDED_TO_PLAYLIST,
    REMOVED_FROM_PLAYLIST,
    PLAYLIST_SUBSCRIBED,
    PLAYLIST_UNSUBSCRIBED,
    ALBUM_SUBSCRIBED,
    ALBUM_UNSUBSCRIBED,
    COMMENT_POSTED,
    COMMENT_LIKED,
    SEARCH_PERFORMED,
    QUEUE_ADDED,
    QUEUE_PLAY_NEXT,
    LYRICS_VIEWED,
    QUALITY_CHANGED,
    RECOMMENDATION_IMPRESSION,
    RECOMMENDATION_CLICKED,
    RECOMMENDATION_SKIPPED,
}

/**
 * Read-only snapshot of live playback progress exposed to the active provider.
 *
 * Track IDs are normalized to provider-local IDs (or omitted when the active track
 * belongs to a different provider, so providers cannot inspect foreign catalogs).
 */
data class PlaybackProgressSnapshot(
    val trackId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playedMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val repeatMode: String = "OFF",
    val shuffleEnabled: Boolean = false,
    val sourceType: String? = null,
    val sourceId: String? = null,
    val qualityLabel: String? = null,
    val volume: Float = 1f,
    val isFavorite: Boolean = false,
    val updatedAtMs: Long = 0L,
)

/**
 * One fine-grained listening or interaction event for taste modeling and
 * recommendation feedback loops.
 */
data class ListeningTasteEvent(
    val kind: TasteEventKind,
    val timestampMs: Long,
    /** Provider-local track ID when applicable; null for non-track or cross-provider events. */
    val trackId: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val artists: List<String> = emptyList(),
    val positionMs: Long = 0L,
    val targetPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playedMs: Long = 0L,
    val coverageRatio: Float = 0f,
    val sourceType: String? = null,
    val sourceId: String? = null,
    val recommendationSource: String? = null,
    val query: String? = null,
    val playlistId: String? = null,
    val albumId: String? = null,
    val qualityLabel: String? = null,
    val pauseCount: Int = 0,
    val seekForwardCount: Int = 0,
    val seekBackwardCount: Int = 0,
    val loopRestartCount: Int = 0,
    val completionReason: String? = null,
    /** Signed taste signal in [-1f, 1f]; positive = affinity, negative = rejection. */
    val tasteScore: Float = 0f,
    /** Optional 16-bucket listening coverage bitmap (4 hex chars). */
    val segmentBitmap: String? = null,
)

/**
 * Rolling, privacy-scoped taste summary derived from recent listening activity.
 */
data class ListeningTasteSummary(
    val updatedAtMs: Long = 0L,
    val totalPlaysSampled: Int = 0,
    val avgCompletionRatio: Float = 0f,
    val skipRate: Float = 0f,
    val replayRate: Float = 0f,
    val topArtists: List<String> = emptyList(),
    val recentLikedTrackIds: List<String> = emptyList(),
    val recentDislikedTrackIds: List<String> = emptyList(),
    val recentSkippedTrackIds: List<String> = emptyList(),
    val recentCompletedTrackIds: List<String> = emptyList(),
    val preferredHours: List<Int> = emptyList(),
    val preferredQuality: String? = null,
)

/**
 * Context passed through recommendation hooks (pre/post recommendation & feedback).
 */
data class RecommendationContext(
    /** Scene identifier: e.g. `home_daily`, `personal_fm`, `similar_songs`, `queue_continue`. */
    val scene: String,
    val requestedLimit: Int = 20,
    val mode: String? = null,
    val subMode: String? = null,
    val seedTrackId: String? = null,
    val currentProgress: PlaybackProgressSnapshot? = null,
    val tasteSummary: ListeningTasteSummary? = null,
    val excludedTrackIds: Set<String> = emptySet(),
    val preferredArtists: List<String> = emptyList(),
    val recentEvents: List<ListeningTasteEvent> = emptyList(),
    val timestampMs: Long = 0L,
)
