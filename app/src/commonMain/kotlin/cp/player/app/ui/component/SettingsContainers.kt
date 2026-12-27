package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.navigation.LocalDisplayedRouteKey
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface

// ============================================================ 分组与说明

/** 在普通表单和按需加载的搜索结果里使用同一分组标题，读屏可按标题跳转。 */
@Composable
internal fun SettingsSectionLabel(title: String) {
    val short = LocalContentLayout.current?.short == true
    CpText(
        text = title,
        style = CpText.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        maxLines = Int.MAX_VALUE,
        modifier = Modifier
            .padding(
                start = CpSpacing.formRowHorizontal,
                end = CpSpacing.formRowHorizontal,
                top = if (short) 6.dp else CpSpacing.formSectionGap,
                bottom = if (short) 4.dp else CpSpacing.formVertical,
            )
            .semantics { heading() },
    )
}

@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    animateSize: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SettingsSectionLabel(title)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (animateSize) {
                        Modifier.animateContentSize(animationSpec = CpMotion.spatial())
                    } else {
                        Modifier
                    },
                ),
            // 组内行距统一取 CpSpacing.listRowGap（2dp），与全应用 segmented list 保持一致。
            // 形状变形由行本身处理，列表容器只负责提供紧凑且可见的间隔。
            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            content = content,
        )
    }
}

/**
 * 动态分段列表作用域：收集当前可见行并在渲染时自动注入 `(index, total)`，
 * 避免按开关状态折叠/展开子项时手工维护索引导致分段卡片圆角断裂。
 */
class SettingsSectionScope internal constructor() {
    internal val rows = mutableListOf<@Composable (index: Int, total: Int) -> Unit>()

    fun item(content: @Composable (index: Int, total: Int) -> Unit) {
        rows.add(content)
    }
}

/**
 * 支持按条件折叠子项的设置分组。
 *
 * 自动根据当前实际可见的条目数分配 `(index, total)`，并在子项展开/收起时以
 * `CpMotion.spatial()` 平滑过渡高度；若当前没有任何可见条目则整组隐藏。
 */
@Composable
fun SettingsDynamicSection(
    title: String,
    modifier: Modifier = Modifier,
    content: SettingsSectionScope.() -> Unit,
) {
    val scope = SettingsSectionScope().apply(content)
    if (scope.rows.isEmpty()) return
    val total = scope.rows.size
    SettingsSection(
        title = title,
        modifier = modifier,
        animateSize = true,
    ) {
        scope.rows.forEachIndexed { index, renderRow ->
            renderRow(index, total)
        }
    }
}

/**
 * 说明文字的三档语义。
 *
 * 旧版所有说明都是同一个 `bodySmall + onSurfaceVariant` —— 于是「访问令牌是 xxx」
 * 「绑定局域网务必保留令牌」这类**关键信息**和「开关即时生效」这类普通提示长得
 * 一模一样，对比度还都贴着下限。[WARNING] / [ERROR] 因此改成带容器的强调条，
 * 并挂上 `liveRegion` 让状态变化能被播报。
 */
enum class SettingsNoteEmphasis { INFO, WARNING, ERROR, SUCCESS, TIP }

private data class NoteStyle(
    val container: Color,
    val content: Color,
    val icon: ImageVector,
    val iconTint: Color,
)

/**
 * 组外 INFO 提示与只读字段组的柔和底色：
 * 必须落在页面底色（浅色 `T94` / 深色 `T7`）与卡片之间或略沉于页面底色，
 * 避免浅色下比页面还亮而与交互卡片抢视觉权重。
 */
@Composable
private fun settingsNoteInfoContainer(): Color = if (LocalIsDarkTheme.current) {
    MaterialTheme.colorScheme.surfaceContainerLow
} else {
    MaterialTheme.colorScheme.surfaceContainerHigh
}

@Composable
private fun resolveNoteStyle(emphasis: SettingsNoteEmphasis): NoteStyle = when (emphasis) {
    SettingsNoteEmphasis.ERROR -> NoteStyle(
        container = MaterialTheme.colorScheme.errorContainer,
        content = MaterialTheme.colorScheme.onErrorContainer,
        icon = Icons.Filled.Warning,
        iconTint = MaterialTheme.colorScheme.onErrorContainer,
    )
    SettingsNoteEmphasis.WARNING -> NoteStyle(
        container = MaterialTheme.colorScheme.tertiaryContainer,
        content = MaterialTheme.colorScheme.onTertiaryContainer,
        icon = Icons.Filled.Warning,
        iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
    )
    SettingsNoteEmphasis.SUCCESS -> NoteStyle(
        container = MaterialTheme.colorScheme.primaryContainer,
        content = MaterialTheme.colorScheme.onPrimaryContainer,
        icon = Icons.Filled.Check,
        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    SettingsNoteEmphasis.TIP -> NoteStyle(
        container = MaterialTheme.colorScheme.secondaryContainer,
        content = MaterialTheme.colorScheme.onSecondaryContainer,
        icon = Icons.Default.Info,
        iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    SettingsNoteEmphasis.INFO -> NoteStyle(
        container = settingsNoteInfoContainer(),
        content = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = Icons.Default.Info,
        iconTint = MaterialTheme.colorScheme.primary,
    )
}

/**
 * 组外的说明 / 状态文字。
 *
 * 采用 Material 3 Expressive 容器化 Callout 设计：
 * - [INFO]：低饱和度柔和容器色（`surfaceContainerLow`），搭配大圆角与内边距，提供轻盈通透的呼吸感；
 * - [WARNING] / [ERROR]：高能见度的强调容器与语义图标，并接入 `liveRegion` 无障碍播报；
 * - [SUCCESS] / [TIP]：分别使用主色与次色容器，传达操作确认感与指引；
 * - [flat]：若特定极端紧凑场景需要纯文字无底色，可显式指定 `flat = true`。
 *
 * 必须放在 [SettingsSection] **之外**、页面列的直接子项上 —— 组内是分段卡片，
 * 中间插一行非分段文本会把圆角拼接打断。
 */
@Composable
fun SettingsNote(
    text: String,
    modifier: Modifier = Modifier,
    emphasis: SettingsNoteEmphasis = SettingsNoteEmphasis.INFO,
    color: Color = Color.Unspecified,
    title: String? = null,
    flat: Boolean = false,
) {
    if (flat) {
        CpText(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color,
            maxLines = Int.MAX_VALUE,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = CpSpacing.formHorizontal, vertical = 4.dp),
        )
        return
    }

    val style = resolveNoteStyle(emphasis)
    val contentColor = if (color == Color.Unspecified) style.content else color
    val iconTint = if (color == Color.Unspecified) style.iconTint else color

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = style.container,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CpSpacing.formHorizontal, vertical = 4.dp)
            .semantics {
                if (emphasis == SettingsNoteEmphasis.WARNING || emphasis == SettingsNoteEmphasis.ERROR) {
                    liveRegion = LiveRegionMode.Polite
                }
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = style.icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .size(CpIconSize.inline)
                    .padding(top = 2.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (title != null) {
                    CpText(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                        maxLines = Int.MAX_VALUE,
                    )
                }
                CpText(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    maxLines = Int.MAX_VALUE,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

/**
 * 将多条说明 / 排障指引聚合在一起呈现的 M3E 呼吸感折叠容器。
 *
 * 解决多条 [SettingsNote] 连续平铺导致屏幕底部被大量灰色卡片或纯文本占满、
 * 严重破坏页面呼吸感的问题。默认仅展示首条概要或指定标题，点击后以 M3E 弹性动效
 * 平滑展开全部说明，兼顾信息完整度与视觉通透。
 *
 * @param notes 说明条目列表
 * @param title 可选分组标题；未指定时默认使用首条文本作为标题
 * @param emphasis 强调级别，默认 [SettingsNoteEmphasis.INFO]
 * @param collapsible 是否支持点击展开/折叠，默认 true
 * @param initiallyExpanded 初始是否展开，默认 false
 */
@Composable
fun SettingsNoteGroup(
    notes: List<String>,
    modifier: Modifier = Modifier,
    title: String? = null,
    emphasis: SettingsNoteEmphasis = SettingsNoteEmphasis.INFO,
    collapsible: Boolean = true,
    initiallyExpanded: Boolean = false,
) {
    val validNotes = notes.filter { it.isNotBlank() }
    if (validNotes.isEmpty()) return

    if (validNotes.size == 1 && title == null) {
        SettingsNote(text = validNotes.first(), modifier = modifier, emphasis = emphasis)
        return
    }

    var expanded by remember { mutableStateOf(initiallyExpanded || !collapsible) }
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "noteGroupRotate",
    )

    val style = resolveNoteStyle(emphasis)

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = style.container,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CpSpacing.formHorizontal, vertical = 4.dp)
            .clip(MaterialTheme.shapes.medium)
            .then(if (collapsible) Modifier.clickable { expanded = !expanded } else Modifier),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = style.icon,
                    contentDescription = null,
                    tint = style.iconTint,
                    modifier = Modifier.size(CpIconSize.inline),
                )
                val displayTitle = title ?: validNotes.firstOrNull().orEmpty()
                CpText(
                    text = displayTitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = style.content,
                    modifier = Modifier.weight(1f),
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                )
                if (collapsible) {
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = style.iconTint,
                        modifier = Modifier
                            .size(CpIconSize.inline)
                            .graphicsLayer { rotationZ = rotation },
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(CpMotion.spatial()) + fadeIn(),
                exit = shrinkVertically(CpMotion.spatialFast()) + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.padding(top = 4.dp, start = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val itemsToRender = if (title != null) validNotes else validNotes.drop(1)
                    itemsToRender.forEach { itemText ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            CpText(
                                text = "•",
                                style = MaterialTheme.typography.bodySmall,
                                color = style.iconTint,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                            CpText(
                                text = itemText,
                                style = MaterialTheme.typography.bodySmall,
                                color = style.content,
                                lineHeight = 18.sp,
                                maxLines = Int.MAX_VALUE,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ 容器

/**
 * 裸信息 / 只读内容的容器（旧版把这些放在分组里，用普通 Surface 承载）。
 *
 * **只给只读信息、说明段落用** —— 选项行一律走 [SettingsSection] + `Settings*Item`，
 * 否则分段圆角会被打断。
 *
 * ⚠️ 这里必须 opt-in：`Shapes.largeIncreased`（20dp）带
 * `@ExperimentalMaterial3ExpressiveApi`，而 `large` / `extraLarge` 这些老槽位不带。
 * 用 20dp 是因为它是 4 档容器里"比行内块大、比卡片小"的那一档 ——
 * 改成 `shapes.large`(16dp) 会让它和行内块看不出层级。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsFieldGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.largeIncreased,
        // 只读字段组直接放在设置页底色上，走柔和静默容器色以区分可交互白卡。
        color = settingsNoteInfoContainer(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = CpSpacing.formRowHorizontal,
                vertical = CpSpacing.formRowGap,
            ),
            verticalArrangement = Arrangement.spacedBy(CpSpacing.formRowVertical - 2.dp),
            content = content,
        )
    }
}

/**
 * 表单页正文列的**唯一**宽度与内边距约束。
 *
 * 需要懒加载的页面（长列表）用它 + [LazyScrollColumn] / [SettingsLazyPage]；
 * 其余页面一律用 [SettingsPage]。
 *
 * ⚠️ `widthIn` 必须写在 `fillMaxWidth()` **之前** —— 反了就是空操作（约束已被钉死，
 * 本仓库踩过）。这条顺序就是「宽屏下设置页正文宽度跳一下」那个缺陷的根因，
 * 所以它被收进这个函数，页面不要再自己拼。
 */
fun Modifier.settingsContentWidth(): Modifier =
    widthIn(max = CpSpacing.formMaxWidth)
        .fillMaxWidth()
        .padding(horizontal = CpSpacing.formHorizontal)

/**
 * 可选覆盖 [SettingsPage] / [SettingsLazyPage] 的智能滚动位置路由键。
 * 宽屏双栏设置页会在右栏为不同子页注入独立的 key，避免多页共用外层路由键。
 */
val LocalSettingsScrollKey = compositionLocalOf<String?> { null }

/**
 * 置位时抑制本次 [SettingsPage] / [SettingsLazyPage] 的历史滚动位置恢复（例如搜索定位到某设置项时）。
 */
val LocalSettingsSuppressScrollRestore = compositionLocalOf { false }

/** 再次点击相同的搜索命中也要重新带入视口。 */
internal val LocalSettingsSearchRequest = compositionLocalOf { 0L }

/**
 * 设置页正文容器。
 *
 * 宽度统一收敛到 [CpSpacing.formMaxWidth]（720dp）、水平 [CpSpacing.formHorizontal]（16dp）、
 * 上下 [CpSpacing.formVertical]（8dp）、区块间距 [CpSpacing.formSectionGap]（12dp）、
 * 页尾 [CpSpacing.formBottomInset]（32dp）。
 *
 * ⚠️ 所有设置与表单类页面均应走这里（长列表走 [SettingsLazyPage]）以保证全应用视觉一致。
 *
 * @param pageModifier 由 scaffold 传下来的 `fillMaxSize()`/`fillMaxWidth()`
 */
@Composable
fun SettingsPage(
    pageModifier: Modifier,
    scrollRouteKey: String? = null,
    scrollSubKey: String = "",
    isContentReady: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val displayedRouteKey = LocalDisplayedRouteKey.current
    val resolvedRouteKey = scrollRouteKey
        ?: LocalSettingsScrollKey.current
        ?: displayedRouteKey?.let { "settings-page:$it" }
    val suppressRestore = LocalSettingsSuppressScrollRestore.current
    val scrollState = if (resolvedRouteKey != null && !suppressRestore) {
        rememberSmartScrollState(
            routeKey = resolvedRouteKey,
            subKey = scrollSubKey,
            isContentReady = isContentReady,
        ).scrollState
    } else {
        rememberScrollState()
    }
    ScrollColumn(
        modifier = pageModifier,
        state = scrollState,
        contentPadding = PaddingValues(
            top = CpSpacing.formVertical,
            bottom = CpSpacing.formBottomInset,
        ),
        verticalArrangement = Arrangement.spacedBy(CpSpacing.formSectionGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.settingsContentWidth(),
            verticalArrangement = Arrangement.spacedBy(CpSpacing.formSectionGap),
        ) {
            content()
        }
    }
}

/**
 * [SettingsPage] 的**懒加载**版本：宽度、页边距完全一致，只是正文由 `LazyListScope` 提供。
 *
 * 给「行数可能到几百条」的表单页用 —— 目前是音源管理（模块列表）与诊断（调用记录，
 * 上限 300 条）。这两页此前各自拼容器，于是页边距是 8dp / 20+12+48dp 混着来的，
 * 和旁边 9 个设置页对不齐。**懒加载不构成"可以另写一套边距"的理由。**
 *
 * ⚠️ 页面里**不要**再套 [SettingsPage]（会叠加两层宽度与内边距）。
 *
 * @param bottomInset 页尾留白。有 FAB 的页面要传得比 FAB 高，否则最后一行会被压住
 *   （FAB 是 56dp + 16dp 边距 ⇒ 至少 88dp）。
 * @param itemGap 相邻 item 的间距。默认取组内行距（4dp）—— 这里装的是**行**，
 *   行要靠 4dp 的细缝拼成一张分段卡片。装分组标题的页面把整个 [SettingsSection]
 *   放进一个 item 即可：标题自带 12dp 顶部间距，组间距因此是 12 + 4。
 * @param header 钉在列表上方的表头（不参与滚动）。用于「筛选条」这类需要一直可见的控件；
 *   它和列表正文受同一个宽度上限约束，不会错开。
 */
@Composable
fun SettingsLazyPage(
    pageModifier: Modifier,
    bottomInset: Dp = CpSpacing.formBottomInset,
    itemGap: Dp = CpSpacing.listRowGap,
    scrollRouteKey: String? = null,
    scrollSubKey: String = "",
    isContentReady: Boolean = true,
    itemKeys: List<String> = emptyList(),
    header: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val displayedRouteKey = LocalDisplayedRouteKey.current
    val resolvedRouteKey = scrollRouteKey
        ?: LocalSettingsScrollKey.current
        ?: displayedRouteKey?.let { "settings-page:$it" }
    val suppressRestore = LocalSettingsSuppressScrollRestore.current
    val listState = if (resolvedRouteKey != null && !suppressRestore) {
        rememberSmartLazyListState(
            routeKey = resolvedRouteKey,
            subKey = scrollSubKey,
            itemKeys = itemKeys,
            isContentReady = isContentReady,
        ).listState
    } else {
        rememberLazyListState()
    }
    Column(pageModifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (header != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = desktopScrollbarGutter),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .settingsContentWidth()
                        .padding(top = CpSpacing.formVertical),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.formSectionGap),
                    content = header,
                )
            }
            Spacer(Modifier.height(CpSpacing.formSectionGap))
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            val contentViewportWidth = (maxWidth - desktopScrollbarGutter).coerceAtLeast(0.dp)
            val extraSidePadding = ((contentViewportWidth - CpSpacing.formMaxWidth) / 2).coerceAtLeast(0.dp)
            val sidePadding = CpSpacing.formHorizontal + extraSidePadding
            LazyScrollColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(
                    start = sidePadding,
                    end = sidePadding,
                    top = if (header == null) CpSpacing.formVertical else 0.dp,
                    bottom = bottomInset,
                ),
                verticalArrangement = Arrangement.spacedBy(itemGap),
                content = content,
            )
        }
    }
}

// ============================================================ M3 Expressive 增强组件

/**
 * M3 Expressive 风格的设置项药丸微徽章。
 *
 * 用于标注「独占直通」「已激活」「默认」「VIP」等状态。
 */
@Composable
fun SettingsBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier,
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = Int.MAX_VALUE,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * M3 Expressive 风格的顶部状态摘要/概览卡片 (Hero Card)。
 *
 * 用于在设置页顶部醒目展示关键状态（如音频引擎/DAC独占状态、主题色彩预览、存储仪表等）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsHeroCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    badgeContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    containerColor: Color = cpCardSurface(),
    action: (@Composable () -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val summary = remember(title, subtitle, badgeText) {
        subtitle.split(" · ").filterNot { it.isBlank() || it == title || it == badgeText }.joinToString(" · ")
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
            val small = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f) < 300.dp
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (small) 12.dp else 16.dp),
                ) {
                    CpShapeBadge(
                        icon = icon,
                        polygon = MaterialShapes.Cookie9Sided,
                        size = if (small) 44.dp else 52.dp,
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            CpText(
                                text = title,
                                style = if (small) CpText.titleMediumEmphasized else CpText.titleLargeEmphasized,
                                color = colors.onSurface,
                                maxLines = Int.MAX_VALUE,
                            )
                            if (!badgeText.isNullOrBlank()) {
                                SettingsBadge(
                                    text = badgeText,
                                    containerColor = badgeContainerColor,
                                    contentColor = badgeContentColor,
                                )
                            }
                        }
                        if (summary.isNotBlank() && !small) {
                            CpText(
                                text = summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                maxLines = Int.MAX_VALUE,
                            )
                        }
                    }
                    if (!small) action?.invoke()
                }
                if (small) {
                    if (summary.isNotBlank()) {
                        CpText(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = Int.MAX_VALUE,
                        )
                    }
                    action?.invoke()
                }
                content?.invoke(this)
            }
        }
    }
}

/**
 * M3 Expressive 风格的设置搜索框。
 */
@Composable
fun SettingsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    height: Dp = 48.dp,
    onSubmit: () -> Unit = {},
) {
    CpSearchField(
        query = query,
        onQueryChange = onQueryChange,
        onSubmit = onSubmit,
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyLarge,
        focusRequester = focusRequester,
        height = height,
        modifier = modifier.fillMaxWidth(),
    )
}
