package cp.player.app.platform

import kotlinx.browser.window

actual fun shareText(text: String) {
    runCatching { window.navigator.clipboard.writeText(text) }
}

actual fun shareImage(
    imageBytes: ByteArray,
    fileName: String,
    extension: String,
    shareText: String?,
    chooserTitle: String?,
): ImageShareResult = ImageShareResult.Unsupported
