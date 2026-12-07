package cp.player.app.platform

import android.content.ClipData
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

actual fun shareText(text: String) {
    val ctx = ctxOrNull ?: return
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
    } catch (_: Exception) {
    }
}

actual fun shareImage(
    imageBytes: ByteArray,
    fileName: String,
    extension: String,
    shareText: String?,
    chooserTitle: String?,
): ImageShareResult {
    val ctx = ctxOrNull ?: return ImageShareResult.Failed
    if (imageBytes.isEmpty()) return ImageShareResult.Failed
    val safeExtension = extension.removePrefix(".").lowercase().ifBlank { "png" }
    val safeName = fileName
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
        .trim()
        .trim('.')
        .ifBlank { "CPPlayer-poster" }
        .take(80)
    val mimeType = when (safeExtension) {
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        else -> "image/png"
    }
    return try {
        val shareDir = File(ctx.cacheDir, "shared_posters").apply { mkdirs() }
        // 清理历史临时分享图，避免缓存目录无限膨胀
        shareDir.listFiles()?.forEach { old ->
            if (old.isFile && System.currentTimeMillis() - old.lastModified() > 3_600_000L) {
                old.delete()
            }
        }
        val target = File(shareDir, "$safeName.$safeExtension")
        target.writeBytes(imageBytes)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", target)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!shareText.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
        ImageShareResult.Shared(copiedToClipboard = false)
    } catch (_: Exception) {
        ImageShareResult.Failed
    }
}
