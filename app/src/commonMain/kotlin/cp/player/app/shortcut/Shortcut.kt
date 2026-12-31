package cp.player.app.shortcut

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import cp.player.app.i18n.CpStrings
import cp.player.app.platform.desktopPlatform

internal fun isMacOsShortcutPlatform(): Boolean = desktopPlatform() == "macos"

/**
 * 快捷键声明（动作清单 / 默认绑定 / 序列化格式）。
 *
 * 分层设计：
 * 1. [ShortcutKey] —— 可绑定的按键定义与稳定 token；
 * 2. [ShortcutBinding] —— 具体的按键修饰符组合，负责解析、序列化与匹配；
 * 3. [ShortcutAction] —— 可用动作清单、默认绑定与分类。
 *
 * ## 键位约束
 * [ShortcutKey] 采用白名单设计，token 为稳定字符串标识，确保跨平台与版本变更时序列化兼容。
 */

// ============================================================ 可绑定按键

/**
 * 一个可以被绑定的物理按键。
 *
 * [token] 是落盘用的稳定标识（**不要**用显示名存盘：它是给人看的，改文案不该让绑定失效）。
 *
 * [label] 只放**语言无关**的部分（字母、数字、F 键、符号、方向箭头）。带 CJK 的三个键
 * （空格 / 回车 / 退格）走 [labelOf] 取值 —— 界面显示的一律用那个，别直接读 [label]，
 * 否则英文界面下会混进三个中文词。
 */
enum class ShortcutKey(val token: String, val label: String, val key: Key) {
    // —— 功能键 ——
    SPACE("space", "", Key.Spacebar),
    ENTER("enter", "", Key.Enter),
    TAB("tab", "Tab", Key.Tab),
    ESCAPE("escape", "Esc", Key.Escape),
    BACKSPACE("backspace", "", Key.Backspace),
    DELETE("delete", "Delete", Key.Delete),
    INSERT("insert", "Insert", Key.Insert),
    // ⚠️ 用 `MoveHome` 而不是 `Key.Home`：后者在 Compose 1.11 已标 `@Deprecated`。
    HOME("home", "Home", Key.MoveHome),
    END("end", "End", Key.MoveEnd),
    PAGE_UP("page_up", "PageUp", Key.PageUp),
    PAGE_DOWN("page_down", "PageDown", Key.PageDown),

    // —— 方向键 ——
    LEFT("left", "←", Key.DirectionLeft),
    RIGHT("right", "→", Key.DirectionRight),
    UP("up", "↑", Key.DirectionUp),
    DOWN("down", "↓", Key.DirectionDown),

    // —— 符号键 ——
    COMMA("comma", ",", Key.Comma),
    PERIOD("period", ".", Key.Period),
    MINUS("minus", "-", Key.Minus),
    EQUALS("equals", "=", Key.Equals),
    SLASH("slash", "/", Key.Slash),
    SEMICOLON("semicolon", ";", Key.Semicolon),
    APOSTROPHE("apostrophe", "'", Key.Apostrophe),
    GRAVE("grave", "`", Key.Grave),
    BRACKET_LEFT("bracket_left", "[", Key.LeftBracket),
    BRACKET_RIGHT("bracket_right", "]", Key.RightBracket),
    BACKSLASH("backslash", "\\", Key.Backslash),

    // —— 字母 ——
    A("a", "A", Key.A),
    B("b", "B", Key.B),
    C("c", "C", Key.C),
    D("d", "D", Key.D),
    E("e", "E", Key.E),
    F("f", "F", Key.F),
    G("g", "G", Key.G),
    H("h", "H", Key.H),
    I("i", "I", Key.I),
    J("j", "J", Key.J),
    K("k", "K", Key.K),
    L("l", "L", Key.L),
    M("m", "M", Key.M),
    N("n", "N", Key.N),
    O("o", "O", Key.O),
    P("p", "P", Key.P),
    Q("q", "Q", Key.Q),
    R("r", "R", Key.R),
    S("s", "S", Key.S),
    T("t", "T", Key.T),
    U("u", "U", Key.U),
    V("v", "V", Key.V),
    W("w", "W", Key.W),
    X("x", "X", Key.X),
    Y("y", "Y", Key.Y),
    Z("z", "Z", Key.Z),

    // —— 数字 ——
    ZERO("0", "0", Key.Zero),
    ONE("1", "1", Key.One),
    TWO("2", "2", Key.Two),
    THREE("3", "3", Key.Three),
    FOUR("4", "4", Key.Four),
    FIVE("5", "5", Key.Five),
    SIX("6", "6", Key.Six),
    SEVEN("7", "7", Key.Seven),
    EIGHT("8", "8", Key.Eight),
    NINE("9", "9", Key.Nine),

    // —— 功能键 ——
    F1("f1", "F1", Key.F1),
    F2("f2", "F2", Key.F2),
    F3("f3", "F3", Key.F3),
    F4("f4", "F4", Key.F4),
    F5("f5", "F5", Key.F5),
    F6("f6", "F6", Key.F6),
    F7("f7", "F7", Key.F7),
    F8("f8", "F8", Key.F8),
    F9("f9", "F9", Key.F9),
    F10("f10", "F10", Key.F10),
    F11("f11", "F11", Key.F11),
    F12("f12", "F12", Key.F12),
    ;

    companion object {
        /** 白名单里是否有这个物理键（录制时用来判断「这个键能不能绑」）。 */
        fun ofKey(key: Key): ShortcutKey? = entries.firstOrNull { it.key == key }

        fun ofToken(token: String): ShortcutKey? = entries.firstOrNull { it.token == token }
    }
}

/**
 * 按键的显示名。
 *
 * 语言无关的键直接返回 [ShortcutKey.label]；带 CJK 的三个键查文案层。
 * 用 `ifBlank` 而不是逐个枚举匹配：加一种语言（或改这三个键的译名）只动文案层一处。
 */
fun ShortcutKey.labelOf(strings: CpStrings): String = when {
    label.isNotBlank() -> label
    this == ShortcutKey.SPACE -> strings.shortcuts.keySpace
    this == ShortcutKey.ENTER -> strings.shortcuts.keyEnter
    this == ShortcutKey.BACKSPACE -> strings.shortcuts.keyBackspace
    else -> token
}

// ============================================================ 绑定

/**
 * 一个「修饰键 + 主键」的组合。
 *
 * 修饰键包含 Ctrl / Shift / Alt / Meta：
 * - Windows / Linux：Meta（Win 键）默认被系统占用，录制器仅采集 Ctrl / Shift / Alt；
 * - macOS：Meta 对应 Command（⌘），作为默认主修饰键（如 `⌘ + ,`、`⌘ + ←`）；
 * - Android 外接键盘：同时支持 Ctrl / Shift / Alt / Meta。
 *
 * [matches] 是**全等**匹配：绑 `Ctrl+←` 就不会被 `Ctrl+Shift+←` 触发。
 * 这是刻意的 —— 两个动作绑成「一个是另一个的前缀」时，靠全等才能让两个都可达
 * （历史上的 `when` 顺序写法必须把「切歌」排在「快进」前面，正是这个原因）。
 */
data class ShortcutBinding(
    val key: ShortcutKey,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val meta: Boolean = false,
) {
    /** 纯值匹配（兼容四参旧签名，meta 视为 false）。 */
    fun matches(key: Key, ctrl: Boolean, shift: Boolean, alt: Boolean): Boolean =
        matches(key, ctrl, shift, alt, meta = false)

    /** 纯值全等匹配（单元测试直接调它，不需要伪造平台按键事件）。 */
    fun matches(key: Key, ctrl: Boolean, shift: Boolean, alt: Boolean, meta: Boolean): Boolean =
        this.key.key == key &&
            this.ctrl == ctrl &&
            this.shift == shift &&
            this.alt == alt &&
            this.meta == meta

    fun matches(event: KeyEvent): Boolean =
        matches(event.key, event.isCtrlPressed, event.isShiftPressed, event.isAltPressed, event.isMetaPressed)

    /**
     * 给用户看的名字，如 `Ctrl + Shift + ←` 或 macOS 下的 `⌘ + Shift + ←`。
     *
     * ⚠️ 必须传 [strings]：主键名可能带 CJK（空格 / 回车 / 退格），写死成中文的话
     * 英文界面下 `Ctrl + 空格` 会变成 `Ctrl + Space` 里夹一个中文词。
     */
    fun displayName(strings: CpStrings, isMacOs: Boolean = isMacOsShortcutPlatform()): String =
        buildString {
            if (isMacOs) {
                if (ctrl) append("Ctrl + ")
                if (alt) append("Option + ")
                if (shift) append("Shift + ")
                if (meta) append("⌘ + ")
            } else {
                if (ctrl) append("Ctrl + ")
                if (shift) append("Shift + ")
                if (alt) append("Alt + ")
                if (meta) append("Meta + ")
            }
            append(key.labelOf(strings))
        }

    /** 落盘格式：`ctrl+shift+left` / `meta+comma`（修饰键固定顺序，不与 UI 文案耦合）。 */
    fun serialize(): String = buildString {
        if (meta) append("meta+")
        if (ctrl) append("ctrl+")
        if (shift) append("shift+")
        if (alt) append("alt+")
        append(key.token)
    }

    companion object {
        /** 解析 [serialize] 的输出；无法识别时返回 null（调用方回退默认绑定）。 */
        fun parse(raw: String?): ShortcutBinding? {
            if (raw.isNullOrBlank()) return null
            var ctrl = false
            var shift = false
            var alt = false
            var meta = false
            var keyToken: String? = null
            raw.split('+').forEach { part ->
                when (part) {
                    "meta", "cmd" -> meta = true
                    "ctrl" -> ctrl = true
                    "shift" -> shift = true
                    "alt" -> alt = true
                    // 主键的 token 本身不含 `+`（`backslash` 的 label 才是 `\`），
                    // 所以最后一个非修饰段就是主键。
                    else -> if (part.isNotBlank()) keyToken = part
                }
            }
            val key = keyToken?.let { ShortcutKey.ofToken(it) } ?: return null
            return ShortcutBinding(key, ctrl, shift, alt, meta)
        }
    }
}

// ============================================================ 动作

/**
 * 设置页里的分组标题。按「用户想干什么」划分，不按代码模块划分。
 *
 * 标题是 `(CpStrings) -> String` 而不是 `String`：枚举构造参数在类加载时就定死，
 * 那里读不到语言状态，写死等于「英文界面下分组标题永远是中文」。
 */
enum class ShortcutCategory(val titleOf: (CpStrings) -> String) {
    PLAYBACK({ it.shortcuts.categoryPlayback }),
    MODE({ it.shortcuts.categoryMode }),
    PAGE({ it.shortcuts.categoryPage }),
    NAVIGATION({ it.shortcuts.categoryNavigation }),
}

/**
 * 一个可绑定的动作。
 *
 * [defaultBinding] 为 `null` 表示**默认就没绑**（用户自己去设置页绑一个）。
 *
 * ⚠️ [id] 是落盘键名的一部分，**改名等于把用户的绑定丢掉**；要改文案改 [labelOf] / [hintOf]。
 *
 * [labelOf] / [hintOf] 同样是取值函数，理由见 [ShortcutCategory]。
 */
enum class ShortcutAction(
    val id: String,
    val labelOf: (CpStrings) -> String,
    val category: ShortcutCategory,
    val defaultBinding: ShortcutBinding?,
    val hintOf: (CpStrings) -> String,
) {
    PLAY_PAUSE(
        id = "play_pause",
        labelOf = { it.shortcuts.actionPlayPause },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.SPACE),
        hintOf = { it.shortcuts.actionPlayPauseHint },
    ),
    PREV_TRACK(
        id = "prev_track",
        labelOf = { it.shortcuts.actionPrevTrack },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.LEFT, ctrl = true, shift = true),
        hintOf = { it.shortcuts.actionPrevTrackHint },
    ),
    NEXT_TRACK(
        id = "next_track",
        labelOf = { it.shortcuts.actionNextTrack },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.RIGHT, ctrl = true, shift = true),
        hintOf = { it.shortcuts.actionNextTrackHint },
    ),
    SEEK_BACKWARD(
        id = "seek_backward",
        labelOf = { it.shortcuts.actionSeekBackward },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.LEFT, ctrl = true),
        hintOf = { it.shortcuts.seekHint },
    ),
    SEEK_FORWARD(
        id = "seek_forward",
        labelOf = { it.shortcuts.actionSeekForward },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.RIGHT, ctrl = true),
        hintOf = { it.shortcuts.seekHint },
    ),
    VOLUME_UP(
        id = "volume_up",
        labelOf = { it.shortcuts.actionVolumeUp },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.UP, ctrl = true),
        hintOf = { it.shortcuts.actionVolumeUpHint },
    ),
    VOLUME_DOWN(
        id = "volume_down",
        labelOf = { it.shortcuts.actionVolumeDown },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.DOWN, ctrl = true),
        hintOf = { it.shortcuts.actionVolumeDownHint },
    ),
    TOGGLE_MUTE(
        id = "toggle_mute",
        labelOf = { it.shortcuts.actionToggleMute },
        category = ShortcutCategory.PLAYBACK,
        defaultBinding = ShortcutBinding(ShortcutKey.M),
        hintOf = { it.shortcuts.actionToggleMuteHint },
    ),
    TOGGLE_FAVORITE(
        id = "toggle_favorite",
        labelOf = { it.shortcuts.actionToggleFavorite },
        category = ShortcutCategory.MODE,
        defaultBinding = ShortcutBinding(ShortcutKey.L),
        hintOf = { it.shortcuts.actionToggleFavoriteHint },
    ),
    TOGGLE_SHUFFLE(
        id = "toggle_shuffle",
        labelOf = { it.shortcuts.actionToggleShuffle },
        category = ShortcutCategory.MODE,
        defaultBinding = ShortcutBinding(ShortcutKey.S),
        hintOf = { it.shortcuts.actionToggleShuffleHint },
    ),
    CYCLE_REPEAT(
        id = "cycle_repeat",
        labelOf = { it.shortcuts.actionCycleRepeat },
        category = ShortcutCategory.MODE,
        defaultBinding = ShortcutBinding(ShortcutKey.R),
        hintOf = { it.shortcuts.actionCycleRepeatHint },
    ),
    TOGGLE_LYRICS_TRANSLATION(
        id = "toggle_lyrics_translation",
        labelOf = { it.shortcuts.actionToggleLyricsTranslation },
        category = ShortcutCategory.MODE,
        defaultBinding = ShortcutBinding(ShortcutKey.T),
        hintOf = { it.shortcuts.actionToggleLyricsTranslationHint },
    ),
    PAGE_UP(
        id = "page_up",
        labelOf = { it.shortcuts.actionPageUp },
        category = ShortcutCategory.PAGE,
        defaultBinding = ShortcutBinding(ShortcutKey.PAGE_UP),
        hintOf = { it.shortcuts.actionPageUpHint },
    ),
    PAGE_DOWN(
        id = "page_down",
        labelOf = { it.shortcuts.actionPageDown },
        category = ShortcutCategory.PAGE,
        defaultBinding = ShortcutBinding(ShortcutKey.PAGE_DOWN),
        hintOf = { it.shortcuts.actionPageDownHint },
    ),
    SCROLL_TO_TOP(
        id = "scroll_to_top",
        labelOf = { it.shortcuts.actionScrollToTop },
        category = ShortcutCategory.PAGE,
        defaultBinding = ShortcutBinding(ShortcutKey.HOME),
        hintOf = { it.shortcuts.actionScrollToTopHint },
    ),
    SCROLL_TO_BOTTOM(
        id = "scroll_to_bottom",
        labelOf = { it.shortcuts.actionScrollToBottom },
        category = ShortcutCategory.PAGE,
        defaultBinding = ShortcutBinding(ShortcutKey.END),
        hintOf = { it.shortcuts.actionScrollToBottomHint },
    ),
    PREV_SUBPAGE(
        id = "prev_subpage",
        labelOf = { it.shortcuts.actionPrevSubpage },
        category = ShortcutCategory.PAGE,
        defaultBinding = ShortcutBinding(ShortcutKey.BRACKET_LEFT),
        hintOf = { it.shortcuts.actionPrevSubpageHint },
    ),
    NEXT_SUBPAGE(
        id = "next_subpage",
        labelOf = { it.shortcuts.actionNextSubpage },
        category = ShortcutCategory.PAGE,
        defaultBinding = ShortcutBinding(ShortcutKey.BRACKET_RIGHT),
        hintOf = { it.shortcuts.actionNextSubpageHint },
    ),
    REFRESH_PAGE(
        id = "refresh_page",
        labelOf = { it.shortcuts.actionRefreshPage },
        category = ShortcutCategory.PAGE,
        defaultBinding = ShortcutBinding(ShortcutKey.R, ctrl = true),
        hintOf = { it.shortcuts.actionRefreshPageHint },
    ),
    BACK(
        id = "back",
        labelOf = { it.shortcuts.actionBack },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.ESCAPE),
        hintOf = { it.shortcuts.actionBackHint },
    ),
    FORWARD(
        id = "forward",
        labelOf = { it.shortcuts.actionForward },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.RIGHT, alt = true),
        hintOf = { it.shortcuts.actionForwardHint },
    ),
    TOGGLE_PLAYER(
        id = "toggle_player",
        labelOf = { it.shortcuts.actionTogglePlayer },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.P),
        hintOf = { it.shortcuts.actionTogglePlayerHint },
    ),
    TOGGLE_QUEUE(
        id = "toggle_queue",
        labelOf = { it.shortcuts.actionToggleQueue },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.Q),
        hintOf = { it.shortcuts.actionToggleQueueHint },
    ),
    OPEN_SEARCH(
        id = "open_search",
        labelOf = { it.shortcuts.actionOpenSearch },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.F, ctrl = true),
        hintOf = { it.shortcuts.actionOpenSearchHint },
    ),
    FOCUS_GLOBAL_SEARCH(
        id = "focus_global_search",
        labelOf = { it.shortcuts.actionFocusGlobalSearch },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.K, ctrl = true),
        hintOf = { it.shortcuts.actionFocusGlobalSearchHint },
    ),
    OPEN_DOWNLOADS(
        id = "open_downloads",
        labelOf = { it.shortcuts.actionOpenDownloads },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.J, ctrl = true),
        hintOf = { it.shortcuts.actionOpenDownloadsHint },
    ),
    SWITCH_TAB_1(
        id = "switch_tab_1",
        labelOf = { it.shortcuts.actionSwitchTab1 },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.ONE, ctrl = true),
        hintOf = { it.shortcuts.actionSwitchTabHint },
    ),
    SWITCH_TAB_2(
        id = "switch_tab_2",
        labelOf = { it.shortcuts.actionSwitchTab2 },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.TWO, ctrl = true),
        hintOf = { it.shortcuts.actionSwitchTabHint },
    ),
    SWITCH_TAB_3(
        id = "switch_tab_3",
        labelOf = { it.shortcuts.actionSwitchTab3 },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.THREE, ctrl = true),
        hintOf = { it.shortcuts.actionSwitchTabHint },
    ),
    OPEN_SETTINGS(
        id = "open_settings",
        labelOf = { it.shortcuts.actionOpenSettings },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.COMMA, ctrl = true),
        hintOf = { it.shortcuts.actionOpenSettingsHint },
    ),
    OPEN_AI_ASSISTANT(
        id = "open_ai_assistant",
        labelOf = { it.shortcuts.actionOpenAiAssistant },
        category = ShortcutCategory.NAVIGATION,
        defaultBinding = ShortcutBinding(ShortcutKey.A, ctrl = true, shift = true),
        hintOf = { it.shortcuts.actionOpenAiAssistantHint },
    ),
    ;

    /**
     * 返回指定平台下的默认绑定：macOS 将默认的 `Ctrl` 映射为 Command（`⌘` / `meta`）。
     */
    fun defaultBindingFor(isMacOs: Boolean = isMacOsShortcutPlatform()): ShortcutBinding? {
        val base = defaultBinding ?: return null
        if (!isMacOs || !base.ctrl || base.meta) return base
        return base.copy(ctrl = false, meta = true)
    }

    companion object {
        fun of(id: String): ShortcutAction? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 落盘时用来表示「**已解绑**」的哨兵值。
 *
 * 必须与「没有落盘记录（= 用默认绑定）」区分开：没有它的话，「清除绑定」会把用户
 * 打回默认键位 —— 用户按下「清除」是想**关掉**这个快捷键，结果它又回来了，
 * 这在设置页里是纯粹的错误行为。
 */
const val UNBOUND_SHORTCUT_MARKER: String = "unbound"

/**
 * 找出**互相冲突**的动作 id（同一个「修饰键 + 主键」被两个以上动作占用）。
 *
 * 冲突不会让程序出错（派发取声明顺序靠前的那个），但用户会遇到「按下去反应的不是我想的那个」，
 * 所以设置页要把这些行标出来。纯函数：入参就是 `AppModel.shortcutBindingsFlow` 的值。
 */
fun findShortcutConflicts(bindings: Map<String, ShortcutBinding?>): Set<String> =
    bindings.entries
        .filter { it.value != null }
        .groupBy({ it.value!! }, { it.key })
        .values
        .filter { it.size > 1 }
        .flatten()
        .toSet()
