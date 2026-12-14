package cp.player.core.ai

import cp.player.core.util.PlatformContext
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteReadChannel

internal data class AiPreparedAudio(
    val filePath: String,
    val format: String,
    val sizeBytes: Long,
    val originalSizeBytes: Long,
    val compressed: Boolean,
    val compressionNote: String,
    val deleteOnClose: Boolean,
)

internal const val AI_AUDIO_COMPRESS_THRESHOLD_BYTES: Long = 1_500_000L

internal val AI_LOSSLESS_FORMATS: Set<String> = setOf(
    "flac", "wav", "wave", "aiff", "aif", "alac", "ape", "wv", "dsf", "dff",
)

internal fun formatByteSizeCompact(bytes: Long): String {
    if (bytes < 1024L) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${((kb * 10.0).toLong() / 10.0)}KB"
    val mb = kb / 1024.0
    return "${((mb * 100.0).toLong() / 100.0)}MB"
}

internal fun encodedBase64Length(rawByteCount: Long): Long {
    if (rawByteCount <= 0L) return 0L
    return ((rawByteCount + 2L) / 3L) * 4L
}

internal fun detectAudioFormatFromBytes(bytes: ByteArray): String? {
    if (bytes.size < 12) return null
    val head4 = bytes.copyOfRange(0, 4).decodeToString()
    val head3 = bytes.copyOfRange(0, 3).decodeToString()
    val box4 = bytes.copyOfRange(4, 8).decodeToString()
    return when {
        head4 == "fLaC" -> "flac"
        head4 == "OggS" -> "ogg"
        head4 == "RIFF" -> "wav"
        head3 == "ID3" -> "mp3"
        head4 == "ADIF" -> "aac"
        box4 == "ftyp" -> "m4a"
        (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xE0) == 0xE0 -> "mp3"
        else -> null
    }
}

/**
 * 准备用于多模态 AI 请求的音频文件：
 * - 对超过 [AI_AUDIO_COMPRESS_THRESHOLD_BYTES] 或无损/未压缩格式的音频尝试转码压缩为低码率单声道音频；
 * - 即使无法压缩，也返回文件路径以供流式 Base64 上传，避免大数组 + Base64 字符串在堆中膨胀触发 OOM。
 */
internal expect suspend fun prepareAudioFileForMultimodalAi(
    context: PlatformContext,
    sourcePathOrUri: String,
    originalFormatHint: String,
    preferMp3Only: Boolean,
    maxUploadBytes: Long,
    tempDir: String,
): AiPreparedAudio?

/**
 * 构建流式 Base64 编码的 JSON 请求体（支持字节数组与磁盘文件，峰值堆内存 < 512 KB）。
 */
internal expect fun createStreamingJsonAudioContent(
    prefixBytes: ByteArray,
    suffixBytes: ByteArray,
    audioBytes: ByteArray?,
    audioFilePath: String?,
    audioByteCount: Long,
): OutgoingContent

/**
 * 将 Ktor [ByteReadChannel] 流式落盘到临时文件（32 KB 缓冲，不进 JVM 堆）。
 */
internal expect suspend fun streamChannelToTempFile(
    channel: ByteReadChannel,
    destFilePath: String,
    maxBytes: Long,
): Long?

internal expect fun deleteTempAudioFile(path: String)

internal expect fun detectAudioFormatFromFileHeader(path: String): String?
