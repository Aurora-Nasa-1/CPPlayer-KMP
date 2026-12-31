package cp.player.core.pluginrepo

import cp.player.core.util.PlatformContext
import cp.player.core.network.MirrorSourceConfig
import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import cp.player.core.util.defaultJson
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

interface PluginRepositoryIO {
    suspend fun fetchCatalog(url: String): String
    suspend fun cachedCatalog(url: String): String?
    suspend fun cacheCatalog(url: String, text: String)
    suspend fun preparePackage(
        plugin: RepositoryPlugin,
        artifact: PluginArtifact,
        onProgress: (PluginInstallPhase, Long) -> Unit,
    ): String

    suspend fun preparePackageWithTotal(
        plugin: RepositoryPlugin,
        artifact: PluginArtifact,
        onProgress: (PluginInstallPhase, Long, Long?) -> Unit,
    ): String = preparePackage(plugin, artifact) { phase, downloaded ->
        onProgress(phase, downloaded, artifact.bytes)
    }
    suspend fun discardPackage(path: String)
    fun close() {}
}

expect fun createPluginRepositoryIO(context: PlatformContext): PluginRepositoryIO
expect fun currentPluginTarget(): PluginTarget

sealed interface ParsedCatalog {
    val schemaVersion: Int

    data class V1(val catalog: PluginCatalog) : ParsedCatalog {
        override val schemaVersion: Int get() = 1
    }

    data class V2(
        val catalog: PluginCatalogV2,
        val warnings: List<String> = emptyList(),
    ) : ParsedCatalog {
        override val schemaVersion: Int get() = 2
    }
}

private fun ParsedCatalog.displayName(): String = when (this) {
    is ParsedCatalog.V1 -> catalog.name
    is ParsedCatalog.V2 -> catalog.repository.name
}

private fun ParsedCatalog.repositoryId(): String? = when (this) {
    is ParsedCatalog.V1 -> null
    is ParsedCatalog.V2 -> catalog.repository.id
}

/**
 * Bridge v2 into the existing UI / install model.
 *
 * The install transaction and the UI still speak v1 `RepositoryPlugin`, so a selected v2
 * release is projected into that shape. The original [SelectedV2Release] is kept on the
 * catalog entry for status/recovery decisions.
 */
private fun RepositoryPluginV2.toV1Plugin(
    release: RepositoryReleaseV2?,
    artifact: PluginArtifactV2?,
): RepositoryPlugin {
    val pluginKind = if (kind == "lyrics") RepositoryPluginKind.LYRICS else RepositoryPluginKind.PROVIDER
    return RepositoryPlugin(
        id = id,
        kind = pluginKind,
        name = name,
        version = release?.version ?: "0.0.0",
        description = description,
        author = publisher,
        homepage = homepage,
        icon = icon,
        changelog = release?.changelog.orEmpty(),
        minAppVersion = release?.requires?.app?.min,
        versionCode = release?.versionCode,
        apiVersion = if (pluginKind == RepositoryPluginKind.LYRICS) {
            release?.requires?.pluginApi?.min ?: 1
        } else {
            release?.requires?.apiVersion ?: 1
        },
        minHostApiVersion = release?.requires?.hostApi?.min ?: 1,
        artifacts = artifact?.let {
            listOf(
                PluginArtifact(
                    platform = it.target.platform,
                    arch = it.target.arch,
                    runtime = it.runtime,
                    url = it.url,
                    sha256 = it.sha256,
                    bytes = null,
                ),
            )
        }.orEmpty(),
    )
}

/** A deliberately small, opt-in JSON catalog service. It never runs an unattended install. */
class PluginRepositoryService(
    private val settings: SettingsStorage,
    private val io: PluginRepositoryIO,
    private val target: PluginTarget,
    private val installedPlugins: suspend () -> List<InstalledRepositoryPlugin>,
    private val pendingUpdateExists: (String) -> Boolean = { true },
    private val defaultSources: List<PluginRepositorySource> = emptyList(),
    private val currentAppVersion: String? = null,
    private val installPackage: suspend (RepositoryPlugin, String) -> PluginInstallOutcome,
) {
    private val catalogs = mutableMapOf<String, ParsedCatalog>()
    private val refreshMutex = Mutex()
    private val installMutex = Mutex()
    private var refreshJob: Job? = null
    private var installJob: Job? = null
    private var installed = emptyList<InstalledRepositoryPlugin>()
    private inline fun <reified T> read(key: String): T? =
        settings.getString(key)?.let { runCatching { defaultJson.decodeFromString<T>(it) }.getOrNull() }

    private fun loadInitialSources(): List<PluginRepositorySource> {
        val saved = read<List<PluginRepositorySource>>("sources") ?: return defaultSources
        var migrated = false
        val updated = saved.map { source ->
            if (source.url == LEGACY_DEFAULT_CATALOG_URL || source.url == V1_DEFAULT_CATALOG_URL) {
                migrated = true
                source.copy(url = DEFAULT_CATALOG_URL)
            } else {
                source
            }
        }
        if (migrated) {
            settings.putString("sources", defaultJson.encodeToString(updated))
        }
        return updated
    }

    private var managed = read<List<ManagedPluginInstall>>("installed") ?: emptyList()
    private val _state = MutableStateFlow(
        PluginRepositoryState(
            sources = loadInitialSources(),
            networkEnabled = settings.getString("network") == "true",
            autoCheck = settings.getString("auto_check") == "true",
            lastCheckedAt = settings.getString("last_checked")?.toLongOrNull(),
        ),
    )
    val state = _state.asStateFlow()

    fun setNetworkEnabled(enabled: Boolean) {
        settings.putString("network", enabled.toString())
        _state.update { it.copy(networkEnabled = enabled) }
        if (!enabled) {
            refreshJob?.cancel()
            if (_state.value.task?.phase != PluginInstallPhase.INSTALLING) installJob?.cancel()
        }
    }

    fun setAutoCheck(enabled: Boolean) {
        settings.putString("auto_check", enabled.toString())
        _state.update { it.copy(autoCheck = enabled) }
    }

    /** A later manual import is no longer attributable to the repository, even at the same version. */
    fun forgetInstall(key: String) {
        if (managed.none { it.key == key }) return
        managed = managed.filterNot { it.key == key }
        settings.putString("installed", defaultJson.encodeToString(managed))
        rebuildEntries()
    }

    fun addSource(url: String) {
        val normalized = requireRepositoryHttpsUrl(url.trim())
        require(_state.value.sources.none { it.url == normalized }) { "Repository already added" }
        require(_state.value.sources.size < 16) { "At most 16 repositories are supported" }
        val source = PluginRepositorySource(normalized, Url(normalized).host)
        saveSources(_state.value.sources + source)
    }

    fun setSourceEnabled(url: String, enabled: Boolean) {
        require(!isInstallingFrom(url)) { "Wait for this repository's installation to finish" }
        saveSources(_state.value.sources.map { if (it.url == url) it.copy(enabled = enabled) else it })
        rebuildEntries()
    }

    fun removeSource(url: String) {
        require(!isInstallingFrom(url)) { "Wait for this repository's installation to finish" }
        saveSources(_state.value.sources.filterNot { it.url == url })
        catalogs.remove(url)
        _state.update { it.copy(sourceErrors = it.sourceErrors - url) }
        rebuildEntries()
    }

    private fun saveSources(sources: List<PluginRepositorySource>) {
        settings.putString("sources", defaultJson.encodeToString(sources))
        _state.update { it.copy(sources = sources) }
    }

    suspend fun loadCached() {
        for (source in _state.value.sources) {
            if (source.url !in catalogs) {
                val text = io.cachedCatalog(source.url) ?: continue
                runCatching { parseCatalogDocument(text) }.getOrNull()?.let {
                    if (source.url !in catalogs && _state.value.sources.any { s -> s.url == source.url }) {
                        catalogs[source.url] = it
                    }
                }
            }
        }
        syncInstalled()
    }

    suspend fun syncInstalled() {
        installed = installedPlugins()
        val completed = managed.map { record ->
            if (record.pendingRestart && (installed.any { it.key == record.key && it.version == record.version } ||
                    !pendingUpdateExists(record.key.substringAfter(':')))) {
                record.copy(pendingRestart = false)
            } else record
        }
        if (completed != managed) {
            managed = completed
            settings.putString("installed", defaultJson.encodeToString(managed))
        }
        rebuildEntries()
    }

    private fun rebuildEntries() {
        val entries = _state.value.sources.filter { it.enabled }.flatMap { source ->
            when (val parsed = catalogs[source.url]) {
                is ParsedCatalog.V1 -> parsed.catalog.plugins.map { plugin ->
                    val (artifact, error) = plugin.compatibility(target, currentAppVersion)
                    PluginCatalogEntry(
                        source, plugin, artifact, error,
                        installed.find { it.key == plugin.key },
                        managed.find { it.key == plugin.key },
                    )
                }
                is ParsedCatalog.V2 -> parsed.catalog.plugins.map { plugin ->
                    val selection = plugin.selectRelease(target, currentAppVersion, source.channel)
                    val release = selection.selected?.release ?: plugin.highestRelease()
                    val installedPlugin = installed.find { it.key == plugin.key }
                    val synthetic = plugin.toV1Plugin(release, selection.selected?.artifact)
                    PluginCatalogEntry(
                        source = source,
                        plugin = synthetic,
                        artifact = synthetic.artifacts.firstOrNull(),
                        incompatibility = selection.incompatibility,
                        installed = installedPlugin,
                        managed = managed.find { it.key == plugin.key },
                        v2 = selection.selected,
                        installedStatus = installedPlugin?.let { plugin.statusOf(it.version, it.versionCode) },
                    )
                }
                null -> emptyList()
            }
        }
        _state.update { it.copy(entries = entries, installedPlugins = installed, managedInstalls = managed) }
    }

    suspend fun checkIfDue() {
        val current = _state.value
        if (!current.networkEnabled || !current.autoCheck || current.sources.none { it.enabled }) return
        val elapsed = currentTimeMillis() - (current.lastCheckedAt ?: 0L)
        if (elapsed < CHECK_INTERVAL_MS) return
        refresh()
    }

    suspend fun refresh(forceFresh: Boolean = false) = coroutineScope {
        require(_state.value.networkEnabled) { "Repository networking is disabled" }
        if (!refreshMutex.tryLock()) return@coroutineScope
        refreshJob = currentCoroutineContext()[Job]
        _state.update { it.copy(refreshing = true) }
        try {
            for (source in _state.value.sources.filter { it.enabled }) {
                currentCoroutineContext().ensureActive()
                try {
                    val text = if (source.url != DEFAULT_CATALOG_URL) {
                        io.fetchCatalog(source.url)
                    } else {
                        // MIRROR 模式优先尝试镜像索引，失败后自动回退官方 v2 / v1；
                        // 手动强制刷新时使用精确时间戳绕开 5 分钟分桶缓存。
                        val cacheBustToken = if (forceFresh) currentTimeMillis() else currentTimeMillis() / 300_000L
                        val candidates = MirrorSourceConfig.pluginCatalogUrls(
                            officialUrl = DEFAULT_CATALOG_URL,
                            fallbackV1Url = V1_DEFAULT_CATALOG_URL,
                            cacheBustToken = cacheBustToken,
                        )
                        var fetched: String? = null
                        var lastError: Exception? = null
                        for (candidate in candidates) {
                            try {
                                fetched = io.fetchCatalog(candidate)
                                break
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (err: Exception) {
                                lastError = err
                            }
                        }
                        fetched ?: throw (lastError ?: IllegalStateException("All catalog sources failed"))
                    }
                    val catalog = parseCatalogDocument(text)
                    if (_state.value.sources.none { it.url == source.url && it.enabled }) continue
                    io.cacheCatalog(source.url, text)
                    catalogs[source.url] = catalog
                    saveSources(_state.value.sources.map {
                        if (it.url == source.url) it.copy(
                            name = catalog.displayName(),
                            repositoryId = catalog.repositoryId(),
                            schemaVersion = catalog.schemaVersion,
                        ) else it
                    })
                    _state.update { it.copy(sourceErrors = it.sourceErrors - source.url) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    _state.update {
                        it.copy(sourceErrors = it.sourceErrors + (source.url to (error.message ?: "Request failed")))
                    }
                }
            }
            val checkedAt = currentTimeMillis()
            // A failed check is still throttled; users can explicitly retry from the toolbar.
            settings.putString("last_checked", checkedAt.toString())
            _state.update { it.copy(lastCheckedAt = checkedAt) }
            syncInstalled()
        } finally {
            refreshJob = null
            _state.update { it.copy(refreshing = false) }
            refreshMutex.unlock()
        }
    }

    suspend fun install(
        entry: PluginCatalogEntry,
        replaceUnmanaged: Boolean = false,
        allowDowngrade: Boolean = false,
    ) = coroutineScope {
        require(_state.value.networkEnabled) { "Repository networking is disabled" }
        require(installMutex.tryLock()) { "Another plugin is being installed" }
        var path: String? = null
        installJob = currentCoroutineContext()[Job]
        try {
            require(_state.value.sources.any { it.url == entry.source.url && it.enabled }) { "Repository is disabled" }
            require(entry.incompatibility == null && entry.artifact != null) { entry.incompatibility ?: "No compatible package" }
            require(_state.value.entries.any {
                it.source.url == entry.source.url && it.plugin == entry.plugin
            }) { "Catalog changed; refresh and try again" }
            require(entry.plugin.compatibility(target, currentAppVersion).second == null) {
                entry.plugin.compatibility(target, currentAppVersion).second ?: "Plugin is not compatible"
            }
            syncInstalled()
            val actual = installed.find { it.key == entry.plugin.key }
            val origin = managed.find { it.key == entry.plugin.key }
            require(origin?.pendingRestart != true) { "Restart the application to finish the pending update" }
            if (actual != null) {
                require(!actual.bundled) { "Built-in plugins are updated with the application" }
                require(origin == null || origin.sourceUrl == entry.source.url) {
                    "This plugin belongs to another repository; remove it before changing its source"
                }
                require(replaceUnmanaged || origin != null && origin.version == actual.version) {
                    "Confirm replacement of the locally imported plugin"
                }
                val newer = if (entry.plugin.kind == RepositoryPluginKind.LYRICS) {
                    (entry.plugin.versionCode ?: 0) > (actual.versionCode ?: origin?.versionCode ?: 0)
                } else {
                    PluginVersion.compare(entry.plugin.version, actual.version)?.let { it > 0 } == true
                }
                require(newer || allowDowngrade) {
                    "Only a newer version can replace an installed plugin"
                }
            }
            val artifact = entry.artifact
            _state.update {
                it.copy(task = PluginInstallTask(entry.plugin.key, entry.source.url, PluginInstallPhase.DOWNLOADING, totalBytes = artifact.bytes ?: 0))
            }
            val preparedPath = io.preparePackageWithTotal(entry.plugin, artifact) { phase, downloaded, total ->
                _state.update { current ->
                    current.copy(
                        task = current.task?.copy(
                            phase = phase,
                            downloadedBytes = downloaded,
                            totalBytes = total?.takeIf { it > 0 } ?: current.task.totalBytes,
                        ),
                    )
                }
            }
            path = preparedPath
            currentCoroutineContext().ensureActive()
            require(_state.value.networkEnabled) { "Repository networking is disabled" }
            _state.update { it.copy(task = it.task?.copy(phase = PluginInstallPhase.INSTALLING)) }
            // Do not abandon a local commit or its provenance write halfway through cancellation.
            withContext(NonCancellable) {
                val outcome = installPackage(entry.plugin, preparedPath)
                managed = managed.filterNot { it.key == entry.plugin.key } + ManagedPluginInstall(
                    entry.plugin.key, entry.source.url, entry.plugin.version, entry.plugin.versionCode, artifact.sha256,
                    pendingRestart = outcome.restartRequired,
                )
                settings.putString("installed", defaultJson.encodeToString(managed))
                syncInstalled()
                _state.update { it.copy(task = it.task?.copy(
                    phase = if (outcome.restartRequired) PluginInstallPhase.RESTART_REQUIRED else PluginInstallPhase.COMPLETE,
                    message = outcome.warning,
                )) }
            }
        } catch (cancelled: CancellationException) {
            _state.update { it.copy(task = it.task?.copy(phase = PluginInstallPhase.FAILED, message = "Download cancelled")) }
            throw cancelled
        } catch (error: Exception) {
            _state.update {
                it.copy(task = PluginInstallTask(
                    entry.plugin.key, entry.source.url, PluginInstallPhase.FAILED,
                    message = error.message ?: "Installation failed",
                ))
            }
            throw error
        } finally {
            withContext(NonCancellable) {
                runCatching { path?.let { io.discardPackage(it) } }
            }
            installJob = null
            installMutex.unlock()
        }
    }

    fun cancelDownload() {
        if (_state.value.task?.phase in setOf(PluginInstallPhase.DOWNLOADING, PluginInstallPhase.VERIFYING)) {
            installJob?.cancel()
        }
    }

    private fun isInstallingFrom(url: String): Boolean =
        _state.value.task?.let {
            it.sourceUrl == url && it.phase !in setOf(
                PluginInstallPhase.COMPLETE, PluginInstallPhase.RESTART_REQUIRED, PluginInstallPhase.FAILED,
            )
        } == true

    fun close() {
        refreshJob?.cancel()
        cancelDownload()
        io.close()
    }

    companion object {
        const val LEGACY_DEFAULT_CATALOG_URL =
            "https://raw.githubusercontent.com/Aurora-Nasa-1/CPPlayer-Plugins/main/index.json"
        const val V1_DEFAULT_CATALOG_URL =
            "https://raw.githubusercontent.com/Aurora-Nasa-1/CPPlayer-Plugins-KMP/main/index.json"
        const val DEFAULT_CATALOG_URL =
            "https://raw.githubusercontent.com/Aurora-Nasa-1/CPPlayer-Plugins-KMP/main/v2/index.json"
        const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
        const val MAX_PACKAGE_BYTES = 256L * 1024L * 1024L
        const val MAX_CATALOG_BYTES = 16 * 1024 * 1024
        private val idPattern = Regex("^[a-z0-9][a-z0-9._-]{0,127}$")
        private val reservedNames = setOf("con", "prn", "aux", "nul") +
            (1..9).flatMap { listOf("com$it", "lpt$it") }
        private val v2Platforms = setOf("any", "windows", "linux", "macos", "android", "web")
        private val v2Architectures = setOf("any", "x64", "arm64", "armv7", "x86", "wasm32")
        private val v2Runtimes = setOf("js", "script", "native", "jni", "rhino-js")
        private val v2Channels = setOf("stable", "beta", "nightly")
        private val v2Statuses = setOf("active", "deprecated", "yanked", "revoked")
        private val nativeExports = setOf("jni", "c-abi-v1")

        /** Detect v1 / v2 from the document instead of trusting the source URL. */
        fun parseCatalogDocument(text: String): ParsedCatalog {
            require(text.encodeToByteArray().size <= MAX_CATALOG_BYTES) { "Catalog is too large" }
            val root = defaultJson.parseToJsonElement(text).jsonObject
            // v1 has no repository object. Treating a missing schemaVersion as v2 when the
            // object is present keeps hand-written / generated catalogs from being misread
            // as v1 and failing on the missing `name` field.
            val version = (root["schemaVersion"] as? JsonPrimitive)?.intOrNull
                ?: if (root["repository"] != null) 2 else 1
            return when (version) {
                1 -> ParsedCatalog.V1(parseCatalog(text))
                2 -> parseCatalogV2(root)
                else -> throw IllegalArgumentException("Unsupported repository schema $version")
            }
        }

        private fun parseCatalogV2(root: JsonObject): ParsedCatalog.V2 {
            val warnings = mutableListOf<String>()
            val repositoryElement = root["repository"]
                ?: throw IllegalArgumentException("v2 catalog is missing repository")
            val repository = defaultJson.decodeFromJsonElement<RepositoryDescriptorV2>(repositoryElement)
            require(idPattern.matches(repository.id) && ".." !in repository.id) {
                "Unsafe repository ID: ${repository.id}"
            }
            require(repository.name.isNotBlank() && repository.name.length <= 120) {
                "Invalid repository name"
            }
            val pluginElements = root["plugins"] as? JsonArray ?: JsonArray(emptyList())
            require(pluginElements.size <= 2000) { "Too many catalog entries" }
            val seen = mutableSetOf<String>()
            val plugins = pluginElements.mapNotNull { element ->
                val plugin = runCatching { defaultJson.decodeFromJsonElement<RepositoryPluginV2>(element) }
                    .getOrElse {
                        warnings += "Skipped plugin entry: ${it.message}"
                        return@mapNotNull null
                    }
                val cleaned = validateV2Plugin(plugin, warnings) ?: return@mapNotNull null
                if (!seen.add(cleaned.key)) {
                    warnings += "Skipped duplicate plugin ${cleaned.key}"
                    null
                } else {
                    cleaned
                }
            }
            return ParsedCatalog.V2(PluginCatalogV2(repository = repository, plugins = plugins), warnings)
        }

        private fun validateV2Plugin(
            plugin: RepositoryPluginV2,
            warnings: MutableList<String>,
        ): RepositoryPluginV2? {
            fun skip(reason: String): RepositoryPluginV2? {
                warnings += "Skipped ${plugin.kind}:${plugin.id}: $reason"
                return null
            }
            if (!idPattern.matches(plugin.id) || ".." in plugin.id || plugin.id.endsWith('.')) {
                return skip("unsafe plugin ID")
            }
            if (!idPattern.matches(plugin.publisher) || ".." in plugin.publisher) {
                return skip("unsafe publisher ID")
            }
            if (plugin.kind !in setOf("provider", "lyrics")) return skip("unknown kind ${plugin.kind}")
            if (plugin.status !in setOf("active", "retired")) return skip("unknown status ${plugin.status}")
            if (plugin.name.isBlank() || plugin.name.length > 120) return skip("invalid name")
            if (plugin.description.length > 8192) return skip("description is too long")
            if (plugin.releases.size > 50) return skip("too many releases")
            val iconUrl = plugin.icon?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                if (raw.length <= 1024) {
                    runCatching { requireRepositoryHttpsUrl(raw) }.getOrNull()
                } else {
                    null
                } ?: run {
                    warnings += "Dropped invalid icon URL for ${plugin.key}"
                    null
                }
            }

            val releases = plugin.releases.mapNotNull { release ->
                validateV2Release(plugin, release, warnings)
            }
            if (releases.isEmpty()) return skip("no valid release")
            val revocation = plugin.revocation?.let { revocation ->
                if (!PluginVersion.isValid(revocation.below)) {
                    warnings += "Dropped revocation for ${plugin.key}: invalid version ${revocation.below}"
                    null
                } else if (revocation.reason.length > 8192) {
                    warnings += "Dropped revocation for ${plugin.key}: reason is too long"
                    null
                } else if (revocation.advisoryUrl != null &&
                    runCatching { requireRepositoryHttpsUrl(revocation.advisoryUrl) }.isFailure
                ) {
                    warnings += "Dropped revocation for ${plugin.key}: invalid advisory URL"
                    null
                } else {
                    revocation
                }
            }
            return plugin.copy(icon = iconUrl, releases = releases, revocation = revocation)
        }

        private fun validateV2Release(
            plugin: RepositoryPluginV2,
            release: RepositoryReleaseV2,
            warnings: MutableList<String>,
        ): RepositoryReleaseV2? {
            fun skip(reason: String): RepositoryReleaseV2? {
                warnings += "Skipped ${plugin.key} ${release.version}: $reason"
                return null
            }
            if (!PluginVersion.isValid(release.version)) return skip("invalid SemVer")
            if (plugin.kind == "lyrics" && (release.versionCode ?: 0) <= 0) {
                return skip("lyrics release requires a positive versionCode")
            }
            if (release.versionCode != null && release.versionCode <= 0) return skip("invalid versionCode")
            if (release.channel !in v2Channels) return skip("unknown channel ${release.channel}")
            if (release.status !in v2Statuses) return skip("unknown status ${release.status}")
            if (release.changelog.length > 16384 || (release.statusReason?.length ?: 0) > 8192) {
                return skip("text is too long")
            }
            val requires = release.requires
            if (requires.contract.isBlank() || requires.contract.length > 64) return skip("invalid contract")
            if (requires.apiVersion < 1) return skip("invalid manifest apiVersion")
            if (requires.hostApi.min < 1 || (requires.hostApi.max != null && requires.hostApi.max < requires.hostApi.min)) {
                return skip("invalid host API range")
            }
            requires.pluginApi?.let { range ->
                if (range.min < 1 || (range.max != null && range.max < range.min)) {
                    return skip("invalid plugin API range")
                }
            }
            requires.app?.let { app ->
                app.min?.let { if (!PluginVersion.isValid(it)) return skip("invalid minimum app version") }
                app.max?.let { if (!PluginVersion.isValid(it)) return skip("invalid maximum app version") }
                if (app.min != null && app.max != null) {
                    val order = PluginVersion.compare(app.min, app.max)
                        ?: return skip("invalid app version range")
                    if (order > 0) return skip("minimum app version is above maximum")
                }
            }
            if (requires.features.any { it.isBlank() || it.length > 64 }) return skip("invalid feature")
            if (release.artifacts.isEmpty() || release.artifacts.size > 32) return skip("invalid package list")

            val seenTargets = mutableSetOf<Triple<String, String, Int>>()
            val artifacts = release.artifacts.mapNotNull { artifact ->
                fun drop(reason: String): PluginArtifactV2? {
                    warnings += "Dropped ${plugin.key} ${release.version} artifact: $reason"
                    return null
                }
                if (artifact.target.platform !in v2Platforms) return@mapNotNull drop("unknown platform")
                if (artifact.target.arch !in v2Architectures) return@mapNotNull drop("unknown architecture")
                if (artifact.runtime !in v2Runtimes) return@mapNotNull drop("unknown runtime")
                if (plugin.kind == "lyrics" && artifact.runtime != "rhino-js") {
                    return@mapNotNull drop("lyrics packages must use rhino-js")
                }
                if (plugin.kind == "provider" && artifact.runtime == "rhino-js") {
                    return@mapNotNull drop("rhino-js is only for lyrics")
                }
                if (artifact.priority !in 0..1000) return@mapNotNull drop("invalid priority")
                if (artifact.runtime in setOf("native", "jni")) {
                    if (artifact.target.platform == "any" || artifact.target.arch == "any") {
                        return@mapNotNull drop("native package needs an exact target")
                    }
                    if (artifact.nativeExports.isEmpty() ||
                        artifact.nativeExports.any { it !in nativeExports }
                    ) {
                        return@mapNotNull drop("invalid nativeExports")
                    }
                }
                if (runCatching { requireRepositoryHttpsUrl(artifact.url) }.isFailure) {
                    return@mapNotNull drop("invalid HTTPS URL")
                }
                artifact.sha256?.let {
                    if (!Regex("^[0-9a-f]{64}$").matches(it)) return@mapNotNull drop("invalid SHA-256")
                }
                val target = Triple(artifact.target.platform, artifact.target.arch, artifact.priority)
                if (!seenTargets.add(target)) return@mapNotNull drop("duplicate target/priority")
                artifact.copy(
                    nativeExports = artifact.nativeExports.distinct(),
                    sha256 = artifact.sha256?.lowercase(),
                )
            }
            if (artifacts.isEmpty()) return skip("no valid artifact")
            return release.copy(artifacts = artifacts)
        }

        fun parseCatalog(text: String): PluginCatalog {
            require(text.encodeToByteArray().size <= MAX_CATALOG_BYTES) { "Catalog is too large" }
            val catalog = defaultJson.decodeFromString<PluginCatalog>(text)
            require(catalog.schemaVersion == 1) { "Unsupported repository schema ${catalog.schemaVersion}" }
            require(catalog.name.isNotBlank() && catalog.name.length <= 120) { "Invalid repository name" }
            require(catalog.plugins.size <= 1000) { "Too many catalog entries" }
            require(catalog.plugins.map { it.key }.distinct().size == catalog.plugins.size) { "Duplicate plugin IDs" }
            for (plugin in catalog.plugins) {
                require(idPattern.matches(plugin.id) && ".." !in plugin.id &&
                    plugin.id.substringBefore('.') !in reservedNames && !plugin.id.endsWith('.')
                ) { "Unsafe plugin ID: ${plugin.id}" }
                require(plugin.name.isNotBlank() && plugin.name.length <= 120) { "Invalid plugin name" }
                plugin.icon?.let { iconUrl ->
                    require(iconUrl.length <= 1024) { "Invalid plugin icon URL" }
                    requireRepositoryHttpsUrl(iconUrl)
                }
                require(plugin.description.length <= 8192 && plugin.changelog.length <= 16384) { "Plugin text is too long" }
                require(PluginVersion.isValid(plugin.version)) { "Invalid SemVer: ${plugin.version}" }
                if (plugin.kind == RepositoryPluginKind.LYRICS) {
                    require((plugin.versionCode ?: 0) > 0) { "Lyrics plugins require a positive versionCode" }
                }
                require(plugin.artifacts.isNotEmpty() && plugin.artifacts.size <= 32) { "Invalid package list" }
                require(plugin.kind == RepositoryPluginKind.PROVIDER || plugin.minAppVersion == null) {
                    "minAppVersion is only supported by provider plugins"
                }
                for (artifact in plugin.artifacts) {
                    require(artifact.platform in setOf("any", "windows", "linux", "macos", "android")) { "Unknown platform" }
                    require(artifact.arch in setOf("any", "x64", "arm64", "armv7")) { "Unknown architecture" }
                    requireRepositoryHttpsUrl(artifact.url)
                    artifact.sha256?.let { require(Regex("^[0-9a-f]{64}$").matches(it)) { "Invalid package SHA-256" } }
                    artifact.bytes?.let { require(it in 1..MAX_PACKAGE_BYTES) { "Invalid package size" } }
                }
                plugin.minAppVersion?.let {
                    require(PluginVersion.isValid(it)) { "Invalid minimum CPPlayer version: $it" }
                }
            }
            return catalog
        }
    }
}

fun requireRepositoryHttpsUrl(value: String): String {
    val url = Url(value)
    require(url.protocol.name == "https" && url.host.isNotBlank() &&
        url.user.isNullOrEmpty() && url.password.isNullOrEmpty() && url.fragment.isEmpty()
    ) { "Use an HTTPS URL without credentials or a fragment" }
    return url.toString()
}
