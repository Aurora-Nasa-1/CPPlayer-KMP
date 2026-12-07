package cp.player.core.flags

/**
 * 校验基于 RSA-SHA256 的远端配置签名。
 *
 * - `jvmMain`（Android API 24+ / Desktop JDK 21+）使用 `SHA256withRSA`。
 * - `wasmJsMain` 若注入了公钥则返回 `false`（强制走可信同源/不接收未验签覆写）。
 */
internal expect fun verifyRsaSha256Signature(
    payloadBytes: ByteArray,
    signatureBase64: String,
    publicKeyBase64: String,
): Boolean

/**
 * 云控分桶、隐私哈希与跨平台 UTC 时间解析工具（零 `java.time` / `kotlinx-datetime` 依赖）。
 */
internal object RemoteConfigCrypto {

    const val BUCKET_SPACE = 10_000

    private val k = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
        0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc,
        0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
        0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
        0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
        0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(),
        0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )

    private val initH = intArrayOf(
        0x6a09e667, 0xbb67ae85.toInt(), 0x3c6ef372, 0xa54ff53a.toInt(),
        0x510e527f, 0x9b05688c.toInt(), 0x1f83d9ab, 0x5be0cd19,
    )

    /** 计算标准 SHA-256 摘要（32 字节）。 */
    fun sha256(input: ByteArray): ByteArray {
        val bitLen = input.size.toLong() * 8L
        val padLen = ((56 - (input.size + 1) % 64) + 64) % 64
        val padded = ByteArray(input.size + 1 + padLen + 8)
        input.copyInto(padded)
        padded[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[padded.size - 8 + i] = ((bitLen ushr (56 - 8 * i)) and 0xFFL).toByte()
        }

        val h = initH.copyOf()
        val w = IntArray(64)
        for (offset in padded.indices step 64) {
            for (i in 0 until 16) {
                val j = offset + i * 4
                w[i] = ((padded[j].toInt() and 0xFF) shl 24) or
                    ((padded[j + 1].toInt() and 0xFF) shl 16) or
                    ((padded[j + 2].toInt() and 0xFF) shl 8) or
                    (padded[j + 3].toInt() and 0xFF)
            }
            for (i in 16 until 64) {
                val s0 = ror(w[i - 15], 7) xor ror(w[i - 15], 18) xor (w[i - 15] ushr 3)
                val s1 = ror(w[i - 2], 17) xor ror(w[i - 2], 19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }

            var a = h[0]
            var b = h[1]
            var c = h[2]
            var d = h[3]
            var e = h[4]
            var f = h[5]
            var g = h[6]
            var hh = h[7]

            for (i in 0 until 64) {
                val s1 = ror(e, 6) xor ror(e, 11) xor ror(e, 25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = hh + s1 + ch + k[i] + w[i]
                val s0 = ror(a, 2) xor ror(a, 13) xor ror(a, 22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj

                hh = g
                g = f
                f = e
                e = d + temp1
                d = c
                c = b
                b = a
                a = temp1 + temp2
            }

            h[0] += a
            h[1] += b
            h[2] += c
            h[3] += d
            h[4] += e
            h[5] += f
            h[6] += g
            h[7] += hh
        }

        val out = ByteArray(32)
        for (i in 0 until 8) {
            val v = h[i]
            out[i * 4] = ((v ushr 24) and 0xFF).toByte()
            out[i * 4 + 1] = ((v ushr 16) and 0xFF).toByte()
            out[i * 4 + 2] = ((v ushr 8) and 0xFF).toByte()
            out[i * 4 + 3] = (v and 0xFF).toByte()
        }
        return out
    }

    private fun ror(value: Int, bits: Int): Int =
        (value ushr bits) or (value shl (32 - bits))

    fun sha256Hex(text: String): String {
        val digest = sha256(text.encodeToByteArray())
        return buildString(64) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
    }

    /**
     * 计算确定性万分位分桶（`0 until 10_000`）。
     *
     * 取 `SHA-256("$identity:$salt")` 前 8 字节无符号大端长整型对 10,000 取模，
     * 保证各实验间因 `salt` 不同而正交打散，且同一实验扩量时已命中桶号单调保持。
     */
    fun bucketOf(identity: String, salt: String): Int {
        val digest = sha256("$identity:$salt".encodeToByteArray())
        var acc = 0UL
        for (i in 0 until 8) {
            acc = (acc shl 8) or (digest[i].toInt() and 0xFF).toULong()
        }
        return (acc % BUCKET_SPACE.toULong()).toInt()
    }

    private val isoUtcRegex = Regex(
        "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?Z$",
    )
    private val rfc1123Regex = Regex(
        "^[A-Za-z]{3},\\s+(\\d{1,2})\\s+([A-Za-z]{3})\\s+(\\d{4})\\s+(\\d{2}):(\\d{2}):(\\d{2})\\s+GMT$",
    )
    private val months = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4,
        "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8,
        "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    /** 解析 ISO-8601 UTC 时间字符串（如 `2026-12-08T00:00:00Z`）为 epoch 毫秒。 */
    fun parseIsoUtcMillis(raw: String): Long? {
        val m = isoUtcRegex.matchEntire(raw.trim()) ?: return null
        val year = m.groupValues[1].toIntOrNull() ?: return null
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val day = m.groupValues[3].toIntOrNull() ?: return null
        val hour = m.groupValues[4].toIntOrNull() ?: return null
        val minute = m.groupValues[5].toIntOrNull() ?: return null
        val second = m.groupValues[6].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        return utcDateTimeToMillis(year, month, day, hour, minute, second)
    }

    /** 解析 HTTP `Date` 响应头（RFC 1123 GMT 格式）用于端上时钟偏差校准。 */
    fun parseHttpDateMillis(raw: String): Long? {
        val m = rfc1123Regex.matchEntire(raw.trim()) ?: return null
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = months[m.groupValues[2].lowercase()] ?: return null
        val year = m.groupValues[3].toIntOrNull() ?: return null
        val hour = m.groupValues[4].toIntOrNull() ?: return null
        val minute = m.groupValues[5].toIntOrNull() ?: return null
        val second = m.groupValues[6].toIntOrNull() ?: return null
        return utcDateTimeToMillis(year, month, day, hour, minute, second)
    }

    private fun utcDateTimeToMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int,
    ): Long? {
        if (month !in 1..12 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        val maxDay = daysInMonth(year, month)
        if (day !in 1..maxDay) return null
        val days = daysSinceEpoch(year, month, day)
        return ((days * 86_400L) + hour * 3_600L + minute * 60L + second) * 1_000L
    }

    private fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 0
    }

    /** Howard Hinnant `days_from_civil` 算法：将公历 UTC 日期转为距 1970-01-01 天数。 */
    private fun daysSinceEpoch(year: Int, month: Int, day: Int): Long {
        val y = year.toLong() - if (month <= 2) 1L else 0L
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val m = month.toLong()
        val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146_097L + doe - 719_468L
    }
}
