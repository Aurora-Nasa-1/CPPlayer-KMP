package cp.player.app.ui.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import cp.player.app.ui.navigation.LocalDisplayedRouteKey

/**
 * 路由页交给**壳层顶栏**的一整条内容：标题、最左按钮、右侧动作、滚动收缩行为。
 *
 * ## 为什么要有这条通道
 *
 * 页面自绘顶栏意味着顶栏是**页面转场的一部分** —— push/pop 时它随整页横移、淡出，
 * 于是「上一个界面的顶栏滑走、新界面的顶栏从右边滑进来」，屏幕顶部中途是空的，
 * 观感就是**顶栏消失了一下**；一级页（壳层顶栏）与二级页（页面顶栏）还可能是两条
 * 外观不同的栏，切换时更像换了个应用。
 *
 * 现在只有一个顶栏，住在壳层、**不进任何页面转场**；页面把 bar 的内容登记过来，
 * 切换时顶栏原地不动，只有标题与按钮换。壳层的 `AppScaffold` 与 `CpRouteScaffold`
 * 都会自动登记（见 [ShellTopBarClaimEffect]），页面代码不必关心自己在哪一层。
 *
 * 四个槽位都是 `@Composable`：标题可以是纯文字，也可以是歌单详情那种「封面 + 副标题」
 * 的富标题；[scrollBehavior] 用来把页面自己的大标题收缩行为接过来（壳层据此挂
 * `nestedScroll`，页面不必自己再挂一遍）。
 */
/**
 * M3E AppBar 形态变体，对应 `material3` 1.5.0 官方组件：
 * - [Small]：`TopAppBar`（64dp，可选副标题）
 * - [MediumFlexible]：`MediumFlexibleTopAppBar`（112↔136dp，可选副标题）
 * - [LargeFlexible]：`LargeFlexibleTopAppBar`（120↔152dp，可选副标题）
 * - [TwoRows]：`TwoRowsTopAppBar`（双行可变标题/副标题，随 `expanded` 重绘）
 */
enum class CpAppBarStyle {
    Small,
    MediumFlexible,
    LargeFlexible,
    TwoRows,
}

internal class ShellTopBarClaim {
    var title by mutableStateOf<@Composable () -> Unit>({})
    var subtitle by mutableStateOf<(@Composable () -> Unit)?>(null)
    var navigationIcon by mutableStateOf<(@Composable () -> Unit)?>(null)
    var actions by mutableStateOf<(@Composable RowScope.() -> Unit)?>(null)
    var scrollBehavior by mutableStateOf<TopAppBarScrollBehavior?>(null)
    var appBarStyle by mutableStateOf(CpAppBarStyle.MediumFlexible)
    var isContextual by mutableStateOf(false)
    var searchTopBar by mutableStateOf<(@Composable () -> Unit)?>(null)
    var twoRowsTitle by mutableStateOf<(@Composable (expanded: Boolean) -> Unit)?>(null)
    var twoRowsSubtitle by mutableStateOf<(@Composable (expanded: Boolean) -> Unit)?>(null)
    /**
     * 本页登记方当前的页面转场可见度（1 = 静止在屏上，0 = 已退场）。
     *
     * 默认 1：绝大多数页面不写它，行为与以前一致。歌单详情页这类「正文在
     * 页面里、顶栏却登记在壳层」的页面，会把自己 AnimatedContent 的
     * EnterExitState 进度写进来 —— 壳层顶栏据此**只在自己可见的那段时间**
     * 跟本页一起横移淡出，而不是像现在这样钉死在原地不动。
     *
     * 只由本页写入（见 `ShellTopBarClaimEffect` 的动画镜像），壳层只读。
     * ⚠️ 不要让壳层在转场结束后把进度复位回 1：本条 claim 随页面一起
     * 离开组合，下一次进入是新实例、新进度。
     */
    var pageVisibility by mutableFloatStateOf(1f)

    /**
     * 声明者所属的路由名（`AppNavKey.routeKeyName`，由 `LocalDisplayedRouteKey` 下发）。
     *
     * 用它把「谁在屏幕最上层」挑出来：转场期间新旧两个页面会**同时**在组合里，
     * 而退场方往往比进场方更晚离开组合 —— 只取 `lastOrNull` 会让壳层顶栏在返回时
     * 继续显示正要退场那页的标题。
     */
    var routeKey: String? = null
}

/**
 * 壳层顶栏的声明登记表。由 `MainScreen` 在**移动端两种布局**（窄屏 / 平板宽轨）各建一份并
 * 注入；桌面展开态不创建（那里顶栏归窗口 chrome，`LocalShellTopBarHost` 为 null，
 * 页面照旧走自绘分支）。
 *
 * ⚠️ 顶栏的**存在与否只由布局决定**，不由这里有没有声明决定 —— 否则 push 的第一帧
 * 声明还没登记，顶栏就先消失一帧，正是「进入界面动画时顶栏消失」的老毛病。
 */
internal class ShellTopBarHost {
    internal val claims = mutableStateListOf<ShellTopBarClaim>()

    /** 当前屏幕最上层路由的路由名，由 `MainScreen` 发布。 */
    var topRouteKey by mutableStateOf<String?>(null)

    /**
     * 当前生效的声明：优先取「属于最上层路由」的那条。
     *
     * 没有匹配时回落到最近登记的那条（转场期间旧页面还在组合里，这样顶栏标题会一直
     * 保持到它真正离开，不会出现一帧空白）；一条都没有则返回 null，壳层画自己的默认内容
     * （主 Tab 的标题与入口簇）。
     */
    val current: ShellTopBarClaim?
        get() = claims.lastOrNull { it.routeKey != null && it.routeKey == topRouteKey }
            ?: claims.lastOrNull()
}

internal val LocalShellTopBarHost = staticCompositionLocalOf<ShellTopBarHost?> { null }

/**
 * 把本页的顶栏内容登记给壳层；离开组合即撤销。
 *
 * 只在壳层布局（[LocalShellTopBarHost] 非空）下有用；页面自身不再画顶栏，
 * 正文的顶部留白由壳层 `Scaffold` 的 `topBar` 槽位提供。
 */
@Composable
internal fun ShellTopBarClaimEffect(
    host: ShellTopBarHost,
    title: @Composable () -> Unit,
    navigationIcon: (@Composable () -> Unit)?,
    actions: (@Composable RowScope.() -> Unit)?,
    scrollBehavior: TopAppBarScrollBehavior?,
    subtitle: (@Composable () -> Unit)? = null,
    appBarStyle: CpAppBarStyle = CpAppBarStyle.MediumFlexible,
    isContextual: Boolean = false,
    searchTopBar: (@Composable () -> Unit)? = null,
    twoRowsTitle: (@Composable (expanded: Boolean) -> Unit)? = null,
    twoRowsSubtitle: (@Composable (expanded: Boolean) -> Unit)? = null,
    /**
     * 页面转场可见度（1 = 静止，0 = 已退场）。为 null 表示本页不参与
     * 跟随动画，壳层顶栏保持原地不动 —— 这是默认行为，所有既有页面不受影响。
     * 只有像歌单详情这种「正文进转场、顶栏登记在壳层」的页面才需要传入。
     */
    pageVisibility: Float? = null,
) {
    val routeKey = LocalDisplayedRouteKey.current
    val claim = remember { ShellTopBarClaim().also { it.routeKey = routeKey } }
    SideEffect {
        claim.title = title
        claim.subtitle = subtitle
        claim.navigationIcon = navigationIcon
        claim.actions = actions
        claim.scrollBehavior = scrollBehavior
        claim.appBarStyle = appBarStyle
        claim.isContextual = isContextual
        claim.searchTopBar = searchTopBar
        claim.twoRowsTitle = twoRowsTitle
        claim.twoRowsSubtitle = twoRowsSubtitle
        if (pageVisibility != null) claim.pageVisibility = pageVisibility
        claim.routeKey = routeKey
    }
    DisposableEffect(host, claim) {
        host.claims.add(claim)
        onDispose { host.claims.remove(claim) }
    }
}
