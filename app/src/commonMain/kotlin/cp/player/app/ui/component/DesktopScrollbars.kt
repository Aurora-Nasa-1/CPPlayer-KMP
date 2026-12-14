package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ui.util.LocalKeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.PageScrollDirection
import cp.player.app.ui.util.PageScrollRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 桌面端滚动条。
 *
 * 安卓有自己的边缘滚动反馈，桌面端用户则习惯「右侧有一条可以拖的滚动条」。
 * [androidx.compose.foundation.VerticalScrollbar] 只在 JVM 目标存在，所以这里用
 * expect/actual 包一层：桌面端画真正的可拖拽滚动条，安卓端保持原样。
 *
 * **不要**在页面里直接写 `Column(Modifier.verticalScroll(state))` / `LazyColumn(...)`，
 * 改用下面的 [ScrollColumn] / [LazyScrollColumn] / [LazyScrollRow]。它们除了滚动之外，
 * 还会在末端留出一条滚动条槽位并把滚动条叠上去——两端行为一致，只有桌面端真的画出滚动条。
 *
 * 桌面端只在「内容确实超出、而且超出得不止最后几个像素」时才画滚动条：可见比例达到
 * 95% 以上时滑块几乎占满整条轨道，看着像一条贴边的竖线，不如不画。阈值见 desktopMain
 * 的 `AlmostVisibleFraction`。安卓端不受影响（边缘滚动反馈照旧）。
 */

/**
 * 滚动条槽位宽度。桌面端要留白避免滚动条压住内容，安卓端为 0。
 *
 * 这个槽位**始终**留着，不跟着滚动条的显隐变化：槽位只影响宽度，一旦跟着变，
 * 窄列里的文本会重新折行 → 内容高度变 → 又反过来影响显隐判定，可能来回抖；
 * 而且内容会因为滚动条的出现/消失横向平移，比一直留一条同色留白更刺眼。
 */
expect val desktopScrollbarGutter: Dp

@Composable
expect fun DesktopVerticalScrollbar(
    state: ScrollState,
    modifier: Modifier = Modifier,
    autoHide: Boolean = false,
    isContainerHovered: Boolean = false,
)

@Composable
expect fun DesktopVerticalScrollbar(
    state: LazyListState,
    modifier: Modifier = Modifier,
    autoHide: Boolean = false,
    isContainerHovered: Boolean = false,
)

@Composable
expect fun DesktopHorizontalScrollbar(state: LazyListState, modifier: Modifier = Modifier)

/**
 * 壳层下发的**小播放器尾留白**（默认 0）。
 *
 * 底栏小播放器是**浮层**，浮在内容之上 —— 所以内容必须能在它下面继续铺一段，
 * 用户滚到底时最后一项才不会被压住。这段留白只能加在**滚动内容的末尾**
 * （`LazyColumn.contentPadding` / `verticalScroll` 内容后面的 padding）。
 *
 * ⚠️ **不能**改成给内容区挂 `Modifier.padding(bottom = 预留)`：那会把内容区**裁短**，
 * 于是「屏幕底部到内容区底边」之间永远空着一条 —— 小播放器正好坐在那条空白里，
 * 看起来就像它自带了背景（也真的会挡住页面背景/壁纸）。这正是本 local 存在的原因。
 *
 * 由 `MainScreen` / `App` 在渲染小播放器的那一层 provide；三者（当前位置、预留量、
 * 小播放器自身）必须来自**同一个**状态源，否则内容会让位而小播放器不动（或反过来）。
 */
val LocalMiniPlayerTailSpace = compositionLocalOf { 0.dp }

/**
 * 等价于 `Column(modifier.verticalScroll(state))`，但右侧叠加桌面滚动条。
 *
 * 注意 `modifier` 作用在外层容器（滚动视口）上，`contentPadding` 作用在滚动内容上
 * —— 也就是说 `contentPadding` 会随内容一起滚走，和 `verticalScroll` 之后接 `padding` 一致。
 */
@Composable
fun ScrollColumn(
    modifier: Modifier = Modifier,
    state: ScrollState = rememberScrollState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    // 与 [LazyScrollColumn] 对齐：壳层的「小播放器尾留白」要通过这两个 local 下发，
    // 而窄屏的首页 / 搜索 / 曲库走的就是这一条（`verticalScroll`）。
    // 缺了它们，窄屏的列表末尾就差一条留白 —— 最后一项被小播放器压住。
    userScrollEnabled: Boolean = true,
    autoHideScrollbar: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 尾留白由**壳层**下发：`contentPadding.bottom` 对静态内容意味着「往下多铺一条」，
    // 而不是「把视口裁短」—— 后者会让浮在上面的小播放器坐进一条空白带里，
    // 看起来像它自带了背景。详见 MiniPlayerTailSpace。
    val shellTail = LocalMiniPlayerTailSpace.current
    val priority = LocalKeyboardScrollPriority.current
    val surfaceActive = LocalKeyboardSurfaceActive.current
    val scope = rememberCoroutineScope()
    val layoutState = remember { ScrollEntryLayoutState() }
    var viewportHeightPx by remember { mutableFloatStateOf(0f) }

    val deltaDispatcher = remember(state) { ScrollDeltaDispatcher(state, scope) }
    val scrollEntry = remember(state, userScrollEnabled, deltaDispatcher) {
        PageScrollRegistry.Entry(
            priority = priority,
            surfaceActive = surfaceActive,
            // 用最近一次实测值初始化：entry 被重建（换 state）时不该退回「未就位」。
            isVisibleAndLaidOut = layoutState.laidOut,
            hasFocusedChild = layoutState.focused,
            canScrollUp = { state.canScrollBackward },
            canScrollDown = { state.canScrollForward },
            performScrollDelta = { deltaPx -> deltaDispatcher.dispatch(deltaPx) },
            perform = { direction ->
                if (!userScrollEnabled) return@Entry false
                val viewport = state.viewportSize.takeIf { it > 0 }?.toFloat() ?: viewportHeightPx
                val step = (viewport * 0.85f).coerceAtLeast(120f).roundToInt()
                when (direction) {
                    PageScrollDirection.PAGE_UP -> {
                        if (!state.canScrollBackward) return@Entry false
                        val target = (state.value - step).coerceAtLeast(0)
                        scope.launch { state.animateScrollTo(target) }
                        true
                    }
                    PageScrollDirection.PAGE_DOWN -> {
                        if (!state.canScrollForward) return@Entry false
                        val target = (state.value + step).coerceAtMost(state.maxValue)
                        scope.launch { state.animateScrollTo(target) }
                        true
                    }
                    PageScrollDirection.TOP -> {
                        if (!state.canScrollBackward) return@Entry false
                        scope.launch { state.animateScrollTo(0) }
                        true
                    }
                    PageScrollDirection.BOTTOM -> {
                        if (!state.canScrollForward) return@Entry false
                        scope.launch { state.animateScrollTo(state.maxValue) }
                        true
                    }
                }
            },
        )
    }
    // `priority` / `surfaceActive` 来自组合（CompositionLocal 与参数，都是被观察的），
    // 每次重组都同步；「已就位 / 已获焦」则只能由布局与焦点回调直写 entry，见 ScrollEntryLayoutState。
    SideEffect {
        deltaDispatcher.userScrollEnabled = userScrollEnabled
        scrollEntry.priority = priority
        scrollEntry.surfaceActive = surfaceActive && userScrollEnabled
    }
    DisposableEffect(scrollEntry) {
        PageScrollRegistry.register(scrollEntry)
        onDispose {
            scrollEntry.clearWindowBounds()
            PageScrollRegistry.unregister(scrollEntry)
        }
    }

    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val trackedModifier = modifier
        .onGloballyPositioned { coords ->
            val laidOut = coords.syncToScrollEntry(scrollEntry)
            layoutState.laidOut = laidOut
            scrollEntry.isVisibleAndLaidOut = laidOut
            viewportHeightPx = coords.size.height.toFloat()
        }
        .onFocusChanged { focus ->
            layoutState.focused = focus.hasFocus
            scrollEntry.hasFocusedChild = focus.hasFocus
        }
    val containerModifier = if (autoHideScrollbar) trackedModifier.hoverable(hoverSource) else trackedModifier
    Box(containerModifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = if (autoHideScrollbar) 0.dp else desktopScrollbarGutter)
                .verticalScroll(state, enabled = userScrollEnabled)
                // ⚠️ 钳非负：壳层下发的尾留白是 spring 动画值（回落 0 时下冲穿负），
                // 负 Dp 进 PaddingValues 直接抛「Padding must be non-negative」。
                .padding(contentPadding + PaddingValues(bottom = shellTail.coerceAtLeast(0.dp))),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
        DesktopVerticalScrollbar(
            state = state,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            autoHide = autoHideScrollbar,
            isContainerHovered = hovered,
        )
    }
}

/**
 * 等价于 `LazyColumn(...)`，但右侧叠加桌面滚动条。
 * 参数含义与 [LazyColumn] 完全一致，直接换名字即可。
 */
@Composable
fun LazyScrollColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    userScrollEnabled: Boolean = true,
    showScrollbar: Boolean = true,
    autoHideScrollbar: Boolean = false,
    scrollbarBottomPadding: Dp = 0.dp,
    /**
     * 顶部渐隐的底色；`null`（默认）表示不画。
     *
     * 只在**内容已经滚上去**（`canScrollBackward`）时才浮现，滚回顶部就淡掉 ——
     * 「有东西被截断」的那一下才出现的投影，比一条常驻的渐变条更像 elevation。
     */
    topScrimColor: Color? = null,
    topScrimHeight: Dp = 14.dp,
    bottomScrimColor: Color? = null,
    bottomScrimHeight: Dp = 14.dp,
    content: LazyListScope.() -> Unit,
) {
    val priority = LocalKeyboardScrollPriority.current
    val surfaceActive = LocalKeyboardSurfaceActive.current
    val scope = rememberCoroutineScope()
    val layoutState = remember { ScrollEntryLayoutState() }
    var viewportHeightPx by remember { mutableFloatStateOf(0f) }

    val deltaDispatcher = remember(state) { ScrollDeltaDispatcher(state, scope) }
    val scrollEntry = remember(state, userScrollEnabled, deltaDispatcher) {
        PageScrollRegistry.Entry(
            priority = priority,
            surfaceActive = surfaceActive,
            // 用最近一次实测值初始化：entry 被重建（换 state）时不该退回「未就位」。
            isVisibleAndLaidOut = layoutState.laidOut,
            hasFocusedChild = layoutState.focused,
            canScrollUp = { state.canScrollBackward },
            canScrollDown = { state.canScrollForward },
            performScrollDelta = { deltaPx -> deltaDispatcher.dispatch(deltaPx) },
            perform = { direction ->
                if (!userScrollEnabled) return@Entry false
                val viewport = state.layoutInfo.viewportSize.height.takeIf { it > 0 }?.toFloat() ?: viewportHeightPx
                val step = (viewport * 0.85f).coerceAtLeast(120f)
                when (direction) {
                    PageScrollDirection.PAGE_UP -> {
                        if (!state.canScrollBackward) return@Entry false
                        scope.launch { state.animateScrollBy(-step) }
                        true
                    }
                    PageScrollDirection.PAGE_DOWN -> {
                        if (!state.canScrollForward) return@Entry false
                        scope.launch { state.animateScrollBy(step) }
                        true
                    }
                    PageScrollDirection.TOP -> {
                        if (!state.canScrollBackward) return@Entry false
                        scope.launch { state.animateScrollToItem(0) }
                        true
                    }
                    PageScrollDirection.BOTTOM -> {
                        if (!state.canScrollForward) return@Entry false
                        val total = state.layoutInfo.totalItemsCount
                        if (total <= 0) return@Entry false
                        scope.launch {
                            state.animateScrollToItem(total - 1)
                            if (state.canScrollForward) {
                                state.animateScrollBy(viewport.coerceAtLeast(240f))
                            }
                        }
                        true
                    }
                }
            },
        )
    }
    // 同 ScrollColumn：只有组合期的量走 SideEffect，「已就位 / 已获焦」由布局与焦点回调直写 entry。
    SideEffect {
        deltaDispatcher.userScrollEnabled = userScrollEnabled
        scrollEntry.priority = priority
        scrollEntry.surfaceActive = surfaceActive && userScrollEnabled
    }
    DisposableEffect(scrollEntry) {
        PageScrollRegistry.register(scrollEntry)
        onDispose {
            scrollEntry.clearWindowBounds()
            PageScrollRegistry.unregister(scrollEntry)
        }
    }

    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val trackedModifier = modifier
        .onGloballyPositioned { coords ->
            val laidOut = coords.syncToScrollEntry(scrollEntry)
            layoutState.laidOut = laidOut
            scrollEntry.isVisibleAndLaidOut = laidOut
            viewportHeightPx = coords.size.height.toFloat()
        }
        .onFocusChanged { focus ->
            layoutState.focused = focus.hasFocus
            scrollEntry.hasFocusedChild = focus.hasFocus
        }
    val containerModifier = if (autoHideScrollbar) trackedModifier.hoverable(hoverSource) else trackedModifier
    Box(containerModifier) {
        // 这里刻意只 `fillMaxWidth` 而不是 `fillMaxSize`：几个底部弹层用的是
        // `heightIn(max = …)`（高度该由内容决定），`fillMaxSize` 会把它们撑到上限高度。
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = if (!showScrollbar || autoHideScrollbar) 0.dp else desktopScrollbarGutter),
            state = state,
            // 同上：尾留白走 contentPadding（内容一直铺到底），不是裁短视口。
            // ⚠️ 钳非负：留白是 spring 动画值，回落 0 时下冲穿负会直接崩（同 ScrollColumn）。
            contentPadding = contentPadding + PaddingValues(bottom = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            userScrollEnabled = userScrollEnabled,
            content = content,
        )
        if (topScrimColor != null) {
            // 只在「内容确实滚上去了」时才画：停在顶部不画。
            // 用 `derivedStateOf` 把 LayoutInfo 的读取压成一个布尔，
            // 否则滚动过程中每一帧都会因为读到 layoutInfo 而重组。
            val scrolledAway by remember { derivedStateOf { state.canScrollBackward } }
            val scrimAlpha by animateFloatAsState(
                targetValue = if (scrolledAway) 1f else 0f,
                animationSpec = tween(durationMillis = 160),
                label = "lazyScrollTopScrim",
            )
            if (scrimAlpha > 0.01f) {
                val top = topScrimColor
                val baseAlpha = top.alpha * scrimAlpha
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(topScrimHeight)
                        .background(
                            Brush.verticalGradient(
                                0f to top.copy(alpha = baseAlpha * 0.94f),
                                0.38f to top.copy(alpha = baseAlpha * 0.56f),
                                0.72f to top.copy(alpha = baseAlpha * 0.16f),
                                1f to Color.Transparent,
                            ),
                        ),
                )
            }
        }
        if (bottomScrimColor != null) {
            val canScrollDown by remember { derivedStateOf { state.canScrollForward } }
            val bottomAlpha by animateFloatAsState(
                targetValue = if (canScrollDown) 1f else 0f,
                animationSpec = tween(durationMillis = 160),
                label = "lazyScrollBottomScrim",
            )
            if (bottomAlpha > 0.01f) {
                val bottom = bottomScrimColor
                val baseAlpha = bottom.alpha * bottomAlpha
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(bottomScrimHeight)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.28f to bottom.copy(alpha = baseAlpha * 0.16f),
                                0.62f to bottom.copy(alpha = baseAlpha * 0.56f),
                                1f to bottom.copy(alpha = baseAlpha * 0.94f),
                            ),
                        ),
                )
            }
        }
        if (showScrollbar) {
            DesktopVerticalScrollbar(
                state = state,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(bottom = scrollbarBottomPadding.coerceAtLeast(0.dp)),
                autoHide = autoHideScrollbar,
                isContainerHovered = hovered,
            )
        }
    }
}

/**
 * 等价于 `LazyRow(...)`，但底部叠加桌面滚动条，并且支持鼠标垂直滚轮横向滚动。
 *
 * ⚠️ 滚轮是**兜底**而不是抢占：外层纵向页面还能滚时，滚轮归页面；只有页面滚到顶 / 底、
 * 事件无人消费，才由 `desktopHorizontalWheelScroll` 转成横向位移（见其 KDoc）。
 * 早期版本抢先消费，导致鼠标停在卡片行上时页面「只能往上滚、往下滚没反应」。
 *
 * LazyRow 的交叉轴（高度）是包裹内容的，所以这里刻意不用 `fillMaxSize`；
 * 槽位通过 `contentPadding` 的 bottom 留出，滚动条正好落在这一条留白上。
 */
@Composable
fun LazyScrollRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    Box(modifier) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().desktopHorizontalWheelScroll(state),
            state = state,
            contentPadding = contentPadding + PaddingValues(bottom = desktopScrollbarGutter),
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = verticalAlignment,
            userScrollEnabled = userScrollEnabled,
            content = content,
        )
        DesktopHorizontalScrollbar(
            state = state,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        )
    }
}

/**
 * 滚动容器「是否已就位 / 是否持有键盘焦点」的最近一次实测值（**普通字段，不是 snapshot state**）。
 *
 * 这两个量只喂给 [PageScrollRegistry.Entry]，从不参与组合。早先它们是 `mutableStateOf`
 * 再由 `SideEffect` 抄进 entry —— 那是错的：`SideEffect` 里的读取**不参与快照观察**，
 * 布局回调写进去不会触发重组，抄写那一步也就不再执行。于是值可能永远停在 `false`
 * （最典型：从搜索页来回一趟，页面中途被量成 0 高），注册表把在屏的首页判成「未就位」，
 * `PageUp` / `PageDown` / `Home` / `End` 找不到页面目标就直接漏给聚焦的侧栏。
 *
 * 现在由 `onGloballyPositioned` / `onFocusChanged` 直写，entry 重建时也用这里的最新值初始化。
 */
private class ScrollEntryLayoutState {
    var laidOut: Boolean = false
    var focused: Boolean = false
}

private class ScrollDeltaDispatcher(
    private val state: ScrollableState,
    private val scope: CoroutineScope,
) {
    var userScrollEnabled: Boolean = true
    private var pendingDeltaPx: Float = 0f
    private var drainJob: Job? = null

    fun dispatch(deltaPx: Float): Boolean {
        if (!userScrollEnabled || deltaPx == 0f || !deltaPx.isFinite()) return false
        val canScroll = if (deltaPx > 0f) state.canScrollForward else state.canScrollBackward
        if (!canScroll) return false
        pendingDeltaPx += deltaPx
        if (drainJob?.isActive != true) {
            drainJob = scope.launch {
                while (pendingDeltaPx != 0f) {
                    val step = pendingDeltaPx
                    pendingDeltaPx = 0f
                    state.scrollBy(step)
                }
            }
        }
        return true
    }
}

private fun LayoutCoordinates.syncToScrollEntry(entry: PageScrollRegistry.Entry): Boolean {
    val laidOut = isAttached && size.width > 0 && size.height > 0
    if (laidOut) {
        val bounds = boundsInWindow()
        entry.setWindowBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
    } else {
        entry.clearWindowBounds()
    }
    return laidOut
}
