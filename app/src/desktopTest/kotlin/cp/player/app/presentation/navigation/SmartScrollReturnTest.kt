package cp.player.app.presentation.navigation

import cp.player.core.util.SettingsStorage
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmartScrollReturnTest {

    @AfterTest
    fun tearDown() {
        NavigationAnchorStore.clearAll()
    }

    @Test
    fun `pop returns to semantic anchor even when earlier items were inserted`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-50",
            prevNeighborKey = "track-49",
            nextNeighborKey = "track-51",
            index = 50,
            offsetPx = 18,
            focusedItemKey = "track-50",
            exitReason = ExitReason.NAVIGATED_FORWARD,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        // 顶部新插入了 3 条，track-50 实际跑到了 index 53
        val currentKeys = List(60) { i ->
            when {
                i < 3 -> "new-$i"
                else -> "track-${i - 3}"
            }
        }
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 5_000L,
                currentItemKeys = currentKeys,
            ),
        )

        val restore = assertIs<ReturnStrategy.RestoreAnchor>(strategy)
        assertEquals(53, restore.targetIndex)
        assertEquals(18, restore.offsetPx)
        assertEquals("track-50", restore.anchorKey)
        assertEquals("track-50", restore.highlightKey)
    }

    @Test
    fun `pop reconciles to next neighbor when anchor item was deleted`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-20",
            prevNeighborKey = "track-19",
            nextNeighborKey = "track-21",
            index = 20,
            offsetPx = 24,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val keys = (0 until 40).filter { it != 20 }.map { "track-$it" }
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 2_000L,
                currentItemKeys = keys,
            ),
        )

        val restore = assertIs<ReturnStrategy.RestoreAnchor>(strategy)
        assertEquals(keys.indexOf("track-21"), restore.targetIndex)
        assertEquals(0, restore.offsetPx)
        assertTrue(restore.reconciledFromDeletion)
    }

    @Test
    fun `returning from player follows new track when user left near playback`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-10",
            index = 10,
            offsetPx = 0,
            exitReason = ExitReason.OPENED_PLAYER,
            playbackContext = PlaybackExitContext(
                queueSourceKey = "100",
                trackId = "track-12",
                trackIndex = 12,
            ),
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val keys = (0 until 40).map { "track-$it" }
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 15_000L,
                currentQueueSourceKey = "100",
                currentPlayingTrackId = "track-18",
                currentPlayingTrackIndex = 18,
                currentItemKeys = keys,
            ),
        )

        val follow = assertIs<ReturnStrategy.FollowPlayback>(strategy)
        assertEquals(18, follow.targetIndex)
        assertEquals("track-18", follow.trackId)
        assertTrue(follow.highlight)
    }

    @Test
    fun `returning keeps distant browsing position and offers jump pill when playback advanced`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-80",
            index = 80,
            offsetPx = 12,
            exitReason = ExitReason.NAVIGATED_FORWARD,
            focusedItemKey = "track-80",
            playbackContext = PlaybackExitContext(
                queueSourceKey = "100",
                trackId = "track-12",
                trackIndex = 12,
            ),
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val keys = (0 until 100).map { "track-$it" }
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 15_000L,
                currentQueueSourceKey = "100",
                currentPlayingTrackId = "track-18",
                currentPlayingTrackIndex = 18,
                currentItemKeys = keys,
            ),
        )

        val restore = assertIs<ReturnStrategy.RestoreAnchor>(strategy)
        assertEquals(80, restore.targetIndex)
        assertEquals("track-18", restore.jumpToPlayingTrackId)
        assertEquals(18, restore.jumpToPlayingIndex)
    }

    @Test
    fun `reentering long playlist offers resume pill instead of forcing scroll`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-35",
            index = 35,
            offsetPx = 8,
            totalItemCount = 80,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val keys = (0 until 80).map { "track-$it" }
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.REENTER,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 60_000L,
                currentItemKeys = keys,
            ),
        )

        val pill = assertIs<ReturnStrategy.OfferResumePill>(strategy)
        assertEquals(35, pill.targetIndex)
        assertEquals(36, pill.displayPositionHint)
    }

    @Test
    fun `source or account generation change resets position to top`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "tab:library",
            anchorKey = "pl-9",
            index = 9,
            sourceGen = 2L,
            accountGen = 5L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val afterSourceSwitch = ReturnIntentPredictor.predict(
            snapshot,
            ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 3L,
                currentAccountGen = 5L,
                nowMs = 2_000L,
            ),
        )
        val afterAccountSwitch = ReturnIntentPredictor.predict(
            snapshot,
            ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 2L,
                currentAccountGen = 6L,
                nowMs = 2_000L,
            ),
        )
        assertIs<ReturnStrategy.StayAtTop>(afterSourceSwitch)
        assertIs<ReturnStrategy.StayAtTop>(afterAccountSwitch)
    }

    @Test
    fun `reentering playlist prefers jump to playing when the track is in the list`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-10",
            index = 10,
            totalItemCount = 80,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val keys = (0 until 80).map { "track-$it" }
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.REENTER,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 60_000L,
                currentPlayingTrackId = "track-40",
                currentItemKeys = keys,
            ),
        )

        val pill = assertIs<ReturnStrategy.OfferResumePill>(strategy)
        assertEquals(10, pill.targetIndex)
        assertEquals("track-40", pill.jumpToPlayingTrackId)
        assertEquals(40, pill.jumpToPlayingIndex)
    }

    @Test
    fun `reentering playlist keeps resume pill when playing track is nearby`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-10",
            index = 10,
            totalItemCount = 80,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val keys = (0 until 80).map { "track-$it" }
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.REENTER,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 60_000L,
                currentPlayingTrackId = "track-12",
                currentItemKeys = keys,
            ),
        )

        val pill = assertIs<ReturnStrategy.OfferResumePill>(strategy)
        assertNull(pill.jumpToPlayingTrackId)
        assertEquals(11, pill.displayPositionHint)
    }

    @Test
    fun `scroll deep resume without meaningful item index falls back to generic hint`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "page:settings",
            scrollValuePx = 900,
            viewportFraction = 0.3f,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.REENTER,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 60_000L,
            ),
        )

        val pill = assertIs<ReturnStrategy.OfferResumePill>(strategy)
        assertEquals(0, pill.displayPositionHint)
        assertNull(pill.jumpToPlayingTrackId)
    }

    @Test
    fun `pop offers jump pill whenever current track is far from restored anchor`() {
        val snapshot = PageAnchorSnapshot(
            routeKey = "playlist:100",
            anchorKey = "track-60",
            index = 60,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val keys = (0 until 80).map { "track-$it" }
        val strategy = ReturnIntentPredictor.predict(
            snapshot,
            ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 2_000L,
                currentPlayingTrackId = "track-12",
                currentItemKeys = keys,
            ),
        )

        val restore = assertIs<ReturnStrategy.RestoreAnchor>(strategy)
        assertEquals(60, restore.targetIndex)
        assertEquals("track-12", restore.jumpToPlayingTrackId)
        assertEquals(12, restore.jumpToPlayingIndex)
    }

    @Test
    fun `anchor store persists eligible long list snapshots across reload`() {
        val mem = mutableMapOf<String, String>()
        val fakeStorage = object : SettingsStorage {
            override fun getString(key: String, default: String?): String? = mem[key] ?: default
            override fun putString(key: String, value: String?) {
                if (value == null) mem.remove(key) else mem[key] = value
            }
            override fun remove(key: String) {
                mem.remove(key)
            }
            override fun contains(key: String): Boolean = key in mem
            override fun clear() {
                mem.clear()
            }
        }
        NavigationAnchorStore.configureStorage(fakeStorage)
        NavigationAnchorStore.save(
            PageAnchorSnapshot(
                routeKey = "playlist:999",
                anchorKey = "track-42",
                index = 42,
                offsetPx = 10,
                totalItemCount = 120,
                sourceGen = 1L,
                accountGen = 1L,
                savedAtMs = 12345L,
                userScrolled = true,
            ),
        )
        // 模拟冷启动重新加载
        NavigationAnchorStore.configureStorage(fakeStorage)
        val restored = NavigationAnchorStore.get("playlist:999")
        assertEquals(42, restored?.index)
        assertEquals("track-42", restored?.anchorKey)

        NavigationAnchorStore.clearRoute("playlist:999")
        assertNull(NavigationAnchorStore.get("playlist:999"))
    }

    @Test
    fun `cross layout migrates scroll section from desktop ScrollColumn to mobile LazyColumn`() {
        val desktopSnap = PageAnchorSnapshot(
            routeKey = "tab:home",
            sectionId = "ranking",
            scrollValuePx = 920,
            viewportFraction = 0.45f,
            sourceGen = 1L,
            accountGen = 1L,
            savedAtMs = 1_000L,
            userScrolled = true,
        )
        val mobileKeys = listOf("daily", "radio", "recent", "banner", "discovery", "discovery_row", "ranking", "ranking_row")
        val strategy = ReturnIntentPredictor.predict(
            snapshot = desktopSnap,
            ctx = ReturnContext(
                mode = ReturnMode.POP,
                currentSourceGen = 1L,
                currentAccountGen = 1L,
                nowMs = 2_000L,
                currentItemKeys = mobileKeys,
            ),
        )

        val restore = assertIs<ReturnStrategy.RestoreAnchor>(strategy)
        assertEquals(mobileKeys.indexOf("ranking"), restore.targetIndex)
    }
}
