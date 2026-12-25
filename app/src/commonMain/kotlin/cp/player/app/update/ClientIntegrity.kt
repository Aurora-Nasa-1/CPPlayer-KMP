package cp.player.app.update

import cp.player.app.integrity.computeLocalClientSha256
import cp.player.app.platform.desktopPlatform
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.version.AppUpstream
import cp.player.app.version.AppVersion
import cp.player.app.version.UpstreamKind
import cp.player.app.version.UpstreamRepository
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.createHttpClient
import cp.player.core.util.currentTimeMillis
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Release 资产里的统一完整性清单（`app-integrity.json`）。 */
@Serializable
data class ClientIntegrityManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val entries: List<ClientIntegrityEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/** 单个版本 + 平台 + 渠道（+ 可选变体如 `deb` / `tar.gz`）的官方客户端指纹。 */
@Serializable
data class ClientIntegrityEntry(
    val version: String,
    val platform: String,
    val channel: String? = null,
    val sha256: String,
    val size: Long? = null,
    val variant: String? = null,
)

enum class IntegrityStatus {
    UNKNOWN,
    VERIFIED,
    MISMATCH,
    UNAVAILABLE,
    UNVERIFIED,
    UNOFFICIAL,
}

/** 当前平台在云端完整性清单里的平台标识。 */
fun currentPlatformKey(): String =
    if (isAndroidPlatform()) "android" else desktopPlatform()

/**
 * 一次客户端完整性校验的结果。
 *
 * @param warningRequired 是否应该向用户弹出「可能是不完整版或非官方版」的强提示。
 *   分支构建（[AppUpstream.isOfficialBuild] 为 false）与本地开发运行永远为 false，
 *   只保留「非官方版本」小字标签。
 */
data class IntegrityResult(
    val status: IntegrityStatus,
    val localSha256: String? = null,
    val expectedSha256: String? = null,
    val repositoryUrl: String? = null,
    val versionName: String = AppVersion.versionName,
    val platform: String = currentPlatformKey(),
    val checkedAtMs: Long = 0L,
    val detail: String? = null,
    val warningRequired: Boolean = false,
)

/** 清单解析 / 查询的纯函数结果（便于单元测试与对抗边界测试）。 */
internal sealed interface IntegrityManifestParse {
    data class Ok(val manifest: ClientIntegrityManifest) : IntegrityManifestParse
    data class Invalid(val reason: String) : IntegrityManifestParse
}

internal sealed interface IntegrityEntryLookup {
    data class Found(val entries: List<ClientIntegrityEntry>) : IntegrityEntryLookup
    data object MissingVersion : IntegrityEntryLookup
    data object MissingPlatform : IntegrityEntryLookup
}

/**
 * 客户端完整性校验管理器。
 *
 * ## 校验链路
 * 1. 读取当前生效更新源（用户自定义仓库优先，否则编译期 [AppUpstream]）；
 * 2. 通过 Release API 按当前版本 tag（`v<version>` / `debug-v<version>`）查询对应 Release 资产：
 *    - 读取统一的 `app-integrity.json`（CI 自动合并各平台哈希并发布到 Release）；
 *    - Android 若无清单资产，再回退到 `.apk` 资产的 GitHub 原生 `digest` 或同名 `.sha256` 资产；
 * 3. 在 IO 线程计算本地客户端指纹 [computeLocalClientSha256]；
 * 4. 按 `(version, platform, channel)` 匹配条目（支持 Linux `deb`/`tar.gz` 多变体）并做常量时间比较；
 * 5. 不一致时立即关闭自动检查更新并写入持久化锁存，防止重启或改设置绕过。
 *
 * ## 对抗设计
 * - **不信任本地缓存**：每次校验都重新计算本地指纹；缓存只用于启动时先展示上次结果。
 * - **锁存不可被网络失败清除**：云端不可达时保留上次 MISMATCH 结论与锁存，不因断网放行。
 * - **清单严格校验**：限制大小与条目数、拒绝非法哈希与重复键（防止歧义条目绕过匹配）。
 * - **分支/本地开发不误报**：非官方构建只打「非官方版本」标签，不弹警告；
 *   Release 尚未发布本平台校验资产时视为「未校验」，允许继续自动更新。
 * - **不能阻止一切**：客户端校验无法防御彻底重编译并移除校验逻辑的攻击者；
 *   它能发现的是不完整下载、替换文件/资源、二次打包、版本号冒充等常见篡改。
 */
object ClientIntegrityManager {
    private const val MAX_MANIFEST_CHARS = 512 * 1024
    private const val MAX_SIDECAR_CHARS = 4 * 1024
    private const val MAX_ENTRIES = 5000
    private const val DETAIL_MAX_CHARS = 300
    private val sha256Regex = Regex("^[0-9a-fA-F]{64}$")
    private val versionRegex = Regex("^[0-9A-Za-z][0-9A-Za-z._+-]{0,63}$")
    private val variantRegex = Regex("^[0-9A-Za-z._-]{1,32}$")
    private val allowedPlatforms = setOf("windows", "linux", "macos", "android", "wasm")
    private val allowedChannels = setOf("stable", "debug")

    private val json = Json { ignoreUnknownKeys = false; isLenient = false }
    private val releaseJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client: HttpClient by lazy { createHttpClient() }
    private val mutex = Mutex()

    @Serializable
    private data class ReleaseMeta(
        @SerialName("tag_name") val tagName: String = "",
        val draft: Boolean = false,
        val assets: List<ReleaseAssetMeta> = emptyList(),
    )

    @Serializable
    private data class ReleaseAssetMeta(
        val name: String = "",
        @SerialName("browser_download_url") val browserDownloadUrl: String = "",
        val size: Long? = null,
        val digest: String? = null,
    )

    private val _result = MutableStateFlow<IntegrityResult?>(null)
    val result: StateFlow<IntegrityResult?> = _result.asStateFlow()

    /** 是否应显示「非官方版本」小字（分支构建或用户自定义仓库）。 */
    fun isUnofficialLabelVisible(
        storage: cp.player.core.util.SettingsStorage = AppUpdateSettings.storage(),
    ): Boolean = !AppUpstream.isOfficialBuild || AppUpdateSource.isCustomRepoActive(storage)

    /** 读取上次持久化的校验结果（冷启动立即展示用；真正结论仍以 [verify] 为准）。 */
    fun loadPersisted(storage: cp.player.core.util.SettingsStorage = AppUpdateSettings.storage()): IntegrityResult {
        val status = storage.getString(AppUpdateSettings.KEY_INTEGRITY_STATUS)
            ?.let { runCatching { IntegrityStatus.valueOf(it) }.getOrNull() }
            ?: IntegrityStatus.UNKNOWN
        val result = IntegrityResult(
            status = status,
            localSha256 = storage.getString(AppUpdateSettings.KEY_INTEGRITY_LOCAL_SHA256),
            expectedSha256 = storage.getString(AppUpdateSettings.KEY_INTEGRITY_EXPECTED_SHA256),
            repositoryUrl = AppUpdateSource.activeRepository(storage).displayUrl,
            versionName = AppVersion.versionName,
            platform = currentPlatformKey(),
            checkedAtMs = storage.getString(AppUpdateSettings.KEY_INTEGRITY_CHECKED_AT_MS)?.toLongOrNull() ?: 0L,
            detail = storage.getString(AppUpdateSettings.KEY_INTEGRITY_DETAIL),
            warningRequired = false,
        )
        return result.copy(warningRequired = shouldWarnFor(result, storage))
    }

    /**
     * 执行一次完整校验（联网 + 本地哈希）。并发调用串行化，后一次总是重新计算。
     */
    suspend fun verify(): IntegrityResult = mutex.withLock {
        val storage = AppUpdateSettings.storage()
        val repo = AppUpdateSource.activeRepository(storage)
        val computed = runVerification(repo, storage)
        persist(storage, computed)
        _result.value = computed
        computed
    }

    private fun shouldWarnFor(result: IntegrityResult, storage: cp.player.core.util.SettingsStorage): Boolean {
        if (result.status != IntegrityStatus.MISMATCH) return false
        return isWarnEligible(storage)
    }

    /**
     * 是否允许弹出强警告：
     * - 官方上游编译（分支构建不弹，只显示非官方小字）；
     * - 非本地开发运行 / 非 debug 渠道（开发构建不打扰开发者）。
     */
    private fun isWarnEligible(storage: cp.player.core.util.SettingsStorage): Boolean =
        AppUpstream.isOfficialBuild && !AppVersion.isDesktopRun && !AppVersion.isDebugBuild

    private suspend fun runVerification(
        repo: UpstreamRepository,
        storage: cp.player.core.util.SettingsStorage,
    ): IntegrityResult {
        val now = currentTimeMillis()
        val warnEligible = isWarnEligible(storage)

        // 本地开发运行 / debug 渠道：只标记为非官方，不做强制校验，也不打扰开发者。
        if (AppVersion.isDesktopRun || AppVersion.isDebugBuild) {
            return IntegrityResult(
                status = if (AppUpstream.isOfficialBuild) IntegrityStatus.UNOFFICIAL else IntegrityStatus.UNOFFICIAL,
                repositoryUrl = repo.displayUrl,
                versionName = AppVersion.versionName,
                platform = currentPlatformKey(),
                checkedAtMs = now,
                detail = "development-build",
                warningRequired = false,
            )
        }

        val isForkBuild = !AppUpstream.isOfficialBuild
        val platform = currentPlatformKey()
        val manifestOutcome = fetchManifest(repo, AppVersion.versionName, platform, AppVersion.releaseChannel)
        val manifest = when (manifestOutcome) {
            is ManifestFetch.Ok -> manifestOutcome.manifest
            is ManifestFetch.Missing -> {
                // 对应版本的 Release 或本平台校验资产尚未发布：按「未校验」放行，不锁存也不弹窗。
                return IntegrityResult(
                    status = if (isForkBuild) IntegrityStatus.UNOFFICIAL else IntegrityStatus.UNVERIFIED,
                    repositoryUrl = repo.displayUrl,
                    versionName = AppVersion.versionName,
                    platform = platform,
                    checkedAtMs = now,
                    detail = manifestOutcome.reason,
                    warningRequired = false,
                )
            }
            is ManifestFetch.Unavailable -> {
                // 断网/云端异常：保留上次 MISMATCH 结论（锁存仍在），否则按「无法校验」处理。
                val persisted = loadPersisted(storage)
                if (storage.getString(AppUpdateSettings.KEY_TAMPER_LATCHED) == "true" &&
                    persisted.status == IntegrityStatus.MISMATCH
                ) {
                    return persisted.copy(
                        checkedAtMs = now,
                        detail = "offline; last verification mismatched: ${manifestOutcome.reason}",
                        warningRequired = warnEligible,
                    )
                }
                val status = when {
                    isForkBuild -> IntegrityStatus.UNOFFICIAL
                    repo.kind == UpstreamKind.CUSTOM -> IntegrityStatus.UNVERIFIED
                    else -> IntegrityStatus.UNAVAILABLE
                }
                return IntegrityResult(
                    status = status,
                    repositoryUrl = repo.displayUrl,
                    versionName = AppVersion.versionName,
                    platform = platform,
                    checkedAtMs = now,
                    detail = manifestOutcome.reason,
                    warningRequired = false,
                )
            }
        }

        val localHash = withContext(PlatformDispatchers.IO) { computeLocalClientSha256() }
        if (localHash == null) {
            return IntegrityResult(
                status = if (isForkBuild) IntegrityStatus.UNOFFICIAL else IntegrityStatus.UNAVAILABLE,
                repositoryUrl = repo.displayUrl,
                versionName = AppVersion.versionName,
                platform = platform,
                checkedAtMs = now,
                detail = "local-client-hash-unavailable",
                warningRequired = false,
            )
        }

        val lookup = lookupEntry(manifest, AppVersion.versionName, platform, AppVersion.releaseChannel)
        return when (lookup) {
            is IntegrityEntryLookup.Found -> {
                val localLower = localHash.lowercase()
                val matchedEntry = lookup.entries.firstOrNull { entry ->
                    constantTimeEqualsHex(localLower, entry.sha256.lowercase())
                }
                if (matchedEntry != null) {
                    AppUpdateSettings.onIntegrityVerified(storage)
                    IntegrityResult(
                        status = IntegrityStatus.VERIFIED,
                        localSha256 = localHash,
                        expectedSha256 = matchedEntry.sha256.lowercase(),
                        repositoryUrl = repo.displayUrl,
                        versionName = AppVersion.versionName,
                        platform = platform,
                        checkedAtMs = now,
                        detail = if (isForkBuild) "fork-build" else null,
                        warningRequired = false,
                    )
                } else {
                    val expectedDisplay = lookup.entries.first().sha256.lowercase()
                    AppUpdateSettings.onIntegrityMismatch(storage)
                    IntegrityResult(
                        status = IntegrityStatus.MISMATCH,
                        localSha256 = localHash,
                        expectedSha256 = expectedDisplay,
                        repositoryUrl = repo.displayUrl,
                        versionName = AppVersion.versionName,
                        platform = platform,
                        checkedAtMs = now,
                        detail = "local client sha256 does not match release asset",
                        warningRequired = warnEligible,
                    )
                }
            }

            IntegrityEntryLookup.MissingPlatform -> {
                // 清单已有该版本的其他平台条目，却唯独缺少当前平台：
                // 官方构建按篡改/冒充处理；分支与自定义仓库不误报。
                if (!isForkBuild && repo.kind != UpstreamKind.CUSTOM) {
                    AppUpdateSettings.onIntegrityMismatch(storage)
                    IntegrityResult(
                        status = IntegrityStatus.MISMATCH,
                        localSha256 = localHash,
                        repositoryUrl = repo.displayUrl,
                        versionName = AppVersion.versionName,
                        platform = platform,
                        checkedAtMs = now,
                        detail = "release integrity asset has this version but no entry for current platform",
                        warningRequired = warnEligible,
                    )
                } else {
                    IntegrityResult(
                        status = if (isForkBuild) IntegrityStatus.UNOFFICIAL else IntegrityStatus.UNVERIFIED,
                        localSha256 = localHash,
                        repositoryUrl = repo.displayUrl,
                        versionName = AppVersion.versionName,
                        platform = platform,
                        checkedAtMs = now,
                        detail = "no release integrity entry for current platform",
                        warningRequired = false,
                    )
                }
            }

            IntegrityEntryLookup.MissingVersion -> {
                // 清单尚未收录当前版本：可能是发布流水线尚未刷新清单，按「未校验」放行，
                // 不锁存也不弹窗（避免新版本刚发布时全员误报）。
                IntegrityResult(
                    status = if (isForkBuild) IntegrityStatus.UNOFFICIAL else IntegrityStatus.UNVERIFIED,
                    localSha256 = localHash,
                    repositoryUrl = repo.displayUrl,
                    versionName = AppVersion.versionName,
                    platform = platform,
                    checkedAtMs = now,
                    detail = "release integrity asset has no entry for this version yet",
                    warningRequired = false,
                )
            }
        }
    }

    private fun persist(storage: cp.player.core.util.SettingsStorage, result: IntegrityResult) {
        storage.putString(AppUpdateSettings.KEY_INTEGRITY_STATUS, result.status.name)
        result.localSha256?.let { storage.putString(AppUpdateSettings.KEY_INTEGRITY_LOCAL_SHA256, it) }
            ?: storage.remove(AppUpdateSettings.KEY_INTEGRITY_LOCAL_SHA256)
        result.expectedSha256?.let { storage.putString(AppUpdateSettings.KEY_INTEGRITY_EXPECTED_SHA256, it) }
            ?: storage.remove(AppUpdateSettings.KEY_INTEGRITY_EXPECTED_SHA256)
        storage.putString(AppUpdateSettings.KEY_INTEGRITY_CHECKED_AT_MS, result.checkedAtMs.toString())
        result.detail?.take(DETAIL_MAX_CHARS)?.let { storage.putString(AppUpdateSettings.KEY_INTEGRITY_DETAIL, it) }
            ?: storage.remove(AppUpdateSettings.KEY_INTEGRITY_DETAIL)
    }

    private sealed interface ManifestFetch {
        data class Ok(val manifest: ClientIntegrityManifest) : ManifestFetch
        data class Missing(val reason: String) : ManifestFetch
        data class Unavailable(val reason: String) : ManifestFetch
    }

    private fun releaseTagFor(version: String, channel: String): String =
        if (channel.equals("debug", ignoreCase = true)) "debug-v$version" else "v$version"

    private suspend fun fetchManifest(
        repo: UpstreamRepository,
        version: String,
        platform: String,
        channel: String,
    ): ManifestFetch = runCatchingExceptCancellation {
        val tag = releaseTagFor(version, channel)
        val releaseResp = client.get(repo.releaseByTagApiUrl(tag)) {
            timeout {
                connectTimeoutMillis = 6_000
                socketTimeoutMillis = 8_000
                requestTimeoutMillis = 10_000
            }
            header(HttpHeaders.Accept, "application/vnd.github.v3+json")
            header(HttpHeaders.UserAgent, "CPPlayer/${AppVersion.versionName}")
        }
        if (releaseResp.status == HttpStatusCode.NotFound) {
            return@runCatchingExceptCancellation ManifestFetch.Missing("release $tag not found")
        }
        if (!releaseResp.status.isSuccess()) {
            return@runCatchingExceptCancellation ManifestFetch.Unavailable("HTTP ${releaseResp.status.value}")
        }
        val release = runCatching { releaseJson.decodeFromString<ReleaseMeta>(releaseResp.bodyAsText()) }
            .getOrNull() ?: return@runCatchingExceptCancellation ManifestFetch.Unavailable("malformed release metadata")
        if (release.draft) {
            return@runCatchingExceptCancellation ManifestFetch.Missing("release $tag is draft")
        }

        // 1. 读取 Release 下的统一清单资产 app-integrity.json
        val manifestAsset = release.assets.firstOrNull { it.name.equals("app-integrity.json", ignoreCase = true) }
        if (manifestAsset != null) {
            val url = manifestAsset.browserDownloadUrl.trim()
            if (!url.startsWith("https://", ignoreCase = true)) {
                return@runCatchingExceptCancellation ManifestFetch.Unavailable("insecure integrity asset url")
            }
            val assetResp = client.get(url) {
                timeout {
                    connectTimeoutMillis = 6_000
                    socketTimeoutMillis = 8_000
                    requestTimeoutMillis = 10_000
                }
                header(HttpHeaders.Accept, "application/json")
                header(HttpHeaders.UserAgent, "CPPlayer/${AppVersion.versionName}")
            }
            if (!assetResp.status.isSuccess()) {
                return@runCatchingExceptCancellation ManifestFetch.Unavailable("HTTP ${assetResp.status.value} fetching ${manifestAsset.name}")
            }
            val raw = assetResp.bodyAsText()
            if (raw.length > MAX_MANIFEST_CHARS) {
                return@runCatchingExceptCancellation ManifestFetch.Unavailable("integrity asset too large")
            }
            return@runCatchingExceptCancellation when (val parsed = parseIntegrityManifest(raw)) {
                is IntegrityManifestParse.Ok -> ManifestFetch.Ok(parsed.manifest)
                is IntegrityManifestParse.Invalid -> ManifestFetch.Unavailable("invalid manifest: ${parsed.reason}")
            }
        }

        // 3. Android 回退：直接读取 Release 中对应 APK 资产的原生 digest 或 .sha256 sidecar 资产
        if (platform.equals("android", ignoreCase = true)) {
            val apkAsset = release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
                .let { candidates ->
                    candidates.firstOrNull { it.name.endsWith("-debug.apk", ignoreCase = true) && channel.equals("debug", ignoreCase = true) }
                        ?: candidates.firstOrNull()
                }
            if (apkAsset != null) {
                val nativeDigest = apkAsset.digest
                    ?.removePrefix("sha256:")
                    ?.trim()
                    ?.takeIf { sha256Regex.matches(it) }
                if (nativeDigest != null) {
                    return@runCatchingExceptCancellation ManifestFetch.Ok(
                        ClientIntegrityManifest(
                            entries = listOf(
                                ClientIntegrityEntry(
                                    version = version,
                                    platform = "android",
                                    channel = channel.lowercase(),
                                    sha256 = nativeDigest.lowercase(),
                                    size = apkAsset.size,
                                ),
                            ),
                        ),
                    )
                }
                val sidecar = release.assets.firstOrNull {
                    it.name.equals("${apkAsset.name}.sha256", ignoreCase = true)
                }
                if (sidecar != null && sidecar.browserDownloadUrl.startsWith("https://", ignoreCase = true)) {
                    val sidecarResp = client.get(sidecar.browserDownloadUrl) {
                        timeout {
                            connectTimeoutMillis = 6_000
                            socketTimeoutMillis = 8_000
                            requestTimeoutMillis = 10_000
                        }
                        header(HttpHeaders.UserAgent, "CPPlayer/${AppVersion.versionName}")
                    }
                    if (sidecarResp.status.isSuccess()) {
                        val text = sidecarResp.bodyAsText().take(MAX_SIDECAR_CHARS)
                        val token = text.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                        if (sha256Regex.matches(token)) {
                            return@runCatchingExceptCancellation ManifestFetch.Ok(
                                ClientIntegrityManifest(
                                    entries = listOf(
                                        ClientIntegrityEntry(
                                            version = version,
                                            platform = "android",
                                            channel = channel.lowercase(),
                                            sha256 = token.lowercase(),
                                            size = apkAsset.size,
                                        ),
                                    ),
                                ),
                            )
                        }
                    }
                }
            }
        }

        ManifestFetch.Missing("release $tag has no integrity asset for $platform")
    }.getOrElse { err ->
        ManifestFetch.Unavailable(err.message ?: err::class.simpleName ?: "network error")
    }

    /** 严格解析云端完整性清单；任何异常条目都使整份清单失效（避免歧义绕过）。 */
    internal fun parseIntegrityManifest(raw: String): IntegrityManifestParse {
        if (raw.length > MAX_MANIFEST_CHARS) {
            return IntegrityManifestParse.Invalid("manifest too large")
        }
        val manifest = runCatching { json.decodeFromString<ClientIntegrityManifest>(raw) }
            .getOrNull() ?: return IntegrityManifestParse.Invalid("malformed json")
        if (manifest.schemaVersion != ClientIntegrityManifest.CURRENT_SCHEMA_VERSION) {
            return IntegrityManifestParse.Invalid("unsupported schemaVersion ${manifest.schemaVersion}")
        }
        if (manifest.entries.size > MAX_ENTRIES) {
            return IntegrityManifestParse.Invalid("too many entries")
        }
        val seen = HashSet<String>()
        for (entry in manifest.entries) {
            val version = entry.version.trim()
            val platform = entry.platform.trim().lowercase()
            val channel = entry.channel?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            val variant = entry.variant?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            if (!versionRegex.matches(version)) return IntegrityManifestParse.Invalid("invalid version")
            if (platform !in allowedPlatforms) return IntegrityManifestParse.Invalid("invalid platform")
            if (channel != null && channel !in allowedChannels) {
                return IntegrityManifestParse.Invalid("invalid channel")
            }
            if (variant != null && !variantRegex.matches(variant)) {
                return IntegrityManifestParse.Invalid("invalid variant")
            }
            if (!sha256Regex.matches(entry.sha256.trim())) {
                return IntegrityManifestParse.Invalid("invalid sha256")
            }
            if (entry.size != null && entry.size < 0) return IntegrityManifestParse.Invalid("invalid size")
            val key = "${version.lowercase()}|$platform|${channel ?: "*"}|${variant ?: "*"}"
            if (!seen.add(key)) return IntegrityManifestParse.Invalid("duplicate entry key")
        }
        return IntegrityManifestParse.Ok(manifest)
    }

    internal fun lookupEntry(
        manifest: ClientIntegrityManifest,
        version: String,
        platform: String,
        channel: String,
    ): IntegrityEntryLookup {
        val targetVersion = version.trim().lowercase()
        val targetPlatform = platform.trim().lowercase()
        val targetChannel = channel.trim().lowercase()
        val sameVersion = manifest.entries.filter {
            it.version.trim().equals(targetVersion, ignoreCase = true)
        }
        if (sameVersion.isEmpty()) return IntegrityEntryLookup.MissingVersion
        val platformEntries = sameVersion.filter {
            it.platform.trim().equals(targetPlatform, ignoreCase = true)
        }
        if (platformEntries.isEmpty()) return IntegrityEntryLookup.MissingPlatform
        // 渠道精确匹配优先，其次通配（channel == null）；同一平台允许多个变体（如 Linux deb / tar.gz）。
        val exactChannel = platformEntries.filter {
            it.channel?.trim()?.equals(targetChannel, ignoreCase = true) == true
        }
        val matched = exactChannel.ifEmpty {
            platformEntries.filter { it.channel.isNullOrBlank() }
        }
        return if (matched.isNotEmpty()) {
            IntegrityEntryLookup.Found(
                matched.map { entry ->
                    entry.copy(
                        version = entry.version.trim(),
                        platform = entry.platform.trim().lowercase(),
                        channel = entry.channel?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                        sha256 = entry.sha256.trim().lowercase(),
                        variant = entry.variant?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                    )
                },
            )
        } else {
            IntegrityEntryLookup.MissingPlatform
        }
    }

    /** 十六进制摘要比较：等长且逐字符异或累计为 0（常量时间，避免时序侧信道）。 */
    internal fun constantTimeEqualsHex(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].lowercaseChar().code xor b[i].lowercaseChar().code)
        }
        return diff == 0
    }
}
