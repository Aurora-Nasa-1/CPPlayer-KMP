package cp.player.core.spectrum

import cp.player.core.ai.locateFfmpegExecutable
import cp.player.core.ai.resolveJvmLocalFile
import cp.player.core.util.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

private const val DESKTOP_TIMEOUT_SECONDS = 90L

actual suspend fun analyzeAudioSpectrum(
    context: PlatformContext,
    sourcePath: String,
    durationHintMs: Long,
    sampleRateHint: Int,
    bitDepthHint: Int,
    onProgress: (AudioSpectrumProgress) -> Unit,
): AudioSpectrumAnalysis? = withContext(Dispatchers.IO) {
    val srcFile = resolveJvmLocalFile(sourcePath) ?: return@withContext null
    if (!srcFile.isFile || srcFile.length() <= 0L) return@withContext null

    val ffmpeg = locateFfmpegExecutable()
    if (ffmpeg != null) {
        val probed = probeWithFfmpegOrFfprobe(ffmpeg, srcFile)
        val sr = probed.sampleRate.takeIf { it > 0 } ?: sampleRateHint.takeIf { it > 0 } ?: 44_100
        val ch = probed.channels.takeIf { it in 1..2 } ?: 2
        val bd = probed.bitDepth.takeIf { it > 0 } ?: bitDepthHint.coerceAtLeast(0)
        val dur = probed.durationMs.takeIf { it > 0L } ?: durationHintMs.coerceAtLeast(0L)
        val result = decodeWithFfmpegS32(
            ffmpeg = ffmpeg,
            srcFile = srcFile,
            sampleRate = sr,
            channels = ch,
            bitDepth = bd,
            durationMs = dur,
            onProgress = onProgress,
        )
        if (result != null) return@withContext result
    }

    // 零依赖纯 Kotlin WAV PCM 回退（16 / 24 / 32-bit）
    decodeWavPcm(srcFile, durationHintMs, bitDepthHint, onProgress)
}

private data class ProbeInfo(
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val bitDepth: Int = 0,
    val durationMs: Long = 0L,
)

private fun probeWithFfmpegOrFfprobe(ffmpeg: String, srcFile: File): ProbeInfo {
    val ffprobe = ffmpeg.replace(Regex("ffmpeg(\\.exe)?$", RegexOption.IGNORE_CASE)) { m ->
        if (m.groupValues[1].isNotEmpty()) "ffprobe.exe" else "ffprobe"
    }
    if (ffprobe != ffmpeg) {
        val parsed = runCatching {
            val p = ProcessBuilder(
                ffprobe,
                "-v", "error",
                "-select_streams", "a:0",
                "-show_entries", "stream=sample_rate,channels,bits_per_raw_sample,bits_per_sample,duration:format=duration",
                "-of", "default=noprint_wrappers=1",
                srcFile.absolutePath,
            ).redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText()
            p.waitFor(8L, TimeUnit.SECONDS)
            if (p.exitValue() == 0) parseFfprobeOutput(text) else null
        }.getOrNull()
        if (parsed != null && parsed.sampleRate > 0) return parsed
    }

    // 回退：从 ffmpeg -i 的信息输出解析采样率、声道与时长
    return runCatching {
        val p = ProcessBuilder(ffmpeg, "-nostdin", "-hide_banner", "-i", srcFile.absolutePath)
            .redirectErrorStream(true)
            .start()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor(8L, TimeUnit.SECONDS)
        parseFfmpegBanner(text)
    }.getOrDefault(ProbeInfo())
}

private fun parseFfprobeOutput(text: String): ProbeInfo {
    var sr = 0
    var ch = 0
    var bd = 0
    var durMs = 0L
    text.lineSequence().forEach { line ->
        val idx = line.indexOf('=')
        if (idx <= 0) return@forEach
        val key = line.substring(0, idx).trim()
        val value = line.substring(idx + 1).trim()
        when (key) {
            "sample_rate" -> value.toIntOrNull()?.let { sr = it }
            "channels" -> value.toIntOrNull()?.let { ch = it }
            "bits_per_raw_sample", "bits_per_sample" -> value.toIntOrNull()?.takeIf { it > bd }?.let { bd = it }
            "duration" -> value.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { durMs = (it * 1000.0).toLong() }
        }
    }
    return ProbeInfo(sampleRate = sr, channels = ch, bitDepth = bd, durationMs = durMs)
}

private fun parseFfmpegBanner(text: String): ProbeInfo {
    val durMatch = Regex("""Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)""").find(text)
    val durationMs = durMatch?.let { m ->
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLongOrNull() ?: 0L
        val sec = m.groupValues[3].toDoubleOrNull() ?: 0.0
        ((h * 3600L + min * 60L) * 1000L + (sec * 1000.0).toLong())
    } ?: 0L
    val audioLine = text.lineSequence().firstOrNull { it.contains("Audio:") }.orEmpty()
    val sr = Regex("""(\d+)\s*Hz""").find(audioLine)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val ch = when {
        audioLine.contains("mono", ignoreCase = true) -> 1
        audioLine.contains("stereo", ignoreCase = true) -> 2
        else -> 2
    }
    val bd = Regex("""s(\d{2})""").find(audioLine)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return ProbeInfo(sampleRate = sr, channels = ch, bitDepth = bd, durationMs = durationMs)
}

private suspend fun decodeWithFfmpegS32(
    ffmpeg: String,
    srcFile: File,
    sampleRate: Int,
    channels: Int,
    bitDepth: Int,
    durationMs: Long,
    onProgress: (AudioSpectrumProgress) -> Unit,
): AudioSpectrumAnalysis? {
    val process = runCatching {
        ProcessBuilder(
            ffmpeg,
            "-v", "error",
            "-nostdin",
            "-i", srcFile.absolutePath,
            "-vn",
            "-ac", channels.toString(),
            "-ar", sampleRate.toString(),
            "-f", "s32le",
            "-",
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    }.getOrNull() ?: return null

    val fftSize = if (sampleRate >= 88_200) 4096 else 2048
    val accumulator = PcmSpectrumAccumulator(
        sampleRate = sampleRate,
        channels = channels,
        sourceBitDepth = bitDepth,
        estimatedDurationMs = durationMs,
        fftSize = fftSize,
        decoderName = "FFmpeg",
    )

    val bytesPerFrame = channels * 4
    val byteBuf = ByteArray(64 * 1024)
    val intBuf = IntArray(byteBuf.size / 4)
    var carry = 0
    var decodedFrames = 0L
    val estimatedFrames = if (durationMs > 0L) (durationMs * sampleRate / 1000L).coerceAtLeast(1L) else 0L
    var lastReportNs = 0L
    val ctx = currentCoroutineContext()

    try {
        process.inputStream.use { input ->
            while (true) {
                ctx.ensureActive()
                val n = input.read(byteBuf, carry, byteBuf.size - carry)
                if (n <= 0) break
                val total = carry + n
                val completeFrames = total / bytesPerFrame
                val consumed = completeFrames * bytesPerFrame
                var intCount = 0
                var offset = 0
                while (offset < consumed) {
                    val b0 = byteBuf[offset].toInt() and 0xFF
                    val b1 = byteBuf[offset + 1].toInt() and 0xFF
                    val b2 = byteBuf[offset + 2].toInt() and 0xFF
                    val b3 = byteBuf[offset + 3].toInt() and 0xFF
                    intBuf[intCount++] = (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
                    offset += 4
                }
                if (completeFrames > 0) {
                    accumulator.acceptInt32(intBuf, completeFrames)
                    decodedFrames += completeFrames
                    val now = System.nanoTime()
                    if (now - lastReportNs > 80_000_000L) {
                        lastReportNs = now
                        val sec = decodedFrames.toFloat() / sampleRate
                        val frac = if (estimatedFrames > 0L) {
                            (decodedFrames.toFloat() / estimatedFrames).coerceIn(0f, 0.99f)
                        } else 0.5f
                        onProgress(AudioSpectrumProgress(frac, sec, "FFmpeg"))
                    }
                }
                carry = total - consumed
                if (carry > 0) {
                    System.arraycopy(byteBuf, consumed, byteBuf, 0, carry)
                }
            }
        }
        val finished = process.waitFor(DESKTOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return null
        }
        if (process.exitValue() != 0) return null
        onProgress(AudioSpectrumProgress(1f, decodedFrames.toFloat() / sampleRate, "FFmpeg"))
        return accumulator.finish()
    } catch (t: Throwable) {
        process.destroyForcibly()
        if (t is kotlinx.coroutines.CancellationException) throw t
        return null
    }
}

private suspend fun decodeWavPcm(
    srcFile: File,
    durationHintMs: Long,
    bitDepthHint: Int,
    onProgress: (AudioSpectrumProgress) -> Unit,
): AudioSpectrumAnalysis? {
    val ctx = currentCoroutineContext()
    return runCatching {
        BufferedInputStream(FileInputStream(srcFile), 64 * 1024).use { input ->
            val riff = ByteArray(12)
            if (input.readFully(riff) != 12) return@use null
            if (String(riff, 0, 4) != "RIFF" || String(riff, 8, 4) != "WAVE") return@use null

            var audioFormat = 0
            var channels = 0
            var sampleRate = 0
            var bitsPerSample = 0
            var dataSize = 0L
            val chunkHeader = ByteArray(8)

            while (input.readFully(chunkHeader) == 8) {
                val id = String(chunkHeader, 0, 4)
                val size = readUInt32LE(chunkHeader, 4)
                if (id == "fmt ") {
                    val fmt = ByteArray(size.toInt().coerceAtLeast(16))
                    if (input.readFully(fmt) != fmt.size) return@use null
                    audioFormat = readUInt16LE(fmt, 0)
                    channels = readUInt16LE(fmt, 2)
                    sampleRate = readUInt32LE(fmt, 4).toInt()
                    bitsPerSample = readUInt16LE(fmt, 14)
                    if (size % 2L == 1L) input.skipFullyCompat(1)
                } else if (id == "data") {
                    dataSize = size
                    break
                } else {
                    input.skipFullyCompat(size + (size % 2L))
                }
            }

            if (channels !in 1..2 || sampleRate <= 0 || dataSize <= 0L) return@use null
            val bytesPerSample = bitsPerSample / 8
            if (bytesPerSample !in setOf(2, 3, 4)) return@use null
            val isFloat = audioFormat == 3 && bitsPerSample == 32
            val isPcm = audioFormat == 1 || (audioFormat == 0xFFFE && !isFloat)
            if (!isFloat && !isPcm) return@use null

            val totalFrames = dataSize / (channels * bytesPerSample)
            val estDur = if (sampleRate > 0) totalFrames * 1000L / sampleRate else durationHintMs
            val acc = PcmSpectrumAccumulator(
                sampleRate = sampleRate,
                channels = channels,
                sourceBitDepth = bitsPerSample.takeIf { it > 0 } ?: bitDepthHint,
                estimatedDurationMs = estDur,
                fftSize = if (sampleRate >= 88_200) 4096 else 2048,
                decoderName = "WAV PCM",
            )

            val frameSize = channels * bytesPerSample
            val buf = ByteArray(frameSize * 2048)
            val intBuf = IntArray(2048 * channels)
            val floatBuf = FloatArray(2048 * channels)
            var remaining = dataSize
            var readFrames = 0L

            while (remaining > 0L) {
                ctx.ensureActive()
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val aligned = (toRead / frameSize) * frameSize
                if (aligned <= 0) break
                val got = input.read(buf, 0, aligned)
                if (got <= 0) break
                val frames = got / frameSize
                val totalSamples = frames * channels
                if (isFloat) {
                    var off = 0
                    for (i in 0 until totalSamples) {
                        val bits = (buf[off].toInt() and 0xFF) or
                            ((buf[off + 1].toInt() and 0xFF) shl 8) or
                            ((buf[off + 2].toInt() and 0xFF) shl 16) or
                            ((buf[off + 3].toInt() and 0xFF) shl 24)
                        floatBuf[i] = Float.fromBits(bits)
                        off += 4
                    }
                    acc.acceptFloat32(floatBuf, frames)
                } else {
                    var off = 0
                    for (i in 0 until totalSamples) {
                        intBuf[i] = when (bytesPerSample) {
                            2 -> {
                                val s = ((buf[off + 1].toInt()) shl 8) or (buf[off].toInt() and 0xFF)
                                s shl 16
                            }
                            3 -> {
                                val v = (buf[off].toInt() and 0xFF) or
                                    ((buf[off + 1].toInt() and 0xFF) shl 8) or
                                    ((buf[off + 2].toInt()) shl 16)
                                v shl 8
                            }
                            else -> {
                                (buf[off].toInt() and 0xFF) or
                                    ((buf[off + 1].toInt() and 0xFF) shl 8) or
                                    ((buf[off + 2].toInt() and 0xFF) shl 16) or
                                    ((buf[off + 3].toInt()) shl 24)
                            }
                        }
                        off += bytesPerSample
                    }
                    acc.acceptInt32(intBuf, frames)
                }
                remaining -= got
                readFrames += frames
                if (totalFrames > 0L) {
                    onProgress(
                        AudioSpectrumProgress(
                            fraction = (readFrames.toFloat() / totalFrames).coerceIn(0f, 0.99f),
                            decodedSeconds = readFrames.toFloat() / sampleRate,
                            message = "WAV PCM",
                        ),
                    )
                }
            }
            onProgress(AudioSpectrumProgress(1f, readFrames.toFloat() / sampleRate, "WAV PCM"))
            acc.finish()
        }
    }.getOrNull()
}

private fun BufferedInputStream.readFully(target: ByteArray): Int {
    var filled = 0
    while (filled < target.size) {
        val n = read(target, filled, target.size - filled)
        if (n <= 0) break
        filled += n
    }
    return filled
}

private fun BufferedInputStream.skipFullyCompat(count: Long) {
    var remain = count
    while (remain > 0L) {
        val skipped = skip(remain)
        if (skipped <= 0L) {
            if (read() < 0) break
            remain--
        } else {
            remain -= skipped
        }
    }
}

private fun readUInt16LE(b: ByteArray, off: Int): Int =
    (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

private fun readUInt32LE(b: ByteArray, off: Int): Long =
    (b[off].toLong() and 0xFFL) or
        ((b[off + 1].toLong() and 0xFFL) shl 8) or
        ((b[off + 2].toLong() and 0xFFL) shl 16) or
        ((b[off + 3].toLong() and 0xFFL) shl 24)
