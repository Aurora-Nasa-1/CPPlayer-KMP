package cp.player.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.util.UiEvents

/**
 * UI 树中的通用导航控制器。
 *
 * 页面与子组件通过本 Local 和 [AppRoute] 发出跳转。缺少 Provider 时给出操作提示。
 */
val LocalAppNavigator = staticCompositionLocalOf<AppNavigator> { UnavailableAppNavigator }

private object UnavailableAppNavigator : AppNavigator {
    override val depth: Int = 0
    override val currentKey: String? = null

    override fun push(route: AppRoute) {
        UiEvents.notify("暂时无法打开这个页面")
    }

    override fun pushRoot(route: AppRoute) {
        UiEvents.notify("暂时无法打开这个页面")
    }

    override fun replace(route: AppRoute) {
        UiEvents.notify("暂时无法打开这个页面")
    }

    override fun replaceAll(route: AppRoute) {
        UiEvents.notify("暂时无法打开这个页面")
    }

    override fun pop(): Boolean {
        UiEvents.notify("导航尚未就绪")
        return false
    }

    override fun popToRoot() {
        UiEvents.notify("导航尚未就绪")
    }
}

/**
 * 将单栈 [CpNavStack] 适配为框架无关的 [AppNavigator]。
 *
 * @param navigator 当前导航栈（根栈或测试栈）
 * @param rootNavigator 根栈；[pushRoot] 用它承载整窗全屏路由
 */
internal class CpNavAppNavigator(
    private val navigator: CpNavStack<AppNavKey>,
    private val rootNavigator: CpNavStack<AppNavKey> = navigator,
    private val playerOverlay: PlayerOverlayController? = null,
) : AppNavigator {
    override val depth: Int
        get() = runCatching { navigator.size }.getOrDefault(0)

    override val currentKey: String?
        get() = runCatching { navigator.lastOrNull?.contentKey }.getOrNull()

    override fun push(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        playerOverlay?.closeImmediately()
        runCatching {
            navigator.push(route.toAppNavKey(visitId = navigator.nextVisitId()))
        }.onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun pushRoot(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        playerOverlay?.closeImmediately()
        runCatching {
            rootNavigator.push(route.toAppNavKey(visitId = rootNavigator.nextVisitId()))
        }.onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun replace(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        playerOverlay?.closeImmediately()
        runCatching {
            navigator.replace(route.toAppNavKey(visitId = navigator.nextVisitId()))
        }.onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun replaceAll(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        playerOverlay?.closeImmediately()
        runCatching {
            navigator.replaceAll(route.toAppNavKey(visitId = navigator.nextVisitId()))
        }.onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun pop(): Boolean {
        if (navigator.size <= 1) {
            UiEvents.notify("已经在最外层了")
            return false
        }
        return runCatching {
            navigator.pop()
            true
        }.getOrElse {
            UiEvents.notify("已经在最外层了")
            false
        }
    }

    override fun popToRoot() {
        playerOverlay?.closeImmediately()
        runCatching { navigator.popUntilRoot() }
            .onFailure { UiEvents.notify("暂时无法返回主界面") }
    }
}

/**
 * 将主壳层多栈 [MainNavState] 适配为 [AppNavigator]。
 *
 * `push` / `replace` / `pop` 直接作用于当前激活侧栏/Tab 目的地对应的 Nav3 栈，
 * `pushRoot` 仍送入整窗根栈。
 */
internal class MainContentAppNavigator(
    private val mainNav: MainNavState,
    private val rootNavigator: CpNavStack<AppNavKey>?,
    private val playerOverlay: PlayerOverlayController? = null,
) : AppNavigator {
    override val depth: Int
        get() = runCatching {
            if (mainNav.canGoBack) maxOf(mainNav.activeStackSize, 2) else mainNav.activeStackSize
        }.getOrDefault(0)

    override val currentKey: String?
        get() = runCatching { mainNav.activeEntry?.contentKey }.getOrNull()

    override fun push(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        // 整窗沉浸路由：即使从内容区发起也送入根栈（与 Player / 年度报告 / 一起听同一条规则）。
        // 否则平板宽轨下壳层会画一条 AppTopBar，而页面自己又画一条（专辑墙 / 视频播放页），
        // 屏幕顶部叠出两条顶栏；同时全屏海报墙、歌词剧场也会被壳层顶栏挤出屏幕。
        if (route is AppRoute.AlbumWall || route is AppRoute.VideoPlayer) {
            pushRoot(route)
            return
        }
        playerOverlay?.closeImmediately()
        runCatching { mainNav.push(route) }
            .onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun pushRoot(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        val root = rootNavigator
        if (root == null) {
            UiEvents.notify("暂时无法打开这个页面")
            return
        }
        playerOverlay?.closeImmediately()
        runCatching {
            root.push(route.toAppNavKey(visitId = root.nextVisitId()))
        }.onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun replace(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        playerOverlay?.closeImmediately()
        runCatching { mainNav.replace(route) }
            .onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun replaceAll(route: AppRoute) {
        if (route is AppRoute.Player && playerOverlay != null) {
            playerOverlay.open()
            return
        }
        playerOverlay?.closeImmediately()
        runCatching { mainNav.replaceAll(route) }
            .onFailure { UiEvents.notify("暂时无法打开这个页面") }
    }

    override fun pop(): Boolean {
        if (!mainNav.canGoBack) {
            UiEvents.notify("已经在最外层了")
            return false
        }
        return runCatching { mainNav.pop() }.getOrElse {
            UiEvents.notify("已经在最外层了")
            false
        }
    }

    override fun popToRoot() {
        playerOverlay?.closeImmediately()
        runCatching { mainNav.popToRoot() }
            .onFailure { UiEvents.notify("暂时无法返回主界面") }
    }
}

@Composable
internal fun ProvideAppNavigator(
    navigator: CpNavStack<AppNavKey>,
    rootNavigator: CpNavStack<AppNavKey> = navigator,
    content: @Composable () -> Unit,
) {
    val playerOverlay = LocalPlayerOverlayController.current
    val appNavigator = remember(navigator, rootNavigator, playerOverlay) {
        CpNavAppNavigator(navigator, rootNavigator, playerOverlay)
    }
    CompositionLocalProvider(
        LocalAppNavigator provides appNavigator,
        content = content,
    )
}

@Composable
internal fun ProvideMainAppNavigator(
    mainNav: MainNavState,
    rootNavigator: CpNavStack<AppNavKey>?,
    content: @Composable () -> Unit,
) {
    val playerOverlay = LocalPlayerOverlayController.current
    val appNavigator = remember(mainNav, rootNavigator, playerOverlay) {
        MainContentAppNavigator(mainNav, rootNavigator, playerOverlay)
    }
    CompositionLocalProvider(
        LocalAppNavigator provides appNavigator,
        content = content,
    )
}
