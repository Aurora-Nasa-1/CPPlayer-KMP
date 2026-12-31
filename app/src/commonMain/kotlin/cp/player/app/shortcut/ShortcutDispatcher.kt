package cp.player.app.shortcut

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import cp.player.app.AppModel
import cp.player.app.platform.dispatchPlatformBack
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.PagePagerRegistry
import cp.player.app.ui.util.PageRefreshRegistry
import cp.player.app.ui.util.PageScrollDirection
import cp.player.app.ui.util.PageScrollRegistry
import cp.player.app.ui.util.PageSearchFocusRegistry
import cp.player.app.ui.util.PagerStepDirection
import cp.player.app.ui.util.QueueToggleRegistry
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.next
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val SEEK_STEP_MS: Long = 5_000L
private const val VOLUME_STEP: Float = 0.05f

internal object AndroidShortcutBridge {
    var onKeyEvent: ((KeyEvent) -> Boolean)? = null
}

/**
 * 文本输入焦点守卫（由 `InterceptPlatformTextInput` 与搜索框聚焦共同维护）。
 *
 * 解决的问题：
 * `App.kt` 的 `onPreviewKeyEvent` 仅在预览阶段跳过派发，但未消费的按键
 * （例如桌面端 `BasicTextField` 在空框、光标首尾或 IME 态放行的
 * `Space` / 字母 / `Home` / `End` / `Ctrl+←` / `Ctrl+→` / `Ctrl+Shift+←` 等）
 * 仍会冒泡到 `Main.kt` 的 `DecoratedWindow.onKeyEvent`、`LegacyScaffold` 弹窗与
 * `AndroidShortcutBridge`，从而误触发软件快捷键。
 */
object TextInputShortcutGuard {
    private var activeCount: Int = 0

    val isActive: Boolean
        get() = activeCount > 0

    fun beginSession(): () -> Unit {
        activeCount++
        var ended = false
        return {
            if (!ended) {
                ended = true
                if (activeCount > 0) activeCount--
            }
        }
    }
}

/**
 * 判断按键在文本输入框聚焦期间是否属于输入、光标导航、选区或常用编辑快捷键。
 * 这类按键即使下层输入框未消费，也不得触发软件快捷键。
 */
internal fun isTextInputShortcutKey(event: KeyEvent): Boolean {
    val ctrl = event.isCtrlPressed
    val meta = event.isMetaPressed
    val alt = event.isAltPressed
    val key = event.key
    val primaryModifier = ctrl || meta

    // 不带 Ctrl / Meta / Alt 的单键（含 Shift）：字母、数字、符号、空格、退格、Delete、
    // Home/End、PageUp/PageDown、方向键、回车、Tab 等均属于输入或框内光标操作。
    // Esc 放行给输入框自身优先清空/失焦，空框时仍可触发返回。
    if (!ctrl && !meta && !alt) {
        return key != Key.Escape &&
            key != Key.F1 && key != Key.F2 && key != Key.F3 && key != Key.F4 &&
            key != Key.F5 && key != Key.F6 && key != Key.F7 && key != Key.F8 &&
            key != Key.F9 && key != Key.F10 && key != Key.F11 && key != Key.F12
    }

    // 光标 / 选区 / 按词跳转 / 删除组合键（覆盖 Ctrl+←/→ 快进快退、
    // Ctrl+Shift+←/→ 上/下一首、Ctrl+↑/↓ 调音量、Alt+→ 前进 等）。
    if (key == Key.DirectionLeft || key == Key.DirectionRight ||
        key == Key.DirectionUp || key == Key.DirectionDown ||
        key == Key.MoveHome || key == Key.MoveEnd ||
        key == Key.PageUp || key == Key.PageDown ||
        key == Key.Backspace || key == Key.Delete
    ) {
        return true
    }

    // 通用文本编辑组合键：Ctrl/Cmd (+ Shift) + A / C / V / X / Z / Y。
    if (primaryModifier && !alt) {
        when (key) {
            Key.A, Key.C, Key.V, Key.X, Key.Z, Key.Y -> return true
            else -> Unit
        }
    }

    return false
}

private val shortcutScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
private var rememberedNonZeroVolume: Float = 0.8f

fun dispatchAppShortcut(
    event: KeyEvent,
    hasHardwareKeyboard: Boolean = true,
    requireInitialized: Boolean = true,
    modalScrollOnly: Boolean = false,
    handleBack: Boolean = true,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (TextInputShortcutGuard.isActive && isTextInputShortcutKey(event)) return false
    if (!AppModel.isKeyboardShortcutsEnabled()) return false
    if (isAndroidPlatform() && !hasHardwareKeyboard) return false
    val action = AppModel.matchShortcut(event) ?: return false
    val scroll = when (action) {
        ShortcutAction.PAGE_UP -> PageScrollDirection.PAGE_UP
        ShortcutAction.PAGE_DOWN -> PageScrollDirection.PAGE_DOWN
        ShortcutAction.SCROLL_TO_TOP -> PageScrollDirection.TOP
        ShortcutAction.SCROLL_TO_BOTTOM -> PageScrollDirection.BOTTOM
        else -> null
    }
    if (scroll != null) {
        if (requireInitialized && !AppModel.initialized.value) return false
        return PageScrollRegistry.dispatch(scroll, overlayOnly = modalScrollOnly)
    }
    if (modalScrollOnly) return false

    if (action == ShortcutAction.BACK) {
        return if (handleBack) dispatchPlatformBack() else false
    }
    if (action == ShortcutAction.FORWARD) {
        if (requireInitialized && !AppModel.initialized.value) return false
        DesktopShell.forwardFromShortcut = true
        return true
    }

    when (action) {
        ShortcutAction.PREV_SUBPAGE -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            return PagePagerRegistry.dispatch(PagerStepDirection.PREV)
        }
        ShortcutAction.NEXT_SUBPAGE -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            return PagePagerRegistry.dispatch(PagerStepDirection.NEXT)
        }
        ShortcutAction.REFRESH_PAGE -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            return PageRefreshRegistry.dispatch()
        }
        ShortcutAction.OPEN_SETTINGS -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            DesktopShell.openSettingsFromShortcut = true
            return true
        }
        ShortcutAction.OPEN_AI_ASSISTANT -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            if (!cp.player.core.flags.FeatureFlags.isEnabled(cp.player.core.flags.FeatureFlag.AI_ASSISTANT_ENTRY)) return false
            DesktopShell.openAiAssistantFromShortcut = true
            return true
        }
        ShortcutAction.OPEN_SEARCH -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            if (PageSearchFocusRegistry.dispatch()) return true
            DesktopShell.openSearchFromShortcut = true
            return true
        }
        ShortcutAction.FOCUS_GLOBAL_SEARCH -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            DesktopShell.focusGlobalSearchFromShortcut = true
            return true
        }
        ShortcutAction.OPEN_DOWNLOADS -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            DesktopShell.openDownloadsFromShortcut = true
            return true
        }
        ShortcutAction.SWITCH_TAB_1 -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            DesktopShell.switchTabIndexFromShortcut = 0
            return true
        }
        ShortcutAction.SWITCH_TAB_2 -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            DesktopShell.switchTabIndexFromShortcut = 1
            return true
        }
        ShortcutAction.SWITCH_TAB_3 -> {
            if (requireInitialized && !AppModel.initialized.value) return false
            DesktopShell.switchTabIndexFromShortcut = 2
            return true
        }
        ShortcutAction.TOGGLE_PLAYER -> {
            if (!AppModel.initialized.value) return false
            if (AppModel.playback.state.value.currentTrack == null) return false
            DesktopShell.togglePlayerFromShortcut = true
            return true
        }
        ShortcutAction.TOGGLE_QUEUE -> {
            if (!AppModel.initialized.value) return false
            return QueueToggleRegistry.dispatch()
        }
        else -> Unit
    }

    if (!AppModel.initialized.value) return false
    val controller = AppModel.playback
    val state = controller.state.value

    return when (action) {
        ShortcutAction.PLAY_PAUSE -> {
            controller.togglePlayPause()
            true
        }
        ShortcutAction.PREV_TRACK -> {
            controller.skipPrevious()
            true
        }
        ShortcutAction.NEXT_TRACK -> {
            controller.skipNext()
            true
        }
        ShortcutAction.SEEK_BACKWARD -> seekBy(controller, state.positionMs, state.durationMs, state.isLocalizing, -SEEK_STEP_MS)
        ShortcutAction.SEEK_FORWARD -> seekBy(controller, state.positionMs, state.durationMs, state.isLocalizing, SEEK_STEP_MS)
        ShortcutAction.VOLUME_UP -> {
            val next = (state.volume + VOLUME_STEP).coerceIn(0f, 1f)
            if (next > 0.01f) rememberedNonZeroVolume = next
            controller.setVolume(next)
            true
        }
        ShortcutAction.VOLUME_DOWN -> {
            val next = (state.volume - VOLUME_STEP).coerceIn(0f, 1f)
            if (next > 0.01f) rememberedNonZeroVolume = next
            controller.setVolume(next)
            true
        }
        ShortcutAction.TOGGLE_MUTE -> {
            if (state.volume > 0.001f) {
                rememberedNonZeroVolume = state.volume.coerceIn(0.05f, 1f)
                controller.setVolume(0f)
            } else {
                controller.setVolume(rememberedNonZeroVolume.coerceIn(0.05f, 1f))
            }
            true
        }
        ShortcutAction.TOGGLE_SHUFFLE -> {
            controller.toggleShuffle()
            true
        }
        ShortcutAction.CYCLE_REPEAT -> {
            controller.setRepeatMode(state.repeatMode.next())
            true
        }
        ShortcutAction.TOGGLE_FAVORITE -> {
            if (state.currentTrack == null) {
                false
            } else {
                shortcutScope.launch { runCatching { controller.toggleFavorite() } }
                true
            }
        }
        ShortcutAction.TOGGLE_LYRICS_TRANSLATION -> {
            if (state.currentTrack == null) {
                false
            } else {
                AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = !it.showTranslation) }
                true
            }
        }
        else -> false
    }
}

private fun seekBy(
    controller: cp.player.core.playback.PlaybackController,
    positionMs: Long,
    durationMs: Long,
    isLocalizing: Boolean,
    deltaMs: Long,
): Boolean {
    if (!SeekAvailability.isSeekable(durationMs, isLocalizing)) return false
    controller.seekTo((positionMs + deltaMs).coerceIn(0L, durationMs))
    return true
}
