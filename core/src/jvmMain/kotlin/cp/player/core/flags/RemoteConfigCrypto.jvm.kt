package cp.player.core.flags

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import kotlin.io.encoding.Base64

internal actual fun verifyRsaSha256Signature(
    payloadBytes: ByteArray,
    signatureBase64: String,
    publicKeyBase64: String,
): Boolean {
    if (signatureBase64.isBlank() || publicKeyBase64.isBlank()) return false
    return runCatching {
        val keyBytes = Base64.Default.decode(publicKeyBase64.trim())
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val sigBytes = Base64.Default.decode(signatureBase64.trim())
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(key)
        verifier.update(payloadBytes)
        verifier.verify(sigBytes)
    }.getOrDefault(false)
}
