package cp.player.core.pluginrepo

import cp.player.core.lyricsplugin.HostApiRegistry
import cp.player.core.provider.HOST_PROVIDER_API_VERSION
import cp.player.core.provider.PROVIDER_SDK_CONTRACT

data class SelectedV2Release(
    val plugin: RepositoryPluginV2,
    val release: RepositoryReleaseV2,
    val artifact: PluginArtifactV2,
)

data class V2Selection(
    val selected: SelectedV2Release?,
    val incompatibility: String?,
)

private val CHANNEL_RANK = mapOf("stable" to 0, "beta" to 1, "nightly" to 2)
private val NATIVE_RUNTIMES = setOf("native", "jni")

/**
 * Highest compatible release for the current host.
 *
 * The selector never reads platform booleans from the catalog. It compares the catalog's
 * declared requirements with the host capability snapshot in [PluginTarget].
 */
fun RepositoryPluginV2.selectRelease(
    target: PluginTarget,
    currentAppVersion: String?,
    channel: String = "stable",
): V2Selection {
    if (status != "active") return V2Selection(null, "Plugin is $status")
    if (!target.installable) return V2Selection(null, "This platform only supports browsing plugins")
    val allowedChannel = CHANNEL_RANK[channel] ?: 0
    val ordered = releases
        .filter { it.status == "active" || it.status == "deprecated" }
        .filter { (CHANNEL_RANK[it.channel] ?: Int.MAX_VALUE) <= allowedChannel }
        .sortedWith(releaseComparator(kind))
    if (ordered.isEmpty()) return V2Selection(null, "No installable release for channel $channel")

    var reason: String? = null
    for (release in ordered) {
        val failure = release.requirementFailure(this, target, currentAppVersion)
        if (failure != null) {
            reason = failure
            continue
        }
        when (val match = release.selectArtifact(target)) {
            is ArtifactSelection.Match -> return V2Selection(SelectedV2Release(this, release, match.artifact), null)
            is ArtifactSelection.Miss -> reason = match.reason
        }
    }
    return V2Selection(null, reason ?: "No compatible package")
}

/** Effective status of an installed version, including the plugin-level revocation floor. */
/** Highest release regardless of compatibility; used only for display when nothing is installable. */
fun RepositoryPluginV2.highestRelease(): RepositoryReleaseV2? =
    releases.maxWithOrNull(releaseComparator(kind))

fun RepositoryPluginV2.statusOf(version: String, versionCode: Int? = null): String {
    val release = releases.find {
        it.version == version && (versionCode == null || it.versionCode == versionCode)
    }
    val belowFloor = revocation?.below?.let { floor ->
        PluginVersion.compare(version, floor)?.let { it < 0 } == true
    } == true
    return when {
        belowFloor -> "revoked"
        release != null -> release.status
        else -> "unknown"
    }
}

fun PluginCatalogV2.pluginFor(key: String): RepositoryPluginV2? = plugins.find { it.key == key }

private fun releaseComparator(kind: String): Comparator<RepositoryReleaseV2> = Comparator { left, right ->
    val order = if (kind == "lyrics") {
        val leftCode = left.versionCode ?: 0
        val rightCode = right.versionCode ?: 0
        if (leftCode != rightCode) leftCode.compareTo(rightCode)
        else PluginVersion.compare(left.version, right.version) ?: 0
    } else {
        PluginVersion.compare(left.version, right.version) ?: 0
    }
    -order
}

private fun RepositoryReleaseV2.requirementFailure(
    plugin: RepositoryPluginV2,
    target: PluginTarget,
    currentAppVersion: String?,
): String? {
    val expectedContract = if (plugin.kind == "lyrics") "lyrico-js-v1" else PROVIDER_SDK_CONTRACT
    if (requires.contract != expectedContract) {
        return "Unsupported contract ${requires.contract}"
    }
    val hostApi = if (plugin.kind == "lyrics") HostApiRegistry.HOST_API_VERSION else HOST_PROVIDER_API_VERSION
    if (!requires.hostApi.contains(hostApi)) {
        return "Requires host API ${requires.hostApi.display()} (current $hostApi)"
    }
    if (plugin.kind == "lyrics") {
        val range = requires.pluginApi ?: return "Lyrics release must declare pluginApi"
        if (!range.contains(HostApiRegistry.PLUGIN_API_VERSION)) {
            return "Requires plugin API ${range.display()} (current ${HostApiRegistry.PLUGIN_API_VERSION})"
        }
    }
    requires.app?.let { app ->
        if (app.min != null) {
            if (currentAppVersion == null) return "Requires CPPlayer ${app.min} or newer"
            val order = PluginVersion.compare(currentAppVersion, app.min)
                ?: return "Cannot compare CPPlayer version $currentAppVersion with ${app.min}"
            if (order < 0) return "Requires CPPlayer ${app.min} or newer (current $currentAppVersion)"
        }
        if (app.max != null) {
            if (currentAppVersion == null) return "Requires CPPlayer ${app.max} or older"
            val order = PluginVersion.compare(currentAppVersion, app.max)
                ?: return "Cannot compare CPPlayer version $currentAppVersion with ${app.max}"
            if (order > 0) return "Requires CPPlayer ${app.max} or older (current $currentAppVersion)"
        }
    }
    val missing = requires.features.firstOrNull { it !in target.features }
    if (missing != null) return "Requires host feature $missing"
    return null
}

private sealed interface ArtifactSelection {
    data class Match(val artifact: PluginArtifactV2) : ArtifactSelection
    data class Miss(val reason: String) : ArtifactSelection
}

private fun RepositoryReleaseV2.selectArtifact(target: PluginTarget): ArtifactSelection {
    val platformMatches = artifacts.filter {
        (it.target.platform == "any" || it.target.platform == target.platform) &&
            (it.target.arch == "any" || it.target.arch == target.arch)
    }
    if (platformMatches.isEmpty()) {
        return ArtifactSelection.Miss("No package for ${target.platform} / ${target.arch}")
    }
    val runtimeMatches = platformMatches.filter { it.runtime in target.runtimes }
    if (runtimeMatches.isEmpty()) {
        return ArtifactSelection.Miss(
            "No package for runtime ${platformMatches.map { it.runtime }.distinct().joinToString()} " +
                "on ${target.platform} / ${target.arch}",
        )
    }
    val candidates = runtimeMatches.filter { artifact ->
        artifact.runtime !in NATIVE_RUNTIMES || artifact.nativeExports.any { it in target.nativeExports }
    }
    if (candidates.isEmpty()) {
        return ArtifactSelection.Miss(
            "Native package only exports ${runtimeMatches.flatMap { it.nativeExports }.distinct().joinToString()}; " +
                "host supports ${target.nativeExports.joinToString()}",
        )
    }
    val ranked = candidates.sortedWith(
        compareByDescending<PluginArtifactV2> { targetScore(it.target, target) }
            .thenByDescending { it.priority }
            .thenByDescending { runtimeRank(it.runtime) },
    )
    val best = ranked.first()
    val tie = ranked.takeWhile {
        targetScore(it.target, target) == targetScore(best.target, target) &&
            it.priority == best.priority &&
            runtimeRank(it.runtime) == runtimeRank(best.runtime)
    }
    if (tie.size > 1) return ArtifactSelection.Miss("Ambiguous platform packages")
    return ArtifactSelection.Match(best)
}

private fun targetScore(target: PluginArtifactTarget, host: PluginTarget): Int =
    (if (target.platform == host.platform) 2 else 0) + (if (target.arch == host.arch) 1 else 0)

private fun runtimeRank(runtime: String): Int = when (runtime) {
    "native" -> 4
    "script" -> 3
    "js" -> 2
    "jni" -> 1
    else -> 0
}

private fun PluginIntRange.display(): String =
    if (max == null) "$min+" else "$min..$max"
