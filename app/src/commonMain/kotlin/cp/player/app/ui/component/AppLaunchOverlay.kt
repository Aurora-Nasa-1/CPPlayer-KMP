@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpPageSurface
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * 节拍与时长配置（借鉴 PixelPlayerOSS `PixelPlayerSplash`，按桌面/移动双端与异步加载调快）：
 *
 * 1. 容器以回弹弹簧绽放，`SoftBurst → Cookie9Sided → Cookie12Sided → Circle` 连续变形；
 * 2. 背后 `tertiary` 光环反向旋转（`Cookie12Sided → SoftBurst → Cookie9Sided → Circle`）；
 * 3. 两拍律动：图标先轻跃回弹（`130ms`），徽章整体再脉冲一拍；
 * 4. 就绪且底层页面落定 2 帧后，容器自身化为圆形镂空窗（`BlendMode.Clear`），
 *    从中心以 `EmphasizedAccelerate` 快速扩张揭开主界面。
 */
private const val EmblemBaseDiameterDp = 104f
private const val HaloToContainer = 1.24f
private const val GlyphBeatDelayMs = 150L
private const val LaunchMinVisibleMs = 460L
private const val LaunchSlowLoadThresholdMs = 520L
private const val RevealDurationMs = 420
private const val ContentSettleDurationMs = 460
private const val ContentInitialScale = 0.968f

private fun morphChain(vararg shapes: RoundedPolygon): List<Morph> =
    shapes.toList().zipWithNext { a, b -> Morph(a, b) }

/**
 * M3 Expressive 启动进入动画状态。
 *
 * 动画进度全部在 `Canvas` / `graphicsLayer` 读取，退场期间**零整页重组**；
 * 在遮罩下等待底层主界面完成 2 帧布局与绘制后再放行镂空退场，有效掩盖冷启动卡顿。
 */
@Stable
class AppLaunchRevealState {
    /** 覆盖层是否仍在组合树中；揭幕彻底完成后置 `false` 卸载，零常驻开销。 */
    var showOverlay by mutableStateOf(true)
        internal set

    /** 是否已进入镂空揭幕阶段；此时立即放行鼠标/触控事件。 */
    var isExiting by mutableStateOf(false)
        internal set

    /** 仅当后端初始化超过阈值时才显露加载指示器与文案，避免快启动闪转圈。 */
    var showSlowLoadingHint by mutableStateOf(false)
        internal set

    internal val blend = Animatable(0f)
    internal val enter = Animatable(0f)
    internal val spin = Animatable(0f)
    internal val morph = Animatable(0f)
    internal val glyphBeat = Animatable(0f)
    internal val emblemBeat = Animatable(0f)
    internal val reveal = Animatable(0f)
    internal val contentScaleAnim = Animatable(ContentInitialScale)

    /** 供底层主容器在 `graphicsLayer` 读取，仅在启动揭幕期从 `0.968f` 平滑落位至 `1f`。 */
    val contentScale: Float
        get() = if (showOverlay) contentScaleAnim.value else 1f
}

/**
 * 记住并驱动全局 M3E 启动进入动画。
 *
 * @param isReady 根目标是否已离开 [cp.player.app.AppStartDestination.Loading]
 */
@Composable
fun rememberAppLaunchRevealState(isReady: Boolean): AppLaunchRevealState {
    val state = remember { AppLaunchRevealState() }
    val mountTimeNanos = remember { mutableStateOf(0L) }

    // 阶段 1：首帧即刻绽放（颜色融合、容器弹簧弹出、音律图标拍动、第一段变形）
    LaunchedEffect(Unit) {
        mountTimeNanos.value = withFrameNanos { it }
        coroutineScope {
            launch { state.blend.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
            launch { state.enter.animateTo(1f, spring(dampingRatio = 0.56f, stiffness = 340f)) }
            launch {
                state.spin.animateTo(
                    targetValue = 0.62f,
                    animationSpec = tween(760, easing = LinearOutSlowInEasing),
                )
            }
            launch {
                state.morph.animateTo(
                    targetValue = 1.6f,
                    animationSpec = tween(560, easing = FastOutSlowInEasing),
                )
                // 若后端尚未就绪，保持 SoftBurst ↔ Cookie12 轻柔呼吸变形
                while (!state.isExiting) {
                    state.morph.animateTo(2.0f, tween(950, easing = FastOutSlowInEasing))
                    if (state.isExiting) break
                    state.morph.animateTo(1.0f, tween(950, easing = FastOutSlowInEasing))
                }
            }
            launch {
                delay(GlyphBeatDelayMs)
                state.glyphBeat.animateTo(1f, tween(120, easing = FastOutSlowInEasing))
                state.glyphBeat.animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 400f))
            }
            launch {
                delay(LaunchSlowLoadThresholdMs)
                if (!state.isExiting && state.showOverlay) {
                    state.showSlowLoadingHint = true
                }
            }
        }
    }

    // 阶段 2 & 3：后端就绪 → 补足最短节拍 + 等主界面在遮罩下跑完 2 帧 →
    // 徽章脉动一拍，随后以圆形镂空窗（BlendMode.Clear）疾速揭开主界面。
    LaunchedEffect(isReady) {
        if (!isReady || !state.showOverlay || state.isExiting) return@LaunchedEffect

        val startNanos = mountTimeNanos.value.takeIf { it > 0L } ?: withFrameNanos { it }
        val elapsedMs = ((withFrameNanos { it } - startNanos) / 1_000_000L).coerceAtLeast(0L)
        val remainingMs = LaunchMinVisibleMs - elapsedMs
        if (remainingMs > 0L) {
            delay(remainingMs)
        }

        // 让底层 MainScreen 在不透明遮罩下完成首轮组合/布局/绘制，掩盖启动掉帧尖峰。
        withFrameNanos { }
        withFrameNanos { }

        state.isExiting = true
        state.showSlowLoadingHint = false

        coroutineScope {
            // 整体脉冲一拍，衔接揭幕扩张
            launch {
                state.emblemBeat.animateTo(1f, tween(90, easing = FastOutSlowInEasing))
                state.emblemBeat.animateTo(0f, spring(dampingRatio = 0.44f, stiffness = 440f))
            }
            // 顺势收尾旋转与变圆（morph → 3f 即 MaterialShapes.Circle）
            launch {
                state.spin.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(RevealDurationMs, easing = LinearOutSlowInEasing),
                )
            }
            launch {
                state.morph.animateTo(
                    targetValue = 3f,
                    animationSpec = tween(RevealDurationMs, easing = FastOutSlowInEasing),
                )
            }
            // 中心镂空窗快速扩张揭开主界面
            launch {
                state.reveal.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(RevealDurationMs, easing = CpMotion.EmphasizedAccelerateEasing),
                )
            }
            // 底层主界面同拍从 0.968f 轻盈落位至 1f
            launch {
                state.contentScaleAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(ContentSettleDurationMs, easing = CpMotion.EmphasizedDecelerateEasing),
                )
            }
        }

        state.showOverlay = false
    }

    return state
}

/**
 * M3 Expressive 启动进入动画覆盖层（参考 PixelPlayerOSS `PixelPlayerSplash`，纯 KMP 实现）。
 *
 * - 单层离屏 `Canvas` 完成底色、反向旋转光环、变形容器与 `BlendMode.Clear` 圆形镂空揭幕；
 * - 零位图解码等待，首帧即可满帧渲染；
 * - 快启动一气呵成（< 0.9s），慢启动自动显露 [CpLoadingIndicator] 与状态文案。
 */
@Composable
fun AppLaunchOverlay(
    state: AppLaunchRevealState,
    statusMessage: String,
    modifier: Modifier = Modifier,
) {
    if (!state.showOverlay) return

    val scheme = MaterialTheme.colorScheme
    val surfaceColor = cpPageSurface()
    val containerMorphs = remember {
        morphChain(
            MaterialShapes.SoftBurst,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Cookie12Sided,
            MaterialShapes.Circle,
        )
    }
    val haloMorphs = remember {
        morphChain(
            MaterialShapes.Cookie12Sided,
            MaterialShapes.SoftBurst,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Circle,
        )
    }
    val scratchPath = remember { Path() }

    val blockPointerModifier = if (!state.isExiting) {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            .then(blockPointerModifier),
        contentAlignment = Alignment.Center,
    ) {
        // 单层离屏 Canvas：底色 + 反向光环 + 变形容器 + BlendMode.Clear 中心镂空扩张
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            val t = state.blend.value
            val r = state.reveal.value
            val enter = state.enter.value
            val spin = state.spin.value
            val morphProgress = state.morph.value
            val beat = state.emblemBeat.value

            val emblemAlpha = (1f - r / 0.56f).coerceIn(0f, 1f)
            val emblemScale = (1f + 0.08f * beat) * (1f + 0.55f * r)
            val containerDiameter = EmblemBaseDiameterDp.dp.toPx()
            val containerRotation = -65f + 155f * spin
            val bgColor = lerp(surfaceColor, surfaceColor, t)

            drawRect(bgColor)

            if (r > 0f) {
                val startDiameter = containerDiameter * 0.42f
                val endDiameter = hypot(size.width, size.height) * 1.15f
                drawMorphCentered(
                    chain = containerMorphs,
                    progress = morphProgress,
                    scratch = scratchPath,
                    diameter = startDiameter + (endDiameter - startDiameter) * r,
                    rotation = containerRotation,
                    color = Color.Black,
                    blendMode = BlendMode.Clear,
                )
            }

            if (emblemAlpha <= 0f) return@Canvas

            // 反向旋转的 tertiary 柔光环
            drawMorphCentered(
                chain = haloMorphs,
                progress = morphProgress,
                scratch = scratchPath,
                diameter = containerDiameter * HaloToContainer * enter * emblemScale,
                rotation = 42f - 132f * spin,
                color = scheme.tertiary.copy(alpha = 0.22f * emblemAlpha * t),
            )

            // 主变形容器（从极简浅淡底色融合成 primaryContainer）
            val containerColor = lerp(scheme.surfaceContainerHigh, scheme.primaryContainer, t)
            drawMorphCentered(
                chain = containerMorphs,
                progress = morphProgress,
                scratch = scratchPath,
                diameter = containerDiameter * enter * emblemScale,
                rotation = containerRotation,
                color = containerColor.copy(alpha = emblemAlpha),
            )
        }

        // 中央律动音符/频谱矢量图标（独立拍动：轻跃 + 微旋 + 弹缩）
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = lerp(scheme.onSurface, scheme.onPrimaryContainer, state.blend.value),
            modifier = Modifier
                .size(42.dp)
                .graphicsLayer {
                    val r = state.reveal.value
                    val emblemAlpha = (1f - r / 0.56f).coerceIn(0f, 1f)
                    val gBeat = state.glyphBeat.value
                    val eBeat = state.emblemBeat.value
                    val enterScale = 0.72f + 0.28f * state.enter.value
                    val s = enterScale * (1f + 0.20f * gBeat) * (1f + 0.08f * eBeat) * (1f + 0.55f * r)
                    scaleX = s
                    scaleY = s
                    translationY = -8.dp.toPx() * gBeat
                    rotationZ = -10f * gBeat
                    alpha = emblemAlpha
                },
        )

        // 底部字标 + 慢启动提示（在镂空扩张前半程即淡出，让视野彻底干净）
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 156.dp)
                .graphicsLayer {
                    val r = state.reveal.value
                    val wordmarkAlpha = state.blend.value * (1f - r / 0.40f).coerceIn(0f, 1f)
                    alpha = wordmarkAlpha
                    translationY = (1f - state.blend.value) * 12f
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CpText(
                text = "CPPlayer",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                ),
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Box(
                modifier = Modifier.height(68.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.showSlowLoadingHint && !state.isExiting,
                    enter = fadeIn(tween(220, easing = CpMotion.StandardDecelerateEasing)) +
                        slideInVertically(tween(260, easing = CpMotion.EmphasizedDecelerateEasing)) { it / 3 },
                    exit = fadeOut(tween(150, easing = CpMotion.EmphasizedAccelerateEasing)),
                ) {
                    Column(
                        modifier = Modifier.padding(top = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CpLoadingIndicator(
                            modifier = Modifier.size(30.dp),
                            color = scheme.primary,
                        )
                        Spacer(Modifier.height(8.dp))
                        CpText(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawMorphCentered(
    chain: List<Morph>,
    progress: Float,
    scratch: Path,
    diameter: Float,
    rotation: Float,
    color: Color,
    blendMode: BlendMode = BlendMode.SrcOver,
) {
    if (diameter <= 0f) return
    val index = progress.toInt().coerceIn(0, chain.lastIndex)
    val fraction = (progress - index).coerceIn(0f, 1f)
    scratch.reset()
    chain[index].toPath(fraction, scratch)
    val radius = diameter / 2f
    withTransform({
        translate(center.x, center.y)
        rotate(rotation, pivot = Offset.Zero)
        scale(radius, radius, pivot = Offset.Zero)
    }) {
        drawPath(scratch, color, blendMode = blendMode)
    }
}

/**
 * 供 [cp.player.app.ui.screen.StartupScreen] 复用的同源静态/循环徽章（含反向光环与变形主体）。
 */
@Composable
internal fun LaunchEmblemBadge(
    morphProgressProvider: () -> Float,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    haloColor: Color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.20f),
    iconColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    modifier: Modifier = Modifier,
) {
    val containerMorph = remember { Morph(MaterialShapes.SoftBurst, MaterialShapes.Cookie12Sided) }
    val haloMorph = remember { Morph(MaterialShapes.Cookie12Sided, MaterialShapes.SoftBurst) }
    val reusablePath = remember { Path() }
    val reusableMatrix = remember { Matrix() }

    Box(
        modifier = modifier.size(128.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val p = morphProgressProvider().coerceIn(0f, 1f)
            val haloSize = size.minDimension * 0.96f
            reusablePath.reset()
            haloMorph.toPath(p, reusablePath)
            reusableMatrix.reset()
            reusableMatrix.translate(size.width / 2f, size.height / 2f)
            reusableMatrix.rotateZ(-24f * p)
            reusableMatrix.scale(haloSize / 2f, haloSize / 2f)
            reusablePath.transform(reusableMatrix)
            drawPath(reusablePath, haloColor)

            val badgeSize = size.minDimension * 0.78f
            reusablePath.reset()
            containerMorph.toPath(p, reusablePath)
            reusableMatrix.reset()
            reusableMatrix.translate(size.width / 2f, size.height / 2f)
            reusableMatrix.rotateZ(36f * p)
            reusableMatrix.scale(badgeSize / 2f, badgeSize / 2f)
            reusablePath.transform(reusableMatrix)
            drawPath(reusablePath, containerColor)
        }
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(40.dp),
        )
    }
}
