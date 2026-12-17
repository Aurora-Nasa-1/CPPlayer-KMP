package cp.player.core.util

/** Web 端没有可信的本地密钥保管能力，保持直通（调用方会降级为明文存储）。 */
actual fun defaultSecretCipher(): SecretCipher = NoopSecretCipher
