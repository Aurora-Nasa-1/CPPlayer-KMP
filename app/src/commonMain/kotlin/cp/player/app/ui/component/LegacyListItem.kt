package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface

/** 分组列表的**外**圆角：分组首/末行朝外的那两个角，也是按下时整行撑到的目标值（对齐 M3E 24dp）。 */
private val SegmentOuterRadius = 24.dp

/** 分组列表的**强调/播放中**胶囊圆角：激活态整行直接形变为全圆胶囊。 */
private val EmphasizedPillRadius = 34.dp

/** 分组列表的**内**圆角：组内行朝里的角、以及中间行的全部四角。 */
private val SegmentInnerRadius = 4.dp

/**
 * Pure UI counterpart of the segmented list rows used by the Android app.
 *
 * 按下时**圆角会变形**：组内行静止时是 4dp 的细圆角（与邻行拼成一张分段卡片），
 * 按下瞬间四角一起撑到 20dp —— 于是"我抓住了这一行"除了水波纹之外还有一个
 * 明确的形状信号。做法借鉴 Kazumi 的 `SplitListRow`
 * （`reference/Kazumi/lib/bean/widget/split_list_row.dart`，那边是 4dp → 24dp）。
 *
 * 形状变形是 M3 Expressive 区别于 M3 的核心表达手段（`ToggleButton` 的选中态同理），
 * 而**成本极低**：只多一条 `animateFloatAsState`，不需要改任何布局。
 *
 * ⚠️ 用 `CpMotion.spatial()` 而不是手写 spring：圆角属 spatial（可回弹）。
 * 颜色/透明度才是 effects（不可回弹），两者混用会"看着不对"。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LegacyListItem(
    index: Int,
    total: Int,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    containerColor: Color = cpCardSurface(),
    shape: Shape? = null,
    emphasized: Boolean = false,
    swiping: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null,
    headlineContent: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onModifiedClick: ((ctrlOrMeta: Boolean, shift: Boolean) -> Unit)? = null,
    showFocusBorder: Boolean = false,
    /** 行内容内边距；null 时默认横 16dp、纵 10dp（未选中行保持不变）。 */
    contentPadding: PaddingValues? = null,
) {
    val resolvedContentPadding = contentPadding ?: PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    val press = rememberPressedScale()
    val pressed by press.first.collectIsPressedAsState()
    val hasAction = onClick != null || onModifiedClick != null
    // 只在真的可点或焦点态时才做形状变形
    val segmentShape = rememberSegmentShape(
        index = index,
        total = total,
        pressed = pressed && hasAction,
        emphasized = emphasized,
        swiping = swiping,
    )
    val resolvedShape = shape ?: segmentShape
    val focusBorder = if (showFocusBorder) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
    } else {
        null
    }
    val liquidGlass = LocalLiquidGlassEnabled.current && containerColor != Color.Transparent
    val glassModifier = if (liquidGlass) {
        Modifier.cpLiquidGlass(
            preset = LiquidGlassPreset.Card,
            shape = resolvedShape,
            tintColor = containerColor,
        )
    } else {
        Modifier
    }
    val resolvedColor = if (liquidGlass) Color.Transparent else containerColor
    val resolvedBorder = focusBorder ?: if (liquidGlass) rememberLiquidGlassBorder(LiquidGlassPreset.Card) else null

    // Surface 自带 onClick 不支持长按/双击，需要时改用 combinedClickable
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(resolvedContentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            leadingContent?.invoke()
            Column(Modifier.weight(1f)) {
                headlineContent()
                supportingContent?.invoke()
            }
            trailingContent?.invoke(this)
        }
    }
    if (onLongClick != null || onDoubleClick != null || onModifiedClick != null) {
        var lastCtrlOrMeta by remember { mutableStateOf(false) }
        var lastShift by remember { mutableStateOf(false) }
        val modifierCapture = if (onModifiedClick != null) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press && event.buttons.isPrimaryPressed) {
                            lastCtrlOrMeta = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
                            lastShift = event.keyboardModifiers.isShiftPressed
                        }
                    }
                }
            }
        } else {
            Modifier
        }
        Surface(
            modifier = modifier.fillMaxWidth()
                .then(glassModifier)
                .then(if (hasAction) press.second else Modifier)
                .then(modifierCapture)
                .clip(resolvedShape)
                .combinedClickable(
                    interactionSource = press.first,
                    indication = LocalIndication.current,
                    onClick = {
                        if (onModifiedClick != null) onModifiedClick(lastCtrlOrMeta, lastShift)
                        else onClick?.invoke()
                    },
                    onDoubleClick = onDoubleClick,
                    onLongClick = onLongClick,
                ),
            shape = resolvedShape,
            color = resolvedColor,
            border = resolvedBorder,
            content = content,
        )
    } else {
        Surface(
            onClick = onClick ?: {},
            enabled = onClick != null,
            interactionSource = press.first,
            modifier = modifier.fillMaxWidth().then(glassModifier).then(if (onClick != null) press.second else Modifier),
            shape = resolvedShape,
            color = resolvedColor,
            border = resolvedBorder,
            content = content,
        )
    }
}

/**
 * 静止态的分段圆角（**静态**，不随按压变化）。
 *
 * 需要"按下变形"时用 [rememberSegmentShape]；这个函数保留给**没有按压态**的
 * 调用点（例如 SettingsKit 里由外层 `Switch` 承担交互的行）。
 */
fun legacySegmentShape(
    index: Int,
    total: Int,
    smooth: Boolean = false,
): Shape {
    val c = segmentCorners(index, total)
    return cp.player.app.ui.theme.cpCornerShape(c[0], c[1], c[2], c[3], smooth = smooth)
}

/**
 * 网格版分段圆角：把 2×3 磁贴拼成一张 M3E list。
 *
 * 只有整组最外圈的四个角取 [SegmentOuterRadius]，其余相邻边角都收成
 * [SegmentInnerRadius] —— 与 [legacySegmentShape] 的纵向分段同一套读数。
 *
 * @param row 当前行（0 起）
 * @param rowCount 总行数
 * @param column 当前列（0 起）
 * @param rowSize 当前行实际磁贴数（末行可能不满）
 */
fun legacySegmentGridShape(
    row: Int,
    rowCount: Int,
    column: Int,
    rowSize: Int,
    smooth: Boolean = false,
): Shape {
    val top = row == 0
    val bottom = row == rowCount - 1
    val start = column == 0
    val end = column == rowSize - 1
    return cp.player.app.ui.theme.cpCornerShape(
        topStart = if (top && start) SegmentOuterRadius else SegmentInnerRadius,
        topEnd = if (top && end) SegmentOuterRadius else SegmentInnerRadius,
        bottomEnd = if (bottom && end) SegmentOuterRadius else SegmentInnerRadius,
        bottomStart = if (bottom && start) SegmentOuterRadius else SegmentInnerRadius,
        smooth = smooth,
    )
}

/**
 * 会随按压或焦点高亮**变形**的分段圆角。
 *
 * 实现是"四角分别向目标圆角插值"，用**一条** `animateFloatAsState`
 * 驱动（而不是四个 `animateDpAsState`）—— 四角共用同一个进度值，变形过程才不会
 * 出现四个角各走各的节奏。
 *
 * ⚠️ 不可点的行不要传 `pressed = true`：那会做出"能点"的假象。
 *
 * 调用方若要让圆角与颜色**同拍同步**（同一进度同时驱动），不要用本函数的默认
 * `spatial()` 进度，改用 [segmentShapeAt] 并传入自己的 morph（见 `CpContextMenu`）。
 */
@Composable
fun rememberSegmentShape(
    index: Int,
    total: Int,
    pressed: Boolean,
    emphasized: Boolean = false,
    swiping: Boolean = false,
): Shape {
    val targetRadius = if (emphasized) EmphasizedPillRadius else SegmentOuterRadius
    val smooth = cp.player.app.ui.theme.LocalSmoothCornersEnabled.current
    val latchedPress = rememberPressLatch(pressed, holdMillis = 120L)
    val morph by animateFloatAsState(
        targetValue = if (latchedPress || emphasized || swiping) 1f else 0f,
        animationSpec = CpMotion.spatial(),
        label = "segmentShapeMorph",
    )
    return segmentShapeAt(index, total, morph, targetOuterRadius = targetRadius, smooth = smooth)
}

/**
 * 按给定进度（0f..1f）插值出的分段圆角。
 *
 * 供需要「颜色与圆角共用同一动画进度」的调用点使用（如 `CpContextMenu` 的桌面行）：
 * 调用方自己 `animateFloatAsState` 一次，同时喂颜色 lerp 与这里，两个动画从源头同拍，
 * 不再依赖两条独立 spec 的时长恰好接近。
 *
 * @param outerRadius 分组外圈的目标圆角，默认本文件分段行全局值 24dp。
 * 桌面菜单等嵌在面板里的调用点须传更小的外圈（见 `CpContextMenu`）：面板圆角是固定槽位，
 * 内层必须按同心公式 反推（`内 = 面板圆角 − 内边距`），不能直接套全局 24dp。
 */
fun segmentShapeAt(
    index: Int,
    total: Int,
    morph: Float,
    outerRadius: Dp = SegmentOuterRadius,
    targetOuterRadius: Dp = outerRadius,
    smooth: Boolean = false,
): Shape {
    val c = segmentCorners(index, total, outerRadius)
    return cp.player.app.ui.theme.cpCornerShape(
        topStart = lerp(c[0], targetOuterRadius, morph),
        topEnd = lerp(c[1], targetOuterRadius, morph),
        bottomEnd = lerp(c[2], targetOuterRadius, morph),
        bottomStart = lerp(c[3], targetOuterRadius, morph),
        smooth = smooth,
    )
}

/**
 * 四角半径，顺序与 `RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)` 一致。
 *
 * 分段规则：首行圆上两角、末行圆下两角、中间行四角都收细 —— 这样整组拼起来
 * 才是一张连续的卡片，而不是几个独立圆角块。
 *
 * @param outerRadius 分组外圈圆角，默认全局值；嵌套在面板/卡片里的菜单行须按同心
 * 公式传入更小值（见 [segmentShapeAt]），全局调用点不要传。
 */
internal fun segmentCorners(index: Int, total: Int, outerRadius: Dp = SegmentOuterRadius): List<Dp> = when {
    total <= 1 -> listOf(outerRadius, outerRadius, outerRadius, outerRadius)
    index <= 0 -> listOf(outerRadius, outerRadius, SegmentInnerRadius, SegmentInnerRadius)
    index >= total - 1 -> listOf(SegmentInnerRadius, SegmentInnerRadius, outerRadius, outerRadius)
    else -> listOf(SegmentInnerRadius, SegmentInnerRadius, SegmentInnerRadius, SegmentInnerRadius)
}
