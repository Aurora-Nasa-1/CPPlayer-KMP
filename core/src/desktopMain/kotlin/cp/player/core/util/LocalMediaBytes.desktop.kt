package cp.player.core.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI

actual fun readLocalMediaBytes(
    context: PlatformContext,
    pathOrUri: String,
    maxBytes: Int,
): ByteArray? {
    if (pathOrUri.isBlank() || maxBytes <= 0) return null
    return runCatching {
        val file = if (pathOrUri.startsWith("file://", ignoreCase = true)) {
            File(URI(pathOrUri))
        } else {
            File(pathOrUri)
        }
        if (!file.isFile) return null
        val len = file.length()
        if (len <= 0L || len > maxBytes.toLong()) return null
        file.inputStream().use { input ->
            val out = ByteArrayOutputStream(len.toInt().coerceAtLeast(1024))
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()
}
