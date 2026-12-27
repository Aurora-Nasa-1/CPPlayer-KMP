package cp.player.app.platform

import java.io.File

actual fun isLyricoInstalled(): Boolean = false

actual fun installedLyricoPackage(): String? = null

actual fun launchLyricoExternalEdit(pathOrUri: String): LyricoLaunchResult =
    LyricoLaunchResult.UNSUPPORTED_PLATFORM

actual fun setOnLyricoEditResult(callback: ((LyricoEditResult) -> Unit)?) = Unit

actual fun writeSidecarLyricsFile(audioPath: String, lyricsContent: String): Boolean {
    if (audioPath.isBlank() || audioPath.startsWith("content://") || audioPath.contains("://")) {
        return false
    }
    val file = File(audioPath)
    val parent = file.parentFile ?: return false
    val baseName = file.nameWithoutExtension
    if (baseName.isBlank()) return false
    return runCatching {
        if (!parent.exists()) parent.mkdirs()
        val lrcFile = File(parent, "$baseName.lrc")
        lrcFile.writeText(lyricsContent, Charsets.UTF_8)
        true
    }.getOrDefault(false)
}
