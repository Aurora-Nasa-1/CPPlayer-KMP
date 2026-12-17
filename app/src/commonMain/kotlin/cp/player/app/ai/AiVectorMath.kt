package cp.player.app.ai

import kotlin.math.sqrt

/**
 * 向量数学与二进制持久化工具：
 * - 入库与查询端统一做 L2 归一化，用无装箱 `FloatArray` 点积替代每次重算范数的余弦相似度；
 * - 紧凑小端二进制编码（`CPVX` v2），替代体积膨胀且读写缓慢的 `List<Float>` JSON。
 */
internal object AiVectorMath {

    /** 返回 L2 归一化后的新 [FloatArray]；零向量或非有限值输入返回全零数组。 */
    fun normalizeL2(values: List<Float>): FloatArray {
        val arr = FloatArray(values.size)
        for (i in values.indices) {
            val v = values[i]
            arr[i] = if (v.isFinite()) v else 0f
        }
        return normalizeL2InPlace(arr)
    }

    /** 返回 L2 归一化后的新 [FloatArray]。 */
    fun normalizeL2(values: FloatArray): FloatArray = normalizeL2InPlace(values.copyOf())

    /** 原地 L2 归一化；零向量原样保留。 */
    fun normalizeL2InPlace(arr: FloatArray): FloatArray {
        var normSq = 0.0
        for (i in arr.indices) {
            val v = arr[i]
            if (v.isFinite()) {
                val d = v.toDouble()
                normSq += d * d
            } else {
                arr[i] = 0f
            }
        }
        if (normSq <= 0.0) return arr
        val invNorm = (1.0 / sqrt(normSq)).toFloat()
        for (i in arr.indices) {
            arr[i] *= invNorm
        }
        return arr
    }

    /**
     * 两个已 L2 归一化向量的点积（等价于余弦相似度）。
     * 全程使用无装箱 [FloatArray] 原始浮点运算，零对象分配。
     */
    fun dotProduct(a: FloatArray, b: FloatArray): Double {
        val size = minOf(a.size, b.size)
        if (size == 0) return 0.0
        var dot = 0f
        for (i in 0 until size) {
            dot += a[i] * b[i]
        }
        val result = dot.toDouble()
        return if (result.isFinite()) result.coerceIn(-1.0, 1.0) else 0.0
    }
}

/**
 * 全局向量索引的二进制编解码器（KMP `commonMain` 纯字节实现，小端序）。
 *
 * 格式（v2）：
 * - Magic: `"CPVX"` (4 bytes)
 * - Version: `2` (Int32 LE)
 * - EntryCount: `N` (Int32 LE)
 * - Entries: 依次写入字段与 `dim * 4` 字节的 IEEE-754 float32 原始向量。
 */
internal object LibraryVectorBinaryCodec {

    private const val MAGIC_0 = 'C'.code.toByte()
    private const val MAGIC_1 = 'P'.code.toByte()
    private const val MAGIC_2 = 'V'.code.toByte()
    private const val MAGIC_3 = 'X'.code.toByte()
    const val FORMAT_VERSION = 2

    private const val MAX_ENTRIES = 500_000
    private const val MAX_STRING_BYTES = 256 * 1024
    private const val MAX_LIST_SIZE = 4_096
    private const val MAX_DIM = 16_384

    fun encode(entries: List<LibraryVectorIndex.Entry>): ByteArray {
        val firstDim = entries.firstOrNull { it.vector.isNotEmpty() }?.vector?.size ?: 0
        val estimatedPerEntry = 256 + firstDim * 4
        val out = ByteWriter(12 + entries.size * estimatedPerEntry)
        out.writeByte(MAGIC_0)
        out.writeByte(MAGIC_1)
        out.writeByte(MAGIC_2)
        out.writeByte(MAGIC_3)
        out.writeInt(FORMAT_VERSION)
        out.writeInt(entries.size)
        for (entry in entries) {
            out.writeString(entry.key)
            out.writeString(entry.trackId)
            out.writeString(entry.name)
            out.writeString(entry.artist)
            out.writeNullableString(entry.album)
            out.writeNullableString(entry.coverUrl)
            out.writeLong(entry.durationMs)
            out.writeNullableString(entry.originalMediaId)
            out.writeString(entry.source)
            out.writeNullableString(entry.detail)
            out.writeStringList(entry.tags)
            out.writeInt(entry.year ?: -1)
            out.writeNullableString(entry.language)
            out.writeNullableString(entry.era)
            out.writeStringList(entry.profileStyles)
            out.writeStringList(entry.profileMoods)
            out.writeStringList(entry.profileScenes)
            out.writeNullableString(entry.lyricsSnippet)
            out.writeString(entry.textHash)
            out.writeString(entry.model)
            out.writeString(entry.endpointNs)
            out.writeLong(entry.updatedAtMs)
            out.writeInt(entry.vector.size)
            for (v in entry.vector) {
                out.writeFloat(v)
            }
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): List<LibraryVectorIndex.Entry>? {
        if (bytes.size < 12) return null
        if (bytes[0] != MAGIC_0 || bytes[1] != MAGIC_1 || bytes[2] != MAGIC_2 || bytes[3] != MAGIC_3) {
            return null
        }
        val reader = ByteReader(bytes, offset = 4)
        val version = reader.readIntOrNull() ?: return null
        if (version != FORMAT_VERSION) return null
        val count = reader.readIntOrNull() ?: return null
        if (count < 0 || count > MAX_ENTRIES) return null

        val result = ArrayList<LibraryVectorIndex.Entry>(count.coerceAtMost(8192))
        for (i in 0 until count) {
            val key = reader.readString()
            val trackId = reader.readString()
            val name = reader.readString()
            val artist = reader.readString()
            val album = reader.readNullableString()
            val coverUrl = reader.readNullableString()
            val durationMs = reader.readLong()
            val originalMediaId = reader.readNullableString()
            val source = reader.readString()
            val detail = reader.readNullableString()
            val tags = reader.readStringList()
            val rawYear = reader.readInt()
            val year = if (rawYear > 0) rawYear else null
            val language = reader.readNullableString()
            val era = reader.readNullableString()
            val profileStyles = reader.readStringList()
            val profileMoods = reader.readStringList()
            val profileScenes = reader.readStringList()
            val lyricsSnippet = reader.readNullableString()
            val textHash = reader.readString()
            val model = reader.readString()
            val endpointNs = reader.readString()
            val updatedAtMs = reader.readLong()
            val dim = reader.readInt()
            if (reader.failed || dim < 0 || dim > MAX_DIM || !reader.hasRemaining(dim * 4)) return null
            val vector = FloatArray(dim)
            for (d in 0 until dim) {
                vector[d] = reader.readFloatUnsafe()
            }
            result += LibraryVectorIndex.Entry(
                key = key,
                trackId = trackId,
                name = name,
                artist = artist,
                album = album,
                coverUrl = coverUrl,
                durationMs = durationMs,
                originalMediaId = originalMediaId,
                source = source,
                detail = detail,
                tags = tags,
                year = year,
                language = language,
                era = era,
                profileStyles = profileStyles,
                profileMoods = profileMoods,
                profileScenes = profileScenes,
                lyricsSnippet = lyricsSnippet,
                textHash = textHash,
                model = model,
                endpointNs = endpointNs,
                dim = dim,
                vector = vector,
                updatedAtMs = updatedAtMs,
            )
        }
        return result
    }

    private class ByteWriter(initialCapacity: Int) {
        private var buf = ByteArray(initialCapacity.coerceAtLeast(64))
        private var pos = 0

        private fun ensure(needed: Int) {
            if (pos + needed <= buf.size) return
            var nextSize = buf.size * 2
            while (nextSize < pos + needed) nextSize *= 2
            buf = buf.copyOf(nextSize)
        }

        fun writeByte(b: Byte) {
            ensure(1)
            buf[pos++] = b
        }

        fun writeInt(v: Int) {
            ensure(4)
            buf[pos++] = (v and 0xFF).toByte()
            buf[pos++] = ((v ushr 8) and 0xFF).toByte()
            buf[pos++] = ((v ushr 16) and 0xFF).toByte()
            buf[pos++] = ((v ushr 24) and 0xFF).toByte()
        }

        fun writeLong(v: Long) {
            ensure(8)
            for (shift in 0..56 step 8) {
                buf[pos++] = ((v ushr shift) and 0xFFL).toByte()
            }
        }

        fun writeFloat(v: Float) {
            writeInt(v.toRawBits())
        }

        fun writeString(s: String) {
            val encoded = s.encodeToByteArray()
            writeInt(encoded.size)
            ensure(encoded.size)
            encoded.copyInto(buf, destinationOffset = pos)
            pos += encoded.size
        }

        fun writeNullableString(s: String?) {
            if (s == null) {
                writeInt(-1)
            } else {
                writeString(s)
            }
        }

        fun writeStringList(list: List<String>) {
            writeInt(list.size)
            for (item in list) {
                writeString(item)
            }
        }

        fun toByteArray(): ByteArray = buf.copyOf(pos)
    }

    private class ByteReader(
        private val buf: ByteArray,
        private var offset: Int = 0,
    ) {
        var failed: Boolean = false
            private set

        fun hasRemaining(n: Int): Boolean = !failed && n >= 0 && offset <= buf.size - n

        fun readIntOrNull(): Int? {
            if (!hasRemaining(4)) {
                failed = true
                return null
            }
            val b0 = buf[offset++].toInt() and 0xFF
            val b1 = buf[offset++].toInt() and 0xFF
            val b2 = buf[offset++].toInt() and 0xFF
            val b3 = buf[offset++].toInt() and 0xFF
            return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }

        fun readInt(): Int = readIntOrNull() ?: 0

        fun readLong(): Long {
            if (!hasRemaining(8)) {
                failed = true
                return 0L
            }
            var result = 0L
            for (shift in 0..56 step 8) {
                result = result or ((buf[offset++].toLong() and 0xFFL) shl shift)
            }
            return result
        }

        fun readFloatUnsafe(): Float {
            val b0 = buf[offset++].toInt() and 0xFF
            val b1 = buf[offset++].toInt() and 0xFF
            val b2 = buf[offset++].toInt() and 0xFF
            val b3 = buf[offset++].toInt() and 0xFF
            return Float.fromBits(b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24))
        }

        fun readString(): String {
            val len = readInt()
            if (failed || len < 0 || len > MAX_STRING_BYTES || !hasRemaining(len)) {
                failed = true
                return ""
            }
            val s = buf.decodeToString(startIndex = offset, endIndex = offset + len)
            offset += len
            return s
        }

        fun readNullableString(): String? {
            val len = readInt()
            if (failed) return null
            if (len == -1) return null
            if (len < -1 || len > MAX_STRING_BYTES || !hasRemaining(len)) {
                failed = true
                return null
            }
            val s = buf.decodeToString(startIndex = offset, endIndex = offset + len)
            offset += len
            return s
        }

        fun readStringList(): List<String> {
            val size = readInt()
            if (failed || size < 0 || size > MAX_LIST_SIZE) {
                failed = true
                return emptyList()
            }
            val list = ArrayList<String>(size.coerceAtMost(64))
            for (i in 0 until size) {
                val item = readString()
                if (failed) return emptyList()
                list += item
            }
            return list
        }
    }
}
