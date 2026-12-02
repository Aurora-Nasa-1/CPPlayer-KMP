package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import cp.player.app.ui.component.CpAlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.shortcut.ShortcutAction
import cp.player.app.shortcut.ShortcutBinding
import cp.player.app.shortcut.ShortcutCategory
import cp.player.app.shortcut.ShortcutKey
import cp.player.app.shortcut.findShortcutConflicts
import cp.player.app.shortcut.isMacOsShortcutPlatform
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsConfirmItem
import cp.player.app.ui.component.SettingsLazyPage
import cp.player.app.ui.component.SettingsNote
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.util.LocalHardwareKeyboardConnected
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.CpText

/**
 * 快捷键设置页面（桌面端专属）：自定义全局与应用内快捷键。
 */
class ShortcutSettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val bindings by AppModel.shortcutBindingsFlow.collectAsState()
        val shortcutsEnabled by AppModel.keyboardShortcutsEnabledFlow.collectAsState()
        val hardwareKeyboardConnected = LocalHardwareKeyboardConnected.current
        var recording by remember { mutableStateOf<ShortcutAction?>(null) }

        val action = recording
        if (action != null) {
            ShortcutRecorderDialog(
                action = action,
                current = bindings[action.id],
                conflictsWith = { candidate ->
                    ShortcutAction.entries.filter { other ->
                        other != action && bindings[other.id] == candidate
                    }
                },
                onResult = { result ->
                    when (result) {
                        is ShortcutRecorderResult.Bind ->
                            AppModel.setShortcutBinding(action, result.binding)
                        ShortcutRecorderResult.Unbind -> AppModel.unbindShortcut(action)
                        ShortcutRecorderResult.ResetToDefault -> AppModel.resetShortcut(action)
                    }
                },
                onDismiss = { recording = null },
            )
        }

        CpRouteScaffold(
            title = cpStrings().shortcuts.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            ShortcutSettingsBody(
                pageModifier = pageModifier,
                bindings = bindings,
                onEdit = { recording = it },
                onResetAll = AppModel::resetAllShortcuts,
                shortcutsEnabled = shortcutsEnabled,
                onToggleEnabled = AppModel::setKeyboardShortcutsEnabled,
                hardwareKeyboardConnected = hardwareKeyboardConnected,
            )
        }
    }
}

/**
 * 页面正文（**只吃参数、不读全局**）。
 *
 * 把状态接线与版式拆开是为了能离屏出图核对：`AppModel` 一旦被碰，整个对象初始化
 * （后端、仓库、磁盘设置）都会在离屏渲染的测试 JVM 里跑一遍。正文只接收一份
 * `bindings` 映射就能渲，测试里喂假数据即可。
 */
@Composable
internal fun ShortcutSettingsBody(
    pageModifier: Modifier,
    bindings: Map<String, ShortcutBinding?>,
    onEdit: (ShortcutAction) -> Unit,
    onResetAll: () -> Unit,
    shortcutsEnabled: Boolean = true,
    onToggleEnabled: ((Boolean) -> Unit)? = null,
    hardwareKeyboardConnected: Boolean = true,
) {
    // 冲突只提示不拦截：派发时取声明顺序靠前的那个，程序不会出错，
    // 但用户会遇到「按下去反应的不是我想的那个」，所以必须可见。
    val conflicts = remember(bindings) { findShortcutConflicts(bindings) }
    val s = cpStrings()

    SettingsLazyPage(pageModifier) {
        if (onToggleEnabled != null) {
            item(key = "shortcut_master_toggle") {
                SettingsSection(title = s.shortcuts.shortcutsEnabled) {
                    SettingsSwitchItem(
                        title = s.shortcuts.shortcutsEnabled,
                        subtitle = s.shortcuts.shortcutsEnabledNote,
                        checked = shortcutsEnabled,
                        onCheckedChange = onToggleEnabled,
                        index = 0,
                        total = 1,
                    )
                }
            }
        }
        if (isAndroidPlatform()) {
            item(key = "shortcut_hardware_status") {
                SettingsNote(
                    if (hardwareKeyboardConnected) s.shortcuts.hardwareKeyboardStatusConnected
                    else s.shortcuts.hardwareKeyboardStatusDisconnected,
                )
            }
        }
        ShortcutCategory.entries.forEach { category ->
            val actions = ShortcutAction.entries.filter { it.category == category }
            if (actions.isEmpty()) return@forEach
            item(key = "shortcut_section_${category.name}") {
                SettingsSection(category.titleOf(s)) {
                    actions.forEachIndexed { index, action ->
                        SettingsClickItem(
                            title = action.labelOf(s),
                            subtitle = action.hintOf(s),
                            index = index,
                            total = actions.size,
                            onClick = { onEdit(action) },
                            trailingContent = {
                                ShortcutKeyChip(
                                    binding = bindings[action.id],
                                    conflicted = action.id in conflicts,
                                    strings = s,
                                )
                            },
                        )
                    }
                }
            }
        }

        item(key = "shortcut_note") {
            SettingsNote(s.shortcuts.note)
        }
        item(key = "shortcut_reset_all") {
            SettingsConfirmItem(
                title = s.shortcuts.resetAll,
                subtitle = s.shortcuts.resetAllNote,
                confirmTitle = s.shortcuts.resetAllConfirmTitle,
                confirmMessage = s.shortcuts.resetAllConfirmMessage,
                confirmLabel = s.shortcuts.resetLabel,
                index = 0,
                total = 1,
                destructive = false,
                onConfirm = onResetAll,
            )
        }
    }
}

/**
 * 行尾的键位徽标。
 *
 * 三种状态各有自己的配色，不能只靠文案区分：`未绑定` / 正常 / **冲突**（错误色）——
 * 冲突必须一眼看得见，否则用户只会觉得「按了没反应」。
 *
 * `internal` 而非 `private`：出图测试要用它渲染**真实**徽标（键位名是本批迁移的
 * 重点之一，而它只在行尾那个小药丸里出现 —— 不复用真实组件就等于没验）。
 */
@Composable
internal fun ShortcutKeyChip(binding: ShortcutBinding?, conflicted: Boolean, strings: CpStrings) {
    val isDark = LocalIsDarkTheme.current
    val container = when {
        conflicted -> MaterialTheme.colorScheme.errorContainer
        binding == null -> cpNestedSurface()
        else -> MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.16f else 0.10f)
    }
    val content = when {
        conflicted -> MaterialTheme.colorScheme.onErrorContainer
        binding == null -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(shape = MaterialTheme.shapes.small, color = container) {
        CpText(
            text = binding?.displayName(strings) ?: strings.shortcuts.unbound,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            fontWeight = if (binding != null && !conflicted) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/** 录制弹窗的三种结果。用密封接口而不是三个回调：三者**互斥**，不该有「同时传两个」的状态。 */
private sealed interface ShortcutRecorderResult {
    /** 绑定到某个组合键。 */
    data class Bind(val binding: ShortcutBinding) : ShortcutRecorderResult

    /** 解绑（关掉这个动作）。 */
    data object Unbind : ShortcutRecorderResult

    /** 恢复默认键位。 */
    data object ResetToDefault : ShortcutRecorderResult
}

/**
 * 键位录制弹窗。
 *
 * ### 为什么在弹窗里录
 *
 * `AlertDialog` 在桌面是**独立窗口**，按键先到它自己的组合，主窗口的
 * `handleDesktopShortcut` 根本收不到 —— 于是「按 S 去录 S」不会边录边把自己的动作触发一遍。
 * 这也是不把录制做成就地展开一行的原因（就地录必然要拦截全局派发，多一层时序假设）。
 *
 * ### 为什么 `Esc` 是取消而不是绑成返回键
 *
 * 录制态下 `Esc` 的通用语义就是「算了」。想给某个动作绑 `Esc`（典型是「返回上一级」），
 * 走「恢复默认」或点上「清除」后重录；不带修饰键的 `Esc` 不参与录制，
 * `Ctrl + Esc` 这类带修饰的组合仍然可以正常录入。
 */
@Composable
private fun ShortcutRecorderDialog(
    action: ShortcutAction,
    current: ShortcutBinding?,
    conflictsWith: (ShortcutBinding) -> List<ShortcutAction>,
    onResult: (ShortcutRecorderResult) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(current) }
    var waiting by remember { mutableStateOf(draft == null) }
    val focusRequester = remember { FocusRequester() }
    val s = cpStrings()
    val actionLabel = action.labelOf(s)

    val conflicts = remember(draft, current) {
        if (draft == null || draft == current) emptyList() else conflictsWith(draft!!)
    }

    /** 捕获一次按键。返回 true 表示已处理（始终消费，避免按键漏到别处）。 */
    fun capture(event: KeyEvent) {
        if (event.type != KeyEventType.KeyDown) return
        val isMacOs = isMacOsShortcutPlatform()
        // Esc（不带修饰）= 取消录制。
        if (event.key == Key.Escape &&
            !event.isCtrlPressed &&
            !event.isShiftPressed &&
            !event.isAltPressed &&
            !event.isMetaPressed
        ) {
            onDismiss()
            return
        }
        // 只按下修饰键：还不能构成绑定，继续等主键。
        if (event.key == Key.CtrlLeft || event.key == Key.CtrlRight ||
            event.key == Key.ShiftLeft || event.key == Key.ShiftRight ||
            event.key == Key.AltLeft || event.key == Key.AltRight ||
            event.key == Key.MetaLeft || event.key == Key.MetaRight
        ) {
            return
        }
        // 白名单外的键（媒体键、F13+、小键盘…）不接收：落盘需要稳定 token，见 ShortcutKey。
        val key = ShortcutKey.ofKey(event.key) ?: return
        draft = ShortcutBinding(
            key = key,
            ctrl = event.isCtrlPressed,
            shift = event.isShiftPressed,
            alt = event.isAltPressed,
            meta = (isMacOs || isAndroidPlatform()) && event.isMetaPressed,
        )
        waiting = false
    }

    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(s.shortcuts.recorderTitle) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpText(
                    text = s.shortcuts.recorderTarget(actionLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .focusRequester(focusRequester)
                        .focusable()
                        // 预览阶段捕获：焦点在这块上时，任何按键都先进这里，
                        // 不会被弹窗里的按钮（Enter / 空格激活）先吃掉。
                        .onPreviewKeyEvent { event ->
                            capture(event)
                            true
                        }
                        .clickable { focusRequester.requestFocus() }
                        .background(
                            color = cpSheetInnerSurface(),
                            shape = MaterialTheme.shapes.medium,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    CpText(
                        text = draft?.displayName(s) ?: s.shortcuts.recorderWaiting,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (draft == null) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textAlign = TextAlign.Center,
                    )
                }
                CpText(
                    text = if (waiting) s.shortcuts.recorderWaitingHint else s.shortcuts.recorderRecordedHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (conflicts.isNotEmpty()) {
                    CpText(
                        text = s.shortcuts.recorderConflict(
                            conflicts.joinToString("、") { it.labelOf(s) },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    draft?.let { onResult(ShortcutRecorderResult.Bind(it)) }
                    onDismiss()
                },
                enabled = draft != null,
            ) {
                CpText(s.shortcuts.recorderSave)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        onResult(ShortcutRecorderResult.ResetToDefault)
                        onDismiss()
                    },
                ) {
                    CpText(s.shortcuts.recorderReset)
                }
                TextButton(
                    onClick = {
                        onResult(ShortcutRecorderResult.Unbind)
                        onDismiss()
                    },
                    enabled = current != null,
                ) {
                    CpText(
                        text = s.shortcuts.recorderClear,
                        color = if (current != null) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                }
                TextButton(onClick = onDismiss) { CpText(s.common.dismiss) }
            }
        },
    )

    // 打开就聚焦到按键区：否则用户得先点一下才能开始录。
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
}
