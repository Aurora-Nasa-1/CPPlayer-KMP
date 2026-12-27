package cp.player.app.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey

/**
 * 测试侧的路由键：主源集已把路由状态交给 Nav3（[AppNavKey]），而滚动恢复 / 空白回归这些
 * 诊断用例只需要「任意 [RoutePage] 进栈 / 出栈」，这里给它们一对一的最小映射。
 */
internal data class TestRouteKey(val id: Long, val page: RoutePage) : NavKey {
    val contentKey: String get() = "test-route:${page.key}:$id"
}

/** 测试侧单栈：与主源集的 [CpNavStack] 同一条实现，只收窄成旧用例用到的那几个动作。 */
internal class PageStack(start: RoutePage) {
    private var nextId = 0L

    internal val stack = CpNavStack(TestRouteKey(nextId++, start), TestRouteKey::contentKey)

    val size: Int get() = stack.size

    fun push(page: RoutePage) {
        stack.push(TestRouteKey(nextId++, page))
    }

    fun pop(): Boolean = stack.pop()
}

@Composable
internal fun rememberPageStack(start: RoutePage, key: String): PageStack {
    val stack = remember(key) { PageStack(start) }
    DisposableEffect(stack) { onDispose { stack.stack.clearAll() } }
    return stack
}

/** 测试侧显示宿主：直接复用主源集的 [CpNavDisplay]（装饰器 + 转场都在里面）。 */
@Composable
internal fun RouteDisplay(
    stack: PageStack,
    backEnabled: Boolean = true,
    predictiveBackEnabled: Boolean = true,
    transition: (from: PageMotion, to: PageMotion, isPop: Boolean) -> ContentTransform =
        { _, _, _ -> EnterTransition.None togetherWith ExitTransition.None },
    predictiveTransition: ((from: PageMotion, to: PageMotion, swipeEdge: Int) -> ContentTransform)? = null,
) {
    val entryProvider: (TestRouteKey) -> NavEntry<TestRouteKey> = remember {
        { key ->
            NavEntry(
                key = key,
                contentKey = key.contentKey,
                metadata = motionMetadata.getValue(PageMotion.Default),
            ) { routeKey -> routeKey.page.Content() }
        }
    }
    CpNavDisplay(
        stack = stack.stack,
        entryProvider = entryProvider,
        contentKeyOf = TestRouteKey::contentKey,
        routeKeyNameOf = { it.page.key },
        backEnabled = backEnabled,
        predictiveBackEnabled = predictiveBackEnabled,
        transition = transition,
        predictiveTransition = predictiveTransition,
    )
}

/** 所有导航场景使用单调的 16 ms 帧间隔，逐帧释放不做像素断言的 Skia 快照。 */
internal class NavigationFrames(private val scene: ImageComposeScene) {
    private var frameTimeNanos = 0L

    fun pump(milliseconds: Long) {
        val end = frameTimeNanos + milliseconds * 1_000_000L
        while (frameTimeNanos < end) {
            frameTimeNanos += 16_000_000L
            scene.render(frameTimeNanos).close()
        }
    }
}
