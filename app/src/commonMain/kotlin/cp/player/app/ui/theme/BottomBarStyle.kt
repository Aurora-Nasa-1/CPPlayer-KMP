package cp.player.app.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 手机端底部导航栏的呈现样式（参考 PixelPlayerOSS 的 `NavBarStyle`）。
 *
 * 只作用于窄屏底栏；平板 rail 与桌面宽屏侧栏不受影响。
 */
enum class BottomBarStyle(internal val preference: String) {
    /** 悬浮胶囊：左右留白、底部悬空、四角统一圆角（可调 [sanitizeBottomBarCornerRadius]）。 */
    DEFAULT("default"),

    /** 全宽贴边：铺满宽度、贴着屏幕底边，直角无圆角。 */
    FULL_WIDTH("full_width");

    companion object {
        internal fun fromPreference(value: String?): BottomBarStyle =
            entries.firstOrNull { it.preference == value } ?: FULL_WIDTH
    }
}

internal const val MIN_BOTTOM_BAR_CORNER_RADIUS = 0
internal const val MAX_BOTTOM_BAR_CORNER_RADIUS = 60

/** 底栏本体高（dp）：常规最小 64 / 纯图标紧凑 56。槽位与迷你播放器共用这一组数值。 */
internal const val BOTTOM_BAR_HEIGHT_DP = 64
internal const val BOTTOM_BAR_COMPACT_HEIGHT_DP = 56

/** 悬浮胶囊底栏距窗口底边（或系统手势栏上方）的悬空间隙（dp）。 */
internal const val FLOATING_BOTTOM_BAR_GAP_DP = 10

/** 系统导航栏 inset 上限（dp）：超过按上限算，防异常大 inset 把胶囊顶出屏。 */
internal const val MAX_BOTTOM_BAR_SYSTEM_INSET_DP = 96

/** 底栏圆角合法范围 0–60dp（与 PixelPlayerOSS 同值）。 */
internal fun sanitizeBottomBarCornerRadius(radiusDp: Int): Int =
    radiusDp.coerceIn(MIN_BOTTOM_BAR_CORNER_RADIUS, MAX_BOTTOM_BAR_CORNER_RADIUS)

/** 全宽底栏折叠时保留手势区。悬浮胶囊的外边距按本体相同比例收起。 */
internal fun BottomBarStyle.visibleBottomInset(navigationInset: Dp, collapse: Float): Dp {
    val safe = navigationInset.coerceIn(0.dp, MAX_BOTTOM_BAR_SYSTEM_INSET_DP.dp)
    return when (this) {
        BottomBarStyle.FULL_WIDTH -> safe
        BottomBarStyle.DEFAULT -> (safe + FLOATING_BOTTOM_BAR_GAP_DP.dp) * (1f - collapse.coerceIn(0f, 1f))
    }
}
