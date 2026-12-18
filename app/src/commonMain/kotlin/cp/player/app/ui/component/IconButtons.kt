package cp.player.app.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import cp.player.app.i18n.cpStrings

/**
 * 全应用统一的 M3E 返回按钮。
 *
 * 使用 M3E 原生 `IconButton(shapes = IconButtonDefaults.shapes())` 提供的弹簧按压形变，
 * 不再手动叠 `FilledIconButton` 与 `cpPressScale`，与 `TopAppBar` / `MediumFlexibleTopAppBar` /
 * `LargeFlexibleTopAppBar` 的原生导航槽位规范一致。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CpBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val label = contentDescription ?: cpStrings().common.back
    CpHoverReveal(fullText = label) {
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier,
        ) {
            Icon(
                imageVector = CpAppBarIcons.Back,
                contentDescription = label,
                modifier = Modifier.size(CpIconSize.action),
            )
        }
    }
}

