package cp.player.app.platform

import cp.player.app.ui.util.UiEvents
import java.io.File

/**
 * 分享链接 = 写系统剪贴板，不经过 `java.awt.Toolkit` / `javax.swing.SwingUtilities`。
 *
 * Windows 走 [Win32Clipboard]（FFM 调 user32/kernel32），Linux 用 `xclip`，
 * macOS 用 `pbcopy`。Win32 剪贴板不要求 EDT，所以这里直接在调用线程里完成并提示。
 */
actual fun shareText(text: String) {
    val copied = if (Win32Clipboard.isSupported()) {
        Win32Clipboard.copy(text)
    } else {
        copyViaCommand(text.toByteArray(Charsets.UTF_8), selectTextCommand())
    }
    UiEvents.notify(if (copied) "链接已复制到剪贴板，粘贴给朋友即可分享" else "复制失败")
}

actual fun shareImage(
    imageBytes: ByteArray,
    fileName: String,
    extension: String,
    shareText: String?,
    chooserTitle: String?,
): ImageShareResult {
    if (imageBytes.isEmpty()) return ImageShareResult.Failed
    val copied = when {
        Win32Clipboard.isSupported() -> Win32Clipboard.copyPng(imageBytes)
        desktopPlatform() == "macos" -> copyPngMacOs(imageBytes)
        else -> copyPngLinux(imageBytes)
    }
    return if (copied) {
        ImageShareResult.Shared(copiedToClipboard = true)
    } else {
        ImageShareResult.Failed
    }
}

private fun selectTextCommand(): List<String> {
    val os = System.getProperty("os.name").orEmpty()
    return if (os.startsWith("Mac OS", ignoreCase = true)) {
        listOf("pbcopy")
    } else {
        listOf("xclip", "-selection", "clipboard")
    }
}

private fun copyPngLinux(pngBytes: ByteArray): Boolean {
    val hasWayland = !System.getenv("WAYLAND_DISPLAY").isNullOrBlank()
    val commands = if (hasWayland) {
        listOf(
            listOf("wl-copy", "--type", "image/png"),
            listOf("xclip", "-selection", "clipboard", "-t", "image/png", "-i"),
        )
    } else {
        listOf(
            listOf("xclip", "-selection", "clipboard", "-t", "image/png", "-i"),
            listOf("wl-copy", "--type", "image/png"),
        )
    }
    return commands.any { copyViaCommand(pngBytes, it) }
}

private fun copyPngMacOs(pngBytes: ByteArray): Boolean = runCatching {
    val tmp = File.createTempFile("cpplayer-poster-", ".png")
    try {
        tmp.writeBytes(pngBytes)
        val escaped = tmp.absolutePath.replace("\\", "\\\\").replace("\"", "\\\"")
        val script = "set the clipboard to (read (POSIX file \"$escaped\") as «class PNGf»)"
        ProcessBuilder("osascript", "-e", script).start().waitFor() == 0
    } finally {
        tmp.delete()
    }
}.getOrDefault(false)

private fun copyViaCommand(bytes: ByteArray, command: List<String>): Boolean = runCatching {
    val process = ProcessBuilder(command).start()
    process.outputStream.use { it.write(bytes) }
    process.waitFor() == 0
}.getOrDefault(false)
