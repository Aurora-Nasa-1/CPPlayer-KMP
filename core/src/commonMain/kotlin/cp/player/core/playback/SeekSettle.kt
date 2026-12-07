package cp.player.core.playback

import kotlin.math.abs

/**
 * 乐观 seek 的落定判定：超时、离开起始位置后进入目标容差（[TOLERANCE_MS]）即算追上。
 * 额外检查「引擎位置是否仍等于起始位置」以防止小幅 seek（< 容差）被误判立即落定而回弹闪烁；
 * 流媒体装载/缓冲期使用 [LOADING_TIMEOUT_MS] 宽限上限，避免首包未到前过早放弃乐观值。
 */
internal object SeekSettle {

    const val TOLERANCE_MS = 250L
    const val TIMEOUT_MS = 800L
    /** 引擎处于装载/缓冲时的宽限上限。 */
    const val LOADING_TIMEOUT_MS = 4_000L

    /**
     * @param enginePositionMs 引擎当前上报的位置。
     * @param targetMs seek 的目标位置。
     * @param fromPositionMs seek 发起时 UI 显示的位置。
     * @param elapsedMs 距 seek 发起已过的毫秒数。
     * @param engineLoading 引擎是否仍在装载/缓冲（流媒体首包未到）。为 true 时用
     *   [LOADING_TIMEOUT_MS] 宽限，避免首包还没到就把乐观值判死。
     */
    fun isSettled(
        enginePositionMs: Long,
        targetMs: Long,
        fromPositionMs: Long,
        elapsedMs: Long,
        engineLoading: Boolean = false,
    ): Boolean {
        if (elapsedMs > if (engineLoading) LOADING_TIMEOUT_MS else TIMEOUT_MS) return true
        // 引擎还没离开 seek 前的位置 —— seek 尚未生效，绝不能判定为落定。
        if (enginePositionMs == fromPositionMs) return false
        return abs(enginePositionMs - targetMs) <= TOLERANCE_MS
    }
}
