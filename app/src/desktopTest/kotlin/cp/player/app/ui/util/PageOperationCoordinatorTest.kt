package cp.player.app.ui.util

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageOperationCoordinatorTest {

    @AfterTest
    fun tearDown() {
        PageScrollRegistry.clearForTest()
        PagePagerRegistry.clearForTest()
        PageRefreshRegistry.clearForTest()
        PageSearchFocusRegistry.clearForTest()
        QueueToggleRegistry.clearForTest()
    }

    @Test
    fun `page scroll prioritizes container priority over sidebar focus and uses focus to break ties`() {
        val actions = mutableListOf<String>()
        val sidebar = PageScrollRegistry.Entry(
            priority = KeyboardScrollPriority.SIDEBAR,
            surfaceActive = true,
            isVisibleAndLaidOut = true,
            hasFocusedChild = true,
            canScrollUp = { true },
            canScrollDown = { true },
            perform = { dir -> actions += "sidebar:$dir"; true },
        )
        val pageFocused = PageScrollRegistry.Entry(
            priority = KeyboardScrollPriority.PAGE,
            surfaceActive = true,
            isVisibleAndLaidOut = true,
            hasFocusedChild = true,
            canScrollUp = { true },
            canScrollDown = { false },
            perform = { dir -> actions += "pageFocused:$dir"; true },
        )
        val pageUnfocused = PageScrollRegistry.Entry(
            priority = KeyboardScrollPriority.PAGE,
            surfaceActive = true,
            isVisibleAndLaidOut = true,
            hasFocusedChild = false,
            canScrollUp = { true },
            canScrollDown = { true },
            perform = { dir -> actions += "pageUnfocused:$dir"; true },
        )
        val overlay = PageScrollRegistry.Entry(
            priority = KeyboardScrollPriority.OVERLAY,
            surfaceActive = true,
            isVisibleAndLaidOut = true,
            hasFocusedChild = false,
            canScrollUp = { false },
            canScrollDown = { true },
            perform = { dir -> actions += "overlay:$dir"; true },
        )
        PageScrollRegistry.register(sidebar)
        PageScrollRegistry.register(pageFocused)
        PageScrollRegistry.register(pageUnfocused)
        PageScrollRegistry.register(overlay)

        // OVERLAY beats everything even when SIDEBAR and PAGE have focus
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_DOWN))
        assertEquals(listOf("overlay:PAGE_DOWN"), actions)

        // For PAGE_UP, overlay cannot scroll up, so focused PAGE wins over unfocused PAGE and SIDEBAR
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_UP))
        assertEquals(listOf("overlay:PAGE_DOWN", "pageFocused:PAGE_UP"), actions)

        // When focused PAGE cannot scroll down, unfocused PAGE still beats focused SIDEBAR
        pageFocused.hasFocusedChild = false
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_DOWN))
        // overlay scrolls down again since it canScrollDown; test boundary fallthrough by disabling overlay
        overlay.surfaceActive = false
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_DOWN))
        assertEquals(
            listOf("overlay:PAGE_DOWN", "pageFocused:PAGE_UP", "overlay:PAGE_DOWN", "pageUnfocused:PAGE_DOWN"),
            actions,
        )
    }

    @Test
    fun `active page surface swallows paging keys even before it is laid out`() {
        val hit = mutableListOf<String>()
        PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.SIDEBAR,
                surfaceActive = true,
                isVisibleAndLaidOut = true,
                hasFocusedChild = true,
                canScrollUp = { true },
                canScrollDown = { true },
                perform = { dir -> hit += "sidebar:$dir"; true },
            ),
        )
        // 页面已激活（surfaceActive）但布局实测值还是旧值/尚未落定 —— 见 ScrollEntryLayoutState。
        val page = PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.PAGE,
                surfaceActive = true,
                isVisibleAndLaidOut = false,
                canScrollUp = { false },
                canScrollDown = { true },
                perform = { dir -> hit += "page:$dir"; true },
            ),
        )

        // 未就位时不该去滚一个没有实测尺寸的容器，但也**绝不能**漏给侧栏：吞掉。
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_DOWN))
        assertTrue(hit.isEmpty())

        // 就位后恢复正常派发（同一个 entry 从布局回调直接翻成 true）。
        page.isVisibleAndLaidOut = true
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_DOWN))
        assertEquals(listOf("page:PAGE_DOWN"), hit)

        // 页面被压在下面（surfaceActive=false）时侧栏仍可自行翻页。
        page.surfaceActive = false
        hit.clear()
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_UP))
        assertEquals(listOf("sidebar:PAGE_UP"), hit)
    }

    @Test
    fun `page scroll skips occluded or unlaidout entries`() {
        val hit = mutableListOf<String>()
        PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.OVERLAY,
                surfaceActive = false,
                isVisibleAndLaidOut = true,
                canScrollUp = { true },
                canScrollDown = { true },
                perform = { hit += "occluded"; true },
            ),
        )
        PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.DETAIL,
                surfaceActive = true,
                isVisibleAndLaidOut = false,
                canScrollUp = { true },
                canScrollDown = { true },
                perform = { hit += "hidden"; true },
            ),
        )
        // 详情区已激活但还没落定尺寸：不滚它，也不把按键漏给侧栏 —— 直接吞掉。
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.PAGE_DOWN))
        assertTrue(hit.isEmpty())

        PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.PAGE,
                surfaceActive = true,
                isVisibleAndLaidOut = true,
                canScrollUp = { true },
                canScrollDown = { true },
                perform = { hit += "visible"; true },
            ),
        )
        assertTrue(PageScrollRegistry.dispatch(PageScrollDirection.BOTTOM))
        assertEquals(listOf("visible"), hit)
    }

    @Test
    fun `page pager prefers non-fallback over fallback and respects surfaceActive`() {
        var stepOrder = mutableListOf<String>()
        var primaryResult = true
        val primary = PagePagerRegistry.Entry(
            surfaceActive = true,
            isVisibleAndLaidOut = true,
            isFallback = false,
            step = { dir ->
                stepOrder += "primary:$dir"
                primaryResult
            },
        )
        val fallback = PagePagerRegistry.Entry(
            surfaceActive = true,
            isVisibleAndLaidOut = true,
            isFallback = true,
            step = { dir ->
                stepOrder += "fallback:$dir"
                true
            },
        )
        PagePagerRegistry.register(primary)
        PagePagerRegistry.register(fallback)

        assertTrue(PagePagerRegistry.dispatch(PagerStepDirection.NEXT))
        assertEquals(listOf("primary:NEXT"), stepOrder)

        // When primary cannot step further, fallback handles it
        primaryResult = false
        assertTrue(PagePagerRegistry.dispatch(PagerStepDirection.PREV))
        assertEquals(listOf("primary:NEXT", "primary:PREV", "fallback:PREV"), stepOrder)

        // Occluded entries are ignored
        primary.surfaceActive = false
        fallback.surfaceActive = false
        assertFalse(PagePagerRegistry.dispatch(PagerStepDirection.NEXT))
    }

    @Test
    fun `refresh searchFocus and queueToggle follow surfaceActive and priority`() {
        val log = mutableListOf<String>()
        val refreshOld = PageRefreshRegistry.register(
            PageRefreshRegistry.Entry(surfaceActive = true, isVisibleAndLaidOut = true) { log += "r1" },
        )
        PageRefreshRegistry.register(
            PageRefreshRegistry.Entry(surfaceActive = false, isVisibleAndLaidOut = true) { log += "r2" },
        )
        assertTrue(PageRefreshRegistry.dispatch())
        refreshOld.isVisibleAndLaidOut = false
        assertFalse(PageRefreshRegistry.dispatch())

        val search = PageSearchFocusRegistry.register { log += "s1"; true }
        val overlay = PageSearchFocusRegistry.register { log += "s2"; true }
        assertTrue(PageSearchFocusRegistry.dispatch())
        PageSearchFocusRegistry.unregister(overlay)
        PageSearchFocusRegistry.register { log += "unavailable"; false }
        assertTrue(PageSearchFocusRegistry.dispatch())
        PageSearchFocusRegistry.unregister(search)
        assertFalse(PageSearchFocusRegistry.dispatch())

        val mini = QueueToggleRegistry.register(
            QueueToggleRegistry.Entry(surfaceActive = true, priority = 1) { log += "mini" },
        )
        val player = QueueToggleRegistry.register(
            QueueToggleRegistry.Entry(surfaceActive = true, priority = 2) { log += "player" },
        )
        assertTrue(QueueToggleRegistry.dispatch())
        player.surfaceActive = false
        assertTrue(QueueToggleRegistry.dispatch())
        mini.surfaceActive = false
        assertFalse(QueueToggleRegistry.dispatch())

        assertEquals(listOf("r1", "s2", "unavailable", "s1", "unavailable", "player", "mini"), log)
    }

    @Test
    fun `canScrollVertically and dispatchScrollDelta route to active laid-out pane`() {
        val deltas = mutableListOf<Pair<String, Float>>()
        var leftCanDown = true
        var rightCanUp = false
        var rightCanDown = true

        val left = PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.PAGE,
                surfaceActive = true,
                isVisibleAndLaidOut = true,
                hasFocusedChild = true,
                canScrollUp = { false },
                canScrollDown = { leftCanDown },
                perform = { false },
                performScrollDelta = { delta -> deltas += "left" to delta; true },
            ).apply { setWindowBounds(100f, 0f, 500f, 800f) },
        )
        val right = PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.PAGE,
                surfaceActive = true,
                isVisibleAndLaidOut = true,
                hasFocusedChild = false,
                canScrollUp = { rightCanUp },
                canScrollDown = { rightCanDown },
                perform = { false },
                performScrollDelta = { delta -> deltas += "right" to delta; true },
            ).apply { setWindowBounds(520f, 0f, 1000f, 800f) },
        )

        assertTrue(PageScrollRegistry.canScrollVertically(1))
        assertFalse(PageScrollRegistry.canScrollVertically(-1))
        assertTrue(PageScrollRegistry.canScrollVertically(0))

        // Invalid or zero deltas are ignored
        assertFalse(PageScrollRegistry.dispatchScrollDelta(0f, 600f, 200f))
        assertFalse(PageScrollRegistry.dispatchScrollDelta(Float.NaN, 600f, 200f))

        // Pointer inside right pane selects right even though left has focus
        assertTrue(PageScrollRegistry.dispatchScrollDelta(120f, 600f, 200f))
        // Pointer in sidebar/outside any scrollable pane falls back to focused/active pane
        assertTrue(PageScrollRegistry.dispatchScrollDelta(80f, 20f, 200f))

        // Hovered pane at boundary cannot scroll up -> returns false when neither can scroll up
        assertFalse(PageScrollRegistry.dispatchScrollDelta(-60f, 600f, 200f))

        // Overlay always outranks page even when pointer falls inside left pane
        val overlay = PageScrollRegistry.register(
            PageScrollRegistry.Entry(
                priority = KeyboardScrollPriority.OVERLAY,
                surfaceActive = true,
                isVisibleAndLaidOut = true,
                canScrollUp = { true },
                canScrollDown = { true },
                perform = { false },
                performScrollDelta = { delta -> deltas += "overlay" to delta; true },
            ),
        )
        assertTrue(PageScrollRegistry.dispatchScrollDelta(45f, 200f, 200f))

        // Inactive or unlaid-out entries do not report canScrollVertically
        overlay.surfaceActive = false
        left.surfaceActive = false
        right.isVisibleAndLaidOut = false
        assertFalse(PageScrollRegistry.canScrollVertically(1))
        assertFalse(PageScrollRegistry.dispatchScrollDelta(50f, 600f, 200f))

        // Re-verify upward scroll once right pane can scroll backward
        right.isVisibleAndLaidOut = true
        rightCanUp = true
        leftCanDown = false
        rightCanDown = false
        assertTrue(PageScrollRegistry.canScrollVertically(-1))
        assertFalse(PageScrollRegistry.canScrollVertically(1))
        assertTrue(PageScrollRegistry.dispatchScrollDelta(-30f, 600f, 200f))

        assertEquals(
            listOf("right" to 120f, "left" to 80f, "overlay" to 45f, "right" to -30f),
            deltas,
        )
    }
}
