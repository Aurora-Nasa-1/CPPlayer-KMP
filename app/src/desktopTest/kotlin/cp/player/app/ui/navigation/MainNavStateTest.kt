package cp.player.app.ui.navigation

import cp.player.app.presentation.navigation.AppRoute
import cp.player.core.music.PlaylistSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MainNavStateTest {
    private val samplePlaylist = PlaylistSummary(
        id = 1001L,
        name = "Test Playlist",
        coverUrl = null,
        trackCount = 12,
        creatorName = "Tester",
    )

    @Test
    fun `switching away from Library playlist and tapping Library tab returns to Library root`() {
        val nav = MainNavState()
        nav.selectTab(MainDestination.Library)
        nav.push(AppRoute.PlaylistDetail(samplePlaylist))
        assertIs<AppRoute.PlaylistDetail>((nav.activeEntry as AppNavKey.Route).route)

        nav.selectTab(MainDestination.Home)
        assertIs<AppNavKey.TabHome>(nav.activeEntry)

        nav.selectTab(MainDestination.Library)
        assertEquals(MainDestination.Library, nav.currentDestination)
        assertEquals(1, nav.activeStackSize)
        assertIs<AppRoute.Library>((nav.activeEntry as AppNavKey.Route).route)
    }

    @Test
    fun `switching away from Home playlist via destination and tapping Home tab returns to Home root`() {
        val nav = MainNavState()
        nav.push(AppRoute.PlaylistDetail(samplePlaylist))
        assertIs<AppRoute.PlaylistDetail>((nav.activeEntry as AppNavKey.Route).route)

        nav.selectDestination(MainDestination.Settings)
        assertEquals(MainDestination.Settings, nav.currentDestination)

        nav.selectTab(MainDestination.Home)
        assertEquals(MainDestination.Home, nav.currentDestination)
        assertEquals(1, nav.activeStackSize)
        assertIs<AppNavKey.TabHome>(nav.activeEntry)
    }

    @Test
    fun `reselecting a secondary destination pops its stale sub-route back to root`() {
        val nav = MainNavState()
        val dest = MainDestination.Playlist(samplePlaylist)
        nav.selectDestination(dest)
        nav.push(AppRoute.AlbumDetail(albumId = 42L))
        assertIs<AppRoute.AlbumDetail>((nav.activeEntry as AppNavKey.Route).route)

        nav.selectTab(MainDestination.Home)
        nav.selectDestination(dest)

        assertEquals(dest, nav.currentDestination)
        assertEquals(1, nav.activeStackSize)
        assertIs<AppRoute.PlaylistDetail>((nav.activeEntry as AppNavKey.Route).route)
    }

    @Test
    fun `popping back from secondary destination still restores previous tab sub-route`() {
        val nav = MainNavState()
        nav.push(AppRoute.PlaylistDetail(samplePlaylist))
        nav.selectDestination(MainDestination.Settings)

        assertTrue(nav.pop())
        assertEquals(MainDestination.Home, nav.currentDestination)
        assertEquals(2, nav.activeStackSize)
        assertIs<AppRoute.PlaylistDetail>((nav.activeEntry as AppNavKey.Route).route)
    }

    @Test
    fun `selectedTabKey is null on non-primary destinations`() {
        val nav = MainNavState()
        assertEquals("home", nav.selectedTabKey)

        nav.selectTab(MainDestination.Search)
        assertEquals("search", nav.selectedTabKey)

        nav.selectDestination(MainDestination.Settings)
        assertNull(nav.selectedTabKey)

        nav.selectDestination(MainDestination.Playlist(samplePlaylist))
        assertNull(nav.selectedTabKey)

        nav.selectTab(MainDestination.Library)
        assertEquals("library", nav.selectedTabKey)
    }
}
