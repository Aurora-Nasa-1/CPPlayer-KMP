package cp.player.core.provider

import cp.player.core.pluginrepo.PluginVersion
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.defaultJson
import cp.player.core.util.executeBlockingOrDirect
import cp.player.core.util.monotonicTimeNanos
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A legacy V1/V3 module that is not an installed KMP SDK package. */
data class LegacyProviderModule(
    val id: String,
    val name: String,
    val apiVersion: Int,
)

/** SDK packages. Manual import and repository installation share one transaction. */
class ModuleManager(
    private val modulesDir: String,
    private val context: PlatformContext,
) {
    private var currentAppVersion: String? = null
    private val providers = VersionedProviderRegistry<BackendProvider> { it.id }
    private val _providersFlow = MutableStateFlow<List<BackendProvider>>(emptyList())
    val providersFlow: StateFlow<List<BackendProvider>> = _providersFlow.asStateFlow()
    private val providersFlowLock = Any()

    var lastLoadError: String? = null
        private set
    var lastExportError: String? = null
        private set
    var lastPendingUpdateError: String? = null
        private set

    private fun updateProvidersFlow() {
        platformSynchronized(providersFlowLock) {
            _providersFlow.value = providers.all()
        }
    }

    private fun recordLoadErrorIfCurrent(id: String, generation: Long, message: String) {
        platformSynchronized(this) {
            if (providers.generation(id) == generation) lastLoadError = message
        }
    }

    private companion object {
        const val TEMP_PREFIX = ".repository-import-"
        val ID_PATTERN = Regex("[a-z0-9][a-z0-9._-]{0,127}")
        fun validId(id: String) = ID_PATTERN.matches(id) && ".." !in id && id != "local"
        fun lastPathSegment(path: String): String = path.substring(maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1)
    }

    fun init(providerManager: ProviderManager, currentVersionName: String? = null) = platformSynchronized(this) {
        currentAppVersion = currentVersionName
        recoverRepositoryBackups()
        cleanupOrphanedRuntimeDirectories()
        applyPendingRepositoryUpdates()
        if (currentVersionName != null) applyPendingLegacyProviderCleanup(currentVersionName)
        val allChildDirs = PlatformSupport.listChildDirectories(modulesDir)
        val loadedProviderIds = providers.ids()
        val validDirs = allChildDirs.filter { dir ->
            val name = lastPathSegment(dir)
            !name.startsWith(".repository-") && name !in loadedProviderIds
        }

        val lastActiveId = providerManager.getLastActiveProviderId()
        val attemptedDirs = mutableSetOf<String>()

        fun tryActivateDirectory(directory: String, expectedId: String): Boolean {
            attemptedDirs.add(directory)
            return try {
                val activeProvider = readProvider(directory, expectedDirectoryId = expectedId)
                providers.put(activeProvider)
                updateProvidersFlow()
                providerManager.switchProvider(activeProvider, context, save = false)
            } catch (error: Exception) {
                lastLoadError = error.message ?: "Cannot load provider"
                false
            }
        }

        // 1. 【极速就绪】：优先激活上次活跃的 Provider（可能已由 applyPendingRepositoryUpdates 预先加载，也可能在磁盘目录中）
        if (lastActiveId != null) {
            val preloaded = providers.get(lastActiveId)
            if (preloaded != null) {
                updateProvidersFlow()
                providerManager.switchProvider(preloaded, context, save = false)
            } else {
                val lastDir = validDirs.find { lastPathSegment(it) == lastActiveId }
                if (lastDir != null) {
                    tryActivateDirectory(lastDir, lastActiveId)
                }
            }
        }

        // 若无上次活跃记录、或上次活跃音源不存在/加载失败，再选一个可用目标快速激活（不覆盖 last_active_provider_id）
        if (providerManager.currentProvider == null) {
            val preloadedFallback = providers.all().firstOrNull {
                it.isReady() && it.contract == PROVIDER_SDK_CONTRACT
            }
            if (preloadedFallback != null) {
                updateProvidersFlow()
                providerManager.switchProvider(preloadedFallback, context, save = false)
            } else {
                val fallbackDir = validDirs.firstOrNull { it !in attemptedDirs }
                if (fallbackDir != null) {
                    tryActivateDirectory(fallbackDir, lastPathSegment(fallbackDir))
                }
            }
        }

        // 2. 【多核后台并发】：主音源已激活时不阻塞启动，交由后台并发加载其余模块；
        //    若主音源加载失败导致仍无活跃 Provider，则同步并发加载其余模块供下方兜底激活，
        //    避免错落入 NoProvider 本地模式。
        val remainingDirs = validDirs.filter { it !in attemptedDirs }
        if (remainingDirs.isNotEmpty()) {
            if (providerManager.currentProvider != null) {
                CoroutineScope(PlatformDispatchers.IO).launch {
                    loadRemainingDirectories(remainingDirs)
                }
            } else {
                executeBlockingOrDirect(
                    blocking = {
                        kotlinx.coroutines.withContext(PlatformDispatchers.IO) {
                            loadRemainingDirectories(remainingDirs)
                        }
                    },
                    direct = {
                        loadRemainingDirectoriesSync(remainingDirs)
                    },
                )
            }
        } else {
            updateProvidersFlow()
        }

        // 保底：若目标音源启动失败且没有成功激活，回退尝试 restoreLastProvider 或首个可用音源
        if (providerManager.currentProvider == null) {
            val restored = providerManager.restoreLastProvider(getAvailableProviders(), context)
            if (!restored) {
                for (candidate in getAvailableProviders()) {
                    if (providerManager.switchProvider(candidate, context, save = false)) break
                }
            }
        }
    }

    private fun loadDirectoryEntry(directory: String): Pair<BackendProvider, Long>? {
        val name = lastPathSegment(directory)
        val generation = providers.generation(name)
        if (!PlatformSupport.exists(directory)) return null
        return try {
            val provider = readProvider(directory, expectedDirectoryId = name)
            provider to generation
        } catch (e: Exception) {
            recordLoadErrorIfCurrent(name, generation, e.message ?: "Cannot load provider")
            null
        }
    }

    private fun finishLoadedDirectories(remainingLoaded: List<Pair<BackendProvider, Long>>) {
        val staleProviders = remainingLoaded.filterNot { (provider, generation) ->
            providers.putIfUnchanged(provider, generation)
        }
        staleProviders.forEach { (provider, _) -> runCatching(provider::close) }
        updateProvidersFlow()
    }

    private suspend fun loadRemainingDirectories(remainingDirs: List<String>) = kotlinx.coroutines.coroutineScope {
        val remainingLoaded = remainingDirs.map { directory ->
            async { loadDirectoryEntry(directory) }
        }.awaitAll().filterNotNull()
        finishLoadedDirectories(remainingLoaded)
    }

    private fun loadRemainingDirectoriesSync(remainingDirs: List<String>) {
        val remainingLoaded = remainingDirs.mapNotNull(::loadDirectoryEntry)
        finishLoadedDirectories(remainingLoaded)
    }

    private fun cleanupOrphanedRuntimeDirectories() {
        for (directory in PlatformSupport.listChildDirectories(modulesDir)) {
            val name = lastPathSegment(directory)
            if (name.startsWith(".repository-runtime-") ||
                name.startsWith(".repository-old-") ||
                name.startsWith(".repository-import-")
            ) {
                runCatching { PlatformSupport.deleteRecursively(directory) }
            }
        }
    }

    data class ModuleImportSuccess(
        val provider: BackendProvider,
        val isUpdate: Boolean,
        val replacedProviderId: String? = null,
        val pendingRestart: Boolean = false,
    )

    fun importModule(zipPath: String): Boolean = importModuleDetails(zipPath) != null
    fun updateModule(zipPath: String, targetId: String): Boolean = updateModuleDetails(zipPath, targetId) != null
    fun importModuleDetails(zipPath: String): ModuleImportSuccess? = importZip(zipPath, null)
    fun updateModuleDetails(zipPath: String, targetId: String): ModuleImportSuccess? = importZip(zipPath, targetId)
    fun installRepositoryModule(zipPath: String, expectedId: String): ModuleImportSuccess? = importZip(zipPath, expectedId)

    private fun importZip(zipPath: String, expectedId: String?): ModuleImportSuccess? = platformSynchronized(this) {
        lastLoadError = null
        val temporary = "$modulesDir/${TEMP_PREFIX}${monotonicTimeNanos()}"
        var id: String? = null
        var replacement: BackendProvider? = null
        var backedUp = false
        var moved = false
        try {
            require(expectedId == null || validId(expectedId)) { "Invalid provider ID" }
            check(PlatformSupport.unzipTo(zipPath, temporary)) { "Cannot extract provider package" }
            // Descriptors capture a source or native runtime snapshot before replacing installed files.
            val provider = readProvider(temporary)
            replacement = provider
            id = provider.id
            require(expectedId == null || id == expectedId) { "Package ID does not match $expectedId" }
            require(providers.all().none {
                it.id != id && it.name.trim().equals(provider.name.trim(), ignoreCase = true)
            }) { "A different provider already uses this name; it will not be overwritten" }
            val target = "$modulesDir/$id"
            val backup = "$modulesDir/.repository-backup-$id"
            val previous = providers.get(id)
            val existed = PlatformSupport.exists(target)
            check(!PlatformSupport.exists(backup)) { "An interrupted installation needs recovery; restart the application" }
            removePendingRepositoryUpdate(id)
            if (existed) {
                check(PlatformSupport.moveDir(target, backup)) { "Cannot back up the existing module" }
                backedUp = true
            }
            check(PlatformSupport.moveDir(temporary, target)) { "Cannot move the new module into place" }
            moved = true
            if (backedUp) {
                val committed = "$modulesDir/.repository-old-$id-${monotonicTimeNanos()}"
                check(PlatformSupport.moveDir(backup, committed)) { "Cannot commit the module replacement" }
                backedUp = false
                PlatformSupport.deleteRecursively(committed)
            }
            providers.put(provider)
            runCatching { previous?.close() }
            updateProvidersFlow()
            return ModuleImportSuccess(provider, existed, id.takeIf { existed })
        } catch (error: Exception) {
            runCatching { replacement?.close() }
            val target = id?.let { "$modulesDir/$it" }
            val removed = !moved || (target != null && PlatformSupport.deleteRecursively(target))
            val recovered = !backedUp || (removed &&
                PlatformSupport.moveDir("$modulesDir/.repository-backup-$id", checkNotNull(target)))
            lastLoadError = if (!removed || !recovered) {
                "Installation failed; recover the backup for $id before retrying"
            } else error.message ?: "Provider installation failed"
            return null
        } finally {
            PlatformSupport.deleteRecursively(temporary)
        }
    }

    private fun readProvider(directory: String, expectedDirectoryId: String? = null): BackendProvider {
        val manifest = defaultJson.decodeFromString<ModuleManifest>(
            PlatformSupport.readTextFile("$directory/manifest.json") ?: error("Missing manifest.json"),
        )
        require(manifest.isLoadable) { manifest.loadabilityError.orEmpty() }
        manifest.minAppVersion?.let { minimum ->
            require(PluginVersion.isValid(minimum)) { "Invalid minimum CPPlayer version: $minimum" }
            val current = currentAppVersion ?: error("Cannot verify minimum CPPlayer version $minimum")
            require(PluginVersion.compare(current, minimum)?.let { it >= 0 } == true) {
                "This provider requires CPPlayer $minimum or newer (current $current)"
            }
        }
        val implementation = ProviderFactory.create(manifest, directory, context)
            ?: error("SDK entryPoint is missing, outside the package, or exceeds ${manifest.maxEntryPointBytes} bytes")
        try {
            check(implementation.isReady()) { implementation.loadError ?: "SDK provider is not ready" }
            val provider = object : BackendProvider by implementation {
                override val updateUrl = manifest.updateUrl
                override val qualityOptions = manifest.qualityOptions
                override val contractRevision = manifest.resolvedContractRevision
                override val targetAppPackage = manifest.targetAppPackage?.trim()?.takeIf { it.isNotEmpty() }
                override val loginMethods = manifest.loginMethods
                    ?.map { it.trim().lowercase() }
                    ?.filter { it.isNotEmpty() }
                    ?: implementation.loginMethods
                override val webviewLogin = manifest.webviewLogin ?: implementation.webviewLogin
            }
            if (expectedDirectoryId != null) {
                require(provider.id == expectedDirectoryId) { "Provider directory must match manifest.id" }
            }
            return provider
        } catch (error: Throwable) {
            runCatching { implementation.close() }
            throw error
        }
    }

    /** Detect only old API V1/V3 manifests that do not declare the current SDK contract. */
    fun findLegacyProviderModules(): List<LegacyProviderModule> =
        PlatformSupport.listChildDirectories(modulesDir).mapNotNull { directory ->
            val directoryId = lastPathSegment(directory)
            if (!validId(directoryId) || directoryId.startsWith(".repository-")) return@mapNotNull null
            val text = PlatformSupport.readTextFile("$directory/manifest.json") ?: return@mapNotNull null
            val manifest = runCatching { defaultJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = runCatching { manifest["id"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: return@mapNotNull null
            if (id != directoryId) return@mapNotNull null
            val contract = runCatching { manifest["contract"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            if (contract == PROVIDER_SDK_CONTRACT) return@mapNotNull null
            val versionValue = manifest["apiVersion"] ?: manifest["api_version"] ?: return@mapNotNull null
            val versionText = runCatching { versionValue.jsonPrimitive.content }.getOrNull() ?: return@mapNotNull null
            val apiVersion = versionText.removePrefix("v").toIntOrNull() ?: return@mapNotNull null
            if (apiVersion != 1 && apiVersion != 3) return@mapNotNull null
            val name = runCatching { manifest["name"]?.jsonPrimitive?.contentOrNull }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: id
            LegacyProviderModule(id = id, name = name, apiVersion = apiVersion)
        }.sortedBy { it.id }

    /** Persist a confirmed cleanup request; folders remain intact until the target app version starts. */
    fun queueLegacyProviderCleanup(ids: Set<String>, targetVersionName: String): Boolean = platformSynchronized(this) {
        if (ids.isEmpty()) return true
        if (!isValidReleaseVersion(targetVersionName)) return false
        val legacyIds = findLegacyProviderModules().map { it.id }.toSet()
        if (!legacyIds.containsAll(ids)) return false
        val marker = PendingLegacyProviderCleanup(ids = ids.sorted(), targetVersionName = targetVersionName)
        return PlatformSupport.writeTextFile(
            "$modulesDir/.pending-legacy-provider-cleanup.json",
            defaultJson.encodeToString(marker),
        )
    }

    private fun applyPendingLegacyProviderCleanup(currentVersionName: String) {
        val markerPath = "$modulesDir/.pending-legacy-provider-cleanup.json"
        if (!PlatformSupport.exists(markerPath)) return
        val pending = runCatching {
            defaultJson.decodeFromString<PendingLegacyProviderCleanup>(
                PlatformSupport.readTextFile(markerPath) ?: error("Cannot read pending legacy provider cleanup"),
            )
        }.getOrElse {
            lastPendingUpdateError = it.message ?: "Cannot read pending legacy provider cleanup"
            return
        }
        if (!isVersionAtLeast(currentVersionName, pending.targetVersionName)) return

        val stillLegacyIds = findLegacyProviderModules().map { it.id }.toSet()
        for (id in pending.ids.distinct()) {
            // An install may have been cancelled; never delete a module that has since been upgraded/replaced.
            if (id !in stillLegacyIds) continue
            if (!deleteModule(id)) {
                lastPendingUpdateError = "Cannot remove confirmed legacy provider $id"
                return
            }
        }
        if (!PlatformSupport.deleteRecursively(markerPath)) {
            lastPendingUpdateError = "Cannot clear pending legacy provider cleanup marker"
        }
    }

    private fun isValidReleaseVersion(version: String): Boolean =
        Regex("^\\d+\\.\\d+\\.\\d+(?:[-+][0-9A-Za-z.-]+)?$").matches(version)

    private fun isVersionAtLeast(current: String, target: String): Boolean {
        fun parse(value: String): Pair<List<Int>, String?> {
            val normalized = value.removePrefix("v")
            val core = normalized.substringBefore('-').substringBefore('+')
            val prerelease = normalized.substringAfter('-', "").takeIf { it.isNotEmpty() }
            return core.split('.').map { it.toIntOrNull() ?: 0 } to prerelease
        }
        val (currentParts, currentPre) = parse(current)
        val (targetParts, targetPre) = parse(target)
        for (index in 0 until maxOf(currentParts.size, targetParts.size)) {
            val a = currentParts.getOrElse(index) { 0 }
            val b = targetParts.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return when {
            targetPre == null -> currentPre == null
            currentPre == null -> true
            else -> currentPre >= targetPre
        }
    }

    @Serializable
    private data class PendingRepositoryUpdate(
        val id: String,
        val sha256: String,
        // Read old activation markers, but never allow them to delete a different provider.
        val replacedId: String? = null,
    )

    @Serializable
    private data class PendingLegacyProviderCleanup(
        val ids: List<String>,
        val targetVersionName: String,
    )

    fun hasPendingRepositoryUpdate(id: String): Boolean =
        validId(id) && PlatformSupport.exists("$modulesDir/.repository-pending/$id.json")

    fun queueRepositoryUpdate(zipPath: String, id: String, replacedId: String? = null): Boolean = platformSynchronized(this) {
        if (!validId(id) || (replacedId != null && replacedId != id)) return false
        val hash = PlatformSupport.sha256Hex(zipPath) ?: return false
        val directory = "$modulesDir/.repository-pending"
        val partial = "$directory/$id.zip.part"
        val metadata = "$directory/$id.json"
        if (!PlatformSupport.copyFile(zipPath, partial)) return false
        if (!PlatformSupport.moveFile(partial, "$directory/$id.zip")) return false
        if (!PlatformSupport.writeTextFile("$metadata.part", defaultJson.encodeToString(PendingRepositoryUpdate(id, hash)))) return false
        return PlatformSupport.moveFile("$metadata.part", metadata)
    }

    private fun removePendingRepositoryUpdate(id: String) {
        require(validId(id)) { "Invalid provider ID" }
        val directory = "$modulesDir/.repository-pending"
        // Remove the activation marker first; an orphaned ZIP is never applied on startup.
        check(!PlatformSupport.exists("$directory/$id.json") ||
            PlatformSupport.deleteRecursively("$directory/$id.json")) { "Cannot cancel the pending provider update" }
        PlatformSupport.deleteRecursively("$directory/$id.zip")
    }

    private fun applyPendingRepositoryUpdates() {
        val directory = "$modulesDir/.repository-pending"
        for (metadataPath in PlatformSupport.listChildFiles(directory).filter { it.endsWith(".json") }) {
            try {
                val pending = defaultJson.decodeFromString<PendingRepositoryUpdate>(
                    PlatformSupport.readTextFile(metadataPath) ?: error("Cannot read pending update"),
                )
                require(validId(pending.id) && lastPathSegment(metadataPath) == "${pending.id}.json")
                require(pending.replacedId == null || pending.replacedId == pending.id) { "Cross-ID updates are retired" }
                val archive = "$directory/${pending.id}.zip"
                require(PlatformSupport.sha256Hex(archive) == pending.sha256) { "Pending package hash mismatch" }
                // importZip removes the activation marker only after validating the complete new package.
                check(importZip(archive, pending.id) != null) { lastLoadError ?: "Pending update failed" }
            } catch (error: Exception) {
                lastPendingUpdateError = error.message ?: "Pending update failed"
                PlatformSupport.moveFile(metadataPath, "$metadataPath.failed")
            }
        }
    }

    private fun recoverRepositoryBackups() {
        for (directory in PlatformSupport.listChildDirectories(modulesDir)) {
            val name = lastPathSegment(directory)
            if (!name.startsWith(".repository-backup-")) continue
            val id = name.removePrefix(".repository-backup-")
            if (!validId(id)) continue
            val target = "$modulesDir/$id"
            if (PlatformSupport.exists(target) && !PlatformSupport.deleteRecursively(target)) continue
            if (!PlatformSupport.moveDir(directory, target)) lastPendingUpdateError = "Cannot recover provider $id"
        }
    }

    fun getAvailableProviders(): List<BackendProvider> = providers.all()
    fun getProvider(id: String): BackendProvider? = providers.get(id)
    fun getModuleDir(id: String): String {
        require(validId(id)) { "Invalid provider ID" }
        return "$modulesDir/$id"
    }

    fun deleteModule(id: String): Boolean = platformSynchronized(this) {
        if (!validId(id)) return false
        val directory = getModuleDir(id)
        try { removePendingRepositoryUpdate(id) } catch (error: Exception) {
            lastLoadError = error.message
            return false
        }
        if (!PlatformSupport.exists(directory)) {
            // A directory can disappear outside this manager while a scan is reading it.
            // remove() also advances the generation so that scan cannot resurrect the provider.
            runCatching { providers.remove(id)?.close() }
            updateProvidersFlow()
            return false
        }
        if (!PlatformSupport.deleteRecursively(directory)) return false
        runCatching { providers.remove(id)?.close() }
        updateProvidersFlow()
        return true
    }

    fun exportModule(id: String, zipPath: String): Boolean {
        lastExportError = null
        if (!validId(id) || !PlatformSupport.exists(getModuleDir(id))) {
            lastExportError = "Module directory does not exist: $id"
            return false
        }
        return if (PlatformSupport.zipDirTo(getModuleDir(id), zipPath)) true else {
            lastExportError = "Cannot export module: $id"
            false
        }
    }
}
