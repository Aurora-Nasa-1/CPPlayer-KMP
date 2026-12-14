package cp.player.app.ui.util

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 当前宿主窗口是否连接了实体键盘。
 *
 * 桌面端与 Wasm 端默认为 `true`；Android 端由 `App` 实时收集 `hardwareKeyboardConnectedChanges()`
 * 下发，供搜索栏形态、平板播放器控件与设置入口按键盘接入状态自适应。
 */
val LocalHardwareKeyboardConnected = staticCompositionLocalOf { true }

/**
 * 键盘翻页滚动（`PageUp` / `PageDown` / `Home` / `End`）的容器优先级。
 *
 * 同屏出现多个可滚动容器时（例如桌面左侧边栏 + 主页面、设置主列表 + 详情页、弹窗队列）：
 * 先按 `OVERLAY > DETAIL > PAGE > SIDEBAR` 裁决，同优先级内有键盘焦点的容器优先；
 * 避免点击侧栏/列表项留下焦点后 `PageUp` / `PageDown` / `Home` / `End` 被侧栏锁死。
 */
enum class KeyboardScrollPriority {
    SIDEBAR,
    PAGE,
    DETAIL,
    OVERLAY,
}

val LocalKeyboardScrollPriority = compositionLocalOf { KeyboardScrollPriority.PAGE }

/**
 * 当前子树在视觉层级上是否未被全屏覆层 / 上层面板遮挡。
 *
 * `TabContent` 与 `DesktopPane` 会让已访问页保留在组合中以维持滚动位置；
 * 被遮挡层设为 `false` 后，键盘翻页、刷新与子页切换不会误操作看不见的底层页面。
 */
val LocalKeyboardSurfaceActive = compositionLocalOf { true }

enum class PageScrollDirection {
    PAGE_UP,
    PAGE_DOWN,
    TOP,
    BOTTOM,
}

enum class PagerStepDirection {
    PREV,
    NEXT,
}

/**
 * 页面可滚动容器注册表，统一响应 `PageUp` / `PageDown` / `Home` / `End`。
 */
object PageScrollRegistry {
    class Entry(
        var priority: KeyboardScrollPriority,
        var surfaceActive: Boolean,
        var isVisibleAndLaidOut: Boolean = false,
        var hasFocusedChild: Boolean = false,
        val canScrollUp: () -> Boolean,
        val canScrollDown: () -> Boolean,
        val perform: (PageScrollDirection) -> Boolean,
        val performScrollDelta: ((Float) -> Boolean)? = null,
    ) {
        internal var sequence: Long = 0L
        private var hasWindowBounds: Boolean = false
        private var windowLeft: Float = 0f
        private var windowTop: Float = 0f
        private var windowRight: Float = 0f
        private var windowBottom: Float = 0f

        fun setWindowBounds(left: Float, top: Float, right: Float, bottom: Float) {
            hasWindowBounds = right > left && bottom > top
            windowLeft = left
            windowTop = top
            windowRight = right
            windowBottom = bottom
        }

        fun clearWindowBounds() {
            hasWindowBounds = false
            windowLeft = 0f
            windowTop = 0f
            windowRight = 0f
            windowBottom = 0f
        }

        internal fun containsWindowPoint(x: Float, y: Float): Boolean =
            hasWindowBounds && x >= windowLeft && x <= windowRight && y >= windowTop && y <= windowBottom
    }

    private val entries = mutableListOf<Entry>()
    private var nextSequence = 0L

    fun register(entry: Entry): Entry {
        entry.sequence = ++nextSequence
        entries.add(entry)
        return entry
    }

    fun unregister(entry: Entry) {
        entries.remove(entry)
    }

    fun dispatch(direction: PageScrollDirection, overlayOnly: Boolean = false): Boolean {
        val candidates = if (overlayOnly) entries.filter { it.priority == KeyboardScrollPriority.OVERLAY } else entries
        val target = selectTarget(candidates, direction)
        if (target != null) return target.perform(direction)
        // 页面或详情区已可见就位但到达滚动边界（或内容无需滚动）时，
        // 仍消费本次 PageUp/PageDown/Home/End，避免回落到 Compose ScrollableNode 误滚侧栏。
        //
        // 判据只看 `surfaceActive`、**不再**要求 `isVisibleAndLaidOut`：那是布局期实测值，
        // 页面刚回到屏上（或刚从转场里量成 0 高）时可能还是旧值；那时若不肯吞，
        // 按键就会漏到聚焦的侧栏上去 —— 正是「PageUp/PageDown 总是滚侧栏」。
        // 页面确实被压在下面时 `surfaceActive` 已经是 false（见 LocalKeyboardSurfaceActive），
        // 所以这里放宽不会误伤。
        if (!overlayOnly && candidates.any {
                it.surfaceActive && it.priority >= KeyboardScrollPriority.PAGE
            }
        ) {
            return true
        }
        return false
    }

    /**
     * 供平台容器（例如 Android `View.canScrollVertically`）查询当前是否有活跃的可垂直滚动页面容器。
     * [direction] 遵循 Android View 语义：`> 0` 表示向下滚（内容上移），`< 0` 表示向上滚，`0` 表示任一方向。
     */
    fun canScrollVertically(direction: Int): Boolean =
        entries.any { entry ->
            entry.surfaceActive && entry.isVisibleAndLaidOut && when {
                direction > 0 -> entry.canScrollDown()
                direction < 0 -> entry.canScrollUp()
                else -> entry.canScrollUp() || entry.canScrollDown()
            }
        }

    /**
     * 在原生层（例如平板全屏下系统未把滚轮 / 双指触控板事件交给 Compose 滚动节点）兜底分发像素级垂直滚动。
     * [deltaPx] > 0 表示向下滚（露出下方内容），< 0 表示向上滚；[windowX]/[windowY] 为窗口坐标（可选）。
     */
    fun dispatchScrollDelta(
        deltaPx: Float,
        windowX: Float? = null,
        windowY: Float? = null,
    ): Boolean {
        if (deltaPx == 0f || !deltaPx.isFinite()) return false
        val pointerX = windowX?.takeIf { it.isFinite() }
        val pointerY = windowY?.takeIf { it.isFinite() }
        val ordered = entries
            .asSequence()
            .filter { entry ->
                entry.surfaceActive &&
                    entry.isVisibleAndLaidOut &&
                    entry.performScrollDelta != null &&
                    if (deltaPx > 0f) entry.canScrollDown() else entry.canScrollUp()
            }
            .sortedWith(
                compareByDescending<Entry> { it.priority.ordinal }
                    .thenByDescending {
                        if (pointerX != null && pointerY != null && it.containsWindowPoint(pointerX, pointerY)) 1 else 0
                    }
                    .thenByDescending { if (it.hasFocusedChild) 1 else 0 }
                    .thenByDescending { it.sequence },
            )
        return ordered.any { entry -> entry.performScrollDelta?.invoke(deltaPx) == true }
    }

    internal fun selectTarget(
        candidates: List<Entry>,
        direction: PageScrollDirection,
    ): Entry? {
        // 页面上有任何一个「已激活」的 PAGE 及以上容器，侧栏就不参与竞争 —— 哪怕它此刻
        // 还没落定尺寸（布局实测值刚翻、或被转场量成过 0）。翻页键被侧栏吃掉，
        // 当事人看到的正是「焦点被判在侧栏」。
        val activeNonSidebar = candidates.any {
            it.surfaceActive && it.priority >= KeyboardScrollPriority.PAGE
        }
        val ordered = candidates
            .asSequence()
            .filter {
                it.surfaceActive &&
                    it.isVisibleAndLaidOut &&
                    (!activeNonSidebar || it.priority >= KeyboardScrollPriority.PAGE) &&
                    (it.canScrollUp() || it.canScrollDown())
            }
            .sortedWith(
                compareByDescending<Entry> { it.priority.ordinal }
                    .thenByDescending { if (it.hasFocusedChild) 1 else 0 }
                    .thenByDescending { it.sequence },
            )
        return ordered.firstOrNull { entry ->
            when (direction) {
                PageScrollDirection.PAGE_UP,
                PageScrollDirection.TOP -> entry.canScrollUp()
                PageScrollDirection.PAGE_DOWN,
                PageScrollDirection.BOTTOM -> entry.canScrollDown()
            }
        }
    }

    internal fun clearForTest() {
        entries.clear()
    }
}

/**
 * 页面内分页（如播放器歌词/控制/评论分页、下载管理标签页，以及主壳层标签兜底）注册表。
 */
object PagePagerRegistry {
    class Entry(
        var surfaceActive: Boolean,
        var isVisibleAndLaidOut: Boolean = true,
        val isFallback: Boolean = false,
        val step: (PagerStepDirection) -> Boolean,
    ) {
        internal var sequence: Long = 0L
    }

    private val entries = mutableListOf<Entry>()
    private var nextSequence = 0L

    fun register(entry: Entry): Entry {
        entry.sequence = ++nextSequence
        entries.add(entry)
        return entry
    }

    fun unregister(entry: Entry) {
        entries.remove(entry)
    }

    fun dispatch(direction: PagerStepDirection): Boolean {
        val ordered = entries
            .filter { it.surfaceActive && it.isVisibleAndLaidOut }
            .sortedWith(
                compareBy<Entry> { if (it.isFallback) 1 else 0 }
                    .thenByDescending { it.sequence },
            )
        for (entry in ordered) {
            if (entry.step(direction)) return true
        }
        return false
    }

    internal fun clearForTest() {
        entries.clear()
    }
}

/**
 * 当前可刷新页面的刷新动作注册表（供 `刷新当前页` 快捷键调用）。
 */
object PageRefreshRegistry {
    class Entry(
        var surfaceActive: Boolean,
        var isVisibleAndLaidOut: Boolean = false,
        val onRefresh: () -> Unit,
    ) {
        internal var sequence: Long = 0L
    }

    private val entries = mutableListOf<Entry>()
    private var nextSequence = 0L

    fun register(entry: Entry): Entry {
        entry.sequence = ++nextSequence
        entries.add(entry)
        return entry
    }

    fun unregister(entry: Entry) {
        entries.remove(entry)
    }

    fun dispatch(): Boolean {
        val target = entries
            .filter { it.surfaceActive && it.isVisibleAndLaidOut }
            .maxByOrNull { it.sequence }
            ?: return false
        target.onRefresh()
        return true
    }

    internal fun clearForTest() {
        entries.clear()
    }
}

/**
 * 页内搜索框聚焦注册表（例如已在搜索页或设置页时按 `Ctrl/⌘ + F` 直接聚焦搜索框）。
 */
object PageSearchFocusRegistry {
    class Entry(
        var surfaceActive: Boolean,
        var isVisibleAndLaidOut: Boolean = true,
        val onFocusSearch: () -> Boolean,
    ) {
        internal var sequence: Long = 0L
    }

    private val entries = mutableListOf<Entry>()
    private var nextSequence = 0L

    fun register(entry: Entry): Entry {
        entry.sequence = ++nextSequence
        entries.add(entry)
        return entry
    }

    fun unregister(entry: Entry) {
        entries.remove(entry)
    }

    fun dispatch(): Boolean {
        val ordered = entries
            .filter { it.surfaceActive && it.isVisibleAndLaidOut }
            .sortedByDescending { it.sequence }
        for (entry in ordered) {
            if (entry.onFocusSearch()) return true
        }
        return false
    }

    internal fun clearForTest() {
        entries.clear()
    }
}

/**
 * 播放队列开关注册表（播放器展开页优先于底栏 MiniPlayer）。
 */
object QueueToggleRegistry {
    class Entry(
        var surfaceActive: Boolean,
        var isVisibleAndLaidOut: Boolean = true,
        var priority: Int = 1,
        val onToggle: () -> Unit,
    ) {
        internal var sequence: Long = 0L
    }

    private val entries = mutableListOf<Entry>()
    private var nextSequence = 0L

    fun register(entry: Entry): Entry {
        entry.sequence = ++nextSequence
        entries.add(entry)
        return entry
    }

    fun unregister(entry: Entry) {
        entries.remove(entry)
    }

    fun dispatch(): Boolean {
        val target = entries
            .filter { it.surfaceActive && it.isVisibleAndLaidOut }
            .sortedWith(
                compareByDescending<Entry> { it.priority }
                    .thenByDescending { it.sequence },
            )
            .firstOrNull()
            ?: return false
        target.onToggle()
        return true
    }

    internal fun clearForTest() {
        entries.clear()
    }
}
