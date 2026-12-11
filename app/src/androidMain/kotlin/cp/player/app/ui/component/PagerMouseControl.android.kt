package cp.player.app.ui.component

import androidx.compose.ui.Modifier

/** Android 端为触屏操作，无需鼠标支持，直接返回原 Modifier。 */
actual fun Modifier.desktopPagerMouseControl(
    onScrollLeft: () -> Unit,
    onScrollRight: () -> Unit,
    pageCount: Int,
): Modifier = this

/** Android 端为触屏操作，无需鼠标支持，直接返回原 Modifier。 */
actual fun Modifier.desktopCarouselWheelScroll(
    onScrollLeft: () -> Unit,
    onScrollRight: () -> Unit,
    canScrollForward: () -> Boolean,
    canScrollBackward: () -> Boolean,
): Modifier = this
