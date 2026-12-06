package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

/**
 * 从本地路径解码自定义背景位图（按 [maxSizePx] 等比限制最大边长，防止大图 OOM）。
 * 路径无效或解码失败返回 null。
 */
internal expect suspend fun loadCustomBackgroundBitmap(
    path: String,
    maxSizePx: Int = CUSTOM_BACKGROUND_MAX_SIZE_PX,
): ImageBitmap?

/**
 * 平台层自定义背景绘制修饰符：只作用于当前节点的背景层，绝不模糊前景子内容。
 *
 * 负责将 [bitmap] 以 CenterCrop 铺满容器，按 [blurFraction] (`0f..1f`) 施加模糊，
 * 再叠加 [dimAlpha] (`0f..1f`) 黑色压暗遮罩。
 */
@Composable
internal expect fun Modifier.drawCustomBackgroundLayer(
    bitmap: ImageBitmap?,
    blurFraction: Float,
    dimAlpha: Float,
    fallbackColor: Color = Color.Unspecified,
    fallbackBrush: Brush? = null,
): Modifier

internal const val CUSTOM_BACKGROUND_MAX_SIZE_PX = 1920
