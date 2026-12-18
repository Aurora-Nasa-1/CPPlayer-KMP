package cp.player.core.ai

import cp.player.core.util.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

private val ffmpegExecutablePath: String? by lazy { locateFfmpegExecutable() }

internal actual suspend fun prepareAudioFileForMultimodalAi(
    context: PlatformContext,
    sourcePathOrUri: String,
    originalFormatHint: String,
    preferMp3Only: Boolean,
    maxUploadBytes: Long,
    tempDir: String,
): AiPreparedAudio? = withContext(Dispatchers.IO) {
    val srcFile = resolveJvmLocalFile(sourcePathOrUri) ?: return@withContext null
    val origSize = srcFile.length()
    if (origSize <= 0L) return@withContext null

    val detectedFormat = detectAudioFormatFromFileHeader(srcFile.absolutePath)
        ?: detectExtensionFormat(originalFormatHint.ifBlank { srcFile.name })

    val needsCompression = origSize > AI_AUDIO_COMPRESS_THRESHOLD_BYTES ||
        detectedFormat in AI_LOSSLESS_FORMATS

    if (needsCompression) {
        val ffmpeg = ffmpegExecutablePath
        if (ffmpeg != null) {
            val mp3Out = File(tempDir, "ai-audio-${UUID.randomUUID()}.mp3")
            if (transcodeWithFfmpeg(ffmpeg, srcFile, mp3Out, codec = "libmp3lame", formatFlag = "mp3")) {
                val outSize = mp3Out.length()
                if (outSize in 1L..maxUploadBytes && (outSize < origSize || origSize > maxUploadBytes)) {
                    return@withContext AiPreparedAudio(
                        filePath = mp3Out.absolutePath,
                        format = "mp3",
                        sizeBytes = outSize,
                        originalSizeBytes = origSize,
                        compressed = true,
                        compressionNote = "ffmpeg 16kHz 单声道 MP3 (${formatByteSizeCompact(origSize)} -> ${formatByteSizeCompact(outSize)})",
                        deleteOnClose = true,
                    )
                }
            }
            runCatching { mp3Out.delete() }

            if (!preferMp3Only) {
                val m4aOut = File(tempDir, "ai-audio-${UUID.randomUUID()}.m4a")
                if (transcodeWithFfmpeg(ffmpeg, srcFile, m4aOut, codec = "aac", formatFlag = "ipod")) {
                    val outSize = m4aOut.length()
                    if (outSize in 1L..maxUploadBytes && (outSize < origSize || origSize > maxUploadBytes)) {
                        return@withContext AiPreparedAudio(
                            filePath = m4aOut.absolutePath,
                            format = "m4a",
                            sizeBytes = outSize,
                            originalSizeBytes = origSize,
                            compressed = true,
                            compressionNote = "ffmpeg 16kHz 单声道 AAC (${formatByteSizeCompact(origSize)} -> ${formatByteSizeCompact(outSize)})",
                            deleteOnClose = true,
                        )
                    }
                }
                runCatching { m4aOut.delete() }
            }
        }

        if (detectedFormat == "wav") {
            val wavOut = File(tempDir, "ai-audio-${UUID.randomUUID()}.wav")
            if (downsamplePcmWavToMono16k(srcFile, wavOut)) {
                val outSize = wavOut.length()
                if (outSize in 1L..maxUploadBytes && (outSize < origSize || origSize > maxUploadBytes)) {
                    return@withContext AiPreparedAudio(
                        filePath = wavOut.absolutePath,
                        format = "wav",
                        sizeBytes = outSize,
                        originalSizeBytes = origSize,
                        compressed = true,
                        compressionNote = "WAV 16kHz 单声道降采样 (${formatByteSizeCompact(origSize)} -> ${formatByteSizeCompact(outSize)})",
                        deleteOnClose = true,
                    )
                }
            }
            runCatching { wavOut.delete() }
        }
    }

    if (origSize > maxUploadBytes) {
        return@withContext null
    }

    val reasonSuffix = if (needsCompression && ffmpegExecutablePath == null) "（未检测到 ffmpeg，已使用流式直传）" else ""
    AiPreparedAudio(
        filePath = srcFile.absolutePath,
        format = detectedFormat,
        sizeBytes = origSize,
        originalSizeBytes = origSize,
        compressed = false,
        compressionNote = "原音频 $detectedFormat ${formatByteSizeCompact(origSize)}$reasonSuffix",
        deleteOnClose = false,
    )
}

private fun transcodeWithFfmpeg(
    ffmpeg: String,
    srcFile: File,
    destFile: File,
    codec: String,
    formatFlag: String,
): Boolean = runCatching {
    destFile.parentFile?.mkdirs()
    val process = ProcessBuilder(
        ffmpeg,
        "-y",
        "-nostdin",
        "-hide_banner",
        "-loglevel",
        "error",
        "-i",
        srcFile.absolutePath,
        "-vn",
        "-sn",
        "-dn",
        "-ac",
        "1",
        "-ar",
        "16000",
        "-c:a",
        codec,
        "-b:a",
        "32k",
        "-f",
        formatFlag,
        destFile.absolutePath,
    )
        .redirectErrorStream(true)
        .start()

    val outputDrain = runCatching {
        process.inputStream.use { stream ->
            val buf = ByteArray(4096)
            while (stream.read(buf) > 0) {
                // drain output to avoid pipe deadlock
            }
        }
    }
    outputDrain.getOrNull()
    val finished = process.waitFor(45L, TimeUnit.SECONDS)
    if (!finished) {
        process.destroyForcibly()
        destFile.delete()
        return@runCatching false
    }
    process.exitValue() == 0 && destFile.isFile && destFile.length() > 0L
}.getOrElse {
    runCatching { destFile.delete() }
    false
}

internal fun locateFfmpegExecutable(): String? {
    val isWindows = System.getProperty("os.name").orEmpty().contains("windows", ignoreCase = true)
    val candidates = buildList {
        add(if (isWindows) "ffmpeg.exe" else "ffmpeg")
        if (isWindows) {
            val localAppData = System.getenv("LOCALAPPDATA")
            if (!localAppData.isNullOrBlank()) {
                add("$localAppData\\Microsoft\\WinGet\\Links\\ffmpeg.exe")
            }
            add("C:\\ffmpeg\\bin\\ffmpeg.exe")
        } else {
            add("/usr/bin/ffmpeg")
            add("/usr/local/bin/ffmpeg")
            add("/opt/homebrew/bin/ffmpeg")
        }
    }
    for (candidate in candidates) {
        val ok = runCatching {
            val p = ProcessBuilder(candidate, "-version")
                .redirectErrorStream(true)
                .start()
            p.inputStream.use { it.readBytes() }
            p.waitFor(4L, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)
        if (ok) return candidate
    }
    return null
}
