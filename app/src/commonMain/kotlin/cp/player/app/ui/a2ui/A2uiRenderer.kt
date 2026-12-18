@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)

package cp.player.app.ui.a2ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AiStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpShimmerBox
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import kotlinx.coroutines.launch

/**
 * 自研 M3E A2UI 渲染宿主与容器调度。
 *
 * 内容/交互组件拆至 `A2uiContentNodes.kt`，曲目/EQ/快捷指令组件拆至 `A2uiMediaNodes.kt`，
 * 样式与绑定辅助拆至 `A2uiStyleTokens.kt`。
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
        if (runtime.isGenerating) A2uiSurfaceSkeleton(modifier = modifier) else emptyContent()
        return
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                        A2uiSurfaceRoot(currentSurface, strings, expressiveMotion = true, onDispatch = dispatch)
                    }
                } else {
                    A2uiSurfaceRoot(surface, strings, expressiveMotion = false, onDispatch = dispatch)
                }
            }
        }
    }
}

@Composable
private fun A2uiSurfaceSkeleton(modifier: Modifier = Modifier) {
    val base = cpNestedSurface()
    val highlight = MaterialTheme.colorScheme.surfaceBright
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    RenderNode(rootNode, surface, strings, expressiveMotion, onDispatch, depth = 0)
}

@Composable
internal fun RenderNode(
    node: A2uiNode,
    surface: A2uiSurfaceState,
    strings: AiStrings,
    expressiveMotion: Boolean,
    onDispatch: (String, String, A2uiActionSpec) -> Unit,
    depth: Int,
    modifier: Modifier = Modifier,
) {
    if (depth > 24 || !isNodeVisible(node.visibleIf, surface)) return

    when (node) {
        is A2uiNode.ColumnNode -> Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = verticalArrangementFor(node.justify, node.spacing.toDp()),
            horizontalAlignment = node.align.toHorizontalAlignment(),
        ) {
            node.children.forEach { childId ->
                surface.nodes[childId]?.let { child ->
                    RenderNode(child, surface, strings, expressiveMotion, onDispatch, depth + 1)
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
                    RenderNode(child, surface, strings, expressiveMotion, onDispatch, depth + 1, childModifier)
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
                    RenderNode(child, surface, strings, expressiveMotion, onDispatch, depth + 1)
                }
            }
        }

        is A2uiNode.GridNode -> {
            val cols = node.columns.coerceIn(1, 4)
            val gap = node.spacing.toDp()
            Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
                node.children.chunked(cols).forEach { rowChildren ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        rowChildren.forEach { childId ->
                            val child = surface.nodes[childId]
                            if (child != null) {
                                RenderNode(child, surface, strings, expressiveMotion, onDispatch, depth + 1, Modifier.weight(1f))
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                        repeat(cols - rowChildren.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        is A2uiNode.CardNode -> RenderCard(node, surface, strings, expressiveMotion, onDispatch, depth, modifier)
        is A2uiNode.SectionNode -> RenderSection(node, surface, strings, expressiveMotion, onDispatch, depth, modifier)
        is A2uiNode.DividerNode -> HorizontalDivider(
            modifier = modifier.fillMaxWidth().then(if (node.inset) Modifier.padding(horizontal = 16.dp) else Modifier),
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
        is A2uiNode.TrackListNode -> RenderTrackList(node, surface, strings, onDispatch, modifier)
        is A2uiNode.EqPresetCardNode -> RenderEqPresetCard(node, surface, onDispatch, modifier)
        is A2uiNode.QuickPromptRowNode -> RenderQuickPromptRow(node, surface, onDispatch, modifier)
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
        Modifier.cpBounceClickable(shape = shape) { onDispatch(surface.id, node.id, action) }
    } ?: Modifier

    Surface(
        modifier = modifier.fillMaxWidth().then(clickModifier),
        shape = shape,
        color = container,
        contentColor = contentColor,
        border = border,
    ) {
        Column(modifier = Modifier.padding(node.paddingDp.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            node.childIds.forEach { childId ->
                surface.nodes[childId]?.let { child ->
                    RenderNode(child, surface, strings, expressiveMotion, onDispatch, depth + 1)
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

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    A2uiActionSpec("update_data", mapOf("path" to expandedPath, "value" to !expanded)),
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
                        RenderNode(child, surface, strings, expressiveMotion, onDispatch, depth + 1)
                    }
                }
            }
        }
    }
}
