package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.theme.CpMotion
import kotlinx.coroutines.launch

/**
 * 独立播放页覆盖层的下拉/退场协调契约（不依赖任何导航框架）。
 */
@Stable
interface PlayerDismissHandler {
    val isDragging: Boolean
    fun onDragDelta(dy: Float)
    fun onDragEnd(velocityY: Float = 0f)
    fun onDragCancel()
    fun requestDismiss()
}

val LocalPlayerDismissHandler = staticCompositionLocalOf<PlayerDismissHandler?> { null }

/** Interactive drags move all children with the sheet instead of using the shared overlay. */
val LocalPlayerAllowSharedBounds = compositionLocalOf { true }

/** Mobile animates the sheet itself and shares only its artwork and track headings. */
val LocalPlayerShareContainer = compositionLocalOf { true }

internal class PlayerDismissModifiers(val gesture: Modifier, val transform: Modifier = Modifier)

/** 有覆盖层时交给外层驱动退场。独立播放页才需要自己的偏移、回弹和触感。 */
@Composable
internal fun rememberPlayerDismissModifiers(onBack: () -> Unit): PlayerDismissModifiers {
    LocalPlayerDismissHandler.current?.let { handler ->
        return PlayerDismissModifiers(Modifier.playerDismissDragGesture(handler))
    }
    val scope = rememberCoroutineScope()
    val haptics = LocalCpHaptics.current
    val currentBack by rememberUpdatedState(onBack)
    val offset = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { 100.dp.toPx() }
    val motion = CpMotion.spatial<Float>()
    val gesture = Modifier.pointerInput(threshold) {
        val reset: () -> Unit = { scope.launch { offset.animateTo(0f, motion) } }
        detectVerticalDragGestures(
            onVerticalDrag = { change, amount ->
                if (amount > 0f || offset.value > 0f) {
                    change.consume()
                    scope.launch { offset.snapTo((offset.value + amount).coerceIn(0f, threshold * 2f)) }
                }
            },
            onDragEnd = {
                if (offset.value >= threshold) {
                    haptics.perform(CpHaptic.Confirm)
                    currentBack()
                }
                reset()
            },
            onDragCancel = reset,
        )
    }
    val moving by remember { derivedStateOf { offset.value > 0f } }
    val transform = if (moving) Modifier.graphicsLayer { translationY = offset.value } else Modifier
    return PlayerDismissModifiers(gesture, transform)
}

/**
 * 把纵向拖拽收起手势绑定到 [handler]。
 *
 * 仅在向下拖动或已处于拖出态时消费事件，静止态上滑继续透传给内部组件。
 */
private fun Modifier.playerDismissDragGesture(
    handler: PlayerDismissHandler,
): Modifier = pointerInput(handler) {
    val tracker = VelocityTracker()
    detectVerticalDragGestures(
        onDragStart = { tracker.resetTracking() },
        onVerticalDrag = { change, dragAmount ->
            if (dragAmount > 0f || handler.isDragging) {
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                handler.onDragDelta(dragAmount)
            }
        },
        onDragEnd = { handler.onDragEnd(tracker.calculateVelocity().y) },
        onDragCancel = { handler.onDragCancel() },
    )
}
