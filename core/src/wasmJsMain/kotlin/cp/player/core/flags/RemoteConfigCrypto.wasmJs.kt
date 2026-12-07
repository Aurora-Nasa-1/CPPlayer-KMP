package cp.player.core.flags

internal actual fun verifyRsaSha256Signature(
    payloadBytes: ByteArray,
    signatureBase64: String,
    publicKeyBase64: String,
): Boolean = false
