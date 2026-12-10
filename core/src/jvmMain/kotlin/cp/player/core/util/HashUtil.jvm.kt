package cp.player.core.util

import java.security.MessageDigest

actual fun md5Hex(text: String): String =
    runCatching {
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

/** SHA-256 十六进制摘要（小写）。桌面端缓存键 / 文件名统一走这里。 */
fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
