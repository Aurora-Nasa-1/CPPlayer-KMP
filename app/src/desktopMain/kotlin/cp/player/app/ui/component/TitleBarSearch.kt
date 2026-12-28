package cp.player.app.ui.component

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.search.loadSearchSuggestions
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface

private val SearchFieldMaxWidth = 520.dp

/**
 * 桌面 44dp 拖动栏内的紧凑搜索。建议与输入框共享锚点，拖动窗口时不需要同步独立的 Popup。
 * 搜索框两侧多出的空间交给原生拖拽区域。
 */
@Composable
internal fun TitleBarSearch(
    onSearch: (String) -> Unit,
    dragArea: @Composable (Modifier) -> Unit,
    focusRequest: Long,
    onFocusHandled: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val suggestions = rememberSearchSuggestions(if (focused) query.trim() else "")
    val expanded = suggestions.isNotEmpty()
    var highlightedIndex by remember(suggestions) { mutableIntStateOf(-1) }
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val s = cpStrings()
    val fontScale = LocalDensity.current.fontScale
    val glass = LocalLiquidGlassEnabled.current
    val submit: (String) -> Unit = { target ->
        if (target.isNotBlank()) {
            query = target
            focusManager.clearFocus()
            onSearch(target)
        }
    }

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        dragArea(Modifier.weight(1f).fillMaxHeight())

        BoxWithConstraints(Modifier.widthIn(max = SearchFieldMaxWidth).fillMaxWidth().fillMaxHeight()) {
            val hint = if (maxWidth < 264.dp * fontScale) s.navigation.tabSearch else s.library.searchFieldHint
            CpSearchField(
                query = query,
                onQueryChange = { query = it },
                onSubmit = { submit(suggestions.getOrNull(highlightedIndex) ?: query.trim()) },
                onFocusChange = {
                    focused = it
                    if (!it) highlightedIndex = -1
                },
                focusRequester = focusRequester,
                placeholder = hint,
                textStyle = MaterialTheme.typography.bodyMedium,
                containerColor = if (glass) cpNestedSurface() else MaterialTheme.colorScheme.surfaceContainerHighest,
                focusedContainerColor = if (glass) cpCardSurface() else MaterialTheme.colorScheme.surfaceContainerHigh,
                height = if (fontScale > 1.3f) 40.dp else 36.dp,
                onNavigateSuggestion = { delta ->
                    if (!expanded) return@CpSearchField false
                    highlightedIndex = when {
                        highlightedIndex == -1 && delta > 0 -> 0
                        highlightedIndex == -1 && delta < 0 -> suggestions.lastIndex
                        else -> (highlightedIndex + delta + suggestions.size) % suggestions.size
                    }
                    true
                },
                onEscape = {
                    when {
                        expanded -> {
                            focusManager.clearFocus()
                            true
                        }
                        query.isNotEmpty() -> {
                            query = ""
                            true
                        }
                        else -> false
                    }
                },
                modifier = Modifier.fillMaxWidth().align(Alignment.Center),
            )
            // 与输入框放在同一层子组合内，避免首次展开后的焦点请求早于节点挂载。
            LaunchedEffect(focusRequest) {
                if (focusRequest > 0L && focusRequester.requestFocus()) {
                    onFocusHandled(focusRequest)
                }
            }
            CpAnimatedSuggestionDropdown(
                visible = expanded,
                suggestions = suggestions,
                highlightedIndex = highlightedIndex,
                compact = true,
                onPick = submit,
                modifier = Modifier.align(Alignment.TopStart).offset(y = CpTitleBarHeight + 2.dp).fillMaxWidth(),
            )
        }

        dragArea(Modifier.weight(1f).fillMaxHeight())
    }
}

/** 每次输入都换一份结果状态，旧请求即使在取消后返回，也不会改变新查询的选择。 */
@Composable
private fun rememberSearchSuggestions(query: String): List<String> {
    if (query.isEmpty()) return emptyList()
    var suggestions by remember(query) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(query) {
        suggestions = loadSearchSuggestions(query).orEmpty()
    }
    return suggestions
}
