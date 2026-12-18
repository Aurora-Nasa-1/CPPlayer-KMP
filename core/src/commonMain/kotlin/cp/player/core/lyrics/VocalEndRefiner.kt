package cp.player.core.lyrics

import cp.player.core.playback.SyncedLyricLine
import kotlin.math.max

/**
 * 基于原曲能量包络的歌唱结束点校直器。
 *
 * 只处理 [LongLineAnomaly] 标记出的异常长时间行：
 * 在「行首 → 合成字末」窗口内从后往前找最后一段有效能量，若其后存在明显静音留白，
 * 就把该行的实际歌唱结束点收口到能量消失处（保留短暂余韵 hangover）。
 *
 * 不扩展、不移动行首；找不到可信收口点时返回空，绝不把整行裁没。
 */
object VocalEndRefiner {

    /** 能量消失后的余韵保留（毫秒）。 */
    private const val HANGOVER_MS = 120L

    /** 至少要能裁掉的空白长度，短于此视为无意义抖动。 */
    private const val MIN_TRIMMABLE_TAIL_MS = 220L

    /** 收口后剩余的最短歌唱时长。 */
    private const val MIN_REFINED_SING_MS = 450L

    /**
     * 为异常行计算收口后的绝对结束点（毫秒）。
     *
     * @return 行下标 → 校直后的结束点；无需调整的行不出现在结果里
     */
    fun refineLineEnds(
        synthesizedLines: List<SyncedLyricLine>,
        anomalies: List<LongLineAnomaly>,
        envelope: AudioEnergyEnvelope,
    ): Map<Int, Long> {
        if (anomalies.isEmpty() || envelope.frameCount == 0 || envelope.frameMs <= 0) return emptyMap()
        val out = LinkedHashMap<Int, Long>()
        for (anomaly in anomalies) {
            val line = synthesizedLines.getOrNull(anomaly.lineIndex) ?: continue
            val words = line.words
            if (words.isEmpty()) continue
            val currentEnd = words.last().endTime
            val refined = refineEnd(line.time, currentEnd, envelope) ?: continue
            if (currentEnd - refined >= MIN_TRIMMABLE_TAIL_MS) {
                out[anomaly.lineIndex] = refined
            }
        }
        return out
    }

    /**
     * 在 `[lineStartMs, currentEndMs]` 内定位最后一段有效能量并返回校直结束点。
     *
     * @return 无需收口或证据不足时返回 `null`
     */
    fun refineEnd(
        lineStartMs: Long,
        currentEndMs: Long,
        envelope: AudioEnergyEnvelope,
    ): Long? {
        val frameMs = envelope.frameMs
        if (frameMs <= 0 || envelope.frameCount == 0 || currentEndMs <= lineStartMs) return null
        val searchStartMs = lineStartMs + MIN_REFINED_SING_MS
        val searchEndMs = currentEndMs.coerceAtMost(envelope.durationMs)
        if (searchEndMs - searchStartMs < MIN_TRIMMABLE_TAIL_MS) return null

        val startFrame = envelope.frameIndexAt(searchStartMs)
        val endFrame = envelope.frameIndexAt(searchEndMs - 1L)
        if (endFrame <= startFrame) return null
        val length = endFrame - startFrame + 1

        // 3 帧滑动平均，避免瞬时毛刺被当成有效人声。
        val smoothed = FloatArray(length)
        for (i in 0 until length) {
            val from = max(0, i - 1)
            val to = (i + 1).coerceAtMost(length - 1)
            var sum = 0f
            var count = 0
            for (k in from..to) {
                sum += envelope.rms[startFrame + k]
                count++
            }
            smoothed[i] = sum / count
        }

        val sorted = smoothed.copyOf()
        sorted.sort()
        val floor = sorted[(sorted.size * 0.25f).toInt().coerceIn(0, sorted.lastIndex)]
        val peak = sorted[(sorted.size * 0.92f).toInt().coerceIn(0, sorted.lastIndex)]
        if (peak < 0.004f) return null
        val threshold = max(max(floor * 2.2f, peak * 0.09f), 0.002f)

        var lastActive = -1
        var index = length - 1
        while (index >= 0) {
            if (smoothed[index] >= threshold) {
                val previousActive = index > 0 && smoothed[index - 1] >= threshold
                val isTailFrame = index == length - 1
                if (previousActive || isTailFrame) {
                    lastActive = index
                    break
                }
            }
            index--
        }
        if (lastActive < 0) return null

        val activeEndMs = envelope.frameEndMs(startFrame + lastActive)
        val refined = (activeEndMs + HANGOVER_MS).coerceAtMost(currentEndMs)
        if (refined < lineStartMs + MIN_REFINED_SING_MS) return null
        return refined
    }
}
