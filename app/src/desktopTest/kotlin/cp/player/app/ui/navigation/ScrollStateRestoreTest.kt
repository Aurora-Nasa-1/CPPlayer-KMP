package cp.player.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import cp.player.app.ui.onDesktopUiThread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * 用正式的 [CpNavDisplay]、Nav3 状态装饰器和离屏逐帧转场，检查根列表退出再恢复。
 * [RoutePage.key] 依赖 qualifiedName，因此这些页面使用命名类。
 */
// 测试状态挂钩：文件级，测试开始时重置。
private var capturedListState: LazyListState? = null
private var capturedNav: PageStack? = null
private val scrollTarget = mutableIntStateOf(-1)

private class ListScreen : RoutePage {
    @Composable
    override fun Content() {
        val st = rememberLazyListState()
        DisposableEffect(st) {
            capturedListState = st
            onDispose { capturedListState = null }
        }
        LaunchedEffect(scrollTarget.intValue) {
            val target = scrollTarget.intValue
            if (target >= 0) st.scrollToItem(target)
        }
        LazyColumn(state = st, modifier = Modifier.fillMaxWidth()) {
            items(300) { i -> Text("item $i", modifier = Modifier.fillMaxWidth()) }
        }
    }
}

private class BlankScreen : RoutePage {
    @Composable
    override fun Content() {
        Text("blank")
    }
}

class ScrollStateRestoreTest {

    @Test
    fun `push 覆盖再返回，列表滚动位置应保留`() = onDesktopUiThread {
        capturedListState = null
        capturedNav = null
        scrollTarget.intValue = -1

        val scene = ImageComposeScene(width = 800, height = 600, density = Density(1f)) {
            val nav = rememberPageStack(ListScreen(), "test-routes")
            run {
                capturedNav = nav
                RouteDisplay(
                    stack = nav,
                    transition = { _, _, _ ->
                        fadeIn(tween(300)) togetherWith fadeOut(tween(220))
                    },
                )
            }
        }
        try {
            val frames = NavigationFrames(scene)
            frames.pump(2000)
            val st = assertNotNull(capturedListState, "首屏未组合")
            scrollTarget.intValue = 80
            frames.pump(1000)
            val before = st.firstVisibleItemIndex
            check(before > 0) { "前置失败：列表没滚下去（index=$before）" }

            // 滚动指令只执行一次，返回后必须由 Nav3 恢复位置。
            scrollTarget.intValue = -1
            capturedNav!!.push(BlankScreen())
            frames.pump(2000)
            capturedNav!!.pop()
            frames.pump(2000)

            val after = assertNotNull(capturedListState, "返回后列表未组合").firstVisibleItemIndex
            assertEquals(before, after, "pop 返回后滚动位置丢失：before=$before after=$after")
        } finally {
            scene.close()
            capturedNav = null
            scrollTarget.intValue = -1
        }
    }
}
