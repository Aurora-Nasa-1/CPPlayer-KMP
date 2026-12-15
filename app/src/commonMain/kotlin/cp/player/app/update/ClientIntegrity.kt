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
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 云端 `app-integrity.json` 清单。 */
@Serializable
data class ClientIntegrityManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val entries: List<ClientIntegrityEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/** 单个版本 + 平台 + 渠道的官方客户端指纹。 */
@Serializable
data class ClientIntegrityEntry(
    val version: String,
    val platform: String,
    val channel: String? = null,
    val sha256: String,
    val size: Long? = null,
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
    data class Found(val entry: ClientIntegrityEntry) : IntegrityEntryLookup
    data object MissingVersion : IntegrityEntryLookup
    data object MissingPlatform : IntegrityEntryLookup
}

/**
 * 客户端完整性校验管理器。
 *
 * ## 校验链路
 * 1. 读取当前生效更新源（用户自定义仓库优先，否则编译期 [AppUpstream]）；
 * 2. 从该仓库拉取 `app-integrity.json`（与更新发布走同一仓库，但不复用 Release 资产元数据，
 *    避免被篡改的 Release 元数据同时伪造哈希）；
 * 3. 在 IO 线程计算本地客户端指纹 [computeLocalClientSha256]；
 * 4. 按 `(version, platform, channel)` 精确匹配条目并做常量时间比较；
 * 5. 不一致时立即关闭自动检查更新并写入持久化锁存，防止重启或改设置绕过。
 *
 * ## 对抗设计
 * - **不信任本地缓存**：每次校验都重新计算本地指纹；缓存只用于启动时先展示上次结果。
 * - **锁存不可被网络失败清除**：云端不可达时保留上次 MISMATCH 结论与锁存，不因断网放行。
 * - **清单严格校验**：限制大小与条目数、拒绝非法哈希与重复键（防止歧义条目绕过匹配）。
 * - **分支/本地开发不误报**：非官方构建只打「非官方版本」标签，不弹警告；
 *   自定义仓库若尚未发布清单则视为「未校验」，允许继续自动更新。
 * - **不能阻止一切**：客户端校验无法防御彻底重编译并移除校验逻辑的攻击者；
 *   它能发现的是不完整下载、替换文件/资源、二次打包、版本号冒充等常见篡改。
 */
object ClientIntegrityManager {
    private const val MAX_MANIFEST_CHARS = 512 * 1024
    private const val MAX_ENTRIES = 5000
    private const val DETAIL_MAX_CHARS = 300
    private val sha256Regex = Regex("^[0-9a-fA-F]{64}$")
    private val versionRegex = Regex("^[0-9A-Za-z][0-9A-Za-z._+-]{0,63}$")
    private val allowedPlatforms = setOf("windows", "linux", "macos", "android", "wasm")
    private val allowedChannels = setOf("stable", "debug")

    private val json = Json { ignoreUnknownKeys = false; isLenient = false }
    private val client: HttpClient by lazy { createHttpClient() }
    private val mutex = Mutex()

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
        val manifestOutcome = fetchManifest(repo)
        val manifest = when (manifestOutcome) {
            is ManifestFetch.Ok -> manifestOutcome.manifest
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
                    platform = currentPlatformKey(),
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
                platform = currentPlatformKey(),
                checkedAtMs = now,
                detail = "local-client-hash-unavailable",
                warningRequired = false,
            )
        }

        val lookup = lookupEntry(manifest, AppVersion.versionName, currentPlatformKey(), AppVersion.releaseChannel)
        return when (lookup) {
            is IntegrityEntryLookup.Found -> {
                val expected = lookup.entry.sha256.lowercase()
                if (constantTimeEqualsHex(localHash.lowercase(), expected)) {
                    AppUpdateSettings.onIntegrityVerified(storage)
                    IntegrityResult(
                        status = IntegrityStatus.VERIFIED,
                        localSha256 = localHash,
                        expectedSha256 = expected,
                        repositoryUrl = repo.displayUrl,
                        versionName = AppVersion.versionName,
                        platform = currentPlatformKey(),
                        checkedAtMs = now,
                        detail = if (isForkBuild) "fork-build" else null,
                        warningRequired = false,
                    )
                } else {
                    AppUpdateSettings.onIntegrityMismatch(storage)
                    IntegrityResult(
                        status = IntegrityStatus.MISMATCH,
                        localSha256 = localHash,
                        expectedSha256 = expected,
                        repositoryUrl = repo.displayUrl,
                        versionName = AppVersion.versionName,
                        platform = currentPlatformKey(),
                        checkedAtMs = now,
                        detail = "local client sha256 does not match cloud manifest",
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
                        platform = currentPlatformKey(),
                        checkedAtMs = now,
                        detail = "cloud manifest has this version but no entry for current platform",
                        warningRequired = warnEligible,
                    )
                } else {
                    IntegrityResult(
                        status = if (isForkBuild) IntegrityStatus.UNOFFICIAL else IntegrityStatus.UNVERIFIED,
                        localSha256 = localHash,
                        repositoryUrl = repo.displayUrl,
                        versionName = AppVersion.versionName,
                        platform = currentPlatformKey(),
                        checkedAtMs = now,
                        detail = "no manifest entry for current platform",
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
                    platform = currentPlatformKey(),
                    checkedAtMs = now,
                    detail = "cloud manifest has no entry for this version yet",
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
        data class Unavailable(val reason: String) : ManifestFetch
    }

    private suspend fun fetchManifest(repo: UpstreamRepository): ManifestFetch =
        runCatchingExceptCancellation {
            val response = client.get(repo.integrityManifestUrl) {
                header(HttpHeaders.Accept, "application/json")
                header(HttpHeaders.UserAgent, "CPPlayer/${AppVersion.versionName}")
            }
            if (!response.status.isSuccess()) {
                return@runCatchingExceptCancellation ManifestFetch.Unavailable("HTTP ${response.status.value}")
            }
            val raw = response.bodyAsText()
            if (raw.length > MAX_MANIFEST_CHARS) {
                return@runCatchingExceptCancellation ManifestFetch.Unavailable("integrity manifest too large")
            }
            when (val parsed = parseIntegrityManifest(raw)) {
                is IntegrityManifestParse.Ok -> ManifestFetch.Ok(parsed.manifest)
                is IntegrityManifestParse.Invalid -> ManifestFetch.Unavailable("invalid manifest: ${parsed.reason}")
            }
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
            if (!versionRegex.matches(version)) return IntegrityManifestParse.Invalid("invalid version")
            if (platform !in allowedPlatforms) return IntegrityManifestParse.Invalid("invalid platform")
            if (channel != null && channel !in allowedChannels) {
                return IntegrityManifestParse.Invalid("invalid channel")
            }
            if (!sha256Regex.matches(entry.sha256.trim())) {
                return IntegrityManifestParse.Invalid("invalid sha256")
            }
            if (entry.size != null && entry.size < 0) return IntegrityManifestParse.Invalid("invalid size")
            val key = "${version.lowercase()}|$platform|${channel ?: "*"}"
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
        // 渠道精确匹配优先，其次通配（channel == null）。
        val matched = platformEntries.firstOrNull {
            it.channel?.trim()?.equals(targetChannel, ignoreCase = true) == true
        } ?: platformEntries.firstOrNull { it.channel.isNullOrBlank() }
        return if (matched != null) {
            IntegrityEntryLookup.Found(
                matched.copy(
                    version = matched.version.trim(),
                    platform = matched.platform.trim().lowercase(),
                    channel = matched.channel?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                    sha256 = matched.sha256.trim().lowercase(),
                ),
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
