package cp.player.app

import cp.player.core.util.SettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnboardingVersionPolicyTest {

    private class MapSettings(
        initial: Map<String, String> = emptyMap(),
    ) : SettingsStorage {
        private val map = initial.toMutableMap()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() { map.clear() }
    }

    @Test
    fun `fresh install does not mark onboarding done`() {
        val storage = MapSettings()
        assertFalse(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))
        assertFalse(OnboardingVersionPolicy.isOnboardingDone(storage))
        assertNull(storage.getString(OnboardingVersionPolicy.KEY_ONBOARDING_VERSION))
    }

    @Test
    fun `legacy 1x install without recorded version retriggers onboarding when upgrading to 2x`() {
        val storage = MapSettings(
            mapOf(OnboardingVersionPolicy.KEY_ONBOARDING_DONE to "true"),
        )

        assertFalse(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))
        assertFalse(OnboardingVersionPolicy.isOnboardingDone(storage))
        // 在用户真正完成/跳过 2.x 引导前不写入 2.0.0，避免中途强退后下次启动跳过引导
        assertNull(storage.getString(OnboardingVersionPolicy.KEY_ONBOARDING_VERSION))

        // 中途退出再打开 2.0.0 仍需走引导
        assertFalse(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))

        // 完成或跳过后记录 2.0.0，后续升级不再重弹
        OnboardingVersionPolicy.markOnboardingDone(storage, done = true, currentVersionName = "2.0.0")
        assertTrue(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))
        assertTrue(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.1.0"))
    }

    @Test
    fun `1x install with recorded 1x version retriggers onboarding when upgrading to 2x prerelease or stable`() {
        val storage = MapSettings(
            mapOf(
                OnboardingVersionPolicy.KEY_ONBOARDING_DONE to "true",
                OnboardingVersionPolicy.KEY_ONBOARDING_VERSION to "1.9.4",
            ),
        )

        assertFalse(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0-beta.1"))
        assertFalse(OnboardingVersionPolicy.isOnboardingDone(storage))

        OnboardingVersionPolicy.markOnboardingDone(storage, done = true, currentVersionName = "2.0.0-beta.1")
        assertEquals("2.0.0-beta.1", storage.getString(OnboardingVersionPolicy.KEY_ONBOARDING_VERSION))
        assertTrue(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))
    }

    @Test
    fun `legacy 1x install upgrading within 1x does not retrigger and backfills version`() {
        val storage = MapSettings(
            mapOf(OnboardingVersionPolicy.KEY_ONBOARDING_DONE to "true"),
        )

        assertTrue(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "1.9.5"))
        assertTrue(OnboardingVersionPolicy.isOnboardingDone(storage))
        assertEquals("1.9.5", storage.getString(OnboardingVersionPolicy.KEY_ONBOARDING_VERSION))

        // 之后再从 1.9.5 升到 2.0.0 时正常重弹一次
        assertFalse(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))
    }

    @Test
    fun `fresh 2x install completing onboarding does not retrigger on subsequent launches`() {
        val storage = MapSettings()
        assertFalse(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))

        OnboardingVersionPolicy.markOnboardingDone(storage, done = true, currentVersionName = "v2.0.0+42")
        assertEquals("2.0.0", storage.getString(OnboardingVersionPolicy.KEY_ONBOARDING_VERSION))
        assertTrue(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.0.0"))
        assertTrue(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "2.4.1"))
        assertTrue(OnboardingVersionPolicy.resolveAndMigrateOnStartup(storage, "3.0.0"))
    }

    @Test
    fun `marking onboarding undone clears recorded version`() {
        val storage = MapSettings()
        OnboardingVersionPolicy.markOnboardingDone(storage, done = true, currentVersionName = "2.0.0")
        assertTrue(OnboardingVersionPolicy.isOnboardingDone(storage))
        assertEquals("2.0.0", storage.getString(OnboardingVersionPolicy.KEY_ONBOARDING_VERSION))

        OnboardingVersionPolicy.markOnboardingDone(storage, done = false, currentVersionName = "2.0.0")
        assertFalse(OnboardingVersionPolicy.isOnboardingDone(storage))
        assertNull(storage.getString(OnboardingVersionPolicy.KEY_ONBOARDING_VERSION))
    }
}
