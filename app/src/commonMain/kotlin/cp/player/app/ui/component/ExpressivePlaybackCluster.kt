@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.DesktopShell

private val CpEqualizerBarMaxHeight = 10.dp
private const val CpEqualizerBarLowFraction = 3f / 10f
private const val CpEqualizerDotFraction = 2f / 10f

/**
 * 「正在播放」均衡器 —— 三根循环跳动的短棒（暂停时塌成三个点）。
 */
@Composable
fun CpPlayingEqualizer(
    modifier: Modifier = Modifier,
    barColor: Color = Color.White,
    scrimColor: Color = Color.Black.copy(alpha = 0.55f),
    isPlaying: Boolean = true,
) {
    Row(
        modifier = modifier
            .background(scrimColor, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 3.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (isPlaying && !DesktopShell.isWindowHidden) {
            val transition = rememberInfiniteTransition(label = "cpEq")
            repeat(3) { index ->
                val scale = transition.animateFloat(
                    initialValue = CpEqualizerBarLowFraction,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(
                            durationMillis = 480 + index * 140,
                            easing = FastOutSlowInEasing,
                        ),
                        repeatMode = RepeatMode.Reverse,
                        initialStartOffset = StartOffset(index * 160),
                    ),
                    label = "cpEqBar$index",
                )
                CpEqualizerBar(scale, barColor)
            }
        } else {
            val dotScale = remember { mutableStateOf(CpEqualizerDotFraction) }
            repeat(3) { CpEqualizerBar(dotScale, barColor) }
        }
    }
}

@Composable
private fun CpEqualizerBar(
    scale: State<Float>,
    barColor: Color,
) {
    Box(
        Modifier
            .width(2.dp)
            .height(CpEqualizerBarMaxHeight)
            .graphicsLayer {
                scaleY = scale.value
                transformOrigin = TransformOrigin(0.5f, 1f)
            }
            .background(barColor, RoundedCornerShape(1.dp)),
    )
}

/**
 * AOSP 16 M3E Expressive 播放 / 暂停按钮。
 *
 * 对齐 Android 16 SystemUI 媒体控件形态语义：
 * - 暂停态：正圆胶囊（柔和、邀请点击起播）；
 * - 播放态：圆角方（`size * 0.30f`，充满张力的活跃方块）；
 * - 按压态：圆角进一步收紧至 `size * 0.24f` 并叠加图标微缩回弹。
 */
@Composable
fun CpPlayPauseButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    enabled: Boolean = true,
    isLoading: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val latched = rememberPressLatch(pressed, holdMillis = 120L)
    val haptics = LocalCpHaptics.current

    val idleCorner = if (isPlaying) size * 0.30f else size / 2f
    val corner by animateDpAsState(
        targetValue = if (latched) size * 0.24f else idleCorner,
        animationSpec = CpMotion.spatialFast(),
        label = "cpPlayCorner",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (latched) 0.86f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "cpPlayIconScale",
    )

    Surface(
        onClick = {
            haptics.perform(CpHaptic.Confirm)
            onClick()
        },
        modifier = modifier
            .size(size)
            .cpPressScale(interaction, pressedScale = 0.96f),
        enabled = enabled,
        shape = cp.player.app.ui.theme.rememberCpCornerShape(corner.coerceAtLeast(0.dp)),
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interaction,
    ) {
        Box(Modifier.fillMaxWidth().height(size), contentAlignment = Alignment.Center) {
            if (isLoading) {
                CpLoadingIndicator(
                    modifier = Modifier.size(size * 0.52f),
                    color = contentColor,
                )
            } else {
                val effectsFast = CpMotion.effectsFast<Float>()
                val spatialFast = CpMotion.spatialFast<Float>()
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        (fadeIn(effectsFast) + scaleIn(spatialFast, initialScale = 0.72f)) togetherWith
                            (fadeOut(effectsFast) + scaleOut(spatialFast, targetScale = 0.72f))
                    },
                    label = "cpPlayPauseIcon",
                ) { playing ->
                    val playerStrings = cpStrings().player
                    Icon(
                        imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = playerStrings.playOrPause(playing),
                        modifier = Modifier
                            .size(size * 0.46f)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                    )
                }
            }
        }
    }
}

/** 连通图标动作组的一项。 */
data class CpConnectedIconAction(
    val icon: ImageVector,
    val contentDescription: String,
    val onClick: () -> Unit,
    val selected: Boolean? = null,
)

/**
 * M3E 连通图标按钮组（外端大圆角胶囊、相邻内侧 6dp 紧缝，按压时内角弹性舒张）。
 */
@Composable
fun CpExpressiveConnectedIconCluster(
    actions: List<CpConnectedIconAction>,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 48.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    selectedContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    selectedContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    if (actions.isEmpty()) return
    val outerRadius = buttonSize / 2
    val innerRest = 6.dp
    val innerPressed = 14.dp
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEachIndexed { index, action ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val innerCorner by animateDpAsState(
                targetValue = if (pressed || action.selected == true) innerPressed else innerRest,
                animationSpec = CpMotion.spatialFast(),
                label = "cpConnectedIconCorner$index",
            )
            val bg by animateColorAsState(
                targetValue = if (action.selected == true) selectedContainerColor else containerColor,
                animationSpec = CpMotion.effectsFast(),
                label = "cpConnectedIconBg$index",
            )
            val ink by animateColorAsState(
                targetValue = if (action.selected == true) selectedContentColor else contentColor,
                animationSpec = CpMotion.effectsFast(),
                label = "cpConnectedIconInk$index",
            )
            val startR = if (index == 0) outerRadius else innerCorner
            val endR = if (index == actions.lastIndex) outerRadius else innerCorner
            val shape = cp.player.app.ui.theme.rememberCpCornerShape(
                topStart = startR,
                topEnd = endR,
                bottomEnd = endR,
                bottomStart = startR,
            )
            Surface(
                onClick = action.onClick,
                modifier = Modifier
                    .size(buttonSize)
                    .semantics {
                        role = Role.Button
                        action.selected?.let { selected = it }
                        contentDescription = action.contentDescription
                    }
                    .cpPressScale(interaction, pressedScale = 0.92f),
                shape = shape,
                color = bg,
                contentColor = ink,
                interactionSource = interaction,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val iconEnterFade = CpMotion.effectsFast<Float>()
                    val iconExitFade = CpMotion.effectsFast<Float>()
                    val iconEnterScale = CpMotion.spatialFast<Float>()
                    val iconExitScale = CpMotion.spatialFast<Float>()
                    AnimatedContent(
                        targetState = action.icon,
                        transitionSpec = {
                            (fadeIn(iconEnterFade) + scaleIn(iconEnterScale, initialScale = 0.82f)) togetherWith
                                (fadeOut(iconExitFade) + scaleOut(iconExitScale, targetScale = 0.82f))
                        },
                        label = "cpConnectedIconMorph$index",
                    ) { currentIcon ->
                        Icon(currentIcon, contentDescription = null, modifier = Modifier.size(minOf(buttonSize / 2, 24.dp)))
                    }
                }
            }
        }
    }
}

/**
 * 播放和暂停使用 primary，前后切歌按钮使用 secondaryContainer。
 */
@Composable
fun CpExpressiveTransportCluster(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    buttonHeight: Dp = if (compact) 64.dp else 74.dp,
) {
    val s = cpStrings().player
    val colors = MaterialTheme.colorScheme
    val haptics = LocalCpHaptics.current
    val resolvedHeight = buttonHeight.coerceIn(52.dp, 84.dp)
    val playIconSize = (resolvedHeight * 0.48f).coerceIn(26.dp, 38.dp)
    val skipIconSize = (resolvedHeight * 0.39f).coerceIn(24.dp, 30.dp)

    val sideBg = colors.secondaryContainer
    val sideInk = colors.onSecondaryContainer
    val centerBg = colors.primary
    val centerInk = colors.onPrimary

    val prevInteraction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }

    val prevPressed by prevInteraction.collectIsPressedAsState()
    val playPressed by playInteraction.collectIsPressedAsState()
    val nextPressed by nextInteraction.collectIsPressedAsState()

    val prevLatched = rememberPressLatch(prevPressed)
    val playLatched = rememberPressLatch(playPressed)
    val nextLatched = rememberPressLatch(nextPressed)

    val weightSpec = CpMotion.spatialFast<Float>()
    val prevWeight by animateFloatAsState(
        targetValue = when {
            prevLatched -> 1.04f
            playLatched -> 0.83f
            nextLatched -> 0.86f
            else -> 0.90f
        },
        animationSpec = weightSpec,
        label = "cpExpressivePrevWeight",
    )
    val playWeight by animateFloatAsState(
        targetValue = when {
            playLatched -> 1.54f
            prevLatched || nextLatched -> 1.30f
            else -> 1.40f
        },
        animationSpec = weightSpec,
        label = "cpExpressivePlayWeight",
    )
    val nextWeight by animateFloatAsState(
        targetValue = when {
            nextLatched -> 1.04f
            playLatched -> 0.83f
            prevLatched -> 0.86f
            else -> 0.90f
        },
        animationSpec = weightSpec,
        label = "cpExpressiveNextWeight",
    )

    val cornerSpec = CpMotion.spatialFast<Dp>()
    val prevCorner by animateDpAsState(
        targetValue = if (prevLatched) resolvedHeight * 0.24f else resolvedHeight * 0.50f,
        animationSpec = cornerSpec,
        label = "cpExpressivePrevCorner",
    )
    // AOSP 16 SystemUI 媒体控件标志性状态形变：播放中呈雕塑圆角方，暂停时舒展为全圆胶囊，按压进一步收紧。
    val playCorner by animateDpAsState(
        targetValue = when {
            playLatched -> resolvedHeight * 0.22f
            isPlaying -> resolvedHeight * 0.28f
            else -> resolvedHeight * 0.50f
        },
        animationSpec = cornerSpec,
        label = "cpExpressivePlayCorner",
    )
    val nextCorner by animateDpAsState(
        targetValue = if (nextLatched) resolvedHeight * 0.24f else resolvedHeight * 0.50f,
        animationSpec = cornerSpec,
        label = "cpExpressiveNextCorner",
    )
    val playIconScale by animateFloatAsState(
        targetValue = if (playLatched) 0.88f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "cpExpressivePlayScale",
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveSkipPill(
            icon = Icons.Rounded.SkipPrevious,
            contentDescription = s.previousTrack,
            onClick = {
                haptics.perform(CpHaptic.Tick)
                onPrevious()
            },
            height = resolvedHeight,
            corner = prevCorner,
            leading = true,
            iconSize = skipIconSize,
            interactionSource = prevInteraction,
            containerColor = sideBg,
            contentColor = sideInk,
            modifier = Modifier.weight(prevWeight),
        )

        Surface(
            onClick = {
                haptics.perform(CpHaptic.Confirm)
                onTogglePlay()
            },
            modifier = Modifier
                .weight(playWeight)
                .height(resolvedHeight)
                .semantics {
                    role = Role.Button
                    contentDescription = s.playOrPause(isPlaying)
                }
                .cpPressScale(playInteraction, pressedScale = 0.96f),
            shape = cp.player.app.ui.theme.rememberCpCornerShape(playCorner.coerceAtLeast(0.dp)),
            color = centerBg,
            contentColor = centerInk,
            interactionSource = playInteraction,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isBuffering) {
                    CpLoadingIndicator(Modifier.size((playIconSize * 0.85f).coerceAtLeast(24.dp)), color = centerInk)
                } else {
                    val effectsFast = CpMotion.effectsFast<Float>()
                    val spatialFast = CpMotion.spatialFast<Float>()
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            (fadeIn(effectsFast) + scaleIn(spatialFast, initialScale = 0.72f)) togetherWith
                                (fadeOut(effectsFast) + scaleOut(spatialFast, targetScale = 0.72f))
                        },
                        label = "cpExpressivePlayIcon",
                    ) { playing ->
                        Icon(
                            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier
                                .size(playIconSize)
                                .graphicsLayer {
                                    scaleX = playIconScale
                                    scaleY = playIconScale
                                },
                        )
                    }
                }
            }
        }

        ExpressiveSkipPill(
            icon = Icons.Rounded.SkipNext,
            contentDescription = s.nextTrack,
            onClick = {
                haptics.perform(CpHaptic.Tick)
                onNext()
            },
            height = resolvedHeight,
            corner = nextCorner,
            leading = false,
            iconSize = skipIconSize,
            interactionSource = nextInteraction,
            containerColor = sideBg,
            contentColor = sideInk,
            modifier = Modifier.weight(nextWeight),
        )
    }
}

@Composable
private fun ExpressiveSkipPill(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    height: Dp,
    corner: Dp,
    leading: Boolean,
    iconSize: Dp,
    interactionSource: MutableInteractionSource,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val outer = corner.coerceAtLeast(0.dp)
    val inner = (height * 0.14f).coerceIn(6.dp, 12.dp)
    val start = if (leading) outer else inner
    val end = if (leading) inner else outer
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(height)
            .semantics { role = Role.Button }
            .cpPressScale(interactionSource, pressedScale = 0.96f),
        shape = cp.player.app.ui.theme.rememberCpCornerShape(start, end, end, start),
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interactionSource,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(iconSize))
        }
    }
}

/** 底部悬浮胶囊坞里的一项切换或动作。 */
data class CpDockPillAction(
    val icon: ImageVector,
    val contentDescription: String,
    val onClick: () -> Unit,
    val selected: Boolean = false,
)
