package cp.player.core.recognition

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Android 录音采集器（基于 `AudioRecord`）。
 *
 * 采样参数对齐网易云听歌识曲要求：8kHz、16-bit、单声道 PCM。
 * 调用前需要宿主层先完成 `RECORD_AUDIO` 运行时权限申请。
 */
private class AndroidAudioRecorder : PlatformAudioRecorder {
    private val _amplitude = MutableStateFlow(0f)
    override val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    override val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val stopRequested = AtomicBoolean(false)

    override fun isSupported(): Boolean {
        val minBuffer = AudioRecord.getMinBufferSize(
            NeteaseAudioMatchClient.TARGET_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        return minBuffer > 0
    }

    @SuppressLint("MissingPermission")
    override suspend fun record(maxDurationMs: Long): Result<RecordedAudioClip> = withContext(Dispatchers.IO) {
        val sampleRate = NeteaseAudioMatchClient.TARGET_SAMPLE_RATE_HZ
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            return@withContext Result.failure(IllegalStateException("当前设备不支持 8kHz 单声道录音"))
        }

        stopRequested.set(false)
        _isRecording.value = true
        _amplitude.value = 0f

        var record: AudioRecord? = null
        try {
            val bufferSize = (minBuffer * 2).coerceAtLeast(2048)
            record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                return@withContext Result.failure(IllegalStateException("录音设备初始化失败，请检查麦克风权限"))
            }

            record.startRecording()
            val maxSamples = ((maxDurationMs.coerceIn(1_000L, 16_000L) / 1000.0) * sampleRate).toInt()
            val samples = ShortArray(maxSamples)
            var totalRead = 0
            val chunk = ShortArray(512)
            val deadline = System.currentTimeMillis() + maxDurationMs.coerceIn(1_000L, 16_000L)

            while (!stopRequested.get() && totalRead < maxSamples && System.currentTimeMillis() < deadline) {
                val toRead = minOf(chunk.size, maxSamples - totalRead)
                val read = record.read(chunk, 0, toRead)
                if (read > 0) {
                    chunk.copyInto(samples, destinationOffset = totalRead, startIndex = 0, endIndex = read)
                    totalRead += read
                    _amplitude.value = computeRmsAmplitude(chunk, read)
                }
            }

            val pcm = FloatArray(totalRead) { i ->
                (samples[i] / 32768f).coerceIn(-1f, 1f)
            }
            val durationSec = totalRead.toFloat() / sampleRate
            Result.success(
                RecordedAudioClip(
                    sampleRateHz = sampleRate,
                    pcmMono = pcm,
                    durationSec = durationSec,
                ),
            )
        } catch (e: SecurityException) {
            Result.failure(IllegalStateException("缺少麦克风录音权限（RECORD_AUDIO）", e))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching {
                record?.stop()
                record?.release()
            }
            _isRecording.value = false
            _amplitude.value = 0f
        }
    }

    override fun stop() {
        stopRequested.set(true)
    }

    private fun computeRmsAmplitude(samples: ShortArray, length: Int): Float {
        if (length <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until length) {
            val s = samples[i] / 32768.0
            sumSq += s * s
        }
        val rms = sqrt(sumSq / length).toFloat()
        return (rms * 3.5f).coerceIn(0f, 1f)
    }
}

actual fun createPlatformAudioRecorder(): PlatformAudioRecorder = AndroidAudioRecorder()
