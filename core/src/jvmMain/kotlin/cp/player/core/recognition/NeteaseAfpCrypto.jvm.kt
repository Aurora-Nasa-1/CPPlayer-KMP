package cp.player.core.recognition

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * JVM / Android 共享实现：使用标准库 `java.util.zip.Deflater(6)` 与 `AES/ECB/PKCS5Padding`。
 * 在 JDK 与 Android API 1+ 上均内置可用，零第三方加密依赖。
 */
actual fun encryptAfpPlaintext(plain: ByteArray): ByteArray {
    val deflater = Deflater(6)
    val compressed = try {
        deflater.setInput(plain)
        deflater.finish()
        val out = ByteArrayOutputStream(plain.size)
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            if (count > 0) out.write(buf, 0, count)
        }
        out.toByteArray()
    } finally {
        deflater.end()
    }

    val keySpec = SecretKeySpec(NeteaseAfpCore.AES_KEY_ASCII.toByteArray(Charsets.US_ASCII), "AES")
    val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, keySpec)
    return cipher.doFinal(compressed)
}
