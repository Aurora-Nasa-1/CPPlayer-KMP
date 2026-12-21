package cp.player.core.spectrum

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import cp.player.core.ai.resolveJvmLocalFile
import cp.player.core.util.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder

private const val ANDROID_SPECTRUM_TIMEOUT_MS = 90_000L

actual suspend fun analyzeAudioSpectrum(
    context: PlatformContext,
    sourcePath: String,
    durationHintMs: Long,
    sampleRateHint: Int,
    bitDepthHint: Int,
    onProgress: (AudioSpectrumProgress) -> Unit,
): AudioSpectrumAnalysis? = withContext(Dispatchers.IO) {
    val ctx = currentCoroutineContext()
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        if (sourcePath.startsWith("content://", ignoreCase = true)) {
            val androidCtx = context.androidContext ?: return@withContext null
            extractor.setDataSource(androidCtx, Uri.parse(sourcePath), null)
        } else {
            val file = resolveJvmLocalFile(sourcePath) ?: return@withContext null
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
        if (trackIndex < 0 || inputFormat == null) return@withContext null
        extractor.selectTrack(trackIndex)

        val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext null
        var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
        var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
        val durationMs = runCatching {
            if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION) / 1000L
            } else durationHintMs
        }.getOrDefault(durationHintMs)

        val resolvedBitDepth = if (bitDepthHint > 0) bitDepthHint else 0
        decoder = MediaCodec.createDecoderByType(inputMime).apply {
            configure(inputFormat, null, null, 0)
            start()
        }

        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        var accumulator = PcmSpectrumAccumulator(
            sampleRate = sampleRate,
            channels = channels,
            sourceBitDepth = resolvedBitDepth,
            estimatedDurationMs = durationMs,
            fftSize = if (sampleRate >= 88_200) 4096 else 2048,
            decoderName = "MediaCodec",
        )

        val info = MediaCodec.BufferInfo()
        var extractorDone = false
        var decoderDone = false
        var decodedFrames = 0L
        var lastReportNs = 0L
        val estimatedFrames = if (durationMs > 0L) (durationMs * sampleRate / 1000L).coerceAtLeast(1L) else 0L
        val startNs = System.nanoTime()

        while (!decoderDone) {
            ctx.ensureActive()
            if (System.nanoTime() - startNs > ANDROID_SPECTRUM_TIMEOUT_MS * 1_000_000L) return@withContext null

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
                    val newSr = if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                    } else sampleRate
                    val newCh = if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                    } else channels
                    if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                    if ((newSr != sampleRate || newCh != channels) && decodedFrames == 0L) {
                        sampleRate = newSr
                        channels = newCh
                        accumulator = PcmSpectrumAccumulator(
                            sampleRate = sampleRate,
                            channels = channels,
                            sourceBitDepth = resolvedBitDepth,
                            estimatedDurationMs = durationMs,
                            fftSize = if (sampleRate >= 88_200) 4096 else 2048,
                            decoderName = "MediaCodec",
                        )
                    }
                }

                outIdx >= 0 -> {
                    val outBuf = decoder.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val slice = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN)
                        when (pcmEncoding) {
                            AudioFormat.ENCODING_PCM_FLOAT -> {
                                val fb = slice.asFloatBuffer()
                                val count = fb.remaining()
                                val arr = FloatArray(count)
                                fb.get(arr)
                                val frames = count / channels
                                if (frames > 0) {
                                    accumulator.acceptFloat32(arr, frames)
                                    decodedFrames += frames
                                }
                            }
                            AudioFormat.ENCODING_PCM_32BIT -> {
                                val ib = slice.asIntBuffer()
                                val count = ib.remaining()
                                val arr = IntArray(count)
                                ib.get(arr)
                                val frames = count / channels
                                if (frames > 0) {
                                    accumulator.acceptInt32(arr, frames)
                                    decodedFrames += frames
                                }
                            }
                            else -> {
                                val sb = slice.asShortBuffer()
                                val count = sb.remaining()
                                val arr = ShortArray(count)
                                sb.get(arr)
                                val frames = count / channels
                                if (frames > 0) {
                                    accumulator.acceptInt16(arr, frames)
                                    decodedFrames += frames
                                }
                            }
                        }
                        val now = System.nanoTime()
                        if (now - lastReportNs > 80_000_000L) {
                            lastReportNs = now
                            val frac = if (estimatedFrames > 0L) {
                                (decodedFrames.toFloat() / estimatedFrames).coerceIn(0f, 0.99f)
                            } else 0.5f
                            onProgress(AudioSpectrumProgress(frac, decodedFrames.toFloat() / sampleRate, "MediaCodec"))
                        }
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        decoderDone = true
                    }
                }
            }
        }
        onProgress(AudioSpectrumProgress(1f, decodedFrames.toFloat() / sampleRate, "MediaCodec"))
        accumulator.finish()
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException) throw t
        null
    } finally {
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        runCatching { extractor.release() }
    }
}
