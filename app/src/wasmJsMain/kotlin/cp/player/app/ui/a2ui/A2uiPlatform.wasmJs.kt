package cp.player.app.ui.a2ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cp.player.app.i18n.cpStrings

internal actual val A2UI_PROTOCOL_VERSION: String = "v0.9"

@Composable
actual fun rememberA2uiRuntime(): A2uiRuntime {
    val unsupported = cpStrings().ai.statusFailed
    return remember(unsupported) { A2uiRuntime(unsupported) }
}

actual class A2uiRuntime internal constructor(
    private val unsupportedMessage: String,
) {
    actual var isGenerating by mutableStateOf(false)
        private set

    actual var statusLine by mutableStateOf("")
        private set

    actual var errorText by mutableStateOf<String?>(null)
        private set

    actual var receivedMessages by mutableIntStateOf(0)
        private set

    actual var rawOutput by mutableStateOf("")
        private set

    actual suspend fun generate(prompt: String): Result<Unit> =
        Result.failure<Unit>(UnsupportedOperationException(unsupportedMessage)).also {
            errorText = unsupportedMessage
            statusLine = unsupportedMessage
        }

    actual fun submit(json: String) {
        errorText = unsupportedMessage
    }

    actual fun feed(chunk: String) {}

    actual fun flush() {}

    actual fun deleteAllSurfaces() {}
}

@Composable
actual fun A2uiSurfaceHost(
    runtime: A2uiRuntime,
    actionHandler: A2uiActionHandler,
    modifier: Modifier,
    expressiveMotion: Boolean,
    emptyContent: @Composable () -> Unit,
) {
    emptyContent()
}

actual class A2uiActionHandler

@Composable
actual fun rememberA2uiActionHandler(onPrompt: (String) -> Unit): A2uiActionHandler =
    remember { A2uiActionHandler() }
