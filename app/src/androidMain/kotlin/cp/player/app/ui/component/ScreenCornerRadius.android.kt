package cp.player.app.ui.component

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun resolvePhysicalBottomCornerRadiusPx(view: View): Int {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
    val insets = view.rootWindowInsets ?: return 0
    return insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.takeIf { it > 0 }
        ?: insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius?.takeIf { it > 0 }
        ?: 0
}

private fun resolveBottomCornerRadiusPx(view: View): Int {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
    val insets = view.rootWindowInsets ?: return 0
    return resolvePhysicalBottomCornerRadiusPx(view).takeIf { it > 0 }
        ?: insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.takeIf { it > 0 }
        ?: insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius?.takeIf { it > 0 }
        ?: 0
}

private fun resolveTopCornerRadiusPx(view: View): Int {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
    val insets = view.rootWindowInsets ?: return 0
    return insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.takeIf { it > 0 }
        ?: insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius?.takeIf { it > 0 }
        ?: resolvePhysicalBottomCornerRadiusPx(view)
}

@Composable
private fun rememberCornerRadiusPx(resolver: (View) -> Int): Int {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
    val view = LocalView.current
    var radiusPx by remember(view) { mutableIntStateOf(resolver(view)) }
    DisposableEffect(view) {
        val update = {
            val latest = resolver(view)
            if (latest != radiusPx) {
                radiusPx = latest
            }
        }
        update()
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = update()
            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        view.addOnAttachStateChangeListener(attachListener)
        view.addOnLayoutChangeListener(layoutListener)
        onDispose {
            view.removeOnAttachStateChangeListener(attachListener)
            view.removeOnLayoutChangeListener(layoutListener)
        }
    }
    return radiusPx
}

@Composable
actual fun rememberScreenCornerRadius(): Dp {
    val density = LocalDensity.current
    val radiusPx = rememberCornerRadiusPx(::resolveBottomCornerRadiusPx)
    return remember(radiusPx, density) {
        if (radiusPx > 0) with(density) { radiusPx.toDp() } else 28.dp
    }
}

@Composable
actual fun rememberTopScreenCornerRadius(): Dp {
    val density = LocalDensity.current
    val radiusPx = rememberCornerRadiusPx(::resolveTopCornerRadiusPx)
    return remember(radiusPx, density) {
        if (radiusPx > 0) with(density) { radiusPx.toDp() } else 28.dp
    }
}

@Composable
actual fun rememberPhysicalBottomScreenCornerRadius(): Dp {
    val density = LocalDensity.current
    val radiusPx = rememberCornerRadiusPx(::resolvePhysicalBottomCornerRadiusPx)
    return remember(radiusPx, density) {
        if (radiusPx > 0) with(density) { radiusPx.toDp() } else 0.dp
    }
}
