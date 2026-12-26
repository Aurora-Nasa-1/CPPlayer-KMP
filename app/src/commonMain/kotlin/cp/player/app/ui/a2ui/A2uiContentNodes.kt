@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)

package cp.player.app.ui.a2ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cp.player.app.ui.component.CpActionButtonGroup
import cp.player.app.ui.component.CpActionGroupItem
import cp.player.app.ui.component.CpArtworkImage
import cp.player.app.ui.component.CpChunkySlider
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.theme.CpText as CpTextStyles

@Composable
internal fun RenderText(
    node: A2uiNode.TextNode,
    surface: A2uiSurfaceState,
    modifier: Modifier,
) {
    val content = interpolate(node.text, surface)
    if (content.isBlank()) return
    val style = when (node.variant) {
        A2uiTextVariant.HERO -> CpExpTitle.hero(content)
        A2uiTextVariant.HEADLINE -> CpTextStyles.headlineSmallEmphasized
        A2uiTextVariant.TITLE -> CpExpTitle.section(content)
        A2uiTextVariant.SUBTITLE -> CpTextStyles.titleMediumEmphasized
        A2uiTextVariant.BODY -> MaterialTheme.typography.bodyMedium
        A2uiTextVariant.BODY_EMPHASIZED -> CpTextStyles.bodyMediumEmphasized
        A2uiTextVariant.CAPTION -> MaterialTheme.typography.bodySmall
        A2uiTextVariant.LABEL -> MaterialTheme.typography.labelLarge
        A2uiTextVariant.TIMECODE -> CpTypography.timecode(MaterialTheme.typography.labelLarge)
        A2uiTextVariant.QUOTE -> CpTextStyles.bodyLargeEmphasized
    }
    val defaultTone = if (node.variant == A2uiTextVariant.CAPTION) A2uiTone.MUTED else A2uiTone.DEFAULT
    val resolvedTone = if (node.tone == A2uiTone.DEFAULT) defaultTone else node.tone
    val color = toneInkColor(resolvedTone)

    if (node.variant == A2uiTextVariant.QUOTE) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = cpNestedSurface(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(24.dp)
                        .clip(CpShapes.full)
                        .background(MaterialTheme.colorScheme.primary),
                )
                CpText(text = content, style = style, color = color, maxLines = node.maxLines)
            }
        }
    } else {
        CpText(text = content, style = style, color = color, maxLines = node.maxLines, modifier = modifier)
    }
}

@Composable
internal fun RenderHeroBanner(
    node: A2uiNode.HeroBannerNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val containerTint = toneContainerColor(node.tone)
    val onContainer = toneOnContainerColor(node.tone)
    val cardShape = MaterialTheme.shapes.extraLarge
    val artShape = remember(node.shapePreset) { CpMorphShape(node.shapePreset.toPolygon()) }
    val clickModifier = node.action?.let { action ->
        Modifier.cpBounceClickable(shape = cardShape) { onDispatch(surface.id, node.id, action) }
    } ?: Modifier

    Surface(
        modifier = modifier.fillMaxWidth().then(clickModifier),
        shape = cardShape,
        color = Color.Transparent,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(colors = listOf(containerTint.copy(alpha = 0.56f), cpCardSurface())))
                .padding(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val imageUrl = node.imageUrl?.let { interpolate(it, surface) }
                    if (!imageUrl.isNullOrBlank()) {
                        Box(modifier = Modifier.size(64.dp).aspectRatio(1f).clip(artShape)) {
                            CpArtworkImage(
                                request = rememberCoverImageRequest(imageUrl, targetSizeDp = 64.dp),
                                contentDescription = node.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                placeholder = { CpCoverPlaceholder(modifier = Modifier.fillMaxSize(), corner = 14.dp) },
                            )
                        }
                    } else {
                        CpShapeBadge(
                            icon = Icons.Rounded.AutoAwesome,
                            polygon = node.shapePreset.toPolygon(),
                            size = 52.dp,
                            containerColor = containerTint,
                            contentColor = onContainer,
                        )
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        node.eyebrow?.takeIf { it.isNotBlank() }?.let { eyebrow ->
                            CpText(
                                text = interpolate(eyebrow, surface),
                                style = CpTextStyles.labelLargeEmphasized,
                                color = onContainer,
                                maxLines = 1,
                            )
                        }
                        val title = interpolate(node.title, surface)
                        CpText(
                            text = title,
                            style = CpExpTitle.section(title),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                        )
                        node.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                            CpText(
                                text = interpolate(sub, surface),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                            )
                        }
                    }
                }

                if (node.badges.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        node.badges.forEach { badge ->
                            Surface(shape = CpShapes.full, color = cpNestedSurface()) {
                                CpText(
                                    text = interpolate(badge, surface),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RenderCallout(
    node: A2uiNode.CalloutNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val shape = MaterialTheme.shapes.largeIncreased
    val clickModifier = node.action?.let { action ->
        Modifier.cpBounceClickable(shape = shape) { onDispatch(surface.id, node.id, action) }
    } ?: Modifier

    Surface(
        modifier = modifier.fillMaxWidth().then(clickModifier),
        shape = shape,
        color = cpSheetInnerSurface(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            CpShapeBadge(
                icon = node.icon.toImageVector(),
                polygon = node.shapePreset.toPolygon(),
                size = 38.dp,
                containerColor = toneContainerColor(node.tone),
                contentColor = toneOnContainerColor(node.tone),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                node.title?.takeIf { it.isNotBlank() }?.let { title ->
                    CpText(
                        text = interpolate(title, surface),
                        style = CpTextStyles.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                    )
                }
                CpText(
                    text = interpolate(node.body, surface),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
}

@Composable
internal fun RenderBadge(
    node: A2uiNode.BadgeNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val selected = resolveBoolBinding(node.bindSelected, surface, node.selected)
    val label = interpolate(node.label, surface)
    if (node.action != null || node.bindSelected != null) {
        CpToggleChip(
            checked = selected,
            onCheckedChange = { next ->
                node.bindSelected?.let { path ->
                    onDispatch(surface.id, node.id, A2uiActionSpec("update_data", mapOf("path" to path, "value" to next)))
                }
                node.action?.let { onDispatch(surface.id, node.id, it) }
            },
            label = label,
            icon = node.icon?.toImageVector(),
            modifier = modifier,
            containerColor = cpNestedSurface(),
        )
    } else {
        Surface(
            modifier = modifier,
            shape = CpShapes.full,
            color = toneContainerColor(node.tone),
            contentColor = toneOnContainerColor(node.tone),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                node.icon?.let { Icon(it.toImageVector(), contentDescription = null, modifier = Modifier.size(14.dp)) }
                CpText(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun RenderStatMetric(
    node: A2uiNode.StatMetricNode,
    surface: A2uiSurfaceState,
    modifier: Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = cpNestedSurface(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    text = interpolate(node.label, surface),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                node.trend?.takeIf { it.isNotBlank() }?.let { trend ->
                    Surface(
                        shape = CpShapes.full,
                        color = toneContainerColor(node.tone),
                        contentColor = toneOnContainerColor(node.tone),
                    ) {
                        CpText(
                            text = interpolate(trend, surface),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CpText(
                    text = interpolate(node.value, surface),
                    style = CpTypography.timecode(CpTextStyles.headlineMediumBold),
                    color = toneInkColor(node.tone),
                    maxLines = 1,
                )
                node.unit?.takeIf { it.isNotBlank() }?.let { unit ->
                    CpText(
                        text = interpolate(unit, surface),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                        maxLines = 1,
                    )
                }
            }
            node.progress?.let { p ->
                CpWavyProgress(progress = p, modifier = Modifier.fillMaxWidth(), color = toneInkColor(node.tone))
            }
        }
    }
}

@Composable
internal fun RenderProgressBar(
    node: A2uiNode.ProgressBarNode,
    surface: A2uiSurfaceState,
    expressiveMotion: Boolean,
    modifier: Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!node.label.isNullOrBlank() || !node.displayValue.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                node.label?.let {
                    CpText(
                        text = interpolate(it, surface),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                node.displayValue?.let {
                    CpText(
                        text = interpolate(it, surface),
                        style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                        color = toneInkColor(node.tone),
                    )
                }
            }
        }
        if (node.wavy) {
            CpWavyProgress(
                progress = node.value,
                modifier = Modifier.fillMaxWidth(),
                color = toneInkColor(node.tone),
                animated = expressiveMotion,
            )
        } else {
            LinearProgressIndicator(
                progress = { node.value.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CpShapes.full),
                color = toneInkColor(node.tone),
                trackColor = toneInkColor(node.tone).copy(alpha = 0.18f),
            )
        }
    }
}

@Composable
internal fun RenderImage(
    node: A2uiNode.ImageNode,
    surface: A2uiSurfaceState,
    modifier: Modifier,
) {
    val shape = remember(node.shapePreset) { CpMorphShape(node.shapePreset.toPolygon()) }
    val url = node.url?.let { interpolate(it, surface) }
    Box(modifier = modifier.size(node.sizeDp.dp).aspectRatio(1f).clip(shape)) {
        CpArtworkImage(
            request = rememberCoverImageRequest(url, targetSizeDp = node.sizeDp.dp),
            contentDescription = node.description,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            placeholder = { CpCoverPlaceholder(modifier = Modifier.fillMaxSize(), corner = 12.dp) },
        )
    }
}

@Composable
internal fun RenderButton(
    node: A2uiNode.ButtonNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val resolvedLabel = node.label.ifBlank {
        (node.childId?.let { surface.nodes[it] } as? A2uiNode.TextNode)?.text.orEmpty()
    }
    val label = interpolate(resolvedLabel, surface)
    if (label.isBlank() && node.icon == null) return

    val widthModifier = if (node.fullWidth) modifier.fillMaxWidth() else modifier
    val heightModifier = when (node.size) {
        A2uiButtonSize.SMALL -> widthModifier.height(36.dp)
        A2uiButtonSize.MEDIUM -> widthModifier
        A2uiButtonSize.LARGE -> widthModifier.height(52.dp)
    }
    val onClick: () -> Unit = { node.action?.let { onDispatch(surface.id, node.id, it) } }

    if (node.bindSelected != null) {
        val checked = resolveBoolBinding(node.bindSelected, surface, node.selected)
        CpToggleChip(
            checked = checked,
            onCheckedChange = { next ->
                onDispatch(surface.id, node.id, A2uiActionSpec("update_data", mapOf("path" to node.bindSelected, "value" to next)))
                node.action?.let { onDispatch(surface.id, node.id, it) }
            },
            label = label,
            icon = node.icon?.toImageVector(),
            modifier = heightModifier,
        )
        return
    }

    val buttonContent: @Composable RowScope.() -> Unit = {
        node.icon?.let { icon ->
            Icon(icon.toImageVector(), contentDescription = null, modifier = Modifier.size(18.dp))
            if (label.isNotBlank()) Spacer(Modifier.width(8.dp))
        }
        if (label.isNotBlank()) CpText(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }

    when (node.variant) {
        A2uiButtonVariant.FILLED -> Button(onClick = onClick, modifier = heightModifier, shapes = ButtonDefaults.shapes(), content = buttonContent)
        A2uiButtonVariant.TONAL -> FilledTonalButton(onClick = onClick, modifier = heightModifier, shapes = ButtonDefaults.shapes(), content = buttonContent)
        A2uiButtonVariant.OUTLINED -> OutlinedButton(onClick = onClick, modifier = heightModifier, shapes = ButtonDefaults.shapes(), content = buttonContent)
        A2uiButtonVariant.ELEVATED -> ElevatedButton(onClick = onClick, modifier = heightModifier, shapes = ButtonDefaults.shapes(), content = buttonContent)
        A2uiButtonVariant.TEXT -> TextButton(onClick = onClick, modifier = heightModifier, shapes = ButtonDefaults.shapes(), content = buttonContent)
    }
}

@Composable
internal fun RenderButtonGroup(
    node: A2uiNode.ButtonGroupNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    if (node.items.isEmpty()) return
    val activeKey = node.bindSelected?.let { path -> surface.dataModel[normalizePointer(path)]?.toString() } ?: node.selectedKey

    if (node.bindSelected != null || activeKey != null) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            node.items.forEach { item ->
                val checked = item.key == activeKey || item.selected
                CpToggleChip(
                    checked = checked,
                    onCheckedChange = {
                        node.bindSelected?.let { path ->
                            onDispatch(surface.id, node.id, A2uiActionSpec("update_data", mapOf("path" to path, "value" to item.key)))
                        }
                        item.action?.let { onDispatch(surface.id, node.id, it) }
                    },
                    label = interpolate(item.label, surface),
                    icon = item.icon?.toImageVector(),
                    containerColor = cpNestedSurface(),
                )
            }
        }
    } else {
        CpActionButtonGroup(
            items = node.items.map { item ->
                CpActionGroupItem(
                    label = interpolate(item.label, surface),
                    icon = (item.icon ?: A2uiIconToken.SPARK).toImageVector(),
                    onClick = { item.action?.let { onDispatch(surface.id, node.id, it) } },
                )
            },
            modifier = modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun RenderSplitButton(
    node: A2uiNode.SplitButtonNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    CpSplitButton(
        onLeadingClick = { node.primaryAction?.let { onDispatch(surface.id, node.id, it) } },
        leadingContent = {
            node.primaryIcon?.let { icon ->
                Icon(icon.toImageVector(), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            CpText(text = interpolate(node.primaryLabel, surface), style = CpTextStyles.labelLargeEmphasized, maxLines = 1)
        },
        onTrailingClick = { node.secondaryAction?.let { onDispatch(surface.id, node.id, it) } },
        trailingContent = {
            Icon(
                imageVector = (node.secondaryIcon ?: A2uiIconToken.QUEUE).toImageVector(),
                contentDescription = node.secondaryLabel,
                modifier = Modifier.size(20.dp),
            )
        },
        modifier = modifier.fillMaxWidth().height(50.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = toneContainerColor(node.tone),
            contentColor = toneOnContainerColor(node.tone),
        ),
    )
}

@Composable
internal fun RenderSlider(
    node: A2uiNode.SliderNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val boundValue = node.bindPath?.let { path ->
        (surface.dataModel[normalizePointer(path)] as? Number)?.toFloat()
    } ?: node.value
    val range = (node.max - node.min).takeIf { it > 0f } ?: 1f
    val normalized = ((boundValue - node.min) / range).coerceIn(0f, 1f)

    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = cpNestedSurface()) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(text = interpolate(node.label, surface), style = MaterialTheme.typography.labelLarge)
                val formatted = buildString {
                    append(((boundValue * 10f).toInt() / 10f).toString())
                    node.unit?.let(::append)
                }
                CpText(
                    text = formatted,
                    style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            CpChunkySlider(
                value = normalized,
                onValueChange = { frac ->
                    val actual = node.min + frac * range
                    node.bindPath?.let { path ->
                        onDispatch(surface.id, node.id, A2uiActionSpec("update_data", mapOf("path" to path, "value" to actual)))
                    }
                },
                onValueChangeFinished = {
                    node.action?.let { action ->
                        val actual = node.bindPath?.let { path ->
                            (surface.dataModel[normalizePointer(path)] as? Number)?.toFloat()
                        } ?: boundValue
                        onDispatch(surface.id, node.id, action.copy(context = action.context + ("value" to actual)))
                    }
                },
            )
        }
    }
}

@Composable
internal fun RenderSwitch(
    node: A2uiNode.SwitchNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val checked = resolveBoolBinding(node.bindPath, surface, node.checked)
    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = cpNestedSurface()) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(text = interpolate(node.label, surface), style = MaterialTheme.typography.titleSmall)
                node.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                    CpText(
                        text = interpolate(sub, surface),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = { next ->
                    node.bindPath?.let { path ->
                        onDispatch(surface.id, node.id, A2uiActionSpec("update_data", mapOf("path" to path, "value" to next)))
                    }
                    node.action?.let { action ->
                        onDispatch(surface.id, node.id, action.copy(context = action.context + ("checked" to next)))
                    }
                },
            )
        }
    }
}
