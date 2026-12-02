package cp.player.core.provider.typed

import cp.player.core.util.platformSynchronized
import cp.player.sdk.ProviderDiagnostics

/**
 * Last successful `provider.diagnose` result per provider, exposed through the
 * synchronous [cp.player.core.provider.BackendProvider.getDiagnostics] facade.
 *
 * The real diagnose call is suspend; this cache is only a snapshot for views
 * that cannot await (for example the health screen's key/value block).
 */
object ProviderDiagnosticsCache {
    private val lock = Any()
    private val latest = mutableMapOf<String, ProviderDiagnostics>()

    fun record(providerId: String, diagnostics: ProviderDiagnostics) {
        if (providerId.isBlank()) return
        platformSynchronized(lock) { latest[providerId] = diagnostics }
    }

    /** Full structured result for views that want severity/affected capabilities. */
    fun latest(providerId: String): ProviderDiagnostics? = platformSynchronized(lock) { latest[providerId] }

    fun snapshot(providerId: String): Map<String, String> = platformSynchronized(lock) {
        val diagnostics = latest[providerId] ?: return emptyMap()
        buildMap {
            put("status", diagnostics.status)
            diagnostics.summary?.takeIf { it.isNotBlank() }?.let { put("summary", it) }
            diagnostics.issues.forEach { issue ->
                val label = "issue.${issue.id}"
                put(label, "${issue.severity}: ${issue.userMessage ?: issue.message}")
            }
            diagnostics.metadata.forEach { entry -> put(entry.key, entry.value) }
            ProviderProblemLog.recent(providerId).forEach { issue ->
                put("reported.${issue.id}", "${issue.severity}: ${issue.userMessage ?: issue.message}")
            }
        }
    }

    fun clear(providerId: String) {
        platformSynchronized(lock) { latest.remove(providerId) }
    }

    fun clear() {
        platformSynchronized(lock) { latest.clear() }
    }
}
