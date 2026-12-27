package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalToggleButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText
import cp.player.app.ui.theme.LocalAppFontFamilies
import cp.player.app.ui.theme.LocalSmoothCornersEnabled
import cp.player.app.ui.theme.buildAppStyledText
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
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

// 分组、说明与页面容器见 SettingsContainers.kt

// ============================================================ 行骨架

/** AOSP 16 M3E 设置分类图标徽章：42dp 全圆色调底 + 22dp 图标，用于设置首页分类入口。 */
@Composable
fun MonetIcon(icon: ImageVector, containerColor: Color, contentColor: Color) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = Modifier.size(42.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp),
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
        style = MaterialTheme.typography.titleMedium,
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
private fun RowSubtitle(text: String, color: Color, maxLines: Int = Int.MAX_VALUE) {
    CpText(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        fontWeight = FontWeight.Normal,
        maxLines = maxLines,
    )
}

/** 窄列优先确保标题与开关可读，说明与额外动作可转到下一行。 */
@Composable
private fun SettingsRowContent(
    leadingContent: (@Composable () -> Unit)?,
    title: String,
    subtitle: String?,
    titleColor: Color,
    subtitleColor: Color,
    extra: (@Composable () -> Unit)? = null,
    isSwitch: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(
        horizontal = CpSpacing.formRowHorizontal,
        vertical = CpSpacing.formRowVertical,
    ),
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(contentPadding)) {
        val room = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val stack = room < if (extra != null) 348.dp else 226.dp
        if (stack) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    leadingContent?.invoke()
                    Box(Modifier.weight(1f)) { RowTitle(title, titleColor) }
                    if (isSwitch) trailingContent?.invoke(this)
                }
                subtitle?.let { RowSubtitle(it, subtitleColor) }
                if (extra != null || !isSwitch && trailingContent != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        extra?.invoke()
                        if (!isSwitch) trailingContent?.invoke(this)
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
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

    LaunchedEffect(requester, targetId, LocalSettingsSearchRequest.current) {
        delay(80)
        requester.bringIntoView()
        flash.snapTo(1f)
        delay(300)
        flash.animateTo(0f, effectsSpec)
    }
    return this
        .bringIntoViewRequester(requester)
        .drawWithContent {
            drawContent()
            if (flash.value > 0f) {
                val radius = CornerRadius(12.dp.toPx())
                drawRoundRect(highlightColor.copy(alpha = flash.value * 0.12f), cornerRadius = radius)
                drawRoundRect(
                    color = highlightColor.copy(alpha = flash.value),
                    cornerRadius = radius,
                    style = Stroke(width = 2.dp.toPx()),
                )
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
 * @param subtitleMaxLines 副标题最多行数。默认不限行（子屏说明需完整显示）；
 *   设置首页分类传 2，详情说明默认完整呈现。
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
    subtitleMaxLines: Int = Int.MAX_VALUE,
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
                tint = if (highlight) settingsRowHighlightContent() else MaterialTheme.colorScheme.onSurfaceVariant,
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
        modifier = modifier.semantics(mergeDescendants = mergeSemantics) {
            if (selected) this.selected = true
            if (!enabled) disabled()
        },
        containerColor = resolvedContainer,
        leadingContent = leadingContent ?: icon?.let { img ->
            { SettingsLeadingIcon(img, leadingTint) }
        },
        headlineContent = { RowTitle(title, titleColor, titleFontWeight) },
        supportingContent = if (subtitle != null || supportingContent != null) {
            {
                subtitle?.let { RowSubtitle(it, subtitleColor, subtitleMaxLines) }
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
    /** 开关选中态轨道色；`Unspecified` 沿用默认配色。 */
    checkedTrackColor: Color = Color.Unspecified,
    /** 开关选中态拇指色；`Unspecified` 沿用默认配色（拇指上的对勾/叉图标仍走拇指内容色）。 */
    checkedThumbColor: Color = Color.Unspecified,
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
            // 开关始终靠右，窄屏下额外控件另起一行。
            extra = leadingTrailingContent,
            isSwitch = true,
            trailingContent = {
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = checkedTrackColor.takeIf { it != Color.Unspecified }
                            ?: SwitchDefaults.colors().checkedTrackColor,
                        checkedThumbColor = checkedThumbColor.takeIf { it != Color.Unspecified }
                            ?: SwitchDefaults.colors().checkedThumbColor,
                    ),
                    thumbContent = {
                        Icon(
                            imageVector = if (checked) Icons.Filled.Check else Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    },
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
        SettingsChoiceGroup(
            labels = options,
            checked = { it == selectedIndex },
            multiple = false,
            enabled = enabled,
            onChange = { selected, _ -> onSelect(selected) },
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
 * 多选切换行。空间足够时等宽排列，长标签或大字号改用按行排列的复选框。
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
        SettingsChoiceGroup(
            labels = options.map { it.label },
            checked = { options[it].checked },
            multiple = true,
            enabled = enabled,
            onChange = { index, checked -> options[index].onCheckedChange(checked) },
        )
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
        shape = legacySegmentShape(index, total, smooth = cp.player.app.ui.theme.LocalSmoothCornersEnabled.current),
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

/** 按实际标签字宽判断连体按键是否容得下，包含最小触控区和多选状态的勾选图标。 */
internal fun settingsChoicesFit(width: Dp, count: Int, widest: Dp, multiple: Boolean): Boolean {
    if (count <= 0) return false
    val gap = if (multiple) 8.dp else 2.dp
    val itemWidth = maxOf(CpSpacing.touchTarget, widest + if (multiple) 64.dp else 20.dp)
    return width >= itemWidth * count + gap * (count - 1)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsChoiceGroup(
    labels: List<String>,
    checked: (Int) -> Boolean,
    multiple: Boolean,
    enabled: Boolean,
    onChange: (Int, Boolean) -> Unit,
) {
    if (labels.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val families = LocalAppFontFamilies.current
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val widest = remember(labels, style, families, measurer) {
        labels.maxOf { label ->
            measurer.measure(
                text = buildAppStyledText(label, families),
                style = style,
                maxLines = 1,
                softWrap = false,
            ).size.width
        }
    }
    val group = if (multiple) Modifier else Modifier.selectableGroup()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        val widestDp = with(LocalDensity.current) { widest.toDp() }
        if (settingsChoicesFit(maxWidth, labels.size, widestDp, multiple)) {
            Row(
                modifier = Modifier.fillMaxWidth().then(group),
                horizontalArrangement = Arrangement.spacedBy(
                    if (multiple) 8.dp else ButtonGroupDefaults.ConnectedSpaceBetween,
                ),
            ) {
                labels.forEachIndexed { index, label ->
                    val active = checked(index)
                    if (multiple) {
                        CpToggleChip(
                            checked = active,
                            onCheckedChange = { onChange(index, it) },
                            label = label,
                            icon = if (active) Icons.Filled.Check else null,
                            enabled = enabled,
                            containerColor = cpNestedSurface(),
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        ToggleButton(
                            checked = active,
                            onCheckedChange = { onChange(index, true) },
                            enabled = enabled,
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            colors = FilledTonalToggleButtonDefaults.colors(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                            modifier = Modifier.weight(1f).semantics {
                                role = Role.RadioButton
                                selected = active
                            },
                        ) {
                            CpText(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().then(group),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                labels.forEachIndexed { index, label ->
                    val active = checked(index)
                    val colors = MaterialTheme.colorScheme
                    val choice = if (multiple) {
                        Modifier.toggleable(active, enabled = enabled, role = Role.Checkbox) { onChange(index, it) }
                    } else {
                        Modifier.selectable(active, enabled = enabled, role = Role.RadioButton) { onChange(index, true) }
                    }
                    val shape = legacySegmentShape(index, labels.size, smooth = LocalSmoothCornersEnabled.current)
                    Surface(
                        shape = shape,
                        color = if (active) colors.secondaryContainer else cpNestedSurface(),
                        modifier = Modifier.fillMaxWidth().clip(shape).then(choice),
                    ) {
                        Row(
                            modifier = Modifier.heightIn(min = CpSpacing.touchTarget)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (multiple) {
                                Checkbox(checked = active, enabled = enabled, onCheckedChange = null)
                            } else {
                                RadioButton(selected = active, enabled = enabled, onClick = null)
                            }
                            CpText(
                                text = label,
                                style = if (active) CpText.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                                color = when {
                                    !enabled -> colors.onSurface.copy(alpha = 0.38f)
                                    active -> colors.onSecondaryContainer
                                    else -> colors.onSurface
                                },
                                maxLines = Int.MAX_VALUE,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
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
@OptIn(ExperimentalMaterial3Api::class)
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
    var dragging by remember { mutableStateOf(false) }
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val badgeBg by androidx.compose.animation.animateColorAsState(
        targetValue = if (dragging) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
        animationSpec = CpMotion.effectsFast(),
        label = "settingsSliderBadgeBg",
    )
    val badgeInk by androidx.compose.animation.animateColorAsState(
        targetValue = if (dragging) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        animationSpec = CpMotion.effectsFast(),
        label = "settingsSliderBadgeInk",
    )
    Surface(
        shape = legacySegmentShape(index, total, smooth = cp.player.app.ui.theme.LocalSmoothCornersEnabled.current),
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
                    Surface(
                        shape = CircleShape,
                        color = badgeBg,
                        contentColor = badgeInk,
                    ) {
                        CpText(
                            text = label,
                            style = cp.player.app.ui.theme.CpTypography.timecode(MaterialTheme.typography.labelMedium),
                            fontWeight = FontWeight.SemiBold,
                            color = badgeInk,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                } },
            )
            Slider(
                value = clamped,
                onValueChange = {
                    dragging = true
                    onValueChange(it)
                },
                onValueChangeFinished = {
                    dragging = false
                    onValueChangeFinished?.invoke()
                },
                valueRange = valueRange,
                steps = steps,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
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
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                CpText(
                    text = title,
                    // 弹层标题要压过下面的选项，所以取 Emphasized 档而不是裸 titleLarge
                    // （titleLarge 规范是 Regular(400)，直接用会显得"标题没立住"）。
                    style = CpText.titleLargeEmphasized,
                    maxLines = Int.MAX_VALUE,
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
                                    maxLines = Int.MAX_VALUE,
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
        shape = legacySegmentShape(index, total, smooth = cp.player.app.ui.theme.LocalSmoothCornersEnabled.current),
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
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                val stack = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f) < 340.dp
                val field: @Composable (Modifier) -> Unit = { bounds ->
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        enabled = enabled,
                        singleLine = true,
                        isError = error != null,
                        placeholder = placeholder?.let { hint -> { CpText(hint) } },
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                        supportingText = error?.let { msg -> { CpText(msg, maxLines = Int.MAX_VALUE) } },
                        visualTransformation = if (obscureText) PasswordVisualTransformation() else VisualTransformation.None,
                        modifier = bounds,
                    )
                }
                val apply: @Composable () -> Unit = {
                    if (dirty) {
                        FilledTonalButton(
                            onClick = { onCommit(draft) },
                            enabled = enabled && error == null,
                        ) {
                            CpText(strings.common.apply)
                        }
                    }
                }
                if (stack) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        field(Modifier.fillMaxWidth())
                        apply()
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        field(Modifier.weight(1f))
                        apply()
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
                    maxLines = Int.MAX_VALUE,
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
