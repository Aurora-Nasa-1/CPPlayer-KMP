package cp.player.app.ui.theme

import cp.player.app.i18n.CpStrings

/**
 * 播放器取色范围：封面色允许出现在哪些播放器界面。
 *
 * 与 [ColorSource] 正交：本枚举**只管播放器**，全局主题仍由 [ColorSource] 决定。
 * 这样用户想让迷你播放器吃封面色时，不必把整个 App 主题都染上封面色。
 *
 * 默认 [FULL] 保持既有观感：大播放器的流体背景一直跟随封面，迷你播放器不吃封面色。
 */
enum class PlayerCoverScope {
    /** 播放器也不使用封面色，全部走主题色。 */
    OFF,

    /** 仅迷你播放器使用封面派生配色。 */
    MINI,

    /** 仅大播放器使用封面派生配色（默认值，与历史行为一致）。 */
    FULL,

    /** 迷你播放器与大播放器都使用封面派生配色。 */
    BOTH;

    /** 迷你播放器是否应取封面色。 */
    fun appliesToMini(): Boolean = this == MINI || this == BOTH

    /** 大播放器（背景、光晕与控件主题）是否应取封面色。 */
    fun appliesToFull(): Boolean = this == FULL || this == BOTH

    /** 切换迷你播放器是否跟随封面，保留大播放器的当前状态。 */
    fun withMini(enabled: Boolean): PlayerCoverScope = fromFlags(mini = enabled, full = appliesToFull())

    /** 切换大播放器是否跟随封面，保留迷你播放器的当前状态。 */
    fun withFull(enabled: Boolean): PlayerCoverScope = fromFlags(mini = appliesToMini(), full = enabled)

    companion object {
        val DEFAULT: PlayerCoverScope = FULL

        /** 由「迷你播放器 / 大播放器」两个独立开关组合出范围枚举。 */
        fun fromFlags(mini: Boolean, full: Boolean): PlayerCoverScope = when {
            mini && full -> BOTH
            mini -> MINI
            full -> FULL
            else -> OFF
        }

        /** 读盘失败（旧值非法）时的回退值。 */
        fun fromPreference(raw: String?): PlayerCoverScope =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

/** 设置页用的短标签。 */
fun PlayerCoverScope.displayName(strings: CpStrings): String = when (this) {
    PlayerCoverScope.OFF -> strings.appearance.playerCoverScopeOff
    PlayerCoverScope.MINI -> strings.appearance.playerCoverScopeMini
    PlayerCoverScope.FULL -> strings.appearance.playerCoverScopeFull
    PlayerCoverScope.BOTH -> strings.appearance.playerCoverScopeBoth
}

/** 设置项副标题：说清当前哪些播放器界面会跟随曲目封面取色。 */
fun PlayerCoverScope.description(strings: CpStrings): String = when (this) {
    PlayerCoverScope.OFF -> strings.appearance.playerCoverScopeDescOff
    PlayerCoverScope.MINI -> strings.appearance.playerCoverScopeDescMini
    PlayerCoverScope.FULL -> strings.appearance.playerCoverScopeDescFull
    PlayerCoverScope.BOTH -> strings.appearance.playerCoverScopeDescBoth
}
