package cp.player.app.integrity

import cp.player.app.platform.ctxOrNull
import java.io.File
import java.security.MessageDigest

/**
 * Android 端本地客户端指纹：直接对当前已安装 APK 文件做 SHA-256。
 *
 * Release 资产 `app-integrity.json`（或 APK 资产原生 digest / `.sha256` sidecar）中
 * Android 条目的值即发布 APK 的 SHA-256，因此被二次打包、替换 dex/资源或下载截断都会导致哈希不一致。
 */
actual fun computeLocalClientSha256(): String? = runCatching {
    val apkPath = ctxOrNull?.applicationInfo?.sourceDir?.takeIf { it.isNotBlank() } ?: return@runCatching null
    val apk = File(apkPath)
    if (!apk.isFile || apk.length() <= 0L) return@runCatching null
    val digest = MessageDigest.getInstance("SHA-256")
    apk.inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    digest.digest().toHexLower()
}.getOrNull()

private fun ByteArray.toHexLower(): String {
    val chars = CharArray(size * 2)
    val digits = "0123456789abcdef"
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        chars[i * 2] = digits[v ushr 4]
        chars[i * 2 + 1] = digits[v and 0x0F]
    }
    return chars.concatToString()
}
