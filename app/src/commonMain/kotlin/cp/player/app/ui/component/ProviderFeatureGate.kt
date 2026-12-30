package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import cp.player.app.AppModel
import cp.player.core.provider.BackendProvider

/**
 * 当前活跃音源的 CompositionLocal。
 */
val LocalActiveProvider = staticCompositionLocalOf<BackendProvider?> { null }

/**
 * 响应式检查当前音源是否支持特定能力。
 */
@Composable
fun rememberActiveProviderSupports(capability: String): Boolean {
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    return activeProvider?.isFeatureAvailable(capability) ?: true
}
