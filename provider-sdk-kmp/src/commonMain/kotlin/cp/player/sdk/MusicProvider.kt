package cp.player.sdk

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

const val MAX_CAPABILITIES = 256

/** One instance belongs to one immutable provider/account session. */
interface MusicProvider : LyricsProvider, Playlists, Albums, Artists, Recommendations, Discovery, Accounts, Authentication, PlaylistMutations, LibraryMutations, Comments, AlbumMutations, Scrobbling, ExtendedOperations {
    /** Runtime method capabilities, at most 256; fixed for this immutable account session. */
    suspend fun capabilities(): Capabilities = Capabilities(emptyList())
    /** Search audio tracks using item-offset pagination. Capability: tracks.search. Tag: 2. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun search(request: SearchRequest): TrackPage = unsupported()
    /** Get one track by its exact provider-local ID; return the same ID or NotFound. Capability: tracks.get. Tag: 3. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun get(request: IdRequest): Track = unsupported()
    /**
     * Get one outcome per input ID, in order, including duplicates. The default calls
     * [get] through [parallelGetMany] with bounded concurrency, so overrides of `get`
     * must be safe to call from several coroutines at once. Capability: tracks.getMany.
     * Tag: 4. The host also permits the default batch path when tracks.get is declared.
     */
    /** Get one outcome per input ID, in order, including duplicates. The default calls get through parallelGetMany with bounded concurrency, so a get override must tolerate concurrent calls. Capability: tracks.getMany. Tag: 4. The host also permits the default batch path when tracks.get is declared. */
    suspend fun getMany(request: BatchRequest): TrackBatch = parallelGetMany(request)
    /**
     * Run a batch through [get] with bounded parallelism, for providers that opt in
     * by overriding `getMany` and calling this helper.
     *
     * Output keeps one outcome per input ID, in order, including duplicates. The
     * default `getMany` stays sequential on purpose: existing providers may keep
     * mutable state in their session and must not be switched to concurrent calls
     * behind their back. [concurrency] defaults to 4, half of the host's eight
     * per-session call slots.
     */
    suspend fun parallelGetMany(request: BatchRequest, concurrency: Int = 4): TrackBatch = coroutineScope {
        val limit = concurrency.coerceIn(1, 8)
        val outcomes = arrayOfNulls<TrackOutcome>(request.ids.size)
        val gate = Semaphore(limit)
        request.ids.forEachIndexed { index, id ->
            launch {
                gate.withPermit {
                    outcomes[index] = try {
                        TrackOutcome(id, get(IdRequest(id)))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ProviderException) {
                        TrackOutcome(id, failure = e.failure)
                    }
                }
            }
        }
        TrackBatch(outcomes.map { it ?: error("Batch outcome missing") })
    }
    /** Resolve playable audio with the actual quality and explicit resource headers, not the account credential. Capability: tracks.resolve. Tag: 5. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun resolve(request: ResolveRequest): MediaResource = unsupported()
    /**
     * Optional multi-tier cover URL resolver for custom CDNs.
     * Providers do NOT need to override this: returning null lets the host apply
     * `manifest.json` `imageResize` rules or local high-to-low downscaling automatically.
     */
    fun resolveCoverUrl(rawUrl: String, targetPx: Int): String? = null
    /**
     * Optional suspending cover resolver for CDNs that need a signature or a network
     * round trip. Returns null to let the host fall back to `manifest.json`
     * `imageResize` rules or local downscaling.
     *
     * Defaults to [resolveCoverUrl], so a provider that only implements the
     * synchronous form keeps working; the host prefers this method when it is
     * overridden.
     */
    suspend fun resolveCoverUrlAsync(rawUrl: String, targetPx: Int): String? =
        resolveCoverUrl(rawUrl, targetPx)
    /**
     * Optional non-blocking hook receiving throttled live playback progress snapshots
     * scoped to this provider. Providers that do not override this remain unaffected.
     */
    fun onPlaybackProgress(snapshot: PlaybackProgressSnapshot) {}
    /**
     * Optional hook receiving fine-grained listening and interaction taste events
     * (starts, seeks, loops, completions, skips, likes, dislikes, playlist adds, etc.).
     */
    suspend fun onTasteEvent(event: ListeningTasteEvent) {}
    /**
     * Optional closed-loop recommendation feedback hook linking a recommendation
     * context with downstream listener behavior.
     */
    suspend fun onRecommendationFeedback(context: RecommendationContext, event: ListeningTasteEvent) {}
    /** Release owned resources after cancellation and draining; the host closes an instance once. */
    suspend fun close() {}
}

object Capability {
    const val SEARCH = "tracks.search"
    const val GET = "tracks.get"
    const val BATCH = "tracks.getMany"
    const val RESOLVE = "tracks.resolve"
    const val LYRICS = "lyrics.get"
    const val SEARCH_PLAYLISTS = "playlists.search"
    const val PLAYLIST = "playlists.get"
    const val PLAYLIST_TRACKS = "playlists.tracks"
    const val USER_PLAYLISTS = "playlists.user"
    const val SEARCH_ALBUMS = "albums.search"
    const val ALBUM = "albums.get"
    const val SEARCH_ARTISTS = "artists.search"
    const val ARTIST = "artists.get"
    const val ARTIST_TRACKS = "artists.tracks"
    const val ARTIST_ALBUMS = "artists.albums"
    const val RECOMMENDED_SONGS = "recommendations.songs"
    const val RECOMMENDED_PLAYLISTS = "recommendations.playlists"
    const val PERSONALIZED_PLAYLISTS = "recommendations.personalizedPlaylists"
    const val TOP_PLAYLISTS = "recommendations.topPlaylists"
    const val HIGHQUALITY_PLAYLISTS = "recommendations.highqualityPlaylists"
    const val RECOMMENDATION_NEW_SONGS = "recommendations.newSongs"
    const val DISCOVERY_BANNERS = "discovery.banners"
    const val DISCOVERY_RANKINGS = "discovery.rankings"
    const val DISCOVERY_NEW_ALBUMS = "discovery.newAlbums"
    const val DISCOVERY_TOP_SONGS = "discovery.topSongs"
    const val DISCOVERY_HOT_ARTISTS = "discovery.hotArtists"
    const val ACCOUNT_PROFILE = "accounts.profile"
    const val ACCOUNT_SESSION = "accounts.session"
    const val AUTH_ACTIONS = "auth.actions"
    const val ACCOUNT_RECORDS = "accounts.records"
    const val ACCOUNT_FOLLOWS = "accounts.follows"
    const val ACCOUNT_FOLLOWEDS = "accounts.followeds"
    const val ACCOUNT_CLOUD = "accounts.cloud"
    const val ACCOUNT_LIKES = "accounts.likes"
    const val ACCOUNT_ALBUMS = "accounts.albums"
    const val PLAYLIST_DELETE = "playlists.delete"
    const val PLAYLIST_SUBSCRIBE = "playlists.subscribe"
    const val PLAYLIST_ADD_TRACKS = "playlists.addTracks"
    const val PLAYLIST_REMOVE_TRACKS = "playlists.removeTracks"
    const val PLAYLIST_RENAME = "playlists.rename"
    const val PLAYLIST_CREATE = "playlists.create"
    const val LIBRARY_LIKE = "library.like"
    const val LIBRARY_DISLIKE = "library.dislike"
    const val LIBRARY_CLOUD_DELETE = "library.cloud.delete"
    const val COMMENTS_LIST = "comments.list"
    const val COMMENTS_FLOOR = "comments.floor"
    const val COMMENTS_POST = "comments.post"
    const val COMMENTS_LIKE = "comments.like"
    const val PERSONAL_FM = "recommendations.personalFm"
    const val PERSONAL_FM_MODE = "recommendations.personalFmMode"
    const val SIMILAR_SONGS = "recommendations.similarSongs"
    const val INTELLIGENCE_SONGS = "recommendations.intelligenceSongs"
    const val ALBUM_SUBSCRIBE = "albums.subscribe"
    const val HOT_SEARCHES = "discovery.hotSearches"
    const val SEARCH_SUGGESTIONS = "discovery.searchSuggestions"
    const val PLAYBACK_SCROBBLE = "playback.scrobble"
}

interface Recommendations {
    /** Get track recommendations for the current account, bounded by request.limit. Capability: recommendations.songs. Tag: 21. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getRecommendedSongs(request: RecommendationsRequest): TrackPage = unsupported()
    /** Get playlist recommendations for the current account. Capability: recommendations.playlists. Tag: 22. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getRecommendedPlaylists(request: RecommendationsRequest): PlaylistPage = unsupported()
    /** Get personalized playlist recommendations; this capability is distinct from general recommendations. Capability: recommendations.personalizedPlaylists. Tag: 23. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getPersonalizedPlaylists(request: RecommendationsRequest): PlaylistPage = unsupported()
    /** Browse top playlists with provider-supported category and ordering selectors. Capability: recommendations.topPlaylists. Tag: 24. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getTopPlaylists(request: PlaylistBrowseRequest): PlaylistPage = unsupported()
    /** Browse high-quality playlists with the requested category. Capability: recommendations.highqualityPlaylists. Tag: 25. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getHighqualityPlaylists(request: PlaylistBrowseRequest): PlaylistPage = unsupported()
    /** Get recommended newly released tracks for the current account. Capability: recommendations.newSongs. Tag: 26. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getPersonalizedNewSongs(request: RecommendationsRequest): TrackPage = unsupported()
    /** Get a personal-radio selection for the current account. Capability: recommendations.personalFm. Tag: 52. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getPersonalFm(request: Bytes): TrackPage = unsupported()
    /** Get a personal-radio selection using a provider-supported mode and sub-mode. Capability: recommendations.personalFmMode. Tag: 170. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getPersonalFmMode(request: FmModeRequest): TrackPage = unsupported()
    /** Get tracks related to request.id, bounded by request.limit. Capability: recommendations.similarSongs. Tag: 53. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getSimilarSongs(request: SimilarSongsRequest): TrackPage = unsupported()
    /** Get an intelligent continuation from a seed track and playlist. Capability: recommendations.intelligenceSongs. Tag: 54. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getIntelligenceSongs(request: IntelligenceSongsRequest): TrackPage = unsupported()
}

interface Discovery {
    /** Get discovery banners; the Bytes request is an empty no-argument marker. Capability: discovery.banners. Tag: 27. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getBanners(request: Bytes): BannerPage = unsupported()
    /** Get ranking-list metadata, not the contents of every ranking. Capability: discovery.rankings. Tag: 28. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getRankings(request: Bytes): RankingPage = unsupported()
    /** Get the bounded legacy discovery selection by area; use browseNewAlbums for paginated browsing. Capability: discovery.newAlbums. Tag: 29. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getNewAlbums(request: AlbumBrowseRequest): AlbumPage = unsupported()
    /** Get top tracks for region 0, 7, 8, 16 or 96; the provider documents its supported regional mapping. Capability: discovery.topSongs. Tag: 30. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getTopSongs(request: TopSongsRequest): TrackPage = unsupported()
    /** Get a bounded selection of popular artists. Capability: discovery.hotArtists. Tag: 31. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getHotArtists(request: RecommendationsRequest): ArtistPage = unsupported()
    /** Get hot-search keywords with optional descriptive text. Capability: discovery.hotSearches. Tag: 56. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getHotSearches(request: Bytes): KeywordPage = unsupported()
    /** Get plain search suggestions for the input keyword. Capability: discovery.searchSuggestions. Tag: 57. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getSearchSuggestions(request: SearchSuggestionRequest): SuggestionPage = unsupported()
}

interface Accounts {
    /** Inspect current-session login state without changing its credential. A logged-in result requires a provider-local user ID and may report optional account tier and expiration metadata. Capability: accounts.session. Tag: 59. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getCurrentAccount(request: Bytes): AccountSession = unsupported()
    /** Get a public profile by provider-local user ID. Capability: accounts.profile. Tag: 32. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getUserProfile(request: UserRequest): UserProfile = unsupported()
    /** Get listening records for a user: type 0 selects all-time records and type 1 selects weekly records. Capability: accounts.records. Tag: 33. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getUserRecords(request: UserRecordsRequest): TrackPage = unsupported()
    /** Get followed profiles in the existing ArtistPage shape; this legacy shape is not a new social-user contract. Capability: accounts.follows. Tag: 34. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getUserFollows(request: UserListRequest): ArtistPage = unsupported()
    /** Get follower profiles in the existing ArtistPage shape; use provider-local user IDs. Capability: accounts.followeds. Tag: 35. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getUserFolloweds(request: UserListRequest): ArtistPage = unsupported()
    /** Page cloud-library tracks for the specified user within current-session permissions. Capability: accounts.cloud. Tag: 36. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getUserCloud(request: UserListRequest): TrackPage = unsupported()
    /** Get liked track IDs; the reserved request.id value self addresses the current account session. Capability: accounts.likes. Tag: 37. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getLikeList(request: UserRequest): IdList = unsupported()
    /** Page albums collected by the specified user. Capability: accounts.albums. Tag: 38. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getUserAlbums(request: UserListRequest): AlbumPage = unsupported()
}

interface Authentication {
    /** Perform a named authentication action. The host verifies a final login credential before storing it and replacing the session. Capability: auth.actions. Tag: 60. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun authenticate(request: AuthActionRequest): AuthActionResult = unsupported()
}

object AuthAction {
    const val QR_KEY = "qr.key"
    const val QR_CREATE = "qr.create"
    const val QR_CHECK = "qr.check"
    const val LOGIN_EMAIL = "login.email"
    const val LOGIN_PHONE = "login.phone"
    const val CAPTCHA_SEND = "captcha.send"
    const val CAPTCHA_IMAGE = "captcha.image"
    const val WEBVIEW_URL = "webview.url"
    const val WEBVIEW_CHECK = "webview.check"
    const val VERIFY_URL = "verify.url"
    const val VERIFY_CHECK = "verify.check"
    const val LOGIN_ANONYMOUS = "login.anonymous"
    const val LOGOUT = "logout"
}

interface PlaylistMutations {
    /** Delete a playlist. The application must obtain confirmation before invoking this destructive operation. Capability: playlists.delete. Tag: 39. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun deletePlaylist(request: IdRequest): MutationResult = unsupported()
    /** Set playlist subscription state explicitly; this is not a toggle. Capability: playlists.subscribe. Tag: 40. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun subscribePlaylist(request: PlaylistSubscribeRequest): MutationResult = unsupported()
    /** Add the supplied provider-local track IDs to the playlist. Capability: playlists.addTracks. Tag: 41. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun addTracksToPlaylist(request: PlaylistTracksRequest): MutationResult = unsupported()
    /** Remove the supplied provider-local track IDs from the playlist. Capability: playlists.removeTracks. Tag: 42. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun removeTracksFromPlaylist(request: PlaylistTracksRequest): MutationResult = unsupported()
    /** Rename a playlist without changing its identity. Capability: playlists.rename. Tag: 43. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun renamePlaylist(request: PlaylistNameRequest): MutationResult = unsupported()
    /** Create a playlist with the requested name and provider-supported privacy selector. Capability: playlists.create. Tag: 44. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun createPlaylist(request: CreatePlaylistRequest): MutationResult = unsupported()
}

interface LibraryMutations {
    /** Set the current account's liked state for a track. Capability: library.like. Tag: 45. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun likeSong(request: SongLikeRequest): MutationResult = unsupported()
    /** Mark a track as unwanted using the provider's dislike behavior, not as a synonym for unlike. Capability: library.dislike. Tag: 46. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun dislikeSong(request: IdRequest): MutationResult = unsupported()
    /** Delete cloud-library items identified by the input IDs. Capability: library.cloud.delete. Tag: 47. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun deleteUserCloud(request: BatchRequest): MutationResult = unsupported()
}

interface Comments {
    /** Get an offset-based comment page. The request cannot carry a cursor; use getCommentPage for cursor pagination. Capability: comments.list. Tag: 48. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getComments(request: CommentPageRequest): CommentPage = unsupported()
    /** Get replies under a top-level comment; return nextTime for the next request without unit conversion. Capability: comments.floor. Tag: 49. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun getFloorComments(request: CommentFloorRequest): CommentFloorPage = unsupported()
    /** Create a top-level comment or a reply. A missing returned comment does not negate a successful creation. Capability: comments.post. Tag: 50. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun postComment(request: PostCommentRequest): CreatedComment = unsupported()
    /** Set a comment's liked state explicitly. Capability: comments.like. Tag: 51. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun likeComment(request: CommentLikeRequest): MutationResult = unsupported()
}

interface AlbumMutations {
    /** Set album subscription state explicitly. Capability: albums.subscribe. Tag: 55. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun subscribeAlbum(request: AlbumSubscribeRequest): MutationResult = unsupported()
}

interface Scrobbling {
    /** Report playback; playedSeconds is seconds, unlike the SDK's millisecond duration fields. Capability: playback.scrobble. Tag: 58. Undeclared or unimplemented capabilities fail with Unsupported. */
    suspend fun scrobble(request: ScrobbleRequest): MutationResult = unsupported()
}

/**
 * Business failure raised by a provider.
 *
 * The one-argument secondary constructor is deliberate: installable JAR adapters are
 * compiled against this class and throw the two-field form, so that signature must
 * stay in the binary surface. A plain secondary constructor is used instead of
 * `@JvmOverloads`, which does not exist in the common source set (wasm target).
 */
class ProviderException(
    failure: Failure,
    /** Optional structured diagnostics; null for legacy two-field failures. */
    val problem: Problem? = null,
) : Exception(failure.message.ifBlank { failure.category }) {
    constructor(failure: Failure) : this(failure, null)
    /** Category is single-sourced: an extended failure wins over the two-field failure. */
    val failure: Failure = if (problem != null) Failure(problem.category, failure.message) else failure
    val category: String get() = failure.category
    val reason: String? get() = problem?.reason
    val userMessage: String? get() = problem?.userMessage
    val upstreamCode: String? get() = problem?.upstreamCode
    val retryable: Boolean? get() = problem?.retryable
    val retryAfterMs: Long? get() = problem?.retryAfterMs
    val recoveryAction: String? get() = problem?.recoveryAction
}
fun unsupported(): Nothing = throw ProviderException(Failure(FailureCategory.UNSUPPORTED, "Capability not supported"))

/** Build one structured failure. Optional values outside the wire bounds are dropped. */
fun fail(category: String, message: String, problem: Problem? = null): Nothing =
    throw ProviderException(Failure(category, message), problem)

fun failAuthRequired(message: String = "Sign-in required"): Nothing = fail(
    FailureCategory.AUTHENTICATION,
    message,
    Problem(FailureCategory.AUTHENTICATION, message, reason = FailureReason.LOGIN_REQUIRED, recoveryAction = RecoveryAction.RELOGIN),
)

fun failRateLimit(message: String = "Rate limited", retryAfterMs: Long? = null): Nothing = fail(
    FailureCategory.RATE_LIMIT,
    message,
    Problem(
        FailureCategory.RATE_LIMIT,
        message,
        reason = FailureReason.RATE_LIMITED,
        retryable = true,
        retryAfterMs = retryAfterMs?.takeIf { it in 0..MAX_RETRY_AFTER_MS },
        recoveryAction = RecoveryAction.RETRY_LATER,
    ),
)

fun failGeoBlocked(message: String = "Not available in this region"): Nothing = fail(
    FailureCategory.NOT_FOUND,
    message,
    Problem(FailureCategory.NOT_FOUND, message, reason = FailureReason.GEO_BLOCKED, retryable = false),
)

const val MAX_RETRY_AFTER_MS = 86_400_000L

/**
 * Optional read-only host lifecycle & bandwidth hint exposed to SDK providers.
 * Providers are NOT required to inspect this: the host automatically handles HTTP
 * caching, request coalescing, background suppression and image tier selection.
 */
data class HostRuntimeState(
    val inBackgroundTray: Boolean = false,
    val dataSaver: Boolean = false,
    val preferredImagePx: Int = 512,
)

/** Scoped capabilities, not a reference to the application or its database. */
interface ProviderRuntime {
    /** Allowed-origin HTTP with explicit credentials, no redirects and at most 4 MiB per body. */
    suspend fun http(request: HttpRequest): HttpResponse
    /** SHA-256 digest; no implicit text encoding or additional cryptographic algorithms. */
    suspend fun sha256(bytes: ByteArray): ByteArray
    /** Copy of session-local bytes, or null; this store does not survive session replacement. */
    suspend fun read(key: String): ByteArray?
    /** Store a copy, or delete with null. Per-value and total storage are bounded to 1 MiB. */
    suspend fun write(key: String, value: ByteArray?)
    /** Optional host lifecycle/bandwidth hint; defaults to foreground/unrestricted. */
    fun hostState(): HostRuntimeState = HostRuntimeState()

    /**
     * Optional live playback progress snapshot scoped to this provider.
     * Returns null when nothing is playing or the active track belongs to another provider.
     */
    fun playbackProgress(): PlaybackProgressSnapshot? = null

    /**
     * Optional rolling taste summary scoped to this provider.
     * Returns null when insufficient listening history is available.
     */
    fun tasteSummary(): ListeningTasteSummary? = null

    /**
     * Optional recent fine-grained taste events scoped to this provider.
     */
    fun recentTasteEvents(limit: Int = 50): List<ListeningTasteEvent> = emptyList()

    /**
     * Report a non-fatal provider problem without failing the active call.
     *
     * The host rate-limits and deduplicates reports, then surfaces them as
     * WARNING diagnostics. Providers that never call this remain valid.
     */
    fun reportProblem(issue: DiagnosticIssue) {}
}

/** Do not retain a context across account changes; the host creates a new instance. */
class ProviderContext(
    /** Stable provider identity, separate from catalog resource IDs. */
    val providerId: String,
    /** Host account-slot key, not the upstream user ID. */
    val accountId: String,
    settings: Map<String, String>,
    /** Credential snapshot; never log or implicitly copy into media-resource headers. */
    val credential: String?,
    /** Scoped HTTP, SHA-256 and temporary storage. No host filesystem or UI access. */
    val runtime: ProviderRuntime,
) {
    /** Immutable saved/default settings snapshot. */
    val settings = settings.toMap()
    /** Optional live host lifecycle/bandwidth hint from [runtime]. */
    val hostState: HostRuntimeState get() = runtime.hostState()
    override fun toString() = "ProviderContext($providerId)"
}
