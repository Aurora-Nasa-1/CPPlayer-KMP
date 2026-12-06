package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

internal actual suspend fun loadCustomBackgroundBitmap(
    path: String,
    maxSizePx: Int,
): ImageBitmap? = null

@Composable
internal actual fun Modifier.drawCustomBackgroundLayer(
    bitmap: ImageBitmap?,
    blurFraction: Float,
    dimAlpha: Float,
    fallbackColor: Color,
    fallbackBrush: Brush?,
): Modifier = drawBehind {
    when {
        fallbackBrush != null -> drawRect(fallbackBrush)
        fallbackColor != Color.Unspecified -> drawRect(fallbackColor)
    }
}
