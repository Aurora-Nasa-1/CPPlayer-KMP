package cp.player.core.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlin.time.TimeSource

actual object PlatformDispatchers {
    actual val IO: CoroutineDispatcher = Dispatchers.Default
}

actual inline fun <T> platformSynchronized(lock: Any, block: () -> T): T = block()

private val monotonicOrigin = TimeSource.Monotonic.markNow()

actual fun monotonicTimeNanos(): Long = monotonicOrigin.elapsedNow().inWholeNanoseconds

actual fun platformProperty(name: String): String? = null

internal actual fun Throwable.isNativeLinkageError(): Boolean = false

internal actual fun executeBlockingOrDirect(
    blocking: suspend () -> Unit,
    direct: () -> Unit,
) {
    direct()
}

internal actual fun runConcurrentInitTasks(vararg tasks: () -> Unit) {
    for (task in tasks) {
        task()
    }
}
