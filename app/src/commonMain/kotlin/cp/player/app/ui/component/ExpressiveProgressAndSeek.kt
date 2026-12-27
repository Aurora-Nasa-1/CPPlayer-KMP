@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.formatTimeMs
import cp.player.core.util.platformProperty
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * [CpSeekBar] 的总高。
 *
 * 拆开看：波形 16dp 居中（上下各留 20dp），顶部那 20dp 就是拖动时时间气泡的活动区，
 * 气泡高 18dp，与波形上沿留 2dp 缝。**改这个值必须同步改 [CpSeekBubbleHeight]**。
 */
private val CpSeekBarHeight = 56.dp

/** 拖动时间气泡的高度。见 [CpSeekBarHeight]。 */
private val CpSeekBubbleHeight = 18.dp

/**
 * 直线线性进度条（确定值）—— M3 Expressive 的非波形形态。
 */
@Composable
fun CpLinearProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.20f),
    animated: Boolean = true,
) {
    val safe = progress.coerceIn(0f, 1f)
    val shown by animateFloatAsState(
        targetValue = safe,
        animationSpec = if (animated) CpMotion.spatial() else tween(0),
        label = "cpLinearProgress",
    )
    LinearProgressIndicator(
        progress = { shown },
        modifier = modifier,
        color = color,
        trackColor = trackColor,
    )
}

/** 直线线性进度条（不确定态），统一收口 M3 封装。 */
@Composable
fun CpLinearProgressIndeterminate(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.20f),
) {
    LinearProgressIndicator(
        modifier = modifier,
        color = color,
        trackColor = trackColor,
    )
}

/**
 * 波形线性进度条（确定值）。
 *
 * ⚠️ 波纹流动（[waveFlowing]）只允许在「正在播放」的场景开启：非零 `waveSpeed` 会持续驱动逐帧重绘。
 */
@Composable
fun CpWavyProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.20f),
    animated: Boolean = true,
    waveFlowing: Boolean = false,
    amplitude: (Float) -> Float = CpWaveAmplitude,
) {
    val safe = progress.coerceIn(0f, 1f)
    val shown by animateFloatAsState(
        targetValue = safe,
        animationSpec = if (animated) CpMotion.spatial() else tween(0),
        label = "cpWavyProgress",
    )
    LinearWavyProgressIndicator(
        progress = { shown },
        modifier = modifier.height(CpWaveBarHeight),
        color = color,
        trackColor = trackColor,
        amplitude = amplitude,
        waveSpeed = if (waveFlowing && platformProperty("cp.wave.probe") != "off") {
            CpWaveFlowSpeed
        } else {
            CpWaveStaticSpeed
        },
    )
}

/** 波浪进度条的容器高度（[CpWavyProgress] 与 `CpWaveSeekBar` 共用）。 */
internal val CpWaveBarHeight = 16.dp

/** 波浪峰值振幅（0f..1f，相对容器高度）。 */
internal val CpWavePeakAmplitude = 0.6f

internal val CpWaveAmplitude: (Float) -> Float = { progress ->
    if (progress <= 0.02f || progress >= 0.98f) 0f else CpWavePeakAmplitude
}

private val CpWaveStaticSpeed = 0.dp
private val CpWaveFlowSpeed = WavyProgressIndicatorDefaults.LinearDeterminateWavelength

/** 波形线性进度条（不确定值 / 缓冲中）。 */
@Composable
fun CpWavyProgressIndeterminate(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.20f),
) {
    LinearWavyProgressIndicator(
        modifier = modifier.height(16.dp),
        color = color,
        trackColor = trackColor,
    )
}

/** 变形加载指示器（MaterialShapes 在多个形状之间来回变形）。 */
@Composable
fun CpLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    LoadingIndicator(modifier = modifier, color = color)
}

/**
 * 容器内变形加载指示器（AOSP 16 M3E `ContainedLoadingIndicator`）。
 *
 * 用于独立空白区或列表尾部的短时等待反馈：自带 48dp 圆形容器衬底，
 * 在深浅主题与复杂背景下都能清晰读出加载态。
 */
@Composable
fun CpContainedLoadingIndicator(
    modifier: Modifier = Modifier,
    containerColor: Color = LoadingIndicatorDefaults.containedContainerColor,
    indicatorColor: Color = LoadingIndicatorDefaults.containedIndicatorColor,
) {
    ContainedLoadingIndicator(
        modifier = modifier,
        containerColor = containerColor,
        indicatorColor = indicatorColor,
    )
}

/** Expressive 圆形波浪进度指示器（确定进度）。 */
@Composable
fun CpCircularWavyProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.20f),
    stroke: Stroke = WavyProgressIndicatorDefaults.circularIndicatorStroke,
    trackStroke: Stroke = WavyProgressIndicatorDefaults.circularTrackStroke,
    gapSize: Dp = WavyProgressIndicatorDefaults.CircularIndicatorTrackGapSize,
    amplitude: (progress: Float) -> Float = WavyProgressIndicatorDefaults.indicatorAmplitude,
    wavelength: Dp = WavyProgressIndicatorDefaults.CircularWavelength,
    waveSpeed: Dp = wavelength,
) {
    CircularWavyProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        stroke = stroke,
        trackStroke = trackStroke,
        gapSize = gapSize,
        amplitude = amplitude,
        wavelength = wavelength,
        waveSpeed = waveSpeed,
    )
}

/** Expressive 圆形波浪不确定进度指示器。 */
@Composable
fun CpCircularWavyProgressIndeterminate(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.20f),
    stroke: Stroke = WavyProgressIndicatorDefaults.circularIndicatorStroke,
    trackStroke: Stroke = WavyProgressIndicatorDefaults.circularTrackStroke,
    gapSize: Dp = WavyProgressIndicatorDefaults.CircularIndicatorTrackGapSize,
    amplitude: Float = 1f,
    wavelength: Dp = WavyProgressIndicatorDefaults.CircularWavelength,
    waveSpeed: Dp = wavelength,
) {
    CircularWavyProgressIndicator(
        modifier = modifier,
        color = color,
        trackColor = trackColor,
        stroke = stroke,
        trackStroke = trackStroke,
        gapSize = gapSize,
        amplitude = amplitude,
        wavelength = wavelength,
        waveSpeed = waveSpeed,
    )
}

/**
 * SliderState 的 trackRange 在创建后不可变。时长可能晚于曲目到达，也可能在切歌时缩短。
 * 播放引擎已有持久化位置，恢复界面时应使用该位置，不沿用上一首歌的拖动状态。
 */
@Composable
private fun rememberPlaybackSlider(
    trackKey: Any?,
    duration: Float,
    shown: Float,
): SliderState {
    val state = remember(trackKey, duration) { SliderState(value = shown, trackRange = 0f..duration) }
    state.value = shown
    return state
}

/** 滑块向辅助服务朗读时间码，保留原生的进度设置与键盘操作。 */
private fun Modifier.playbackTime(shown: Float): Modifier = semantics {
    stateDescription = formatTimeMs(shown.toLong())
}

/** 可拖动的波形进度条，播放时起伏，暂停或拖动时收平。 */
@Composable
fun CpSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    waveFlowing: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.22f),
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    trackKey: Any? = null,
) {
    val duration = durationMs.coerceAtLeast(1L).toFloat()
    var dragging by remember(trackKey, durationMs) { mutableStateOf(false) }
    var dragValue by remember(trackKey, durationMs) { mutableStateOf(0f) }
    val held = rememberHeldSeekTarget(positionMs, durationMs, trackKey)
    val shown = (when {
        dragging -> dragValue
        held.targetMs >= 0L -> held.targetMs.toFloat()
        else -> positionMs.toFloat()
    }).coerceIn(0f, duration)
    val haptics = LocalCpHaptics.current
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    val thumbVisible = (isHovered || dragging) && enabled
    val thumbVisibilityFraction by animateFloatAsState(
        targetValue = if (thumbVisible) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "thumbVisibilityFraction",
    )
    val thumbMorphFraction by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "thumbMorphFraction",
    )
    val sliderState = rememberPlaybackSlider(trackKey, duration, shown)
    val bubbleHeight = CpSeekBubbleHeight * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val barHeight = CpSeekBarHeight + (bubbleHeight - CpSeekBubbleHeight) * 2
    val waveScale = animateFloatAsState(
        targetValue = if (waveFlowing && enabled && !dragging) 1f else 0f,
        animationSpec = CpMotion.effects(),
        label = "desktopSeekAmplitude",
    )
    var lastTickSecond by remember(trackKey) { mutableStateOf(-1L) }
    var trackWidthPx by remember { mutableStateOf(0) }
    var pillWidthPx by remember { mutableStateOf(0) }

    Box(
        modifier = modifier
            .height(barHeight)
            .onSizeChanged { trackWidthPx = it.width }
            .hoverable(interactionSource = interactionSource, enabled = enabled),
        contentAlignment = Alignment.Center,
    ) {
        CpWavyProgress(
            progress = shown / duration,
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
            color = if (enabled) color else MaterialTheme.colorScheme.onSurfaceVariant,
            trackColor = trackColor,
            animated = !dragging,
            waveFlowing = waveFlowing && enabled && !dragging,
            amplitude = { progress -> CpWaveAmplitude(progress) * waveScale.value },
        )
        Slider(
            state = sliderState,
            onValueChange = {
                dragging = true
                dragValue = it
                sliderState.value = it
                val second = (it / 1000f).toLong()
                if (second != lastTickSecond) {
                    lastTickSecond = second
                    haptics.perform(CpHaptic.Tick)
                }
            },
            onValueChangeFinished = {
                if (dragging && enabled) {
                    haptics.perform(CpHaptic.Confirm)
                    val target = dragValue.toLong().coerceIn(0L, durationMs.coerceAtLeast(0L))
                    held.hold(target)
                    onSeek(target)
                }
                dragging = false
                lastTickSecond = -1L
            },
            enabled = enabled,
            thumb = {},
            track = { Box(Modifier.fillMaxWidth().height(CpSpacing.touchTarget)) },
            modifier = Modifier.fillMaxWidth().playbackTime(shown),
        )

        val activeThumbColor = if (enabled) thumbColor else MaterialTheme.colorScheme.onSurfaceVariant
        Canvas(Modifier.fillMaxWidth().height(barHeight)) {
            val visibleFraction = thumbVisibilityFraction.coerceIn(0f, 2f)
            if (visibleFraction > 0.001f) {
                val progress = (shown / duration).coerceIn(0f, 1f)
                val baseRadiusPx = 6.dp.toPx()
                val thumbX = (size.width * progress).coerceIn(
                    baseRadiusPx,
                    (size.width - baseRadiusPx).coerceAtLeast(baseRadiusPx),
                )
                val thumbY = size.height / 2f

                val targetWidth = (1f - thumbMorphFraction) * (baseRadiusPx * 2f) + thumbMorphFraction * 5.dp.toPx()
                val targetHeight = (1f - thumbMorphFraction) * (baseRadiusPx * 2f) + thumbMorphFraction * 24.dp.toPx()

                val currentWidth = (targetWidth * visibleFraction).coerceAtLeast(0f)
                val currentHeight = (targetHeight * visibleFraction).coerceAtLeast(0f)

                drawRoundRect(
                    color = activeThumbColor,
                    topLeft = Offset(thumbX - currentWidth / 2f, thumbY - currentHeight / 2f),
                    size = Size(currentWidth, currentHeight),
                    cornerRadius = CornerRadius(currentWidth / 2f),
                )
            }
        }

        if (dragging && enabled) {
            Box(
                Modifier.fillMaxWidth().height(bubbleHeight).align(Alignment.TopCenter),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .onSizeChanged { pillWidthPx = it.width }
                        .offset {
                            val dx = ((shown / duration) - 0.5f) * trackWidthPx
                            val maxDx = ((trackWidthPx - pillWidthPx) / 2f).coerceAtLeast(0f)
                            IntOffset(dx.coerceIn(-maxDx, maxDx).roundToInt(), 0)
                        },
                ) {
                    CpText(
                        text = formatTimeMs(shown.toLong()),
                        modifier = Modifier.padding(horizontal = 7.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 「松手后保持目标」的滑条状态，避免 seek 后引擎尚未到位时的回弹抖动。
 */
internal class HeldSeekTarget {
    var targetMs by mutableStateOf(-1L)
        private set

    internal fun hold(targetMs: Long) {
        this.targetMs = targetMs
    }

    internal fun release() {
        targetMs = -1L
    }
}

private const val HeldSeekToleranceFraction = 0.04f
private const val HeldSeekMinToleranceMs = 500L
private const val HeldSeekMaxHoldMs = 5_000L

@Composable
internal fun rememberHeldSeekTarget(
    positionMs: Long,
    durationMs: Long,
    trackKey: Any?,
): HeldSeekTarget {
    val state = remember { HeldSeekTarget() }
    LaunchedEffect(trackKey) { state.release() }
    LaunchedEffect(positionMs, state.targetMs, durationMs) {
        val target = state.targetMs
        if (target < 0L) return@LaunchedEffect
        val tolerance = (durationMs * HeldSeekToleranceFraction).toLong().coerceAtLeast(HeldSeekMinToleranceMs)
        if (abs(positionMs - target) <= tolerance) state.release()
    }
    LaunchedEffect(state.targetMs) {
        if (state.targetMs < 0L) return@LaunchedEffect
        delay(HeldSeekMaxHoldMs)
        state.release()
    }
    return state
}

/** 移动播放页直线进度条。 */
@Composable
fun CpPlainSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trackKey: Any? = null,
) {
    val duration = durationMs.coerceAtLeast(1L).toFloat()
    var dragging by remember(trackKey, durationMs) { mutableStateOf(false) }
    var dragValue by remember(trackKey, durationMs) { mutableStateOf(0f) }
    val held = rememberHeldSeekTarget(positionMs, durationMs, trackKey)
    val shown = (when {
        dragging -> dragValue
        held.targetMs >= 0L -> held.targetMs.toFloat()
        else -> positionMs.toFloat()
    }).coerceIn(0f, duration)
    val sliderState = rememberPlaybackSlider(trackKey, duration, shown)
    Slider(
        state = sliderState,
        onValueChange = {
            dragging = true
            dragValue = it
            sliderState.value = it
        },
        onValueChangeFinished = {
            if (dragging && enabled) {
                val target = dragValue.toLong().coerceIn(0L, durationMs.coerceAtLeast(0L))
                held.hold(target)
                onSeek(target)
            }
            dragging = false
        },
        enabled = enabled,
        modifier = modifier.playbackTime(shown),
    )
}

private val SeekTrackIdleHeight = 4.dp
private val SeekTrackPressHeight = 12.dp
private const val SeekTrackIdleTrackAlpha = 0.16f
private const val SeekTrackPressedTrackAlpha = 0.24f
private const val SeekTrackIdleActiveAlpha = 0.7f
private const val SeekTrackPressedActiveAlpha = 0.9f

/**
 * 移动播放页时间轴（Apple Music 风格：无拇指圆点，按住时轨道变粗并提亮）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpMinimalSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trackKey: Any? = null,
    onScrubPreview: ((Long?) -> Unit)? = null,
) {
    val duration = durationMs.coerceAtLeast(1L).toFloat()
    var dragging by remember(trackKey, durationMs) { mutableStateOf(false) }
    var dragValue by remember(trackKey, durationMs) { mutableStateOf(0f) }
    val held = rememberHeldSeekTarget(positionMs, durationMs, trackKey)
    val shown = when {
        dragging -> dragValue
        held.targetMs >= 0L -> held.targetMs.toFloat()
        else -> positionMs.toFloat()
    }.coerceIn(0f, duration)
    val ink = MaterialTheme.colorScheme.onSurface
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val expansion = animateFloatAsState(
        targetValue = if ((pressed || dragging) && enabled) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "seekTrackExpansion",
    )
    val idleTrackAlpha = if (enabled) SeekTrackIdleTrackAlpha else 0.08f
    val idleActiveAlpha = if (enabled) SeekTrackIdleActiveAlpha else 0.25f
    val sliderState = rememberPlaybackSlider(trackKey, duration, shown)
    Slider(
        state = sliderState,
        modifier = modifier.playbackTime(shown),
        enabled = enabled,
        onValueChange = {
            dragging = true
            dragValue = it
            sliderState.value = it
            onScrubPreview?.invoke(it.toLong())
        },
        onValueChangeFinished = {
            if (dragging && enabled) {
                val target = dragValue.toLong().coerceIn(0L, durationMs.coerceAtLeast(0L))
                held.hold(target)
                onSeek(target)
            }
            dragging = false
            onScrubPreview?.invoke(null)
        },
        colors = SliderDefaults.colors(
            thumbColor = Color.Transparent,
            activeTrackColor = Color.Transparent,
            inactiveTrackColor = Color.Transparent,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
        interactionSource = interactionSource,
        thumb = {},
        track = { state: SliderState ->
            Canvas(Modifier.fillMaxWidth().height(CpSpacing.touchTarget)) {
                val e = expansion.value.coerceIn(0f, 1f)
                val thicknessPx = (SeekTrackIdleHeight + (SeekTrackPressHeight - SeekTrackIdleHeight) * e).toPx()
                val top = (size.height - thicknessPx) / 2f
                val radius = CornerRadius(thicknessPx / 2f)
                val current = if (dragging) dragValue else state.value
                val fraction = (current / duration).coerceIn(0f, 1f)
                drawRoundRect(
                    color = ink.copy(alpha = idleTrackAlpha + (SeekTrackPressedTrackAlpha - SeekTrackIdleTrackAlpha) * e),
                    topLeft = Offset(0f, top),
                    size = Size(size.width, thicknessPx),
                    cornerRadius = radius,
                )
                drawRoundRect(
                    color = ink.copy(alpha = idleActiveAlpha + (SeekTrackPressedActiveAlpha - SeekTrackIdleActiveAlpha) * e),
                    topLeft = Offset(0f, top),
                    size = Size(size.width * fraction, thicknessPx),
                    cornerRadius = radius,
                )
            }
        },
    )
}

/**
 * M3E 细轨竖胶囊进度条：4dp 圆角纤细轨道 + 利落的竖向胶囊指针。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CpExpressiveSlider(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = activeColor.copy(alpha = 0.24f),
    thumbColor: Color = activeColor,
    trackKey: Any? = null,
    onScrubPreview: ((Long?) -> Unit)? = null,
) {
    val duration = durationMs.coerceAtLeast(1L).toFloat()
    var dragging by remember(trackKey, durationMs) { mutableStateOf(false) }
    var dragValue by remember(trackKey, durationMs) { mutableStateOf(0f) }
    var lastTickSecond by remember(trackKey) { mutableStateOf(-1L) }
    val held = rememberHeldSeekTarget(positionMs, durationMs, trackKey)
    val haptics = LocalCpHaptics.current
    val shown = when {
        dragging -> dragValue
        held.targetMs >= 0L -> held.targetMs.toFloat()
        else -> positionMs.toFloat()
    }.coerceIn(0f, duration)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val expansion = animateFloatAsState(
        targetValue = if ((pressed || dragging) && enabled) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "cpExpressiveSliderExpansion",
    )
    val sliderState = rememberPlaybackSlider(trackKey, duration, shown)
    Slider(
        state = sliderState,
        modifier = modifier.height(CpSpacing.touchTarget).playbackTime(shown),
        enabled = enabled,
        onValueChange = {
            dragging = true
            dragValue = it
            sliderState.value = it
            onScrubPreview?.invoke(it.toLong())
            val sec = (it / 1000f).toLong()
            if (sec != lastTickSecond) {
                lastTickSecond = sec
                haptics.perform(CpHaptic.Tick)
            }
        },
        onValueChangeFinished = {
            if (dragging && enabled) {
                val target = dragValue.toLong().coerceIn(0L, durationMs.coerceAtLeast(0L))
                haptics.perform(CpHaptic.Confirm)
                held.hold(target)
                onSeek(target)
            }
            dragging = false
            lastTickSecond = -1L
            onScrubPreview?.invoke(null)
        },
        colors = SliderDefaults.colors(
            thumbColor = Color.Transparent,
            activeTrackColor = Color.Transparent,
            inactiveTrackColor = Color.Transparent,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
        interactionSource = interactionSource,
        thumb = {},
        track = { state: SliderState ->
            Canvas(Modifier.fillMaxWidth().height(CpSpacing.touchTarget)) {
                val e = expansion.value.coerceIn(0f, 1f)
                val trackH = (3.5.dp + 2.dp * e).toPx()
                val thumbW = (3.5.dp + 1.5.dp * e).toPx()
                val thumbH = (18.dp + 7.dp * e).toPx()
                val gapPx = 4.dp.toPx()
                val cy = size.height / 2f
                val trackTop = cy - trackH / 2f
                val current = if (dragging) dragValue else state.value
                val fraction = (current / duration).coerceIn(0f, 1f)
                val padX = thumbW / 2f
                val usableW = (size.width - padX * 2f).coerceAtLeast(0f)
                val thumbX = padX + usableW * fraction

                val activeEnd = (thumbX - thumbW / 2f - gapPx).coerceAtLeast(0f)
                if (activeEnd > 0.5f) {
                    drawRoundRect(
                        color = if (enabled) activeColor else activeColor.copy(alpha = 0.35f),
                        topLeft = Offset(0f, trackTop),
                        size = Size(activeEnd, trackH),
                        cornerRadius = CornerRadius(trackH / 2f),
                    )
                }
                val inactiveStart = (thumbX + thumbW / 2f + gapPx).coerceAtMost(size.width)
                val inactiveW = (size.width - inactiveStart).coerceAtLeast(0f)
                if (inactiveW > 0.5f) {
                    drawRoundRect(
                        color = if (enabled) trackColor else trackColor.copy(alpha = 0.35f),
                        topLeft = Offset(inactiveStart, trackTop),
                        size = Size(inactiveW, trackH),
                        cornerRadius = CornerRadius(trackH / 2f),
                    )
                }
                drawRoundRect(
                    color = if (enabled) thumbColor else thumbColor.copy(alpha = 0.45f),
                    topLeft = Offset(thumbX - thumbW / 2f, cy - thumbH / 2f),
                    size = Size(thumbW, thumbH),
                    cornerRadius = CornerRadius(thumbW / 2f),
                )
            }
        },
    )
}
