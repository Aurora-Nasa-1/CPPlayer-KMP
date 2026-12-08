package cp.player.app.ui.component

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalToggleButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.contentColorFor
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText
import cp.player.app.ui.navigation.LocalDisplayedRoutePage
import cp.player.app.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay

/**
 * 设置项组件的**唯一实现层**（旧版 `SettingsSection` / `Expressive*Item` 的移植 + 重构）。
 *
 * 旧版所有选项行都由同一条链路拼出来：
 * `SettingsSection`（分组标题）→ `Expressive*Item`（Click/Switch/Dropdown/Button）→
 * `LegacyListItem`（分段圆角）。
 *
 * ## 度量：全部来自 `CpSpacing`，本文件不再出现页面级裸值
 *
 * | 位置 | 值 | 令牌 |
 * |------|-----|------|
 * | 页面宽度上限 | 720dp | `CpSpacing.formMaxWidth` |
 * | 页面水平内边距 | 16dp | `CpSpacing.formHorizontal` |
 * | 页面上下内边距 | 8dp | `CpSpacing.formVertical` |
 * | 区块间距 | 12dp | `CpSpacing.formSectionGap` |
 * | 页尾留白 | 32dp | `CpSpacing.formBottomInset` |
 * | 行最小高度 | 68dp | `CpSpacing.formRowMinHeight` |
 * | 行水平内边距 | 16dp | `CpSpacing.formRowHorizontal` |
 * | 行垂直内边距 | 10dp | `CpSpacing.formRowVertical` |
 * | 行内横向间隔 | 14dp | `CpSpacing.formRowGap` |
 * | 组内行距 | 2dp | `CpSpacing.listRowGap` |
 *
 * ⚠️ **页面容器只认 [SettingsPage]（静态）与 [SettingsLazyPage]（长列表）**，
 * 不要在页面里自行拼装自定义容器，以保证所有设置页的宽度上限、页边距与区块间距一致。
 *
 * ⚠️ 组件**内部**的微调（图标与文字之间 4/6/8dp 这类）允许写裸值：它们不跨页面复用。
 * 判据是「这个值会不会在第二个页面出现」——会，就必须进 `CpSpacing`。
 *
 * ## 设计约定
 *
 * 1. **可访问性语义合并**：统一使用 `mergeDescendants`，整行作为一个可聚焦与朗读的语义单元。
 * 2. **自适应行高**：不硬性通过 `maxLines` 截断标题，由 `heightIn(min = 68.dp)` 保证最少高度并自适应多行显示。
 * 3. **统一交互状态**：明确区分开关行、单选行、点击行与只读信息的展示与交互反馈。
 *    [SettingsSegmentedItem]（选项少时别用弹层）、[SettingsTextInputItem]（别边打字边提交）、
 *    [SettingsConfirmItem]（破坏性操作要二次确认）。
 *
 * @see LegacyListItem 分段圆角的载体
 */

// ============================================================ 分组与说明

/**
 * 分组标题。
 *
 * 标题带 `heading()` 语义：设置页有 20+ 个条目，读屏用户需要能**按分组跳转**，
 * 而不是一条条划过去。
 *
 * 内边距的三个值都取令牌（`start=16 / top=12 / bottom=8`）：
 * 左边缘与行内标题、行内控件对齐（都是 16dp），上方留一个区块间距与上一组分开，
 * 下方只留页面垂直内边距 —— 标题因此**贴着**它自己的那一组，而不是悬在两组中间。
 */
@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    animateSize: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        CpText(
            text = title,
            // labelLarge 的字重规范就是 Medium(500)，原先又写了一遍 —— 与 token 同值，纯噪声。
            // 但下面的 `letterSpacing = 0.5.sp` 是**真覆盖**（labelLarge 规范是 0.1sp），保留。
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(
                    start = CpSpacing.formRowHorizontal,
                    top = CpSpacing.formSectionGap,
                    bottom = CpSpacing.formVertical,
                )
                .semantics { heading() },
            letterSpacing = 0.5.sp,
        )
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

    val style = when (emphasis) {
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

    val style = when (emphasis) {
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

/**
 * M3E 呼吸感行内辅助提示按钮。
 *
 * 避免在设置行或表单项副标题中塞入大段晦涩的技术说明，
 * 点击后弹出 M3E 样式的说明对话框，平时仅保留极弱化的帮助图标。
 */
@Composable
fun CpInlineHelp(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    var showDialog by remember { mutableStateOf(false) }

    IconButton(
        onClick = { showDialog = true },
        modifier = modifier.size(32.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(CpIconSize.inline),
        )
    }

    if (showDialog) {
        CpAlertDialog(
            onDismissRequest = { showDialog = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    CpText(title, style = MaterialTheme.typography.titleMedium)
                }
            },
            text = {
                CpText(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 22.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    CpText(cpStrings().common.close)
                }
            },
        )
    }
}

// ============================================================ 行骨架

/** 旧版 `MonetIcon`：46dp 圆形底 + 26dp 图标，用于设置首页的分类入口。 */
@Composable
fun MonetIcon(icon: ImageVector, containerColor: Color, contentColor: Color) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = Modifier.size(46.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

/**
 * 选项行的默认容器色。
 *
 * 走 [cpCardSurface]：页面底色是 `surfaceContainer`（浅色 Tone 94），
 * 卡片是 `surfaceContainerLowest`（Tone 100），两者**隔开三级**。
 * 早先卡片取 `surfaceContainerLow`（Tone 96），与当时的 `surface` 页面只差一级，
 * 分组卡片在浅色下几乎不可见（离屏取像素实测：行内与页面都是 #FBF8FF）。
 *
 * ⚠️ 不要在这里直接写角色名 —— 深浅两套层级是**反的**，分散写必然漂移，
 * 见 [cpCardSurface] 的层级表。
 */
@Composable
fun settingsRowContainer(): Color = cpCardSurface()

/**
 * 「**当前生效 / 当前选中**」的行容器色。
 *
 * 采用 M3E 标准不透明次级容器 `secondaryContainer` / `onSecondaryContainer`：
 * 浅色下不再用半透明底色透出页面灰底而破坏分组卡片的完整度，且与侧边栏、导航栏、
 * 歌曲当前播放行的选中语言完全一致，对比度有严格保证。
 */
@Composable
fun settingsRowHighlight(): Color = MaterialTheme.colorScheme.secondaryContainer

/** 与 [settingsRowHighlight] 配套的内容色：`onSecondaryContainer`。 */
@Composable
fun settingsRowHighlightContent(): Color = MaterialTheme.colorScheme.onSecondaryContainer

@Composable
private fun resolveContainer(containerColor: Color): Color =
    if (containerColor == Color.Unspecified) settingsRowContainer() else containerColor

/** 行内标题：16sp Medium/SemiBold，**不设 maxLines** —— 大字号下允许换行撑高行，而不是截断。 */
@Composable
private fun RowTitle(text: String, color: Color, fontWeight: FontWeight = FontWeight.Medium) {
    CpText(
        text = text,
        color = color,
        fontWeight = fontWeight,
        fontSize = 16.sp,
        maxLines = Int.MAX_VALUE,
    )
}

/**
 * 行内副标题：允许换行完整显示。
 *
 * 设置行的 subtitle 常是操作说明、缓存路径、音源能力或失败原因 —— 这些信息被
 * 固定行数截断后没有展开入口，触屏端也没有 hover 可救。设置页本身可滚动，
 * 让行高随内容增长比静默省略更可靠。
 */
@Composable
private fun RowSubtitle(text: String, color: Color) {
    CpText(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        fontWeight = FontWeight.Normal,
        maxLines = Int.MAX_VALUE,
    )
}

/** 行内容布局：`[leading] [title / subtitle / extra] [trailing]`。 */
/**
 * 行的内容布局：左侧图标 + 中间「标题 / 副标题」文字列 + 可选的行内控件 + 行尾控件。
 *
 * @param leadingTrailingContent 夹在**文字列与行尾控件之间**的额外控件（排序按钮这类）。
 *   刻意渲染成「文字列 `weight(1f)` → 额外控件 → 行尾开关」的横向排布，
 *   而不是把额外控件塞进文字列内部：塞进去它会落在副标题**下方**另起一行，
 *   一行来源就横跨三四行（真实翻过车，见 `LyricsSourceRowActions` 的 KDoc）。
 *   ⚠️ 额外控件必须**不给 weight**：给了它会把宽度从文字列那里抢走。
 */
@Composable
private fun SettingsRowContent(
    leadingContent: (@Composable () -> Unit)?,
    title: String,
    subtitle: String?,
    titleColor: Color,
    subtitleColor: Color,
    extra: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(
        horizontal = CpSpacing.formRowHorizontal,
        vertical = CpSpacing.formRowVertical,
    ),
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CpSpacing.formRowGap),
    ) {
        leadingContent?.invoke()
        Column(Modifier.weight(1f)) {
            RowTitle(title, titleColor)
            subtitle?.let { RowSubtitle(it, subtitleColor) }
        }
        extra?.invoke()
        trailingContent?.invoke(this)
    }
}

@Composable
private fun SettingsLeadingIcon(icon: ImageVector, tint: Color) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(CpIconSize.action),
    )
}

@Composable
fun Modifier.settingsSearchTarget(
    id: String,
    targetId: String?,
): Modifier {
    if (id != targetId) return this

    val requester = remember { BringIntoViewRequester() }
    val flash = remember(targetId) { Animatable(0f) }
    val highlightColor = MaterialTheme.colorScheme.primary
    val effectsSpec = CpMotion.effects<Float>()

    LaunchedEffect(requester, targetId) {
        delay(80)
        requester.bringIntoView()
        flash.snapTo(0.42f)
        repeat(2) {
            flash.animateTo(0f, effectsSpec)
            flash.animateTo(0.42f, effectsSpec)
        }
        flash.animateTo(0f, effectsSpec)
    }

    return this
        .bringIntoViewRequester(requester)
        .drawWithContent {
            drawContent()
            if (flash.value > 0f) {
                drawRect(highlightColor.copy(alpha = flash.value))
            }
        }
}

// ============================================================ 可点击行

/**
 * 可点击的选项行（旧版 `ExpressiveClickItem`）。
 *
 * @param index/total 分段圆角位置；同一组内必须连续且从 0 开始
 * @param selected 该行是不是「当前生效 / 当前选中」项（当前账号、当前音源、左栏选中项）。
 *   底色与内容色一起换成 [settingsRowHighlight] / [settingsRowHighlightContent] ——
 *   只换底色不换文字色会在浅色主题下掉对比度，所以这一对由组件内部一起处理，
 *   调用点不要自己传 `containerColor = primaryContainer`。
 * @param containerColor 不传则按明暗主题取 [settingsRowContainer]；传了则压过 [selected]
 * @param mergeSemantics 是否把整行合成一个语义节点。**默认 true**（读屏念一遍而不是四遍）。
 *   仅当 [trailingContent] 里放了**独立可操作**的控件（行尾的「删除」「移除」图标按钮）时
 *   传 `false` —— 合并会把子节点的点击动作并进父节点，读屏用户就再也点不到那个按钮了。
 *   这一条是本仓库 2026-10-01 统一版式时补上的：音源管理与账号页的行尾都有删除按钮。
 */
@Composable
fun SettingsClickItem(
    title: String,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    showChevron: Boolean = false,
    enabled: Boolean = true,
    selected: Boolean = false,
    mergeSemantics: Boolean = true,
    containerColor: Color = Color.Unspecified,
    supportingContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val highlight = selected && containerColor == Color.Unspecified
    val resolvedContainer = if (highlight) settingsRowHighlight() else resolveContainer(containerColor)
    val titleColor = if (highlight) settingsRowHighlightContent() else MaterialTheme.colorScheme.onSurface
    val titleFontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Medium
    val subtitleColor = if (highlight) {
        settingsRowHighlightContent().copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val leadingTint = if (highlight) {
        settingsRowHighlightContent()
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val actualTrailingContent: (@Composable RowScope.() -> Unit)? = trailingContent ?: if (showChevron) {
        {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    } else null

    LegacyListItem(
        index = index,
        total = total,
        onClick = if (enabled) onClick else null,
        emphasized = selected,
        // mergeDescendants：把「图标 / 标题 / 副标题 / 尾部图标」合成一个语义节点，
        // 读屏念一遍而不是四遍。行尾有独立按钮时由调用点关掉（见 mergeSemantics）。
        modifier = if (mergeSemantics) {
            modifier.semantics(mergeDescendants = true) {}
        } else {
            modifier
        },
        containerColor = resolvedContainer,
        leadingContent = leadingContent ?: icon?.let { img ->
            { SettingsLeadingIcon(img, leadingTint) }
        },
        headlineContent = { RowTitle(title, titleColor, titleFontWeight) },
        supportingContent = if (subtitle != null || supportingContent != null) {
            {
                subtitle?.let { RowSubtitle(it, subtitleColor) }
                supportingContent?.invoke()
            }
        } else null,
        trailingContent = actualTrailingContent,
    )
}

// ============================================================ 开关行

/**
 * 开关行（旧版 `ExpressiveSwitchItem`）：整行可点，点行即切换。
 *
 * ⚠️ **内层 `Switch` 的 `onCheckedChange` 必须是 `null`。**
 * 旧版两边都传了回调，于是同一行上有两个可聚焦目标 —— 读屏要念两遍、
 * 键盘 Tab 要停两次，而它们操作的是同一个布尔值。现在角色与状态由整行承担
 * （`toggleable` + `Role.Switch`），`Switch` 只负责画。
 *
 * 选中时拇指内嵌 `Check` —— 旧版靠它让「开」的状态在小尺寸下也能一眼看出来。
 *
 * @param leadingTrailingContent 放在**开关左边、文字右边**的额外控件（排序按钮这类）。
 *   与 [SettingsClickItem] 的 `trailingContent` 不同，这里的行尾是开关，
 *   额外控件只能挤在开关与文字之间。⚠️ 一旦传了它，整行**必须**关掉语义合并
 *   （`mergeDescendants = false`），否则子按钮的点击动作会被并进父节点，
 *   读屏用户再也点不到 —— 与 `mergeSemantics` 的那条约定是同一个道理。
 *
 *   ⚠️ **不要给里面的控件加 `weight`**：这一行里只有标题列可以吃剩余宽度，
 *   额外控件跟着抢会把长副标题挤成竖排。
 */
@Composable
fun SettingsSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    containerColor: Color = Color.Unspecified,
    leadingTrailingContent: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    // 按下时圆角从组内圆角(4dp)撑到容器圆角(20dp) —— 与 `LegacyListItem` 同源。
    // 开关行是设置页出现频率最高的一类行，之前它只有水波纹、圆角是死的；
    // 现在按下时会"长出来"，给出「我抓住了这一行」的确认。
    val pressed by interactionSource.collectIsPressedAsState()
    val shape = rememberSegmentShape(index, total, pressed = pressed && enabled)
    Surface(
        shape = shape,
        color = resolveContainer(containerColor),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = CpSpacing.formRowMinHeight)
            .cpPressScale(interactionSource, pressedScale = 0.985f)
            .clip(shape)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics(mergeDescendants = leadingTrailingContent == null) {},
    ) {
        SettingsRowContent(
            leadingContent = icon?.let { img ->
                { SettingsLeadingIcon(img, MaterialTheme.colorScheme.onSurfaceVariant) }
            },
            title = title,
            subtitle = subtitle,
            titleColor = MaterialTheme.colorScheme.onSurface,
            subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant,
            // 额外控件排在开关**之前**：开关是这一行的主控件，位置必须稳定 ——
            // 若随着排序按钮的有无左右浮动，同一页里各行的开关就参差不齐了。
            extra = leadingTrailingContent,
            trailingContent = {
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    thumbContent = if (checked) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    } else null,
                )
            },
        )
    }
}

// ============================================================ 分段控件

/**
 * 2–4 项的选项行：**就地可见、一次点击**即可切换。
 *
 * 旧版这类设置走的是「下拉行 → 底部弹层 → 选一项」：看当前值要点开，改一次要点三次。
 * 选项少的时候这是纯浪费。选项多（≥5）或文案长的时候仍然用 [SettingsDropdownItem]。
 *
 * 语义上是一个 `selectableGroup`，每项 `Role.RadioButton` —— 读屏会念
 * 「选项组，较高，已选中」。
 */
@Composable
fun SettingsSegmentedItem(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    containerColor: Color = Color.Unspecified,
) {
    SettingsOptionBlockItem(
        title = title,
        index = index,
        total = total,
        modifier = modifier,
        subtitle = subtitle,
        icon = icon,
        containerColor = containerColor,
    ) {
        SegmentedControl(
            options = options,
            selectedIndex = selectedIndex,
            enabled = enabled,
            onSelect = onSelect,
        )
    }
}

/**
 * 多选切换选项（对应 [SettingsMultiToggleItem]）。
 */
data class SettingsToggleOption(
    val label: String,
    val checked: Boolean,
    val onCheckedChange: (Boolean) -> Unit,
)

/**
 * 2–3 项多选切换行（标题在上、等宽 Expressive 切换按钮在下）。
 *
 * 用于可独立开关多个目标的设置项（如「播放器取色范围：迷你播放器 / 大播放器」），
 * 避免硬塞进四选一分段条导致窄屏文字被截断。
 */
@Composable
fun SettingsMultiToggleItem(
    title: String,
    options: List<SettingsToggleOption>,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    containerColor: Color = Color.Unspecified,
) {
    SettingsOptionBlockItem(
        title = title,
        index = index,
        total = total,
        modifier = modifier,
        subtitle = subtitle,
        icon = icon,
        containerColor = containerColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                CpToggleChip(
                    checked = option.checked,
                    onCheckedChange = option.onCheckedChange,
                    label = option.label,
                    icon = if (option.checked) Icons.Filled.Check else null,
                    enabled = enabled,
                    containerColor = cpNestedSurface(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun SettingsOptionBlockItem(
    title: String,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    containerColor: Color = Color.Unspecified,
    controlContent: @Composable () -> Unit,
) {
    Surface(
        shape = legacySegmentShape(index, total),
        color = resolveContainer(containerColor),
        modifier = modifier.fillMaxWidth().heightIn(min = CpSpacing.formRowMinHeight),
    ) {
        // 分段 / 切换控件**独占一整行**（标题在上、控件在下），而不是挤在标题右侧。
        //
        // ⚠️ 曾经把它塞进 [SettingsRowContent] 的 `extra` 槽（与标题同一行）：
        // 分段条自身是 `fillMaxWidth`，而 `extra` 又不给 `weight`，
        // 于是它把整行宽度全抢走，标题列被压到只剩一个字符宽 ——
        // 「主题模式」竖排成「主/题/模/式」、「取色来源」截成「取色…」。
        // 出图实测确认（`SettingsI18nPreviewTest` 的 appearance 页，中英宽窄四张全中）。
        // 分段条需要按等分权重铺开（每项 `weight(1f)`），本就没有「与标题共享一行」的余量，
        // 因此布局上必须让它另起一行 —— 与 [SettingsSliderItem] 同构。
        Column(
            modifier = Modifier.padding(
                horizontal = CpSpacing.formRowHorizontal,
                vertical = CpSpacing.formRowVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CpSpacing.formRowGap),
            ) {
                icon?.let { img ->
                    SettingsLeadingIcon(img, MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    RowTitle(title, MaterialTheme.colorScheme.onSurface)
                    subtitle?.let { RowSubtitle(it, MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            controlContent()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { optionIndex, label ->
            val selected = optionIndex == selectedIndex
            ToggleButton(
                checked = selected,
                onCheckedChange = { onSelect(optionIndex) },
                enabled = enabled,
                shapes = when (optionIndex) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = FilledTonalToggleButtonDefaults.colors(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton },
            ) {
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

// ============================================================ 滑杆行

/**
 * 连续取值的滑杆行：标题 + 副标题 + 行内滑杆，右上角可带当前值标签。
 *
 * ### 提交节奏：**拖动只改显示，松手才提交**
 *
 * 滑杆一秒能产生几十个中间值。调用方把「写盘」放进 [onValueChangeFinished]，
 * 「改显示」放进 [onValueChange]（本组件只负责把拖动回调转发出去，不内部缓存状态）。
 * 理由与 [SettingsTextInputItem] 相同：桌面端设置存储每次写入都是**全量文件回写**，
 * 边拖边写会把 IO 打爆，而且中间值大多是用户没打算要的值。
 *
 * @param value 当前显示值（外部状态）。拖动中调用 [onValueChange]，由调用方更新它
 * @param steps 滑轨上的离散档数（不含两端）；0 表示连续。想按 5 一格取 0–100 就传 19
 * @param valueLabel 右上角的当前值标签（如「100」或「100 · 最大」），null 则不显示
 */
@Composable
fun SettingsSliderItem(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: (() -> Unit)? = null,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    subtitle: String? = null,
    valueLabel: String? = null,
    enabled: Boolean = true,
    containerColor: Color = Color.Unspecified,
) {
    Surface(
        shape = legacySegmentShape(index, total),
        color = resolveContainer(containerColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = CpSpacing.formRowHorizontal,
                // 滑杆行是「标题 + 副标题 + 滑轨」三段，比普通行高一档，
                // 垂直内边距与 [SettingsTextInputItem] 同样放宽到 12dp。
                vertical = 12.dp,
            ),
        ) {
            SettingsRowContent(
                leadingContent = null,
                title = title,
                subtitle = subtitle,
                titleColor = MaterialTheme.colorScheme.onSurface,
                subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant,
                contentPadding = PaddingValues(0.dp),
                trailingContent = valueLabel?.let { label -> {
                    CpText(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                } },
            )
            Slider(
                value = value.coerceIn(valueRange.start, valueRange.endInclusive),
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = valueRange,
                steps = steps,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 2.dp),
            )
        }
    }
}

// ============================================================ 下拉行

/**
 * 下拉行（旧版 `ExpressiveDropdownItem`）：右侧 `ArrowDropDown`，点行弹出单选底部弹层。
 *
 * 适用于**选项 ≥5 或文案较长**的场景；选项少的时候请用 [SettingsSegmentedItem]。
 *
 * 与旧版的差异：尾部图标不再是「无语义的装饰」—— 整行经 [SettingsClickItem] 带上
 * 合并语义，弹层里的选项是 `selectableGroup` + `Role.RadioButton`。
 */
@Composable
fun SettingsDropdownItem(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    containerColor: Color = Color.Unspecified,
) {
    var showSheet by remember { mutableStateOf(false) }
    val currentSubtitle = subtitle ?: options.getOrNull(selectedIndex)

    SettingsClickItem(
        title = title,
        subtitle = currentSubtitle,
        icon = icon,
        index = index,
        total = total,
        enabled = enabled,
        containerColor = containerColor,
        modifier = modifier,
        onClick = { showSheet = true },
        trailingContent = {
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )

    if (showSheet) {
        LegacyModalBottomSheet(onDismissRequest = { showSheet = false }) {
            CpText(
                text = title,
                // 弹层标题要压过下面的选项，所以取 Emphasized 档而不是裸 titleLarge
                // （titleLarge 规范是 Regular(400)，直接用会显得"标题没立住"）。
                style = CpText.titleLargeEmphasized,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier.padding(horizontal = 16.dp).selectableGroup(),
            ) {
                options.forEachIndexed { optionIndex, option ->
                    val isSelected = optionIndex == selectedIndex
                    val interactionSource = remember { MutableInteractionSource() }
                    val optionShape = MaterialTheme.shapes.large
                    Surface(
                        shape = optionShape,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            Color.Transparent
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .cpPressScale(interactionSource, pressedScale = 0.985f)
                            .clip(optionShape)
                            .selectable(
                                selected = isSelected,
                                interactionSource = interactionSource,
                                indication = LocalIndication.current,
                                role = Role.RadioButton,
                                onClick = {
                                    onSelect(optionIndex)
                                    showSheet = false
                                },
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                                colors = androidx.compose.material3.RadioButtonDefaults.colors(
                                    selectedColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                            Spacer(Modifier.width(16.dp))
                            CpText(
                                option,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ============================================================ 文本输入行

/**
 * 文本输入行：**草稿 → 校验 → 显式提交**。
 *
 * ### 为什么不能边打字边提交
 *
 * 旧版端口框是 `input.toIntOrNull()?.let(AppModel::setLocalServerStreamPort)` ——
 * 输入 `8080` 的过程中会依次提交 `8 / 80 / 808 / 8080`，每一次都触发
 * **全量文件回写 + 服务器重绑**。这不是风格问题，是缺陷：中间值全是用户没打算用的值，
 * 而且服务器会被反复重启。
 *
 * 现在编辑只改草稿；「应用」按钮在 [validate] 通过时才可用；
 * 未提交时行内显示「未保存」徽标（`liveRegion`，读屏也会播报）。
 *
 * @param value 已持久化的当前值；它变化时会重置草稿（外部重置 / 恢复默认也能跟上）
 * @param validate 返回 `null` 表示合法，否则返回给用户看的错误说明
 */
@Composable
fun SettingsTextInputItem(
    title: String,
    value: String,
    onCommit: (String) -> Unit,
    validate: (String) -> String?,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    obscureText: Boolean = false,
    enabled: Boolean = true,
    containerColor: Color = Color.Unspecified,
) {
    // key = value：外部改了持久值时草稿跟着走，避免显示陈旧值。
    var draft by remember(value) { mutableStateOf(value) }
    val error = validate(draft)
    val dirty = draft != value
    val strings = cpStrings()

    Surface(
        shape = legacySegmentShape(index, total),
        color = resolveContainer(containerColor),
        modifier = modifier.fillMaxWidth().heightIn(min = CpSpacing.formRowMinHeight),
    ) {
        Column(
            // 12dp = `formRowVertical`(10) + 2：这一行是「标题 + 副标题 + 输入框」三段，
            // 比普通行高一档，垂直内边距跟着放宽一点，否则输入框会贴着行底。
            modifier = Modifier.padding(
                horizontal = CpSpacing.formRowHorizontal,
                vertical = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RowTitle(title, MaterialTheme.colorScheme.onSurface)
            subtitle?.let { RowSubtitle(it, MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    enabled = enabled,
                    singleLine = true,
                    isError = error != null,
                    placeholder = placeholder?.let { hint -> { CpText(hint) } },
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    supportingText = error?.let { msg -> { CpText(msg) } },
                    visualTransformation = if (obscureText) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    modifier = Modifier.weight(1f),
                )
                if (dirty) {
                    FilledTonalButton(
                        onClick = { onCommit(draft) },
                        enabled = enabled && error == null,
                    ) {
                        CpText(strings.common.apply)
                    }
                }
            }
            if (dirty) {
                CpText(
                    text = if (error != null) strings.common.unsavedBlocked else strings.common.unsavedHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

// ============================================================ 动作行

/**
 * 整行按钮（旧版 `ExpressiveButtonItem`）：破坏性操作铺 `errorContainer`，
 * 主操作铺 `primaryContainer`，普通操作保持行容器色。
 */
@Composable
fun SettingsButtonItem(
    text: String,
    onClick: () -> Unit,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    enabled: Boolean = true,
) {
    val finalContainer = if (containerColor == Color.Unspecified) settingsRowContainer() else containerColor
    val finalContent = when {
        contentColor != Color.Unspecified -> contentColor
        containerColor == Color.Unspecified -> MaterialTheme.colorScheme.onSurface
        else -> contentColorFor(finalContainer).takeIf { it != Color.Unspecified } ?: MaterialTheme.colorScheme.onSurface
    }
    val subtitleColor = if (contentColor == Color.Unspecified && containerColor == Color.Unspecified) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        finalContent
    }
    LegacyListItem(
        index = index,
        total = total,
        onClick = if (enabled) onClick else null,
        modifier = modifier.semantics(mergeDescendants = true) {},
        containerColor = finalContainer,
        leadingContent = icon?.let { img -> { SettingsLeadingIcon(img, finalContent) } },
        headlineContent = { RowTitle(text, finalContent) },
        supportingContent = subtitle?.let { sub -> { RowSubtitle(sub, subtitleColor) } },
    )
}

/**
 * 需要二次确认的动作行。
 *
 * 旧版「重新生成访问令牌」是**一键即生效**的：一次误触就让所有已连接设备立刻失效，
 * 而且没有任何提示。破坏性操作必须先说清后果、再让用户确认。
 *
 * @param destructive 是否用 `errorContainer` 呈现（不可逆操作）
 * @param confirmLabel / dismissLabel 传 `null` = 用当前语言的通用词（「确认」/「取消」）。
 *   刻意不给中文默认值：`null` 才能在**渲染那一刻**读到语言，写死的话
 *   英文界面的每个确认框都会弹出中文按钮。
 */
@Composable
fun SettingsConfirmItem(
    title: String,
    confirmTitle: String,
    confirmMessage: String,
    onConfirm: () -> Unit,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    confirmLabel: String? = null,
    dismissLabel: String? = null,
    icon: ImageVector? = null,
    destructive: Boolean = true,
    enabled: Boolean = true,
) {
    var showDialog by remember { mutableStateOf(false) }
    val strings = cpStrings()

    if (destructive) {
        SettingsButtonItem(
            text = title,
            subtitle = subtitle,
            icon = icon,
            index = index,
            total = total,
            modifier = modifier,
            enabled = enabled,
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            onClick = { showDialog = true },
        )
    } else {
        SettingsClickItem(
            title = title,
            subtitle = subtitle,
            icon = icon,
            index = index,
            total = total,
            modifier = modifier,
            enabled = enabled,
            onClick = { showDialog = true },
        )
    }

    if (showDialog) {
        CpAlertDialog(
            onDismissRequest = { showDialog = false },
            title = { CpText(confirmTitle) },
            // 确认框正文经常是「删多少 / 迁到哪个目录 / 会发生什么」这类**必须读完才能
            // 决定按不按**的信息，而 CpText 默认 maxLines = 1 会把第二行起全部吃掉。
            // 这里显式放开；对话框宽度有限，原文自己换行即可。
            text = { CpText(confirmMessage, maxLines = Int.MAX_VALUE) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                        onConfirm()
                    },
                ) {
                    CpText(
                        text = confirmLabel ?: strings.common.confirm,
                        color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    CpText(dismissLabel ?: strings.common.dismiss)
                }
            },
        )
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
    val displayedPage = LocalDisplayedRoutePage.current
    val resolvedRouteKey = scrollRouteKey
        ?: LocalSettingsScrollKey.current
        ?: displayedPage?.let { "settings-page:${it::class.simpleName ?: "unknown"}" }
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
    val displayedPage = LocalDisplayedRoutePage.current
    val resolvedRouteKey = scrollRouteKey
        ?: LocalSettingsScrollKey.current
        ?: displayedPage?.let { "settings-page:${it::class.simpleName ?: "unknown"}" }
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
    containerColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = if (LocalIsDarkTheme.current) 0.18f else 0.10f),
    contentColor: Color = MaterialTheme.colorScheme.primary,
) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier,
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * M3 Expressive 风格的顶部状态摘要/概览卡片 (Hero Card)。
 *
 * 用于在设置页顶部醒目展示关键状态（如音频引擎/DAC独占状态、主题色彩预览、存储仪表等）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    Surface(
        shape = MaterialTheme.shapes.largeIncreased,
        color = containerColor,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CpText(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (badgeText != null) {
                            SettingsBadge(
                                text = badgeText,
                                containerColor = badgeContainerColor,
                                contentColor = badgeContentColor,
                            )
                        }
                    }
                    CpText(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                action?.invoke()
            }
            content?.invoke(this)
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
) {
    CpSearchField(
        query = query,
        onQueryChange = onQueryChange,
        onSubmit = {},
        placeholder = placeholder,
        textStyle = MaterialTheme.typography.bodyMedium,
        focusRequester = focusRequester,
        height = 48.dp,
        modifier = modifier.fillMaxWidth(),
    )
}
