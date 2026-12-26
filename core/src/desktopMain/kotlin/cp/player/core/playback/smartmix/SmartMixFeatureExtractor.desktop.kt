package cp.player.core.playback.smartmix

import cp.player.core.ai.downsamplePcmWavToMono16k
import cp.player.core.ai.locateFfmpegExecutable
import cp.player.core.ai.resolveJvmLocalFile
import cp.player.core.util.PlatformContext
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val SMART_MIX_SAMPLE_RATE = PcmSmartMixAccumulator.DEFAULT_SAMPLE_RATE
private const val SMART_MIX_DECODE_TIMEOUT_SECONDS = 15L

internal actual suspend fun extractSmartMixProfile(
    context: PlatformContext,
    mediaId: String,
    sourcePath: String,
    durationMsHint: Long,
    tempDir: String,
): TrackAudioProfile? = withContext(Dispatchers.IO) {
    val srcFile = resolveJvmLocalFile(sourcePath) ?: return@withContext null
    locateFfmpegExecutable()?.let { ffmpeg ->
        runCatching { decodeWithFfmpeg(ffmpeg, mediaId, srcFile, durationMsHint) }
            .getOrNull()
            ?.let { return@withContext it }
    }
    runCatching { decodeWavFile(mediaId, srcFile, durationMsHint, tempDir) }.getOrNull()
}

private fun decodeWithFfmpeg(
    ffmpeg: String,
    mediaId: String,
    srcFile: File,
    durationMsHint: Long,
): TrackAudioProfile? {
    val process = ProcessBuilder(
        ffmpeg,
        "-v", "error",
        "-nostdin",
        "-i", srcFile.absolutePath,
        "-vn",
        "-ac", "1",
        "-ar", SMART_MIX_SAMPLE_RATE.toString(),
        "-f", "s16le",
        "-",
    )
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()

    val accumulator = PcmSmartMixAccumulator(SMART_MIX_SAMPLE_RATE)
    val byteBuf = ByteArray(16 * 1024)
    val shortBuf = ShortArray(byteBuf.size / 2 + 1)
    var pendingLowByte = -1
    process.inputStream.use { input ->
        while (!accumulator.reachedLimit) {
            val n = input.read(byteBuf)
            if (n <= 0) break
            var offset = 0
            var shortCount = 0
            if (pendingLowByte >= 0) {
                val high = byteBuf[0].toInt()
                shortBuf[shortCount++] = ((high shl 8) or pendingLowByte).toShort()
                pendingLowByte = -1
                offset = 1
            }
            while (offset + 1 < n) {
                val low = byteBuf[offset].toInt() and 0xFF
                val high = byteBuf[offset + 1].toInt()
                shortBuf[shortCount++] = ((high shl 8) or low).toShort()
                offset += 2
            }
            if (offset < n) pendingLowByte = byteBuf[offset].toInt() and 0xFF
            if (shortCount > 0) accumulator.accept(shortBuf, shortCount)
        }
    }
    if (accumulator.reachedLimit) {
        process.destroy()
    }
    val finished = process.waitFor(SMART_MIX_DECODE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    if (!finished) {
        process.destroyForcibly()
        if (!accumulator.reachedLimit) return null
    } else if (process.exitValue() != 0 && !accumulator.reachedLimit) {
        return null
    }
    return accumulator.finish(
        mediaId = mediaId,
        reportedDurationMs = durationMsHint,
        updatedAtMs = currentTimeMillis(),
    )
}

private fun decodeWavFile(
    mediaId: String,
    srcFile: File,
    durationMsHint: Long,
    tempDir: String,
): TrackAudioProfile? {
    val tmp = File(tempDir, "smartmix-${UUID.randomUUID()}.wav")
    try {
        if (!downsamplePcmWavToMono16k(srcFile, tmp)) return null
        val accumulator = PcmSmartMixAccumulator(16_000)
        BufferedInputStream(FileInputStream(tmp), 64 * 1024).use { input ->
            val header = ByteArray(44)
            var filled = 0
            while (filled < header.size) {
                val n = input.read(header, filled, header.size - filled)
                if (n <= 0) return null
                filled += n
            }
            val bytes = ByteArray(32 * 1024)
            var carry = -1
            while (!accumulator.reachedLimit) {
                val n = input.read(bytes)
                if (n <= 0) break
                val shorts = ShortArray((n + if (carry >= 0) 1 else 0) / 2)
                var outCount = 0
                var offset = 0
                if (carry >= 0) {
                    val high = bytes[0].toInt()
                    shorts[outCount++] = ((high shl 8) or carry).toShort()
                    carry = -1
                    offset = 1
                }
                while (offset + 1 < n) {
                    val low = bytes[offset].toInt() and 0xFF
                    val high = bytes[offset + 1].toInt()
                    shorts[outCount++] = ((high shl 8) or low).toShort()
                    offset += 2
                }
                if (offset < n) carry = bytes[offset].toInt() and 0xFF
                if (outCount > 0) accumulator.accept(shorts, outCount)
            }
        }
        return accumulator.finish(
            mediaId = mediaId,
            reportedDurationMs = durationMsHint,
            updatedAtMs = currentTimeMillis(),
        )
    } finally {
        runCatching { tmp.delete() }
    }
}
