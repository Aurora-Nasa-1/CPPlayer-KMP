package cp.player.core.recognition

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NeteaseAfpCoreTest {

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun decryptAfpCiphertext(ct: ByteArray): ByteArray {
        val keySpec = SecretKeySpec(NeteaseAfpCore.AES_KEY_ASCII.toByteArray(Charsets.US_ASCII), "AES")
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, keySpec)
        val compressed = cipher.doFinal(ct)

        val inflater = Inflater()
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(compressed.size * 4)
            val buf = ByteArray(1024)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count > 0) out.write(buf, 0, count) else if (inflater.needsInput()) break
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private fun lcgPcm(n: Int): FloatArray {
        val pcm = FloatArray(n)
        var x = 0x9e3779b9.toInt()
        for (i in pcm.indices) {
            x = x * 1664525 + 1013904223
            pcm[i] = (x.toFloat() / 2147483648.0f) * 0.75f
        }
        return pcm
    }

    private fun deterministicPcm44100(n: Int): FloatArray {
        val pcm = FloatArray(n)
        var x = 0x12345678
        for (i in pcm.indices) {
            x = x * 1664525 + 1013904223
            pcm[i] = (x.toFloat() / 2147483648.0f) * 0.5f
        }
        return pcm
    }

    private fun squarePcm(n: Int, period: Int): FloatArray {
        return FloatArray(n) { i ->
            if ((i / period) % 2 == 0) 0.5f else -0.5f
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun `matches original afp wasm golden plaintext hashes`() {
        val extractor = NeteaseShazamV2Extractor()

        val cases = listOf(
            Triple("8k-lcg", lcgPcm(8000 * 6), 8000 to 0.0) to
                "9180ade8ae74717e0c20a36af76112eb210478cca0dcc3eceb48ac2b6b1f1984",
            Triple("8k-square", squarePcm(8000 * 6, 40), 8000 to 0.0) to
                "9d326e315f6a88c62fcbf332138a2ca5f9459a64379ec83ed366a918eb8f16f0",
            Triple("48k-lcg", lcgPcm(48000 * 8), 48000 to 1.0) to
                "78ce87c23e2b0471ac8ec44152283692406d3c873726e65c630e572170f2ffa0",
        )

        for ((input, expectedHash) in cases) {
            val (name, pcm, rateAndOffset) = input
            val (rate, offset) = rateAndOffset
            val window = NeteaseAfpCore.resampleTo8k(pcm, rate, offset, 8000 * 6)
            val plain = assertNotNull(NeteaseAfpCore.buildPlaintextFromPcm(window), "$name plaintext null")
            assertEquals(expectedHash, sha256Hex(plain), "$name plaintext sha256 mismatch")

            // 同时验证 encryptAfpPlaintext 加密后可无损解密还原明文
            val res = assertNotNull(extractor.extractAdaptive(pcm.copyOfRange(0, pcm.size), rate, offset))
            if (name != "48k-lcg") {
                val decoded = decryptAfpCiphertext(Base64.decode(res.audioFp))
                assertContentEquals(plain, decoded, "$name round-trip mismatch")
            }
        }
    }

    @Test
    fun `matches 44100 resampled golden plaintext hash`() {
        val pcm = deterministicPcm44100(44100 * 8)
        val resampled = NeteaseAfpCore.resampleTo8k(pcm, 44100, 0.5, 8000 * 6)
        val plain = assertNotNull(NeteaseAfpCore.buildPlaintextFromPcm(resampled))
        assertEquals(
            "67cc732d4d152e7e13d8f7673a126f582f517a589b40fcb307b503307b1a904c",
            sha256Hex(plain),
        )
    }

    @Test
    fun `adaptive duration plan follows server buckets`() {
        assertNull(NeteaseAfpCore.chooseAdaptivePlan(0.5))
        assertNull(NeteaseAfpCore.chooseAdaptivePlan(Double.NaN))

        val keep6 = assertNotNull(NeteaseAfpCore.chooseAdaptivePlan(6.0))
        assertEquals(6, keep6.formDuration)
        assertEquals("keep", keep6.action)

        val pad75 = assertNotNull(NeteaseAfpCore.chooseAdaptivePlan(7.5))
        assertEquals(9, pad75.formDuration)
        assertEquals(8.0, pad75.usedSeconds)
        assertEquals("pad", pad75.action)

        val trunc18 = assertNotNull(NeteaseAfpCore.chooseAdaptivePlan(18.0))
        assertEquals(15, trunc18.formDuration)
        assertEquals(16.0, trunc18.usedSeconds)
        assertEquals("truncate", trunc18.action)

        assertTrue(NeteaseShazamV2Extractor().isAvailable)
    }
}
