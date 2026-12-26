package cp.player.core.playback.smartmix

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import cp.player.core.ai.resolveJvmLocalFile
import cp.player.core.util.PlatformContext
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder

private const val ANDROID_SMART_MIX_SAMPLE_RATE = PcmSmartMixAccumulator.DEFAULT_SAMPLE_RATE
private const val ANDROID_SMART_MIX_TIMEOUT_MS = 18_000L

internal actual suspend fun extractSmartMixProfile(
    context: PlatformContext,
    mediaId: String,
    sourcePath: String,
    durationMsHint: Long,
    tempDir: String,
): TrackAudioProfile? = withContext(Dispatchers.IO) {
    runCatching { decodeWithMediaCodec(context, mediaId, sourcePath, durationMsHint) }.getOrNull()
}

private fun decodeWithMediaCodec(
    context: PlatformContext,
    mediaId: String,
    sourcePath: String,
    durationMsHint: Long,
): TrackAudioProfile? {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        if (sourcePath.startsWith("content://", ignoreCase = true)) {
            val androidCtx = context.androidContext ?: return null
            extractor.setDataSource(androidCtx, Uri.parse(sourcePath), null)
        } else {
            val file = resolveJvmLocalFile(sourcePath) ?: return null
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
        if (trackIndex < 0 || inputFormat == null) return null
        extractor.selectTrack(trackIndex)

        val reportedDurationMs = if (durationMsHint > 0L) {
            durationMsHint
        } else if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
            (inputFormat.getLong(MediaFormat.KEY_DURATION) / 1_000L).coerceAtLeast(0L)
        } else {
            0L
        }

        val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
        var srcSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
        var srcChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)

        decoder = MediaCodec.createDecoderByType(inputMime).apply {
            configure(inputFormat, null, null, 0)
            start()
        }

        val accumulator = PcmSmartMixAccumulator(ANDROID_SMART_MIX_SAMPLE_RATE)
        val info = MediaCodec.BufferInfo()
        var extractorDone = false
        var decoderDone = false
        var step = srcSampleRate.toDouble() / ANDROID_SMART_MIX_SAMPLE_RATE.toDouble()
        var nextSamplePos = 0.0
        var inputFrameCursor = 0L
        val startNs = System.nanoTime()

        while (!decoderDone && !accumulator.reachedLimit) {
            if (System.nanoTime() - startNs > ANDROID_SMART_MIX_TIMEOUT_MS * 1_000_000L) break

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

            val outIdx = decoder.dequeueOutputBuffer(info, 5_000L)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val outFmt = decoder.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                        step = srcSampleRate.toDouble() / ANDROID_SMART_MIX_SAMPLE_RATE.toDouble()
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                }

                outIdx >= 0 -> {
                    val outBuf = decoder.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        val frames = totalShorts / srcChannels
                        val endFrame = inputFrameCursor + frames
                        val monoChunk = ShortArray(maxOf(1, ((endFrame - nextSamplePos) / step).toInt() + 1))
                        var monoCount = 0
                        while (nextSamplePos < endFrame) {
                            val f = (nextSamplePos - inputFrameCursor).toInt().coerceIn(0, frames - 1)
                            var sum = 0
                            val base = f * srcChannels
                            for (c in 0 until srcChannels) {
                                sum += shortBuf.get(base + c).toInt()
                            }
                            val mono = (sum / srcChannels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            if (monoCount < monoChunk.size) monoChunk[monoCount++] = mono.toShort()
                            nextSamplePos += step
                        }
                        inputFrameCursor = endFrame
                        if (monoCount > 0) accumulator.accept(monoChunk, monoCount)
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        decoderDone = true
                    }
                }
            }
        }
        return accumulator.finish(
            mediaId = mediaId,
            reportedDurationMs = reportedDurationMs,
            updatedAtMs = currentTimeMillis(),
        )
    } finally {
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        runCatching { extractor.release() }
    }
}
