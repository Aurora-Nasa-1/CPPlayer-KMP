package cp.player.core.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import cp.player.core.playback.dsp.CpDspChain
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/**
 * Android Media3 / ExoPlayer 实时软件 DSP 音频处理器。
 *
 * 将跨平台 [AudioEffectConfig] 委派给 [CpDspChain] 在 PCM 域执行，支持 16-bit PCM 与
 * 32-bit Float PCM（1~2 声道）。当所有音效关闭时直接零转换透传，保留原生音质并避免重采样。
 */
@UnstableApi
internal class Media3AudioEffectProcessor : AudioProcessor {

    private val configRef = AtomicReference(AudioEffectConfig.OFF)
    @Volatile private var listeningVolume = 1f
    @Volatile private var fadeGain = 1f

    private var pendingFormat = AudioProcessor.AudioFormat.NOT_SET
    private var inputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var outputAudioFormat = AudioProcessor.AudioFormat.NOT_SET

    private var chain: CpDspChain? = null
    private var tempFloatBuffer = FloatArray(0)
    private var reusableOutputBuffer: ByteBuffer? = null
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false

    fun setConfig(config: AudioEffectConfig) {
        configRef.set(config)
        chain?.setConfig(config)
    }

    fun setListeningVolume(volumeLinear: Float, fadeGain: Float = this.fadeGain) {
        val safeVol = if (volumeLinear.isFinite()) volumeLinear.coerceIn(0f, 1f) else 1f
        val safeFade = if (fadeGain.isFinite()) fadeGain.coerceIn(0f, 1f) else 1f
        listeningVolume = safeVol
        this.fadeGain = safeFade
        chain?.setListeningVolume(safeVol, safeFade)
    }

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supportedEncoding = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        pendingFormat = if (supportedEncoding && inputAudioFormat.channelCount in 1..2) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
        return pendingFormat
    }

    override fun isActive(): Boolean = pendingFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val remaining = limit - position
        if (remaining <= 0) return

        val dsp = chain ?: return
        val latest = configRef.get()
        dsp.setConfig(latest)

        if (dsp.isBypassed()) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            outputBuffer = out
            return
        }

        val channels = inputAudioFormat.channelCount
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val sampleCount = remaining / bytesPerSample
        val frames = sampleCount / channels
        if (frames <= 0) return

        if (tempFloatBuffer.size < sampleCount) {
            tempFloatBuffer = FloatArray(sampleCount)
        }

        val readOrder = inputBuffer.order()
        inputBuffer.order(ByteOrder.nativeOrder())
        if (isFloat) {
            for (i in 0 until sampleCount) {
                tempFloatBuffer[i] = inputBuffer.getFloat(position + i * 4)
            }
        } else {
            for (i in 0 until sampleCount) {
                tempFloatBuffer[i] = inputBuffer.getShort(position + i * 2).toInt() / 32768f
            }
        }
        inputBuffer.order(readOrder)

        dsp.process(tempFloatBuffer, frames)

        val out = replaceOutputBuffer(remaining)
        if (isFloat) {
            for (i in 0 until sampleCount) {
                out.putFloat(tempFloatBuffer[i].coerceIn(-1f, 1f))
            }
        } else {
            for (i in 0 until sampleCount) {
                val clamped = tempFloatBuffer[i].coerceIn(-1f, 1f)
                val intSample = if (clamped < 0f) {
                    (clamped * 32768f).toInt()
                } else {
                    (clamped * 32767f).toInt()
                }
                out.putShort(intSample.toShort())
            }
        }
        out.flip()
        outputBuffer = out
        inputBuffer.position(limit)
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        val output = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return output
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER

    @Suppress("OVERRIDE_DEPRECATION")
    override fun flush() {
        applyPendingFormat()
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        chain?.reset()
    }

    override fun reset() {
        pendingFormat = AudioProcessor.AudioFormat.NOT_SET
        inputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
        outputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        chain = null
        reusableOutputBuffer = null
    }

    private fun applyPendingFormat() {
        val fmt = pendingFormat
        if (fmt == AudioProcessor.AudioFormat.NOT_SET) {
            inputAudioFormat = fmt
            outputAudioFormat = fmt
            chain = null
            return
        }
        if (fmt == inputAudioFormat && chain != null) return
        inputAudioFormat = fmt
        outputAudioFormat = fmt
        chain = CpDspChain(fmt.sampleRate, fmt.channelCount).apply {
            setConfig(configRef.get())
            setListeningVolume(listeningVolume, fadeGain)
        }
    }

    private fun replaceOutputBuffer(count: Int): ByteBuffer {
        val existing = reusableOutputBuffer
        return if (existing != null && existing.capacity() >= count) {
            existing.clear()
            existing.limit(count)
            existing
        } else {
            ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder()).also {
                reusableOutputBuffer = it
            }
        }
    }
}
