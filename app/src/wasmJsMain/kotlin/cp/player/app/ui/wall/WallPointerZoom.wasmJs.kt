package cp.player.app.ui.wall

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset

@Composable
actual fun Modifier.wallPointerZoom(
    onZoomFactor: (factor: Float, position: Offset) -> Unit,
    onHover: (position: Offset) -> Unit,
): Modifier = this
