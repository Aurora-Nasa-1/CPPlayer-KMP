package cp.player.core.util

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Desktop 密钥文件 + AES-256-GCM 实现。
 *
 * 随机主密钥存放在数据目录下的 `.secret.key`（仅当前用户可读）。
 * 防护范围：设置文件被拷贝、备份、云同步、截图或误分享时不会泄露明文 Key；
 * 不防御以同一用户身份运行的恶意程序（那需要系统凭据库）。
 */
internal class FileKeySecretCipher(private val keyFile: () -> File) : SecretCipher {
    private val random = SecureRandom()
    private val key: SecretKeySpec by lazy { SecretKeySpec(loadOrCreateKey(), "AES") }

    override fun encrypt(plain: String): String? = runCatching {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        Base64.getEncoder().encodeToString(iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }.getOrNull()

    override fun decrypt(token: String): String? = runCatching {
        val raw = Base64.getDecoder().decode(token)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, raw.copyOfRange(0, IV_BYTES)))
        String(cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES), Charsets.UTF_8)
    }.getOrNull()

    @Synchronized
    private fun loadOrCreateKey(): ByteArray {
        val file = keyFile()
        if (file.isFile && file.length() == KEY_BYTES.toLong()) return file.readBytes()
        val bytes = ByteArray(KEY_BYTES).also(random::nextBytes)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        restrictToOwner(file)
        return bytes
    }

    private fun restrictToOwner(file: File) {
        runCatching {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
        }.onFailure {
            // Windows 等非 POSIX 文件系统：退而求其次，去掉其他人的读写位
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
    }

    private companion object {
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val KEY_BYTES = 32
    }
}

actual fun defaultSecretCipher(): SecretCipher =
    FileKeySecretCipher { DesktopDataDir.file(".secret.key") }
