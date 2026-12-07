package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.desktopPlatform
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.version.AppVersion
import dev.nucleusframework.window.tao.TaoWindow
import dev.nucleusframework.window.windowDragArea

/** 自绘标题栏高度（与 `commonMain` 的 [CpTitleBarHeight] 共享，沉浸态收缩至 0）。 */
internal val TitleBarHeight: Dp = CpTitleBarHeight

/** 标题栏里每个可点区块的宽度（窗口控制与账号/设置共用）。 */
private val ChromeSlotWidth = 44.dp

/** 导航历史按钮（后退/前进）的槽位宽度：略窄于窗口控制钮，使双钮整体居中落在折叠侧栏 80dp 内。 */
private val NavSlotWidth = 34.dp

/** 导航历史按钮组左侧留白：6 + 34 + 34 = 74dp，中心 40dp 与折叠侧栏中轴重合。 */
private val NavGroupStartPadding = 6.dp

/** 导航历史箭头图标尺寸。 */
private val NavIconSize = 16.dp

/** 分隔线占用的横向宽度：左右各 8dp 内缩 + 1dp 线宽。 */
private val ChromeSeparatorWidth = 8.dp * 2 + 1.dp

/**
 * 桌面端自绘标题栏（基于 Nucleus Tao 窗口，无 AWT 边框）。
 *
 * 承担窗口操作、桌面唯一返回入口与全局入口（搜索/账号/消息/设置），须放在 `CpTheme` 内、`Navigator` 之上。
 * 使用普通 `Box` + `zIndex`（而非 `Surface`）以允许搜索建议下拉溢出覆盖正文；
 * ⚠️ 播放页沉浸态（[LocalWindowImmersive]）下除窗口控制钮外其余元素淡出并在结束后摘除节点，
 * 同时保持高度与等宽留白不变，防止窗口钮左移或 `pointerHoverIcon` 残留在不可见节点上。
 */
@Composable
fun DesktopTitleBar(
    taoWindow: TaoWindow,
    windowState: WindowState,
    title: String,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenSettings: () -> Unit,
    onSearch: (String) -> Unit,
    onOpenDynamic: () -> Unit = {},
    showMessages: Boolean = true,
    showDynamic: Boolean = false,
    /**
     * 是否画「设置」槽位。
     *
     * 平板 / 中等宽度（≥600dp）时主壳层左侧 rail 已经承担了设置入口，标题栏再挂一颗
     * 就是同名两落点 —— 由 [cp.player.app.ui.util.DesktopShell.settingsInRail] 判定。
     * 槽位摘掉时 [businessSlots] 同步减一，右侧按钮组宽度与拖拽区才不会留下空洞。
     */
    showSettings: Boolean = true,
    onToggleMiniMode: () -> Unit = { cp.player.app.ui.util.DesktopShell.isMiniMode = true },
    onToggleMobileMode: () -> Unit = { cp.player.app.ui.util.DesktopShell.isMobileMode = true },
    canGoForward: Boolean = false,
    onForward: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    // 播放页沉浸态：背景让给页面自己的流体渐变，除窗口钮外全部淡出（见 LocalWindowImmersive）。
    val immersive = LocalWindowImmersive.current
    val chromeAlpha by animateFloatAsState(
        targetValue = if (immersive) 0f else 1f,
        // ⚠️ 必须钉在 [CpMotion.PlayerExpandMs] 上（播放页淡入淡出的节拍）：三个动画同拍
        // 才是「一次交接」。第一版用 `effects()` 的默认时长（约 200ms），页面要 400ms 才
        // 长出来 —— 中间那 200ms 顶栏是空的，正是用户点名的「时序不太对」。
        animationSpec = tween(durationMillis = CpMotion.PlayerExpandMs),
        label = "titleBarChromeAlpha",
    )
    // 淡完之后**把内容从组合里摘掉**（结构见下面 Row 的 else 分支）。
    // 判据用「不是沉浸态」或「alpha 还没走到 0」：摘得太早会看不到淡出，摘得太晚
    // 会留下一排看不见但仍可悬停 / 可点的控件（光标与小手的来源）。
    val showChrome = !immersive || chromeAlpha > 0.01f
    val isMacOs = desktopPlatform() == "macos"
    val maximized = windowState.placement == WindowPlacement.Maximized
    val fullscreen = windowState.placement == WindowPlacement.Fullscreen
    val toggleMaximize: () -> Unit = {
        windowState.placement = if (maximized) WindowPlacement.Floating else WindowPlacement.Maximized
    }
    val toggleMacosZoom: () -> Unit = {
        windowState.placement = if (fullscreen || maximized) WindowPlacement.Floating else WindowPlacement.Fullscreen
    }

    // 右侧按钮组总宽：账号 + 消息 + 动态 + (仅 desktopRun/debug: 手机预览)
    // + 设置 + 分隔线 + 窗口控制钮（Windows/Linux 4 颗；macOS 仅迷你播放器 1 颗，红绿灯在左上角）。
    val showMobilePreview = AppVersion.isDesktopRunOrDebug
    val businessSlots = 1 +
        (if (showMessages) 1 else 0) +
        (if (showDynamic) 1 else 0) +
        (if (showMobilePreview) 1 else 0) +
        (if (showSettings) 1 else 0)
    val rightWindowSlots = if (isMacOs) 1 else 4
    val rightGroupWidth =
        ChromeSlotWidth * (businessSlots + rightWindowSlots) + ChromeSeparatorWidth

    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val bgAlpha = if (customInterfaceBg) chromeAlpha * 0.72f else chromeAlpha
    val sidebarInset = with(LocalDensity.current) {
        DesktopShell.sidebarOccupiedWidthPx.toDp()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(TitleBarHeight)
            // 沉浸态把底色淡到全透明：窗口顶边露出的是播放页的流体渐变，而不是一块死板的面板色。
            // ⚠️ 这里只淡**颜色**，高度始终是 TitleBarHeight —— 顶栏一旦跟着变矮，
            // 右侧窗口钮就会跟着窗口顶边移动，而它们必须是全程钉死的。
            .cpLiquidGlass(
                preset = LiquidGlassPreset.Chrome,
                includeScene = true,
                enabled = liquidGlass && !immersive && chromeAlpha > 0.05f,
            )
            .background(
                if (liquidGlass && !immersive && chromeAlpha > 0.05f) {
                    Color.Transparent
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = bgAlpha)
                },
            )
            .zIndex(1f),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (isMacOs) {
                    MacosTrafficLights(
                        onClose = onClose,
                        onMinimize = { windowState.isMinimized = true },
                        onZoom = toggleMacosZoom,
                        modifier = Modifier.fillMaxHeight(),
                    )
                }
                if (showChrome) {
                    if (isMacOs) {
                        ChromeSeparator(Modifier.chromeFade(chromeAlpha, interactive = !immersive))
                    }
                    val showNavButtons = canGoBack || canGoForward
                    val navGroupWidth = NavGroupStartPadding + NavSlotWidth * 2
                    val navProgress by animateFloatAsState(
                        targetValue = if (showNavButtons) 1f else 0f,
                        animationSpec = CpMotion.effectsFast(),
                        label = "titleBarNavProgress",
                    )
                    val animatedBackSlotWidth = navGroupWidth * navProgress

                    // 返回 / 前进键：**窗口 chrome 是桌面端唯一的导航历史入口**。
                    // 宽度与标题左内边距共用同一条 `navProgress` 驱动，保证进出动画全程同拍、标题不偏移。
                    if (navProgress > 0.01f) {
                        Box(
                            modifier = Modifier
                                .width(animatedBackSlotWidth)
                                .fillMaxHeight()
                                .clipToBounds()
                                .graphicsLayer { alpha = navProgress },
                        ) {
                            Row(
                                Modifier
                                    .width(navGroupWidth)
                                    .fillMaxHeight()
                                    .padding(start = NavGroupStartPadding),
                            ) {
                                ChromeSlot(
                                    slotWidth = NavSlotWidth,
                                    enabled = canGoBack && showNavButtons,
                                    onClick = onBack,
                                    modifier = Modifier.chromeFade(
                                        alpha = chromeAlpha * (if (canGoBack) 1f else 0.34f),
                                        interactive = !immersive && canGoBack && showNavButtons,
                                    ),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = s.common.back,
                                        modifier = Modifier.size(NavIconSize),
                                    )
                                }
                                ChromeSlot(
                                    slotWidth = NavSlotWidth,
                                    enabled = canGoForward && showNavButtons,
                                    onClick = onForward,
                                    modifier = Modifier.chromeFade(
                                        alpha = chromeAlpha * (if (canGoForward) 1f else 0.34f),
                                        interactive = !immersive && canGoForward && showNavButtons,
                                    ),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = s.shortcuts.actionForward,
                                        modifier = Modifier.size(NavIconSize),
                                    )
                                }
                            }
                        }
                    }

                    // 标题 + 左侧拖拽空白。
                    //
                    // 宽度 = 右侧按钮组宽度（若显示了返回键或 macOS 红绿灯就减掉对应占用）—— 两侧等宽，
                    // 中间的搜索框才是**真正居中**。无前进/后退按钮时标题直接对齐左侧（pageHorizontal），
                    // 出现导航按钮时与 `navProgress` 同步平移到按钮右侧 12dp，避免双动画错位弹跳。
                    val leftOccupiedWidth = animatedBackSlotWidth +
                        if (isMacOs) (MacosTrafficLightsWidth + ChromeSeparatorWidth) else 0.dp
                    val minTitleDragWidth = if (isMacOs) 120.dp else 0.dp
                    val titleDragWidth = (rightGroupWidth - leftOccupiedWidth).coerceAtLeast(minTitleDragWidth)
                    val titleStartPadding = androidx.compose.ui.unit.lerp(
                        CpSpacing.pageHorizontal,
                        12.dp,
                        navProgress,
                    )
                    WindowDragRegion(
                        taoWindow = taoWindow,
                        modifier = Modifier
                            .width(titleDragWidth)
                            .fillMaxHeight()
                            // 拖拽区跟随淡出：沉浸态下节点会被摘掉，只留可视的窗口钮。
                            .chromeFade(chromeAlpha, interactive = !immersive),
                    ) {
                        AnimatedContent(
                            targetState = title,
                            transitionSpec = {
                                (fadeIn(tween(90), initialAlpha = 0.6f) + slideInHorizontally(tween(150)) { it / 10 }) togetherWith
                                    (fadeOut(tween(65)) + slideOutHorizontally(tween(120)) { -it / 10 })
                            },
                            label = "desktopTitleBarText",
                        ) { currentTitle ->
                            CpText(
                                text = currentTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.padding(start = titleStartPadding),
                            )
                        }
                    }

                    // 搜索框占满剩余宽度，内部再居中一个上限 420dp 的框 ⇒ 落在整条标题栏的正中。
                    //
                    // ⚠️ 为什么不是「给搜索框一个更宽的槽位、让它自己在里面居中」：槽位比框宽出来的
                    // 那部分如果不属于任何拖拽区，就成了**拖不动的死区**（第一版就是这样）。
                    // 所以空白必须拆成两块、与框首尾相接、互不重叠 —— 见 [TitleBarSearch]。
                    TitleBarSearch(
                        onSearch = onSearch,
                        fieldModifier = Modifier,
                        dragArea = { searchDragModifier ->
                            WindowDragRegion(taoWindow = taoWindow, modifier = searchDragModifier)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            // 搜索框本体跟着淡出，但**宽度不动**：它是这一排里唯一的 weight(1f)，
                            // 一旦摘掉，右边的账号 / 消息 / 设置与三颗窗口钮会整体左移。
                            .chromeFade(chromeAlpha, interactive = !immersive),
                    )

                    // 账号 / 消息 / 设置：从 `MainScreen` 的 AppTopBar 与 DesktopSidebar 迁来。
                    //
                    // 「消息」是 2026-10-02 从侧栏搬进来的：消息是**全局**入口（不该被 push 出去的
                    // 路由页盖住），而侧栏只在 MainScreen 里。与「设置」同一处境。
                    //
                    // ⚠️ 顺序（2026-10-02 调整）：**消息排在设置左边** —— 越靠右离窗口控制越近，
                    // 而「设置」是最常点的一个，紧贴分隔线比被夹在中间更好找。窗口控制组
                    AccountSlot(
                        onClick = onOpenAccount,
                        modifier = Modifier.chromeFade(chromeAlpha, interactive = !immersive),
                    )
                    if (showDynamic) {
                        ChromeSlot(
                            onClick = onOpenDynamic,
                            modifier = Modifier.chromeFade(chromeAlpha, interactive = !immersive),
                        ) {
                            Icon(Icons.Filled.DynamicFeed, s.navigation.tabDynamic, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (showMessages) {
                        MessageSlot(
                            onClick = onOpenMessages,
                            modifier = Modifier.chromeFade(chromeAlpha, interactive = !immersive),
                        )
                    }
                    if (showMobilePreview) {
                        ChromeSlot(
                            onClick = onToggleMobileMode,
                            modifier = Modifier.chromeFade(chromeAlpha, interactive = !immersive),
                        ) {
                            Icon(Icons.Filled.PhoneAndroid, "手机版界面预览", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (showSettings) {
                        ChromeSlot(
                            onClick = onOpenSettings,
                            modifier = Modifier.chromeFade(chromeAlpha, interactive = !immersive),
                        ) {
                            Icon(Icons.Filled.Settings, s.navigation.settings, modifier = Modifier.size(18.dp))
                        }
                    }
                } else {
                    // 沉浸态淡出后摘除节点并补齐等宽留白，防止不可见节点仍触发 pointerHoverIcon 或焦点。
                    val leftSpacerWidth = if (isMacOs) {
                        (rightGroupWidth - MacosTrafficLightsWidth).coerceAtLeast(0.dp)
                    } else {
                        rightGroupWidth
                    }
                    WindowDragRegion(
                        taoWindow = taoWindow,
                        modifier = Modifier.width(leftSpacerWidth).fillMaxHeight(),
                    )
                    WindowDragRegion(
                        taoWindow = taoWindow,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    Spacer(Modifier.width(ChromeSlotWidth * businessSlots))
                }

                // 分隔线跟着一起淡：它划的是「业务入口 ↔ 窗口钮」的分界，业务入口没了，
                // 只剩一条孤零零的竖线压在窗口钮左边，比没有更显脏。
                ChromeSeparator(Modifier.chromeFade(chromeAlpha, interactive = true))

                WindowControlButton(Icons.Filled.PictureInPictureAlt, s.player.miniPlayer, onClick = onToggleMiniMode)
                if (!isMacOs) {
                    // ⚠️ 刻意用 `Remove`（居中横线）而不是 `Minimize`：后者的横线贴在该字形框
                    // 底部，与相邻的 CropSquare / Close 不在同一条水平线上（实测低了约 5px，
                    // 肉眼扫过去只是「有点歪」，量像素才看得出来）。
                    WindowControlButton(Icons.Filled.Remove, "最小化") { windowState.isMinimized = true }
                    WindowControlButton(
                        icon = if (maximized) Icons.Filled.FilterNone else Icons.Filled.CropSquare,
                        contentDescription = if (maximized) "向下还原" else "最大化",
                        onClick = toggleMaximize,
                    )
                    WindowControlButton(Icons.Filled.Close, "关闭", danger = true, onClick = onClose)
                }
            }
            // 标题栏与正文在浅色主题下都接近白色，靠 1dp 分隔线划出层次。
            // ⚠️ 起点从桌面侧栏右缘开始：侧栏与标题栏同取 chrome 档（`cpChromeSurface`），
            // 在窗口左上角连成一整块外壳；线要是横穿过去，就等于在外壳中间划一道，
            // 反而把它切成两段。侧栏折叠 / 展开时宽度是动画值，这里跟着逐帧走。
            // 沉浸态跟着底栏一起淡掉：留一条灰线压在播放页的渐变上，比什么都没有更显脏。
            // 侧栏在场时再让出内角半径：这条水平线的左端要正好落在外壳内角圆弧的起点
            // (侧栏宽 + r) 上。断在侧栏右缘就会与弧错开一小截，拐角处露白。
            // 没有侧栏（窗口偏窄 / 侧栏未组合）时保持全宽，否则顶栏左侧会凭空缺一段线。
            val titleBarRuleInset =
                if (sidebarInset > 0.dp) sidebarInset + CpShellCornerRadius else 0.dp
            Box(
                Modifier.fillMaxWidth().height(1.dp)
                    .padding(start = titleBarRuleInset)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f * chromeAlpha)),
            )
        }
    }
}

/**
 * 一块可拖拽区域（内部内容左对齐垂直居中）。
 *
 * [Modifier.windowDragArea] 在 Final pass 上观察未被消费的 Press，移动后调用
 * `TaoWindow.dragWindow()`；双击由 Nucleus 的 `ToggleMaximize` 处理。最大化状态下
 * **不禁用**拖拽：Windows 原生行为就是「拖出即还原并跟随光标」。
 *
 * 之所以抽成一个函数而不是各处内联：拖拽区与可交互控件必须**严格错开**（见 [DesktopTitleBar]
 * 的说明），把「怎么拖」收敛到一处，改的时候才不会漏掉某一个调用点。
 */
@Composable
private fun WindowDragRegion(
    taoWindow: TaoWindow,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Box(
        modifier = modifier.windowDragArea(taoWindow),
        contentAlignment = Alignment.CenterStart,
    ) {
        content()
    }
}

/**
 * 消息入口。
 *
 * ⚠️ **刻意不带未读角标**（2026-10-02 按用户要求去掉）。此前这里挂了一个
 * `BadgedBox` + `Badge`，在标题栏这种"安静"的条上，那个红点比它承载的信息显眼得多 ——
 * 用户每次扫过窗口顶部都会被拽一下注意力，而私信未读并不是需要随时被提醒的事。
 * `AppModel.unreadMessagesFlow` 那套数据链路**全部保留**（消息页仍在读它），
 * 只是不再在这里显示。
 */
@Composable
private fun MessageSlot(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val s = cpStrings()
    ChromeSlot(onClick = onClick, modifier = modifier) {
        Icon(
            Icons.AutoMirrored.Filled.Message,
            contentDescription = s.navigation.messages,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 账号入口。有头像显示头像，没有则回落到人形图标。
 *
 * 与 `MainScreen` 里那份旧实现保持同一套回退规则：头像 URL 可能是空串（已登录但资料没拉到），
 * 所以判据是 `isNullOrBlank()` 而不是 `!= null`。
 */
@Composable
private fun AccountSlot(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val profile by AppModel.userProfileFlow.collectAsState()
    val avatarUrl = profile?.avatarUrl
    val s = cpStrings()
    ChromeSlot(onClick = onClick, modifier = modifier) {
        if (!avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(avatarUrl, targetPx = 128),
                contentDescription = s.navigation.account,
                modifier = Modifier.size(24.dp).clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(Icons.Filled.Person, s.navigation.account, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * 标题栏里「沉浸播放时淡出」的通用处理：**只动 alpha 与命中测试，绝对不动尺寸**。
 *
 * 尺寸由调用方保证（宽度原样留着）；**节点本身在淡完之后会被摘掉**（见 Row 里的 else 分支），
 * 那一步才是解决「看不见的按钮还能悬停、搜索框还有 I 形光标」的地方 —— 这里只能让
 * 淡出那一两百毫秒里点不动、也弹不出 hover 高亮。
 *
 * ## 为什么不能把这几个区块提前从布局里摘掉
 *
 * 标题栏的横向定位靠的是「左右两侧等宽」：左侧（返回键 + 标题 + 两段拖拽空白）刻意
 * 与右侧按钮组取同一个宽度 [ChromeActionsWidth]，中间的搜索框才因此在**整条标题栏**
 * 里居中（见 [ChromeActionsWidth] 的说明）。一旦把左边收掉，Row 后段的账号 / 消息 /
 * 设置与三颗窗口钮会整体左移 —— 而窗口钮必须是全程钉死的（用户靠肌肉记忆点它，
 * 位置一跳就会点空）。
 *
 * ## 为什么还要在 `Initial` pass 上吃指针
 *
 * 淡出过程中元素仍在布局里，[interactive] 为假时把指针事件全部吃掉：`clickable` /
 * 输入框都走 `Main` pass 且要求事件未被消费，所以这 200ms 里的误触不会真的点下去。
 * （它**挡不住**光标形状，那要等节点被摘掉。）
 *
 * ⚠️ `windowDragArea` 会在 Final pass 上看到这里已经消费掉的 Press，所以淡出的
 * 那几百毫秒内拖不动；淡完之后节点被摘掉，[DesktopTitleBar] 的兜底分支会换成
 * 不带 `chromeFade` 的纯拖拽区，窗口顶边又能拖了。
 */
private fun Modifier.chromeFade(alpha: Float, interactive: Boolean): Modifier {
    val faded = graphicsLayer { this.alpha = alpha }
    if (interactive) return faded
    return faded.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }
}

/** 账号 / 设置与窗口控制之间的竖向分隔线，避免两组按钮在视觉上连成一排。 */
@Composable
private fun ChromeSeparator(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxHeight().width(ChromeSeparatorWidth),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 1.dp, height = 18.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
    }
}

/**
 * 标题栏里一个可点区块的通用外壳：hover / press 反馈用 M3 自带 ripple。
 *
 * 刻意不用 `IconButton`：它带 48dp 最小触控目标与圆形涟漪，在标题栏里既撑高又不像窗口按钮。
 * 这里只把 ripple 染成内容色（关闭键用 `error`），不再自己画一层 hover 底色 ——
 * 以前同一 source 上同时挂了 `.hoverable()` 和 `clickable()`，Enter/Exit 各发两遍，
 * 加上自定义底色与 ripple 两层叠加，就是「两种悬停样式 + 先深后浅闪一下」。
 *
 * ⚠️ M3 ripple 默认 hoveredAlpha 只有 0.08，压在窄条窗口栏上几乎看不出来（用户报「没悬停」）。
 * 这里仍走 M3 ripple，只把状态层 alpha 提到能看清的档位，不引入第二套自定义底色。
 *
 * ⚠️ [content] 必须留在参数表**最后** —— 调用点用的是尾随 lambda，一旦后面再挂一个
 * `Boolean` 之类的参数，lambda 会被静默改绑到那个参数上，而报错指向调用点、看不出真因。
 */
@Composable
@Suppress("DEPRECATION") // RippleConfiguration(rippleAlpha=) 是 M3 1.5 里唯一能抬 hover alpha 的入口
private fun ChromeSlot(
    modifier: Modifier = Modifier,
    slotWidth: Dp = ChromeSlotWidth,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // 静态内容色不变；danger 只影响 ripple 的色调，不再自己改图标色和底色。
    val contentColor = colors.onSurfaceVariant
    val rippleAlpha = RippleAlpha(
        draggedAlpha = 0.16f,
        focusedAlpha = 0.12f,
        hoveredAlpha = 0.20f,
        pressedAlpha = 0.24f,
    )

    CompositionLocalProvider(
        LocalRippleConfiguration provides RippleConfiguration(
            color = if (danger) colors.error else colors.onSurface,
            rippleAlpha = rippleAlpha,
        ),
    ) {
        Box(
            modifier = modifier
                .fillMaxHeight()
                .width(slotWidth)
                .clickable(
                    enabled = enabled,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(),
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        }
    }
}

/** 窗口控制按钮（最小化 / 最大化 / 关闭）。Tao 后端全部自绘。 */
@Composable
private fun WindowControlButton(
    icon: ImageVector,
    contentDescription: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) = ChromeSlot(danger = danger, onClick = onClick) {
    Icon(icon, contentDescription, modifier = Modifier.size(15.dp))
}
