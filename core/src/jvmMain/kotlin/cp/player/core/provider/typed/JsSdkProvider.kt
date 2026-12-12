package cp.player.core.provider.typed

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.QuickJsInterruptedException
import com.dokar.quickjs.binding.JsObject
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import cp.player.sdk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private val providerRandom by lazy { SecureRandom() }

/** Only digests that upstream legacy protocols actually sign with. */
private fun providerDigest(name: String): String = when (name.uppercase()) {
    "SHA-256", "SHA256" -> "SHA256"
    "SHA-1", "SHA1" -> "SHA1"
    "MD5" -> "MD5"
    else -> throw IllegalArgumentException("Unsupported RSA digest: $name")
}

/** One engine/thread per account session. Only constant bridge programs execute. */
class JsSdkProvider(
    private val source: String,
    private val context: ProviderContext,
) : ExtendedJsProviderMethods() {
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "provider-sdk-js").apply { isDaemon = true } }
        .asCoroutineDispatcher()
    private val mutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val engine = AtomicReference<QuickJs?>()
    private var request: Map<String, Any?> = emptyMap()
    private var initialized = false

    private fun jsValue(value: Any?): Any? = when (value) {
        is Map<*, *> -> JsObject(value.entries.associate { (key, item) -> key.toString() to jsValue(item) })
        is List<*> -> value.map(::jsValue).toTypedArray()
        else -> value
    }

    private suspend fun runtime(): QuickJs {
        engine.get()?.let { if (initialized) return it }
        require(source.length <= 1024 * 1024) { "Script size limit" }
        val js = engine.get() ?: QuickJs.create(dispatcher).also(engine::set)
        try {
            js.memoryLimit = 32L * 1024 * 1024
            js.maxStackSize = 512L * 1024
            js.evaluationTimeoutMillis = 250
            js.function<JsObject>("__sdkRequest") { jsValue(request) as JsObject }
            js.function<JsObject>("__sdkContext") {
                jsValue(mapOf("providerId" to context.providerId, "accountId" to context.accountId,
                    "settings" to context.settings, "credential" to context.credential,
                    "hostState" to context.hostState.let {
                        mapOf(
                            "inBackgroundTray" to it.inBackgroundTray,
                            "dataSaver" to it.dataSaver,
                            "preferredImagePx" to it.preferredImagePx,
                        )
                    })) as JsObject
            }
            js.function<JsObject>("__sdkHostState") {
                val hs = context.runtime.hostState()
                jsValue(
                    mapOf(
                        "inBackgroundTray" to hs.inBackgroundTray,
                        "dataSaver" to hs.dataSaver,
                        "preferredImagePx" to hs.preferredImagePx,
                    ),
                ) as JsObject
            }
            js.asyncFunction<JsObject>("__sdkHttp") { args ->
                jsValue(context.runtime.http(HttpRequest.fromValues(valueObject(args.single()))).values()) as JsObject
            }
            js.asyncFunction<ByteArray>("__sdkSha256") { args -> context.runtime.sha256(valueBytes(args.single())) }
            js.asyncFunction<ByteArray>("__sdkRandomBytes") { args ->
                val size = valueInt(args.single())
                require(size in 0..65_536) { "Random byte count out of range" }
                withContext(Dispatchers.IO) { ByteArray(size).also(providerRandom::nextBytes) }
            }
            js.asyncFunction<ByteArray>("__sdkHmacSha256") { args ->
                require(args.size == 2) { "Expected key and message bytes" }
                val key = valueBytes(args[0])
                val message = valueBytes(args[1])
                require(key.size in 1..4096) { "HMAC key size out of range" }
                require(message.size <= MAX_BYTES) { "Crypto input limit" }
                withContext(Dispatchers.Default) {
                    Mac.getInstance("HmacSHA256").apply {
                        init(SecretKeySpec(key, "HmacSHA256"))
                    }.doFinal(message)
                }
            }
            js.asyncFunction<ByteArray>("__sdkMd5") { args ->
                val bytes = valueBytes(args.single())
                require(bytes.size <= MAX_BYTES) { "Crypto input limit" }
                withContext(Dispatchers.Default) { MessageDigest.getInstance("MD5").digest(bytes) }
            }
            js.asyncFunction<ByteArray>("__sdkAesCbc") { args ->
                require(args.size == 4) { "Expected key, iv, data and mode" }
                val key = valueBytes(args[0])
                val iv = valueBytes(args[1])
                val data = valueBytes(args[2])
                val decrypt = valueBool(args[3])
                require(key.size in setOf(16, 24, 32)) { "AES key must be 16, 24 or 32 bytes" }
                require(iv.size == 16) { "AES-CBC iv must be 16 bytes" }
                require(data.size <= MAX_BYTES) { "Crypto input limit" }
                withContext(Dispatchers.Default) {
                    Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                        init(if (decrypt) Cipher.DECRYPT_MODE else Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                        doFinal(data)
                    }
                }
            }
            js.asyncFunction<ByteArray>("__sdkRsaSign") { args ->
                require(args.size == 3) { "Expected key, data and digest" }
                val key = valueBytes(args[0])
                val data = valueBytes(args[1])
                val digest = providerDigest(valueString(args[2]))
                require(key.size <= 65_536) { "Crypto input limit" }
                require(data.size <= MAX_BYTES) { "Crypto input limit" }
                withContext(Dispatchers.Default) {
                    Signature.getInstance("${digest}withRSA").run {
                        initSign(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key)))
                        update(data)
                        sign()
                    }
                }
            }
            // Returns one byte rather than Boolean: ByteArray is the only async
            // return shape the rest of this bridge already relies on.
            js.asyncFunction<ByteArray>("__sdkRsaVerify") { args ->
                require(args.size == 4) { "Expected key, data, signature and digest" }
                val key = valueBytes(args[0])
                val data = valueBytes(args[1])
                val signature = valueBytes(args[2])
                val digest = providerDigest(valueString(args[3]))
                require(key.size <= 65_536) { "Crypto input limit" }
                require(data.size <= MAX_BYTES) { "Crypto input limit" }
                val verified = withContext(Dispatchers.Default) {
                    Signature.getInstance("${digest}withRSA").run {
                        initVerify(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(key)))
                        update(data)
                        verify(signature)
                    }
                }
                byteArrayOf(if (verified) 1 else 0)
            }
            js.function<String>("__sdkText") { args -> valueBytes(args.single()).decodeToString(throwOnInvalidSequence = true) }
            js.function<ByteArray>("__sdkUtf8") { args -> valueString(args.single()).encodeToByteArray() }
            // Author-facing log line. Desktop writes to stdout, Android to logcat; no buffer is kept.
            js.function<Boolean>("__sdkLog") { args ->
                require(args.size == 2) { "Expected level and message" }
                val level = valueString(args[0]).lowercase()
                require(level in LOG_LEVELS) { "Log level must be one of ${LOG_LEVELS.joinToString()}" }
                val message = valueString(args[1])
                require(message.length <= 4096) { "Log message limit is 4096 characters" }
                println("[provider:${context.providerId}] ${level.uppercase()} $message")
                true
            }
            js.asyncFunction<ByteArray?>("__sdkRead") { args -> context.runtime.read(valueString(args.single())) }
            js.asyncFunction<Unit>("__sdkWrite") { args ->
                context.runtime.write(valueString(args[0]), args[1]?.let(::valueBytes))
            }
            js.function<Boolean>("__sdkReportProblem") { args ->
                // Diagnostics are best-effort: a malformed report must never fail the call.
                runCatching {
                    val issue = DiagnosticIssue.fromValues(valueObject(args.single()))
                    require(issue.id.isNotBlank() && issue.id.length <= 1024)
                    require(issue.severity in setOf("info", "warning", "error"))
                    require(issue.category in FailureCategory.ALL)
                    require(issue.message.isNotBlank() && issue.message.length <= 4096)
                    require((issue.reason?.length ?: 0) <= 128)
                    require((issue.userMessage?.length ?: 0) <= 512)
                    require((issue.upstreamCode?.length ?: 0) <= 64)
                    require((issue.recoveryAction?.length ?: 0) <= 128)
                    require(issue.affectedCapabilities.size <= MAX_ITEMS)
                    require(issue.affectedCapabilities.all { it.isNotBlank() && it.length <= 128 })
                    context.runtime.reportProblem(issue)
                }
                true
            }
            js.evaluate<Any?>("""
                Object.defineProperty(globalThis, "__sdkBound", { value: value => {
                    let nodes = 0, text = 0;
                    const ancestors = new Set();
                    function fail(message) {
                        const error = Error(message);
                        error.category = "InvalidResponse";
                        throw error;
                    }
                    function visit(v, depth) {
                        if (++nodes > 20000 || depth > 16) fail("Result structure limit");
                        if (typeof v === "string") {
                            text += v.length * 3;
                            if (text > 4194304) fail("Result string limit");
                        } else if (v !== null && typeof v === "object") {
                            if (ancestors.has(v)) fail("Cyclic result");
                            ancestors.add(v);
                            const keys = Object.keys(v);
                            if (keys.length > 500) fail("Result item limit");
                            for (const key of keys) visit(v[key], depth + 1);
                            ancestors.delete(v);
                        } else if (v !== null && v !== undefined &&
                            !["boolean", "number"].includes(typeof v)) fail("Invalid result value");
                    }
                    visit(value, 0);
                    return value;
                }, writable: false, configurable: false });
                // QuickJS-kt reads the backing buffer of Int8Array, ignoring the view's range.
                const crypto = (() => {
                    const signedBytes = (bytes, max) => {
                        if (!(bytes instanceof Int8Array || bytes instanceof Uint8Array))
                            throw new TypeError("Expected typed bytes");
                        if (bytes.byteLength > max) throw new RangeError("Crypto input limit");
                        if (bytes.byteOffset !== 0 || bytes.byteLength !== bytes.buffer.byteLength)
                            return new Int8Array(bytes);
                        return new Int8Array(bytes.buffer, bytes.byteOffset, bytes.byteLength);
                    };
                    return Object.freeze({
                        randomBytes: __sdkRandomBytes,
                        async hmacSha256(key, message) {
                            return __sdkHmacSha256(signedBytes(key, 4096), signedBytes(message, $MAX_BYTES));
                        },
                        async md5(bytes) { return __sdkMd5(signedBytes(bytes, $MAX_BYTES)); },
                        async aesCbcEncrypt(key, iv, data) {
                            return __sdkAesCbc(signedBytes(key, 4096), signedBytes(iv, 16), signedBytes(data, $MAX_BYTES), false);
                        },
                        async aesCbcDecrypt(key, iv, data) {
                            return __sdkAesCbc(signedBytes(key, 4096), signedBytes(iv, 16), signedBytes(data, $MAX_BYTES), true);
                        },
                        async rsaSign(key, data, digest) {
                            return __sdkRsaSign(signedBytes(key, 65536), signedBytes(data, $MAX_BYTES), String(digest));
                        },
                        async rsaVerify(key, data, signature, digest) {
                            const result = await __sdkRsaVerify(signedBytes(key, 65536), signedBytes(data, $MAX_BYTES),
                                signedBytes(signature, 65536), String(digest));
                            return result[0] === 1;
                        }
                    });
                })();
                // console.* and context.log share one sink: the host log stream. No buffer is kept.
                const __fmt = v => {
                    if (typeof v === "string") return v.length > 512 ? v.slice(0, 512) + "..." : v;
                    if (v === null || v === undefined) return String(v);
                    if (typeof v === "number" || typeof v === "boolean") return String(v);
                    try {
                        const text = JSON.stringify(v);
                        return text === undefined ? String(v) : (text.length > 512 ? text.slice(0, 512) + "..." : text);
                    } catch (e) { return String(v); }
                };
                const __logLine = (level, args) => {
                    let line = "";
                    for (const value of args) {
                        const part = __fmt(value);
                        if (line.length + part.length + 1 > 4000) break;
                        line = line ? line + " " + part : part;
                    }
                    __sdkLog(level, line);
                };
                globalThis.console = Object.freeze({
                    log: (...args) => __logLine("info", args),
                    info: (...args) => __logLine("info", args),
                    warn: (...args) => __logLine("warn", args),
                    error: (...args) => __logLine("error", args),
                    debug: (...args) => __logLine("debug", args)
                });
                const __context = {
                    ...__sdkContext(),
                    http: __sdkHttp, sha256: __sdkSha256, text: __sdkText, utf8: __sdkUtf8,
                    crypto,
                    read: __sdkRead, write: __sdkWrite,
                    log: __sdkLog,
                    reportProblem: __sdkReportProblem
                };
                // Live hint: re-read on every access instead of freezing the boot-time snapshot.
                Object.defineProperty(__context, "hostState", { get: __sdkHostState, enumerable: true });
                globalThis.context = Object.freeze(__context);
                Object.freeze(context.settings);
            """.trimIndent())
            js.evaluate<Any?>(source)
            js.evaluate<Any?>("""
                if (!globalThis.provider || !Array.isArray(provider.capabilities))
                    throw Error("Expected globalThis.provider with capabilities");
            """.trimIndent())
            initialized = true
            return js
        } catch (e: Throwable) {
            js.close()
            engine.set(null)
            throw e
        }
    }

    private suspend fun <T> invoke(program: String, input: Map<String, Any?>, decode: (Map<String, Any?>) -> T): T {
        check(!closed.get())
        return withContext(dispatcher) {
            mutex.withLock {
                check(!closed.get())
                request = input
                try {
                    val result = runtime().evaluate<JsObject>(program)
                    val values = valueObject(result)
                    values["__sdkFailure"]?.let {
                        throw structuredFailure(valueObject(it))
                    }
                    decode(values)
                } catch (e: CancellationException) { throw e }
                catch (e: QuickJsInterruptedException) {
                    throw ProviderException(Failure(FailureCategory.TIMEOUT, "JS execution budget exceeded"))
                } finally { request = emptyMap() }
            }
        }
    }

    // Method names come only from these constants; neither code nor data is interpolated.
    override suspend fun capabilities(): Capabilities =
        invoke("__sdkBound({ supported: provider.capabilities });", emptyMap(), Capabilities::fromValues)
    override suspend fun search(request: SearchRequest): TrackPage =
        business("search", request.values(), TrackPage::fromValues)
    override suspend fun get(request: IdRequest): Track =
        business("get", request.values(), Track::fromValues)
    override suspend fun getMany(request: BatchRequest): TrackBatch =
        if (Capability.BATCH in capabilities().supported) business("getMany", request.values(), TrackBatch::fromValues)
        else super.getMany(request)
    override suspend fun resolve(request: ResolveRequest): MediaResource =
        business("resolve", request.values(), MediaResource::fromValues)
    override suspend fun getLyrics(request: IdRequest): Lyrics =
        business("getLyrics", request.values(), Lyrics::fromValues)
    override suspend fun searchPlaylists(request: SearchRequest): PlaylistPage =
        business("searchPlaylists", request.values(), PlaylistPage::fromValues)
    override suspend fun getPlaylist(request: IdRequest): Playlist =
        business("getPlaylist", request.values(), Playlist::fromValues)
    override suspend fun getPlaylistTracks(request: PagedIdRequest): TrackPage =
        business("getPlaylistTracks", request.values(), TrackPage::fromValues)
    override suspend fun getUserPlaylists(request: PagedIdRequest): PlaylistPage =
        business("getUserPlaylists", request.values(), PlaylistPage::fromValues)
    override suspend fun searchAlbums(request: SearchRequest): AlbumPage =
        business("searchAlbums", request.values(), AlbumPage::fromValues)
    override suspend fun getAlbum(request: IdRequest): AlbumDetails =
        business("getAlbum", request.values(), AlbumDetails::fromValues)
    override suspend fun searchArtists(request: SearchRequest): ArtistPage =
        business("searchArtists", request.values(), ArtistPage::fromValues)
    override suspend fun getArtist(request: IdRequest): CatalogArtist =
        business("getArtist", request.values(), CatalogArtist::fromValues)
    override suspend fun getArtistTracks(request: PagedIdRequest): TrackPage =
        business("getArtistTracks", request.values(), TrackPage::fromValues)
    override suspend fun getArtistAlbums(request: PagedIdRequest): AlbumPage =
        business("getArtistAlbums", request.values(), AlbumPage::fromValues)
    override suspend fun getRecommendedSongs(request: RecommendationsRequest): TrackPage =
        business("getRecommendedSongs", request.values(), TrackPage::fromValues)
    override suspend fun getRecommendedPlaylists(request: RecommendationsRequest): PlaylistPage =
        business("getRecommendedPlaylists", request.values(), PlaylistPage::fromValues)
    override suspend fun getPersonalizedPlaylists(request: RecommendationsRequest): PlaylistPage =
        business("getPersonalizedPlaylists", request.values(), PlaylistPage::fromValues)
    override suspend fun getTopPlaylists(request: PlaylistBrowseRequest): PlaylistPage =
        business("getTopPlaylists", request.values(), PlaylistPage::fromValues)
    override suspend fun getHighqualityPlaylists(request: PlaylistBrowseRequest): PlaylistPage =
        business("getHighqualityPlaylists", request.values(), PlaylistPage::fromValues)
    override suspend fun getPersonalizedNewSongs(request: RecommendationsRequest): TrackPage =
        business("getPersonalizedNewSongs", request.values(), TrackPage::fromValues)
    override suspend fun getBanners(request: Bytes): BannerPage =
        business("getBanners", request.values(), BannerPage::fromValues)
    override suspend fun getRankings(request: Bytes): RankingPage =
        business("getRankings", request.values(), RankingPage::fromValues)
    override suspend fun getNewAlbums(request: AlbumBrowseRequest): AlbumPage =
        business("getNewAlbums", request.values(), AlbumPage::fromValues)
    override suspend fun getTopSongs(request: TopSongsRequest): TrackPage =
        business("getTopSongs", request.values(), TrackPage::fromValues)
    override suspend fun getHotArtists(request: RecommendationsRequest): ArtistPage =
        business("getHotArtists", request.values(), ArtistPage::fromValues)
    override suspend fun getUserProfile(request: UserRequest): UserProfile =
        business("getUserProfile", request.values(), UserProfile::fromValues)
    override suspend fun getUserRecords(request: UserRecordsRequest): TrackPage =
        business("getUserRecords", request.values(), TrackPage::fromValues)
    override suspend fun getUserFollows(request: UserListRequest): ArtistPage =
        business("getUserFollows", request.values(), ArtistPage::fromValues)
    override suspend fun getUserFolloweds(request: UserListRequest): ArtistPage =
        business("getUserFolloweds", request.values(), ArtistPage::fromValues)
    override suspend fun getUserCloud(request: UserListRequest): TrackPage =
        business("getUserCloud", request.values(), TrackPage::fromValues)
    override suspend fun getLikeList(request: UserRequest): IdList =
        business("getLikeList", request.values(), IdList::fromValues)
    override suspend fun getUserAlbums(request: UserListRequest): AlbumPage =
        business("getUserAlbums", request.values(), AlbumPage::fromValues)
    override suspend fun deletePlaylist(request: IdRequest): MutationResult =
        business("deletePlaylist", request.values(), MutationResult::fromValues)
    override suspend fun subscribePlaylist(request: PlaylistSubscribeRequest): MutationResult =
        business("subscribePlaylist", request.values(), MutationResult::fromValues)
    override suspend fun addTracksToPlaylist(request: PlaylistTracksRequest): MutationResult =
        business("addTracksToPlaylist", request.values(), MutationResult::fromValues)
    override suspend fun removeTracksFromPlaylist(request: PlaylistTracksRequest): MutationResult =
        business("removeTracksFromPlaylist", request.values(), MutationResult::fromValues)
    override suspend fun renamePlaylist(request: PlaylistNameRequest): MutationResult =
        business("renamePlaylist", request.values(), MutationResult::fromValues)
    override suspend fun createPlaylist(request: CreatePlaylistRequest): MutationResult =
        business("createPlaylist", request.values(), MutationResult::fromValues)
    override suspend fun likeSong(request: SongLikeRequest): MutationResult =
        business("likeSong", request.values(), MutationResult::fromValues)
    override suspend fun dislikeSong(request: IdRequest): MutationResult =
        business("dislikeSong", request.values(), MutationResult::fromValues)
    override suspend fun deleteUserCloud(request: BatchRequest): MutationResult =
        business("deleteUserCloud", request.values(), MutationResult::fromValues)
    override suspend fun getComments(request: CommentPageRequest): CommentPage =
        business("getComments", request.values(), CommentPage::fromValues)
    override suspend fun getFloorComments(request: CommentFloorRequest): CommentFloorPage =
        business("getFloorComments", request.values(), CommentFloorPage::fromValues)
    override suspend fun postComment(request: PostCommentRequest): CreatedComment =
        business("postComment", request.values(), CreatedComment::fromValues)
    override suspend fun likeComment(request: CommentLikeRequest): MutationResult =
        business("likeComment", request.values(), MutationResult::fromValues)
    override suspend fun getPersonalFm(request: Bytes): TrackPage =
        business("getPersonalFm", request.values(), TrackPage::fromValues)
    override suspend fun getPersonalFmMode(request: FmModeRequest): TrackPage =
        business("getPersonalFmMode", request.values(), TrackPage::fromValues)
    override suspend fun getSimilarSongs(request: SimilarSongsRequest): TrackPage =
        business("getSimilarSongs", request.values(), TrackPage::fromValues)
    override suspend fun getIntelligenceSongs(request: IntelligenceSongsRequest): TrackPage =
        business("getIntelligenceSongs", request.values(), TrackPage::fromValues)
    override suspend fun subscribeAlbum(request: AlbumSubscribeRequest): MutationResult =
        business("subscribeAlbum", request.values(), MutationResult::fromValues)
    override suspend fun getHotSearches(request: Bytes): KeywordPage =
        business("getHotSearches", request.values(), KeywordPage::fromValues)
    override suspend fun getSearchSuggestions(request: SearchSuggestionRequest): SuggestionPage =
        business("getSearchSuggestions", request.values(), SuggestionPage::fromValues)
    override suspend fun scrobble(request: ScrobbleRequest): MutationResult =
        business("scrobble", request.values(), MutationResult::fromValues)
    override suspend fun getCurrentAccount(request: Bytes): AccountSession =
        business("getCurrentAccount", request.values(), AccountSession::fromValues)
    override suspend fun authenticate(request: AuthActionRequest): AuthActionResult =
        business("authenticate", request.values(), AuthActionResult::fromValues)

    private suspend fun <T> business(method: String, input: Map<String, Any?>, decode: (Map<String, Any?>) -> T): T =
        invoke(BUSINESS, mapOf("method" to method, "input" to input), decode)

    /**
     * Normalize an author-thrown JS error into the typed failure contract.
     * Unknown categories become Runtime; out-of-range optional fields are dropped
     * instead of failing the whole call.
     */
    private fun structuredFailure(values: Map<String, Any?>): ProviderException {
        val reported = Failure.fromValues(values)
        val category = reported.category.takeIf { it in FailureCategory.ALL } ?: FailureCategory.RUNTIME
        val message = reported.message.takeIf { it.isNotBlank() && it.length <= 4096 }
            ?: "Provider request failed"
        val raw = Problem.fromValues(values)
        val problem = Problem(
            category = category,
            message = message,
            reason = raw.reason?.takeIf { it.isNotBlank() && it.length <= 128 },
            userMessage = raw.userMessage?.takeIf { it.isNotBlank() && it.length <= 512 },
            upstreamCode = raw.upstreamCode?.takeIf { it.isNotBlank() && it.length <= 64 },
            retryable = raw.retryable,
            retryAfterMs = raw.retryAfterMs?.takeIf { it in 0..86_400_000L },
            recoveryAction = raw.recoveryAction?.takeIf { it.isNotBlank() && it.length <= 128 },
        )
        return ProviderException(Failure(category, message), problem)
    }

    override suspend fun <T> extendedBusiness(
        method: String, input: Map<String, Any?>, decode: (Map<String, Any?>) -> T,
    ): T = business(method, input, decode)

    override suspend fun close() {
        if (!closed.compareAndSet(false, true)) return
        engine.get()?.interruptEvaluation()
        try {
            withContext(dispatcher + NonCancellable) {
                mutex.withLock { engine.getAndSet(null)?.close() }
            }
        } finally { dispatcher.close() }
    }

    companion object {
        private val LOG_LEVELS = setOf("debug", "info", "warn", "error")
        private const val BUSINESS = """
            try {
                const request = __sdkRequest();
                __sdkBound(await provider[request.method](request.input, context));
            }
            catch (e) {
                if (e instanceof InternalError) throw e;
                const text = (v, max) => typeof v === "string" && v.length > 0 ? v.slice(0, max) : undefined;
                const flag = v => typeof v === "boolean" ? v : undefined;
                const ms = v => Number.isSafeInteger(v) && v >= 0 && v <= 86400000 ? v : undefined;
                // Keep the stack: without it a provider bug is one anonymous sentence.
                const withStack = (message) => {
                    const stack = typeof e.stack === "string" ? e.stack.trim() : "";
                    if (!stack) return message;
                    const room = 4096 - message.length - 1;
                    return room <= 0 ? message : message + "\n" + stack.slice(0, room);
                };
                ({ __sdkFailure: {
                    category: text(e.category, 128) || "Runtime",
                    message: withStack(text(e.message, 2048) || text(String(e), 2048) || "Provider request failed"),
                    reason: text(e.reason, 128),
                    userMessage: text(e.userMessage, 512),
                    upstreamCode: text(e.upstreamCode, 64),
                    retryable: flag(e.retryable),
                    retryAfterMs: ms(e.retryAfterMs),
                    recoveryAction: text(e.recoveryAction, 128)
                } });
            }
        """
    }
}
