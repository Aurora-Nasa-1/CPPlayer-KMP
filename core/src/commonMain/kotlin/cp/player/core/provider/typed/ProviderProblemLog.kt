package cp.player.core.provider.typed

import cp.player.core.monitor.HealthMonitor
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import cp.player.sdk.DiagnosticIssue

/**
 * Bounded, deduplicated sink for non-fatal provider reports.
 *
 * Providers may call `context.reportProblem` while a business call still succeeds.
 * The host keeps at most [MAX_ISSUES] recent entries per provider and drops repeats
 * of the same issue id inside [DEDUPE_MS]. Reports are advisory only: they never
 * change the business result and never throw back into the provider.
 */
object ProviderProblemLog {
    private const val MAX_ISSUES = 50
    private const val DEDUPE_MS = 5 * 60 * 1000L

    private data class Entry(val issue: DiagnosticIssue, val at: Long)

    private val lock = Any()
    private val byProvider = mutableMapOf<String, ArrayDeque<Entry>>()
    private val lastSeen = mutableMapOf<String, Long>()

    fun record(providerId: String, issue: DiagnosticIssue) {
        if (providerId.isBlank() || issue.id.isBlank()) return
        val now = currentTimeMillis()
        val dedupeKey = "$providerId\u0000${issue.id}"
        val accepted = platformSynchronized(lock) {
            val previous = lastSeen[dedupeKey]
            if (previous != null && now - previous in 0..DEDUPE_MS) {
                false
            } else {
                lastSeen[dedupeKey] = now
                val entries = byProvider.getOrPut(providerId) { ArrayDeque() }
                entries.addLast(Entry(issue, now))
                while (entries.size > MAX_ISSUES) entries.removeFirst()
                true
            }
        }
        if (!accepted) return
        HealthMonitor.recordCall(
            HealthMonitor.ApiCallRecord(
                timestamp = now,
                providerId = providerId,
                operation = "reportProblem:${issue.id}",
                durationMs = 0,
                level = HealthMonitor.HealthLevel.WARNING,
                errorMessage = issue.userMessage ?: issue.message,
            ),
        )
    }

    fun recent(providerId: String, limit: Int = MAX_ISSUES): List<DiagnosticIssue> =
        platformSynchronized(lock) {
            byProvider[providerId].orEmpty().takeLast(limit.coerceIn(1, MAX_ISSUES)).map { it.issue }
        }

    fun clear(providerId: String) {
        platformSynchronized(lock) {
            byProvider.remove(providerId)
            lastSeen.keys.removeAll { it.startsWith("$providerId\u0000") }
        }
    }

    fun clear() {
        platformSynchronized(lock) {
            byProvider.clear()
            lastSeen.clear()
        }
    }
}
