package cp.player.app.ui.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.TransformOrigin
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cp.player.app.presentation.navigation.ReturnMode
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope
import cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpPageSurface
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Nav3 单栈容器：一个窗口（或主壳层里的一个顶层目的地）持有一条 [NavBackStack]。
 *
 * 与裸的 [NavBackStack] 相比多三件事：
 * - **前进栈**：被 [pop] 弹出的条目不会立刻丢弃，而是留在 `forward` 列表里，
 *   [forward] 可以原样放回去（鼠标侧键 / 标题栏前进键）；
 * - **ViewModelStore**：每个条目的 `contentKey` 对应一个 [ViewModelStoreProvider] owner，
 *   条目真正离栈时由装饰器清理（见 [rememberCpViewModelStoreNavEntryDecorator]）；
 * - **访问序号**：[nextVisitId] 给每一次 push 发一个不重复的 id，写进 [AppNavKey.visitId]，
 *   使「同一个页面再进一次」也拿到全新的 `contentKey`（滚动位置与 ScreenModel 各自独立）。
 */
class CpNavStack<T : NavKey>(
    start: T,
    private val contentKeyOf: (T) -> Any,
    private val sharedModels: ViewModelStoreProvider? = null,
) {
    internal fun nextVisitId(): Long = nextAppNavVisitId()
    private val backStack = NavBackStack(start)
    private val forwardKeys = mutableStateListOf<T>()

    internal val models: ViewModelStoreProvider =
        sharedModels ?: ViewModelStoreProvider(parentStore = null)

    /** 可观察的回退栈本体：直接喂给 `rememberDecoratedNavEntries`。 */
    internal val entries: List<T> get() = backStack

    val size: Int get() = backStack.size
    val first: T get() = backStack.first()
    val lastOrNull: T? get() = backStack.lastOrNull()
    val canForward: Boolean get() = forwardKeys.isNotEmpty()

    internal var lastTransitionIsPop: Boolean = false
        private set

    /** 该 `contentKey` 是否正躺在前进栈里（弹出后尚未丢弃）。 */
    internal fun isForwardContentKey(contentKey: Any): Boolean =
        forwardKeys.any { contentKeyOf(it) == contentKey }

    private fun clearForward() {
        for (key in forwardKeys) models.clearKey(contentKeyOf(key))
        forwardKeys.clear()
    }

    fun push(key: T) {
        lastTransitionIsPop = false
        clearForward()
        val keyId = contentKeyOf(key)
        backStack.removeAll { contentKeyOf(it) == keyId }
        backStack.add(key)
    }

    fun replace(key: T) {
        lastTransitionIsPop = false
        clearForward()
        val old = backStack.lastOrNull()
        backStack[backStack.lastIndex] = key
        if (old != null && contentKeyOf(old) != contentKeyOf(key)) {
            models.clearKey(contentKeyOf(old))
        }
    }

    fun replaceAll(key: T) {
        Snapshot.withMutableSnapshot {
            lastTransitionIsPop = false
            clearForward()
            backStack.clear()
            backStack.add(key)
        }
    }

    fun pop(): Boolean {
        if (backStack.size <= 1) return false
        lastTransitionIsPop = true
        forwardKeys.add(backStack.removeAt(backStack.lastIndex))
        return true
    }

    fun forward(): Boolean {
        if (forwardKeys.isEmpty()) return false
        lastTransitionIsPop = false
        backStack.add(forwardKeys.removeAt(forwardKeys.lastIndex))
        return true
    }

    fun popUntilRoot(): Boolean {
        clearForward()
        if (backStack.size <= 1) return false
        lastTransitionIsPop = true
        backStack.subList(1, backStack.size).clear()
        return true
    }

    /** 丢弃栈里根之上的详情页（窄屏离开主壳层时用），连同它们的 ScreenModel。 */
    internal fun discardHiddenDetails() {
        clearForward()
        for (index in 1 until backStack.size) {
            models.clearKey(contentKeyOf(backStack[index]))
        }
        popUntilRoot()
    }

    internal fun clearAll() {
        clearForward()
        for (key in backStack) models.clearKey(contentKeyOf(key))
        backStack.clear()
        if (sharedModels == null) models.clearAllKeys()
    }
}

/**
 * 记住一条 [CpNavStack]。栈的生命周期与本次组合绑定：离开组合即清空（桌面关窗 / 壳层重建）。
 */
@Composable
internal fun <T : NavKey> rememberCpNavStack(
    start: T,
    key: String,
    contentKeyOf: (T) -> Any,
): CpNavStack<T> {
    val stack = remember(key) { CpNavStack(start, contentKeyOf) }
    DisposableEffect(stack) { onDispose { stack.clearAll() } }
    return stack
}

/**
 * 每个条目一个 [androidx.lifecycle.ViewModelStoreOwner]。
 *
 * 与 nav3 自带的 `rememberViewModelStoreNavEntryDecorator` 只差一条规则：
 * **条目被弹进前进栈时不清**（[isForwardContentKey]），这样 [CpNavStack.forward] 放回去时
 * ScreenModel 还是原来那一份；真正丢弃（`clearForward` / `replace` / `popUntilRoot`）时由栈自己清。
 */
@Composable
internal fun <T : Any> rememberCpViewModelStoreNavEntryDecorator(
    provider: ViewModelStoreProvider,
    isForwardContentKey: (Any) -> Boolean,
): NavEntryDecorator<T> {
    val latestProvider = rememberUpdatedState(provider)
    val latestIsForward = rememberUpdatedState(isForwardContentKey)
    return remember(provider) {
        NavEntryDecorator<T>(
            onPop = { contentKey ->
                if (!latestIsForward.value(contentKey)) {
                    latestProvider.value.clearKey(contentKey)
                }
            },
            decorate = { entry ->
                val owner = remember(entry.contentKey) {
                    latestProvider.value.getOrCreateOwner(entry.contentKey)
                }
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    entry.Content()
                }
            },
        )
    }
}

/**
 * 路由语义的装饰器：把「当前展示的是哪条路由」「这次是重入还是弹出返回」
 * 「是不是栈顶」三件事下发给条目内容。
 *
 * 取代旧的 `PageEntry` / `RouteDisplay` 逐页手工 provide：
 * - [LocalDisplayedRouteKey]：稳定路由名，供 `SettingsPage` / `SettingsLazyPage` 推导位置记忆 key；
 * - [LocalPageReturnMode]：条目第一次进组合是 `REENTER`，再次回到组合（弹出返回 / 前进恢复）是 `POP`；
 * - 键盘焦点面：只有栈顶条目激活，避免被压在下面的页面抢焦点 / 悬空软键盘；
 * - [LocalNavAnimatedVisibilityScope]：共享元素转场要用的 `AnimatedContentScope`。
 */
@Composable
internal fun <T : Any> rememberCpRouteNavEntryDecorator(
    isTopContentKey: (Any) -> Boolean,
    routeKeyNameOf: (Any) -> String?,
): NavEntryDecorator<T> {
    val visited = remember { mutableSetOf<Any>() }
    val latestIsTop = rememberUpdatedState(isTopContentKey)
    val latestRouteKeyName = rememberUpdatedState(routeKeyNameOf)
    return remember {
        NavEntryDecorator<T>(
            onPop = { contentKey -> visited.remove(contentKey) },
            decorate = { entry ->
                val contentKey = entry.contentKey
                val returnMode = remember(contentKey) {
                    if (contentKey in visited) ReturnMode.POP else ReturnMode.REENTER
                }
                DisposableEffect(contentKey) {
                    visited.add(contentKey)
                    onDispose { }
                }
                val navContentScope = LocalNavAnimatedContentScope.current
                val outerKeyboardSurfaceActive = cp.player.app.ui.util.LocalKeyboardSurfaceActive.current
                val isTop = latestIsTop.value(contentKey)
                val pageSurface = cpPageSurface()
                val entryBackground = if (LocalCustomInterfaceBackgroundActive.current) {
                    Modifier
                } else {
                    Modifier.background(pageSurface)
                }
                CompositionLocalProvider(
                    LocalDisplayedRouteKey provides latestRouteKeyName.value(contentKey),
                    LocalPageReturnMode provides returnMode,
                    LocalNavAnimatedVisibilityScope provides navContentScope,
                    cp.player.app.ui.util.LocalKeyboardSurfaceActive provides
                        (outerKeyboardSurfaceActive && isTop),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(entryBackground),
                    ) {
                        entry.Content()
                    }
                }
            },
        )
    }
}

private fun NavEntry<*>.pageMotion(): PageMotion =
    metadata[PAGE_MOTION_METADATA_KEY] as? PageMotion ?: PageMotion.Default

private fun Scene<*>.pageMotion(): PageMotion =
    metadata[PAGE_MOTION_METADATA_KEY] as? PageMotion ?: PageMotion.Default

/**
 * 预测性返回的松手落位转场：手势跟随段走 SeekableTransition（不经这里），
 * 松手后这一段 Linear 280ms 把下层页从手势位置送到终点 —— Linear 是刻意的：
 * 与手指速度衔接不断档，换 emphasized 会在交接帧「顿一下」。
 * 两侧各缓存一份实例（left/right），重复触发直接返回同一对象。
 */
private val predictivePopLeft: ContentTransform by lazy {
    val enter = scaleIn(CpMotion.pagePopEnterScale, initialScale = 0.95f) +
        slideInHorizontally(CpMotion.pagePopEnterSlide) { -(it * 0.08f).roundToInt() } +
        fadeIn(CpMotion.pageEnterFade, initialAlpha = 0.78f)
    val exit = scaleOut(CpMotion.pageExitScale, targetScale = 0.96f, transformOrigin = TransformOrigin(0.82f, 0.5f)) +
        slideOutHorizontally(CpMotion.pageExitSlide) { (it * 0.18f).roundToInt() } +
        fadeOut(CpMotion.pageExitFade)
    (enter togetherWith exit).apply { targetContentZIndex = -1f }
}
private val predictivePopRight: ContentTransform by lazy {
    val enter = scaleIn(CpMotion.pagePopEnterScale, initialScale = 0.95f) +
        slideInHorizontally(CpMotion.pagePopEnterSlide) { -(it * 0.08f).roundToInt() } +
        fadeIn(CpMotion.pageEnterFade, initialAlpha = 0.78f)
    val exit = scaleOut(CpMotion.pageExitScale, targetScale = 0.96f, transformOrigin = TransformOrigin(0.18f, 0.5f)) +
        slideOutHorizontally(CpMotion.pageExitSlide) { -(it * 0.18f).roundToInt() } +
        fadeOut(CpMotion.pageExitFade)
    (enter togetherWith exit).apply { targetContentZIndex = -1f }
}

internal fun cpPredictivePopTransition(swipeEdge: Int): ContentTransform =
    if (swipeEdge == NavigationEvent.EDGE_RIGHT) predictivePopRight else predictivePopLeft

/**
 * 路由转场背景衬底。
 *
 * 自定义界面背景开启时，页面自身底色会退为透明；新旧两层在淡入淡出时都带 alpha，
 * 根部壁纸和尚未退场的旧页面会一起透出来。这里在转场容器背后垫一层页面底色，
 * 把「两层 alpha 内容 + 壁纸」叠加压回「单层不透明内容」：
 * [activeKey] 变化（进入新的路由条目）时衬底立即满覆盖，入场时长之后再淡出，
 * 壁纸在页面落位后平滑回来，不在转场中途闪烁。未开启自定义背景时衬底保持 0。
 */
@Composable
internal fun Modifier.routeTransitionBackdrop(activeKey: Any?): Modifier {
    val customBackgroundActive = LocalCustomInterfaceBackgroundActive.current
    val pageSurface = cpPageSurface()
    val backdrop = remember { Animatable(0f) }
    val activeKeyState = rememberUpdatedState(activeKey)
    // 首帧只是宿主的初始条目，不是一次转场；盖住它会让首屏白等一个入场时长。
    val initialKeyConsumed = remember { booleanArrayOf(false) }

    LaunchedEffect(activeKey, customBackgroundActive) {
        if (!initialKeyConsumed[0]) {
            initialKeyConsumed[0] = true
            backdrop.snapTo(0f)
            return@LaunchedEffect
        }
        if (!customBackgroundActive || activeKey == null) {
            backdrop.snapTo(0f)
            return@LaunchedEffect
        }
        backdrop.snapTo(1f)
        delay(CpMotion.PageEnterMs.toLong())
        if (activeKeyState.value == activeKey) {
            backdrop.animateTo(0f, tween<Float>(CpMotion.InternalSwitchMs))
        }
    }

    return this.drawBehind {
        val alpha = backdrop.value
        if (alpha > 0.001f) {
            drawRect(color = pageSurface, alpha = alpha)
        }
    }
}

/** 桌面面板历史调用名，统一走 [routeTransitionBackdrop]，不再按页面类型打补丁。 */
@Composable
internal fun Modifier.playlistTransitionScrim(activeKey: Any?): Modifier =
    routeTransitionBackdrop(activeKey)

/**
 * 渲染一串**已装饰**的 [NavEntry]（Nav3 多栈 / 单栈共用的显示宿主）。
 *
 * 非预测性返回路径（桌面全平台 / Android < 14 / 关闭预测性返回）直接走
 * [AnimatedContent]，绕开 `NavDisplay` 内部 `SeekableTransitionState.animateTo`
 * 在首帧布局完成前即启动时钟导致的「停顿后集中跳帧」问题（Compose Issue #553804644）；
 * 预测性返回路径交给 [NavDisplay] 的 entries 重载，手势跟随与松手落位都在里面。
 */
@Composable
internal fun <T : NavKey> CpNavEntriesDisplay(
    entries: List<NavEntry<T>>,
    canGoBack: Boolean,
    isLastTransitionPop: Boolean,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
    predictiveBackEnabled: Boolean = true,
    transition: (from: PageMotion, to: PageMotion, isPop: Boolean) -> ContentTransform =
        { _, _, _ -> EnterTransition.None togetherWith ExitTransition.None },
    predictiveTransition: ((from: PageMotion, to: PageMotion, swipeEdge: Int) -> ContentTransform)? = null,
) {
    val transitionState = rememberUpdatedState(transition)
    val predictiveTransitionState = rememberUpdatedState(predictiveTransition)
    val onBackState = rememberUpdatedState(onBack)
    val isPopState = rememberUpdatedState(isLastTransitionPop)
    // 桌面 Esc 由 DesktopBackDispatcher 处理。每个显示宿主独立持有 dispatcher，
    // 避免切换迷你播放器时，根组合先释放仍在子组合中的 dispatcher，导致子组合再次释放它。
    val parentDispatcherOwner = if (isAndroidPlatform()) LocalNavigationEventDispatcherOwner.current else null
    val safeDispatcher = rememberCpNavigationEventDispatcherOwner(
        enabled = backEnabled,
        parent = parentDispatcherOwner,
    )
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides safeDispatcher.owner,
        LocalCpNavigationEventParentAlive provides safeDispatcher.aliveFlag,
    ) {
        val uniqueEntries = remember(entries) {
            if (entries.size <= 1) {
                entries
            } else {
                val seen = HashSet<Any>(entries.size)
                val dedupedReversed = ArrayList<NavEntry<T>>(entries.size)
                for (i in entries.lastIndex downTo 0) {
                    val entry = entries[i]
                    if (seen.add(entry.contentKey)) {
                        dedupedReversed.add(entry)
                    }
                }
                if (dedupedReversed.size == entries.size) entries else dedupedReversed.asReversed()
            }
        }
        val currentEntry = uniqueEntries.lastOrNull() ?: return@CompositionLocalProvider
        // 栈本身退不动、但宿主仍声明「可返回」（主壳层：目的地历史里还有上一层）时，
        // 由这条兜底处理器接管系统返回；栈内可退时交给下面的 NavDisplay，
        // 预测性返回手势的动画才不会被一条静态处理器抢走。
        val needsFallbackBackHandler = backEnabled &&
            canGoBack &&
            (!predictiveBackEnabled || uniqueEntries.size <= 1)
        if (needsFallbackBackHandler && safeDispatcher.aliveFlag[0]) {
            val fallbackState = rememberNavigationEventState(NavigationEventInfo.None)
            NavigationBackHandler(
                state = fallbackState,
                isBackEnabled = true,
                onBackCompleted = { onBackState.value() },
            )
        }
        if (!predictiveBackEnabled) {
            AnimatedContent(
                targetState = currentEntry,
                contentKey = { it.contentKey },
                modifier = Modifier.routeTransitionBackdrop(currentEntry.contentKey),
                transitionSpec = {
                    transitionState.value(
                        initialState.pageMotion(),
                        targetState.pageMotion(),
                        isPopState.value,
                    ) using null
                },
                label = "CpNavEntriesAnimatedContent",
            ) { entry ->
                CompositionLocalProvider(
                    LocalNavAnimatedContentScope provides this,
                ) {
                    entry.Content()
                }
            }
        } else {
            NavDisplay(
                entries = uniqueEntries,
                modifier = Modifier.routeTransitionBackdrop(currentEntry.contentKey),
                transitionSpec = {
                    transitionState.value(initialState.pageMotion(), targetState.pageMotion(), false)
                },
                popTransitionSpec = {
                    transitionState.value(initialState.pageMotion(), targetState.pageMotion(), true)
                },
                predictivePopTransitionSpec = { swipeEdge ->
                    val custom = predictiveTransitionState.value
                    if (custom != null) {
                        custom(initialState.pageMotion(), targetState.pageMotion(), swipeEdge)
                    } else {
                        transitionState.value(initialState.pageMotion(), targetState.pageMotion(), true)
                    }
                },
                onBack = { onBackState.value() },
            )
        }
    }
}

/**
 * 单栈显示宿主：装饰器 + [rememberDecoratedNavEntries] + [CpNavEntriesDisplay]。
 *
 * @param contentKeyOf 条目的稳定 `contentKey`（`AppNavKey::contentKey`）
 * @param routeKeyNameOf 条目的稳定路由名（`AppNavKey::routeKeyName`），下发给位置记忆与标题
 */
@Composable
internal fun <T : NavKey> CpNavDisplay(
    stack: CpNavStack<T>,
    entryProvider: (T) -> NavEntry<T>,
    contentKeyOf: (T) -> Any,
    routeKeyNameOf: (T) -> String,
    backEnabled: Boolean = true,
    predictiveBackEnabled: Boolean = true,
    transition: (from: PageMotion, to: PageMotion, isPop: Boolean) -> ContentTransform =
        { _, _, _ -> EnterTransition.None togetherWith ExitTransition.None },
    predictiveTransition: ((from: PageMotion, to: PageMotion, swipeEdge: Int) -> ContentTransform)? = null,
) {
    val saveableDecorator = rememberSaveableStateHolderNavEntryDecorator<T>()
    val viewModelDecorator = rememberCpViewModelStoreNavEntryDecorator<T>(
        provider = stack.models,
        isForwardContentKey = stack::isForwardContentKey,
    )
    val routeDecorator = rememberCpRouteNavEntryDecorator<T>(
        isTopContentKey = { contentKey -> stack.lastOrNull?.let(contentKeyOf) == contentKey },
        routeKeyNameOf = { contentKey ->
            stack.entries.firstOrNull { contentKeyOf(it) == contentKey }?.let(routeKeyNameOf)
        },
    )
    val decorators = remember(saveableDecorator, viewModelDecorator, routeDecorator) {
        listOf(saveableDecorator, viewModelDecorator, routeDecorator)
    }
    val entries = rememberDecoratedNavEntries(
        backStack = stack.entries,
        entryDecorators = decorators,
        entryProvider = entryProvider,
    )
    CpNavEntriesDisplay(
        entries = entries,
        canGoBack = stack.size > 1,
        isLastTransitionPop = stack.lastTransitionIsPop,
        onBack = { stack.pop() },
        backEnabled = backEnabled,
        predictiveBackEnabled = predictiveBackEnabled,
        transition = transition,
        predictiveTransition = predictiveTransition,
    )
}

private val LocalCpNavigationEventParentAlive = staticCompositionLocalOf<BooleanArray?> { null }

internal class SafeNavigationEventDispatcherState(
    val owner: NavigationEventDispatcherOwner,
    val aliveFlag: BooleanArray,
)

/**
 * 安全的 `NavigationEventDispatcherOwner`：语义对齐 `androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner`，
 * 但在父级 dispatcher 先于子组合完成释放（Android `ComponentActivity.onDestroy`、跨宿主切换、
 * 或逆序 `onDispose` 级联将子节点标为 `isDisposed = true`）时：
 * 1. 父级已释放或构造抛异常时自动降级为独立 dispatcher，避免构造阶段崩溃；
 * 2. 通过 [LocalCpNavigationEventParentAlive] 向内层宿主传递存活标记，避免父级销毁后仍注册 handler；
 * 3. `isEnabled` 与 `dispose()` 均做幂等保护，杜绝
 *    `IllegalStateException: This NavigationEventDispatcher has already been disposed and cannot be used.`
 *    （Sentry CPPLAYER-KMP-F / CPPLAYER-KMP-H / CPPLAYER-KMP-P）。
 */
@Composable
internal fun rememberCpNavigationEventDispatcherOwner(
    enabled: Boolean,
    parent: NavigationEventDispatcherOwner?,
): SafeNavigationEventDispatcherState {
    val parentAlive = LocalCpNavigationEventParentAlive.current
    val localDispatcher = remember(parent, parentAlive) {
        if (parent != null && (parentAlive == null || parentAlive[0])) {
            try {
                NavigationEventDispatcher(parent = parent.navigationEventDispatcher)
            } catch (e: IllegalStateException) {
                if (e.isAlreadyDisposedNavigationEventDispatcher()) {
                    NavigationEventDispatcher()
                } else {
                    throw e
                }
            }
        } else {
            NavigationEventDispatcher()
        }
    }
    val aliveFlag = remember(localDispatcher) { booleanArrayOf(true) }
    LaunchedEffect(localDispatcher, enabled, parentAlive) {
        if (!aliveFlag[0] || (parentAlive != null && !parentAlive[0])) return@LaunchedEffect
        try {
            localDispatcher.isEnabled = enabled
        } catch (e: IllegalStateException) {
            if (e.isAlreadyDisposedNavigationEventDispatcher()) {
                aliveFlag[0] = false
            } else {
                throw e
            }
        }
    }
    DisposableEffect(localDispatcher) {
        onDispose {
            if (!aliveFlag[0]) return@onDispose
            aliveFlag[0] = false
            try {
                localDispatcher.dispose()
            } catch (e: IllegalStateException) {
                if (!e.isAlreadyDisposedNavigationEventDispatcher()) {
                    throw e
                }
            }
        }
    }
    return remember(localDispatcher, aliveFlag) {
        SafeNavigationEventDispatcherState(
            owner = object : NavigationEventDispatcherOwner {
                override val navigationEventDispatcher: NavigationEventDispatcher = localDispatcher
            },
            aliveFlag = aliveFlag,
        )
    }
}

private fun IllegalStateException.isAlreadyDisposedNavigationEventDispatcher(): Boolean =
    message?.contains("already been disposed", ignoreCase = true) == true
