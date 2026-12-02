package cp.player.app.shortcut

import androidx.compose.ui.input.key.Key
import cp.player.app.i18n.CpStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 桌面/外接键盘快捷键模型的不变量。
 */
class ShortcutBindingTest {

    // ---------------------------------------------------------------- 按键白名单

    @Test
    fun `every shortcut key has a unique token and a unique physical key`() {
        val tokens = ShortcutKey.entries.map { it.token }
        assertEquals(tokens.size, tokens.toSet().size, "token 重复会让落盘后的绑定解析到错误的键：$tokens")

        val keys = ShortcutKey.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size, "两个 ShortcutKey 指向同一个物理键，反查会拿到不确定的那个")
    }

    @Test
    fun `ofKey and ofToken round trip`() {
        ShortcutKey.entries.forEach { shortcutKey ->
            assertEquals(shortcutKey, ShortcutKey.ofKey(shortcutKey.key))
            assertEquals(shortcutKey, ShortcutKey.ofToken(shortcutKey.token))
        }
        assertNull(ShortcutKey.ofToken("no_such_key"))
    }

    @Test
    fun `page operation keys have expected tokens and labels`() {
        val zh = CpStrings.zh
        val en = CpStrings.en
        assertEquals("page_up", ShortcutKey.PAGE_UP.token)
        assertEquals("page_down", ShortcutKey.PAGE_DOWN.token)
        assertEquals("home", ShortcutKey.HOME.token)
        assertEquals("end", ShortcutKey.END.token)
        assertEquals("PageUp", ShortcutKey.PAGE_UP.labelOf(en))
        assertEquals("PageDown", ShortcutKey.PAGE_DOWN.labelOf(zh))
    }

    // ---------------------------------------------------------------- 序列化

    @Test
    fun `serialize and parse round trip`() {
        val samples = listOf(
            ShortcutBinding(ShortcutKey.SPACE),
            ShortcutBinding(ShortcutKey.RIGHT, ctrl = true, shift = true),
            ShortcutBinding(ShortcutKey.LEFT, ctrl = true),
            ShortcutBinding(ShortcutKey.COMMA, ctrl = true),
            ShortcutBinding(ShortcutKey.COMMA, meta = true),
            ShortcutBinding(ShortcutKey.PAGE_UP),
            ShortcutBinding(ShortcutKey.PAGE_DOWN, shift = true),
            ShortcutBinding(ShortcutKey.F5, shift = true, alt = true),
        )
        samples.forEach { binding ->
            val raw = binding.serialize()
            assertEquals(binding, ShortcutBinding.parse(raw), "往返后变了：$raw")
        }
        assertEquals("ctrl+shift+right", ShortcutBinding(ShortcutKey.RIGHT, ctrl = true, shift = true).serialize())
        assertEquals("space", ShortcutBinding(ShortcutKey.SPACE).serialize())
    }

    @Test
    fun `parse rejects garbage instead of guessing`() {
        assertNull(ShortcutBinding.parse(null))
        assertNull(ShortcutBinding.parse(""))
        assertNull(ShortcutBinding.parse("ctrl+"))
        assertNull(ShortcutBinding.parse("ctrl+nosuchkey"))
        // 「已解绑」哨兵不是绑定：调用方要能把它与「没记录」分开处理。
        assertNull(ShortcutBinding.parse(UNBOUND_SHORTCUT_MARKER))
    }

    @Test
    fun `display name lists modifiers then the key`() {
        val zh = CpStrings.zh
        assertEquals("Ctrl + Shift + ←", ShortcutBinding(ShortcutKey.LEFT, ctrl = true, shift = true).displayName(zh))
        assertEquals("Alt + F5", ShortcutBinding(ShortcutKey.F5, alt = true).displayName(zh))
        assertEquals("空格", ShortcutBinding(ShortcutKey.SPACE).displayName(zh))
    }

    @Test
    fun `key names follow the language`() {
        val en = CpStrings.en
        assertEquals("Ctrl + Space", ShortcutBinding(ShortcutKey.SPACE, ctrl = true).displayName(en))
        assertEquals("Enter", ShortcutBinding(ShortcutKey.ENTER).displayName(en))
        assertEquals("Backspace", ShortcutBinding(ShortcutKey.BACKSPACE).displayName(en))
        assertEquals("F5", ShortcutKey.F5.labelOf(en))
        assertEquals("F5", ShortcutKey.F5.labelOf(CpStrings.zh))
    }

    // ---------------------------------------------------------------- 匹配

    @Test
    fun `matching is exact - a prefix binding does not swallow a longer one`() {
        val seekForward = ShortcutBinding(ShortcutKey.RIGHT, ctrl = true)
        val nextTrack = ShortcutBinding(ShortcutKey.RIGHT, ctrl = true, shift = true)

        assertTrue(seekForward.matches(Key.DirectionRight, ctrl = true, shift = false, alt = false))
        assertFalse(
            seekForward.matches(Key.DirectionRight, ctrl = true, shift = true, alt = false),
            "Ctrl+→ 不该被 Ctrl+Shift+→ 触发 —— 否则「下一首」永远按不到",
        )
        assertTrue(nextTrack.matches(Key.DirectionRight, ctrl = true, shift = true, alt = false))
        assertFalse(nextTrack.matches(Key.DirectionRight, ctrl = true, shift = false, alt = false))
    }

    @Test
    fun `an unmodified binding is not triggered while a modifier is held`() {
        val shuffle = ShortcutBinding(ShortcutKey.S)
        assertTrue(shuffle.matches(Key.S, ctrl = false, shift = false, alt = false))
        assertFalse(shuffle.matches(Key.S, ctrl = true, shift = false, alt = false))
        assertFalse(shuffle.matches(Key.S, ctrl = false, shift = true, alt = false))
        assertFalse(shuffle.matches(Key.S, ctrl = false, shift = false, alt = false, meta = true))
    }

    // ---------------------------------------------------------------- 动作清单

    @Test
    fun `action ids are unique and every hint explains something`() {
        val ids = ShortcutAction.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "动作 id 重复会互相覆盖落盘值：$ids")
        val cjk = Regex("[\\u4e00-\\u9fff]")
        listOf(CpStrings.zh, CpStrings.en).forEach { strings ->
            ShortcutAction.entries.forEach { action ->
                assertTrue(
                    action.labelOf(strings).isNotBlank(),
                    "id=${action.id} 在 ${strings.language.screenTitle} 下缺动作名",
                )
                assertTrue(
                    action.hintOf(strings).isNotBlank(),
                    "id=${action.id} 在 ${strings.language.screenTitle} 下缺说明",
                )
                if (strings === CpStrings.en) {
                    assertFalse(
                        cjk.containsMatchIn(action.labelOf(strings)),
                        "id=${action.id} en label contains CJK: ${action.labelOf(strings)}",
                    )
                    assertFalse(
                        cjk.containsMatchIn(action.hintOf(strings)),
                        "id=${action.id} en hint contains CJK: ${action.hintOf(strings)}",
                    )
                }
            }
            ShortcutCategory.entries.forEach { category ->
                assertTrue(category.titleOf(strings).isNotBlank(), "分组 ${category.name} 缺标题")
                if (strings === CpStrings.en) {
                    assertFalse(
                        cjk.containsMatchIn(category.titleOf(strings)),
                        "category=${category.name} en title contains CJK: ${category.titleOf(strings)}",
                    )
                }
            }
        }
        assertEquals(ShortcutAction.BACK, ShortcutAction.of("back"))
        assertTrue(ShortcutCategory.PAGE in ShortcutCategory.entries)
        assertEquals(ShortcutBinding(ShortcutKey.PAGE_UP), ShortcutAction.PAGE_UP.defaultBinding)
        assertEquals(ShortcutBinding(ShortcutKey.PAGE_DOWN), ShortcutAction.PAGE_DOWN.defaultBinding)
        assertEquals(ShortcutBinding(ShortcutKey.HOME), ShortcutAction.SCROLL_TO_TOP.defaultBinding)
        assertEquals(ShortcutBinding(ShortcutKey.END), ShortcutAction.SCROLL_TO_BOTTOM.defaultBinding)
    }

    @Test
    fun `default bindings do not collide with each other on desktop or macOS`() {
        val byBinding = ShortcutAction.entries
            .mapNotNull { action -> action.defaultBindingFor(isMacOs = false)?.let { it to action } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
        assertTrue(
            byBinding.isEmpty(),
            "默认键位撞车会让其中一个动作永远按不到（编译器不会提醒）：$byBinding",
        )
    }

    @Test
    fun `every default binding respects the escape-is-back convention`() {
        val escapeUsersDesktop = ShortcutAction.entries.filter {
            it.defaultBindingFor(isMacOs = false)?.key == ShortcutKey.ESCAPE
        }
        val escapeUsersMac = ShortcutAction.entries.filter {
            it.defaultBindingFor(isMacOs = true)?.key == ShortcutKey.ESCAPE
        }
        assertEquals(listOf(ShortcutAction.BACK), escapeUsersDesktop)
        assertEquals(listOf(ShortcutAction.BACK), escapeUsersMac)
    }

    // ---------------------------------------------------------------- 冲突检测

    @Test
    fun `conflict detection reports exactly the actions sharing a binding`() {
        val bindings = mapOf(
            "a" to ShortcutBinding(ShortcutKey.K, ctrl = true),
            "b" to ShortcutBinding(ShortcutKey.K, ctrl = true),
            "c" to ShortcutBinding(ShortcutKey.J),
            "d" to null,
        )
        assertEquals(setOf("a", "b"), findShortcutConflicts(bindings))
    }

    @Test
    fun `unbound and distinct bindings never conflict`() {
        val bindings = mapOf(
            "a" to null,
            "b" to null,
            "c" to ShortcutBinding(ShortcutKey.K),
            "d" to ShortcutBinding(ShortcutKey.J),
        )
        assertTrue(findShortcutConflicts(bindings).isEmpty())
    }

    @Test
    fun `a parsed binding is comparable with a constructed one`() {
        val parsed = assertNotNull(ShortcutBinding.parse("ctrl+shift+right"))
        assertEquals(ShortcutBinding(ShortcutKey.RIGHT, ctrl = true, shift = true), parsed)
    }

    @Test
    fun `macOS uses Command (meta) for default bindings, display names, and reserves system chords`() {
        val zh = CpStrings.zh
        val en = CpStrings.en
        val macBinding = ShortcutBinding(ShortcutKey.COMMA, meta = true)
        assertEquals("meta+comma", macBinding.serialize())
        assertEquals(macBinding, ShortcutBinding.parse("meta+comma"))
        assertEquals(macBinding, ShortcutBinding.parse("cmd+comma"))
        assertEquals("⌘ + ,", macBinding.displayName(zh, isMacOs = true))
        assertEquals("Option + ⌘ + ←", ShortcutBinding(ShortcutKey.LEFT, alt = true, meta = true).displayName(en, isMacOs = true))
        assertEquals(macBinding, ShortcutAction.OPEN_SETTINGS.defaultBindingFor(isMacOs = true))
        assertEquals(ShortcutBinding(ShortcutKey.F, meta = true), ShortcutAction.OPEN_SEARCH.defaultBindingFor(isMacOs = true))
        assertEquals(ShortcutBinding(ShortcutKey.R, meta = true), ShortcutAction.REFRESH_PAGE.defaultBindingFor(isMacOs = true))

        val macDefaults = ShortcutAction.entries
            .mapNotNull { action -> action.defaultBindingFor(isMacOs = true)?.let { it to action } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
        assertTrue(macDefaults.isEmpty(), "macOS 默认快捷键不能互相冲突：$macDefaults")

        val reservedMacChords = setOf(
            ShortcutBinding(ShortcutKey.Q, meta = true),
            ShortcutBinding(ShortcutKey.W, meta = true),
            ShortcutBinding(ShortcutKey.M, meta = true),
            ShortcutBinding(ShortcutKey.H, meta = true),
            ShortcutBinding(ShortcutKey.F, ctrl = true, meta = true),
        )
        ShortcutAction.entries.forEach { action ->
            val binding = action.defaultBindingFor(isMacOs = true)
            if (binding != null) {
                assertFalse(
                    binding in reservedMacChords,
                    "macOS 默认快捷键不得占用系统保留组合：$action -> $binding",
                )
            }
        }
    }
}
