package cp.player.core.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking

actual object PlatformDispatchers {
    actual val IO: CoroutineDispatcher = Dispatchers.IO
}

actual inline fun <T> platformSynchronized(lock: Any, block: () -> T): T = synchronized(lock, block)

actual fun monotonicTimeNanos(): Long = System.nanoTime()

actual fun platformProperty(name: String): String? = System.getProperty(name)

internal actual fun Throwable.isNativeLinkageError(): Boolean = this is LinkageError

internal actual fun executeBlockingOrDirect(
    blocking: suspend () -> Unit,
    direct: () -> Unit,
) {
    runBlocking { blocking() }
}

internal actual fun runConcurrentInitTasks(vararg tasks: () -> Unit) {
    if (tasks.isEmpty()) return
    runBlocking(Dispatchers.IO) {
        tasks.map { task -> async { task() } }.awaitAll()
    }
}
