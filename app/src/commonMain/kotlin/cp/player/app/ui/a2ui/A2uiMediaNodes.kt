@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)

package cp.player.app.ui.a2ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AiStrings
import cp.player.app.ui.component.CpArtworkImage
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.rememberSegmentShape
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.theme.CpText as CpTextStyles

@Composable
internal fun RenderTrackList(
    node: A2uiNode.TrackListNode,
    surface: A2uiSurfaceState,
    strings: AiStrings,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val resolvedItems = remember(node.items, surface.verifiedTracks) {
        node.items.map { resolveTrackSpec(it, surface) }
    }
    if (resolvedItems.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val playableIds = resolvedItems.mapNotNull { it.mediaId.takeIf(String::isNotBlank) }
        val showBatch = node.showBatchActions && playableIds.size > 1
        val showPlayAll = showBatch && !node.playAllLabel.isNullOrBlank()
        val showEnqueueAll = showBatch && (node.enqueueAllLabel != null || !showPlayAll)

        if (!node.title.isNullOrBlank() || showBatch) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!node.title.isNullOrBlank()) {
                    val title = interpolate(node.title, surface)
                    CpText(
                        text = title,
                        style = CpExpTitle.sectionCompact(title),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (showBatch) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showPlayAll) {
                            TextButton(
                                onClick = {
                                    onDispatch(surface.id, node.id, A2uiActionSpec("play_tracks", mapOf("mediaIds" to playableIds)))
                                },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                CpText(
                                    text = node.playAllLabel.orEmpty(),
                                    style = CpTextStyles.labelLargeEmphasized,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (showEnqueueAll) {
                            val label = node.enqueueAllLabel?.takeIf { it.isNotBlank() } ?: strings.djEnqueueAll
                            TextButton(
                                onClick = {
                                    onDispatch(surface.id, node.id, A2uiActionSpec("enqueue_all", mapOf("mediaIds" to playableIds)))
                                },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = if (showPlayAll) label else null,
                                    modifier = Modifier.size(16.dp),
                                )
                                if (!showPlayAll) {
                                    Spacer(Modifier.width(4.dp))
                                    CpText(
                                        text = label,
                                        style = CpTextStyles.labelLargeEmphasized,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
            resolvedItems.forEachIndexed { index, item ->
                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val shape = rememberSegmentShape(index = index, total = resolvedItems.size, pressed = pressed)
                RenderTrackItem(
                    spec = item,
                    surface = surface,
                    nodeId = "${node.id}_$index",
                    strings = strings,
                    compact = false,
                    showActions = true,
                    shape = shape,
                    onDispatch = onDispatch,
                    interactionSource = interactionSource,
                )
            }
        }
    }
}

@Composable
internal fun RenderTrackItem(
    spec: A2uiTrackItemSpec,
    surface: A2uiSurfaceState,
    nodeId: String,
    strings: AiStrings,
    compact: Boolean,
    showActions: Boolean,
    shape: Shape,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val isPlayable = spec.mediaId.isNotBlank() &&
        (surface.verifiedTracks.isEmpty() || surface.verifiedTracks.containsKey(spec.mediaId))
    val primaryAction = if (isPlayable) {
        A2uiActionSpec(
            name = "play_track",
            context = mapOf("mediaId" to spec.mediaId, "title" to spec.title, "artist" to spec.artist),
        )
    } else {
        A2uiActionSpec(
            name = "search_similar",
            context = mapOf("query" to "${spec.title} ${spec.artist}".trim()),
        )
    }

    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "a2uiTrackPress",
    )

    Surface(
        onClick = { onDispatch(surface.id, nodeId, primaryAction) },
        interactionSource = interactionSource,
        shape = shape,
        color = cpSheetInnerSurface(),
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val artSize = if (compact) 40.dp else 46.dp
            Box(modifier = Modifier.size(artSize).aspectRatio(1f).clip(MaterialTheme.shapes.medium)) {
                CpArtworkImage(
                    request = rememberCoverImageRequest(spec.coverUrl, targetSizeDp = artSize),
                    contentDescription = spec.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    placeholder = { CpCoverPlaceholder(modifier = Modifier.fillMaxSize(), corner = 10.dp) },
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CpText(
                        text = spec.title,
                        style = CpTextStyles.bodyMediumEmphasized,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    spec.badge?.takeIf { it.isNotBlank() }?.let { badge ->
                        Surface(
                            shape = CpShapes.full,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            CpText(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                val durationStr = formatTrackTime(spec.durationMs)
                val meta = listOfNotNull(
                    spec.artist.takeIf { it.isNotBlank() },
                    spec.album?.takeIf { it.isNotBlank() },
                    durationStr.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    CpText(
                        text = meta,
                        style = CpTypography.timecode(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                spec.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                    CpText(
                        text = reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }

            if (showActions) {
                if (isPlayable) {
                    FilledTonalIconButton(
                        onClick = {
                            onDispatch(surface.id, "${nodeId}_enqueue", A2uiActionSpec("enqueue_track", mapOf("mediaId" to spec.mediaId)))
                        },
                        modifier = Modifier.size(34.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = cpNestedSurface()),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = strings.djEnqueue,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    FilledTonalIconButton(
                        onClick = { onDispatch(surface.id, "${nodeId}_search", primaryAction) },
                        modifier = Modifier.size(34.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = strings.djFindSimilar,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RenderEqPresetCard(
    node: A2uiNode.EqPresetCardNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val activePreset = surface.dataModel[normalizePointer(node.bindPreset ?: "/eq/preset")]?.toString()?.lowercase()
    val isActive = if (activePreset != null) activePreset == node.preset.trim().lowercase() else node.active
    val gains = remember(node.gains, node.preset) {
        node.gains?.let(::normalizeEqGains) ?: eqPresetGains(node.preset) ?: listOf(0f, 0f, 0f, 0f, 0f)
    }

    val container by animateColorAsState(
        targetValue = if (isActive) MaterialTheme.colorScheme.primaryContainer else cpNestedSurface(),
        animationSpec = CpMotion.effects(),
        label = "eqCardBg",
    )
    val ink by animateColorAsState(
        targetValue = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        animationSpec = CpMotion.effects(),
        label = "eqCardInk",
    )
    val barColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary

    val shape = MaterialTheme.shapes.large
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .cpBounceClickable(shape = shape) {
                val action = if (node.gains != null && eqPresetGains(node.preset) == null) {
                    A2uiActionSpec(
                        name = "apply_custom_eq",
                        context = mapOf("preset" to node.preset, "label" to node.title, "gains" to gains),
                        dataUpdates = mapOf("/eq/preset" to node.preset.trim().lowercase()),
                    )
                } else {
                    A2uiActionSpec(
                        name = "set_eq_preset",
                        context = mapOf("preset" to node.preset, "gains" to gains),
                        dataUpdates = mapOf("/eq/preset" to node.preset.trim().lowercase()),
                    )
                }
                onDispatch(surface.id, node.id, action)
            },
        shape = shape,
        color = container,
        contentColor = ink,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    text = interpolate(node.title, surface),
                    style = CpTextStyles.titleSmallEmphasized,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (isActive) Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                val count = gains.size.coerceAtLeast(1)
                val gap = 4.dp.toPx()
                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(3f)
                val centerY = size.height / 2f
                drawLine(
                    color = barColor.copy(alpha = 0.2f),
                    start = Offset(0f, centerY),
                    end = Offset(size.width, centerY),
                    strokeWidth = 1.dp.toPx(),
                )
                gains.forEachIndexed { idx, db ->
                    val norm = ((db + 12f) / 24f).coerceIn(0.12f, 1f)
                    val barH = size.height * norm
                    drawRoundRect(
                        color = barColor.copy(alpha = if (isActive) 0.95f else 0.72f),
                        topLeft = Offset(idx * (barW + gap), size.height - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f),
                    )
                }
            }
            node.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                CpText(
                    text = interpolate(sub, surface),
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun RenderQuickPromptRow(
    node: A2uiNode.QuickPromptRowNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    if (node.prompts.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        node.prompts.forEachIndexed { index, prompt ->
            FilledTonalButton(
                onClick = {
                    val context = buildMap<String, Any?> {
                        put("prompt", prompt.prompt)
                        prompt.scene?.let { put("scene", it.wireValue) }
                    }
                    onDispatch(surface.id, "${node.id}_$index", A2uiActionSpec("send_prompt", context))
                },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                prompt.icon?.let { icon ->
                    Icon(icon.toImageVector(), contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                CpText(text = interpolate(prompt.label, surface), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}
