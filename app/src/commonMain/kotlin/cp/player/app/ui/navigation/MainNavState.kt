package cp.player.app.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.core.music.PlaylistSummary

/**
 * 主壳层顶层导航目的地（桌面侧栏、平板导航轨、手机底栏共用一套强类型身份）。
 *
 * 每个顶层目的地在 Nav3 中拥有独立的回退栈（Multi-Backstack）：
 * 切换到「本地音乐 / 下载管理 / 最近播放 / 歌单 / 设置」等侧栏项时，
 * 直接切到该目的地的 Nav3 栈，**不再把首页/搜索/曲库三个主界面压在底层**；
 * 各目的地的 `ViewModelStore` 与 `SaveableState`（含滚动位置）仍由 Nav3 装饰器保留。
 */
internal sealed interface MainDestination {
    val id: String
    val isPrimaryTab: Boolean get() = false

    fun rootKey(): AppNavKey

    data object Home : MainDestination {
        override val id: String = "tab:home"
        override val isPrimaryTab: Boolean = true
        override fun rootKey(): AppNavKey = AppNavKey.TabHome(visitId = nextAppNavVisitId())
    }

    data object Search : MainDestination {
        override val id: String = "tab:search"
        override val isPrimaryTab: Boolean = true
        override fun rootKey(): AppNavKey = AppNavKey.Route(AppRoute.Search(), visitId = nextAppNavVisitId(), embedded = true)
    }

    data object Dynamic : MainDestination {
        override val id: String = "tab:dynamic"
        override val isPrimaryTab: Boolean = true
        override fun rootKey(): AppNavKey = AppNavKey.Route(AppRoute.Dynamic(), visitId = nextAppNavVisitId(), embedded = true)
    }

    data object Library : MainDestination {
        override val id: String = "tab:library"
        override val isPrimaryTab: Boolean = true
        override fun rootKey(): AppNavKey = AppNavKey.Route(AppRoute.Library(), visitId = nextAppNavVisitId(), embedded = true)
    }

    data class LocalLibrary(val initialTab: Int = 0) : MainDestination {
        override val id: String = "dest:local:$initialTab"
        override fun rootKey(): AppNavKey =
            AppNavKey.Route(AppRoute.LocalLibrary(embedded = true, initialTab = initialTab), visitId = nextAppNavVisitId(), embedded = true)
    }

    data object RecentPlays : MainDestination {
        override val id: String = "dest:recent"
        override fun rootKey(): AppNavKey = AppNavKey.Route(AppRoute.RecentPlays(embedded = true), visitId = nextAppNavVisitId(), embedded = true)
    }

    data object Downloads : MainDestination {
        override val id: String = "dest:downloads"
        override fun rootKey(): AppNavKey = AppNavKey.Route(AppRoute.Downloads(embedded = true), visitId = nextAppNavVisitId(), embedded = true)
    }

    data object Messages : MainDestination {
        override val id: String = "dest:messages"
        override fun rootKey(): AppNavKey = AppNavKey.MessagesPane(visitId = nextAppNavVisitId())
    }

    data object Settings : MainDestination {
        override val id: String = "dest:settings"
        override fun rootKey(): AppNavKey = AppNavKey.Route(AppRoute.Settings, visitId = nextAppNavVisitId(), embedded = true)
    }

    data object Insights : MainDestination {
        override val id: String = "dest:insights"
        override fun rootKey(): AppNavKey = AppNavKey.Route(AppRoute.Insights(), visitId = nextAppNavVisitId(), embedded = false)
    }

    data class Playlist(val playlist: PlaylistSummary) : MainDestination {
        override val id: String = "dest:playlist:${playlist.resourceId}"
        override fun rootKey(): AppNavKey =
            AppNavKey.Route(AppRoute.PlaylistDetail(playlist), visitId = nextAppNavVisitId(), embedded = true)
    }
}

/**
 * 主壳层 Nav3 多栈状态容器。
 */
/** 上一次变更属于哪一类：壳层转场要按它挑动效（tab 横移 / 目的地淡入淡出 / 栈内钻入返回）。 */
internal enum class MainSwitch { None, PrimaryTab, Destination }

@Stable
internal class MainNavState(
    initialDestination: MainDestination = MainDestination.Home,
) {
    internal val models = ViewModelStoreProvider(parentStore = null)
    internal val stacks = mutableStateMapOf<String, CpNavStack<AppNavKey>>(
        initialDestination.id to CpNavStack(initialDestination.rootKey(), AppNavKey::contentKey, models),
    )

    var currentDestination: MainDestination by mutableStateOf(initialDestination)
        private set

    internal val destinationHistory = mutableStateListOf(initialDestination)
    private val forwardDestinations = mutableStateListOf<MainDestination>()

    internal var lastTransitionIsPop: Boolean by mutableStateOf(false)
        private set
    internal var lastSwitch: MainSwitch by mutableStateOf(MainSwitch.None)
        private set
    internal var lastTabDirection: Int by mutableIntStateOf(1)
        private set

    val activeStack: CpNavStack<AppNavKey>
        get() = ensureStack(currentDestination)

    val activeEntry: AppNavKey?
        get() = activeStack.lastOrNull

    val activeStackSize: Int
        get() = activeStack.size

    val canGoBack: Boolean
        get() = activeStack.size > 1 || destinationHistory.size > 1

    val canGoForward: Boolean
        get() = activeStack.canForward || forwardDestinations.isNotEmpty()

    val selectedTabKey: String?
        get() = when (currentDestination) {
            MainDestination.Home -> "home"
            MainDestination.Search -> "search"
            MainDestination.Dynamic -> "dynamic"
            MainDestination.Library -> "library"
            else -> null
        }

    private fun ensureStack(dest: MainDestination): CpNavStack<AppNavKey> =
        stacks.getOrPut(dest.id) {
            CpNavStack(dest.rootKey(), AppNavKey::contentKey, models)
        }

    private fun clearModelsForStack(stack: CpNavStack<AppNavKey>) {
        for (entry in stack.entries) {
            models.clearKey(entry.contentKey)
        }
        stack.clearAll()
    }

    internal fun isForwardContentKey(contentKey: Any): Boolean =
        stacks.values.any { it.isForwardContentKey(contentKey) }

    internal fun nextVisitId(): Long = nextAppNavVisitId()

    fun selectTab(
        destination: MainDestination,
        availableTabIds: List<String> = emptyList(),
        onActiveTabTapped: () -> Unit = {},
    ) {
        require(destination.isPrimaryTab) { "selectTab 只能用于主 Tab: $destination" }
        val stack = ensureStack(destination)
        if (currentDestination.id == destination.id) {
            if (stack.size > 1) {
                lastSwitch = MainSwitch.None
                lastTransitionIsPop = true
                stack.popUntilRoot()
            } else {
                onActiveTabTapped()
            }
            return
        }
        val oldIndex = availableTabIds.indexOf(currentDestination.id)
        val newIndex = availableTabIds.indexOf(destination.id)
        lastTabDirection = if (oldIndex >= 0 && newIndex >= 0 && newIndex < oldIndex) -1 else 1
        lastSwitch = if (currentDestination.isPrimaryTab) MainSwitch.PrimaryTab else MainSwitch.Destination
        lastTransitionIsPop = false
        forwardDestinations.clear()
        stack.popUntilRoot()
        currentDestination = destination
        destinationHistory.clear()
        destinationHistory.add(destination)
    }

    fun selectDestination(
        destination: MainDestination,
        toggleIfSame: Boolean = false,
        availableTabIds: List<String> = emptyList(),
        onActiveTabTapped: () -> Unit = {},
    ) {
        if (destination.isPrimaryTab) {
            selectTab(destination, availableTabIds, onActiveTabTapped)
            return
        }
        val stack = ensureStack(destination)
        if (currentDestination.id == destination.id) {
            if (stack.size > 1) {
                lastSwitch = MainSwitch.None
                lastTransitionIsPop = true
                stack.popUntilRoot()
            } else if (toggleIfSame) {
                pop()
            }
            return
        }
        lastSwitch = MainSwitch.Destination
        lastTransitionIsPop = false
        forwardDestinations.clear()
        stack.popUntilRoot()
        currentDestination = destination
        destinationHistory.removeAll { it.id == destination.id }
        destinationHistory.add(destination)
    }

    fun push(route: AppRoute, embedded: Boolean = false) {
        lastSwitch = MainSwitch.None
        lastTransitionIsPop = false
        forwardDestinations.clear()
        activeStack.push(route.toAppNavKey(visitId = nextVisitId(), embedded = embedded))
    }

    fun replace(route: AppRoute, embedded: Boolean = false) {
        lastSwitch = MainSwitch.None
        lastTransitionIsPop = false
        forwardDestinations.clear()
        val oldKey = activeStack.lastOrNull?.contentKey
        val newKey = route.toAppNavKey(visitId = nextVisitId(), embedded = embedded)
        activeStack.replace(newKey)
        if (oldKey != null && oldKey != newKey.contentKey) {
            models.clearKey(oldKey)
        }
    }

    fun replaceAll(route: AppRoute, embedded: Boolean = false) {
        lastSwitch = MainSwitch.None
        lastTransitionIsPop = false
        forwardDestinations.clear()
        val oldKeys = activeStack.entries.map { it.contentKey }
        val newKey = route.toAppNavKey(visitId = nextVisitId(), embedded = embedded)
        activeStack.replaceAll(newKey)
        for (old in oldKeys) {
            if (old != newKey.contentKey) models.clearKey(old)
        }
    }

    fun pop(): Boolean {
        lastSwitch = MainSwitch.None
        val stack = activeStack
        if (stack.size > 1) {
            lastTransitionIsPop = true
            return stack.pop()
        }
        if (destinationHistory.size > 1) {
            lastTransitionIsPop = true
            val popped = destinationHistory.removeAt(destinationHistory.lastIndex)
            forwardDestinations.add(popped)
            currentDestination = destinationHistory.last()
            return true
        }
        return false
    }

    fun forward(): Boolean {
        lastSwitch = MainSwitch.None
        val stack = activeStack
        if (stack.canForward) {
            lastTransitionIsPop = false
            return stack.forward()
        }
        if (forwardDestinations.isNotEmpty()) {
            lastTransitionIsPop = false
            val next = forwardDestinations.removeAt(forwardDestinations.lastIndex)
            destinationHistory.removeAll { it.id == next.id }
            destinationHistory.add(next)
            currentDestination = next
            return true
        }
        return false
    }

    fun popToRoot(): Boolean {
        lastSwitch = MainSwitch.None
        lastTransitionIsPop = true
        return activeStack.popUntilRoot()
    }

    fun discardSecondaryDetails() {
        for ((id, stack) in stacks) {
            if (!id.startsWith("tab:")) {
                clearModelsForStack(stack)
            } else {
                stack.discardHiddenDetails()
            }
        }
        stacks.keys.filter { !it.startsWith("tab:") }.forEach(stacks::remove)
        forwardDestinations.clear()
        val fallbackTab = destinationHistory.firstOrNull { it.isPrimaryTab } ?: MainDestination.Home
        destinationHistory.clear()
        destinationHistory.add(fallbackTab)
        if (!currentDestination.isPrimaryTab) {
            currentDestination = fallbackTab
        }
        ensureStack(currentDestination)
    }

    fun pruneMissingPlaylists(validResourceIds: Set<String>) {
        val removedIds = stacks.keys.filter { id ->
            id.startsWith("dest:playlist:") && id.removePrefix("dest:playlist:") !in validResourceIds
        }
        for (id in removedIds) {
            stacks.remove(id)?.let(::clearModelsForStack)
        }
        destinationHistory.removeAll { dest ->
            dest is MainDestination.Playlist && dest.playlist.resourceId !in validResourceIds
        }
        forwardDestinations.removeAll { dest ->
            dest is MainDestination.Playlist && dest.playlist.resourceId !in validResourceIds
        }
        val current = currentDestination
        if (current is MainDestination.Playlist && current.playlist.resourceId !in validResourceIds) {
            currentDestination = destinationHistory.lastOrNull() ?: MainDestination.Home
            if (destinationHistory.isEmpty()) destinationHistory.add(currentDestination)
        }
    }

    fun reconcileAvailableTabs(availableTabIds: Set<String>) {
        val current = currentDestination
        if (current.isPrimaryTab && current.id !in availableTabIds) {
            val replacement = when (current) {
                MainDestination.Search ->
                    if (MainDestination.Dynamic.id in availableTabIds) MainDestination.Dynamic else MainDestination.Home
                MainDestination.Dynamic ->
                    if (MainDestination.Search.id in availableTabIds) MainDestination.Search else MainDestination.Home
                else -> MainDestination.Home
            }
            ensureStack(replacement).popUntilRoot()
            currentDestination = replacement
            destinationHistory.clear()
            destinationHistory.add(replacement)
        }
    }

    internal fun clearAll() {
        for (stack in stacks.values) {
            stack.clearAll()
        }
        stacks.clear()
        models.clearAllKeys()
    }
}

private class MainNavViewModel(val state: MainNavState) : ViewModel() {
    override fun onCleared() {
        state.clearAll()
    }
}

@Composable
internal fun rememberMainNavState(key: String = "main-nav-state"): MainNavState {
    val owner = LocalViewModelStoreOwner.current
    return if (owner != null) {
        viewModel<MainNavViewModel>(viewModelStoreOwner = owner, key = key) {
            MainNavViewModel(MainNavState())
        }.state
    } else {
        val state = remember(key) { MainNavState() }
        DisposableEffect(state) { onDispose { state.clearAll() } }
        state
    }
}

/**
 * 主壳层 Nav3 多栈展示宿主：
 *
 * 为每一个已访问的顶层目的地栈独立运行 `rememberDecoratedNavEntries` 以保留其
 * `SaveableState` 与 `ViewModelStore`，但仅将**当前激活目的地**的栈传给 [CpNavEntriesDisplay]
 * 进行渲染——从而使侧栏切换不同界面时，底层不再常驻那三个主界面。
 */
@Composable
internal fun MainNavDisplay(
    state: MainNavState,
    entryProvider: (AppNavKey) -> NavEntry<AppNavKey>,
    backEnabled: Boolean,
    predictiveBackEnabled: Boolean,
    transition: (from: PageMotion, to: PageMotion, isPop: Boolean, switch: MainSwitch, tabDirection: Int) -> ContentTransform =
        { _, _, _, _, _ -> EnterTransition.None togetherWith ExitTransition.None },
    predictiveTransition: ((from: PageMotion, to: PageMotion, swipeEdge: Int) -> ContentTransform)? = null,
) {
    val saveableDecorator = rememberSaveableStateHolderNavEntryDecorator<AppNavKey>()
    val viewModelDecorator = rememberCpViewModelStoreNavEntryDecorator<AppNavKey>(
        provider = state.models,
        isForwardContentKey = state::isForwardContentKey,
    )
    val routeDecorator = rememberCpRouteNavEntryDecorator<AppNavKey>(
        isTopContentKey = { contentKey -> state.activeEntry?.contentKey == contentKey },
        routeKeyNameOf = { contentKey ->
            state.stacks.values.asSequence()
                .flatMap { it.entries.asSequence() }
                .firstOrNull { it.contentKey == contentKey }
                ?.routeKeyName
        },
    )
    val decorators = remember(saveableDecorator, viewModelDecorator, routeDecorator) {
        listOf(saveableDecorator, viewModelDecorator, routeDecorator)
    }

    val sortedDestIds = state.stacks.keys.sorted()
    val seenContentKeys = HashSet<String>()
    val decoratedByDest = mutableMapOf<String, List<NavEntry<AppNavKey>>>()
    for (destId in sortedDestIds) {
        val stack = state.stacks[destId] ?: continue
        val uniqueBackStack = stack.entries.filter { seenContentKeys.add(it.contentKey) }
        decoratedByDest[destId] = key(destId) {
            rememberDecoratedNavEntries(
                backStack = uniqueBackStack.ifEmpty { stack.entries.distinctBy { it.contentKey } },
                entryDecorators = decorators,
                entryProvider = entryProvider,
            )
        }
    }

    val activeEntries = decoratedByDest[state.currentDestination.id].orEmpty()
    CpNavEntriesDisplay(
        entries = activeEntries,
        canGoBack = state.canGoBack,
        isLastTransitionPop = state.lastTransitionIsPop,
        onBack = remember(state) { { state.pop() } },
        backEnabled = backEnabled,
        predictiveBackEnabled = predictiveBackEnabled,
        transition = { from, to, isPop ->
            transition(from, to, isPop, state.lastSwitch, state.lastTabDirection)
        },
        predictiveTransition = predictiveTransition,
    )
}
