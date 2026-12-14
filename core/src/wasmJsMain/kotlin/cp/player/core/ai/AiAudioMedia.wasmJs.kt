package cp.player.core.ai

import cp.player.core.util.PlatformContext
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteReadChannel

internal actual suspend fun prepareAudioFileForMultimodalAi(
    context: PlatformContext,
    sourcePathOrUri: String,
    originalFormatHint: String,
    preferMp3Only: Boolean,
    maxUploadBytes: Long,
    tempDir: String,
): AiPreparedAudio? = null

internal actual fun createStreamingJsonAudioContent(
    prefixBytes: ByteArray,
    suffixBytes: ByteArray,
    audioBytes: ByteArray?,
    audioFilePath: String?,
    audioByteCount: Long,
): OutgoingContent = ByteArrayContent(prefixBytes + suffixBytes, ContentType.Application.Json)

internal actual suspend fun streamChannelToTempFile(
    channel: ByteReadChannel,
    destFilePath: String,
    maxBytes: Long,
): Long? = null

internal actual fun deleteTempAudioFile(path: String) = Unit

internal actual fun detectAudioFormatFromFileHeader(path: String): String? = null
