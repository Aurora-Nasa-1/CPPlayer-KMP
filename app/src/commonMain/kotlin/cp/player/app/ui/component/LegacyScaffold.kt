@file:OptIn(ExperimentalMaterial3Api::class)

package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cp.player.app.shortcut.dispatchAppShortcut
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalHardwareKeyboardConnected
import cp.player.app.ui.util.LocalKeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.UiEvents
import kotlinx.coroutines.launch

/**
 * 底部弹层外壳。
 *
 * ⚠️ 这里原本还有一个 `LegacyPageScaffold`（`onBackPressed = null` 写死 + 各调用点自己塞
 * `navigationIcon`），已于 2026-10-01 删除 —— 路由页外壳统一收敛到 [CpRouteScaffold]，
 * 返回键统一收敛到 [CpBackButton]。别再把它加回来。
 */
@Composable
fun LegacyModalBottomSheet(
    onDismissRequest: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp = 32.dp,
    /** 列表型弹层（队列等）传 true，跳过半展开档位；表单/动作型保持默认。 */
    skipPartiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    @Suppress("DEPRECATION")
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(
        skipPartiallyExpanded = skipPartiallyExpanded,
    )
    val hasHardwareKeyboard = LocalHardwareKeyboardConnected.current
    // 把 SheetState 交给内容区：动作点击后要调用原生 hide() 下滑，而不是自己模拟位移动画。
    CompositionLocalProvider(LocalSheetState provides sheetState) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            containerColor = cp.player.app.ui.theme.cpSheetSurface(),
            // 底部弹窗形状收敛到 `CpShapes.sheet` —— 原先这里、`MoreOptionsSheet`、
            // `DownloadsScreen` 各写了一遍同样的「上两角 32dp」，改一次要改三处。
            shape = CpShapes.sheet,
            dragHandle = {
                BottomSheetDefaults.DragHandle(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    width = 48.dp,
                    height = 4.dp,
                )
            },
        ) {
            CompositionLocalProvider(
                LocalKeyboardSurfaceActive provides true,
                LocalKeyboardScrollPriority provides KeyboardScrollPriority.OVERLAY,
                LocalHardwareKeyboardConnected provides hasHardwareKeyboard,
            ) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = bottomPadding)
                        .onKeyEvent { event ->
                            if (event.key == Key.Escape) false
                            else dispatchAppShortcut(
                                event = event,
                                hasHardwareKeyboard = hasHardwareKeyboard,
                                requireInitialized = false,
                                modalScrollOnly = true,
                            )
                        },
                    content = content,
                )
            }
        }
    }
}

/**
 * 桌面右侧悬浮抽屉：队列与评论在桌面端不再占满整宽底栏，而是作为不遮挡主画面的右侧抽屉滑入。
 */
@Composable
fun DesktopRightSideDrawer(
    onDismissRequest: () -> Unit,
    width: Dp = 420.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val hasHardwareKeyboard = LocalHardwareKeyboardConnected.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest,
                ),
            contentAlignment = Alignment.CenterEnd,
        ) {
            AnimatedVisibility(
                visible = entered,
                enter = slideInHorizontally(CpMotion.spatialFast()) { it / 2 } + fadeIn(CpMotion.effectsFast()),
                exit = fadeOut(CpMotion.effectsFast()),
            ) {
                Surface(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 12.dp, end = 12.dp)
                        .widthIn(min = 320.dp, max = width)
                        .fillMaxWidth(0.92f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = cp.player.app.ui.theme.cpSheetSurface(),
                    tonalElevation = 0.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                ) {
                    CompositionLocalProvider(
                        LocalKeyboardSurfaceActive provides true,
                        LocalKeyboardScrollPriority provides KeyboardScrollPriority.OVERLAY,
                        LocalHardwareKeyboardConnected provides hasHardwareKeyboard,
                    ) {
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 8.dp, bottom = 12.dp)
                                .onKeyEvent { event ->
                                    if (event.key == Key.Escape) {
                                        onDismissRequest()
                                        true
                                    } else {
                                        dispatchAppShortcut(
                                            event = event,
                                            hasHardwareKeyboard = hasHardwareKeyboard,
                                            requireInitialized = false,
                                            modalScrollOnly = true,
                                        )
                                    }
                                },
                            content = content,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 更多弹层的统一动作反馈 —— 退出动画直接复用 ModalBottomSheet 的**原生下滑动画**，
 * 观感与用户手指抓住顶部横条往下拖完全一致。
 *
 * ## 原生动画的具体实现链路
 *
 * 1. [LegacyModalBottomSheet] 用 `rememberModalBottomSheetState(...)` 创建 [SheetState]，
 *    通过 [LocalSheetState] 暴露给内容区；
 * 2. `BottomSheetDefaults.DragHandle` 就是顶部横条；手指拖拽由 `SheetState` 内部的
 *    `AnchoredDraggable`（旧版 `Swipeable`）处理：位移跟手，松手按速度吸附到 Hidden / Expanded；
 * 3. 代码触发时调用 `sheetState.hide()`（内部即 `animateTo(SheetValue.Hidden)`），
 *    复用同一套 `SheetAnimationSpecs`（tween/spring、速度阈值、scrim 淡出），
 *    因此和手拖的曲线、时长、背景遮罩变化完全相同；
 * 4. `hide()` 结束后再回调 `onDismiss()` 把弹层移出组合，避免出现「先消失再动画」的断层；
 * 5. 返回键 / 点 scrim 走 `ModalBottomSheet.onDismissRequest`，由组件自己执行同一套动画。
 *
 * ⚠️ 早先版本用 `graphicsLayer { translationY }` 手工把内容往下推：那只是内容位移，
 * scrim 不会淡出、没有速度吸附，也不是原生动画；已移除。
 *
 * @param dismiss 为 false 时只发 toast + 执行动作，不关闭弹层（排序 / 开关类动作）。
 */
internal class SheetFeedback(
    val run: (message: String, action: () -> Unit, dismiss: Boolean) -> Unit,
)

/** 把当前弹层的 [SheetState] 交给内容区，供 [rememberSheetFeedback] 调用原生 hide()。 */
internal val LocalSheetState = compositionLocalOf<SheetState?> { null }

@Composable
internal fun rememberSheetFeedback(onDismiss: () -> Unit): SheetFeedback {
    val sheetState = LocalSheetState.current
    val scope = rememberCoroutineScope()
    val run = remember(onDismiss, sheetState, scope) {
        { message: String, action: () -> Unit, dismiss: Boolean ->
            UiEvents.notify(message)
            action()
            if (dismiss) {
                scope.launch {
                    // 原生动画：与用户抓住横条向下拖走是同一条动画链路。
                    sheetState?.hide()
                    onDismiss()
                }
            }
        }
    }
    return SheetFeedback(run)
}
