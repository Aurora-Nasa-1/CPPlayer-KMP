package cp.player.app.presentation.chat

/** Identity of a conversation request; numeric peer IDs are only provider-local. */
data class ChatSessionIdentity(
    val providerId: String,
    val sourceGeneration: Int,
    val myUid: Long,
    val peerUid: Long,
)

/** Tracks which conversation request is still allowed to update a reused chat model. */
internal class ChatRequestGate {
    private val lock = Any()
    private var generation = 0L
    private var currentSession: ChatSessionIdentity? = null

    fun begin(session: ChatSessionIdentity): Long = cp.player.core.util.platformSynchronized(lock) {
        currentSession = session
        generation += 1L
        generation
    }

    fun currentToken(session: ChatSessionIdentity): Long? = cp.player.core.util.platformSynchronized(lock) {
        generation.takeIf { currentSession == session }
    }

    fun isCurrent(session: ChatSessionIdentity, token: Long): Boolean = cp.player.core.util.platformSynchronized(lock) {
        currentSession == session && generation == token
    }

    fun invalidate() = cp.player.core.util.platformSynchronized(lock) {
        currentSession = null
        generation += 1L
    }
}
