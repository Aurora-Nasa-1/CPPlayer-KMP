package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.presentation.navigation.ReturnMode
import cp.player.app.ui.component.ContentLayout
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpBackButton
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchFieldHeight
import cp.player.app.ui.component.CpSearchTopAppBar
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalSettingsDetailHeader
import cp.player.app.ui.component.LocalSettingsScrollKey
import cp.player.app.ui.component.LocalSettingsSearchRequest
import cp.player.app.ui.component.LocalSettingsSuppressScrollRestore
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MonetIcon
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDetailHeaderState
import cp.player.app.ui.component.SettingsSearchBar
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSectionLabel
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.component.desktopScrollbarGutter
import cp.player.app.ui.component.rememberCpListDetailPaneScaffoldNavigator
import cp.player.app.ui.component.rememberSmartScrollState
import cp.player.app.ui.component.settingsContentWidth
import cp.player.app.ui.component.settingsRowHighlightContent
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.LocalPageReturnMode
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardScrollPriority
import cp.player.app.ui.util.RegisterPageSearchFocus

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
            val room = contentLayout(maxWidth, LocalDensity.current.fontScale)
            CompositionLocalProvider(LocalContentLayout provides room) {
                SettingsScreenContent(routeState, embedded, room)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class)
private fun SettingsScreenContent(routeState: SettingsRouteState, embedded: Boolean, layout: ContentLayout) {
    val navigator = LocalAppNavigator.current
    val strings = cpStrings()
    val isTablet = cp.player.app.ui.component.isTabletLayout()
    val hasHardwareKeyboard = cp.player.app.ui.util.LocalHardwareKeyboardConnected.current
    val a2uiEntryEnabled = cp.player.app.ui.a2ui.rememberA2uiEntryEnabled()
    val entries = remember(hasHardwareKeyboard, a2uiEntryEnabled) {
        settingsEntries(hasHardwareKeyboard = hasHardwareKeyboard)
    }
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

    // 首次布局后聚焦页面锚点。Enter 会将焦点传给搜索框并弹出软键盘。
    val pageFocus = remember { FocusRequester() }
    val topSearchFocus = remember { FocusRequester() }
    val searchScroll = rememberLazyListState()
    var initialFocusPending by remember { mutableStateOf(true) }
    val isMobileMode = cp.player.app.ui.util.DesktopShell.isMobileMode
    val searchResults = remember(searchQuery, entries, strings, isTablet, hasHardwareKeyboard, isMobileMode) {
        searchSettings(entries, searchQuery, strings, isTablet, hasHardwareKeyboard, isMobileMode)
    }
    val useAppBarWithSearch = !embedded && !LocalWindowChromeActive.current && !layout.allowDetailPane
    val searchScrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
    RegisterPageSearchFocus(enabled = useAppBarWithSearch) { topSearchFocus.requestFocus() }

    val scaffoldContent: @Composable (Modifier) -> Unit = { scaffoldModifier ->
        Box(
            scaffoldModifier
                .fillMaxSize()
                .then(
                    if (useAppBarWithSearch) {
                        Modifier.nestedScroll(searchScrollBehavior.nestedScrollConnection)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.TopCenter,
        ) {
            val paneWidth = if (adaptiveNavigator.scaffoldDirective.excludedBounds.isEmpty()) 1232.dp else Dp.Infinity
            CpAdaptiveListDetailScaffold(
                navigator = adaptiveNavigator,
                modifier = Modifier.widthIn(max = paneWidth)
                    .onGloballyPositioned { coords ->
                        if (initialFocusPending && coords.size.width > 0 && coords.size.height > 0) {
                            initialFocusPending = false
                            pageFocus.requestFocus(FocusDirection.Next)
                        }
                    }
                    .focusRequester(pageFocus)
                    .focusable(),
                listPane = { detailVisible ->
                    val open: (SettingsEntry, String?) -> Unit = { entry, target ->
                        if (detailVisible) {
                            selectedId = entry.id
                            selectedTargetId = target
                            targetRequestKey++
                            pageFocus.requestFocus(FocusDirection.Next)
                        } else {
                            navigator.push(AppRoute.SettingsEntry(entry.id, target))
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
                                onQueryChange = { searchQuery = it },
                                searchScroll = searchScroll,
                                showSearchBar = !useAppBarWithSearch,
                                largeText = layout.largeText,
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
                        val detailKey = "settings-detail:${entry.id}"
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
                        val detailHeader = remember(entry.id) { SettingsDetailHeaderState() }
                        CompositionLocalProvider(
                            LocalMiniPlayerTailSpace provides if (isTablet) 0.dp else LocalMiniPlayerTailSpace.current,
                            LocalKeyboardScrollPriority provides KeyboardScrollPriority.DETAIL,
                            LocalSettingsDetailHeader provides detailHeader,
                            LocalSettingsScrollKey provides detailKey,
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
                                    val subBack = detailHeader.onBack
                                    val headerTitle = detailHeader.title ?: entry.titleOf(strings)
                                    val titleStyle = if (layout.largeText) {
                                        Type.titleLargeEmphasized
                                    } else {
                                        Type.headlineSmallEmphasized
                                    }
                                    if (subBack != null) {
                                        Row(
                                            modifier = Modifier.settingsContentWidth().padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CpBackButton(onClick = subBack)
                                            CpText(
                                                text = headerTitle,
                                                style = titleStyle,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                modifier = Modifier.weight(1f).semantics { heading() },
                                            )
                                        }
                                    } else {
                                        CpText(
                                            text = headerTitle,
                                            style = titleStyle,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            modifier = Modifier.settingsContentWidth()
                                                .padding(vertical = 12.dp)
                                                .semantics { heading() },
                                        )
                                    }
                                }
                                Box(Modifier.fillMaxWidth().weight(1f)) {
                                    detailSaveHolder.SaveableStateProvider(detailKey) {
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

    if (embedded) {
        scaffoldContent(Modifier.fillMaxSize())
    } else {
        CpRouteScaffold(
            title = strings.settings.screenTitle,
            onBack = { navigator.pop() },
            appBarStyle = if (layout.allowDetailPane || layout.largeText) {
                CpAppBarStyle.Small
            } else {
                CpAppBarStyle.MediumFlexible
            },
            searchTopBar = if (useAppBarWithSearch) {
                {
                    val totalMatches = searchResults.targets.size + searchResults.groups.size
                    CpSearchTopAppBar(
                        query = searchQuery,
                        onQueryChange = { value ->
                            if (value != searchQuery && value.isNotBlank()) searchScroll.requestScrollToItem(0)
                            searchQuery = value
                        },
                        onExitSearch = { navigator.pop() },
                        placeholder = if (layout.largeText) strings.common.search else strings.settings.searchPlaceholder,
                        resultCountBadge = if (searchQuery.isNotBlank() && !layout.largeText) {
                            totalMatches.toString()
                        } else {
                            null
                        },
                        backContentDescription = strings.common.back,
                        clearContentDescription = strings.library.trackSearchClear,
                        windowInsets = SearchBarDefaults.windowInsets,
                        scrollBehavior = searchScrollBehavior,
                        autoFocus = false,
                        focusRequester = topSearchFocus,
                        onSearch = {
                            searchResults.openFirst { entry, target ->
                                navigator.push(AppRoute.SettingsEntry(entry.id, target))
                            }
                        },
                    )
                }
            } else {
                null
            },
        ) { pageModifier ->
            scaffoldContent(pageModifier)
        }
    }
}

/** 搜索框始终可达。搜索结果独立滚动，清空后仍回到原来的分类位置。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsIndexPane(
    entries: List<SettingsEntry>,
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    searchScroll: LazyListState,
    showSearchBar: Boolean,
    largeText: Boolean,
    results: SettingsMatches,
    selectedId: String?,
    selectedTargetId: String?,
    onOpen: (SettingsEntry, String?) -> Unit,
) {
    val strings = cpStrings()
    val searchFocus = remember { FocusRequester() }
    var searchVisible by remember { mutableStateOf(false) }
    RegisterPageSearchFocus(enabled = showSearchBar && searchVisible) { searchFocus.requestFocus() }
    val listScroll = rememberSmartScrollState(routeKey = "settings:root", subKey = "categories")
    // 仅进入下一级时才显示箭头。双栏中切换选中行不会改变标题可用宽度。
    val showChevron = selectedId == null && !largeText
    val bottom = if (selectedId == null) CpSpacing.formBottomInset else CpSpacing.formVertical
    val queryTokens = remember(searchQuery) {
        searchQuery.trim().lowercase().split("\\s+".toRegex()).filter { it.isNotBlank() }
    }
    Column(
        Modifier.widthIn(max = CpSpacing.formMaxWidth).fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showSearchBar) {
            SettingsSearchBar(
                query = searchQuery,
                onQueryChange = { value ->
                    if (value != searchQuery && value.isNotBlank()) searchScroll.requestScrollToItem(0)
                    onQueryChange(value)
                },
                placeholder = if (largeText) strings.common.search else strings.settings.searchPlaceholder,
                focusRequester = searchFocus,
                height = CpSearchFieldHeight,
                onSubmit = { results.openFirst(onOpen) },
                modifier = Modifier.onGloballyPositioned {
                    searchVisible = it.size.width > 0 && it.size.height > 0
                }.padding(
                    start = CpSpacing.formHorizontal,
                    end = CpSpacing.formHorizontal + desktopScrollbarGutter,
                    top = CpSpacing.formVertical,
                    bottom = 8.dp,
                ),
            )
        }
        val listModifier = Modifier.fillMaxSize().imePadding()
        val padding = PaddingValues(
            start = CpSpacing.formHorizontal,
            end = CpSpacing.formHorizontal,
            top = if (showSearchBar) 0.dp else 4.dp,
            bottom = bottom,
        )
        val fadeSpec = CpMotion.effectsFast<Float>()
        AnimatedContent(
            targetState = searchQuery.isBlank(),
            transitionSpec = {
                fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)
            },
            label = "settingsSearchContent",
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) { isBlank ->
            if (isBlank) {
                ScrollColumn(
                    modifier = listModifier,
                    state = listScroll.scrollState,
                    contentPadding = padding,
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.formSectionGap),
                ) {
                    SettingsGroupedList(entries, selectedId, showChevron) { entry -> onOpen(entry, null) }
                }
            } else {
                val (targets, groups) = results
                LazyScrollColumn(
                    modifier = listModifier,
                    state = searchScroll,
                    contentPadding = padding,
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                    topScrimColor = cpPageSurface(),
                ) {
                    if (targets.isEmpty() && groups.isEmpty()) {
                        item(key = "empty") {
                            SettingsSearchEmptyState(
                                message = strings.settings.searchNoMatch(searchQuery.trim()),
                                clearLabel = strings.library.trackSearchClear,
                                onClear = { onQueryChange("") },
                            )
                        }
                    }
                    if (targets.isNotEmpty()) {
                        item(key = "target-title") { SettingsSectionLabel(strings.settings.searchSubItemsTitle(targets.size)) }
                        itemsIndexed(targets, key = { _, target -> "target:${target.entry.id}:${target.subItem.id}" }) { index, target ->
                            SettingsSubItemRow(
                                entry = target.entry,
                                subItem = target.subItem,
                                queryTokens = queryTokens,
                                index = index,
                                total = targets.size,
                                isSelected = target.entry.id == selectedId && target.subItem.id == selectedTargetId,
                                showChevron = showChevron,
                                onClick = { onOpen(target.entry, target.subItem.id) },
                            )
                        }
                    }
                    if (groups.isNotEmpty()) {
                        item(key = "group-title") { SettingsSectionLabel(strings.settings.searchCategoriesTitle(groups.size)) }
                        itemsIndexed(groups, key = { _, entry -> "group:${entry.id}" }) { index, entry ->
                            SettingsRow(
                                entry = entry,
                                index = index,
                                total = groups.size,
                                isSelected = entry.id == selectedId && selectedTargetId == null,
                                showChevron = showChevron,
                                queryTokens = queryTokens,
                                onClick = { onOpen(entry, null) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSearchEmptyState(
    message: String,
    clearLabel: String,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CpShapeBadge(
            icon = Icons.Rounded.SearchOff,
            polygon = MaterialShapes.Cookie9Sided,
            size = 72.dp,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        CpText(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = Int.MAX_VALUE,
        )
        FilledTonalButton(
            onClick = onClear,
            shapes = ButtonDefaults.shapes(),
        ) {
            CpText(clearLabel)
        }
    }
}

/** 高亮搜索命中的关键词，保留原始纯文本语义（兼容无障碍与 `hasText` 匹配）。 */
private fun highlightQueryTokens(
    text: String,
    tokens: List<String>,
    highlightColor: Color,
    highlightBackground: Color,
): AnnotatedString? {
    if (tokens.isEmpty() || text.isEmpty()) return null
    val lower = text.lowercase()
    val ranges = mutableListOf<IntRange>()
    tokens.forEach { token ->
        var fromIndex = 0
        while (fromIndex < lower.length) {
            val found = lower.indexOf(token, startIndex = fromIndex)
            if (found < 0) break
            val endExclusive = found + token.length
            if (endExclusive <= text.length) {
                ranges.add(found until endExclusive)
            }
            fromIndex = endExclusive
        }
    }
    if (ranges.isEmpty()) return null
    ranges.sortBy { it.first }
    val merged = mutableListOf<IntRange>()
    for (range in ranges) {
        val last = merged.lastOrNull()
        if (last == null || range.first > last.last + 1) {
            merged.add(range)
        } else if (range.last > last.last) {
            merged[merged.lastIndex] = last.first..range.last
        }
    }
    return buildAnnotatedString {
        append(text)
        merged.forEach { range ->
            addStyle(
                style = SpanStyle(
                    color = highlightColor,
                    background = highlightBackground,
                    fontWeight = FontWeight.SemiBold,
                ),
                start = range.first,
                end = range.last + 1,
            )
        }
    }
}

@Composable
private fun SettingsSubItemRow(
    entry: SettingsEntry,
    subItem: SettingsSubItem,
    queryTokens: List<String>,
    index: Int,
    total: Int,
    isSelected: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    val strings = cpStrings()
    val title = subItem.titleOf(strings)
    val subtitle = subItem.subtitleOf?.invoke(strings)
    val entryTitle = entry.titleOf(strings)
    val sectionTitle = subItem.sectionOf?.invoke(strings)?.takeIf { it.isNotBlank() && it != entryTitle }
    val highlightColor = if (isSelected) settingsRowHighlightContent() else MaterialTheme.colorScheme.primary
    val highlightBg = if (isSelected) {
        settingsRowHighlightContent().copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    }
    val titleHighlighted = remember(title, queryTokens, highlightColor, highlightBg) {
        highlightQueryTokens(title, queryTokens, highlightColor, highlightBg)
    }
    val subtitleHighlighted = remember(subtitle, queryTokens, highlightColor, highlightBg) {
        subtitle?.let { highlightQueryTokens(it, queryTokens, highlightColor, highlightBg) }
    }
    val pathColor = if (isSelected) {
        settingsRowHighlightContent().copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    SettingsClickItem(
        title = title,
        subtitle = subtitle,
        highlightedTitle = titleHighlighted,
        highlightedSubtitle = subtitleHighlighted,
        subtitleMaxLines = 2,
        index = index,
        total = total,
        onClick = onClick,
        selected = isSelected,
        showChevron = showChevron,
        leadingContent = { SettingsEntryIcon(entry, isSelected) },
        supportingContent = {
            FlowRow(
                modifier = Modifier.padding(top = 4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = entryTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = pathColor,
                    maxLines = 1,
                )
                if (sectionTitle != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = pathColor.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp),
                    )
                    CpText(
                        text = sectionTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = pathColor.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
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
    queryTokens: List<String> = emptyList(),
    onClick: () -> Unit,
) {
    val strings = cpStrings()
    val title = entry.titleOf(strings)
    val subtitle = entry.subtitleOf(strings)
    val highlightColor = if (isSelected) settingsRowHighlightContent() else MaterialTheme.colorScheme.primary
    val highlightBg = if (isSelected) {
        settingsRowHighlightContent().copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    }
    val titleHighlighted = remember(title, queryTokens, highlightColor, highlightBg) {
        highlightQueryTokens(title, queryTokens, highlightColor, highlightBg)
    }
    val subtitleHighlighted = remember(subtitle, queryTokens, highlightColor, highlightBg) {
        highlightQueryTokens(subtitle, queryTokens, highlightColor, highlightBg)
    }
    SettingsClickItem(
        title = title,
        subtitle = subtitle,
        highlightedTitle = titleHighlighted,
        highlightedSubtitle = subtitleHighlighted,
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
