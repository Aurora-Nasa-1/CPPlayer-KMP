package cp.player.app.ui.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

actual val desktopScrollbarGutter: Dp = 0.dp

@Composable
actual fun DesktopVerticalScrollbar(
    state: ScrollState,
    modifier: Modifier,
    autoHide: Boolean,
    isContainerHovered: Boolean,
) = Unit

@Composable
actual fun DesktopVerticalScrollbar(
    state: LazyListState,
    modifier: Modifier,
    autoHide: Boolean,
    isContainerHovered: Boolean,
) = Unit

@Composable
actual fun DesktopHorizontalScrollbar(state: LazyListState, modifier: Modifier) = Unit
