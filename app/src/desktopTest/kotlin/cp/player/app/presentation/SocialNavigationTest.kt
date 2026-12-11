package cp.player.app.presentation

import cp.player.core.BackendState
import cp.player.core.provider.BackendProvider
import cp.player.core.provider.ProviderType
import cp.player.sdk.ExtendedCapability
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SocialNavigationTest {
    private fun fakeProvider(id: String): BackendProvider = object : BackendProvider {
        override val id: String = id
        override val name: String = id
        override val version: String = "1"
        override val type: ProviderType = ProviderType.SCRIPT
        override val updateUrl: String? = null
        override val targetAppPackage: String? = null
        override val contract: String = "kmp-sdk-v1"
    }

    @Test
    fun `partial capabilities do not open unrelated screens`() {
        val operations = listOf(
            ExtendedCapability.GETUSEREVENTS,
            ExtendedCapability.GETUNREADCOUNT,
            ExtendedCapability.GETMESSAGEHISTORY,
        )
        assertEquals(SocialAvailability.Available, SocialFeature.UserFeed.fromOperations(operations))
        assertEquals(SocialAvailability.Unsupported, SocialFeature.Feed.fromOperations(operations))
        assertEquals(SocialAvailability.Unsupported, SocialFeature.Inbox.fromOperations(operations))
        assertEquals(
            SocialAvailability.Available,
            SocialFeature.Inbox.fromOperations(listOf(ExtendedCapability.GETRECENTCONTACTS)),
        )
    }

    @Test
    fun `stale session capabilities never answer for the current provider`() {
        val provider = fakeProvider("netease")
        val stale = SocialCapabilities(
            provider = provider,
            sourceGeneration = 1,
            accountGeneration = 0,
            sessionRevision = 7L,
            operations = listOf(ExtendedCapability.GETEVENTS),
        )
        fun availability(sessionRevision: Long) = SocialFeature.Feed.availability(
            provider = provider,
            state = BackendState.Ready(provider),
            capabilities = stale,
            sourceGeneration = 1,
            accountGeneration = 0,
            sessionRevision = sessionRevision,
        )
        assertEquals(SocialAvailability.Available, availability(sessionRevision = 7L))
        // 会话代际前进（凭据/设置变更退休、或频繁切源）后，旧判定只能是 Loading，不能冒充当前音源能力。
        assertEquals(SocialAvailability.Loading, availability(sessionRevision = 8L))
    }

    @Test
    fun `search replacement resumes when the saved preference becomes applicable`() {
        val preference = SocialNavigation(
            feed = SocialFeature.Feed.availability(null, BackendState.Initializing),
            inbox = SocialAvailability.Unsupported,
            replaceSearch = true,
            hideDynamic = false,
            hideMessages = false,
        )
        assertEquals(SocialAvailability.Loading, preference.feed)
        assertEquals(SocialAvailability.NoProvider, SocialFeature.Feed.availability(null, BackendState.NoProvider))
        assertFalse(preference.dynamicAsTab)
        val ready = preference.copy(feed = SocialAvailability.Available, inbox = SocialAvailability.Available)
        assertTrue(ready.dynamicAsTab)
        assertFalse(ready.copy(hideDynamic = true).dynamicAsTab)
        assertFalse(ready.copy(feed = SocialAvailability.Unsupported).dynamicAsTab)
        assertTrue(ready.showMessages)
        assertFalse(ready.copy(hideMessages = true).showMessages)
    }
}
