package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

/**
 * 波浪弧滑杆（圆形旋钮的滑杆形态）：270° 圆弧轨道，已扫过的部分画成正弦波浪线，
 * 末端有一颗可按压放大的圆钮。按角度定位：点住哪里就跳到哪里，拖动沿弧扫动。
 *
 * 用途：均衡器页的「空间感 / 响度均衡」效果卡（[value] 归一化到百分比读数）。
 * 之所以自己画而不是用 `Slider`：`Slider` 的直线轨道在这个卡片里要占一整行，
 * 而圆弧能把「开关 + 标题 + 读数」收进一张 150dp 的方形卡，与参考设计一致。
 *
 * 触觉按本仓统一词汇走 [LocalCpHaptics]（桌面端空实现，静默降级）。
 * 触摸角θ → 数值 θ 的换算与轨道起止角都集中在本文件，别在调用点再写一遍。
 */
@Composable
fun WavyArcSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    trackThickness: Dp = 5.dp,
    thumbSize: Dp = 18.dp,
    waveAmplitude: Dp = 3.dp,
    waveLength: Dp = 22.dp,
    startAngle: Float = 135f,
    sweepAngle: Float = 270f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val haptics = LocalCpHaptics.current
    val liveOnValueChange = rememberUpdatedState(onValueChange)
    val liveOnFinished = rememberUpdatedState(onValueChangeFinished)

    val trackThicknessPx = with(density) { trackThickness.toPx() }
    val thumbSizePx = with(density) { thumbSize.toPx() }
    val thumbRadiusPx = thumbSizePx / 2f
    val waveAmplitudePx = with(density) { waveAmplitude.toPx() }
    val waveLengthPx = with(density) { waveLength.toPx() }.coerceAtLeast(1f)

    val span = (valueRange.endInclusive - valueRange.start)
    val normalized = if (span <= 0f) 0f else ((value - valueRange.start) / span).coerceIn(0f, 1f)

    var isInteracting by remember { mutableFloatStateOf(0f) }
    val thumbScale by animateFloatAsState(
        targetValue = if (isInteracting > 0f) 1.25f else 1f,
        label = "wavyArcThumbScale",
    )
    var lastHapticStep by remember(valueRange.start, valueRange.endInclusive) {
        mutableIntStateOf(arcHapticStep(normalized))
    }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val minDim = minOf(widthPx, heightPx)
        // 弧半径要同时给轨道粗细、波浪振幅和圆钮留出余量，否则圆钮会被裁掉半边。
        val arcRadius = ((minDim - thumbSizePx) / 2f - waveAmplitudePx - trackThicknessPx / 2f)
            .coerceAtLeast(1f)
        val arcCenter = Offset(widthPx / 2f, heightPx / 2f)

        fun angleToValue(touch: Offset): Float {
            val dx = touch.x - arcCenter.x
            val dy = touch.y - arcCenter.y
            if ((dx * dx + dy * dy) < 1f) return value
            // 弧度 → 角度一律手算：`Math` 是 `java.lang` 的，commonMain 里 wasmJs 目标解析不到。
            var angle = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
            if (angle < 0f) angle += 360f
            var relative = angle - startAngle
            if (relative < 0f) relative += 360f
            if (relative > sweepAngle) {
                // 底部 90° 死区：按离哪一端更近吸附，避免拇指滑过底边时数值来回跳。
                val deadZone = 360f - sweepAngle
                relative = if (relative > sweepAngle + deadZone / 2f) 0f else sweepAngle
            }
            val progress = if (sweepAngle <= 0f) 0f else (relative / sweepAngle).coerceIn(0f, 1f)
            return valueRange.start + progress * span
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(enabled, valueRange.start, valueRange.endInclusive, startAngle, sweepAngle, arcCenter.x, arcCenter.y, arcRadius) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isInteracting = 1f

                        fun dispatch(point: Offset, forceHaptic: Boolean) {
                            val newValue = angleToValue(point)
                            liveOnValueChange.value(newValue)
                            val step = arcHapticStep(
                                if (span <= 0f) 0f else ((newValue - valueRange.start) / span).coerceIn(0f, 1f),
                            )
                            if (forceHaptic || step != lastHapticStep) {
                                haptics.perform(CpHaptic.Tick)
                                lastHapticStep = step
                            }
                        }

                        dispatch(down.position, forceHaptic = true)
                        var activePointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == activePointerId }
                                ?: event.changes.firstOrNull { it.pressed }?.also { activePointerId = it.id }
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            if (change.position != change.previousPosition) {
                                dispatch(change.position, forceHaptic = false)
                            }
                        }
                        isInteracting = 0f
                        liveOnFinished.value?.invoke()
                    }
                },
        ) {
            val activeSweep = sweepAngle * normalized
            val topLeft = Offset(arcCenter.x - arcRadius, arcCenter.y - arcRadius)
            val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

            if (activeSweep < sweepAngle) {
                drawArc(
                    color = inactiveTrackColor,
                    startAngle = startAngle + activeSweep,
                    sweepAngle = sweepAngle - activeSweep,
                    useCenter = false,
                    style = Stroke(width = trackThicknessPx, cap = StrokeCap.Round),
                    topLeft = topLeft,
                    size = arcSize,
                )
            }

            if (activeSweep > 0f) {
                // 波浪：半径随弧长正弦起伏。关闭（不可用）时振幅归零，画成一条平弧，
                // 这样「灰掉」和「没扫到」是同一种视觉，不会让人把禁用误读成数值中间档。
                val path = Path()
                val steps = (activeSweep * 2f).toInt().coerceAtLeast(12)
                val angleStep = activeSweep / steps
                for (i in 0..steps) {
                    val currentDeg = startAngle + i * angleStep
                    val currentRad = currentDeg.toDouble() * PI / 180.0
                    val alongArc = arcRadius * ((i * angleStep).toDouble() * PI / 180.0).toFloat()
                    val wave = if (enabled) {
                        waveAmplitudePx * sin(2f * PI.toFloat() * alongArc / waveLengthPx).toFloat()
                    } else {
                        0f
                    }
                    val r = arcRadius + wave
                    val x = arcCenter.x + r * cos(currentRad).toFloat()
                    val y = arcCenter.y + r * sin(currentRad).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = activeTrackColor,
                    style = Stroke(width = trackThicknessPx, cap = StrokeCap.Round),
                )
            }

            val thumbAngleRad = (startAngle + activeSweep).toDouble() * PI / 180.0
            val thumbCenter = Offset(
                arcCenter.x + arcRadius * cos(thumbAngleRad).toFloat(),
                arcCenter.y + arcRadius * sin(thumbAngleRad).toFloat(),
            )
            drawCircle(color = thumbColor, radius = thumbRadiusPx * thumbScale, center = thumbCenter)
            drawCircle(
                color = Color.White.copy(alpha = if (enabled) 0.9f else 0.5f),
                radius = thumbRadiusPx * 0.38f * thumbScale,
                center = thumbCenter,
            )
        }
    }
}

/** 触觉步进：把归一化值切成 100 档（每 1% 一次 tick），与量程宽度无关。 */
private fun arcHapticStep(normalized: Float): Int = (normalized.coerceIn(0f, 1f) * 100f).roundToInt()
