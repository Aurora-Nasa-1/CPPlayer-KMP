package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.ParabolicFlight
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import kotlin.math.roundToInt

/**
 * 一个右键菜单项。[danger] 为 true 时以错误色呈现（删除 / 移除类操作），
 * [enabled] 为 false 时置灰且不可点。`items` 列表里穿插 [Separator] 可以画分隔线。
 */
data class CpContextMenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val danger: Boolean = false,
    /** 当前生效项（排序方式等选择型菜单）：以主题色高亮。 */
    val isSelected: Boolean = false,
    /** 点击后是否自动关闭菜单；多选过滤等需要连续点选的菜单项可设为 false。 */
    val dismissOnClick: Boolean = true,
)

/** 菜单里的水平分隔线占位项。 */
val CpContextMenuSeparator: CpContextMenuItem =
    CpContextMenuItem(label = "", onClick = {}, enabled = false)

private fun CpContextMenuItem.isSeparator(): Boolean = this === CpContextMenuSeparator

/**
 * 通用右键菜单区域（桌面端）。
 *
 * 包住 [content]，用户在内容上按下鼠标**右键**时，在光标位置弹出 M3 风格菜单。
 * 只响应鼠标（[PointerType.Mouse]）的副键 —— 触屏 / 触控板的长按语义不在这里，
 * 各列表行仍走各自 `onLongClick`（进入多选等）。
 *
 * ### 为什么不用 material3 的 DropdownMenu
 * DropdownMenu 锚定在父布局底部而不是光标处：菜单挂在整页内容上时，
 * 菜单会飞到页面底边再叠加 offset，光标在哪完全无关。这里直接用
 * `Popup(alignment = TopStart)`，offset 取**事件在本节点的局部坐标**，
 * 菜单精确出现在光标下。
 *
 * ### 为什么 pointerInput 里读 `rememberUpdatedState`
 * `pointerInput(Unit)` 的块只随 key 重启；菜单项列表每次重组都是新实例
 * （回调里捕获着最新的 model / index），直接闭包捕获会拿到旧列表。
 * 弹出时机只依赖"有没有菜单"，具体项在 Popup 组合时经 [currentItems] 取最新值。
 *
 * [items] 为 null（或空）时不弹菜单，行为与没有包裹一致 —— 调用方按
 * "当前上下文有没有可用的动作" 来决定传不传。
 *
 * ### 页面包裹用法（[passive] = true）
 *
 * 包住**整页**给「空白处右键 → 刷新」这类页面级菜单时必须开 passive：
 * 此时监听从 Initial 挪到 **Main** 被动等 —— 事件在 Main 是子→父的顺序，
 * 行内自己的 [CpContextMenu]（Initial 消费）与 clickable（Main 消费 down）都跑在
 * 前面。子级已消费的右键（歌曲行菜单、卡片上的点击手势）就不再弹页面菜单，
 * 只有没有任何子级接手的**空白 / 纯文本**区域才弹 —— 默认 Initial 模式会父子
 * 同时弹出两个菜单。
 */
@Composable
fun CpContextMenu(
    items: List<CpContextMenuItem>?,
    modifier: Modifier = Modifier,
    passive: Boolean = false,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val currentItems by rememberUpdatedState(items)
    var showAt by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    val visibleState = remember { MutableTransitionState(false) }
    var lastItems by remember { mutableStateOf(items.orEmpty()) }
    if (!items.isNullOrEmpty()) {
        lastItems = items
    }
    val dismissMenu = { visibleState.targetState = false }
    LaunchedEffect(visibleState.currentState, visibleState.targetState) {
        if (!visibleState.currentState && !visibleState.targetState) showAt = null
    }

    val boxModifier = if (enabled) {
        modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                // 记录右键按下位置；**释放时**才真正弹出。
                // 为什么不等 Press 直接弹：桌面端 Popup 是独立窗口且（focusable）会抢走
                // 焦点，随后的 Release 事件落在「已失焦的宿主窗口」上，在部分场景会被
                // 当成一次外部点击把刚弹出的菜单立即关掉 —— 表现就是「右键没反应」。
                // Press 只记录坐标 + 在 Initial 阶段消费掉（避免行内 combinedClickable
                // 把右键当成又一次点击 / 长按），等 Release 再弹就干净了。
                var pressAt: androidx.compose.ui.geometry.Offset? = null
                val dragSlopPx = 32.dp.toPx()
                // passive：Main 被动等（见 KDoc）；默认 Initial 抢先消费。
                val pass = if (passive) PointerEventPass.Main else PointerEventPass.Initial
                while (true) {
                    val event = awaitPointerEvent(pass)
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.type != PointerType.Mouse) continue
                    when {
                        event.type == PointerEventType.Press && event.buttons.isSecondaryPressed -> {
                            // passive：子级（行菜单 / 点击手势）已消费的右键不抢 —— 只在
                            // 空白区弹页面级菜单。
                            if (passive && change.isConsumed) {
                                pressAt = null
                            } else {
                                pressAt = change.position
                                event.changes.forEach { it.consume() }
                            }
                        }
                        // pressAt 非空 ⇒ 上一条 Press 是右键（主键按下不会走到这），此时副键
                        // 已松开（isSecondaryPressed 为 false），确认是右键的 Release。
                        // 拖离宿主区域或拖拽距离过大时取消弹出，避免右拖误触菜单。
                        event.type == PointerEventType.Release &&
                            !event.buttons.isSecondaryPressed &&
                            pressAt != null -> {
                            val releasePos = change.position
                            val inBounds = releasePos.x in 0f..size.width.toFloat() &&
                                releasePos.y in 0f..size.height.toFloat()
                            val withinSlop = (releasePos - pressAt).getDistance() <= dragSlopPx
                            if (inBounds && withinSlop) {
                                val latest = currentItems
                                if (!latest.isNullOrEmpty()) {
                                    lastItems = latest
                                    showAt = releasePos
                                    visibleState.targetState = true
                                }
                            }
                            pressAt = null
                        }
                        // 右键按下后又触发滚轮或其他按键时取消，避免过期坐标在后续释放时误弹。
                        event.type == PointerEventType.Scroll || event.type == PointerEventType.Press -> {
                            pressAt = null
                        }
                    }
                }
            }
        }
    } else {
        modifier
    }

    Box(boxModifier) {
        content()
        val anchor = showAt
        val showPopup = visibleState.currentState || visibleState.targetState
        if (anchor != null && showPopup && lastItems.isNotEmpty()) {
            val density = LocalDensity.current
            val gapPx = with(density) { 4.dp.roundToPx() }
            val marginPx = with(density) { 8.dp.roundToPx() }
            val positionProvider = remember(anchor, gapPx, marginPx) {
                CpContextMenuPositionProvider(anchor, gapPx, marginPx)
            }
            CpMenuPopup(
                visibleState = visibleState,
                positionProvider = positionProvider,
                items = lastItems,
                onDismiss = dismissMenu,
            )
        }
    }
}

private val MenuEnterTransition = fadeIn(
    animationSpec = tween(durationMillis = 100, easing = CpMotion.EmphasizedDecelerateEasing),
) + scaleIn(
    initialScale = 0.96f,
    animationSpec = tween(durationMillis = 100, easing = CpMotion.EmphasizedDecelerateEasing),
)

private val MenuExitTransition = fadeOut(
    animationSpec = tween(durationMillis = 75, easing = FastOutLinearInEasing),
) + scaleOut(
    targetScale = 0.97f,
    animationSpec = tween(durationMillis = 75, easing = FastOutLinearInEasing),
)

/**
 * 桌面端右键菜单与锚定「更多」菜单共用的弹出层容器，统一快的小淡入淡出动效与面板样式。
 */
@Composable
private fun CpMenuPopup(
    visibleState: MutableTransitionState<Boolean>,
    positionProvider: PopupPositionProvider,
    items: List<CpContextMenuItem>,
    onDismiss: () -> Unit,
) {
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        // clippingEnabled = true：确保菜单完全被约束在宿主软件窗口内，
        // 结合 PositionProvider 的动态翻转与安全边距钳制，
        // 彻底杜绝菜单穿出到系统桌面或被边缘截断的问题。
        properties = PopupProperties(focusable = true, clippingEnabled = true),
    ) {
        AnimatedVisibility(
            visibleState = visibleState,
            enter = MenuEnterTransition,
            exit = MenuExitTransition,
        ) {
            CpContextMenuPanel(
                items = items,
                onDismiss = onDismiss,
            )
        }
    }
}

private fun splitContextMenuGroups(items: List<CpContextMenuItem>): List<List<CpContextMenuItem>> {
    val groups = mutableListOf<List<CpContextMenuItem>>()
    var current = mutableListOf<CpContextMenuItem>()
    for (item in items) {
        if (item.isSeparator()) {
            if (current.isNotEmpty()) {
                groups.add(current)
                current = mutableListOf()
            }
        } else {
            current.add(item)
        }
    }
    if (current.isNotEmpty()) {
        groups.add(current)
    }
    return groups
}

/**
 * 桌面端右键 / 锚定菜单面板。
 *
 * 采用统一的高架背景面板承载所有菜单分组与分割线，并为桌面鼠标提供即时悬停高亮、
 * 手型指针提示、内容自适应宽度与键盘上下导航，避免移动端分段卡片留白透底和触屏水波纹拖沓感。
 */
@Composable
internal fun CpContextMenuPanel(
    items: List<CpContextMenuItem>,
    onDismiss: () -> Unit,
) {
    val indexedGroups = remember(items) {
        var nextIndex = 0
        splitContextMenuGroups(items).map { group ->
            group.map { item -> nextIndex++ to item }
        }
    }
    val flatItems = remember(indexedGroups) { indexedGroups.flatten().map { it.second } }
    val enabledIndices = remember(flatItems) {
        flatItems.mapIndexedNotNull { idx, item -> idx.takeIf { item.enabled } }
    }
    val hasAnyIcon = remember(flatItems) { flatItems.any { it.icon != null } }

    var keyboardFocusedIndex by remember(items) { mutableIntStateOf(-1) }
    val bringIntoViewRequesters = remember(flatItems.size) {
        List(flatItems.size) { BringIntoViewRequester() }
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: IllegalStateException) {
            // Popup 节点尚未完成焦点树附着时忽略首帧请求，避免崩溃。
        }
    }
    LaunchedEffect(keyboardFocusedIndex) {
        if (keyboardFocusedIndex in bringIntoViewRequesters.indices) {
            bringIntoViewRequesters[keyboardFocusedIndex].bringIntoView()
        }
    }

    val colors = MaterialTheme.colorScheme
    val isDark = LocalIsDarkTheme.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val basePanelColor = cpElevatedSurface()
    // 独立 Popup 无法直接采样主窗口壁纸模糊层；开启流体玻璃时保留轻微透底但抬高不透明度，保证菜单文字可读。
    val panelColor = if (liquidGlass) basePanelColor.copy(alpha = 0.90f) else basePanelColor
    val panelShape = MaterialTheme.shapes.large
    val itemShape = MaterialTheme.shapes.medium
    val panelBorder = if (liquidGlass) {
        rememberLiquidGlassBorder(LiquidGlassPreset.Floating)
    } else {
        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = if (isDark) 0.36f else 0.45f))
    }

    val scrollState = rememberScrollState()
    val panelInteraction = remember { MutableInteractionSource() }
    val panelHovered by panelInteraction.collectIsHoveredAsState()
    var viewportHeightPx by remember { mutableIntStateOf(0) }

    // 外层留出透明内边距，防止面板阴影被 Popup 窗口边缘裁断
    Box(modifier = Modifier.padding(6.dp)) {
        Surface(
            shape = panelShape,
            color = panelColor,
            tonalElevation = 0.dp,
            shadowElevation = if (isDark) 12.dp else 8.dp,
            border = panelBorder,
            modifier = Modifier
                .focusRequester(focusRequester)
                .focusable()
                .hoverable(panelInteraction)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Escape -> {
                            onDismiss()
                            true
                        }
                        Key.DirectionDown -> {
                            if (enabledIndices.isEmpty()) return@onPreviewKeyEvent false
                            val pos = enabledIndices.indexOf(keyboardFocusedIndex)
                            keyboardFocusedIndex = if (pos < 0 || pos == enabledIndices.lastIndex) {
                                enabledIndices.first()
                            } else {
                                enabledIndices[pos + 1]
                            }
                            true
                        }
                        Key.DirectionUp -> {
                            if (enabledIndices.isEmpty()) return@onPreviewKeyEvent false
                            val pos = enabledIndices.indexOf(keyboardFocusedIndex)
                            keyboardFocusedIndex = if (pos <= 0) {
                                enabledIndices.last()
                            } else {
                                enabledIndices[pos - 1]
                            }
                            true
                        }
                        Key.MoveHome -> {
                            if (enabledIndices.isEmpty()) return@onPreviewKeyEvent false
                            keyboardFocusedIndex = enabledIndices.first()
                            true
                        }
                        Key.MoveEnd -> {
                            if (enabledIndices.isEmpty()) return@onPreviewKeyEvent false
                            keyboardFocusedIndex = enabledIndices.last()
                            true
                        }
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            val target = flatItems.getOrNull(keyboardFocusedIndex)
                            if (target != null && target.enabled) {
                                if (target.dismissOnClick) onDismiss()
                                target.onClick()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                },
        ) {
            Box {
                Column(
                    modifier = Modifier
                        .widthIn(min = 200.dp, max = 280.dp)
                        .width(IntrinsicSize.Max)
                        .heightIn(max = 440.dp)
                        .onSizeChanged { viewportHeightPx = it.height }
                        .verticalScroll(scrollState)
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                ) {
                    indexedGroups.forEachIndexed { groupIndex, group ->
                        if (groupIndex > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                thickness = 1.dp,
                                color = colors.outlineVariant.copy(alpha = if (isDark) 0.28f else 0.38f),
                            )
                        }
                        group.forEach { (flatIndex, item) ->
                            CpContextMenuRow(
                                item = item,
                                shape = itemShape,
                                hasAnyIcon = hasAnyIcon,
                                isKeyboardFocused = keyboardFocusedIndex == flatIndex,
                                bringIntoViewRequester = bringIntoViewRequesters[flatIndex],
                                onHoverEntered = { keyboardFocusedIndex = -1 },
                                onDismiss = onDismiss,
                            )
                        }
                    }
                }
                if (scrollState.maxValue > 0 && viewportHeightPx > 0) {
                    val scrollbarHeight = with(LocalDensity.current) { viewportHeightPx.toDp() }
                    DesktopVerticalScrollbar(
                        state = scrollState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .height(scrollbarHeight)
                            .padding(vertical = 4.dp),
                        autoHide = true,
                        isContainerHovered = panelHovered,
                    )
                }
            }
        }
    }
}

@Composable
private fun CpContextMenuRow(
    item: CpContextMenuItem,
    shape: androidx.compose.ui.graphics.Shape,
    hasAnyIcon: Boolean,
    isKeyboardFocused: Boolean,
    bringIntoViewRequester: BringIntoViewRequester,
    onHoverEntered: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isDark = LocalIsDarkTheme.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()

    LaunchedEffect(hovered) {
        if (hovered) onHoverEntered()
    }

    val highlighted = item.enabled && (hovered || isKeyboardFocused)
    val contentColor = when {
        !item.enabled -> colors.onSurface.copy(alpha = 0.38f)
        item.danger -> colors.error
        item.isSelected -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val iconTint = when {
        !item.enabled -> colors.onSurface.copy(alpha = 0.38f)
        item.danger -> colors.error
        item.isSelected -> colors.onSecondaryContainer
        highlighted || pressed -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val targetRowBg = when {
        !item.enabled -> Color.Transparent
        item.danger && pressed -> colors.error.copy(alpha = if (isDark) 0.24f else 0.17f)
        item.danger && highlighted -> colors.error.copy(alpha = if (isDark) 0.16f else 0.11f)
        item.isSelected && (pressed || highlighted) -> colors.onSecondaryContainer
            .copy(alpha = if (pressed) 0.12f else 0.07f)
            .compositeOver(colors.secondaryContainer)
        item.isSelected -> colors.secondaryContainer
        pressed -> colors.onSurface.copy(alpha = if (isDark) 0.16f else 0.12f)
        highlighted -> colors.onSurface.copy(alpha = if (isDark) 0.10f else 0.07f)
        else -> Color.Transparent
    }
    val rowBg by animateColorAsState(
        targetValue = targetRowBg,
        animationSpec = CpMotion.effectsFast(),
        label = "contextMenuRowBg",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .bringIntoViewRequester(bringIntoViewRequester)
            .then(if (item.enabled) Modifier.cpPressScale(interaction, pressedScale = 0.985f) else Modifier)
            .clip(shape)
            .background(rowBg)
            .hoverable(interaction, enabled = item.enabled)
            .pointerHoverIcon(if (item.enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(
                enabled = item.enabled,
                interactionSource = interaction,
                indication = null,
            ) {
                if (item.dismissOnClick) onDismiss()
                item.onClick()
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.icon != null) {
            Icon(
                item.icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(17.dp),
            )
        } else if (hasAnyIcon) {
            Spacer(Modifier.size(17.dp))
        }
        CpText(
            item.label,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            fontWeight = if (item.isSelected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            reveal = CpTextReveal.None,
            modifier = Modifier.weight(1f),
        )
        if (item.isSelected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 移动端底部动作菜单（自适应形态）。
 *
 * 手机/触屏形态下替代桌面端光标悬浮菜单，以 M3E 分段列表底部抽屉展示动作列表。
 */
@Composable
private fun CpContextMenuBottomSheet(
    items: List<CpContextMenuItem>,
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val feedback = rememberSheetFeedback(onDismiss)
    val groups = remember(items) { splitContextMenuGroups(items) }
    LegacyModalBottomSheet(
        onDismissRequest = onDismiss,
        bottomPadding = 12.dp,
        skipPartiallyExpanded = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            groups.forEach { group ->
                Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                    group.forEachIndexed { idx, item ->
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val shape = rememberSegmentShape(
                            index = idx,
                            total = group.size,
                            pressed = pressed && item.enabled,
                            emphasized = item.isSelected,
                        )
                        val contentColor = when {
                            !item.enabled -> colors.onSurface.copy(alpha = 0.38f)
                            item.danger -> colors.error
                            item.isSelected -> colors.onSecondaryContainer
                            else -> colors.onSurface
                        }
                        val iconTint = when {
                            !item.enabled -> colors.onSurface.copy(alpha = 0.38f)
                            item.danger -> colors.error
                            item.isSelected -> colors.onSecondaryContainer
                            else -> colors.onSurfaceVariant
                        }
                        val containerColor = when {
                            item.danger -> colors.errorContainer.copy(alpha = 0.32f)
                            item.isSelected -> colors.secondaryContainer
                            else -> cpSheetInnerSurface()
                        }
                        val flightKind = when (item.label) {
                            s.library.addToQueue -> ParabolicFlight.Kind.ADD_TO_QUEUE
                            s.library.playNext, s.contextMenu.playNext -> ParabolicFlight.Kind.PLAY_NEXT
                            else -> null
                        }
                        val feedbackMessage = when (item.label) {
                            s.library.addToQueue -> s.library.queuedToPlay
                            else -> item.label
                        }
                        Surface(
                            onClick = {
                                // 弹层内的动作统一用宿主底部起点，避免 Popup 局部坐标串到主窗口左上角。
                                if (flightKind != null) ParabolicFlight.launchFromSheet(flightKind, null)
                                if (item.dismissOnClick) {
                                    feedback.run(feedbackMessage, { item.onClick() }, true)
                                } else {
                                    item.onClick()
                                }
                            },
                            enabled = item.enabled,
                            interactionSource = interaction,
                            shape = shape,
                            color = containerColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .cpPressScale(interaction, pressedScale = 0.985f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                item.icon?.let {
                                    Icon(
                                        it,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier.size(21.dp),
                                    )
                                    Spacer(Modifier.width(14.dp))
                                }
                                CpText(
                                    item.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = contentColor,
                                    fontWeight = if (item.isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                if (item.isSelected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.onSecondaryContainer,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 锚定按钮的弹出菜单（具备跨端形态感知能力）。
 *
 * - **桌面端**（[LocalWindowChromeActive] 为真）：菜单右上角钉在触发区域右下角，
 *   以 [Popup] 呈现光标级面板 [CpContextMenuPanel]。
 * - **移动端**（[LocalWindowChromeActive] 为假）：展开为底部弹层列表 [CpContextMenuBottomSheet]，
 *   符合触屏单手操作习惯。
 */
@Composable
fun CpAnchoredMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    items: List<CpContextMenuItem>?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val isDesktop = LocalWindowChromeActive.current
    val visibleState = remember { MutableTransitionState(false) }
    var lastItems by remember { mutableStateOf(items.orEmpty()) }
    if (!items.isNullOrEmpty()) {
        lastItems = items
    }
    val hasItems = !items.isNullOrEmpty()
    if (isDesktop) {
        visibleState.targetState = expanded && hasItems
    } else if (visibleState.currentState || visibleState.targetState) {
        visibleState.targetState = false
    }

    Box(modifier) {
        content()
        if (isDesktop) {
            val showPopup = visibleState.currentState || visibleState.targetState
            if (showPopup && lastItems.isNotEmpty()) {
                val density = LocalDensity.current
                val gapPx = with(density) { 4.dp.roundToPx() }
                val marginPx = with(density) { 8.dp.roundToPx() }
                val positionProvider = remember(gapPx, marginPx) {
                    CpAnchoredMenuPositionProvider(gapPx, marginPx)
                }
                CpMenuPopup(
                    visibleState = visibleState,
                    positionProvider = positionProvider,
                    items = lastItems,
                    onDismiss = onDismiss,
                )
            }
        } else if (expanded && hasItems) {
            CpContextMenuBottomSheet(items = items.orEmpty(), onDismiss = onDismiss)
        }
    }
}

/**
 * 桌面端右键菜单动态位置提供器。
 *
 * 保证右键菜单始终完整显示在宿主软件窗口（[windowSize]）内：
 * - **水平方向**：
 *   - LTR 下默认展开在光标右侧（`cursorX + gapPx`）；若右侧超出安全边界（`windowWidth - marginPx`），
 *     自动翻转至光标左侧（`cursorX - gapPx - menuWidth`）。
 *   - RTL 下反之，默认展开在光标左侧，不足时翻转至右侧。
 *   - 若两端空间均不足（如窗口极窄或光标处于极端位置），自动钳制在窗口内 `[minMarginX, maxMarginX]`。
 * - **垂直方向**：
 *   - 默认展开在光标下方（`cursorY + gapPx`）；若下方超出安全边界（`windowHeight - marginPx`），
 *     自动翻转至光标上方（`cursorY - gapPx - menuHeight`）。
 *   - 若上下空间均不足（如窗口较矮或菜单项较多），自动钳制在窗口内 `[minMarginY, maxMarginY]`。
 *
 * 结合 [PopupProperties.clippingEnabled] = true，彻底防止菜单穿出到系统桌面或被边缘截断。
 */
internal class CpContextMenuPositionProvider(
    private val cursorOffset: androidx.compose.ui.geometry.Offset,
    private val gapPx: Int = 4,
    private val marginPx: Int = 8,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val cursorX = anchorBounds.left + cursorOffset.x.roundToInt()
        val cursorY = anchorBounds.top + cursorOffset.y.roundToInt()

        val safeMaxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val safeMaxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)

        val minMarginX = marginPx.coerceAtMost(safeMaxX)
        val maxMarginX = (windowSize.width - popupContentSize.width - marginPx).coerceIn(minMarginX, safeMaxX)

        val minMarginY = marginPx.coerceAtMost(safeMaxY)
        val maxMarginY = (windowSize.height - popupContentSize.height - marginPx).coerceIn(minMarginY, safeMaxY)

        val isLtr = layoutDirection == LayoutDirection.Ltr

        val rightX = cursorX + gapPx
        val leftX = cursorX - gapPx - popupContentSize.width

        val x = if (isLtr) {
            when {
                rightX + popupContentSize.width <= windowSize.width - marginPx && rightX >= minMarginX -> rightX
                leftX >= minMarginX && leftX + popupContentSize.width <= windowSize.width - minMarginX -> leftX
                rightX + popupContentSize.width <= windowSize.width && rightX >= 0 -> rightX.coerceIn(minMarginX, maxMarginX)
                leftX >= 0 && leftX + popupContentSize.width <= windowSize.width -> leftX.coerceIn(minMarginX, maxMarginX)
                else -> (if (rightX > maxMarginX) leftX else rightX).coerceIn(minMarginX, maxMarginX)
            }
        } else {
            when {
                leftX >= minMarginX && leftX + popupContentSize.width <= windowSize.width - marginPx -> leftX
                rightX + popupContentSize.width <= windowSize.width - marginPx && rightX >= minMarginX -> rightX
                leftX >= 0 && leftX + popupContentSize.width <= windowSize.width -> leftX.coerceIn(minMarginX, maxMarginX)
                rightX + popupContentSize.width <= windowSize.width && rightX >= 0 -> rightX.coerceIn(minMarginX, maxMarginX)
                else -> (if (leftX < minMarginX) rightX else leftX).coerceIn(minMarginX, maxMarginX)
            }
        }

        val belowY = cursorY + gapPx
        val aboveY = cursorY - gapPx - popupContentSize.height
        val y = resolveMenuVerticalPosition(
            belowY = belowY,
            aboveY = aboveY,
            popupHeight = popupContentSize.height,
            windowHeight = windowSize.height,
            minMarginY = minMarginY,
            maxMarginY = maxMarginY,
        )

        return IntOffset(x, y)
    }
}

/**
 * 在优先向下展开与向上翻转之间选择保证菜单完整落入窗口的纵坐标。
 */
private fun resolveMenuVerticalPosition(
    belowY: Int,
    aboveY: Int,
    popupHeight: Int,
    windowHeight: Int,
    minMarginY: Int,
    maxMarginY: Int,
): Int = when {
    belowY + popupHeight <= windowHeight - minMarginY && belowY >= minMarginY -> belowY
    aboveY >= minMarginY && aboveY + popupHeight <= windowHeight - minMarginY -> aboveY
    belowY + popupHeight <= windowHeight && belowY >= 0 -> belowY.coerceIn(minMarginY, maxMarginY)
    aboveY >= 0 && aboveY + popupHeight <= windowHeight -> aboveY.coerceIn(minMarginY, maxMarginY)
    else -> (if (belowY > maxMarginY) aboveY else belowY).coerceIn(minMarginY, maxMarginY)
}

/**
 * 桌面端锚定菜单动态位置提供器。
 *
 * 保证锚定菜单（下拉菜单、三点更多菜单等）始终在宿主软件窗口（[windowSize]）内显示：
 * - 水平方向默认右对齐触发锚点；若超出窗口边界则自动向内钳制或翻转。
 * - 垂直方向默认在锚点下方展开；若下方空间不足则自动翻转至锚点上方展开。
 */
internal class CpAnchoredMenuPositionProvider(
    private val gapPx: Int = 4,
    private val marginPx: Int = 8,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val safeMaxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val safeMaxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)

        val minMarginX = marginPx.coerceAtMost(safeMaxX)
        val maxMarginX = (windowSize.width - popupContentSize.width - marginPx).coerceIn(minMarginX, safeMaxX)

        val minMarginY = marginPx.coerceAtMost(safeMaxY)
        val maxMarginY = (windowSize.height - popupContentSize.height - marginPx).coerceIn(minMarginY, safeMaxY)

        val isLtr = layoutDirection == LayoutDirection.Ltr

        val alignedX = if (isLtr) {
            anchorBounds.right - popupContentSize.width
        } else {
            anchorBounds.left
        }
        val x = alignedX.coerceIn(minMarginX, maxMarginX)

        val belowY = anchorBounds.bottom + gapPx
        val aboveY = anchorBounds.top - gapPx - popupContentSize.height
        val y = resolveMenuVerticalPosition(
            belowY = belowY,
            aboveY = aboveY,
            popupHeight = popupContentSize.height,
            windowHeight = windowSize.height,
            minMarginY = minMarginY,
            maxMarginY = maxMarginY,
        )

        return IntOffset(x, y)
    }
}
