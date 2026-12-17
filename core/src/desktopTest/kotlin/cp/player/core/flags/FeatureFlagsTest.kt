package cp.player.core.flags

import cp.player.core.util.SettingsStorage
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [FeatureFlags] 与 [FlagStage] 求值契约测试。
 */
class FeatureFlagsTest {

    private class InMemorySettingsStorage : SettingsStorage {
        private val map = linkedMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }

        override fun remove(key: String) {
            map.remove(key)
        }

        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() {
            map.clear()
        }
    }

    @AfterTest
    fun resetFlags() {
        FeatureFlags.applyRemoteOverrides(emptyMap())
        FeatureFlags.configure(
            releaseChannel = "stable",
            isLocalRun = false,
            overrideStorage = InMemorySettingsStorage(),
        )
    }

    @Test
    fun `registry keys follow convention and stay unique and non-retired`() {
        val keys = FeatureFlag.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size, "FeatureFlag key 必须唯一: $keys")
        val pattern = Regex("^ff\\.[a-z0-9_]+\\.[a-z0-9_]+$")
        for (flag in FeatureFlag.entries) {
            assertTrue(pattern.matches(flag.key), "key 必须符合 ff.<domain>.<name> 规范: ${flag.key}")
            assertFalse(flag.key in FeatureFlags.RETIRED_FLAG_KEYS, "禁止复用已退役 key: ${flag.key}")
            assertTrue(flag.owner.isNotBlank(), "${flag.key} 缺少 owner")
            assertTrue(flag.expiresInVersion.isNotBlank(), "${flag.key} 缺少 expiresInVersion")
            assertTrue(flag.summary.isNotBlank(), "${flag.key} 缺少 summary")
        }
    }

    @Test
    fun `stage defaults match release channel matrix`() {
        assertFalse(FeatureFlags.resolve(FlagStage.HOLD, "stable", isLocalRun = false, overrideValue = null))
        assertFalse(FeatureFlags.resolve(FlagStage.HOLD, "debug", isLocalRun = true, overrideValue = null))

        assertFalse(FeatureFlags.resolve(FlagStage.DEV_ONLY, "stable", isLocalRun = false, overrideValue = null))
        assertTrue(FeatureFlags.resolve(FlagStage.DEV_ONLY, "stable", isLocalRun = true, overrideValue = null))
        assertTrue(FeatureFlags.resolve(FlagStage.DEV_ONLY, "debug", isLocalRun = false, overrideValue = null))

        assertFalse(FeatureFlags.resolve(FlagStage.BETA, "stable", isLocalRun = false, overrideValue = null))
        assertTrue(FeatureFlags.resolve(FlagStage.BETA, "beta", isLocalRun = false, overrideValue = null))

        assertTrue(FeatureFlags.resolve(FlagStage.ROLLOUT, "stable", isLocalRun = false, overrideValue = null))
        assertTrue(FeatureFlags.resolve(FlagStage.ROLLOUT, "debug", isLocalRun = false, overrideValue = null))

        assertFalse(FeatureFlags.resolve(FlagStage.RETIRED, "debug", isLocalRun = true, overrideValue = true, remoteOverride = true))
    }

    @Test
    fun `local overrides work in debug and are ignored in stable`() {
        val storage = InMemorySettingsStorage()
        FeatureFlags.configure(releaseChannel = "debug", isLocalRun = false, overrideStorage = storage)

        assertTrue(FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY))
        assertTrue(FeatureFlags.setOverride(FeatureFlag.A2UI_ENTRY, false))
        assertFalse(FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY))
        assertFalse(FeatureFlags.observe(FeatureFlag.A2UI_ENTRY).value)
        assertEquals("false", storage.getString(FeatureFlag.A2UI_ENTRY.key))

        // 切回 stable 渠道后，即使磁盘已有旧覆写，正式版也必须忽略。
        FeatureFlags.configure(releaseChannel = "stable", isLocalRun = false, overrideStorage = storage)
        assertTrue(FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY))
        assertFalse(FeatureFlags.setOverride(FeatureFlag.A2UI_ENTRY, false))
    }

    @Test
    fun `clearAllOverrides restores stage default`() {
        val storage = InMemorySettingsStorage()
        FeatureFlags.configure(releaseChannel = "debug", isLocalRun = true, overrideStorage = storage)
        assertTrue(FeatureFlags.setOverride(FeatureFlag.A2UI_ENTRY, false))
        assertFalse(FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY))

        FeatureFlags.clearAllOverrides()
        assertTrue(FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY))
        assertFalse(storage.contains(FeatureFlag.A2UI_ENTRY.key))
    }
}
