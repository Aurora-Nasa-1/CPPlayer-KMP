package cp.player.core.pluginrepo

import cp.player.core.lyricsplugin.HostApiRegistry
import cp.player.core.provider.HOST_PROVIDER_API_VERSION
import cp.player.core.provider.PROVIDER_SDK_CONTRACT
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class RepositoryPluginKind {
    @SerialName("provider") PROVIDER,
    @SerialName("lyrics") LYRICS,
}

@Serializable
data class PluginCatalog(
    val schemaVersion: Int = 1,
    val name: String,
    val plugins: List<RepositoryPlugin> = emptyList(),
)

@Serializable
data class RepositoryPlugin(
    val id: String,
    val kind: RepositoryPluginKind,
    val name: String,
    val version: String,
    val description: String = "",
    val author: String = "",
    val homepage: String? = null,
    val icon: String? = null,
    val changelog: String = "",
    val minAppVersion: String? = null,
    val versionCode: Int? = null,
    val apiVersion: Int = 1,
    val minHostApiVersion: Int = 1,
    val artifacts: List<PluginArtifact>,
) {
    val key: String get() = "${kind.name.lowercase()}:$id"
}

@Serializable
data class PluginArtifact(
    val platform: String,
    val arch: String = "any",
    val runtime: String,
    val url: String,
    val sha256: String? = null,
    val bytes: Long? = null,
)

@Serializable
data class PluginRepositorySource(
    val url: String,
    val name: String,
    val enabled: Boolean = true,
    /** v2 repository identity. Null for legacy v1 sources. */
    val repositoryId: String? = null,
    val schemaVersion: Int = 1,
    /** stable / beta / nightly; v1 sources ignore it. */
    val channel: String = "stable",
)

@Serializable
data class ManagedPluginInstall(
    val key: String,
    val sourceUrl: String,
    val version: String,
    val versionCode: Int? = null,
    val sha256: String? = null,
    val pendingRestart: Boolean = false,
)

data class InstalledRepositoryPlugin(
    val key: String,
    val version: String,
    val versionCode: Int? = null,
    val bundled: Boolean = false,
    val name: String = key.substringAfter(':'),
)

data class PluginInstallOutcome(val restartRequired: Boolean = false, val warning: String? = null)

/**
 * Host capability snapshot used by the v2 release selector.
 *
 * [platform] / [arch] keep the v1 meaning. The extra sets describe what this host can
 * actually load, so a JNI-only package is rejected before download on a GraalVM native
 * image, and an Android host never selects a C-ABI-only package.
 */
data class PluginTarget(
    val platform: String,
    val arch: String,
    val runtimes: Set<String> = setOf("js", "script", "native"),
    val nativeExports: Set<String> = setOf("jni", "c-abi-v1"),
    val features: Set<String> = emptySet(),
    val installable: Boolean = true,
)

data class PluginCatalogEntry(
    val source: PluginRepositorySource,
    val plugin: RepositoryPlugin,
    val artifact: PluginArtifact?,
    val incompatibility: String?,
    val installed: InstalledRepositoryPlugin? = null,
    val managed: ManagedPluginInstall? = null,
    /** Non-null when this entry came from a v2 release selection. */
    val v2: SelectedV2Release? = null,
    /** Effective status of the installed version: active / deprecated / yanked / revoked / unknown. */
    val installedStatus: String? = null,
) {
    val updateAvailable: Boolean
        get() = installed != null && !installed.bundled && managed?.pendingRestart != true &&
            (managed == null || managed.sourceUrl == source.url) &&
            when (plugin.kind) {
                RepositoryPluginKind.LYRICS ->
                    plugin.versionCode != null && plugin.versionCode > (installed.versionCode ?: managed?.versionCode ?: 0)
                RepositoryPluginKind.PROVIDER ->
                    PluginVersion.compare(plugin.version, installed.version)?.let { it > 0 } == true
            }

    /** Installed version was revoked/yanked; a lower safe release may be installed deliberately. */
    val recoveryAvailable: Boolean
        get() = installed != null && installedStatus in setOf("yanked", "revoked") &&
            v2 != null && v2.release.version != installed.version
}

enum class PluginInstallPhase { DOWNLOADING, VERIFYING, INSTALLING, COMPLETE, RESTART_REQUIRED, FAILED }

data class PluginInstallTask(
    val key: String,
    val sourceUrl: String,
    val phase: PluginInstallPhase,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val message: String? = null,
)

data class PluginRepositoryState(
    val sources: List<PluginRepositorySource> = emptyList(),
    val entries: List<PluginCatalogEntry> = emptyList(),
    val sourceErrors: Map<String, String> = emptyMap(),
    val networkEnabled: Boolean = false,
    val autoCheck: Boolean = false,
    val refreshing: Boolean = false,
    val lastCheckedAt: Long? = null,
    val task: PluginInstallTask? = null,
    val installedPlugins: List<InstalledRepositoryPlugin> = emptyList(),
    val managedInstalls: List<ManagedPluginInstall> = emptyList(),
)

/**
 * v2 catalog: one repository holds multiple publishers, plugins and releases.
 *
 * Unknown top-level fields are ignored. Unknown plugin / release / artifact values are
 * skipped by the parser instead of failing the whole source.
 */
@Serializable
data class PluginCatalogV2(
    val schemaVersion: Int = 2,
    val repository: RepositoryDescriptorV2,
    val plugins: List<RepositoryPluginV2> = emptyList(),
)

@Serializable
data class RepositoryDescriptorV2(
    val id: String,
    val name: String,
)

@Serializable
data class RepositoryPluginV2(
    val id: String,
    val publisher: String,
    val kind: String,
    val name: String,
    val description: String = "",
    val homepage: String? = null,
    val icon: String? = null,
    val status: String = "active",
    val replacement: String? = null,
    val releases: List<RepositoryReleaseV2> = emptyList(),
    val revocation: PluginRevocationV2? = null,
) {
    val key: String get() = "$kind:$id"
}

@Serializable
data class PluginRevocationV2(
    val below: String,
    val reason: String = "",
    val advisoryUrl: String? = null,
    val severity: String? = null,
)

@Serializable
data class RepositoryReleaseV2(
    val version: String,
    val versionCode: Int? = null,
    val channel: String = "stable",
    val status: String = "active",
    val statusReason: String? = null,
    val publishedAt: String? = null,
    val changelog: String = "",
    val requires: PluginRequirementsV2 = PluginRequirementsV2(),
    val artifacts: List<PluginArtifactV2> = emptyList(),
)

@Serializable
data class PluginRequirementsV2(
    val contract: String = PROVIDER_SDK_CONTRACT,
    val hostApi: PluginIntRange = PluginIntRange(),
    /**
     * Legacy manifest projection. It is only used to verify the downloaded package and
     * never decides compatibility; v2 selection uses [contract] + [hostApi] + [features].
     */
    val apiVersion: Int = 1,
    /** Lyrics-only plugin API range. Providers omit it. */
    val pluginApi: PluginIntRange? = null,
    val app: PluginAppRange? = null,
    val features: List<String> = emptyList(),
)

@Serializable
data class PluginIntRange(
    val min: Int = 1,
    val max: Int? = null,
) {
    fun contains(value: Int): Boolean = value >= min && (max == null || value <= max)
}

@Serializable
data class PluginAppRange(
    val min: String? = null,
    val max: String? = null,
)

@Serializable
data class PluginArtifactV2(
    val target: PluginArtifactTarget,
    val runtime: String,
    val nativeExports: List<String> = emptyList(),
    val priority: Int = 0,
    val url: String,
    /** Optional; official HTTPS sources do not require it. */
    val sha256: String? = null,
)

@Serializable
data class PluginArtifactTarget(
    val platform: String,
    val arch: String = "any",
)

/** Strict SemVer comparison; unknown legacy versions are never guessed to be newer. */
object PluginVersion {
    private val pattern = Regex(
        "^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)" +
            "(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?" +
            "(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?$",
    )

    private fun parse(value: String): List<String>? {
        val match = pattern.matchEntire(value) ?: return null
        val pre = match.groupValues[4]
        if (pre.isNotEmpty() && pre.split('.').any {
                it.all(Char::isDigit) && it.length > 1 && it.startsWith('0')
            }) return null
        return match.groupValues
    }

    fun isValid(value: String): Boolean = parse(value) != null

    fun compare(left: String, right: String): Int? {
        val a = parse(left) ?: return null
        val b = parse(right) ?: return null
        for (index in 1..3) {
            val order = compareNumeric(a[index], b[index])
            if (order != 0) return order
        }
        val ap = a[4]
        val bp = b[4]
        if (ap.isEmpty() || bp.isEmpty()) return when {
            ap == bp -> 0
            ap.isEmpty() -> 1
            else -> -1
        }
        val ai = ap.split('.')
        val bi = bp.split('.')
        for (index in 0 until minOf(ai.size, bi.size)) {
            val x = ai[index]
            val y = bi[index]
            val xn = x.all(Char::isDigit)
            val yn = y.all(Char::isDigit)
            val order = when {
                xn && yn -> compareNumeric(x, y)
                xn != yn -> if (xn) -1 else 1
                else -> x.compareTo(y)
            }
            if (order != 0) return order
        }
        return ai.size.compareTo(bi.size)
    }

    private fun compareNumeric(a: String, b: String): Int =
        a.length.compareTo(b.length).takeIf { it != 0 } ?: a.compareTo(b)
}

fun RepositoryPlugin.compatibility(
    target: PluginTarget,
    currentAppVersion: String? = null,
): Pair<PluginArtifact?, String?> {
    if (minAppVersion != null) {
        if (currentAppVersion == null) return null to "Requires CPPlayer $minAppVersion or newer"
        val order = PluginVersion.compare(currentAppVersion, minAppVersion)
            ?: return null to "Cannot compare CPPlayer version $currentAppVersion with $minAppVersion"
        if (order < 0) return null to "Requires CPPlayer $minAppVersion or newer (current $currentAppVersion)"
    }
    if (minHostApiVersion < 1 || apiVersion < 1) return null to "Invalid API version"
    when (kind) {
        RepositoryPluginKind.PROVIDER ->
            if (minHostApiVersion > HOST_PROVIDER_API_VERSION) {
                return null to "Requires provider host API $minHostApiVersion (current $HOST_PROVIDER_API_VERSION)"
            }
        RepositoryPluginKind.LYRICS -> {
            if (!HostApiRegistry.supportsHostApiVersion(minHostApiVersion) ||
                !HostApiRegistry.supportsPluginApiVersion(apiVersion)
            ) return null to "Unsupported lyrics API $apiVersion / host API $minHostApiVersion"
        }
    }
    val matches = artifacts.filter {
        (it.platform == "any" || it.platform == target.platform) &&
            (it.arch == "any" || it.arch == target.arch)
    }
    if (matches.isEmpty()) return null to "No package for ${target.platform} / ${target.arch}"
    val ranked = matches.groupBy {
        (if (it.platform == target.platform) 2 else 0) + (if (it.arch == target.arch) 1 else 0)
    }
    val best = ranked.getValue(ranked.keys.max())
    if (best.size != 1) return null to "Ambiguous platform packages"
    val artifact = best.single()
    if (kind == RepositoryPluginKind.PROVIDER && artifact.runtime !in setOf("js", "script", "jni", "native") ||
        kind == RepositoryPluginKind.LYRICS && artifact.runtime != "rhino-js"
    ) return null to "Unsupported plugin runtime"
    return artifact to null
}
