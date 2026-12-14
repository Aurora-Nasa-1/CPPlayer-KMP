package cp.player.core.ai

import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AiAudioMediaTest {

    @Test
    fun `streaming json audio content encodes multi-chunk byte array without corrupting base64`() = runTest {
        // 110 KB > 48 KB 分块阈值，确保跨块编码与末尾 '=' 填充严格正确
        val raw = ByteArray(110_005) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val tmpFile = File.createTempFile("cp-ai-stream-", ".bin")
        try {
            tmpFile.writeBytes(raw)
            val prefix = """{"audio":"""".encodeToByteArray()
            val suffix = """"}""".encodeToByteArray()
            val content = createStreamingJsonAudioContent(
                prefixBytes = prefix,
                suffixBytes = suffix,
                audioBytes = null,
                audioFilePath = tmpFile.absolutePath,
                audioByteCount = raw.size.toLong(),
            ) as OutgoingContent.WriteChannelContent

            assertEquals(
                prefix.size.toLong() + encodedBase64Length(raw.size.toLong()) + suffix.size.toLong(),
                content.contentLength,
            )

            val channel = ByteChannel(autoFlush = true)
            val writer = async {
                content.writeTo(channel)
                channel.close()
            }
            val packet = channel.readBuffer()
            val jsonText = packet.readByteArray().decodeToString()
            writer.await()

            val parsed = Json.parseToJsonElement(jsonText).jsonObject
            val decoded = Base64.Default.decode(parsed["audio"]!!.jsonPrimitive.content)
            assertTrue(raw.contentEquals(decoded))
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun `downsamplePcmWavToMono16k shrinks stereo 44k wav into valid mono 16k wav`() {
        val srcFile = File.createTempFile("cp-ai-wav-src-", ".wav")
        val dstFile = File.createTempFile("cp-ai-wav-dst-", ".wav")
        try {
            val sampleRate = 44_100
            val channels = 2
            val frames = sampleRate // 1 秒立体声 16-bit PCM = 176,400 bytes
            val dataSize = frames * channels * 2
            val baos = ByteArrayOutputStream(44 + dataSize)
            fun writeLe16(v: Int) {
                baos.write(v and 0xFF)
                baos.write((v ushr 8) and 0xFF)
            }
            fun writeLe32(v: Int) {
                baos.write(v and 0xFF)
                baos.write((v ushr 8) and 0xFF)
                baos.write((v ushr 16) and 0xFF)
                baos.write((v ushr 24) and 0xFF)
            }
            baos.write("RIFF".encodeToByteArray())
            writeLe32(36 + dataSize)
            baos.write("WAVEfmt ".encodeToByteArray())
            writeLe32(16)
            writeLe16(1)
            writeLe16(channels)
            writeLe32(sampleRate)
            writeLe32(sampleRate * channels * 2)
            writeLe16(channels * 2)
            writeLe16(16)
            baos.write("data".encodeToByteArray())
            writeLe32(dataSize)
            for (i in 0 until frames) {
                val sample = ((i % 100) * 100).toShort().toInt()
                writeLe16(sample)
                writeLe16(sample)
            }
            srcFile.writeBytes(baos.toByteArray())

            assertTrue(downsamplePcmWavToMono16k(srcFile, dstFile))
            val outBytes = dstFile.readBytes()
            assertEquals("RIFF", outBytes.copyOfRange(0, 4).decodeToString())
            assertEquals("WAVE", outBytes.copyOfRange(8, 12).decodeToString())
            // 单声道 16kHz 16-bit 约 32,000 bytes + 44 header（比 176 KB 小 ~5.5x）
            assertTrue(outBytes.size in 30_000..34_000, "unexpected wav size: ${outBytes.size}")
        } finally {
            srcFile.delete()
            dstFile.delete()
        }
    }
}
