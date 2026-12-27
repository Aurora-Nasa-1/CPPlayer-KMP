package cp.player.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Density
import cp.player.app.ui.onDesktopUiThread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * 目的地进入组合时先显示加载态，异步切到真实列表。
 * 检查实例和模型均被重建时，退出前的列表位置仍可由 Nav3 恢复。
 */

private val captured3 = mutableMapOf<String, LazyListState>()
private var capturedNav3: PageStack? = null
private val scrollTarget3 = androidx.compose.runtime.mutableStateMapOf<String, Int>()

/** 模拟「按 Screen 实例记住的 ScreenModel」：数据异步加载，加载前页面渲染 loading。 */
private class FakeModel {
    var loaded by mutableStateOf(false)
        private set

    fun load() {
        loaded = true // 简化：下一帧即出数据（真实 app 是异步，效果同为结构翻转）
    }
}

private class ModelScreen(private val tag: String) : RoutePage {
    @Composable
    override fun Content() {
        // ⚠️ 按**实例** remember（等价 rememberScreenModel 的 per-instance store）
        val model = remember { FakeModel() }
        LaunchedEffect(Unit) { model.load() }
        if (!model.loaded) {
            Text("$tag loading…")
        } else {
            val st = rememberLazyListState()
            DisposableEffect(st, tag) {
                captured3[tag] = st
                onDispose { captured3.remove(tag) }
            }
            val target = scrollTarget3[tag] ?: -1
            LaunchedEffect(target) {
                if (target >= 0) st.scrollToItem(target)
            }
            LazyColumn(state = st, modifier = Modifier.fillMaxSize()) {
                items(300) { i -> Text("$tag $i", modifier = Modifier.fillMaxWidth()) }
            }
        }
    }
}

private class BlankScreen3 : RoutePage {
    @Composable
    override fun Content() {
        Text("blank")
    }
}

/** tab 实例与访问列表都只在当前组合内记住。 */
private class TabHostScreen3(private val selectHook: ((Int) -> Unit) -> Unit) : RoutePage {
    @Composable
    override fun Content() {
        val selectedIndexState = rememberSaveable { mutableIntStateOf(0) }
        val selectedIndex by selectedIndexState
        val visitedTabs = remember { mutableStateListOf(selectedIndex) }
        selectHook { index ->
            if (index !in visitedTabs) visitedTabs.add(index)
            selectedIndexState.intValue = index
        }
        val tabs = remember { listOf(ModelScreen("A"), ModelScreen("B")) }
        val retained = visitedTabs.sorted()
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                retained.forEach { index ->
                    // 和 MainNavDisplay 的 key(destId) 一样，按目的地匹配保存状态，不能用当前列表下标。
                    key(index) { Box(Modifier.fillMaxSize()) { tabs[index].Content() } }
                }
            },
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.getOrNull(retained.indexOf(selectedIndex))?.placeRelative(0, 0)
            }
        }
    }
}

class ModelReloadScrollRestoreTest {

    @Test
    fun `实例重建加模型重载后 push 返回滚动应保留`() = onDesktopUiThread {
        captured3.clear()
        scrollTarget3.clear()
        var selectTab: ((Int) -> Unit)? = null
        capturedNav3 = null

        val scene = ImageComposeScene(width = 800, height = 600, density = Density(1f)) {
            val nav = rememberPageStack(TabHostScreen3 { selectTab = it }, "test-routes")
            run {
                capturedNav3 = nav
                RouteDisplay(
                    stack = nav,
                    transition = { _, _, _ -> fadeIn(tween(300)) togetherWith fadeOut(tween(220)) },
                )
            }
        }
        try {
            val frames = NavigationFrames(scene)
            frames.pump(2000)
            val stA = assertNotNull(captured3["A"], "tab A 未组合")
            scrollTarget3["A"] = 80
            frames.pump(1000)
            val aBefore = stA.firstVisibleItemIndex
            check(aBefore > 0) { "前置失败：A 没滚下去" }

            // 切到 B（经宿主 hook）并滚 B
            val hook = selectTab ?: error("selectTab hook 未注入")
            hook(1)
            frames.pump(1000)
            val stB = assertNotNull(captured3["B"], "tab B 未组合")
            scrollTarget3["B"] = 120
            frames.pump(1000)
            val bBefore = stB.firstVisibleItemIndex
            check(bBefore > 0) { "前置失败：B 没滚下去" }

            scrollTarget3.clear()
            // push 覆盖 → pop 返回
            capturedNav3!!.push(BlankScreen3())
            frames.pump(2000)
            capturedNav3!!.pop()
            frames.pump(2000)

            // B 是选中 tab：等模型重载完（结构翻转后列表回来），滚动应恢复
            frames.pump(1000)
            val stB2 = assertNotNull(captured3["B"], "返回后 B 未组合")
            assertEquals(bBefore, stB2.firstVisibleItemIndex, "pop 返回后 B 滚动丢失（实例重建+模型重载破坏恢复）")
        } finally {
            scene.close()
            scrollTarget3.clear()
            captured3.clear()
            capturedNav3 = null
        }
    }
}
