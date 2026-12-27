package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.desktopPlatform
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.version.AppVersion
import dev.nucleusframework.window.tao.TaoWindow
import dev.nucleusframework.window.windowDragArea

/** 与 [CpTitleBarHeight] 同高。进入沉浸态时只有内容的顶部留白收缩。 */
internal val TitleBarHeight: Dp = CpTitleBarHeight

private val WindowSlotWidth = 44.dp
private val AppActionWidth = 48.dp
private val ChromeSeparatorWidth = 17.dp
private val HistoryButtonWidth = 36.dp
private val HistoryStartPadding = 4.dp
private val HistoryWidth = HistoryStartPadding + HistoryButtonWidth * 2
private val SearchGutter = 6.dp

/** 标题区包含平台按钮和前进后退。两端足够宽时，搜索框相对整窗居中。 */
internal data class DesktopTitleBarLayout(
    val leadingWidth: Dp,
    val actionSlots: Int,
    val windowControlsWidth: Dp,
    val trailingDragWidth: Dp,
) {
    val trailingWidth: Dp get() = windowControlsWidth + AppActionWidth * actionSlots + trailingDragWidth
}

internal fun desktopTitleBarLayout(
    width: Dp,
    isMacOs: Boolean,
    actionCount: Int,
    fontScale: Float,
): DesktopTitleBarLayout {
    val systemStart = if (isMacOs) MacosTrafficLightsWidth + ChromeSeparatorWidth else 0.dp
    val systemEnd = WindowSlotWidth * (if (isMacOs) 1 else 4) + ChromeSeparatorWidth
    // 在首层也预留历史按钮，避免进入详情页时键盘焦点和全局操作突然被折进菜单。
    val scale = fontScale.coerceIn(1f, 1.5f)
    val minLeading = systemStart + HistoryWidth + 88.dp * scale
    val minSearch = 168.dp + 32.dp * (scale - 1f) + SearchGutter * 2
    val available = width - minLeading - minSearch - systemEnd
    val slots = if (actionCount > 0) (available / AppActionWidth).toInt().coerceIn(1, actionCount) else 0
    val trailing = systemEnd + AppActionWidth * slots
    val preferredSearch = 320.dp + SearchGutter * 2
    val leading = (width - trailing - preferredSearch).coerceIn(minLeading, maxOf(minLeading, trailing))
    // macOS 的红绿灯在左侧。右侧按钮少时用可拖动的空白补齐两端。
    val endDrag = (width - leading - trailing - preferredSearch).coerceIn(0.dp, (leading - trailing).coerceAtLeast(0.dp))
    return DesktopTitleBarLayout(leading, slots, systemEnd, endDrag)
}

/**
 * 桌面端自绘标题栏（基于 Nucleus Tao 窗口，无 AWT 边框）。
 *
 * 承担窗口操作、桌面唯一返回入口与全局入口（搜索/账号/消息/设置），须放在 `CpTheme` 内、`Navigator` 之上。
 * 使用不裁切的 `BoxWithConstraints` 容纳下拉建议，按左右按钮实际占位确定拖动区宽度。
 * ⚠️ 播放页沉浸态（[LocalWindowImmersive]）下除窗口控制钮外其余元素淡出并在结束后摘除节点，
 * 窗口按钮始终靠右，避免指针命中不可见控件。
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
    // 中等宽度时设置可能已在导航轨，不能重复显示。
    showSettings: Boolean = true,
    onToggleMiniMode: () -> Unit = { cp.player.app.ui.util.DesktopShell.isMiniMode = true },
    onToggleMobileMode: () -> Unit = { cp.player.app.ui.util.DesktopShell.isMobileMode = true },
    canGoForward: Boolean = false,
    onForward: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val profile by AppModel.userProfileFlow.collectAsState()
    val isMacOs = desktopPlatform() == "macos"
    val maximized = windowState.placement == WindowPlacement.Maximized
    val fullscreen = windowState.placement == WindowPlacement.Fullscreen
    val actions = buildList {
        add(
            TopBarAction(
                icon = { AccountIcon(profile?.avatarUrl, s.navigation.account) },
                label = s.navigation.account,
                onClick = onOpenAccount,
            ),
        )
        // 消息入口按产品设置不显示未读数量。调试专用的预览入口优先收入溢出菜单。
        if (showMessages) add(titleAction(Icons.AutoMirrored.Filled.Message, s.navigation.messages, onOpenMessages))
        if (showSettings) add(titleAction(Icons.Filled.Settings, s.navigation.settings, onOpenSettings))
        if (showDynamic) add(titleAction(Icons.Filled.DynamicFeed, s.navigation.tabDynamic, onOpenDynamic))
        if (AppVersion.isDesktopRunOrDebug) {
            add(titleAction(Icons.Filled.PhoneAndroid, s.appearance.mobilePreview, onToggleMobileMode))
        }
    }
    DesktopTitleBarContent(
        title = title,
        actions = actions,
        canGoBack = canGoBack,
        onBack = onBack,
        canGoForward = canGoForward,
        onForward = onForward,
        onSearch = onSearch,
        isMacOs = isMacOs,
        maximized = maximized,
        onClose = onClose,
        onMinimize = { windowState.isMinimized = true },
        onZoom = {
            windowState.placement = when {
                maximized || (isMacOs && fullscreen) -> WindowPlacement.Floating
                isMacOs -> WindowPlacement.Fullscreen
                else -> WindowPlacement.Maximized
            }
        },
        onToggleMiniMode = onToggleMiniMode,
        // Nucleus 仅在留白、标题上处理拖动和双击，不能截走搜索框的选词和按钮点击。
        dragArea = { it.windowDragArea(taoWindow) },
        modifier = modifier,
    )
}

private fun titleAction(icon: ImageVector, label: String, onClick: () -> Unit) = TopBarAction(
    icon = { Icon(icon, label, modifier = Modifier.size(20.dp)) },
    label = label,
    onClick = onClick,
)

/** 用可注入的窗口操作隔离 Tao 原生句柄，布局可在离屏场景和真实窗口复用。 */
@Composable
internal fun DesktopTitleBarContent(
    title: String,
    actions: List<TopBarAction>,
    canGoBack: Boolean,
    onBack: () -> Unit,
    canGoForward: Boolean,
    onForward: () -> Unit,
    onSearch: (String) -> Unit,
    isMacOs: Boolean,
    maximized: Boolean,
    onClose: () -> Unit,
    onMinimize: () -> Unit,
    onZoom: () -> Unit,
    onToggleMiniMode: () -> Unit,
    dragArea: @Composable (Modifier) -> Modifier,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val immersive = LocalWindowImmersive.current
    val chromeAlpha by animateFloatAsState(
        targetValue = if (immersive) 0f else 1f,
        // 与播放页展开保持同一时长。
        animationSpec = tween(durationMillis = CpMotion.PlayerExpandMs),
        label = "titleBarChromeAlpha",
    )
    val showChrome = !immersive || chromeAlpha > 0.01f
    // 沉浸模式会卸载搜索框，已处理的 Ctrl+K 不能在再次展开后抢回焦点。
    var handledSearchFocus by remember { mutableLongStateOf(0L) }
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val bgAlpha = if (customInterfaceBg) chromeAlpha * 0.72f else chromeAlpha
    val sidebarInset = with(LocalDensity.current) {
        DesktopShell.sidebarOccupiedWidthPx.toDp()
    }

    BoxWithConstraints(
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
        val layout = desktopTitleBarLayout(maxWidth, isMacOs, actions.size, LocalDensity.current.fontScale)
        // 标题栏为可溢出的普通布局，需显式传递深浅主题内容色给 IconButton 和 AppBarRow。
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (isMacOs) {
                        MacosTrafficLights(
                            onClose = onClose,
                            onMinimize = onMinimize,
                            onZoom = onZoom,
                            modifier = Modifier.fillMaxHeight().width(MacosTrafficLightsWidth),
                        )
                    }
                    if (showChrome) {
                        val fade = Modifier.chromeFade(chromeAlpha, interactive = !immersive)
                        if (isMacOs) ChromeSeparator(fade)
                        val trafficWidth = if (isMacOs) MacosTrafficLightsWidth + ChromeSeparatorWidth else 0.dp
                        Row(
                            modifier = Modifier.width(layout.leadingWidth - trafficWidth).fillMaxHeight().then(fade),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val navSpec = CpMotion.spatialFast<Dp>()
                            val historyWidth by animateDpAsState(
                                targetValue = if (canGoBack || canGoForward) HistoryWidth else 0.dp,
                                animationSpec = navSpec,
                                label = "desktopHistoryWidth",
                            )
                            if (historyWidth > 0.dp) {
                                Row(
                                    modifier = Modifier.width(historyWidth).clipToBounds()
                                        .padding(start = HistoryStartPadding),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    HistoryButton(Icons.AutoMirrored.Filled.ArrowBack, s.common.back, canGoBack, onBack)
                                    HistoryButton(Icons.AutoMirrored.Filled.ArrowForward, s.shortcuts.actionForward, canGoForward, onForward)
                                }
                            }
                            Box(
                                modifier = dragArea(Modifier.weight(1f).fillMaxHeight()),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                val start = lerp(CpSpacing.pageHorizontal, 8.dp, (historyWidth / HistoryWidth).coerceIn(0f, 1f))
                                val fadeSpec = CpMotion.effectsFast<Float>()
                                AnimatedContent(
                                    targetState = title,
                                    transitionSpec = { fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec) },
                                    label = "desktopTitleBarText",
                                ) { currentTitle ->
                                    CpText(
                                        text = currentTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        modifier = Modifier.padding(start = start, end = 8.dp),
                                    )
                                }
                            }
                        }
                        TitleBarSearch(
                            onSearch = onSearch,
                            focusRequest = DesktopShell.focusGlobalSearchNonce.takeUnless { it == handledSearchFocus } ?: 0L,
                            onFocusHandled = { handledSearchFocus = it },
                            dragArea = { Spacer(dragArea(it)) },
                            modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = SearchGutter).then(fade),
                        )
                        if (layout.trailingDragWidth > 0.dp) {
                            Spacer(dragArea(Modifier.width(layout.trailingDragWidth).fillMaxHeight()))
                        }
                        CpAppBarActionRow(
                            actions = actions,
                            maxItemCount = layout.actionSlots,
                            modifier = fade,
                        )
                    } else {
                        // 沉浸时只保留系统控件和拖拽区，搜索与业务按钮不再接收焦点。
                        Spacer(dragArea(Modifier.weight(1f).fillMaxHeight()))
                    }
                    ChromeSeparator(Modifier.chromeFade(chromeAlpha, interactive = true))
                    WindowControlButton(Icons.Filled.PictureInPictureAlt, s.player.miniPlayer, onClick = onToggleMiniMode)
                    if (!isMacOs) {
                        val english = s === CpStrings.en
                        WindowControlButton(Icons.Filled.Remove, if (english) "Minimize" else "最小化", onClick = onMinimize)
                        WindowControlButton(
                            icon = if (maximized) Icons.Filled.FilterNone else Icons.Filled.CropSquare,
                            contentDescription = when {
                                maximized -> if (english) "Restore" else "向下还原"
                                else -> if (english) "Maximize" else "最大化"
                            },
                            onClick = onZoom,
                        )
                        WindowControlButton(Icons.Filled.Close, s.common.close, danger = true, onClick = onClose)
                    }
                }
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
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HistoryButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    CpHoverReveal(fullText = label, placement = CpHoverRevealPlacement.Below) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(HistoryButtonWidth),
        ) {
            Icon(icon, label, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AccountIcon(avatarUrl: String?, label: String) {
    if (!avatarUrl.isNullOrBlank()) {
        AsyncImage(
            model = rememberCoverImageRequest(avatarUrl, targetPx = 128),
            contentDescription = label,
            modifier = Modifier.size(28.dp).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Icon(Icons.Filled.Person, label, modifier = Modifier.size(20.dp))
    }
}

/** 动画中先拦截点击，待淡出后彻底移除控件。 */
private fun Modifier.chromeFade(alpha: Float, interactive: Boolean): Modifier {
    val faded = graphicsLayer { this.alpha = alpha }
    if (interactive) return faded
    return faded.focusProperties { canFocus = false }.pointerInput(Unit) {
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

/** 窗口按钮的命中区直达窗口边缘。关闭键仍采用错误色水波纹。 */
@Composable
@Suppress("DEPRECATION")
private fun WindowControlButton(
    icon: ImageVector,
    contentDescription: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    CpHoverReveal(fullText = contentDescription, placement = CpHoverRevealPlacement.Below) {
        CompositionLocalProvider(
            LocalRippleConfiguration provides RippleConfiguration(
                color = if (danger) colors.error else colors.onSurface,
                rippleAlpha = RippleAlpha(
                    draggedAlpha = 0.16f,
                    focusedAlpha = 0.12f,
                    hoveredAlpha = 0.20f,
                    pressedAlpha = 0.24f,
                ),
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(WindowSlotWidth)
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(),
                        onClick = onClick,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription, modifier = Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}
