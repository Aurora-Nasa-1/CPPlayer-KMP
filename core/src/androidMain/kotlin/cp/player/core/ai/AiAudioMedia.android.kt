package cp.player.core.ai

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import cp.player.core.util.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

private const val ANDROID_TARGET_SAMPLE_RATE = 16_000
private const val ANDROID_TARGET_BITRATE = 32_000

internal actual suspend fun prepareAudioFileForMultimodalAi(
    context: PlatformContext,
    sourcePathOrUri: String,
    originalFormatHint: String,
    preferMp3Only: Boolean,
    maxUploadBytes: Long,
    tempDir: String,
): AiPreparedAudio? = withContext(Dispatchers.IO) {
    val isContentUri = sourcePathOrUri.startsWith("content://", ignoreCase = true)
    val androidCtx = context.androidContext
    val localFile = if (!isContentUri) resolveJvmLocalFile(sourcePathOrUri) else null

    val origSize = if (isContentUri) {
        estimateContentUriSize(androidCtx, sourcePathOrUri)
    } else {
        localFile?.length() ?: -1L
    }

    val headerFormat = localFile?.let { detectAudioFormatFromFileHeader(it.absolutePath) }
        ?: if (isContentUri && androidCtx != null) detectContentUriFormat(androidCtx, sourcePathOrUri) else null
    val detectedFormat = headerFormat ?: detectExtensionFormat(originalFormatHint.ifBlank { sourcePathOrUri })

    val needsCompression = origSize <= 0L ||
        origSize > AI_AUDIO_COMPRESS_THRESHOLD_BYTES ||
        detectedFormat in AI_LOSSLESS_FORMATS

    if (needsCompression) {
        if (detectedFormat == "wav" && localFile != null) {
            val wavOut = File(tempDir, "ai-audio-${UUID.randomUUID()}.wav")
            if (downsamplePcmWavToMono16k(localFile, wavOut)) {
                val outSize = wavOut.length()
                if (outSize in 1L..maxUploadBytes && (origSize <= 0L || outSize < origSize || origSize > maxUploadBytes)) {
                    return@withContext AiPreparedAudio(
                        filePath = wavOut.absolutePath,
                        format = "wav",
                        sizeBytes = outSize,
                        originalSizeBytes = origSize.coerceAtLeast(outSize),
                        compressed = true,
                        compressionNote = "WAV 16kHz 单声道降采样 (${formatByteSizeCompact(origSize.coerceAtLeast(outSize))} -> ${formatByteSizeCompact(outSize)})",
                        deleteOnClose = true,
                    )
                }
            }
            runCatching { wavOut.delete() }
        }

        if (!preferMp3Only) {
            val m4aOut = File(tempDir, "ai-audio-${UUID.randomUUID()}.m4a")
            if (transcodeWithAndroidMediaCodec(androidCtx, sourcePathOrUri, m4aOut)) {
                val outSize = m4aOut.length()
                if (outSize in 1L..maxUploadBytes && (origSize <= 0L || outSize < origSize || origSize > maxUploadBytes)) {
                    val origDisplay = if (origSize > 0L) formatByteSizeCompact(origSize) else "未知大小"
                    return@withContext AiPreparedAudio(
                        filePath = m4aOut.absolutePath,
                        format = "m4a",
                        sizeBytes = outSize,
                        originalSizeBytes = origSize.coerceAtLeast(outSize),
                        compressed = true,
                        compressionNote = "MediaCodec 16kHz 单声道 AAC ($origDisplay -> ${formatByteSizeCompact(outSize)})",
                        deleteOnClose = true,
                    )
                }
            }
            runCatching { m4aOut.delete() }
        }
    }

    if (isContentUri) {
        if (androidCtx == null) return@withContext null
        val copied = copyContentUriToTemp(androidCtx, sourcePathOrUri, tempDir, maxUploadBytes)
            ?: return@withContext null
        val copiedSize = copied.length()
        val resolvedFmt = detectAudioFormatFromFileHeader(copied.absolutePath) ?: detectedFormat
        return@withContext AiPreparedAudio(
            filePath = copied.absolutePath,
            format = resolvedFmt,
            sizeBytes = copiedSize,
            originalSizeBytes = copiedSize,
            compressed = false,
            compressionNote = "原音频 $resolvedFmt ${formatByteSizeCompact(copiedSize)}（流式上传）",
            deleteOnClose = true,
        )
    }

    val file = localFile ?: return@withContext null
    if (origSize <= 0L || origSize > maxUploadBytes) return@withContext null
    AiPreparedAudio(
        filePath = file.absolutePath,
        format = detectedFormat,
        sizeBytes = origSize,
        originalSizeBytes = origSize,
        compressed = false,
        compressionNote = "原音频 $detectedFormat ${formatByteSizeCompact(origSize)}（流式上传）",
        deleteOnClose = false,
    )
}

private fun estimateContentUriSize(ctx: Context?, uriStr: String): Long {
    if (ctx == null) return -1L
    return runCatching {
        ctx.contentResolver.openAssetFileDescriptor(Uri.parse(uriStr), "r")?.use { afd ->
            afd.length
        } ?: -1L
    }.getOrDefault(-1L)
}

private fun detectContentUriFormat(ctx: Context, uriStr: String): String? = runCatching {
    ctx.contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
        val header = ByteArray(12)
        var filled = 0
        while (filled < header.size) {
            val n = input.read(header, filled, header.size - filled)
            if (n <= 0) break
            filled += n
        }
        if (filled >= 12) detectAudioFormatFromBytes(header) else null
    }
}.getOrNull()

private fun copyContentUriToTemp(
    ctx: Context,
    uriStr: String,
    tempDir: String,
    maxBytes: Long,
): File? = runCatching {
    val dest = File(tempDir, "ai-audio-raw-${UUID.randomUUID()}.tmp")
    dest.parentFile?.mkdirs()
    var total = 0L
    val buf = ByteArray(32 * 1024)
    ctx.contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
        FileOutputStream(dest).use { out ->
            while (true) {
                val n = input.read(buf)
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
    } ?: return@runCatching null
    if (total <= 0L) {
        dest.delete()
        null
    } else {
        dest
    }
}.getOrNull()

/**
 * 使用 Android 原生 MediaExtractor + MediaCodec + MediaMuxer 将任意可解码音频
 * 转码为 16 kHz 单声道 32 kbps AAC (.m4a)。
 */
private fun transcodeWithAndroidMediaCodec(
    ctx: Context?,
    sourcePathOrUri: String,
    destFile: File,
): Boolean {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var muxerStarted = false

    return try {
        if (sourcePathOrUri.startsWith("content://", ignoreCase = true)) {
            if (ctx == null) return false
            extractor.setDataSource(ctx, Uri.parse(sourcePathOrUri), null)
        } else {
            val file = resolveJvmLocalFile(sourcePathOrUri) ?: return false
            extractor.setDataSource(file.absolutePath)
        }

        var trackIndex = -1
        var inputFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                trackIndex = i
                inputFormat = fmt
                break
            }
        }
        if (trackIndex < 0 || inputFormat == null) return false
        extractor.selectTrack(trackIndex)

        val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
        var srcSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var srcChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        if (srcSampleRate <= 0 || srcChannels <= 0) return false

        decoder = MediaCodec.createDecoderByType(inputMime).apply {
            configure(inputFormat, null, null, 0)
            start()
        }

        val encFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            ANDROID_TARGET_SAMPLE_RATE,
            1,
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, ANDROID_TARGET_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }

        destFile.parentFile?.mkdirs()
        muxer = MediaMuxer(destFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerTrackIndex = -1

        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()
        var extractorDone = false
        var decoderDone = false
        var encoderDone = false
        var encoderInputEosSent = false

        var step = srcSampleRate.toDouble() / ANDROID_TARGET_SAMPLE_RATE.toDouble()
        var nextSamplePos = 0.0
        var inputFrameCursor = 0L
        var outSampleCount = 0L

        val pendingPcm = ByteArray(16 * 1024)
        var pendingLen = 0

        fun flushPcmToEncoder(eos: Boolean) {
            var offset = 0
            while (offset < pendingLen) {
                val inIdx = encoder.dequeueInputBuffer(10_000L)
                if (inIdx < 0) break
                val inBuf = encoder.getInputBuffer(inIdx) ?: break
                inBuf.clear()
                val toCopy = minOf(inBuf.remaining(), pendingLen - offset) and 0x7FFFFFFE
                if (toCopy > 0) {
                    inBuf.put(pendingPcm, offset, toCopy)
                    val ptsUs = (outSampleCount * 1_000_000L) / ANDROID_TARGET_SAMPLE_RATE
                    encoder.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
                    outSampleCount += (toCopy / 2)
                    offset += toCopy
                } else {
                    break
                }
            }
            if (offset > 0) {
                val remain = pendingLen - offset
                if (remain > 0) {
                    System.arraycopy(pendingPcm, offset, pendingPcm, 0, remain)
                }
                pendingLen = remain
            }
            if (eos && pendingLen == 0 && !encoderInputEosSent) {
                val inIdx = encoder.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val ptsUs = (outSampleCount * 1_000_000L) / ANDROID_TARGET_SAMPLE_RATE
                    encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    encoderInputEosSent = true
                }
            }
        }

        fun drainEncoder() {
            while (true) {
                val outIdx = encoder.dequeueOutputBuffer(encInfo, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxerTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            encInfo.size > 0 &&
                            muxerStarted &&
                            outBuf != null
                        ) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxerTrackIndex, outBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                            break
                        }
                    }
                }
            }
        }

        val startTimeNs = System.nanoTime()
        val maxWallTimeNs = 45_000_000_000L
        while (!encoderDone) {
            if (System.nanoTime() - startTimeNs > maxWallTimeNs) return false

            if (!extractorDone) {
                val inIdx = decoder.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val inBuf = decoder.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
            }

            if (!decoderDone) {
                val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = decoder.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                            step = srcSampleRate.toDouble() / ANDROID_TARGET_SAMPLE_RATE.toDouble()
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf: ByteBuffer? = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && decInfo.size > 0) {
                            outBuf.position(decInfo.offset)
                            outBuf.limit(decInfo.offset + decInfo.size)
                            val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val totalShorts = shortBuf.remaining()
                            val frames = totalShorts / srcChannels
                            val endFrame = inputFrameCursor + frames
                            while (nextSamplePos < endFrame) {
                                val f = (nextSamplePos - inputFrameCursor).toInt().coerceIn(0, frames - 1)
                                var sum = 0
                                val base = f * srcChannels
                                for (c in 0 until srcChannels) {
                                    sum += shortBuf.get(base + c).toInt()
                                }
                                val mono = (sum / srcChannels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                if (pendingLen + 2 > pendingPcm.size) {
                                    flushPcmToEncoder(eos = false)
                                    drainEncoder()
                                }
                                if (pendingLen + 2 <= pendingPcm.size) {
                                    pendingPcm[pendingLen++] = (mono and 0xFF).toByte()
                                    pendingPcm[pendingLen++] = ((mono ushr 8) and 0xFF).toByte()
                                }
                                nextSamplePos += step
                            }
                            inputFrameCursor = endFrame
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                        }
                    }
                }
            }

            flushPcmToEncoder(eos = decoderDone)
            drainEncoder()
        }

        destFile.isFile && destFile.length() > 0L
    } catch (_: Throwable) {
        runCatching { destFile.delete() }
        false
    } finally {
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        if (muxerStarted) {
            runCatching { muxer?.stop() }
        }
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
    }
}
