package cp.player.app.ui.component

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import cp.player.app.presentation.search.loadSearchSuggestions
import cp.player.app.ui.util.DesktopShell
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** 搜索框高度。标题栏 44dp，上下各留 6dp。 */
private val SearchFieldHeight = 32.dp

/** 搜索框（含下拉）的最大宽度。再宽就失去「输入框」的观感了。 */
private val SearchFieldMaxWidth = 420.dp

/**
 * 桌面标题栏里的全局搜索入口：输入框 + 建议下拉。
 *
 * ## 为什么保持 `32dp` 紧凑自绘而不强迁原生 56dp `SearchBar`
 *
 * 标题栏总高仅有 `44dp`（[TitleBarHeight]），两侧紧邻 [WindowDragRegion]，且原生
 * `ExpandedDockedSearchBar` 在桌面端会打开独立 `Popup` 窗口（拖动主窗口时定位与阴影容易
 * 错位）。因此这里保留紧凑尺寸与内联浮层，仅补齐 M3E 的焦点描边、清除动效、防抢焦水波纹与
 * 键盘上下键选词体验。
 */
@Composable
internal fun TitleBarSearch(
    onSearch: (String) -> Unit,
    dragArea: @Composable (Modifier) -> Unit,
    // JBR 模式专用：挂在搜索框锚点容器上，把它登记成「客户区」（原生 hit-test 不抢）。
    // 无边框模式传空即可 —— 拖拽由 [dragArea] 的原生 hit-test 承担，互不相干。
    fieldModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val suggestions = rememberSearchSuggestions(query)
    val expanded = focused && query.isNotBlank() && suggestions.isNotEmpty()
    var highlightedIndex by remember(suggestions) { mutableIntStateOf(-1) }
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val focusNonce = DesktopShell.focusGlobalSearchNonce
    LaunchedEffect(focusNonce) {
        if (focusNonce > 0L) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        dragArea(Modifier.weight(1f).fillMaxHeight())

        // 锚点容器：宽 = min(可用宽度, 420dp)，下拉的宽度与横向位置都对齐到这里。
        // ⚠️ 高度刻意**不写死**（写死 44dp 会把子节点的测量高度一起钉住，见 [CpAnimatedSuggestionDropdown]）。
        Box(Modifier.widthIn(max = SearchFieldMaxWidth).fillMaxWidth().fillMaxHeight().then(fieldModifier)) {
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
                // 32dp 高的紧凑档：字形与图标都比页面里那一版小一档（由 [CpSearchField] 自行切换）。
                // 默认走 cpCardSurface()，在 surfaceContainerLow 标题栏上保持清透立体感。
                textStyle = MaterialTheme.typography.bodyMedium,
                height = SearchFieldHeight,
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
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        val loaded = loadSearchSuggestions(trimmed).orEmpty()
        coroutineContext.ensureActive()
        suggestions = loaded
    }
    return suggestions
}
