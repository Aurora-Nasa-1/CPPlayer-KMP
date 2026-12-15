@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)

package cp.player.app.ui.a2ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import cp.player.app.i18n.AiStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpActionButtonGroup
import cp.player.app.ui.component.CpActionGroupItem
import cp.player.app.ui.component.CpArtworkImage
import cp.player.app.ui.component.CpChunkySlider
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpShimmerBox
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.rememberSegmentShape
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import kotlinx.coroutines.launch

/**
 * 自研 M3E A2UI 渲染宿主。
 *
 * 将 [A2uiRuntime] 产出的声明式组件树直接映射为 CPPlayer 原生 M3 Expressive 组件，
 * 共用应用主题、形状刻度、弹性动效与真实曲目校验索引。
 */
@Composable
internal fun A2uiSurfaceHost(
    runtime: A2uiRuntime,
    actionHandler: A2uiActionHandler,
    modifier: Modifier = Modifier,
    expressiveMotion: Boolean = true,
    emptyContent: @Composable () -> Unit = {},
) {
    val surfaces = runtime.surfaces
    val strings by rememberUpdatedState(cpStrings().ai)
    val scope = rememberCoroutineScope()

    val dispatch: (String, String, A2uiActionSpec) -> Unit = { surfaceId, nodeId, spec ->
        scope.launch {
            actionHandler.handle(
                action = A2uiClientAction(
                    surfaceId = surfaceId,
                    sourceComponentId = nodeId,
                    name = spec.name,
                    context = spec.context,
                    dataUpdates = spec.dataUpdates,
                ),
                strings = strings,
            )
        }
    }

    if (surfaces.isEmpty()) {
        if (runtime.isGenerating) {
            A2uiSurfaceSkeleton(modifier = modifier)
        } else {
            emptyContent()
        }
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        surfaces.forEach { surface ->
            key(surface.id) {
                if (expressiveMotion) {
                    val enterFadeSpec = CpMotion.effects<Float>()
                    val enterScaleSpec = CpMotion.spatialFast<Float>()
                    val exitFadeSpec = CpMotion.effectsFast<Float>()
                    val transition = remember(enterFadeSpec, enterScaleSpec, exitFadeSpec) {
                        (fadeIn(enterFadeSpec) + scaleIn(enterScaleSpec, initialScale = 0.985f)) togetherWith
                            fadeOut(exitFadeSpec)
                    }
                    AnimatedContent(
                        targetState = surface,
                        transitionSpec = { transition },
                        label = "a2uiSurfaceMorph",
                    ) { currentSurface ->
                        A2uiSurfaceRoot(
                            surface = currentSurface,
                            strings = strings,
                            expressiveMotion = true,
                            onDispatch = dispatch,
                        )
                    }
                } else {
                    A2uiSurfaceRoot(
                        surface = surface,
                        strings = strings,
                        expressiveMotion = false,
                        onDispatch = dispatch,
                    )
                }
            }
        }
    }
}

@Composable
private fun A2uiSurfaceSkeleton(modifier: Modifier = Modifier) {
    val base = cpNestedSurface()
    val highlight = MaterialTheme.colorScheme.surfaceBright
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cpSheetInnerSurface(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpShimmerBox(Modifier.size(72.dp), MaterialTheme.shapes.largeIncreased, base, highlight)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpShimmerBox(Modifier.fillMaxWidth(0.35f).height(12.dp), CircleShape, base, highlight)
                    CpShimmerBox(Modifier.fillMaxWidth(0.75f).height(20.dp), MaterialTheme.shapes.small, base, highlight)
                    CpShimmerBox(Modifier.fillMaxWidth(0.55f).height(14.dp), MaterialTheme.shapes.extraSmall, base, highlight)
                }
            }
        }
        repeat(2) {
            CpShimmerBox(
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = MaterialTheme.shapes.large,
                base = base,
                highlight = highlight,
            )
        }
    }
}

@Composable
private fun A2uiSurfaceRoot(
    surface: A2uiSurfaceState,
    strings: AiStrings,
    expressiveMotion: Boolean,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
) {
    val rootNode = surface.nodes[surface.rootId] ?: surface.nodes.values.firstOrNull() ?: return
    RenderNode(
        node = rootNode,
        surface = surface,
        strings = strings,
        expressiveMotion = expressiveMotion,
        onDispatch = onDispatch,
        depth = 0,
    )
}

@Composable
private fun RenderNode(
    node: A2uiNode,
    surface: A2uiSurfaceState,
    strings: AiStrings,
    expressiveMotion: Boolean,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    depth: Int,
    modifier: Modifier = Modifier,
) {
    if (depth > 24) return
    if (!isNodeVisible(node.visibleIf, surface)) return

    when (node) {
        is A2uiNode.ColumnNode -> Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = verticalArrangementFor(node.justify, node.spacing.toDp()),
            horizontalAlignment = node.align.toHorizontalAlignment(),
        ) {
            node.children.forEach { childId ->
                surface.nodes[childId]?.let { child ->
                    RenderNode(
                        node = child,
                        surface = surface,
                        strings = strings,
                        expressiveMotion = expressiveMotion,
                        onDispatch = onDispatch,
                        depth = depth + 1,
                    )
                }
            }
        }

        is A2uiNode.RowNode -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = horizontalArrangementFor(node.justify, node.spacing.toDp()),
            verticalAlignment = node.align.toVerticalAlignment(),
        ) {
            node.children.forEach { childId ->
                surface.nodes[childId]?.let { child ->
                    val childModifier = child.weight?.takeIf { it > 0f }?.let { Modifier.weight(it) } ?: Modifier
                    RenderNode(
                        node = child,
                        surface = surface,
                        strings = strings,
                        expressiveMotion = expressiveMotion,
                        onDispatch = onDispatch,
                        depth = depth + 1,
                        modifier = childModifier,
                    )
                }
            }
        }

        is A2uiNode.FlowNode -> FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(node.spacing.toDp()),
            verticalArrangement = Arrangement.spacedBy(node.verticalSpacing.toDp()),
        ) {
            node.children.forEach { childId ->
                surface.nodes[childId]?.let { child ->
                    RenderNode(
                        node = child,
                        surface = surface,
                        strings = strings,
                        expressiveMotion = expressiveMotion,
                        onDispatch = onDispatch,
                        depth = depth + 1,
                    )
                }
            }
        }

        is A2uiNode.GridNode -> {
            val cols = node.columns.coerceIn(1, 4)
            val gap = node.spacing.toDp()
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                node.children.chunked(cols).forEach { rowChildren ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        rowChildren.forEach { childId ->
                            val child = surface.nodes[childId]
                            if (child != null) {
                                RenderNode(
                                    node = child,
                                    surface = surface,
                                    strings = strings,
                                    expressiveMotion = expressiveMotion,
                                    onDispatch = onDispatch,
                                    depth = depth + 1,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                        repeat(cols - rowChildren.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        is A2uiNode.CardNode -> RenderCard(
            node = node,
            surface = surface,
            strings = strings,
            expressiveMotion = expressiveMotion,
            onDispatch = onDispatch,
            depth = depth,
            modifier = modifier,
        )

        is A2uiNode.SectionNode -> RenderSection(
            node = node,
            surface = surface,
            strings = strings,
            expressiveMotion = expressiveMotion,
            onDispatch = onDispatch,
            depth = depth,
            modifier = modifier,
        )

        is A2uiNode.DividerNode -> HorizontalDivider(
            modifier = modifier
                .fillMaxWidth()
                .then(if (node.inset) Modifier.padding(horizontal = 16.dp) else Modifier),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )

        is A2uiNode.SpacerNode -> Spacer(modifier = modifier.size(node.sizeDp.dp))

        is A2uiNode.TextNode -> RenderText(node, surface, modifier)

        is A2uiNode.HeroBannerNode -> RenderHeroBanner(node, surface, onDispatch, modifier)

        is A2uiNode.CalloutNode -> RenderCallout(node, surface, onDispatch, modifier)

        is A2uiNode.BadgeNode -> RenderBadge(node, surface, onDispatch, modifier)

        is A2uiNode.StatMetricNode -> RenderStatMetric(node, surface, modifier)

        is A2uiNode.ProgressBarNode -> RenderProgressBar(node, surface, expressiveMotion, modifier)

        is A2uiNode.ImageNode -> RenderImage(node, surface, modifier)

        is A2uiNode.ButtonNode -> RenderButton(node, surface, onDispatch, modifier)

        is A2uiNode.ButtonGroupNode -> RenderButtonGroup(node, surface, onDispatch, modifier)

        is A2uiNode.SplitButtonNode -> RenderSplitButton(node, surface, onDispatch, modifier)

        is A2uiNode.SliderNode -> RenderSlider(node, surface, onDispatch, modifier)

        is A2uiNode.SwitchNode -> RenderSwitch(node, surface, onDispatch, modifier)

        is A2uiNode.TrackItemNode -> RenderTrackItem(
            spec = resolveTrackSpec(node.track, surface),
            surface = surface,
            nodeId = node.id,
            strings = strings,
            compact = node.compact,
            showActions = node.showActions,
            shape = MaterialTheme.shapes.large,
            onDispatch = onDispatch,
            modifier = modifier,
        )

        is A2uiNode.TrackListNode -> RenderTrackList(
            node = node,
            surface = surface,
            strings = strings,
            onDispatch = onDispatch,
            modifier = modifier,
        )

        is A2uiNode.EqPresetCardNode -> RenderEqPresetCard(
            node = node,
            surface = surface,
            onDispatch = onDispatch,
            modifier = modifier,
        )

        is A2uiNode.QuickPromptRowNode -> RenderQuickPromptRow(
            node = node,
            surface = surface,
            onDispatch = onDispatch,
            modifier = modifier,
        )
    }
}

@Composable
private fun RenderCard(
    node: A2uiNode.CardNode,
    surface: A2uiSurfaceState,
    strings: AiStrings,
    expressiveMotion: Boolean,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    depth: Int,
    modifier: Modifier,
) {
    val shape = node.shape.toShape()
    val (container, contentColor, border) = cardPalette(node.variant, node.tone)
    val clickModifier = node.action?.let { action ->
        Modifier.cpBounceClickable(shape = shape) {
            onDispatch(surface.id, node.id, action)
        }
    } ?: Modifier

    Surface(
        modifier = modifier.fillMaxWidth().then(clickModifier),
        shape = shape,
        color = container,
        contentColor = contentColor,
        border = border,
    ) {
        Column(
            modifier = Modifier.padding(node.paddingDp.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            node.childIds.forEach { childId ->
                surface.nodes[childId]?.let { child ->
                    RenderNode(
                        node = child,
                        surface = surface,
                        strings = strings,
                        expressiveMotion = expressiveMotion,
                        onDispatch = onDispatch,
                        depth = depth + 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun RenderSection(
    node: A2uiNode.SectionNode,
    surface: A2uiSurfaceState,
    strings: AiStrings,
    expressiveMotion: Boolean,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    depth: Int,
    modifier: Modifier,
) {
    val expandedPath = node.bindExpanded ?: "/section/${node.id}/expanded"
    val expanded = (surface.dataModel[normalizePointer(expandedPath)] as? Boolean) ?: node.expandedByDefault
    val titleText = interpolate(node.title, surface)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (node.collapsible) {
                        Modifier
                            .clip(MaterialTheme.shapes.medium)
                            .cpBounceClickable(shape = MaterialTheme.shapes.medium) {
                                onDispatch(
                                    surface.id,
                                    node.id,
                                    A2uiActionSpec(
                                        name = "update_data",
                                        context = mapOf("path" to expandedPath, "value" to !expanded),
                                    ),
                                )
                            }
                            .padding(vertical = 4.dp)
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = titleText,
                    style = CpExpTitle.sectionCompact(titleText),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
                node.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                    CpText(
                        text = interpolate(sub, surface),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
            node.badge?.takeIf { it.isNotBlank() }?.let { badgeText ->
                Surface(
                    shape = CpShapes.full,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    CpText(
                        text = interpolate(badgeText, surface),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            if (node.collapsible) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        AnimatedVisibility(
            visible = !node.collapsible || expanded,
            enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
            exit = fadeOut(CpMotion.effectsFast()) + shrinkVertically(CpMotion.spatial()),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                node.children.forEach { childId ->
                    surface.nodes[childId]?.let { child ->
                        RenderNode(
                            node = child,
                            surface = surface,
                            strings = strings,
                            expressiveMotion = expressiveMotion,
                            onDispatch = onDispatch,
                            depth = depth + 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderText(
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
                CpText(
                    text = content,
                    style = style,
                    color = color,
                    maxLines = node.maxLines,
                )
            }
        }
    } else {
        CpText(
            text = content,
            style = style,
            color = color,
            maxLines = node.maxLines,
            modifier = modifier,
        )
    }
}

@Composable
private fun RenderHeroBanner(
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
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            containerTint.copy(alpha = 0.88f),
                            cpCardSurface(),
                        ),
                    ),
                )
                .padding(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val imageUrl = node.imageUrl?.let { interpolate(it, surface) }
                    if (!imageUrl.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .size(84.dp)
                                .aspectRatio(1f)
                                .clip(artShape),
                        ) {
                            CpArtworkImage(
                                request = rememberCoverImageRequest(imageUrl, targetSizeDp = 84.dp),
                                contentDescription = node.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                placeholder = {
                                    CpCoverPlaceholder(modifier = Modifier.fillMaxSize(), corner = 18.dp)
                                },
                            )
                        }
                    } else {
                        CpShapeBadge(
                            icon = Icons.Rounded.AutoAwesome,
                            polygon = node.shapePreset.toPolygon(),
                            size = 64.dp,
                            containerColor = containerTint,
                            contentColor = onContainer,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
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
                            Surface(
                                shape = CpShapes.full,
                                color = cpNestedSurface(),
                            ) {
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
private fun RenderCallout(
    node: A2uiNode.CalloutNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val shape = MaterialTheme.shapes.largeIncreased
    val container = toneContainerColor(node.tone)
    val onContainer = toneOnContainerColor(node.tone)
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
                containerColor = container,
                contentColor = onContainer,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
private fun RenderBadge(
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
                    onDispatch(
                        surface.id,
                        node.id,
                        A2uiActionSpec("update_data", mapOf("path" to path, "value" to next)),
                    )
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
                node.icon?.let { icon ->
                    Icon(icon.toImageVector(), contentDescription = null, modifier = Modifier.size(14.dp))
                }
                CpText(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun RenderStatMetric(
    node: A2uiNode.StatMetricNode,
    surface: A2uiSurfaceState,
    modifier: Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = cpNestedSurface(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
                CpWavyProgress(
                    progress = p,
                    modifier = Modifier.fillMaxWidth(),
                    color = toneInkColor(node.tone),
                )
            }
        }
    }
}

@Composable
private fun RenderProgressBar(
    node: A2uiNode.ProgressBarNode,
    surface: A2uiSurfaceState,
    expressiveMotion: Boolean,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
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
private fun RenderImage(
    node: A2uiNode.ImageNode,
    surface: A2uiSurfaceState,
    modifier: Modifier,
) {
    val shape = remember(node.shapePreset) { CpMorphShape(node.shapePreset.toPolygon()) }
    val url = node.url?.let { interpolate(it, surface) }
    Box(
        modifier = modifier
            .size(node.sizeDp.dp)
            .aspectRatio(1f)
            .clip(shape),
    ) {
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
private fun RenderButton(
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
    val onClick: () -> Unit = {
        node.action?.let { onDispatch(surface.id, node.id, it) }
    }

    if (node.bindSelected != null) {
        val checked = resolveBoolBinding(node.bindSelected, surface, node.selected)
        CpToggleChip(
            checked = checked,
            onCheckedChange = { next ->
                onDispatch(
                    surface.id,
                    node.id,
                    A2uiActionSpec("update_data", mapOf("path" to node.bindSelected, "value" to next)),
                )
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
        if (label.isNotBlank()) {
            CpText(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }

    when (node.variant) {
        A2uiButtonVariant.FILLED -> Button(
            onClick = onClick,
            modifier = heightModifier,
            shapes = ButtonDefaults.shapes(),
            content = buttonContent,
        )
        A2uiButtonVariant.TONAL -> FilledTonalButton(
            onClick = onClick,
            modifier = heightModifier,
            shapes = ButtonDefaults.shapes(),
            content = buttonContent,
        )
        A2uiButtonVariant.OUTLINED -> OutlinedButton(
            onClick = onClick,
            modifier = heightModifier,
            shapes = ButtonDefaults.shapes(),
            content = buttonContent,
        )
        A2uiButtonVariant.ELEVATED -> ElevatedButton(
            onClick = onClick,
            modifier = heightModifier,
            shapes = ButtonDefaults.shapes(),
            content = buttonContent,
        )
        A2uiButtonVariant.TEXT -> TextButton(
            onClick = onClick,
            modifier = heightModifier,
            shapes = ButtonDefaults.shapes(),
            content = buttonContent,
        )
    }
}

@Composable
private fun RenderButtonGroup(
    node: A2uiNode.ButtonGroupNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    if (node.items.isEmpty()) return
    val activeKey = node.bindSelected?.let { path ->
        surface.dataModel[normalizePointer(path)]?.toString()
    } ?: node.selectedKey

    if (node.bindSelected != null || activeKey != null) {
        FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            node.items.forEach { item ->
                val checked = item.key == activeKey || item.selected
                CpToggleChip(
                    checked = checked,
                    onCheckedChange = {
                        node.bindSelected?.let { path ->
                            onDispatch(
                                surface.id,
                                node.id,
                                A2uiActionSpec("update_data", mapOf("path" to path, "value" to item.key)),
                            )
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
private fun RenderSplitButton(
    node: A2uiNode.SplitButtonNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val container = toneContainerColor(node.tone)
    val content = toneOnContainerColor(node.tone)
    CpSplitButton(
        onLeadingClick = { node.primaryAction?.let { onDispatch(surface.id, node.id, it) } },
        leadingContent = {
            node.primaryIcon?.let { icon ->
                Icon(icon.toImageVector(), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            CpText(
                text = interpolate(node.primaryLabel, surface),
                style = CpTextStyles.labelLargeEmphasized,
                maxLines = 1,
            )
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
            containerColor = container,
            contentColor = content,
        ),
    )
}

@Composable
private fun RenderSlider(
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

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cpNestedSurface(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    text = interpolate(node.label, surface),
                    style = MaterialTheme.typography.labelLarge,
                )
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
                        onDispatch(
                            surface.id,
                            node.id,
                            A2uiActionSpec("update_data", mapOf("path" to path, "value" to actual)),
                        )
                    }
                },
                onValueChangeFinished = {
                    node.action?.let { action ->
                        val actual = node.bindPath?.let { path ->
                            (surface.dataModel[normalizePointer(path)] as? Number)?.toFloat()
                        } ?: boundValue
                        onDispatch(
                            surface.id,
                            node.id,
                            action.copy(context = action.context + ("value" to actual)),
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun RenderSwitch(
    node: A2uiNode.SwitchNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val checked = resolveBoolBinding(node.bindPath, surface, node.checked)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cpNestedSurface(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = interpolate(node.label, surface),
                    style = MaterialTheme.typography.titleSmall,
                )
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
                        onDispatch(
                            surface.id,
                            node.id,
                            A2uiActionSpec("update_data", mapOf("path" to path, "value" to next)),
                        )
                    }
                    node.action?.let { action ->
                        onDispatch(
                            surface.id,
                            node.id,
                            action.copy(context = action.context + ("checked" to next)),
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun RenderTrackList(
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

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!node.title.isNullOrBlank()) {
            val title = interpolate(node.title, surface)
            CpText(
                text = title,
                style = CpExpTitle.sectionCompact(title),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        val playableIds = resolvedItems.mapNotNull { it.mediaId.takeIf(String::isNotBlank) }
        if (node.showBatchActions && playableIds.size > 1) {
            CpSplitButton(
                onLeadingClick = {
                    onDispatch(
                        surface.id,
                        node.id,
                        A2uiActionSpec("play_tracks", mapOf("mediaIds" to playableIds)),
                    )
                },
                leadingContent = {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    CpText(
                        text = node.playAllLabel ?: strings.djPlayAll,
                        style = CpTextStyles.labelLargeEmphasized,
                        maxLines = 1,
                    )
                },
                onTrailingClick = {
                    onDispatch(
                        surface.id,
                        node.id,
                        A2uiActionSpec("enqueue_all", mapOf("mediaIds" to playableIds)),
                    )
                },
                trailingContent = {
                    Icon(
                        Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = node.enqueueAllLabel ?: strings.djEnqueueAll,
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.fillMaxWidth().height(44.dp),
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
        ) {
            resolvedItems.forEachIndexed { index, item ->
                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val shape = rememberSegmentShape(
                    index = index,
                    total = resolvedItems.size,
                    pressed = pressed,
                )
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
private fun RenderTrackItem(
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
            context = mapOf(
                "mediaId" to spec.mediaId,
                "title" to spec.title,
                "artist" to spec.artist,
            ),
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
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 42.dp else 48.dp)
                    .aspectRatio(1f)
                    .clip(MaterialTheme.shapes.medium),
            ) {
                val artSize = if (compact) 42.dp else 48.dp
                CpArtworkImage(
                    request = rememberCoverImageRequest(spec.coverUrl, targetSizeDp = artSize),
                    contentDescription = spec.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    placeholder = { CpCoverPlaceholder(modifier = Modifier.fillMaxSize(), corner = 10.dp) },
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isPlayable) {
                        FilledTonalIconButton(
                            onClick = {
                                onDispatch(
                                    surface.id,
                                    "${nodeId}_enqueue",
                                    A2uiActionSpec("enqueue_track", mapOf("mediaId" to spec.mediaId)),
                                )
                            },
                            modifier = Modifier.size(34.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = cpNestedSurface(),
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = strings.djEnqueue,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    FilledTonalIconButton(
                        onClick = { onDispatch(surface.id, "${nodeId}_play", primaryAction) },
                        modifier = Modifier.size(34.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = if (isPlayable) Icons.Rounded.PlayArrow else Icons.Rounded.Search,
                            contentDescription = if (isPlayable) strings.djPlay else strings.djFindSimilar,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderEqPresetCard(
    node: A2uiNode.EqPresetCardNode,
    surface: A2uiSurfaceState,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    modifier: Modifier,
) {
    val activePreset = surface.dataModel[normalizePointer(node.bindPreset ?: "/eq/preset")]?.toString()?.lowercase()
    val isActive = if (activePreset != null) {
        activePreset == node.preset.trim().lowercase()
    } else {
        node.active
    }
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
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                if (isActive) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            // 5 段均衡器增益迷你柱状图，一眼分辨低频/人声/高频倾向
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
                    val x = idx * (barW + gap)
                    val y = size.height - barH
                    drawRoundRect(
                        color = barColor.copy(alpha = if (isActive) 0.95f else 0.72f),
                        topLeft = Offset(x, y),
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
private fun RenderQuickPromptRow(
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
                    onDispatch(
                        surface.id,
                        "${node.id}_$index",
                        A2uiActionSpec("send_prompt", context),
                    )
                },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                prompt.icon?.let { icon ->
                    Icon(icon.toImageVector(), contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                CpText(
                    text = interpolate(prompt.label, surface),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun resolveTrackSpec(spec: A2uiTrackItemSpec, surface: A2uiSurfaceState): A2uiTrackItemSpec {
    val verified = surface.verifiedTracks[spec.mediaId]
        ?: surface.verifiedTracks.values.firstOrNull { candidate ->
            spec.title.isNotBlank() &&
                candidate.title.equals(spec.title, ignoreCase = true) &&
                (spec.artist.isBlank() || candidate.artist.contains(spec.artist, ignoreCase = true))
        }
        ?: return spec
    return spec.copy(
        mediaId = verified.mediaId,
        title = spec.title.ifBlank { verified.title },
        artist = spec.artist.ifBlank { verified.artist },
        album = spec.album ?: verified.album,
        coverUrl = spec.coverUrl ?: verified.coverUrl,
        durationMs = if (spec.durationMs > 0L) spec.durationMs else verified.durationMs,
    )
}

private fun isNodeVisible(visibleIf: String?, surface: A2uiSurfaceState): Boolean {
    if (visibleIf.isNullOrBlank()) return true
    val raw = surface.dataModel[normalizePointer(visibleIf)] ?: return false
    return when (raw) {
        is Boolean -> raw
        is Number -> raw.toDouble() != 0.0
        is String -> raw.isNotBlank() && !raw.equals("false", ignoreCase = true)
        else -> true
    }
}

private fun resolveBoolBinding(path: String?, surface: A2uiSurfaceState, default: Boolean): Boolean {
    if (path.isNullOrBlank()) return default
    val raw = surface.dataModel[normalizePointer(path)] ?: return default
    return when (raw) {
        is Boolean -> raw
        is String -> raw.equals("true", ignoreCase = true)
        is Number -> raw.toInt() != 0
        else -> default
    }
}

private val TemplatePattern = Regex("""\$\{([^}]+)\}""")

internal fun interpolate(text: String, surface: A2uiSurfaceState): String {
    if (!text.contains("\${")) return text
    return TemplatePattern.replace(text) { match ->
        val pointer = normalizePointer(match.groupValues[1])
        surface.dataModel[pointer]?.toString() ?: ""
    }
}

@Composable
private fun cardPalette(
    variant: A2uiCardVariant,
    tone: A2uiTone,
): Triple<Color, Color, BorderStroke?> = when (variant) {
    A2uiCardVariant.HERO -> Triple(
        toneContainerColor(tone),
        toneOnContainerColor(tone),
        null,
    )
    A2uiCardVariant.TONAL -> Triple(
        cpSheetInnerSurface(),
        MaterialTheme.colorScheme.onSurface,
        null,
    )
    A2uiCardVariant.FILLED -> Triple(
        cpCardSurface(),
        MaterialTheme.colorScheme.onSurface,
        null,
    )
    A2uiCardVariant.NESTED -> Triple(
        cpNestedSurface(),
        MaterialTheme.colorScheme.onSurface,
        null,
    )
    A2uiCardVariant.ELEVATED -> Triple(
        MaterialTheme.colorScheme.surfaceContainerHigh,
        MaterialTheme.colorScheme.onSurface,
        null,
    )
    A2uiCardVariant.OUTLINED -> Triple(
        Color.Transparent,
        MaterialTheme.colorScheme.onSurface,
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    )
}

@Composable
private fun toneInkColor(tone: A2uiTone): Color = when (tone) {
    A2uiTone.DEFAULT -> MaterialTheme.colorScheme.onSurface
    A2uiTone.MUTED -> MaterialTheme.colorScheme.onSurfaceVariant
    A2uiTone.PRIMARY -> MaterialTheme.colorScheme.primary
    A2uiTone.SECONDARY -> MaterialTheme.colorScheme.secondary
    A2uiTone.TERTIARY -> MaterialTheme.colorScheme.tertiary
    A2uiTone.ERROR -> MaterialTheme.colorScheme.error
}

@Composable
private fun toneContainerColor(tone: A2uiTone): Color = when (tone) {
    A2uiTone.DEFAULT, A2uiTone.MUTED -> cpNestedSurface()
    A2uiTone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer
    A2uiTone.SECONDARY -> MaterialTheme.colorScheme.secondaryContainer
    A2uiTone.TERTIARY -> MaterialTheme.colorScheme.tertiaryContainer
    A2uiTone.ERROR -> MaterialTheme.colorScheme.errorContainer
}

@Composable
private fun toneOnContainerColor(tone: A2uiTone): Color = when (tone) {
    A2uiTone.DEFAULT, A2uiTone.MUTED -> MaterialTheme.colorScheme.onSurface
    A2uiTone.PRIMARY -> MaterialTheme.colorScheme.onPrimaryContainer
    A2uiTone.SECONDARY -> MaterialTheme.colorScheme.onSecondaryContainer
    A2uiTone.TERTIARY -> MaterialTheme.colorScheme.onTertiaryContainer
    A2uiTone.ERROR -> MaterialTheme.colorScheme.onErrorContainer
}

@Composable
private fun A2uiShapeToken.toShape(): Shape = when (this) {
    A2uiShapeToken.EXTRA_SMALL -> MaterialTheme.shapes.extraSmall
    A2uiShapeToken.SMALL -> MaterialTheme.shapes.small
    A2uiShapeToken.MEDIUM -> MaterialTheme.shapes.medium
    A2uiShapeToken.LARGE -> MaterialTheme.shapes.large
    A2uiShapeToken.LARGE_INCREASED -> MaterialTheme.shapes.largeIncreased
    A2uiShapeToken.EXTRA_LARGE -> MaterialTheme.shapes.extraLarge
    A2uiShapeToken.PILL -> CpShapes.full
}

private fun A2uiShapePreset.toPolygon(): RoundedPolygon = when (this) {
    A2uiShapePreset.ROUNDED -> MaterialShapes.Pill
    A2uiShapePreset.CIRCLE -> MaterialShapes.Oval
    A2uiShapePreset.COOKIE -> MaterialShapes.Cookie9Sided
    A2uiShapePreset.CLOVER -> MaterialShapes.Cookie4Sided
    A2uiShapePreset.SUNNY -> MaterialShapes.Sunny
    A2uiShapePreset.ARCH -> MaterialShapes.Pentagon
    A2uiShapePreset.SOFT_BOOM -> MaterialShapes.SoftBurst
}

private fun A2uiSpacingScale.toDp(): Dp = when (this) {
    A2uiSpacingScale.NONE -> 0.dp
    A2uiSpacingScale.XS -> 4.dp
    A2uiSpacingScale.SM -> 8.dp
    A2uiSpacingScale.MD -> 12.dp
    A2uiSpacingScale.LG -> 18.dp
}

private fun A2uiAlign.toHorizontalAlignment(): Alignment.Horizontal = when (this) {
    A2uiAlign.START -> Alignment.Start
    A2uiAlign.CENTER -> Alignment.CenterHorizontally
    A2uiAlign.END -> Alignment.End
    A2uiAlign.STRETCH -> Alignment.Start
}

private fun A2uiAlign.toVerticalAlignment(): Alignment.Vertical = when (this) {
    A2uiAlign.START -> Alignment.Top
    A2uiAlign.CENTER, A2uiAlign.STRETCH -> Alignment.CenterVertically
    A2uiAlign.END -> Alignment.Bottom
}

private fun verticalArrangementFor(justify: A2uiJustify, spacing: Dp): Arrangement.Vertical = when (justify) {
    A2uiJustify.CENTER -> Arrangement.spacedBy(spacing, Alignment.CenterVertically)
    A2uiJustify.END -> Arrangement.spacedBy(spacing, Alignment.Bottom)
    A2uiJustify.SPACE_BETWEEN -> Arrangement.SpaceBetween
    A2uiJustify.SPACE_AROUND -> Arrangement.SpaceAround
    A2uiJustify.START -> Arrangement.spacedBy(spacing)
}

private fun horizontalArrangementFor(justify: A2uiJustify, spacing: Dp): Arrangement.Horizontal = when (justify) {
    A2uiJustify.CENTER -> Arrangement.spacedBy(spacing, Alignment.CenterHorizontally)
    A2uiJustify.END -> Arrangement.spacedBy(spacing, Alignment.End)
    A2uiJustify.SPACE_BETWEEN -> Arrangement.SpaceBetween
    A2uiJustify.SPACE_AROUND -> Arrangement.SpaceAround
    A2uiJustify.START -> Arrangement.spacedBy(spacing)
}

private fun A2uiIconToken.toImageVector(): ImageVector = when (this) {
    A2uiIconToken.AUTO_AWESOME -> Icons.Rounded.AutoAwesome
    A2uiIconToken.PLAY -> Icons.Rounded.PlayArrow
    A2uiIconToken.QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
    A2uiIconToken.SEARCH -> Icons.Rounded.Search
    A2uiIconToken.EQUALIZER -> Icons.Rounded.Equalizer
    A2uiIconToken.MUSIC -> Icons.Rounded.MusicNote
    A2uiIconToken.INSIGHTS -> Icons.Rounded.Insights
    A2uiIconToken.SPARK -> Icons.Rounded.Bolt
    A2uiIconToken.TUNE -> Icons.Rounded.Tune
    A2uiIconToken.HEADPHONES -> Icons.Rounded.Headphones
    A2uiIconToken.HEART -> Icons.Rounded.Favorite
    A2uiIconToken.SHUFFLE -> Icons.Rounded.Shuffle
    A2uiIconToken.ADD -> Icons.Rounded.Add
    A2uiIconToken.CHECK -> Icons.Rounded.Check
    A2uiIconToken.CHEVRON_RIGHT -> Icons.Rounded.ChevronRight
    A2uiIconToken.INFO -> Icons.Rounded.Info
    A2uiIconToken.NIGHT -> Icons.Rounded.NightsStay
    A2uiIconToken.VOCAL -> Icons.Rounded.Mic
    A2uiIconToken.BASS -> Icons.Rounded.GraphicEq
    A2uiIconToken.BRIGHT -> Icons.Rounded.WbSunny
}

private fun formatTrackTime(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1_000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
