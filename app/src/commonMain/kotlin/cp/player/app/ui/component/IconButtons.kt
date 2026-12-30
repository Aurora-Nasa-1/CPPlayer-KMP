package cp.player.app.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings

/**
 * 全应用统一的 M3E / PixelOS 16 圆形背景返回按钮。
 *
 * 复刻 Android 16 / PixelOS 16 `SettingsLib` Expressive 返回键（`40dp` 圆形容器、
 * `48dp` 最小触控热区、居中圆润箭头 + M3E `IconButtonDefaults.shapes()` 弹簧按压形变）。
 * 默认底色走 [cpTopBarButtonSurface]（浅色纯白 `surfaceContainerLowest`，深色提亮
 * `surfaceContainerHigh`，纯黑与液态玻璃模式自动适配），展开态与吸顶态都能稳稳浮出。
 * 沉浸/视频/海报墙等暗色浮层可显式覆盖 [containerColor] 与 [contentColor]。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CpBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    iconSize: Dp = CpIconSize.action,
) {
    val label = contentDescription ?: cpStrings().common.back
    val resolvedContainerColor = if (containerColor != Color.Unspecified) {
        containerColor
    } else {
        cpTopBarButtonSurface()
    }
    val resolvedContentColor = if (contentColor != Color.Unspecified) {
        contentColor
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    CpHoverReveal(fullText = label) {
        FilledTonalIconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = resolvedContainerColor,
                contentColor = resolvedContentColor,
            ),
            modifier = modifier.size(40.dp),
        ) {
            Icon(
                imageVector = CpAppBarIcons.Back,
                contentDescription = label,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

