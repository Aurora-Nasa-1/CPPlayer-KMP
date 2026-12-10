package cp.player.app.ui.util

import cp.player.core.playback.RepeatMode

/**
 * 循环模式的下一档：关 → 列表循环 → 单曲循环 → 关。
 *
 * 这段 `when` 原先在 `MainScreen`（宽屏 / 窄屏两处）与 `PlayerScreen` 里**逐字重复了三份**，
 * 想调一次顺序（比如把「单曲」挪到「列表」前面）就得记得改三处 —— 迟早只改到一处，
 * 于是同一个按钮在手机版和桌面版上走出不同的循环。收敛到这里，只此一份。
 */
fun RepeatMode.next(): RepeatMode = when (this) {
    RepeatMode.OFF -> RepeatMode.ALL
    RepeatMode.ALL -> RepeatMode.ONE
    RepeatMode.ONE -> RepeatMode.OFF
}

/**
 * 合并播放模式按钮（顺序 / 列表循环 / 单曲循环 / 随机）的状态枚举。
 */
enum class MergedPlayMode {
    SEQUENTIAL,
    REPEAT_ALL,
    REPEAT_ONE,
    SHUFFLE,
}

/**
 * 将引擎的 [repeatMode] 与 [shuffleEnabled] 折叠为单按钮展示态。
 *
 * 优先级：单曲循环 > 随机播放 > 列表循环 > 顺序播放。
 */
fun resolveMergedPlayMode(
    repeatMode: RepeatMode,
    shuffleEnabled: Boolean,
): MergedPlayMode = when {
    repeatMode == RepeatMode.ONE -> MergedPlayMode.REPEAT_ONE
    shuffleEnabled -> MergedPlayMode.SHUFFLE
    repeatMode == RepeatMode.ALL -> MergedPlayMode.REPEAT_ALL
    else -> MergedPlayMode.SEQUENTIAL
}

/** 合并按钮点击后的下一档播放模式：顺序 → 列表循环 → 单曲循环 → 随机 → 顺序。 */
fun MergedPlayMode.next(): MergedPlayMode = when (this) {
    MergedPlayMode.SEQUENTIAL -> MergedPlayMode.REPEAT_ALL
    MergedPlayMode.REPEAT_ALL -> MergedPlayMode.REPEAT_ONE
    MergedPlayMode.REPEAT_ONE -> MergedPlayMode.SHUFFLE
    MergedPlayMode.SHUFFLE -> MergedPlayMode.SEQUENTIAL
}

/** 将合并模式映射回内核的 `(RepeatMode, shuffleEnabled)` 状态对。 */
fun MergedPlayMode.toPlaybackModes(): Pair<RepeatMode, Boolean> = when (this) {
    MergedPlayMode.SEQUENTIAL -> RepeatMode.OFF to false
    MergedPlayMode.REPEAT_ALL -> RepeatMode.ALL to false
    MergedPlayMode.REPEAT_ONE -> RepeatMode.ONE to false
    MergedPlayMode.SHUFFLE -> RepeatMode.ALL to true
}
