package cp.player.app.ui.a2ui

import cp.player.core.flags.FeatureFlag
import cp.player.core.flags.FeatureFlags

/**
 * A2UI 入口的总开关。
 *
 * 收口至统一 [FeatureFlag.A2UI_ENTRY]（见 `docs/dev/FEATURE_FLAGS.md`）：
 * 入口、弹层宿主与设置项**同时**由它控制，避免出现「菜单里点得到、设置里又改不了」的半截状态。
 *
 * 以下三处会自动跟着生效：
 * - `PlayerMoreBottomSheet` 的私人 DJ 台卡片；
 * - `DesktopPlayerScreen` 顶栏的直达按钮；
 * - `SettingsRegistry` 的 `ai_settings` 入口。
 */
internal val A2UI_ENTRY_ENABLED: Boolean
    get() = FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY)
