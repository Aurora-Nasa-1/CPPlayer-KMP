package cp.player.app

import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.AppNavKey
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 根栈迷你播放器的显示判据。
 *
 * 首次启动时 `startDestination` 不是 Main，本来就不会显示；从设置里重看引导时
 * `startDestination` 仍是 Main，必须靠「当前页是 AppRoute.Onboarding」把它藏掉。
 */
class MiniPlayerVisibilityTest {

    @Test
    fun replayFromMainContentHidesGlobalPlayer() {
        assertFalse(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Main,
                lastItem = AppNavKey.Route(AppRoute.Main),
                contentTopRoute = AppRoute.Onboarding(replay = true),
                miniPlayerBlockedByChat = false,
            ),
        )
    }

    @Test
    fun `onboarding route hides mini player`() {
        assertFalse(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Main,
                lastItem = AppNavKey.Route(AppRoute.Onboarding(replay = true)),
                miniPlayerBlockedByChat = false,
            ),
        )
    }

    @Test
    fun `main route keeps mini player`() {
        assertTrue(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Main,
                lastItem = AppNavKey.Route(AppRoute.Main),
                miniPlayerBlockedByChat = false,
            ),
        )
    }

    @Test
    fun `player route hides mini player`() {
        assertFalse(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Main,
                lastItem = AppNavKey.Route(AppRoute.Player),
                miniPlayerBlockedByChat = false,
            ),
        )
    }

    @Test
    fun `onboarding start destination hides mini player`() {
        assertFalse(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Onboarding,
                lastItem = AppNavKey.Route(AppRoute.Main),
                miniPlayerBlockedByChat = false,
            ),
        )
    }

    @Test
    fun `chat blocking hides mini player`() {
        assertFalse(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Main,
                lastItem = AppNavKey.Route(AppRoute.Main),
                miniPlayerBlockedByChat = true,
            ),
        )
    }

    @Test
    fun `expanded player overlay hides mini player`() {
        assertFalse(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Main,
                lastItem = AppNavKey.Route(AppRoute.Main),
                miniPlayerBlockedByChat = false,
                playerExpanded = true,
            ),
        )
    }

    @Test
    fun `fullscreen overlay claim hides mini player`() {
        assertFalse(
            shouldShowGlobalMiniPlayer(
                startDestination = AppStartDestination.Main,
                lastItem = AppNavKey.Route(AppRoute.Main),
                miniPlayerBlockedByChat = false,
                miniPlayerHiddenByOverlay = true,
            ),
        )
    }
}
