package cp.player.core.util

import android.os.Build
import android.os.Environment
import java.io.File

actual object PlatformInfo {
    actual val isAndroid: Boolean = true
    actual val supportedAbis: List<String> = run {
        val all = Build.SUPPORTED_ABIS.toList()
        val compatible = if (android.os.Process.is64Bit()) {
            Build.SUPPORTED_64_BIT_ABIS.toSet()
        } else {
            Build.SUPPORTED_32_BIT_ABIS.toSet()
        }
        all.filter { it in compatible }.ifEmpty { all }
    }

    actual fun modulesDirectory(context: PlatformContext): String {
        val ctx = context.androidContext() ?: error("PlatformContext needs Android Context")
        return File(ctx.filesDir, "modules").apply { if (!exists()) mkdirs() }.absolutePath
    }

    actual fun downloadsDirectory(context: PlatformContext): String {
        val ctx = context.androidContext() ?: error("PlatformContext needs Android Context")
        val base = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(ctx.filesDir, "downloads")
        return File(base, "CPPlayer").apply { if (!exists()) mkdirs() }.absolutePath
    }

    actual fun dataDirectory(context: PlatformContext): String {
        val ctx = context.androidContext() ?: error("PlatformContext needs Android Context")
        return ctx.filesDir.absolutePath
    }
}