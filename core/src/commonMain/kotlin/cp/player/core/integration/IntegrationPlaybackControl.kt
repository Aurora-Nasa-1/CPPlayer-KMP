package cp.player.core.integration

import cp.player.core.playback.RepeatMode

/**
 * 对外播控的**收窄**接口。
 *
 * ### 为什么不直接暴露 `PlaybackController`
 * 1. `PlaybackController` 的方法集是**按播放器内部需要**长出来的（seek、切 provider、
 *    队列增删改……）。直接暴露等于让「对外能做什么」被上游接口的形状决定，
 *    而且每加一个内部方法就静默多出一项对外能力。
 * 2. 它有 suspend / 非 suspend 混用与 god class 问题（见 `docs/dev/ARCHITECTURE.md`），
 *    直接暴露会把这些坏味道外溢成**对外契约**，之后就再也改不动了。
 *
 * 收窄之后，「对外有哪些写操作」是一个可以在测试里逐条钉住的短清单 ——
 * [PlaybackAction.SUPPORTED] 与本接口的方法一一对应。
 *
 * ### 线程约定
 * 实现**可以假定**自己被调用在控制线程上（见 [IntegrationService] 的写路径）。
 * 所以实现里不需要再做线程切换 —— 切换是调用方的责任，而且只切一次。
 *
 * ### 刻意不做的动作
 * `stop` 与 `seek` 等不在此接口里，原因见 [PlaybackAction.DELIBERATELY_ABSENT]。
 */
interface IntegrationPlaybackControl {

    /** 继续播放。 */
    suspend fun play()

    /** 暂停。 */
    suspend fun pause()

    /** 下一首。 */
    suspend fun next()

    /** 上一首。 */
    suspend fun previous()

    /**
     * 用 [mediaIds] 替换队列并从 [startIndex] 开始播放。
     *
     * 有默认实现（抛 [UnsupportedOperationException]，由用例层映射成 `unsupported`）：
     * 这三个队列方法是后加的，不该让既有实现 / 测试替身被迫跟着改。
     */
    suspend fun playQueue(mediaIds: List<String>, startIndex: Int) {
        throw UnsupportedOperationException("playQueue")
    }

    /** 追加到队尾，不打断当前播放。 */
    suspend fun addToQueue(mediaId: String) {
        throw UnsupportedOperationException("addToQueue")
    }

    /** 插到当前曲目之后。 */
    suspend fun addNextToQueue(mediaId: String) {
        throw UnsupportedOperationException("addNextToQueue")
    }

    /** 跳转到指定播放进度（毫秒）。仅 MCP 播控工具使用，REST v1 契约保持不变。 */
    suspend fun seekTo(positionMs: Long) {
        throw UnsupportedOperationException("seekTo")
    }

    /** 设置播放器音量（`0.0..1.0`）。仅 MCP 播控工具使用。 */
    suspend fun setVolume(volume: Float) {
        throw UnsupportedOperationException("setVolume")
    }

    /** 设置循环模式。仅 MCP 播控工具使用。 */
    suspend fun setRepeatMode(mode: RepeatMode) {
        throw UnsupportedOperationException("setRepeatMode")
    }

    /** 设置随机播放开关。仅 MCP 播控工具使用。 */
    suspend fun setShuffle(enabled: Boolean) {
        throw UnsupportedOperationException("setShuffle")
    }

    /** 跳转到队列指定下标播放。仅 MCP 播控工具使用。 */
    suspend fun playAt(index: Int) {
        throw UnsupportedOperationException("playAt")
    }
}
