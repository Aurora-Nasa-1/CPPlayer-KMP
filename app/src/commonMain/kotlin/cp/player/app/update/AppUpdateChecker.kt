package cp.player.app.update

import cp.player.app.version.AppVersion
import cp.player.app.version.UpstreamKind
import cp.player.app.version.UpstreamRepository
import cp.player.app.platform.desktopPlatform
import cp.player.app.platform.isAndroidPlatform
import cp.player.core.flags.RemoteConfigEvaluator
import cp.player.core.flags.RemoteConfigManager
import cp.player.core.network.MirrorSourceConfig
import cp.player.core.util.SemVer
import cp.player.core.util.createHttpClient
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.runCatchingExceptCancellation
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object AppUpdateChecker {

    data class UpdateAsset(
        val name: String,
        val downloadUrl: String,
        val sha256: String?,
        val size: Long?,
    )

    data class VersionChangelog(
        val versionName: String,
        val tagName: String,
        val changelog: String,
        val publishedAt: String? = null,
    )

    data class UpdateResult(
        val versionName: String,
        val versionCode: Int,
        val downloadUrl: String?,
        val changelog: String?,
        val publishedAt: String?,
        val releaseUrl: String,
        val assetName: String? = null,
        val assetSha256: String? = null,
        val assetSize: Long? = null,
        val availableAssets: List<UpdateAsset> = emptyList(),
        val announcement: RemoteAnnouncement? = null,
        val destructivePolicy: DestructiveUpdatePolicy? = null,
        val currentVersion: String? = null,
        val includedVersions: List<String> = emptyList(),
        val versionChangelogs: List<VersionChangelog> = emptyList(),
    )

    @Serializable
    data class RemoteAnnouncement(
        val id: String,
        val title: String,
        val message: String,
        val url: String? = null,
        val fromVersionInclusive: String? = null,
        val untilVersionExclusive: String? = null,
    )

    @Serializable
    data class DestructiveUpdatePolicy(
        val id: String,
        val fromVersionAtMost: String,
        val toVersionAtLeast: String,
        val title: String,
        val message: String,
        val removeLegacyProviders: Boolean = false,
    )

    data class UpdateStatus(
        val update: UpdateResult?,
        val announcement: RemoteAnnouncement?,
        val errorMessage: String? = null,
        val sourceUrl: String? = null,
        val fromCache: Boolean = false,
    )

    private data class ReleasesFetchResult(
        val releases: List<GitHubRelease>,
        val sourceUrl: String? = null,
        val fromCache: Boolean = false,
        val errorMessage: String? = null,
    )

    @Serializable
    private data class RemoteUpdateManifest(
        val announcements: List<RemoteAnnouncement> = emptyList(),
        val destructiveUpdates: List<DestructiveUpdatePolicy> = emptyList(),
    )

    @Serializable
    internal data class GitHubRelease(
        @SerialName("tag_name") val tagName: String,
        val name: String? = null,
        val body: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        @SerialName("html_url") val htmlUrl: String,
        @SerialName("published_at") val publishedAt: String? = null,
        val assets: List<GitHubAsset> = emptyList(),
    )

    @Serializable
    internal data class GitHubAsset(
        val name: String,
        @SerialName("browser_download_url") val browserDownloadUrl: String,
        @SerialName("content_type") val contentType: String? = null,
        val size: Long? = null,
        val digest: String? = null,
    )

    private const val RELEASE_PAGE_SIZE = 100
    private const val MAX_RELEASE_PAGES = 5
    private const val KEY_RELEASES_ETAG = "releases_p1_etag"
    private const val KEY_RELEASES_JSON = "releases_json"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client: HttpClient by lazy {
        createHttpClient().config {
            install(ContentNegotiation) { json(this@AppUpdateChecker.json) }
        }
    }

    /** 正式版 tag：`v1.2.3` / `v1.2.3-beta.1`。 */
    private val stableTag = Regex("^v\\d+\\.\\d+\\.\\d+(?:[-+][0-9A-Za-z.-]+)?$")

    /** 预发布渠道 tag：`debug-v1.2.3`（见 .github/workflows/debug-release.yml）。 */
    private val debugTag = Regex("^debug-v\\d+\\.\\d+\\.\\d+(?:[-+][0-9A-Za-z.-]+)?$")

    /**
     * tag -> 版本号。
     *
     * ⚠️ 必须**同时**剥掉 `debug-v` 与 `v`：以前只写了 `removePrefix("v")`，
     * 于是 `debug-v1.2.3` 原样留下，`compareVersions` 再按 `.` 切成
     * `["debug-v1", "2", "3"]` —— 数字段解析失败全部回落 0，变成 `[0, 2, 3]`。
     * 结果：`0.0.x` 的构建会把这个「版本」当成更新推给用户。
     */
    internal fun GitHubRelease.versionName(): String =
        tagName.removePrefix("debug-v").removePrefix("v")

    /**
     * 这条 release 要不要参与「有没有新版本」的判断。
     *
     * - 草稿永远不算。
     * - `stable` 渠道**不看 prerelease**：`/releases` 是**按创建时间**倒序返回的，
     *   会把 debug 预发布排在正式版前面，不过滤就会拿预发布去比版本号。
     * - `debug` / 其他非 stable 渠道才允许看到预发布。
     */
    internal fun GitHubRelease.isCandidate(isDebugChannel: Boolean = AppVersion.isDebugBuild): Boolean {
        if (draft) return false
        return when {
            stableTag.matches(tagName) -> !prerelease || isDebugChannel
            debugTag.matches(tagName) -> isDebugChannel
            else -> false
        }
    }

    /** 按 SemVer 取更新的那条（相等时取 a）。 */
    private fun newer(a: GitHubRelease, b: GitHubRelease): GitHubRelease =
        if (compareVersions(a.versionName(), b.versionName()) >= 0) a else b

    suspend fun checkUpdate(): UpdateResult? = checkStatus().update

    suspend fun checkStatus(
        forceRefresh: Boolean = false,
        respectRollout: Boolean = true,
    ): UpdateStatus {
        val remoteState = runCatchingExceptCancellation {
            RemoteConfigManager.refresh(force = forceRefresh)
        }.getOrNull()
        val remoteDoc = remoteState?.document
        val remoteEval = remoteState?.evaluated
        val remoteContext = RemoteConfigManager.currentContext()
        val repository = AppUpdateSource.activeRepository()

        val legacyManifest = fetchRemoteManifest(repository, forceRefresh = forceRefresh)
        val mergedAnnouncements = buildList {
            remoteEval?.announcements?.forEach { ann ->
                add(
                    RemoteAnnouncement(
                        id = ann.id,
                        title = ann.title,
                        message = ann.message,
                        url = ann.url,
                        fromVersionInclusive = ann.fromVersionInclusive,
                        untilVersionExclusive = ann.untilVersionExclusive,
                    ),
                )
            }
            legacyManifest?.announcements?.forEach { add(it) }
        }.distinctBy { it.id }

        val mergedDestructive = buildList {
            remoteEval?.destructiveUpdates?.forEach { rule ->
                add(
                    DestructiveUpdatePolicy(
                        id = rule.id,
                        fromVersionAtMost = rule.fromVersionAtMost,
                        toVersionAtLeast = rule.toVersionAtLeast,
                        title = rule.title,
                        message = rule.message,
                        removeLegacyProviders = rule.removeLegacyProviders,
                    ),
                )
            }
            legacyManifest?.destructiveUpdates?.forEach { add(it) }
        }.distinctBy { it.id }

        val announcement = mergedAnnouncements
            .firstOrNull { it.isVisibleFor(AppVersion.versionName) }
        val fetchOutcome = fetchReleases(repository, forceRefresh = forceRefresh)

        val releases = fetchOutcome.releases.filter { it.isCandidate() }
        val rolloutGatedReleases = if (respectRollout && remoteDoc?.appUpdateRollout != null) {
            releases.filter { release ->
                RemoteConfigEvaluator.isUpdateAllowedForRollout(
                    rolloutPolicy = remoteDoc.appUpdateRollout,
                    targetVersion = release.versionName(),
                    targetTag = release.tagName,
                    context = remoteContext,
                )
            }
        } else {
            releases
        }
        val latest = rolloutGatedReleases.reduceOrNull { acc, release -> newer(acc, release) }
        val update = latest?.takeIf {
            compareVersions(AppVersion.versionName, it.versionName()) < 0
        }?.let { release ->
            val targetVersion = release.versionName()
            val policy = mergedDestructive.firstOrNull {
                matchesDestructivePolicy(it, AppVersion.versionName, targetVersion)
            }
            val asset = selectPlatformAsset(release.assets)
            val orderedPending = collectPendingReleases(releases, AppVersion.versionName, targetVersion)
            val versionChangelogs = buildVersionChangelogs(orderedPending)
            val includeVersionHeadings = shouldIncludeVersionHeadings(
                entries = versionChangelogs,
                pendingCount = orderedPending.size,
                targetVersion = targetVersion,
            )
            UpdateResult(
                versionName = targetVersion,
                versionCode = 0,
                downloadUrl = asset?.browserDownloadUrl,
                changelog = formatCombinedChangelog(versionChangelogs, includeVersionHeadings),
                publishedAt = release.publishedAt,
                releaseUrl = release.htmlUrl,
                assetName = asset?.name,
                assetSha256 = asset?.sha256(),
                assetSize = asset?.size,
                availableAssets = release.assets.map { item ->
                    UpdateAsset(
                        name = item.name,
                        downloadUrl = item.browserDownloadUrl,
                        sha256 = item.sha256(),
                        size = item.size,
                    )
                },
                announcement = announcement,
                destructivePolicy = policy,
                currentVersion = AppVersion.versionName,
                includedVersions = orderedPending.map { it.versionName() },
                versionChangelogs = versionChangelogs,
            )
        }
        return UpdateStatus(
            update = update,
            announcement = announcement,
            errorMessage = fetchOutcome.errorMessage,
            sourceUrl = fetchOutcome.sourceUrl,
            fromCache = fetchOutcome.fromCache,
        )
    }

    private suspend fun fetchReleases(
        repository: UpstreamRepository,
        forceRefresh: Boolean = false,
    ): ReleasesFetchResult {
        val cacheStorage = runCatching { defaultSettingsStorage(AppUpdateSettings.RELEASES_CACHE_NAMESPACE) }.getOrNull()
        val cacheSuffix = AppUpdateSource.cacheKeySuffix(repository)
        val etagKey = "${KEY_RELEASES_ETAG}_$cacheSuffix"
        val jsonKey = "${KEY_RELEASES_JSON}_$cacheSuffix"
        val cachedEtag = if (forceRefresh) null else cacheStorage?.getString(etagKey)?.takeIf { it.isNotBlank() }
        val cachedList = cacheStorage?.getString(jsonKey)?.let { raw ->
            runCatching { json.decodeFromString<List<GitHubRelease>>(raw) }.getOrNull()
        }
        val errors = mutableListOf<String>()

        // 开启镜像源且当前为官方上游时，优先拉取静态 releases-index.json，失败自动回退 GitHub API。
        if (repository.kind == UpstreamKind.OFFICIAL && MirrorSourceConfig.isMirrorEnabled()) {
            val now = currentTimeMillis()
            val cacheBustToken = if (forceRefresh) now else now / 120_000L
            val mirrorUrl = MirrorSourceConfig.appReleasesIndexUrl(cacheBustToken = cacheBustToken)
            val mirrorOutcome = runCatchingExceptCancellation {
                val response = client.get(mirrorUrl) {
                    timeout {
                        connectTimeoutMillis = 8_000
                        socketTimeoutMillis = 12_000
                        requestTimeoutMillis = 15_000
                    }
                    header("Accept", "application/json")
                    header("User-Agent", "CPPlayer/${AppVersion.versionName}")
                }
                if (!response.status.isSuccess()) {
                    error("HTTP ${response.status.value}")
                }
                val list = response.body<List<GitHubRelease>>()
                list.takeIf { it.isNotEmpty() } ?: error("empty release index")
            }
            val mirrorReleases = mirrorOutcome.getOrNull()
            if (mirrorReleases != null) {
                runCatching {
                    cacheStorage?.putString(jsonKey, json.encodeToString(mirrorReleases))
                    // 清掉旧的 GitHub API ETag，避免后续回退 GitHub 时误发旧 ETag 拿到 304。
                    cacheStorage?.remove(etagKey)
                }
                return ReleasesFetchResult(releases = mirrorReleases, sourceUrl = mirrorUrl)
            }
            mirrorOutcome.exceptionOrNull()?.let { err ->
                errors += "mirror: ${err.message ?: err::class.simpleName ?: "error"}"
            }
        }

        val all = mutableListOf<GitHubRelease>()
        var page1Etag: String? = null
        var notModifiedFromCache = false
        for (page in 1..MAX_RELEASE_PAGES) {
            val outcome = runCatchingExceptCancellation {
                val response = client.get(repository.releasesApiUrl) {
                    timeout {
                        connectTimeoutMillis = 8_000
                        socketTimeoutMillis = 12_000
                        requestTimeoutMillis = 15_000
                    }
                    header("Accept", "application/vnd.github.v3+json")
                    header("User-Agent", "CPPlayer/${AppVersion.versionName}")
                    if (page == 1 && cachedEtag != null && cachedList != null) {
                        header(HttpHeaders.IfNoneMatch, cachedEtag)
                    }
                    parameter("per_page", RELEASE_PAGE_SIZE.toString())
                    parameter("page", page.toString())
                }
                if (page == 1 && response.status == HttpStatusCode.NotModified && cachedList != null) {
                    notModifiedFromCache = true
                    return@runCatchingExceptCancellation emptyList<GitHubRelease>()
                }
                if (!response.status.isSuccess()) {
                    error("HTTP ${response.status.value}")
                }
                if (page == 1) {
                    page1Etag = response.headers[HttpHeaders.ETag]
                }
                response.body<List<GitHubRelease>>()
            }
            if (notModifiedFromCache) {
                return ReleasesFetchResult(
                    releases = cachedList.orEmpty(),
                    sourceUrl = repository.releasesApiUrl,
                    fromCache = true,
                )
            }
            val pageItems = outcome.getOrElse { err ->
                if (all.isEmpty()) {
                    errors += "upstream: ${err.message ?: err::class.simpleName ?: "error"}"
                }
                null
            } ?: break
            if (pageItems.isEmpty()) break
            all += pageItems
            if (pageItems.size < RELEASE_PAGE_SIZE) break
        }
        if (all.isNotEmpty()) {
            cacheStorage?.let { storage ->
                runCatching {
                    storage.putString(jsonKey, json.encodeToString(all))
                    if (!page1Etag.isNullOrBlank()) {
                        storage.putString(etagKey, page1Etag)
                    }
                }
            }
            return ReleasesFetchResult(releases = all, sourceUrl = repository.releasesApiUrl)
        }
        val combinedError = errors.joinToString("; ").takeIf { it.isNotBlank() }
        return if (cachedList != null) {
            ReleasesFetchResult(
                releases = cachedList,
                fromCache = true,
                errorMessage = combinedError,
            )
        } else {
            ReleasesFetchResult(
                releases = emptyList(),
                errorMessage = combinedError ?: "empty releases response",
            )
        }
    }

    private suspend fun fetchRemoteManifest(
        repository: UpstreamRepository,
        forceRefresh: Boolean = false,
    ): RemoteUpdateManifest? {
        if (repository.kind == UpstreamKind.OFFICIAL && MirrorSourceConfig.isMirrorEnabled()) {
            val now = currentTimeMillis()
            val cacheBustToken = if (forceRefresh) now else now / 120_000L
            val mirrorUrl = MirrorSourceConfig.appUpdateManifestUrl(cacheBustToken = cacheBustToken)
            val mirrored = runCatchingExceptCancellation {
                val response = client.get(mirrorUrl) {
                    timeout {
                        connectTimeoutMillis = 6_000
                        socketTimeoutMillis = 8_000
                        requestTimeoutMillis = 10_000
                    }
                    header("Accept", "application/json")
                    header("User-Agent", "CPPlayer/${AppVersion.versionName}")
                }
                if (response.status.isSuccess()) response.body<RemoteUpdateManifest>() else null
            }.getOrNull()
            if (mirrored != null) return mirrored
        }
        return runCatchingExceptCancellation {
            val response = client.get(repository.updateManifestUrl) {
                timeout {
                    connectTimeoutMillis = 6_000
                    socketTimeoutMillis = 8_000
                    requestTimeoutMillis = 10_000
                }
                header("Accept", "application/vnd.github.raw+json")
                header("User-Agent", "CPPlayer/${AppVersion.versionName}")
            }
            if (response.status.isSuccess()) response.body<RemoteUpdateManifest>() else null
        }.getOrNull()
    }

    private fun RemoteAnnouncement.isVisibleFor(currentVersion: String): Boolean {
        if (id.isBlank() || title.isBlank() || message.isBlank()) return false
        if (fromVersionInclusive != null && compareVersions(currentVersion, fromVersionInclusive) < 0) return false
        if (untilVersionExclusive != null && compareVersions(currentVersion, untilVersionExclusive) >= 0) return false
        return true
    }

    fun matchesDestructivePolicy(
        policy: DestructiveUpdatePolicy,
        currentVersion: String,
        targetVersion: String,
    ): Boolean = compareVersions(currentVersion, policy.fromVersionAtMost) <= 0 &&
        compareVersions(targetVersion, policy.toVersionAtLeast) >= 0

    private fun GitHubAsset.sha256(): String? = digest
        ?.removePrefix("sha256:")
        ?.takeIf { Regex("^[0-9a-fA-F]{64}$").matches(it) }

    private fun selectPlatformAsset(assets: List<GitHubAsset>): GitHubAsset? {
        val candidates = assets.filter { asset ->
            when {
                isAndroidPlatform() -> asset.name.endsWith(".apk", ignoreCase = true)
                    // Windows 安装包由 Velopack 产出，恒为 `CPPlayer-<version>-win-Setup.exe`
                    // （同一个 release 里还会有 `*-win-portable.zip` 与更新源用的
                    // `*.nupkg` / `RELEASES`——**都不该当成下载目标**，所以这里只认
                    // `-Setup.exe`，认不到就走下面的「打开发布页」兜底）。
                    desktopPlatform() == "windows" -> asset.name.endsWith("-Setup.exe", ignoreCase = true)
                    desktopPlatform() == "linux" -> asset.name.endsWith(".deb", ignoreCase = true) ||
                        asset.name.endsWith(".tar.gz", ignoreCase = true)
                    else -> asset.name.endsWith("-Setup.exe", true) ||
                        asset.name.endsWith(".deb", true) ||
                        asset.name.endsWith(".tar.gz", true)
                }
            }
        // GitHub does not guarantee asset order. Prefer the native installer on Linux,
        // and keep the fallback archive available when a deb is not published.
        return when {
            desktopPlatform() == "linux" ->
                candidates.firstOrNull { it.name.endsWith(".deb", ignoreCase = true) }
                    ?: candidates.firstOrNull()
            isAndroidPlatform() ->
                candidates.firstOrNull { it.name.endsWith("-debug.apk", ignoreCase = true) && AppVersion.isDebugBuild }
                    ?: candidates.firstOrNull()
            else -> candidates.firstOrNull()
        }
    }

    internal fun collectPendingReleases(
        releases: List<GitHubRelease>,
        currentVersion: String,
        targetVersion: String,
    ): List<GitHubRelease> {
        // 先只留 (currentVersion, targetVersion] 区间内的候选版本，按版本号去重后再按 SemVer 从新到旧排。
        // 接口给的是创建时间序，且 debug 渠道可能同时存在 vX.Y.Z 与 debug-vX.Y.Z，不去重/重排会乱序或重复。
        val byVersion = linkedMapOf<String, GitHubRelease>()
        for (release in releases) {
            val ver = release.versionName()
            if (compareVersions(ver, currentVersion) <= 0 || compareVersions(ver, targetVersion) > 0) continue
            val existing = byVersion[ver]
            if (existing == null || isPreferredRelease(candidate = release, existing = existing)) {
                byVersion[ver] = release
            }
        }
        return byVersion.values.sortedWith { a, b ->
            compareVersions(b.versionName(), a.versionName())
        }
    }

    private fun isPreferredRelease(candidate: GitHubRelease, existing: GitHubRelease): Boolean {
        val candidateHasNotes = !candidate.body?.let(::extractUpdateNotes).isNullOrBlank()
        val existingHasNotes = !existing.body?.let(::extractUpdateNotes).isNullOrBlank()
        if (candidateHasNotes != existingHasNotes) return candidateHasNotes
        if (candidate.prerelease != existing.prerelease) return !candidate.prerelease
        return false
    }

    internal fun buildVersionChangelogs(orderedReleases: List<GitHubRelease>): List<VersionChangelog> =
        orderedReleases.mapNotNull { release ->
            val notes = release.body?.let(::extractUpdateNotes)?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            VersionChangelog(
                versionName = release.versionName(),
                tagName = release.tagName,
                changelog = notes,
                publishedAt = release.publishedAt,
            )
        }

    private fun shouldIncludeVersionHeadings(
        entries: List<VersionChangelog>,
        pendingCount: Int,
        targetVersion: String,
    ): Boolean = entries.size > 1 ||
        pendingCount > 1 ||
        (entries.size == 1 && compareVersions(entries.single().versionName, targetVersion) != 0)

    private fun formatCombinedChangelog(
        entries: List<VersionChangelog>,
        includeVersionHeadings: Boolean,
    ): String = entries.joinToString("\n\n") { entry ->
        if (includeVersionHeadings) "### ${entry.tagName}\n\n${entry.changelog}" else entry.changelog
    }

    internal fun buildChangelog(
        releases: List<GitHubRelease>,
        currentVersion: String,
        targetVersion: String? = null,
    ): String {
        val resolvedTarget = targetVersion
            ?: releases.reduceOrNull { acc, release -> newer(acc, release) }?.versionName()
            ?: return ""
        val ordered = collectPendingReleases(releases, currentVersion, resolvedTarget)
        val entries = buildVersionChangelogs(ordered)
        val includeHeadings = shouldIncludeVersionHeadings(entries, ordered.size, resolvedTarget)
        return formatCombinedChangelog(entries, includeHeadings)
    }

    private val releaseHeading = Regex("""^(#{1,6})\s+(.+?)\s*#*\s*$""")
    private val updateNotesHeading = Regex(
        """^(?:更新内容(?:\s*[（(]What's Changed[）)])?|What's Changed|更新日志|Changelog|Release Notes)$""",
        RegexOption.IGNORE_CASE,
    )
    private val releaseFooter = Regex(
        """^(?:\*\*)?(?:完整变更记录|Full Changelog)(?:\*\*)?\s*[:：]""",
        RegexOption.IGNORE_CASE,
    )
    private val horizontalRule = Regex("""^(?:-{3,}|\*{3,}|_{3,})$""")

    private fun stripHeadingEmojis(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                val codePoint = 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                if (codePoint !in 0x1F000..0x1FAFF) {
                    sb.append(c).append(text[i + 1])
                }
                i += 2
            } else {
                val code = c.code
                val isEmoji = (code in 0x2600..0x27BF) || (code in 0xFE00..0xFE0F) || code == 0x200D
                if (!isEmoji) sb.append(c)
                i += 1
            }
        }
        return sb.toString().replace(Regex("""[ \t]{2,}"""), " ").trim()
    }

    private fun isTerminalSectionHeading(title: String): Boolean =
        title == "下载" ||
            title == "安装" ||
            title == "校验" ||
            title.equals("Download", ignoreCase = true) ||
            title.equals("Downloads", ignoreCase = true) ||
            title.equals("Assets", ignoreCase = true) ||
            title.equals("Checksums", ignoreCase = true) ||
            title.equals("New Contributors", ignoreCase = true)

    private fun isChangelogSubheading(title: String): Boolean =
        title.contains("新功能") ||
            title.contains("新特性") ||
            title.contains("功能新增") ||
            title.contains("Features", ignoreCase = true) ||
            title.contains("Bug 修复") ||
            title.contains("问题修复") ||
            title.contains("缺陷修复") ||
            title.contains("Fixes", ignoreCase = true) ||
            title.contains("性能") ||
            title.contains("Performance", ignoreCase = true) ||
            title.contains("优化") ||
            title.contains("Improvements", ignoreCase = true) ||
            title.contains("界面") ||
            title.contains("交互") ||
            title.contains("UI", ignoreCase = true) ||
            title.contains("破坏性") ||
            title.contains("重要") ||
            title.contains("警告") ||
            title.contains("Breaking", ignoreCase = true) ||
            title.contains("其他") ||
            title.contains("调整") ||
            title.contains("Maintenance", ignoreCase = true) ||
            title.contains("更新说明")

    internal fun extractUpdateNotes(body: String): String {
        val lines = body.lines()
        val headings = lines.map { line ->
            releaseHeading.matchEntire(line.trim())?.let { match ->
                match.groupValues[1].length to stripHeadingEmojis(match.groupValues[2])
            }
        }
        val start = headings.indexOfFirst { heading ->
            heading != null && updateNotesHeading.matches(heading.second)
        }
        val sectionDepth = headings.getOrNull(start)?.first

        // 旧版可能没有「更新内容」标题，仍保留比较链接和下载说明之前的正文。
        val rawNotes = lines.indices.asSequence()
            .drop(start + 1)
            .takeWhile { index ->
                val heading = headings[index]
                val title = heading?.second?.trim()
                val depthAllowed = sectionDepth == null || heading == null ||
                    heading.first > sectionDepth ||
                    (heading.first == sectionDepth && title != null && isChangelogSubheading(title))
                !releaseFooter.containsMatchIn(lines[index].trimStart()) &&
                    (title == null || !isTerminalSectionHeading(title)) &&
                    depthAllowed
            }
            .map { lines[it].trimEnd() }
            .toList()
            .dropWhile { it.isBlank() || horizontalRule.matches(it.trim()) }
            .dropLastWhile { it.isBlank() || horizontalRule.matches(it.trim()) }

        // 裁剪多余分隔线与连续空行，保持段落紧凑。
        val compact = mutableListOf<String>()
        for (line in rawNotes) {
            val trimmed = line.trim()
            if (horizontalRule.matches(trimmed)) continue
            if (trimmed.isEmpty() && compact.lastOrNull()?.isEmpty() == true) continue
            compact += line
        }
        return compact.joinToString("\n").trim()
    }

    fun compareVersions(v1: String, v2: String): Int = SemVer.compare(v1, v2)
}
