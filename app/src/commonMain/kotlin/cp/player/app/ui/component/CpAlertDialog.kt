package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.theme.cpSheetSurface
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardSurfaceActive

/**
 * 全应用统一的 M3E 弹窗视觉令牌。
 *
 * 标准对话框（[CpAlertDialog]）、宽体自定义弹窗（[CpDialog]）与侧滑抽屉共用同一组容器色、
 * 圆角刻度与描边，保证全软件所有浮层在同一明暗/纯黑主题下观感一致。
 */
object CpDialogDefaults {
    /** 统一弹窗外轮廓圆角（M3E 标准 28dp）。 */
    val shape: Shape
        @Composable get() = MaterialTheme.shapes.extraLarge

    /** 统一弹窗主背景色（最高浮层容器色阶，消除深色倒挂）。 */
    @Composable
    fun containerColor(): Color = cpSheetSurface()

    /** 统一弹窗内部嵌套卡片/预览舞台色阶。 */
    @Composable
    fun innerContainerColor(): Color = cpSheetInnerSurface()

    /** 统一浮层描边，在深色 / 纯黑背景下清晰勾勒弹窗边界。 */
    @Composable
    fun border(): BorderStroke {
        val alpha = if (LocalIsDarkTheme.current) 0.30f else 0.22f
        return BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = alpha))
    }
}

/**
 * Material 3 Expressive (M3E) 统一对话框组件。
 *
 * 集中收敛全应用的弹窗视觉契约，避免各业务页面散落硬编码参数：
 * 1. 统一容器色 [containerColor] 默认为 [CpDialogDefaults.containerColor]（最高容器色阶，消除深色倒挂）；
 * 2. 统一形状 [shape] 默认为 [CpDialogDefaults.shape]（M3E 标准 28dp 圆角）；
 * 3. 集中维护，杜绝分散重复传参和潜在遗漏。
 */
@Composable
fun CpAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = CpDialogDefaults.shape,
    containerColor: Color = CpDialogDefaults.containerColor(),
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties(),
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties,
    )
}

/**
 * 宽体 / 多栏自定义弹窗容器（M3E 统一视觉与入场动效）。
 *
 * 用于超出标准 [CpAlertDialog] 单栏排版能力的丰富弹窗（如词境海报工坊），
 * 复用与 [CpAlertDialog] 一致的表面阶梯、圆角、描边与键盘路由作用域。
 */
@Composable
fun CpDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CpDialogDefaults.shape,
    containerColor: Color = CpDialogDefaults.containerColor(),
    border: BorderStroke? = CpDialogDefaults.border(),
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    content: @Composable ColumnScope.() -> Unit,
) {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        AnimatedVisibility(
            visible = entered,
            enter = scaleIn(
                initialScale = 0.94f,
                animationSpec = CpMotion.spatialFast(),
            ) + fadeIn(animationSpec = CpMotion.effectsFast()),
        ) {
            Surface(
                modifier = modifier,
                shape = shape,
                color = containerColor,
                tonalElevation = 0.dp,
                shadowElevation = 6.dp,
                border = border,
            ) {
                CompositionLocalProvider(
                    LocalKeyboardSurfaceActive provides true,
                    LocalKeyboardScrollPriority provides KeyboardScrollPriority.OVERLAY,
                ) {
                    Column(content = content)
                }
            }
        }
    }
}

/**
 * 统一弹窗顶部标题栏（M3E 表达性图标徽章 + 标题/副标题 + 可选操作与关闭钮）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CpDialogHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    iconContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    onClose: (() -> Unit)? = null,
    closeEnabled: Boolean = true,
    showDivider: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val closeLabel = cpStrings().common.close
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 16.dp, top = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Surface(
                    shape = CircleShape,
                    color = iconContainerColor,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = iconContentColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                if (!subtitle.isNullOrBlank()) {
                    CpText(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            actions()
            if (onClose != null) {
                FilledTonalIconButton(
                    onClick = onClose,
                    enabled = closeEnabled,
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = CpDialogDefaults.innerContainerColor(),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = closeLabel,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f),
            )
        }
    }
}
