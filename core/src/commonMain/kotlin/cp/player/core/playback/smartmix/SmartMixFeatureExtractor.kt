package cp.player.core.playback.smartmix

import cp.player.core.util.PlatformContext

/**
 * 从本地音频文件解码并提取智能混音特征画像（BPM / 能量 / 情绪效价 / 前尾奏切入点）。
 * 无法解码或无本地文件时返回 `null`，调用方回退到 [SmartMixMetadataEstimator]。
 */
internal expect suspend fun extractSmartMixProfile(
    context: PlatformContext,
    mediaId: String,
    sourcePath: String,
    durationMsHint: Long,
    tempDir: String,
): TrackAudioProfile?
