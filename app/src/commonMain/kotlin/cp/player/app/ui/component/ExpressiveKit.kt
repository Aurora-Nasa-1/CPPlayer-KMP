@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.PageRefreshRegistry

/**
 * M3 Expressive 组件套件（形状、选择器、动作组、交互修饰符与刷新容器）。
 *
 * 进度条/滑杆拆至 `ExpressiveProgressAndSeek.kt`，播放状态与走带控件拆至 `ExpressivePlaybackCluster.kt`。
 */

private val Cookie9StaticMorph = Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Cookie9Sided)
private val Cookie12StaticMorph = Morph(MaterialShapes.Cookie12Sided, MaterialShapes.Cookie12Sided)
private val SunnyStaticMorph = Morph(MaterialShapes.Sunny, MaterialShapes.Sunny)

private fun staticMorphShape(morph: Morph, progress: Float = 0f): Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress, Path())
        val bounds = path.getBounds()
        if (bounds.width > 0f && bounds.height > 0f) {
            path.transform(
                Matrix().apply {
                    scale(size.width / bounds.width, size.height / bounds.height)
                    translate(-bounds.left, -bounds.top)
                },
            )
        }
        return Outline.Generic(path)
    }
}

val CpCookie9Shape: Shape = staticMorphShape(Cookie9StaticMorph)
val CpCookie12Shape: Shape = staticMorphShape(Cookie12StaticMorph)
val CpSunnyShape: Shape = staticMorphShape(SunnyStaticMorph)

fun cpSwitchThumbContent(checked: Boolean): (@Composable () -> Unit)? = if (checked) {
    {
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = null,
            modifier = Modifier.size(SwitchDefaults.IconSize),
        )
    }
} else {
    null
}

@Composable
fun MorphingShape(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    from: RoundedPolygon = MaterialShapes.Cookie9Sided,
    to: RoundedPolygon = MaterialShapes.Clover4Leaf,
    periodMillis: Int = 3200,
) {
    val morph = remember(from, to) { Morph(from, to) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(from, to, periodMillis) {
        while (true) {
            progress.animateTo(1f, tween(periodMillis, easing = LinearEasing))
            progress.animateTo(0f, tween(periodMillis, easing = LinearEasing))
        }
    }
    Canvas(modifier) {
        val path = morph.toPath(progress.value, Path())
        val matrix = Matrix().apply {
            scale(size.width / 2f, size.height / 2f)
            translate(1f, 1f)
        }
        path.transform(matrix)
        drawPath(path, color)
    }
}

@Composable
fun CpExpressiveArtwork(
    modifier: Modifier = Modifier,
    active: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val morph = remember { Morph(MaterialShapes.Cookie4Sided, MaterialShapes.Cookie9Sided) }
    val fraction by animateFloatAsState(
        if (active) 1f else 0f,
        animationSpec = CpMotion.spatial(),
        label = "artworkShape",
    )
    val shape = remember(morph, fraction) { staticMorphShape(morph, fraction) }
    Box(modifier.clip(shape), content = content)
}

@Composable
fun CpMorphingPlaylistCover(
    active: Boolean,
    modifier: Modifier = Modifier,
    idleShape: Shape = MaterialTheme.shapes.medium,
    content: @Composable BoxScope.() -> Unit,
) {
    val morph = remember { Morph(MaterialShapes.Square, MaterialShapes.Cookie9Sided) }
    val fraction by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = CpMotion.spatial(),
        label = "playlistCoverMorph",
    )
    val morphedShape = remember(morph, fraction, idleShape) {
        if (fraction <= 0.005f) idleShape else staticMorphShape(morph, fraction)
    }
    Box(modifier.clip(morphedShape), content = content)
}

@Composable
private fun cpToggleButtonColors(containerColor: Color = cpCardSurface()) =
    ToggleButtonDefaults.colors(
        containerColor = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** Connected selection, with official checked/pressed shape transitions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpConnectedChoice(
    selectedIndex: Int,
    labels: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector?> = emptyList(),
    iconOnly: Boolean = false,
    containerColor: Color = cpCardSurface(),
) {
    val buttonColors = cpToggleButtonColors(containerColor)
    val scroll = rememberScrollState()
    val direction = LocalLayoutDirection.current
    var activeBounds by remember(selectedIndex, direction) { mutableStateOf<IntRange?>(null) }
    // 按实际宽度揭示当前项。各项字长不同，按索引等分滚动距离会遮挡长标签。
    LaunchedEffect(activeBounds, scroll.viewportSize, scroll.maxValue) {
        val bounds = activeBounds ?: return@LaunchedEffect
        val viewport = scroll.viewportSize
        if (viewport <= 0 || scroll.maxValue <= 0) return@LaunchedEffect
        val remaining = viewport - (bounds.last - bounds.first)
        val target = scroll.value.coerceIn(bounds.first - remaining.coerceAtLeast(0), bounds.first)
        if (target != scroll.value) scroll.scrollTo(target)
    }
    Row(
        modifier = modifier.selectableGroup().horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val checked = index == selectedIndex
            val icon = icons.getOrNull(index)
            val compact = iconOnly && icon != null
            val button: @Composable () -> Unit = {
                ToggleButton(
                    checked = checked,
                    onCheckedChange = { onSelect(index) },
                    modifier = Modifier.widthIn(min = 48.dp).semantics {
                        role = Role.RadioButton
                        selected = checked
                    },
                    contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 14.dp, vertical = 8.dp),
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    colors = buttonColors,
                ) {
                    if (icon != null) Icon(icon, if (compact) label else null, Modifier.size(18.dp))
                    if (!compact && label.isNotBlank()) {
                        if (icon != null) Spacer(Modifier.width(6.dp))
                        CpText(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            val position = if (!checked) Modifier else Modifier.onGloballyPositioned { coordinates ->
                val width = coordinates.size.width
                val x = coordinates.positionInParent().x.toInt()
                val start = if (direction == LayoutDirection.Ltr) x else {
                    (coordinates.parentLayoutCoordinates?.size?.width ?: return@onGloballyPositioned) - x - width
                }
                activeBounds = start..(start + width)
            }
            Box(position.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                if (compact) {
                    CpHoverReveal(fullText = label, placement = CpHoverRevealPlacement.Above) { button() }
                } else {
                    button()
                }
            }
        }
    }
}

/** One destination in [CpViewSwitcher]. */
data class CpViewSwitcherItem(
    val label: String,
    val icon: ImageVector,
    val badge: String? = null,
    val enabled: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpViewSwitcher(
    items: List<CpViewSwitcherItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    containerColor: Color = cpCardSurface(),
) {
    val buttonColors = cpToggleButtonColors(containerColor)
    val unselectedBadgeBg = if (containerColor == cpNestedSurface() || containerColor == cpSheetInnerSurface()) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
    } else {
        cpNestedSurface()
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        items.forEachIndexed { index, item ->
            val checked = selectedIndex == index
            ToggleButton(
                checked = checked,
                onCheckedChange = { onSelect(index) },
                enabled = item.enabled,
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = buttonColors,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = if (compact) 62.dp else 48.dp),
                contentPadding = PaddingValues(
                    horizontal = if (compact) 4.dp else 12.dp,
                    vertical = if (compact) 6.dp else 8.dp,
                ),
            ) {
                if (compact) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CpText(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                            item.badge?.let { SwitcherBadge(it, checked, unselectedBadgeBg) }
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                        item.badge?.let {
                            Spacer(Modifier.width(6.dp))
                            SwitcherBadge(it, checked, unselectedBadgeBg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitcherBadge(
    text: String,
    checked: Boolean,
    unselectedColor: Color = cpNestedSurface(),
) {
    val contentInk = LocalContentColor.current
    Surface(
        shape = CircleShape,
        color = if (checked) contentInk.copy(alpha = 0.16f) else unselectedColor,
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (checked) contentInk else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
fun CpCoverPlaceholder(
    modifier: Modifier = Modifier,
    corner: Dp = 20.dp,
    animated: Boolean = false,
) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val gradientTop = MaterialTheme.colorScheme.primaryContainer
    val gradientBottom = MaterialTheme.colorScheme.tertiaryContainer
    val backgroundBrush = remember(gradientTop, gradientBottom) {
        Brush.linearGradient(listOf(gradientTop, gradientBottom))
    }
    Box(
        modifier = modifier
            .clip(cp.player.app.ui.theme.rememberCpCornerShape(corner))
            .background(backgroundBrush),
        contentAlignment = Alignment.Center,
    ) {
        if (animated) {
            MorphingShape(
                modifier = Modifier.fillMaxSize(0.42f),
                color = ink.copy(alpha = 0.45f),
            )
        } else {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = ink.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxSize(0.40f),
            )
        }
    }
}

@Composable
fun CpFloatingToolbar(
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    vibrant: Boolean = false,
    containerColor: Color = cpElevatedSurface(),
    content: @Composable RowScope.() -> Unit,
) {
    HorizontalFloatingToolbar(
        expanded = expanded,
        modifier = modifier,
        colors = if (vibrant) {
            FloatingToolbarDefaults.vibrantFloatingToolbarColors()
        } else {
            FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = containerColor,
            )
        },
        content = content,
    )
}

@Composable
fun CpSplitButton(
    onLeadingClick: () -> Unit,
    leadingContent: @Composable RowScope.() -> Unit,
    onTrailingClick: () -> Unit,
    trailingContent: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingWidth: Dp? = null,
    colors: ButtonColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
) {
    val spacing = SplitButtonDefaults.Spacing
    BoxWithConstraints(modifier = modifier) {
        val totalWidth = maxWidth
        val isFullWidth = totalWidth > 0.dp && totalWidth != Dp.Infinity
        val isFixedHeight = maxHeight > 0.dp && maxHeight != Dp.Infinity
        val containerHeight = if (isFixedHeight) maxHeight else SplitButtonDefaults.MediumContainerHeight
        val actualTrailingWidth = trailingWidth ?: if (totalWidth >= 300.dp) 76.dp else 64.dp
        val leadingModifier = if (isFullWidth) {
            Modifier.width((totalWidth - actualTrailingWidth - spacing).coerceAtLeast(0.dp))
        } else {
            Modifier
        }.then(if (isFixedHeight) Modifier.fillMaxHeight() else Modifier.height(containerHeight))
        val trailingModifier = (if (isFullWidth) {
            Modifier.width(actualTrailingWidth)
        } else {
            Modifier
        }).then(if (isFixedHeight) Modifier.fillMaxHeight() else Modifier.height(containerHeight))

        val leadingShapes = SplitButtonDefaults.leadingButtonShapesFor(containerHeight)
        val trailingShapes = SplitButtonDefaults.trailingButtonShapesFor(containerHeight)
        val leadingPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(containerHeight)
        val trailingPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(containerHeight)

        SplitButtonLayout(
            leadingButton = {
                SplitButtonDefaults.LeadingButton(
                    onClick = onLeadingClick,
                    enabled = enabled,
                    modifier = leadingModifier,
                    colors = colors,
                    shapes = leadingShapes,
                    contentPadding = leadingPadding,
                ) { leadingContent() }
            },
            trailingButton = {
                SplitButtonDefaults.TrailingButton(
                    onClick = onTrailingClick,
                    enabled = enabled,
                    modifier = trailingModifier,
                    colors = colors,
                    shapes = trailingShapes,
                    contentPadding = trailingPadding,
                ) { trailingContent() }
            },
            modifier = if (isFixedHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(containerHeight),
            spacing = spacing,
        )
    }
}

@Composable
fun CpToggleChip(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    badge: String? = null,
    containerColor: Color = cpCardSurface(),
) {
    val unselectedBadgeColor = if (containerColor == cpNestedSurface()) cpPageSurface() else cpNestedSurface()
    ToggleButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = cpToggleButtonColors(containerColor),
    ) {
        ChipContent(
            icon = icon,
            label = label,
            badge = badge,
            checked = checked,
            unselectedBadgeColor = unselectedBadgeColor,
        )
    }
}

@Composable
private fun RowScope.ChipContent(
    icon: ImageVector?,
    label: String,
    badge: String?,
    checked: Boolean,
    unselectedBadgeColor: Color = cpNestedSurface(),
) {
    if (icon != null) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
    }
    CpText(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    if (badge != null) {
        val contentInk = LocalContentColor.current
        Spacer(Modifier.width(6.dp))
        Surface(
            shape = CircleShape,
            color = if (checked) contentInk.copy(alpha = 0.16f) else unselectedBadgeColor,
        ) {
            CpText(
                badge,
                style = MaterialTheme.typography.labelSmall,
                color = if (checked) contentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

data class CpActionGroupItem(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
)

@Composable
fun CpActionButtonGroup(
    items: List<CpActionGroupItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    Box(modifier) {
        ButtonGroup(overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) }) {
            items.forEach { item ->
                clickableItem(
                    onClick = item.onClick,
                    label = item.label,
                    enabled = item.enabled,
                    icon = { Icon(item.icon, null, Modifier.size(CpIconSize.inline)) },
                )
            }
        }
    }
}

@Composable
fun Modifier.cpPressScale(pressedScale: Float = 0.97f): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return cpPressScale(interactionSource, pressedScale)
}

@Composable
fun Modifier.cpPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "cpPressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun Modifier.cpBounceClickable(
    pressedScale: Float = 0.97f,
    shape: Shape? = null,
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .cpPressScale(interactionSource, pressedScale)
        .then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(
            interactionSource = interactionSource,
            indication = ripple(),
            onClick = onClick,
        )
}

@Composable
fun Modifier.cpExpressiveClip(radius: Dp = 28.dp): Modifier =
    this.clip(cp.player.app.ui.theme.rememberCpCornerShape(radius))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpRefreshablePage(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val surfaceActive = LocalKeyboardSurfaceActive.current
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    var isLaidOut by remember { mutableStateOf(false) }
    val refreshEntry = remember {
        PageRefreshRegistry.Entry(
            surfaceActive = surfaceActive,
            isVisibleAndLaidOut = isLaidOut,
            onRefresh = { currentOnRefresh() },
        )
    }
    SideEffect {
        refreshEntry.surfaceActive = surfaceActive
        refreshEntry.isVisibleAndLaidOut = isLaidOut
    }
    DisposableEffect(refreshEntry) {
        PageRefreshRegistry.register(refreshEntry)
        onDispose { PageRefreshRegistry.unregister(refreshEntry) }
    }
    val trackedModifier = modifier.onGloballyPositioned { coords ->
        isLaidOut = coords.isAttached && coords.size.width > 0 && coords.size.height > 0
    }
    if (isAndroidPlatform()) {
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            state = pullState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = trackedModifier,
        ) {
            content()
        }
    } else {
        val refresh = cpStrings().common.refresh
        val backItem = rememberBackContextMenuItem()
        val menuItems = remember(onRefresh, backItem, refresh) {
            buildList {
                if (backItem != null) add(backItem)
                add(CpContextMenuItem(refresh, Icons.Filled.Refresh, onClick = onRefresh))
            }
        }
        CpContextMenu(items = menuItems, modifier = trackedModifier, passive = true, content = content)
    }
}
