package cp.player.app.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * 桌面自绘标题栏 → 主壳层的一条**单向指令**通道。
 *
 * ## 为什么需要它
 *
 * 桌面自绘标题栏渲染在 `Navigator` **之上**（见 [cp.player.app.App] 的 KDoc），而「打开设置」
 * 在桌面是**右侧内嵌面板**（`MainScreen` 的 `DesktopPane.Settings`），它的开关
 * `desktopSettingsOpen` 是 `MainScreen` 的局部 `remember`。两者隔着 Navigator，
 * 既够不到、也传不了参，所以把这条指令收敛到全局。
 *
 * ## 协议（消费方必须遵守）
 *
 * 写入方只置 `true`；`MainScreen` 消费后**必须立刻置回 `false`**，否则从设置面板切回
 * 其它面板时会被残留的 `true` 再次弹回设置页。
 *
 * 与 [UiEvents] 同一思路：这是**一次性指令**，不是需要双向同步的状态。刻意不做成
 * `SharedFlow` —— 标题栏按下按钮时若没有订阅者（比如应用刚启动），事件会丢；
 * 而「打开设置」这种指令，晚一拍被消费掉是正确的，丢掉才是错的。
 */
object DesktopShell {

    /**
     * 主窗口当前是否被**隐藏到托盘**（不是最小化到任务栏）。
     *
     * ## 为什么单独记一个状态
     *
     * Tao 后端的 `hide()` 只调 `nativeSetVisible(false)`，窗口既不是 `isMinimized`
     * 也不一定被判成 `occluded` —— 于是 Nucleus 的 `isOutOfSight()` 返回 false，
     * 渲染循环照旧按 VSync 出帧。而页面里的常驻动画（流体背景、EQ 跳动、歌词逐帧
     * 外推）会持续 `withFrameNanos`，等于窗口看不见了还在满速烧 GPU。
     *
     * 所以由 `Main.kt` 在 `hide()` / `show()` 时显式置位，动画侧统一读它来停掉帧请求。
     * 这是**唯一事实来源**，不要在别处各自推断窗口可见性。
     */
    var isWindowHidden by mutableStateOf(false)

    /** 请求桌面壳层打开「设置」内嵌面板。 */
    var settingsRequested by mutableStateOf(false)

    /** 请求主壳层打开「下载管理」。 */
    var downloadsRequested by mutableStateOf(false)

    /** 请求主壳层打开「AI 助手」。 */
    var aiAssistantRequested by mutableStateOf(false)

    /** 快捷键请求打开「AI 助手」：由 `App.kt` 先收起播放页并回到主壳层再派发。 */
    var openAiAssistantFromShortcut by mutableStateOf(false)

    /** 请求主壳层打开并聚焦「搜索」。 */
    var openSearchRequested by mutableStateOf(false)

    /** 请求主壳层切换到的主导航页序号（0 起）。 */
    var requestedTabIndex by mutableStateOf<Int?>(null)

    /**
     * 请求：「**先弹回主壳层**，再打开设置面板」——供桌面全局快捷键（默认 `Ctrl + ,`）用。
     *
     * 与 [settingsRequested] 只差一件事，但这件事**必须**有：快捷键可以从**任意**页面按下，
     * 包括盖住 `MainScreen` 的路由页（歌单详情 / 账号 / 关于…）。那时
     * [settingsRequested] 的消费者（`MainScreen`）已经离开组合 ⇒ 指令没人消费，
     * 而且会**残留成 `true`**，等用户自己退回主壳层时面板莫名其妙自己弹出来
     * （这正是 `Navigation.popToMainShell` 的 KDoc 里记的那两次事故）。
     *
     * 两个动作（弹回主壳层 + 发指令）由 `App.kt` 的根 Navigator 作用域**按顺序**执行，
     * 因为按键回调（`Main.kt` 的顶层函数）拿不到 Navigator。协议与其它指令一致：
     * 写入方只置 `true`，消费方执行完立刻置回 `false` 。
     */
    var openSettingsFromShortcut by mutableStateOf(false)

    /** 快捷键请求打开「搜索」：由 `App.kt` 先收起播放页并回到主壳层再派发。 */
    var openSearchFromShortcut by mutableStateOf(false)

    /** 快捷键请求聚焦桌面标题栏全局搜索框（默认 `Ctrl + K`）。 */
    var focusGlobalSearchFromShortcut by mutableStateOf(false)

    /** 触发 `TitleBarSearch` 请求焦点的自增令牌。 */
    var focusGlobalSearchNonce by mutableStateOf(0L)

    /** 快捷键请求导航后退（如 macOS `⌘ + [`）。 */
    var backFromShortcut by mutableStateOf(false)

    /** 快捷键请求导航前进（默认 `Alt + →`）。 */
    var forwardFromShortcut by mutableStateOf(false)

    /** 快捷键请求打开「下载管理」：由 `App.kt` 先收起播放页并回到主壳层再派发。 */
    var openDownloadsFromShortcut by mutableStateOf(false)

    /** 快捷键请求切换主标签页（0 起）：由 `App.kt` 先收起播放页并回到主壳层再派发。 */
    var switchTabIndexFromShortcut by mutableStateOf<Int?>(null)

    /** 快捷键请求展开 / 收起全屏播放页：由 `App.kt` 持有 `playerOverlay` 消费。 */
    var togglePlayerFromShortcut by mutableStateOf(false)

    /**
     * 请求桌面壳层打开「消息」内嵌面板。
     *
     * 与 [settingsRequested] **逐字同一个来路与协议**：入口在窗口标题栏上（`Navigator` 之上），
     * 而面板的开关是 `MainScreen` 的局部状态（`DesktopPane`）。写入方只置 `true`，
     * `MainScreen` 消费后立刻置回 `false` —— 否则从消息面板切到别的面板时会被残留的
     * `true` 再弹回去。
     *
     * ⚠️ 刻意**不**复用 [settingsRequested]（例如加个枚举参数）：两者的消费动作不同
     * （一个开设置、一个开消息并刷新未读数），共用一个字段就得在里面塞一个"下一次开哪个"
     * 的附加状态，那才是真正的复杂来源。
     */
    var messagesRequested by mutableStateOf(false)

    /**
     * 请求主壳层打开「动态」。
     *
     * 动态可能占主 tab，也可能只在顶栏 / 窗口标题栏出现（设置里让它替代搜索时，
     * 搜索移到顶栏；反过来动态就作为动作位）。入口在 `Navigator` 之上，所以仍走
     * 同一条单向指令：写入方只置 `true`，`MainScreen` 消费后立刻置回 `false`。
     */
    var dynamicRequested by mutableStateOf(false)

    /**
     * 搜索 tab 双击令牌：底栏 / Rail 的搜索图标双击时自增，`SearchScreen` 消费后专注搜索框。
     *
     * 参考 PixelPlayerOSS 的 `onSearchNavIconDoubleTapped` —— 单击再次点当前 tab 只回滚顶部，
     * 双击才把焦点拉回搜索框。对已选中 tab 的双击立即触发；未选中时先切 tab、延迟 160ms 再触发，
     * 等新页面组合完成、搜索框可聚焦。写入方只负责自增，`SearchScreen` 是唯一消费者。
     */
    var searchDoubleTapNonce by mutableStateOf(0L)

    /**
     * 请求主壳层打开「账号」内容页。
     *
     * 与 [settingsRequested] / [messagesRequested] 同一条单向指令通道（入口在窗口标题栏上，
     * 写入方只置 `true`、消费方立刻置回 `false`），但**消费动作不同**：设置 / 消息切换
     * `MainScreen` 的内嵌面板（`desktopPane`），而「账号」是**内容区路由页** ——
     * 消费方把 `AccountScreen` push 进内容区的内嵌 Navigator，左侧导航栏保留、
     * 返回还能回到原处（账号页内部的「我的主页 / 消息 / 切换音源」也继续落在同一条栈上）。
     */
    var accountRequested by mutableStateOf(false)

    /**
     * 请求主壳层切到「搜索」tab 并执行这个关键词。
     *
     * 与 [settingsRequested] 同一个来路（标题栏在 `Navigator` 之上），但消费方不同：
     * - `MainScreen` **只切 tab、不消费** —— 它只负责把搜索页显示出来；
     * - `SearchScreen` 负责消费（喂给 ScreenModel 后置回 null）。
     *
     * 刻意只有一个真正的消费者：两个地方都置 null 会互相抢，谁先跑谁把值吃掉。
     */
    var pendingSearchQuery by mutableStateOf<String?>(null)

    /**
     * 主壳层当前页面的标题，由 `MainScreen` 发布给桌面标题栏显示。
     *
     * 方向是**从下往上**（页面 → 窗口 chrome），所以只能走全局：标题栏在 `Navigator` 之上，
     * 拿不到 `MainScreen` 的局部状态。`MainScreen` 用 `SideEffect` 发布 —— 同值写入
     * `mutableStateOf` 不触发重组，所以每次重组都写一遍没有额外开销。
     */
    var pageTitle by mutableStateOf("")

    /**
     * 主壳层当前页面是否有「返回」。
     *
     * 现在有两种真来源，都由 `MainScreen` 发布：内嵌面板开着（可收起），或内容区的
     * **内嵌 Navigator** 有详情页（可出栈）。标题栏 / Esc 的兜底返回都读它。
     */
    var pageCanGoBack by mutableStateOf(false)

    /** 主壳层当前页面是否有「前进」。 */
    var pageCanGoForward by mutableStateOf(false)

    /** 请求主壳层在内容栈内前进一页（标题栏前进钮 / 鼠标侧键）。 */
    var forwardRequested by mutableStateOf(false)

    /**
     * 左侧导航栏是否接管了「设置」入口（平板 / 中等宽度 ≥600dp 的 rail 布局）。
     *
     * 桌面窗口标题栏上的设置槽位是**常驻**的，不判一下就与 rail 里的那颗构成
     * 「同名两落点」。方向与 [pageTitle] 相同（主壳层 → 窗口 chrome，标题栏在 `Navigator`
     * 之上够不到局部状态），由 `MainScreen` 在 rail 分支里发布、离开分支时让回。
     *
     * 它只描述「rail 在不在」，**不代表设置面板开着** —— 后者仍是 [settingsRequested]。
     */
    var settingsInRail by mutableStateOf(false)
    var backRequested by mutableStateOf(false)

    /** 桌面端是否处于 Mini 迷你悬浮小窗模式。 */
    var isMiniMode by mutableStateOf(false)

    /** 桌面端是否处于手机版界面预览模式（412×892 Compact 紧凑手机布局）。 */
    var isMobileMode by mutableStateOf(false)

    /** Mini 模式下是否始终置顶（窗口始终处于最上层）。默认开启。 */
    var isMiniPinned by mutableStateOf(true)

    /** 主壳层底部导航栏当前可见高度（px），供根层 MiniPlayer 跟随底栏移动。负值表示未初始化/使用兜底。 */
    var miniPlayerBottomBarVisiblePx by mutableStateOf(-1f)

    /** 底栏完整的实测高度（不含手势区），仅用于滚动内容末尾的留空。 */
    var bottomBarBodyHeightPx by mutableStateOf(0)

    /** 平板导航轨包含动画和横向系统安全区的实际宽度。 */
    var tabletRailWidthPx by mutableStateOf(0)

    /**
     * 主壳层底部导航栏的**收起进度**（0 = 全显，1 = 收尽）。负值表示未初始化。
     *
     * 与 [miniPlayerBottomBarVisiblePx] 由同一处发布（`MainScreen` 的 `bottomBarHide`），
     * 是底栏下沉的**同一个数**。根层 MiniPlayer 拿它连续驱动圆角 / 外边距 / 内容让位 ——
     * 这样「底栏沉下去」与「小播放器变形成贴底卡片」是同一段运动，而不是两条各自
     * 带阈值和动画的独立曲线（旧实现两处各自 animate，手势期间肉眼可见地不同步）。
     */
    var miniPlayerBottomBarCollapseFraction by mutableStateOf(-1f)

    /**
     * 主壳层底部导航栏当前**是否真的在屏上**（窄屏布局 + 栈顶仍是主壳层），由 `MainScreen` 发布。
     *
     * 为什么不能只看 [miniPlayerBottomBarVisiblePx]：那个数只描述「本体高 × 收起比例」，
     * 表达不了「这条栏根本不在这页」。NAV3 之后根栈顶恒为 `MainScreen`，
     * 「是不是在主屏」这类判据读不出「二级页已经盖上来」——
     * 于是没有底栏的二级页屏底会一直留着一条底栏的空白，根层小播放器也悬在离屏底
     * 一整个底栏高的位置。
     */
    var isBottomBarShown by mutableStateOf(false)

    /** 桌面消息面板打开会话时隐藏根层 MiniPlayer，避免遮住固定输入栏。 */
    var miniPlayerBlockedByChat by mutableStateOf(false)

    /**
     * 主壳层**内容区**（`MainScreen` 里那条内嵌 Navigator）的当前栈顶路由，由 `MainScreen` 发布。
     *
     * 存在的理由：根层 MiniPlayer 的可见性判定在 `App.kt`，它只看得到**根栈**。
     * NAV3 迁移后聊天 / 视频 / 重看引导这些页面是推进**内容区**那条栈的，根栈顶始终是
     * `MainScreen` —— 于是「聊天界面不该有小播放器」这类判据全部读不到，小播放器就压在
     * 输入栏 / 欢迎页上。把内容区栈顶一并发布出来，判定才能看到真正在屏上的那一页。
     */
    var contentTopRoute by mutableStateOf<cp.player.app.presentation.navigation.AppRoute?>(null)

    private val miniPlayerHideClaims = mutableStateListOf<Any>()

    /** 当前是否有全屏浮层（如专辑墙全屏歌词剧场、全屏墙）请求自动隐藏根层 MiniPlayer。 */
    val isMiniPlayerHiddenByOverlay: Boolean
        get() = miniPlayerHideClaims.isNotEmpty()

    /**
     * 声明「当前正在展示全屏浮层」，在组合期间自动隐藏根层 MiniPlayer。
     *
     * 采用身份对象登记表而非布尔量：转场淡入 / 淡出交叉期间新旧节点可能短暂共存，
     * 身份登记不会因后进先出的 dispose 顺序互相覆盖。
     */
    @Composable
    fun HideMiniPlayerEffect() {
        val claim = remember { Any() }
        DisposableEffect(claim) {
            miniPlayerHideClaims.add(claim)
            onDispose { miniPlayerHideClaims.remove(claim) }
        }
    }

    /**
     * 桌面侧栏当前实际占用宽度（px），由 `DesktopSidebar` 发布。
     *
     * 根层 MiniPlayer 横跨整个窗口，绘制顺序又在页面之上 —— 不读这个宽度它就会
     * 从侧栏底下穿过去，把 rail 的歌单 / 设置项压住。0 表示侧栏不在组合里。
     */
    var sidebarOccupiedWidthPx by mutableStateOf(0f)

    /**
     * 桌面端「贴边融合式」底部迷你播放器当前是否可见。
     *
     * 为真时，[DesktopSidebar] 会在右下内角绘制与右上内角对称的 6dp 外壳内角弧线（`╰`），
     * 并让竖直分隔线在底端留出 [CpShellCornerRadius] 高度，使标题栏 · 侧栏 · 底栏连成 C 形外壳。
     */
    var isDockedDesktopMiniPlayerVisible by mutableStateOf(false)

    // —— 路由页标题（push 出去的页面）——

    /**
     * 标题栏要显示的标题：**最上层路由页的声明优先，没有则回落到 [pageTitle]**。
     *
     * [pageTitle] 是 `MainScreen` 发布的「主壳层当前面板」标题。`MainScreen` 被 push 出去的
     * 页面盖住后会离开组合、不再发布，于是标题会**停在旧值** —— 从标题栏点账号进
     * `AccountScreen`，窗口标题却还写着「首页」。路由页用 [DesktopRouteTitle] 声明自己的标题来盖住它。
     *
     * 用**声明栈**而不是单个字段：push A 再 push B 时，A 仍在栈里但已不在最上层，
     * 直接写同一个字段会让「B 退出后 A 的标题没恢复」。栈按**注册先后**排序，
     * 而注册先后天然等于 push 先后（A 先于 B 进入组合），所以取栈顶就是当前路由。
     */
    val routeTitle: String? get() = routeTitleClaims.lastOrNull()?.title
}

/**
 * 一条标题声明。**必须是有身份语义的类**：`SnapshotStateList.remove` 走 `equals`，
 * 若直接用 `String`，两个标题相同的路由页会互相把对方的声明删掉。
 */
private class RouteTitleClaim {
    var title by mutableStateOf("")
}

private val routeTitleClaims = mutableStateListOf<RouteTitleClaim>()

/**
 * 声明「当前这个路由页的标题」，进入组合时入栈、离开时出栈。
 *
 * 只在**桌面窗口 chrome 接管**时才需要调用 —— 由 `CpRouteScaffold` 统一调用，
 * 少数自绘 chrome 的页面（播放页 / 歌单详情 / 下载管理 …）自己调一次。
 * 安卓端调了也无害（标题栏不存在，没人读这个值）。
 *
 * 初始值在 `remember` 里就地写入，而不是等 [SideEffect]：否则第一帧标题栏会闪一个空标题
 * （`routeTitle` 非 null 但为空串，回落到 [DesktopShell.pageTitle] 的分支就不会走）。
 */
@Composable
fun DesktopRouteTitle(title: String) {
    val claim = remember { RouteTitleClaim().also { it.title = title } }
    SideEffect { claim.title = title }
    DisposableEffect(claim) {
        routeTitleClaims.add(claim)
        onDispose { routeTitleClaims.remove(claim) }
    }
}
