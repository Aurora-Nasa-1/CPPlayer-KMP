package cp.player.core.lyrics

import cp.player.core.util.PlatformContext

/**
 * 原曲的短时能量包络（用于定位真实歌唱结束点、裁掉尾随留白）。
 *
 * @property frameMs 每帧时长（毫秒）
 * @property rms 每帧的归一化 RMS（0..1，已做高频预加重以压低贝斯/鼓点）
 * @property durationMs 已解码音频总时长
 */
data class AudioEnergyEnvelope(
    val frameMs: Int,
    val rms: FloatArray,
    val durationMs: Long,
) {
    val frameCount: Int get() = rms.size

    fun frameStartMs(index: Int): Long = index.toLong() * frameMs

    fun frameEndMs(index: Int): Long = (index + 1).toLong() * frameMs

    fun frameIndexAt(timeMs: Long): Int {
        if (frameMs <= 0 || rms.isEmpty()) return 0
        return (timeMs / frameMs).toInt().coerceIn(0, rms.lastIndex)
    }
}

/**
 * 逐样本累积 PCM，输出固定帧长的 RMS 包络。
 *
 * 采样前先做一阶高通（预加重）以突出人声/辅音能量、削弱低频伴奏，
 * 帧内按能量均方根归一化到 0..1；不足一帧的尾部按实际样本数折算。
 */
internal class PcmEnergyAccumulator(
    sampleRate: Int,
    private val frameMs: Int = DEFAULT_FRAME_MS,
) {
    companion object {
        const val DEFAULT_FRAME_MS = 50
        private const val HIGH_PASS_COEFF = 0.95f
        private const val PEAK_LEVEL = 32768f
    }

    private val samplesPerFrame: Int = ((sampleRate.coerceAtLeast(1).toLong() * frameMs) / 1000L)
        .toInt()
        .coerceAtLeast(1)
    private val frames = ArrayList<Float>(1024)
    private var frameSamples = 0
    private var frameSumSquares = 0.0
    private var previousRaw = 0f
    private var highPassState = 0f

    fun accept(samples: ShortArray, count: Int) {
        val limit = count.coerceAtMost(samples.size)
        for (i in 0 until limit) {
            acceptNormalized(samples[i].toFloat() / PEAK_LEVEL)
        }
    }

    fun acceptNormalized(rawSample: Float) {
        val filtered = HIGH_PASS_COEFF * (highPassState + rawSample - previousRaw)
        previousRaw = rawSample
        highPassState = filtered
        frameSumSquares += (filtered * filtered).toDouble()
        frameSamples++
        if (frameSamples >= samplesPerFrame) flushFrame()
    }

    private fun flushFrame() {
        if (frameSamples <= 0) return
        val rms = kotlin.math.sqrt(frameSumSquares / frameSamples).toFloat()
        frames += rms.coerceIn(0f, 1f)
        frameSamples = 0
        frameSumSquares = 0.0
    }

    fun finish(): AudioEnergyEnvelope {
        flushFrame()
        return AudioEnergyEnvelope(
            frameMs = frameMs,
            rms = frames.toFloatArray(),
            durationMs = frames.size.toLong() * frameMs,
        )
    }
}

/**
 * 从本地音频文件解码并提取能量包络；无法解码时返回 `null`（调用方回退到纯算法保守截断）。
 */
internal expect suspend fun extractAudioEnergyEnvelope(
    context: PlatformContext,
    sourcePath: String,
    tempDir: String,
): AudioEnergyEnvelope?
