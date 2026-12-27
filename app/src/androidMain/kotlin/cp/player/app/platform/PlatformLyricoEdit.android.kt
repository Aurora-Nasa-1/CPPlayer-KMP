package cp.player.app.platform

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/**
 * MainActivity 注册的 `StartActivityForResult` 启动器桥接（app 模块不直接依赖 app-android）。
 */
@Volatile
private var lyricoActivityLauncher: ((Intent, targetPath: String, originalUri: String) -> Boolean)? = null

@Volatile
private var lyricoResultCallback: ((LyricoEditResult) -> Unit)? = null

/** 由 MainActivity 在 onCreate/onDestroy 注册与注销 Lyrico ActivityResult 启动器。 */
fun setLyricoActivityLauncher(
    launcher: ((Intent, targetPath: String, originalUri: String) -> Boolean)?,
) {
    lyricoActivityLauncher = launcher
}

/** 由 MainActivity 在收到 `ActivityResultContracts.StartActivityForResult` 回调时触发。 */
fun notifyLyricoEditResult(success: Boolean, targetPath: String?, returnedUri: String?) {
    lyricoResultCallback?.invoke(
        LyricoEditResult(
            success = success,
            targetPath = targetPath,
            returnedUri = returnedUri,
        ),
    )
}

actual fun installedLyricoPackage(): String? = when {
    isPackageInstalled(LYRICO_PACKAGE_RELEASE) -> LYRICO_PACKAGE_RELEASE
    isPackageInstalled(LYRICO_PACKAGE_DEBUG) -> LYRICO_PACKAGE_DEBUG
    else -> null
}

actual fun isLyricoInstalled(): Boolean = installedLyricoPackage() != null

actual fun setOnLyricoEditResult(callback: ((LyricoEditResult) -> Unit)?) {
    lyricoResultCallback = callback
}

actual fun launchLyricoExternalEdit(pathOrUri: String): LyricoLaunchResult {
    val ctx = ctxOrNull ?: return LyricoLaunchResult.FAILED
    if (pathOrUri.isBlank()) return LyricoLaunchResult.URI_UNAVAILABLE

    val pkg = installedLyricoPackage() ?: return LyricoLaunchResult.NOT_INSTALLED
    val audioUri = resolveWritableAudioUri(ctx, pathOrUri) ?: return LyricoLaunchResult.URI_UNAVAILABLE

    val intent = Intent(LYRICO_ACTION_EDIT_TAG).apply {
        setPackage(pkg)
        setDataAndType(audioUri, "audio/*")
        clipData = ClipData.newRawUri("audio", audioUri)
        addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    return try {
        val launcher = lyricoActivityLauncher
        if (launcher != null && launcher(intent, pathOrUri, audioUri.toString())) {
            LyricoLaunchResult.LAUNCHED
        } else {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            LyricoLaunchResult.LAUNCHED
        }
    } catch (_: ActivityNotFoundException) {
        LyricoLaunchResult.NOT_INSTALLED
    } catch (_: Exception) {
        LyricoLaunchResult.FAILED
    }
}

/**
 * 准备支持 `rw` 模式定位描述符的 `content://` URI（符合 Lyrico 规范）：
 * 1. 已是 `content://`（MediaStore / SAF）→ 直接使用；
 * 2. 绝对文件路径 → 优先查 MediaStore 拿 `content://media/external/audio/media/<id>`；
 * 3. 应用私有下载目录等未入库文件 → 经 `FileProvider` 授权读写。
 */
private fun resolveWritableAudioUri(ctx: Context, pathOrUri: String): Uri? {
    if (pathOrUri.startsWith("content://")) {
        return runCatching { Uri.parse(pathOrUri) }.getOrNull()
    }
    val file = File(pathOrUri)
    if (!file.exists()) return null

    val mediaStoreUri = queryMediaStoreAudioUri(ctx, file.absolutePath)
    if (mediaStoreUri != null) return mediaStoreUri

    return runCatching {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
    }.getOrNull()
}

private fun queryMediaStoreAudioUri(ctx: Context, path: String): Uri? = runCatching {
    ctx.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.MediaColumns._ID),
        "${MediaStore.MediaColumns.DATA}=?",
        arrayOf(path),
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val id = cursor.getLong(0)
            if (id > 0L) {
                return@use ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
            }
        }
        null
    }
}.getOrNull()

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
