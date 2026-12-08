package cp.player.app.ui.theme

import cp.player.app.i18n.CpStrings

/**
 * 自定义背景图片的应用范围。
 *
 * 与 [PlayerCoverScope] 对称：允许用户单独控制自定义图片作用于「播放器」还是「界面」，
 * 或者两者同时生效。默认 [BOTH]，开启自定义背景并选图后两处立即生效。
 */
enum class CustomBackgroundScope {
    /** 均不应用（保留开关与图片路径，临时停用所有区域）。 */
    OFF,

    /** 仅应用于全屏播放页背景。 */
    PLAYER,

    /** 仅应用于主界面 / 常规页面背景。 */
    INTERFACE,

    /** 同时应用于播放器与界面背景（默认）。 */
    BOTH;

    /** 是否应用于全屏播放页。 */
    fun appliesToPlayer(): Boolean = this == PLAYER || this == BOTH

    /** 是否应用于主界面与常规路由页。 */
    fun appliesToInterface(): Boolean = this == INTERFACE || this == BOTH

    /** 切换是否应用于播放器，保留界面开关状态。 */
    fun withPlayer(enabled: Boolean): CustomBackgroundScope =
        fromFlags(player = enabled, ui = appliesToInterface())

    /** 切换是否应用于界面，保留播放器开关状态。 */
    fun withInterface(enabled: Boolean): CustomBackgroundScope =
        fromFlags(player = appliesToPlayer(), ui = enabled)

    companion object {
        val DEFAULT: CustomBackgroundScope = BOTH
        const val DEFAULT_DIM: Float = 0.35f
        const val DEFAULT_BLUR: Float = 0f
        const val MAX_BLUR_DP: Float = 48f

        fun fromFlags(player: Boolean, ui: Boolean): CustomBackgroundScope = when {
            player && ui -> BOTH
            player -> PLAYER
            ui -> INTERFACE
            else -> OFF
        }

        fun fromPreference(raw: String?): CustomBackgroundScope =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

/** 设置项副标题：描述当前自定义背景图片的作用范围。 */
fun CustomBackgroundScope.description(strings: CpStrings): String = when (this) {
    CustomBackgroundScope.OFF -> strings.appearance.customBackgroundScopeDescOff
    CustomBackgroundScope.PLAYER -> strings.appearance.customBackgroundScopeDescPlayer
    CustomBackgroundScope.INTERFACE -> strings.appearance.customBackgroundScopeDescInterface
    CustomBackgroundScope.BOTH -> strings.appearance.customBackgroundScopeDescBoth
}

/** 设置项副标题：描述当前自定义背景图片取色的作用范围。 */
fun CustomBackgroundScope.colorExtractDescription(strings: CpStrings): String = when (this) {
    CustomBackgroundScope.OFF -> strings.appearance.customBackgroundColorExtractDescOff
    CustomBackgroundScope.PLAYER -> strings.appearance.customBackgroundColorExtractDescPlayer
    CustomBackgroundScope.INTERFACE -> strings.appearance.customBackgroundColorExtractDescInterface
    CustomBackgroundScope.BOTH -> strings.appearance.customBackgroundColorExtractDescBoth
}
