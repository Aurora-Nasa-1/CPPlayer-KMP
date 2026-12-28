package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.UiEvents

/**
 * 全局操作反馈浮层（AOSP 16 原生 M3E 悬浮 Snackbar）。
 *
 * 挂在 App 根层（页面栈、全局 MiniPlayer 与播放页覆盖层之上），
 * 这样打开全屏播放页或推到二级页后，`UiEvents.notify(...)` 发出的提示仍能显示在最上层。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GlobalSnackbarHost(modifier: Modifier = Modifier) {
    val hostState = remember { SnackbarHostState() }
    val closeLabel = cpStrings().common.close
    LaunchedEffect(Unit) {
        UiEvents.messages.collect { message ->
            hostState.showSnackbar(
                message,
                withDismissAction = true,
                duration = SnackbarDuration.Short,
            )
        }
    }
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        val enterScale = remember(data) { Animatable(0.92f) }
        val enterSpec = CpMotion.spatialFast<Float>()
        LaunchedEffect(data) {
            enterScale.animateTo(1f, animationSpec = enterSpec)
        }
        val scheme = MaterialTheme.colorScheme
        Surface(
            shape = MaterialTheme.shapes.largeIncreased,
            color = scheme.inverseSurface,
            contentColor = scheme.inverseOnSurface,
            shadowElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = 460.dp)
                .graphicsLayer {
                    scaleX = enterScale.value
                    scaleY = enterScale.value
                },
        ) {
            // 关闭按钮自身 32dp 容器内含 16dp 图标（单侧留白 8dp），
            // 因此 end=8dp 与 start=16dp 在视觉上恰好左右对称（均为 16dp）。
            val endPadding = if (data.visuals.withDismissAction || data.visuals.actionLabel != null) 8.dp else 16.dp
            Row(
                modifier = Modifier.padding(start = 16.dp, end = endPadding, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CpText(
                    text = data.visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.inverseOnSurface,
                    maxLines = 2,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(vertical = 4.dp),
                )
                val actionLabel = data.visuals.actionLabel
                if (actionLabel != null) {
                    TextButton(
                        onClick = { data.performAction() },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        CpText(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.inversePrimary,
                        )
                    }
                }
                if (data.visuals.withDismissAction) {
                    IconButton(
                        onClick = { data.dismiss() },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = scheme.inverseOnSurface.copy(alpha = 0.78f),
                        ),
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = closeLabel,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
