package cp.player.core.util

/**
 * 敏感字符串（API Key 等）的落盘加密接口。
 *
 * 密文统一带 [PREFIX] 前缀，便于与历史明文值区分并做一次性迁移。
 * 实现必须是线程安全的；加解密失败返回 null（调用方决定降级策略）。
 */
interface SecretCipher {
    fun encrypt(plain: String): String?
    fun decrypt(token: String): String?

    companion object {
        const val PREFIX = "enc:v1:"
    }
}

/** 平台默认实现：Android Keystore / Desktop 本地密钥文件 / Web 直通。 */
expect fun defaultSecretCipher(): SecretCipher

/** 不加密的直通实现（测试与不支持的平台使用）。 */
object NoopSecretCipher : SecretCipher {
    override fun encrypt(plain: String): String? = null
    override fun decrypt(token: String): String? = null
}

/** 读取可能被加密的值：密文解密，明文（历史数据）原样返回。 */
fun SecretCipher.readSecret(stored: String?): String {
    if (stored.isNullOrEmpty()) return ""
    if (!stored.startsWith(SecretCipher.PREFIX)) return stored
    return decrypt(stored.removePrefix(SecretCipher.PREFIX)).orEmpty()
}

/** 写入敏感值：空串不加密；加密失败时降级为明文（宁可可用，也不丢用户的 Key）。 */
fun SecretCipher.sealSecret(plain: String): String {
    if (plain.isEmpty()) return plain
    val sealed = runCatching { encrypt(plain) }.getOrNull() ?: return plain
    return SecretCipher.PREFIX + sealed
}
