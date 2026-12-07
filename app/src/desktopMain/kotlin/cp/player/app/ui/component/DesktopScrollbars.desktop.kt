package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.v2.ScrollbarAdapter
import kotlin.math.roundToInt
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.CpMotion
import kotlinx.coroutines.delay

/** 桌面端留出滚动条槽位。 */
actual val desktopScrollbarGutter: Dp = 10.dp

/** 纤细悬浮滚动条宽度（用于侧栏等高密度容器）。 */
private val SlimScrollbarThickness = 4.dp

/** 悬浮滚动条距边缘的微留白。 */
private val SlimScrollbarInset = 3.dp

/** 停止滚动后的自动隐匿延迟（毫秒）。 */
private const val AutoHideLingerMillis = 900L

/**
 * 可见比例达到该值就不再画滚动条。
 *
 * 滑块长度 = `viewport / content`。只差最后几个像素时滑块会几乎占满整条轨道，
 * 看起来像一条贴着右边缘的竖线，比「干脆没有滚动条」更难看。
 * 0.95 ≈ 一屏能看到 95% 的内容 —— 此时用户拖不拖意义都不大。
 */
private const val AlmostVisibleFraction = 0.95

/**
 * 内容是否「几乎完整可见」（可见比例 ≥ [AlmostVisibleFraction]）。
 *
 * 用 `derivedStateOf` 包一层：`contentSize` / `viewportSize` 都是快照状态，
 * 滚动时每帧都会变。直接读会让外层容器跟着每帧重组；派生成一个 Boolean 之后，
 * 只有**判定真正翻转**的那一次才会触发重组。
 *
 * 尺寸未知（`contentSize <= 0` / `viewportSize <= 0`，首帧或空内容）一律按「隐藏」处理，
 * 免得先画出来再消失闪一下。
 */
@Composable
private fun rememberAlmostFullyVisible(adapter: ScrollbarAdapter): Boolean =
    remember(adapter) {
        derivedStateOf {
            val content = adapter.contentSize
            val viewport = adapter.viewportSize
            content <= 0.0 || viewport <= 0.0 || viewport >= content * AlmostVisibleFraction
        }
    }.value

/**
 * 主题感知的滚动条样式。
 *
 * Compose 默认样式是黑色半透明，在深色主题下几乎看不见；这里改成跟随
 * `onSurface`，浅色/深色主题都能看清，同时保持「未悬停时很淡」的桌面习惯。
 */
@Composable
private fun rememberCpScrollbarStyle(slim: Boolean = false): ScrollbarStyle {
    val thumb = MaterialTheme.colorScheme.onSurface
    return remember(thumb, slim) {
        ScrollbarStyle(
            minimalHeight = if (slim) 28.dp else 24.dp,
            thickness = if (slim) SlimScrollbarThickness else desktopScrollbarGutter,
            shape = RoundedCornerShape(percent = 50),
            hoverDurationMillis = 220,
            unhoverColor = thumb.copy(alpha = if (slim) 0.34f else 0.22f),
            hoverColor = thumb.copy(alpha = if (slim) 0.62f else 0.55f),
        )
    }
}

@Composable
private fun rememberAutoHideAlpha(
    autoHide: Boolean,
    isScrolling: Boolean,
    isContainerHovered: Boolean,
): Float {
    if (!autoHide) return 1f
    var lingerVisible by remember { mutableStateOf(false) }
    LaunchedEffect(isScrolling) {
        if (isScrolling) {
            lingerVisible = true
        } else if (lingerVisible) {
            delay(AutoHideLingerMillis)
            lingerVisible = false
        }
    }
    val targetAlpha = if (isContainerHovered || isScrolling || lingerVisible) 1f else 0f
    val alpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = CpMotion.effects(),
        label = "autoHideScrollbarAlpha",
    )
    return alpha
}

/**
 * 滚条与窗口边缘之间留出的距离。
 *
 * ⚠️ 必须和 `Main.kt` 里 `WindowDecoration.Undecorated(6.dp)` 的抓手厚度一致：
 * 无边框窗口的缩放抓手（`UndecoratedWindowResizer`）压在最外圈那 6dp 上，滚条又是贴着右边缘摆的
 * （`Alignment.CenterEnd`）。两者重叠时，**拖滚条会变成缩放窗口**。这里把滚条整体内缩同样的
 * 距离，让它完全落在抓手带之外。改一边就必须改另一边。
 */
private val ScrollbarEdgeInset = 6.dp

@Composable
actual fun DesktopVerticalScrollbar(
    state: ScrollState,
    modifier: Modifier,
    autoHide: Boolean,
    isContainerHovered: Boolean,
) {
    val adapter = rememberScrollbarAdapter(state)
    if (rememberAlmostFullyVisible(adapter)) return
    val alpha = rememberAutoHideAlpha(
        autoHide = autoHide,
        isScrolling = state.isScrollInProgress,
        isContainerHovered = isContainerHovered,
    )
    if (autoHide && alpha <= 0.01f) return
    val edgeInset = if (autoHide) SlimScrollbarInset else ScrollbarEdgeInset
    VerticalScrollbar(
        adapter = adapter,
        modifier = modifier
            .padding(end = edgeInset)
            .graphicsLayer { this.alpha = alpha },
        style = rememberCpScrollbarStyle(slim = autoHide),
    )
}

@Composable
private fun rememberStabilizedScrollbarAdapter(
    state: LazyListState,
    isVertical: Boolean,
): ScrollbarAdapter = remember(state, isVertical) {
    StabilizedLazyListScrollbarAdapter(state, isVertical)
}

/**
 * 记忆已测量 item 高度的 [ScrollbarAdapter]。
 *
 * Compose 默认的 `LazyListScrollbarAdapter` 每帧只按「当前可见 item 的平均高度」估算总高度：
 * 列表里混有不同高度的区块（如首屏大头图 + 统一行高列表、不同行数的分组卡片）时，
 * 滚动过程中均值来回波动，导致滚动条滑块长度忽长忽短。
 *
 * 这里缓存每个已见过的 `index -> size`，并用已观测尺寸的**中位数**估算未观测 item，
 * 避免单个大头图拉偏均值；滚动过程中滑块长度因此保持稳定。
 */
private class StabilizedLazyListScrollbarAdapter(
    private val state: LazyListState,
    private val isVertical: Boolean,
) : ScrollbarAdapter {
    private val observedSizes = HashMap<Int, Int>()
    private var lastTotalCount: Int = -1
    private var cachedObservedSum: Long = 0L
    private var cachedMedian: Double = 0.0
    private var medianDirty: Boolean = true

    private fun syncObservedSizes(layoutInfo: LazyListLayoutInfo) {
        val total = layoutInfo.totalItemsCount
        if (total != lastTotalCount) {
            if (total < lastTotalCount) {
                val iterator = observedSizes.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (entry.key >= total) {
                        cachedObservedSum -= entry.value
                        iterator.remove()
                    }
                }
            }
            lastTotalCount = total
            medianDirty = true
        }
        val visible = layoutInfo.visibleItemsInfo
        for (i in visible.indices) {
            val info = visible[i]
            val prev = observedSizes.put(info.index, info.size)
            if (prev != info.size) {
                cachedObservedSum += info.size - (prev ?: 0)
                medianDirty = true
            }
        }
        if (medianDirty) {
            cachedMedian = computeMedian(observedSizes)
            medianDirty = false
        }
    }

    override val viewportSize: Double
        get() = state.layoutInfo.let { info ->
            if (isVertical) info.viewportSize.height.toDouble()
            else info.viewportSize.width.toDouble()
        }

    override val contentSize: Double
        get() {
            val layoutInfo = state.layoutInfo
            val total = layoutInfo.totalItemsCount
            if (total == 0) return 0.0
            syncObservedSizes(layoutInfo)
            val unmeasuredCount = (total - observedSizes.size).coerceAtLeast(0)
            val itemsSum = cachedObservedSum.toDouble() + unmeasuredCount * cachedMedian
            val spacing = layoutInfo.mainAxisItemSpacing
            val padding = layoutInfo.beforeContentPadding + layoutInfo.afterContentPadding
            return itemsSum + (total - 1).coerceAtLeast(0).toDouble() * spacing + padding
        }

    override val scrollOffset: Double
        get() {
            val layoutInfo = state.layoutInfo
            val total = layoutInfo.totalItemsCount
            if (total == 0) return 0.0
            syncObservedSizes(layoutInfo)
            val first = layoutInfo.visibleItemsInfo.firstOrNull() ?: return 0.0
            val spacing = layoutInfo.mainAxisItemSpacing
            var offsetBeforeFirst = 0.0
            for (i in 0 until first.index) {
                offsetBeforeFirst += observedSizes[i]?.toDouble() ?: cachedMedian
            }
            val raw = offsetBeforeFirst + first.index.toDouble() * spacing - first.offset.toDouble()
            val maxOffset = (contentSize - viewportSize).coerceAtLeast(0.0)
            return raw.coerceIn(0.0, maxOffset)
        }

    override suspend fun scrollTo(scrollOffset: Double) {
        val layoutInfo = state.layoutInfo
        val total = layoutInfo.totalItemsCount
        if (total == 0) return
        syncObservedSizes(layoutInfo)
        val spacing = layoutInfo.mainAxisItemSpacing
        val maxOffset = (contentSize - viewportSize).coerceAtLeast(0.0)
        val target = scrollOffset.coerceIn(0.0, maxOffset)

        var acc = 0.0
        var targetIndex = 0
        var targetItemOffset = 0
        for (i in 0 until total) {
            val size = observedSizes[i]?.toDouble() ?: cachedMedian
            val step = size + if (i < total - 1) spacing else 0
            if (target < acc + step || i == total - 1) {
                targetIndex = i
                targetItemOffset = (target - acc).roundToInt().coerceAtLeast(0)
                break
            }
            acc += step
        }
        state.scrollToItem(targetIndex, targetItemOffset)
    }

    private companion object {
        fun computeMedian(sizes: Map<Int, Int>): Double {
            if (sizes.isEmpty()) return 0.0
            val arr = IntArray(sizes.size)
            var idx = 0
            for (v in sizes.values) {
                arr[idx++] = v
            }
            arr.sort()
            val mid = arr.size / 2
            return if (arr.size % 2 == 1) {
                arr[mid].toDouble()
            } else {
                (arr[mid - 1] + arr[mid]) / 2.0
            }
        }
    }
}

@Composable
actual fun DesktopVerticalScrollbar(
    state: LazyListState,
    modifier: Modifier,
    autoHide: Boolean,
    isContainerHovered: Boolean,
) {
    val adapter = rememberStabilizedScrollbarAdapter(state, isVertical = true)
    if (rememberAlmostFullyVisible(adapter)) return
    val alpha = rememberAutoHideAlpha(
        autoHide = autoHide,
        isScrolling = state.isScrollInProgress,
        isContainerHovered = isContainerHovered,
    )
    if (autoHide && alpha <= 0.01f) return
    val edgeInset = if (autoHide) SlimScrollbarInset else ScrollbarEdgeInset
    VerticalScrollbar(
        adapter = adapter,
        modifier = modifier
            .padding(end = edgeInset)
            .graphicsLayer { this.alpha = alpha },
        style = rememberCpScrollbarStyle(slim = autoHide),
    )
}

@Composable
actual fun DesktopHorizontalScrollbar(state: LazyListState, modifier: Modifier) {
    val adapter = rememberStabilizedScrollbarAdapter(state, isVertical = false)
    if (rememberAlmostFullyVisible(adapter)) return
    HorizontalScrollbar(
        adapter = adapter,
        modifier = modifier,
        style = rememberCpScrollbarStyle(),
    )
}
