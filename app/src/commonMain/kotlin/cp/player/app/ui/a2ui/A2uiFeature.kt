package cp.player.app.ui.a2ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import cp.player.core.flags.FeatureFlag
import cp.player.core.flags.FeatureFlags

/**
 * A2UI 入口的总开关。
 *
 * 收口至统一 [FeatureFlag.A2UI_ENTRY]（见 `docs/dev/FEATURE_FLAGS.md`）：
 * 入口、弹层宿主与设置项**同时**由它控制，避免出现「菜单里点得到、设置里又改不了」的半截状态。
 */
internal val A2UI_ENTRY_ENABLED: Boolean
    get() = FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY)

/** 响应式读取 A2UI 入口状态，确保云控异步刷新或调试热切换后立即触发重组。 */
@Composable
internal fun rememberA2uiEntryEnabled(): Boolean =
    FeatureFlags.observe(FeatureFlag.A2UI_ENTRY).collectAsState().value
