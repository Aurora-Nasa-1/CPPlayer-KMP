package cp.player.app.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerCoverScopeTest {

    @Test
    fun `默认范围保持历史行为_只让大播放器跟随封面`() {
        assertEquals(PlayerCoverScope.FULL, PlayerCoverScope.DEFAULT)
        assertFalse(PlayerCoverScope.DEFAULT.appliesToMini())
        assertTrue(PlayerCoverScope.DEFAULT.appliesToFull())
    }

    @Test
    fun `四种范围的迷你与大播放器开关真值表`() {
        assertFalse(PlayerCoverScope.OFF.appliesToMini())
        assertFalse(PlayerCoverScope.OFF.appliesToFull())
        assertTrue(PlayerCoverScope.MINI.appliesToMini())
        assertFalse(PlayerCoverScope.MINI.appliesToFull())
        assertFalse(PlayerCoverScope.FULL.appliesToMini())
        assertTrue(PlayerCoverScope.FULL.appliesToFull())
        assertTrue(PlayerCoverScope.BOTH.appliesToMini())
        assertTrue(PlayerCoverScope.BOTH.appliesToFull())
    }

    @Test
    fun `迷你播放器种子只在范围允许时生效`() {
        val seed = Color.Red
        assertEquals(seed, coverSeedForMini(PlayerCoverScope.MINI, seed))
        assertEquals(seed, coverSeedForMini(PlayerCoverScope.BOTH, seed))
        assertNull(coverSeedForMini(PlayerCoverScope.OFF, seed))
        assertNull(coverSeedForMini(PlayerCoverScope.FULL, seed))
    }

    @Test
    fun `非法存储值回退到默认范围`() {
        assertEquals(PlayerCoverScope.FULL, PlayerCoverScope.fromPreference(null))
        assertEquals(PlayerCoverScope.FULL, PlayerCoverScope.fromPreference("not-a-scope"))
        assertEquals(PlayerCoverScope.MINI, PlayerCoverScope.fromPreference("MINI"))
    }
}
