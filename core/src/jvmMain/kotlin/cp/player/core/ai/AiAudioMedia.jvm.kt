package cp.player.core.ai

import io.ktor.http.ContentType
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.URI
import kotlin.io.encoding.Base64
import kotlin.math.min

private const val STREAM_BASE64_RAW_CHUNK = 48 * 1024 // 49,152 bytes = 3 * 16,384 (无中间 '=' 填充)
private const val TARGET_WAV_SAMPLE_RATE = 16_000

internal actual fun createStreamingJsonAudioContent(
    prefixBytes: ByteArray,
    suffixBytes: ByteArray,
    audioBytes: ByteArray?,
    audioFilePath: String?,
    audioByteCount: Long,
): OutgoingContent = object : OutgoingContent.WriteChannelContent() {
    override val contentType: ContentType = ContentType.Application.Json
    override val contentLength: Long =
        prefixBytes.size.toLong() + encodedBase64Length(audioByteCount) + suffixBytes.size.toLong()

    override suspend fun writeTo(channel: ByteWriteChannel) {
        channel.writeFully(prefixBytes)
        if (audioBytes != null) {
            var offset = 0
            while (offset < audioBytes.size) {
                val end = min(offset + STREAM_BASE64_RAW_CHUNK, audioBytes.size)
                val encoded = Base64.Default.encodeToByteArray(audioBytes, offset, end)
                channel.writeFully(encoded)
                offset = end
            }
        } else if (!audioFilePath.isNullOrBlank()) {
            val file = resolveJvmLocalFile(audioFilePath)
                ?: throw IllegalStateException("音频临时文件不存在: $audioFilePath")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(STREAM_BASE64_RAW_CHUNK)
                while (true) {
                    var filled = 0
                    while (filled < buffer.size) {
                        val n = input.read(buffer, filled, buffer.size - filled)
                        if (n <= 0) break
                        filled += n
                    }
                    if (filled <= 0) break
                    val encoded = Base64.Default.encodeToByteArray(buffer, 0, filled)
                    channel.writeFully(encoded)
                }
            }
        }
        channel.writeFully(suffixBytes)
        channel.flush()
    }
}

internal actual suspend fun streamChannelToTempFile(
    channel: ByteReadChannel,
    destFilePath: String,
    maxBytes: Long,
): Long? = runCatching {
    val dest = File(destFilePath)
    dest.parentFile?.mkdirs()
    var total = 0L
    val buf = ByteArray(32 * 1024)
    FileOutputStream(dest).use { out ->
        while (!channel.isClosedForRead) {
            val n = channel.readAvailable(buf, 0, buf.size)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                out.close()
                dest.delete()
                return@runCatching null
            }
            out.write(buf, 0, n)
        }
    }
    if (total <= 0L) {
        dest.delete()
        null
    } else {
        total
    }
}.onFailure {
    runCatching { File(destFilePath).delete() }
}.getOrNull()

internal actual fun deleteTempAudioFile(path: String) {
    if (path.isBlank()) return
    runCatching { File(path).delete() }
}

internal actual fun detectAudioFormatFromFileHeader(path: String): String? = runCatching {
    val file = resolveJvmLocalFile(path) ?: return@runCatching null
    if (!file.isFile || file.length() < 12L) return@runCatching null
    val header = ByteArray(12)
    FileInputStream(file).use { input ->
        var filled = 0
        while (filled < header.size) {
            val n = input.read(header, filled, header.size - filled)
            if (n <= 0) break
            filled += n
        }
        if (filled < 12) return@runCatching null
    }
    detectAudioFormatFromBytes(header)
}.getOrNull()

internal fun resolveJvmLocalFile(pathOrUri: String): File? {
    if (pathOrUri.isBlank()) return null
    return runCatching {
        val file = if (pathOrUri.startsWith("file://", ignoreCase = true)) {
            File(URI(pathOrUri))
        } else {
            File(pathOrUri)
        }
        file.takeIf { it.isFile }
    }.getOrNull()
}

internal fun detectExtensionFormat(hint: String): String {
    val clean = hint.substringBefore('?').substringAfterLast('.', "").trim().lowercase()
    return when (clean) {
        "mpeg", "mp3" -> "mp3"
        "wave", "wav" -> "wav"
        "flac" -> "flac"
        "ogg", "opus" -> "ogg"
        "aac", "adts" -> "aac"
        "m4a", "mp4" -> "m4a"
        "alac" -> "alac"
        "ape" -> "ape"
        "wv" -> "wv"
        "aiff", "aif" -> "aiff"
        else -> "mp3"
    }
}

/**
 * 纯 Kotlin 流式 PCM WAV 降采样压缩器（无需外部 ffmpeg）。
 * 将高位深/高采样率多声道 PCM WAV 压缩为 16 kHz 单声道 16-bit PCM WAV。
 */
internal fun downsamplePcmWavToMono16k(srcFile: File, destFile: File): Boolean = runCatching {
    BufferedInputStream(FileInputStream(srcFile), 64 * 1024).use { input ->
        val riff = ByteArray(12)
        if (!readExact(input, riff)) return@runCatching false
        if (riff.copyOfRange(0, 4).decodeToString() != "RIFF" ||
            riff.copyOfRange(8, 12).decodeToString() != "WAVE"
        ) {
            return@runCatching false
        }

        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataSize = -1L

        val chunkHeader = ByteArray(8)
        while (readExact(input, chunkHeader)) {
            val chunkId = chunkHeader.copyOfRange(0, 4).decodeToString()
            val chunkSize = leUInt32(chunkHeader, 0 + 4)
            if (chunkId == "fmt ") {
                if (chunkSize < 16L || chunkSize > 1024L) return@runCatching false
                val fmt = ByteArray(chunkSize.toInt())
                if (!readExact(input, fmt)) return@runCatching false
                audioFormat = leUShort(fmt, 0)
                channels = leUShort(fmt, 2)
                sampleRate = leUInt32(fmt, 4).toInt()
                bitsPerSample = leUShort(fmt, 14)
                if (chunkSize % 2L == 1L) skipExact(input, 1L)
            } else if (chunkId == "data") {
                dataSize = chunkSize
                break
            } else {
                val skipBytes = chunkSize + (chunkSize % 2L)
                if (!skipExact(input, skipBytes)) return@runCatching false
            }
        }

        if (audioFormat != 1 || channels !in 1..8 || sampleRate < TARGET_WAV_SAMPLE_RATE || dataSize <= 0L) {
            return@runCatching false
        }
        val bytesPerSample = when (bitsPerSample) {
            8, 16, 24, 32 -> bitsPerSample / 8
            else -> return@runCatching false
        }
        val frameSize = channels * bytesPerSample
        val totalFrames = dataSize / frameSize
        if (totalFrames <= 0L) return@runCatching false

        destFile.parentFile?.mkdirs()
        var writtenBytes = 0L
        BufferedOutputStream(FileOutputStream(destFile), 64 * 1024).use { out ->
            out.write(ByteArray(44)) // 预留 WAV 头，写完后回填长度

            val framesPerChunk = 4096
            val inBuf = ByteArray(framesPerChunk * frameSize)
            val step = sampleRate.toDouble() / TARGET_WAV_SAMPLE_RATE.toDouble()
            var nextOutFramePos = 0.0
            var inputFrameIndex = 0L
            var remaining = dataSize

            while (remaining > 0L) {
                val toRead = min(inBuf.size.toLong(), remaining).toInt()
                val alignedToRead = (toRead / frameSize) * frameSize
                if (alignedToRead <= 0) break
                if (!readExact(input, inBuf, alignedToRead)) break
                remaining -= alignedToRead

                val framesRead = alignedToRead / frameSize
                val chunkEndIndex = inputFrameIndex + framesRead
                while (nextOutFramePos < chunkEndIndex) {
                    val localIdx = (nextOutFramePos - inputFrameIndex).toInt().coerceIn(0, framesRead - 1)
                    val baseOffset = localIdx * frameSize
                    var sum = 0L
                    for (ch in 0 until channels) {
                        val sOff = baseOffset + ch * bytesPerSample
                        val sample16 = when (bitsPerSample) {
                            8 -> ((inBuf[sOff].toInt() and 0xFF) - 128) shl 8
                            16 -> ((inBuf[sOff].toInt() and 0xFF) or (inBuf[sOff + 1].toInt() shl 8)).toShort().toInt()
                            24 -> (((inBuf[sOff + 1].toInt() and 0xFF) or (inBuf[sOff + 2].toInt() shl 8))).toShort().toInt()
                            else -> (((inBuf[sOff + 2].toInt() and 0xFF) or (inBuf[sOff + 3].toInt() shl 8))).toShort().toInt()
                        }
                        sum += sample16
                    }
                    val mono = (sum / channels)
                        .coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong())
                        .toInt()
                    out.write(mono and 0xFF)
                    out.write((mono ushr 8) and 0xFF)
                    writtenBytes += 2L
                    nextOutFramePos += step
                }
                inputFrameIndex = chunkEndIndex
            }
        }

        if (writtenBytes <= 0L) {
            destFile.delete()
            return@runCatching false
        }

        RandomAccessFile(destFile, "rw").use { raf ->
            raf.seek(0)
            raf.write(buildPcmWavHeader(writtenBytes, TARGET_WAV_SAMPLE_RATE, 1, 16))
        }
        true
    }
}.getOrElse {
    runCatching { destFile.delete() }
    false
}

private fun buildPcmWavHeader(dataSize: Long, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
    val byteRate = sampleRate * channels * (bitsPerSample / 8)
    val blockAlign = channels * (bitsPerSample / 8)
    val h = ByteArray(44)
    "RIFF".encodeToByteArray().copyInto(h, 0)
    writeLeInt32(h, 4, (36L + dataSize).coerceAtMost(UInt.MAX_VALUE.toLong()))
    "WAVE".encodeToByteArray().copyInto(h, 8)
    "fmt ".encodeToByteArray().copyInto(h, 12)
    writeLeInt32(h, 16, 16L)
    writeLeInt16(h, 20, 1)
    writeLeInt16(h, 22, channels)
    writeLeInt32(h, 24, sampleRate.toLong())
    writeLeInt32(h, 28, byteRate.toLong())
    writeLeInt16(h, 32, blockAlign)
    writeLeInt16(h, 34, bitsPerSample)
    "data".encodeToByteArray().copyInto(h, 36)
    writeLeInt32(h, 40, dataSize.coerceAtMost(UInt.MAX_VALUE.toLong()))
    return h
}

private fun writeLeInt16(dst: ByteArray, off: Int, value: Int) {
    dst[off] = (value and 0xFF).toByte()
    dst[off + 1] = ((value ushr 8) and 0xFF).toByte()
}

private fun writeLeInt32(dst: ByteArray, off: Int, value: Long) {
    dst[off] = (value and 0xFF).toByte()
    dst[off + 1] = ((value ushr 8) and 0xFF).toByte()
    dst[off + 2] = ((value ushr 16) and 0xFF).toByte()
    dst[off + 3] = ((value ushr 24) and 0xFF).toByte()
}

private fun leUShort(src: ByteArray, off: Int): Int =
    (src[off].toInt() and 0xFF) or ((src[off + 1].toInt() and 0xFF) shl 8)

private fun leUInt32(src: ByteArray, off: Int): Long =
    (src[off].toLong() and 0xFFL) or
        ((src[off + 1].toLong() and 0xFFL) shl 8) or
        ((src[off + 2].toLong() and 0xFFL) shl 16) or
        ((src[off + 3].toLong() and 0xFFL) shl 24)

private fun readExact(input: BufferedInputStream, dst: ByteArray, len: Int = dst.size): Boolean {
    var filled = 0
    while (filled < len) {
        val n = input.read(dst, filled, len - filled)
        if (n <= 0) return false
        filled += n
    }
    return true
}

private fun skipExact(input: BufferedInputStream, count: Long): Boolean {
    var rem = count
    while (rem > 0L) {
        val skipped = input.skip(rem)
        if (skipped > 0L) {
            rem -= skipped
        } else {
            if (input.read() < 0) return false
            rem -= 1L
        }
    }
    return true
}
