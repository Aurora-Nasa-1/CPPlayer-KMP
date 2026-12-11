package cp.player.app.ui.screen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalSettingsScrollKey
import cp.player.app.ui.component.LocalSettingsSuppressScrollRestore
import cp.player.app.ui.component.MonetIcon
import cp.player.app.ui.component.ScrollColumn
import androidx.compose.foundation.layout.Arrangement
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.LocalPageReturnMode
import cp.player.app.presentation.navigation.ReturnMode
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSearchBar
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.rememberSmartScrollState
import cp.player.app.ui.component.settingsRowContainer
import cp.player.app.ui.component.settingsRowHighlightContent
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.rememberCpListDetailPaneScaffoldNavigator
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi

/**
 * 设置根页面。
 */
class SettingsScreen(private val embedded: Boolean = false) : RoutePage {
    @Composable
    override fun Content() {
        SettingsScreenContent(embedded = embedded)
    }
}

@Composable
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private fun SettingsScreenContent(embedded: Boolean = false) {
    val navigator = LocalAppNavigator.current
    val strings = cpStrings()
    val isTablet = cp.player.app.ui.component.isTabletLayout()
    val hasHardwareKeyboard = cp.player.app.ui.util.LocalHardwareKeyboardConnected.current
    val a2uiEntryEnabled = cp.player.app.ui.a2ui.rememberA2uiEntryEnabled()
    val entries = remember(hasHardwareKeyboard, a2uiEntryEnabled) {
        settingsEntries(hasHardwareKeyboard = hasHardwareKeyboard)
    }
    var searchQuery by remember { mutableStateOf("") }
    var targetRequestKey by remember { mutableStateOf(0L) }
    var selectedId by remember { mutableStateOf(entries.firstOrNull()?.id) }
    LaunchedEffect(entries) {
        if (entries.none { it.id == selectedId }) selectedId = entries.firstOrNull()?.id
    }
    var selectedTargetId by remember { mutableStateOf<String?>(null) }
    // 关闭 adaptive 1.4 的 shouldAutoFocusCurrentDestination：否则 ThreePaneScaffold 会在
    // 子级 LaunchedEffect 里对 listPane 调用无参 requestFocus()（FocusDirection.Enter），
    // 在本页 LaunchedEffect(Unit) 之后把焦点直接送进顶部搜索框，导致安卓进设置页就弹键盘。
    val adaptiveNavigator = rememberCpListDetailPaneScaffoldNavigator<Unit>(
        shouldAutoFocusCurrentDestination = false,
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

    val scaffoldContent: @Composable (Modifier) -> Unit = { scaffoldModifier ->
        CpAdaptiveListDetailScaffold(
            navigator = adaptiveNavigator,
            // 页面锚点焦点目标挂在页根上：见 [pageFocus]。不占布局，不画任何指示。
            modifier = scaffoldModifier
                .onGloballyPositioned { coords ->
                    isLaidOut = coords.isAttached && coords.size.width > 0 && coords.size.height > 0
                }
                .focusRequester(pageFocus)
                .focusable(),
            listPane = { detailVisible ->
                val listSubKey = if (searchQuery.isNotBlank()) "search" else "categories"
                if (detailVisible) {
                    val rootScroll = rememberSmartScrollState(
                        routeKey = "settings:root",
                        subKey = listSubKey,
                    )
                    CompositionLocalProvider(
                        LocalMiniPlayerTailSpace provides 0.dp,
                        cp.player.app.ui.util.LocalKeyboardScrollPriority provides cp.player.app.ui.util.KeyboardScrollPriority.SIDEBAR,
                    ) {
                        ScrollColumn(
                            modifier = Modifier.fillMaxSize(),
                            state = rootScroll.scrollState,
                            contentPadding = PaddingValues(
                                start = CpSpacing.formHorizontal,
                                end = CpSpacing.formHorizontal,
                                top = CpSpacing.formVertical,
                                bottom = CpSpacing.formVertical,
                            ),
                            verticalArrangement = Arrangement.spacedBy(CpSpacing.formSectionGap),
                        ) {
                            SettingsSearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                placeholder = strings.settings.searchPlaceholder,
                                focusRequester = searchFocusRequester,
                            )
                            if (searchQuery.isNotBlank()) {
                                SettingsSearchResults(
                                    results = searchResults,
                                    selectedId = selectedId,
                                    onSelectEntry = { entry, targetId ->
                                        selectedId = entry.id
                                        selectedTargetId = targetId
                                        targetRequestKey++
                                        // 切入右侧详情后把焦点归还页根锚点：避免左侧分类栏继续持有
                                        // hasFocusedChild，导致 PageUp/PageDown/Home/End 只滚动侧栏。
                                        runCatching { pageFocus.requestFocus(FocusDirection.Next) }
                                    },
                                    query = searchQuery,
                                )
                            } else {
                                SettingsGroupedList(
                                    entries = entries,
                                    selectedId = selectedId,
                                    onSelect = { entry ->
                                        selectedId = entry.id
                                        selectedTargetId = null
                                        targetRequestKey++
                                        runCatching { pageFocus.requestFocus(FocusDirection.Next) }
                                    },
                                )
                            }
                        }
                    }
                } else {
                    val list: @Composable () -> Unit = {
                        SettingsSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            placeholder = strings.settings.searchPlaceholder,
                            focusRequester = searchFocusRequester,
                        )
                        if (searchQuery.isNotBlank()) {
                            SettingsSearchResults(
                                results = searchResults,
                                selectedId = null,
                                onSelectEntry = { entry, targetId ->
                                    navigator.push(AppRoute.SettingsEntry(entry.id, targetId))
                                },
                                query = searchQuery,
                            )
                        } else {
                            SettingsGroupedList(
                                entries = entries,
                                selectedId = null,
                                onSelect = { entry -> navigator.push(AppRoute.SettingsEntry(entry.id)) },
                            )
                        }
                    }

                    SettingsPage(
                        pageModifier = Modifier.fillMaxSize(),
                        scrollRouteKey = "settings:root",
                        scrollSubKey = listSubKey,
                    ) { list() }
                }
            },
            detailPane = {
                val detailSaveHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                val visitedDetailIds = remember { mutableSetOf<String>() }
                CompositionLocalProvider(
                    cp.player.app.ui.util.LocalKeyboardScrollPriority provides cp.player.app.ui.util.KeyboardScrollPriority.DETAIL,
                ) {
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
                        CompositionLocalProvider(
                            LocalSettingsScrollKey provides "settings-detail:${entry.id}",
                            LocalSettingsSuppressScrollRestore provides (selectedTargetId != null),
                            LocalPageReturnMode provides detailReturnMode,
                        ) {
                            detailSaveHolder.SaveableStateProvider("settings-detail:${entry.id}") {
                                screen.Content()
                            }
                        }
                    }
                }
            },
        )
    }

    if (embedded) {
        scaffoldContent(Modifier.fillMaxSize())
    } else {
        CpRouteScaffold(
            title = strings.settings.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            scaffoldContent(pageModifier)
        }
    }
}

@Composable
private fun SettingsSearchResults(
    results: List<SettingsSearchResult>,
    selectedId: String?,
    onSelectEntry: (SettingsEntry, String?) -> Unit,
    query: String,
) {
    val strings = cpStrings()
    if (results.isEmpty()) {
        SettingsNote(strings.settings.searchNoMatch(query))
        return
    }

    val subItemMatches = remember(results) {
        results.filterIsInstance<SettingsSearchResult.SubItemMatch>()
    }
    val entryMatches = remember(results) {
        results.filterIsInstance<SettingsSearchResult.EntryMatch>()
    }

    if (subItemMatches.isNotEmpty()) {
        SettingsSection(strings.settings.searchSubItemsTitle(subItemMatches.size)) {
            subItemMatches.forEachIndexed { index, match ->
                SettingsSubItemRow(
                    entry = match.entry,
                    subItem = match.subItem,
                    index = index,
                    total = subItemMatches.size,
                    isSelected = match.entry.id == selectedId,
                    onClick = { onSelectEntry(match.entry, match.subItem.id) },
                )
            }
        }
    }

    if (entryMatches.isNotEmpty()) {
        SettingsSection(strings.settings.searchCategoriesTitle(entryMatches.size)) {
            entryMatches.forEachIndexed { index, match ->
                SettingsRow(
                    entry = match.entry,
                    index = index,
                    total = entryMatches.size,
                    isSelected = match.entry.id == selectedId,
                    onClick = { onSelectEntry(match.entry, null) },
                )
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
    isSelected: Boolean = false,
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
        showChevron = true,
        leadingContent = {
            // 选中态只留一层容器，图标跟随高亮内容色，避免同色系撞色。
            MonetIcon(
                icon = entry.icon,
                containerColor = if (isSelected) {
                    Color.Transparent
                } else {
                    entry.accent.container()
                },
                contentColor = if (isSelected) {
                    settingsRowHighlightContent()
                } else {
                    entry.accent.content()
                },
            )
        },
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
                    style = MaterialTheme.typography.labelSmall,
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

/**
 * 按 [SettingsGroup] 分组的入口列表。
 *
 * 两种形态由 [selectedId] 区分（不新增字段，签名与调用点都不动）：
 * - `selectedId != null`：宽屏左栏（约 360dp）—— 保持分段行 + 选中高亮，瓷砖在窄栏会挤压；
 * - `selectedId == null`：单栏首页 —— 大图标瓷砖网格（见 [SettingsTileGrid]），
 *   这是设置首页的「门面」，从竖排行换成瓷砖墙是本次大改的主体，
 *   点击语义（`onSelect`）、强调色（accent fixed 色）与组标题都不变。
 */
@Composable
internal fun SettingsGroupedList(
    entries: List<SettingsEntry>,
    selectedId: String?,
    onSelect: (SettingsEntry) -> Unit,
) {
    SettingsGroup.entries.forEach { group ->
        val groupEntries = entries.filter { it.group == group }
        if (groupEntries.isEmpty()) return@forEach
        // 组标题在这里才求值：Registry 里存的是取值函数而不是现成的字符串
        // （那里既读不到 CompositionLocal，也不该依赖组合作用域）。
        SettingsSection(cpStrings().let(group.titleOf)) {
            if (selectedId == null) {
                SettingsTileGrid(groupEntries, onSelect)
            } else {
                groupEntries.forEachIndexed { index, entry ->
                    SettingsRow(
                        entry = entry,
                        index = index,
                        total = groupEntries.size,
                        isSelected = entry.id == selectedId,
                        onClick = { onSelect(entry) },
                    )
                }
            }
        }
    }
}

/**
 * 单栏设置首页的瓷砖网格：≥560dp 三列、以下两列，大图标徽章 + 标题 + 副标题。
 *
 * 降艳 + 对齐版（第二轮返工，针对「太艳丽、同行参差留空」）：
 * 1. **卡面去色**：整卡从 `secondaryContainer` 彩底改回 `cpCardSurface()` 中性卡面，
 *    彩色饱和度只保留在左上角 44dp 徽章上，且徽章用 tonal 容器色
 *    （`primaryContainer / secondaryContainer / tertiaryContainer`）而非 fixed 高艳色 ——
 *    深色下不再荧光发白，浅色下也不再整墙泛紫；
 * 2. **同行等高**：每行 `Row(IntrinsicSize.Min)` + 瓷砖 `fillMaxHeight`（见 [SettingsTile] 里
 *    对行高的 `heightIn` 兜底），标题区用 `weight(1f)` 占位、副标题钉在卡片底部 ——
 *    短文案的瓷砖不再矮一截露出一道空隙，同一行底部严格对齐；
 * 3. **交错按可见序号奇偶**：徽章形状由条目在**本组过滤后列表**里的序号决定
 *    （偶数序号圆形、奇数序号圆角方块），形成稳定交错，不按行号算。
 *    入口在 [settingsEntries] 已按平台（desktopOnly/androidOnly）与构建渠道
 *    （debugOnly）过滤完才进到这里，故非 DEBUG / Android / 桌面手机版预览下，
 *    可见条目的奇偶位都不受隐藏项影响；组间从 0 重新计数、组内连续交错。
 *    组内最后一行若只剩一张瓷砖，让它占满整行横排，不留半宽空洞
 *    （整行偏移会让滚动列边缘毛刺、点击热区错位，故不做）。
 * 瓷砖仍**竖排**（图标在上、文字在下），点击走普通 `clickable`；
 * ⚠️ 组内 `SettingsSection` 已经是滚动列里的普通 `Column`，这里按行分 Row 即可，
 * 不要套懒网格（嵌套懒网格会量高失败）。
 */
@Composable
internal fun SettingsTileGrid(
    groupEntries: List<SettingsEntry>,
    onSelect: (SettingsEntry) -> Unit,
) {
    val strings = cpStrings()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 560.dp) 3 else 2
        val rows = groupEntries.chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEachIndexed { rowIndex, rowEntries ->
                // 末行单卡占满整行：避免半宽瓷砖 + 半宽空洞的「缺角」感（交错节奏的一部分）。
                val loneLastTile = rowIndex == rows.lastIndex &&
                    rowEntries.size == 1 && columns == 2
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowEntries.forEachIndexed { colIndex, entry ->
                        // 按组内可见序号（过滤后、chunk 前）定奇偶，与列宽无关：
                        // 2 列时序号奇偶 = 行奇偶与列奇偶的异或，3 列时同理自动成立。
                        val visibleIndex = rowIndex * columns + colIndex
                        SettingsTile(
                            entry = entry,
                            strings = strings,
                            evenIndex = visibleIndex % 2 == 0,
                            onSelect = onSelect,
                            modifier = if (loneLastTile) {
                                // 占满整行时徽章与文字改横排，避免超宽卡内部大面积留白。
                                Modifier.weight(1f)
                            } else {
                                Modifier.weight(1f)
                            },
                            horizontal = loneLastTile,
                        )
                    }
                    if (!loneLastTile) {
                        repeat(columns - rowEntries.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/**
 * 单块瓷砖：中性卡面 + tonal 徽章 + 标题占位 + 副标题钉底。
 *
 * 同行等高靠外层 `Row(IntrinsicSize.Min)`，这里只需让内容柱填满高度：
 * 标题块 `weight(1f)` 吃掉短文案下多出来的高度，副标题因此始终落在同一条底线上 ——
 * 这是「矮卡露空」修复的关键，不要改回 `Arrangement.spacedBy` 顶对齐。
 * 交错按 [evenIndex] 换徽章形状（偶数序号圆、奇数序号方角），不位移整行。
 */
@Composable
private fun SettingsTile(
    entry: SettingsEntry,
    strings: cp.player.app.i18n.CpStrings,
    evenIndex: Boolean,
    onSelect: (SettingsEntry) -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    // 降艳：徽章只用 tonal 容器一档，图标跟随同系 on*Container，不再用 fixed 高艳对色。
    val badgeContainer = when (entry.accent) {
        SettingsAccent.PRIMARY -> scheme.primaryContainer
        SettingsAccent.SECONDARY -> scheme.secondaryContainer
        SettingsAccent.TERTIARY -> scheme.tertiaryContainer
    }
    val badgeContent = when (entry.accent) {
        SettingsAccent.PRIMARY -> scheme.onPrimaryContainer
        SettingsAccent.SECONDARY -> scheme.onSecondaryContainer
        SettingsAccent.TERTIARY -> scheme.onTertiaryContainer
    }
    // 交错节奏：按可见序号奇偶错落徽章形状，卡面统一中性色避免整墙变色。
    val badgeShape = if (evenIndex) {
        CircleShape
    } else {
        MaterialTheme.shapes.medium
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        modifier = modifier.heightIn(min = 148.dp),
    ) {
        if (horizontal) {
            // 末行单卡占满整行：徽章在左、文字在右横排，避免超宽卡竖排大面积留白。
            Row(
                Modifier
                    .clickableTile(entry, onSelect)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    shape = badgeShape,
                    color = badgeContainer,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = entry.icon,
                            contentDescription = null,
                            tint = badgeContent,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    CpText(
                        text = entry.titleOf(strings),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                    )
                    CpText(
                        text = entry.subtitleOf(strings),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                    )
                }
            }
            return@Surface
        }
        Column(
            Modifier
                .clickableTile(entry, onSelect)
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Surface(
                shape = badgeShape,
                color = badgeContainer,
                    modifier = Modifier.size(if (evenIndex) 44.dp else 40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = entry.icon,
                        contentDescription = null,
                        tint = badgeContent,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // 标题区占高：短标题时 weight 吃掉余高，副标题钉底 —— 同行底部严格对齐。
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = entry.titleOf(strings),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
            }
            CpText(
                text = entry.subtitleOf(strings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

// 瓷砖点击面：与行组件同一个 `clickable` 语义，仅形状不同（tile 本身已裁圆角）。
private fun Modifier.clickableTile(
    entry: SettingsEntry,
    onSelect: (SettingsEntry) -> Unit,
): Modifier = this.clickable { onSelect(entry) }

/**
 * 设置首页的分类行：`SettingsClickItem` + `MonetIcon` 的组合。
 *
 * 整组是一张分段卡片（`index`/`total` 连续），行高下限 68dp，容器色按明暗取
 * [settingsRowContainer]；宽屏左栏里当前选中的行由 `SettingsClickItem(selected = true)`
 * 换成统一的「当前项」配色 —— 不要在这里自己传 `containerColor`，
 * 那正是「左栏选中 / 当前账号 / 当前音源」三个地方三种颜色的来源。
 */
@Composable
private fun SettingsRow(
    entry: SettingsEntry,
    index: Int,
    total: Int,
    isSelected: Boolean = false,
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
        showChevron = true,
        leadingContent = {
            // 选中态与 SettingsSubItemRow 一致：图标块透明化，图标跟随高亮内容色。
            MonetIcon(
                icon = entry.icon,
                containerColor = if (isSelected) {
                    Color.Transparent
                } else {
                    entry.accent.container()
                },
                contentColor = if (isSelected) {
                    settingsRowHighlightContent()
                } else {
                    entry.accent.content()
                },
            )
        },
    )
}

@Composable
private fun SettingsAccent.container(): Color = when (this) {
    SettingsAccent.PRIMARY -> MaterialTheme.colorScheme.primaryFixed
    SettingsAccent.SECONDARY -> MaterialTheme.colorScheme.secondaryFixed
    SettingsAccent.TERTIARY -> MaterialTheme.colorScheme.tertiaryFixed
}

@Composable
private fun SettingsAccent.content(): Color = when (this) {
    SettingsAccent.PRIMARY -> MaterialTheme.colorScheme.onPrimaryFixed
    SettingsAccent.SECONDARY -> MaterialTheme.colorScheme.onSecondaryFixed
    SettingsAccent.TERTIARY -> MaterialTheme.colorScheme.onTertiaryFixed
}
