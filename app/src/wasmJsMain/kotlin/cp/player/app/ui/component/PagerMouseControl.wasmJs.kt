package cp.player.app.ui.component

import androidx.compose.ui.Modifier

actual fun Modifier.desktopPagerMouseControl(
    onScrollLeft: () -> Unit,
    onScrollRight: () -> Unit,
    pageCount: Int,
): Modifier = this

actual fun Modifier.desktopCarouselWheelScroll(
    onScrollLeft: () -> Unit,
    onScrollRight: () -> Unit,
    canScrollForward: () -> Boolean,
    canScrollBackward: () -> Boolean,
): Modifier = this
