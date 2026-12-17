package cp.player.app.platform

import androidx.compose.runtime.Composable

@Composable
actual fun rememberZipPicker(onPicked: (zipPath: String?) -> Unit): () -> Unit = {
    onPicked(null)
}

@Composable
actual fun rememberZipSaver(fileName: String, onWriteTo: (destPath: String?) -> Boolean): () -> Unit = {
    onWriteTo(null)
}

@Composable
actual fun rememberDirectoryPicker(onPicked: (dirPath: String?) -> Unit): () -> Unit = {
    onPicked(null)
}

@Composable
actual fun rememberImagePicker(onPicked: (imagePath: String?) -> Unit): () -> Unit = {
    onPicked(null)
}

@Composable
actual fun rememberTextFilePicker(onLoaded: (content: String?) -> Unit): () -> Unit = {
    onLoaded(null)
}

@Composable
actual fun rememberTextFileSaver(
    fileName: String,
    provideContent: () -> String,
    onFinished: (saved: Boolean) -> Unit,
): () -> Unit = {
    onFinished(false)
}

actual fun deleteManagedCustomBackgroundFile(path: String?) = Unit

actual fun sendPlatformToast(message: String) {
    println("[Toast] $message")
}
