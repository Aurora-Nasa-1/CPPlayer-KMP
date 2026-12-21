package cp.player.core.spectrum

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 实时双采样点 FFT 频谱快照（由底层音频引擎采集）：
 * - `sourceBinsDb`: 重采样前（真实源采样率）的频谱幅值（dBFS）
 * - `outputBinsDb`: 重采样后（输出采样率）的频谱幅值（dBFS）
 *
 * 两个数组已映射到同一频率轴 `[minHz..displayMaxHz]`，可直接叠加对比。
 */
@Serializable
data class RealtimeSpectrumSnapshot(
    @SerialName("source_sample_rate_hz")
    val sourceSampleRateHz: Int = 0,
    @SerialName("output_sample_rate_hz")
    val outputSampleRateHz: Int = 0,
    @SerialName("bit_depth")
    val bitDepth: Int = 0,
    @SerialName("channels")
    val channels: Int = 0,
    @SerialName("is_resampling")
    val isResampling: Boolean = false,
    @SerialName("display_max_hz")
    val displayMaxHz: Float = 22_050f,
    @SerialName("source_nyquist_hz")
    val sourceNyquistHz: Float = 22_050f,
    @SerialName("output_nyquist_hz")
    val outputNyquistHz: Float = 22_050f,
    @SerialName("source_peak_db")
    val sourcePeakDb: Float = -110f,
    @SerialName("source_rms_db")
    val sourceRmsDb: Float = -110f,
    @SerialName("output_peak_db")
    val outputPeakDb: Float = -110f,
    @SerialName("output_rms_db")
    val outputRmsDb: Float = -110f,
    @SerialName("source_cutoff_hz")
    val sourceCutoffHz: Float = 0f,
    @SerialName("output_cutoff_hz")
    val outputCutoffHz: Float = 0f,
    @SerialName("source_bins_db")
    val sourceBinsDb: FloatArray = FloatArray(0),
    @SerialName("output_bins_db")
    val outputBinsDb: FloatArray = FloatArray(0),
    @SerialName("pre_dsp_bins_db")
    val preDspBinsDb: FloatArray = FloatArray(0),
    @SerialName("final_bins_db")
    val finalBinsDb: FloatArray = FloatArray(0),
    @SerialName("final_peak_db")
    val finalPeakDb: Float = -110f,
    @SerialName("final_rms_db")
    val finalRmsDb: Float = -110f,
    @SerialName("final_cutoff_hz")
    val finalCutoffHz: Float = 0f,
    @SerialName("fft_size")
    val fftSize: Int = 2048,
    @SerialName("log_scale")
    val logScale: Boolean = true,
    @SerialName("active")
    val active: Boolean = false,
    @SerialName("resampler_algo")
    val resamplerAlgo: Int = 0,
)

private val realtimeSpectrumJson = Json { ignoreUnknownKeys = true }

fun parseRealtimeSpectrumJson(raw: String?): RealtimeSpectrumSnapshot? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        realtimeSpectrumJson.decodeFromString<RealtimeSpectrumSnapshot>(raw)
    }.getOrNull()
}

/**
 * 读取当前音频引擎的实时双通道 FFT 频谱快照。
 * 若当前后端不支持或底层原生库版本过旧，返回 `null`（不会崩溃）。
 */
expect fun fetchRealtimeSpectrumSnapshot(
    logScale: Boolean = true,
    binCount: Int = 128,
    minHz: Float = 0f,
    maxHz: Float = 0f,
): RealtimeSpectrumSnapshot?
