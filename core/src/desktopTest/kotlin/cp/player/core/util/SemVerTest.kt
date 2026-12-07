package cp.player.core.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SemVerTest {

    @Test
    fun `compare handles prefixes prerelease and numeric segments`() {
        assertEquals(0, SemVer.compare("1.5.8", "v1.5.8"))
        assertEquals(0, SemVer.compare("debug-v1.14.2+12", "1.14.2"))
        assertTrue(SemVer.compare("1.10.0", "1.9.9") > 0)
        assertTrue(SemVer.compare("1.5.9", "1.5.9-beta.1") > 0)
        assertTrue(SemVer.compare("1.5.9-beta.2", "1.5.9-beta.1") > 0)
        assertTrue(SemVer.compare("1.5.9-beta.10", "1.5.9-beta.2") > 0)
        assertTrue(SemVer.compare("1.5.9-beta.1", "1.5.9-alpha.1") > 0)
    }

    @Test
    fun `isInRange checks inclusive lower and exclusive upper bounds`() {
        assertTrue(SemVer.isInRange("1.20.0", minInclusive = "1.20.0", maxExclusive = "1.21.0"))
        assertFalse(SemVer.isInRange("1.19.9", minInclusive = "1.20.0", maxExclusive = "1.21.0"))
        assertFalse(SemVer.isInRange("1.21.0", minInclusive = "1.20.0", maxExclusive = "1.21.0"))
        assertTrue(SemVer.isInRange("1.21.0", minInclusive = "1.20.0", maxInclusive = "1.21.0"))
    }
}
