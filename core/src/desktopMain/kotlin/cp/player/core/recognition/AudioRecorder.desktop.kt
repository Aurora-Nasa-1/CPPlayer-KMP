package cp.player.core.recognition

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import kotlin.math.sqrt

/**
 * 桌面端录音采集器（基于 `javax.sound.sampled.TargetDataLine`）。
 *
 * 采样参数对齐网易云听歌识曲要求：8kHz、16-bit、单声道、有符号小端 PCM。
 */
private class DesktopAudioRecorder : PlatformAudioRecorder {
    private val _amplitude = MutableStateFlow(0f)
    override val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    override val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val stopRequested = AtomicBoolean(false)

    private val targetFormat = AudioFormat(
        NeteaseAudioMatchClient.TARGET_SAMPLE_RATE_HZ.toFloat(),
        16,
        1,
        true,
        false,
    )

    override fun isSupported(): Boolean {
        val info = DataLine.Info(TargetDataLine::class.java, targetFormat)
        return runCatching { AudioSystem.isLineSupported(info) }.getOrDefault(false)
    }

    override suspend fun record(maxDurationMs: Long): Result<RecordedAudioClip> = withContext(Dispatchers.IO) {
        if (!isSupported()) {
            return@withContext Result.failure(IllegalStateException("未检测到可用的 8kHz 单声道麦克风设备"))
        }
        stopRequested.set(false)
        _isRecording.value = true
        _amplitude.value = 0f

        var line: TargetDataLine? = null
        try {
            val info = DataLine.Info(TargetDataLine::class.java, targetFormat)
            line = AudioSystem.getLine(info) as TargetDataLine
            line.open(targetFormat)
            line.start()

            val buffer = ByteArray(1024)
            val output = ByteArrayOutputStream()
            val deadline = System.currentTimeMillis() + maxDurationMs.coerceIn(1_000L, 16_000L)

            while (!stopRequested.get() && System.currentTimeMillis() < deadline) {
                val read = line.read(buffer, 0, buffer.size)
                if (read > 0) {
                    output.write(buffer, 0, read)
                    _amplitude.value = computeRmsAmplitude(buffer, read)
                }
            }

            val bytes = output.toByteArray()
            val sampleCount = bytes.size / 2
            val pcm = FloatArray(sampleCount) { i ->
                val lo = bytes[i * 2].toInt() and 0xFF
                val hi = bytes[i * 2 + 1].toInt()
                val sample = (hi shl 8) or lo
                (sample / 32768f).coerceIn(-1f, 1f)
            }
            val durationSec = sampleCount.toFloat() / NeteaseAudioMatchClient.TARGET_SAMPLE_RATE_HZ
            Result.success(
                RecordedAudioClip(
                    sampleRateHz = NeteaseAudioMatchClient.TARGET_SAMPLE_RATE_HZ,
                    pcmMono = pcm,
                    durationSec = durationSec,
                ),
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching {
                line?.stop()
                line?.close()
            }
            _isRecording.value = false
            _amplitude.value = 0f
        }
    }

    override fun stop() {
        stopRequested.set(true)
    }

    private fun computeRmsAmplitude(bytes: ByteArray, length: Int): Float {
        val sampleCount = length / 2
        if (sampleCount <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until sampleCount) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            val sample = ((hi shl 8) or lo) / 32768.0
            sumSq += sample * sample
        }
        val rms = sqrt(sumSq / sampleCount).toFloat()
        return (rms * 3.5f).coerceIn(0f, 1f)
    }
}

actual fun createPlatformAudioRecorder(): PlatformAudioRecorder = DesktopAudioRecorder()
