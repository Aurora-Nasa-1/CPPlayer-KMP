package cp.player.core.flags

import cp.player.core.network.MirrorSourceConfig
import cp.player.core.sync.currentPlatformLabel
import cp.player.core.util.SettingsStorage
import cp.player.core.util.createHttpClient
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.runCatchingExceptCancellation
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

sealed interface RemoteConfigSyncStatus {
    data object Idle : RemoteConfigSyncStatus
    data object Syncing : RemoteConfigSyncStatus
    data class UpToDate(val revision: Long, val fromCache: Boolean, val sourceUrl: String?) : RemoteConfigSyncStatus
    data class Failed(val message: String) : RemoteConfigSyncStatus
}

data class RemoteConfigState(
    val document: RemoteConfigDocument? = null,
    val evaluated: EvaluatedRemoteConfig? = null,
    val installId: String = "",
    val revision: Long = 0L,
    val lastSyncedAtMs: Long = 0L,
    val lastSourceUrl: String? = null,
    val verifiedSignature: Boolean = false,
    val clockOffsetMs: Long = 0L,
    val status: RemoteConfigSyncStatus = RemoteConfigSyncStatus.Idle,
)

/**
 * 基于 GitHub 静态 CDN 与签名的客户端云控管理器。
 *
 * 特性：
 * - 多源容灾端点（GitHub Pages → jsDelivr → GitHub Raw）+ `ETag` 304 省流缓存；
 * - RSA-SHA256 验签（编译期注入 `REMOTE_CONFIG_PUBLIC_KEY` 时强制验签，未注入公钥时可用于本地/开源构建兼容）；
 * - 磁盘缓存优先（冷启动同步读盘、异步后台刷新，不阻塞首屏）；
 * - 利用 HTTP `Date` 响应头做轻量端上时钟校准，减少系统时间偏差对时间阶梯灰度的影响。
 */
object RemoteConfigManager {

    const val STORAGE_NAMESPACE = "cp_remote_config_v1"
    private const val KEY_CACHED_RAW = "cached_raw_json"
    private const val KEY_CACHED_ETAG = "cached_etag"
    private const val KEY_LAST_FETCH_AT = "last_fetch_at_ms"
    private const val KEY_LAST_SOURCE = "last_source_url"
    private const val KEY_CLOCK_OFFSET = "clock_offset_ms"

    /** 官方 GitHub 回退链（Pages → jsDelivr → Raw）。 */
    val GITHUB_ENDPOINTS: List<String> = listOf(
        "https://aurora-nasa-1.github.io/CPPlayer-KMP/remote-config/v1/config.json",
        "https://cdn.jsdelivr.net/gh/Aurora-Nasa-1/CPPlayer-KMP@main/remote-config/v1/config.json",
        "https://raw.githubusercontent.com/Aurora-Nasa-1/CPPlayer-KMP/main/remote-config/v1/config.json",
    )

    /** 默认多源拉取回退链，按国内可用性与 CDN 优先顺序排列。 */
    val DEFAULT_ENDPOINTS: List<String> = GITHUB_ENDPOINTS

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: HttpClient by lazy { createHttpClient() }
    private val fetchMutex = Mutex()

    private val _state = MutableStateFlow(RemoteConfigState())
    val state: StateFlow<RemoteConfigState> = _state.asStateFlow()

    private var configStorage: SettingsStorage? = null
    private var customEndpoints: List<String>? = null
    private var appVersion: String = "1.0.0"
    private var releaseChannel: String = "stable"
    private var platform: String = currentPlatformLabel()
    private var installId: String = ""
    private var accountUid: String? = null
    private var activeProviderId: String? = null
    private var bucketOverride: Int? = null
    private var publicKeyOverride: String? = null

    /**
     * 初始化云控上下文并立即从本地缓存恢复上次已验签的配置（同步、零网络阻塞）。
     */
    fun init(
        appVersion: String,
        releaseChannel: String,
        platform: String = currentPlatformLabel(),
        installId: String = InstallIdentity.getOrCreate(),
        storage: SettingsStorage? = null,
        endpoints: List<String> = DEFAULT_ENDPOINTS,
        publicKeyBase64: String? = null,
    ) {
        this.appVersion = appVersion.trim().ifEmpty { "1.0.0" }
        this.releaseChannel = releaseChannel.trim().ifEmpty { "stable" }
        this.platform = platform.trim().ifEmpty { currentPlatformLabel() }
        this.installId = installId.trim()
        this.customEndpoints = endpoints
            .filter { it.isNotBlank() }
            .takeIf { it.isNotEmpty() && it != DEFAULT_ENDPOINTS }
        this.publicKeyOverride = publicKeyBase64
        val resolvedStorage = storage ?: this.configStorage ?: defaultSettingsStorage(STORAGE_NAMESPACE)
        this.configStorage = resolvedStorage

        restoreFromCache(resolvedStorage)
    }

    fun updateSessionContext(
        accountUid: String? = this.accountUid,
        activeProviderId: String? = this.activeProviderId,
        bucketOverride: Int? = this.bucketOverride,
    ) {
        this.accountUid = accountUid?.takeIf { it.isNotBlank() }
        this.activeProviderId = activeProviderId?.takeIf { it.isNotBlank() }
        this.bucketOverride = bucketOverride?.coerceIn(0, RemoteConfigCrypto.BUCKET_SPACE - 1)
        reEvaluateCurrentDocument()
    }

    /** 当前经过 HTTP Date 校准后的可信时间戳（毫秒）。 */
    fun trustedNowMillis(): Long = currentTimeMillis() + _state.value.clockOffsetMs

    /** 构造当前设备上下文，供调试面板和外部调用方查询分桶或预览求值。 */
    fun currentContext(): RemoteConfigContext = RemoteConfigContext(
        platform = platform,
        releaseChannel = releaseChannel,
        appVersion = appVersion,
        installId = installId,
        accountUid = accountUid,
        activeProviderId = activeProviderId,
        nowMillis = trustedNowMillis(),
        bucketOverride = bucketOverride,
    )

    /** 计算本机在指定 `salt` 下的确定性万分位桶号（`0..9999`）。 */
    fun bucketFor(salt: String): Int {
        val id = installId.ifBlank { InstallIdentity.getOrCreate() }
        return RemoteConfigCrypto.bucketOf(id, salt)
    }

    /**
     * 按 TTL 节流或强制从 GitHub / CDN 刷新远端配置。
     */
    suspend fun refresh(force: Boolean = false): RemoteConfigState = fetchMutex.withLock {
        val storage = configStorage ?: defaultSettingsStorage(STORAGE_NAMESPACE).also { configStorage = it }
        val current = _state.value
        val now = currentTimeMillis()
        val ttlMs = (current.document?.ttlSeconds ?: RemoteConfigDocument.DEFAULT_TTL_SECONDS)
            .coerceIn(RemoteConfigDocument.MIN_TTL_SECONDS, RemoteConfigDocument.MAX_TTL_SECONDS) * 1_000L
        val lastFetchAt = storage.getString(KEY_LAST_FETCH_AT)?.toLongOrNull() ?: current.lastSyncedAtMs

        if (!force && current.document != null && lastFetchAt > 0L && (now - lastFetchAt) < ttlMs) {
            reEvaluateCurrentDocument()
            return _state.value
        }

        _state.value = _state.value.copy(status = RemoteConfigSyncStatus.Syncing)
        val cachedEtag = if (force) null else storage.getString(KEY_CACHED_ETAG)?.takeIf { it.isNotBlank() }
        var lastError = "all endpoints unreachable"

        val cacheBustToken = if (force) now else now / 60_000L
        val activeEndpoints = customEndpoints ?: MirrorSourceConfig.remoteConfigEndpoints(
            githubEndpoints = GITHUB_ENDPOINTS,
            cacheBustToken = cacheBustToken,
        )
        for (endpoint in activeEndpoints) {
            val attempt = runCatchingExceptCancellation {
                val response = client.get(endpoint) {
                    timeout {
                        connectTimeoutMillis = 6_000
                        socketTimeoutMillis = 8_000
                        requestTimeoutMillis = 10_000
                    }
                    header(HttpHeaders.Accept, "application/json")
                    header(HttpHeaders.UserAgent, "CPPlayer/$appVersion")
                    if (cachedEtag != null) {
                        header(HttpHeaders.IfNoneMatch, cachedEtag)
                    }
                }
                val serverDateMs = response.headers[HttpHeaders.Date]
                    ?.let { RemoteConfigCrypto.parseHttpDateMillis(it) }
                val clockOffset = serverDateMs?.let { it - currentTimeMillis() }
                    ?: _state.value.clockOffsetMs

                if (response.status == HttpStatusCode.NotModified && current.document != null) {
                    val syncedAt = currentTimeMillis()
                    storage.putString(KEY_LAST_FETCH_AT, syncedAt.toString())
                    storage.putString(KEY_LAST_SOURCE, endpoint)
                    storage.putString(KEY_CLOCK_OFFSET, clockOffset.toString())
                    val updated = _state.value.copy(
                        lastSyncedAtMs = syncedAt,
                        lastSourceUrl = endpoint,
                        clockOffsetMs = clockOffset,
                        status = RemoteConfigSyncStatus.UpToDate(
                            revision = current.revision,
                            fromCache = true,
                            sourceUrl = endpoint,
                        ),
                    )
                    _state.value = updated
                    reEvaluateCurrentDocument()
                    return _state.value
                }

                if (!response.status.isSuccess()) {
                    lastError = "HTTP ${response.status.value} from $endpoint"
                    return@runCatchingExceptCancellation false
                }

                val rawBody = response.bodyAsText()
                val parsed = parseAndVerify(rawBody)
                if (parsed == null) {
                    lastError = "Invalid payload or signature verification failed from $endpoint"
                    return@runCatchingExceptCancellation false
                }
                val (doc, verified) = parsed
                // 防止 CDN 回吐比当前更老的版本（降级回滚攻击 / 边缘缓存滞后）。
                if (current.document != null && doc.revision < current.document.revision) {
                    lastError = "Stale revision ${doc.revision} < ${current.document.revision} from $endpoint"
                    return@runCatchingExceptCancellation false
                }

                val syncedAt = currentTimeMillis()
                val newEtag = response.headers[HttpHeaders.ETag]
                storage.putString(KEY_CACHED_RAW, rawBody)
                if (!newEtag.isNullOrBlank()) storage.putString(KEY_CACHED_ETAG, newEtag) else storage.remove(KEY_CACHED_ETAG)
                storage.putString(KEY_LAST_FETCH_AT, syncedAt.toString())
                storage.putString(KEY_LAST_SOURCE, endpoint)
                storage.putString(KEY_CLOCK_OFFSET, clockOffset.toString())

                applyParsedDocument(
                    document = doc,
                    verifiedSignature = verified,
                    lastSyncedAtMs = syncedAt,
                    sourceUrl = endpoint,
                    clockOffsetMs = clockOffset,
                    fromCache = false,
                )
                return _state.value
            }
            attempt.exceptionOrNull()?.let { err ->
                lastError = err.message ?: err::class.simpleName ?: "network error"
            }
        }

        _state.value = _state.value.copy(status = RemoteConfigSyncStatus.Failed(lastError))
        return _state.value
    }

    /** 供测试或本地导入直接喂入原始配置 JSON（同样受公钥验签约束）。 */
    fun applyRawJson(rawJson: String, sourceUrl: String = "local-injection"): Boolean {
        val parsed = parseAndVerify(rawJson) ?: return false
        val (doc, verified) = parsed
        applyParsedDocument(
            document = doc,
            verifiedSignature = verified,
            lastSyncedAtMs = currentTimeMillis(),
            sourceUrl = sourceUrl,
            clockOffsetMs = _state.value.clockOffsetMs,
            fromCache = false,
        )
        return true
    }

    internal fun parseAndVerify(rawJson: String): Pair<RemoteConfigDocument, Boolean>? {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return null
        val activePublicKey = (publicKeyOverride ?: REMOTE_CONFIG_PUBLIC_KEY).trim()

        // 1. 优先尝试按签名信封解析
        val envelope = runCatching { json.decodeFromString<RemoteConfigEnvelope>(trimmed) }
            .getOrNull()
            ?.takeIf { it.payload.isNotBlank() }

        if (envelope != null) {
            if (envelope.schemaVersion != RemoteConfigDocument.CURRENT_SCHEMA_VERSION) return null
            val verified = if (activePublicKey.isNotEmpty()) {
                val sig = envelope.signature?.takeIf { it.isNotBlank() } ?: return null
                verifyRsaSha256Signature(
                    payloadBytes = envelope.payload.encodeToByteArray(),
                    signatureBase64 = sig,
                    publicKeyBase64 = activePublicKey,
                )
            } else {
                false
            }
            if (activePublicKey.isNotEmpty() && !verified) return null
            val doc = runCatching { json.decodeFromString<RemoteConfigDocument>(envelope.payload) }
                .getOrNull() ?: return null
            if (doc.schemaVersion != RemoteConfigDocument.CURRENT_SCHEMA_VERSION) return null
            return doc to verified
        }

        // 2. 纯明文文档仅在未编译注入公钥时允许（本地/开源未签发构建）；配置了公钥则强制拒绝未签名文档。
        if (activePublicKey.isNotEmpty()) return null
        val doc = runCatching { json.decodeFromString<RemoteConfigDocument>(trimmed) }.getOrNull() ?: return null
        if (doc.schemaVersion != RemoteConfigDocument.CURRENT_SCHEMA_VERSION) return null
        return doc to false
    }

    private fun restoreFromCache(storage: SettingsStorage) {
        val raw = storage.getString(KEY_CACHED_RAW) ?: run {
            _state.value = _state.value.copy(installId = installId)
            return
        }
        val parsed = parseAndVerify(raw) ?: run {
            _state.value = _state.value.copy(installId = installId)
            return
        }
        val (doc, verified) = parsed
        val lastSynced = storage.getString(KEY_LAST_FETCH_AT)?.toLongOrNull() ?: 0L
        val lastSource = storage.getString(KEY_LAST_SOURCE)
        val clockOffset = storage.getString(KEY_CLOCK_OFFSET)?.toLongOrNull() ?: 0L
        applyParsedDocument(
            document = doc,
            verifiedSignature = verified,
            lastSyncedAtMs = lastSynced,
            sourceUrl = lastSource,
            clockOffsetMs = clockOffset,
            fromCache = true,
        )
    }

    private fun applyParsedDocument(
        document: RemoteConfigDocument,
        verifiedSignature: Boolean,
        lastSyncedAtMs: Long,
        sourceUrl: String?,
        clockOffsetMs: Long,
        fromCache: Boolean,
    ) {
        val evaluated = RemoteConfigEvaluator.evaluate(
            document = document,
            context = currentContext().copy(nowMillis = currentTimeMillis() + clockOffsetMs),
        )
        _state.value = RemoteConfigState(
            document = document,
            evaluated = evaluated,
            installId = installId,
            revision = document.revision,
            lastSyncedAtMs = lastSyncedAtMs,
            lastSourceUrl = sourceUrl,
            verifiedSignature = verifiedSignature,
            clockOffsetMs = clockOffsetMs,
            status = RemoteConfigSyncStatus.UpToDate(
                revision = document.revision,
                fromCache = fromCache,
                sourceUrl = sourceUrl,
            ),
        )
        FeatureFlags.applyEvaluatedRemoteConfig(evaluated)
    }

    private fun reEvaluateCurrentDocument() {
        val current = _state.value
        val doc = current.document ?: return
        val evaluated = RemoteConfigEvaluator.evaluate(doc, currentContext())
        _state.value = current.copy(installId = installId, evaluated = evaluated)
        FeatureFlags.applyEvaluatedRemoteConfig(evaluated)
    }
}
