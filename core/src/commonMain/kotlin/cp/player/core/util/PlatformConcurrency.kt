package cp.player.core.util

import kotlinx.coroutines.CoroutineDispatcher

expect object PlatformDispatchers {
    val IO: CoroutineDispatcher
}

expect inline fun <T> platformSynchronized(lock: Any, block: () -> T): T

expect fun monotonicTimeNanos(): Long

expect fun platformProperty(name: String): String?

internal expect fun Throwable.isNativeLinkageError(): Boolean

internal expect fun executeBlockingOrDirect(
    blocking: suspend () -> Unit,
    direct: () -> Unit,
)

internal expect fun runConcurrentInitTasks(vararg tasks: () -> Unit)
