package cp.player.core.playback

import kotlin.math.sqrt

/**
 * 音量安全上限与设备切换平滑渐变控制器（纯逻辑，便于单元测试）。
 */
object VolumeSafetyController {

    /**
     * 按全局安全上限与当前设备档案上限夹紧目标音量。
     */
    fun clampVolume(
        requested: Float,
        globalMaxPercent: Int = AudioOutputSettings.MAX_SAFE_VOLUME_PERCENT,
        deviceMaxLimit: Float = 1.0f,
    ): Float {
        val safeReq = requested.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        val globalCap = (globalMaxPercent.coerceIn(
            AudioOutputSettings.MIN_SAFE_VOLUME_PERCENT,
            AudioOutputSettings.MAX_SAFE_VOLUME_PERCENT,
        ) / 100f)
        val deviceCap = deviceMaxLimit.takeIf { it.isFinite() }?.coerceIn(0.1f, 1f) ?: 1f
        return safeReq.coerceAtMost(minOf(globalCap, deviceCap))
    }

    /**
     * 计算设备切换 / 蓝牙唤醒前导保护时的平滑渐入系数（0..1，采用柔和的平方根缓动曲线）。
     *
     * @param elapsedMs 当前已过时间（ms）。
     * @param rampDurationMs 渐入总时长（ms）。
     */
    fun rampGainFactor(elapsedMs: Long, rampDurationMs: Long): Float {
        if (rampDurationMs <= 0L || elapsedMs >= rampDurationMs) return 1f
        if (elapsedMs <= 0L) return 0f
        val progress = (elapsedMs.toFloat() / rampDurationMs.toFloat()).coerceIn(0f, 1f)
        return sqrt(progress)
    }

    /**
     * 将延迟补偿偏移量（ms）安全应用到歌词/可视化时间戳上。
     *
     * 蓝牙 A2DP / 蓝牙音箱存在 100~300ms 的无线传输延迟，声音到达耳朵晚于解码时间；
     * 因此正值 [offsetMs] 会将歌词查表位置**延后**（`posMs - offsetMs`），使画面与人耳同步。
     */
    fun applyLyricLatencyOffset(positionMs: Long, offsetMs: Int): Long {
        val clamped = offsetMs.coerceIn(
            AudioOutputSettings.MIN_LYRIC_LATENCY_OFFSET_MS,
            AudioOutputSettings.MAX_LYRIC_LATENCY_OFFSET_MS,
        )
        return (positionMs - clamped).coerceAtLeast(0L)
    }
}
