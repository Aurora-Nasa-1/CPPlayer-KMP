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
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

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
    val expanded = focused && query.isNotBlank() && suggestions.isNotEmpty()
    var highlightedIndex by remember(suggestions) { mutableIntStateOf(-1) }
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val s = cpStrings()
    val fontScale = LocalDensity.current.fontScale
    val glass = LocalLiquidGlassEnabled.current

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        dragArea(Modifier.weight(1f).fillMaxHeight())

        BoxWithConstraints(Modifier.widthIn(max = SearchFieldMaxWidth).fillMaxWidth().fillMaxHeight()) {
            val hint = if (maxWidth < 264.dp * fontScale) s.navigation.tabSearch else s.library.searchFieldHint
            CpSearchField(
                query = query,
                onQueryChange = { query = it },
                onSubmit = {
                    val target = if (expanded && highlightedIndex in suggestions.indices) {
                        suggestions[highlightedIndex]
                    } else {
                        query.trim()
                    }
                    if (target.isNotBlank()) {
                        query = target
                        focusManager.clearFocus()
                        onSearch(target)
                    }
                },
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
                            highlightedIndex = -1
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
                onPick = { picked ->
                    query = picked
                    focusManager.clearFocus()
                    onSearch(picked)
                },
                // 标题栏高 44dp，下拉从下沿微隔 2dp 浮出，保持 M3E 层次呼吸感。
                modifier = Modifier.align(Alignment.TopStart).offset(y = TitleBarHeight + 2.dp).fillMaxWidth(),
            )
        }

        dragArea(Modifier.weight(1f).fillMaxHeight())
    }
}

/**
 * 建议的取数与防抖。
 *
 * 用 `LaunchedEffect(query)` 而不是手写 job：query 一变，上一个协程被取消，
 * 「最后一次请求胜出」由结构化并发保证。`loadSearchSuggestions` 内部把
 * `CancellationException` 原样抛出，取消才能真正生效；这里再 `ensureActive()` 兜一道，
 * 防止「结果已拿到、随后才被取消」的那一瞬把旧结果写回去。
 */
@Composable
private fun rememberSearchSuggestions(query: String): List<String> {
    // 旧结果不能留在新查询的防抖窗口内，否则快速按回车会误选上一个关键词。
    var suggestions by remember(query) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(query) {
        if (query.isEmpty()) return@LaunchedEffect
        val loaded = loadSearchSuggestions(query).orEmpty()
        coroutineContext.ensureActive()
        suggestions = loaded
    }
    return suggestions
}
