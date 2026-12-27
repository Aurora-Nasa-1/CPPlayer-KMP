package cp.player.app.ui.screen

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.presentation.navigation.ReturnMode
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpBackButton
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchFieldHeight
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalEmbeddedInPane
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalSettingsScrollKey
import cp.player.app.ui.component.LocalSettingsSearchRequest
import cp.player.app.ui.component.LocalSettingsSuppressScrollRestore
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MonetIcon
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsSearchBar
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSectionLabel
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.component.desktopScrollbarGutter
import cp.player.app.ui.component.isCompactHeight
import cp.player.app.ui.component.rememberCpListDetailPaneScaffoldNavigator
import cp.player.app.ui.component.rememberSmartScrollState
import cp.player.app.ui.component.settingsContentWidth
import cp.player.app.ui.component.settingsRowHighlightContent
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.LocalPageReturnMode
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardScrollPriority

/** 导航轨和底栏使用不同的页面宿主。每个设置路由单独保留上次的输入与选择。 */
private class SettingsRouteState : ViewModel() {
    var query = ""
    var category: String? = null
    var target: String? = null
}

/**
 * 设置根页面。
 */
class SettingsScreen(private val embedded: Boolean = false) : RoutePage {
    @Composable
    override fun Content() {
        val routeState = pageModel { SettingsRouteState() }
        // 独立路由和侧边栏内嵌页都按自己的实际约束分栏，折叠屏的铰链仍交给 Adaptive。
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val room = contentLayout(maxWidth, maxHeight, LocalDensity.current.fontScale)
            CompositionLocalProvider(LocalContentLayout provides room) {
                SettingsScreenContent(routeState, embedded = embedded)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private fun SettingsScreenContent(routeState: SettingsRouteState, embedded: Boolean) {
    val navigator = LocalAppNavigator.current
    val strings = cpStrings()
    val isTablet = cp.player.app.ui.component.isTabletLayout()
    val hasHardwareKeyboard = cp.player.app.ui.util.LocalHardwareKeyboardConnected.current
    val a2uiEntryEnabled = cp.player.app.ui.a2ui.rememberA2uiEntryEnabled()
    val entries = remember(hasHardwareKeyboard, a2uiEntryEnabled) {
        settingsEntries(hasHardwareKeyboard = hasHardwareKeyboard)
    }
    val layout = checkNotNull(LocalContentLayout.current)
    var searchQuery by rememberSaveable { mutableStateOf(routeState.query) }
    var targetRequestKey by remember { mutableStateOf(0L) }
    var selectedId by rememberSaveable { mutableStateOf(routeState.category ?: entries.firstOrNull()?.id) }
    var selectedTargetId by rememberSaveable { mutableStateOf(routeState.target) }
    LaunchedEffect(entries) {
        if (entries.none { it.id == selectedId }) {
            selectedId = entries.firstOrNull()?.id
            selectedTargetId = null
        }
    }
    SideEffect {
        routeState.query = searchQuery
        routeState.category = selectedId
        routeState.target = selectedTargetId
    }
    val detailSaveHolder = rememberSaveableStateHolder()
    val visitedDetailIds = remember { mutableSetOf<String>() }
    // 关闭 adaptive 1.4 的 shouldAutoFocusCurrentDestination：否则 ThreePaneScaffold 会在
    // 子级 LaunchedEffect 里对 listPane 调用无参 requestFocus()（FocusDirection.Enter），
    // 在本页 LaunchedEffect(Unit) 之后把焦点直接送进顶部搜索框，导致安卓进设置页就弹键盘。
    val adaptiveNavigator = rememberCpListDetailPaneScaffoldNavigator<Unit>(
        shouldAutoFocusCurrentDestination = false,
        horizontalPartitionSpacerSize = 8.dp,
    )

    // 进设置页时不要把焦点交给顶部搜索框。
    //
    // Compose 在多个时机会把初始焦点交给「第一个可聚焦节点」，而搜索框正好排在它们前列：
    //   - 安卓端进页时系统把初始焦点交给页内第一个可聚焦节点，软键盘跟着弹出来；
    //   - 桌面端窗口获得 / 重新获得焦点时，也会把焦点交给第一个可聚焦节点；
    // 而且「挂载后 clearFocus()」只清一次，赶不上这些焦点事件、也挡不住窗口再聚焦时重新分配焦点。
    //
    // 改为在页面里挂一个不绘制、不可点击、无焦点指示的「页面锚点」焦点目标，
    // 让它排在搜索框之前，并在挂载后主动把焦点交给它。搜索框要用，用户自己点一下（或用 Tab 进入）即可。
    val pageFocus = remember { FocusRequester() }
    val searchFocusRequester = remember { FocusRequester() }
    val surfaceActive = cp.player.app.ui.util.LocalKeyboardSurfaceActive.current
    var isLaidOut by remember { mutableStateOf(false) }
    val searchFocusEntry = remember(searchFocusRequester) {
        cp.player.app.ui.util.PageSearchFocusRegistry.Entry(
            surfaceActive = surfaceActive,
            isVisibleAndLaidOut = isLaidOut,
            onFocusSearch = { runCatching { searchFocusRequester.requestFocus() }.isSuccess },
        )
    }
    SideEffect {
        searchFocusEntry.surfaceActive = surfaceActive
        searchFocusEntry.isVisibleAndLaidOut = isLaidOut
    }
    DisposableEffect(searchFocusEntry) {
        cp.player.app.ui.util.PageSearchFocusRegistry.register(searchFocusEntry)
        onDispose { cp.player.app.ui.util.PageSearchFocusRegistry.unregister(searchFocusEntry) }
    }
    // ⚠️ 必须传显式方向：`requestFocus()` 无参等价于 `FocusDirection.Enter`，
    // 对**容器**焦点目标而言会把焦点再移进它的第一个可聚焦子节点 —— 也就是顶部搜索框！
    // `FocusDirection.Next` 才是只聚焦锚点本身。等首次布局完成后再抢占焦点，
    // 防止未挂接时静默失败导致焦点留在桌面侧栏。
    var initialPageFocusApplied by remember { mutableStateOf(false) }
    LaunchedEffect(isLaidOut) {
        if (isLaidOut && !initialPageFocusApplied) {
            initialPageFocusApplied = true
            runCatching { pageFocus.requestFocus(FocusDirection.Next) }
        }
    }

    val isMobileMode = cp.player.app.ui.util.DesktopShell.isMobileMode
    val searchResults = remember(searchQuery, entries, strings, isTablet, hasHardwareKeyboard, isMobileMode) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) emptyList()
        else {
            val queryTokens = q.split("\\s+".toRegex()).filter { it.isNotBlank() }
            val results = mutableListOf<SettingsSearchResult>()

            // 1. 优先搜索所有具体设置子项 (SubItemMatch)
            entries.forEach { entry ->
                entry.visibleSubItems(isTablet, hasHardwareKeyboard, isMobileMode).forEach { subItem ->
                    val title = subItem.titleOf(strings).lowercase()
                    val subtitle = subItem.subtitleOf?.invoke(strings)?.lowercase().orEmpty()
                    val section = subItem.sectionOf?.invoke(strings)?.lowercase().orEmpty()
                    val allKeywords = subItem.keywords.map { it.lowercase() }

                    val matches = queryTokens.all { token ->
                        title.contains(token) ||
                            subtitle.contains(token) ||
                            section.contains(token) ||
                            allKeywords.any { it.contains(token) }
                    }
                    if (matches) {
                        results.add(SettingsSearchResult.SubItemMatch(entry, subItem))
                    }
                }
            }

            // 2. 搜索一级分类入口 (EntryMatch)
            entries.forEach { entry ->
                val title = entry.titleOf(strings).lowercase()
                val subtitle = entry.subtitleOf(strings).lowercase()
                val allKeywords = entry.keywords.map { it.lowercase() }

                val matches = queryTokens.all { token ->
                    title.contains(token) ||
                        subtitle.contains(token) ||
                        allKeywords.any { it.contains(token) }
                }
                if (matches) {
                    results.add(SettingsSearchResult.EntryMatch(entry))
                }
            }

            results
        }
    }

    // 用整窗高度决定是否合并顶栏，避免顶栏自身的高度变化反复触发分界。
    // 从平板导航轨打开的设置是嵌入页。窗口缩小时仍需向外层声明搜索顶栏。
    val shortSearchHeader = (!embedded || LocalShellTopBarHost.current != null) &&
        !LocalEmbeddedInPane.current && !LocalWindowChromeActive.current && isCompactHeight() &&
        adaptiveNavigator.scaffoldDirective.maxHorizontalPartitions == 1
    val openRoute: (SettingsEntry, String?) -> Unit = { entry, target ->
        navigator.push(AppRoute.SettingsEntry(entry.id, target))
    }
    val searchScroll = rememberLazyListState()
    val searchField: @Composable (Modifier, (SettingsEntry, String?) -> Unit) -> Unit = { modifier, open ->
        SettingsSearchBar(
            query = searchQuery,
            onQueryChange = { value ->
                if (value != searchQuery && value.isNotBlank()) searchScroll.requestScrollToItem(0)
                searchQuery = value
            },
            placeholder = if (layout.largeText) strings.common.search else strings.settings.searchPlaceholder,
            focusRequester = searchFocusRequester,
            height = if (layout.short) 48.dp else CpSearchFieldHeight,
            onSubmit = {
                when (val result = searchResults.firstOrNull()) {
                    is SettingsSearchResult.SubItemMatch -> open(result.entry, result.subItem.id)
                    is SettingsSearchResult.EntryMatch -> open(result.entry, null)
                    null -> Unit
                }
            },
            modifier = modifier,
        )
    }

    val scaffoldContent: @Composable (Modifier) -> Unit = { scaffoldModifier ->
        Box(scaffoldModifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val paneWidth = if (adaptiveNavigator.scaffoldDirective.excludedBounds.isEmpty()) 1232.dp else Dp.Infinity
            CpAdaptiveListDetailScaffold(
                navigator = adaptiveNavigator,
                modifier = Modifier.widthIn(max = paneWidth)
                    .onGloballyPositioned { coords ->
                        isLaidOut = coords.isAttached && coords.size.width > 0 && coords.size.height > 0
                    }
                    .focusRequester(pageFocus)
                    .focusable(),
                listPane = { detailVisible ->
                    val open: (SettingsEntry, String?) -> Unit = { entry, target ->
                        if (detailVisible) {
                            selectedId = entry.id
                            selectedTargetId = target
                            targetRequestKey++
                            runCatching { pageFocus.requestFocus(FocusDirection.Next) }
                        } else {
                            openRoute(entry, target)
                        }
                    }
                    CompositionLocalProvider(
                        LocalMiniPlayerTailSpace provides if (detailVisible) 0.dp else LocalMiniPlayerTailSpace.current,
                        LocalKeyboardScrollPriority provides if (detailVisible) {
                            KeyboardScrollPriority.SIDEBAR
                        } else {
                            LocalKeyboardScrollPriority.current
                        },
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            SettingsIndexPane(
                                entries = entries,
                                searchQuery = searchQuery,
                                searchScroll = searchScroll,
                                searchBar = if (shortSearchHeader) null else { modifier -> searchField(modifier, open) },
                                results = searchResults,
                                selectedId = selectedId.takeIf { detailVisible },
                                selectedTargetId = selectedTargetId.takeIf { detailVisible },
                                onOpen = open,
                            )
                        }
                    }
                },
                detailPane = {
                    val entry = entries.firstOrNull { it.id == selectedId } ?: entries.firstOrNull()
                    if (entry != null) {
                        val detailReturnMode = remember(entry.id) {
                            if (entry.id in visitedDetailIds) ReturnMode.POP else ReturnMode.REENTER
                        }
                        DisposableEffect(entry.id) {
                            visitedDetailIds.add(entry.id)
                            onDispose { }
                        }
                        val screen = remember(entry.id, selectedTargetId, targetRequestKey) {
                            entry.screen(selectedTargetId)
                        }
                        // 平板的悬浮播放器落在详情栏右下方，确保滚动时也不会盖住表单控件。
                        val detailInset = if (isTablet) LocalMiniPlayerTailSpace.current else 0.dp
                        CompositionLocalProvider(
                            LocalMiniPlayerTailSpace provides if (isTablet) 0.dp else LocalMiniPlayerTailSpace.current,
                            LocalKeyboardScrollPriority provides KeyboardScrollPriority.DETAIL,
                            LocalSettingsScrollKey provides "settings-detail:${entry.id}",
                            LocalSettingsSuppressScrollRestore provides (selectedTargetId != null),
                            LocalSettingsSearchRequest provides targetRequestKey,
                            LocalPageReturnMode provides detailReturnMode,
                        ) {
                            Column(
                                Modifier.fillMaxSize().padding(bottom = detailInset),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().padding(end = desktopScrollbarGutter),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    CpText(
                                        text = entry.titleOf(strings),
                                        style = if (layout.short || layout.largeText) {
                                            Type.titleLargeEmphasized
                                        } else {
                                            Type.headlineSmallEmphasized
                                        },
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        modifier = Modifier.settingsContentWidth()
                                            .padding(vertical = if (layout.short) 4.dp else 12.dp)
                                            .semantics { heading() },
                                    )
                                }
                                Box(Modifier.fillMaxWidth().weight(1f)) {
                                    detailSaveHolder.SaveableStateProvider("settings-detail:${entry.id}") {
                                        screen.Content()
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }
    }

    if (embedded && !shortSearchHeader) {
        scaffoldContent(Modifier.fillMaxSize())
    } else {
        CpRouteScaffold(
            title = strings.settings.screenTitle,
            onBack = { navigator.pop() },
            searchTopBar = if (shortSearchHeader) {
                {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(start = 4.dp, end = CpSpacing.formHorizontal, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CpBackButton(onClick = { navigator.pop() })
                        searchField(Modifier.weight(1f), openRoute)
                    }
                }
            } else null,
            appBarStyle = if (layout.allowDetailPane || layout.short || layout.largeText) {
                CpAppBarStyle.Small
            } else {
                CpAppBarStyle.MediumFlexible
            },
        ) { pageModifier ->
            scaffoldContent(pageModifier)
        }
    }
}

/** 搜索框始终可达。搜索结果独立滚动，清空后仍回到原来的分类位置。 */
@Composable
private fun SettingsIndexPane(
    entries: List<SettingsEntry>,
    searchQuery: String,
    searchScroll: LazyListState,
    searchBar: (@Composable (Modifier) -> Unit)?,
    results: List<SettingsSearchResult>,
    selectedId: String?,
    selectedTargetId: String?,
    onOpen: (SettingsEntry, String?) -> Unit,
) {
    val strings = cpStrings()
    val layout = LocalContentLayout.current
    val listScroll = rememberSmartScrollState(routeKey = "settings:root", subKey = "categories")
    // 仅进入下一级时才显示箭头。双栏中切换选中行不会改变标题可用宽度。
    val showChevron = selectedId == null && layout?.largeText != true
    val bottom = if (selectedId == null) CpSpacing.formBottomInset else CpSpacing.formVertical
    Column(
        Modifier.widthIn(max = CpSpacing.formMaxWidth).fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        searchBar?.invoke(
            Modifier.padding(
                start = CpSpacing.formHorizontal,
                end = CpSpacing.formHorizontal + desktopScrollbarGutter,
                top = if (layout?.short == true) 2.dp else CpSpacing.formVertical,
                bottom = if (layout?.short == true) 2.dp else 6.dp,
            ),
        )
        if (searchQuery.isBlank()) {
            ScrollColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).imePadding(),
                state = listScroll.scrollState,
                contentPadding = PaddingValues(
                    start = CpSpacing.formHorizontal, end = CpSpacing.formHorizontal, bottom = bottom,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.formSectionGap),
            ) {
                SettingsGroupedList(entries, selectedId, showChevron) { entry -> onOpen(entry, null) }
            }
        } else {
            val targets = remember(results) { results.filterIsInstance<SettingsSearchResult.SubItemMatch>() }
            val groups = remember(results) { results.filterIsInstance<SettingsSearchResult.EntryMatch>() }
            LazyScrollColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).imePadding(),
                state = searchScroll,
                contentPadding = PaddingValues(
                    start = CpSpacing.formHorizontal, end = CpSpacing.formHorizontal, bottom = bottom,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                if (results.isEmpty()) {
                    item(key = "empty") { SettingsNote(strings.settings.searchNoMatch(searchQuery)) }
                }
                if (targets.isNotEmpty()) {
                    item(key = "target-title") { SettingsSectionLabel(strings.settings.searchSubItemsTitle(targets.size)) }
                    itemsIndexed(targets, key = { _, match -> "target:${match.entry.id}:${match.subItem.id}" }) { index, match ->
                        SettingsSubItemRow(
                            entry = match.entry,
                            subItem = match.subItem,
                            index = index,
                            total = targets.size,
                            isSelected = match.entry.id == selectedId && match.subItem.id == selectedTargetId,
                            showChevron = showChevron,
                            onClick = { onOpen(match.entry, match.subItem.id) },
                        )
                    }
                }
                if (groups.isNotEmpty()) {
                    item(key = "group-title") { SettingsSectionLabel(strings.settings.searchCategoriesTitle(groups.size)) }
                    itemsIndexed(groups, key = { _, match -> "group:${match.entry.id}" }) { index, match ->
                        SettingsRow(
                            entry = match.entry,
                            index = index,
                            total = groups.size,
                            isSelected = match.entry.id == selectedId && selectedTargetId == null,
                            showChevron = showChevron,
                            onClick = { onOpen(match.entry, null) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSubItemRow(
    entry: SettingsEntry,
    subItem: SettingsSubItem,
    index: Int,
    total: Int,
    isSelected: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    val strings = cpStrings()
    val breadcrumb = remember(entry, subItem, strings) {
        val entryTitle = entry.titleOf(strings)
        val sectionTitle = subItem.sectionOf?.invoke(strings)
        if (sectionTitle.isNullOrBlank() || sectionTitle == entryTitle) {
            entryTitle
        } else {
            "$entryTitle › $sectionTitle"
        }
    }

    SettingsClickItem(
        title = subItem.titleOf(strings),
        subtitle = subItem.subtitleOf?.invoke(strings),
        index = index,
        total = total,
        onClick = onClick,
        selected = isSelected,
        showChevron = showChevron,
        leadingContent = { SettingsEntryIcon(entry, isSelected) },
        supportingContent = {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (isSelected) {
                    settingsRowHighlightContent().copy(alpha = 0.12f)
                } else {
                    cpNestedSurface()
                },
                modifier = Modifier.padding(top = 4.dp),
            ) {
                CpText(
                    text = breadcrumb,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    color = if (isSelected) {
                        settingsRowHighlightContent()
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        },
    )
}

/** 分类和搜索结果使用同一组图标，选中后改用与当前行同色系的底衬。 */
@Composable
private fun SettingsEntryIcon(entry: SettingsEntry, selected: Boolean) {
    val ink = if (selected) settingsRowHighlightContent() else entry.accent.content()
    MonetIcon(
        icon = entry.icon,
        containerColor = if (selected) ink.copy(alpha = 0.14f) else entry.accent.container(),
        contentColor = ink,
    )
}

/** 单栏首页与双栏索引共用分组。单栏传入空的 [selectedId]，仅双栏标记当前分类。 */
@Composable
internal fun SettingsGroupedList(
    entries: List<SettingsEntry>,
    selectedId: String?,
    showChevron: Boolean = selectedId == null && LocalContentLayout.current?.largeText != true,
    onSelect: (SettingsEntry) -> Unit,
) {
    val strings = cpStrings()
    SettingsGroup.entries.forEach { group ->
        val groupEntries = entries.filter { it.group == group }
        if (groupEntries.isEmpty()) return@forEach
        SettingsSection(strings.let(group.titleOf)) {
            groupEntries.forEachIndexed { index, entry ->
                SettingsRow(
                    entry = entry,
                    index = index,
                    total = groupEntries.size,
                    isSelected = entry.id == selectedId,
                    showChevron = showChevron,
                    onClick = { onSelect(entry) },
                )
            }
        }
    }
}

/** 标题自然换行，分类摘要最多两行。设置详情中的操作说明保持完整。 */
@Composable
private fun SettingsRow(
    entry: SettingsEntry,
    index: Int,
    total: Int,
    isSelected: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    val strings = cpStrings()
    SettingsClickItem(
        title = entry.titleOf(strings),
        subtitle = entry.subtitleOf(strings),
        index = index,
        total = total,
        onClick = onClick,
        selected = isSelected,
        subtitleMaxLines = 2,
        showChevron = showChevron,
        leadingContent = { SettingsEntryIcon(entry, isSelected) },
    )
}

@Composable
private fun SettingsAccent.container(): Color = when (this) {
    SettingsAccent.PRIMARY -> MaterialTheme.colorScheme.primaryContainer
    SettingsAccent.SECONDARY -> MaterialTheme.colorScheme.secondaryContainer
    SettingsAccent.TERTIARY -> MaterialTheme.colorScheme.tertiaryContainer
}

@Composable
private fun SettingsAccent.content(): Color = when (this) {
    SettingsAccent.PRIMARY -> MaterialTheme.colorScheme.onPrimaryContainer
    SettingsAccent.SECONDARY -> MaterialTheme.colorScheme.onSecondaryContainer
    SettingsAccent.TERTIARY -> MaterialTheme.colorScheme.onTertiaryContainer
}
