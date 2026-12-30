@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ExpandedFullScreenContainedSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarScrollBehavior
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberContainedSearchBarState
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpPageSurface
import kotlinx.coroutines.launch

/**
 * 将外部受控的 `query / onQueryChange` 桥接到 Compose 新版 [TextFieldState]，
 * 供 M3E 原生 `SearchBarDefaults.InputField` 与行内 `BasicTextField` 共同复用，避免重复同步逻辑。
 */
@Composable
internal fun rememberSyncedTextFieldState(
    query: String,
    onQueryChange: (String) -> Unit,
): TextFieldState {
    val state = rememberTextFieldState(initialText = query)
    val latestQuery by rememberUpdatedState(query)
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(query) {
        if (state.text.toString() != query) {
            state.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { typed ->
            if (typed != latestQuery) {
                latestOnQueryChange(typed)
            }
        }
    }
    return state
}

/**
 * M3E 原生顶部搜索应用栏（基于 [AppBarWithSearch] + [SearchBarDefaults.InputField]）。
 *
 * 用于列表内过滤 / 歌单内搜索等「顶栏切换成行内实时搜索」场景，替代手搓 `BasicTextField` +
 * 手工宽度插值动画。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpSearchTopAppBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onExitSearch: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    resultCountBadge: String? = null,
    backContentDescription: String = cpStrings().common.back,
    clearContentDescription: String = cpStrings().library.trackSearchClear,
    windowInsets: WindowInsets = SearchBarDefaults.windowInsets,
    contentPadding: PaddingValues = PaddingValues(
        start = 12.dp,
        end = 12.dp,
        top = 8.dp,
        bottom = 8.dp,
    ),
    scrollBehavior: SearchBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
    autoFocus: Boolean = true,
    focusRequester: FocusRequester = remember { FocusRequester() },
    focusNonce: Any? = null,
    onSearch: ((String) -> Unit)? = null,
) {
    val textFieldState = rememberSyncedTextFieldState(query = query, onQueryChange = onQueryChange)
    val searchBarState = rememberSearchBarState()
    val focusManager = LocalFocusManager.current
    val pillColor = cpCardSurface()
    val barColor = cpPageSurface()

    LaunchedEffect(autoFocus, focusNonce) {
        if (autoFocus) {
            runCatching { focusRequester.requestFocus() }.getOrNull()
        }
    }
    LaunchedEffect(searchBarState.targetValue) {
        if (searchBarState.targetValue != SearchBarValue.Collapsed) {
            searchBarState.snapTo(0f)
        }
    }

    val colors = SearchBarDefaults.appBarWithSearchColors(
        searchBarColors = SearchBarDefaults.colors(
            containerColor = pillColor,
            inputFieldColors = SearchBarDefaults.inputFieldColors(
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                cursorColor = MaterialTheme.colorScheme.primary,
                focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedContainerColor = pillColor,
                unfocusedContainerColor = pillColor,
                disabledContainerColor = pillColor,
            ),
        ),
        scrolledSearchBarContainerColor = pillColor,
        appBarContainerColor = barColor.copy(alpha = 0f),
        scrolledAppBarContainerColor = if (cp.player.app.ui.theme.LocalIsDarkTheme.current) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    )

    AppBarWithSearch(
        state = searchBarState,
        inputField = {
            SearchBarDefaults.InputField(
                textFieldState = textFieldState,
                searchBarState = searchBarState,
                onSearch = { submitted ->
                    if (onSearch != null) {
                        onSearch(submitted)
                    } else {
                        focusManager.clearFocus()
                    }
                },
                modifier = Modifier.focusRequester(focusRequester),
                placeholder = {
                    CpText(
                        placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                },
                leadingIcon = {
                    Icon(
                        CpAppBarIcons.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    androidx.compose.foundation.layout.Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!resultCountBadge.isNullOrBlank() && textFieldState.text.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                CpText(
                                    text = resultCountBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        AnimatedVisibility(
                            visible = textFieldState.text.isNotEmpty(),
                            enter = fadeIn(CpMotion.effectsFast()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.75f),
                            exit = fadeOut(CpMotion.effectsFast()) + scaleOut(CpMotion.spatialFast(), targetScale = 0.75f),
                        ) {
                            IconButton(
                                onClick = {
                                    textFieldState.clearText()
                                    onQueryChange("")
                                },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    CpAppBarIcons.Close,
                                    contentDescription = clearContentDescription,
                                )
                            }
                        }
                    }
                },
                colors = colors.searchBarColors.inputFieldColors,
            )
        },
        modifier = modifier,
        navigationIcon = {
            CpBackButton(
                onClick = {
                    focusManager.clearFocus()
                    onExitSearch()
                },
                contentDescription = backContentDescription,
                modifier = Modifier.padding(end = 8.dp),
            )
        },
        actions = actions,
        colors = colors,
        contentPadding = contentPadding,
        windowInsets = windowInsets,
        scrollBehavior = scrollBehavior,
    )
}

/**
 * 移动端 / 窄屏主搜索页专用的 M3 Expressive 原生可展开搜索栏。
 *
 * 收起态为 56dp 胶囊，点击后平滑展开为全屏 [ExpandedFullScreenContainedSearchBar]，
 * 避免软键盘弹出后压缩页面下半区；内部底色对齐 [CpSurfaceTokens]，保证浅色/深色/纯黑模式下
 * 的可读性与层级统一。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpNativeSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    collapseSignal: Int = 0,
    active: Boolean = true,
    suppressFocusOnReturn: Boolean = false,
    showSubmitButton: Boolean = false,
    submitContentDescription: String? = null,
    extraTrailingAction: (@Composable () -> Unit)? = null,
    expandedContent: @Composable ColumnScope.(collapse: () -> Unit) -> Unit,
) {
    val s = cpStrings()
    val effectivePlaceholder = placeholder ?: s.library.searchFieldHint
    val textFieldState = rememberSyncedTextFieldState(query = query, onQueryChange = onQueryChange)
    val searchBarState = rememberContainedSearchBarState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val collapse: () -> Unit = {
        focusManager.clearFocus()
        scope.launch {
            if (searchBarState.targetValue != SearchBarValue.Collapsed ||
                searchBarState.currentValue != SearchBarValue.Collapsed
            ) {
                searchBarState.animateToCollapsed()
            }
        }
    }
    LaunchedEffect(collapseSignal) {
        if (collapseSignal > 0) {
            focusManager.clearFocus()
            if (searchBarState.targetValue != SearchBarValue.Collapsed ||
                searchBarState.currentValue != SearchBarValue.Collapsed
            ) {
                searchBarState.animateToCollapsed()
            }
        }
    }
    LaunchedEffect(active) {
        if (!active) {
            focusManager.clearFocus()
            if (searchBarState.targetValue != SearchBarValue.Collapsed ||
                searchBarState.currentValue != SearchBarValue.Collapsed
            ) {
                searchBarState.animateToCollapsed()
            }
        }
    }
    LaunchedEffect(suppressFocusOnReturn, active) {
        if (suppressFocusOnReturn && active && searchBarState.currentValue == SearchBarValue.Collapsed) {
            focusManager.clearFocus()
        }
    }

    val isExpanded = searchBarState.targetValue == SearchBarValue.Expanded
    val collapsedColor = cpCardSurface()
    val expandedColor = cpPageSurface()
    val barColors = SearchBarDefaults.colors(
        containerColor = if (isExpanded) expandedColor else collapsedColor,
        dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        inputFieldColors = SearchBarDefaults.inputFieldColors(
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
            unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedContainerColor = collapsedColor,
            unfocusedContainerColor = collapsedColor,
            disabledContainerColor = collapsedColor,
        ),
    )

    val inputField = @Composable {
        SearchBarDefaults.InputField(
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = { submitted ->
                onSubmit(submitted)
                collapse()
            },
            placeholder = {
                CpText(
                    effectivePlaceholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            },
            leadingIcon = {
                if (isExpanded) {
                    CpBackButton(
                        onClick = collapse,
                        contentDescription = s.common.back,
                    )
                } else {
                    Icon(
                        CpAppBarIcons.Search,
                        contentDescription = null,
                    )
                }
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(
                        visible = textFieldState.text.isNotEmpty(),
                        enter = fadeIn(CpMotion.effectsFast()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.75f),
                        exit = fadeOut(CpMotion.effectsFast()) + scaleOut(CpMotion.spatialFast(), targetScale = 0.75f),
                    ) {
                        IconButton(onClick = {
                            textFieldState.clearText()
                            onQueryChange("")
                        }) {
                            Icon(
                                CpAppBarIcons.Close,
                                contentDescription = s.library.trackSearchClear,
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = showSubmitButton && textFieldState.text.isNotBlank(),
                        enter = fadeIn(CpMotion.effectsFast()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.75f),
                        exit = fadeOut(CpMotion.effectsFast()) + scaleOut(CpMotion.spatialFast(), targetScale = 0.75f),
                    ) {
                        IconButton(onClick = {
                            onSubmit(textFieldState.text.toString())
                            collapse()
                        }) {
                            Icon(
                                CpAppBarIcons.Forward,
                                contentDescription = submitContentDescription ?: s.library.searchFieldHint,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    extraTrailingAction?.invoke()
                }
            },
            colors = barColors.inputFieldColors,
        )
    }

    SearchBar(
        state = searchBarState,
        inputField = inputField,
        modifier = modifier.focusProperties { canFocus = active },
        shape = SearchBarDefaults.inputFieldShape,
        colors = barColors,
    )

    if (active) {
        ExpandedFullScreenContainedSearchBar(
            state = searchBarState,
            inputField = inputField,
            collapsedShape = SearchBarDefaults.inputFieldShape,
            colors = barColors,
            content = { expandedContent(this, collapse) },
        )
    }
}

/**
 * 全应用行内搜索与桌面紧凑搜索输入框胶囊组件。
 *
 * 用于桌面标题栏（`32.dp`）、设置/插件筛选（`48.dp`）、曲库筛选（`52.dp`）及桌面搜索页：
 * 这些场景要求原地直接输入或实时过滤列表，不适合点击后弹出模态遮罩。
 * 保留各自协调的密度高度，同时补齐 M3E 焦点边框、图标染色、悬停微提亮、清除钮动效与键盘导航。
 *
 * @param onSubmit 提交搜索回调。
 * @param focusRequester 焦点请求器。
 * @param containerColor 未聚焦时的容器底色。
 * @param focusedContainerColor 聚焦时的容器底色（默认与 [containerColor] 一致，避免浅色下越点越暗）。
 * @param restingBorderColor 未聚焦且未悬停时的描边色（默认透明）。
 * @param onNavigateSuggestion 键盘上下键导航建议列表回调（+1 向下，-1 向上），返回 true 表示已消费。
 * @param onEscape 按下 Esc 时的回调，返回 true 表示已消费；未提供时若输入非空则自动清空。
 */
@Composable
fun CpSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusChange: (Boolean) -> Unit = {},
    placeholder: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    containerColor: Color = cpCardSurface(),
    focusedContainerColor: Color = containerColor,
    restingBorderColor: Color = Color.Transparent,
    focusRequester: FocusRequester? = null,
    height: Dp = CpSearchFieldHeight,
    showSubmitButton: Boolean = false,
    submitContentDescription: String? = null,
    extraTrailingAction: (@Composable () -> Unit)? = null,
    onNavigateSuggestion: ((Int) -> Boolean)? = null,
    onEscape: (() -> Boolean)? = null,
) {
    val s = cpStrings()
    val effectivePlaceholder = placeholder ?: s.library.searchFieldHint
    val textFieldState = rememberSyncedTextFieldState(query = query, onQueryChange = onQueryChange)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()
    val compact = height <= CpSearchFieldCompactHeight

    // 即使搜索框位于 Dialog / ModalBottomSheet 等独立弹层（InterceptPlatformTextInput
    // 可能未覆盖的窗口）内，聚焦期间也登记输入会话，防止输入/光标快捷键误触软件快捷键。
    DisposableEffect(focused) {
        if (!focused) return@DisposableEffect onDispose {}
        val endSession = cp.player.app.shortcut.TextInputShortcutGuard.beginSession()
        onDispose { endSession() }
    }

    val hoverColor = lerp(containerColor, MaterialTheme.colorScheme.onSurface, 0.04f)
    val background by animateColorAsState(
        targetValue = when {
            focused -> focusedContainerColor
            hovered -> hoverColor
            else -> containerColor
        },
        animationSpec = CpMotion.effectsFast(),
        label = "cpSearchFieldColor",
    )
    val iconTint by animateColorAsState(
        targetValue = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = CpMotion.effectsFast(),
        label = "cpSearchFieldIconTint",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            focused -> MaterialTheme.colorScheme.primary
            hovered -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            else -> restingBorderColor
        },
        animationSpec = CpMotion.effectsFast(),
        label = "cpSearchFieldBorderColor",
    )
    val borderWidth by animateDpAsState(
        targetValue = when {
            focused -> if (compact) 1.dp else 1.5.dp
            else -> 0.75.dp
        },
        animationSpec = CpMotion.spatialFast(),
        label = "cpSearchFieldBorderWidth",
    )

    BasicTextField(
        state = textFieldState,
        modifier = modifier
            .height(height)
            .hoverable(interactionSource)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { onFocusChange(it.isFocused) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionDown -> onNavigateSuggestion?.invoke(1) ?: false
                    Key.DirectionUp -> onNavigateSuggestion?.invoke(-1) ?: false
                    Key.Escape -> {
                        if (onEscape?.invoke() == true) true
                        else if (textFieldState.text.isNotEmpty()) {
                            textFieldState.clearText()
                            onQueryChange("")
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            },
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { onSubmit() },
        interactionSource = interactionSource,
        decorator = { innerTextField ->
            val hasTrailing = textFieldState.text.isNotEmpty() || extraTrailingAction != null
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CpShapes.full)
                    .background(background)
                    .border(borderWidth, borderColor, CpShapes.full)
                    .padding(
                        start = if (compact) 12.dp else 16.dp,
                        end = when {
                            compact -> 12.dp
                            hasTrailing -> 4.dp
                            else -> 16.dp
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    CpAppBarIcons.Search,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(if (compact) 16.dp else 20.dp),
                )
                Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (textFieldState.text.isEmpty()) {
                        CpText(
                            effectivePlaceholder,
                            style = textStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                }
                AnimatedVisibility(
                    visible = textFieldState.text.isNotEmpty(),
                    enter = fadeIn(CpMotion.effectsFast()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.75f),
                    exit = fadeOut(CpMotion.effectsFast()) + scaleOut(CpMotion.spatialFast(), targetScale = 0.75f),
                ) {
                    val clearSize = if (compact) 22.dp else CpSpacing.touchTarget
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (compact) Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(clearSize)
                                .clip(CpShapes.full)
                                .clickable(onClickLabel = s.library.trackSearchClear) {
                                    textFieldState.clearText()
                                    onQueryChange("")
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                CpAppBarIcons.Close,
                                contentDescription = s.library.trackSearchClear,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(if (compact) 15.dp else 20.dp),
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = showSubmitButton && textFieldState.text.isNotBlank(),
                    enter = fadeIn(CpMotion.effectsFast()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.75f),
                    exit = fadeOut(CpMotion.effectsFast()) + scaleOut(CpMotion.spatialFast(), targetScale = 0.75f),
                ) {
                    val actionSize = if (compact) 24.dp else CpSpacing.touchTarget
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (compact) Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(actionSize)
                                .clip(CpShapes.full)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable(onClickLabel = submitContentDescription ?: s.library.searchFieldHint) {
                                    onSubmit()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                CpAppBarIcons.Forward,
                                contentDescription = submitContentDescription ?: s.library.searchFieldHint,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(if (compact) 14.dp else 20.dp),
                            )
                        }
                    }
                }
                if (extraTrailingAction != null) {
                    if (compact) Spacer(Modifier.width(4.dp))
                    extraTrailingAction()
                }
            }
        },
    )
}

/** 页面内搜索框给 48dp 操作区上下留出 4dp。 */
val CpSearchFieldHeight: Dp = 56.dp

/**
 * 紧凑档的高度分界：≤ 这个高度就换小一档的图标尺寸。
 *
 * 唯一踩到这一档的是桌面标题栏那条搜索框（那里只有 32dp 可用）。
 */
private val CpSearchFieldCompactHeight: Dp = 40.dp

/** 标题栏浮层超出标题栏本身。页面内建议使用下方结果槽的实际高度。 */
@Composable
fun CpAnimatedSuggestionDropdown(
    visible: Boolean,
    suggestions: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    highlightedIndex: Int = -1,
    compact: Boolean = false,
) {
    Box(
        modifier = modifier.wrapContentHeight(align = Alignment.Top, unbounded = compact),
    ) {
        AnimatedVisibility(
            visible = visible && suggestions.isNotEmpty(),
            enter = fadeIn(CpMotion.effectsFast()) + expandVertically(
                animationSpec = CpMotion.spatialFast(),
                expandFrom = Alignment.Top,
            ),
            exit = fadeOut(CpMotion.effectsFast()) + shrinkVertically(
                animationSpec = CpMotion.spatialFast(),
                shrinkTowards = Alignment.Top,
            ),
        ) {
            CpSearchSuggestionPanel(
                suggestions = suggestions,
                onPick = onPick,
                highlightedIndex = highlightedIndex,
                compact = compact,
            )
        }
    }
}

/**
 * 搜索建议下拉 —— 浮层，调用方负责把它摆到输入框下方。
 *
 * ⚠️ 建议行**不挂载 focusable**：使用 `hoverable` + `indication(ripple())` + `detectTapGestures`
 * 提供完整的水波纹与悬停反馈，同时绝不把焦点从输入框抢走（避免 `focused` 变 false 导致
 * 建议框在点击生效前就先收起）。
 */
@Composable
fun CpSearchSuggestionPanel(
    suggestions: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    highlightedIndex: Int = -1,
    compact: Boolean = false,
) {
    Surface(
        modifier = modifier
            .heightIn(max = 480.dp)
            .animateContentSize(animationSpec = CpMotion.spatialFast()),
        shape = if (compact) MaterialTheme.shapes.large else MaterialTheme.shapes.largeIncreased,
        color = cpElevatedSurface(),
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
    ) {
        val list = rememberLazyListState()
        // 包括从第一项向上回绕到末项的情况。在可视区内移动高亮时保持列表位置。
        LaunchedEffect(suggestions, highlightedIndex, list.layoutInfo.viewportSize.height) {
            val target = highlightedIndex.takeIf { it in suggestions.indices } ?: 0
            val view = list.layoutInfo
            val row = view.visibleItemsInfo.firstOrNull { it.index == target }
            if (suggestions.isNotEmpty() && (row == null || row.offset < view.viewportStartOffset ||
                    row.offset + row.size > view.viewportEndOffset)
            ) {
                list.scrollToItem(target)
            }
        }
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            items(suggestions.size) { index ->
                SuggestionRow(
                    suggestion = suggestions[index],
                    highlighted = index == highlightedIndex,
                    compact = compact,
                    onPick = onPick,
                )
            }
        }
    }
}

@Composable
private fun SuggestionRow(
    suggestion: String,
    highlighted: Boolean,
    compact: Boolean,
    onPick: (String) -> Unit,
) {
    val pick by rememberUpdatedState(onPick)
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val rowBackground = when {
        highlighted -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        hovered -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(rowBackground)
            .hoverable(interactionSource)
            .indication(interactionSource, ripple())
            .pointerInput(suggestion) {
                detectTapGestures(
                    onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interactionSource.emit(press)
                        val released = tryAwaitRelease()
                        interactionSource.emit(
                            if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                        )
                    },
                    onTap = { pick(suggestion) },
                )
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label = suggestion) {
                    pick(suggestion)
                    true
                }
            }
            .heightIn(min = if (compact) 38.dp else CpSpacing.touchTarget)
            .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            CpAppBarIcons.Search,
            contentDescription = null,
            tint = if (highlighted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(if (compact) 15.dp else 18.dp),
        )
        Spacer(Modifier.width(if (compact) 10.dp else 12.dp))
        CpText(
            suggestion,
            style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            color = if (highlighted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
