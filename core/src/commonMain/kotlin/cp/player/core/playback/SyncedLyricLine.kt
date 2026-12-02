package cp.player.core.playback

import kotlinx.serialization.Serializable

/**
 * 歌词行的演唱声部对齐方向（用于对唱/合唱区分）。
 */
@Serializable
enum class LyricAlignment {
    UNSPECIFIED,
    START,
    END,
}

/**
 * 统一的同步歌词行（已脱离原始传输格式 YRC/TTML/LRC）。
 *
 * - [time] = 该行起始时间（毫秒）
 * - [endTime] = 该行结束时间（毫秒），无则按下一行起算
 * - [translation] = 翻译（中文/原文之外的第二语言），可选
 * - [romanization] = 罗马音，可选
 * - [words] = 逐字（逐词）时间戳，空表示按行级展示
 * - [alignment] = 对唱声部对齐（START/END/UNSPECIFIED）
 * - [isBackground] = 是否为伴唱/和声行（如 TTML `ttm:role="x-bg"`）
 * - [accompaniments] = 挂在该行下的伴唱/和声子行
 * - [agentId] = 原始演唱者标识（如 TTML `ttm:agent`）
 */
@Serializable
data class SyncedLyricLine(
    val time: Long,
    val text: String,
    val endTime: Long? = null,
    val translation: String? = null,
    val romanization: String? = null,
    val words: List<SyncedWord> = emptyList(),
    val alignment: LyricAlignment = LyricAlignment.UNSPECIFIED,
    val isBackground: Boolean = false,
    val accompaniments: List<SyncedLyricLine> = emptyList(),
    val agentId: String? = null,
) {
    @Serializable
    data class SyncedWord(
        val text: String,
        val beginTime: Long,
        val endTime: Long,
    )
}