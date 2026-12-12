package cp.player.app.ui.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NavShortcutsTest {
    @Test
    fun `missing or blank value falls back to defaults`() {
        assertEquals(NavShortcuts.DEFAULT, NavShortcuts.decode(null))
        assertEquals(NavShortcuts.DEFAULT, NavShortcuts.decode(""))
        assertEquals(NavShortcuts.DEFAULT, NavShortcuts.decode("   "))
    }

    @Test
    fun `decode keeps order drops unknown keys and duplicates`() {
        assertEquals(
            listOf(NavShortcuts.RECENT, NavShortcuts.LIKED, NavShortcuts.DOWNLOADS),
            NavShortcuts.decode("recent,unknown,liked,recent,downloads"),
        )
    }

    @Test
    fun `sanitize tolerates whitespace and empty entries`() {
        assertEquals(
            listOf(NavShortcuts.LOCAL, NavShortcuts.MESSAGES),
            NavShortcuts.sanitize(listOf(" local ", "", ",", "messages", "local")),
        )
    }

    @Test
    fun `all keys are decodable and default covers all`() {
        assertEquals(NavShortcuts.ALL, NavShortcuts.decode(NavShortcuts.ALL.joinToString(",")))
        assertEquals(NavShortcuts.ALL.toSet(), NavShortcuts.DEFAULT.toSet())
        assertTrue(NavShortcuts.decode("nope,also-nope").isEmpty())
    }

    @Test
    fun `turning everything off round-trips through the sentinel`() {
        assertEquals(NavShortcuts.NONE, NavShortcuts.encode(emptyList()))
        assertTrue(NavShortcuts.decode(NavShortcuts.encode(emptyList())).isEmpty())
        assertEquals(
            listOf(NavShortcuts.INSIGHTS, NavShortcuts.MESSAGES),
            NavShortcuts.decode(NavShortcuts.encode(listOf(NavShortcuts.INSIGHTS, NavShortcuts.MESSAGES))),
        )
    }
}
