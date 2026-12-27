package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.rememberCpCornerShape

/** 次级快捷动作胶囊描述。 */
internal data class SecondaryActionItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val containerColor: Color? = null,
    val contentColor: Color? = null,
)

/**
 * 响应式动作胶囊流式布局：
 * 若折成两行且第二行仅多出 1 个或 2 个选项时，尝试将“更多”按钮的文字去掉（变为紧凑圆形胶囊），
 * 并自动塞入第一行末尾（仅在第一行剩余宽度足够时塞入，避免越界）。
 */
@Composable
internal fun AdaptiveSecondaryActionsFlow(
    items: List<SecondaryActionItem>,
    moreItem: SecondaryActionItem,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
) {
    val s = cpStrings()
    SubcomposeLayout(modifier = modifier.fillMaxWidth()) { constraints ->
        val maxW = constraints.maxWidth
        val spacing = 8.dp.roundToPx()
        val rowGap = 8.dp.roundToPx()
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val normalPlaceables = subcompose("normal_items") {
            items.forEach { item ->
                SecondaryActionChip(
                    label = item.label,
                    icon = item.icon,
                    onClick = item.onClick,
                    enabled = item.enabled,
                    containerColor = item.containerColor ?: cpCardSurface(),
                    contentColor = item.contentColor ?: MaterialTheme.colorScheme.onSurface,
                    fallbackContentDescription = s.library.more,
                )
            }
        }.map { it.measure(childConstraints) }

        val standardMorePlaceable = subcompose("standard_more") {
            SecondaryActionChip(
                label = moreItem.label,
                icon = moreItem.icon,
                onClick = moreItem.onClick,
                enabled = moreItem.enabled,
                containerColor = moreItem.containerColor ?: cpCardSurface(),
                contentColor = moreItem.contentColor ?: MaterialTheme.colorScheme.onSurface,
                fallbackContentDescription = moreItem.label.ifEmpty { s.library.more },
            )
        }.first().measure(childConstraints)

        val allStandard = normalPlaceables + standardMorePlaceable

        val rows = mutableListOf<MutableList<Placeable>>()
        var curRow = mutableListOf<Placeable>()
        var curRowW = 0

        for (p in allStandard) {
            val needed = if (curRow.isEmpty()) p.width else spacing + p.width
            if (curRow.isNotEmpty() && curRowW + needed > maxW) {
                rows.add(curRow)
                curRow = mutableListOf(p)
                curRowW = p.width
            } else {
                curRow.add(p)
                curRowW += needed
            }
        }
        if (curRow.isNotEmpty()) rows.add(curRow)

        val secondRowExtraCount = if (rows.size == 2) rows[1].size else 0
        val finalRows: List<List<Placeable>> = if (rows.size == 2 && (secondRowExtraCount == 1 || secondRowExtraCount == 2)) {
            val compactMorePlaceable = subcompose("compact_more") {
                SecondaryActionChip(
                    label = "",
                    icon = moreItem.icon,
                    onClick = moreItem.onClick,
                    enabled = moreItem.enabled,
                    containerColor = moreItem.containerColor ?: cpCardSurface(),
                    contentColor = moreItem.contentColor ?: MaterialTheme.colorScheme.onSurface,
                    fallbackContentDescription = moreItem.label.ifEmpty { s.library.more },
                )
            }.first().measure(childConstraints)

            val row1Items = mutableListOf<Placeable>()
            val row2Items = mutableListOf<Placeable>()

            val origRow1Count = rows[0].size
            for (i in 0 until origRow1Count) {
                row1Items.add(normalPlaceables[i])
            }
            val row1BaseWidth = row1Items.sumOf { it.width } + (row1Items.size - 1).coerceAtLeast(0) * spacing

            if (secondRowExtraCount == 1) {
                val widthWithCompactMore = row1BaseWidth +
                    (if (row1Items.isNotEmpty()) spacing else 0) + compactMorePlaceable.width
                if (widthWithCompactMore <= maxW) {
                    row1Items.add(compactMorePlaceable)
                } else {
                    row2Items.add(standardMorePlaceable)
                }
            } else {
                val secondRowNormalItem = normalPlaceables.last()
                val widthWithBoth = row1BaseWidth +
                    (if (row1Items.isNotEmpty()) spacing else 0) +
                    secondRowNormalItem.width + spacing + compactMorePlaceable.width
                val widthWithMoreOnly = row1BaseWidth +
                    (if (row1Items.isNotEmpty()) spacing else 0) + compactMorePlaceable.width
                when {
                    widthWithBoth <= maxW -> {
                        row1Items.add(secondRowNormalItem)
                        row1Items.add(compactMorePlaceable)
                    }
                    widthWithMoreOnly <= maxW -> {
                        row1Items.add(compactMorePlaceable)
                        row2Items.add(secondRowNormalItem)
                    }
                    else -> {
                        row2Items.add(secondRowNormalItem)
                        row2Items.add(standardMorePlaceable)
                    }
                }
            }
            listOf(row1Items, row2Items).filter { it.isNotEmpty() }
        } else {
            rows
        }

        val totalHeight = finalRows.indices.sumOf { r -> finalRows[r].maxOf { it.height } } +
            (finalRows.size - 1).coerceAtLeast(0) * rowGap
        layout(maxW, totalHeight) {
            var y = 0
            for (row in finalRows) {
                val rowW = row.sumOf { it.width } + (row.size - 1).coerceAtLeast(0) * spacing
                var x = when (horizontalAlignment) {
                    Alignment.CenterHorizontally -> ((maxW - rowW) / 2).coerceAtLeast(0)
                    Alignment.End -> (maxW - rowW).coerceAtLeast(0)
                    else -> 0
                }
                val rowH = row.maxOf { it.height }
                for (p in row) {
                    p.placeRelative(x, y + (rowH - p.height) / 2)
                    x += p.width + spacing
                }
                y += rowH + rowGap
            }
        }
    }
}

@Composable
internal fun SecondaryActionChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = cpCardSurface(),
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    fallbackContentDescription: String = cpStrings().library.more,
) {
    val effectiveContentColor = if (enabled) contentColor else contentColor.copy(alpha = 0.38f)
    val interactionSource = remember { MutableInteractionSource() }
    val rawPressed by interactionSource.collectIsPressedAsState()
    val latchedPressed = rememberPressLatch(rawPressed && enabled, holdMillis = 110L)
    val corner by animateDpAsState(
        targetValue = if (latchedPressed) 10.dp else 18.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "secondaryChipCorner",
    )
    val shape = rememberCpCornerShape(corner)
    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier
            .height(36.dp)
            .then(
                if (enabled) {
                    Modifier
                        .cpPressScale(interactionSource)
                        .clip(shape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(),
                            onClick = onClick,
                        )
                } else {
                    Modifier.clip(shape)
                },
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (label.isEmpty()) 9.dp else 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label.ifEmpty { fallbackContentDescription },
                tint = effectiveContentColor,
                modifier = Modifier.size(if (label.isEmpty()) 18.dp else 16.dp),
            )
            if (label.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = effectiveContentColor,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 多选模式底部悬浮操作工具栏（原生 M3E `HorizontalFloatingToolbar`）。
 *
 * 采用标准 elevated 容器以保证在任意专辑色主题下，危险操作（error 红）与全选高亮（primaryContainer）均具充足对比度。
 */
@Composable
internal fun TrackSelectionFloatingBar(
    visible: Boolean,
    allSelected: Boolean,
    canSelectAll: Boolean,
    hasSelection: Boolean,
    onToggleSelectAll: () -> Unit,
    onQueueSelected: () -> Unit,
    onDownloadSelected: () -> Unit,
    onAddSelectedToPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    canDeleteTracks: Boolean = false,
    deleteLabel: String = "",
    onRemoveSelected: (() -> Unit)? = null,
) {
    val s = cpStrings()
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(animationSpec = CpMotion.spatial(), initialOffsetY = { it }) + fadeIn(CpMotion.effects()),
        exit = slideOutVertically(animationSpec = CpMotion.spatial(), targetOffsetY = { it }) + fadeOut(CpMotion.effects()),
        modifier = modifier,
    ) {
        CpFloatingToolbar(expanded = true) {
            SelectionFloatingToolButton(
                icon = if (allSelected) Icons.Filled.Deselect else Icons.Filled.SelectAll,
                label = if (allSelected) s.library.deselectAll else s.library.selectAll,
                enabled = canSelectAll,
                selected = allSelected,
                onClick = onToggleSelectAll,
            )
            VerticalDivider(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .height(22.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            )
            SelectionFloatingToolButton(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                label = s.library.addToQueue,
                enabled = hasSelection,
                onClick = onQueueSelected,
            )
            SelectionFloatingToolButton(
                icon = Icons.Filled.Download,
                label = s.player.download,
                enabled = hasSelection,
                onClick = onDownloadSelected,
            )
            SelectionFloatingToolButton(
                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                label = s.player.addToPlaylist,
                enabled = hasSelection,
                onClick = onAddSelectedToPlaylist,
            )
            if (canDeleteTracks && onRemoveSelected != null) {
                SelectionFloatingToolButton(
                    icon = Icons.Filled.Delete,
                    label = deleteLabel,
                    enabled = hasSelection,
                    danger = true,
                    onClick = onRemoveSelected,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SelectionFloatingToolButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    danger: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (selected && enabled) colors.primaryContainer else Color.Transparent,
        animationSpec = CpMotion.effectsFast(),
        label = "selectionToolBg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.onSurface.copy(alpha = 0.38f)
            selected -> colors.onPrimaryContainer
            danger -> colors.error
            else -> colors.onSurface
        },
        animationSpec = CpMotion.effectsFast(),
        label = "selectionToolFg",
    )
    val interactionSource = remember { MutableInteractionSource() }
    CpHoverReveal(fullText = label) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
            interactionSource = interactionSource,
            modifier = modifier
                .size(44.dp)
                .then(if (enabled) Modifier.cpPressScale(interactionSource) else Modifier),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = colors.onSurface.copy(alpha = 0.38f),
            ),
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
        }
    }
}
