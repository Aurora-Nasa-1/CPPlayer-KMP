package cp.player.core.spectrum

import cp.player.core.util.PlatformContext

/**
 * 解码本地音频文件并执行完整的频谱 + 信号质量分析（保留原采样率与立体声通道）。
 *
 * 返回 null 表示路径不可读、解码器不支持或分析失败。
 */
expect suspend fun analyzeAudioSpectrum(
    context: PlatformContext,
    sourcePath: String,
    durationHintMs: Long = 0L,
    sampleRateHint: Int = 0,
    bitDepthHint: Int = 0,
    onProgress: (AudioSpectrumProgress) -> Unit = {},
): AudioSpectrumAnalysis?
